#!/usr/bin/env python3
"""
PWP Панель — локальная веб-панель управления стендом и сервером PWP.

Небольшой HTTP-сервер (только стандартная библиотека Python) на 127.0.0.1 отдаёт страницу из tools/panel/web
и API: статус и запуск/остановка частей стенда (MariaDB, core-service, лобби, матчи, боты, планировщик), живые
логи, сайт и публичная статистика core, БД (статус, таблицы только на чтение, бэкап и восстановление), формы
настроек (pwp-server.json, Forge-TOML, core-config.json, планировщик, server.properties) с проверкой и бэкапом
перед записью, задачи сборки и деплоя с прогрессом.

Окно открывает tools/pwp-control.ps1 (ярлык «PWP Панель»): Edge в режиме приложения на http://127.0.0.1:8765/.
Сервер сам выходит, когда окно закрыто дольше 30 с и нет идущих задач. Запущенные им серверы при этом живут дальше:
их вывод пишется в файлы (<pwp-local>/panel/logs), а не в трубу панели.

Безопасность: слушает только 127.0.0.1; каждый запрос API несёт токен из страницы (заголовок X-PWP-Token) —
чужой сайт в браузере не может ни прочитать токен, ни послать запрос с заголовком без CORS; заголовок Host
проверяется (защита от DNS-rebinding). Секреты (пароли и их хэши, соль, ключи API, токены, cookie, коды) в браузер
не уходят никогда: в формах и в «как текст» вместо них — «скрыто», при записи подставляется прежнее значение; в
таблицах БД такие колонки всегда «••••••», поиск по ним закрыт. Личные данные игроков в таблицах БД (IP, HWID,
почта) скрыты так же, «Показать скрытое» открывает только их, и каждый показ пишется в журнал панели (panel.log).

Запуск вручную: py -3 tools/panel/pwp_panel.py [--port 8765] [--auto] [--status]
"""
import argparse
import ctypes
import datetime as dt
import gzip
import hmac
import json
import logging
import os
import re
import secrets
import shutil
import socket
import struct
import subprocess
import sys
import threading
import time
import tomllib
import urllib.error
import urllib.request
import webbrowser
import xml.etree.ElementTree as ET
from ctypes import wintypes
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlparse

HERE = Path(__file__).resolve().parent
REPO = HERE.parent.parent
HOME = Path.home()
WEB = HERE / "web"

LOBBY = Path(os.environ.get("PWP_LOBBY", HOME / "Desktop" / "PWP-TestLobby" / "lobby"))
LOCAL = Path(os.environ.get("PWP_LOCAL", HOME / "pwp-local"))
JAVA_HOME = Path(os.environ.get("PWP_JAVA_HOME", r"C:\Program Files\Java\jdk-17"))
TEMPLATE = Path(os.environ.get("PWP_TEMPLATE", LOBBY.parent / "PWP-Server" / "match_template"))
SCHED_CONFIG = Path(os.environ.get("PWP_SCHEDULER_CONFIG", REPO / "pwp-scheduler" / "config.json"))
LIVE_SERVER = HOME / "Desktop" / "PWP-Server"  # живой сервер: панель туда сама не пишет, деплой — только с подтверждением
STATE = LOCAL / "panel"
CORE_URL = "http://127.0.0.1:8080"
CORE_JAR = REPO / "core-service" / "build" / "libs" / "core-service-1.0.0.jar"
MARIADB_BIN = LOCAL / "mariadb" / "bin"
DB_NAME = "pwp_core"

NOWIN = 0x08000000  # CREATE_NO_WINDOW: из pythonw любой консольный процесс иначе мигает окном
NEW_GROUP = 0x00000200  # CREATE_NEW_PROCESS_GROUP
BREAKAWAY = 0x01000000  # CREATE_BREAKAWAY_FROM_JOB: сервер не умирает вместе с родительской job

for d in (STATE, STATE / "logs", STATE / "jobs", STATE / "backups"):
    d.mkdir(parents=True, exist_ok=True)
logging.basicConfig(
    filename=STATE / "panel.log",
    level=logging.INFO,
    format="%(asctime)s %(levelname)s %(message)s",
    encoding="utf-8",
)
LOG = logging.getLogger("pwp-panel")


def now_ms():
    return int(time.time() * 1000)


def stamp():
    return dt.datetime.now().strftime("%Y%m%d-%H%M%S")


# ===================================================================== процессы и порты (WinAPI через ctypes)
k32 = ctypes.WinDLL("kernel32", use_last_error=True)
psapi = ctypes.WinDLL("psapi", use_last_error=True)
iphlp = ctypes.WinDLL("iphlpapi", use_last_error=True)
k32.OpenProcess.restype = wintypes.HANDLE
k32.OpenProcess.argtypes = [wintypes.DWORD, wintypes.BOOL, wintypes.DWORD]


class _PMC(ctypes.Structure):
    _fields_ = [
        ("cb", wintypes.DWORD),
        ("PageFaultCount", wintypes.DWORD),
        ("PeakWorkingSetSize", ctypes.c_size_t),
        ("WorkingSetSize", ctypes.c_size_t),
        ("QuotaPeakPagedPoolUsage", ctypes.c_size_t),
        ("QuotaPagedPoolUsage", ctypes.c_size_t),
        ("QuotaPeakNonPagedPoolUsage", ctypes.c_size_t),
        ("QuotaNonPagedPoolUsage", ctypes.c_size_t),
        ("PagefileUsage", ctypes.c_size_t),
        ("PeakPagefileUsage", ctypes.c_size_t),
    ]


def _ft(ft):
    return (ft.dwHighDateTime << 32) | ft.dwLowDateTime


def proc_info(pid):
    """{alive, started, mem, cpu100ns, exe} или None, если процесса нет/нет доступа."""
    if not pid:
        return None
    h = k32.OpenProcess(0x1000, False, int(pid))  # PROCESS_QUERY_LIMITED_INFORMATION
    if not h:
        return None
    try:
        code = wintypes.DWORD()
        k32.GetExitCodeProcess(h, ctypes.byref(code))
        if code.value != 259:  # STILL_ACTIVE
            return None
        c, e, kt, ut = (wintypes.FILETIME() for _ in range(4))
        k32.GetProcessTimes(h, ctypes.byref(c), ctypes.byref(e), ctypes.byref(kt), ctypes.byref(ut))
        pmc = _PMC()
        pmc.cb = ctypes.sizeof(_PMC)
        psapi.GetProcessMemoryInfo(h, ctypes.byref(pmc), pmc.cb)
        buf = ctypes.create_unicode_buffer(1024)
        size = wintypes.DWORD(1024)
        exe = buf.value if k32.QueryFullProcessImageNameW(h, 0, buf, ctypes.byref(size)) else ""
        return {
            "started": (_ft(c) - 116444736000000000) / 1e7,
            "mem": pmc.WorkingSetSize,
            "cpu": _ft(kt) + _ft(ut),
            "exe": exe,
        }
    finally:
        k32.CloseHandle(h)


def listening_ports():
    """{порт: pid} для TCP LISTEN (IPv4 и IPv6) — GetExtendedTcpTable, без запуска netstat."""
    out = {}
    for af, row_size, port_off, pid_off in ((2, 24, 8, 20), (23, 56, 20, 52)):
        size = wintypes.DWORD(0)
        iphlp.GetExtendedTcpTable(None, ctypes.byref(size), False, af, 3, 0)  # TCP_TABLE_OWNER_PID_LISTENER
        for _ in range(3):
            buf = ctypes.create_string_buffer(size.value + 4096)
            size = wintypes.DWORD(len(buf))
            rc = iphlp.GetExtendedTcpTable(buf, ctypes.byref(size), False, af, 3, 0)
            if rc == 0:
                n = struct.unpack_from("<I", buf, 0)[0]
                for i in range(n):
                    base = 4 + i * row_size
                    port = socket.ntohs(struct.unpack_from("<I", buf, base + port_off)[0] & 0xFFFF)
                    pid = struct.unpack_from("<I", buf, base + pid_off)[0]
                    out.setdefault(port, pid)
                break
            if rc != 122:  # ERROR_INSUFFICIENT_BUFFER
                break
    return out


def kill_tree(pid):
    r = subprocess.run(
        ["taskkill", "/PID", str(pid), "/T", "/F"],
        capture_output=True,
        creationflags=NOWIN,
    )
    return r.returncode == 0


def child_env():
    env = dict(os.environ)
    env["JAVA_HOME"] = str(JAVA_HOME)
    env["PATH"] = str(JAVA_HOME / "bin") + os.pathsep + env.get("PATH", "")
    # иначе cmd не найдёт run.bat/gradlew.bat в текущей папке; ключи os.environ на Windows — в верхнем регистре
    for k in [k for k in env if k.upper() == "NODEFAULTCURRENTDIRECTORYINEXEPATH"]:
        del env[k]
    env["PYTHONIOENCODING"] = "utf-8"
    env["PYTHONUNBUFFERED"] = "1"
    env["PWP_HEADLESS_MATCHES"] = "1"  # лобби запускает матчи без окон консоли, вывод — в match_NN/logs/console.log
    return env


def spawn_detached(cmd, cwd, log_path):
    """Запуск сервера, переживающего панель: вывод — в файл, своя группа процессов, без окна."""
    log_path = Path(log_path)
    if log_path.exists() and log_path.stat().st_size > 20 * 1024 * 1024:
        old = log_path.with_suffix(".old.log")
        old.unlink(missing_ok=True)
        log_path.rename(old)
    with open(log_path, "ab") as f:
        f.write(f"\n=== {dt.datetime.now():%Y-%m-%d %H:%M:%S} панель запускает: {subprocess.list2cmdline(cmd)}\n".encode("utf-8"))
        f.flush()
        kw = dict(cwd=str(cwd), stdin=subprocess.DEVNULL, stdout=f, stderr=subprocess.STDOUT, env=child_env())
        try:
            p = subprocess.Popen(cmd, creationflags=NOWIN | NEW_GROUP | BREAKAWAY, **kw)
        except OSError:
            p = subprocess.Popen(cmd, creationflags=NOWIN | NEW_GROUP, **kw)
    return p.pid


# ===================================================================== мелочи
def read_props(path):
    cfg = {}
    try:
        for line in Path(path).read_text(encoding="utf-8", errors="replace").splitlines():
            m = re.match(r"^\s*([^#!=:\s][^=:]*?)\s*[=:]\s*(.*)$", line)
            if m:
                cfg[m.group(1)] = m.group(2)
    except OSError:
        pass
    return cfg


def read_json(path, default=None):
    try:
        return json.loads(Path(path).read_text(encoding="utf-8-sig"))
    except (OSError, ValueError):
        return default


_COMMON_RU = set("оеаинтсрвлкмдпуяыьгзбчйхжшюцщэфъё")


def decode(b):
    """UTF-8, иначе та из cp1251/cp866, где текст похож на русский (cmd пишет в OEM-866, Java — в 1251)."""
    try:
        return b.decode("utf-8")
    except UnicodeDecodeError:
        pass
    best, score = None, -1
    for enc in ("cp1251", "cp866"):
        t = b.decode(enc, errors="replace")
        s = sum(1 for ch in t if ch in _COMMON_RU)
        if s > score:
            best, score = t, s
    return best


def http_get(url, timeout=2.5):
    t0 = time.time()
    try:
        with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "pwp-panel"}), timeout=timeout) as r:
            body = r.read(2_000_000)
            return {"ok": True, "status": r.status, "ms": int((time.time() - t0) * 1000), "body": decode(body)}
    except urllib.error.HTTPError as e:
        return {"ok": False, "status": e.code, "ms": int((time.time() - t0) * 1000), "body": decode(e.read(200_000))}
    except (OSError, ValueError) as e:
        return {"ok": False, "status": 0, "ms": int((time.time() - t0) * 1000), "error": str(e)}


def db_password():
    try:
        return (LOCAL / "db_password.txt").read_text(encoding="utf-8").splitlines()[0].strip()
    except (OSError, IndexError):
        return ""


def db_env():
    env = child_env()
    env["MYSQL_PWD"] = db_password()
    return env


# ===================================================================== RCON
class _Rcon:
    """Одно постоянное соединение с RCON лобби: новое на каждый опрос писало бы в лог лобби две строки раз в 5 с."""

    lock = threading.Lock()
    sock = None
    key = None
    seq = 10

    @classmethod
    def _close(cls):
        if cls.sock:
            try:
                cls.sock.close()
            except OSError as e:
                LOG.warning("rcon close: %s", e)
        cls.sock = None

    @classmethod
    def _exact(cls, n):
        data = b""
        while len(data) < n:
            chunk = cls.sock.recv(n - len(data))
            if not chunk:
                raise RuntimeError("RCON: соединение закрыто")
            data += chunk
        return data

    @classmethod
    def _send(cls, pid, typ, body):
        b = body.encode("utf-8")
        cls.sock.sendall(struct.pack("<iii", len(b) + 10, pid, typ) + b + b"\0\0")

    @classmethod
    def _recv(cls):
        n = struct.unpack("<i", cls._exact(4))[0]
        data = cls._exact(n)
        return struct.unpack("<i", data[:4])[0], data[8:-2].decode("utf-8", errors="replace")

    @classmethod
    def call(cls, command, timeout):
        props = read_props(LOBBY / "server.properties")
        if props.get("enable-rcon") != "true":
            raise RuntimeError("RCON выключен в lobby/server.properties")
        key = (int(props.get("rcon.port", "25575")), props.get("rcon.password", ""))
        with cls.lock:
            for attempt in (1, 2):  # оборванное соединение (лобби перезапускалось) — переподключиться один раз
                try:
                    if cls.sock is None or cls.key != key:
                        cls._close()
                        cls.sock = socket.create_connection(("127.0.0.1", key[0]), timeout=timeout)
                        cls.key = key
                        cls._send(1, 3, key[1])
                        if cls._recv()[0] == -1:
                            cls._close()
                            raise RuntimeError("RCON: неверный пароль")
                    cls.sock.settimeout(timeout)
                    cls.seq += 1
                    cls._send(cls.seq, 2, command)
                    pid, body = cls._recv()
                    while pid != cls.seq:  # хвост ответа на прошлую команду, оборванную тайм-аутом
                        pid, body = cls._recv()
                    return re.sub("§.", "", body).strip()
                except (OSError, struct.error, RuntimeError) as e:
                    cls._close()
                    if attempt == 2 or "пароль" in str(e):
                        raise RuntimeError(str(e)) from None
        return ""


def rcon(command, timeout=6.0):
    return _Rcon.call(command, timeout)


# ===================================================================== сервисы стенда
SERVICES = [
    {"id": "db", "name": "База данных", "sub": "MariaDB", "port": 3306, "icon": "db"},
    {"id": "core", "name": "Core-service", "sub": "HTTP API · сайт", "port": 8080, "icon": "core"},
    {"id": "lobby", "name": "Лобби", "sub": "Minecraft-сервер", "port": 25565, "icon": "lobby"},
    {"id": "bots", "name": "Боты", "sub": "Telegram · Discord", "port": None, "icon": "bot"},
    {"id": "scheduler", "name": "Планировщик", "sub": "Расписание сервера", "port": None, "icon": "clock"},
]
SVC = {s["id"]: s for s in SERVICES}
START_WAIT = {"db": 60, "core": 90, "lobby": 240, "bots": 20, "scheduler": 10}


