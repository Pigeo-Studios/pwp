import re
import asyncio, json, httpx
from pathlib import Path
from telegram import Update
from telegram.ext import Application, CommandHandler, MessageHandler, CallbackQueryHandler, filters, ContextTypes
import config
import reports_feed
import seeding_call
import news_feed
import launch_countdown
import tg_commands
import tg_chat_guard
import start_sources
import reminders
import time
from urllib.parse import quote as _quote
import tournament_feed
from telegram.error import BadRequest, NetworkError, RetryAfter, TimedOut
from auth_handlers.bot import (handle_callback, handle_message, handle_command_start, handle_command_myid,
                           handle_command_login, handle_command_logout, handle_command_register,
                           handle_command_password, handle_command_notify)
from auth_handlers import cards, subs
from auth_handlers.screens.base import markup
import logging
log = logging.getLogger(__name__)

_LOG_ID = re.compile(r"[0-9a-fA-F-]{32,36}|\d{5,}")


def _log_path(path):
    """Путь запроса к core для лога: без query и без id (telegram_id, discord id, uuid игрока — личные данные)."""
    return _LOG_ID.sub("*", str(path).split("?", 1)[0])

BASE = Path(__file__).parent.resolve()
CMDS = BASE / config.COMMANDS_DIR
app = Application.builder().token(config.TELEGRAM_TOKEN).build()

# Общее состояние с шедулером (статус сервера, флаги уведомлений)
SHARED = None

async def _bot_heartbeat():
    try:
        headers = {"Authorization": f"Bearer {config.CORE_API_KEY}", "Content-Type": "application/json"}
        async with httpx.AsyncClient(timeout=5) as h:
            await h.post(f"{config.CORE_API_URL}/api/v1/network/bot-heartbeat", headers=headers, json={"name": "telegram"})
    except: pass

