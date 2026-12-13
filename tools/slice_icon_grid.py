#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Режет лист значков от генератора картинок (белое на чёрном, не ровная сетка) на файлы по одному значку.

  py -3 tools/slice_icon_grid.py <лист.png> <папка-выхода> <имена через запятую> [--rows 8,8,8,8,8,8,8,6] [--gap 15]

Ряды и колонки находятся по проекциям яркости (разрыв >= gap px — новый ряд/колонка), число и порядок значков
сверяются с --rows и списком имён. Каждый значок — файл NN_<имя>.png: белый силуэт, альфа = яркость листа
(с лёгкой подчисткой JPEG-шума), обрезка по рамке + поле 6 %, квадрат, масштаб листа сохранён (не растягивается).
Дальше их собирает generate_warfare_ui_textures.py (tools/icon_atlas_lib.py).
"""
import argparse
import os
import sys

import numpy as np
from PIL import Image


def runs(v, gap):
    idx = np.where(v)[0]
    out, s, p = [], idx[0], idx[0]
    for i in idx[1:]:
        if i - p > gap:
            out.append((s, p + 1))
            s = i
        p = i
    out.append((s, p + 1))
    return out


def cut(sheet_path, thr=100, gap=15):
    lum = np.asarray(Image.open(sheet_path).convert("L"), dtype=np.float32)
    boxes = []
    for r0, r1 in runs((lum > thr).any(1), gap):
        for c0, c1 in runs((lum[r0:r1] > thr).any(0), gap):
            boxes.append((c0, r0, c1, r1))
    return lum, boxes


def to_white_alpha(lum, box, pad=0.06):
    x0, y0, x1, y1 = box
    side = int(round(max(x1 - x0, y1 - y0) * (1 + 2 * pad)))
    cx, cy = (x0 + x1) // 2, (y0 + y1) // 2
    rgba = np.zeros((side, side, 4), dtype=np.uint8)
    rgba[..., :3] = 255
    a = np.zeros((side, side), dtype=np.float32)
    sx0, sy0 = cx - side // 2, cy - side // 2
    # только свой квадрат ячейки: чужие значки рядом не попадают (между значками >= gap, поле < gap)
    ys, xs = max(sy0, y0 - 1), max(sx0, x0 - 1)
    ye, xe = min(sy0 + side, y1 + 1), min(sx0 + side, x1 + 1)
    a[ys - sy0:ye - sy0, xs - sx0:xe - sx0] = lum[ys:ye, xs:xe]
    a = np.clip((a - 24) / (231 - 24), 0, 1)
    rgba[..., 3] = np.round(a * 255).astype(np.uint8)
    return rgba


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("sheet")
    ap.add_argument("out")
    ap.add_argument("names")
    ap.add_argument("--rows", default="")
    ap.add_argument("--gap", type=int, default=15)
    ap.add_argument("--first", type=int, default=1, help="номер первого значка в имени файла")
    args = ap.parse_args()
    names = args.names.split(",")
    lum, boxes = cut(args.sheet, gap=args.gap)
    if len(boxes) != len(names):
        sys.exit(f"на листе {len(boxes)} значков, в списке имён {len(names)}")
    os.makedirs(args.out, exist_ok=True)
    for i, (box, name) in enumerate(zip(boxes, names)):
        Image.fromarray(to_white_alpha(lum, box)).save(os.path.join(args.out, f"{i + args.first:02d}_{name}.png"))
    print(f"OK {len(names)} значков -> {args.out}")


if __name__ == "__main__":
    main()