class Pids:
    """pid серверов, которые запустила панель (боты и планировщик портов не слушают)."""

    file = STATE / "pids.json"
    lock = threading.Lock()

    @classmethod
    def get(cls, sid):
        with cls.lock:
            return (read_json(cls.file, {}) or {}).get(sid)

    @classmethod
    def put(cls, sid, pid):
        with cls.lock:
            d = read_json(cls.file, {}) or {}
            if pid:
                d[sid] = {"pid": pid, "at": time.time()}
            else:
                d.pop(sid, None)
            cls.file.write_text(json.dumps(d), encoding="utf-8")


def match_dirs():
    try:
        return sorted(d for d in LOBBY.iterdir() if d.is_dir() and re.fullmatch(r"match_\d+", d.name))
    except OSError:
        return []


def match_info(d):
    props = read_props(d / "server.properties")
    port = int(props.get("server-port", "0") or 0)
    st = read_json(d / "match_status.json", {}) or {}
    cfg = read_json(d / "match_config.json", {}) or {}
    age = None
    if st.get("writtenAt"):
        age = int((now_ms() - int(st["writtenAt"])) / 1000)
    return {"port": port, "stage": st.get("stage"), "error": st.get("error"), "age": age,
            "prerender": [st.get("prerenderDone"), st.get("prerenderTotal")],
            "mode": cfg.get("mode"), "blue": cfg.get("blueFaction"), "red": cfg.get("redFaction")}


def log_sources():
    """Все логи, которые можно смотреть в панели: id → (название, группа, путь)."""
    src = {}

    def add(sid, name, group, path):
        src[sid] = {"id": sid, "name": name, "group": group, "path": str(path)}

    errs = sorted((LOCAL / "data").glob("*.err"), key=lambda p: p.stat().st_mtime) if (LOCAL / "data").exists() else []
    add("db", "MariaDB · консоль", "db", STATE / "logs" / "db.log")
    if errs:
        add("db.err", "MariaDB · журнал ошибок", "db", errs[-1])
    add("core.file", "Core-service · лог", "core", LOCAL / "logs" / "core-service.log")
    add("core", "Core-service · консоль", "core", STATE / "logs" / "core.log")
    add("lobby.file", "Лобби · latest.log", "lobby", LOBBY / "logs" / "latest.log")
    add("lobby", "Лобби · консоль", "lobby", STATE / "logs" / "lobby.log")
    for d in match_dirs():
        add(f"match:{d.name}", f"Матч {d.name[6:]} · latest.log", f"match:{d.name}", d / "logs" / "latest.log")
        add(f"match:{d.name}.console", f"Матч {d.name[6:]} · консоль", f"match:{d.name}", d / "logs" / "console.log")
    add("bots", "Боты · консоль", "bots", STATE / "logs" / "bots.log")
    add("scheduler", "Планировщик · консоль", "scheduler", STATE / "logs" / "scheduler.log")
    add("panel", "Сама панель", "panel", STATE / "panel.log")
    for j in Jobs.snapshot():
        add(f"job:{j['id']}", f"Задача · {j['title']}", "job", STATE / "jobs" / f"{j['id']}.log")
    return src


class Stand:
    """Состояние стенда: фоновый сборщик раз в 2 с, тяжёлое (RCON, HTTP core) — раз в 5 с."""

    def __init__(self):
        self.lock = threading.RLock()
        self.snapshot = {"services": [], "matches": [], "time": 0}
        self.starting = {}  # sid → дедлайн
        self.spawned = {}  # sid → pid процесса, запущенного панелью
        self.stopping = {}
        self.cpu_prev = {}
        self.history = {}
        self.slow = {"core": None, "lobby": None, "db": None}
        self.slow_at = 0
        self.auto = False
        self.auto_next = {}
        self.auto_hist = {}
        self.auto_at = 0
        self.events = []  # лента событий для «Обзора»
        self.busy = set()  # идёт перезапуск — «Авто» ждёт

    # ------------------------------------------------------------- события
    def event(self, text, level="info"):
        with self.lock:
            self.events.append({"t": now_ms(), "text": text, "level": level})
            self.events = self.events[-80:]
        LOG.info("event: %s", text)

    # ------------------------------------------------------------- сбор
    def collect(self):
        ports = listening_ports()
        now = time.time()
        if now - self.slow_at > 5:
            self.slow_at = now
            self.collect_slow(ports)
        services = []
        for s in SERVICES:
            sid = s["id"]
            pid = None
            if s["port"]:
                pid = ports.get(s["port"])
            else:
                rec = Pids.get(sid)
                if rec and proc_info(rec["pid"]):
                    pid = rec["pid"]
                elif rec:
                    Pids.put(sid, None)
            services.append(self.describe(sid, s["name"], s["sub"], s["port"], pid, s["icon"]))
        matches = []
        for d in match_dirs():
            mi = match_info(d)
            pid = ports.get(mi["port"]) if mi["port"] else None
            row = self.describe(f"match:{d.name}", f"Матч {d.name[6:]}", "", mi["port"], pid, "match")
            row["match"] = mi
            row["dir"] = str(d)
            matches.append(row)
        with self.lock:
            self.snapshot = {
                "time": now_ms(),
                "services": services,
                "matches": matches,
                "auto": self.auto,
                "slow": self.slow,
                "events": self.events[-40:],
                "jobs": Jobs.snapshot(),
            }
        if self.auto and now - self.auto_at > 10:
            self.auto_at = now
            self.auto_guard(services)

    def describe(self, sid, name, sub, port, pid, icon):
        info = proc_info(pid) if pid else None
        up = info is not None
        now = time.time()
        state = "up" if up else "down"
        if up and sid in self.starting:
            self.starting.pop(sid, None)
            self.event(f"{name}: запущен")
        if not up and sid in self.stopping:
            self.stopping.pop(sid, None)
            self.event(f"{name}: остановлен")
        if not up and sid in self.starting and self.spawned.get(sid) and not proc_info(self.spawned[sid]):
            self.starting.pop(sid, None)
            self.spawned.pop(sid, None)
            self.event(f"{name}: процесс завершился сразу после запуска — причина в его консоли", "error")
        if not up and self.starting.get(sid, 0) > now:
            state = "starting"
        elif not up and sid in self.starting:
            self.starting.pop(sid, None)
            self.event(f"{name}: не поднялся за отведённое время — смотрите лог", "warn")
        if up and self.stopping.get(sid, 0) > now:
            state = "stopping"
        cpu = None
        if info:
            prev = self.cpu_prev.get(pid)
            if prev:
                dt_wall = now - prev[0]
                if dt_wall > 0:
                    cpu = max(0.0, (info["cpu"] - prev[1]) / 1e7 / dt_wall / (os.cpu_count() or 1) * 100)
            self.cpu_prev[pid] = (now, info["cpu"])
        hist = self.history.setdefault(sid, [])
        hist.append([round(cpu or 0, 1), round((info["mem"] if info else 0) / 1048576)])
        del hist[:-60]
        return {
            "id": sid, "name": name, "sub": sub, "port": port, "pid": pid if up else None, "state": state, "icon": icon,
            "mem": info["mem"] if info else None, "cpu": cpu, "uptime": int(now - info["started"]) if info else None,
            "hist": hist,
        }

    def collect_slow(self, ports):
        core = None
        if 8080 in ports:
            h = http_get(CORE_URL + "/api/v1/health", 2)
            core = {"ok": h["ok"], "ms": h["ms"], "status": h.get("status")}
            if h["ok"]:
                try:
                    core["health"] = json.loads(h["body"])
                except ValueError:
                    pass
        lobby = None
        if 25565 in ports:
            try:
                txt = rcon("list", timeout=2)
                m = re.search(r"(\d+)\D+?(\d+)", txt)
                lobby = {"rcon": True, "online": int(m.group(1)) if m else None, "max": int(m.group(2)) if m else None,
                         "text": txt}
            except (OSError, RuntimeError, struct.error) as e:
                lobby = {"rcon": False, "error": str(e)}
        db = self.slow.get("db") if 3306 in ports else None
        if 3306 in ports and not db:
            try:
                rows = Db.query("SELECT VERSION() AS v")
                db = {"version": rows[0]["v"] if rows else "?"}
            except RuntimeError as e:
                db = {"error": str(e)}
        self.slow = {"core": core, "lobby": lobby, "db": db}

    def get(self):
        with self.lock:
            return dict(self.snapshot)

    def is_up(self, sid):
        for row in self.get().get("services", []) + self.get().get("matches", []):
            if row["id"] == sid:
                return row["state"] == "up"
        return False

    def row(self, sid):
        snap = self.get()
        for row in snap.get("services", []) + snap.get("matches", []):
            if row["id"] == sid:
                return row
        return None

    # ------------------------------------------------------------- действия
    def start(self, sid):
        name = SVC[sid]["name"] if sid in SVC else sid
        if self.is_up(sid):
            return False, f"{name}: уже работает"
        if self.starting.get(sid, 0) > time.time() and self.spawned.get(sid) and proc_info(self.spawned[sid]):
            return False, f"{name}: уже запускается"
        if sid == "db":
            exe = MARIADB_BIN / "mariadbd.exe"
            ini = LOCAL / "data" / "my.ini"
            if not exe.exists() or not ini.exists():
                return False, f"Нет MariaDB стенда ({exe}) — сначала tools/pwp-local.ps1"
            pid = spawn_detached([str(exe), f"--defaults-file={ini}", "--console"], LOCAL, STATE / "logs" / "db.log")
        elif sid == "core":
            if not CORE_JAR.exists():
                return False, "Нет core-service.jar — «Сборка» → «Собрать core-service»"
            if not self.is_up("db"):
                return False, "Сначала база данных: core без неё не стартует"
            pid = spawn_detached([str(JAVA_HOME / "bin" / "java.exe"), "-Xmx512M", "-jar", str(CORE_JAR), str(LOCAL / "core-config.json")],
                           LOCAL, STATE / "logs" / "core.log")
        elif sid == "lobby":
            if not (LOBBY / "run.bat").exists():
                return False, f"Нет {LOBBY / 'run.bat'}"
            # .\run.bat явным путём: при NoDefaultCurrentDirectoryInExePath голое имя cmd не находит (как MatchLaunch)
            pid = spawn_detached(["cmd.exe", "/c", ".\\run.bat", "nogui"], LOBBY, STATE / "logs" / "lobby.log")
        elif sid == "bots":
            if not (REPO / "bots" / "config.py").exists():
                return False, "Боты не настроены: нет bots/config.py (токены Telegram/Discord) — см. bots/README или старый сервер"
            if not self.is_up("db") or not self.is_up("core"):
                return False, "Сначала база и core: иначе run.py пытается сам поднять MySQL из XAMPP"
            pid = spawn_detached(["py", "-3", "run.py"], REPO / "bots", STATE / "logs" / "bots.log")
            Pids.put(sid, pid)
        elif sid == "scheduler":
            if not SCHED_CONFIG.exists():
                return False, f"Нет {SCHED_CONFIG} — откройте «Настройки» → «Планировщик» и сохраните"
            pid = spawn_detached(["py", "-3", "scheduler.py"], REPO / "pwp-scheduler", STATE / "logs" / "scheduler.log")
            Pids.put(sid, pid)
        elif sid.startswith("match:"):
            return False, "Матч поднимает лобби: «Начать голосование» (или в игре F6 → «Лобби»)"
        else:
            return False, "Неизвестная часть стенда"
        self.starting[sid] = time.time() + START_WAIT.get(sid, 60)
        self.spawned[sid] = pid  # умер раньше, чем открыл порт, — запуск не удался
        self.event(f"{name}: запуск…")
        return True, f"{name}: запуск…"

    def stop(self, sid, force=False):
        row = self.row(sid)
        name = row["name"] if row else sid
        if not row or row["state"] in ("down",):
            return False, f"{name}: не запущен"
        if force:
            if not row.get("pid"):
                return False, f"{name}: процесс не найден"
            ok = kill_tree(row["pid"])
            self.event(f"{name}: процесс {row['pid']} завершён принудительно", "warn")
            if sid in ("bots", "scheduler"):
                Pids.put(sid, None)
            return ok, f"{name}: процесс {row['pid']} завершён" if ok else f"{name}: не удалось завершить процесс"
        if sid == "db":
            if self.is_up("core"):
                return False, "Сначала остановите core-service: он держит соединения с базой"
            r = subprocess.run([str(MARIADB_BIN / "mariadb-admin.exe"), "--host=127.0.0.1", "--port=3306", "-uroot", "shutdown"],
                               capture_output=True, env=db_env(), creationflags=NOWIN, timeout=30)
            if r.returncode != 0:
                return False, "База не остановилась: " + decode(r.stderr or r.stdout).strip()[:300]
        elif sid == "core":
            kill_tree(row["pid"])  # core пишет всё в БД сразу, мягкой остановки у него нет
        elif sid == "lobby":
            try:
                out = rcon("stop")
            except (OSError, RuntimeError, struct.error) as e:
                return False, f"Лобби: RCON недоступен ({e}) — можно «Завершить процесс»"
            self.stopping[sid] = time.time() + 90
            self.event("Лобби: остановка (сохранение мира)…")
            return True, "Лобби: " + (out or "остановка…")
        elif sid.startswith("match:"):
            try:
                out = rcon("pwp server stop")
            except (OSError, RuntimeError, struct.error) as e:
                return False, f"Матч останавливает лобби, а RCON лобби недоступен ({e}) — можно «Завершить процесс»"
            self.stopping[sid] = time.time() + 120
            return True, "Лобби: " + (out or "матч останавливается…")
        elif sid in ("bots", "scheduler"):
            kill_tree(row["pid"])
            Pids.put(sid, None)
        self.stopping[sid] = time.time() + 60
        self.event(f"{name}: остановка…")
        return True, f"{name}: остановка…"

    def restart(self, sid):
        if sid in self.busy:
            return False, f"{SVC.get(sid, {}).get('name', sid)}: перезапуск уже идёт"
        self.busy.add(sid)  # «Авто» не трогает, пока идёт перезапуск (иначе — второй экземпляр на тот же порт)

        def run():
            try:
                ok, msg = self.stop(sid)
                if not ok:
                    self.event(f"Перезапуск не удался: {msg}", "error")
                    return
                for _ in range(180):
                    time.sleep(1)
                    ports = listening_ports()
                    port = (SVC.get(sid) or {}).get("port")
                    if port and port not in ports:
                        break
                    if not port and not Pids.get(sid):
                        break
                time.sleep(1)
                self.collect()
                ok, msg = self.start(sid)
                if not ok:
                    self.event(f"Перезапуск: {msg}", "error")
            finally:
                self.busy.discard(sid)

        threading.Thread(target=run, daemon=True).start()
        return True, f"{SVC.get(sid, {}).get('name', sid)}: перезапуск…"

    def start_all(self, bots=True, scheduler=False):
        def run():
            for sid, port in (("db", 3306), ("core", 8080), ("lobby", 25565)):
                if port in listening_ports():
                    continue
                ok, msg = self.start(sid)
                if not ok:
                    self.event(f"Запуск всего остановлен: {msg}", "error")
                    return
                for _ in range(START_WAIT[sid]):
                    time.sleep(1)
                    if port in listening_ports():
                        break
                else:
                    self.event(f"{SVC[sid]['name']} не поднялся — дальше не запускаю", "error")
                    return
                self.collect()
                if sid == "core":
                    for _ in range(30):  # порт открылся раньше, чем core готов отвечать
                        if http_get(CORE_URL + "/api/v1/health", 1)["status"]:
                            break
                        time.sleep(1)
            extra = []
            if bots and (REPO / "bots" / "config.py").exists() and not self.is_up("bots"):
                ok, msg = self.start("bots")
                extra.append("боты" if ok else None)
                if not ok:
                    self.event(msg, "warn")
            elif bots and not (REPO / "bots" / "config.py").exists():
                self.event("Боты пропущены: нет bots/config.py (токены) — настройте и запустите отдельно", "warn")
            if scheduler and not self.is_up("scheduler"):
                ok, msg = self.start("scheduler")
                extra.append("планировщик" if ok else None)
                if not ok:
                    self.event(msg, "warn")
            tail = ", ".join(x for x in extra if x)
            self.event("Стенд запущен: база → core (сайт) → лобби" + (f" → {tail}" if tail else ""), "ok")

        threading.Thread(target=run, daemon=True).start()
        return True, "Запуск: база → core (сайт) → лобби" + (" → боты" if bots else "") + "…"

    def stop_all(self):
        def run():
            self.auto = False
            for m in self.get().get("matches", []):
                if m["state"] == "up" and m.get("pid"):
                    kill_tree(m["pid"])
                    self.event(f"{m['name']}: завершён")
            for sid in ("bots", "scheduler"):
                if self.is_up(sid):
                    self.stop(sid)
            if self.is_up("lobby"):
                self.stop("lobby")
                for _ in range(90):
                    time.sleep(1)
                    if 25565 not in listening_ports():
                        break
            self.collect()
            if self.is_up("core"):
                self.stop("core")
                time.sleep(2)
                self.collect()
            if self.is_up("db"):
                ok, msg = self.stop("db")
                if not ok:
                    self.event(msg, "error")
            self.event("Стенд остановлен")

        threading.Thread(target=run, daemon=True).start()
        return True, "Остановка: матчи → лобби → core → база…"

    def auto_guard(self, services):
        """Режим «Авто»: поднимает упавшее по порядку зависимостей; 5 падений за 15 мин — выключается."""
        state = {s["id"]: s["state"] for s in services}
        now = time.time()
        for sid in ("db", "core", "lobby"):
            if state.get(sid) == "up":
                continue
            if state.get(sid) in ("starting", "stopping") or sid in self.busy or self.auto_next.get(sid, 0) > now:
                return
            recent = [t for t in self.auto_hist.get(sid, []) if t > now - 900]
            if len(recent) >= 5:
                self.auto = False
                self.event(f"Авто: {SVC[sid]['name']} упал 5 раз за 15 мин — авто выключено, смотрите лог", "error")
                return
            self.auto_hist[sid] = recent + [now]
            self.auto_next[sid] = now + START_WAIT[sid]
            ok, msg = self.start(sid)
            self.event("Авто: " + msg, "info" if ok else "warn")
            return


