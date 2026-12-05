r"""Откуда приходят в Telegram-бота: метка ссылки https://t.me/<бот>?start=<метка> (tiktok, yt, reels, vk, ds…).

Бот запоминает первую метку каждого пользователя (start_sources.json, в .gitignore) — повторные /start не
считаются. Сводка: py start_sources.py — сколько людей пришло с каждой площадки. Так видно, какие ролики приводят
игроков, а не только просмотры (docs/COMMUNITY_LAUNCH.md, раздел 3).
"""
import json
import re
import sys
import time
from pathlib import Path

STATE = Path(__file__).parent.resolve() / "start_sources.json"
TAG = re.compile(r"^[a-z0-9_]{1,32}$")


def _load(path):
    try:
        data = json.loads(Path(path).read_text(encoding="utf-8"))
        return data if isinstance(data, dict) else {}
    except (OSError, ValueError):
        return {}


def record(user_id, arg, now=None, path=STATE):
    """Запомнить метку /start; True — новый человек с меткой. Метки не по формату (и пустые) не считаются."""
    tag = str(arg or "").strip().lower()
    if not TAG.match(tag):
        return False
    data = _load(path)
    users = data.setdefault("users", {})
    if str(user_id) in users:
        return False
    users[str(user_id)] = [tag, int(now or time.time())]
    tmp = Path(path).with_suffix(".tmp")
    tmp.write_text(json.dumps(data), encoding="utf-8")
    tmp.replace(path)
    return True


def summary(path=STATE):
    """{метка: людей}, по убыванию."""
    counts = {}
    for tag, _ in (_load(path).get("users") or {}).values():
        counts[tag] = counts.get(tag, 0) + 1
    return dict(sorted(counts.items(), key=lambda kv: -kv[1]))


if __name__ == "__main__":
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    s = summary()
    print("\n".join(f"{t}: {n}" for t, n in s.items()) or "Пока никто не пришёл по ссылке с меткой.")
