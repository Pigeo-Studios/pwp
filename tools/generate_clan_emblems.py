#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Атлас гербов кланов: формы щита и символы (белое на прозрачном; цвет задаёт игра через shader color).

Выход: pwp-core/src/main/resources/assets/pwp_core_client/textures/gui/ui/clan_emblems.png
  256x256 = 8 ячеек x 8 рядов по CELL=32 текселя:
  ряд 0 — заливка формы, порядок = ClanEmblem.SHAPES:
          shield round diamond pennant chevron hex square cross
  ряд 1 — обводка той же формы (кольцо по внутреннему краю заливки, край в край с рядом 0)
  ряды 2-5 — символы, порядок = ClanEmblem.SYMBOLS (28 шт., по 8 в ряд); игра рисует символ поверх формы
          примерно на 60 % её размера
  ряды 6-7 — пусто (резерв)

Порядок обязан совпадать с pwp-logic/src/progress/java/com/pwp/api/social/ClanEmblem.java:
id формы и символа — навсегда, новые — только В КОНЕЦ списков (здесь и там).

Рисунки — не код, а исходники tools/icon_src/clan/NN_<имя>.png (белое на чёрном, вырезаны из листа ChatGPT
скриптом slice_icon_groups.py): яркость пикселя исходника = альфа тексела атласа. Форма и её обводка (пара ячеек)
масштабируются одним коэффициентом, чтобы кольцо ложилось на заливку край в край; символ вписывается в ячейку сам.

Запуск: py -3 tools/generate_clan_emblems.py
"""
import os
import sys

import numpy as np
from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from icon_src_common import BASE, save_png, sources  # noqa: E402

CELL = 32
FIT = 30                      # сторона вписывания: по 1 текселю поля со всех сторон
OUT = os.path.join(BASE, "pwp-core", "src", "main", "resources", "assets", "pwp_core_client", "textures", "gui",
                   "ui", "clan_emblems.png")

SHAPES = ["shield", "round", "diamond", "pennant", "chevron", "hex", "square", "cross"]
SYMBOLS = ["star", "skull", "wings", "crosshair", "arrow", "lightning", "crown", "anchor",
           "wolf", "raven", "bear", "eagle", "snake", "tank", "helicopter", "rifle",
           "knife", "grenade", "helmet", "flame", "mountain", "oak", "sword", "axe",
           "compass", "tower", "moon", "sun"]


def alpha_of(path):
    """Яркость исходника → альфа 0..255 (тёмный шум листа ниже порога отбрасывается)."""
    lum = np.array(Image.open(path).convert("RGB")).astype(float).mean(axis=2)
    return np.clip((lum - 24.0) * 255.0 / (255.0 - 24.0), 0, 255)


def bbox(a, thr=100):
    ys, xs = np.where(a > thr)
    return xs.min(), ys.min(), xs.max() + 1, ys.max() + 1


def to_cell(a, box, k, cx, cy):
    """Альфа-карту a (рамка box в её координатах) уменьшить в k раз и положить центром рамки в (cx, cy) ячейки."""
    x0, y0, x1, y1 = box
    full = Image.fromarray(a.astype(np.uint8), "L")
    nw, nh = full.size[0] * k, full.size[1] * k
    small = full.resize((max(1, round(nw)), max(1, round(nh))), Image.LANCZOS)
    # положение центра рамки в уменьшенной картинке
    ox = round(cx - (x0 + x1) / 2 * k)
    oy = round(cy - (y0 + y1) / 2 * k)
    cell = Image.new("L", (CELL, CELL), 0)
    cell.paste(small, (ox, oy))
    return np.array(cell)


def build():
    src = sources("clan")
    names = []
    for s in SHAPES:
        names += [s + "_fill", s + "_line"]
    names += SYMBOLS
    assert list(src) == names, "исходники гербов не совпали со списками формы/символов"
    atlas = np.zeros((8 * CELL, 8 * CELL), dtype=np.uint8)

    def put(idx, cell):
        ox, oy = (idx % 8) * CELL, (idx // 8) * CELL
        atlas[oy:oy + CELL, ox:ox + CELL] = cell

    for i, s in enumerate(SHAPES):
        fill, line = alpha_of(src[s + "_fill"]), alpha_of(src[s + "_line"])
        bf, bl = bbox(fill), bbox(line)
        # общая рамка пары — по заливке (кольцо лежит внутри неё), одинаковый коэффициент и центр
        w, h = bf[2] - bf[0], bf[3] - bf[1]
        k = FIT / max(w, h)
        c = CELL / 2.0
        cell_f = to_cell(fill, bf, k, c, c)
        # центр кольца — со сдвигом относительно центра заливки (если рамки листа чуть разошлись)
        cell_l = to_cell(line, bl, k, c + ((bl[0] + bl[2]) - (bf[0] + bf[2])) / 2 * k,
                         c + ((bl[1] + bl[3]) - (bf[1] + bf[3])) / 2 * k)
        cell_l = np.minimum(cell_l, cell_f)       # кольцо не выходит за заливку
        put(i, cell_f)
        put(8 + i, cell_l)
    for i, s in enumerate(SYMBOLS):
        a = alpha_of(src[s])
        b = bbox(a)
        k = FIT / max(b[2] - b[0], b[3] - b[1])
        put(16 + i, to_cell(a, b, k, CELL / 2.0, CELL / 2.0))
    rgba = np.zeros((8 * CELL, 8 * CELL, 4), dtype=np.uint8)
    rgba[:, :, :3] = 255
    rgba[:, :, 3] = atlas
    return rgba


def check(rgba):
    for idx in range(16 + len(SYMBOLS)):
        ox, oy = (idx % 8) * CELL, (idx // 8) * CELL
        filled = int((rgba[oy:oy + CELL, ox:ox + CELL, 3] >= 128).sum())
        assert CELL * CELL // 12 < filled < CELL * CELL * 11 // 12, f"ячейка {idx}: {filled} px"


def main():
    rgba = build()
    check(rgba)
    save_png(Image.fromarray(rgba, "RGBA"), OUT)
    print("OK", os.path.relpath(OUT, BASE))


if __name__ == "__main__":
    main()
