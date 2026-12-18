import json, os, socket, subprocess, sys, time
from datetime import datetime, timedelta, timezone
from pathlib import Path
from urllib.request import Request, urlopen

BASE = Path(__file__).parent.resolve()
CONFIG_FILE = BASE / "config.json"
MSK = timedelta(hours=3)


# ── helpers ──

def msk_now():
    return datetime.now(timezone.utc) + MSK


# Режим вечера: каждый день одно окно (по умолчанию 19:00–23:00 МСК, в пятницу и выходные — до 01:00).
EVENING_DEFAULT = {"start": "19:00", "end": "23:00", "weekend_end": "01:00"}
DAYS = ["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"]


def evening_schedule(ev):
    ev = {**EVENING_DEFAULT, **(ev or {})}
    out = {}
    for d in DAYS:
        end = ev["weekend_end"] if d in ("friday", "saturday", "sunday") else ev["end"]
        out[d] = [{"start": ev["start"], "end": end}]
    return out


def load_config():
    """config.json (не в git) поверх значений по умолчанию; ключ API — из окружения PWP_CORE_KEY."""
    cfg = json.loads(CONFIG_FILE.read_text(encoding="utf-8"))
    cfg.setdefault("core_api_url", "http://127.0.0.1:8080")
    env_key = os.environ.get("PWP_CORE_KEY")
    if env_key:
        cfg["core_api_key"] = env_key
    # Пути — относительно репозитория, если не заданы: боты читают scheduler_status.json из bots/
    cfg.setdefault("status_dir", str(BASE.parent / "bots"))
    mode = cfg.get("mode", "schedule")
    if mode == "evening":
        cfg["schedule"] = evening_schedule(cfg.get("evening"))
    elif mode == "always":
        cfg["schedule"] = {d: [{"start": "00:00", "end": "00:00"}] for d in DAYS}
    cfg.setdefault("schedule", {})
    return cfg


def parse_time(tstr, base):
    h, m = map(int, tstr.split(":"))
    return base.replace(hour=h, minute=m, second=0, microsecond=0)


def fmt_duration(d):
    if d is None:
        return "—"
    total = int(d.total_seconds())
    if total < 0:
        return "—"
    h = total // 3600
    m = (total % 3600) // 60
    if h > 0:
        return f"{h}ч {m}мин"
    return f"{m}мин"


# ── server control ──

START_RETRY_SECONDS = 360  # Forge грузится минутами: повтор запуска не раньше 6 мин после прошлой попытки
START_HANG_SECONDS = 1200  # процесс/окно живы, а порт так и не открылся за 20 мин — считаем зависшим
STOP_TIMEOUT_SECONDS = 120  # после мягкой остановки (soft_stop_command) ждём столько, потом — жёсткая
STOP_REPEAT_SECONDS = 30  # жёсткую остановку повторяем не чаще
STOP_MAX_DELAY_SECONDS = 7200  # окно закрылось, а игроки ещё в игре — ждём не дольше 2 ч
SERVER_WINDOW = "PWP Minecraft Server"  # заголовок окна сервера на Windows (start_command: start "…")

_start_proc = None  # процесс start_command последнего запуска


def launch_alive():
    """Процесс start_command ещё работает (на Windows `start` возвращается сразу — тогда смотрим окно)."""
    return _start_proc is not None and _start_proc.poll() is None


def server_window_alive():
    """Окно сервера открыто (Windows): сервер ещё грузится или его перезапускает run_loop — не убивать."""
    if os.name != "nt":
        return False
    try:
        r = subprocess.run(
            f'tasklist /fi "WINDOWTITLE eq {SERVER_WINDOW}*" /fo csv /nh',
            shell=True, timeout=5, capture_output=True, text=True, errors="replace",
        )
        # строки задач в CSV начинаются с кавычки; «задач нет» — сообщение без кавычек
        return any(line.startswith('"') for line in r.stdout.splitlines())
    except Exception as e:
        print(f"[SCHEDULER] tasklist failed: {e}", file=sys.stderr)
        return False

