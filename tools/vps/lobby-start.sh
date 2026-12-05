#!/usr/bin/env bash
# Запуск лобби службой pwp-lobby. Вместо `bash run.sh`: exec, чтобы главным процессом службы была сама java —
# run.sh Forge зовёт её дочерней, и сигнал остановки получала бы только оболочка (java убивалась без сохранения).
set -euo pipefail

cd "${PWP_ROOT:-/opt/pwp}/lobby"
[ -f run.sh ] || { echo "нет run.sh: установите Forge-сервер в $(pwd) (docs/VPS_DEPLOY.md)" >&2; exit 1; }
# версию Forge берём из самого run.sh — после обновления Forge ничего менять не надо
forge_args="$(grep -oE '@libraries/[^ "]*unix_args\.txt' run.sh | head -n 1 || true)"
[ -n "$forge_args" ] || { echo "в run.sh нет @libraries/…/unix_args.txt" >&2; exit 1; }

exec java @user_jvm_args.txt "$forge_args" nogui
