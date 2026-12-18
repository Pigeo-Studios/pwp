"""Сессия игрока в боте: шаг ввода и карточка-панель. Переживает перезапуск бота (tg_sessions.json, в .gitignore).

Пароль на диск не пишется никогда: первый ввод своего пароля живёт только в памяти (`pass_first`). После
перезапуска шаг «повторите пароль» откатывается к «напишите пароль» (`restore`).
"""
import json
import time
from enum import Enum
from pathlib import Path
import logging
log = logging.getLogger(__name__)

STATE_FILE = Path(__file__).resolve().parents[1] / "tg_sessions.json"
KEEP_SECONDS = 7 * 86400  # шаги старше недели забываем
PRUNE_EVERY = 60.0  # чистка памяти от заброшенных сессий — не чаще раза в минуту


class State(Enum):
    MAIN = "main"
    REG_NICK = "reg_nick"
    REG_PASS = "reg_pass"
    REG_OWN = "reg_own"
    REG_REPEAT = "reg_repeat"
    NEW_OWN = "new_own"
    NEW_REPEAT = "new_repeat"
    LEGACY_LOGIN = "legacy_login"
    LEGACY_PASS = "legacy_pass"
    ADMIN = "admin"
    ADMIN_SEARCH = "admin_search"
    ADMIN_BAN_REASON = "admin_ban_reason"
    ADMIN_BROADCAST = "admin_broadcast"
    ADMIN_BROADCAST_PREVIEW = "admin_broadcast_preview"


TEXT_STATES = {State.REG_NICK, State.REG_OWN, State.REG_REPEAT, State.NEW_OWN, State.NEW_REPEAT,
               State.LEGACY_LOGIN, State.LEGACY_PASS, State.ADMIN_SEARCH, State.ADMIN_BAN_REASON,
               State.ADMIN_BROADCAST}
SECRET_STATES = {State.REG_OWN, State.REG_REPEAT, State.NEW_OWN, State.NEW_REPEAT, State.LEGACY_PASS}
ADMIN_STATES = {State.ADMIN, State.ADMIN_SEARCH, State.ADMIN_BAN_REASON, State.ADMIN_BROADCAST,
                State.ADMIN_BROADCAST_PREVIEW}
_PERSIST = ("state", "panel_id", "reg_nick", "legacy_login", "stolen", "updated", "picked_uuid")


class UserSession:
    def __init__(self, uid: int):
        self.uid = uid
        self.state = State.MAIN
        self.panel_id = 0
        self.reg_nick = ""
        self.legacy_login = ""
        self.stolen = False
        self.pass_first = ""  # только память
        self.updated = 0.0
        self.seen = 0.0  # только память: последнее обращение (get_session), по нему сессию забываем
        # аккаунт — из core при каждом показе меню
        self.uuid = ""
        self.nickname = ""
        self.role = "user"
        self.twofa_enabled = False
        self.authorized = False
        # на Telegram владельца/админа бывает несколько аккаунтов (core TelegramShare): выбранный в карточке и список
        self.picked_uuid = ""
        self.accounts = []  # [{uuid, nickname}] — только когда их больше одного
        # админ-экран
        self.admin_uuid = ""
        self.admin_broadcast = ""
        self.processing = False

    def reset(self):
        self.state = State.MAIN
        self.reg_nick = ""
        self.legacy_login = ""
        self.stolen = False
        self.pass_first = ""
        self.admin_uuid = ""
        self.admin_broadcast = ""

    @property
    def is_admin(self) -> bool:
        return self.role in ("admin", "owner")

    @property
    def login(self):
        return self.nickname

    def to_json(self):
        d = {k: getattr(self, k) for k in _PERSIST}
        d["state"] = self.state.value
        return d

    def restore(self, d):
        try:
            self.state = State(d.get("state", "main"))
        except ValueError:
            self.state = State.MAIN
        self.panel_id = int(d.get("panel_id") or 0)
        self.reg_nick = str(d.get("reg_nick") or "")
        self.legacy_login = str(d.get("legacy_login") or "")
        self.stolen = bool(d.get("stolen"))
        self.updated = float(d.get("updated") or 0)
        self.picked_uuid = str(d.get("picked_uuid") or "")
        # пароль после перезапуска потерян — просим ввести заново, а не «повторить» пустоту
        if self.state == State.REG_REPEAT:
            self.state = State.REG_OWN
        elif self.state == State.NEW_REPEAT:
            self.state = State.NEW_OWN
        if self.state in (State.REG_PASS, State.REG_OWN) and not self.reg_nick:
            self.state = State.REG_NICK
        if self.state == State.LEGACY_PASS and not self.legacy_login:
            self.state = State.LEGACY_LOGIN


_sessions: dict[int, UserSession] = {}
_loaded = False
_last_prune = 0.0


def _prune(now):
    """Забыть в памяти сессии, к которым не обращались дольше KEEP_SECONDS.

    get_session создаёт запись на любой uid, а чистка по KEEP_SECONDS была только при записи в файл: в памяти записи
    жили до перезапуска бота и копились на каждого, кто хоть раз написал. Возраст — по последнему обращению или
    шагу (что позже), чтобы не забыть активного игрока, у которого шаг давно не менялся.
    """
    stale = [uid for uid, s in _sessions.items() if now - max(s.seen, s.updated) > KEEP_SECONDS]
    for uid in stale:
        del _sessions[uid]
    if stale:
        log.info("[TG] забыто сессий из памяти: %d", len(stale))


def _load(path=None):
    try:
        data = json.loads(Path(path or STATE_FILE).read_text(encoding="utf-8"))
        return data if isinstance(data, dict) else {}
    except (OSError, ValueError):
        return {}


def get_session(uid: int, path=None) -> UserSession:
    global _loaded, _last_prune
    now = time.time()
    if not _loaded:
        _loaded = True
        for k, d in _load(path).items():
            try:
                if now - float(d.get("updated") or 0) < KEEP_SECONDS:
                    s = UserSession(int(k))
                    s.restore(d)
                    _sessions[s.uid] = s
            except (TypeError, ValueError) as e:
                log.warning("[TG] сессия %s пропущена: %s", k, e)
    if now - _last_prune >= PRUNE_EVERY:
        _last_prune = now
        _prune(now)
    s = _sessions.get(uid)
    if s is None:
        s = _sessions[uid] = UserSession(uid)
    s.seen = now
    return s


def save(path=None):
    """Записать шаги всех сессий (атомарно). Зовётся после каждого действия игрока."""
    p = Path(path or STATE_FILE)
    now = time.time()
    data = {}
    for uid, s in _sessions.items():
        if s.state == State.MAIN and not s.panel_id:
            continue
        if s.updated and now - s.updated > KEEP_SECONDS:
            continue  # заброшенный шаг: при загрузке его всё равно забудем — не тащим в файл
        s.updated = s.updated or now
        data[str(uid)] = s.to_json()
    try:
        tmp = p.with_suffix(".tmp")
        tmp.write_text(json.dumps(data), encoding="utf-8")
        tmp.replace(p)
    except OSError as e:
        log.warning("[TG] не сохранить сессии: %s", e)


def touch(session):
    session.updated = time.time()


def _reset_for_tests():
    global _loaded, _last_prune
    _sessions.clear()
    _loaded = False
    _last_prune = 0.0
