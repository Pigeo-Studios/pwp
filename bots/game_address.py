"""Адрес игрового сервера, который боты показывают игрокам.

Порядок: переменная окружения PWP_GAME_ADDRESS, затем GAME_ADDRESS в bots/config.py, иначе адрес по умолчанию.
Пишется так, как игрок вводит его в клиенте: «домен:порт».
"""
import html
import os

DEFAULT = "pigeo.asuscomm.com:25565"


def game_address(config=None, environ=None):
    environ = os.environ if environ is None else environ
    for value in (environ.get("PWP_GAME_ADDRESS"), getattr(config, "GAME_ADDRESS", None)):
        if value and str(value).strip():
            return str(value).strip()
    return DEFAULT


def current_html():
    """Адрес из настроек этого запуска, экранированный для HTML-сообщения Telegram."""
    try:
        import config  # bots/config.py — значения не печатаем
    except ImportError:
        config = None
    return html.escape(game_address(config))
