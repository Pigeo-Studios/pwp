#!/usr/bin/env bash
# Дамп БД pwp_core в /opt/pwp/backups (служба pwp-backup, каждые 6 ч), хранится 14 дней.
# Старые копии удаляются только после удачного нового дампа.
set -euo pipefail

ROOT="${PWP_ROOT:-/opt/pwp}"
DUMP="${PWP_MYSQLDUMP:-mysqldump -upwp}"
: "${PWP_DB_PASSWORD:?нет пароля БД (secrets.env)}"
export MYSQL_PWD="$PWP_DB_PASSWORD"

out="$ROOT/backups/pwp_core-$(date +%Y%m%d-%H%M).sql.gz"
tmp="$out.tmp"
trap 'rm -f "$tmp"' EXIT
umask 077
# shellcheck disable=SC2086 # в DUMP команда с параметрами
$DUMP --single-transaction --default-character-set=utf8mb4 pwp_core | gzip >"$tmp"
gzip -t "$tmp"
mv "$tmp" "$out"
find "$ROOT/backups" -maxdepth 1 -name 'pwp_core-*.sql.gz' -mtime +14 -delete
echo "дамп: $out"
