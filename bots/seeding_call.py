"""Призыв в Discord/TG, когда набралась половина игроков до боя (этап 9 беты).

Источник — публичный GET /api/v1/public/seeding core (без ключа): онлайн сети, пороги лобби и
battle = {target, half, halfway}. Правило «пора звать» (half ≤ онлайн < target) считает core
(pwp-logic SeedingGoal, то же, что «ждём N игроков» в лобби и на сайте); бот добавляет антиспам:

- не чаще раза в SEEDING_CALL_MINUTES минут (по умолчанию 30);
- после призыва — молчит, пока онлайн не упадёт ниже половины (дошли до боя и снова просели —
  повторно не зовём, пока не разошлись);
- лобби молчит (сервер закрыт) — ничего не делаем и состояние не трогаем.

Состояние (когда звали, «взведён» ли призыв) — в seeding_call_state.json рядом с ботом, свой ключ у
каждого бота: после рестарта бот не зовёт повторно.

Каналы — из config.py: DISCORD_CALL_CHANNEL_ID / TG_CALL_CHAT_ID; пусто или 0 — призыв выключен.
"""
import json
import time
from pathlib import Path

STATE = Path(__file__).parent.resolve() / "seeding_call_state.json"
DEFAULT_MINUTES = 30
POLL_SECONDS = 60


def _load(path):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return {}


def _save(path, data):
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(data), encoding="utf-8")
    tmp.replace(path)


def decide(data, state, now, min_interval_s):
    """Текст призыва или None. state — dict {"armed": bool, "last": секунды | None}; меняется на месте."""
    if not data or not data.get("available"):
        return None
    battle = data.get("battle") or {}
    try:
        online = int(data.get("online", 0))
        half = int(battle.get("half", 0))
    except (TypeError, ValueError):
        return None
    if half <= 0:
        return None
    if online < half:
        state["armed"] = True  # разошлись — следующий сбор снова можно звать
        return None
    if not battle.get("halfway"):
        return None  # порог боя набран — бой и так начнётся
    if not state.get("armed", True):
        return None
    last = state.get("last")  # None — ещё не звали
    if last is not None and now - float(last) < min_interval_s:
        return None
    state["armed"] = False
    state["last"] = now
    return format_text(data, html=bool(data.get("_html")))


def _players(n):
    a, b = abs(n) % 100, abs(n) % 10
    if 10 < a < 20:
        return f"{n} игроков"
    if b == 1:
        return f"{n} игрок"
    if 1 < b < 5:
        return f"{n} игрока"
    return f"{n} игроков"


def format_text(data, html=False):
    goal = data.get("goal") or {}
    battle = data.get("battle") or {}
    online = int(data.get("online", 0))
    target = int(battle.get("target", 0))
    need = max(0, target - online)
    b = ("<b>", "</b>") if html else ("**", "**")
    what = "до боя «Плацдарм»" if goal.get("kind") == "MICRO" else "до боя"
    line = f"Нас уже {b[0]}{online} из {target}{b[1]} — {what} не хватает {_players(need)}.\n"
    line += "Заходи: лаунчер PWP → «Играть»."
    return line


async def tick(bot_key, fetch, send, now=None, minutes=None, state_path=STATE):
    """Один опрос: fetch() -> dict | None (данные /seeding), send(text) — отправка. True — позвали."""
    now = time.time() if now is None else now
    interval = 60 * float(minutes if minutes else DEFAULT_MINUTES)
    data = await fetch()
    all_state = _load(state_path)
    state = all_state.get(bot_key) or {"armed": True, "last": None}
    text = decide(data, state, now, interval)
    all_state[bot_key] = state
    _save(state_path, all_state)
    if text is None:
        return False
    await send(text)
    return True


async def fetch_public(api_get):
    """Данные /seeding через функцию бота api_get(path) -> ответ core {success, data}."""
    resp = await api_get("/api/v1/public/seeding")
    if not resp or not resp.get("success"):
        return None
    return resp.get("data")
