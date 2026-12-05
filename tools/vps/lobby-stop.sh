#!/usr/bin/env bash
# ExecStop службы pwp-lobby: команда `stop` в консоль лобби (FIFO) и ожидание, пока сервер сохранит мир и выйдет.
# Не дождались — вернёмся, и systemd пошлёт SIGTERM (java тоже сохраняет мир), затем SIGKILL.
set -u

pid="${1:-}"
console="${PWP_CONSOLE:-/run/pwp/lobby.in}"
wait_seconds="${PWP_STOP_WAIT:-120}"

# лобби уже вышло само (stop из игры, падение) — делать нечего
[ -n "$pid" ] && kill -0 "$pid" 2>/dev/null || exit 0
if [ ! -p "$console" ]; then
  echo "нет консоли $console — останавливаю сигналом" >&2
  exit 0
fi
echo stop >"$console"
for ((i = 0; i < wait_seconds; i++)); do
  kill -0 "$pid" 2>/dev/null || exit 0
  sleep 1
done
echo "лобби не вышло за ${wait_seconds} с по команде stop — дальше сигналом" >&2
exit 0
