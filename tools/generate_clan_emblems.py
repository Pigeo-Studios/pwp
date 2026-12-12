#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Атлас гербов кланов: формы щита и символы (белое на прозрачном; цвет задаёт игра через shader color).

Выход: pwp-core/src/main/resources/assets/pwp_core_client/textures/gui/ui/clan_emblems.png
  256x256 = 8 ячеек x 8 рядов по CELL=32 текселя:
  ряд 0 — заливка формы (по 1 текселю поля), порядок = ClanEmblem.SHAPES:
          shield round diamond pennant chevron hex square cross
  ряд 1 — обводка той же формы (кольцо 2 текселя по внутреннему краю заливки, край в край с рядом 0)
  ряды 2-5 — символы, порядок = ClanEmblem.SYMBOLS (28 шт., по 8 в ряд); игра рисует символ поверх формы
          примерно на 60 % её размера, поэтому силуэты крупные и залитые (без деталей тоньше 2 текселей)
  ряды 6-7 — пусто (резерв)

Порядок обязан совпадать с pwp-logic/src/progress/java/com/pwp/api/social/ClanEmblem.java:
id формы и символа — навсегда, новые — только В КОНЕЦ списков (здесь и там).

Фигуры описаны векторно в дизайн-сетке 16x16 и растеризуются так же, как UI-кит (generate_ui_textures.py:
тот же растеризатор, запись PNG и примитивы). Tank, helicopter и rifle берут силуэты из tools/icon_src/*.pgm
(те же, что у значков карты).

Заодно пишет лист осмотра screenshots/clan_emblems_sheet.png (формы с символами x4 и все символы 16 px).

Запуск: py -3 tools/generate_clan_emblems.py
"""
import importlib.util
import math
import os

HERE = os.path.dirname(os.path.abspath(__file__))
_spec = importlib.util.spec_from_file_location("generate_ui_textures", os.path.join(HERE, "generate_ui_textures.py"))
U = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(U)

rect, circle, ring, poly, union, minus = U.rect, U.circle, U.ring, U.poly, U.union, U.minus
CELL, BASE = U.CELL, U.BASE
OUT = os.path.join(U.OUT, "clan_emblems.png")
SHEET = os.path.join(BASE, "screenshots", "clan_emblems_sheet.png")

SHAPES = ["shield", "round", "diamond", "pennant", "chevron", "hex", "square", "cross"]
SYMBOLS = ["star", "skull", "wings", "crosshair", "arrow", "lightning", "crown", "anchor",
           "wolf", "raven", "bear", "eagle", "snake", "tank", "helicopter", "rifle",
           "knife", "grenade", "helmet", "flame", "mountain", "oak", "sword", "axe",
           "compass", "tower", "moon", "sun"]


# ---------------------------------------------------------------- примитивы сверх UI-кита

def ellipse(cx, cy, rx, ry):
    return lambda x, y: ((x - cx) / rx) ** 2 + ((y - cy) / ry) ** 2 <= 1


def tf(shape, angle=0.0, scale=1.0, dx=0.0, dy=0.0, cx=8.0, cy=8.0, mirror=False):
    """Фигура, повёрнутая на angle градусов (по часовой) вокруг (cx, cy), с масштабом и сдвигом; mirror — по оси x=8."""
    a = math.radians(angle)
    ca, sa = math.cos(a), math.sin(a)

    def f(x, y):
        x0, y0 = x - dx - cx, y - dy - cy
        x1 = (x0 * ca + y0 * sa) / scale + cx
        y1 = (-x0 * sa + y0 * ca) / scale + cy
        return shape(16 - x1 if mirror else x1, y1)
    return f


def mirrored(shape):
    return union(shape, lambda x, y: shape(16 - x, y))


def polyline(pts, w):
    """Толстая ломаная (скруглённые концы)."""
    h2 = (w / 2) ** 2

    def f(x, y):
        for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
            vx, vy = x1 - x0, y1 - y0
            l2 = vx * vx + vy * vy
            t = max(0.0, min(1.0, ((x - x0) * vx + (y - y0) * vy) / l2))
            if (x - x0 - t * vx) ** 2 + (y - y0 - t * vy) ** 2 <= h2:
                return True
        return False
    return f


def line(x0, y0, x1, y1, w):
    return polyline([(x0, y0), (x1, y1)], w)


def below(shape, y0):
    return lambda x, y: y >= y0 and shape(x, y)


def above(shape, y0):
    return lambda x, y: y <= y0 and shape(x, y)


# ---------------------------------------------------------------- формы (почти вся ячейка, поле 0.5 = 1 тексель)

def s_shield():
    def f(x, y):
        if not (0.5 <= x <= 15.5 and 0.5 <= y <= 15.5):
            return False
        if y <= 8:
            return True
        t = (y - 8) / 7.5
        return abs(x - 8) <= 7.5 * (1 - t ** 1.7)
    return f


def s_round():
    return circle(8, 8, 7.5)


def s_diamond():
    return poly((8, 0.5), (15.5, 8), (8, 15.5), (0.5, 8))


def s_pennant():
    return poly((1.5, 0.5), (14.5, 0.5), (14.5, 15.5), (8, 11), (1.5, 15.5))


def s_chevron():
    return poly((0.5, 0.5), (8, 4.2), (15.5, 0.5), (15.5, 10), (8, 15.5), (0.5, 10))


def s_hex():
    return poly((8, 0.5), (14.5, 4.25), (14.5, 11.75), (8, 15.5), (1.5, 11.75), (1.5, 4.25))


def s_square():
    r = 2.2
    corners = [(0.5 + r, 0.5 + r), (15.5 - r, 0.5 + r), (0.5 + r, 15.5 - r), (15.5 - r, 15.5 - r)]

    def f(x, y):
        if not (0.5 <= x <= 15.5 and 0.5 <= y <= 15.5):
            return False
        for cx, cy in corners:
            if abs(x - cx) > 0 and ((x < 8) == (cx < 8)) and ((y < 8) == (cy < 8)):
                if (x < cx) == (cx < 8) and (y < cy) == (cy < 8):
                    return (x - cx) ** 2 + (y - cy) ** 2 <= r * r
        return True
    return f


def s_cross():
    return union(rect(5, 0.5, 11, 15.5), rect(0.5, 5, 15.5, 11))


SHAPE_FUNCS = [s_shield, s_round, s_diamond, s_pennant, s_chevron, s_hex, s_square, s_cross]


def outline_of(shape, width=1.0):
    """Кольцо шириной width (дизайн-сетка; 1.0 = 2 тексела) по внутреннему краю фигуры."""
    dirs = [(width * math.cos(i * math.pi / 8), width * math.sin(i * math.pi / 8)) for i in range(16)]

    def f(x, y):
        return shape(x, y) and not all(shape(x + a, y + b) for a, b in dirs)
    return f


# ---------------------------------------------------------------- символы

def star():
    pts = []
    for i in range(10):
        ang = math.pi * i / 5 - math.pi / 2
        r = 8.0 if i % 2 == 0 else 3.5
        pts.append((8 + r * math.cos(ang), 8.6 + r * math.sin(ang)))
    return poly(*pts)


def skull():
    return minus(
        union(circle(8, 6.6, 6.2), rect(4.6, 8.5, 11.4, 15), poly((3, 9), (13, 9), (11.4, 12), (4.6, 12))),
        circle(5.6, 7.0, 1.9), circle(10.4, 7.0, 1.9),
        poly((8, 9.0), (6.9, 11.0), (9.1, 11.0)),
        rect(7.3, 12.6, 8.7, 15.2), rect(5.6, 13.6, 6.4, 15.2), rect(9.6, 13.6, 10.4, 15.2),
    )


def wings():
    pv = (7.6, 10.6)
    tips = [(1.0, 2.4), (0.8, 6.4), (2.2, 10.2), (4.4, 13.4)]
    w = union(*[line(pv[0], pv[1], tx, ty, 2.3) for tx, ty in tips], circle(6.5, 9.0, 3.0))
    return union(mirrored(w), rect(7.1, 5.5, 8.9, 14.5))


def crosshair():
    return union(
        ring(8, 8, 4.4, 6.4),
        rect(7, 0.5, 9, 5.5), rect(7, 10.5, 9, 15.5), rect(0.5, 7, 5.5, 9), rect(10.5, 7, 15.5, 9),
        circle(8, 8, 1.5),
    )


def arrow():
    return union(poly((8, 0.5), (15.5, 8.5), (0.5, 8.5)), rect(5.4, 7.5, 10.6, 15.5))


def lightning():
    return poly((11.5, 0.5), (3, 9.2), (7.0, 9.2), (4.8, 15.5), (13.2, 6.4), (9.0, 6.4), (13, 0.5))


def crown():
    body = poly((1.2, 14.5), (1.2, 4.8), (5.0, 8.4), (8, 2.6), (11.0, 8.4), (14.8, 4.8), (14.8, 14.5))
    return minus(
        union(body, circle(1.4, 4.0, 1.4), circle(8, 2.2, 1.5), circle(14.6, 4.0, 1.4)),
        rect(2.2, 11.2, 13.8, 12.2),
    )


def anchor():
    arc = below(ring(8, 7.5, 5.0, 7.0), 7.5)
    return union(
        ring(8, 2.6, 0.9, 2.5),
        rect(7, 4.2, 9, 14),
        rect(4.2, 5.4, 11.8, 7.0),
        arc,
        poly((0.4, 5.6), (4.0, 8.2), (0.4, 9.4)),
        poly((15.6, 5.6), (12.0, 8.2), (15.6, 9.4)),
    )


def wolf():
    head = poly((1.5, 0.8), (6.2, 4.0), (9.8, 4.0), (14.5, 0.8), (14.8, 7.5), (12.0, 11.5), (8, 15.6),
                (4.0, 11.5), (1.2, 7.5))
    return minus(
        head,
        poly((3.6, 7.0), (6.8, 8.4), (6.6, 9.6), (3.8, 8.6)),
        poly((12.4, 7.0), (9.2, 8.4), (9.4, 9.6), (12.2, 8.6)),
        poly((6.6, 12.6), (9.4, 12.6), (8, 14.4)),
    )


def raven():
    body = tf(ellipse(8.6, 8.2, 6.0, 3.6), angle=28)
    head = circle(4.6, 4.6, 3.1)
    beak = poly((2.4, 3.6), (0.2, 5.4), (2.6, 6.6))
    tail = poly((11.5, 9.0), (15.8, 14.0), (13.0, 14.8), (9.0, 11.5))
    legs = union(rect(6.6, 10.5, 7.8, 13.4), rect(9.0, 11.0, 10.2, 13.4))
    perch = rect(3.5, 13.2, 14.5, 15.0)
    return minus(union(body, head, beak, tail, legs, perch), circle(4.2, 4.2, 0.75))


def bear():
    return minus(
        union(ellipse(8, 9.2, 7.2, 6.6), circle(2.8, 3.2, 2.7), circle(13.2, 3.2, 2.7)),
        circle(4.9, 7.6, 1.05), circle(11.1, 7.6, 1.05),
        circle(2.8, 3.2, 1.0), circle(13.2, 3.2, 1.0),
        ellipse(8, 11.6, 1.7, 1.2), line(8, 12.4, 8, 14.2, 0.8),
    )


def eagle():
    head = poly((6.5, 1.3), (10, 2.2), (12.5, 5), (14.5, 10), (15.5, 15.5), (5, 15.5), (6, 12.5), (5.6, 10.2),
                (3.6, 9.8), (2.4, 10.8), (1.0, 12.0), (0.8, 8.8), (2.8, 6.2), (5, 3.8))
    return minus(head, circle(7.4, 5.6, 1.0), line(5.0, 4.6, 9.2, 4.4, 0.0 + 0.001))


def snake():
    pts = [(12.5, 14.2), (6.0, 13.6), (3.6, 10.2), (8.0, 7.8), (12.0, 5.0), (8.4, 2.2)]
    body = polyline(pts, 3.0)
    headp = tf(ellipse(8.4, 2.4, 3.4, 2.3), angle=-10)
    return minus(union(body, headp, polyline([(12.5, 14.2), (15.0, 15.2)], 1.6)), circle(7.4, 1.9, 0.6),
                 circle(9.8, 1.9, 0.6))


def knife():
    blade = poly((8.4, 0.0), (11.8, 5.5), (11.2, 10.6), (5.0, 10.6), (5.4, 6.0))
    k = union(blade, rect(3.8, 10.6, 12.2, 12.2), rect(6.2, 12.2, 9.8, 16.0))
    return tf(k, angle=38, scale=0.98)


def grenade():
    body = ellipse(8, 9.8, 5.4, 5.6)
    return union(
        minus(body, rect(2, 8.0, 14, 9.2), rect(2, 11.4, 14, 12.6)),
        rect(6.2, 2.6, 9.8, 5.2),
        poly((9.8, 3.0), (14.8, 4.2), (14.8, 8.5), (13.2, 8.5), (13.0, 5.6), (9.8, 5.0)),
        ring(4.2, 3.4, 0.8, 2.3),
        line(4.2, 3.4, 6.4, 3.6, 1.2),
    )


def helmet():
    dome = above(ellipse(8, 9.6, 7.0, 7.2), 11.4)
    skirt = poly((0.4, 11.0), (15.6, 11.0), (15.8, 13.6), (12.4, 15.2), (3.6, 15.2), (0.2, 13.6))
    pts = []
    for i in range(10):
        ang = math.pi * i / 5 - math.pi / 2
        r = 2.6 if i % 2 == 0 else 1.1
        pts.append((8 + r * math.cos(ang), 7.0 + r * math.sin(ang)))
    return minus(union(dome, skirt), poly(*pts), line(3.4, 11.4, 12.6, 11.4, 0.8))


def flame():
    f = poly((8.4, 0.4), (10.2, 3.8), (12.6, 6.4), (14.0, 10.0), (12.6, 13.6), (8, 15.6), (3.4, 13.6), (2.0, 10.0),
             (3.4, 6.6), (5.4, 8.6), (6.0, 4.2))
    return minus(f, poly((8, 8.4), (10.4, 11.6), (8, 14.0), (5.8, 11.6)))


def mountain():
    m = poly((0.4, 15.0), (5.2, 4.6), (7.8, 9.6), (10.6, 1.4), (15.6, 15.0))
    snow = polyline([(8.4, 7.6), (10.6, 5.8), (12.0, 7.6)], 0.8)
    return minus(m, snow)


def oak():
    crown_ = union(circle(8, 5.6, 4.8), circle(3.9, 8.2, 3.7), circle(12.1, 8.2, 3.7), circle(5.4, 3.8, 3.3),
                   circle(10.6, 3.8, 3.3), circle(8, 9.4, 3.3))
    trunk = poly((6.4, 9.0), (9.6, 9.0), (9.8, 13.4), (12.2, 15.6), (3.8, 15.6), (6.2, 13.4))
    return union(crown_, trunk)


def sword():
    return union(poly((8, 0.2), (10.2, 2.6), (10.2, 10.4), (5.8, 10.4), (5.8, 2.6)),
                 rect(2.6, 10.4, 13.4, 12.2), rect(6.8, 12.2, 9.2, 14.6), circle(8, 15.0, 1.2))


def axe():
    s = union(rect(7.0, 1.0, 9.0, 15.6),
              poly((9.0, 2.2), (12.0, 0.4), (15.6, 0.0), (15.6, 10.0), (12.0, 8.4), (9.0, 7.6)))
    return tf(s, angle=32, scale=0.95, dx=-0.4)


def compass():
    needle = tf(minus(poly((8, 1.8), (10.4, 8), (8, 14.2), (5.6, 8)), circle(8, 8, 0.9)), angle=38)
    return union(ring(8, 8, 6.2, 7.9), needle)


def tower():
    top = minus(rect(3.2, 1.4, 12.8, 6.4), rect(5.4, 1.4, 7.0, 3.4), rect(9.0, 1.4, 10.6, 3.4))
    body = poly((4.6, 6.4), (11.4, 6.4), (12.2, 15.5), (3.8, 15.5))
    return minus(union(top, body), rect(7.2, 8.0, 8.8, 11.0), poly((6.6, 15.5), (6.6, 13.6), (8, 12.6), (9.4, 13.6), (9.4, 15.5)))


def moon():
    return minus(circle(8, 8, 7.4), circle(11.4, 6.0, 6.0))


def sun():
    rays = []
    for i in range(8):
        a = math.radians(i * 45)
        ca, sa = math.cos(a), math.sin(a)
        pts = [(8 + (r * ca - w * sa), 8 + (r * sa + w * ca)) for r, w in ((5.6, -1.3), (5.6, 1.3), (7.9, 0.0))]
        rays.append(poly(*pts))
    return union(circle(8, 8, 3.9), *rays)


# ---------------------------------------------------------------- силуэты из масок tools/icon_src

_MASKS = {}


def _mask(name):
    if name not in _MASKS:
        with open(os.path.join(HERE, "icon_src", name + ".pgm"), "rb") as f:
            parts = f.read().split(b"\n", 3)
        w, h = (int(v) for v in parts[1].split())
        _MASKS[name] = (w, h, parts[3])
    return _MASKS[name]


def mask_shape(name, values=(1, 3), fit=15.0, cx=8.0, cy=8.0, rot=0):
    """Силуэт из маски, вписанный в квадрат fit x fit; rot — поворот на 90 градусов шагами (по часовой)."""
    w, h, px = _mask(name)
    on = [[(px[y * w + x] + 42) // 85 in values for x in range(w)] for y in range(h)]
    for _ in range(rot % 4):
        on = [[on[h - 1 - j][i] for j in range(h)] for i in range(w)]
        w, h = h, w
    xs = [x for y in range(h) for x in range(w) if on[y][x]]
    ys = [y for y in range(h) for x in range(w) if on[y][x]]
    x0, x1, y0, y1 = min(xs), max(xs) + 1, min(ys), max(ys) + 1
    k = max(x1 - x0, y1 - y0) / fit
    mx, my = (x0 + x1) / 2.0, (y0 + y1) / 2.0

    def f(x, y):
        i, j = int(mx + (x - cx) * k), int(my + (y - cy) * k)
        return 0 <= i < w and 0 <= j < h and on[j][i]
    return f


def tank():
    tracks = union(rect(0.8, 10.0, 15.2, 14.6), circle(1.8, 12.3, 2.3), circle(14.2, 12.3, 2.3))
    hull = poly((2.0, 10.2), (3.4, 7.2), (12.6, 7.2), (14.0, 10.2))
    turret = poly((4.6, 7.4), (5.6, 3.8), (10.0, 3.8), (11.0, 7.4))
    barrel = rect(9.6, 4.6, 15.8, 6.0)
    wheels = [circle(3.2 + i * 2.5, 12.3, 0.8) for i in range(5)]
    return minus(union(tracks, hull, turret, barrel), *wheels)


def helicopter():
    body = union(ellipse(6.6, 9.0, 5.0, 3.4), poly((9.5, 7.6), (15.6, 6.0), (15.6, 8.2), (10.0, 10.4)),
                 poly((14.2, 3.2), (15.8, 3.2), (15.8, 8.0), (14.2, 8.0)))
    return minus(
        union(body, rect(0.3, 2.0, 13.0, 3.4), rect(6.0, 3.0, 7.4, 5.8), line(2.4, 13.4, 11.0, 13.4, 1.3),
              line(4.0, 11.6, 4.0, 13.4, 1.2), line(9.0, 11.6, 9.0, 13.4, 1.2)),
        poly((2.6, 8.4), (5.2, 6.8), (5.2, 8.8), (2.6, 9.6)),
    )


def rifle():
    return mask_shape("m_marksman", fit=15.8)


SYMBOL_FUNCS = {n: globals()[n] for n in SYMBOLS}

# ---------------------------------------------------------------- сборка

def build():
    px = U.blank(8 * CELL, 8 * CELL)

    def put(idx, shape):
        cell = U.rasterize(shape)
        ox, oy = (idx % 8) * CELL, (idx // 8) * CELL
        for y in range(CELL):
            for x in range(CELL):
                px[oy + y][ox + x] = cell[y][x]

    shapes = [f() for f in SHAPE_FUNCS]
    for i, s in enumerate(shapes):
        put(i, s)
        put(8 + i, outline_of(s))
    for i, name in enumerate(SYMBOLS):
        put(16 + i, SYMBOL_FUNCS[name]())
    return px


def cell_of(px, idx):
    ox, oy = (idx % 8) * CELL, (idx // 8) * CELL
    return [row[ox:ox + CELL] for row in px[oy:oy + CELL]]


def check(px):
    for idx in range(16 + len(SYMBOLS)):
        c = cell_of(px, idx)
        filled = sum(1 for row in c for p in row if p[3] >= 128)
        assert CELL * CELL // 12 < filled < CELL * CELL * 11 // 12, f"ячейка {idx}: {filled} px"
    # обводка не выходит за заливку
    for i in range(8):
        f, o = cell_of(px, i), cell_of(px, 8 + i)
        for y in range(CELL):
            for x in range(CELL):
                assert not (o[y][x][3] >= 128 and f[y][x][3] < 128), f"обводка {i} вне заливки ({x},{y})"


def sheet(px):
    """Лист осмотра: формы с символами x4, все символы 16 px и x3."""
    bg, fg = (0x1A, 0x1C, 0x1E), (0xE8, 0xC8, 0x40)
    cw = CELL * 4
    W = 8 * cw
    H = 2 * cw + 16 + 2 * 24 + 8 + 2 * 100 + 8
    out = [[(48, 50, 56, 255)] * W for _ in range(H)]

    def draw(idx, ox, oy, size, col):
        c = cell_of(px, idx)
        for y in range(size):
            for x in range(size):
                a = c[y * CELL // size][x * CELL // size][3]
                if a:
                    r, g, b, _ = out[oy + y][ox + x]
                    t = a / 255.0
                    out[oy + y][ox + x] = (int(r + (col[0] - r) * t), int(g + (col[1] - g) * t),
                                           int(b + (col[2] - b) * t), 255)

    def box(ox, oy, size):
        for y in range(size):
            for x in range(size):
                out[oy + y][ox + x] = bg + (255,)

    for row in range(2):
        for i in range(8):
            ox, oy = i * cw, row * cw
            draw(i, ox, oy, cw, bg)
            draw(8 + i, ox, oy, cw, fg)
            sym = (i * 3 + row) % 28
            draw(16 + sym, ox + int(cw * 0.2), oy + int(cw * 0.2), int(cw * 0.6), fg)
    y0 = 2 * cw + 8
    for i in range(28):
        ox, oy = (i % 14) * 36 + 8, y0 + (i // 14) * 24
        box(ox, oy, 16)
        draw(16 + i, ox, oy, 16, fg)
    y1 = y0 + 2 * 24 + 8
    for i in range(28):
        ox, oy = (i % 14) * 72 + 4, y1 + (i // 14) * 100
        box(ox, oy, 64)
        draw(16 + i, ox, oy, 64, fg)
    W = 14 * 72 + 8
    out = [row[:W] for row in out]
    return W, H, out


def main():
    px = build()
    check(px)
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    U.write_png(OUT, 8 * CELL, 8 * CELL, px)
    print("OK", os.path.relpath(OUT, BASE))
    os.makedirs(os.path.dirname(SHEET), exist_ok=True)
    w, h, sp = sheet(px)
    U.write_png(SHEET, w, h, sp)
    print("OK", os.path.relpath(SHEET, BASE))


if __name__ == "__main__":
    main()
