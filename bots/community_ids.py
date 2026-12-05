"""ID каналов и ролей Discord, созданных скриптом discord_setup.py, — чтобы боты находили их без ручного config.py.

discord_setup.py --apply пишет bots/discord_layout_state.json (в .gitignore):
  {"guild": id, "roles": {ключ: id}, "channels": {ключ: id}, "config": {ИМЯ_В_CONFIG: id}, "messages": {...}}
Ключи — из bots/discord_layout.json; "config" — каналы и роли, у которых в раскладке указан config_key
(DISCORD_NEWS_POST_CHANNEL_ID, DISCORD_CALL_CHANNEL_ID, DISCORD_LINKED_ROLE_ID и т.д.).

Правило: значение из config.py главнее (владелец может переопределить), иначе — из состояния раскладки, иначе 0.
"""
import json
from pathlib import Path

STATE = Path(__file__).parent.resolve() / "discord_layout_state.json"


def load_state(path=STATE):
    try:
        data = json.loads(Path(path).read_text(encoding="utf-8"))
        return data if isinstance(data, dict) else {}
    except (OSError, ValueError):
        return {}


def save_state(data, path=STATE):
    path = Path(path)
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(data, indent=2, ensure_ascii=False), encoding="utf-8")
    tmp.replace(path)


def _int(v):
    try:
        return int(v or 0)
    except (TypeError, ValueError):
        return 0


def cfg_id(config, name, path=STATE):
    """ID из config.py (имя name), иначе — из состояния раскладки (config_key), иначе 0."""
    v = _int(getattr(config, name, 0))
    if v:
        return v
    return _int((load_state(path).get("config") or {}).get(name))


def role_ids(path=STATE):
    """{ключ роли: id} из состояния раскладки."""
    return {k: _int(v) for k, v in (load_state(path).get("roles") or {}).items() if _int(v)}


def channel_id(key, path=STATE):
    return _int((load_state(path).get("channels") or {}).get(key))
