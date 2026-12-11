"""Напоминания «за 15 минут» об ивентах и турнирах — общие для Telegram и Discord, без сети (test_reminders.py).

Книга — `reminders.json` рядом с ботом (в .gitignore), через `state_file`: {"tg:<id>": [{kind, id, title, at}], …}.
Откуда берутся: кнопка «Напомнить» под /events (TG и Discord), ссылка с сайта `t.me/<бот>?start=remind_n<id>` /
`remind_t<id>` (n — новость-ивент, t — турнир). Время начала бот берёт сам из публичного API core, не из ссылки.
Цикл бота раз в минуту зовёт `due(…, "tg:"|"ds:")` и шлёт, что подошло; прошедшее без отправки — выбрасывается.
Чтение → правка → запись книги — без `await` между ними: оба бота живут в одном цикле asyncio.
"""
import re
from pathlib import Path

import state_file

FILE = Path(__file__).resolve().parent / "reminders.json"
LEAD_MS = 15 * 60_000
LATE_MS = 10 * 60_000  # бот лежал — напомнить ещё можно, пока не началось больше 10 минут назад
PER_USER = 20
START_ARG = re.compile(r"^remind_([nt])(\d{1,9})$")
BUTTON = re.compile(r"^rem:([nt]):(\d{1,9})$")


def parse_start(arg):
    """`remind_n12` → ("n", 12); остальное — None."""
    m = START_ARG.match(str(arg or "").strip().lower())
    return (m.group(1), int(m.group(2))) if m else None


def button_data(item):
    """callback_data / custom_id кнопки «Напомнить» (≤ 64 байт)."""
    return f"rem:{item['kind']}:{item['id']}"


def parse_button(data):
    m = BUTTON.match(str(data or ""))
    return (m.group(1), int(m.group(2))) if m else None


def find(items, kind, item_id):
    return next((i for i in items or [] if i["kind"] == kind and i["id"] == item_id), None)


def add(book, who, item, now_ms):
    """Записать; вернуть "added" | "again" (уже было) | "past" (уже началось) | "full" (лимит)."""
    if item["at"] <= now_ms:
        return "past"
    lst = book.setdefault(str(who), [])
    for r in lst:
        if r["kind"] == item["kind"] and r["id"] == item["id"]:
            r["at"], r["title"] = item["at"], item["title"]  # время могли перенести
            return "again"
    if len(lst) >= PER_USER:
        return "full"
    lst.append({"kind": item["kind"], "id": item["id"], "title": item["title"], "at": int(item["at"])})
    return "added"


def remove(book, who, kind, item_id):
    lst = book.get(str(who)) or []
    before = len(lst)
    lst[:] = [r for r in lst if not (r["kind"] == kind and r["id"] == item_id)]
    if not lst:
        book.pop(str(who), None)
    return len(lst) != before


def due(book, now_ms, prefix=""):
    """[(кому, запись)] — пора напомнить; они и протухшие из книги убираются (книгу потом сохранить).
    prefix — только свои записи ("tg:" / "ds:"): книга одна на оба бота, чужие не трогаем."""
    out = []
    for who in [w for w in book if w.startswith(prefix)]:
        keep = []
        for r in book[who]:
            start = int(r.get("at") or 0)
            if now_ms >= start - LEAD_MS:
                if now_ms <= start + LATE_MS:
                    out.append((who, r))
            else:
                keep.append(r)
        if keep:
            book[who] = keep
        else:
            del book[who]
    return out


def reschedule(book, fresh):
    """Перенести время по свежему списку {(kind, id): at} — ивент сдвинули, напомним к новому сроку."""
    for lst in book.values():
        for r in lst:
            at = fresh.get((r["kind"], r["id"]))
            if at:
                r["at"] = int(at)


def text(r, now_ms, site_url=""):
    """Текст напоминания (HTML Telegram; Discord — tg_commands.to_markdown)."""
    import tg_commands
    kind = "Ивент" if r["kind"] == "n" else "Турнир"
    left = max(0, (int(r["at"]) - now_ms + 59_999) // 60_000)
    when = f"через {left} мин" if left else "начинается сейчас"
    out = f"⏰ <b>{tg_commands.e(r['title'])}</b> — {kind.lower()} {when}.\nЛаунчер → «Играть»."
    site = str(site_url or "").strip().rstrip("/")
    if site.startswith(("http://", "https://")):
        out += f'\n<a href="{tg_commands.e(site)}/{tg_commands.site_anchor(r)}">Подробнее на сайте</a>'
    return out


def load(path=None):
    book = state_file.load(path or FILE)
    return {k: [r for r in v if isinstance(r, dict) and r.get("kind") in ("n", "t")]
            for k, v in book.items() if isinstance(v, list)}


def save(book, path=None):
    state_file.save(path or FILE, book)