def is_server_process_alive():
    if os.name != "nt":  # Linux (VPS): netstat/findstr нет — стучимся в порт лобби
        try:
            with socket.create_connection(("127.0.0.1", 25565), timeout=2):
                return True
        except OSError:
            return False
    try:
        r = subprocess.run(
            'netstat -ano 2>nul | findstr ":25565 " | findstr "LISTENING" >nul 2>&1',
            shell=True, timeout=5,
        )
        return r.returncode == 0
    except Exception as e:
        print(f"[SCHEDULER] netstat failed: {e}", file=sys.stderr)
        return False


def _kill_launch():
    """Прошлый запуск завис (порт так и не открылся): снять его группу процессов, чтобы не было двух серверов.
    На Windows окно сервера снимает taskkill ниже."""
    if not launch_alive() or os.name == "nt":
        return
    try:
        os.killpg(_start_proc.pid, 9)
        _start_proc.wait(timeout=10)
    except Exception as e:
        print(f"[SCHEDULER] kill previous start failed: {e}", file=sys.stderr)


def start_server(cfg):
    global _start_proc
    _kill_launch()
    if os.name == "nt":
        subprocess.run(
            'taskkill /f /fi "WINDOWTITLE eq PWP Minecraft Server" 2>nul',
            shell=True, timeout=5, capture_output=True,
        )
    cmd = cfg.get("start_command")
    if not cmd:
        print("[SCHEDULER] start_command не задан в config.json — запуск пропущен", file=sys.stderr)
        return
    print(f"[SCHEDULER] Starting: {_cmd_name(cmd)}")
    # своя группа процессов (Linux): зависший запуск снимается целиком, вместе с java
    _start_proc = subprocess.Popen(cmd, shell=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                                   start_new_session=(os.name != "nt"))


def _cmd_name(cmd):
    """Только имя программы: в аргументах команды бывает пароль RCON (mcrcon -p …), а вывод идёт в лог службы."""
    parts = str(cmd).split()
    return (parts[0] + " …") if parts else "?"


def soft_stop_server(cfg):
    """Мягкая остановка (soft_stop_command: «stop» в консоль/RCON сервера). False — команды нет, сразу жёсткая."""
    cmd = cfg.get("soft_stop_command")
    if not cmd:
        return False
    print(f"[SCHEDULER] Soft stop: {_cmd_name(cmd)}")
    try:
        subprocess.run(cmd, shell=True, timeout=30)
    except Exception as e:
        print(f"[SCHEDULER] soft stop failed: {e}", file=sys.stderr)
    return True


def stop_server(cfg):
    cmd = cfg.get("stop_command")
    if not cmd:
        print("[SCHEDULER] stop_command не задан в config.json — остановка пропущена", file=sys.stderr)
        return
    print(f"[SCHEDULER] Stopping: {_cmd_name(cmd)}")
    try:
        subprocess.run(cmd, shell=True, timeout=10)
    except Exception as e:
        print(f"[SCHEDULER] stop failed: {e}", file=sys.stderr)


def get_online_count(cfg):
    try:
        api = cfg["core_api_url"]
        req = Request(
            f"{api}/api/v1/network/status",
            headers={"Authorization": f"Bearer {cfg.get('core_api_key', '')}"},
        )
        with urlopen(req, timeout=3) as r:
            data = json.loads(r.read())
        return data.get("data", {}).get("online", 0)
    except Exception as e:
        print(f"[SCHEDULER] online check failed: {e}", file=sys.stderr)
        return 0


# ── schedule logic ──

def get_slots(day_name, schedule):
    return schedule.get(day_name, [])


def get_current_session(now, schedule):
    today = now.strftime("%A").lower()
    yesterday = (now - timedelta(days=1)).strftime("%A").lower()

    for day in (yesterday, today):
        for slot in get_slots(day, schedule):
            offset = 0 if day == today else -1
            start = parse_time(slot["start"], now + timedelta(days=offset))
            end = parse_time(slot["end"], start)
            if end <= start:
                end += timedelta(days=1)
            if start <= now < end:
                return True, start, end

    return False, None, None


