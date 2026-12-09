"""Цвета сообщений ботов — те же, что в игре (PWPTheme / TeamPalette), а не дефолтная палитра Discord.

Один словарь на всё: embed-ы Discord, закрепы, ленты новостей и турниров. Новый вид сообщения — новый ключ здесь,
не литерал в коде. Сверка с игрой — test_theme.py (читает PWPTheme.java и TeamPalette.java).
"""

# значения из pwp-core PWPTheme.Colors и pwp-logic TeamPalette.NORMAL
ACCENT = 0xEBCB35        # PWPTheme.Colors.ACCENT — золото: главное, награды, объявления
SUCCESS = 0x5DAA35       # TeamPalette.NORMAL.successLight — готово, обновление, рост
DANGER = 0xE2594A        # TeamPalette.NORMAL.dangerText — тех. работы, ошибка, бан
INFO = 0x2E87C1          # PWPTheme.Colors.INFO — справка, онлайн, событие
NEUTRAL = 0x6B6965       # PWPTheme.Colors.TEXT_DIM — ожидание, нет данных

_KIND = {
    "news": ACCENT,
    "update": SUCCESS,
    "event": INFO,
    "maintenance": DANGER,
    "online": INFO,
    "stats": SUCCESS,
    "top": ACCENT,
    "status": ACCENT,
    "waiting": NEUTRAL,
    "tournament": ACCENT,
    "post": ACCENT,
}


def embed_color(kind: str) -> int:
    """Цвет embed-а по виду сообщения; неизвестный вид — акцент."""
    return _KIND.get(kind, ACCENT)
