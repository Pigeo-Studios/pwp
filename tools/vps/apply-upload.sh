#!/usr/bin/env bash
# Серверная половина выкладки: upload.ps1 распаковывает пакет в /opt/pwp/staging/<время> и запускает этот скрипт
# оттуда. Сначала проверяет, что пакет полный, потом раскладывает; прежние jar — в /opt/pwp/backups/mods_<время>
# (не в шаблоне матча: шаблон копируется в каждый матч). Сборку без нужного jar не применяет вовсе.
set -euo pipefail
shopt -s nullglob

ROOT="${PWP_ROOT:-/opt/pwp}"
STAGE="$(cd "$(dirname "$0")" && pwd)"
stamp="$(date +%Y%m%d_%H%M%S)"
die() { echo "ОШИБКА: $*" >&2; exit 1; }

# --- пакет полный? ---
for prefix in pwp-core pwp-game sbwchunkload uncomplicated-fpv; do
  found=("$STAGE"/mods/"$prefix"-*.jar)
  [ "${#found[@]}" -eq 1 ] || die "в пакете должен быть ровно один $prefix-*.jar (есть ${#found[@]})"
done
[ -s "$STAGE/core/core-service.jar" ] || die "в пакете нет core/core-service.jar"

# все имена jar PWP, включая бывшие моды (дубли modid роняют сервер) — тот же список, что в tools/pwp-server.ps1
old_prefixes=(pwp-api- pwp-core-client- pwp-core-server- pwp-lobby- pwp-cosmetics- pwp-warfare- pwp-medicine-
  pwp-movement- pwp-limits- pwp-blast-protection- pwp-drone- pwp-core- pwp-game- sbwchunkload- uncomplicated-fpv-)

backup="$ROOT/backups/mods_$stamp"
sides=(lobby PWP-Server/match_template)
# 1) новые jar — рядом под временным именем: упадёт cp (диск, права) — старые на месте, сервер запустится как был
for side in "${sides[@]}"; do
  mods="$ROOT/$side/mods"
  mkdir -p "$mods"
  rm -f "$mods"/*.jar.new
  for jar in "$STAGE"/mods/*.jar; do
    cp "$jar" "$mods/${jar##*/}.new"
  done
done
# 2) подмена — только mv в пределах диска: окно, когда лобби или копия шаблона видит неполный набор, — миллисекунды
for side in "${sides[@]}"; do
  mods="$ROOT/$side/mods"
  for jar in "$mods"/*.jar; do
    name="${jar##*/}"
    for prefix in "${old_prefixes[@]}"; do
      if [[ "$name" == "$prefix"* ]]; then
        mkdir -p "$backup/${side##*/}"
        mv "$jar" "$backup/${side##*/}/"
        break
      fi
    done
  done
  for jar in "$mods"/*.jar.new; do
    mv "$jar" "${jar%.new}"
  done
  echo "моды: $mods"
done

# через временное имя: перезаписывать jar работающей java по месту нельзя
mkdir -p "$ROOT/core"
if [ -f "$ROOT/core/core-service.jar" ]; then
  mkdir -p "$backup"
  cp "$ROOT/core/core-service.jar" "$backup/"
fi
cp "$STAGE/core/core-service.jar" "$ROOT/core/core-service.jar.new"
mv "$ROOT/core/core-service.jar.new" "$ROOT/core/core-service.jar"
# версия для /api/v1/version (core читает из рабочего каталога; без них — «dev» и предупреждения в логе)
for f in version.txt commit.txt changelog.txt; do
  [ -f "$STAGE/core/$f" ] && cp "$STAGE/core/$f" "$ROOT/core/$f"
done
echo "core: $ROOT/core/core-service.jar"

# карты: только map_config.json и прочее из репозитория, region/ не трогаем
for map in "$STAGE"/maps/*/; do
  name="$(basename "$map")"
  dst="$ROOT/lobby/maps/$name"
  mkdir -p "$dst"
  if [ -f "$dst/map_config.json" ] && ! cmp -s "$map/map_config.json" "$dst/map_config.json"; then
    mkdir -p "$ROOT/backups/maps_$stamp/$name"
    cp "$dst/map_config.json" "$ROOT/backups/maps_$stamp/$name/"
  fi
  cp -R "$map." "$dst/"
  echo "карта: $dst"
  regions=("$dst"/region/*.mca)
  [ "${#regions[@]}" -gt 0 ] || echo "  ВНИМАНИЕ: в $dst нет region/ — сам мир карты кладётся отдельно (docs/VPS_DEPLOY.md)"
done

sql=("$STAGE"/db/*.sql)
if [ "${#sql[@]}" -gt 0 ]; then
  mkdir -p "$ROOT/db"
  cp "${sql[@]}" "$ROOT/db/"
  echo "SQL для init-db.sh: $ROOT/db"
fi

# код ботов и планировщика: только файлы из репозитория; config.py, config.json и состояние остаются
if [ -d "$STAGE/code" ]; then
  cp -R "$STAGE/code/." "$ROOT/"
  echo "боты и планировщик: $ROOT/bots, $ROOT/pwp-scheduler"
  requirements="$ROOT/bots/requirements.txt"
  if [ -x "$ROOT/venv/bin/pip" ] && [ -f "$requirements" ]; then
    sum="$(sha256sum "$requirements" | cut -d' ' -f1)"
    if [ "$(cat "$ROOT/venv/.pwp-requirements" 2>/dev/null || true)" != "$sum" ]; then
      echo "пакеты ботов (pip) ..."
      if "$ROOT/venv/bin/pip" install --quiet --disable-pip-version-check -r "$requirements"; then
        echo "$sum" >"$ROOT/venv/.pwp-requirements"
      else
        echo "ВНИМАНИЕ: пакеты ботов не поставились — повторите выкладку, остальное разложено" >&2
      fi
    fi
  fi
fi

# бэкапы прошлых выкладок: последние 10 jar-наборов и 10 копий map_config, остальное — прочь (рос диск)
prune() {
  local keep="$1"; shift
  local dirs=("$@")  # glob уже раскрыт bash (nullglob, по имени = по времени)
  local n=$(( ${#dirs[@]} - keep ))
  local i
  for (( i = 0; i < n; i++ )); do rm -rf -- "${dirs[$i]}"; done
}
prune 10 "$ROOT"/backups/mods_*/
prune 10 "$ROOT"/backups/maps_*/

case "$STAGE" in
  "$(cd "$ROOT" && pwd)"/staging/?*) cd / && rm -rf "$STAGE" ;;
esac
echo "разложено"