STAND = Stand()


# ===================================================================== задачи (сборка, деплой, бэкап)
def ps_cmd(script, *args):
    """powershell с UTF-8 выводом; код возврата 1 — скрипт бросил исключение."""
    def q(v):
        return "'" + str(v).replace("'", "''") + "'"

    parts = []
    for a in args:
        if isinstance(a, (list, tuple)):  # массив PowerShell: 'a','b'
            parts.append(",".join(q(x) for x in a))
            continue
        a = str(a)
        parts.append(a if re.fullmatch(r"-[A-Za-z]+", a) else q(a))
    inner = ("[Console]::OutputEncoding=[Text.Encoding]::UTF8; $ProgressPreference='SilentlyContinue'; "
             f"try {{ & '{str(script).replace(chr(39), chr(39) * 2)}' {' '.join(parts)} }} "
             "catch { Write-Host ('ОШИБКА: ' + $_); exit 1 }; exit 0")
    return ["powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", inner]


def stand_targets():
    return [str(LOBBY), str(TEMPLATE)]


def valid_server_dir(p):
    p = Path(p)
    return p.is_dir() and (p / "mods").is_dir()


JOB_DEFS = [
    {"id": "stand_build_start", "group": "Стенд", "title": "Собрать и запустить стенд",
     "desc": "Моды и core (~10–12 мин), jar — в лобби, шаблон и Prism, затем база → core → лобби → боты, без окон консолей.",
     "icon": "rocket", "long": True, "accent": True},
    {"id": "stand_start", "group": "Стенд", "title": "Разложить jar и запустить",
     "desc": "Без сборки: свежие jar из build\\libs в лобби, шаблон и клиент, затем запуск всего стенда.",
     "icon": "play"},
    {"id": "stand_build", "group": "Стенд", "title": "Собрать и разложить",
     "desc": "Моды и core-service, jar — в лобби, шаблон матчей и Prism. Серверы лучше остановить. pwp-local.ps1 -Build",
     "icon": "build", "long": True},
    {"id": "deploy", "group": "Деплой", "title": "Деплой на сервер",
     "desc": "tools\\pwp-server.ps1: старые jar → mods_backup_<дата>, новые 3 jar — в каждую папку.",
     "icon": "upload", "opts": [
         {"id": "build", "type": "bool", "label": "Сначала собрать (gradlew build)", "default": False},
         {"id": "servers", "type": "paths", "label": "Папки серверов (лобби, шаблон матчей)", "default": None},
     ]},
    {"id": "prism", "group": "Клиент", "title": "Клиент Prism 1.20.1",
     "desc": "Обновить инстанс стенда: Forge и моды как у игроков, сервер 127.0.0.1. tools\\pwp-prism.ps1",
     "icon": "client", "opts": [
         {"id": "build", "type": "bool", "label": "Собрать моды (-Build)", "default": False},
         {"id": "zip", "type": "bool", "label": "Собрать zip для импорта (-Zip)", "default": False},
         {"id": "force", "type": "bool", "label": "Перезаписать config из Pwpfiles (-ForceConfig)", "default": False},
     ]},
    {"id": "core_build", "group": "Сборка", "title": "Собрать core-service",
     "desc": "core-service\\gradlew shadowJar — новый jar сайта и API (перезапустите core).", "icon": "build"},
    {"id": "logic_test", "group": "Сборка", "title": "Тесты чистой логики",
     "desc": "gradlew :pwp-logic:test — правила без Minecraft, ~секунды.", "icon": "check"},
    {"id": "spotless", "group": "Сборка", "title": "Форматирование кода",
     "desc": "gradlew spotlessApply — перед сборкой.", "icon": "wand"},
    {"id": "doctor", "group": "Контент", "title": "Доктор контента",
     "desc": "py -3 tools\\pwp_doctor.py — киты, оружие, пулы, дивизии, карты, переводы.", "icon": "doctor",
     "opts": [{"id": "displays", "type": "bool", "label": "Display стволов для скинов (--displays)", "default": False}]},
    {"id": "content_build", "group": "Контент", "title": "Собрать контент",
     "desc": "py -3 tools\\pwp_content.py build — TOML фракций → maps (киты, пулы, дивизии).", "icon": "layers"},
    {"id": "content_check", "group": "Контент", "title": "Сверить контент",
     "desc": "py -3 tools\\pwp_content.py check — собранное совпадает с исходниками байт в байт.", "icon": "check"},
    {"id": "db_backup", "group": "База", "title": "Бэкап базы", "desc": "mariadb-dump pwp_core → backups\\*.sql.gz",
     "icon": "save", "hidden": True},
    {"id": "db_restore", "group": "База", "title": "Восстановление базы", "desc": "", "icon": "restore", "hidden": True},
]
# ВРЕМЕННО (docs/RADMIN_PLAYTEST.md): кнопки Radmin есть, пока есть папка tools/radmin — удалили её, кнопки пропали
RADMIN_SCRIPT = REPO / "tools" / "radmin" / "pwp-radmin.ps1"
if RADMIN_SCRIPT.is_file():
    JOB_DEFS += [
        {"id": "radmin_on", "group": "Radmin (временно)", "title": "Включить игру через Radmin",
         "desc": "Адрес Radmin в лобби, шаблоне и core, проверка аккаунтов (вход только через лаунчер), брандмауэр (окно UAC). "
                 "Потом «Остановить всё» → «Запустить всё». tools\\radmin\\pwp-radmin.ps1 -On", "icon": "shield"},
        {"id": "radmin_off", "group": "Radmin (временно)", "title": "Выключить Radmin",
         "desc": "Вернуть настройки как были, удалить правила брандмауэра (окно UAC), затем перезапустить стенд. -Off",
         "icon": "restart"},
        {"id": "radmin_status", "group": "Radmin (временно)", "title": "Проверить Radmin",
         "desc": "Адрес Radmin, текущие настройки, правила брандмауэра, кто слушает порты. -Status", "icon": "search"},
    ]
JOB_DEF = {j["id"]: j for j in JOB_DEFS}


class Job:
    def __init__(self, kind, title):
        self.id = f"{stamp()}-{kind}"
        self.kind = kind
        self.title = title
        self.state = "running"
        self.started = now_ms()
        self.ended = None
        self.code = None
        self.progress = None  # 0..1 или None
        self.step = ""
        self.tasks = 0
        self.proc = None
        self.cancelled = False
        self.log_path = STATE / "jobs" / f"{self.id}.log"
        self._f = open(self.log_path, "ab")

    def write(self, text):
        self._f.write(text.encode("utf-8"))
        self._f.flush()
        self.parse(text)

    def parse(self, text):
        for line in text.splitlines():
            m = re.match(r"^== \[(\d+)/(\d+)\]\s*(.*)", line)
            if m:
                self.progress = (int(m.group(1)) - 0.5) / int(m.group(2))
                self.step = m.group(3).strip(" .")
                continue
            m = re.match(r"^> Task (\S+)", line)
            if m:
                self.tasks += 1
                self.step = m.group(1)
                continue
            if line.startswith("== "):
                self.step = line[3:].strip(" .")

    def finish(self, code):
        self.code = code
        self.ended = now_ms()
        self.state = "cancelled" if self.cancelled else ("ok" if code == 0 else "fail")
        if self.state == "ok":
            self.progress = 1.0
        self.write(f"\n=== {'ОТМЕНЕНО' if self.cancelled else ('ГОТОВО' if code == 0 else f'ОШИБКА (код {code})')}"
                   f" за {(self.ended - self.started) / 1000:.0f} с\n")
        self._f.close()
        Jobs.save()
        if self.state == "ok" and getattr(self, "after", None):
            self.after()
        STAND.event(f"{self.title}: " + {"ok": "готово", "fail": f"ошибка (код {code})", "cancelled": "отменено"}[self.state],
                    {"ok": "ok", "fail": "error", "cancelled": "warn"}[self.state])

    def as_dict(self):
        return {"id": self.id, "kind": self.kind, "title": self.title, "state": self.state, "started": self.started,
                "ended": self.ended, "code": self.code, "progress": self.progress, "step": self.step,
                "tasks": self.tasks}


class Jobs:
    lock = threading.Lock()
    items = []
    file = STATE / "jobs.json"

    @classmethod
    def load(cls):
        for d in read_json(cls.file, []) or []:
            j = Job.__new__(Job)
            j.__dict__.update({k: d.get(k) for k in ("id", "kind", "title", "state", "started", "ended", "code",
                                                      "progress", "step", "tasks")})
            if j.state == "running":
                j.state = "fail"
                j.step = "панель была закрыта во время задачи"
            j.proc = None
            cls.items.append(j)

    @classmethod
    def save(cls):
        with cls.lock:
            data = [j.as_dict() for j in cls.items[-30:]]
        try:
            cls.file.write_text(json.dumps(data, ensure_ascii=False), encoding="utf-8")
        except OSError as e:
            LOG.warning("jobs.json: %s", e)

    @classmethod
    def snapshot(cls):
        with cls.lock:
            return [j.as_dict() for j in cls.items[-30:]][::-1]

    @classmethod
    def running(cls):
        with cls.lock:
            return [j for j in cls.items if j.state == "running"]

    @classmethod
    def get(cls, jid):
        with cls.lock:
            return next((j for j in cls.items if j.id == jid), None)

    @classmethod
    def add(cls, job):
        with cls.lock:
            cls.items.append(job)
            cls.items = cls.items[-60:]
        STAND.event(f"{job.title}: начато")

    @classmethod
    def run_process(cls, kind, title, cmd, cwd, after=None):
        job = Job(kind, title)
        job.after = after
        cls.add(job)
        job.write(f"=== {dt.datetime.now():%Y-%m-%d %H:%M:%S} {title}\n> {subprocess.list2cmdline(cmd)}\n\n")

        def run():
            try:
                job.proc = subprocess.Popen(cmd, cwd=str(cwd), stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                                            stderr=subprocess.STDOUT, env=child_env(), creationflags=NOWIN)
                for raw in iter(job.proc.stdout.readline, b""):
                    job.write(decode(raw).replace("\r\n", "\n"))
                job.finish(job.proc.wait())
            except Exception as e:  # noqa: BLE001 — задача обязана завершиться с записью причины
                LOG.exception("job %s", kind)
                job.write(f"\nОшибка запуска: {e}\n")
                job.finish(-1)

        threading.Thread(target=run, daemon=True).start()
        return job

    @classmethod
    def run_func(cls, kind, title, fn):
        job = Job(kind, title)
        cls.add(job)

        def run():
            try:
                job.finish(fn(job))
            except Exception as e:  # noqa: BLE001
                LOG.exception("job %s", kind)
                job.write(f"\nОшибка: {e}\n")
                job.finish(-1)

        threading.Thread(target=run, daemon=True).start()
        return job

    @classmethod
    def cancel(cls, jid):
        j = cls.get(jid)
        if not j or j.state != "running":
            return False, "Задача уже не идёт"
        j.cancelled = True
        if j.proc:
            kill_tree(j.proc.pid)
        return True, "Отмена…"


