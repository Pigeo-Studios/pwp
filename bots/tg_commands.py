"""Команды Telegram-бота для игроков — тексты из публичного API core (без ключа), чистые функции (test_community.py).

/profile [ник] — уровень, бои, K/D, любимая роль, задания недели (без ника — свой, если аккаунт привязан к Telegram)
/online — онлайн и идущие бои; /servers — состояние серверов; /seeding — сколько не хватает до боя;
/quests — задания недели; /links — лаунчер, сайт, Discord, канал, бот; /rules — правила чата;
/top [показатель] [7|30|всё] — таблица лидеров (публичное /leaders, всё время — /top); /events — что скоро (ивенты и
турниры) с кнопкой «Напомнить» (reminders.py). Discord берёт эти же тексты через to_markdown().
Меню команд (кнопка «/» в Telegram) — COMMANDS (личка) и GROUP_COMMANDS (группы); ставит их не бот при старте,
а `py tg_profile.py` (сухой прогон, затем --apply).
"""
import html
import re
from datetime import datetime, timedelta, timezone

COMMANDS = [
    ("start", "Меню: аккаунт, лаунчер, онлайн"),
    ("profile", "Мой профиль или /profile <ник>"),
    ("online", "Кто сейчас в игре"),
    ("quests", "Задания недели"),
    ("top", "Лидеры: /top kills 30"),
    ("events", "Ивенты и турниры — напомню"),
    ("password", "Новый пароль для лаунчера"),
    ("notify", "Уведомления о боях"),
    ("links", "Лаунчер, сайт, Discord, канал"),
    ("help", "Все команды"),
]
GROUP_COMMANDS = [
    ("online", "Кто сейчас в игре"),
    ("seeding", "Сколько не хватает до боя"),
    ("quests", "Задания недели"),
    ("top", "Лидеры: /top kills 30"),
    ("events", "Ивенты и турниры"),
    ("profile", "Профиль игрока: /profile <ник>"),
    ("links", "Лаунчер, сайт, Discord, канал"),
    ("rules", "Правила чата"),
]
EXTRA_HELP = [("servers", "Состояние серверов"), ("seeding", "Сколько не хватает до боя"), ("rules", "Правила чата"),
              ("register", "Создать аккаунт"), ("login", "Привязать старый аккаунт без Telegram"),
              ("myid", "Мой Telegram ID")]

MODES = {"aas": "Наступление", "raas": "Случайное наступление", "invasion": "Вторжение", "micro": "Плацдарм",
         "skirmish": "Стычка", "warmup": "Разминка", "training": "Стрельбище"}
QUESTS = {"matches": "Сыграть {n} матчей (от 5 минут)", "kills": "Убить {n} врагов", "captures": "Захватить {n} точек",
          "revives": "Поднять {n} союзников", "logistics": "Набрать {n} очков логистики (подвоз и стройка)"}
STATUS = {"ok": "🟢 норма", "lag": "🟡 просадка", "bad": "🔴 лагает", "nodata": "⚪ нет данных", "down": "⚫ выключен"}
NICK = re.compile(r"^[A-Za-z0-9_]{1,16}$")
DOWN = "Сервер статистики недоступен — попробуйте позже."


def e(s):
    return html.escape(str(s if s is not None else ""))


def players(n):
    n = int(n or 0)
    a, b = abs(n) % 100, abs(n) % 10
    if 10 < a < 20:
        return f"{n} игроков"
    if b == 1:
        return f"{n} игрок"
    if 1 < b < 5:
        return f"{n} игрока"
    return f"{n} игроков"


def mode_name(m):
    return MODES.get(str(m or "").lower(), str(m or "—"))


def help_text(private=True):
    if not private:
        return "\n".join(["<b>Команды PWP</b>"] + [f"/{c} — {e(d)}" for c, d in GROUP_COMMANDS]
                         + ["", "Аккаунт, пароль и уведомления — в личке с ботом: /start"])
    seen = {c for c, _ in COMMANDS}
    lines = ["<b>Команды PWP</b>"] + [f"/{c} — {e(d)}" for c, d in COMMANDS]
    lines += [f"/{c} — {e(d)}" for c, d in EXTRA_HELP if c not in seen]
    lines += ["", "Всё то же — кнопками в меню: /start"]
    return "\n".join(lines)


