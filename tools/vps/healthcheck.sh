#!/usr/bin/env bash
# Проверка сервера PWP раз в минуту (pwp-health.timer) и оповещение владельца в Telegram.
# Проверяет: службы pwp-core и pwp-lobby (и pwp-bots, если включена) запущены; core отвечает и видит БД
# (/api/v1/public/health); лобби слушает свой порт; дамп БД (backup.sh) не старше 26 ч; диск занят не больше 85 %;
# ПК владельца забирал копию БД (pull-backup.ps1 ставит метку backups/.pulled-by-pc) не позже 48 ч назад.
# Без спама: сообщение — когда плохо две проверки подряд, когда добавилась новая беда, когда снова хорошо
# (две проверки подряд) и напоминание раз в 6 ч, пока плохо. Падение с перезапуском от systemd — отдельное
# сообщение, не чаще раза в 30 мин на службу; перезапуск после штатного выхода (лобби с Restart=always после `stop`
# в консоли, код 0) — не падение: сбой ищется в журнале systemd («Failed with result», служба — в группе
# systemd-journal). Состояние — в файле (StateDirectory службы).
# Токен и чат — из /etc/pwp/health.env (пишет configure.sh из bots/config.py); в лог и в командную строку не попадают.
# Тишина на обслуживание: touch /opt/pwp/health.mute — 3 часа ни проверок, ни сообщений.
set -uo pipefail

ROOT="${PWP_ROOT:-/opt/pwp}"
STATE="${PWP_HEALTH_STATE:-${STATE_DIRECTORY:-/var/lib/pwp-health}/state}"
CORE_URL="${PWP_CORE_URL:-http://127.0.0.1:8080}"
TOKEN="${PWP_HEALTH_TG_TOKEN:-}"
CHAT="${PWP_HEALTH_TG_CHAT:-}"
BACKUP_HOURS="${PWP_HEALTH_BACKUP_HOURS:-26}"
PULL_HOURS="${PWP_HEALTH_PULL_HOURS:-48}" # 0 — не проверять копию на ПК
DISK_PCT="${PWP_HEALTH_DISK_PCT:-85}"
FAILS_TO_ALERT=2 # проверок подряд до тревоги и до «снова в порядке»: одна неудачная минута — не повод
REMIND_SEC=$((6 * 3600))
CRASH_GAP_SEC=1800
CORE_GRACE_SEC=90   # core после старта ещё не слушает порт
LOBBY_GRACE_SEC=300 # Forge с модами поднимается минуты

now="$(date +%s)"
host="${HOSTNAME:-$(uname -n)}"

mute="$ROOT/health.mute"
if [ -n "$(find "$mute" -maxdepth 0 -mmin -180 -print 2>/dev/null)" ]; then
  echo "тишина: есть $mute (моложе 3 ч) — не проверяю"
  exit 0
fi
if [ ! -f "$ROOT/core/core-service.jar" ] && [ ! -f "$ROOT/lobby/run.sh" ]; then
  echo "PWP ещё не развёрнут ($ROOT) — проверять нечего"
  exit 0
fi

# ---------------------------------------------------------------- состояние
declare -A S=()
if [ -f "$STATE" ]; then
  while IFS='=' read -r k v; do
    [ -n "$k" ] && S["$k"]="$v"
  done <"$STATE"
fi

keys=()  # короткие имена бед — сравниваются между проверками
lines=() # текст владельцу: что сломалось и чем посмотреть
problem() {
  keys+=("$1")
  lines+=("— $2")
}
notes=() # падения с перезапуском (служба уже снова работает)
declare -A pending=()

fmt_dur() { # секунды → «2 ч 5 мин»
  local s="$1"
  if [ "$s" -ge 3600 ]; then
    echo "$((s / 3600)) ч $((s % 3600 / 60)) мин"
  else
    echo "$((s / 60)) мин"
  fi
}

mtime() { # время изменения файла (секунды) или пусто
  local t
  t="$(find "$1" -maxdepth 0 -printf '%T@' 2>/dev/null)"
  echo "${t%.*}"
}

uptime_sec="$(cut -d' ' -f1 /proc/uptime 2>/dev/null)"
uptime_sec="${uptime_sec%.*}"
running_for() { # сколько секунд служба в состоянии active (много — если не понять)
  local mono
  mono="$(systemctl show -p ActiveEnterTimestampMonotonic --value "$1" 2>/dev/null)"
  if [[ "$mono" =~ ^[0-9]+$ ]] && [ "$mono" -gt 0 ] && [[ "$uptime_sec" =~ ^[0-9]+$ ]]; then
    echo $((uptime_sec - mono / 1000000))
  else
    echo 999999
  fi
}

# журнал systemd читается (root или группа systemd-journal/adm — SupplementaryGroups в pwp-health.service)
journal_ok=""
if [ "$(id -u)" = 0 ] || id -nG 2>/dev/null | grep -qwE 'systemd-journal|adm'; then
  journal_ok=1
fi