def start_job(kind, opts):
    d = JOB_DEF.get(kind)
    if not d or d.get("hidden"):
        return False, "Неизвестная задача", None
    if any(j.kind == kind for j in Jobs.running()):
        return False, "Эта задача уже идёт", None
    gradle_busy = [j for j in Jobs.running() if j.kind in ("stand_build_start", "stand_build", "deploy", "prism",
                                                            "core_build", "logic_test", "spotless")]
    tools = REPO / "tools"
    after = None
    if kind in ("stand_build_start", "stand_start"):
        # сборка/раскладка — скриптом, запуск — сама панель: без окон, вывод серверов — в её консолях
        cmd = ps_cmd(tools / "pwp-local.ps1", *(["-Build"] if kind == "stand_build_start" else []), "-Lobby", LOBBY,
                     "-Local", LOCAL)
        after = lambda: STAND.start_all(bool(opts.get("bots", True)), False)  # noqa: E731
    elif kind == "stand_build":
        cmd = ps_cmd(tools / "pwp-local.ps1", "-Build", "-Lobby", LOBBY, "-Local", LOCAL)
    elif kind == "deploy":
        servers = [s.strip() for s in (opts.get("servers") or stand_targets()) if str(s).strip()]
        if not servers:
            return False, "Укажите хотя бы одну папку сервера", None
        bad = [s for s in servers if not valid_server_dir(s)]
        if bad:
            return False, "Не папка сервера (нет mods): " + ", ".join(bad), None
        live = [s for s in servers if str(Path(s).resolve()).lower().startswith(str(LIVE_SERVER.resolve()).lower())]
        if live and not opts.get("live_ok"):
            return False, "LIVE", None
        cmd = ps_cmd(tools / "pwp-server.ps1", *(["-Build"] if opts.get("build") else []), "-Server", servers)
    elif kind == "prism":
        cmd = ps_cmd(tools / "pwp-prism.ps1", *[f for f, k in (("-Build", "build"), ("-Zip", "zip"), ("-ForceConfig", "force"))
                                                 if opts.get(k)])
    elif kind == "core_build":
        cmd = ["cmd.exe", "/c", ".\\gradlew.bat", "shadowJar", f"-Dorg.gradle.java.home={JAVA_HOME}", "--console=plain"]
        return_job = Jobs.run_process(kind, d["title"], cmd, REPO / "core-service")
        return True, "Запущено", return_job
    elif kind == "logic_test":
        cmd = ["cmd.exe", "/c", ".\\gradlew.bat", ":pwp-logic:test", f"-Dorg.gradle.java.home={JAVA_HOME}", "--console=plain"]
    elif kind == "spotless":
        cmd = ["cmd.exe", "/c", ".\\gradlew.bat", "spotlessApply", f"-Dorg.gradle.java.home={JAVA_HOME}", "--console=plain"]
    elif kind == "doctor":
        cmd = ["py", "-3", "tools/pwp_doctor.py"] + (["--displays"] if opts.get("displays") else [])
    elif kind == "content_build":
        cmd = ["py", "-3", "tools/pwp_content.py", "build"]
    elif kind == "content_check":
        cmd = ["py", "-3", "tools/pwp_content.py", "check"]
    elif kind in ("radmin_on", "radmin_off", "radmin_status"):
        cmd = ps_cmd(RADMIN_SCRIPT, {"radmin_on": "-On", "radmin_off": "-Off", "radmin_status": "-Status"}[kind],
                     "-Lobby", LOBBY, "-Template", TEMPLATE, "-Local", LOCAL)
    else:
        return False, "Неизвестная задача", None
    if gradle_busy and kind in ("stand_build_start", "stand_build", "prism", "logic_test", "spotless") and \
            (kind != "prism" or opts.get("build")):
        return False, f"Сейчас идёт «{gradle_busy[0].title}» — дождитесь конца сборки", None
    return True, "Запущено", Jobs.run_process(kind, d["title"], cmd, REPO, after)


# ===================================================================== база данных
class Db:
    # секреты — в браузер не уходят никогда, даже с «Показать скрытое» (и поиск по ним закрыт: LIKE — подбор)
    SECRET = re.compile(r"(pass|hash|salt|token|secret|api_?key|(^|_)code$|cookie)", re.I)
    # личные данные игроков — скрыты, «Показать скрытое» открывает с записью в журнал панели
    PERSONAL = re.compile(r"(hwid|(^|_)ip(_|$)|ip_addr|email)", re.I)

    @staticmethod
    def query(sql, db=None, timeout=20):
        exe = MARIADB_BIN / "mariadb.exe"
        if not exe.exists():
            raise RuntimeError(f"Нет клиента MariaDB: {exe}")
        cmd = [str(exe), "--host=127.0.0.1", "--port=3306", "-uroot", "--default-character-set=utf8mb4", "--xml",
               "--connect-timeout=3", "-e", sql]
        if db:
            cmd.append(db)
        try:
            r = subprocess.run(cmd, capture_output=True, env=db_env(), creationflags=NOWIN, timeout=timeout)
        except subprocess.TimeoutExpired:
            raise RuntimeError("Запрос к базе не уложился во время") from None
        if r.returncode != 0:
            raise RuntimeError(decode(r.stderr).strip()[:500] or f"mariadb: код {r.returncode}")
        text = r.stdout.decode("utf-8", errors="replace")
        text = re.sub(r"[\x00-\x08\x0b\x0c\x0e-\x1f]", "\ufffd", text)
        if not text.strip():
            return []
        root = ET.fromstring(text)
        nil = "{http://www.w3.org/2001/XMLSchema-instance}nil"
        rows = []
        for row in root.findall("row"):
            rows.append({f.get("name"): (None if f.get(nil) == "true" else (f.text or "")) for f in row.findall("field")})
        return rows

    @staticmethod
    def esc(v):
        return "'" + str(v).replace("\\", "\\\\").replace("'", "\\'") + "'"

    @classmethod
    def status(cls):
        if 3306 not in listening_ports():
            return {"up": False}
        out = {"up": True}
        try:
            st = {r["Variable_name"]: r["Value"] for r in cls.query(
                "SHOW GLOBAL STATUS WHERE Variable_name IN ('Uptime','Threads_connected','Questions','Bytes_received','Bytes_sent')")}
            out["status"] = st
            out["version"] = cls.query("SELECT VERSION() AS v")[0]["v"]
            out["databases"] = [r["Database"] for r in cls.query("SHOW DATABASES")]
            out["tables"] = cls.query(
                "SELECT TABLE_NAME AS name, TABLE_ROWS AS rows_, DATA_LENGTH+INDEX_LENGTH AS size, ENGINE AS engine, "
                "UPDATE_TIME AS updated, TABLE_COMMENT AS comment FROM information_schema.TABLES "
                f"WHERE TABLE_SCHEMA={cls.esc(DB_NAME)} ORDER BY TABLE_NAME")
            out["size"] = sum(int(t["size"] or 0) for t in out["tables"])
        except (RuntimeError, ET.ParseError) as e:
            out["error"] = str(e)
        return out

    @classmethod
    def table(cls, name, offset=0, limit=50, order=None, desc=False, col=None, q=None, reveal=False):
        tables = [r["n"] for r in cls.query(
            f"SELECT TABLE_NAME AS n FROM information_schema.TABLES WHERE TABLE_SCHEMA={cls.esc(DB_NAME)}")]
        if name not in tables:
            raise RuntimeError("Нет такой таблицы")
        cols = cls.query(f"SHOW COLUMNS FROM `{name}`", DB_NAME)
        names = [c["Field"] for c in cols]
        where = ""
        if col and q not in (None, ""):
            if col not in names:
                raise RuntimeError("Нет такой колонки")
            if cls.SECRET.search(col):
                raise RuntimeError("Поиск по скрытой колонке недоступен")
            where = f" WHERE `{col}` LIKE {cls.esc('%' + q + '%')}"
        ob = ""
        # по скрытой колонке не сортируем: порядок строк выдаёт сравнение скрытых значений
        if order and order in names and not cls.SECRET.search(order):
            ob = f" ORDER BY `{order}` {'DESC' if desc else 'ASC'}"
        limit = max(1, min(500, int(limit)))
        offset = max(0, int(offset))
        total = int(cls.query(f"SELECT COUNT(*) AS c FROM `{name}`{where}", DB_NAME)[0]["c"])
        rows = cls.query(f"SELECT * FROM `{name}`{where}{ob} LIMIT {limit} OFFSET {offset}", DB_NAME)
        secret = {n for n in names if cls.SECRET.search(n)}
        masked = [n for n in names if n in secret or cls.PERSONAL.search(n)]
        shown = {n for n in masked if n not in secret} if reveal else set()
        if shown:
            LOG.warning("БД: показаны личные колонки %s.%s (строки %d–%d%s)", name, ",".join(sorted(shown)),
                        offset + 1, offset + len(rows), f", отбор по {col}" if where else "")
        data = []
        for r in rows:
            line = []
            for n in names:
                v = r.get(n)
                if v is not None and n in masked and n not in shown:
                    v = "••••••"
                elif v is not None and len(v) > 2000:
                    v = v[:2000] + "…"
                line.append(v)
            data.append(line)
        return {"columns": [{"name": c["Field"], "type": c["Type"], "key": c["Key"], "masked": c["Field"] in masked,
                             "secret": c["Field"] in secret} for c in cols], "rows": data, "total": total, "offset": offset, "limit": limit}

    @staticmethod
    def backups():
        d = LOCAL / "backups"
        d.mkdir(exist_ok=True)
        out = []
        for f in sorted(d.glob("*.sql*"), key=lambda p: p.stat().st_mtime, reverse=True):
            if f.name.endswith(".partial"):
                continue
            out.append({"name": f.name, "size": f.stat().st_size, "time": int(f.stat().st_mtime * 1000)})
        return out

    @classmethod
    def dump(cls, job, label="pwp_core"):
        d = LOCAL / "backups"
        d.mkdir(exist_ok=True)
        target = d / f"{label}-{stamp()}.sql.gz"
        part = target.with_name(target.name + ".partial")
        job.write(f"Дамп {DB_NAME} → {target}\n")
        cmd = [str(MARIADB_BIN / "mariadb-dump.exe"), "--host=127.0.0.1", "--port=3306", "-uroot",
               "--single-transaction", "--routines", "--triggers", "--default-character-set=utf8mb4", DB_NAME]
        p = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, env=db_env(), creationflags=NOWIN)
        job.proc = p
        err = []
        threading.Thread(target=lambda: err.append(p.stderr.read()), daemon=True).start()
        total = 0
        with gzip.open(part, "wb", compresslevel=6) as gz:
            while True:
                chunk = p.stdout.read(1 << 20)
                if not chunk:
                    break
                gz.write(chunk)
                total += len(chunk)
                job.step = f"{total / 1048576:.1f} МБ SQL"
        code = p.wait()
        time.sleep(0.2)
        if err and err[0]:
            job.write(decode(err[0]))
        if code != 0 or total == 0:
            part.unlink(missing_ok=True)  # свой недописанный файл
            job.write(f"mariadb-dump завершился с кодом {code}\n")
            return code or 1
        part.rename(target)
        job.write(f"Готово: {target.name}, {target.stat().st_size / 1048576:.2f} МБ (сжато), {total / 1048576:.1f} МБ SQL\n")
        job.step = target.name
        return 0

    @classmethod
    def restore(cls, job, name, target):
        src = (LOCAL / "backups" / name).resolve()
        if src.parent != (LOCAL / "backups").resolve() or not src.is_file():
            job.write("Нет такого бэкапа\n")
            return 1
        if target == "main":
            if 8080 in listening_ports():
                job.write("Core-service работает — остановите его перед заменой pwp_core\n")
                return 1
            job.write("Страховочная копия текущей pwp_core перед заменой…\n")
            if cls.dump(job, "pwp_core-before-restore") != 0:
                job.write("Страховочная копия не получилась — восстановление отменено\n")
                return 1
            dbname = DB_NAME
        else:
            dbname = f"pwp_core_restore_{stamp().replace('-', '_')}"
            cls.query(f"CREATE DATABASE `{dbname}` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci")
        job.write(f"Восстановление {name} → база {dbname}\n")
        cmd = [str(MARIADB_BIN / "mariadb.exe"), "--host=127.0.0.1", "--port=3306", "-uroot",
               "--default-character-set=utf8mb4", dbname]
        p = subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, env=db_env(),
                             creationflags=NOWIN)
        job.proc = p
        out = []
        threading.Thread(target=lambda: out.append(p.stdout.read()), daemon=True).start()
        size = src.stat().st_size
        opener = gzip.open if src.suffix == ".gz" else open
        with open(src, "rb") as raw, opener(raw if src.suffix == ".gz" else src, "rb") as f:
            try:
                while True:
                    chunk = f.read(1 << 20)
                    if not chunk:
                        break
                    p.stdin.write(chunk)
                    job.progress = min(0.99, raw.tell() / max(1, size))
                    job.step = f"{raw.tell() / 1048576:.1f} из {size / 1048576:.1f} МБ"
            except BrokenPipeError:
                pass
        p.stdin.close()
        code = p.wait()
        time.sleep(0.2)
        if out and out[0]:
            job.write(decode(out[0]))
        job.write(("Готово: база " + dbname + "\n") if code == 0 else f"mariadb завершился с кодом {code}\n")
        return code


# ===================================================================== настройки
SECRET = "«скрыто»"

SCHEMA_SERVER = [
    {"path": "role", "group": "Роль", "label": "Роль сервера", "type": "enum",
     "options": [["auto", "Авто (папка match_* — матч, иначе лобби)"], ["lobby", "Лобби"], ["match", "Матч"]],
     "hint": "Обычно «Авто»: лобби запускает матчи в папках match_NN, они сами понимают, что они матчи."},
    {"path": "lobby.autostart", "group": "Лобби", "label": "Автостарт голосования", "type": "bool",
     "hint": "Голосование за карту начинается само, когда набралось минимум игроков."},
    {"path": "lobby.maxMatches", "group": "Лобби", "label": "Матчей одновременно", "type": "int", "min": 1, "max": 16,
     "hint": "Сколько матч-серверов лобби держит сразу. Каждый — отдельная Java (~6 ГБ ОЗУ)."},
    {"path": "lobby.minPlayers", "group": "Лобби", "label": "Минимум игроков для старта", "type": "int", "min": 1, "max": 100,
     "hint": "Сколько игроков нужно в лобби, чтобы началось голосование."},
    {"path": "lobby.prewarm", "group": "Лобби", "label": "Предпрогрев матча", "type": "bool",
     "hint": "Матч-сервер поднимается сразу по выбору карты, пока идут голосования за режим и стороны."},
    {"path": "matchServers.template", "group": "Матч-серверы", "label": "Шаблон матча", "type": "str",
     "hint": "Папка, которую лобби копирует в match_NN. Относительно папки лобби."},
    {"path": "matchServers.basePort", "group": "Матч-серверы", "label": "Первый порт матчей", "type": "int", "min": 1024,
     "max": 65000, "hint": "Матчи занимают порты подряд от этого: 25566, 25567…"},
    {"path": "mapsDir", "group": "Матч-серверы", "label": "Папка карт", "type": "str",
     "hint": "Пусто — авто: ../maps, ../PWP-Server/maps, maps."},
    {"path": "publicHost", "group": "Адрес сервера", "label": "Публичный адрес", "type": "str",
     "hint": "Домен или IP без порта — по нему игроков перебрасывает лобби ↔ матч. Впишите и в лобби, и в шаблон матчей."},
    {"path": "lanHost", "group": "Адрес сервера", "label": "Адрес для локальной сети", "type": "str",
     "hint": "Игрокам из той же сети, что и сервер. Пусто — определяется сам."},
    {"path": "community.afkKickMinutes", "group": "Правила сервера (community)", "label": "AFK-кик, минут", "type": "int",
     "min": 0, "max": 240, "hint": "Стоит без движения в матче дольше — кик. 0 — выключено."},
    {"path": "community.afkWarnSeconds", "group": "Правила сервера (community)", "label": "Предупреждение до AFK-кика, с",
     "type": "int", "min": 0, "max": 600, "hint": "За сколько секунд до кика игрок получает предупреждение."},
    {"path": "community.reportCooldownSeconds", "group": "Правила сервера (community)", "label": "Пауза между жалобами, с",
     "type": "int", "min": 0, "max": 3600, "hint": "Жалоба от одного игрока — не чаще."},
    {"path": "community.teamkillBanMinutes", "group": "Правила сервера (community)", "label": "Бан за тимкиллы, минут",
     "type": "int", "min": 0, "max": 43200, "hint": "На пороге тимкиллов — бан. 0 — без бана: исключение из матча (в наблюдатели не переводим)."},
    {"path": "community.seedingBelow", "group": "Правила сервера (community)", "label": "Сидинг: онлайн меньше",
     "type": "int", "min": 0, "max": 200,
     "hint": "Пока в лобби меньше игроков — в голосовании только малые режимы (если карта их объявила)."},
    {"path": "community.reservedSlots", "group": "Правила сервера (community)", "label": "Резервные слоты", "type": "int",
     "min": 0, "max": 50, "hint": "Слоты матча сверх публичного лимита — для модераторов и выше."},
    {"path": "community.chatFilter", "group": "Правила сервера (community)", "label": "Фильтр чата", "type": "bool",
     "hint": "Мат и оскорбления — звёздочками (список — config/pwp_chat_filter.txt)."},
    {"path": "community.chatMessagesPer5s", "group": "Правила сервера (community)", "label": "Антиспам: сообщений за 5 с",
     "type": "int", "min": 0, "max": 100, "hint": "Больше — отказ; повтор того же сообщения за 30 с — тоже отказ. 0 — выкл."},
    {"path": "community.vehicleClaim", "group": "Правила сервера (community)", "label": "Закрепление техники", "type": "bool",
     "hint": "Технику, которую повёл отряд, водит только этот отряд (лимит на отряд)."},
    {"path": "community.lowOnlineBattle", "group": "Правила сервера (community)",
     "label": "Мало онлайна — бой вместо разминки", "type": "bool",
     "hint": "При 1–5 игроках сразу «Плацдарм» (точки, тикеты, статистика), а не «Разминка»; в малом бою дивизии как "
             "на средней карте — больше техники. Включайте и в лобби, и в шаблоне матчей."},
]

