#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Процедурный генератор атласа иконок игрового UI pwp-warfare (чистый Python: zlib + struct).

Переиспользует примитивы и растеризатор tools/generate_ui_textures.py (тот же стиль: белые
силуэты, цвет задаётся при рисовании через shader color — WarfareIcon / WDraw.icon). Фигуры —
в дизайн-сетке 16x16, растеризация в ячейку K.CELL (32) с суперсэмплингом. Результат детерминирован.

Выход: pwp-game/src/main/resources/assets/pwpwarfare/textures/gui/ui/icons.png  (256x256, 8x8)

Раскладка (индекс = col + row*8) — ДОЛЖНА совпадать с client/gui/ui/WarfareIcon.java:
   0 SPAWN_MAIN  1 SPAWN_RALLY  2 SPAWN_FOB  3 LOCK     4 CLOCK   5 MAP     6 SQUAD   7 CHAT
   8 RULES       9 TEAM        10 TICKET    11 DEPLOY  12 PERSON  13 BACKPACK 14 COMPASS 15 TARGET
  16 WALL       17 WIRE        18 SHIELD    19 GUN     20 CRATE   21 RADIO  22 MARKER  23 PATH
  24 EDIT       25 PLUS        26 MINUS     27 STAR    28 GRID    29 LAYERS 30 TRASH   31 VEHICLE
  32 MOUSE_LEFT 33 MOUSE_RIGHT 34 HAMMER    35 AMMO    36 SHOVEL  37 WRENCH 38 FLAG    39 EYE
  40 MORTAR     41 ATGM        42 REB       43 REB_MINI 44 BUNKER 45 EMBRASURE 46 WALL_WIRE 47 WALL_1X1
  48 WALL_2X2   49 WALL_3X3    50 VEHICLE_STATION 51 UAV 52 ARTILLERY 53 CAS 54 M2 55 AGS
  56 GROUP_COMMAND 57 GROUP_DIRECT 58 GROUP_FIRE 59 GROUP_SPECIALIST (заголовки рядов выбора роли)
  60 FLAG_ENEMY (вражеская точка при формах, docs/COLORBLIND.md)
  61 HAB (спавн-бункер ФОБа: купол из мешков со входом — как значок HAB на карте)

Постройки и способности — у каждой свой силуэт (радиалки стройки/снабжения/командира):
миномёт — труба под углом на плите с двуногой, ПТРК — ракета в трубе на треноге, РЭБ — мачта
с антеннами и волнами на коробе, мини-РЭБ — маленький блок с одной антенной, бункер — купол
со щелью, бойница — зубчатая стена с крестовой прорезью, колючка — спираль, стена с колючкой —
кладка со спиралью сверху, стены 1x1/2x2/3x3 — 1/4/9 блоков, ралли — вымпел в круге сбора,
ФОБ — палатка с мачтой, радио ФОБа — рация с антенной.

