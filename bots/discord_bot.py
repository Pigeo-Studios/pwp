import re
import asyncio, json, httpx, time, hmac, hashlib, os, aiohttp
from datetime import datetime, timezone
from pathlib import Path
import discord
from discord.ext import commands
import config
import reports_feed
import screenshot_feed
import io
import seeding_call
import news_feed
import community_ids
import community_rules
import launch_countdown
from urllib.parse import quote as _quote
import tournament_feed
import clan_bridge
import discord_link
from discord import app_commands
import theme
import tg_commands
import reminders
import logging
log = logging.getLogger(__name__)

_LOG_ID = re.compile(r"[0-9a-fA-F-]{32,36}|\d{5,}")


def _log_path(path):
    """Путь запроса к core для лога: без query и без id (telegram_id, discord id, uuid игрока — личные данные)."""
    return _LOG_ID.sub("*", str(path).split("?", 1)[0])

BASE = Path(__file__).parent.resolve()
CMDS = BASE / config.COMMANDS_DIR
CHANNELS_FILE = BASE / "channels.json"
DATA_FILE = BASE / "dashboard.json"
API_BASE = config.CORE_API_URL
H = {"Authorization": f"Bearer {config.CORE_API_KEY}"}
STATUS_COLOR = theme.embed_color("status")

intents = discord.Intents.default()
intents.message_content = True
bot = commands.Bot(command_prefix="!", intents=intents, help_command=None)

_HTTP = None

def _http():
    """Один клиент на процесс: раньше AsyncClient создавался на каждый вызов и не закрывался."""
    global _HTTP
    if _HTTP is None or _HTTP.is_closed:
        _HTTP = httpx.AsyncClient(timeout=5)
    return _HTTP

async def api_get(path):
    try:
        url = f"{API_BASE}{path}"
        headers = H
        r = await _http().get(url, headers=headers)
        return r.json()
    except Exception as e:
        log.warning("[Discord] GET %s: %s", _log_path(path), e)
        return None

async def api_get_bytes(path, limit):
    """Двоичный ответ core (картинка) или None; больше limit байт — тоже None (не скачиваем в память целиком)."""
    try:
        async with _http().stream("GET", f"{API_BASE}{path}", headers=H, timeout=30) as r:
            if r.status_code != 200:
                log.warning("[Discord] GET %s: HTTP %s", _log_path(path), r.status_code)
                return None
            buf = bytearray()
            async for chunk in r.aiter_bytes():
                buf += chunk
                if len(buf) > limit:
                    log.warning("[Discord] GET %s: больше %s байт", _log_path(path), limit)
                    return None
            return bytes(buf)
    except Exception as e:
        log.warning("[Discord] GET %s: %s", _log_path(path), e)
        return None

async def api_post(path, body):
    try:
        url = f"{API_BASE}{path}"
        headers = {**H, "Content-Type": "application/json"}
        r = await _http().post(url, headers=headers, json=body)
        return r.json()
    except Exception as e:
        log.warning("[Discord] POST %s: %s", _log_path(path), e)
        return None

_READY_DONE = False

@bot.event
async def on_ready():
    # on_ready приходит на каждом новом сеансе шлюза (переподключение) — настройку делаем один раз на процесс
    global _READY_DONE
    log.info("[Discord] %s ready on %s guild(s)", bot.user, len(bot.guilds))
    if _READY_DONE:
        return
    dump_channels()
    bot.dash_data = {}
    if DATA_FILE.exists():
        try: bot.dash_data = json.loads(DATA_FILE.read_text(encoding="utf-8"))
        except Exception as e: log.warning("[Discord] %s: %s", DATA_FILE.name, e)
    await ensure_channels()
    try: await bot.tree.sync()
    except Exception as e: log.warning("[Discord] tree.sync: %s", e)
    _READY_DONE = True

def dump_channels():
    data = {}
    for guild in bot.guilds:
        data[str(guild.id)] = {"name": guild.name, "channels": []}
        for ch in guild.channels:
            if isinstance(ch, discord.TextChannel):
                data[str(guild.id)]["channels"].append({"id": str(ch.id), "name": ch.name})
    CHANNELS_FILE.write_text(json.dumps(data, indent=2, ensure_ascii=False), encoding="utf-8")

async def ensure_channels():
    for guild in bot.guilds:
        cat = discord.utils.get(guild.categories, name="📊 PWP Network")
        if cat is None:
            try: cat = await guild.create_category("📊 PWP Network")
            except: return
        # имена = discord_layout.json (разделитель «・»); старое имя через дефис — узнаём, дубля не создаём
        for name, old, key in [
            ("📊・статус", "📊-статус", "channel_📊-статус"),
            ("⚔・статус-матча", "⚔-статус-матча", "channel_match-status"),
        ]:
            cid = bot.dash_data.get(key)
            ch = guild.get_channel(int(cid)) if cid else None
            if ch is None:
                ch = discord.utils.get(cat.channels, name=name) or discord.utils.get(cat.channels, name=old)
            if ch is None:
                try:
                    ch = await guild.create_text_channel(name, category=cat)
                except: continue
            bot.dash_data[key] = str(ch.id)
    DATA_FILE.write_text(json.dumps(bot.dash_data, indent=2, ensure_ascii=False), encoding="utf-8")

def _fmt_age(seconds):
    if seconds is None: return "—"
    seconds = int(seconds)
    if seconds < 0: return "—"
    if seconds < 60: return f"{seconds} сек"
    if seconds < 3600: return f"{seconds // 60} мин"
    if seconds < 86400: return f"{seconds // 3600} часов"
    return f"{seconds // 86400} дней"

@bot.tree.command(name="status", description="Статус серверов PWP")
async def status(interaction: discord.Interaction):
    await interaction.response.defer()
    sr = await api_get("/api/v1/network/status")
    if not sr or not sr.get("success"):
        await interaction.followup.send("❌ Core Service недоступен")
        return
    embed = await _build_status_embed()
    if embed:
        await interaction.followup.send(embed=embed)
    else:
        await interaction.followup.send("❌ Core Service недоступен")

