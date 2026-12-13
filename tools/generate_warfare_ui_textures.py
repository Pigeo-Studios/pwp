#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Атлас значков игрового UI pwp-warfare (WarfareIcon): СОБИРАЕТСЯ ИЗ КАРТИНОК, не рисуется кодом.

Источники — tools/icon_src/warfare/NN_<имя>.png (NN = порядковый номер, имя = WarfareIcon в нижнем регистре):
белый силуэт с альфой, вырезан из листа генератора картинок (docs/ui-mocks/icons/regen/out/01.png,
порядок — 01_names_warfare_1.txt) скриптом tools/slice_icon_grid.py. Сборка (tools/icon_atlas_lib.py):
силуэт вписывается в рамку CELL - 2*MARGIN с одинаковым отступом, качественное уменьшение (Lanczos по
премультиплицированной альфе) и лёгкая подрезка порога альфы, чтобы на 32 px край не мылился.
Цвет значка задаётся при рисовании через shader color (WarfareIcon / WDraw.icon) — RGB здесь белый.

Выход: pwp-game/src/main/resources/assets/pwpwarfare/textures/gui/ui/icons.png  (256x256, 8x8 ячеек по 32)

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
  61 HAB (спавн-бункер ФОБа)

Новый значок — в конец списка NAMES (+ файл NN_<имя>.png в tools/icon_src/warfare и константа в WarfareIcon).
Геометрические помощники ниже (line/ellipse/arc/rot/mask_shape/mortar) оставлены ради generate_map_icons.py и
generate_kit_icons.py (силуэты меток карты) — на сам атлас они не влияют.

Запуск: py -3 tools/generate_warfare_ui_textures.py
"""
import importlib.util
import math
import os
import sys

import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
BASE = os.path.dirname(HERE)
_spec = importlib.util.spec_from_file_location("pwp_ui_tex", os.path.join(HERE, "generate_ui_textures.py"))
K = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(K)
_lspec = importlib.util.spec_from_file_location("pwp_icon_lib", os.path.join(HERE, "icon_atlas_lib.py"))
L = importlib.util.module_from_spec(_lspec)
_lspec.loader.exec_module(L)

rect, circle, ring, poly, union, minus = K.rect, K.circle, K.ring, K.poly, K.union, K.minus
CELL = K.CELL
MARGIN = 2  # отступ силуэта от края ячейки (текселей) — одинаковый у всех
SRC = os.path.join(HERE, "icon_src", "warfare")
OUT = os.path.join(BASE, "pwp-game", "src", "main", "resources", "assets", "pwpwarfare", "textures", "gui", "ui")

NAMES = (
    "spawn_main spawn_rally spawn_fob lock clock map squad chat "
    "rules team ticket deploy person backpack compass target "
    "wall wire shield gun crate radio marker path "
    "edit plus minus star grid layers trash vehicle "
    "mouse_left mouse_right hammer ammo shovel wrench flag eye "
    "mortar atgm reb reb_mini bunker embrasure wall_wire wall_1x1 "
    "wall_2x2 wall_3x3 vehicle_station uav artillery cas m2 ags "
    "group_command group_direct group_fire group_specialist flag_enemy hab"
).split()
COLS, ROWS = 8, 8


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


# Силуэты из масок меток карты (tools/icon_src/*.pgm). Маска — P5 256x256, значения 0/85/170/255 = пусто / корпус / тёмная линия / светлая деталь.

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


def mortar():  # миномёт — силуэт метки карты (для generate_map_icons.py)
    return mask_shape("m_mortar")


def source_path(i):
    return os.path.join(SRC, f"{i + 1:02d}_{NAMES[i]}.png")


def atlas():
    """Атлас COLS*CELL x ROWS*CELL: RGBA uint8, белый RGB + альфа."""
    px = np.zeros((ROWS * CELL, COLS * CELL, 4), dtype=np.uint8)
    for i in range(len(NAMES)):
        cell = L.white(L.fit_to_cell(L.load_src(source_path(i)), CELL, MARGIN))
        ox, oy = (i % COLS) * CELL, (i // COLS) * CELL
        px[oy:oy + CELL, ox:ox + CELL] = cell
    return px


def main():
    missing = [source_path(i) for i in range(len(NAMES)) if not os.path.exists(source_path(i))]
    if missing:
        sys.exit("нет источников: " + ", ".join(os.path.relpath(m, BASE) for m in missing))
    os.makedirs(OUT, exist_ok=True)
    px = atlas()
    path_out = os.path.join(OUT, "icons.png")
    K.write_png(path_out, COLS * CELL, ROWS * CELL, [[tuple(int(v) for v in p) for p in row] for row in px])
    print(f"OK icons.png {COLS * CELL}x{ROWS * CELL} -> {os.path.relpath(path_out, BASE)}")
    assert (ROWS - 1) * COLS < len(NAMES) <= COLS * ROWS, len(NAMES)
    for i in range(len(NAMES)):
        ox, oy = (i % COLS) * CELL, (i // COLS) * CELL
        a = px[oy:oy + CELL, ox:ox + CELL, 3]
        filled = int((a >= 128).sum())
        assert CELL * CELL // 20 < filled < CELL * CELL * 11 // 12, f"иконка {i} {NAMES[i]}: {filled} px"
        assert a[0].max() == 0 and a[-1].max() == 0 and a[:, 0].max() == 0 and a[:, -1].max() == 0, \
            f"иконка {NAMES[i]} касается края ячейки"
    print("OK icons:", len(NAMES))


if __name__ == "__main__":
    main()
