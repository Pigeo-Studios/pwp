"""Карточки бота (вариант A, docs/TG_BOT_UX.md): тексты и кнопки без сети и без telegram — чистые функции.

Каждая функция возвращает (html, rows); rows — ряды кнопок-кортежей (подпись, данные): данные с http(s):// —
кнопка-ссылка, иначе callback_data. В Telegram их переводит `screens.base.as_rows`.
"""
import html

import tg_commands
from . import rules

# callback_data
HOME = "go:home"
CREATE = "go:create"
PLAY = "go:play"
PROFILE = "go:profile"
ONLINE = "go:online"
QUESTS = "go:quests"
NOTIFY = "go:notify"
ACCESS = "go:access"
LINKS = "go:links"
RULES = "go:rules"
PRIVACY = "go:privacy"
LEGACY = "go:legacy"
SWITCH = "go:switch"  # следующий аккаунт на этом Telegram (альты владельца/админов)
ADMIN = "screen:admin"
CANCEL = "nav:cancel"
PW_DELETE = "pw:del"
COPY = "copy:"  # = screens.base.COPY: кнопка «скопировать текст» (не callback)

REPO_LATEST = "https://github.com/Pigeo-Studios/Pwpfiles/releases/latest"


def e(s):
    return html.escape(str(s if s is not None else ""))


def _url(u):
    u = str(u or "").strip()
    return u if u.startswith(("http://", "https://")) else ""


def launcher_url(links):
    return _url((links or {}).get("launcherUrl")) or REPO_LATEST


def link_buttons(links, site_url=""):
    """Ряды кнопок-ссылок Discord / канал / сайт — только те, что заданы в site core."""
    links = links or {}
    row = [(label, u) for label, u in (("💬 Discord", _url(links.get("discordUrl"))),
                                       ("📢 Канал", _url(links.get("telegramUrl"))),
                                       ("🌐 Сайт", _url(site_url))) if u]
    return [row] if row else []


def online_line(d):
    """Одна строка «кто в игре» для карточек; None — core не ответил (строку не показываем)."""
    if not d:
        return None
    n = int(d.get("online") or 0)
    fights = [s for s in d.get("servers") or [] if s.get("map")]
    if fights:
        s = fights[0]
        return (f"🟢 Сейчас в игре: {n} · идёт бой «{e(s.get('map'))}», "
                f"{e(tg_commands.mode_name(s.get('mode')))}")
    if not d.get("servers"):
        return "⚪ Серверы сейчас выключены — расписание в /links"
    return f"🟢 Сейчас в игре: {n}"


# ── Новичок ───────────────────────────────────────────────

def welcome(online=None):
    text = ("🎮 <b>PWP — Squad в Minecraft</b>\n\n"
            "Командная тактика: отряды с лидером, точки и тикеты, медики, ФОБы, техника. "
            "Бесплатно, лицензия Minecraft не нужна.\n\n"
            "<b>Как начать — 3 шага, ~5 минут:</b>\n"
            "1. Аккаунт — здесь или на сайте, 1 минута\n"
            "2. Лаунчер — скачать и войти\n"
            "3. «Играть» — сервер подключится сам\n")
    if online:
        text += f"\n{online}\n"
    text += "\n<i>Нажимая «Создать аккаунт», вы принимаете правила игры и политику данных.</i>"
    return text, [[("📝 Создать аккаунт", CREATE)],
                  [("🔗 Ссылки", LINKS), ("🟢 Кто в игре", ONLINE)],
                  [("📜 Что мы храним", PRIVACY), ("🔑 У меня есть аккаунт", LEGACY)]]


PRIVACY_TEXT = ("📜 <b>Что мы храним</b>\n\n"
                "• ник, пароль (только в зашифрованном виде) и ваш Telegram ID — чтобы вы могли войти и "
                "восстановить пароль;\n"
                "• IP-адрес и идентификатор компьютера — защита от читеров и мультиаккаунтов;\n"
                "• статистику боёв и данные античита.\n\n"
                "Данные нужны только для работы игры. Мы не передаём их третьим лицам и не шлём рекламу. "
                "Удалить аккаунт — напишите администрации.")