async def _build_status_embed():
    sr = await api_get("/api/v1/network/status")
    if not sr or not sr.get("success"): return None
    d = sr["data"]
    tr = await api_get("/api/v1/network/top")
    top_data = tr.get("data") if tr and tr.get("success") else None
    sr2 = await api_get("/api/v1/network/statistics")
    stats_data = sr2.get("data") if sr2 and sr2.get("success") else None

    embed = discord.Embed(title="🟢 PWP NETWORK", color=STATUS_COLOR)

    embed.add_field(name="👥 Онлайн", value=str(d.get("online", 0)), inline=True)
    embed.add_field(name="⏳ Аптайм", value=d.get("uptime", "0м"), inline=True)
    embed.add_field(name="📦 Версия", value=d.get("version", "dev"), inline=True)

    if stats_data:
        embed.add_field(name="🏆 Рекорд онлайна", value=str(stats_data.get("recordOnline", 0)), inline=False)
        s = stats_data
        embed.add_field(name="📊 За всё время",
            value=f"создано аккаунтов: {s.get('accounts', 0)}\n"
                  f"сыграно часов: {s.get('playtimeHours', 0)}\n"
                  f"убито игроков: {s.get('totalKills', 0)}\n"
                  f"уничтожено техники: {s.get('totalVehiclesDestroyed', 0)}\n"
                  f"захвачено точек: {s.get('totalCaptures', 0)}",
            inline=False)

    if top_data:
        lines = []
        for e in top_data[:3]:
            lines.append(f"{e.get('medal', '')} **{e['nickname']}** — KDR {e.get('kdr', 0)} | K {e.get('kills', 0)} | D {e.get('deaths', 0)} | {e.get('playtimeHours', 0)}ч")
        if lines:
            embed.add_field(name="🏆 ТОП по KDR", value="\n".join(lines), inline=False)

    bots = d.get("bots", {})
    bot_names = {"discord": "Discord", "telegram": "Telegram"}
    bot_lines = [f"🤖 {bot_names.get(k, k)}: 🟢 {v}" for k, v in sorted(bots.items())]
    servers = d.get("servers", [])
    for s in servers:
        bot_lines.append(f"🖥 {s['name']}: 🟢 {s['online']} игроков")
        match = s.get("match")
        if match:
            bot_lines.append(f"⚔ {match['map']}: {match.get('blue', '?')} {match['blueScore']} — {match['redScore']} {match.get('red', '?')} ({match.get('phase', '?')})")
    if bot_lines:
        embed.add_field(name="🔌 Сервисы", value="\n".join(bot_lines), inline=False)

    return embed

@bot.tree.command(name="online", description="Онлайн игроков на серверах")
async def online(interaction: discord.Interaction):
    await interaction.response.defer()
    r = await api_get("/api/v1/network/status")
    if not r or not r.get("success"):
        await interaction.followup.send("❌ Core Service недоступен")
        return
    d = r["data"]
    total = d.get("online", 0)
    servers = d.get("servers", [])
    embed = discord.Embed(title="👥 Онлайн", color=theme.embed_color("online"))
    embed.add_field(name="Всего", value=f"{total} игроков", inline=False)
    if servers:
        for s in servers:
            embed.add_field(name=s["name"], value=f"{s['online']} игроков", inline=True)
    else:
        embed.add_field(name="Нет активных серверов", value="—", inline=False)
    await interaction.followup.send(embed=embed)

@bot.tree.command(name="stats", description="Статистика PWP")
async def stats(interaction: discord.Interaction):
    await interaction.response.defer()
    r = await api_get("/api/v1/network/statistics")
    if not r or not r.get("success"):
        await interaction.followup.send("❌ Core Service недоступен")
        return
    d = r["data"]
    embed = discord.Embed(title="📊 Статистика PWP", color=theme.embed_color("stats"))
    embed.add_field(name="👤 Аккаунтов", value=d.get("accounts", "?"), inline=True)
    embed.add_field(name="📅 Сегодня", value=f"{d.get('todayPlayers', 0)} игроков", inline=True)
    embed.add_field(name="🏆 Рекорд онлайн", value=str(d.get("recordOnline", 0)), inline=True)
    embed.add_field(name="⏳ Наиграно", value=f"{d.get('playtimeHours', 0)} часов", inline=True)
    await interaction.followup.send(embed=embed)

# ── Команды игроков: те же тексты, что у Telegram-бота (tg_commands.py → to_markdown) ──

async def _public(path):
    r = await api_get(path)
    return r.get("data") if r and r.get("success") else None


def _site_url():
    u = str(getattr(config, "SITE_URL", "") or "").strip().rstrip("/")
    return u if u.startswith(("http://", "https://")) else ""


def _card(html_text, kind="stats"):
    return discord.Embed(description=tg_commands.to_markdown(html_text)[:4000], color=theme.embed_color(kind))


TOP_CHOICES = [app_commands.Choice(name=f"по {v}", value=k) for k, v in tg_commands.TOP_BY.items()]
PERIOD_CHOICES = [app_commands.Choice(name=v, value=k) for k, v in tg_commands.PERIODS.items()]


@bot.tree.command(name="top", description="Таблица лидеров: показатель и срок")
@app_commands.describe(by="Показатель (по умолчанию — очки)", days="Срок (по умолчанию — неделя)")
@app_commands.choices(by=TOP_CHOICES, days=PERIOD_CHOICES)
async def top(interaction: discord.Interaction, by: app_commands.Choice[str] = None,
              days: app_commands.Choice[int] = None):
    await interaction.response.defer()
    key, period = (by.value if by else "score"), (days.value if days else 7)
    rows = await _public(tg_commands.top_path(key, period))
    text = tg_commands.format_top(rows, key, period, _site_url(), more="Другой показатель и срок — параметры by и days.")
    await interaction.followup.send(embed=_card(text, "top"))


@bot.tree.command(name="profile", description="Профиль игрока PWP: уровень, бои, K/D, задания недели")
@app_commands.describe(nick="Ник в игре")
async def profile(interaction: discord.Interaction, nick: str):
    n = tg_commands.nick_arg([nick])
    if not n:
        await interaction.response.send_message("Ник — латиница, цифры и «_», до 16 символов.", ephemeral=True)
        return
    await interaction.response.defer()
    prof = await _public(f"/api/v1/public/player/{_quote(n)}")
    view = None
    if prof and _site_url():
        view = discord.ui.View()
        view.add_item(discord.ui.Button(label="Профиль на сайте",
                                        url=f"{_site_url()}/#player/{_quote(prof.get('nickname') or n)}"))
    await interaction.followup.send(embed=_card(tg_commands.format_profile(prof), "stats"), view=view or discord.utils.MISSING)


@bot.tree.command(name="quests", description="Задания недели — одни на всех")
async def quests(interaction: discord.Interaction):
    await interaction.response.defer()
    await interaction.followup.send(embed=_card(tg_commands.format_quests(await _public("/api/v1/public/quests"))))


@bot.tree.command(name="seeding", description="Сколько игроков не хватает до боя")
async def seeding(interaction: discord.Interaction):
    await interaction.response.defer()
    await interaction.followup.send(embed=_card(tg_commands.format_seeding(await _public("/api/v1/public/seeding")),
                                                "online"))


