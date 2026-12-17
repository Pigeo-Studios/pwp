"""Мост чата кланов PWP ↔ Discord (docs/SOCIAL_PLAN.md §6.4).

Глава клана в своём канале Discord пишет /pwp-clan link — core связывает канал с кланом (нужна привязка Discord к
аккаунту: /link). Дальше:
- сообщения бойцов клана из этого канала → чат клана в игре (POST /api/v1/clans/discord/message; core проверяет, что
  автор — привязанный боец этого клана, и ставит пометку [DS]);
- чат клана из игры и события клана (вступил, новый уровень, вызов, задание) → в этот канал
  (GET /api/v1/clans/discord/feed?afterChat=&afterHistory= раз в POLL_SECONDS).

Правила:
- при первом запуске бот только запоминает последние id — старое задним числом не шлётся;
- каждое сообщение уходит один раз (последние id — в clan_bridge_state.json);
- строки, пришедшие из Discord, core в ленту не отдаёт — эха нет;
- всё выключается настройками админа в игре («Меню PWP» → Админ → «Сообщество» → Discord).
"""
import logging
import state_file
from pathlib import Path

from reports_feed import discord_escape

log = logging.getLogger(__name__)

STATE = Path(__file__).parent.resolve() / "clan_bridge_state.json"
POLL_SECONDS = 5
CHANNELS_SECONDS = 60
MAX_TEXT = 200

# вид события → шаблон; {actor} — кто, {target} — кого/с кем, {detail} — число/доп.
EVENTS = {
    "join": "➕ {target} вступил в клан",
    "leave": "➖ {actor} вышел из клана",
    "kick": "🚪 {actor} исключил {target}",
    "promote": "⭐ {target} — теперь офицер",
    "promote_deputy": "🛡️ {target} — теперь заместитель главы",
    "transfer": "👑 {target} — новый глава клана",
    "leader_auto_transfer": "👑 {actor} давно не заходил — главой стал {target}",
    "motd": "📌 Объявление от {actor}: {detail}",
    "level_up": "🎉 Клан достиг уровня {detail}!",
    "quest_done": "✅ Задание клана недели выполнено",
    "contract_chosen": "📜 Контракт недели: {detail} ({actor})",
    "contract_tier": "🎖️ Контракт клана: {detail}",
    "prestige_star": "⭐ Звезда престижа клана: {detail} из 5",
    "challenge_sent": "⚔️ Вызов клану [{target}] отправлен",
    "challenge_got": "⚔️ Клан [{target}] бросил нам вызов — ответ в игре: «Клан» → «Вызовы»",
    "challenge_accepted": "🤝 Вызов с [{target}] принят — собираем состав",
    "challenge_declined": "✖️ Вызов с [{target}] отклонён",
    "challenge_won": "🏆 Победа над [{target}]! Рейтинг {detail}",
    "challenge_lost": "💀 Поражение от [{target}]. Рейтинг {detail}",
    "tournament": "🏅 Турнир: место {target}",
    "discord_linked": "🔗 Канал связан с кланом ({actor})",
}

# контракт клана (ClanContracts): вид и ступень из detail «вид» или «вид:ступень»
CONTRACTS = {
    "wins_together": "Победы вместе", "squad_matches": "Матчи отрядом", "revives": "Подъёмы",
    "captures": "Захваты", "fobs": "ФОБы", "defends": "Оборона", "logistics": "Логистика",
}
TIERS = {"bronze": "бронза", "silver": "серебро", "gold": "золото"}
# лиги кланов по активным бойцам (ClanActivity.League)
LEAGUES = {"zveno": "Звено", "vzvod": "Взвод", "rota": "Рота"}


def contract_detail(kind, detail):
    """Detail события контракта человеку: «Подъёмы» или «Подъёмы · золото»; иначе как есть."""
    if kind not in ("contract_chosen", "contract_tier"):
        return detail
    name, _, tier = (detail or "").partition(":")
    text = CONTRACTS.get(name, name)
    return f"{text} · {TIERS.get(tier, tier)}" if tier else text


def load_state(path=STATE):
    return state_file.load(path)


def save_state(data, path=STATE):
    state_file.save(path, data)


