import asyncio, json, httpx
from pathlib import Path
from telegram import Update
from telegram.ext import Application, CommandHandler, MessageHandler, CallbackQueryHandler, filters, ContextTypes
import config
import reports_feed
import seeding_call
import news_feed
import tournament_feed
from auth_handlers import handle_callback, handle_message, handle_command_start, handle_command_myid, handle_command_login, handle_command_logout, handle_command_register
from auth_handlers.utils import launcher_sign
from auth_handlers.screens.notify import subscribers as notify_subscribers

BASE = Path(__file__).parent.resolve()
CMDS = BASE / config.COMMANDS_DIR
app = Application.builder().token(config.TELEGRAM_TOKEN).build()

# Общее состояние с шедулером (статус сервера, флаги уведомлений)
SHARED = None

async def _bot_heartbeat():
    try:
        headers = {"Authorization": f"Bearer {config.CORE_API_KEY}", "Content-Type": "application/json", "X-PWP-Sign": launcher_sign("/api/v1/network/bot-heartbeat")}
        async with httpx.AsyncClient(timeout=5) as h:
            await h.post(f"{config.CORE_API_URL}/api/v1/network/bot-heartbeat", headers=headers, json={"name": "telegram"})
    except: pass

async def help_cmd(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    await update.message.reply_text(
        "/start — главное меню\n/register — регистрация\n/login — вход\n/logout — выход\n"
        "/help — это сообщение\n/ping — проверить бота\n/myid — мой Telegram ID")

async def ping(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    await update.message.reply_text("pong" if True else "pang")

async def _error_handler(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    """Глобальный обработчик ошибок: лог + аварийный возврат в главное меню."""
    import traceback
    tb = "".join(traceback.format_exception(type(ctx.error), ctx.error, ctx.error.__traceback__))
    print(f"[TG] error: {tb}")
    try:
        if not update:
            return
        q = getattr(update, "callback_query", None)
        if q:
            try: await q.answer("⚠️ Произошла ошибка")
            except Exception: pass
        user = update.effective_user
        if user is None:
            return
        from auth_handlers.bot import router, _render_to
        from auth_handlers.session import get_session
        s = get_session(user.id)
        s.reset()
        screen = router.get("main")
        if q:
            await _render_to(screen, s, ctx, q.message)
    except Exception:
        pass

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
            except Exception as e:
                print(f"[TG] cmd error: {e}")
                f.unlink()
        hb_ticks += 1
        if hb_ticks >= 30:
            hb_ticks = 0
            await _bot_heartbeat()
        await asyncio.sleep(config.POLL_INTERVAL)

async def start(shared_state=None):
    global SHARED
    SHARED = shared_state
    app.add_handler(CommandHandler("start", handle_command_start))
    app.add_handler(CommandHandler("register", handle_command_register))
    app.add_handler(CommandHandler("help", help_cmd))
    app.add_handler(CommandHandler("ping", ping))
    app.add_handler(CommandHandler("myid", handle_command_myid))
    app.add_handler(CommandHandler("login", handle_command_login))
    app.add_handler(CommandHandler("logout", handle_command_logout))
    app.add_handler(CallbackQueryHandler(handle_callback))
    app.add_handler(MessageHandler(filters.TEXT & ~filters.COMMAND, handle_message))
    app.add_error_handler(_error_handler)

    await app.initialize()
    await app.start()

    # Drop stale getUpdates connections from any killed process
    await app.bot.delete_webhook(drop_pending_updates=True)
    await asyncio.sleep(0.5)

    await app.updater.start_polling()

    me = await app.bot.get_me()
    print(f"[Telegram] @{me.username} (Pigeo Studios) ready")

    try:
        await asyncio.gather(process_commands(), notify_loop(), reports_loop(), seeding_call_loop(), news_loop(), tournament_loop())
    finally:
        await app.updater.stop()
        await app.stop()
        await app.shutdown()

async def _api_get(path):
    try:
        headers = {"Authorization": f"Bearer {config.CORE_API_KEY}", "X-PWP-Sign": launcher_sign(path.split("?")[0])}
        async with httpx.AsyncClient(timeout=5) as h:
            r = await h.get(f"{config.CORE_API_URL}{path}", headers=headers)
            return r.json()
    except Exception as e:
        print(f"[TG] GET {path}: {e}")
        return None

async def reports_loop():
    """Новые жалобы игроков → чат модераторов (config.TG_REPORTS_CHAT_ID; 0 — выключено). Этап 10a."""
    chat_id = int(getattr(config, "TG_REPORTS_CHAT_ID", 0) or 0)
    if not chat_id:
        print("[TG] TG_REPORTS_CHAT_ID не задан — жалобы в Telegram не пересылаются")
        return
    while True:
        try:
            for r in await reports_feed.poll_new("telegram", _api_get):
                await app.bot.send_message(chat_id=chat_id, text=reports_feed.format_text(r, html=True), parse_mode="HTML")
            # этап 7 беты: «Баг или идея» из игры — в тот же чат
            for r in await reports_feed.poll_feedback("telegram", _api_get):
                await app.bot.send_message(chat_id=chat_id, text=reports_feed.format_feedback(r, html=True), parse_mode="HTML")
        except Exception as e:
            print(f"[TG] reports loop error: {e}")
        await asyncio.sleep(30)

async def seeding_call_loop():
    """Призыв «нас уже N из M» в config.TG_CALL_CHAT_ID (пусто/0 — выключено). Этап 9 беты."""
    chat_id = int(getattr(config, "TG_CALL_CHAT_ID", 0) or 0)
    if not chat_id:
        print("[TG] TG_CALL_CHAT_ID не задан — призыв при половине онлайна выключен")
        return
    minutes = getattr(config, "SEEDING_CALL_MINUTES", seeding_call.DEFAULT_MINUTES)

    async def fetch():
        data = await seeding_call.fetch_public(_api_get)
        if data is not None:
            data = dict(data, _html=True)
        return data

    async def send(text):
        await app.bot.send_message(chat_id=chat_id, text=text, parse_mode="HTML")

    while True:
        try:
            await seeding_call.tick("telegram", fetch, send, minutes=minutes)
        except Exception as e:
            print(f"[TG] seeding call error: {e}")
        await asyncio.sleep(seeding_call.POLL_SECONDS)

async def news_loop():
    """Новости core (пульт PWP / веб-модерация) → чат Telegram (HTML, картинка превью). Каналы — см. news_feed.py."""
    chat_id = int(getattr(config, "TG_NEWS_CHAT_ID", 0) or getattr(config, "TG_CALL_CHAT_ID", 0) or 0)
    if not chat_id:
        print("[TG] чат новостей не задан — рассылка новостей в Telegram выключена")
        return
    site = getattr(config, "SITE_URL", "")

    async def send(n):
        await app.bot.send_message(chat_id=chat_id, text=news_feed.format_telegram(n, site), parse_mode="HTML")
        print(f"[TG] новость разослана: {n.get('title')}")

    while True:
        try:
            await news_feed.tick("telegram", lambda: news_feed.fetch_public(_api_get), send, "notifyTg")
        except Exception as e:
            print(f"[TG] news loop error: {e}")
        await asyncio.sleep(news_feed.POLL_SECONDS)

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
            print(f"[TG] tournament loop error: {e}")
        await asyncio.sleep(tournament_feed.POLL_SECONDS)

async def notify_loop():
    """Рассылка подписчикам уведомлений о старте игр (флаги шедулера)."""
    keys = {"warmup": None, "start": None, "online": None}
    while True:
        try:
            if SHARED:
                status = await SHARED.get_status()
                if status:
                    subs = notify_subscribers()
                    if subs:
                        if status.get("ping_warmup"):
                            key = status.get("next_game") or "?"
                            if keys["warmup"] != key:
                                keys["warmup"] = key
                                await _notify_all(subs, "🟡 <b>Скоро игра!</b>\n\nДо старта меньше часа. Собирайтесь!")
                        if status.get("ping_start"):
                            key = status.get("session_id") or status.get("next_game") or "?"
                            if keys["start"] != key:
                                keys["start"] = key
                                await _notify_all(subs, "🟢 <b>Сервер запускается!</b>\n\nСессия начинается — заходите в игру!")
                        if status.get("ping_online"):
                            key = status.get("session_id") or "?"
                            if keys["online"] != key:
                                keys["online"] = key
                                desc = (status.get("description") or "").replace("\n", "\n")
                                await _notify_all(subs, f"🟢 <b>Игра идёт!</b>\n\n{desc}")
                    if not any(status.get(k) for k in ("ping_warmup", "ping_start", "ping_online")):
                        keys = {"warmup": None, "start": None, "online": None}
        except Exception as e:
            print(f"[TG] notify error: {e}")
        await asyncio.sleep(10)

async def _notify_all(ids, text):
    from telegram.error import Forbidden, BadRequest
    from auth_handlers.screens.notify import unsubscribe
    for uid in ids:
        try:
            await app.bot.send_message(uid, text, parse_mode="HTML")
        except Forbidden:
            unsubscribe(uid)  # бот заблокирован — иначе вечные повторы рассылки
            print(f"[TG] подписчик {uid} заблокировал бота — отписан")
        except BadRequest as e:
            if "chat not found" in str(e).lower():
                unsubscribe(uid)
            print(f"[TG] рассылка {uid}: {e}")
        except Exception as e:
            print(f"[TG] рассылка {uid}: {e}")
        await asyncio.sleep(0.05)  # лимит Telegram ~30 сообщений/с
