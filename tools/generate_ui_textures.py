#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Процедурный генератор текстур UI-кита pwp-core-client (чистый Python: zlib + struct).

Все текстуры МОНОХРОМНЫЕ (белый/чёрный + альфа): цвет задаёт PWPTheme через
GuiGraphics.setColor (shader color), поэтому палитра меняется без перегенерации.
Результат детерминирован (фиксированный seed) — повторный запуск даёт те же байты.

Выход: pwp-core/src/main/resources/assets/pwp_core_client/textures/gui/ui/
  noise.png      64x64  — тайл шума (белые/чёрные точки низкой альфы), рисуется повтором
  scanlines.png  64x64  — тайл скан-лайнов (каждая 2-я строка чёрная, низкая альфа)
  frame.png      32x32  — 9-slice рамка (угол 6): 1px линия + уголки-скобы; центр пустой
  shadow.png     32x32  — 9-slice мягкая тень (угол 12), края однородны вдоль длины
  icons.png      256x192 — атлас иконок 32x32 (8x6), белые силуэты под shader color

Иконки атласа — НЕ рисуются кодом: собираются из белых силуэтов tools/icon_src/ui/NN_<имя>.png (картинки
владельца, ChatGPT), вписанных в ячейку CELL=32 с одинаковым отступом и уменьшенных с ресемплингом
(tools/icon_atlas_lib.py). Векторные примитивы ниже (rect/circle/poly/rasterize...) остались для
generate_kit_icons/map_icons/clan_emblems.

Раскладка атласа (индекс = col + row*8) — ДОЛЖНА совпадать с ui/UIIcon.java:
  0 PLAY  1 PROFILE  2 SETTINGS  3 QUIT  4 SINGLEPLAYER  5 WARNING  6 BACK  7 REPLAY
  8 DIRECT_COMBAT  9 FIRE_SUPPORT  10 SPECIALIST  11 SUPPORT  12 INFO  13 CHECK  14 CLOSE  15 SERVER
  16 KEYBOARD  17 MODS  18 SLIDERS  19 CHAT  20 BUG  21 COIN  22 STAR  23 MAP
  24 NEWS  25 SHIELD  26 SHAPE_CIRCLE  27 SHAPE_DIAMOND  28 SHAPE_SQUARE  29 SUN  30 SUNSET  31 MOON
  32 RAIN  33 STORM  34 FOG  35 VEHICLE

Виньетка текстурой НЕ делается: при nearest-фильтрации GUI растянутая виньетка даёт
ступени — она рисуется градиентами (UIDraw.vignette).