def privacy(back=HOME):
    return PRIVACY_TEXT, [[("⬅ Назад", back)]]


def reg_nick(suggestion=None, error=None, nick=None):
    text = "📝 <b>Шаг 1 из 2 — ник в игре</b>\n\n"
    if error:
        text += f"❌ {e(error)}\n\n"
    text += (f"{rules.NICK_MIN}–{rules.NICK_MAX} символов: латиница, цифры, «_». "
             "Ник видят все, сменить его потом нельзя.\n\n"
             "<b>Напишите ник ответным сообщением.</b>")
    rows = []
    if suggestion and suggestion != nick:
        rows.append([(f"Взять «{suggestion}»", f"reg:take:{suggestion}")])
    rows.append([("✖ Отмена", CANCEL)])
    return text, rows


def reg_password(nick):
    return (f"🔐 <b>Шаг 2 из 2 — пароль для лаунчера</b>\n\n"
            f"Ник: <b>{e(nick)}</b>\n\n"
            "Бот может придумать надёжный пароль за вас — так проще всего. "
            "Или придумайте свой: от 8 символов."), \
        [[("🎲 Придумай за меня", "reg:gen")], [("✍️ Введу свой", "reg:own")],
         [("⬅ Назад к нику", CREATE), ("✖ Отмена", CANCEL)]]


def own_password(repeat=False, error=None, back=CANCEL):
    if repeat:
        text = "🔐 <b>Повторите пароль</b>\n\n"
    else:
        text = f"🔐 <b>Напишите пароль</b> — от {rules.PASSWORD_MIN} символов, не совпадает с ником.\n\n"
    if error:
        text = f"❌ {e(error)}\n\n" + text
    text += "Сообщение с паролем я сразу удалю из чата."
    return text, [[("✖ Отмена", back)]]


def password_message(nick, password):
    """Отдельное сообщение с паролем (не карточка: карточка меняется, пароль не должен пропасть)."""
    # Без спойлера: тап по <code> под спойлером только раскрывает его и не копирует. Кнопки copy_text — надёжно на
    # всех клиентах; само сообщение игрок удаляет кнопкой.
    return (f"🔑 <b>Данные для входа в лаунчер</b>\n\n"
            f"Логин: <code>{e(nick)}</code>\n"
            f"Пароль: <code>{e(password)}</code>\n\n"
            "Скопируйте кнопками ниже или нажатием на текст. Сохраните пароль — потом удалите это сообщение."), \
        [[("📋 Логин", COPY + str(nick)), ("📋 Пароль", COPY + str(password))],
         [("🗑 Я сохранил — удалить", PW_DELETE)]]


def reg_done(nick, links=None, site_url="", notify_on=False, generated=False):
    text = (f"✅ <b>Аккаунт {e(nick)} создан</b>\n\n"
            + ("Пароль — в сообщении ниже, сохраните его.\n\n" if generated else "")
            + "<b>Дальше:</b>\n"
              "1. Скачайте лаунчер — кнопка ниже\n"
              f"2. Войдите: логин <code>{e(nick)}</code> и ваш пароль\n"
              "3. Нажмите «Играть» — IP вводить не нужно\n\n"
              "Забудете пароль — новый можно задать здесь же: «🔐 Пароль и вход».")
    rows = [[("📥 Скачать лаунчер", launcher_url(links))],
            [(("🔔 Звать на бои: вкл" if notify_on else "🔕 Звать на бои: выкл"), "notify:toggle_done:seeding")]]
    rows += link_buttons(links, site_url)
    rows.append([("🏠 Меню", HOME)])
    return text, rows


# ── Игрок ─────────────────────────────────────────────────

