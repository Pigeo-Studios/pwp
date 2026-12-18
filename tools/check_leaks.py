#!/usr/bin/env python3
"""Проверка утечек PWP: секреты в git, секреты в логах, незакрытые Files-потоки,
широковещательные пакеты, статики без очистки. Только stdlib.

  py -3 tools/check_leaks.py                    все проверки
  py -3 tools/check_leaks.py --only secrets     одна проверка (secrets, log-secrets, files-stream, broadcast, synced,
                                                static-cleanup, tx-close, executor-daemon)
  py -3 tools/check_leaks.py --update-allow     дописать новые широковещательные места и синхронизируемые поля
                                                в tools/netleak_allow.txt (с причиной «ПРОВЕРИТЬ»)

Значения найденных секретов НЕ печатаются — только «файл:строка: тип». Код выхода 1 при ошибках.
"""
import re
import subprocess
import sys
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ALLOW_FILE = ROOT / "tools" / "netleak_allow.txt"
MAX_SIZE = 2 * 1024 * 1024

# Файлы с настоящими секретами: не открываем никогда (даже если вдруг в git).
NEVER_OPEN = {"core-service/config.json", "pwp-scheduler/config.json", "bots/config.py", ".env", "bots/.env"}
# Эти пути не должны быть в git.
FORBIDDEN_TRACKED = ("core-service/config.json", "pwp-scheduler/config.json", "bots/config.py", ".env", "bots/.env")
ALLOWED_ROOT_BAT = {"gradlew.bat"}

BIN_EXT = {".png", ".jpg", ".jpeg", ".gif", ".ogg", ".wav", ".mp3", ".mp4", ".jar", ".zip", ".class", ".ttf", ".otf",
           ".nbt", ".dat", ".webp", ".ico", ".apng", ".bin", ".gz", ".7z", ".exe", ".dll", ".so", ".pdf", ".psd",
           ".mcmeta", ".lock", ".woff", ".woff2", ".blend", ".glb", ".fbx", ".obj", ".mca"}

errors: list[str] = []
warns: list[str] = []
counts: Counter = Counter()


def err(kind, msg):
    errors.append(msg)
    counts[("ERROR", kind)] += 1


def warn(kind, msg):
    warns.append(msg)
    counts[("WARN", kind)] += 1


_tracked: list[str] | None = None


def tracked() -> list[str]:
    global _tracked
    if _tracked is None:
        # отслеживаемые и новые, ещё не добавленные (кроме .gitignore): новый файл проверяется до коммита
        try:
            out = subprocess.run(
                ["git", "ls-files", "-z", "--cached", "--others", "--exclude-standard"],
                cwd=ROOT, capture_output=True, check=True,
            ).stdout
        except (OSError, subprocess.CalledProcessError) as e:
            warn("git", f"git ls-files недоступен ({e}) — проверка утечек пропущена")
            out = b""
        _tracked = sorted({p for p in out.decode("utf-8", "replace").split("\0") if p})
    return _tracked


def read_lines(rel: str):
    """Строки файла или None (нет файла, бинарный, большой, запретный)."""
    if rel in NEVER_OPEN or rel.endswith(".bat"):
        return None
    p = ROOT / rel
    try:
        if not p.is_file() or p.stat().st_size > MAX_SIZE or p.suffix.lower() in BIN_EXT:
            return None
        data = p.read_bytes()
    except OSError:
        return None
    if b"\0" in data[:4096]:
        return None
    return data.decode("utf-8", "replace").splitlines()


def is_test(rel: str) -> bool:
    return "/src/test/" in rel or rel.startswith("src/test/")


# ------------------------------------------------------------------ 1. secrets

TOKEN_PATTERNS = [
    ("токен Telegram", re.compile(r"\b\d{8,10}:AA[A-Za-z0-9_-]{33}\b")),
    ("приватный ключ", re.compile(r"BEGIN [A-Z ]*PRIVATE KEY")),
    ("вебхук Discord", re.compile(r"discord(app)?\.com/api/webhooks/\d+/[\w-]+")),
    ("JWT", re.compile(r"eyJ[\w-]{8,}\.[\w-]{8,}\.[\w-]{8,}")),
]
ASSIGN = re.compile(
    r"""(api[_-]?key|token|secret|passw(or)?d|rcon\.password)["']?\s*[:=]\s*["']([A-Za-z0-9+/=_-]{20,})["']""",
    re.I)
