"""Аккаунт в Telegram-боте — вариант A «Одна карточка» (docs/TG_BOT_UX.md).

Одно сообщение-карточка (panel_id) перерисовывается по кнопкам; тексты и кнопки — `cards.py`, правила — `rules.py`,
шаг ввода переживает перезапуск (`session.py`), подписки — `subs.py`. Аккаунт — только в личке: в группе
аккаунтные команды отвечают «в личке» со ссылкой на бота (`telegram_bot.py`).
"""
import config
from telegram import Update
from telegram.error import BadRequest
from telegram.ext import ContextTypes

import tg_commands
from . import cards, rules, subs
from .session import State, get_session, save, touch, ADMIN_STATES, SECRET_STATES, TEXT_STATES
from .utils import api_get, api_call
from .screens.admin import AdminScreen
from .screens.base import markup, NAV_BACK, NAV_HOME, NAV_CANCEL
import logging
log = logging.getLogger(__name__)

ADMIN = AdminScreen()


def site_url():
    return getattr(config, "SITE_URL", "") or ""


# ── Данные core ───────────────────────────────────────────

async def public(path):
    r = await api_get(path)
    return r.get("data") if r.get("success") else None


async def load_account(session):
    """Аккаунт по Telegram из core; False — не привязан (или core молчит).

    На Telegram владельца/админа бывает несколько аккаунтов: берётся выбранный кнопкой «Сменить аккаунт»
    (`picked_uuid`), иначе core отдаёт главный."""
    from urllib.parse import quote
    pick = f"&uuid={quote(session.picked_uuid)}" if session.picked_uuid else ""
    r = await api_get(f"/api/v1/auth/profile-by-tg?telegram_id={session.uid}{pick}")
    d = r.get("data") if r.get("success") else None
    if not d:
        session.authorized = False
        session.uuid = session.nickname = ""
        session.role = "user"
        session.accounts = []
        return False
    session.authorized = True
    session.accounts = [a for a in (d.get("accounts") or []) if a.get("uuid")]
    session.uuid = d.get("uuid", "")
    session.nickname = d.get("nickname") or d.get("login") or ""
    session.role = d.get("role", "user")
    session.twofa_enabled = bool(d.get("2fa_enabled"))
    if not d.get("privacy_accepted") and session.uuid:  # старый аккаунт: согласие — при первом заходе в бота
        await api_call("/api/v1/auth/accept-privacy", {"uuid": session.uuid})
    return True


def is_admin(session):
    return session.is_admin or session.uid in getattr(config, "ADMIN_IDS", [])


async def home_card(session):
    online = cards.online_line(await public("/api/v1/public/online"))
    if not await load_account(session):
        return cards.welcome(online)
    from urllib.parse import quote
    prof = await public(f"/api/v1/public/player/{quote(session.nickname)}") if session.nickname else None
    return cards.menu(session.nickname, cards.profile_summary(await _with_quests(session, prof)), online, is_admin(session),
                      switch_to=(next_account(session) or {}).get("nickname"))


def next_account(session):
    """Следующий аккаунт на этом Telegram (по кругу) или None, если он один."""
    accs = session.accounts
    if len(accs) < 2:
        return None
    i = next((k for k, a in enumerate(accs) if a.get("uuid") == session.uuid), -1)
    return accs[(i + 1) % len(accs)]


async def _my_quests(session):
    """Задания недели с прогрессом — только свои (/api/v1/quests/<uuid> по ключу бота); в публичном профиле их нет."""
    if not session.uuid:
        return None
    r = await api_get(f"/api/v1/quests/{session.uuid}")
    return ((r or {}).get("data") or {}).get("quests") if (r or {}).get("success") else None


async def _with_quests(session, prof):
    qs = await _my_quests(session) if prof is not None else None
    return {**prof, "quests": qs} if qs else prof


# ── Карточка-панель ───────────────────────────────────────

async def show(session, ctx, card, msg=None, new=False):
    """Нарисовать карточку: правкой нажатого сообщения/панели или новым сообщением (старая панель удаляется)."""
    text, rows = card
    mk = markup(rows)
    target = getattr(msg, "message_id", None) or (None if new else session.panel_id)
    if target:
        try:
            await ctx.bot.edit_message_text(text, chat_id=session.uid, message_id=target, parse_mode="HTML",
                                            reply_markup=mk, disable_web_page_preview=True)
            session.panel_id = target
            save()
            return
        except BadRequest as e:
            if "not modified" in str(e).lower():
                return
            log.warning("[TG] панель не правится (%s) — шлю новую", e)
    if new and session.panel_id:
        try:
            await ctx.bot.delete_message(session.uid, session.panel_id)
        except Exception as e:  # старше 48 ч или уже удалена — не страшно
            log.warning("[TG] старая панель не удалена: %s", e)
    sent = await ctx.bot.send_message(session.uid, text, parse_mode="HTML", reply_markup=mk,
                                      disable_web_page_preview=True)
    session.panel_id = sent.message_id
    save()


