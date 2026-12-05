#!/usr/bin/env bash
# Манифест файлов лаунчера в БД (таблица file_manifests, по ней же сверяет файлы античит). Файл делает
# Pwpfiles/gen.ps1. Повторять после каждого обновления Pwpfiles на сервере:
#   bash /usr/local/lib/pwp/db-manifest.sh [путь к manifest_seed.sql]
set -euo pipefail

ROOT="${PWP_ROOT:-/opt/pwp}"
if [ -n "${PWP_MYSQL:-}" ]; then
  SQL_CMD="$PWP_MYSQL"
else
  [ "$(id -u)" -eq 0 ] || { echo "нужен root" >&2; exit 1; }
  MYSQL_PWD="$(sed -n 's/^PWP_DB_PASSWORD=//p' "$ROOT/secrets.env")"
  export MYSQL_PWD
  SQL_CMD="runuser -u pwp -- mysql -upwp"
fi

file="${1:-$ROOT/Pwpfiles/manifest_seed.sql}"
[ -f "$file" ] || { echo "нет $file — склонируйте Pwpfiles (docs/VPS_DEPLOY.md)" >&2; exit 1; }

# gen.ps1 пишет UTF-8 с BOM — клиент БД споткнулся бы на первой строке
# shellcheck disable=SC2086
sed '1s/^\xEF\xBB\xBF//' "$file" | $SQL_CMD --default-character-set=utf8mb4 pwp_core
# shellcheck disable=SC2086
rows="$($SQL_CMD -N -B pwp_core -e "SELECT COUNT(*) FROM file_manifests" | tr -d '\r')"
[ "$rows" -gt 0 ] || { echo "манифест пуст" >&2; exit 1; }
echo "манифест: $rows файлов"