@bot.tree.command(name="servers", description="Состояние серверов: TPS и стабильность")
async def servers(interaction: discord.Interaction):
    await interaction.response.defer()
    await interaction.followup.send(embed=_card(tg_commands.format_servers(await _public("/api/v1/public/health")),
                                                "status"))


@bot.tree.command(name="links", description="Лаунчер, сайт, Discord, Telegram")
async def links(interaction: discord.Interaction):
    await interaction.response.defer()
    await interaction.followup.send(embed=_card(tg_commands.format_links(await _public("/api/v1/public/site"),
                                                                         _site_url())))


async def _upcoming():
    news = await _public("/api/v1/public/news?limit=30")
    tours = await _public("/api/v1/public/tournaments")
    if news is None and tours is None:
        return None
    return tg_commands.upcoming(news, tours, int(time.time() * 1000))


@bot.tree.command(name="events", description="Что скоро: ивенты и турниры — напомню в личку за 15 минут")
async def events(interaction: discord.Interaction):
    await interaction.response.defer()
    items = await _upcoming()
    if items is None:
        await interaction.followup.send(tg_commands.DOWN)
        return
    site = await _public("/api/v1/public/site") or {}
    now = int(time.time() * 1000)
    view = discord.ui.View(timeout=None)
    for it in [i for i in items if i["at"] > now][:5]:
        view.add_item(discord.ui.Button(label=f"Напомнить: {it['title'][:60]}", custom_id=reminders.button_data(it),
                                        style=discord.ButtonStyle.secondary))
    text = tg_commands.format_events(items, now, _site_url(), site.get("schedule") or "")
    await interaction.followup.send(embed=_card(text, "event"), view=view)


REMIND_REPLY = {"added": "Готово — напишу в личку за 15 минут до начала: «{t}».", "again": "Уже напоминаю про «{t}».",
                "past": "«{t}» уже началось — заходи: лаунчер → «Играть».",
                "full": "Слишком много напоминаний — дождитесь ближайших.",
                "gone": "Этого события больше нет в расписании — список: /events"}


@bot.listen("on_interaction")
async def remind_buttons(interaction: discord.Interaction):
    """Кнопки «Напомнить» под /events (custom_id rem:<n|t>:<id>): время берём из core, не из кнопки."""
    if interaction.type != discord.InteractionType.component:
        return
    parsed = reminders.parse_button(str((interaction.data or {}).get("custom_id", "")))
    if not parsed:
        return
    items = await _upcoming()
    it = reminders.find(items or [], *parsed)
    if items is None:
        text = tg_commands.DOWN
    elif not it:
        text = REMIND_REPLY["gone"]
    else:
        book = reminders.load()
        res = reminders.add(book, f"ds:{interaction.user.id}", it, int(time.time() * 1000))
        reminders.save(book)
        text = REMIND_REPLY[res].format(t=it["title"])
    await interaction.response.send_message(text, ephemeral=True)


async def reminders_loop():
    """Раз в минуту: напоминания Discord (ds:<id>) — в личку; закрытая личка — молча пропускаем."""
    await bot.wait_until_ready()
    while True:
        try:
            if any(k.startswith("ds:") for k in reminders.load()):
                items = await _upcoming()
                now = int(time.time() * 1000)
                book = reminders.load()  # заново и без await до save: книгу правит и Telegram-бот
                if items is not None:
                    reminders.reschedule(book, {(i["kind"], i["id"]): i["at"] for i in items})
                due = reminders.due(book, now, "ds:")
                reminders.save(book)
                for who, r in due:
                    try:
                        user = bot.get_user(int(who[3:])) or await bot.fetch_user(int(who[3:]))
                        await user.send(tg_commands.to_markdown(reminders.text(r, now, _site_url())))
                    except (discord.Forbidden, discord.NotFound, discord.HTTPException) as e:
                        log.info("[Discord] напоминание %s не доставлено: %s", who, e)
        except Exception as e:
            log.error("[Discord] reminders loop error: %s", e)
        await asyncio.sleep(60)


async def update_match_embed():
    sr = await api_get("/api/v1/network/status")
    if not sr or not sr.get("success"): return None
    d = sr["data"]
    match = None
    for s in d.get("servers", []):
        m = s.get("match")
        if m:
            match = m
            match["players"] = s.get("online", 0)
            break
    if not match:
        lm = d.get("lastMatch")
        if lm:
            embed = discord.Embed(title="⚔ Текущий матч", color=STATUS_COLOR)
            embed.add_field(name="⏸ Ожидание матча...", value="\u200b", inline=False)
            try:
                ended = int(datetime.fromisoformat(lm["endedAt"].replace("Z", "+00:00")).timestamp())
                embed.add_field(name="─── Последний матч ───",
                    value=f"🗺 {lm['map']}\n🔵 {lm['blueScore']} — {lm['redScore']} 🔴\n🏆 Победитель: {lm['winner']}\n📅 <t:{ended}:R>",
                    inline=False)
            except:
                embed.add_field(name="─── Последний матч ───",
                    value=f"🗺 {lm['map']}\n🔵 {lm['blueScore']} — {lm['redScore']} 🔴\n🏆 Победитель: {lm['winner']}",
                    inline=False)
            return embed
        embed = discord.Embed(title="⚔ Текущий матч", color=STATUS_COLOR)
        embed.add_field(name="⏸ Ожидание матча...", value="\u200b", inline=False)
        return embed
    phase_icon = {"STARTING": "🟡", "PLAYING": "🟢", "ENDING": "🔴"}
    pi = phase_icon.get(match.get("phase", ""), "⏸")
    embed = discord.Embed(title="⚔ Текущий матч", color=STATUS_COLOR)
    embed.add_field(name="🗺 Карта", value=match.get("map", "?"), inline=True)
    embed.add_field(name="🎮 Режим", value=match.get("mode", "?"), inline=True)
    embed.add_field(name="\u200b", value="\u200b", inline=True)
    embed.add_field(name="🔵 " + match.get("blue", "BLUE"), value=str(match.get("blueScore", 0)), inline=True)
    embed.add_field(name="🆚", value="VS", inline=True)
    embed.add_field(name="🔴 " + match.get("red", "RED"), value=str(match.get("redScore", 0)), inline=True)
    embed.add_field(name=f"{pi} Фаза", value=match.get("phase", "?"), inline=True)
    embed.add_field(name="👥 Игроки", value=f"{match.get('players', 0)}/{match.get('maxPlayers', '?')}", inline=True)
    embed.add_field(name="⏱ Длительность", value=match.get("duration", "—"), inline=True)
    return embed

