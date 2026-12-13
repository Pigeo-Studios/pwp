"""Правила аккаунта в боте — чистые функции без сети (test_tg_account.py).

Ник = логин лаунчера = ник в игре: те же правила, что core `AccountRules` (3–16, латиница/цифры/_; пароль от 8 и не
равен нику). Ошибки core (короткие коды и старые английские фразы) — игроку по-русски через `translate_error`.
"""
import re
import secrets

NICK_MIN, NICK_MAX = 3, 16
PASSWORD_MIN, PASSWORD_MAX = 8, 64
NICK_RE = re.compile(r"^[A-Za-z0-9_]{%d,%d}$" % (NICK_MIN, NICK_MAX))
# без похожих символов (0/O, 1/l/I): пароль переписывают в лаунчер руками
_ALPHABET = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"


def nick_error(nick):
    """None — ник подходит; иначе код (как в core)."""
    nick = nick or ""
    if not nick:
        return "nick_required"
    if not NICK_MIN <= len(nick) <= NICK_MAX:
        return "nick_length"
    if not NICK_RE.match(nick):
        return "nick_chars"
    return None


def password_error(password, nick=""):
    password = password or ""
    if not password:
        return "password_required"
    if len(password) < PASSWORD_MIN or not password.strip():
        return "password_short"
    if len(password) > PASSWORD_MAX:
        return "password_long"
    if nick and password.lower() == nick.lower():
        return "password_is_nick"
    return None


def generate_password(length=12):
    """Случайный пароль: буквы и цифры без похожих символов, хотя бы одна цифра и одна заглавная."""
    while True:
        pw = "".join(secrets.choice(_ALPHABET) for _ in range(length))
        if any(c.isdigit() for c in pw) and any(c.isupper() for c in pw) and any(c.islower() for c in pw):
            return pw


def suggest_nick(username):
    """@username Telegram как готовый ник, если подходит по правилам; иначе None."""
    u = str(username or "").strip().lstrip("@")
    return u if nick_error(u) is None else None


ERRORS = {
    "nick_required": "Напишите ник.",
    "nick_length": f"Ник — от {NICK_MIN} до {NICK_MAX} символов.",
    "nick_chars": "В нике только латиница, цифры и «_» — без пробелов и кириллицы.",
    "password_required": "Напишите пароль.",
    "password_short": f"Пароль — от {PASSWORD_MIN} символов.",
    "password_long": f"Пароль — не длиннее {PASSWORD_MAX} символов.",
    "password_is_nick": "Пароль не должен совпадать с ником.",
    "password_mismatch": "Пароли не совпали — напишите ещё раз.",
    "login already taken": "Этот ник уже занят — придумайте другой.",
    "telegram account already registered": "К вашему Telegram уже привязан аккаунт. Откройте меню: /start",
    "telegram already linked to another account": "К вашему Telegram уже привязан другой аккаунт.",
    "invalid login or password": "Неверный ник или пароль.",
    "player not found": "Аккаунт не найден. Создать новый: /start",
    "not your confirmation": "Это подтверждение не для вашего аккаунта.",
    "account is banned": "Аккаунт заблокирован.",
    "rate limit exceeded": "Слишком много попыток — подождите минуту.",
    "unavailable": "Сервер аккаунтов сейчас не отвечает — попробуйте через пару минут.",
    "invalid or expired code": "Ссылка устарела или уже использована — откройте новую в личном кабинете на сайте.",
    "account already has telegram": "К этому аккаунту уже привязан другой Telegram.",
}


def translate_error(err):
    """Текст ошибки для игрока. Неизвестное — общая фраза (английский текст core игроку не показываем)."""
    e = str(err or "").strip()
    low = e.lower()
    if e in ERRORS:
        return ERRORS[e]
    for key, text in ERRORS.items():
        if key in low:
            return text
    if any(w in low for w in ("connect", "timeout", "timed out", "refused", "expecting value", "json")):
        return ERRORS["unavailable"]
    return "Не получилось — попробуйте ещё раз. Если повторится, напишите администрации."
