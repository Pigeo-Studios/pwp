r"""Обратный отсчёт до открытия: посты «за 14/7/3/1 день, за час, открылись» в канал новостей Telegram и Discord.

Включается одной строкой в bots/config.py: LAUNCH_AT = "2027-01-20T19:00" (время МСК, можно со смещением
"+03:00"); пусто — выключено. Тексты — community_texts/countdown.md (их же цитирует docs/COMMUNITY_LAUNCH.md).

Правила:
- каждая веха уходит один раз (launch_countdown_state.json, свой ключ у каждого бота);
- бот был выключен и проспал вехи — шлёт только последнюю, если она ещё свежая (окно GRACE), остальные пропускает:
  канал не заваливается пачкой «две недели… неделя… три дня»;
- дату открытия перенесли — отсчёт начинается заново по новой дате.

Сухой прогон: py launch_countdown.py --at 2027-01-20T19:00 — расписание вех и тексты, ничего не отправляет.
"""
import state_file
import argparse
import re
import sys
import time
from datetime import datetime, timedelta, timezone
from pathlib import Path

import news_feed

BASE = Path(__file__).parent.resolve()
TEXTS = BASE / "community_texts" / "countdown.md"
STATE = BASE / "launch_countdown_state.json"
MSK = timezone(timedelta(hours=3))
POLL_SECONDS = 60
# веха: (за сколько до открытия, окно «ещё свежая»)
MILESTONES = {
    "d14": (timedelta(days=14), timedelta(hours=12)),
    "d7": (timedelta(days=7), timedelta(hours=12)),
    "d3": (timedelta(days=3), timedelta(hours=12)),
    "d1": (timedelta(days=1), timedelta(hours=6)),
    "h1": (timedelta(hours=1), timedelta(minutes=40)),
    "go": (timedelta(0), timedelta(hours=3)),
}
MONTHS = ["января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября",
          "декабря"]
SECTION = re.compile(r"^##\s+(\w+)\s*\|\s*(\w+)\s*\|\s*(.+?)\s*$")
LINK = re.compile(r"\{(siteUrl|launcherUrl|discordUrl|telegramUrl|botUrl)\}")


def parse_at(value):
    """LAUNCH_AT → aware datetime (без смещения — МСК) или None."""
    value = str(value or "").strip()
    if not value:
        return None
    try:
        dt = datetime.fromisoformat(value)
    except ValueError:
        return None
    return dt if dt.tzinfo else dt.replace(tzinfo=MSK)


def launch_at(config):
    return parse_at(getattr(config, "LAUNCH_AT", ""))


def load_posts(path=TEXTS):
    """{веха: {"tag", "title", "body"}} из countdown.md."""
    posts, cur, lines = {}, None, []
    for raw in Path(path).read_text(encoding="utf-8").splitlines():
        m = SECTION.match(raw)
        if m:
            if cur:
                posts[cur["key"]]["body"] = "\n".join(lines).strip()
            cur = {"key": m.group(1)}
            posts[cur["key"]] = {"tag": m.group(2), "title": m.group(3), "body": ""}
            lines = []
        elif cur is not None:
            lines.append(raw)
    if cur:
        posts[cur["key"]]["body"] = "\n".join(lines).strip()
    return posts


def due(at, now, sent):
    """Какую веху слать сейчас: последняя наступившая, ещё свежая и не отправленная; или None.
    Возвращает (веха | None, [пропущенные — пометить отправленными])."""
    passed = [(k, at - before, grace) for k, (before, grace) in MILESTONES.items() if now >= at - before]
    if not passed:
        return None, []
    passed.sort(key=lambda x: x[1])
    last_key, last_t, grace = passed[-1]
    skipped = [k for k, _, _ in passed[:-1] if k not in sent]
    if last_key in sent or now - last_t > grace:
        return None, skipped + ([last_key] if last_key not in sent and now - last_t > grace else [])
    return last_key, skipped