# failures_since <служба> <с, epoch>: сколько раз служба завершилась сбоем (код ≠ успех, сигнал, таймаут);
# «?» — журнал не прочитать (тогда любой перезапуск считается падением, как раньше)
failures_since() {
  local out
  if [ -z "$journal_ok" ] || ! out="$(journalctl -q --no-pager -o cat -u "$1" --since "@$2" 2>/dev/null)"; then
    echo "?"
    return
  fi
  grep -c "Failed with result" <<<"$out"
}

# check_unit <служба> <имя для человека>: 0 — запущена
check_unit() {
  local unit="$1" label="$2" st n prev fails
  st="$(systemctl is-active "$unit" 2>/dev/null)"
  # перезапуски systemd считает в NRestarts (явный start/restart обнуляет); с Restart=always сюда попадает и
  # штатный выход с кодом 0 — падением считается только сбой по журналу
  n="$(systemctl show -p NRestarts --value "$unit" 2>/dev/null)"
  if [[ "$n" =~ ^[0-9]+$ ]]; then
    prev="${S[restarts_$unit]:-}"
    if ! [[ "$prev" =~ ^[0-9]+$ ]] || [ "$n" -lt "$prev" ]; then
      S["restarts_$unit"]="$n"
      S["restartsat_$unit"]="$now"
    elif [ "$n" -gt "$prev" ]; then
      fails="$(failures_since "$unit" "${S[restartsat_$unit]:-$((now - CRASH_GAP_SEC))}")"
      if [ "$fails" = 0 ]; then
        # только штатные выходы (stop из консоли, рестарт по расписанию) — не беда, молча
        S["restarts_$unit"]="$n"
        S["restartsat_$unit"]="$now"
      elif [ $((now - ${S[crashnote_$unit]:-0})) -ge "$CRASH_GAP_SEC" ]; then
        [[ "$fails" =~ ^[0-9]+$ ]] || fails=$((n - prev))
        notes+=("— $label падал(о) и перезапущен(о) systemd: $fails раз — journalctl -u $unit -n 200")
        pending["restarts_$unit"]="$n"
        pending["restartsat_$unit"]="$now"
        pending["crashnote_$unit"]="$now"
      fi
    fi
  fi
  if [ "$st" != active ]; then
    problem "$unit" "$label не работает ($unit: ${st:-unknown}) — journalctl -u $unit -n 100"
    return 1
  fi
  return 0
}

# ---------------------------------------------------------------- проверки
if [ -f "$ROOT/core/core-service.jar" ] && check_unit pwp-core "core"; then
  if [ "$(running_for pwp-core)" -ge "$CORE_GRACE_SEC" ]; then
    if ! body="$(curl -sf --max-time 5 "$CORE_URL/api/v1/public/health")"; then
      problem core_http "core запущен, но не отвечает ($CORE_URL) — journalctl -u pwp-core -n 100"
    elif grep -Eq '"db" *: *false' <<<"$body"; then
      problem core_db "core не видит базу — systemctl status mariadb; journalctl -u pwp-core -n 100"
    fi
  fi
fi

if [ -f "$ROOT/lobby/run.sh" ] && check_unit pwp-lobby "лобби"; then
  if [ "$(running_for pwp-lobby)" -ge "$LOBBY_GRACE_SEC" ]; then
    port="${PWP_LOBBY_PORT:-$(sed -n 's/^server-port=//p' "$ROOT/lobby/server.properties" 2>/dev/null | tr -d '\r' | head -n 1)}"
    [[ "$port" =~ ^[0-9]+$ ]] || port=25565
    if ! timeout 3 bash -c "exec 3<>/dev/tcp/127.0.0.1/$port" 2>/dev/null; then
      problem lobby_port "лобби запущено, но не принимает игроков на порту $port (зависло?) — journalctl -u pwp-lobby -n 100"
    fi
  fi
fi

# боты — только если включены и настроены (без config.py служба не стартует сама: ConditionPathExists)
if [ "$(systemctl is-enabled pwp-bots 2>/dev/null)" = enabled ] && [ -f "$ROOT/bots/config.py" ]; then
  check_unit pwp-bots "боты" || true
fi

# дамп БД: без дампов отсчёт — от установки сервера (secrets.env пишет setup.sh)
installed="$(mtime "$ROOT/secrets.env")"
installed="${installed:-$now}"
newest="$(find "$ROOT/backups" -maxdepth 1 -name 'pwp_core-*.sql.gz' -printf '%T@\n' 2>/dev/null | sort -n | tail -n 1)"
newest="${newest%.*}"
ref="${newest:-$installed}"
if [ $((now - ref)) -gt $((BACKUP_HOURS * 3600)) ]; then
  if [ -n "$newest" ]; then
    problem backup "последний дамп БД — $(fmt_dur $((now - newest))) назад (норма — каждые 6 ч) — systemctl status pwp-backup; journalctl -u pwp-backup -n 50"
  else
    problem backup "дампов БД нет в $ROOT/backups — systemctl status pwp-backup.timer pwp-backup"
  fi
fi

