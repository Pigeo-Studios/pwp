"""Кадры экрана от лаунчера (античит) → Discord модераторам.

Кадр снимает агент лаунчера по запросу: модератор (веб-модерация → «Запросить кадр») или правило античита
(кик). core хранит его в anticheat_screenshots; бот раз в 30 с берёт список
(GET /api/v1/admin/anticheat/screenshots) и шлёт новые картинкой (GET …/screenshots/<id>/image).
Последний отправленный id — в screenshot_state.json (ключ — бот), после рестарта старые не повторяются;
на первом запуске только запоминаем, с какого id начинать (историю не вываливаем).
Канал — DISCORD_SCREENSHOTS_CHANNEL_ID (раскладка: «📸・кадры», доступ staff), не задан — канал жалоб.
"""
from pathlib import Path

import state_file
from reports_feed import _esc

STATE = Path(__file__).parent.resolve() / "screenshot_state.json"

POLL_SECONDS = 30
# потолок вложения Discord без буста — 10 МБ; JPEG кадра обычно 0,3–1 МБ
MAX_FILE_BYTES = 9_500_000


async def poll_new(bot_key, api_get):
    """Новые кадры (старые сверху). api_get(path) -> dict | None."""
    resp = await api_get("/api/v1/admin/anticheat/screenshots?limit=50")
    if not resp or not resp.get("success"):
        return []
    state = state_file.load(STATE)  # после await: между чтением и записью — без переключений
    last = state.get(bot_key)
    items = resp.get("data") or []
    top = max([int(r.get("id", 0)) for r in items] + [int(last or 0)])
    if last is None or top > int(last):
        state[bot_key] = top
        state_file.save(STATE, state)
    if last is None:
        return []  # первый запуск: только запоминаем, с какого id начинать
    return sorted((r for r in items if int(r.get("id", 0)) > int(last)), key=lambda r: int(r.get("id", 0)))


def requester(r, esc=lambda s: s):
    """Кто запросил кадр: ник модератора или правило античита («rule:<сигнатура>»). esc — экранирование
    пришедших строк (ника, сигнатуры); свои скобки вокруг сигнатуры — разметка подписи, их не трогаем."""
    by = str(r.get("requested_by") or "").strip()
    if by.startswith("rule:"):
        return "правило античита" + (f" ({esc(by[5:])})" if by[5:] else "")
    return esc(by) if by else "—"


def format_text(r, site=""):
    """Подпись к кадру (Markdown Discord)."""
    nick = r.get("nickname") or r.get("player_uuid") or "неизвестный игрок"
    line = f"📸 Кадр #{r.get('id')}: **{_esc(nick, False)}**"
    if r.get("width") and r.get("height"):
        line += f" · {r.get('width')}×{r.get('height')}"
    line += f"\nЗапросил: {requester(r, lambda s: _esc(s, False))}"
    reason = str(r.get("reason") or "").strip()
    if reason:
        line += f"\nПричина: {_esc(reason, False)}"
    if r.get("created_at"):
        line += f"\nСнят: {str(r.get('created_at'))[:19]}"
    if site and r.get("player_uuid"):
        line += f"\nКарточка игрока: <{site}/admin/moderation#player/{r.get('player_uuid')}>"
    return line[:1900]