def fill(post, at, links):
    """Подставить дату/время и ссылки; строки с ненайденной ссылкой выпадают."""
    local = at.astimezone(MSK)
    date = f"{local.day} {MONTHS[local.month - 1]}"
    tm = local.strftime("%H:%M")

    def one(text):
        out = []
        for line in text.replace("{date}", date).replace("{time}", tm).split("\n"):
            miss = False

            def sub(m):
                nonlocal miss
                v = str((links or {}).get(m.group(1)) or "").strip().rstrip("/")
                if not v.startswith(("http://", "https://")):
                    miss = True
                return v

            line = LINK.sub(sub, line)
            if not miss:
                out.append(line)
        return "\n".join(out)

    return {"id": 0, "tag": post["tag"], "title": one(post["title"])[:120], "body": one(post["body"])}


def format_discord(post, links=None):
    return news_feed.format_discord(post, (links or {}).get("siteUrl", ""))


def format_telegram(post, links=None, with_link=True):
    return news_feed.format_telegram(post, (links or {}).get("siteUrl", ""), with_link=with_link)


def _load(path):
    return state_file.load(path)


def _save(path, data):
    state_file.save(path, data)


async def tick(bot_key, at, send, links=None, now=None, state_path=STATE, texts=TEXTS):
    """Один опрос. links — dict или async-функция без аргументов. send(post) — отправка (post — новость: tag/title/body с подстановками). Возвращает ключ вехи или None."""
    if at is None:
        return None
    now = now or datetime.now(timezone.utc)
    all_state = _load(state_path)
    st = all_state.get(bot_key) or {}
    if st.get("at") != at.isoformat():
        st = {"at": at.isoformat(), "sent": []}  # новая дата открытия — отсчёт заново
    key, skipped = due(at, now, set(st["sent"]))
    st["sent"] = sorted(set(st["sent"]) | set(skipped))
    all_state[bot_key] = st
    _save(state_path, all_state)
    if key is None:
        return None
    posts = load_posts(texts)
    if key not in posts:
        st["sent"].append(key)
        _save(state_path, all_state)
        return None
    if callable(links):  # ссылки дорого спрашивать каждую минуту — только когда есть что слать
        links = await links()
    sent = key
    try:
        await send(fill(posts[key], at, links or {}))
    except Exception as e:
        # упала — исключение наверх, веха уйдёт на следующем опросе; MAX_SEND_FAILS раз подряд — веху пропускаем
        if not news_feed.send_failed(st, key, e, "веха отсчёта"):
            all_state[bot_key] = st
            _save(state_path, all_state)
            raise
        sent = None
    else:
        news_feed.send_ok(st, key)
    st["sent"] = sorted(set(st["sent"]) | {key})
    all_state[bot_key] = st
    _save(state_path, all_state)
    return sent


def main(argv=None):
    ap = argparse.ArgumentParser(description="Обратный отсчёт до открытия — сухой прогон (ничего не отправляет)")
    ap.add_argument("--at", required=True, help="время открытия, напр. 2027-01-20T19:00 (МСК)")
    ap.add_argument("--site", default="https://pwp.example", help="ссылка сайта для превью")
    a = ap.parse_args(argv)
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    at = parse_at(a.at)
    if not at:
        print("Не дата: " + a.at)
        return 1
    links = {"siteUrl": a.site, "launcherUrl": "https://example/launcher", "botUrl": "https://t.me/example_bot",
             "discordUrl": "https://discord.gg/example", "telegramUrl": "https://t.me/example"}
    posts = load_posts()
    for key, (before, _) in MILESTONES.items():
        when = (at - before).astimezone(MSK).strftime("%d.%m.%Y %H:%M МСК")
        print(f"=== {key} — {when}")
        if key in posts:
            print(format_telegram(fill(posts[key], at, links), links, with_link=False))
        else:
            print("(нет текста в countdown.md)")
        print()
    return 0


if __name__ == "__main__":
    sys.exit(main())