Запуск: py -3 tools/generate_warfare_ui_textures.py
"""
import importlib.util
import math
import os

HERE = os.path.dirname(os.path.abspath(__file__))
BASE = os.path.dirname(HERE)
_spec = importlib.util.spec_from_file_location("pwp_ui_tex", os.path.join(HERE, "generate_ui_textures.py"))
K = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(K)

rect, circle, ring, poly, union, minus = K.rect, K.circle, K.ring, K.poly, K.union, K.minus
CELL = K.CELL
OUT = os.path.join(BASE, "pwp-game", "src", "main", "resources", "assets", "pwpwarfare", "textures", "gui", "ui")


def line(x0, y0, x1, y1, w):
    def f(x, y):
        vx, vy = x1 - x0, y1 - y0
        l2 = vx * vx + vy * vy or 1e-9
        t = max(0, min(1, ((x - x0) * vx + (y - y0) * vy) / l2))
        px, py = x0 + t * vx, y0 + t * vy
        return (x - px) ** 2 + (y - py) ** 2 <= (w / 2) ** 2
    return f


def ellipse(cx, cy, rx, ry):
    return lambda x, y: ((x - cx) / rx) ** 2 + ((y - cy) / ry) ** 2 <= 1


def arc(cx, cy, r0, r1, a0, a1):
    """Дуга кольца: углы в градусах, 0 — вправо, 90 — вверх (экранный y вниз)."""
    def f(x, y):
        d2 = (x - cx) ** 2 + (y - cy) ** 2
        if not (r0 * r0 <= d2 <= r1 * r1):
            return False
        a = math.degrees(math.atan2(-(y - cy), x - cx))
        return (a - a0) % 360 <= (a1 - a0)
    return f


def rot(shape, cx, cy, deg):
    """Поворот фигуры вокруг (cx, cy) на deg градусов по часовой (экранные оси)."""
    c, sn = math.cos(math.radians(deg)), math.sin(math.radians(deg))

    def f(x, y):
        dx, dy = x - cx, y - cy
        return shape(cx + dx * c + dy * sn, cy - dx * sn + dy * c)
    return f


def spawn_main():  # база: дом
    return minus(union(poly((8, 1.5), (15, 7.5), (1, 7.5)), rect(3, 7, 13, 14.5)), rect(6.5, 10, 9.5, 14.5))


def spawn_rally():  # ралли: вымпел, воткнутый в круг сбора
    gather = minus(ellipse(8, 13.2, 7.2, 2.6), ellipse(8, 13.2, 5.0, 1.1))
    return union(gather, rect(7.2, 1.2, 8.8, 13.4), poly((8.8, 1.2), (15, 4.1), (8.8, 7)))


def spawn_fob():  # ФОБ: палатка с мачтой связи и волнами
    tent = minus(poly((8, 5), (15.4, 15), (0.6, 15)), poly((8, 9.6), (10.4, 15.1), (5.6, 15.1)))
    mast = rect(7.25, 0.6, 8.75, 5.5)
    waves = union(arc(8, 2.2, 2.6, 4.1, -50, 50), arc(8, 2.2, 2.6, 4.1, 130, 230))
    return union(tent, mast, waves)


def lock():
    return union(minus(rect(3, 7, 13, 15), rect(7.2, 9.5, 8.8, 12.5)), minus(ring(8, 7, 3, 4.6), rect(0, 7, 16, 16)))


def clock():
    return union(minus(circle(8, 8, 7.2), circle(8, 8, 5.6)), rect(7.2, 3.5, 8.8, 8.8), rect(7.2, 7.2, 11.5, 8.8))


def map_icon():
    return minus(poly((1, 3), (5.5, 1.5), (10.5, 3), (15, 1.5), (15, 13), (10.5, 14.5), (5.5, 13), (1, 14.5)),
                 rect(5, 3, 6, 13), rect(10, 4.5, 11, 14.2))


def squad():
    return union(circle(8, 4.5, 2.6), circle(3.4, 6.5, 2.1), circle(12.6, 6.5, 2.1),
                 rect(5.2, 8, 10.8, 14.5), rect(1.2, 9.5, 5.6, 13.5), rect(10.4, 9.5, 14.8, 13.5))


def chat():
    return union(rect(1.5, 2, 14.5, 11), poly((4, 10.5), (4, 15), (8.5, 10.5)))


def rules():
    return minus(rect(3, 1, 13, 15), rect(5, 4, 11, 5.3), rect(5, 7, 11, 8.3), rect(5, 10, 9.5, 11.3))


def team():
    return union(circle(5.5, 5, 2.6), circle(11, 5.5, 2.4), rect(2, 8.8, 9, 15), rect(9.6, 9.2, 14.5, 14.5))


def ticket():
    return minus(rect(1, 4, 15, 12), circle(1, 8, 2), circle(15, 8, 2), rect(9.5, 5, 10.5, 6.5),
                 rect(9.5, 7.5, 10.5, 8.5), rect(9.5, 9.5, 10.5, 11))


def deploy():  # стрелка вниз на «землю»
    return union(rect(6.5, 1, 9.5, 8), poly((2.5, 7.5), (13.5, 7.5), (8, 12.5)), rect(1.5, 13.5, 14.5, 15))


# ---------------------------------------------------------------- формы из масок (tools/icon_src)
# Те же нарисованные силуэты, что у значков карты (tools/generate_map_icons.py): оружие и техника в меню выглядят
# так же, как на карте. Маска — P5 256x256, значения 0/85/170/255 = пусто / корпус / тёмная линия / светлая деталь.

_MASKS = {}


def _mask(name):
    if name not in _MASKS:
        with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "icon_src", name + ".pgm"), "rb") as f:
            parts = f.read().split(b"\n", 3)
        w, h = (int(v) for v in parts[1].split())
        _MASKS[name] = (w, h, parts[3])
    return _MASKS[name]


def mask_shape(name, values=(1, 3), fit=14.6, cx=8.0, cy=8.0):
    """Силуэт из маски, вписанный в квадрат fit x fit дизайн-сетки с центром (cx, cy)."""
    w, h, px = _mask(name)
    on = [[(px[y * w + x] + 42) // 85 in values for x in range(w)] for y in range(h)]
    xs = [x for y in range(h) for x in range(w) if on[y][x]]
    ys = [y for y in range(h) for x in range(w) if on[y][x]]
    x0, x1, y0, y1 = min(xs), max(xs) + 1, min(ys), max(ys) + 1
    k = max(x1 - x0, y1 - y0) / fit
    mx, my = (x0 + x1) / 2.0, (y0 + y1) / 2.0

    def f(x, y):
        i, j = int(mx + (x - cx) * k), int(my + (y - cy) * k)
        return 0 <= i < w and 0 <= j < h and on[j][i]
    return f


def person():
    # голова и плечи (обычный знак «человек»), а не фигурка из кубиков
    return union(circle(8, 4.4, 3.2), poly((2.4, 15.4), (2.8, 11.6), (5.4, 8.8), (10.6, 8.8), (13.2, 11.6), (13.6, 15.4)))


def backpack():
    return minus(union(rect(3, 4, 13, 15), minus(ring(8, 4.5, 2, 3.5), rect(0, 4.5, 16, 16))),
                 rect(5, 9, 11, 10.2))


def compass():
    return union(minus(circle(8, 8, 7.4), circle(8, 8, 6)), poly((8, 2.5), (10.2, 8), (5.8, 8)),
                 minus(poly((8, 13.5), (10.2, 8), (5.8, 8)), poly((8, 12), (9.2, 8.6), (6.8, 8.6))))


def target():
    return union(ring(8, 8, 5.8, 7.4), ring(8, 8, 2.6, 4.0), circle(8, 8, 1.1))


def wall():  # кирпичная кладка (раздел «Оборона», «Строить»)
    return minus(rect(1, 3, 15, 13), rect(1, 6, 15, 7.1), rect(1, 9.4, 15, 10.5),
                 rect(7.45, 3, 8.55, 6), rect(3.9, 7.1, 5, 9.4), rect(11, 7.1, 12.1, 9.4), rect(7.45, 10.5, 8.55, 13))


def wire():  # колючая проволока: спираль-«егоза» с шипами над землёй
    coil = union(*[minus(ellipse(3.2 + i * 3.2, 8.6, 2.9, 4.4), ellipse(3.2 + i * 3.2, 8.6, 1.5, 3.0))
                   for i in range(4)])
    barbs = union(*[line(1.8 + i * 3.2, 3.2, 4.6 + i * 3.2, 5.0, 1.5) for i in range(4)])
    return union(coil, barbs, rect(0.5, 13.4, 15.5, 14.9))


def shield():
    return minus(poly((8, 1), (14.5, 3.5), (13.5, 10), (8, 15.2), (2.5, 10), (1.5, 3.5)),
                 poly((8, 3.2), (12.4, 5), (11.6, 9.5), (8, 12.8)))


def gun():
    return union(rect(1, 6, 13, 8.5), rect(13, 6.6, 15.5, 7.8), poly((1, 8.5), (4.5, 8.5), (3, 12.5), (0.8, 12.5)),
                 rect(6.5, 8.5, 8.5, 12), rect(8.8, 8.5, 9.8, 10), rect(4, 4.5, 7, 6))


def crate():
    # дощатый ящик с крышкой и замком (прежний с крестом читался как конверт)
    box = minus(rect(1.8, 5.2, 14.2, 14.6), rect(3.2, 8.0, 12.8, 8.7), rect(3.2, 11.2, 12.8, 11.9),
                rect(6.9, 5.2, 9.1, 7.2))
    return union(box, rect(0.8, 2.6, 15.2, 4.6), rect(7.4, 5.6, 8.6, 6.8))


def radio():  # рация ФОБа: корпус, решётка динамика, ручка настройки, антенна
    body = minus(rect(1.5, 6, 14.5, 15), rect(3.5, 8.2, 8.5, 9.6), rect(3.5, 10.8, 8.5, 12.2),
                 ring(11.6, 10.5, 0.9, 2.2), rect(3.5, 13.2, 6, 13.9))
    return union(body, line(11.2, 6, 14.2, 0.8, 1.6), rect(3, 4.6, 7.5, 6))


def marker():
    pin = union(circle(8, 6, 5), poly((4, 8.5), (12, 8.5), (8, 15.5)))
    return minus(pin, circle(8, 6, 2.2))


def path():
    dots = [circle(2.5 + i * 2.6, 12.5 - i * 1.2, 1.1) for i in range(4)]
    return union(*dots, poly((11.5, 4), (15.5, 2.5), (14, 6.5)), line(11, 6.5, 14.5, 3.5, 1.6))


def edit():
    return union(line(3.5, 12.5, 12, 4, 3), poly((1.5, 14.5), (2.5, 11), (5, 13.5)))


def plus():
    return union(rect(6.8, 2, 9.2, 14), rect(2, 6.8, 14, 9.2))


def minus_icon():
    return rect(2, 6.8, 14, 9.2)


def star():
    pts = []
    for i in range(10):
        ang = math.pi * 2 * i / 10 - math.pi / 2
        r = 7.3 if i % 2 == 0 else 3.0
        pts.append((8 + r * math.cos(ang), 8.4 + r * math.sin(ang)))
    return poly(*pts)


def grid():
    lines = []
    for p in (1, 5.5, 10, 14.5):
        lines.append(rect(p, 1, p + 1, 15.5))
        lines.append(rect(1, p, 15.5, p + 1))
    return union(*lines)


def layers():
    return union(minus(poly((8, 1.5), (15, 5), (8, 8.5), (1, 5)), poly((8, 3.5), (11, 5), (8, 6.5), (5, 5))),
                 minus(poly((1, 8), (8, 11.5), (15, 8), (15, 9.6), (8, 13.1), (1, 9.6)), rect(0, 0, 0, 0)),
                 poly((1, 11.4), (8, 14.9), (15, 11.4), (15, 13), (8, 16), (1, 13)))


def trash():
    return union(rect(2, 3, 14, 4.6), rect(6, 1, 10, 3),
                 minus(poly((3.2, 5.4), (12.8, 5.4), (12, 15), (4, 15)), rect(6, 7, 7, 13.5), rect(9, 7, 10, 13.5)))


def vehicle():
    return union(minus(union(rect(1, 5, 10, 12), rect(10, 7.5, 15, 12)), rect(11, 8.5, 13.5, 10)),
                 circle(4.5, 12.5, 2.2), circle(12, 12.5, 2.2))


def _mouse_body(r):
    # капсула мыши: полукруги сверху/снизу + прямоугольник
    return union(rect(8 - r, 6, 8 + r, 10.5), circle(8, 6, r), circle(8, 10.5, r))


def mouse(left):
    """Мышь: активная кнопка залита целиком, остальное — контур (подсказки ЛКМ/ПКМ у прицела)."""
    outer, inner = _mouse_body(5.4), _mouse_body(4.0)
    outline = minus(outer, inner)
    divider = union(rect(7.3, 0, 8.7, 7.2), rect(2, 6.2, 14, 7.4))
    side = rect(0, 0, 7.3, 6.2) if left else rect(8.7, 0, 16, 6.2)
    button = minus(inner, minus(rect(0, 0, 16, 16), side))
    return union(outline, divider, button)


def hammer():  # очки стройки: молоток — тот же, что у приказа «Строить» на карте
    return mask_shape("o_build")


def ammo():  # боеприпасы: три патрона — как метка патронов на карте
    return mask_shape("s_ammo")


def shovel():
    return union(rect(5.5, 1, 10.5, 2.6), rect(7.2, 2.6, 8.8, 9.5),
                 poly((4.5, 9), (11.5, 9), (11.5, 12.5), (8, 15.5), (4.5, 12.5)))


def wrench():  # гаечный ключ — как метка ремонта на карте
    return mask_shape("s_repair")


def flag_icon():  # флаг: прямоугольное полотнище с волной (не вымпел ралли)
    cloth = poly((4.6, 1.8), (8, 1.2), (11, 2.4), (14.5, 1.6), (14.5, 9), (11, 9.8), (8, 8.6), (4.6, 9.4))
    return union(rect(2.8, 1, 4.6, 15.5), cloth)


def flag_enemy():  # точка врага при формах (docs/COLORBLIND.md): контур ромба, внутри флаг — не спутать с FLAG
    diamond = lambda x, y: abs(x - 8) + abs(y - 8) <= 7.8 and abs(x - 8) + abs(y - 8) >= 6.0
    cloth = poly((6.4, 4.8), (11.2, 5.4), (11.2, 9.0), (6.4, 9.6))
    return union(diamond, rect(5.2, 4.4, 6.4, 12.0), cloth)


def eye():
    return union(minus(union(poly((1, 8), (8, 3.5), (15, 8), (8, 12.5))), circle(8, 8, 3)), circle(8, 8, 1.7))


# ---------------------------------------------------------------- постройки и способности (40+)

def mortar():  # миномёт — как метка миномёта на карте
    return mask_shape("m_mortar")


def atgm():  # ПТРК: длинная пусковая труба с ракетой, задрана вверх, на треноге; прицел сверху
    launcher = union(rect(0.6, 5.4, 11.2, 8.4),
                     poly((11.2, 5.4), (12.4, 5.4), (15.8, 6.9), (12.4, 8.4), (11.2, 8.4)),
                     rect(2.8, 3, 6.4, 5.5))
    legs = union(line(6.2, 8.4, 1.8, 15.2, 1.7), line(6.2, 8.4, 10.6, 15.2, 1.7), rect(5.4, 8.4, 7, 15.2))
    return union(rot(launcher, 6.2, 7.6, -16), legs)


def _waves(cx, cy, r, side):
    a = 0 if side > 0 else 180
    return arc(cx, cy, r, r + 1.5, a - 45, a + 45)


def reb():  # РЭБ: короб с молнией, высокая мачта с двумя перекладинами, по две волны в стороны
    box = minus(rect(1.6, 10, 14.4, 15.4), poly((9, 10.6), (6, 13.1), (7.9, 13.1), (6.9, 15), (10.2, 12.3), (8.3, 12.3)))
    mast = rect(7.2, 0.8, 8.8, 10)
    bars = union(rect(4.6, 1.4, 11.4, 2.9), rect(5.6, 5, 10.4, 6.4))
    waves = union(*[_waves(8, 3.8, r, sd) for r in (3.4, 6.0) for sd in (1, -1)])
    return union(box, mast, bars, waves)


def reb_mini():  # мини-РЭБ: маленький блок с короткой антенной и одной волной в стороны
    box = minus(rect(4.2, 10.4, 11.8, 15.4), poly((8.6, 11), (6.6, 13), (8, 13), (7.2, 14.8), (9.6, 12.4), (8.2, 12.4)))
    ant = rect(7.2, 5.6, 8.8, 10.4)
    waves = union(_waves(8, 7.2, 2.4, 1), _waves(8, 7.2, 2.4, -1))
    return union(box, ant, waves)


def bunker():  # бункер: купол из мешков со смотровой щелью, у основания — земля
    dome = lambda x, y: ((x - 8) / 7.4) ** 2 + ((y - 14) / 10.4) ** 2 <= 1 and y <= 14
    body = minus(dome, rect(3.4, 7.6, 12.6, 9.8), rect(0, 11.2, 16, 12.2))
    return union(body, rect(0.4, 13.4, 15.6, 15.4))


def embrasure():  # бойница: зубчатая стена, из амбразуры торчит ствол
    wall_ = union(rect(1, 5.4, 12.4, 15.2), rect(1, 1.8, 3.8, 5.5), rect(5.3, 1.8, 8.1, 5.5),
                  rect(9.6, 1.8, 12.4, 5.5))
    slit = rect(2.6, 8.4, 12.4, 11.4)
    barrel = union(rect(5, 9.2, 15.6, 10.6), rect(4, 8.4, 6.2, 11.4))
    return union(minus(wall_, slit), barrel)


def wall_wire():  # стена с колючкой: кладка снизу, спираль поверх
    bricks = minus(rect(1, 9.6, 15, 15.4), rect(1, 12.2, 15, 13.2), rect(7.5, 9.6, 8.5, 12.2),
                   rect(4, 13.2, 5, 15.4), rect(11, 13.2, 12, 15.4))
    coil = union(*[minus(ellipse(3.2 + i * 3.2, 5.2, 2.6, 3.6), ellipse(3.2 + i * 3.2, 5.2, 1.2, 2.2))
                   for i in range(4)])
    return union(bricks, coil)


def _blocks(n):
    gap = 1.4 if n < 3 else 1.3
    size = (14 - gap * (n - 1)) / n
    parts = []
    for j in range(n):
        for i in range(n):
            x0, y0 = 1 + i * (size + gap), 1 + j * (size + gap)
            parts.append(rect(x0, y0, x0 + size, y0 + size))
    return union(*parts)


def wall_1x1():  # стена 1x1: один блок с фаской
    return minus(rect(2, 2, 14, 14), minus(rect(4.4, 4.4, 11.6, 11.6), rect(5.9, 5.9, 10.1, 10.1)))


def wall_2x2():
    return _blocks(2)


def wall_3x3():
    return _blocks(3)


def vehicle_station():  # станция техники: ангар (крыша) и гаечный ключ внутри
    roof = minus(poly((8, 0.6), (15.6, 6.6), (15.6, 8.2), (8, 2.6), (0.4, 8.2), (0.4, 6.6)), rect(0, 0, 0, 0))
    posts = union(rect(1.6, 7, 3.2, 15.4), rect(12.8, 7, 14.4, 15.4))
    key = union(line(5.4, 14.6, 9.4, 10.6, 2.4), minus(circle(10.4, 9.4, 2.6), circle(11.4, 8.4, 1.3)))
    return union(roof, posts, key)


def uav():  # БПЛА разведки: квадрокоптер — как метка дрона на карте
    return mask_shape("v_drone", values=(1,))


def _shell(cx, cy, length, deg):
    """Снаряд вдоль оси deg (носом по направлению): корпус, поясок (прорезь), оживальная головная часть."""
    w, h = 2.7, length
    top = cy - h / 2
    body = rect(cx - w, top, cx + w, top + h * 0.55)
    head = poly((cx - w, top + h * 0.55), (cx + w, top + h * 0.55), (cx + w * 0.7, top + h * 0.78),
                (cx, top + h), (cx - w * 0.7, top + h * 0.78))
    shell = minus(union(body, head), rect(cx - w, top + h * 0.42, cx + w, top + h * 0.42 + 1.1))
    trail = union(rect(cx - 2.2, top - 2.8, cx - 0.8, top - 0.7), rect(cx + 0.8, top - 2.8, cx + 2.2, top - 0.7))
    return rot(union(shell, trail), cx, cy, deg)


def artillery():  # артналёт: падающий снаряд и разрыв под ним
    pts = []
    for i in range(14):
        a = math.pi * 2 * i / 14
        r = 4.8 if i % 2 == 0 else 2.4
        pts.append((4.8 + r * math.cos(a), 11.2 + r * math.sin(a)))
    return union(_shell(10, 6, 9, 40), poly(*pts))


def cas():  # штурмовик: реактивный самолёт сверху, стреловидное крыло
    return poly((8, 0.6), (9.2, 3), (9.2, 6.2), (15.4, 10.4), (15.4, 11.8), (9.2, 9.6), (9, 12.4), (11.6, 14.4),
                (11.6, 15.4), (8, 14.4), (4.4, 15.4), (4.4, 14.4), (7, 12.4), (6.8, 9.6), (0.6, 11.8), (0.6, 10.4),
                (6.8, 6.2), (6.8, 3))


def m2():  # станковый пулемёт — как метка «пулемёт» на карте
    return mask_shape("m_hmg", fit=15.2)


def ags():  # АГС-30: широкий короткий ствол, круглый барабан с лентой, тренога
    barrel = union(rect(8.4, 4.4, 13.4, 7.0), rect(13.4, 3.6, 15.4, 7.8))
    receiver = union(rect(3.4, 3.6, 8.6, 7.8), rect(1.2, 4.2, 3.4, 5.2), rect(1.2, 6.2, 3.4, 7.2))
    drum = minus(circle(3.6, 10.6, 2.9), circle(3.6, 10.6, 1.0))
    legs = union(line(9.4, 7.8, 6.4, 15.2, 1.6), line(9.4, 7.8, 13.6, 15.2, 1.6))
    return union(barrel, receiver, drum, legs)


def hab():  # спавн-бункер ФОБа (HAB): купол из мешков со входом — та же маска, что у значка HAB на карте
    return mask_shape("s_hab", fit=15.0)


def _group_badge():
    """Знак-заголовок ряда ролей: залитый шестиугольник во всю ячейку (значки ролей — контурные, этот — сплошной)."""
    return poly((8, 0.4), (15.2, 4.2), (15.2, 11.8), (8, 15.6), (0.8, 11.8), (0.8, 4.2))


def _star_points(cx, cy, n, r_out, r_in, start=-90):
    pts = []
    for i in range(2 * n):
        a = math.radians(start + 180.0 * i / n)
        r = r_out if i % 2 == 0 else r_in
        pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
    return pts


def group_command():  # группа «Командование и поддержка»: знак с прорезью-звездой
    return minus(_group_badge(), poly(*_star_points(8, 8.4, 5, 5.0, 2.1)))


def group_direct():  # группа «Прямой бой»: знак с прорезью — двойной шеврон вверх
    def chev(y):
        return poly((8, y), (12.4, y + 4), (12.4, y + 6), (8, y + 2.2), (3.6, y + 6), (3.6, y + 4))
    return minus(_group_badge(), union(chev(3.2), chev(7.6)))


def group_fire():  # группа «Огневая поддержка»: знак с прорезью — разрыв (восьмилучевой)
    return minus(_group_badge(), poly(*_star_points(8, 8, 8, 5.4, 2.4, start=-90)))


def group_specialist():  # группа «Специалисты»: знак с прорезью — молния
    bolt = poly((9.8, 2.6), (4.4, 9), (7.6, 9), (6.2, 13.6), (11.6, 7), (8.4, 7))
    return minus(_group_badge(), bolt)


ICONS = [
    spawn_main(), spawn_rally(), spawn_fob(), lock(), clock(), map_icon(), squad(), chat(),
    rules(), team(), ticket(), deploy(), person(), backpack(), compass(), target(),
    wall(), wire(), shield(), gun(), crate(), radio(), marker(), path(),
    edit(), plus(), minus_icon(), star(), grid(), layers(), trash(), vehicle(),
    mouse(True), mouse(False), hammer(), ammo(), shovel(), wrench(), flag_icon(), eye(),
    mortar(), atgm(), reb(), reb_mini(), bunker(), embrasure(), wall_wire(), wall_1x1(),
    wall_2x2(), wall_3x3(), vehicle_station(), uav(), artillery(), cas(), m2(), ags(),
    group_command(), group_direct(), group_fire(), group_specialist(), flag_enemy(), hab(),
]
COLS, ROWS = 8, 8


def atlas():
    px = K.blank(COLS * CELL, ROWS * CELL)
    for i, shape in enumerate(ICONS):
        cell = K.rasterize(shape)
        ox, oy = (i % COLS) * CELL, (i // COLS) * CELL
        for y in range(CELL):
            for x in range(CELL):
                px[oy + y][ox + x] = cell[y][x]
    return px


def main():
    os.makedirs(OUT, exist_ok=True)
    px = atlas()
    path_out = os.path.join(OUT, "icons.png")
    K.write_png(path_out, COLS * CELL, ROWS * CELL, px)
    print(f"OK icons.png {COLS * CELL}x{ROWS * CELL} -> {os.path.relpath(path_out, BASE)}")
    assert (ROWS - 1) * COLS < len(ICONS) <= COLS * ROWS, len(ICONS)
    for i in range(len(ICONS)):
        ox, oy = (i % COLS) * CELL, (i // COLS) * CELL
        filled = sum(1 for y in range(CELL) for x in range(CELL) if px[oy + y][ox + x][3] >= 128)
        assert CELL * CELL // 20 < filled < CELL * CELL * 11 // 12, f"иконка {i}: {filled} px"
    print("OK icons:", len(ICONS))


if __name__ == "__main__":
    main()
