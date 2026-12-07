"""Привязка Discord к аккаунту PWP обычным сообщением, не только слэш-командой.

Игра кладёт в буфер «/link 123456»; вставленное в Discord это уходит обычным текстом (слэш-команда — только через
меню Discord), поэтому бот понимает и текст. Чистые функции без discord.py — тесты в test_community.
"""
import re

CODE_LEN = 6
# «/link 123456», «link 123456», «!link», «линк», «привязать» — сообщение целиком, иначе это обычный разговор
_COMMAND = re.compile(r"^\s*[/!]?\s*(?:link|линк|привязать)\s*[:\-]?\s*(\d{%d})\s*$" % CODE_LEN, re.IGNORECASE)
_BARE = re.compile(r"^\s*(\d{%d})\s*$" % CODE_LEN)


def parse_code(text, direct=False):
    """Код привязки из текста сообщения или None. Голые 6 цифр — только в личке с ботом (direct)."""
    text = str(text or "")
    m = _COMMAND.match(text) or (_BARE.match(text) if direct else None)
    return m.group(1) if m else None


def looks_like_link(text):
    """Похоже на попытку привязки с битым кодом («link 12345», «/link abc») — ответить подсказкой, а не молчать."""
    return bool(re.match(r"^\s*[/!]?\s*(?:link|линк|привязать)\b", str(text or ""), re.IGNORECASE))