def get_next_session(now, schedule):
    today = now.strftime("%A").lower()

    for slot in get_slots(today, schedule):
        start = parse_time(slot["start"], now)
        end = parse_time(slot["end"], start)
        if end <= start:
            end += timedelta(days=1)
        if start > now:
            return start, end

    for day_offset in range(1, 8):
        day = (now + timedelta(days=day_offset)).strftime("%A").lower()
        for slot in get_slots(day, schedule):
            start = parse_time(slot["start"], now + timedelta(days=day_offset))
            end = parse_time(slot["end"], start)
            if end <= start:
                end += timedelta(days=1)
            return start, end

    return None, None


def format_today(slots, now):
    if not slots:
        return ""
    today_name = now.strftime("%A")
    parts = [f"{s['start']} — {s['end']}" for s in slots]
    return f"\U0001f4c6 {today_name}: {', '.join(parts)}"


def format_next(start, end, now):
    if start is None:
        return ""
    today = now.date()
    if start.date() == today:
        prefix = "Сегодня"
    elif start.date() == today + timedelta(days=1):
        prefix = "Завтра"
    else:
        prefix = start.strftime("%d.%m")
    return f"{prefix} ({start.strftime('%H:%M')} — {end.strftime('%H:%M')})"


# ── main loop ──