async def update_dashboard_loop():
    await bot.wait_until_ready()
    while not bot.is_closed():
        try:
            await api_post("/api/v1/network/bot-heartbeat", {"name": "discord"})
            if not hasattr(bot, "dash_data"):
                await asyncio.sleep(5)
                continue
            dash_ch = bot.get_channel(int(bot.dash_data.get("channel_📊-статус", 0)))
            if dash_ch:
                embed = await _build_status_embed()
                if embed:
                    msg = None
                    async for m in dash_ch.history(limit=5):
                        if m.author == bot.user:
                            msg = m; break
                    if msg: await msg.edit(embed=embed)
                    else: await dash_ch.send(embed=embed)
            sr = await api_get("/api/v1/network/status")
            if sr and sr.get("success"):
                await bot.change_presence(activity=discord.Activity(type=discord.ActivityType.playing, name=f"🟢 {sr['data'].get('online', 0)} игроков онлайн"))
        except Exception as e:
            log.error("[DS] dashboard loop error: %s", e)
        await asyncio.sleep(60)

async def update_match_loop():
    await bot.wait_until_ready()
    while not bot.is_closed():
        try:
            if not hasattr(bot, "dash_data"):
                await asyncio.sleep(5)
                continue
            match_ch = bot.get_channel(int(bot.dash_data.get("channel_match-status", 0)))
            if match_ch:
                embed = await update_match_embed()
                if embed:
                    msg = None
                    async for m in match_ch.history(limit=5):
                        if m.author == bot.user:
                            msg = m; break
                    if msg: await msg.edit(embed=embed)
                    else: await match_ch.send(embed=embed)
        except Exception as e:
            log.error("[DS] match loop error: %s", e)
        await asyncio.sleep(30)

# ── Scheduler integration ──
def _build_scheduler_embed(status):
    if not status:
        return discord.Embed(title="\u23f3 \u041e\u0436\u0438\u0434\u0430\u043d\u0438\u0435...", color=theme.embed_color("waiting"))
    title = status.get("title", status.get("state", "IDLE"))
    desc = status.get("description", "")
    pct = status.get("progress_pct", 0)
    bar = status.get("progress_bar", "")
    next_game = status.get("next_game", "")
    schedule_today = status.get("schedule_today", "")
    updated = status.get("updated_at", "")

    if bar:
        desc += f"\n\n\u25b6 {bar} {pct}%"

    embed = discord.Embed(title=title, description=desc, color=theme.embed_color("status"))
    if next_game:
        if status.get("has_current_session"):
            label = "\u0422\u0435\u043a\u0443\u0449\u0430\u044f \u0441\u0435\u0441\u0441\u0438\u044f"
        else:
            label = "\u23f3 \u0421\u043b\u0435\u0434\u0443\u044e\u0449\u0430\u044f \u0438\u0433\u0440\u0430"
        embed.add_field(name=label, value=next_game, inline=False)
    if schedule_today:
        embed.add_field(name=schedule_today, value="\u200b", inline=False)

    embed.set_footer(text=f"PWP Scheduler \u2022 \u041e\u0431\u043d\u043e\u0432\u043b\u0435\u043d\u043e: {updated}")
    return embed

async def update_scheduler_loop(shared_state):
    await bot.wait_until_ready()
    while not bot.is_closed():
        try:
            status = await shared_state.get_status()
            if not status:
                await asyncio.sleep(10)
                continue
            embed = _build_scheduler_embed(status)
            ch = bot.get_channel(community_ids.cfg_id(config, "SCHEDULER_CHANNEL_ID"))
            if not ch:
                await asyncio.sleep(10)
                continue

            msg = None
            async for m in ch.history(limit=10):
                if m.author == bot.user and m.embeds:
                    msg = m
                    break
            if msg:
                await msg.edit(embed=embed)
            else:
                await ch.send(embed=embed)

            sid = status.get("session_id", "")

            bot_flags = await shared_state.get_flags()
            if sid and sid != bot_flags.get("last_session_id"):
                await shared_state.set_flags({"last_session_id": sid})

        except Exception as e:
            log.error("[DS] scheduler loop error: %s", e)
        await asyncio.sleep(10)

# ── File command processing (for AI/admin sends) ──
import re as _re

async def _send_retry(channel, text):
    """Send a message; on 403 retry without role mentions."""
    try:
        await channel.send(text)
        return True
    except discord.Forbidden:
        stripped = _re.sub(r"<@&\d+>", "", text).strip()
        if stripped and stripped != text:
            try:
                await channel.send(stripped)
                log.info("[DS] sent without ping to %s (%s)", channel.name, channel.id)
                return True
            except Exception as e:
                log.warning("[DS] send failed in %s (%s): %s", channel.name, channel.id, e)
        else:
            log.warning("[DS] FORBIDDEN in %s (%s): Send Messages denied", channel.name, channel.id)
        return False
    except Exception as e:
        log.error("[DS] send error in %s (%s): %s", channel.name, channel.id, e)
        return False

async def process_commands():
    await bot.wait_until_ready()
    while not bot.is_closed():
        for f in sorted(CMDS.glob("ds_*.json")):
            try:
                data = json.loads(f.read_text(encoding="utf-8"))
                action = data.get("action")
                if action == "send":
                    ch = bot.get_channel(int(data["channel_id"]))
                    if ch:
                        await _send_retry(ch, data["text"])
                elif action == "send_embed":
                    ch = bot.get_channel(int(data["channel_id"]))
                    if ch:
                        embed = discord.Embed(title=data.get("title"), description=data.get("text"))
                        await ch.send(embed=embed)
                elif action == "channels":
                    dump_channels()
                f.unlink()
            except Exception as e:
                log.error("[DS] cmd error: %s", e)
                f.unlink()
        await asyncio.sleep(config.POLL_INTERVAL)



# -- News integration --
NEWS_FILE = Path(config.LAUNCHER_FILES_DIR) / "news.json"
MAX_NEWS = 12

VALID_CATS = {"update", "event", "server", "announce", "other"}