SCHEMA_CORE = [
    {"path": "server.host", "group": "HTTP-сервер", "label": "Адрес", "type": "str",
     "hint": "0.0.0.0 — слушать все интерфейсы; 127.0.0.1 — только локально (за Caddy/nginx)."},
    {"path": "server.port", "group": "HTTP-сервер", "label": "Порт", "type": "int", "min": 1, "max": 65535,
     "hint": "Моды ходят на http://127.0.0.1:8080 — меняйте только вместе с ними."},
    {"path": "server.publicHost", "group": "HTTP-сервер", "label": "Публичный адрес", "type": "str",
     "hint": "Домен без http:// — оттуда клиент берёт скины. Тот же, что в «Сервер PWP»."},
    {"path": "database.host", "group": "База данных", "label": "Хост", "type": "str", "hint": ""},
    {"path": "database.port", "group": "База данных", "label": "Порт", "type": "int", "min": 1, "max": 65535, "hint": ""},
    {"path": "database.name", "group": "База данных", "label": "Имя базы", "type": "str", "hint": ""},
    {"path": "database.user", "group": "База данных", "label": "Пользователь", "type": "str", "hint": ""},
    {"path": "database.password", "group": "База данных", "label": "Пароль", "type": "secret",
     "hint": "Не показывается. Новый — только если меняете пароль и в MariaDB тоже."},
    {"path": "database.poolSize", "group": "База данных", "label": "Размер пула соединений", "type": "int", "min": 1, "max": 200,
     "hint": "Сколько соединений с базой держит core."},
    {"path": "database.maxLifetimeMs", "group": "База данных", "label": "Жизнь соединения, мс", "type": "int", "min": 30000,
     "max": 86400000, "hint": "Меньше wait_timeout сервера MariaDB."},
    {"path": "api.keys", "group": "API", "label": "Ключи API", "type": "secret",
     "hint": "Ключи серверов и ботов. Не показываются; ключ модам — только из PWP_CORE_KEY."},
    {"path": "api.rateLimitPerMinute", "group": "API", "label": "Лимит запросов в минуту", "type": "int", "min": 1,
     "max": 100000, "hint": "С одного IP для обычных запросов."},
    {"path": "api.rateLimitPerMinuteAdmin", "group": "API", "label": "Лимит админ-запросов в минуту", "type": "int",
     "min": 1, "max": 100000, "hint": ""},
    {"path": "api.adminTelegramIds", "group": "API", "label": "Telegram-ID админов", "type": "secret", "hint": ""},
    {"path": "api.rateLimitBypassKeys", "group": "API", "label": "Ключи без лимита", "type": "secret", "hint": ""},
    {"path": "launcher.filesDir", "group": "Лаунчер", "label": "Папка файлов клиента", "type": "str",
     "hint": "Отсюда лаунчер получает манифест и моды."},
    {"path": "launcher.downloadBaseUrl", "group": "Лаунчер", "label": "Базовый URL загрузки", "type": "str", "hint": ""},
    {"path": "anticheat.p5Secret", "group": "Античит", "label": "Секрет P5", "type": "secret", "hint": ""},
    {"path": "anticheat.p5Enforce", "group": "Античит", "label": "Требовать P5", "type": "bool",
     "hint": "Без подписи лаунчера — отказ во входе."},
    {"path": "anticheat.banSeverity", "group": "Античит", "label": "Порог кика (severity)", "type": "int", "min": 0,
     "max": 1000, "hint": "100 — только отчёты, без киков (как задумано)."},
    {"path": "anticheat.heartbeatTimeoutSec", "group": "Античит", "label": "Тайм-аут сердцебиения, с", "type": "int",
     "min": 10, "max": 3600, "hint": ""},
    {"path": "logging.level", "group": "Логи", "label": "Уровень", "type": "enum",
     "options": [["TRACE", "TRACE"], ["DEBUG", "DEBUG"], ["INFO", "INFO"], ["WARN", "WARN"], ["ERROR", "ERROR"]], "hint": ""},
    {"path": "logging.file", "group": "Логи", "label": "Файл лога", "type": "str", "hint": ""},
]

SCHEMA_LAYERS = [
    {"path": "vote", "group": "Выбор слоя", "label": "Голосование за слой", "type": "bool",
     "hint": "Да — игроки выбирают из нескольких слоёв пула. Нет — ротация: слой выбирается сам по тем же правилам."},
    {"path": "options", "group": "Выбор слоя", "label": "Вариантов в голосовании", "type": "int", "min": 1, "max": 4,
     "hint": "Сколько слоёв предлагать (обычно 3). Разные карты/режимы/время суток подбираются сами."},
    {"path": "noRepeat", "group": "Выбор слоя", "label": "Не повторять последних", "type": "int", "min": 0, "max": 10,
     "hint": "Столько последних сыгранных слоёв не предлагать снова (если выбора не хватает — правило смягчается)."},
    {"path": "next", "group": "Выбор слоя", "label": "Следующий слой (без голосования)", "type": "str",
     "hint": "id слоя из map_config.layers, например takmachka_aas_night. Пусто — как обычно. Снимается после боя."},
    {"path": "pool", "group": "Пул", "label": "Пул слоёв", "type": "list",
     "hint": "id слоёв через запятую. Пусто — все слои карт лобби. Удобнее — F6 → «Лобби» → «Слои»."},
    {"path": "events", "group": "Пул", "label": "События", "type": "list",
     "hint": "Включённые события через запятую (halloween…): слои с таким event попадают в голосование."},
]

SCHEMA_SCHED = [
    {"path": "mode", "group": "Режим", "label": "Когда сервер работает", "type": "enum",
     "options": [["schedule", "По расписанию (окна по дням)"], ["evening", "Каждый вечер"], ["always", "Всегда"]],
     "hint": "Время — московское (МСК)."},
    {"path": "evening.start", "group": "Вечер", "label": "Начало", "type": "time", "hint": "Для режима «Каждый вечер»."},
    {"path": "evening.end", "group": "Вечер", "label": "Конец (пн–чт)", "type": "time", "hint": ""},
    {"path": "evening.weekend_end", "group": "Вечер", "label": "Конец (пт–вс)", "type": "time", "hint": ""},
    {"path": "schedule", "group": "Расписание", "label": "Окна по дням", "type": "schedule",
     "hint": "Для режима «По расписанию». Конец раньше начала — окно через полночь."},
    {"path": "start_command", "group": "Команды", "label": "Команда запуска сервера", "type": "str",
     "hint": "Её выполняет планировщик в начале окна. Пусто — запуск пропускается."},
    {"path": "stop_command", "group": "Команды", "label": "Команда остановки", "type": "str",
     "hint": "В конце окна. Пусто — остановка пропускается."},
    {"path": "check_interval", "group": "Команды", "label": "Проверка каждые, с", "type": "int", "min": 1, "max": 3600, "hint": ""},
    {"path": "core_api_url", "group": "Связь", "label": "Адрес core", "type": "str", "hint": "http://127.0.0.1:8080"},
    {"path": "core_api_key", "group": "Связь", "label": "Ключ core", "type": "secret",
     "hint": "Лучше — переменная окружения PWP_CORE_KEY (она важнее файла)."},
    {"path": "status_dir", "group": "Связь", "label": "Папка статуса для ботов", "type": "str", "hint": "../bots"},
    {"path": "discord_bot_token", "group": "Discord", "label": "Токен бота", "type": "secret", "hint": ""},
    {"path": "discord_channel_id", "group": "Discord", "label": "ID канала", "type": "str", "hint": ""},
    {"path": "message_id_file", "group": "Discord", "label": "Файл ID сообщения", "type": "str", "hint": ""},
]

SCHEMA_PROPS = [
    {"path": "motd", "group": "Основное", "label": "Описание (MOTD)", "type": "str", "hint": "Строка в списке серверов."},
    {"path": "server-port", "group": "Основное", "label": "Порт", "type": "int", "min": 1, "max": 65535,
     "hint": "Лобби — 25565; игроки и лаунчер ходят на него."},
    {"path": "max-players", "group": "Основное", "label": "Максимум игроков", "type": "int", "min": 1, "max": 1000, "hint": ""},
    {"path": "online-mode", "group": "Основное", "label": "Проверка лицензии Mojang", "type": "bool",
     "hint": "PWP пускает через свою сессию лаунчера — обычно выключено."},
    {"path": "white-list", "group": "Основное", "label": "Белый список", "type": "bool", "hint": ""},
    {"path": "view-distance", "group": "Мир", "label": "Дальность прорисовки", "type": "int", "min": 2, "max": 32, "hint": ""},
    {"path": "simulation-distance", "group": "Мир", "label": "Дальность симуляции", "type": "int", "min": 2, "max": 32,
     "hint": ""},
    {"path": "spawn-protection", "group": "Мир", "label": "Защита спавна, блоков", "type": "int", "min": 0, "max": 1000,
     "hint": ""},
    {"path": "pvp", "group": "Мир", "label": "PvP", "type": "bool", "hint": ""},
    {"path": "level-name", "group": "Мир", "label": "Папка мира", "type": "str", "hint": ""},
    {"path": "enable-rcon", "group": "RCON", "label": "RCON включён", "type": "bool",
     "hint": "Нужен панели: статус игроков, остановка лобби, консоль."},
    {"path": "rcon.port", "group": "RCON", "label": "Порт RCON", "type": "int", "min": 1, "max": 65535, "hint": ""},
    {"path": "rcon.password", "group": "RCON", "label": "Пароль RCON", "type": "secret", "hint": ""},
]
SECRET_PROPS = re.compile(r"(password|secret|token|key)", re.I)

PWP_TOML = ("pwpwarfare-common", "pwp_medicine-common", "pwplimit-server", "pwpblast", "sbwchunkload-server")


def _labels():
    return read_json(HERE / "labels_ru.json", {}) or {}


def settings_registry():
    reg = []

    def add(sid, title, group, path, kind, schema=None, twin=None, target="", desc=""):
        reg.append({"id": sid, "title": title, "group": group, "path": Path(path), "kind": kind, "schema": schema,
                    "twin": twin, "target": target, "desc": desc})

    roots = (("lobby", LOBBY, "Лобби"), ("template", TEMPLATE, "Шаблон матчей"))
    for tgt, root, tname in roots:
        other = TEMPLATE if tgt == "lobby" else LOBBY
        add(f"server:{tgt}", "Сервер PWP", "server", root / "config" / "pwp-server.json", "json", SCHEMA_SERVER,
            other / "config" / "pwp-server.json", tgt, "config/pwp-server.json: лобби, матч-серверы, правила community")
        if tgt == "lobby":
            add("layers:lobby", "Слои карт", "server", root / "config" / "pwp-layers.json", "json", SCHEMA_LAYERS,
                None, tgt, "config/pwp-layers.json: пул слоёв, голосование/ротация, следующий слой (docs/LAYERS_PLAN.md)")
        add(f"props:{tgt}", "server.properties", "props", root / "server.properties", "props", SCHEMA_PROPS,
            None, tgt, "Порт, MOTD, RCON, мир")
        for sub in ("config", "world/serverconfig", "defaultconfigs"):
            base = root / sub
            if not base.is_dir():
                continue
            for f in sorted(base.glob("*.toml")):
                rel = f"{sub}/{f.name}"
                twin = other / rel
                pwp = f.stem in PWP_TOML
                add(f"toml:{tgt}:{rel}", f.stem, "balance" if pwp else "mods", f, "toml", None,
                    twin if twin.exists() else None, tgt, rel)
    add("core", "Core-service", "core", LOCAL / "core-config.json", "json", SCHEMA_CORE, None, "local",
        "core-config.json стенда: HTTP, база, API, античит, логи")
    add("scheduler", "Планировщик", "scheduler", SCHED_CONFIG, "json", SCHEMA_SCHED, None, "repo",
        "pwp-scheduler/config.json: когда сервер работает")
    return reg


def reg_get(sid):
    return next((r for r in settings_registry() if r["id"] == sid), None)


def jget(obj, path):
    cur = obj
    for p in path.split("."):
        if not isinstance(cur, dict) or p not in cur:
            return None, False
        cur = cur[p]
    return cur, True


def jset(obj, path, value):
    parts = path.split(".")
    cur = obj
    for p in parts[:-1]:
        if not isinstance(cur.get(p), dict):
            cur[p] = {}
        cur = cur[p]
    cur[parts[-1]] = value


TIME_RE = re.compile(r"^([01]?\d|2[0-3]):[0-5]\d$")


def validate(field, value):
    """(значение, ошибка) — значение приведено к типу поля."""
    t = field["type"]
    try:
        if t == "bool":
            if isinstance(value, bool):
                return value, None
            if str(value).lower() in ("true", "false"):
                return str(value).lower() == "true", None
            return None, "нужно да/нет"
        if t in ("int", "float"):
            if isinstance(value, bool):
                return None, "нужно число"
            num = float(str(value).replace(",", ".").strip())
            if t == "int":
                if num != int(num):
                    return None, "нужно целое число"
                num = int(num)
            if field.get("min") is not None and num < field["min"]:
                return None, f"не меньше {field['min']}"
            if field.get("max") is not None and num > field["max"]:
                return None, f"не больше {field['max']}"
            return num, None
        if t == "enum":
            allowed = [o[0] for o in field["options"]]
            if value in allowed:
                return value, None
            low = {a.lower(): a for a in allowed}
            if str(value).lower() in low:
                return low[str(value).lower()], None
            return None, "нет такого варианта"
        if t == "time":
            if TIME_RE.match(str(value or "")):
                return str(value), None
            return None, "время ЧЧ:ММ"
        if t == "schedule":
            if not isinstance(value, dict):
                return None, "неверное расписание"
            out = {}
            for day in ("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"):
                wins = value.get(day, [])
                if not isinstance(wins, list):
                    return None, f"{day}: неверный список"
                out[day] = []
                for w in wins:
                    if not (TIME_RE.match(str(w.get("start", ""))) and TIME_RE.match(str(w.get("end", "")))):
                        return None, f"{day}: время ЧЧ:ММ"
                    out[day].append({"start": w["start"], "end": w["end"]})
            return out, None
        if t == "list":
            if isinstance(value, list):
                return [str(v) for v in value], None
            return [s.strip() for s in str(value).split(",") if s.strip()], None
        if t in ("str", "secret"):
            return value if isinstance(value, (str, list)) else str(value), None
    except (TypeError, ValueError):
        return None, "неверное значение"
    return value, None


