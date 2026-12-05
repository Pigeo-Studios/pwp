"""Чат игроков в Telegram (config.py: TG_CHAT_ID; 0 — выключено): приветствие новичку и защита от спам-ботов.

- вошёл человек — короткое приветствие (community_texts/tg_welcome.md), само удаляется через WELCOME_TTL;
- первые NEWBIE_HOURS часов новичок не может слать ссылки и приглашения: сообщение удаляется, ему — одно
  предупреждение (спам-боты почти всегда приходят и сразу кидают ссылку);
- админы (config.ADMIN_IDS и админы чата) не проверяются; кто был в чате до запуска бота — не новичок.

Боту в чате нужны права администратора «Удалять сообщения» (и выключенный privacy mode у BotFather, иначе он не
видит обычные сообщения). Время входа — tg_chat_state.json (в .gitignore), старше 2 суток чистится.
"""
import json
import re
import time
from pathlib import Path

BASE = Path(__file__).parent.resolve()
STATE = BASE / "tg_chat_state.json"
TEXTS = BASE / "community_texts"
NEWBIE_HOURS = 24
WELCOME_TTL = 300
KEEP_SECONDS = 2 * 86400
LINK = re.compile(r"(https?://|www\.|t\.me/|telegram\.me/|discord\.gg/|discord\.com/invite)", re.I)
LINK_ENTITIES = {"url", "text_link"}


def has_link(text, entity_types=()):
    return bool(LINK.search(text or "")) or bool(LINK_ENTITIES & set(entity_types or ()))


def is_newbie(joined_at, now, hours=NEWBIE_HOURS):
    return joined_at is not None and now - float(joined_at) < hours * 3600


def should_delete(text, entity_types, joined_at, now, is_admin=False, hours=NEWBIE_HOURS):
    """Удалить ли сообщение: новичок (вошёл при боте, меньше hours часов назад) со ссылкой; админов не трогаем."""
    return not is_admin and is_newbie(joined_at, now, hours) and has_link(text, entity_types)


def welcome_text(name, links):
    raw = (TEXTS / "tg_welcome.md").read_text(encoding="utf-8").strip()
    bot = str((links or {}).get("botUrl") or "").strip()
    if not bot.startswith(("http://", "https://")):
        raw = raw.replace("Начни с бота: {botUrl} — регистрация и ссылки. ", "Ссылки на игру: /links. ")
    return raw.replace("{name}", name or "боец").replace("{botUrl}", bot)


def rules_text():
    return (TEXTS / "tg_chat_rules.md").read_text(encoding="utf-8").strip()


def _load(path=STATE):
    try:
        return json.loads(Path(path).read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return {}


def _save(data, path=STATE):
    path = Path(path)
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(data), encoding="utf-8")
    tmp.replace(path)


def remember_join(chat_id, user_id, now=None, path=STATE):
    now = now or time.time()
    data = _load(path)
    chat = {u: t for u, t in (data.get(str(chat_id)) or {}).items() if now - float(t) < KEEP_SECONDS}
    chat[str(user_id)] = now
    data[str(chat_id)] = chat
    _save(data, path)


def joined_at(chat_id, user_id, path=STATE):
    return (_load(path).get(str(chat_id)) or {}).get(str(user_id))
