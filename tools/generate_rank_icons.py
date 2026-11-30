#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Процедурный генератор значков рангов ролей PWP (фича 9 AAS; чистый Python: zlib + struct, без PIL и внешних ассетов).

Ранг 1–20 (RoleRank) — знак у ника в Tab и списке отряда, прогресс — в «Арсенале». Свой рисунок по мотивам
армейских знаков различия: чем выше ранг, тем «дороже» металл и сложнее знак.

  1–4    — 1–4 лычки, бронза
  5–7    — 1–3 лычки и планка, серебро
  8–10   — 1–3 лычки и две планки, серебро
  11–12  — 1–2 звезды, серебро
  13–14  — 1–2 звезды, золото
  15–16  — 1–2 звезды над планкой, золото
  17–19  — 1–3 звезды в венке, золото
  20     — большая звезда в венке, золото с акцентной каймой

Значок — тёмная скруглённая плашка 48x48 (клиент рисует со сглаживанием), результат детерминирован.
Выход: pwp-core/src/main/resources/assets/pwp_cosmetics/textures/rank/rank_<N>.png (N = 1…20).

Запуск: py -3 tools/generate_rank_icons.py
"""
import math
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from generate_mode_icons import ACCENT, TILE, circle, polygon, rrect, segment, write_png  # noqa: E402

BASE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(BASE, "pwp-core", "src", "main", "resources", "assets", "pwp_cosmetics", "textures", "rank")
SIZE = 48
SS = 4

BRONZE = (0xC0, 0x7A, 0x45, 0xFF)
SILVER = (0xC8, 0xCE, 0xD4, 0xFF)
GOLD = (0xE8, 0xB8, 0x3A, 0xFF)
PLATE = rrect(0.04, 0.04, 0.96, 0.96, 0.16)


def chevron(y, w=0.62, h=0.16, t=0.085):
    """Лычка «^» с вершиной вверху на высоте y."""
    cx = 0.5
    return lambda x, yy: segment(cx - w / 2, y + h, cx, y, t)(x, yy) or segment(cx, y, cx + w / 2, y + h, t)(x, yy)


def chevrons(n, top, step=0.14):
    return [chevron(top + i * step) for i in range(n)]


def bar(y, h=0.07):
    return rrect(0.22, y, 0.78, y + h, 0.02)


def star(cx, cy, r):
    pts = []
    for i in range(10):
        a = -math.pi / 2 + i * math.pi / 5
        rr = r if i % 2 == 0 else r * 0.42
        pts.append((cx + rr * math.cos(a), cy + rr * math.sin(a)))
    return polygon(pts)


def stars(n, cy, r):
    gap = r * 2.2
    x0 = 0.5 - gap * (n - 1) / 2
    return [star(x0 + i * gap, cy, r) for i in range(n)]


def laurel():
    """Венок: листья по двум дугам снизу."""
    leaves = []
    for side in (-1, 1):
        for i in range(5):
            a = math.radians(200 + i * 22) if side < 0 else math.radians(340 - i * 22)
            cx = 0.5 + math.cos(a) * 0.34
            cy = 0.52 - math.sin(a) * 0.34
            leaves.append(circle(cx, cy, 0.055))
    return leaves


def icon(level):
    if level <= 4:
        return BRONZE, chevrons(level, 0.50 - 0.07 * (level - 1)), None
    if level <= 7:
        n = level - 4
        return SILVER, chevrons(n, 0.30 + 0.07 * (3 - n)) + [bar(0.74)], None
    if level <= 10:
        n = level - 7
        return SILVER, chevrons(n, 0.22 + 0.07 * (3 - n)) + [bar(0.66), bar(0.78)], None
    big = {1: 0.27, 2: 0.18}
    if level <= 12:
        return SILVER, stars(level - 10, 0.52, big[level - 10]), None
    if level <= 14:
        return GOLD, stars(level - 12, 0.52, big[level - 12]), None
    if level <= 16:
        return GOLD, stars(level - 14, 0.44, {1: 0.22, 2: 0.16}[level - 14]) + [bar(0.74)], None
    if level <= 19:
        return GOLD, stars(level - 16, 0.42, {1: 0.19, 2: 0.14, 3: 0.11}[level - 16]) + laurel(), None
    return GOLD, [star(0.5, 0.42, 0.24)] + laurel(), ACCENT


def render(color, shapes, rim):
    n = SS * SS
    rows = []
    rim_shape = rrect(0.04, 0.04, 0.96, 0.96, 0.16)
    inner = rrect(0.09, 0.09, 0.91, 0.91, 0.12)
    for py in range(SIZE):
        row = []
        for px in range(SIZE):
            r = g = b = a = 0
            for sy in range(SS):
                y = (py + (sy + 0.5) / SS) / SIZE
                for sx in range(SS):
                    x = (px + (sx + 0.5) / SS) / SIZE
                    if not PLATE(x, y):
                        continue
                    col = TILE
                    if rim is not None and rim_shape(x, y) and not inner(x, y):
                        col = rim
                    for s in shapes:
                        if s(x, y):
                            col = color
                            break
                    r += col[0]
                    g += col[1]
                    b += col[2]
                    a += col[3]
            if a == 0:
                row.append((0, 0, 0, 0))
            else:
                cover = a // 255
                row.append((r // cover, g // cover, b // cover, a // n))
        rows.append(row)
    return rows


def main():
    os.makedirs(OUT, exist_ok=True)
    for level in range(1, 21):
        color, shapes, rim = icon(level)
        path = os.path.join(OUT, "rank_%d.png" % level)
        write_png(path, SIZE, SIZE, render(color, shapes, rim))
    print("OK", os.path.relpath(OUT, BASE), "rank_1..20")


if __name__ == "__main__":
    main()
