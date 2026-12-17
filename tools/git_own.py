"""Коммит только своих правок в файлах, которые параллельно правят другие сессии.

В рабочей копии main часто лежат чужие незакоммиченные правки. `git add файл` забрал бы их в твой коммит.
Скрипт запоминает файл ДО твоей правки и потом кладёт в индекс HEAD + только твою разницу:

    py -3 tools/git_own.py snap путь [путь...]   # перед правкой: снимок текущего состояния (с чужими правками)
    ... правишь ...
    py -3 tools/git_own.py stage путь [путь...]  # в индекс: HEAD + (снимок → сейчас); чужое остаётся в рабочей копии
    py -3 tools/git_own.py drop <путь...> | --all  # забыть снимки своих файлов (--all — все, и чужих работников)
    git commit ...

Файл без снимка — отказ (не угадываем, что твоё; если всё в нём твоё — обычный `git add`).
Новый файл, которого нет в HEAD, — целиком; удалённый с диска — удаление.
Конфликт (твоя правка задела строки чужой) — отказ, индекс не трогается.
Снимки лежат в .git/pwp-own/ (в git не идут).
"""

from __future__ import annotations

import subprocess
import sys
import time
from pathlib import Path


def git(*args: str, input_bytes: bytes | None = None, check: bool = True) -> subprocess.CompletedProcess:
    return subprocess.run(["git", *args], input=input_bytes, capture_output=True, check=check)


def repo_root() -> Path:
    return Path(git("rev-parse", "--show-toplevel").stdout.decode().strip())


def rel(root: Path, p: str) -> str:
    return Path(p).resolve().relative_to(root.resolve()).as_posix()


def snap_dir() -> Path:
    return Path(git("rev-parse", "--git-dir").stdout.decode().strip()).resolve() / "pwp-own"


def in_head(path: str) -> bytes | None:
    r = git("show", f"HEAD:{path}", check=False)
    return r.stdout if r.returncode == 0 else None


def is_dirty(path: str) -> bool:
    return bool(git("status", "--porcelain", "--", path).stdout.strip())


def to_index_form(path: str, data: bytes) -> bytes:
    """Содержимое рабочей копии → как его хранит git (фильтры пути: autocrlf, eol из .gitattributes).
    Без этого CRLF рабочей копии против LF в HEAD дают «изменён весь файл» и ложный конфликт."""
    blob = git("hash-object", "-w", "--stdin", f"--path={path}", input_bytes=data).stdout.decode().strip()
    return git("cat-file", "blob", blob).stdout


def stage_bytes(path: str, data: bytes) -> None:
    """data — уже в форме индекса (после to_index_form или из HEAD): фильтры повторно не применять."""
    blob = git("hash-object", "-w", "--stdin", "--no-filters", input_bytes=data).stdout.decode().strip()
    mode = "100755" if path.endswith((".sh", "gradlew")) else "100644"
    # индекс могут на миг занять другие сессии и хуки (index.lock) — несколько попыток
    for attempt in range(10):
        r = git("update-index", "--add", "--cacheinfo", f"{mode},{blob},{path}", check=False)
        if r.returncode == 0:
            return
        if b"index.lock" not in r.stderr:
            break
        time.sleep(0.5)
    raise RuntimeError(f"git update-index {path}: {r.stderr.decode(errors='replace').strip()}")


def cmd_snap(root: Path, paths: list[str]) -> int:
    d = snap_dir()
    for p in paths:
        r = rel(root, p)
        src = root / r
        dst = d / r
        dst.parent.mkdir(parents=True, exist_ok=True)
        dst.write_bytes(src.read_bytes() if src.exists() else b"")
        print(f"снимок: {r}" + ("" if is_dirty(r) else " (чистый)"))
    return 0


def cmd_stage(root: Path, paths: list[str]) -> int:
    d = snap_dir()
    failed = 0
    for p in paths:
        r = rel(root, p)
        cur_path = root / r
        snap = d / r
        head = in_head(r)
        if not cur_path.exists():
            if head is None:
                print(f"пропуск: {r} — нет ни в HEAD, ни на диске")
                continue
            git("rm", "--cached", "-q", "--", r)
            print(f"в индексе: удаление {r}")
            continue
        current = to_index_form(r, cur_path.read_bytes())
        if head is None:
            stage_bytes(r, current)
            print(f"в индексе целиком (новый файл): {r}")
            continue
        if not snap.exists():
            # без снимка не отличить своё от чужого
            print(f"ОТКАЗ: {r} — нет снимка. Нужен `snap` до правки, или `git add`, если всё в файле твоё.")
            failed += 1
            continue
        base = to_index_form(r, snap.read_bytes())
        # merge-file <текущий> <снимок> <HEAD>: снимок→текущий = твоя правка, снимок→HEAD = откат чужих правок
        work = d / (r + ".tmp")
        work.parent.mkdir(parents=True, exist_ok=True)
        files = {"cur": current, "base": base, "head": head}
        paths_ = {}
        for k, v in files.items():
            f = work.with_name(work.name + "." + k)
            f.write_bytes(v)
            paths_[k] = f
        res = git("merge-file", "-p", str(paths_["cur"]), str(paths_["base"]), str(paths_["head"]), check=False)
        for f in paths_.values():
            f.unlink(missing_ok=True)
        if res.returncode != 0:
            print(f"ОТКАЗ: {r} — твоя правка пересекается с чужой (конфликтов: {res.returncode}); "
                  f"раздели правку или договорись с той сессией")
            failed += 1
            continue
        stage_bytes(r, res.stdout)
        print(f"в индексе HEAD + твоё: {r}")
    return 1 if failed else 0


def cmd_drop(root: Path, paths: list[str]) -> int:
    d = snap_dir()
    if not paths:
        # без путей — ничего: общий снимок держат и другие сессии/работники, стирать всё — только явно --all
        print("укажи файлы (или --all — удалить ВСЕ снимки, в том числе чужих работников)")
        return 2
    if paths == ["--all"]:
        if d.exists():
            for f in sorted(d.rglob("*"), reverse=True):
                f.unlink() if f.is_file() else f.rmdir()
        print("снимки удалены")
        return 0
    for p in paths:
        (d / rel(root, p)).unlink(missing_ok=True)
    return 0


def main(argv: list[str]) -> int:
    sys.stdout.reconfigure(encoding="utf-8")  # консоль Windows: русский текст без кракозябр
    if len(argv) < 2 or argv[1] not in ("snap", "stage", "drop"):
        print(__doc__)
        return 2
    root = repo_root()
    return {"snap": cmd_snap, "stage": cmd_stage, "drop": cmd_drop}[argv[1]](root, argv[2:])


if __name__ == "__main__":
    sys.exit(main(sys.argv))