# копия вне сервера: метку ставит pull-backup.ps1 с ПК владельца после удачного скачивания
if [ "$PULL_HOURS" -gt 0 ]; then
  pulled="$(mtime "$ROOT/backups/.pulled-by-pc")"
  ref="${pulled:-$installed}"
  if [ $((now - ref)) -gt $((PULL_HOURS * 3600)) ]; then
    if [ -n "$pulled" ]; then
      problem pull "ПК не забирал копию БД $(fmt_dur $((now - pulled))) — включён ли ПК и задача «PWP backup» (pull-backup.ps1)?"
    else
      problem pull "ПК ни разу не забирал копию БД — настройте pull-backup.ps1 (docs/VPS_DEPLOY.md, раздел 9)"
    fi
  fi
fi

# место: диск PWP и диск БД (если это разные разделы)
declare -A seen=()
for path in "$ROOT" /var/lib/mysql; do
  [ -e "$path" ] || continue
  mount="" pct=""
  read -r mount pct < <(df -P "$path" 2>/dev/null | awk 'NR == 2 { sub(/%/, "", $5); print $6, $5 }')
  [ -n "${mount:-}" ] && [ -z "${seen[$mount]:-}" ] || continue
  seen["$mount"]=1
  if [[ "$pct" =~ ^[0-9]+$ ]] && [ "$pct" -gt "$DISK_PCT" ]; then
    problem "disk:$mount" "диск $mount занят на $pct % — du -xh -d 2 $path | sort -h | tail"
  fi
done

# ---------------------------------------------------------------- отправка
send() { # send <текст>: 0 — доставлено (или оповещения не настроены, тогда только в журнал)
  local text="$1" code
  if [ -z "$TOKEN" ] || [ -z "$CHAT" ]; then
    echo "оповещение не отправлено: нет PWP_HEALTH_TG_TOKEN/PWP_HEALTH_TG_CHAT (/etc/pwp/health.env, его пишет configure.sh)"
    printf '%s\n' "$text"
    return 0
  fi
  if ! [[ "$TOKEN" =~ ^[0-9]+:[A-Za-z0-9_-]+$ ]]; then
    echo "PWP_HEALTH_TG_TOKEN не похож на токен бота — не отправляю"
    printf '%s\n' "$text"
    return 0
  fi
  # адрес с токеном — через stdin (-K -): в командной строке его видел бы любой пользователь машины
  code="$(curl -s --max-time 15 -o /dev/null -w '%{http_code}' -K - \
    --data-urlencode "chat_id=$CHAT" --data-urlencode "text=$text" \
    <<<"url = \"https://api.telegram.org/bot$TOKEN/sendMessage\"")"
  if [ "$code" = 200 ]; then
    echo "отправлено: ${text%%$'\n'*}"
    return 0
  fi
  echo "Telegram не принял сообщение (HTTP ${code:-нет ответа}) — повторю на следующей проверке" >&2
  return 1
}

status="${S[status]:-ok}"
fails="${S[fails]:-0}"
oks="${S[oks]:-0}"
since="${S[since]:-$now}"
sent="${S[sent]:-0}"
known="${S[keys]:-}"
cur="$(IFS=,; echo "${keys[*]}")"
body="$(printf '%s\n' "${lines[@]}")"
title="PWP ($host)"

if [ "${#keys[@]}" -gt 0 ]; then
  printf '%s\n' "${lines[@]}"
  fails=$((fails + 1))
  oks=0
  if [ "$status" = ok ]; then
    if [ "$fails" -ge "$FAILS_TO_ALERT" ] && send "$title: беда"$'\n'"$body"; then
      status=bad since="$now" sent="$now" known="$cur"
    fi
  else
    fresh=""
    for k in "${keys[@]}"; do
      [[ ",$known," == *",$k,"* ]] || fresh=1
    done
    if [ -n "$fresh" ]; then
      send "$title: новая беда, всё ещё плохо ($(fmt_dur $((now - since))))"$'\n'"$body" && sent="$now" known="$cur"
    elif [ $((now - sent)) -ge "$REMIND_SEC" ]; then
      send "$title: всё ещё плохо ($(fmt_dur $((now - since))))"$'\n'"$body" && sent="$now" known="$cur"
    else
      known="$cur" # что-то починилось — молча, остальное придёт в напоминании
    fi
  fi
else
  fails=0
  oks=$((oks + 1))
  if [ "$status" = bad ] && [ "$oks" -ge "$FAILS_TO_ALERT" ] \
    && send "$title: снова в порядке (было плохо $(fmt_dur $((now - since))))"; then
    status=ok known="" sent="$now"
  fi
fi

if [ "${#notes[@]}" -gt 0 ] && send "$title: служба упала и поднялась сама"$'\n'"$(printf '%s\n' "${notes[@]}")"; then
  for k in "${!pending[@]}"; do
    S["$k"]="${pending[$k]}"
  done
fi

S[status]="$status"
S[fails]="$fails"
S[oks]="$oks"
S[since]="$since"
S[sent]="$sent"
S[keys]="$known"
mkdir -p "$(dirname "$STATE")"
tmp="$STATE.tmp"
for k in "${!S[@]}"; do
  printf '%s=%s\n' "$k" "${S[$k]}"
done >"$tmp" && mv "$tmp" "$STATE"
exit 0
