"""События турниров core → Telegram и Discord (docs/SOCIAL_PLAN.md §3).

core пишет ленту турнира (tournament_events): регистрация открыта/закрыта, старт, матч начался, итог матча, чемпион,
отмена. Сайт показывает её на странице турнира; боты раз в 30 с забирают новые записи
GET /api/v1/public/tournament-events?after=<id> (без uuid) и рассылают важные.

Правила:
- при первом запуске бот только запоминает последний id — старые события задним числом не рассылаются;
- каждое событие уходит один раз (последний id — в tournament_feed_state.json, свой у каждого бота);
- заявки команд, сбросы и снятые матчи не рассылаются (шум) — их видно на сайте.

Каналы — те же, что у новостей (news_feed.py): TG_NEWS_CHAT_ID / DISCORD_NEWS_POST_CHANNEL_ID и запасные.
SITE_URL — ссылка на страницу турнира с живой сеткой.
"""
import html
import json
from pathlib import Path
import theme

STATE = Path(__file__).parent.resolve() / "tournament_feed_state.json"
POLL_SECONDS = 30
PAGE = 100
MAX_PAGES = 50

# kind → (эмодзи, шаблон; {title} — турнир, {text} — подробности события)
EVENTS = {
    "registration": ("📝", "{title}: открыта регистрация команд"),
    "locked": ("🔒", "{title}: регистрация закрыта, в сетке команд: {text}"),
    "running": ("🏁", "{title}: турнир начался!"),
    "live": ("⚔️", "{title}: идёт матч {text}"),
    "result": ("✅", "{title}: {text}"),
    "finished": ("🏆", "{title}: чемпион — {text}!"),
    "cancelled": ("✖️", "{title}: турнир отменён"),
}
COLOR = theme.embed_color("tournament")


def _load(path):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return {}


def _save(path, data):
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(data), encoding="utf-8")
    tmp.replace(path)


def line(ev):
    """Текст события или None (не рассылается)."""
    spec = EVENTS.get(ev.get("kind"))
    if not spec:
        return None
    emoji, tpl = spec
    return emoji + " " + tpl.format(title=ev.get("title") or "Турнир", text=ev.get("text") or "")


def link(ev, site_url):
    site_url = (site_url or "").strip().rstrip("/")
    if not site_url.startswith(("http://", "https://")):
        return ""
    return f"{site_url}/#tournaments/{int(ev.get('tournamentId') or 0)}"


def format_telegram(ev, site_url=""):
    text = html.escape(line(ev) or "")
    url = link(ev, site_url)
    if url:
        text += f'\n<a href="{html.escape(url, quote=True)}">Сетка на сайте →</a>'
    return text


def format_discord(ev, site_url=""):
    e = {"description": line(ev) or "", "color": COLOR, "footer": {"text": "PWP · Турниры"}}
    url = link(ev, site_url)
    if url:
        e["url"] = url
        e["title"] = (ev.get("title") or "Турнир")[:240]
    return e


async def fetch_after(api_get, after):
    """События после id (по возрастанию) или None — core молчит."""
    resp = await api_get(f"/api/v1/public/tournament-events?after={int(after)}")
    if not resp or not resp.get("success"):
        return None
    data = resp.get("data")
    return data if isinstance(data, list) else None


async def tick(bot_key, api_get, send, state_path=STATE):
    """Один опрос. Возвращает число разосланных событий."""
    all_state = _load(state_path)
    state = all_state.get(bot_key) or {"after": None}
    first = state.get("after") is None
    after = 0 if first else int(state["after"])
    done = 0
    for _ in range(MAX_PAGES):
        items = await fetch_after(api_get, after)
        if items is None:
            return done  # core молчит — состояние как было
        if not items:
            break
        for ev in items:
            try:
                eid = int(ev["id"])
            except (KeyError, TypeError, ValueError):
                continue
            if not first and line(ev):
                await send(ev)  # упала отправка — исключение наверх, событие уйдёт в следующий раз
                done += 1
            after = max(after, eid)
            state["after"] = after
            all_state[bot_key] = state
            _save(state_path, all_state)
        if len(items) < PAGE:
            break
    if first:
        state["after"] = after
        all_state[bot_key] = state
        _save(state_path, all_state)
    return done
