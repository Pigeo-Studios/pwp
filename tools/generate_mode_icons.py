#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Процедурный генератор значков игровых режимов PWP (чистый Python: zlib + struct, без PIL и внешних ассетов).

Значок — плоская картинка на тёмной плашке, 2–3 цвета палитры PWPTheme (акцент, светлый текст, фон плашки).
Фигуры заданы в долях стороны (0..1) и растеризуются с суперсэмплингом, поэтому 32x32 и 64x64 — из одного описания.
Результат детерминирован: повторный запуск даёт те же байты.

Выход: pwp-core/src/main/resources/assets/pwp_core_client/textures/gui/modes/<режим>_32.png и <режим>_64.png
Имена режимов — id из com.pwp.api.match.GameModes (GameModes.icon); новый режим — новая функция в ICONS и
запуск скрипта (тест GameModesIconsTest проверяет, что у каждого режима реестра есть оба файла).

  aas       — стрелка над цепочкой точек (берут по очереди)
  raas      — кубик над цепочкой (порядок точек случайный)
  invasion  — щит против двух стрелок (оборона и штурм)
  skirmish  — скрещённые стрелки (любые точки в любом порядке)
  training  — мишень (стрельбище)
  micro     — флаг на холме («Плацдарм»)
  warmup    — секундомер («Разминка»)