def profile_summary(p):
    """«⭐ 7 ур. (40%) · 🎯 задания 2 из 3» из публичного профиля; '' — профиля нет."""
    if not p:
        return ""
    parts = []
    if p.get("level") is not None:
        prog = p.get("levelProgress")
        parts.append(f"⭐ {p['level']} ур." + (f" ({int(round(float(prog) * 100))}%)" if prog is not None else ""))
    qs = p.get("quests") or []
    if qs:
        parts.append(f"🎯 задания {sum(1 for q in qs if q.get('done'))} из {len(qs)}")
    return " · ".join(parts)


def menu(nick, summary="", online=None, is_admin=False, switch_to=None):
    text = f"👤 <b>{e(nick)}</b>\n"
    if summary:
        text += f"{summary}\n"
    if online:
        text += f"{online}\n"
    rows = [[("🎮 Как зайти в игру", PLAY), ("👤 Профиль", PROFILE)],
            [("🟢 Онлайн", ONLINE), ("🎯 Задания", QUESTS)],
            [("🔔 Уведомления", NOTIFY), ("🔐 Пароль и вход", ACCESS)],
            [("🔗 Ссылки и правила", LINKS)]]
    if switch_to:
        rows.append([(f"🔁 Сменить аккаунт → {switch_to}", SWITCH)])
    if is_admin:
        rows.append([("⚙️ Админ", ADMIN)])
    return text, rows


def play(nick, links=None, site_url=""):
    text = ("🎮 <b>Как зайти в игру</b>\n\n"
            "1. Скачайте и установите лаунчер PWP\n"
            f"2. Войдите: логин <code>{e(nick)}</code> и пароль\n"
            "3. Нажмите «Играть» — сервер подключится сам, IP вводить не нужно\n\n"
            "Микрофон желателен: в игре встроен голосовой чат, отряд говорит голосом.\n"
            "Не помните пароль — «🔐 Пароль и вход» → «Новый пароль».")
    rows = [[("📥 Скачать лаунчер", launcher_url(links))]] + link_buttons(links, site_url)
    rows.append([("🔐 Пароль и вход", ACCESS), ("🏠 Меню", HOME)])
    return text, rows


def wrap(body, back=HOME, extra=None):
    """Карточка из готового текста tg_commands (онлайн, задания, ссылки…) с кнопкой «Меню»."""
    rows = list(extra or [])
    rows.append([("🏠 Меню", back)])
    return body, rows


def profile(body, nick, site_url=""):
    extra = []
    site = _url(site_url)
    if site and nick:
        extra.append([("🌐 Профиль на сайте", f"{site.rstrip('/')}/#player/{nick}")])
    extra.append([("🔄 Обновить", PROFILE)])
    return wrap(body, extra=extra)


def access(twofa):
    state = "включено ✅" if twofa else "выключено"
    return ("🔐 <b>Пароль и вход</b>\n\n"
            "• <b>Новый пароль</b> — если забыли или хотите сменить. Старый не нужен: "
            "аккаунт привязан к вашему Telegram.\n"
            f"• <b>Подтверждать вход с нового устройства</b> — {state}. Когда лаунчер входит с нового "
            "компьютера или сети, я пришлю код или кнопку «Это я».\n"
            "• <b>В аккаунт зашёл не я</b> — новый пароль и выход из всех лаунчеров."), \
        [[("🔄 Новый пароль", "acc:newpass")],
         [(("🔓 Не подтверждать вход" if twofa else "🛡 Подтверждать вход"), "acc:2fa")],
         [("🚨 В аккаунт зашёл не я", "acc:stolen")],
         [("🏠 Меню", HOME)]]


def new_password(stolen=False):
    head = ("🚨 <b>Защитим аккаунт</b>\n\nЗадайте новый пароль — после этого все лаунчеры выйдут из аккаунта.\n\n"
            if stolen else "🔄 <b>Новый пароль</b>\n\n")
    return head + "Бот может придумать надёжный пароль или вы введёте свой.", \
        [[("🎲 Придумай за меня", "acc:gen")], [("✍️ Введу свой", "acc:own")], [("⬅ Назад", ACCESS)]]