SAFE_VALUE = re.compile(r"example|changeme|test|placeholder|xxx|your[_-]|dummy|sample", re.I)


def check_secrets():
    for bad in FORBIDDEN_TRACKED:
        if bad in tracked():
            err("secrets", f"{bad}: файл с секретами в git (должен быть в .gitignore, git rm --cached)")
    for f in tracked():
        if "/" not in f and f.endswith(".bat") and f not in ALLOWED_ROOT_BAT:
            err("secrets", f"{f}: .bat в корне в git (в них ключи; в .gitignore)")
    for rel in tracked():
        if rel.startswith(("graphify-out/", "docs/ideas/")) or is_test(rel) or rel.endswith(".example") or ".example." in rel:
            continue
        lines = read_lines(rel)
        if lines is None:
            continue
        for i, line in enumerate(lines, 1):
            if len(line) > 4000:
                continue
            for kind, rx in TOKEN_PATTERNS:
                if rx.search(line):
                    err("secrets", f"{rel}:{i}: {kind}")
            m = ASSIGN.search(line)
            if m:
                val = m.group(3)
                if SAFE_VALUE.search(val) or val.startswith("PWP_") or "${" in line[m.start():m.end() + 2]:
                    continue
                # значение, похожее на идентификатор/путь/ключ lang, а не на секрет: нужны и буквы, и цифры
                if not (re.search(r"[A-Za-z]", val) and re.search(r"\d", val)):
                    continue
                err("secrets", f"{rel}:{i}: присвоение секрета в коде ({m.group(1)})")


# ------------------------------------------------------------------ 2. log-secrets

JAVA_LOG = re.compile(r"\b(LOG|LOGGER|log|logger)\.(info|warn|error|debug|trace)\s*\(")
PY_LOG = re.compile(r"\b(log|logger|logging|LOG)\.\w+\s*\(|\bprint\s*\(")
SECRET_NAME = re.compile(r"(?i)(token|(api|secret|private|access|auth)_?key|authorization|password|secret|bearer)")
SKIP_MARK = re.compile(r"(?i)mask|redact|REDACTED|hash")


def strip_strings(s: str) -> str:
    """Убирает содержимое строковых литералов — имена переменных ищем только в аргументах."""
    s = re.sub(r'"(?:\\.|[^"\\])*"', '""', s)
    s = re.sub(r"'(?:\\.|[^'\\])*'", "''", s)
    return s


def log_args(line: str, rx) -> str | None:
    m = rx.search(line)
    if not m:
        return None
    return strip_strings(line[m.end():])


def check_log_secrets():
    for rel in tracked():
        if is_test(rel):
            continue
        if rel.endswith(".java"):
            rx = JAVA_LOG
        elif rel.endswith(".py"):
            rx = PY_LOG
        else:
            continue
        lines = read_lines(rel)
        if lines is None:
            continue
        for i, line in enumerate(lines, 1):
            if SKIP_MARK.search(line) or line.lstrip().startswith(("//", "#")):
                continue
            args = log_args(line, rx)
            if args is None:
                continue
            m = SECRET_NAME.search(args)
            if m:
                err("log-secrets", f"{rel}:{i}: в лог попадает переменная «{m.group(1).lower()}»")
    # httpx пишет полный URL запроса (с токеном Telegram) на INFO
    for base in ("bots", "pwp-scheduler"):
        d = ROOT / base
        if not d.is_dir():
            continue
        files = [f for f in tracked() if f.startswith(base + "/") and f.endswith(".py")]
        uses, quiet = [], False
        for rel in files:
            lines = read_lines(rel)
            if lines is None:
                continue
            text = "\n".join(lines)
            if re.search(r"^\s*(import\s+[\w ,]*\b(httpx|telegram)\b|from\s+(httpx|telegram)\b)", text, re.M):
                uses.append(rel)
            # прямой вызов или цикл по списку логгеров: for n in ("httpx", ...): getLogger(n).setLevel(WARNING)
            level = r"\.setLevel\(\s*(logging\.)?(WARNING|ERROR|CRITICAL|\d+)"
            if re.search(r"getLogger\(\s*[\"']httpx[\"']\s*\)" + level, text) or re.search(
                r"for\s+(\w+)\s+in\s+[\(\[][^\)\]]*[\"']httpx[\"'][^\)\]]*[\)\]]\s*:\s*\n?\s*[\w.]*getLogger\(\s*\1\s*\)" + level,
                text,
            ):
                quiet = True
        if uses and not quiet:
            err("log-secrets", f"{base}/: используется httpx/telegram ({uses[0]}…), но нет "
                f"logging.getLogger(\"httpx\").setLevel(logging.WARNING) — токен Telegram попадёт в лог URL")