async def _save_news_text(text: str):
    """Parse text and save it as a news item."""
    text = text.strip()
    if not text:
        return

    lines = text.split("\n", 1)
    title = lines[0].strip()[:80]
    description = (lines[1].strip() if len(lines) > 1 else "")[:200]

    cat = "other"
    # Check for prefix category tag like [update], [server], etc.
    if title.startswith("[") and "]" in title:
        end_bracket = title.index("]")
        tag = title[1:end_bracket].strip().lower()
        if tag in VALID_CATS:
            cat = tag
            title = title[end_bracket + 1:].strip()[:80]
    if cat == "other":
        lower = title.lower()
        # «v» — только как номер версии (v1.2) по границе слова: подстрока «v» была в «server», «event» и т. п.
        if any(w in lower for w in ["обновление", "update", "патч"]) or _re.search(r"\bv\d", lower):
            cat = "update"
        elif any(w in lower for w in ["ивент", "event", "событие", "акция"]):
            cat = "event"
        elif any(w in lower for w in ["сервер", "server", "техработы", "перезапуск"]):
            cat = "server"
        elif any(w in lower for w in ["новый", "new", "анонс", "релиз"]):
            cat = "announce"

    news = []
    if NEWS_FILE.exists():
        try:
            news = json.loads(NEWS_FILE.read_text(encoding="utf-8"))
        except Exception as e:
            log.warning("[News] %s: %s", NEWS_FILE.name, e)
            news = []
    if not isinstance(news, list):
        news = []

    for item in news:
        if item.get("title", "").lower() == title.lower():
            return

    now = datetime.now(timezone.utc).strftime("%Y-%m-%d")
    max_id = max((item.get("id", 0) for item in news), default=0)
    news.insert(0, {
        "id": max_id + 1,
        "title": title,
        "date": now,
        "description": description,
        "category": cat,
        "url": None,
    })

    news = news[:MAX_NEWS]
    NEWS_FILE.write_text(json.dumps(news, indent=2, ensure_ascii=False), encoding="utf-8")
    log.info("[News] Saved: %s", title)


@bot.event
async def on_message(msg):
    if msg.author.bot:
        return
    if await _link_from_message(msg):
        return
    clan_id = CLAN_CHANNELS["by_channel"].get(msg.channel.id)
    if clan_id:
        # канал клана → чат клана в игре (docs/SOCIAL_PLAN.md §6.4); core проверит, что автор — боец этого клана
        text = clan_bridge.from_discord(msg.content)
        if text:
            r = await api_post("/api/v1/clans/discord/message",
                               {"discordId": str(msg.author.id), "channelId": str(msg.channel.id), "text": text})
            err = (r or {}).get("error")
            if err in ("discord_not_linked", "not_member"):
                try:
                    await msg.add_reaction("❔")
                except Exception as e:
                    log.warning("[DS] clan reaction: %s", e)
        return
    if msg.channel.id != config.NEWS_CHANNEL_ID:
        return
    text = msg.content.strip()
    if text:
        await _save_news_text(text)


DISCORD_API = "https://discord.com/api/v10"

async def _poll_news_channel():
    """Poll Discord REST API for latest messages in the news channel."""
    url = f"{DISCORD_API}/channels/{config.NEWS_CHANNEL_ID}/messages?limit=3"
    ua = "DiscordBot (https://pwp.launcher, 1.0.0)"
    async with aiohttp.ClientSession() as session:
        async with session.get(url, headers={
            "Authorization": f"Bot {config.DISCORD_TOKEN}",
            "User-Agent": ua,
        }) as resp:
            if resp.status != 200:
                log.warning("[News] Poll failed: %s", resp.status)
                return
            messages = await resp.json()
            for msg in messages:
                if msg.get("author", {}).get("bot"):
                    continue
                text = msg.get("content", "").strip()
                if text:
                    await _save_news_text(text)


async def _news_poll_loop():
    """Periodically poll Discord for new news."""
    if not config.NEWS_CHANNEL_ID:
        log.info("[News] NEWS_CHANNEL_ID не задан — опрос старой ленты выключен")
        return
    await asyncio.sleep(10)
    while True:
        try:
            await _poll_news_channel()
        except Exception as e:
            log.error("[News] Poll error: %s", e)
        await asyncio.sleep(30)



# ── Публичный сервер (этап 10): жалобы модераторам и привязка аккаунта ──

LINK_HINT = "Код — 6 цифр из игры: «Меню PWP» → «Привязать Discord». Отправьте его боту: /link 123456 или просто вставьте."


async def _link_account(user, code, guild=None):
    """Привязать Discord по коду из игры; ответ игроку. Из лички гильдия — DISCORD_GUILD_ID (роли выдаются и там)."""
    r = await api_post("/api/v1/discord/link", {"code": code, "discordId": str(user.id)})
    if not r or not r.get("success"):
        return "Код неверный или истёк (живёт 10 минут). Запросите новый в игре."
    nick = (r.get("data") or {}).get("nickname") or "?"
    guild = guild or bot.get_guild(community_ids.cfg_id(config, "DISCORD_GUILD_ID") or 0)
    member = guild.get_member(user.id) if guild else None
    if member:
        role_id = community_ids.cfg_id(config, "DISCORD_LINKED_ROLE_ID")
        role = guild.get_role(role_id) if role_id else None
        if role:
            try:
                await member.add_roles(role, reason=f"PWP link: {nick}")
            except Exception as e:
                log.error("[DS] link role error: %s", e)
        try:
            await _sync_auto_roles(guild, member, nick)
        except Exception as e:
            log.warning("[DS] автороли после /link: %s", e)
    return f"Готово: Discord привязан к игроку **{nick}**."


async def _link_from_message(msg):
    """Привязка обычным сообщением («/link 123456» вставкой, «link 123456», в личке — просто код). True — обработано."""
    direct = msg.guild is None
    code = discord_link.parse_code(msg.content, direct=direct)
    if not code and not discord_link.looks_like_link(msg.content):
        return False
    reply = await _link_account(msg.author, code) if code else LINK_HINT
    if direct:
        await msg.reply(reply)
        return True
    try:
        await msg.delete()  # код одноразовый, но в общем канале ему не место
    except Exception as e:
        log.warning("[DS] сообщение с кодом не удалено: %s", e)
    try:
        await msg.channel.send(f"{msg.author.mention} {reply}", delete_after=20,
                               allowed_mentions=discord.AllowedMentions(users=[msg.author]))
    except Exception as e:
        log.warning("[DS] ответ на привязку: %s", e)
    return True


@bot.tree.command(name="link", description="Привязать аккаунт PWP: код из игры (Меню PWP → Привязать Discord)")
async def link(interaction: discord.Interaction, code: str):
    code = discord_link.parse_code(code, direct=True)
    if not code:
        await interaction.response.send_message(LINK_HINT, ephemeral=True)
        return
    await interaction.response.defer(ephemeral=True)
    await interaction.followup.send(await _link_account(interaction.user, code, interaction.guild), ephemeral=True)


# ── Сообщество: раскладка сервера (bots/discord_layout.json, discord_setup.py) ──

_LAYOUT = None


