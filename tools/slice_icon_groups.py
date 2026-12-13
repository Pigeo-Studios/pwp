#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Нарезка листов ChatGPT (docs/ui-mocks/icons/regen/out/NN.png) в исходники значков tools/icon_src/<группа>/NN_<имя>.png.

Листы не на ровной сетке: ячейки ищутся по проекциям (сначала ряды, потом колонки в ряду), порядок — ряд за рядом,
как в таблицах NN_names_*.txt. Количество в каждом ряду сверяется с ожидаемым.
  clan      out/03.png  белое на чёрном → в исходнике RGB (белое/чёрное), игра берёт яркость как альфу
  modes     out/07.png  ячейки 1-7;  divisions — ячейки 8-14; серый фон листа вырезан в прозрачность
  patches   out/08.png (1-36) + out/09.png (37-48; 49 transport_2 на листе нет — остаётся старая, см. generate_patch_icons)
  ranks     out/09.png ячейки 13-32 (ранги 1-20)
Запуск: py -3 tools/slice_icon_groups.py [--preview]
Нужны Pillow и numpy. Эти исходники — вход для generate_clan_emblems / generate_mode_icons / generate_division_icons /
generate_patch_icons / generate_rank_icons; игровых файлов скрипт не трогает.
"""
import os
import sys
from collections import deque

import numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
BASE = os.path.dirname(HERE)
SHEETS = os.path.join(BASE, "docs", "ui-mocks", "icons", "regen", "out")
SRC = os.path.join(HERE, "icon_src")

CLAN_SHAPES = ["shield", "round", "diamond", "pennant", "chevron", "hex", "square", "cross"]
CLAN_SYMBOLS = ["star", "skull", "wings", "crosshair", "arrow", "lightning", "crown", "anchor",
                "wolf", "raven", "bear", "eagle", "snake", "tank", "helicopter", "rifle",
                "knife", "grenade", "helmet", "flame", "mountain", "oak", "sword", "axe",
                "compass", "tower", "moon", "sun"]
MODES = ["aas", "raas", "invasion", "skirmish", "training", "micro", "warmup"]
DIVISIONS = ["air", "armored", "combined", "infantry", "logistics", "mechanized"]   # motorized на листе нет: остаётся старый
PATCHES = ("aa_1 allroles at_1 at_2 at_3 beta build_1 build_2 build_3 capture_1 capture_2 capture_3 "
           "crew_1 crew_2 crew_3 days_1 days_2 days_3 defend_1 defend_2 defend_3 dove flag fob_1 fob_2 fob_3 "
           "hours_1 hours_2 lead_1 lead_2 lead_3 logi_1 logi_2 logi_3 marks_1 medic_1 "
           "medic_2 medic_3 ny_gift ny_snowflake ny_star ny_tree rally_1 shield star streak_1 streak_2 "
           "transport_1").split()          # transport_2 на листах отсутствует
RANKS = ["rank_%d" % i for i in range(1, 21)]

BG = np.array([75, 78, 85])


def runs(flags, min_gap):
    """Участки True; участки ближе min_gap склеиваются."""
    out = []
    start = None
    last = None
    for i, f in enumerate(flags):
        if f:
            if start is None:
                start = i
            elif i - last > min_gap:
                out.append((start, last + 1))
                start = i
            last = i
    if start is not None:
        out.append((start, last + 1))
    return out


def find_cells(fg, row_gap, col_gap, min_px=3):
    rows = runs(fg.sum(axis=1) >= min_px, row_gap)
    cells = []
    for (y0, y1) in rows:
        sub = fg[y0:y1]
        cols = runs(sub.sum(axis=0) >= min_px, col_gap)
        line = []
        for (x0, x1) in cols:
            ys = np.where(fg[y0:y1, x0:x1].any(axis=1))[0]
            line.append((x0, y0 + ys[0], x1, y0 + ys[-1] + 1))
        cells.append(line)
    return cells


def outside_mask(cand):
    """Клетки cand (фон-кандидаты), связные с границей картинки (4-связность)."""
    h, w = cand.shape
    seen = np.zeros_like(cand)
    dq = deque()
    for x in range(w):
        for y in (0, h - 1):
            if cand[y, x] and not seen[y, x]:
                seen[y, x] = True
                dq.append((y, x))
    for y in range(h):
        for x in (0, w - 1):
            if cand[y, x] and not seen[y, x]:
                seen[y, x] = True
                dq.append((y, x))
    while dq:
        y, x = dq.popleft()
        for ny, nx in ((y + 1, x), (y - 1, x), (y, x + 1), (y, x - 1)):
            if 0 <= ny < h and 0 <= nx < w and cand[ny, nx] and not seen[ny, nx]:
                seen[ny, nx] = True
                dq.append((ny, nx))
    return seen


def cut_gray(rgb, box, pad=4):
    """Ячейка с серого листа: фон снаружи — прозрачный, края — по расстоянию до цвета фона."""
    x0, y0, x1, y1 = box
    x0, y0 = max(0, x0 - pad), max(0, y0 - pad)
    x1, y1 = min(rgb.shape[1], x1 + pad), min(rgb.shape[0], y1 + pad)
    c = rgb[y0:y1, x0:x1].astype(float)
    d = np.sqrt(((c - BG) ** 2).sum(axis=2))
    out = outside_mask(d < 26)
    alpha = np.where(out, 0.0, 1.0)
    # полутона на кромке: пиксели рядом с фоном, чей цвет близок к фону, получают частичную альфу
    near = np.zeros_like(out)
    near[1:, :] |= out[:-1, :]
    near[:-1, :] |= out[1:, :]
    near[:, 1:] |= out[:, :-1]
    near[:, :-1] |= out[:, 1:]
    ramp = np.clip((d - 26) / 40.0, 0, 1)
    alpha = np.where(near & ~out, np.minimum(alpha, ramp), alpha)
    res = np.dstack([c, alpha * 255]).astype(np.uint8)
    return Image.fromarray(res, "RGBA")


def save(group, n, name, img):
    d = os.path.join(SRC, group)
    os.makedirs(d, exist_ok=True)
    p = os.path.join(d, "%02d_%s.png" % (n, name))
    img.save(p)
    return p


def expect(cells, counts, what):
    got = [len(r) for r in cells]
    if got != counts:
        sys.exit("%s: ряды %s, ожидалось %s" % (what, got, counts))


def main():
    # --- гербы
    im = np.array(Image.open(os.path.join(SHEETS, "03.png")).convert("RGB"))
    lum = im.mean(axis=2)
    cells = find_cells(lum > 100, 20, 14)
    expect(cells, [8, 8, 8, 8, 8, 4], "03")
    flat = [b for r in cells for b in r]
    names = []
    for s in CLAN_SHAPES:
        names += [s + "_fill", s + "_line"]
    names += CLAN_SYMBOLS
    assert len(flat) == len(names) == 44
    for i, (b, nm) in enumerate(zip(flat, names)):
        x0, y0, x1, y1 = b
        # общая рамка пары «заливка/обводка» считается в генераторе по заливке; тут режем с запасом 6
        crop = Image.fromarray(im[max(0, y0 - 6):y1 + 6, max(0, x0 - 6):x1 + 6])
        save("clan", i + 1, nm, crop)

    # --- режимы и дивизии
    im = np.array(Image.open(os.path.join(SHEETS, "07.png")).convert("RGB"))
    cells = find_cells(np.sqrt(((im.astype(float) - BG) ** 2).sum(axis=2)) > 30, 40, 40, 5)
    expect(cells, [4, 3, 4, 2], "07")  # motorized на листе нет
    flat = [b for r in cells for b in r]
    for i, nm in enumerate(MODES):
        save("modes", i + 1, nm, cut_gray(im, flat[i]))
    for i, nm in enumerate(DIVISIONS):
        save("divisions", i + 1, nm, cut_gray(im, flat[7 + i]))

    # --- нашивки и ранги
    pat = []
    rk = []
    for sheet, rows in (("08", [6] * 6), ("09", [6, 6, 6, 6, 6, 2])):
        im = np.array(Image.open(os.path.join(SHEETS, sheet + ".png")).convert("RGB"))
        cells = find_cells(np.sqrt(((im.astype(float) - BG) ** 2).sum(axis=2)) > 30, 40, 30, 5)
        expect(cells, rows, sheet)
        flat = [cut_gray(im, b) for r in cells for b in r]
        if sheet == "08":
            pat += flat
        else:
            pat += flat[:12]
            rk += flat[12:]
    assert len(pat) == len(PATCHES) and len(rk) == 20, (len(pat), len(rk))
    for i, nm in enumerate(PATCHES):
        save("patches", i + 1, nm, pat[i])
    for i, nm in enumerate(RANKS):
        save("ranks", i + 1, nm, rk[i])
    print("OK: clan 44, modes 7, divisions 6, patches %d, ranks %d" % (len(pat), len(rk)))


if __name__ == "__main__":
    main()