def safe(text):
    """Текст для Discord: без упоминаний, разметка и ссылки «[текст](адрес)» — буквально, не длиннее MAX_TEXT
    знаков исходного текста (режем до экранирования, чтобы «\\» не оторвался от своего знака)."""
    t = str(text or "").replace("\n", " ").strip()
    t = t.replace("`", "'")
    return discord_escape(t[:MAX_TEXT])


def chat_line(msg, tag):
    """Строка чата из игры для канала клана."""
    return f"**[{safe(tag)}] {safe(msg.get('name'))}**: {safe(msg.get('text'))}"


def event_line(ev):
    """Текст события клана или None (не шлётся)."""
    tpl = EVENTS.get(ev.get("kind"))
    if not tpl:
        return None
    kind = ev.get("kind")
    actor = safe(ev.get("actor")) or ("сам: первым дошёл до бронзы" if kind == "contract_chosen" else "?")
    return tpl.format(
        actor=actor,
        target=safe(ev.get("target")) or "?",
        detail=safe(contract_detail(kind, ev.get("detail"))),
    )


def from_discord(text):
    """Текст из канала → в игру или None: пусто, команда бота или вложение без текста."""
    t = (text or "").replace("\n", " ").strip()
    if not t or t.startswith("/") or t.startswith("!"):
        return None
    return t[:MAX_TEXT]


async def _send_one(send, channel_id, text):
    try:
        await send(channel_id, text)
        return True
    except Exception as e:
        log.warning("[DS] мост кланов: не отправлено в канал %s: %s", channel_id, e)
        return False


async def tick(api_get, send, channels, state_path=STATE):
    """Один опрос ленты. channels — {clanId: (channelId, tag)}; send(channelId, text) — корутина."""
    st = load_state(state_path)
    after_chat = int(st.get("chat", -1))
    after_hist = int(st.get("history", -1))
    r = await api_get(f"/api/v1/clans/discord/feed?afterChat={after_chat}&afterHistory={after_hist}")
    if not r or not r.get("success"):
        return 0
    d = r.get("data") or {}
    sent = 0
    if after_chat >= 0 and after_hist >= 0:
        # сбой отправки одного сообщения (нет прав в канале, канал удалён) не останавливает остальные и не держит
        # курсор: иначе вся пачка уходит повторно на каждом опросе (дубли в остальных каналах)
        for m in d.get("chat") or []:
            ch = channels.get(int(m.get("clanId", 0)))
            if ch and await _send_one(send, ch[0], chat_line(m, ch[1])):
                sent += 1
        for ev in d.get("history") or []:
            ch = channels.get(int(ev.get("clanId", 0)))
            text = event_line(ev)
            if ch and text and await _send_one(send, ch[0], text):
                sent += 1
    st["chat"] = int(d.get("lastChat", after_chat))
    st["history"] = int(d.get("lastHistory", after_hist))
    save_state(st, state_path)
    return sent


def parse_channels(resp):
    """Ответ /api/v1/clans/discord/channels → {clanId: (channelId, tag)} и {channelId: clanId}."""
    by_clan, by_channel = {}, {}
    if not resp or not resp.get("success"):
        return by_clan, by_channel
    for c in resp.get("data") or []:
        try:
            cid, chan = int(c.get("clanId")), int(c.get("channelId"))
        except (TypeError, ValueError):
            continue
        by_clan[cid] = (chan, c.get("tag") or "")
        by_channel[chan] = cid
    return by_clan, by_channel


def card_text(d):
    """Карточка клана для /clan: уровень, рейтинг, бойцы и кто в сети."""
    lines = [f"**[{safe(d.get('tag'))}] {safe(d.get('name'))}**"]
    if d.get("level"):
        stars = " " + "★" * int(d.get("stars") or 0) if d.get("stars") else ""
        lines.append(f"Уровень {d.get('level')}{stars} · Elo {d.get('elo', 1000)} · очки сезона {d.get('points', 0)}")
    league = LEAGUES.get(d.get("league") or "", "")
    rating = f" · лига «{league}», рейтинг {d.get('rating', 0)}" if league else ""
    lines.append(f"Бойцов: {d.get('memberCount', 0)} (активных {d.get('active', 0)}) · в сети: {d.get('online', 0)}{rating}")
    if d.get("description"):
        lines.append(safe(d.get("description")))
    lines.append("Набор открыт" if d.get("recruiting") else "Набор закрыт")
    return "\n".join(lines)
