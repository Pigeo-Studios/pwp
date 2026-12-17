"""Новости core → Telegram и Discord: одна лента для сайта, лаунчера, игры и ботов.

Новость публикуют в пульте PWP (tools/panel, страница «Новости») или в веб-модерации — она попадает в core
(таблица news). Сайт, лаунчер и игра читают GET /api/v1/public/news сами; боты раз в 30 с забирают тот же
список и рассылают НОВЫЕ записи, у которых стоит галочка рассылки (notifyTg / notifyDiscord, по умолчанию да).

Правила рассылки:
- при первом запуске бот только запоминает время — старые новости не рассылаются задним числом;
- каждая новость уходит один раз (id — в news_feed_state.json, свой список у каждого бота);
- правка уже разосланной новости повторно не рассылается; скрытая (published=false) в публичный список не попадает.

Текст новости — простой: абзацы через пустую строку, пункты списка строками «- …» или «• …», ссылки как есть,
короткая строка с двоеточием в начале абзаца («Что нового:») — подзаголовок. Он одинаково читается в лаунчере
(как текст) и красиво оформляется здесь: в Telegram — HTML (с картинкой — фото с подписью), в Discord — embed;
под постом — кнопки «Читать на сайте» и «Играть» (ссылка на лаунчер из GET /api/v1/public/site). Discord зовёт
роль-подписку раздела (🔔 Новости / 🛠 Обновления / 🎯 Ивенты — bots/discord_layout.json), если сервер настроен
скриптом discord_setup.py или роли заданы в config.py (DISCORD_NEWS_PING_ROLES = {"update": id, …}).

Отложенная публикация (пульт: «Опубликовать в…») — забота core: новость появляется в публичной ленте в своё время,
а createdAt в ленте — время появления, поэтому бот разошлёт её тогда же без отдельного расписания.

Каналы — config.py: TG_NEWS_CHAT_ID (иначе TG_CALL_CHAT_ID), DISCORD_NEWS_POST_CHANNEL_ID (иначе NEWS_CHANNEL_ID,
иначе DISCORD_CALL_CHANNEL_ID); 0 или пусто везде — рассылка выключена. SITE_URL — ссылка «Читать на сайте».
"""
import logging
import state_file
import html
import re
import time
from datetime import datetime, timezone
from pathlib import Path
import theme

STATE = Path(__file__).parent.resolve() / "news_feed_state.json"
POLL_SECONDS = 30
KEEP_IDS = 300

TAGS = {
    "news": ("📰", "Новость", theme.embed_color("news")),
    "update": ("🛠", "Обновление", theme.embed_color("update")),
    "event": ("🎯", "Событие", theme.embed_color("event")),
    "maintenance": ("⚙️", "Тех. работы", theme.embed_color("maintenance")),
}
BULLET = re.compile(r"^\s*[-•*]\s+")
# подзаголовок — как NEWS_HEADING пульта (tools/panel/web/app.js) и сайта: в начале абзаца, ≤ 60 символов, «:» в конце
HEADING = re.compile(r"^[^\s\-•*].{0,58}:$")
TG_LIMIT = 4096
TG_CAPTION_LIMIT = 1024
DS_DESC_LIMIT = 4096
# кого звать в Discord новостью раздела: ключ роли в bots/discord_layout.json
PING_ROLE_KEYS = {"news": "notify_news", "update": "notify_updates", "event": "notify_events", "maintenance": "notify_news"}


def tag_info(tag):
    return TAGS.get((tag or "news").lower(), TAGS["news"])


def _load(path):
    return state_file.load(path)


def _save(path, data):
    state_file.save(path, data)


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


def body_blocks(body):
    """Текст новости → [(вид, текст)]: вид — "h" (подзаголовок), "li" (пункт), "p" (строка абзаца), "" (пустая)."""
    out = []
    for line in body_lines(body):
        if not line:
            out.append(("", ""))
        elif line.startswith("• "):
            out.append(("li", line[2:]))
        elif (not out or out[-1][0] in ("", "li", "h")) and HEADING.match(line.strip()):
            out.append(("h", line.strip()))
        else:
            out.append(("p", line))
    return out


def _tg_body(n):
    parts = []
    for kind, text in body_blocks(n.get("body")):
        t = html.escape(text)
        parts.append(f"<b>{t}</b>" if kind == "h" else f"• {t}" if kind == "li" else t)
    return "\n".join(parts)


def _ds_body(n):
    parts = []
    for kind, text in body_blocks(n.get("body")):
        parts.append(f"**{text}**" if kind == "h" else f"• {text}" if kind == "li" else text)
    return "\n".join(parts)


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


log = logging.getLogger(__name__)

MAX_SEND_FAILS = 5  # столько неудачных отправок одного элемента подряд — пропускаем его, иначе очередь стоит
MIN_FAIL_SECONDS = 600  # и не раньше, чем через 10 мин от первой неудачи: короткий сбой сети ленту не прореживает


