r"""Профиль Telegram-бота регистрации: описание, короткое описание, меню команд для лички и групп (Bot API).

    py tg_profile.py           — сухой прогон: что будет отправлено (ничего не меняет)
    py tg_profile.py --apply   — отправить в Telegram (setMyDescription, setMyShortDescription, setMyCommands)

Тексты — community_texts/tg_bot_profile.md, команды — tg_commands.COMMANDS (личка) и GROUP_COMMANDS (группы).
Бот при старте их больше не ставит: меняется только этим скриптом и только по --apply.
Токен — PWP_TG_TOKEN из окружения или TELEGRAM_TOKEN из config.py; в вывод не попадает никогда.
"""
import json
import os
import re
import sys
from pathlib import Path

import tg_commands

BASE = Path(__file__).parent.resolve()
TEXTS = BASE / "community_texts" / "tg_bot_profile.md"
LIMITS = {"description": 512, "short": 120}
CMD = re.compile(r"^[a-z0-9_]{1,32}$")


def load_texts(path=TEXTS):
    out, key, buf = {}, None, []
    for line in Path(path).read_text(encoding="utf-8").splitlines():
        if line.startswith("## "):
            if key:
                out[key] = "\n".join(buf).strip()
            key, buf = line[3:].strip(), []
        elif key and not line.startswith("#"):
            buf.append(line)
    if key:
        out[key] = "\n".join(buf).strip()
    return out


def plan(texts=None):
    """Список вызовов Bot API (метод, параметры) и ошибки проверки — без сети."""
    texts = texts if texts is not None else load_texts()
    errors = []
    for key, limit in LIMITS.items():
        t = texts.get(key, "")
        if not t:
            errors.append(f"нет раздела «## {key}»")
        elif len(t) > limit:
            errors.append(f"{key}: {len(t)} символов, Telegram берёт до {limit}")
    for scope, cmds in (("private", tg_commands.COMMANDS), ("groups", tg_commands.GROUP_COMMANDS)):
        for c, d in cmds:
            if not CMD.match(c) or not 1 <= len(d) <= 256:
                errors.append(f"команда /{c} ({scope}) не по правилам Telegram")
    calls = [
        ("setMyDescription", {"description": texts.get("description", "")}),
        ("setMyShortDescription", {"short_description": texts.get("short", "")}),
        ("setMyCommands", {"scope": {"type": "all_private_chats"},
                           "commands": [{"command": c, "description": d} for c, d in tg_commands.COMMANDS]}),
        ("setMyCommands", {"scope": {"type": "all_group_chats"},
                           "commands": [{"command": c, "description": d} for c, d in tg_commands.GROUP_COMMANDS]}),
        # старое общее меню (default) — то же, что в личке: его видят клиенты без областей
        ("setMyCommands", {"commands": [{"command": c, "description": d} for c, d in tg_commands.COMMANDS]}),
    ]
    return calls, errors


def _token():
    tok = os.environ.get("PWP_TG_TOKEN", "").strip()
    if tok:
        return tok
    import config
    return str(getattr(config, "TELEGRAM_TOKEN", "") or "").strip()


def apply(calls):
    import httpx
    token = _token()
    if not token:
        print("Нет токена: PWP_TG_TOKEN или TELEGRAM_TOKEN в config.py")
        return False
    ok = True
    with httpx.Client(timeout=15) as h:
        for method, params in calls:
            try:
                r = h.post(f"https://api.telegram.org/bot{token}/{method}", json=params).json()
            except Exception as e:  # текст исключения httpx может содержать адрес с токеном — не печатаем
                print(f"✗ {method}: сеть ({type(e).__name__})")
                ok = False
                continue
            if r.get("ok"):
                print(f"✓ {method}")
            else:
                print(f"✗ {method}: {r.get('description')}")
                ok = False
    return ok


def main(argv):
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")  # консоль Windows (cp1251) иначе печатает «????»
    calls, errors = plan()
    for method, params in calls:
        print(f"— {method}")
        print(json.dumps(params, ensure_ascii=False, indent=2))
    if errors:
        print("\nОшибки — исправьте и запустите снова:")
        for e in errors:
            print(f"  • {e}")
        return 1
    if "--apply" not in argv:
        print("\nСухой прогон: ничего не отправлено. Отправить — py tg_profile.py --apply")
        return 0
    return 0 if apply(calls) else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
