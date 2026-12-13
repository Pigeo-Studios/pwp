"""Векторизация листа значков сайта (ChatGPT, белое на чёрном) в SVG-спрайт.

Запуск: py -3 tools/build_site_icons.py [--sheet docs/ui-mocks/icons/regen/out/04.png]
Нужны: pillow, numpy, potracer (pip install --user potracer).
Делает: вырезает значки (проекции по строкам/столбцам), кладёт PNG в tools/icon_src/site/NN_<id>.png,
пишет docs/ui-mocks/icons/regen/site_sprite.svg и (с --apply) подменяет символы в core-service/.../site/index.html.
Имена — по порядку из docs/ui-mocks/icons/regen/04_names_site_1.txt.
"""
import argparse
import re
import sys
from pathlib import Path

import numpy as np
import potrace
from PIL import Image, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
NAMES = ROOT / "docs/ui-mocks/icons/regen/04_names_site_1.txt"
SRC_DIR = ROOT / "tools/icon_src/site"
SPRITE = ROOT / "docs/ui-mocks/icons/regen/site_sprite.svg"
PAGE = ROOT / "core-service/src/main/resources/site/index.html"
VIEW = 24.0
FIELD = 1.5  # поле со всех сторон
UP = 4       # во сколько раз увеличить вырезку перед трассировкой


def runs(mask, min_gap=6):
    """Интервалы True в 1D-маске; щели короче min_gap склеивает."""
    idx = np.flatnonzero(mask)
    if idx.size == 0:
        return []
    out, start, prev = [], idx[0], idx[0]
    for i in idx[1:]:
        if i - prev > min_gap:
            out.append((start, prev + 1))
            start = i
        prev = i
    out.append((start, prev + 1))
    return out


def cut(sheet):
    a = np.asarray(Image.open(sheet).convert("L")) > 128
    boxes = []
    for y0, y1 in runs(a.any(axis=1), 20):
        for x0, x1 in runs(a[y0:y1].any(axis=0), 20):
            sub = a[y0:y1, x0:x1]
            ys = np.flatnonzero(sub.any(axis=1))
            xs = np.flatnonzero(sub.any(axis=0))
            boxes.append((x0 + xs[0], y0 + ys[0], x0 + xs[-1] + 1, y0 + ys[-1] + 1))
    return a, boxes


def trace(img):
    """img: bool-массив (True = заливка) -> d-путь в координатах массива."""
    bm = potrace.Bitmap(~img)  # potracer трассирует тёмное
    plist = bm.trace(turdsize=8, turnpolicy=potrace.POTRACE_TURNPOLICY_MINORITY,
                     alphamax=1.0, opticurve=True, opttolerance=1.0)
    parts = []
    for curve in plist:
        s = curve.start_point
        d = [f"M{s.x:.2f} {s.y:.2f}"]
        for seg in curve.segments:
            if seg.is_corner:
                d.append(f"L{seg.c.x:.2f} {seg.c.y:.2f}L{seg.end_point.x:.2f} {seg.end_point.y:.2f}")
            else:
                d.append(f"C{seg.c1.x:.2f} {seg.c1.y:.2f} {seg.c2.x:.2f} {seg.c2.y:.2f} {seg.end_point.x:.2f} {seg.end_point.y:.2f}")
        d.append("Z")
        parts.append("".join(d))
    return "".join(parts)


def num(v):
    s = f"{v:.2f}".rstrip("0").rstrip(".")
    return s or "0"


def transform_path(d, k, ox, oy):
    """Переводит координаты пути (пары x y) в 24x24: x*k+ox, y*k+oy."""
    toks = re.findall(r"[MLCZ]|-?\d+\.?\d*", d)
    out, nums, cmd = [], [], ""
    for t in toks:
        if t in "MLCZ":
            if nums:
                raise ValueError("нечётные координаты")
            cmd = t
            out.append(t)
        else:
            nums.append(float(t))
            if len(nums) == 2:
                out.append(f"{num(nums[0] * k + ox)} {num(nums[1] * k + oy)}")
                nums = []
        # пробел между парами
    res = ""
    prev_num = False
    for t in out:
        if t in "MLCZ":
            res += t
            prev_num = False
        else:
            res += (" " if prev_num else "") + t
            prev_num = True
    return res


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--sheet", default=str(ROOT / "docs/ui-mocks/icons/regen/out/04.png"))
    ap.add_argument("--apply", action="store_true", help="подменить символы в index.html")
    args = ap.parse_args()

    names = []
    for line in NAMES.read_text(encoding="utf-8").splitlines():
        p = line.split(";")
        if len(p) >= 2:
            names.append(re.search(r"#(i-[\w-]+)", p[1]).group(1))
    a, boxes = cut(args.sheet)
    if len(boxes) != len(names):
        sys.exit(f"вырезано {len(boxes)} значков, ожидалось {len(names)}")

    SRC_DIR.mkdir(parents=True, exist_ok=True)
    symbols = []
    for n, (name, (x0, y0, x1, y1)) in enumerate(zip(names, boxes), 1):
        crop = a[y0:y1, x0:x1]
        Image.fromarray((crop * 255).astype("uint8")).save(SRC_DIR / f"{n:02d}_{name}.png")
        big = Image.fromarray((crop * 255).astype("uint8")).resize(
            (crop.shape[1] * UP, crop.shape[0] * UP), Image.LANCZOS).filter(ImageFilter.GaussianBlur(UP * 0.9))
        mask = np.asarray(big) > 128
        d = trace(mask)
        k = (VIEW - 2 * FIELD) / max(mask.shape)
        ox = (VIEW - mask.shape[1] * k) / 2
        oy = (VIEW - mask.shape[0] * k) / 2
        symbols.append((name, transform_path(d, k, ox, oy)))

    lines = [f'  <symbol id="{n}" viewBox="0 0 24 24"><path fill="currentColor" fill-rule="evenodd" d="{d}"/></symbol>'
             for n, d in symbols]
    SPRITE.write_text('<svg xmlns="http://www.w3.org/2000/svg" width="0" height="0" style="position:absolute">\n'
                      + "\n".join(lines) + "\n</svg>\n", encoding="utf-8")
    print(f"спрайт: {SPRITE} ({len(symbols)} символов)")

    if args.apply:
        html = PAGE.read_text(encoding="utf-8")
        for n, _ in symbols:
            line = next(l for l in lines if f'id="{n}"' in l)
            html, c = re.subn(rf'  <symbol id="{n}" viewBox="0 0 24 24">.*?</symbol>', lambda m: line, html, flags=re.S)
            if c != 1:
                sys.exit(f"символ {n} в index.html не найден")
        PAGE.write_text(html, encoding="utf-8")
        print("index.html обновлён")


if __name__ == "__main__":
    main()