def password_changed(stolen=False, generated=False):
    text = "✅ <b>Пароль изменён</b>\n\n"
    if generated:
        text += "Новый пароль — в сообщении ниже.\n"
    if stolen:
        text += "Все лаунчеры вышли из аккаунта. Войдите заново с новым паролем.\n"
    else:
        text += "Войдите в лаунчере с новым паролем.\n"
    return text, [[("🔐 Пароль и вход", ACCESS), ("🏠 Меню", HOME)]]


def notify(subs):
    """subs — {"seeding": bool, "session": bool, "news": bool, "match": bool}."""
    def mark(on):
        return "✅" if on else "▫️"
    return ("🔔 <b>Уведомления</b>\n\n"
            f"{mark(subs.get('seeding'))} <b>Сбор на бой</b> — когда до боя не хватает нескольких человек "
            "(не чаще раза в 3 часа).\n"
            f"{mark(subs.get('match'))} <b>Бой начался</b> — лобби ушло в матч, можно зайти в идущий бой "
            "(не чаще раза в 2 часа).\n"
            f"{mark(subs.get('session'))} <b>Сессии по расписанию</b> — за час до старта и когда сервер "
            "запустился.\n"
            f"{mark(subs.get('news'))} <b>Новости</b> — обновления и ивенты, как в канале.\n\n"
            "С 23:00 до 10:00 МСК приходят без звука. Напоминания об ивентах — кнопкой в /events.\n"
            "Код входа, «вход с нового IP», бан и разбан приходят всегда."), \
        [[(f"{mark(subs.get('seeding'))} Сбор на бой", "notify:toggle:seeding"),
          (f"{mark(subs.get('match'))} Бой начался", "notify:toggle:match")],
         [(f"{mark(subs.get('session'))} Сессии", "notify:toggle:session"),
          (f"{mark(subs.get('news'))} Новости", "notify:toggle:news")],
         [("🏠 Меню", HOME)]]


# ── Старый аккаунт без Telegram ───────────────────────────

def legacy_login(error=None):
    text = "🔑 <b>Привязать аккаунт</b>\n\n"
    if error:
        text += f"❌ {e(error)}\n\n"
    text += ("Если аккаунт создан раньше и не привязан к Telegram, напишите его <b>логин</b>.\n"
             "Нет аккаунта — вернитесь и нажмите «Создать аккаунт».")
    return text, [[("✖ Отмена", CANCEL)]]


def legacy_password(login):
    return (f"🔑 <b>Привязать аккаунт</b>\n\nЛогин: <b>{e(login)}</b>\n\n"
            "Напишите пароль от этого аккаунта. Сообщение я сразу удалю."), [[("✖ Отмена", CANCEL)]]


# ── Общее ─────────────────────────────────────────────────

def tg_linked(nick):
    """Telegram привязан по ссылке из личного кабинета сайта."""
    return (f"✅ <b>Telegram привязан к аккаунту {e(nick)}</b>\n\n"
            "Теперь здесь можно задать новый пароль, включить код входа (2FA) и получать уведомления."), \
        [[("🏠 Меню", HOME)]]


def error_card(text, back=HOME):
    return f"❌ {e(text)}", [[("🏠 Меню", back)]]


def unknown_text():
    """Ответ на текст вне шага ввода — вместо новой панели на каждое сообщение."""
    return "Я понимаю кнопки и команды. Меню — /start, все команды — /help."


def private_only(bot_username, start_arg=""):
    """Ответ в группе на аккаунтную команду: аккаунт — только в личке."""
    url = f"https://t.me/{bot_username}" + (f"?start={start_arg}" if start_arg else "")
    return "Аккаунт и пароль — только в личке с ботом, не в общем чате.", [[("✉️ Открыть бота", url)]]
