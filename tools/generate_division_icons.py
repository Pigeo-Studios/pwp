#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Процедурный генератор значков дивизий PWP (чистый Python: zlib + struct, без PIL и внешних ассетов).

Значок — щит с акцентной каймой и силуэт рода войск сбоку (свой рисунок): танк, БМП, броневик, вертолёт,
грузовик снабжения, каска. 128x128 — клиент рисует его со сглаживанием (линейный фильтр), без «лесенки».
Палитра — PWPTheme (фон плашки, акцент, светлый текст), как у значков режимов. Результат детерминирован.

Выход: pwp-game/src/main/resources/assets/pwpwarfare/textures/gui/divisions/<ключ>.png (128x128)
Ключи — DivisionIcon.KEYS (pwp-logic); новый ключ — функция в ICONS и запуск (тест DivisionIconTest проверяет PNG).

  armored     — танк (бронетанковая)
  mechanized  — БМП (механизированная)
  motorized   — колёсный броневик (мотопехота)
  combined    — танк под звездой (общевойсковая)
  air         — вертолёт (аэромобильная)
  logistics   — грузовик снабжения (тыловая)
  infantry    — каска (пехотная)

Запуск: py -3 tools/generate_division_icons.py
"""
import math
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from generate_mode_icons import (  # noqa: E402  (общие фигуры и PNG)
    ACCENT,
    LIGHT,
    TILE,
    circle,
    ellipse,
    polygon,
    rrect,
    segment,
    write_png,
)

BASE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(BASE, "pwp-game", "src", "main", "resources", "assets", "pwpwarfare", "textures", "gui", "divisions")
SIZE = 128
SS = 3



def shield(inset):
    """Щит: прямые борта, скруглённый низ к острию; inset — отступ внутрь (кайма)."""
    pts = []
    top, left, right, shoulder, tip = 0.06 + inset, 0.08 + inset, 0.92 - inset, 0.52, 0.95 - inset * 1.4
    pts.append((left, top))
    pts.append((right, top))
    pts.append((right, shoulder))
    steps = 14
    for i in range(1, steps):
        t = i / steps
        # дуга от плеча к острию
        x = right - (right - 0.5) * (1 - math.cos(t * math.pi / 2))
        y = shoulder + (tip - shoulder) * math.sin(t * math.pi / 2)
        pts.append((x, y))
    pts.append((0.5, tip))
    for i in range(steps - 1, 0, -1):
        t = i / steps
        x = left + (0.5 - left) * (1 - math.cos(t * math.pi / 2))
        y = shoulder + (tip - shoulder) * math.sin(t * math.pi / 2)
        pts.append((x, y))
    pts.append((left, shoulder))
    return polygon(pts)


OUTER = shield(0.0)
INNER = shield(0.05)

# ---------------------------------------------------------------- силуэты (вид сбоку, нос вправо)
# Координаты в долях стороны; щит занимает 0.08..0.92 по x, 0.06..0.95 по y — силуэт в середине.


def wheels(xs, y, r, color=ACCENT):
    out = []
    for x in xs:
        out.append((LIGHT, circle(x, y, r)))
        out.append((color, circle(x, y, r * 0.45)))
    return out


def tracks(x0, x1, y0, y1, n):
    """Гусеница: скруглённая лента и катки внутри."""
    r = (y1 - y0) / 2
    out = [(LIGHT, rrect(x0, y0, x1, y1, r))]
    step = (x1 - x0 - 2 * r) / (n - 1)
    for i in range(n):
        out.append((TILE, circle(x0 + r + i * step, (y0 + y1) / 2, r * 0.62)))
        out.append((ACCENT, circle(x0 + r + i * step, (y0 + y1) / 2, r * 0.3)))
    return out


def tank(dy=0.0, s=1.0):
    def P(pts):
        return polygon([(0.5 + (x - 0.5) * s, 0.5 + (y - 0.5) * s + dy) for x, y in pts])

    def T(x0, x1, y0, y1, n):
        return tracks(0.5 + (x0 - 0.5) * s, 0.5 + (x1 - 0.5) * s, 0.5 + (y0 - 0.5) * s + dy,
                      0.5 + (y1 - 0.5) * s + dy, n)

    # гусеница — самая крупная деталь и шире корпуса (иначе силуэт читается как лодка)
    body = T(0.14, 0.86, 0.55, 0.72, 5)
    hull = P([(0.15, 0.555), (0.17, 0.49), (0.70, 0.49), (0.86, 0.555)])  # скошенный лоб спереди
    turret = P([(0.30, 0.49), (0.33, 0.41), (0.40, 0.375), (0.58, 0.375), (0.65, 0.42), (0.66, 0.49)])
    barrel = P([(0.62, 0.405), (0.93, 0.405), (0.93, 0.432), (0.62, 0.432)])
    brake = P([(0.90, 0.395), (0.94, 0.395), (0.94, 0.442), (0.90, 0.442)])
    hatch = P([(0.42, 0.35), (0.52, 0.35), (0.52, 0.375), (0.42, 0.375)])
    return body + [(LIGHT, hull), (LIGHT, turret), (LIGHT, barrel), (LIGHT, brake), (LIGHT, hatch)]


def icon_armored():
    return tank()


def icon_mechanized():
    hull = polygon([(0.16, 0.40), (0.62, 0.40), (0.84, 0.50), (0.84, 0.575), (0.16, 0.575)])
    turret = rrect(0.34, 0.33, 0.52, 0.41, 0.02)
    gun = polygon([(0.50, 0.355), (0.76, 0.355), (0.76, 0.38), (0.50, 0.38)])
    hatch = polygon([(0.20, 0.44), (0.28, 0.44), (0.28, 0.53), (0.20, 0.53)])
    return [(LIGHT, hull), (LIGHT, turret), (LIGHT, gun), (TILE, hatch)] + tracks(0.14, 0.86, 0.565, 0.725, 5)


def icon_motorized():
    body = polygon([(0.14, 0.42), (0.58, 0.42), (0.70, 0.48), (0.86, 0.52), (0.86, 0.63), (0.14, 0.63)])
    window = polygon([(0.60, 0.46), (0.68, 0.49), (0.68, 0.53), (0.60, 0.53)])
    turret = rrect(0.30, 0.35, 0.44, 0.43, 0.02)
    gun = polygon([(0.42, 0.37), (0.62, 0.37), (0.62, 0.395), (0.42, 0.395)])
    return [(LIGHT, body), (TILE, window), (LIGHT, turret), (LIGHT, gun)] + wheels((0.27, 0.50, 0.73), 0.65, 0.07)


def icon_combined():
    return tank(dy=0.06, s=0.82) + [(ACCENT, star(0.5, 0.26, 0.11))]


def icon_air():
    body = ellipse(0.55, 0.50, 0.20, 0.09)
    boom = polygon([(0.16, 0.46), (0.40, 0.46), (0.40, 0.53), (0.16, 0.49)])
    fin = polygon([(0.13, 0.38), (0.19, 0.38), (0.21, 0.49), (0.15, 0.49)])
    mast = polygon([(0.53, 0.36), (0.57, 0.36), (0.57, 0.42), (0.53, 0.42)])
    rotor = rrect(0.20, 0.33, 0.90, 0.365, 0.015)
    glass = ellipse(0.67, 0.47, 0.07, 0.045)
    skid = rrect(0.38, 0.655, 0.76, 0.675, 0.01)
    legs = [(LIGHT, segment(0.46, 0.58, 0.44, 0.66, 0.025)), (LIGHT, segment(0.64, 0.58, 0.66, 0.66, 0.025))]
    return [(LIGHT, body), (LIGHT, boom), (LIGHT, fin), (LIGHT, mast), (LIGHT, rotor), (ACCENT, glass),
            (LIGHT, skid)] + legs


def icon_logistics():
    cargo = rrect(0.14, 0.34, 0.60, 0.60, 0.015)
    band = polygon([(0.14, 0.44), (0.60, 0.44), (0.60, 0.50), (0.14, 0.50)])
    cab = polygon([(0.62, 0.42), (0.76, 0.42), (0.86, 0.52), (0.86, 0.60), (0.62, 0.60)])
    window = polygon([(0.66, 0.45), (0.75, 0.45), (0.81, 0.51), (0.66, 0.51)])
    return [(LIGHT, cargo), (ACCENT, band), (LIGHT, cab), (TILE, window)] + wheels((0.26, 0.44, 0.75), 0.63, 0.065)


def icon_infantry():
    # каска: купол, лента и поля
    dome = lambda x, y: ((x - 0.5) / 0.30) ** 2 + ((y - 0.58) / 0.28) ** 2 <= 1.0 and y <= 0.58
    band = polygon([(0.215, 0.49), (0.785, 0.49), (0.795, 0.535), (0.205, 0.535)])
    brim = rrect(0.14, 0.565, 0.86, 0.625, 0.03)
    return [(LIGHT, dome), (ACCENT, band), (LIGHT, brim)]


def star(cx, cy, r):
    pts = []
    for i in range(10):
        a = -math.pi / 2 + i * math.pi / 5
        rr = r if i % 2 == 0 else r * 0.42
        pts.append((cx + rr * math.cos(a), cy + rr * math.sin(a)))
    return polygon(pts)


ICONS = {
    "armored": icon_armored,
    "mechanized": icon_mechanized,
    "motorized": icon_motorized,
    "combined": icon_combined,
    "air": icon_air,
    "logistics": icon_logistics,
    "infantry": icon_infantry,
}


def render(layers):
    n = SS * SS
    rows = []
    for py in range(SIZE):
        row = []
        for px in range(SIZE):
            r = g = b = a = 0
            for sy in range(SS):
                y = (py + (sy + 0.5) / SS) / SIZE
                for sx in range(SS):
                    x = (px + (sx + 0.5) / SS) / SIZE
                    if not OUTER(x, y):
                        continue
                    col = ACCENT  # кайма щита
                    if INNER(x, y):
                        col = TILE
                    for c, shape in layers:
                        if shape(x, y):
                            col = c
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
    for key, make in ICONS.items():
        path = os.path.join(OUT, key + ".png")
        write_png(path, SIZE, SIZE, render(make()))
        print("OK", os.path.relpath(path, BASE))


if __name__ == "__main__":
    main()
