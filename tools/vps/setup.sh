#!/usr/bin/env bash
# Первичная настройка VPS под PWP (Ubuntu 22.04/24.04 или Debian 12). Запуск: sudo bash setup.sh
# Ставит Java 17, MariaDB, psmisc (fuser — освобождение порта зависшего матча), заводит пользователя pwp,
# каталоги /opt/pwp/{core,lobby,PWP-Server/match_template,backups}, службы systemd и файрвол.
# Секреты (пароль БД, API-ключ core) скрипт генерирует сам и кладёт в /opt/pwp/secrets.env (chmod 600) — не в git.
set -euo pipefail

ROOT=/opt/pwp
USER_NAME=pwp

apt-get update
apt-get install -y openjdk-17-jre-headless mariadb-server psmisc ufw unzip rsync curl
id "$USER_NAME" >/dev/null 2>&1 || useradd --system --create-home --home-dir "$ROOT" --shell /bin/bash "$USER_NAME"
mkdir -p "$ROOT"/{core,lobby,PWP-Server/match_template,backups}

# --- секреты: один раз, повторный запуск не перезаписывает ---
SECRETS="$ROOT/secrets.env"
if [ ! -f "$SECRETS" ]; then
  umask 077
  {
    echo "PWP_DB_PASSWORD=$(head -c 24 /dev/urandom | base64 | tr -d '/+=')"
    echo "PWP_CORE_KEY=$(head -c 32 /dev/urandom | base64 | tr -d '/+=')"
  } > "$SECRETS"
fi
# shellcheck disable=SC1090
. "$SECRETS"

# --- БД: только localhost ---
sed -i 's/^bind-address.*/bind-address = 127.0.0.1/' /etc/mysql/mariadb.conf.d/50-server.cnf || true
systemctl enable --now mariadb
mysql -uroot <<SQL
CREATE DATABASE IF NOT EXISTS pwp_core CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER IF NOT EXISTS 'pwp'@'localhost' IDENTIFIED BY '${PWP_DB_PASSWORD}';
ALTER USER 'pwp'@'localhost' IDENTIFIED BY '${PWP_DB_PASSWORD}';
GRANT ALL PRIVILEGES ON pwp_core.* TO 'pwp'@'localhost';
FLUSH PRIVILEGES;
SQL

# --- службы ---
install -m 644 "$(dirname "$0")/pwp-core.service" /etc/systemd/system/pwp-core.service
install -m 644 "$(dirname "$0")/pwp-lobby.service" /etc/systemd/system/pwp-lobby.service
install -m 644 "$(dirname "$0")/pwp-backup.service" /etc/systemd/system/pwp-backup.service
install -m 644 "$(dirname "$0")/pwp-backup.timer" /etc/systemd/system/pwp-backup.timer
systemctl daemon-reload
systemctl enable pwp-core pwp-lobby pwp-backup.timer

# --- файрвол: лобби 25565, матчи 25566–25575, голос (UDP) 24454–24470, SSH. core (8080) наружу НЕ открыт:
#     сайт и лаунчер — через обратный прокси (nginx/Caddy) с HTTPS, если нужен публичный API.
ufw allow OpenSSH
ufw allow 25565:25575/tcp
ufw allow 24454:24470/udp
ufw --force enable

chown -R "$USER_NAME:$USER_NAME" "$ROOT"
echo "Готово. Дальше — docs/VPS_DEPLOY.md, шаг «Файлы»."
