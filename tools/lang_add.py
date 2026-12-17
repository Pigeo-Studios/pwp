"""Добавить lang-ключи сразу в en_us / ru_ru / uk_ua, не переписывая файлы целиком.

    py -3 tools/lang_add.py spec.json            # добавить
    py -3 tools/lang_add.py spec.json --check    # только показать, куда встанет каждый ключ
    py -3 tools/lang_add.py spec.json --set      # заодно заменить значение уже существующих ключей

spec.json:
    {
      "pwp-game/src/main/resources/assets/pwpwarfare/lang": {
        "pwpwarfare.vote.not_leader": {"ru": "Голосует только лидер отряда", "en": "...", "uk": "..."}
      }
    }

Ключ встаёт после последней строки с самым длинным общим префиксом по точкам (рядом с родственными ключами —
так правка не сталкивается с чужими, которые обычно дописывают в конец). Формат файла (отступ, CRLF) сохраняется.
Ключ уже есть — пропуск с предупреждением (значение не меняется), с `--set` — значение заменяется на месте. Грязные lang-файлы: сначала
`py -3 tools/git_own.py snap <файлы>`, потом этот скрипт, потом `git_own.py stage`.
"""

from __future__ import annotations

import json
import time
import re
import sys
from pathlib import Path

LANGS = {"en": "en_us.json", "ru": "ru_ru.json", "uk": "uk_ua.json"}
LINE_KEY = re.compile(r'^(\s*)"((?:[^"\\]|\\.)*)"\s*:')


def common_prefix(a: str, b: str) -> int:
    n = 0
    for x, y in zip(a.split("."), b.split(".")):
        if x != y:
            break
        n += 1
    return n


def write_retry(path: Path, data: bytes) -> None:
    """Запись с повтором: файл на миг держит сборка/IDE/другая сессия (Windows — OSError 22/13)."""
    for attempt in range(10):
        try:
            path.write_bytes(data)
            return
        except OSError:
            if attempt == 9:
                raise
            time.sleep(0.3)


def insert(path: Path, key: str, value: str, check: bool, overwrite: bool = False) -> str:
    raw = path.read_bytes().decode("utf-8")
    nl = "\r\n" if "\r\n" in raw else "\n"
    lines = raw.split(nl)
    keys = [(i, m.group(2), m.group(1)) for i, line in enumerate(lines) if (m := LINE_KEY.match(line))]
    if not keys:
        return f"{path}: нет ключей — пропуск"
    found = [(i, ind) for i, k, ind in keys if k == key]
    if found and not overwrite:
        return f"{path.name}: {key} уже есть — пропуск"
    if found:
        i, ind = found[0]
        old = lines[i]
        comma = "," if old.rstrip().endswith(",") else ""
        lines[i] = f"{ind}{json.dumps(key, ensure_ascii=False)}: {json.dumps(value, ensure_ascii=False)}{comma}"
        if lines[i] == old.rstrip():
            return f"{path.name}: {key} — без изменений"
        if not check:
            text = nl.join(lines)
            json.loads(text)
            write_retry(path, text.encode("utf-8"))
        return f"{path.name}: {key} — значение заменено (строка {i + 1})"
    best_i, best_n, indent = keys[-1][0], -1, keys[0][2]
    for i, k, ind in keys:
        n = common_prefix(k, key)
        if n >= best_n:  # >= — последняя из равных, ключ встаёт в конец своей группы
            best_i, best_n, indent = i, n, ind
    new_line = f"{indent}{json.dumps(key, ensure_ascii=False)}: {json.dumps(value, ensure_ascii=False)}"
    last_key_i = keys[-1][0]
    if best_i == last_key_i:
        # после последнего ключа: ему нужна запятая, новый — без запятой
        lines[best_i] = lines[best_i].rstrip() + ("" if lines[best_i].rstrip().endswith(",") else ",")
        lines.insert(best_i + 1, new_line)
    else:
        lines.insert(best_i + 1, new_line + ",")
    where = f"после строки {best_i + 1} (общий префикс {best_n})"
    if not check:
        text = nl.join(lines)
        json.loads(text)  # не сломали JSON
        write_retry(path, text.encode("utf-8"))
    return f"{path.name}: {key} — {where}"


def main(argv: list[str]) -> int:
    sys.stdout.reconfigure(encoding="utf-8")
    if len(argv) < 2:
        print(__doc__)
        return 2
    check = "--check" in argv
    overwrite = "--set" in argv
    spec = json.loads(Path(argv[1]).read_text(encoding="utf-8"))
    for folder, entries in spec.items():
        for key, texts in entries.items():
            for lang, file in LANGS.items():
                if lang not in texts:
                    print(f"НЕТ перевода {lang} для {key} — пропуск этого языка")
                    continue
                print(insert(Path(folder) / file, key, texts[lang], check, overwrite))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
