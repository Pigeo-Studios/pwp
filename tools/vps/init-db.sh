#!/usr/bin/env bash
# Наполнение новой БД — тот же порядок, что у tools/pwp-local.ps1: схема и сиды, старт core (он досоздаёт таблицы
# и колонки), затем киты, техника, дивизии и манифест лаунчера. SQL кладёт upload.ps1 в /opt/pwp/db.
#   bash /usr/local/lib/pwp/init-db.sh
# Повторный запуск ничего не стирает: заполняет только пустое. Правки китов потом — pwp_content.py push.
set -euo pipefail

ROOT="${PWP_ROOT:-/opt/pwp}"
SQL_DIR="${PWP_SQL_DIR:-$ROOT/db}"
CORE_URL="${PWP_CORE_URL:-http://127.0.0.1:8080}"
CORE_START="${PWP_CORE_START:-systemctl restart pwp-core}"
if [ -n "${PWP_MYSQL:-}" ]; then
  SQL_CMD="$PWP_MYSQL"
else
  [ "$(id -u)" -eq 0 ] || { echo "нужен root" >&2; exit 1; }
  MYSQL_PWD="$(sed -n 's/^PWP_DB_PASSWORD=//p' "$ROOT/secrets.env")"
  export MYSQL_PWD
  SQL_CMD="runuser -u pwp -- mysql -upwp"
fi

die() { echo "ОШИБКА: $*" >&2; exit 1; }
# shellcheck disable=SC2086 # в SQL_CMD команда с параметрами
db() { $SQL_CMD --default-character-set=utf8mb4 "$@"; }
query() { db -N -B pwp_core -e "$1" | tr -d '\r'; }
has_table() { [ -n "$(query "SHOW TABLES LIKE '$1'")" ]; }
has_column() { [ -n "$(query "SHOW COLUMNS FROM $1 LIKE '$2'")" ]; }
rows() { query "SELECT COUNT(*) FROM $1"; }
import() { # import <файл> [параметры клиента]
  local file="$SQL_DIR/$1"
  shift
  echo "   $(basename "$file")"
  db "$@" pwp_core <"$file"
}

for f in schema.sql migration_add_skins_cases.sql migration_add_faction_vehicles.sql \
  migration_add_vehicle_category.sql seed_skins.sql kits.sql vehicles.sql divisions.sql; do
  [ -f "$SQL_DIR/$f" ] || die "нет $SQL_DIR/$f — сначала выкладка (tools/vps/upload.ps1)"
done
db -e "CREATE DATABASE IF NOT EXISTS pwp_core CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci"

echo "== 1. Схема и сиды (до старта core)"
if has_table rank_definitions; then
  echo "   схема уже есть"
elif [ -z "$(query "SHOW TABLES")" ]; then
  import schema.sql
else
  # core успел стартовать раньше и создал часть таблиц — досоздаём остальные, повторы пропускаем
  import schema.sql --force
fi
import migration_add_skins_cases.sql
import migration_add_faction_vehicles.sql
has_column faction_vehicles category || import migration_add_vehicle_category.sql
if [ "$(rows skin_definitions)" = 0 ]; then
  # --force: сид начинается с очистки таблиц, часть которых core создаёт позже
  import seed_skins.sql --force
  [ "$(rows skin_definitions)" != 0 ] || die "сид скинов не загрузился"
else
  echo "   скины уже есть — seed_skins.sql не трогаю (он стирает каталог)"
fi

echo "== 2. Старт core"
# shellcheck disable=SC2086
$CORE_START
ok=""
for ((i = 0; i < 90; i++)); do
  if curl -s -o /dev/null --max-time 2 "$CORE_URL/api/v1/health"; then
    ok=1
    break
  fi
  sleep 1
done
[ -n "$ok" ] || die "core не ответил на $CORE_URL — journalctl -u pwp-core"

echo "== 3. Киты, техника, дивизии"
for pair in kit_definitions:kits.sql faction_vehicles:vehicles.sql faction_divisions:divisions.sql; do
  table="${pair%%:*}"
  if [ "$(rows "$table")" = 0 ]; then
    import "${pair##*:}"
  else
    echo "   $table уже заполнена"
  fi
  [ "$(rows "$table")" != 0 ] || die "таблица $table пуста после импорта"
done

echo "== 4. Манифест лаунчера"
manifest="$ROOT/Pwpfiles/manifest_seed.sql"
if [ -f "$manifest" ]; then
  PWP_ROOT="$ROOT" PWP_MYSQL="$SQL_CMD" bash "$(dirname "$0")/db-manifest.sh" "$manifest"
else
  echo "   ПРОПУЩЕНО: нет $manifest. Склонируйте Pwpfiles и запустите db-manifest.sh"
fi

echo
echo "Готово: киты $(rows kit_definitions), техника $(rows faction_vehicles), дивизии $(rows faction_divisions)," \
  "скины $(rows skin_definitions)."