Запуск: py -3 tools/generate_ui_textures.py
"""
import math
import os
import random
import struct
import zlib

BASE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(
    BASE, "pwp-core", "src", "main", "resources", "assets", "pwp_core_client", "textures", "gui", "ui"
)

UNIT = 16  # дизайн-сетка: все фигуры заданы в координатах 0..16
CELL = 32  # тексели ячейки атласа (PWPTheme.Textures.ICON_CELL / WTheme.ICON_CELL)
SUPERSAMPLE = 6  # 6x6 сэмплов на тексель


# ---------------------------------------------------------------- PNG

def write_png(path, w, h, pixels):
    """pixels: список строк, каждая — список (r, g, b, a)."""
    raw = bytearray()
    for row in pixels:
        raw.append(0)  # filter: none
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


def blank(w, h):
    return [[(0, 0, 0, 0) for _ in range(w)] for _ in range(h)]


# ---------------------------------------------------------------- тайлы

def noise():
    rnd = random.Random(0x5057)  # "PW"
    px = blank(64, 64)
    for y in range(64):
        for x in range(64):
            v = rnd.random()
            if v < 0.5:
                px[y][x] = (255, 255, 255, rnd.randint(0, 26))
            else:
                px[y][x] = (0, 0, 0, rnd.randint(0, 34))
    return px


def scanlines():
    px = blank(64, 64)
    for y in range(0, 64, 2):
        for x in range(64):
            px[y][x] = (0, 0, 0, 255)  # итоговая альфа — из PWPTheme (shader color)
    return px


def frame():
    """32x32, угол 6. Линия 1px (альфа 110) + уголки-скобы длиной 6 (альфа 255)."""
    size, corner = 32, 6
    px = blank(size, size)
    line = (255, 255, 255, 110)
    bracket = (255, 255, 255, 255)
    for i in range(size):
        for (x, y) in ((i, 0), (i, size - 1), (0, i), (size - 1, i)):
            px[y][x] = line
    for i in range(corner):
        for (x, y) in (
            (i, 0), (0, i),
            (size - 1 - i, 0), (size - 1, i),
            (i, size - 1), (0, size - 1 - i),
            (size - 1 - i, size - 1), (size - 1, size - 1 - i),
        ):
            px[y][x] = bracket
    return px


def shadow():
    """32x32, угол 12: тень прямоугольника (внутренняя область 12..20) с мягким спадом."""
    size, corner = 32, 12
    px = blank(size, size)
    lo, hi = corner, size - corner
    for y in range(size):
        for x in range(size):
            cx = x + 0.5
            cy = y + 0.5
            dx = max(lo - cx, 0, cx - hi)
            dy = max(lo - cy, 0, cy - hi)
            d = math.hypot(dx, dy)
            t = max(0.0, 1.0 - d / corner)
            a = int(round(255 * (t ** 2.2)))
            px[y][x] = (0, 0, 0, a)
    return px


# ---------------------------------------------------------------- иконки (векторно -> пиксели)

def poly_inside(pts, x, y):
    inside = False
    n = len(pts)
    for i in range(n):
        x1, y1 = pts[i]
        x2, y2 = pts[(i + 1) % n]
        if (y1 > y) != (y2 > y):
            xi = x1 + (y - y1) * (x2 - x1) / (y2 - y1)
            if x < xi:
                inside = not inside
    return inside


def rect(x0, y0, x1, y1):
    return lambda x, y: x0 <= x < x1 and y0 <= y < y1


def circle(cx, cy, r):
    return lambda x, y: (x - cx) ** 2 + (y - cy) ** 2 <= r * r


def ring(cx, cy, r0, r1):
    return lambda x, y: r0 * r0 <= (x - cx) ** 2 + (y - cy) ** 2 <= r1 * r1


def poly(*pts):
    return lambda x, y: poly_inside(pts, x, y)


def union(*fs):
    return lambda x, y: any(f(x, y) for f in fs)


def minus(a, *bs):
    return lambda x, y: a(x, y) and not any(b(x, y) for b in bs)


# Атлас иконок собирается из картинок tools/icon_src/ui/NN_<имя>.png (белый силуэт 256x256 с альфой, исходники —
# docs/ui-mocks/site/v2/gen/icons), НЕ рисуется кодом. Порядок = UIIcon; новый значок — в конец списка и файлом.
ICON_NAMES = (
    "play profile settings quit singleplayer warning back replay "
    "direct_combat fire_support specialist support info check close server "
    "keyboard mods sliders chat bug coin star map "
    "news shield shape_circle shape_diamond shape_square sun sunset moon "
    "rain storm fog vehicle"
).split()
ICON_MARGIN = 2  # отступ силуэта от края ячейки, текселей — одинаковый у всех
ICON_SRC = os.path.join(os.path.dirname(os.path.abspath(__file__)), "icon_src", "ui")


def coverage_alpha(cov):
    """Покрытие 0..1 -> альфа: узкая мягкая кромка (19..81% покрытия), остальное — чисто 0 или 255."""
    a = (cov - 0.5) * 1.6 + 0.5
    return int(round(255 * max(0.0, min(1.0, a))))


def rasterize(shape, cell=CELL, color=(255, 255, 255)):
    """Фигура в координатах дизайн-сетки UNIT -> ячейка cell x cell (альфа по покрытию)."""
    px = blank(cell, cell)
    n = SUPERSAMPLE
    k = UNIT / cell
    for y in range(cell):
        for x in range(cell):
            hits = 0
            for sy in range(n):
                for sx in range(n):
                    if shape((x + (sx + 0.5) / n) * k, (y + (sy + 0.5) / n) * k):
                        hits += 1
            a = coverage_alpha(hits / (n * n))
            if a:
                px[y][x] = (color[0], color[1], color[2], a)
    return px


def icons():
    """Атлас 8x6 ячеек из icon_src/ui (Pillow + numpy, tools/icon_atlas_lib.py): белый RGB + альфа."""
    import importlib.util

    spec = importlib.util.spec_from_file_location(
        "pwp_icon_lib", os.path.join(os.path.dirname(os.path.abspath(__file__)), "icon_atlas_lib.py"))
    lib = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(lib)
    cols, rows = 8, 6
    px = blank(cols * CELL, rows * CELL)
    for i, name in enumerate(ICON_NAMES):
        cell = lib.white(lib.fit_to_cell(lib.load_src(os.path.join(ICON_SRC, f"{i + 1:02d}_{name}.png")), CELL, ICON_MARGIN))
        ox, oy = (i % cols) * CELL, (i // cols) * CELL
        for y in range(CELL):
            for x in range(CELL):
                px[oy + y][ox + x] = tuple(int(v) for v in cell[y][x])
    return px


def main():
    os.makedirs(OUT, exist_ok=True)
    outputs = {
        "noise.png": (64, 64, noise()),
        "scanlines.png": (64, 64, scanlines()),
        "frame.png": (32, 32, frame()),
        "shadow.png": (32, 32, shadow()),
        "icons.png": (8 * CELL, 6 * CELL, icons()),
    }
    for name, (w, h, px) in outputs.items():
        path = os.path.join(OUT, name)
        write_png(path, w, h, px)
        print(f"OK {name} {w}x{h} -> {os.path.relpath(path, BASE)}")
    # контроль: каждая иконка не пустая и не залита целиком
    atlas = outputs["icons.png"][2]
    for i in range(len(ICON_NAMES)):
        ox, oy = (i % 8) * CELL, (i // 8) * CELL
        filled = sum(1 for y in range(CELL) for x in range(CELL) if atlas[oy + y][ox + x][3] >= 128)
        assert CELL * CELL // 12 < filled < CELL * CELL * 11 // 12, f"иконка {i}: {filled} px"
    print("OK icons:", len(ICON_NAMES))


if __name__ == "__main__":
    main()