# ------------------------------------------------------------------ 3. files-stream

FILES_STREAM = re.compile(r"\bFiles\.(list|walk|lines|find)\(")


def check_files_stream():
    for rel in tracked():
        if not rel.endswith(".java") or is_test(rel):
            continue
        lines = read_lines(rel)
        if lines is None:
            continue
        for i, line in enumerate(lines):
            if not FILES_STREAM.search(line) or line.lstrip().startswith(("//", "*")):
                continue
            ctx = lines[max(0, i - 2): i + 1]
            if not any("try (" in c or "try(" in c for c in ctx):
                err("files-stream", f"{rel}:{i + 1}: Files.{FILES_STREAM.search(line).group(1)}() вне try-with-resources (поток/дескриптор не закрывается)")


# ------------------------------------------------------------------ 4. broadcast

BROADCAST_DIRS = ("pwp-game/src/", "pwp-core/src/", "pwp-fpv/src/")
BROADCAST = re.compile(r"PacketDistributor\.(ALL|DIMENSION|NEAR)\b|\b(sendToAllClients|broadcastSystemMessage)\b")


def broadcast_sites() -> Counter:
    found: Counter = Counter()
    for rel in tracked():
        if not rel.endswith(".java") or not rel.startswith(BROADCAST_DIRS) or is_test(rel):
            continue
        lines = read_lines(rel)
        if lines is None:
            continue
        for line in lines:
            if line.lstrip().startswith(("//", "*", "import ")):
                continue
            for m in BROADCAST.finditer(line):
                name = m.group(1) or m.group(2)
                found[(rel, "PacketDistributor." + name if m.group(1) else name)] += 1
    return found


def load_allow() -> dict:
    allow = {}
    if ALLOW_FILE.is_file():
        for raw in ALLOW_FILE.read_text(encoding="utf-8").splitlines():
            if not raw.strip() or raw.lstrip().startswith("#"):
                continue
            body, _, reason = raw.partition("#")
            parts = body.split()
            if len(parts) >= 2:
                allow[(parts[0], parts[1])] = reason.strip()
    return allow


def append_allow(new):
    with ALLOW_FILE.open("a", encoding="utf-8", newline="\n") as f:
        for rel, dist in new:
            f.write(f"{rel}  {dist}  # ПРОВЕРИТЬ\n")
    print(f"Дописано в {ALLOW_FILE.relative_to(ROOT)}: {len(new)} (причина «ПРОВЕРИТЬ»)")


def check_broadcast(update=False):
    found = broadcast_sites()
    allow = load_allow()
    new = sorted(k for k in found if k not in allow)
    if update:
        if new:
            append_allow(new)
        return
    for rel, dist in new:
        err("broadcast", f"{rel}: новый широковещательный пакет {dist} — проверь, что в нём нет данных чужой команды, "
            f"и добавь в tools/netleak_allow.txt с причиной")