async def help_cmd(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    private = update.effective_chat.type == "private"
    await update.effective_message.reply_text(tg_commands.help_text(private), parse_mode="HTML",
                                              disable_web_page_preview=True)


async def private_only(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    """Аккаунтная команда в группе: ответ «в личке» со ссылкой на бота, сам удаляется через минуту."""
    msg = update.effective_message
    cmd = (msg.text or "").split()[0].lstrip("/").split("@")[0].lower() if msg and msg.text else ""
    arg = {"register": "register", "password": "password", "notify": "notify"}.get(cmd, "")
    text, rows = cards.private_only(ctx.bot.username, arg)
    try:
        sent = await msg.reply_text(text, reply_markup=markup(rows))
        asyncio.create_task(_delete_later(sent, 60))
    except Exception as e:
        log.warning("[TG] ответ «в личке»: %s", e)


# ── Команды для игроков: публичное API core (tg_commands.py) ──

async def _public(path):
    r = await _api_get(path)
    return r.get("data") if r and r.get("success") else None


async def _reply(update, text, rows=None):
    await update.effective_message.reply_text(text, parse_mode="HTML", disable_web_page_preview=True,
                                              reply_markup=markup(rows) if rows else None)


async def online_cmd(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    await _reply(update, tg_commands.format_online(await _public("/api/v1/public/online")))


async def servers_cmd(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    await _reply(update, tg_commands.format_servers(await _public("/api/v1/public/health")))


async def seeding_cmd(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    await _reply(update, tg_commands.format_seeding(await _public("/api/v1/public/seeding")))


async def quests_cmd(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    await _reply(update, tg_commands.format_quests(await _public("/api/v1/public/quests")))


async def links_cmd(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    await _reply(update, tg_commands.format_links(await _public("/api/v1/public/site"), getattr(config, "SITE_URL", "")))


async def rules_cmd(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    await _reply(update, tg_chat_guard.rules_text())


async def profile_cmd(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    nick = tg_commands.nick_arg(ctx.args)
    if nick == "":
        await _reply(update, "Ник — латиница, цифры и «_», до 16 символов: /profile Ivan_Medic")
        return
    if nick is None and update.effective_chat.type != "private":
        await _reply(update, "Напишите ник: /profile Ivan_Medic")
        return
    if nick is None:  # свой профиль — если аккаунт зарегистрирован через этого бота
        from auth_handlers.session import get_session  # аккаунт, выбранный в карточке (альты владельца)
        picked = get_session(update.effective_user.id).picked_uuid
        me = await _api_get(f"/api/v1/auth/profile-by-tg?telegram_id={update.effective_user.id}"
                            + (f"&uuid={_quote(picked)}" if picked else ""))
        nick = ((me or {}).get("data") or {}).get("nickname") if me and me.get("success") else None
        if not nick:
            await _reply(update, "Напишите ник: /profile Ivan_Medic\nСвой профиль без ника — после регистрации: /start")
            return
    prof = await _public(f"/api/v1/public/player/{_quote(nick)}")
    site = _site_url()
    rows = [[("🌐 Профиль на сайте", f"{site}/#player/{_quote(prof.get('nickname') or nick)}")]] if prof and site else None
    await _reply(update, tg_commands.format_profile(prof), rows)


def _site_url():
    u = str(getattr(config, "SITE_URL", "") or "").strip().rstrip("/")
    return u if u.startswith(("http://", "https://")) else ""


async def top_cmd(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    by, days = tg_commands.top_args(ctx.args)
    await _reply(update, tg_commands.format_top(await _public(tg_commands.top_path(by, days)), by, days, _site_url()))


async def _upcoming():
    """Ближайшие ивенты и турниры из публичного API; None — core не ответил."""
    news = await _public("/api/v1/public/news?limit=30")
    tours = await _public("/api/v1/public/tournaments")
    if news is None and tours is None:
        return None
    return tg_commands.upcoming(news, tours, int(time.time() * 1000))


async def events_cmd(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    items = await _upcoming()
    if items is None:
        await _reply(update, tg_commands.DOWN)
        return
    site = await _public("/api/v1/public/site") or {}
    now = int(time.time() * 1000)
    rows = [[(f"⏰ Напомнить: {it['title'][:40]}", reminders.button_data(it))] for it in items if it["at"] > now]
    await _reply(update, tg_commands.format_events(items, now, _site_url(), site.get("schedule") or ""), rows)


REMIND_REPLY = {"added": "Готово — напомню за 15 минут до начала: «{t}».", "again": "Уже напоминаю про «{t}».",
                "past": "«{t}» уже началось — заходи: лаунчер → «Играть».",
                "full": "Слишком много напоминаний — дождитесь ближайших.",
                "gone": "Этого события больше нет в расписании — список: /events"}


async def _remind(user_id, kind, item_id):
    """Записать напоминание; вернуть ответ игроку. Время берём из core, не из кнопки или ссылки."""
    items = await _upcoming()
    if items is None:
        return tg_commands.DOWN
    it = reminders.find(items, kind, item_id)
    if not it:
        return REMIND_REPLY["gone"]
    book = reminders.load()
    res = reminders.add(book, f"tg:{user_id}", it, int(time.time() * 1000))
    reminders.save(book)
    return REMIND_REPLY[res].format(t=it["title"])


async def remind_button(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    q = update.callback_query
    parsed = reminders.parse_button(q.data)
    if not parsed:
        await q.answer()
        return
    await q.answer(await _remind(update.effective_user.id, *parsed), show_alert=True)


async def remind_start(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    """Ссылки с сайта: t.me/<бот>?start=remind_n<id> — записать напоминание, ?start=p_<ник> — профиль игрока
    (меню /start в этих случаях не рисуется — auth_handlers.bot.handle_command_start их пропускает)."""
    arg = str(ctx.args[0]) if ctx.args else ""
    if arg.lower().startswith("p_"):
        ctx.args = [arg[2:]]
        await profile_cmd(update, ctx)
        return
    parsed = reminders.parse_start(arg)
    if parsed:
        await _reply(update, await _remind(update.effective_user.id, *parsed))


async def track_start(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    """Метка площадки из ссылки t.me/<бот>?start=<метка> — счётчик start_sources.py; меню /start работает как раньше."""
    if update.effective_user and ctx.args:
        try:
            start_sources.record(update.effective_user.id, ctx.args[0])
        except Exception as e:
            log.warning("[TG] метка /start: %s", e)


# ── Чат игроков: приветствие и защита от спам-ботов (tg_chat_guard.py) ──

_WARNED = set()


def _chat_id():
    return int(getattr(config, "TG_CHAT_ID", 0) or 0)


async def on_join(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    msg = update.effective_message
    if not msg or msg.chat_id != _chat_id():
        return
    links = await _public("/api/v1/public/site") or {}
    for u in msg.new_chat_members or []:
        if u.is_bot:
            continue
        tg_chat_guard.remember_join(msg.chat_id, u.id)
        try:
            sent = await msg.reply_text(tg_chat_guard.welcome_text(u.first_name, links), disable_web_page_preview=True)
            asyncio.create_task(_delete_later(sent, tg_chat_guard.WELCOME_TTL))
        except Exception as e:
            log.warning("[TG] приветствие: %s", e)


async def _delete_later(message, seconds):
    await asyncio.sleep(seconds)
    try:
        await message.delete()
    except Exception as e:
        log.warning("[TG] не удалить приветствие: %s", e)


async def guard_message(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    msg = update.effective_message
    user = update.effective_user
    if not msg or not user or msg.chat_id != _chat_id():
        return
    import time as _time
    types = [en.type for en in list(msg.entities or ()) + list(msg.caption_entities or ())]
    joined = tg_chat_guard.joined_at(msg.chat_id, user.id)
    if not tg_chat_guard.should_delete(msg.text or msg.caption or "", types, joined, _time.time(),
                                       is_admin=user.id in config.ADMIN_IDS):
        return
    try:
        await msg.delete()
    except Exception as e:
        log.warning("[TG] не удалить ссылку новичка: %s", e)
        return
    if (msg.chat_id, user.id) not in _WARNED:
        _WARNED.add((msg.chat_id, user.id))
        try:
            warn = await ctx.bot.send_message(msg.chat_id, f"{user.first_name}, первые {tg_chat_guard.NEWBIE_HOURS} ч "
                                              "новичкам нельзя слать ссылки — защита от спам-ботов. Правила: /rules")
            asyncio.create_task(_delete_later(warn, 60))
        except Exception as e:
            log.warning("[TG] предупреждение новичку: %s", e)

async def ping(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    await update.effective_message.reply_text("pong")

async def _error_handler(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    """Глобальный обработчик ошибок: лог + понятный ответ и возврат в меню (только в личке)."""
    import traceback
    tb = "".join(traceback.format_exception(type(ctx.error), ctx.error, ctx.error.__traceback__))
    log.error("[TG] error: %s", tb)
    try:
        if not isinstance(update, Update) or update.effective_user is None:
            return
        q = update.callback_query
        if q:
            try:
                await q.answer("⚠️ Что-то пошло не так — открываю меню")
            except Exception as e:
                log.warning("[TG] answer: %s", e)
        if update.effective_chat is None or update.effective_chat.type != "private":
            return
        from auth_handlers.bot import show, home_card
        from auth_handlers.session import get_session
        s = get_session(update.effective_user.id)
        s.reset()
        await show(s, ctx, await home_card(s), new=True)
    except Exception as e:
        log.error("[TG] обработчик ошибок сам упал: %s", e)

CMD_RETRY_SECONDS = 3600  # временная ошибка отправки: файл core ждёт повтора не дольше часа


def _cmd_failed(f, e, temporary):
    """Команда core не отправилась: при временной ошибке (сеть, лимит) файл оставляем до следующего опроса,
    иначе (или если файл старше CMD_RETRY_SECONDS) — удаляем, чтобы не повторять вечно."""
    try:
        age = time.time() - f.stat().st_mtime
    except OSError:
        return
    if temporary and age < CMD_RETRY_SECONDS:
        log.warning("[TG] cmd %s: временная ошибка, повтор позже: %s", f.name, e)
        return
    log.error("[TG] cmd %s: %s", f.name, e)
    try:
        f.unlink()
    except OSError as ue:
        log.warning("[TG] cmd %s: не удалить: %s", f.name, ue)


async def process_commands():
    hb_ticks = 0
    while True:
        for f in sorted(CMDS.glob("tg_*.json")):
            try:
                data = json.loads(f.read_text(encoding="utf-8"))
                action = data.get("action")
                if action == "send":
                    await app.bot.send_message(chat_id=int(data["chat_id"]), text=data["text"], parse_mode="HTML")
                elif action == "send_photo":
                    await app.bot.send_photo(chat_id=int(data["chat_id"]), photo=data["url"], caption=data.get("text"))
                elif action == "send_keyboard":
                    from telegram import InlineKeyboardMarkup, InlineKeyboardButton
                    kb = InlineKeyboardMarkup([
                        [InlineKeyboardButton(btn["text"], callback_data=btn["callback_data"])
                         for btn in row]
                        for row in data["keyboard"]
                    ])
                    await app.bot.send_message(chat_id=int(data["chat_id"]), text=data["text"],
                                               parse_mode="HTML", reply_markup=kb)
                f.unlink()
            except (TimedOut, RetryAfter) as e:
                _cmd_failed(f, e, temporary=True)
            except NetworkError as e:
                # BadRequest — тоже NetworkError, но повтор его не исправит
                _cmd_failed(f, e, temporary=not isinstance(e, BadRequest))
            except Exception as e:
                _cmd_failed(f, e, temporary=False)
        hb_ticks += 1
        if hb_ticks >= 30:
            hb_ticks = 0
            await _bot_heartbeat()
        await asyncio.sleep(config.POLL_INTERVAL)

_HANDLERS_ADDED = False


def _add_handlers():
    """Обработчики — один раз на процесс: run.py после падения зовёт start() повторно."""
    global _HANDLERS_ADDED
    if _HANDLERS_ADDED:
        return
    _HANDLERS_ADDED = True
    private, groups = filters.ChatType.PRIVATE, filters.ChatType.GROUPS
    # аккаунт — только в личке; в группе те же команды отвечают «в личке» со ссылкой на бота
    for name, fn in (("start", handle_command_start), ("register", handle_command_register),
                     ("password", handle_command_password), ("notify", handle_command_notify),
                     ("login", handle_command_login), ("logout", handle_command_logout),
                     ("myid", handle_command_myid)):
        app.add_handler(CommandHandler(name, fn, filters=private))
        app.add_handler(CommandHandler(name, private_only, filters=groups))
    app.add_handler(CommandHandler("help", help_cmd))
    app.add_handler(CommandHandler("ping", ping, filters=private))
    for name, fn in (("profile", profile_cmd), ("online", online_cmd), ("servers", servers_cmd),
                     ("seeding", seeding_cmd), ("quests", quests_cmd), ("links", links_cmd), ("rules", rules_cmd),
                     ("top", top_cmd), ("events", events_cmd)):
        app.add_handler(CommandHandler(name, fn))
    app.add_handler(CallbackQueryHandler(remind_button, pattern=r"^rem:"))
    app.add_handler(CallbackQueryHandler(handle_callback))
    # чат игроков — до всего остального и отдельной группой обработчиков (не мешает командам)
    app.add_handler(MessageHandler(filters.StatusUpdate.NEW_CHAT_MEMBERS, on_join), group=-1)
    app.add_handler(CommandHandler("start", track_start), group=-1)
    app.add_handler(CommandHandler("start", remind_start, filters=private), group=-2)
    app.add_handler(MessageHandler(filters.ChatType.GROUPS & ~filters.COMMAND, guard_message), group=-1)
    # ввод шагов (ник, пароль) — только в личке с ботом, не в группах
    app.add_handler(MessageHandler(filters.TEXT & ~filters.COMMAND & private, handle_message))
    app.add_error_handler(_error_handler)


async def start(shared_state=None):
    global SHARED
    SHARED = shared_state
    _add_handlers()

    loops = []
    try:
        await app.initialize()
        await app.start()

        # Drop stale getUpdates connections from any killed process
        await app.bot.delete_webhook(drop_pending_updates=True)
        await asyncio.sleep(0.5)

        await app.updater.start_polling()

        me = await app.bot.get_me()
        log.info("[Telegram] @%s (Pigeo Studios) ready", me.username)
        # описание и меню команд бот при старте больше не трогает: py tg_profile.py (сухой прогон) → --apply

        # задачи, а не голые корутины: при падении одной остальные отменяем, иначе после повтора start() их станет две
        loops = [asyncio.create_task(c) for c in (
            process_commands(), notify_loop(), reports_loop(), seeding_call_loop(), news_loop(),
            tournament_loop(), countdown_loop(), reminders_loop(), news_dm_loop(), match_loop())]
        await asyncio.gather(*loops)
    finally:
        for t in loops:
            t.cancel()
        await _stop_app()


async def _stop_app():
    """Остановить то, что успело запуститься (повтор start() после падения начнёт с initialize())."""
    for name, running, stop in (("updater", app.updater.running, app.updater.stop),
                                ("app", app.running, app.stop)):
        if running:
            try:
                await stop()
            except Exception as e:
                log.warning("[TG] остановка %s: %s", name, e)
    try:
        await app.shutdown()
    except Exception as e:
        log.warning("[TG] shutdown: %s", e)

async def _api_get(path):
    try:
        headers = {"Authorization": f"Bearer {config.CORE_API_KEY}"}
        async with httpx.AsyncClient(timeout=5) as h:
            r = await h.get(f"{config.CORE_API_URL}{path}", headers=headers)
            return r.json()
    except Exception as e:
        log.warning("[TG] GET %s: %s", _log_path(path), e)
        return None

async def reports_loop():
    """Новые жалобы игроков → чат модераторов (config.TG_REPORTS_CHAT_ID; 0 — выключено). Этап 10a."""
    chat_id = int(getattr(config, "TG_REPORTS_CHAT_ID", 0) or 0)
    if not chat_id:
        log.warning("[TG] TG_REPORTS_CHAT_ID не задан — жалобы в Telegram не пересылаются")
        return
    while True:
        try:
            for r in await reports_feed.poll_new("telegram", _api_get):
                await app.bot.send_message(chat_id=chat_id, text=reports_feed.format_text(r, html=True), parse_mode="HTML")
            # этап 7 беты: «Баг или идея» из игры — в тот же чат
            for r in await reports_feed.poll_feedback("telegram", _api_get):
                await app.bot.send_message(chat_id=chat_id, text=reports_feed.format_feedback(r, html=True), parse_mode="HTML")
        except Exception as e:
            log.error("[TG] reports loop error: %s", e)
        await asyncio.sleep(30)

async def seeding_call_loop():
    """Призыв «нас уже N из M»: в config.TG_CALL_CHAT_ID (пусто/0 — в чат не шлём) и лично подписчикам
    «Сбор на бой» (auth_handlers/subs.py, не чаще раза в 3 ч). Этап 9 беты."""
    chat_id = int(getattr(config, "TG_CALL_CHAT_ID", 0) or 0)
    if not chat_id:
        log.warning("[TG] TG_CALL_CHAT_ID не задан — призыв в чат выключен, личные «Сбор на бой» работают")
    minutes = getattr(config, "SEEDING_CALL_MINUTES", seeding_call.DEFAULT_MINUTES)

    async def fetch():
        data = await seeding_call.fetch_public(_api_get)
        if data is not None:
            data = dict(data, _html=True)
        return data

    async def send(text):
        if chat_id:
            await app.bot.send_message(chat_id=chat_id, text=text, parse_mode="HTML")
        due = subs.seeding_due()
        if due:
            await _notify_all(due, text + "\n\n<i>Отключить: /notify</i>",
                              preview=True)

    while True:
        try:
            await seeding_call.tick("telegram", fetch, send, minutes=minutes)
        except Exception as e:
            log.error("[TG] seeding call error: %s", e)
        await asyncio.sleep(seeding_call.POLL_SECONDS)

async def news_loop():
    """Новости core (пульт PWP / веб-модерация) → чат Telegram (HTML, картинка превью). Каналы — см. news_feed.py."""
    chat_id = int(getattr(config, "TG_NEWS_CHAT_ID", 0) or getattr(config, "TG_CALL_CHAT_ID", 0) or 0)
    if not chat_id:
        log.warning("[TG] чат новостей не задан — рассылка новостей в Telegram выключена")
        return
    site = getattr(config, "SITE_URL", "")

    async def send(n):
        from telegram import InlineKeyboardButton, InlineKeyboardMarkup
        btns = news_feed.buttons(site, await news_feed.fetch_site(_api_get))
        kb = InlineKeyboardMarkup([[InlineKeyboardButton(t, url=u) for t, u in btns]]) if btns else None
        photo = news_feed.telegram_photo(n)
        if photo:  # картинка и короткий текст — фото с подписью
            try:
                await app.bot.send_photo(chat_id=chat_id, photo=photo[0], caption=photo[1], parse_mode="HTML", reply_markup=kb)
                photo = "sent"
            except Exception as e:  # Telegram не скачал картинку — шлём текстом с превью
                log.warning("[TG] фото новости не ушло (%s) — шлю текстом", e)
        if photo != "sent":
            await app.bot.send_message(chat_id=chat_id, text=news_feed.format_telegram(n, site, with_link=not btns),
                                       parse_mode="HTML", reply_markup=kb)
        log.info("[TG] новость разослана: %s", n.get('title'))

    while True:
        try:
            await news_feed.tick("telegram", lambda: news_feed.fetch_public(_api_get), send, "notifyTg")
        except Exception as e:
            log.error("[TG] news loop error: %s", e)
        await asyncio.sleep(news_feed.POLL_SECONDS)

async def countdown_loop():
    """Обратный отсчёт до открытия (LAUNCH_AT в config.py; пусто — выключено) — в чат новостей. launch_countdown.py."""
    chat_id = int(getattr(config, "TG_NEWS_CHAT_ID", 0) or getattr(config, "TG_CALL_CHAT_ID", 0) or 0)
    if not launch_countdown.launch_at(config) or not chat_id:
        return
    site = getattr(config, "SITE_URL", "")

    async def get_links():
        return dict(await news_feed.fetch_site(_api_get), siteUrl=site)

    async def send(post):
        from telegram import InlineKeyboardButton, InlineKeyboardMarkup
        links = await get_links()
        btns = news_feed.buttons(site, links)
        kb = InlineKeyboardMarkup([[InlineKeyboardButton(t, url=u) for t, u in btns]]) if btns else None
        await app.bot.send_message(chat_id=chat_id, text=launch_countdown.format_telegram(post, links, with_link=not btns),
                                   parse_mode="HTML", reply_markup=kb)

    while True:
        try:
            await launch_countdown.tick("telegram", launch_countdown.launch_at(config), send, links=get_links)
        except Exception as e:
            log.warning("[TG] обратный отсчёт: %s", e)
        await asyncio.sleep(launch_countdown.POLL_SECONDS)

async def tournament_loop():
    """События турниров core → чат новостей. См. tournament_feed.py."""
    chat_id = int(getattr(config, "TG_NEWS_CHAT_ID", 0) or getattr(config, "TG_CALL_CHAT_ID", 0) or 0)
    if not chat_id:
        return
    site = getattr(config, "SITE_URL", "")

    async def send(ev):
        await app.bot.send_message(chat_id=chat_id, text=tournament_feed.format_telegram(ev, site), parse_mode="HTML")

    while True:
        try:
            await tournament_feed.tick("telegram", _api_get, send)
        except Exception as e:
            log.error("[TG] tournament loop error: %s", e)
        await asyncio.sleep(tournament_feed.POLL_SECONDS)

async def notify_loop():
    """Рассылка подписчикам уведомлений о старте игр (флаги шедулера)."""
    keys = {"warmup": None, "start": None, "online": None}
    while True:
        try:
            if SHARED:
                status = await SHARED.get_status()
                if status:
                    ids = subs.subscribers("session")
                    if ids:
                        if status.get("ping_warmup"):
                            key = status.get("next_game") or "?"
                            if keys["warmup"] != key:
                                keys["warmup"] = key
                                await _notify_all(ids, _session_text("🟡 <b>Скоро бой</b> — до старта сессии меньше часа.", status))
                        if status.get("ping_start"):
                            key = status.get("session_id") or status.get("next_game") or "?"
                            if keys["start"] != key:
                                keys["start"] = key
                                await _notify_all(ids, _session_text("🟢 <b>Сервер запускается</b> — сессия начинается, заходите.", status))
                        if status.get("ping_online"):
                            key = status.get("session_id") or "?"
                            if keys["online"] != key:
                                keys["online"] = key
                                await _notify_all(ids, _session_text("🟢 <b>Бой идёт</b> — заходите в лаунчер.", status))
                    if not any(status.get(k) for k in ("ping_warmup", "ping_start", "ping_online")):
                        keys = {"warmup": None, "start": None, "online": None}
        except Exception as e:
            log.error("[TG] notify error: %s", e)
        await asyncio.sleep(10)

def _session_text(head, status):
    """Уведомление о сессии: заголовок + описание шедулера (если есть) + как отписаться."""
    desc = str((status or {}).get("description") or "").strip()
    return head + (f"\n\n{desc}" if desc else "") + "\n\nЛаунчер → «Играть». <i>Отключить: /notify</i>"


async def _notify_all(ids, text, preview=False, loud=False):
    """Рассылка в личку; в тихие часы (subs.quiet) — без звука, кроме loud (напоминание, о котором просили сами)."""
    from telegram.error import Forbidden, BadRequest
    unsubscribe = subs.unsubscribe
    for uid in ids:
        try:
            await app.bot.send_message(uid, text, parse_mode="HTML", disable_notification=not loud and subs.quiet(),
                                       disable_web_page_preview=not preview)
        except Forbidden:
            unsubscribe(uid)  # бот заблокирован — иначе вечные повторы рассылки
            log.info("[TG] подписчик %s заблокировал бота — отписан", uid)
        except BadRequest as e:
            if "chat not found" in str(e).lower():
                unsubscribe(uid)
            log.warning("[TG] рассылка %s: %s", uid, e)
        except Exception as e:
            log.warning("[TG] рассылка %s: %s", uid, e)
        await asyncio.sleep(0.05)  # лимит Telegram ~30 сообщений/с


async def reminders_loop():
    """Раз в минуту: кому пора напомнить об ивенте (reminders.py); время сверяется с core — перенос подхватывается."""
    while True:
        try:
            if any(k.startswith("tg:") for k in reminders.load()):
                items = await _upcoming()
                now = int(time.time() * 1000)
                book = reminders.load()  # заново и без await до save: книгу правит и Discord-бот
                if items is not None:
                    reminders.reschedule(book, {(i["kind"], i["id"]): i["at"] for i in items})
                due = reminders.due(book, now, "tg:")
                reminders.save(book)
                for who, r in due:
                    await _notify_all([int(who[3:])], reminders.text(r, now, _site_url()), loud=True)
        except Exception as e:
            log.error("[TG] reminders loop error: %s", e)
        await asyncio.sleep(60)


async def news_dm_loop():
    """Новости — подписчикам «Новости» в личку (тот же флаг notifyTg, что у канала; старые при первом запуске не шлём)."""
    site = getattr(config, "SITE_URL", "")

    async def send(n):
        ids = subs.subscribers("news")
        if ids:
            await _notify_all(ids, news_feed.format_telegram(n, site, with_link=True) + "\n\n<i>Отключить: /notify</i>",
                              preview=True)

    while True:
        try:
            await news_feed.tick("telegram_dm", lambda: news_feed.fetch_public(_api_get), send, "notifyTg")
        except Exception as e:
            log.error("[TG] news dm loop error: %s", e)
        await asyncio.sleep(news_feed.POLL_SECONDS)


async def match_loop():
    """«Бой начался» — подписчикам: лобби ушло в матч (по /public/seeding, раз в минуту; не чаще раза в 2 ч)."""
    prev = None
    while True:
        try:
            cur = await _public("/api/v1/public/seeding")
            if cur is not None:
                if prev is not None and subs.match_started(prev, cur):
                    ids = subs.match_due()
                    if ids:
                        m = cur.get("match") or {}
                        await _notify_all(ids, f"⚔ <b>Бой начался</b>: {tg_commands.e(m.get('map'))}, "
                                               f"{tg_commands.e(tg_commands.mode_name(m.get('mode')))}.\n"
                                               "Можно зайти в идущий бой: лаунчер → «Играть».\n\n<i>Отключить: /notify</i>")
                prev = cur
        except Exception as e:
            log.error("[TG] match loop error: %s", e)
        await asyncio.sleep(60)