async def send_password(session, ctx, password):
    """Пароль — отдельным сообщением под карточкой (с кнопкой «Я сохранил — удалить»)."""
    text, rows = cards.password_message(session.nickname or session.reg_nick, password)
    await ctx.bot.send_message(session.uid, text, parse_mode="HTML", reply_markup=markup(rows))


# ── Команды (только личка; группы — telegram_bot.private_only) ──

async def handle_command_start(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    session = get_session(update.effective_user.id)
    session.reset()
    arg = (ctx.args or [""])[0].lower() if ctx.args else ""
    if arg.startswith(("remind_", "p_")):  # напоминание / профиль с сайта — отвечает telegram_bot.remind_start
        return
    if arg == "register":
        return await _start_registration(session, ctx, update.effective_user.username, new=True)
    if arg.startswith("link_"):  # «Привязать Telegram» из личного кабинета сайта: одноразовый код в ссылке
        return await _link_telegram(session, ctx, arg[len("link_"):])
    if arg in ("password", "notify") and await load_account(session):
        card = cards.new_password() if arg == "password" else cards.notify(subs.of(session.uid))
        return await show(session, ctx, card, new=True)
    await show(session, ctx, await home_card(session), new=True)


async def handle_command_register(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    session = get_session(update.effective_user.id)
    session.reset()
    await _start_registration(session, ctx, update.effective_user.username, new=True)


async def handle_command_password(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    session = get_session(update.effective_user.id)
    session.reset()
    if not await load_account(session):
        return await show(session, ctx, cards.welcome(), new=True)
    await show(session, ctx, cards.new_password(), new=True)


async def handle_command_notify(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    session = get_session(update.effective_user.id)
    session.reset()
    await show(session, ctx, cards.notify(subs.of(session.uid)), new=True)


async def handle_command_login(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    session = get_session(update.effective_user.id)
    session.reset()
    if await load_account(session):
        return await show(session, ctx, await home_card(session), new=True)
    session.state = State.LEGACY_LOGIN
    await show(session, ctx, cards.legacy_login(), new=True)


async def handle_command_logout(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    await update.effective_message.reply_text(
        "Отвязать Telegram от аккаунта может только администрация: так никто не заведёт второй аккаунт на "
        "тот же Telegram. Сменить пароль — /password.")


async def handle_command_myid(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    u = update.effective_user
    await update.effective_message.reply_text(
        f"🆔 Ваш Telegram ID: <code>{u.id}</code>", parse_mode="HTML")


async def _link_telegram(session, ctx, code):
    r = await api_call("/api/v1/auth/tg/link", {"code": code, "telegramId": session.uid})
    if not r.get("success"):
        return await show(session, ctx, cards.error_card(rules.translate_error(r.get("error"))), new=True)
    nick = (r.get("data") or {}).get("nickname") or ""
    await load_account(session)
    log.info("[TG] Telegram привязан по ссылке к аккаунту %s", nick)
    await show(session, ctx, cards.tg_linked(nick), new=True)


async def _start_registration(session, ctx, username, msg=None, new=False):
    if await load_account(session):
        return await show(session, ctx, await home_card(session), msg=msg, new=new)
    session.state = State.REG_NICK
    touch(session)
    await show(session, ctx, cards.reg_nick(rules.suggest_nick(username)), msg=msg, new=new)


# ── Кнопки ────────────────────────────────────────────────

async def handle_callback(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    session = get_session(update.effective_user.id)
    q = update.callback_query
    if session.processing:
        try:
            await q.answer("Секунду…")
        except Exception as e:
            log.warning("[TG] answer: %s", e)
        return
    session.processing = True
    try:
        try:
            await q.answer()
        except Exception as e:
            log.warning("[TG] answer: %s", e)
        await _callback(update, ctx, session, q)
        touch(session)
        save()
    finally:
        session.processing = False


async def _callback(update, ctx, session, q):
    data = q.data or ""
    msg = q.message
    if msg is not None and msg.chat.type != "private":
        return  # старые панели в группах — молча (аккаунт только в личке)

    if data.startswith("ip_confirm_"):
        return await _ip_confirm(q, data, update.effective_user.id)
    if data == cards.PW_DELETE:
        try:
            await msg.delete()
        except Exception as e:
            await q.answer("Удалите сообщение вручную — Telegram не дал")
            log.warning("[TG] пароль не удалён: %s", e)
        return

    # админ-экран
    if data == cards.ADMIN or data.startswith("admin:") or (data == NAV_BACK and session.state in ADMIN_STATES):
        if not is_admin(session):
            await load_account(session)  # роль могли выдать после запуска бота
        if not is_admin(session):
            session.reset()
            return await show(session, ctx, await home_card(session), msg=msg)
        if data == cards.ADMIN or data == NAV_BACK:
            return await _admin_result("admin", session, ctx, msg)
        return await _admin_result(await _maybe_await(ADMIN.on_callback(data, session, ctx)), session, ctx, msg)

    if data in (NAV_HOME, NAV_CANCEL, NAV_BACK, cards.HOME):
        session.reset()
        return await show(session, ctx, await home_card(session), msg=msg)

    if data == cards.SWITCH:
        session.reset()
        nxt = next_account(session)
        if nxt:
            session.picked_uuid = nxt["uuid"]
        return await show(session, ctx, await home_card(session), msg=msg)

    if data == cards.CREATE:
        session.reset()
        return await _start_registration(session, ctx, update.effective_user.username, msg=msg)
    if data.startswith("reg:"):
        return await _reg_callback(data, session, ctx, msg)
    if data.startswith("acc:"):
        return await _acc_callback(data, session, ctx, msg)
    if data.startswith("notify:toggle"):
        kind = data.rsplit(":", 1)[1]
        if kind in subs.KINDS:
            on = subs.toggle(session.uid, kind)
            if data.startswith("notify:toggle_done"):
                await load_account(session)
                return await show(session, ctx, cards.reg_done(session.nickname, await public("/api/v1/public/site"),
                                                               site_url(), notify_on=on), msg=msg)
        return await show(session, ctx, cards.notify(subs.of(session.uid)), msg=msg)
    if data.startswith("go:"):
        session.reset()
        return await show(session, ctx, await _page(data, session), msg=msg)
    # кнопки старых панелей (до переделки) — в меню
    session.reset()
    await show(session, ctx, await home_card(session), msg=msg)


async def _page(data, session):
    links = await public("/api/v1/public/site")
    if data == cards.ONLINE:
        body = tg_commands.format_online(await public("/api/v1/public/online"))
        seeding = await public("/api/v1/public/seeding")
        if seeding:
            body += "\n\n" + tg_commands.format_seeding(seeding)
        return cards.wrap(body, extra=[[("🔄 Обновить", cards.ONLINE)]])
    if data == cards.QUESTS:
        return cards.wrap(await _quests_text(session), extra=[[("🔄 Обновить", cards.QUESTS)]])
    if data == cards.LINKS:
        return cards.wrap(tg_commands.format_links(links, site_url()),
                          extra=[[("📜 Правила", cards.RULES), ("📜 Что мы храним", cards.PRIVACY)]])
    if data == cards.RULES:
        import tg_chat_guard
        return cards.wrap(tg_chat_guard.rules_text(), extra=[[("⬅ Ссылки", cards.LINKS)]])
    if data == cards.PRIVACY:
        return cards.privacy()
    if data == cards.LEGACY:
        if await load_account(session):
            return await home_card(session)
        session.state = State.LEGACY_LOGIN
        return cards.legacy_login()
    if data == cards.NOTIFY:
        return cards.notify(subs.of(session.uid))
    # дальше — только с аккаунтом
    if not await load_account(session):
        return cards.welcome(cards.online_line(await public("/api/v1/public/online")))
    if data == cards.PLAY:
        return cards.play(session.nickname, links, site_url())
    if data == cards.PROFILE:
        from urllib.parse import quote
        prof = await public(f"/api/v1/public/player/{quote(session.nickname)}")
        body = tg_commands.format_profile(await _with_quests(session, prof))
        return cards.profile(body, session.nickname, site_url())
    if data == cards.ACCESS:
        return cards.access(session.twofa_enabled)
    return await home_card(session)


async def _quests_text(session):
    if session.uuid or await load_account(session):
        qs = await _my_quests(session) or []
        if qs:
            return "\n".join(["🎯 <b>Задания недели</b> — ваш прогресс"]
                             + [tg_commands.quest_line(q, with_progress=True) for q in qs])
    return tg_commands.format_quests(await public("/api/v1/public/quests"))


async def _reg_callback(data, session, ctx, msg):
    if await load_account(session):
        session.reset()
        return await show(session, ctx, await home_card(session), msg=msg)
    if data.startswith("reg:take:"):
        return await _reg_nick(data[len("reg:take:"):], session, ctx, msg)
    if not session.reg_nick:  # шаг потерян — начать с ника
        session.state = State.REG_NICK
        return await show(session, ctx, cards.reg_nick(), msg=msg)
    if data == "reg:gen":
        return await _register(session, ctx, rules.generate_password(), generated=True, msg=msg)
    if data == "reg:own":
        session.state = State.REG_OWN
        return await show(session, ctx, cards.own_password(), msg=msg)


async def _acc_callback(data, session, ctx, msg):
    if not await load_account(session):
        session.reset()
        return await show(session, ctx, await home_card(session), msg=msg)
    if data in ("acc:newpass", "acc:stolen"):
        session.reset()
        session.stolen = data == "acc:stolen"
        return await show(session, ctx, cards.new_password(session.stolen), msg=msg)
    if data == "acc:gen":
        return await _set_password(session, ctx, rules.generate_password(), generated=True, msg=msg)
    if data == "acc:own":
        session.state = State.NEW_OWN
        return await show(session, ctx, cards.own_password(back=cards.ACCESS), msg=msg)
    if data == "acc:2fa":
        r = await api_call("/api/v1/auth/toggle-2fa", {"uuid": session.uuid, "enabled": not session.twofa_enabled})
        if r.get("success"):
            session.twofa_enabled = not session.twofa_enabled
        else:
            return await show(session, ctx, cards.error_card(rules.translate_error(r.get("error")), cards.ACCESS), msg=msg)
        return await show(session, ctx, cards.access(session.twofa_enabled), msg=msg)


async def _ip_confirm(q, data, tg_id):
    parts = data.split("_")
    if len(parts) != 4 or parts[3] not in ("allow", "deny") or not parts[2].isdigit():
        return
    resp = await api_call("/api/v1/auth/confirm-ip",
                          {"confirmId": int(parts[2]), "action": parts[3], "telegramId": tg_id})
    if resp.get("success"):
        text = ("✅ Вход разрешён — можно играть." if parts[3] == "allow"
                else "❌ Вход запрещён, этот адрес заблокирован на час. Смените пароль: /password")
    else:
        text = f"❌ {rules.translate_error(resp.get('error'))}"
    try:
        await q.edit_message_text(text)
    except Exception as e:
        log.warning("[TG] ip confirm: %s", e)


# ── Текст (шаги ввода, только личка) ──────────────────────

async def handle_message(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    session = get_session(update.effective_user.id)
    if session.processing:
        return
    session.processing = True
    try:
        if session.state not in TEXT_STATES:
            await update.message.reply_text(cards.unknown_text())
            return
        secret = session.state in SECRET_STATES
        text = (update.message.text or "").strip()
        try:  # чат чистый: ввод шага удаляем, пароль — обязательно
            await update.message.delete()
        except Exception as e:
            if secret:
                await update.message.reply_text("⚠️ Не смог удалить сообщение с паролем — удалите его сами.")
            log.warning("[TG] ввод не удалён: %s", e)
        await _text(text, session, ctx)
        touch(session)
        save()
    finally:
        session.processing = False


async def _text(text, session, ctx):
    st = session.state
    if st in ADMIN_STATES:
        if is_admin(session):
            return await _admin_result(await _maybe_await(ADMIN.on_text(text, session, ctx)), session, ctx, None)
        session.reset()
        return await show(session, ctx, await home_card(session))
    if st == State.REG_NICK:
        return await _reg_nick(text, session, ctx, None)
    if st in (State.REG_OWN, State.NEW_OWN):
        nick = session.reg_nick if st == State.REG_OWN else session.nickname
        back = cards.CANCEL if st == State.REG_OWN else cards.ACCESS
        err = rules.password_error(text, nick)
        if err:
            return await show(session, ctx, cards.own_password(error=rules.translate_error(err), back=back))
        session.pass_first = text
        session.state = State.REG_REPEAT if st == State.REG_OWN else State.NEW_REPEAT
        return await show(session, ctx, cards.own_password(repeat=True, back=back))
    if st in (State.REG_REPEAT, State.NEW_REPEAT):
        reg = st == State.REG_REPEAT
        if not session.pass_first or text != session.pass_first:
            session.pass_first = ""
            session.state = State.REG_OWN if reg else State.NEW_OWN
            return await show(session, ctx, cards.own_password(error=rules.translate_error("password_mismatch"),
                                                               back=cards.CANCEL if reg else cards.ACCESS))
        session.pass_first = ""
        if reg:
            return await _register(session, ctx, text, generated=False)
        return await _set_password(session, ctx, text, generated=False)
    if st == State.LEGACY_LOGIN:
        session.legacy_login = text[:32]
        session.state = State.LEGACY_PASS
        return await show(session, ctx, cards.legacy_password(session.legacy_login))
    if st == State.LEGACY_PASS:
        r = await api_call("/api/v1/auth/link-telegram",
                           {"login": session.legacy_login, "password": text, "telegramId": session.uid})
        if not r.get("success"):
            session.state = State.LEGACY_LOGIN
            return await show(session, ctx, cards.legacy_login(rules.translate_error(r.get("error"))))
        session.reset()
        return await show(session, ctx, await home_card(session))


async def _reg_nick(nick, session, ctx, msg):
    nick = nick.strip().lstrip("@")
    err = rules.nick_error(nick)
    if not err:
        r = await api_get("/api/v1/auth/check-login", {"login": nick})
        if not r.get("success"):
            err = r.get("error") or "unavailable"
        elif not (r.get("data") or {}).get("available", False):
            err = (r.get("data") or {}).get("error") or "login already taken"
    if err:
        session.state = State.REG_NICK
        return await show(session, ctx, cards.reg_nick(error=rules.translate_error(err), nick=nick), msg=msg)
    session.reg_nick = nick
    session.state = State.REG_PASS
    await show(session, ctx, cards.reg_password(nick), msg=msg)


async def _register(session, ctx, password, generated, msg=None):
    nick = session.reg_nick
    r = await api_call("/api/v1/auth/register", {"login": nick, "password": password, "telegramId": session.uid,
                                                 "acceptPrivacy": True})
    if not r.get("success"):
        err = r.get("error")
        if err in ("login already taken", "nick_length", "nick_chars"):
            session.state = State.REG_NICK
            return await show(session, ctx, cards.reg_nick(error=rules.translate_error(err), nick=nick), msg=msg)
        if err == "telegram account already registered":
            session.reset()
            return await show(session, ctx, await home_card(session), msg=msg)
        session.state = State.REG_PASS
        return await show(session, ctx, cards.error_card(rules.translate_error(err), cards.CREATE), msg=msg)
    session.reset()
    await load_account(session)
    session.nickname = session.nickname or nick
    links = await public("/api/v1/public/site")
    await show(session, ctx, cards.reg_done(session.nickname, links, site_url(),
                                            notify_on=subs.of(session.uid).get("seeding"), generated=generated), msg=msg)
    if generated:
        await send_password(session, ctx, password)
    log.info("[TG] зарегистрирован аккаунт %s", session.nickname)


async def _set_password(session, ctx, password, generated, msg=None):
    stolen = session.stolen
    r = await api_call("/api/v1/auth/tg/set-password",
                       {"telegramId": session.uid, "uuid": session.uuid or session.picked_uuid, "newPassword": password,
                        "revokeSessions": stolen})
    if not r.get("success"):
        session.state = State.NEW_OWN
        return await show(session, ctx, cards.own_password(error=rules.translate_error(r.get("error")),
                                                           back=cards.ACCESS), msg=msg)
    session.reset()
    await show(session, ctx, cards.password_changed(stolen, generated), msg=msg)
    if generated:
        await send_password(session, ctx, password)


# ── Админ-экран (старый Screen-контракт) ──────────────────

async def _maybe_await(x):
    return await x if hasattr(x, "__await__") else x


async def _admin_result(result, session, ctx, msg):
    if result is None:
        return
    if isinstance(result, str):
        if result == "admin":
            return await show(session, ctx, ADMIN.render(session), msg=msg)
        session.reset()
        return await show(session, ctx, await home_card(session), msg=msg)
    text, second = result
    if isinstance(second, str):
        return await _admin_result(second, session, ctx, msg)
    await show(session, ctx, (text, second), msg=msg)