# ------------------------------------------------------------------ 4б. synced (метаданные сущностей, тег блока)
# Поле SynchedEntityData ванильный трекинг шлёт ВСЕМ, кто видит сущность, а getUpdateTag — всем, кто прогрузил чанк,
# мимо TeamVisibility. Так враг узнавал точку оператора дрона, цель Шахеда, запасы ФОБа. Каждое такое поле — в белом
# списке tools/netleak_allow.txt с причиной, почему его можно знать врагу (видно глазом, нужно клиенту для рисования).

DEFINE_ID = re.compile(r"SynchedEntityData\.defineId\(")
SAME_LINE_NAME = re.compile(r"\b([A-Z][A-Z0-9_]*)\s*=\s*SynchedEntityData\.defineId")
PREV_LINE_NAME = re.compile(r"\b([A-Z][A-Z0-9_]*)\s*=\s*$")
NEXT_LINE_NAME = re.compile(r"^\s*([A-Z][A-Z0-9_]*)\s*=\s*var\d+\s*;")
UPDATE_TAG = re.compile(r"\bCompoundTag\s+getUpdateTag\s*\(")


def synced_sites() -> set:
    found = set()
    for rel in tracked():
        if not rel.endswith(".java") or not rel.startswith(BROADCAST_DIRS) or is_test(rel):
            continue
        lines = read_lines(rel)
        if lines is None:
            continue
        for i, line in enumerate(lines):
            if line.lstrip().startswith(("//", "*")):
                continue
            if UPDATE_TAG.search(line):
                found.add((rel, "getUpdateTag"))
            if not DEFINE_ID.search(line):
                continue
            m = SAME_LINE_NAME.search(line)
            if not m and i > 0:
                m = PREV_LINE_NAME.search(lines[i - 1])
            if not m and i + 1 < len(lines):
                m = NEXT_LINE_NAME.search(lines[i + 1])
            found.add((rel, "synced:" + (m.group(1) if m else f"строка{i + 1}")))
    return found


def check_synced(update=False):
    found = synced_sites()
    allow = load_allow()
    new = sorted(k for k in found if k not in allow)
    if update:
        if new:
            append_allow(new)
        return
    for rel, what in new:
        err("synced", f"{rel}: {what} — уходит всем вокруг, мимо TeamVisibility; проверь, что враг не узнает скрытого "
            f"(позиция, цель, запасы, владелец), и добавь в tools/netleak_allow.txt с причиной")
    for rel, what in allow:
        if (what.startswith("synced:") or what == "getUpdateTag") and (rel, what) not in found:
            warn("synced", f"tools/netleak_allow.txt: {rel} {what} больше нет в коде — убери строку")


# ------------------------------------------------------------------ 5. static-cleanup

STATIC_COLL = re.compile(
    r"static\s+(?:final\s+)?(?:Map|HashMap|ConcurrentHashMap|Set|HashSet|Deque|List)\s*<\s*"
    r"(?:UUID|ServerPlayer|Player|Entity|Level|ServerLevel)\b[^=;]*?>\s*(\w+)\s*(?=[=;])")
WEAK_LEVEL = re.compile(r"WeakHashMap\s*<\s*(?:Level|ServerLevel|ClientLevel)\s*,([^=;]*)>\s*(\w+)")


def check_static_cleanup():
    for rel in tracked():
        if not rel.endswith(".java") or is_test(rel):
            continue
        lines = read_lines(rel)
        if lines is None:
            continue
        text = "\n".join(lines)
        subscriber = "@SubscribeEvent" in text or "EventBusSubscriber" in text
        for i, line in enumerate(lines):
            m = WEAK_LEVEL.search(line)
            if m and "Entity" in m.group(1):
                warn("static-cleanup", f"{rel}:{i + 1}: WeakHashMap<Level,…{m.group(2)}> со ссылками на Entity — "
                     f"значение держит ключ, Level не освободится")
            if not subscriber:
                continue
            m = STATIC_COLL.search(line)
            if not m:
                continue
            name = m.group(1)
            if any("CLEANUP:" in x for x in lines[max(0, i - 2): i]):
                continue
            if re.search(rf"\b{re.escape(name)}\s*\.\s*(?:(?:values|keySet|entrySet)\(\)\s*\.\s*)?(remove\(|clear\(\)|removeIf\(|removeAll\(|keySet\(\)\.remove)", text):
                continue
            warn("static-cleanup", f"{rel}:{i + 1}: static-коллекция {name} с игроками/уровнями без remove/clear/removeIf "
                 f"(или добавь «// CLEANUP:» над полем)")