# ---------------------------------------------------------------- Forge-TOML
TOML_KEY = re.compile(r'^(\s*)("(?:[^"\\]|\\.)*"|[A-Za-z0-9_\-]+)(\s*=\s*)(.*?)\s*$')
TOML_SECTION = re.compile(r"^\s*\[\s*([^\[\]]+?)\s*\]\s*$")


def toml_value_type(v):
    s = v.strip()
    if s in ("true", "false"):
        return "bool"
    if re.fullmatch(r"[+-]?\d+", s):
        return "int"
    if re.fullmatch(r"[+-]?(\d+\.\d*|\.\d+|\d+)([eE][+-]?\d+)?", s):
        return "float"
    if s.startswith('"') or s.startswith("'"):
        return "str"
    if s.startswith("[") and s.endswith("]"):
        return "list"
    return "raw"


def toml_parse(text, stem):
    labels = _labels().get(stem, {})
    lines = text.splitlines()
    fields = []
    section = ""
    comments = []
    sections = {}
    for i, line in enumerate(lines):
        st = line.strip()
        if not st:
            comments = []
            continue
        if st.startswith("#"):
            comments.append(st.lstrip("#").strip())
            continue
        m = TOML_SECTION.match(line)
        if m:
            section = m.group(1).strip()
            lab = labels.get(section)
            sections[section] = {"label": lab[0] if lab else section, "hint": lab[1] if lab else " ".join(comments)}
            comments = []
            continue
        m = TOML_KEY.match(line)
        if not m:
            comments = []
            continue
        key = m.group(2).strip('"')
        path = f"{section}.{key}" if section else key
        raw = m.group(4)
        typ = toml_value_type(raw)
        f = {"path": path, "key": key, "section": section, "line": i, "type": typ, "group": section or "",
             "orig": [c for c in comments if not re.match(r"^(Range|Allowed Values|Default)\s*:", c)]}
        for c in comments:
            rm = re.match(r"^Range:\s*([-+\d.eE]+)\s*~\s*([-+\d.eE]+)", c)
            if rm:
                f["min"], f["max"] = float(rm.group(1)), float(rm.group(2))
            rm = re.match(r"^Range:\s*>\s*([-+\d.eE]+)", c)
            if rm:
                f["min"] = float(rm.group(1))
            rm = re.match(r"^Range:\s*<\s*([-+\d.eE]+)", c)
            if rm:
                f["max"] = float(rm.group(1))
            am = re.match(r"^Allowed Values:\s*(.+)$", c)
            if am:
                f["options"] = [[v.strip(), v.strip()] for v in am.group(1).split(",")]
        if typ == "int":
            for k in ("min", "max"):
                if k in f and abs(f[k]) < 2**53:
                    f[k] = int(f[k])
                if k in f and abs(f[k]) >= 2**31 - 1:
                    del f[k]
        value = raw
        try:
            value = tomllib.loads("v = " + raw)["v"]
        except tomllib.TOMLDecodeError:
            typ = f["type"] = "raw"
        if typ == "str" and f.get("options"):
            f["type"] = "enum"
        if typ == "list":
            if all(isinstance(x, str) for x in value):
                f["type"] = "list"
            else:
                f["type"] = "raw"
                value = raw
        f["value"] = value
        lab = labels.get(path)
        f["label"] = lab[0] if lab else re.sub(r"(?<=[a-z])(?=[A-Z])", " ", key).replace("_", " ").capitalize()
        f["hint"] = lab[1] if lab else ""
        fields.append(f)
        comments = []
    return fields, sections


def toml_format(f, v):
    t = f["type"]
    if t == "bool":
        return "true" if v else "false"
    if t == "int":
        return str(int(v))
    if t == "float":
        s = repr(float(v))
        return s if ("." in s or "e" in s or "inf" in s or "nan" in s) else s + ".0"
    if t in ("str", "enum"):
        return json.dumps(str(v), ensure_ascii=False)
    if t == "list":
        return "[" + ", ".join(json.dumps(str(x), ensure_ascii=False) for x in v) + "]"
    raise ValueError("поле только для чтения")


def toml_apply(text, stem, values):
    fields, _ = toml_parse(text, stem)
    lines = text.splitlines(keepends=True)
    errors = {}
    byp = {f["path"]: f for f in fields}
    for path, v in values.items():
        f = byp.get(path)
        if not f:
            continue  # в двойнике (шаблоне) такого ключа может не быть
        if f["type"] == "raw":
            continue
        val, err = validate(f, v)
        if err:
            errors[path] = err
            continue
        line = lines[f["line"]]
        eol = line[len(line.rstrip("\r\n")):]
        m = TOML_KEY.match(line.rstrip("\r\n"))
        lines[f["line"]] = m.group(1) + m.group(2) + m.group(3) + toml_format(f, val) + eol
    return "".join(lines), errors


# ---------------------------------------------------------------- server.properties
def props_parse(text):
    out = {}
    for i, line in enumerate(text.splitlines()):
        m = re.match(r"^([^#!=:\s][^=:]*?)\s*[=:]\s?(.*)$", line)
        if m:
            out[m.group(1)] = {"value": m.group(2), "line": i}
    return out


def props_apply(text, values, secret_keep=True):
    lines = text.splitlines(keepends=True)
    parsed = props_parse(text)
    for k, v in values.items():
        if k in parsed:
            line = lines[parsed[k]["line"]]
            eol = line[len(line.rstrip("\r\n")):]
            lines[parsed[k]["line"]] = f"{k}={v}{eol}"
        else:
            if lines and not lines[-1].endswith(("\n", "\r")):
                lines[-1] += "\n"
            lines.append(f"{k}={v}\n")
    return "".join(lines)


def props_str(field, v):
    if field["type"] == "bool":
        return "true" if v else "false"
    return str(v)


# ---------------------------------------------------------------- общий get/save
def settings_list():
    out = []
    for r in settings_registry():
        p = r["path"]
        out.append({"id": r["id"], "title": r["title"], "group": r["group"], "target": r["target"], "desc": r["desc"],
                    "path": str(p), "exists": p.exists(), "kind": r["kind"],
                    "mtime": int(p.stat().st_mtime * 1000) if p.exists() else None,
                    "twin": bool(r["twin"] and Path(r["twin"]).exists())})
    return out


def secret_paths(r):
    return [f["path"] for f in (r["schema"] or []) if f["type"] == "secret"]


def mask_json(obj, paths):
    obj = json.loads(json.dumps(obj))
    for p in paths:
        v, ok = jget(obj, p)
        if ok and v not in (None, "", []):
            jset(obj, p, SECRET)
    return obj


def unmask_json(new, old, paths):
    for p in paths:
        v, ok = jget(new, p)
        if ok and v == SECRET:
            ov, ook = jget(old, p)
            if ook:
                jset(new, p, ov)
    return new


def flatten(obj, prefix=""):
    out = {}
    for k, v in obj.items():
        p = f"{prefix}.{k}" if prefix else k
        if isinstance(v, dict) and v:
            out.update(flatten(v, p))
        else:
            out[p] = v
    return out


def settings_get(sid):
    r = reg_get(sid)
    if not r:
        raise RuntimeError("Нет такого файла настроек")
    p = r["path"]
    exists = p.exists()
    text = p.read_text(encoding="utf-8-sig", errors="replace") if exists else ""
    res = {"id": sid, "title": r["title"], "path": str(p), "exists": exists, "kind": r["kind"], "desc": r["desc"],
           "twin": str(r["twin"]) if r["twin"] and Path(r["twin"]).exists() else None, "target": r["target"]}
    if r["kind"] == "json":
        if sid == "scheduler" and not exists:
            text = (REPO / "pwp-scheduler" / "config.example.json").read_text(encoding="utf-8")
            res["fromExample"] = True
        try:
            obj = json.loads(text) if text.strip() else {}
        except ValueError as e:
            res["parseError"] = str(e)
            obj = {}
        fields = []
        known = set()
        for f in r["schema"]:
            v, ok = jget(obj, f["path"])
            ff = dict(f)
            known.add(f["path"])
            if f["type"] == "secret":
                ff["isSet"] = ok and v not in (None, "", [])
                ff["value"] = None
            else:
                ff["value"] = v if ok else None
                ff["missing"] = not ok
            fields.append(ff)
        for path, v in flatten(obj).items():
            if path in known or any(path.startswith(k + ".") for k in known) or path.startswith("_"):
                continue
            typ = "bool" if isinstance(v, bool) else "int" if isinstance(v, int) else "float" if isinstance(v, float) \
                else "str" if isinstance(v, str) else "raw"
            if SECRET_PROPS.search(path.split(".")[-1]):
                fields.append({"path": path, "group": "Прочее", "label": path, "type": "secret", "isSet": bool(v),
                               "value": None, "hint": "Не показывается"})
                continue
            fields.append({"path": path, "group": "Прочее", "label": path, "type": typ,
                           "value": v if typ != "raw" else json.dumps(v, ensure_ascii=False), "hint": "Ключ не из схемы панели",
                           "readonly": typ == "raw"})
        res["fields"] = fields
        res["raw"] = json.dumps(mask_json(obj, secret_paths(r) + [f["path"] for f in fields if f["type"] == "secret"]),
                                ensure_ascii=False, indent=2) if obj else text
        if obj.get("_comment"):
            res["comment"] = obj["_comment"]
    elif r["kind"] == "toml":
        fields, sections = toml_parse(text, p.stem)
        for f in fields:
            f.pop("line", None)
        res["fields"] = fields
        res["sections"] = sections
        res["raw"] = text
    elif r["kind"] == "props":
        parsed = props_parse(text)
        fields = []
        known = set()
        for f in r["schema"]:
            ff = dict(f)
            known.add(f["path"])
            raw = parsed.get(f["path"], {}).get("value")
            if f["type"] == "secret":
                ff["isSet"] = bool(raw)
                ff["value"] = None
            elif f["type"] == "bool":
                ff["value"] = raw == "true" if raw is not None else None
            elif f["type"] == "int":
                ff["value"] = int(raw) if raw and re.fullmatch(r"-?\d+", raw) else raw
            else:
                ff["value"] = raw
            ff["missing"] = raw is None and f["type"] != "secret"
            fields.append(ff)
        for k, d in parsed.items():
            if k in known:
                continue
            v = d["value"]
            if SECRET_PROPS.search(k):
                fields.append({"path": k, "group": "Прочее", "label": k, "type": "secret", "isSet": bool(v), "value": None,
                               "hint": ""})
            elif v in ("true", "false"):
                fields.append({"path": k, "group": "Прочее", "label": k, "type": "bool", "value": v == "true", "hint": ""})
            else:
                fields.append({"path": k, "group": "Прочее", "label": k, "type": "str", "value": v, "hint": ""})
        res["fields"] = fields
        res["raw"] = "\n".join(
            (f"{m.group(1)}={SECRET}" if (m := re.match(r"^([^#!=:\s][^=:]*?)\s*[=:]", ln)) and SECRET_PROPS.search(m.group(1))
             and ln.split("=", 1)[-1].strip() else ln) for ln in text.splitlines())
    return res


def read_text_raw(p):
    """Текст файла как есть: без перевода концов строк (CRLF остаётся CRLF), без BOM."""
    return Path(p).read_bytes().decode("utf-8-sig", errors="replace")


def keep_eol(new_text, old_text):
    """Концы строк нового текста — как у прежнего файла (браузер и json.dumps дают LF)."""
    new_text = new_text.replace("\r\n", "\n")
    return new_text.replace("\n", "\r\n") if "\r\n" in old_text else new_text


def backup_file(sid, p):
    if not p.exists():
        return None
    d = STATE / "backups" / re.sub(r"[^A-Za-z0-9_.-]+", "_", sid)
    d.mkdir(parents=True, exist_ok=True)
    dst = d / f"{stamp()}__{p.name}"
    n = 2
    while dst.exists():  # две записи в одну секунду не должны затирать копию
        dst = d / f"{stamp()}-{n}__{p.name}"
        n += 1
    shutil.copy2(p, dst)
    return dst


def atomic_write(p, text):
    p.parent.mkdir(parents=True, exist_ok=True)
    tmp = p.with_name(p.name + ".pwp-tmp")
    tmp.write_bytes(text.encode("utf-8"))
    os.replace(tmp, p)


def guard_live(p):
    try:
        return str(Path(p).resolve()).lower().startswith(str(LIVE_SERVER.resolve()).lower())
    except OSError:
        return False


