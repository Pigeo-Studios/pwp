"""Запись окна клиента PWP во время съёмки: видео (gfxcapture) + звук игры (ProcLoopback) -> take.mp4.

Зовёт shoot.ps1 -Record. Окно ищется по PID клиента (не по exe: javaw два). Запись стартует, когда в логе клиента
появилась строка сценария ("[DIRECTOR-TEST] сценарий", мир уже загружен), и кончается, когда клиент закрылся,
вышло --max-seconds или появился файл-стоп. Потом mkv + звук сводятся в mp4 (um video mux).

  py -3 record.py --pid 1234 --out <папка>\\take --log <latest.log> --max-seconds 600
"""
import argparse
import ctypes
import glob
import os
import sys
import time
from ctypes import wintypes


def find_um():
    base = os.path.expanduser(r"~\.claude\plugins\cache\universal-modder\universal-modder")
    hits = sorted(glob.glob(os.path.join(base, "*", "um", "win.py")))
    if not hits:
        sys.exit("нет universal-modder (um) в " + base)
    return os.path.dirname(os.path.dirname(hits[-1]))


sys.path.insert(0, find_um())
from um.win import Recorder  # noqa: E402
from um import video  # noqa: E402
import um.win as umwin  # noqa: E402

user32 = ctypes.windll.user32
# без DPI-осознанности Windows 150 % отдаёт размеры окна уменьшенными (1280x720 вместо 1920x1080)
try:
    ctypes.windll.shcore.SetProcessDpiAwareness(2)
except (OSError, AttributeError):
    user32.SetProcessDPIAware()


def window_of(pid):
    """Самое большое видимое окно процесса -> (hwnd, w, h) или None."""
    found = []
    proc = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)

    def cb(h, _):
        p = wintypes.DWORD()
        user32.GetWindowThreadProcessId(h, ctypes.byref(p))
        if p.value == pid and user32.IsWindowVisible(h):
            r = wintypes.RECT()
            user32.GetClientRect(h, ctypes.byref(r))
            if r.right > 200:
                found.append((r.right * r.bottom, h, r.right, r.bottom))
        return True

    user32.EnumWindows(proc(cb), 0)
    return max(found)[1:] if found else None


def alive(pid):
    h = ctypes.windll.kernel32.OpenProcess(0x1000, False, pid)
    if not h:
        return False
    code = wintypes.DWORD()
    ctypes.windll.kernel32.GetExitCodeProcess(h, ctypes.byref(code))
    ctypes.windll.kernel32.CloseHandle(h)
    return code.value == 259


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--pid", type=int, required=True)
    ap.add_argument("--out", required=True, help="база пути без расширения")
    ap.add_argument("--log", help="latest.log клиента: старт записи по строке сценария")
    ap.add_argument("--marker", default="[DIRECTOR-TEST] сценарий")
    ap.add_argument("--fps", type=int, default=60)
    ap.add_argument("--max-seconds", type=float, default=600)
    ap.add_argument("--stop-file")
    ap.add_argument("--wait-minutes", type=float, default=6)
    ap.add_argument("--cursor", action="store_true", help="писать курсор (кадры с интерфейсом: выбор в меню, щелчок по карте)")
    a = ap.parse_args()
    if a.cursor:
        src = umwin._source
        umwin._source = lambda *x, **k: src(*x, **{**k, "cursor": True})
    os.makedirs(os.path.dirname(os.path.abspath(a.out)), exist_ok=True)
    t0 = time.time()

    # ждём окно и (если есть лог) загрузку мира
    win = None
    while time.time() - t0 < a.wait_minutes * 60 and alive(a.pid):
        win = window_of(a.pid)
        ready = True
        if a.log:
            try:
                ready = os.path.getmtime(a.log) >= t0 - 5 and a.marker in open(a.log, encoding="utf-8", errors="replace").read()
            except OSError:
                ready = False
        if win and ready:
            break
        time.sleep(1)
    else:
        sys.exit("окно клиента не появилось или клиент закрылся до сценария")
    hwnd, w, h = win
    print(f"окно {hwnd} {w}x{h}, пишу {a.fps} к/с", flush=True)
    rec = Recorder(hwnd=hwnd, out=os.path.abspath(a.out), fps=a.fps, pid=a.pid).start()
    t1 = time.time()
    try:
        while alive(a.pid) and time.time() - t1 < a.max_seconds:
            if a.stop_file and os.path.exists(a.stop_file):
                break
            time.sleep(0.5)
    finally:
        # остановка: q в ffmpeg; окно уже могло закрыться — mkv всё равно жив
        meta = rec.stop()
    mkv, raw, js = a.out + ".mkv", a.out + ".audio.raw", a.out + ".json"
    mp4 = a.out + ".mp4"
    if os.path.exists(raw):
        video.mux(mkv, raw, js, mp4)
    else:
        print("звука нет: mkv как есть", flush=True)
    print("готово", mp4 if os.path.exists(mp4) else mkv, flush=True)


if __name__ == "__main__":
    main()