def _layout():
    global _LAYOUT
    if _LAYOUT is None:
        try:
            _LAYOUT = json.loads((BASE / "discord_layout.json").read_text(encoding="utf-8"))
        except Exception as e:
            log.warning("[DS] discord_layout.json: %s", e)
            _LAYOUT = {}
    return _LAYOUT


async def _sync_auto_roles(guild, member, nickname=None):
    """Роли по профилю core: уровень (⭐ Боец/Ветеран/Легенда) и «Основатель». (профиль, выдано, снято) или None."""
    if not nickname:
        r = await api_get(f"/api/v1/discord/by-discord/{member.id}")
        if not r or not r.get("success"):
            return None
        nickname = (r.get("data") or {}).get("nickname")
    if not nickname:
        return None
    prof = await api_get(f"/api/v1/public/player/{_quote(str(nickname))}")
    if not prof or not prof.get("success"):
        return None
    profile = prof.get("data") or {}
    ids = community_ids.role_ids()
    have = {k for k, rid in ids.items() if guild.get_role(rid) in member.roles}
    add, remove = community_rules.role_changes(_layout(), profile, have)
    add_roles = [r for r in (guild.get_role(ids.get(k, 0)) for k in add) if r]
    rem_roles = [r for r in (guild.get_role(ids.get(k, 0)) for k in remove) if r]
    if add_roles:
        await member.add_roles(*add_roles, reason="PWP: роль по профилю")
    if rem_roles:
        await member.remove_roles(*rem_roles, reason="PWP: роль по профилю")
    return profile, [r.name for r in add_roles], [r.name for r in rem_roles]


@bot.tree.command(name="rank", description="Обновить роль по уровню в игре (после /link)")
async def rank(interaction: discord.Interaction):
    if not interaction.guild:
        await interaction.response.send_message("Команда работает на сервере PWP.", ephemeral=True)
        return
    await interaction.response.defer(ephemeral=True)
    member = interaction.guild.get_member(interaction.user.id) or interaction.user
    try:
        res = await _sync_auto_roles(interaction.guild, member)
    except discord.Forbidden:
        await interaction.followup.send("Боту не хватает прав выдать роль — сообщите админу.", ephemeral=True)
        return
    if res is None:
        await interaction.followup.send("Discord не привязан или core недоступен. Привязка: в игре Esc → «Меню PWP» → "
                                        "«Привязать Discord», затем /link <код>.", ephemeral=True)
        return
    profile, added, removed = res
    line = f"Уровень **{profile.get('level', '?')}**."
    if added:
        line += " Выдано: " + ", ".join(added) + "."
    if removed:
        line += " Снято: " + ", ".join(removed) + "."
    if not added and not removed:
        line += " Роли уже актуальны."
    await interaction.followup.send(line, ephemeral=True)


@bot.listen("on_interaction")
async def role_buttons(interaction: discord.Interaction):
    """Кнопки панели #роли (custom_id pwp:role:<ключ>): нажал — роль-подписка выдана, ещё раз — снята."""
    if interaction.type != discord.InteractionType.component:
        return
    cid = str((interaction.data or {}).get("custom_id", ""))
    if not cid.startswith("pwp:role:"):
        return
    key = cid[len("pwp:role:"):]
    if key not in community_rules.self_assign_keys(_layout()) or not interaction.guild:
        await interaction.response.send_message("Эта кнопка устарела.", ephemeral=True)
        return
    role = interaction.guild.get_role(community_ids.role_ids().get(key, 0))
    member = interaction.guild.get_member(interaction.user.id) or interaction.user
    if role is None:
        await interaction.response.send_message("Роль не найдена — админу: py discord_setup.py --apply.", ephemeral=True)
        return
    try:
        if role in member.roles:
            await member.remove_roles(role, reason="PWP: подписка")
            text = f"Подписка «{role.name}» снята."
        else:
            await member.add_roles(role, reason="PWP: подписка")
            text = f"Подписка «{role.name}» включена."
    except discord.Forbidden:
        text = "Боту не хватает прав выдать роль — сообщите админу."
    await interaction.response.send_message(text, ephemeral=True)


@bot.listen("on_voice_state_update")
async def squad_rooms(member, before, after):
    """«➕ Создать отряд»: зашёл — бот создаёт «Отряд N» на 9 мест рядом и переносит туда; опустела — удаляет."""
    hub_id = community_ids.channel_id("voice_squad_hub")
    hub = bot.get_channel(hub_id) if hub_id else None
    if hub is None:
        return
    if after.channel and after.channel.id == hub.id:
        cat = hub.category
        names = [c.name for c in (cat.voice_channels if cat else member.guild.voice_channels)]
        try:
            room = await member.guild.create_voice_channel(
                community_rules.next_squad_name(names), category=cat, user_limit=community_rules.SQUAD_SIZE,
                overwrites=hub.overwrites, reason=f"PWP: отряд для {member}")
            await member.move_to(room, reason="PWP: свой отряд")
        except discord.HTTPException as e:
            log.warning("[DS] комната отряда: %s", e)
    ch = before.channel
    if (ch and ch != after.channel and community_rules.is_squad_room(ch.name)
            and ch.category_id == hub.category_id and not ch.members):
        try:
            await ch.delete(reason="PWP: отряд опустел")
        except discord.HTTPException as e:
            log.warning("[DS] удалить комнату отряда: %s", e)


async def reports_loop():
    """Новые жалобы игроков → канал модераторов (config.DISCORD_REPORTS_CHANNEL_ID; 0 — выключено)."""
    await bot.wait_until_ready()
    channel_id = community_ids.cfg_id(config, "DISCORD_REPORTS_CHANNEL_ID")
    if not channel_id:
        log.warning("[DS] DISCORD_REPORTS_CHANNEL_ID не задан — жалобы в Discord не пересылаются")
        return
    while not bot.is_closed():
        try:
            ch = bot.get_channel(channel_id)
            if ch:
                for r in await reports_feed.poll_new("discord", api_get):
                    await _send_retry(ch, reports_feed.format_text(r))
                # этап 7 беты: «Баг или идея» из игры — в тот же канал
                for r in await reports_feed.poll_feedback("discord", api_get):
                    await _send_retry(ch, reports_feed.format_feedback(r))
        except Exception as e:
            log.error("[DS] reports loop error: %s", e)
        await asyncio.sleep(30)