def format_online(d):
    if not d:
        return DOWN
    out = [f"👥 <b>Онлайн: {int(d.get('online') or 0)}</b>"]
    servers = d.get("servers") or []
    if not servers:
        out.append("Серверы сейчас выключены. Расписание — /links → сайт.")
    for s in servers:
        line = f"🖥 {e(s.get('name'))}: {players(s.get('online'))}"
        if s.get("map"):
            line += f" — ⚔ {e(s.get('map'))}, {e(mode_name(s.get('mode')))}"
            if s.get("blueFaction") and s.get("redFaction"):
                line += f" ({e(s.get('blueFaction'))} против {e(s.get('redFaction'))})"
        out.append(line)
    return "\n".join(out)


def format_servers(d):
    if not d:
        return DOWN
    out = ["🩺 <b>Состояние серверов</b>"]
    servers = d.get("servers") or []
    if not servers:
        out.append("Серверы сейчас выключены.")
    for s in servers:
        line = f"{STATUS.get(s.get('status'), '⚪')} — {e(s.get('name'))}"
        if s.get("tps") is not None:
            line += f", TPS {s.get('tps')}"
        if s.get("stability") is not None:
            line += f", стабильность за час {s.get('stability')}%"
        out.append(line)
    if d.get("db") is False:
        out.append("⚠️ База данных не отвечает — прогресс может не сохраняться.")
    return "\n".join(out)


def format_seeding(d):
    if not d:
        return DOWN
    if not d.get("available"):
        return "Лобби сейчас выключено. Расписание боёв — на сайте (/links)."
    online = int(d.get("online") or 0)
    m = d.get("match")
    if m and m.get("map"):
        return (f"⚔ Идёт бой: {e(m.get('map'))}, {e(mode_name(m.get('mode')))} — {players(m.get('players'))}.\n"
                f"Всего в сети: {online}. Заходи: лаунчер → «Играть».")
    goal = d.get("goal") or {}
    need, target = int(goal.get("need") or 0), int(goal.get("target") or 0)
    if goal.get("kind") in (None, "NONE") or need <= 0:
        return f"В сети {players(online)}. Заходи: лаунчер → «Играть»."
    what = "до «Плацдарма»" if goal.get("kind") == "MICRO" else "до боя"
    return f"🔥 Нас {online} из {target} — {what} не хватает <b>{players(need)}</b>.\nЗаходи: лаунчер → «Играть»."


def _ends(ms):
    try:
        return datetime.fromtimestamp(int(ms) / 1000, tz=timezone.utc).astimezone().strftime("%d.%m %H:%M")
    except (TypeError, ValueError, OSError):
        return ""


def quest_line(q, with_progress=False):
    text = QUESTS.get(q.get("kind"), str(q.get("kind"))).format(n=q.get("target"))
    reward = f"+{q.get('rewardXp', 0)} XP · +{q.get('rewardCoins', 0)} Coins"
    if with_progress:
        mark = "✅" if q.get("done") else f"{q.get('progress', 0)}/{q.get('target')}"
        return f"• {e(text)} — {mark} ({reward})"
    return f"• {e(text)} ({reward})"


def format_quests(d):
    if not d:
        return DOWN
    qs = d.get("quests") or []
    if not qs:
        return "Заданий на эту неделю нет."
    out = ["🎯 <b>Задания недели</b> — одни на всех"] + [quest_line(q) for q in qs]
    if d.get("endsAt"):
        out.append(f"Смена заданий: {_ends(d['endsAt'])}. Свой прогресс — /profile.")
    return "\n".join(out)


def format_profile(p):
    if not p:
        return "Игрок не найден. Ник — как в игре: /profile Ivan_Medic"
    out = [f"👤 <b>{e(p.get('nickname'))}</b>"]
    lvl = p.get("level")
    if lvl is not None:
        prog = p.get("levelProgress")
        out.append(f"⭐ Уровень {lvl}" + (f" ({int(round(float(prog) * 100))}% до следующего)" if prog is not None else ""))
    if p.get("founder") is True:
        out.append("🏅 Основатель — играл в бете")
    if p.get("hidden") is True:  # приватность профиля (core Privacy): цифры боёв игрок открыл не всем
        out.append("🔒 Статистику игрок скрыл в настройках приватности")
    else:
        out.append(f"⚔ Боёв: {p.get('matches', 0)} · побед: {p.get('wins', 0)} · K/D {p.get('kd', 0)}")
        out.append(f"🩹 Подъёмов: {p.get('revives', 0)} · 🚩 захватов: {p.get('captures', 0)}")
    if p.get("favoriteRole"):
        out.append(f"🎖 Любимая роль: {e(p.get('favoriteRole'))}")
    qs = p.get("quests") or []
    if qs:
        out.append("\n🎯 <b>Задания недели</b>")
        out += [quest_line(q, with_progress=True) for q in qs]
    return "\n".join(out)