def settings_save(sid, values=None, raw=None, twin=False):
    r = reg_get(sid)
    if not r:
        raise RuntimeError("Нет такого файла настроек")
    p = r["path"]
    if guard_live(p):
        raise RuntimeError("Это файл живого сервера (Desktop\\PWP-Server) — панель его не меняет")
    old_text = read_text_raw(p) if p.exists() else ""
    errors = {}
    if r["kind"] == "json":
        if sid == "scheduler" and not p.exists():
            old_text = (REPO / "pwp-scheduler" / "config.example.json").read_text(encoding="utf-8")
        old = json.loads(old_text) if old_text.strip() else {}
        spaths = secret_paths(r) + [k for k in flatten(old) if SECRET_PROPS.search(k.split(".")[-1])]
        if raw is not None:
            try:
                new = json.loads(raw)
            except ValueError as e:
                return {"ok": False, "error": f"JSON не разобран: {e}"}
            if not isinstance(new, dict):
                return {"ok": False, "error": "Ожидался объект JSON { … }"}
            new = unmask_json(new, old, spaths)
            for f in r["schema"]:
                v, ok = jget(new, f["path"])
                if ok and f["type"] not in ("secret", "str"):
                    _, err = validate(f, v)
                    if err:
                        errors[f["path"]] = err
        else:
            new = json.loads(json.dumps(old))
            byp = {f["path"]: f for f in r["schema"]}
            for path, v in (values or {}).items():
                f = byp.get(path)
                if f is None:
                    cur, ok = jget(old, path)
                    if not ok or isinstance(cur, (dict, list)):
                        continue
                    f = {"type": "bool" if isinstance(cur, bool) else "int" if isinstance(cur, int) else
                         "float" if isinstance(cur, float) else "str"}
                    if SECRET_PROPS.search(path.split(".")[-1]):
                        f = {"type": "secret"}
                if f["type"] == "secret":
                    if v in (None, ""):
                        continue
                    if path.endswith(("keys", "Keys")) or isinstance(jget(old, path)[0], list):
                        v = [s.strip() for s in str(v).split(",") if s.strip()]
                val, err = validate(f, v)
                if err:
                    errors[path] = err
                else:
                    jset(new, path, val)
        if errors:
            return {"ok": False, "errors": errors, "error": "Есть ошибки в полях"}
        if p.exists() and new == old:
            return {"ok": True, "message": "Без изменений", "unchanged": True}  # не переформатировать файл зря
        m = re.search(r"\n([ \t]+)\S", old_text)
        indent = m.group(1).replace("\t", "    ") if m else "  "  # отступ — как в прежнем файле
        text = json.dumps(new, ensure_ascii=False, indent=len(indent)) + "\n"
        twin_values = {k: v for k, v in flatten(new).items() if not any(k == s or k.startswith(s + ".") for s in spaths)}
    elif r["kind"] == "toml":
        if raw is not None:
            try:
                tomllib.loads(raw)
            except tomllib.TOMLDecodeError as e:
                return {"ok": False, "error": f"TOML не разобран: {e}"}
            fields, _ = toml_parse(raw, p.stem)
            for f in fields:
                if f["type"] in ("int", "float") and not isinstance(f["value"], bool):
                    _, err = validate(f, f["value"])
                    if err:
                        errors[f["path"]] = err
            text = raw if raw.endswith("\n") else raw + "\n"
            twin_values = {f["path"]: f["value"] for f in fields if f["type"] != "raw"}
        else:
            text, errors = toml_apply(old_text, p.stem, values or {})
            twin_values = values or {}
        if errors:
            return {"ok": False, "errors": errors, "error": "Есть ошибки в полях"}
    elif r["kind"] == "props":
        parsed = props_parse(old_text)
        if raw is not None:
            lines = []
            for ln in raw.splitlines():
                m = re.match(r"^([^#!=:\s][^=:]*?)\s*[=:]\s?(.*)$", ln)
                if m and m.group(2) == SECRET and m.group(1) in parsed:
                    ln = f"{m.group(1)}={parsed[m.group(1)]['value']}"
                lines.append(ln)
            text = "\n".join(lines) + "\n"
        else:
            byp = {f["path"]: f for f in r["schema"]}
            upd = {}
            for k, v in (values or {}).items():
                f = byp.get(k) or {"type": "bool" if isinstance(v, bool) else "secret" if SECRET_PROPS.search(k) else "str"}
                if f["type"] == "secret" and v in (None, ""):
                    continue
                val, err = validate(f, v)
                if err:
                    errors[k] = err
                else:
                    upd[k] = props_str(f, val)
            if errors:
                return {"ok": False, "errors": errors, "error": "Есть ошибки в полях"}
            text = props_apply(old_text, upd)
        twin_values = {}
    else:
        raise RuntimeError("Неизвестный тип файла")
    text = keep_eol(text, old_text)
    if text == old_text:
        return {"ok": True, "message": "Без изменений", "unchanged": True}
    bak = backup_file(sid, p)
    atomic_write(p, text)
    LOG.info("settings %s saved (backup %s)", sid, bak)
    msg = "Сохранено" + (f", прежняя версия — в бэкапах панели" if bak else " (файл создан)")
    if twin and r["twin"] and Path(r["twin"]).exists() and not guard_live(r["twin"]):
        tp = Path(r["twin"])
        ttext = read_text_raw(tp)
        if r["kind"] == "toml":
            ntext, _ = toml_apply(ttext, tp.stem, twin_values)
        else:
            tobj = json.loads(ttext)
            for k, v in twin_values.items():
                jset(tobj, k, v)
            ntext = json.dumps(tobj, ensure_ascii=False, indent=2) + "\n"
        ntext = keep_eol(ntext, ttext)
        if ntext != ttext:
            backup_file(f"twin-{sid}", tp)
            atomic_write(tp, ntext)
            msg += "; то же записано в " + ("шаблон матчей" if r["target"] == "lobby" else "лобби")
    STAND.event(f"Настройки «{r['title']}» ({r['target']}): {msg.lower()}", "ok")
    return {"ok": True, "message": msg}


def settings_backups(sid):
    d = STATE / "backups" / re.sub(r"[^A-Za-z0-9_.-]+", "_", sid)
    if not d.is_dir():
        return []
    def made(f):  # время копии — из имени (copy2 сохраняет mtime исходного файла)
        try:
            return int(dt.datetime.strptime(f.name[:15], "%Y%m%d-%H%M%S").timestamp() * 1000)
        except ValueError:
            return int(f.stat().st_mtime * 1000)

    return sorted(({"name": f.name, "size": f.stat().st_size, "time": made(f)} for f in d.iterdir()),
                  key=lambda b: b["time"], reverse=True)


def settings_restore(sid, name):
    r = reg_get(sid)
    if not r:
        raise RuntimeError("Нет такого файла настроек")
    d = (STATE / "backups" / re.sub(r"[^A-Za-z0-9_.-]+", "_", sid)).resolve()
    src = (d / name).resolve()
    if src.parent != d or not src.is_file():
        raise RuntimeError("Нет такого бэкапа")
    if guard_live(r["path"]):
        raise RuntimeError("Файл живого сервера панель не меняет")
    backup_file(sid, r["path"])
    shutil.copyfile(src, r["path"])  # байт в байт, как было
    STAND.event(f"Настройки «{r['title']}»: восстановлены из {name}", "ok")
    return {"ok": True, "message": f"Восстановлено из {name}; текущая версия сохранена в бэкапах"}


# ===================================================================== сайт
SITE_PROBES = {
    "health": "/api/v1/health",
    "stats": "/api/v1/public/stats",
    "online": "/api/v1/public/online",
    "seeding": "/api/v1/public/seeding",
    "top": "/api/v1/public/top",
    "site": "/api/v1/public/site",
    "news": "/api/v1/public/news",
}


def site_info():
    up = 8080 in listening_ports()
    out = {"up": up, "url": CORE_URL, "probes": {}}
    if not up:
        return out
    results = {}

    def probe(k, path):
        r = http_get(CORE_URL + path, 3)
        body = r.pop("body", None)
        if body:
            try:
                r["json"] = json.loads(body)
            except ValueError:
                r["text"] = body[:500]
        results[k] = r

    th = [threading.Thread(target=probe, args=kv) for kv in SITE_PROBES.items()]
    for t in th:
        t.start()
    for t in th:
        t.join(5)
    page = http_get(CORE_URL + "/", 3)
    results["page"] = {"ok": page["ok"], "status": page.get("status"), "ms": page["ms"],
                       "title": (re.search(r"<title>(.*?)</title>", page.get("body") or "", re.S | re.I) or [None, None])[1]}
    mod = http_get(CORE_URL + "/admin/moderation", 3)
    results["moderation"] = {"ok": mod["ok"], "status": mod.get("status"), "ms": mod["ms"]}
    out["probes"] = results
    return out


# ===================================================================== новости (core → сайт, лаунчер, игра, боты)
NEWS_TAGS = ["news", "update", "event", "maintenance"]


def core_key():
    """Ключ admin-API core: PWP_CORE_KEY из окружения, иначе — ключ локального стенда из его core-config.json.
    В браузер ключ не уходит никогда."""
    k = os.environ.get("PWP_CORE_KEY", "").strip()
    if k:
        return k, "PWP_CORE_KEY"
    cfg = read_json(LOCAL / "core-config.json", {}) or {}
    keys = (cfg.get("api") or {}).get("keys") or []
    if keys and CORE_URL.startswith("http://127.0.0.1"):
        return str(keys[0]), "ключ стенда (core-config.json)"
    return None, None


def core_admin(method, path, body=None, timeout=8):
    key, _ = core_key()
    if not key:
        raise RuntimeError("Нет ключа core: задайте переменную окружения PWP_CORE_KEY")
    data = json.dumps(body, ensure_ascii=False).encode("utf-8") if body is not None else None
    req = urllib.request.Request(CORE_URL + path, data=data, method=method, headers={
        "Authorization": "Bearer " + key, "Content-Type": "application/json", "User-Agent": "pwp-panel"})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return json.loads(r.read().decode("utf-8") or "{}")
    except urllib.error.HTTPError as e:
        try:
            msg = json.loads(e.read().decode("utf-8", errors="replace"))
            msg = msg.get("error") or msg.get("title") or msg.get("message") or str(msg)
        except ValueError:
            msg = e.reason
        raise RuntimeError(f"core ответил {e.code}: {msg}") from None
    except OSError as e:
        raise RuntimeError(f"core недоступен: {e}") from None


def bots_news_channels():
    """Куда боты разошлют новость — только да/нет по bots/config.py (сами id и токены не читаем наружу)."""
    f = REPO / "bots" / "config.py"
    if not f.exists():
        return {"configured": False, "tg": False, "discord": False}
    text = f.read_text(encoding="utf-8", errors="replace")

    def has(*names):
        for n in names:
            m = re.search(rf"^\s*{n}\s*=\s*(.+)$", text, re.M)
            if m and re.sub(r"[\s'\"#].*$", "", m.group(1).strip().strip("'\"")) not in ("", "0", "None"):
                return True
        return False

    return {"configured": True, "tg": has("TG_NEWS_CHAT_ID", "TG_CALL_CHAT_ID"),
            "discord": has("DISCORD_NEWS_POST_CHANNEL_ID", "NEWS_CHANNEL_ID", "DISCORD_CALL_CHANNEL_ID")}


NEWS_SCHEDULE_DAYS = 90  # как NewsController.SCHEDULE_MAX_DAYS в core


def news_publish_at(raw):
    """Отложенная публикация: мс эпохи (из поля «Опубликовать в…»). Пусто/0/прошлое — сразу (None)."""
    if raw in (None, "", 0, False):
        return None, None
    try:
        at = int(raw)
    except (TypeError, ValueError):
        return None, "время публикации — не дата"
    now = int(time.time() * 1000)
    if at <= now:
        return None, None
    if at > now + NEWS_SCHEDULE_DAYS * 86_400_000:
        return None, f"запланировать можно не дальше чем на {NEWS_SCHEDULE_DAYS} дней"
    return at, None


def news_templates():
    """Шаблоны новостей — tools/panel/news_templates.json (их же цитирует docs/COMMUNITY_LAUNCH.md)."""
    data = read_json(HERE / "news_templates.json", {}) or {}
    return {"templates": data.get("templates") or []}


HOLIDAY_ID = re.compile(r"^[a-z0-9_]{3,32}$")
HOLIDAY_KINDS = ["newyear", "valentine", "april", "easter", "mcday", "summer", "halloween", "birthday"]


def holidays_list():
    """Праздничные события core (docs/HOLIDAY_EVENTS_PLAN.md): id, вид, вкл/выкл, фаза, ревизия."""
    if 8080 not in listening_ports():
        return {"up": False, "items": []}
    res = core_admin("GET", "/api/v1/admin/events")
    return {"up": True, "items": res.get("data") or [], "kinds": HOLIDAY_KINDS}


def holiday_get(eid):
    if not HOLIDAY_ID.match(eid or ""):
        raise RuntimeError("Неверный id события")
    return core_admin("GET", f"/api/v1/admin/events/{eid}").get("data") or {}


def holiday_backup(eid):
    """Копия настроек события перед правкой — в pwp-local/panel/backups/holiday_<id>/ (как у файлов настроек)."""
    try:
        cur = holiday_get(eid)
    except RuntimeError:
        return None
    if not cur:
        return None
    d = STATE / "backups" / ("holiday_" + eid)
    d.mkdir(parents=True, exist_ok=True)
    f = d / (time.strftime("%Y%m%d-%H%M%S") + ".json")
    f.write_text(json.dumps(cur, ensure_ascii=False, indent=2), encoding="utf-8")
    return f.name


def holiday_save(b):
    eid = str(b.get("id", "")).strip()
    kind = str(b.get("kind", "")).strip()
    errors = {}
    if not HOLIDAY_ID.match(eid):
        errors["id"] = "id — латиница, цифры и «_», 3–32 символа"
    if kind not in HOLIDAY_KINDS:
        errors["kind"] = "нет такого праздника"
    try:
        cfg = json.loads(b.get("config") or "")
        if not isinstance(cfg, dict):
            raise ValueError("не объект")
    except ValueError as e:
        errors["config"] = f"настройки — не JSON-объект: {e}"
        cfg = None
    if errors:
        return {"ok": False, "errors": errors, "error": "Проверьте поля"}
    backup = holiday_backup(eid)
    core_admin("PUT", f"/api/v1/admin/events/{eid}", {"kind": kind, "enabled": bool(b.get("enabled")), "config": cfg})
    STAND.event(f"Праздник {eid} сохранён", "ok")
    return {"ok": True, "message": "Событие сохранено" + (f" (прежние настройки — копия {backup})" if backup else "")}


def holiday_enable(b):
    eid = str(b.get("id", "")).strip()
    if not HOLIDAY_ID.match(eid):
        raise RuntimeError("Неверный id события")
    on = bool(b.get("enabled"))
    core_admin("POST", f"/api/v1/admin/events/{eid}/enabled", {"enabled": on})
    STAND.event(f"Праздник {eid} {'включён' if on else 'выключен'}", "ok")
    return {"ok": True, "message": "Событие включено — валюта и магазин работают по датам" if on else "Событие выключено"}


def news_list():
    if 8080 not in listening_ports():
        return {"up": False, "items": [], "bots": bots_news_channels()}
    _, src = core_key()
    res = core_admin("GET", "/api/v1/admin/news")
    return {"up": True, "items": res.get("data") or [], "keySource": src, "bots": bots_news_channels(),
            "botsRunning": STAND.is_up("bots")}


def news_save(b):
    title = str(b.get("title", "")).strip()
    body = str(b.get("body", "")).strip()
    tag = str(b.get("tag", "news"))
    image = str(b.get("imageUrl", "")).strip()
    errors = {}
    if not 1 <= len(title) <= 120:
        errors["title"] = "заголовок — от 1 до 120 символов"
    if not 1 <= len(body) <= 8000:
        errors["body"] = "текст — от 1 до 8000 символов"
    if tag not in NEWS_TAGS:
        errors["tag"] = "нет такого раздела"
    if image and (len(image) > 255 or not image.startswith(("https://", "http://"))):
        errors["imageUrl"] = "картинка — ссылка https://…"
    publish_at, at_err = news_publish_at(b.get("publishAt"))
    if at_err:
        errors["publishAt"] = at_err
    # начало ивента (мс): лаунчер напомнит за 15 минут; у других разделов не бывает
    try:
        starts_at = int(b.get("startsAt") or 0) if tag == "event" else 0
    except (TypeError, ValueError):
        starts_at = -1
    if starts_at and not 1_000_000_000_000 <= starts_at <= 4_102_444_800_000:
        errors["startsAt"] = "начало ивента — дата и время"
    if errors:
        return {"ok": False, "errors": errors, "error": "Проверьте поля"}
    payload = {"title": title, "body": body, "tag": tag, "imageUrl": image, "pinned": bool(b.get("pinned")),
               "published": b.get("published", True) is not False, "notifyTg": b.get("notifyTg", True) is not False,
               "notifyDiscord": b.get("notifyDiscord", True) is not False, "startsAt": starts_at,
               "publishAt": publish_at or 0}
    scheduled = bool(publish_at) and payload["published"]
    when = time.strftime("%d.%m %H:%M", time.localtime(publish_at / 1000)) if scheduled else ""
    nid = b.get("id")
    if nid:
        core_admin("PUT", f"/api/v1/admin/news/{int(nid)}", payload)
        STAND.event(f"Новость изменена: «{title}»", "ok")
        if scheduled:
            return {"ok": True, "message": f"Запланировано на {when}: в это время появится везде, боты разошлют сами", "id": int(nid)}
        return {"ok": True, "message": "Новость обновлена (на сайте и в лаунчере — сразу; боты повторно не шлют)", "id": int(nid)}
    res = core_admin("POST", "/api/v1/admin/news", payload)
    new_id = res.get("data")
    if scheduled:
        STAND.event(f"Новость запланирована на {when}: «{title}»", "ok")
        return {"ok": True, "message": f"Запланировано на {when}: сайт, лаунчер и игра покажут её в это время, "
                                       "боты разошлют сами (если запущены)", "id": new_id}
    where = ["сайт", "лаунчер", "игра"]
    bots = bots_news_channels()
    later = []  # куда уйдёт, только когда боты настроены и запущены
    for flag, key, name in (("notifyTg", "tg", "Telegram"), ("notifyDiscord", "discord", "Discord")):
        if not (payload["published"] and payload[flag]):
            continue
        (where if bots.get(key) and STAND.is_up("bots") else later).append(name)
    STAND.event(f"Новость опубликована: «{title}» → {', '.join(where)}", "ok")
    msg = "Опубликовано: " + ", ".join(where) if payload["published"] else "Сохранено скрытой (видна только в пульте)"
    if later:
        msg += f". {' и '.join(later)} — как только запустятся боты с каналом (сами разошлют)"
    return {"ok": True, "message": msg, "id": new_id}


