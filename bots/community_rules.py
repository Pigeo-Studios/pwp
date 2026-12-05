"""Правила сообщества для ботов — чистая логика без сети (тесты: test_community.py).

- роли-подписки (кнопки панели #роли) — только роли раскладки с "self_assign": true;
- автороли по профилю core (уровень, «Основатель») — "auto" в bots/discord_layout.json; у игрока одна роль уровня —
  самая высокая из заслуженных, остальные снимаются;
- голосовые комнаты отрядов: «Отряд N» — наименьший свободный номер (как номер отряда в игре — с 1).
"""
import re

SQUAD_PREFIX = "Отряд "
SQUAD_SIZE = 9  # отряд в PWP, как в Squad, — до 9 человек


def self_assign_keys(layout):
    return {r["key"] for r in layout.get("roles") or [] if r.get("self_assign")}


def role_name(layout, key):
    return next((r["name"] for r in layout.get("roles") or [] if r["key"] == key), key)


def auto_keys(layout):
    """Все роли, которыми управляет авто-выдача (их бот и снимает, если игрок их больше не заслуживает)."""
    return {r["key"] for r in layout.get("roles") or [] if r.get("auto")}


def earned_keys(layout, profile):
    """Роли, заслуженные профилем core (GET /api/v1/public/player/<ник>): высший порог уровня + «Основатель»."""
    if not profile:
        return set()
    try:
        level = int(profile.get("level") or 0)
    except (TypeError, ValueError):
        level = 0
    out = set()
    best, best_min = None, -1
    for r in layout.get("roles") or []:
        auto = r.get("auto") or {}
        if auto.get("founder") and profile.get("founder") is True:
            out.add(r["key"])
        lm = auto.get("level_min")
        if lm is not None and level >= int(lm) and int(lm) > best_min:
            best, best_min = r["key"], int(lm)
    if best:
        out.add(best)
    return out


def role_changes(layout, profile, have_keys):
    """(выдать, снять) — множества ключей ролей для авто-выдачи по профилю."""
    want = earned_keys(layout, profile)
    managed = auto_keys(layout)
    have = set(have_keys) & managed
    return want - have, have - want


def next_squad_name(existing):
    """«Отряд N» с наименьшим свободным N среди имён каналов existing."""
    used = set()
    for name in existing or []:
        m = re.fullmatch(re.escape(SQUAD_PREFIX) + r"(\d+)", str(name).strip())
        if m:
            used.add(int(m.group(1)))
    n = 1
    while n in used:
        n += 1
    return f"{SQUAD_PREFIX}{n}"


def is_squad_room(name):
    return re.fullmatch(re.escape(SQUAD_PREFIX) + r"\d+", str(name or "").strip()) is not None