def format_links(s, site_url=""):
    if s is None:
        return DOWN
    rows = [("🎮 Лаунчер", s.get("launcherUrl")), ("🌐 Сайт", site_url), ("💬 Discord", s.get("discordUrl")),
            ("📢 Канал", s.get("telegramUrl")), ("🤖 Бот PWP", s.get("botUrl"))]
    out = ["🔗 <b>Ссылки PWP</b>"]
    for label, url in rows:
        url = str(url or "").strip()
        if url.startswith(("http://", "https://")):
            out.append(f'{label}: <a href="{e(url)}">{e(url)}</a>')
    if s.get("schedule"):
        out.append(f"🗓 {e(s.get('schedule'))}")
    return "\n".join(out)


def nick_arg(args):
    """Ник из аргументов команды или None (битый ввод — тоже None: молча не ищем)."""
    if not args:
        return None
    n = str(args[0]).strip().lstrip("@")
    return n if NICK.match(n) else ""


# ── Таблица лидеров: /top [показатель] [7|30|всё] ──

TOP_BY = {"score": "очкам", "kills": "убийствам", "kd": "K/D", "wins": "победам", "revives": "подъёмам",
          "captures": "захватам"}
TOP_WORDS = {"очки": "score", "очкам": "score", "убийства": "kills", "фраги": "kills", "kd": "kd", "к/д": "kd",
             "k/d": "kd", "победы": "wins", "подъёмы": "revives", "подъемы": "revives", "медик": "revives",
             "захваты": "captures", "точки": "captures"}
PERIODS = {7: "за неделю", 30: "за месяц", 0: "за всё время"}
PERIOD_WORDS = {"7": 7, "неделя": 7, "week": 7, "30": 30, "месяц": 30, "month": 30, "0": 0, "всё": 0, "все": 0,
                "all": 0, "всевремя": 0}
TOP_LIMIT = 10


def top_args(args):
    """(показатель, дни) из аргументов команды в любом порядке; незнакомое — по умолчанию (очки, неделя)."""
    by, days = "score", 7
    for a in args or []:
        w = str(a).strip().lower()
        if w in TOP_BY:
            by = w
        elif w in TOP_WORDS:
            by = TOP_WORDS[w]
        elif w in PERIOD_WORDS:
            days = PERIOD_WORDS[w]
    return by, days


def top_path(by, days, limit=TOP_LIMIT):
    return f"/api/v1/public/leaders?days={int(days)}&by={by}&limit={int(limit)}"


def _top_value(r, by):
    if by == "kd":
        return f"K/D {r.get('kd', 0)} ({r.get('kills', 0)}/{r.get('deaths', 0)})"
    return f"{r.get(by, 0)}"


def format_top(rows, by="score", days=7, site_url="", more=None):
    """more — строка-подсказка про другие показатели (Discord — свои параметры by/days); None — команды Telegram."""
    if rows is None:
        return DOWN
    head = f"🏆 <b>Лидеры по {e(TOP_BY.get(by, by))} — {e(PERIODS.get(days, ''))}</b>"
    if not rows:
        return head + "\nЗа этот срок боёв в зачёт ещё нет. Разминка и стрельбище в таблицу не идут."
    medals = {1: "🥇", 2: "🥈", 3: "🥉"}
    out = [head]
    for r in rows[:TOP_LIMIT]:
        place = int(r.get("place") or 0)
        out.append(f"{medals.get(place, f'{place}.')} {e(r.get('nickname'))} — {e(_top_value(r, by))}"
                   f" · боёв {int(r.get('matches') or 0)}")
    if by == "kd":
        out.append("<i>K/D — от 3 боёв за срок.</i>")
    if more is None:
        more = "Другие: " + " ".join(f"/top {k}" for k in TOP_BY if k != by) + " · срок: 7, 30, всё"
    if more:
        out.append(e(more))
    site = str(site_url or "").strip()
    if site.startswith(("http://", "https://")):
        out.append(f'<a href="{e(site.rstrip("/"))}/#top">Вся таблица на сайте</a>')
    return "\n".join(out)


