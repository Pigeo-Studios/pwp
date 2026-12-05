#!/usr/bin/env bash
# Перед стартом лобби: authlib-injector читает метаданные у core в первые секунды JVM и без него не запустится,
# а служба pwp-core «запущена» раньше, чем начинает слушать порт.
set -u

url="${PWP_CORE_URL:-http://127.0.0.1:8080}/api/v1/health"
for ((i = 0; i < 90; i++)); do
  curl -s -o /dev/null --max-time 2 "$url" && exit 0
  sleep 1
done
echo "core не отвечает ($url) — лобби не запускаю; смотрите journalctl -u pwp-core" >&2
exit 1