# ===================================================================== HTTP
TOKEN = secrets.token_urlsafe(24)
LAST_SEEN = [time.time()]
OPENABLE = {
    "site": CORE_URL + "/",
    "moderation": CORE_URL + "/admin/moderation",
    "anticheat": CORE_URL + "/admin/moderation#ac",
}
CTYPES = {".html": "text/html; charset=utf-8", ".css": "text/css; charset=utf-8", ".js": "text/javascript; charset=utf-8",
          ".svg": "image/svg+xml", ".png": "image/png", ".ico": "image/x-icon", ".woff2": "font/woff2", ".json": "application/json"}


def folders():
    d = {"repo": REPO, "lobby": LOBBY, "template": TEMPLATE, "local": LOCAL, "backups": LOCAL / "backups",
         "panel": STATE, "logs.core": LOCAL / "logs", "logs.lobby": LOBBY / "logs", "bots": REPO / "bots",
         "scheduler": REPO / "pwp-scheduler", "settings-backups": STATE / "backups"}
    for m in match_dirs():
        d[f"match:{m.name}"] = m
    return d


class Handler(BaseHTTPRequestHandler):
    server_version = "PWPPanel/1"

    def log_message(self, fmt, *args):  # без шума в консоль
        pass

    def host_ok(self):
        host = (self.headers.get("Host") or "").lower()
        port = self.server.server_address[1]
        return host in (f"127.0.0.1:{port}", f"localhost:{port}")

    def send(self, code, body, ctype="application/json; charset=utf-8", extra=None):
        if isinstance(body, (dict, list)):
            body = json.dumps(body, ensure_ascii=False, default=str).encode("utf-8")
        elif isinstance(body, str):
            body = body.encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Referrer-Policy", "no-referrer")
        for k, v in (extra or {}).items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        self.route("GET")

    def do_POST(self):
        self.route("POST")

    def route(self, method):
        if not self.host_ok():
            return self.send(403, {"error": "host"})
        u = urlparse(self.path)
        path = u.path
        q = {k: v[-1] for k, v in parse_qs(u.query).items()}
        if method == "GET" and path in ("/", "/index.html"):
            html = (WEB / "index.html").read_text(encoding="utf-8").replace("{{TOKEN}}", TOKEN)
            return self.send(200, html, CTYPES[".html"], {
                "Content-Security-Policy": "default-src 'self'; img-src 'self' data: https: http:; style-src 'self' 'unsafe-inline'; "
                                           "script-src 'self'; connect-src 'self'; frame-ancestors 'none'"})
        if method == "GET" and path.startswith("/web/"):
            f = (WEB / path[5:]).resolve()
            if WEB.resolve() not in f.parents or not f.is_file():
                return self.send(404, {"error": "нет файла"})
            return self.send(200, f.read_bytes(), CTYPES.get(f.suffix, "application/octet-stream"))
        if path == "/api/hello":
            return self.send(200, {"app": "pwp-panel"})
        if not path.startswith("/api/"):
            return self.send(404, {"error": "нет такой страницы"})
        # сравнение за постоянное время (байтами: в заголовке может прийти не-ASCII)
        if not hmac.compare_digest((self.headers.get("X-PWP-Token") or "").encode("utf-8"), TOKEN.encode("utf-8")):
            return self.send(403, {"error": "нет токена — откройте панель заново"})
        LAST_SEEN[0] = time.time()
        body = {}
        if method == "POST":
            n = int(self.headers.get("Content-Length") or 0)
            if n > 5_000_000:
                return self.send(413, {"error": "слишком большой запрос"})
            try:
                body = json.loads(self.rfile.read(n) or b"{}")
            except ValueError:
                return self.send(400, {"error": "битый JSON"})
        try:
            res = self.api(method, path, q, body)
        except RuntimeError as e:
            return self.send(400, {"ok": False, "error": str(e)})
        except Exception as e:  # noqa: BLE001 — панель не падает от одной ошибки, причина — в ответ и в лог
            LOG.exception("api %s", path)
            return self.send(500, {"ok": False, "error": f"{type(e).__name__}: {e}"})
        if res is None:
            return self.send(404, {"error": "нет такого метода"})
        return self.send(200, res)

    def api(self, method, path, q, b):
        if path == "/api/status":
            snap = STAND.get()
            snap["paths"] = {"repo": str(REPO), "lobby": str(LOBBY), "template": str(TEMPLATE), "local": str(LOCAL)}
            return snap
        if path == "/api/service" and method == "POST":
            sid, action = b.get("id", ""), b.get("action")
            if sid not in SVC and not (sid.startswith("match:") and re.fullmatch(r"match:match_\d+", sid)):
                raise RuntimeError("Неизвестная часть стенда")
            if action == "start":
                ok, msg = STAND.start(sid)
            elif action == "stop":
                ok, msg = STAND.stop(sid)
            elif action == "kill":
                ok, msg = STAND.stop(sid, force=True)
            elif action == "restart":
                ok, msg = STAND.restart(sid)
            else:
                raise RuntimeError("Неизвестное действие")
            STAND.collect()
            return {"ok": ok, "message": msg}
        if path == "/api/all" and method == "POST":
            if b.get("action") == "start":
                ok, msg = STAND.start_all(bool(b.get("bots", True)), bool(b.get("scheduler", False)))
            else:
                ok, msg = STAND.stop_all()
            return {"ok": ok, "message": msg}
        if path == "/api/auto" and method == "POST":
            STAND.auto = bool(b.get("on"))
            STAND.auto_hist.clear()
            STAND.event("Авто включено: база → core → лобби поднимаются сами" if STAND.auto else "Авто выключено")
            return {"ok": True, "auto": STAND.auto}
        if path == "/api/rcon" and method == "POST":
            cmd = str(b.get("cmd", "")).strip().lstrip("/")
            if not cmd or len(cmd) > 500 or "\n" in cmd:
                raise RuntimeError("Пустая или слишком длинная команда")
            try:
                out = rcon(cmd)
            except (OSError, RuntimeError, struct.error) as e:
                return {"ok": False, "error": f"RCON недоступен: {e}"}
            LOG.info("rcon> %s", cmd)
            return {"ok": True, "out": out or "(ок, без ответа)"}
        if path == "/api/logsources":
            return list(log_sources().values())
        if path == "/api/log":
            src = log_sources().get(q.get("src", ""))
            if not src:
                raise RuntimeError("Нет такого лога")
            return read_log(Path(src["path"]), int(q.get("offset", "-1")), int(q.get("tail", "98304")))
        if path == "/api/jobs":
            return {"defs": [d for d in JOB_DEFS if not d.get("hidden")], "jobs": Jobs.snapshot(),
                    "standTargets": stand_targets(), "live": str(LIVE_SERVER)}
        if path == "/api/jobs/run" and method == "POST":
            ok, msg, job = start_job(b.get("kind", ""), b.get("opts") or {})
            if msg == "LIVE":
                return {"ok": False, "live": True, "error": "Среди папок — живой сервер Desktop\\PWP-Server"}
            return {"ok": ok, "message": msg if ok else None, "error": None if ok else msg,
                    "job": job.as_dict() if job else None}
        if path == "/api/jobs/cancel" and method == "POST":
            ok, msg = Jobs.cancel(b.get("id", ""))
            return {"ok": ok, "message": msg}
        if path == "/api/site":
            return site_info()
        if path == "/api/open" and method == "POST":
            what = b.get("what", "")
            if what in OPENABLE:
                webbrowser.open(OPENABLE[what])
                return {"ok": True}
            fl = folders()
            if what.startswith("folder:") and what[7:] in fl:
                d = Path(fl[what[7:]])
                if not d.exists():
                    raise RuntimeError(f"Папки нет: {d}")
                os.startfile(d)  # noqa: S606 — папка из белого списка
                return {"ok": True}
            if what.startswith("log:"):
                src = log_sources().get(what[4:])
                if src and Path(src["path"]).exists():
                    os.startfile(Path(src["path"]))  # noqa: S606
                    return {"ok": True}
                raise RuntimeError("Файла лога пока нет")
            if what.startswith("settings:"):
                r = reg_get(what[9:])
                if r and r["path"].exists():
                    subprocess.Popen(["explorer.exe", "/select,", str(r["path"])])
                    return {"ok": True}
                raise RuntimeError("Файла нет")
            raise RuntimeError("Нельзя открыть")
        if path == "/api/db/status":
            st = Db.status()
            st["backups"] = Db.backups() if st else []
            return st
        if path == "/api/db/table":
            return Db.table(q.get("name", ""), int(q.get("offset", 0)), int(q.get("limit", 50)), q.get("order"),
                            q.get("desc") == "1", q.get("col"), q.get("q"), q.get("reveal") == "1")
        if path == "/api/db/backup" and method == "POST":
            if 3306 not in listening_ports():
                raise RuntimeError("База не запущена")
            if any(j.kind in ("db_backup", "db_restore") for j in Jobs.running()):
                raise RuntimeError("Уже идёт бэкап или восстановление")
            j = Jobs.run_func("db_backup", "Бэкап базы", lambda job: Db.dump(job))
            return {"ok": True, "job": j.as_dict()}
        if path == "/api/db/restore" and method == "POST":
            if 3306 not in listening_ports():
                raise RuntimeError("База не запущена")
            target = b.get("target")
            name = str(b.get("name", ""))
            if target not in ("new", "main"):
                raise RuntimeError("Куда восстанавливать?")
            if target == "main" and b.get("confirm") != DB_NAME:
                raise RuntimeError(f"Для замены основной базы введите её имя: {DB_NAME}")
            if any(j.kind in ("db_backup", "db_restore") for j in Jobs.running()):
                raise RuntimeError("Уже идёт бэкап или восстановление")
            j = Jobs.run_func("db_restore", "Восстановление базы" + (" (замена pwp_core)" if target == "main" else " (в новую базу)"),
                              lambda job: Db.restore(job, name, target))
            return {"ok": True, "job": j.as_dict()}
        if path == "/api/settings/list":
            return settings_list()
        if path == "/api/settings/get":
            return settings_get(q.get("id", ""))
        if path == "/api/settings/save" and method == "POST":
            return settings_save(b.get("id", ""), b.get("values"), b.get("raw"), bool(b.get("twin")))
        if path == "/api/settings/backups":
            return settings_backups(q.get("id", ""))
        if path == "/api/settings/restore" and method == "POST":
            return settings_restore(b.get("id", ""), b.get("name", ""))
        if path == "/api/holidays":
            return holidays_list()
        if path == "/api/holidays/get":
            return holiday_get(q.get("id", ""))
        if path == "/api/holidays/save" and method == "POST":
            return holiday_save(b)
        if path == "/api/holidays/enable" and method == "POST":
            return holiday_enable(b)
        if path == "/api/news":
            return news_list()
        if path == "/api/news/save" and method == "POST":
            return news_save(b)
        if path == "/api/news/templates":
            return news_templates()
        if path == "/api/folders":
            return {k: str(v) for k, v in folders().items()}
        if path == "/api/quit" and method == "POST":
            threading.Thread(target=lambda: (time.sleep(0.3), os._exit(0)), daemon=True).start()
            return {"ok": True}
        return None


def read_log(p, offset, tail):
    if not p.exists():
        return {"exists": False, "offset": 0, "text": "", "size": 0, "path": str(p)}
    size = p.stat().st_size
    reset = False
    if offset < 0 or offset > size:
        reset = offset > size
        offset = max(0, size - tail)
        start_mid = offset > 0
    else:
        start_mid = False
    with open(p, "rb") as f:
        f.seek(offset)
        data = f.read(min(size - offset, 512 * 1024))
    if start_mid:
        nl = data.find(b"\n")
        if nl >= 0:
            data = data[nl + 1:]
    # не отдаём недописанную строку: следующий запрос начнёт с неё
    end = len(data)
    if data and not data.endswith(b"\n"):
        cut = data.rfind(b"\n")
        if cut >= 0 and len(data) - cut < 8192:
            end = cut + 1
    new_offset = (size - (len(data) - end)) if not start_mid else size - (len(data) - end)
    text = decode(data[:end])
    return {"exists": True, "offset": new_offset, "text": text, "size": size, "path": str(p), "reset": reset,
            "mtime": int(p.stat().st_mtime * 1000)}


def collector():
    while True:
        try:
            STAND.collect()
        except Exception:  # noqa: BLE001 — сборщик живёт всегда
            LOG.exception("collect")
        time.sleep(2)


def idle_watch(limit):
    while True:
        time.sleep(5)
        if time.time() - LAST_SEEN[0] > limit and not Jobs.running():
            LOG.info("окно закрыто %d с — выхожу", limit)
            os._exit(0)


def print_status():
    STAND.collect()
    snap = STAND.get()
    for r in snap["services"] + snap["matches"]:
        st = {"up": "работает", "down": "выключен", "starting": "запуск", "stopping": "остановка"}[r["state"]]
        extra = ""
        if r.get("match"):
            extra = f"{r['match'].get('stage') or ''} {r['match'].get('mode') or ''}"
        print(f"{r['name']:<22} {str(r['port'] or ''):>6}  {st:<10} {extra}")


def main():
    ap = argparse.ArgumentParser(description="PWP Панель")
    ap.add_argument("--port", type=int, default=8765)
    ap.add_argument("--auto", action="store_true", help="сразу включить «Авто: держать запущенным»")
    ap.add_argument("--status", action="store_true", help="напечатать состояние стенда и выйти")
    ap.add_argument("--idle-exit", type=int, default=30, help="выйти через N с без окна (0 — никогда)")
    args = ap.parse_args()
    if args.status:
        print_status()
        return
    Jobs.load()
    STAND.auto = args.auto
    try:
        srv = ThreadingHTTPServer(("127.0.0.1", args.port), Handler)
    except OSError as e:
        LOG.error("порт %d занят: %s", args.port, e)
        sys.exit(2)
    srv.daemon_threads = True
    STAND.event("Панель запущена" + (" · Авто включено" if args.auto else ""))
    threading.Thread(target=collector, daemon=True).start()
    if args.idle_exit > 0:
        threading.Thread(target=idle_watch, args=(args.idle_exit,), daemon=True).start()
    LOG.info("PWP Панель на http://127.0.0.1:%d/", args.port)
    srv.serve_forever()


if __name__ == "__main__":
    main()