async def screenshots_loop():
    """Кадры экрана от лаунчера (запрос модератора с веб-модерации или правило античита) → канал модераторов.
    Канал — DISCORD_SCREENSHOTS_CHANNEL_ID, не задан — канал жалоб; оба пусты — выключено. См. screenshot_feed.py."""
    await bot.wait_until_ready()
    channel_id = (community_ids.cfg_id(config, "DISCORD_SCREENSHOTS_CHANNEL_ID")
                  or community_ids.cfg_id(config, "DISCORD_REPORTS_CHANNEL_ID"))
    if not channel_id:
        log.warning("[DS] нет DISCORD_SCREENSHOTS_CHANNEL_ID и DISCORD_REPORTS_CHANNEL_ID — кадры в Discord не пересылаются")
        return
    while not bot.is_closed():
        try:
            ch = bot.get_channel(channel_id)
            if ch:
                for r in await screenshot_feed.poll_new("discord", api_get):
                    text = screenshot_feed.format_text(r, _site_url())
                    img = await api_get_bytes(f"/api/v1/admin/anticheat/screenshots/{int(r.get('id', 0))}/image",
                                              screenshot_feed.MAX_FILE_BYTES)
                    if img is None:
                        await _send_retry(ch, text + "\n(картинку не удалось приложить — смотри веб-модерацию)")
                        continue
                    try:
                        await ch.send(text, file=discord.File(io.BytesIO(img), filename=f"pwp_shot_{int(r.get('id', 0))}.jpg"),
                                      allowed_mentions=discord.AllowedMentions.none())
                    except discord.HTTPException as e:
                        log.warning("[DS] кадр #%s не отправлен: %s", r.get("id"), e)
                        await _send_retry(ch, text + "\n(картинку не удалось приложить — смотри веб-модерацию)")
        except Exception as e:
            log.error("[DS] screenshots loop error: %s", e)
        await asyncio.sleep(screenshot_feed.POLL_SECONDS)


async def seeding_call_loop():
    """Призыв «нас уже N из M» в config.DISCORD_CALL_CHANNEL_ID (пусто/0 — выключено). Этап 9 беты."""
    await bot.wait_until_ready()
    channel_id = community_ids.cfg_id(config, "DISCORD_CALL_CHANNEL_ID")
    if not channel_id:
        log.warning("[DS] DISCORD_CALL_CHANNEL_ID не задан — призыв при половине онлайна выключен")
        return
    minutes = getattr(config, "SEEDING_CALL_MINUTES", seeding_call.DEFAULT_MINUTES)

    async def send(text):
        ch = bot.get_channel(channel_id)
        if ch:
            # роль-подписка «🔥 Сбор на бой» (bots/discord_layout.json), если сервер настроен скриптом
            rid = community_ids.role_ids().get("notify_seeding")
            await _send_retry(ch, (f"<@&{rid}> " if rid else "") + text)

    while not bot.is_closed():
        try:
            await seeding_call.tick("discord", lambda: seeding_call.fetch_public(api_get), send, minutes=minutes)
        except Exception as e:
            log.error("[DS] seeding call error: %s", e)
        await asyncio.sleep(seeding_call.POLL_SECONDS)


async def news_post_loop():
    """Новости core (пульт PWP / веб-модерация) → канал Discord красивым embed. Каналы — см. news_feed.py."""
    await bot.wait_until_ready()
    channel_id = (community_ids.cfg_id(config, "DISCORD_NEWS_POST_CHANNEL_ID") or int(getattr(config, "NEWS_CHANNEL_ID", 0) or 0)
                  or community_ids.cfg_id(config, "DISCORD_CALL_CHANNEL_ID"))
    if not channel_id:
        log.warning("[DS] канал новостей не задан — рассылка новостей в Discord выключена")
        return
    site = getattr(config, "SITE_URL", "")

    async def send(n):
        ch = bot.get_channel(channel_id)
        if ch is None:
            raise RuntimeError(f"канал {channel_id} не найден")
        roles = {**community_ids.role_ids(), **(getattr(config, "DISCORD_NEWS_PING_ROLES", None) or {})}
        view = discord.ui.View(timeout=None)
        for label, url in news_feed.buttons(site, await news_feed.fetch_site(api_get)):
            view.add_item(discord.ui.Button(label=label, url=url))
        msg = await ch.send(content=news_feed.discord_ping(n.get("tag"), roles) or None,
                            embed=discord.Embed.from_dict(news_feed.format_discord(n, site)),
                            view=view if view.children else None,
                            allowed_mentions=discord.AllowedMentions(everyone=False, users=False, roles=True))
        if ch.type == discord.ChannelType.news:
            try:
                await msg.publish()  # канал-объявление: подписавшиеся серверы получат пост у себя
            except Exception as e:
                log.warning("[DS] публикация в подписчиков не удалась: %s", e)
        log.info("[DS] новость разослана: %s", n.get('title'))

    while not bot.is_closed():
        try:
            await news_feed.tick("discord", lambda: news_feed.fetch_public(api_get), send, "notifyDiscord")
        except Exception as e:
            log.error("[DS] news loop error: %s", e)
        await asyncio.sleep(news_feed.POLL_SECONDS)


async def countdown_loop():
    """Обратный отсчёт до открытия (LAUNCH_AT в config.py; пусто — выключено) — в канал новостей. launch_countdown.py."""
    await bot.wait_until_ready()
    channel_id = community_ids.cfg_id(config, "DISCORD_NEWS_POST_CHANNEL_ID")
    if not launch_countdown.launch_at(config) or not channel_id:
        return
    site = getattr(config, "SITE_URL", "")

    async def get_links():
        return dict(await news_feed.fetch_site(api_get), siteUrl=site)

    async def send(post):
        ch = bot.get_channel(channel_id)
        if ch is None:
            raise RuntimeError(f"канал {channel_id} не найден")
        links = await get_links()
        rid = community_ids.role_ids().get("notify_news")
        view = discord.ui.View(timeout=None)
        for label, url in news_feed.buttons(site, links):
            view.add_item(discord.ui.Button(label=label, url=url))
        await ch.send(content=(f"<@&{rid}>" if rid else None),
                      embed=discord.Embed.from_dict(launch_countdown.format_discord(post, links)),
                      view=view if view.children else None,
                      allowed_mentions=discord.AllowedMentions(everyone=False, users=False, roles=True))

    while not bot.is_closed():
        try:
            await launch_countdown.tick("discord", launch_countdown.launch_at(config), send, links=get_links)
        except Exception as e:
            log.warning("[DS] обратный отсчёт: %s", e)
        await asyncio.sleep(launch_countdown.POLL_SECONDS)


