"""Лента жалоб игроков для ботов (этап 10a ROADMAP).

core-service хранит жалобы в player_reports; боты раз в 30 с забирают новые
(GET /api/v1/admin/reports?status=open&after=<последний id>) и шлют модераторам.
Последний показанный id — в reports_state.json рядом с ботом (свой ключ у каждого бота),
поэтому после рестарта старые жалобы повторно не приходят. На первом запуске
отправляются только жалобы, пришедшие после старта (историю не вываливаем).
"""
import re
import state_file
from pathlib import Path

STATE = Path(__file__).parent.resolve() / "reports_state.json"

REASONS = {
    "teamkill": "тимкилл",
    "grief": "гриф / саботаж",
    "cheat": "читы",
    "toxic": "оскорбления",
    "spam": "спам",
    "afk": "AFK в роли",
    "rules": "другое нарушение",
}


def _load():
    return state_file.load(STATE)


def _save(data):
    state_file.save(STATE, data)


async def poll_new(bot_key, api_get):
    """Новые открытые жалобы (старые сверху). api_get(path) -> dict | None."""
    return await _poll(bot_key, api_get, "/api/v1/admin/reports")


async def poll_feedback(bot_key, api_get):
    """Новые «Баг или идея» из игры (этап 7 беты): свой курсор в reports_state.json (<бот>:feedback)."""
    return await _poll(bot_key + ":feedback", api_get, "/api/v1/admin/feedback")


async def _poll(bot_key, api_get, path):
    state = _load()
    last = state.get(bot_key)
    resp = await api_get(f"{path}?status=open&after={int(last or 0)}&limit=50")
    if not resp or not resp.get("success"):
        return []
    items = resp.get("data") or []
    if not items:
        if last is None:
            state[bot_key] = 0
            _save(state)
        return []
    top = max(int(r.get("id", 0)) for r in items)
    state[bot_key] = max(int(last or 0), top)
    _save(state)
    if last is None:
        return []  # первый запуск: только запоминаем, с какого id начинать
    return sorted(items, key=lambda r: int(r.get("id", 0)))


def format_text(r, html=False):
    reason = REASONS.get(r.get("reason", ""), r.get("reason", ""))
    details = (r.get("details") or "").strip()
    b = ("<b>", "</b>") if html else ("**", "**")
    if r.get("kind") == "help":
        line = f"🆘 Зовут админа #{r.get('id')}: {b[0]}{_esc(r.get('reporter'), html)}{b[1]}"
        line += f" · сервер {_esc(r.get('server'), html)}"
    else:
        line = f"🚨 Жалоба #{r.get('id')}: {b[0]}{_esc(r.get('target'), html)}{b[1]} — {reason}\n"
        line += f"от {_esc(r.get('reporter'), html)} · сервер {_esc(r.get('server'), html)}"
    if details:
        line += f"\n«{_esc(details, html)}»"
    line += "\nРазобрать: в игре F6 → «Обращения»"
    return line


FEEDBACK_KINDS = {"bug": "Баг", "idea": "Идея"}


# потолок сообщения: Discord — 2000 символов, Telegram — 4096 (после разбора HTML); с запасом
DISCORD_LIMIT = 1900
TELEGRAM_LIMIT = 3900


def format_feedback(r, html=False, limit=None):
    """«Баг или идея»: вид, автор, сервер, карта/режим, координаты, версии, текст. Хвост лога в чат не идёт —
    его отдаёт core: GET /api/v1/admin/feedback/<id> (ключ админа или веб-модерация).
    Текст игрока (до 2000 символов) обрезается так, чтобы сообщение влезло в лимит мессенджера."""
    if limit is None:
        limit = TELEGRAM_LIMIT if html else DISCORD_LIMIT
    kind = FEEDBACK_KINDS.get(r.get("kind", ""), r.get("kind", ""))
    b = ("<b>", "</b>") if html else ("**", "**")
    place = " · ".join(x for x in (r.get("map"), r.get("mode")) if x)
    line = f"[{kind} #{r.get('id')}] от {b[0]}{_esc(r.get('name'), html)}{b[1]} · сервер {_esc(r.get('server'), html)}"
    if place:
        line += f" · {_esc(place, html)}"
    if r.get("pos"):
        line += f"\nКоординаты: {_esc(r.get('pos'), html)}"
    if r.get("versions"):
        line += f"\nВерсии: {_esc(r.get('versions'), html)}"
    contact = _contact(r.get("contact"))
    if contact:
        line += f"\nСвязь: {_esc(contact, html)}"
    tail = "\nОтветить: в игре F6 → «Обращения» или веб-модерация"
    if r.get("hasLog"):
        tail += f"\nЛог клиента: /api/v1/admin/feedback/{r.get('id')}"
    text = (r.get("text") or "").strip()
    room = limit - len(line) - len(tail) - 3  # перенос и «»
    body = _esc(text, html)
    if len(body) > room:
        cut = f"… (полностью: /api/v1/admin/feedback/{r.get('id')})"
        keep = max(0, room - len(cut))
        # режем исходный текст, а не экранированный: «&amp;» и «\*» не рвутся пополам
        while keep > 0 and len(_esc(text[:keep], html)) > room - len(cut):
            keep -= 1
        body = _esc(text[:keep], html) + cut
    return line + f"\n«{body}»" + tail


def _contact(packed):
    """«tg:ник» / «ds:ник» → подпись для чата; пусто — связи нет."""
    kind, _, nick = str(packed or "").partition(":")
    if not nick:
        return ""
    if kind == "tg":
        return f"Telegram @{nick}"
    return f"Discord {nick}" if kind == "ds" else ""


# разметка Discord: жирный/курсив/зачёркнутый/спойлер, цитата «>», заголовок «#», ссылка «[текст](адрес)», код
_DISCORD_MD = re.compile(r"([\\*_~|>#\[\]()`])")


def discord_escape(s):
    """Текст игрока для Markdown Discord: разметка — буквально, «@» с пробелом нулевой ширины (ни @everyone,
    ни <@id> не сработают)."""
    return _DISCORD_MD.sub(r"\\\1", str(s or "")).replace("@", "@\u200b")


def _esc(s, html):
    s = str(s or "")
    if html:
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    return discord_escape(s)
