import asyncio, subprocess, os, time
from pathlib import Path
import config
from shared_state import SharedState
import logging, sys
log = logging.getLogger(__name__)

PWP_ROOT = Path(__file__).parent.parent.resolve()

async def ensure_infrastructure():
    log.info("[PWP] Проверка инфраструктуры...")
    if os.name != "nt":
        # Linux (VPS): MySQL, core и Caddy — службы systemd (tools/vps), запускать их отсюда нельзя.
        # Ждём core, чтобы первые запросы ботов не падали сразу после рестарта всего набора служб.
        for _ in range(90):
            if await _check_health("http://127.0.0.1:8080/api/v1/health"):
                return
            await asyncio.sleep(1)
        log.warning("[PWP] Core Service не ответил за 90 сек — боты стартуют без него и повторят запросы позже")
        return

    if not await _check_port(3306):
        log.info("[PWP] MySQL не запущен. Запускаю...")
        subprocess.Popen("C:\\xampp\\mysql\\bin\\mysqld.exe", shell=True)
        for _ in range(15):
            await asyncio.sleep(1)
            if await _check_port(3306):
                log.info("[PWP] MySQL запущен")
                break
        else:
            log.warning("[PWP] MySQL не запустился за 15 сек")

    if not await _check_health("http://127.0.0.1:8080/api/v1/health"):
        log.info("[PWP] Core Service не запущен. Запускаю...")
        _kill_port(8080)
        core_jar = PWP_ROOT / "core-service" / "build" / "libs" / "core-service-1.0.0.jar"
        subprocess.Popen(
            f'start "PWP Core Service" /MIN java -Xmx512M -Xms128M -jar "{core_jar}"',
            shell=True,
            cwd=str(PWP_ROOT / "core-service"),
        )
        for _ in range(30):
            await asyncio.sleep(1)
            if await _check_health("http://127.0.0.1:8080/api/v1/health"):
                log.info("[PWP] Core Service запущен")
                break
        else:
            log.warning("[PWP] Core Service не запустился за 30 сек")

    if not await _check_port(443):
        log.info("[PWP] Caddy не запущен. Запускаю...")
        caddy = os.path.expandvars(
            "%USERPROFILE%\\AppData\\Local\\Microsoft\\WinGet\\Packages\\"
            "CaddyServer.Caddy_Microsoft.Winget.Source_8wekyb3d8bbwe\\caddy.exe"
        )
        subprocess.Popen(
            f'start "PWP Caddy" /MIN "{caddy}" run --config "{PWP_ROOT / "Caddyfile"}"',
            shell=True,
        )
        for _ in range(10):
            await asyncio.sleep(1)
            if await _check_port(443):
                log.info("[PWP] Caddy запущен")
                break
        else:
            log.warning("[PWP] Caddy не запустился за 10 сек")

async def _check_port(port: int) -> bool:
    try:
        _, writer = await asyncio.wait_for(
            asyncio.open_connection("127.0.0.1", port), timeout=1
        )
        writer.close()
        return True
    except Exception:
        return False

async def _check_health(url: str) -> bool:
    try:
        import urllib.request
        req = urllib.request.Request(url, method="GET")
        with urllib.request.urlopen(req, timeout=2) as r:
            return r.status == 200
    except Exception:
        return False

def _kill_port(port: int):
    subprocess.run(
        f'for /f "tokens=5" %a in (\'netstat -ano ^| findstr ":{port} " ^| findstr "LISTENING"\') do @taskkill /F /PID %a',
        shell=True, capture_output=True,
    )

STATUS_FILE = Path(os.environ.get("PWP_SCHEDULER_STATUS", Path(__file__).parent / "scheduler_status.json"))

async def scheduler_status_loop(shared: SharedState):
    """Статус расписания для Discord-эмбеда и TG-рассылки. Раньше SharedState никто не заполнял
    (bots/scheduler_loop.py не запускался) — уведомления «игра началась» молчали. Источник один —
    pwp-scheduler, который и управляет сервером. Устаревший файл (>2 мин) — шедулер не работает."""
    import json, time
    last_mtime = None
    while True:
        try:
            if STATUS_FILE.exists():
                mtime = STATUS_FILE.stat().st_mtime
                if time.time() - mtime > 120:
                    await shared.set_status({})
                elif mtime != last_mtime:
                    await shared.set_status(json.loads(STATUS_FILE.read_text(encoding="utf-8")))
                    last_mtime = mtime
        except Exception as e:
            log.warning("[run] scheduler_status.json: %s", e)
        await asyncio.sleep(5)

RETRY_MIN_SECONDS = 5
RETRY_MAX_SECONDS = 300
BAD_TOKEN_RETRY_SECONDS = 900  # неверный токен сам не исправится — не долбим API, но и не падаем
STABLE_SECONDS = 600  # бот проработал столько — следующий сбой считаем новым, пауза снова короткая


async def run_forever(name, start, fatal_types=(), sleep=asyncio.sleep, clock=time.monotonic):
    """Держать бота живым: падение одного не роняет другого и весь процесс (systemd не упрётся в StartLimitBurst).
    Повтор с растущей паузой; ошибка из fatal_types (неверный токен) — пауза подольше."""
    delay = RETRY_MIN_SECONDS
    while True:
        started = clock()
        try:
            await start()
            log.warning("[run] %s: бот остановился без ошибки — перезапуск", name)
        except asyncio.CancelledError:
            raise
        except Exception as e:
            if clock() - started > STABLE_SECONDS:
                delay = RETRY_MIN_SECONDS
            if fatal_types and isinstance(e, fatal_types):
                log.error("[run] %s: неверный токен или доступ (%s) — повтор через %d с", name,
                          type(e).__name__, BAD_TOKEN_RETRY_SECONDS)
                await sleep(BAD_TOKEN_RETRY_SECONDS)
                continue
            log.exception("[run] %s упал — повтор через %d с", name, delay)
        await sleep(delay)
        delay = min(delay * 2, RETRY_MAX_SECONDS)


async def main():
    await ensure_infrastructure()

    shared = SharedState()
    tasks = [scheduler_status_loop(shared)]

    if config.DISCORD_TOKEN:
        import discord_bot
        import discord
        tasks.append(run_forever("Discord", lambda: discord_bot.start(shared),
                                 (discord.LoginFailure, discord.PrivilegedIntentsRequired)))

    if config.TELEGRAM_TOKEN:
        import telegram_bot
        from telegram.error import InvalidToken
        tasks.append(run_forever("Telegram", lambda: telegram_bot.start(shared), (InvalidToken,)))

    if len(tasks) == 1:
        log.error("No tokens set. Add TELEGRAM_TOKEN and/or DISCORD_TOKEN to .env")
        return

    await asyncio.gather(*tasks)

if __name__ == "__main__":
    logging.basicConfig(
        level=logging.INFO,
        format="%(asctime)s %(levelname)s %(name)s: %(message)s",
        stream=sys.stdout,
    )
    # httpx на INFO пишет каждый запрос с полным URL, а у Telegram токен — в пути (/bot<токен>/getUpdates)
    for noisy in ("httpx", "httpcore"):
        logging.getLogger(noisy).setLevel(logging.WARNING)
    asyncio.run(main())
