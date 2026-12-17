#!/usr/bin/env bash
# Первичная настройка сервера PWP (Ubuntu 24.04 или Debian 12). Запуск от root из этой папки:
#   bash setup.sh [--domain play.example.com] [--ssh-key /путь/ключ.pub]
# Ставит Java 17, MariaDB (только 127.0.0.1), Caddy, Python, psmisc (fuser — порт зависшего матча); заводит
# пользователя pwp с SSH-ключом, каталоги /opt/pwp, службы systemd с лимитами памяти и файрвол.
# Повторный запуск безопасен: секреты и свои правки не перезаписывает. Дальше — docs/VPS_DEPLOY.md.
# Секреты (пароль БД, API-ключ core) генерирует сам: /opt/pwp/secrets.env (root:pwp, 640) — не в git.
set -euo pipefail

ROOT=/opt/pwp
LIB=/usr/local/lib/pwp # скрипты служб и обслуживания: принадлежат root, пользователь pwp их не меняет
USER_NAME=pwp
HERE="$(cd "$(dirname "$0")" && pwd)"
DOMAIN=""
SSH_KEY=""

die() { echo "ОШИБКА: $*" >&2; exit 1; }

while [ $# -gt 0 ]; do
  case "$1" in
    --domain) DOMAIN="${2:?после --domain нужен домен}"; shift 2 ;;
    --ssh-key) SSH_KEY="${2:?после --ssh-key нужен путь к открытому ключу}"; shift 2 ;;
    *) die "неизвестный параметр: $1" ;;
  esac
done
[ "$(id -u)" -eq 0 ] || die "нужен root: sudo bash setup.sh"
if [ -n "$DOMAIN" ] && ! [[ "$DOMAIN" =~ ^[A-Za-z0-9.-]+$ ]]; then
  die "домен без http:// и без порта: $DOMAIN"
fi
[ -z "$SSH_KEY" ] || [ -s "$SSH_KEY" ] || die "нет файла ключа: $SSH_KEY"

echo "== Пакеты"
export DEBIAN_FRONTEND=noninteractive
apt-get update
apt-get install -y openjdk-17-jre-headless mariadb-server mariadb-client psmisc ufw unzip rsync curl git \
  openssh-server caddy python3 python3-venv

echo "== Пользователь и каталоги"
id "$USER_NAME" >/dev/null 2>&1 || useradd --system --create-home --home-dir "$ROOT" --shell /bin/bash "$USER_NAME"
# /opt/pwp/maps не создавать: лобби взяло бы карты оттуда раньше, чем из lobby/maps
mkdir -p "$ROOT"/{core,backups,staging,db,bots,pwp-scheduler,anticheat-screenshots} \
  "$ROOT"/lobby/{mods,config,maps} "$ROOT"/PWP-Server/match_template/{mods,config}
chown -R "$USER_NAME:$USER_NAME" "$ROOT"
chmod 750 "$ROOT"

echo "== SSH-ключ для пользователя $USER_NAME"
key_src="$SSH_KEY"
if [ -z "$key_src" ]; then
  candidates=()
  if [ -n "${SUDO_USER:-}" ] && [ "$SUDO_USER" != root ]; then
    candidates+=("$(getent passwd "$SUDO_USER" | cut -d: -f6)/.ssh/authorized_keys")
  fi
  candidates+=(/root/.ssh/authorized_keys)
  for f in "${candidates[@]}"; do
    if [ -s "$f" ]; then
      key_src="$f"
      break
    fi
  done
fi
if [ -n "$key_src" ]; then
  install -d -m 700 -o "$USER_NAME" -g "$USER_NAME" "$ROOT/.ssh"
  keys="$ROOT/.ssh/authorized_keys"
  touch "$keys"
  while IFS= read -r line || [ -n "$line" ]; do
    line="${line%$'\r'}"
    case "$line" in '' | \#*) continue ;; esac
    # образы облаков дописывают к ключу root запрет входа (command="echo 'Please login as …'") — берём только ключ
    if [[ "$line" == *command=* ]]; then
      line="$(grep -oE '(ssh-(ed25519|rsa)|ecdsa-sha2-[a-z0-9-]+|sk-[a-z0-9@.-]+) .*' <<<"$line" || true)"
      [ -n "$line" ] || continue
    fi
    grep -qxF -- "$line" "$keys" || printf '%s\n' "$line" >>"$keys"
  done <"$key_src"
  chown "$USER_NAME:$USER_NAME" "$keys"
  chmod 600 "$keys"
  echo "   ключи из $key_src"
else
  echo "   ВНИМАНИЕ: ключ не найден — upload.ps1 не войдёт. Повторите: bash setup.sh --ssh-key <файл.pub>"
fi

echo "== Секреты (один раз)"
SECRETS="$ROOT/secrets.env"
if [ ! -f "$SECRETS" ]; then
  (
    umask 077
    {
      echo "PWP_DB_PASSWORD=$(head -c 24 /dev/urandom | base64 | tr -d '/+=\n')"
      echo "PWP_CORE_KEY=$(head -c 32 /dev/urandom | base64 | tr -d '/+=\n')"
    } >"$SECRETS"
  )
fi
chown root:"$USER_NAME" "$SECRETS"
chmod 640 "$SECRETS"
# не «source»: каталог принадлежит pwp, а этот скрипт идёт от root
PWP_DB_PASSWORD="$(sed -n 's/^PWP_DB_PASSWORD=//p' "$SECRETS")"
[[ "$PWP_DB_PASSWORD" =~ ^[A-Za-z0-9]+$ ]] || die "в $SECRETS нет годного PWP_DB_PASSWORD"