Запуск: py -3 tools/generate_mode_icons.py
"""
import math
import os
import struct
import zlib

BASE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(
    BASE, "pwp-core", "src", "main", "resources", "assets", "pwp_core_client", "textures", "gui", "modes"
)

SIZES = (32, 64)
SUPERSAMPLE = {32: 8, 64: 4}  # сэмплов на сторону пикселя

# ---------------------------------------------------------------- палитра (PWPTheme.Colors)


def argb(v):
    return ((v >> 16) & 0xFF, (v >> 8) & 0xFF, v & 0xFF, (v >> 24) & 0xFF)


TILE = argb(0xFF0A0C0E)  # BACKGROUND — плашка
ACCENT = argb(0xFFC8812A)  # ACCENT — главное действие
LIGHT = argb(0xFFC8CBCE)  # TEXT_PRIMARY — точки, щит, контур

# ---------------------------------------------------------------- фигуры (координаты в долях стороны)


def circle(cx, cy, r):
    return lambda x, y: (x - cx) ** 2 + (y - cy) ** 2 <= r * r


def ring(cx, cy, r, w):
    lo, hi = (r - w / 2) ** 2, (r + w / 2) ** 2
    return lambda x, y: lo <= (x - cx) ** 2 + (y - cy) ** 2 <= hi


def ellipse(cx, cy, rx, ry):
    return lambda x, y: ((x - cx) / rx) ** 2 + ((y - cy) / ry) ** 2 <= 1.0


def segment(x1, y1, x2, y2, w):
    """Отрезок толщины w со скруглёнными концами."""
    dx, dy = x2 - x1, y2 - y1
    ll = dx * dx + dy * dy

    def inside(x, y):
        t = 0.0 if ll == 0 else max(0.0, min(1.0, ((x - x1) * dx + (y - y1) * dy) / ll))
        px, py = x1 + t * dx, y1 + t * dy
        return (x - px) ** 2 + (y - py) ** 2 <= (w / 2) ** 2

    return inside


def polygon(pts):
    """Чётно-нечётное правило."""

    def inside(x, y):
        c = False
        n = len(pts)
        for i in range(n):
            x1, y1 = pts[i]
            x2, y2 = pts[(i + 1) % n]
            if (y1 > y) != (y2 > y) and x < (x2 - x1) * (y - y1) / (y2 - y1) + x1:
                c = not c
        return c

    return inside


def rrect(x0, y0, x1, y1, r):
    def inside(x, y):
        if not (x0 <= x <= x1 and y0 <= y <= y1):
            return False
        cx = min(max(x, x0 + r), x1 - r)
        cy = min(max(y, y0 + r), y1 - r)
        return (x - cx) ** 2 + (y - cy) ** 2 <= r * r

    return inside


def arrow(x1, y1, x2, y2, w, head):
    """Стрелка от (x1,y1) к (x2,y2): древко толщины w и треугольный наконечник длины head."""
    ang = math.atan2(y2 - y1, x2 - x1)
    ux, uy = math.cos(ang), math.sin(ang)
    nx, ny = -uy, ux
    bx, by = x2 - ux * head, y2 - uy * head
    half = head * 0.62
    tri = polygon([(x2, y2), (bx + nx * half, by + ny * half), (bx - nx * half, by - ny * half)])
    shaft = segment(x1, y1, bx + ux * w * 0.3, by + uy * w * 0.3, w)
    return lambda x, y: tri(x, y) or shaft(x, y)


def union(*shapes):
    return lambda x, y: any(s(x, y) for s in shapes)


# ---------------------------------------------------------------- значки: список (цвет, фигура), позже — поверх

LINE = 0.075  # толщина линий: 2.4 px на 32, 4.8 px на 64
DOT = 0.085


def chain(y, xs):
    """Цепочка точек: тонкая связка и точки-кольца."""
    out = [(LIGHT, segment(xs[0], y, xs[-1], y, LINE * 0.6))]
    for x in xs:
        out.append((TILE, circle(x, y, DOT + 0.02)))
        out.append((LIGHT, circle(x, y, DOT)))
    return out


def icon_aas():
    return chain(0.68, (0.22, 0.5, 0.78)) + [(ACCENT, arrow(0.14, 0.36, 0.86, 0.36, LINE * 1.15, 0.2))]


def icon_raas():
    die = rrect(0.31, 0.12, 0.69, 0.5, 0.07)
    pips = union(circle(0.4, 0.21, 0.042), circle(0.5, 0.31, 0.042), circle(0.6, 0.41, 0.042))
    return chain(0.76, (0.2, 0.5, 0.8)) + [(ACCENT, die), (TILE, pips)]


def icon_invasion():
    shield = polygon([(0.66, 0.16), (0.88, 0.25), (0.86, 0.52), (0.66, 0.85), (0.46, 0.52), (0.44, 0.25)])
    inner = polygon([(0.66, 0.27), (0.79, 0.32), (0.78, 0.5), (0.66, 0.71)])
    return [
        (LIGHT, shield),
        (TILE, inner),
        (ACCENT, arrow(0.08, 0.34, 0.38, 0.34, LINE, 0.15)),
        (ACCENT, arrow(0.08, 0.64, 0.38, 0.64, LINE, 0.15)),
    ]


def icon_skirmish():
    return [
        (LIGHT, arrow(0.82, 0.84, 0.2, 0.2, LINE * 1.1, 0.2)),
        (TILE, segment(0.18, 0.82, 0.8, 0.2, LINE * 2.3)),  # зазор: одна стрелка поверх другой
        (ACCENT, arrow(0.18, 0.84, 0.8, 0.2, LINE * 1.1, 0.2)),
    ]


def icon_training():
    return [
        (LIGHT, ring(0.5, 0.5, 0.34, LINE)),
        (LIGHT, ring(0.5, 0.5, 0.19, LINE)),
        (LIGHT, segment(0.5, 0.06, 0.5, 0.2, LINE * 0.7)),
        (LIGHT, segment(0.5, 0.8, 0.5, 0.94, LINE * 0.7)),
        (LIGHT, segment(0.06, 0.5, 0.2, 0.5, LINE * 0.7)),
        (LIGHT, segment(0.8, 0.5, 0.94, 0.5, LINE * 0.7)),
        (ACCENT, circle(0.5, 0.5, 0.085)),
    ]


def icon_micro():
    hill = ellipse(0.5, 1.02, 0.5, 0.3)
    pole = segment(0.42, 0.74, 0.42, 0.13, LINE * 0.8)
    flag = polygon([(0.45, 0.13), (0.84, 0.26), (0.45, 0.4)])
    return [(LIGHT, hill), (LIGHT, pole), (ACCENT, flag)]


def icon_warmup():
    return [
        (LIGHT, ring(0.5, 0.57, 0.3, LINE)),
        (LIGHT, segment(0.5, 0.2, 0.5, 0.27, LINE)),
        (LIGHT, rrect(0.4, 0.1, 0.6, 0.18, 0.03)),
        (LIGHT, segment(0.73, 0.28, 0.78, 0.23, LINE * 0.9)),
        (ACCENT, segment(0.5, 0.57, 0.62, 0.41, LINE)),
        (ACCENT, circle(0.5, 0.57, 0.06)),
    ]


ICONS = {
    "aas": icon_aas,
    "raas": icon_raas,
    "invasion": icon_invasion,
    "skirmish": icon_skirmish,
    "training": icon_training,
    "micro": icon_micro,
    "warmup": icon_warmup,
}

TILE_SHAPE = rrect(0.0, 0.0, 1.0, 1.0, 0.16)

# ---------------------------------------------------------------- растеризация и PNG


def render(layers, size):
    ss = SUPERSAMPLE[size]
    n = ss * ss
    rows = []
    for py in range(size):
        row = []
        for px in range(size):
            r = g = b = a = 0
            for sy in range(ss):
                y = (py + (sy + 0.5) / ss) / size
                for sx in range(ss):
                    x = (px + (sx + 0.5) / ss) / size
                    if not TILE_SHAPE(x, y):
                        continue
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
                # цвет — среднее по покрытым сэмплам (без тёмной каймы по краю плашки), альфа — доля покрытия
                cover = a // 255
                row.append((r // cover, g // cover, b // cover, a // n))
        rows.append(row)
    return rows


def write_png(path, w, h, pixels):
    raw = bytearray()
    for row in pixels:
        raw.append(0)
        for r, g, b, a in row:
            raw += bytes((r, g, b, a))

    def chunk(tag, data):
        c = struct.pack(">I", len(data)) + tag + data
        return c + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    png = b"\x89PNG\r\n\x1a\n"
    png += chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
    png += chunk(b"IDAT", zlib.compress(bytes(raw), 9))
    png += chunk(b"IEND", b"")
    with open(path, "wb") as f:
        f.write(png)


def main():
    os.makedirs(OUT, exist_ok=True)
    for mode, make in ICONS.items():
        layers = make()
        for size in SIZES:
            path = os.path.join(OUT, "%s_%d.png" % (mode, size))
            write_png(path, size, size, render(layers, size))
            print("OK", os.path.relpath(path, BASE))


if __name__ == "__main__":
    main()