# ------------------------------------------------------------------ 6. tx-close (соединение пула не возвращается)
# finally { c.setAutoCommit(true); c.close(); }: порвалось соединение — setAutoCommit бросает, close не вызывается,
# слот Hikari потерян навсегда; после poolSize сбоев core висит на getConnection. Возврат — DatabaseManager.closeTx.

AUTOCOMMIT_ON = re.compile(r"^\s*\w+\.setAutoCommit\(\s*true\s*\)\s*;")
PLAIN_CLOSE = re.compile(r"^\s*\w+\.close\(\)\s*;")


def check_tx_close():
    for rel in tracked():
        if not rel.startswith("core-service/src/main/") or not rel.endswith(".java"):
            continue
        lines = read_lines(rel)
        if lines is None:
            continue
        for i in range(len(lines) - 1):
            if AUTOCOMMIT_ON.search(lines[i]) and PLAIN_CLOSE.search(lines[i + 1]):
                err("tx-close", f"{rel}:{i + 2}: close() сразу после setAutoCommit(true) — бросит setAutoCommit, и "
                    f"соединение не вернётся в пул (DatabaseManager.closeTx или try-with-resources)")


# ------------------------------------------------------------------ 7. executor-daemon
# Пул без фабрики потоков — не-daemon потоки без имени: держат JVM при остановке, в дампе потоков не опознать.

BARE_EXECUTOR = re.compile(
    r"Executors\.new(SingleThreadScheduledExecutor|SingleThreadExecutor|CachedThreadPool)\(\s*\)"
    r"|Executors\.new(FixedThreadPool|ScheduledThreadPool)\(\s*[\w.]+\s*\)")


def check_executor_daemon():
    for rel in tracked():
        if not rel.endswith(".java") or is_test(rel):
            continue
        lines = read_lines(rel)
        if lines is None:
            continue
        for i, line in enumerate(lines):
            if line.lstrip().startswith(("//", "*")):
                continue
            m = BARE_EXECUTOR.search(line)
            if m:
                warn("executor-daemon", f"{rel}:{i + 1}: {m.group(0)} без фабрики потоков — не-daemon и без имени "
                     f"(держит JVM при остановке); дай фабрику с setDaemon(true) и именем")


# ------------------------------------------------------------------ main

CHECKS = {
    "secrets": check_secrets,
    "log-secrets": check_log_secrets,
    "files-stream": check_files_stream,
    "broadcast": check_broadcast,
    "synced": check_synced,
    "static-cleanup": check_static_cleanup,
    "tx-close": check_tx_close,
    "executor-daemon": check_executor_daemon,
}


def main(argv=None):
    argv = list(sys.argv[1:] if argv is None else argv)
    only = None
    if "--only" in argv:
        k = argv.index("--only")
        only = argv[k + 1] if k + 1 < len(argv) else None
        if only not in CHECKS:
            print(f"Неизвестная проверка «{only}». Доступны: {', '.join(CHECKS)}")
            return 2
    if "--update-allow" in argv:
        check_broadcast(update=True)
        check_synced(update=True)
        return 0
    for name, fn in CHECKS.items():
        if only and name != only:
            continue
        fn()
    for w in warns:
        print(f"WARN  {w}")
    for e in errors:
        print(f"ERROR {e}")
    by_kind = ", ".join(f"{k}: {v}" for (lvl, k), v in sorted(counts.items())) or "нет находок"
    print(f"check_leaks: ошибок {len(errors)}, предупреждений {len(warns)} ({by_kind})")
    return 1 if errors else 0


def run_for_doctor(err_fn, warn_fn):
    """Подключение в pwp_doctor: те же находки в его ведра."""
    for fn in CHECKS.values():
        fn()
    for w in warns:
        warn_fn("leaks", w)
    for e in errors:
        err_fn("leaks", e)


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    sys.exit(main())