echo "== MariaDB (только 127.0.0.1)"
cnf=/etc/mysql/mariadb.conf.d/90-pwp.cnf
dropin=/etc/systemd/system/mariadb.service.d/pwp.conf
before="$(cat "$cnf" "$dropin" 2>/dev/null || true)"
printf '[mysqld]\nbind-address = 127.0.0.1\n' >"$cnf"
install -d /etc/systemd/system/mariadb.service.d
printf '[Service]\nOOMScoreAdjust=-500\n' >"$dropin"
systemctl daemon-reload
systemctl enable mariadb
# перезапуск — только если настройки изменились: повторный setup.sh не должен рвать соединения core
if [ "$(cat "$cnf" "$dropin")" != "$before" ]; then
  systemctl restart mariadb
else
  systemctl start mariadb
fi
mysql -uroot <<SQL
CREATE DATABASE IF NOT EXISTS pwp_core CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER IF NOT EXISTS 'pwp'@'localhost' IDENTIFIED BY '${PWP_DB_PASSWORD}';
ALTER USER 'pwp'@'localhost' IDENTIFIED BY '${PWP_DB_PASSWORD}';
GRANT ALL PRIVILEGES ON pwp_core.* TO 'pwp'@'localhost';
FLUSH PRIVILEGES;
SQL

echo "== Скрипты и службы"
install -d -m 755 "$LIB"
for s in lobby-start.sh lobby-stop.sh wait-core.sh backup.sh configure.sh init-db.sh db-manifest.sh restore-check.sh \
  healthcheck.sh; do
  install -m 755 "$HERE/$s" "$LIB/$s"
done
for u in pwp-core.service pwp-lobby.service pwp-lobby.socket pwp-backup.service pwp-backup.timer \
  pwp-bots.service pwp-scheduler.service pwp-health.service pwp-health.timer; do
  install -m 644 "$HERE/$u" "/etc/systemd/system/$u"
done

# Лимит памяти лобби вместе со всеми матчами (docs/HOSTING_PLAN.md, «Раскладка памяти»). Свои правки —
# `systemctl edit pwp-lobby`: override.conf применяется после этого файла и перекрывает его.
mem_gb="$(awk '/^MemTotal:/ {printf "%d", $2 / 1024 / 1024 + 0.5}' /proc/meminfo)"
if [ "$mem_gb" -ge 56 ]; then
  lobby_max=48G
elif [ "$mem_gb" -ge 28 ]; then
  lobby_max=22G
else
  lobby_max="$((mem_gb > 10 ? mem_gb - 6 : 4))G"
  echo "   ВНИМАНИЕ: памяти ${mem_gb} ГБ — по плану нужно от 32 ГБ"
fi
install -d /etc/systemd/system/pwp-lobby.service.d
printf '[Service]\nMemoryMax=%s\n' "$lobby_max" >/etc/systemd/system/pwp-lobby.service.d/memory.conf
echo "   памяти ${mem_gb} ГБ, лобби с матчами — не больше ${lobby_max}"

# окружение ботов; пакеты ставит выкладка (upload.ps1), когда появится bots/requirements.txt
[ -x "$ROOT/venv/bin/python" ] || (cd "$ROOT" && runuser -u "$USER_NAME" -- python3 -m venv "$ROOT/venv")

systemctl daemon-reload
# пока файлов нет, службы не стартуют (ConditionPathExists) и не крутятся в перезапусках
systemctl enable pwp-core pwp-lobby pwp-bots pwp-scheduler pwp-backup.timer pwp-health.timer
# проверка раз в минуту; сообщения в Telegram — когда configure.sh запишет /etc/pwp/health.env
systemctl start pwp-backup.timer pwp-health.timer

echo "== Файрвол"
# лобби 25565, матчи 25566–25575, голос (UDP) 24454–24470, сайт 80/443, SSH.
# core (8080), БД (3306) и RCON (35575) наружу НЕ открыты.
ufw allow OpenSSH
ufw allow 80/tcp
ufw allow 443/tcp
ufw allow 25565:25575/tcp
ufw allow 24454:24470/udp
ufw --force enable

echo "== Caddy (HTTPS → 127.0.0.1:8080)"
install -m 644 "$HERE/Caddyfile.example" "$LIB/Caddyfile.example"
if [ -n "$DOMAIN" ]; then
  caddyfile=/etc/caddy/Caddyfile
  if grep -q '^# pwp-vps' "$caddyfile" 2>/dev/null && grep -qF "$DOMAIN {" "$caddyfile"; then
    echo "   $caddyfile уже настроен на $DOMAIN — не трогаю"
  else
    [ -f "$caddyfile" ] && cp "$caddyfile" "$caddyfile.bak-$(date +%Y%m%d_%H%M%S)"
    sed "s/pwp\.example\.com/$DOMAIN/g" "$LIB/Caddyfile.example" >"$caddyfile"
    caddy validate --config "$caddyfile" --adapter caddyfile
    systemctl enable caddy
    systemctl restart caddy
    echo "   $caddyfile: $DOMAIN (сертификат Caddy получит сам, когда A-запись укажет на этот сервер)"
  fi
else
  echo "   домен не задан — повторите с --domain, образец: $LIB/Caddyfile.example"
fi

echo
echo "Готово. Дальше — docs/VPS_DEPLOY.md: Forge, файлы с ПК, configure.sh, init-db.sh."