def main():
    cfg = load_config()
    status_dir = Path(cfg["status_dir"])
    if not status_dir.is_absolute():
        status_dir = (BASE / status_dir).resolve()
    status_file = status_dir / "scheduler_status.json"
    interval = cfg.get("check_interval", 5)

    print(f"[SCHEDULER] Started. Mode: {cfg.get('mode', 'schedule')}, check interval: {interval}s")

    last_state = None
    start_attempt_time = None
    start_wait_noted = False  # «сервер ещё грузится» уже в логе
    stop_attempt_time = None
    stop_wait_since = None  # окно закрылось, сервер жив — с этого момента
    hard_stop_at = None  # жёсткая остановка — не раньше (после мягкой)
    online = None

    while True:
        try:
            now = msk_now()
            schedule = cfg["schedule"]

            in_session, sess_start, sess_end = get_current_session(now, schedule)
            server_alive = is_server_process_alive()

            if in_session:
                next_start, next_end = sess_start, sess_end
            else:
                next_start, next_end = get_next_session(now, schedule)

            state = None
            title = ""
            desc = ""
            session_id = ""
            has_current = False
            pct = 0
            bar = ""
            ping_warmup = False
            ping_start = False
            ping_online = False

            if in_session:
                session_id = sess_start.strftime("%Y%m%d_%H%M")
                has_current = True

                stop_wait_since = hard_stop_at = None
                if not server_alive:
                    # процесс/окно живы, а порт ещё закрыт — Forge грузится (или run_loop перезапускает): не убивать
                    loading = launch_alive() or server_window_alive()
                    if last_state != "STARTING" or start_attempt_time is None:
                        if loading:
                            print("[SCHEDULER] Сервер уже запущен и грузится — жду порт")
                        else:
                            start_server(cfg)
                        start_attempt_time = now
                        start_wait_noted = False
                    elif (now - start_attempt_time).total_seconds() > START_RETRY_SECONDS:
                        waited = (now - start_attempt_time).total_seconds()
                        if loading and waited < START_HANG_SECONDS:
                            if not start_wait_noted:
                                print(f"[SCHEDULER] Порт закрыт {int(waited)} с, процесс жив — жду, не перезапускаю")
                                start_wait_noted = True
                        else:
                            if loading:
                                print(f"[SCHEDULER] Порт закрыт {int(waited)} с — сервер завис, перезапуск")
                            start_server(cfg)
                            start_attempt_time = now
                            start_wait_noted = False

                    state = "STARTING"
                    title = "\U0001f7e1 Статус: ЗАПУСК..."
                    desc = "Сервер запускается..."
                    ping_start = True

                else:
                    state = "ACTIVE"
                    total = sess_end - sess_start
                    elapsed = now - sess_start
                    pct = min(int(elapsed.total_seconds() / total.total_seconds() * 100), 99)
                    bar_blocks = pct // 10
                    bar = "\u2588" * bar_blocks + "\u2591" * (10 - bar_blocks)
                    online = get_online_count(cfg)
                    title = "\U0001f7e2 Статус: СЕССИЯ АКТИВНА"
                    desc = (
                        f"\U0001f465 Онлайн: {online}\n"
                        f"\u23f1 {fmt_duration(elapsed)} / {fmt_duration(total)}\n"
                        f"\u23f3 До конца: {fmt_duration(sess_end - now)}"
                    )
                    ping_online = True

            else:
                # без stop_command сервер живёт сам (VPS, круглосуточно): вне окна — обычное ожидание
                if server_alive and cfg.get("stop_command"):
                    if stop_wait_since is None:
                        stop_wait_since = now
                    waited = (now - stop_wait_since).total_seconds()
                    online = get_online_count(cfg) if hard_stop_at is None else 0
                    if online and waited < STOP_MAX_DELAY_SECONDS:
                        # игроки ещё в бою — не рвём матч, ждём, пока выйдут (не дольше STOP_MAX_DELAY_SECONDS)
                        state = "OVERTIME"
                        title = "\U0001f7e2 Статус: ДОИГРЫВАЕМ"
                        desc = f"\U0001f465 Онлайн: {online}\nСервер остановится, когда все выйдут"
                    else:
                        if hard_stop_at is None:
                            # сначала мягко (сохранение мира); без soft_stop_command — сразу жёстко, как раньше
                            soft = soft_stop_server(cfg)
                            hard_stop_at = now + timedelta(seconds=STOP_TIMEOUT_SECONDS if soft else 0)
                            stop_attempt_time = None
                        if now >= hard_stop_at and (
                            stop_attempt_time is None
                            or (now - stop_attempt_time).total_seconds() > STOP_REPEAT_SECONDS
                        ):
                            stop_server(cfg)
                            stop_attempt_time = now

                        state = "STOPPING"
                        title = "\U0001f534 Статус: ОСТАНОВКА..."
                        desc = "Сервер останавливается..."

                else:
                    stop_wait_since = hard_stop_at = None
                    if next_start:
                        time_left = next_start - now
                        if time_left.total_seconds() <= 3600:
                            state = "WARMUP"
                            title = "\U0001f7e1 Статус: СКОРО СТАРТ"
                            desc = f"До старта: {fmt_duration(time_left)}"
                            ping_warmup = True
                        else:
                            state = "IDLE"
                            title = "\U0001f534 Статус: ОЖИДАНИЕ"
                            desc = ""
                    else:
                        state = "IDLE"
                        title = "\U0001f534 Статус: ОЖИДАНИЕ"
                        desc = "Нет запланированных игр"

            status = {
                "state": state,
                "session_id": session_id,
                "title": title,
                "description": desc,
                "next_game": format_next(next_start, next_end, now),
                "has_current_session": has_current,
                "schedule_today": format_today(
                    get_slots(now.strftime("%A").lower(), schedule), now
                ),
                "progress_pct": pct,
                "progress_bar": bar,
                "updated_at": now.strftime("%H:%M"),
                "ping_warmup": ping_warmup,
                "ping_start": ping_start,
                "ping_online": ping_online,
            }

            status_file.parent.mkdir(parents=True, exist_ok=True)
            tmp = status_file.with_suffix(".tmp")
            tmp.write_text(json.dumps(status, indent=2, ensure_ascii=False), encoding="utf-8")
            tmp.replace(status_file)  # атомарно: боты читают файл раз в 5 с

            if state != last_state:
                print(
                    f"[SCHEDULER] {now.strftime('%H:%M:%S')} {state}"
                    + (f" | online={online}" if state in ("ACTIVE", "OVERTIME") else "")
                )
                last_state = state

        except Exception as e:
            print(f"[SCHEDULER] Error: {e}", file=sys.stderr)

        time.sleep(interval)


if __name__ == "__main__":
    main()
