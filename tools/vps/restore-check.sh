#!/usr/bin/env bash
# Проверка восстановления: разворачивает дамп во временную БД и показывает число строк рядом с живой.
#   bash /usr/local/lib/pwp/restore-check.sh [файл.sql.gz]      (без файла — последний из /opt/pwp/backups)
# Живую pwp_core не трогает; временную pwp_restore_check_<время> создаёт и удаляет сам.
set -euo pipefail

ROOT="${PWP_ROOT:-/opt/pwp}"
# администратор БД создаёт временную базу, дамп заливает обычный пользователь (дамп — чужой для root файл)
ADMIN="${PWP_MYSQL_ADMIN:-mysql -uroot}"
if [ -n "${PWP_MYSQL:-}" ]; then
  USER_SQL="$PWP_MYSQL"
else
  [ "$(id -u)" -eq 0 ] || { echo "нужен root" >&2; exit 1; }
  MYSQL_PWD="$(sed -n 's/^PWP_DB_PASSWORD=//p' "$ROOT/secrets.env")"
  export MYSQL_PWD
  USER_SQL="runuser -u pwp -- mysql -upwp"
fi

dump="${1:-}"
if [ -z "$dump" ]; then
  # shellcheck disable=SC2012 # имена дампов без пробелов, нужна сортировка по времени
  dump="$(ls -1t "$ROOT"/backups/pwp_core-*.sql.gz 2>/dev/null | head -n 1 || true)"
fi
[ -n "$dump" ] && [ -f "$dump" ] || { echo "дамп не найден: ${dump:-в $ROOT/backups пусто}" >&2; exit 1; }
gzip -t "$dump"

db="pwp_restore_check_$(date +%s)"
# администратор входит по сокету, без пароля pwp из окружения
# shellcheck disable=SC2086 # в переменных команда с параметрами
admin() { (unset MYSQL_PWD && $ADMIN "$@"); }
# shellcheck disable=SC2086
user_sql() { $USER_SQL --default-character-set=utf8mb4 "$@"; }

admin -e "CREATE DATABASE $db CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci"
cleanup() {
  admin -e "DROP DATABASE IF EXISTS $db" || echo "не удалил временную БД $db" >&2
  admin -e "REVOKE ALL PRIVILEGES ON $db.* FROM 'pwp'@'localhost'" 2>/dev/null || true
}
trap cleanup EXIT
admin -e "GRANT ALL PRIVILEGES ON $db.* TO 'pwp'@'localhost'"

echo "разворачиваю $dump → $db"
gzip -dc "$dump" | user_sql "$db"

tables="$(user_sql -N -B -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='$db'" | tr -d '\r')"
printf '%-22s %10s %10s\n' таблица копия сейчас
for t in players player_stats match_history kit_definitions faction_vehicles faction_divisions news; do
  copy="$(user_sql -N -B "$db" -e "SELECT COUNT(*) FROM $t" 2>/dev/null | tr -d '\r' || echo нет)"
  live="$(user_sql -N -B pwp_core -e "SELECT COUNT(*) FROM $t" 2>/dev/null | tr -d '\r' || echo -)"
  printf '%-22s %10s %10s\n' "$t" "${copy:-нет}" "${live:--}"
done
[ "$tables" -gt 0 ] || { echo "ПРОВАЛ: в копии нет таблиц" >&2; exit 1; }
user_sql -N -B "$db" -e "SELECT 1 FROM players LIMIT 1" >/dev/null || { echo "ПРОВАЛ: нет таблицы players" >&2; exit 1; }
echo "ОК: дамп разворачивается, таблиц $tables"
