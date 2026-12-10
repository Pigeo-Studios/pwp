"""Файлы состояния ботов (что уже отправлено, ID каналов): одно чтение и одна атомарная запись вместо копий
`_load/_save` в каждом модуле. Битый или пропавший файл — пустое состояние, запись — через `.tmp` + replace,
чтобы обрыв посреди записи не оставил полфайла."""

import json
from pathlib import Path


def load(path) -> dict:
    """Словарь из JSON-файла; нет файла, битый JSON или не словарь — {}."""
    try:
        data = json.loads(Path(path).read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return {}
    return data if isinstance(data, dict) else {}


def save(path, data, pretty: bool = False) -> None:
    """Атомарная запись: сначала `<имя>.tmp`, потом замена."""
    path = Path(path)
    tmp = path.with_suffix(".tmp")
    text = json.dumps(data, indent=2, ensure_ascii=False) if pretty else json.dumps(data)
    tmp.write_text(text, encoding="utf-8")
    tmp.replace(path)
