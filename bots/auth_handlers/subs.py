"""Подписки на уведомления в личку (notify_subs.json рядом с ботом, в .gitignore).

Виды: `session` — сессии по расписанию (флаги шедулера: за час и при запуске), `seeding` — «сбор на бой» (тот же
призыв, что в чат, лично; не чаще раза в SEEDING_GAP_S), `news` — новые новости (те, что боты шлют в канал),
`match` — «бой начался» (лобби перебросило в матч; не чаще раза в MATCH_GAP_S). Старый файл — просто список id
подписчиков сессий — читается как `session`. Тихие часы (`quiet`, 23–10 МСК) — сообщение приходит без звука.
"""
import json
import time
from pathlib import Path
import logging
log = logging.getLogger(__name__)

FILE = Path(__file__).resolve().parents[1] / "notify_subs.json"
KINDS = ("seeding", "session", "news", "match")
SEEDING_GAP_S = 3 * 3600
MATCH_GAP_S = 2 * 3600
QUIET_FROM, QUIET_TO = 23, 10  # МСК
MSK_OFFSET_S = 3 * 3600


def load(path=None):
    try:
        raw = json.loads(Path(path or FILE).read_text(encoding="utf-8"))
    except (OSError, ValueError):
        raw = {}
    if isinstance(raw, list):  # формат до переделки бота
        raw = {"session": raw}
    data = {k: [int(x) for x in raw.get(k) or []] for k in KINDS}
    data["seeding_sent"] = {str(k): float(v) for k, v in (raw.get("seeding_sent") or {}).items()}
    data["match_sent"] = float(raw.get("match_sent") or 0)
    return data


def save(data, path=None):
    p = Path(path or FILE)
    try:
        tmp = p.with_suffix(".tmp")
        tmp.write_text(json.dumps(data), encoding="utf-8")
        tmp.replace(p)  # атомарно: оборванная запись не обнуляет подписчиков
    except OSError as e:
        log.warning("[notify] не удалось сохранить подписчиков: %s", e)


def of(uid, path=None):
    data = load(path)
    return {k: int(uid) in data[k] for k in KINDS}


def toggle(uid, kind, path=None):
    """Переключить подписку; вернуть новое значение."""
    if kind not in KINDS:
        raise ValueError(kind)
    data = load(path)
    ids = data[kind]
    on = int(uid) not in ids
    if on:
        ids.append(int(uid))
    else:
        ids.remove(int(uid))
    save(data, path)
    return on


def subscribe(uid, kind, path=None):
    if not of(uid, path).get(kind):
        toggle(uid, kind, path)


def subscribers(kind="session", path=None):
    return list(load(path)[kind])


def unsubscribe(uid, path=None):
    """Убрать отовсюду (заблокировал бота / удалил чат)."""
    data = load(path)
    for k in KINDS:
        if int(uid) in data[k]:
            data[k].remove(int(uid))
    data["seeding_sent"].pop(str(uid), None)
    save(data, path)


def seeding_due(now=None, path=None):
    """Кому слать «сбор на бой» сейчас (подписан и не получал SEEDING_GAP_S); отметка ставится сразу."""
    now = now or time.time()
    data = load(path)
    sent = data["seeding_sent"]
    due = [u for u in data["seeding"] if str(u) not in sent or now - sent[str(u)] >= SEEDING_GAP_S]
    for u in due:
        data["seeding_sent"][str(u)] = now
    if due:
        save(data, path)
    return due


def quiet(now=None):
    """Тихие часы по Москве: уведомление уходит с disable_notification (без звука), а не пропадает."""
    hour = int(((now or time.time()) + MSK_OFFSET_S) // 3600 % 24)
    return hour >= QUIET_FROM or hour < QUIET_TO


def match_started(prev, cur):
    """Бой начался: в ответе /public/seeding появился матч с картой (раньше его не было)."""
    had = bool(((prev or {}).get("match") or {}).get("map"))
    has = bool(((cur or {}).get("match") or {}).get("map"))
    return has and not had


def match_due(now=None, path=None):
    """Подписчики «бой начался», если с прошлой рассылки прошло MATCH_GAP_S; отметка ставится сразу."""
    now = now or time.time()
    data = load(path)
    if not data["match"] or now - data["match_sent"] < MATCH_GAP_S:
        return []
    data["match_sent"] = now
    save(data, path)
    return list(data["match"])
