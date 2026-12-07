"""Лист-обзор кадров: py -3 sheet.py <папка> [out.png] [--max 12] [--cols 3]

Берёт PNG папки по имени, при числе больше --max — равномерно через весь дубль (burst даёт сотню кадров).
"""

import argparse
from pathlib import Path

from PIL import Image


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("dir")
    ap.add_argument("out", nargs="?")
    ap.add_argument("--max", type=int, default=12)
    ap.add_argument("--cols", type=int, default=3)
    ap.add_argument("--width", type=int, default=480)
    a = ap.parse_args()
    src = Path(a.dir)
    out = Path(a.out) if a.out else src / "contact_sheet.png"
    files = sorted(p for p in src.glob("*.png") if p.resolve() != out.resolve())
    if not files:
        raise SystemExit(f"нет PNG в {src}")
    if len(files) > a.max:
        step = (len(files) - 1) / (a.max - 1)
        files = [files[round(i * step)] for i in range(a.max)]
    first = Image.open(files[0])
    w = a.width
    h = int(w * first.height / first.width)
    rows = (len(files) + a.cols - 1) // a.cols
    sheet = Image.new("RGB", (w * a.cols, h * rows))
    for i, f in enumerate(files):
        sheet.paste(Image.open(f).convert("RGB").resize((w, h)), ((i % a.cols) * w, (i // a.cols) * h))
    sheet.save(out)
    print(out)


if __name__ == "__main__":
    main()