async def tournament_loop():
    """События турниров core → тот же канал, что новости. См. tournament_feed.py."""
    await bot.wait_until_ready()
    channel_id = (community_ids.cfg_id(config, "DISCORD_NEWS_POST_CHANNEL_ID") or int(getattr(config, "NEWS_CHANNEL_ID", 0) or 0)
                  or community_ids.cfg_id(config, "DISCORD_CALL_CHANNEL_ID"))
    if not channel_id:
        return
    site = getattr(config, "SITE_URL", "")

    async def send(ev):
        ch = bot.get_channel(channel_id)
        if ch is None:
            raise RuntimeError(f"канал {channel_id} не найден")
        await ch.send(embed=discord.Embed.from_dict(tournament_feed.format_discord(ev, site)))

    while not bot.is_closed():
        try:
            await tournament_feed.tick("discord", api_get, send)
        except Exception as e:
            log.error("[DS] tournament loop error: %s", e)
        await asyncio.sleep(tournament_feed.POLL_SECONDS)


# ── Кланы: связь канала с чатом клана и карточка клана (docs/SOCIAL_PLAN.md §6.4) ──

CLAN_CHANNELS = {"by_clan": {}, "by_channel": {}}

CLAN_ERRORS = {
    "bridge_off": "Мост Discord ↔ чат кланов выключен админом сервера.",
    "discord_not_linked": "Сначала привяжите аккаунт: /link и код из игры.",
    "not_member": "Вы не в клане PWP.",
    "no_rights": "Связать канал может только глава клана.",
    "not_linked": "Этот канал не связан с кланом.",
    "already_linked": "Этот канал уже связан с другим кланом.",
}

clan_group = app_commands.Group(name="pwp-clan", description="Чат клана PWP в этом канале")


@clan_group.command(name="link", description="Связать этот канал с чатом вашего клана (глава клана)")
async def clan_link(interaction: discord.Interaction):
    if interaction.guild is None:
        await interaction.response.send_message("Только в канале сервера.", ephemeral=True)
        return
    r = await api_post("/api/v1/clans/discord/link", {"discordId": str(interaction.user.id),
                                                      "guildId": str(interaction.guild.id),
                                                      "channelId": str(interaction.channel_id)})
    if not r or not r.get("success"):
        err = (r or {}).get("error") or "core"
        await interaction.response.send_message(CLAN_ERRORS.get(err, f"Не вышло: {err}"), ephemeral=True)
        return
    await refresh_clan_channels()
    tag = (r.get("data") or {}).get("tag") or "?"
    await interaction.response.send_message(
        f"Готово: канал связан с кланом **[{clan_bridge.safe(tag)}]**. Сообщения бойцов отсюда уйдут в игру, чат клана — сюда.")


@clan_group.command(name="unlink", description="Отвязать этот канал от чата клана")
async def clan_unlink(interaction: discord.Interaction):
    perms = getattr(interaction.user, "guild_permissions", None)
    admin = bool(perms and perms.manage_channels)
    r = await api_post("/api/v1/clans/discord/unlink", {"discordId": str(interaction.user.id),
                                                        "channelId": str(interaction.channel_id), "admin": admin})
    if not r or not r.get("success"):
        err = (r or {}).get("error") or "core"
        await interaction.response.send_message(CLAN_ERRORS.get(err, f"Не вышло: {err}"), ephemeral=True)
        return
    await refresh_clan_channels()
    await interaction.response.send_message("Канал отвязан от чата клана.", ephemeral=True)


bot.tree.add_command(clan_group)


@bot.tree.command(name="clan", description="Карточка клана PWP: уровень, рейтинг, кто в сети")
async def clan_card(interaction: discord.Interaction, tag: str):
    t = "".join(ch for ch in tag.strip() if ch.isalnum())[:8]
    r = await api_get(f"/api/v1/clans/card/{t}") if t else None
    if not r or not r.get("success"):
        await interaction.response.send_message("Клан с таким тегом не найден.", ephemeral=True)
        return
    await interaction.response.send_message(clan_bridge.card_text(r.get("data") or {}))


async def refresh_clan_channels():
    by_clan, by_channel = clan_bridge.parse_channels(await api_get("/api/v1/clans/discord/channels"))
    CLAN_CHANNELS["by_clan"], CLAN_CHANNELS["by_channel"] = by_clan, by_channel


async def clan_bridge_loop():
    """Чат кланов из игры и события кланов → связанные каналы. См. clan_bridge.py."""
    await bot.wait_until_ready()

    async def send(channel_id, text):
        ch = bot.get_channel(channel_id)
        if ch is not None:
            await ch.send(text, allowed_mentions=discord.AllowedMentions.none())

    last_refresh = 0
    while not bot.is_closed():
        try:
            if time.time() - last_refresh > clan_bridge.CHANNELS_SECONDS:
                await refresh_clan_channels()
                last_refresh = time.time()
            # опрос и без связанных каналов: id ленты идут вперёд — новый канал не получит старый хвост
            await clan_bridge.tick(api_get, send, CLAN_CHANNELS["by_clan"])
        except Exception as e:
            log.error("[DS] clan bridge error: %s", e)
        await asyncio.sleep(clan_bridge.POLL_SECONDS)


_LOOP_TASKS = {}  # имя → задача фонового цикла (ссылка держит задачу от сборщика мусора)


def _ensure_loops(shared_state):
    """Завести фоновые циклы, которых нет или которые завершились: циклы «while not bot.is_closed()» выходят,
    пока бот закрыт между перезапусками, — их заводим заново; живые не трогаем (иначе будет по два)."""
    factories = {
        "reminders": reminders_loop, "clan_bridge": clan_bridge_loop, "countdown": countdown_loop,
        "news_post": news_post_loop, "tournament": tournament_loop, "reports": reports_loop,
        "screenshots": screenshots_loop, "seeding_call": seeding_call_loop, "commands": process_commands,
        "dashboard": update_dashboard_loop, "match": update_match_loop,
        "scheduler": lambda: update_scheduler_loop(shared_state), "news_poll": _news_poll_loop,
    }
    for name, factory in factories.items():
        t = _LOOP_TASKS.get(name)
        if t is None or t.done():
            _LOOP_TASKS[name] = asyncio.create_task(factory())


async def start(shared_state):
    """Запуск бота; run.py повторяет вызов после падения (неверный токен, закрытие шлюза).
    Фоновые циклы живут через перезапуски, бот после close() возвращается в «открытое» состояние."""
    if bot.is_closed():
        # close() сбрасывает loop в MISSING, а login() заново его не ставит — вернуть текущий цикл.
        # _async_setup_hook не зовём: он подменил бы событие готовности, на котором ждут фоновые циклы.
        bot.clear()
        bot.loop = asyncio.get_running_loop()
    _ensure_loops(shared_state)
    try:
        await bot.start(config.DISCORD_TOKEN)
    finally:
        if not bot.is_closed():
            await bot.close()
