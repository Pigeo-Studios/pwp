"""Новости core → Telegram и Discord: одна лента для сайта, лаунчера, игры и ботов.

Новость публикуют в пульте PWP (tools/panel, страница «Новости») или в веб-модерации — она попадает в core
(таблица news). Сайт, лаунчер и игра читают GET /api/v1/public/news сами; боты раз в 30 с забирают тот же
список и рассылают НОВЫЕ записи, у которых стоит галочка рассылки (notifyTg / notifyDiscord, по умолчанию да).

Правила рассылки:
- при первом запуске бот только запоминает время — старые новости не рассылаются задним числом;
- каждая новость уходит один раз (id — в news_feed_state.json, свой список у каждого бота);
- правка уже разосланной новости повторно не рассылается; скрытая (published=false) в публичный список не попадает.

Текст новости — простой: абзацы через пустую строку, пункты списка строками «- …» или «• …», ссылки как есть.
Он одинаково читается в лаунчере (как текст) и красиво оформляется здесь: в Telegram — HTML, в Discord — embed.

Каналы — config.py: TG_NEWS_CHAT_ID (иначе TG_CALL_CHAT_ID), DISCORD_NEWS_POST_CHANNEL_ID (иначе NEWS_CHANNEL_ID,
иначе DISCORD_CALL_CHANNEL_ID); 0 или пусто везде — рассылка выключена. SITE_URL — ссылка «Читать на сайте».
"""
import html
import json
import re
import time
from datetime import datetime, timezone
from pathlib import Path

STATE = Path(__file__).parent.resolve() / "news_feed_state.json"
POLL_SECONDS = 30
KEEP_IDS = 300

TAGS = {
    "news": ("📰", "Новость", 0xD1AD52),
    "update": ("🛠", "Обновление", 0x8FBF5A),
    "event": ("🎯", "Событие", 0xE6AE3E),
    "maintenance": ("⚙️", "Тех. работы", 0xE2594A),
}
BULLET = re.compile(r"^\s*[-•*]\s+")
TG_LIMIT = 4096
DS_DESC_LIMIT = 4096


def tag_info(tag):
    return TAGS.get((tag or "news").lower(), TAGS["news"])


def _load(path):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return {}


def _save(path, data):
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(data), encoding="utf-8")
    tmp.replace(path)


def body_lines(body):
    """Текст новости → строки с «•» вместо «-»; лишние пустые строки схлопнуты в одну."""
    out = []
    for line in (body or "").replace("\r\n", "\n").split("\n"):
        line = line.rstrip()
        if BULLET.match(line):
            line = "• " + BULLET.sub("", line)
        if not line and (not out or not out[-1]):
            continue
        out.append(line)
    while out and not out[-1]:
        out.pop()
    return out


def pending(items, state, flag, now_ms):
    """Новости, которые этому боту пора разослать. state — {"since": ms | None, "sent": [id]}; меняется на месте."""
    if state.get("since") is None:
        state["since"] = now_ms  # первый запуск: старое не рассылаем
        state["sent"] = [int(i["id"]) for i in items if "id" in i][:KEEP_IDS]
        return []
    sent = set(state.get("sent") or [])
    out = []
    for n in items or []:
        try:
            nid = int(n["id"])
            created = int(n.get("createdAt") or 0)
        except (KeyError, TypeError, ValueError):
            continue
        if nid in sent or created < int(state["since"]):
            continue
        if n.get(flag) is False:
            continue
        out.append(n)
    out.sort(key=lambda n: int(n.get("createdAt") or 0))  # старые раньше: в канале порядок как в ленте
    return out


def mark_sent(state, nid):
    sent = [i for i in (state.get("sent") or []) if i != nid]
    state["sent"] = ([nid] + sent)[:KEEP_IDS]


def _site_link(site_url):
    site_url = (site_url or "").strip().rstrip("/")
    return f"{site_url}/#news" if site_url.startswith(("http://", "https://")) else ""


def format_telegram(n, site_url=""):
    """HTML для send_message(parse_mode="HTML"). Картинка — невидимая ссылка в начале (превью Telegram)."""
    emoji, label, _ = tag_info(n.get("tag"))
    title = html.escape(n.get("title") or "")
    img = (n.get("imageUrl") or "").strip()
    head = f'<a href="{html.escape(img, quote=True)}">​</a>' if img.startswith(("http://", "https://")) else ""
    head += f"<b>{emoji} {title}</b>\n<i>{label}</i>"
    link = _site_link(site_url)
    tail = f'\n\n<a href="{html.escape(link, quote=True)}">Читать на сайте →</a>' if link else ""
    body = "\n".join(html.escape(line) for line in body_lines(n.get("body")))
    room = TG_LIMIT - len(head) - len(tail) - 4
    if len(body) > room:
        body = body[: max(0, room - 1)].rstrip() + "…"
    return head + ("\n\n" + body if body else "") + tail


def format_discord(n, site_url=""):
    """Словарь для discord.Embed.from_dict: цвет по тегу, картинка, подвал «PWP · тег», время публикации."""
    emoji, label, color = tag_info(n.get("tag"))
    body = "\n".join(body_lines(n.get("body")))
    if len(body) > DS_DESC_LIMIT:
        body = body[: DS_DESC_LIMIT - 1].rstrip() + "…"
    e = {
        "title": f"{emoji} {(n.get('title') or '')[:240]}",
        "description": body,
        "color": color,
        "footer": {"text": f"PWP · {label}"},
    }
    if n.get("createdAt"):
        e["timestamp"] = datetime.fromtimestamp(int(n["createdAt"]) / 1000, tz=timezone.utc).isoformat()
    img = (n.get("imageUrl") or "").strip()
    if img.startswith(("http://", "https://")):
        e["image"] = {"url": img}
    link = _site_link(site_url)
    if link:
        e["url"] = link
    return e


async def fetch_public(api_get, limit=20):
    """Опубликованные новости core (то же, что видят сайт и лаунчер)."""
    resp = await api_get(f"/api/v1/public/news?limit={limit}")
    if not resp or not resp.get("success"):
        return None
    data = resp.get("data")
    return data if isinstance(data, list) else None


async def tick(bot_key, fetch, send, flag, now_ms=None, state_path=STATE):
    """Один опрос: fetch() → список новостей | None; send(news) — отправка одной. Возвращает число разосланных."""
    items = await fetch()
    if items is None:
        return 0  # core молчит — состояние не трогаем
    now_ms = int(time.time() * 1000) if now_ms is None else now_ms
    all_state = _load(state_path)
    state = all_state.get(bot_key) or {"since": None, "sent": []}
    todo = pending(items, state, flag, now_ms)
    all_state[bot_key] = state
    _save(state_path, all_state)
    done = 0
    for n in todo:
        await send(n)  # упала отправка — исключение наверх, новость не помечается и уйдёт в следующий раз
        mark_sent(state, int(n["id"]))
        all_state[bot_key] = state
        _save(state_path, all_state)
        done += 1
    return done