# ── Что скоро: ивенты (новости с тегом event и временем) и турниры ──

MSK = timezone(timedelta(hours=3))
TOUR_LIVE = ("FINISHED", "CANCELLED", "DRAFT")


def upcoming(news, tournaments, now_ms, limit=5):
    """Ближайшие ивенты и турниры: [{kind: n|t, id, title, at}], по времени; прошедшие (кроме идущих) — нет."""
    items = []
    for n in news or []:
        at = n.get("startsAt")
        if n.get("tag") == "event" and isinstance(at, (int, float)) and at > now_ms - 2 * 3600_000:
            items.append({"kind": "n", "id": int(n.get("id") or 0), "title": str(n.get("title") or ""), "at": int(at)})
    for t in tournaments or []:
        at = t.get("startsAt")
        if isinstance(at, (int, float)) and at > now_ms - 3600_000 and str(t.get("status") or "") not in TOUR_LIVE:
            items.append({"kind": "t", "id": int(t.get("id") or 0), "title": str(t.get("title") or t.get("name") or ""),
                          "at": int(at)})
    items.sort(key=lambda x: x["at"])
    return items[:limit]


def when_msk(ms, now_ms=None):
    d = datetime.fromtimestamp(int(ms) / 1000, tz=MSK)
    if now_ms is not None:
        today = datetime.fromtimestamp(int(now_ms) / 1000, tz=MSK).date()
        if d.date() == today:
            return f"сегодня в {d:%H:%M} МСК"
        if (d.date() - today).days == 1:
            return f"завтра в {d:%H:%M} МСК"
    return f"{d:%d.%m} в {d:%H:%M} МСК"


def site_anchor(item):
    return f"#news/{item['id']}" if item["kind"] == "n" else f"#tournaments/{item['id']}"


def format_events(items, now_ms, site_url="", schedule=""):
    out = ["📅 <b>Скоро в PWP</b>"]
    if not items:
        out.append("Ближайших ивентов и турниров пока нет — объявим в канале и здесь.")
    site = str(site_url or "").strip().rstrip("/")
    for it in items:
        kind = "Ивент" if it["kind"] == "n" else "Турнир"
        line = f"• <b>{e(it['title'])}</b> — {kind.lower()}, {e(when_msk(it['at'], now_ms))}"
        if it["at"] <= now_ms:
            line += " · <b>идёт</b>"
        if site.startswith(("http://", "https://")):
            line += f' · <a href="{e(site)}/{site_anchor(it)}">подробнее</a>'
        out.append(line)
    if schedule:
        out.append(f"🗓 Бои по расписанию: {e(schedule)}")
    if items:
        out.append("Кнопка «Напомнить» — пришлю сообщение за 15 минут до начала.")
    return "\n".join(out)


# ── Discord: те же тексты в его разметке ──

_TAG_A = re.compile(r'<a href="([^"]+)">(.*?)</a>', re.S)


def _md_escape(s):
    return re.sub(r"([*_~`|\\\[\]])", r"\\\1", s)


def to_markdown(text):
    """HTML Telegram (b, i, a) → Markdown Discord; звёздочки и «_» из ников экранируются, адреса ссылок — нет."""
    out, pos, s = [], 0, str(text or "")

    def plain(chunk):
        chunk = chunk.replace("<b>", "\x01").replace("</b>", "\x01").replace("<i>", "\x02").replace("</i>", "\x02")
        chunk = _md_escape(html.unescape(re.sub(r"</?[a-z][^>]*>", "", chunk)))
        return chunk.replace("\x01", "**").replace("\x02", "*")

    for m in _TAG_A.finditer(s):
        out.append(plain(s[pos:m.start()]))
        out.append(f"[{plain(m.group(2))}](<{html.unescape(m.group(1))}>)")
        pos = m.end()
    out.append(plain(s[pos:]))
    return "".join(out)