def send_failed(state, key, err, what, now=None):
    """Отправка элемента не удалась: счёт в state["fails"] ({ключ: [неудач, время первой]}). True — неудач не меньше
    MAX_SEND_FAILS и с первой прошло MIN_FAIL_SECONDS: элемент пропустить (лог); False — повторить на следующем
    опросе. Общая для лент новостей, турниров и отсчёта открытия."""
    now = time.time() if now is None else now
    fails = state.setdefault("fails", {})
    rec = fails.get(str(key))
    try:
        n, first = int(rec[0]) + 1, float(rec[1])
    except (TypeError, ValueError, IndexError, KeyError):
        n, first = 1, now
    if n < MAX_SEND_FAILS or now - first < MIN_FAIL_SECONDS:
        fails[str(key)] = [n, first]
        return False
    fails.pop(str(key), None)
    if not fails:
        state.pop("fails", None)
    log.error("[feed] %s %s не отправлен(а) %d раз подряд — пропускаю: %s", what, key, n, err)
    return True


def send_ok(state, key):
    fails = state.get("fails")
    if fails:
        fails.pop(str(key), None)
        if not fails:
            state.pop("fails", None)


def mark_sent(state, nid):
    sent = [i for i in (state.get("sent") or []) if i != nid]
    state["sent"] = ([nid] + sent)[:KEEP_IDS]


def _site_link(site_url):
    site_url = (site_url or "").strip().rstrip("/")
    return f"{site_url}/#news" if site_url.startswith(("http://", "https://")) else ""


def _cut_html(body, room):
    """Обрезка HTML-текста без разрыва тега или сущности; открытый <b> закрывается."""
    if len(body) <= room:
        return body
    cut = body[: max(0, room - 1)]
    lt, amp = cut.rfind("<"), cut.rfind("&")
    if lt > cut.rfind(">"):
        cut = cut[:lt]
    if amp > cut.rfind(";"):
        cut = cut[:amp]
    cut = cut.rstrip() + "…"
    if cut.count("<b>") > cut.count("</b>"):
        cut += "</b>"
    return cut


def format_telegram(n, site_url="", with_link=True, preview_image=True, limit=TG_LIMIT):
    """HTML для send_message(parse_mode="HTML"). Картинка — невидимая ссылка в начале (превью Telegram);
    with_link=False — без строки «Читать на сайте →» (когда под постом есть кнопки)."""
    emoji, label, _ = tag_info(n.get("tag"))
    title = html.escape(n.get("title") or "")
    img = (n.get("imageUrl") or "").strip()
    ok_img = preview_image and img.startswith(("http://", "https://"))
    head = f'<a href="{html.escape(img, quote=True)}">​</a>' if ok_img else ""
    head += f"<b>{emoji} {title}</b>\n<i>{label}</i>"
    link = _site_link(site_url) if with_link else ""
    tail = f'\n\n<a href="{html.escape(link, quote=True)}">Читать на сайте →</a>' if link else ""
    body = _cut_html(_tg_body(n), limit - len(head) - len(tail) - 4)
    return head + ("\n\n" + body if body else "") + tail


def telegram_photo(n):
    """(url картинки, подпись) — для send_photo, если у новости есть картинка и текст влезает в подпись (1024);
    иначе None — тогда обычное сообщение с превью картинки."""
    img = (n.get("imageUrl") or "").strip()
    if not img.startswith(("http://", "https://")):
        return None
    caption = format_telegram(n, with_link=False, preview_image=False, limit=10 ** 6)
    return (img, caption) if len(caption) <= TG_CAPTION_LIMIT else None


def buttons(site_url="", links=None):
    """Кнопки-ссылки под постом: [(текст, url)] — «Читать на сайте» и «Играть» (лаунчер из /public/site)."""
    out = []
    link = _site_link(site_url)
    if link:
        out.append(("📰 Читать на сайте", link))
    launcher = str((links or {}).get("launcherUrl") or "").strip()
    if launcher.startswith(("http://", "https://")):
        out.append(("🎮 Играть", launcher))
    return out


def discord_ping(tag, role_ids):
    """Упоминание роли-подписки раздела ("<@&id>") или "" — role_ids: {ключ роли: id} (discord_layout_state)."""
    rid = (role_ids or {}).get(PING_ROLE_KEYS.get((tag or "news").lower(), "notify_news"))
    try:
        rid = int(rid or 0)
    except (TypeError, ValueError):
        return ""
    return f"<@&{rid}>" if rid > 0 else ""


def format_discord(n, site_url=""):
    """Словарь для discord.Embed.from_dict: цвет по тегу, картинка, подвал «PWP · тег», время публикации."""
    emoji, label, color = tag_info(n.get("tag"))
    body = _ds_body(n)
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


async def fetch_site(api_get):
    """Ссылки сайта (лаунчер, Discord, Telegram, бот) — GET /api/v1/public/site; core молчит — {}."""
    resp = await api_get("/api/v1/public/site")
    data = resp.get("data") if resp and resp.get("success") else None
    return data if isinstance(data, dict) else {}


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
        nid = int(n["id"])
        try:
            await send(n)
        except Exception as e:
            # упала отправка — исключение наверх, новость уйдёт в следующий раз; MAX_SEND_FAILS раз — пропускаем
            gave_up = send_failed(state, nid, e, "новость")
            all_state[bot_key] = state
            if not gave_up:
                _save(state_path, all_state)
                raise
        else:
            send_ok(state, nid)
            done += 1
        mark_sent(state, nid)
        all_state[bot_key] = state
        _save(state_path, all_state)
    return done
