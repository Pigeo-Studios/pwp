#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Генератор значков нашивок PWP (этап 8 беты) — свои пиксельные PNG 16x16, чистый Python (zlib + struct).

Каждая нашивка — «шеврон» со скруглёнными углами: тёмный контур, металлическая кайма (бронза — первая ступень,
серебро — вторая, золото — особые), фон и символ поверх. Символы нарисованы здесь ASCII-сеткой — никаких чужих
ассетов. Медицинский знак — белый крест на ЗЕЛЁНОМ (красный крест на белом — охраняемая эмблема, не используем).

Список значков ДОЛЖЕН совпадать с CosmeticRules.PATCH_ICONS (тест CosmeticRulesTest.assetsAndLangExist).
Результат детерминирован — повторный запуск даёт те же байты.

Выход: pwp-core/src/main/resources/assets/pwp_cosmetics/textures/patch/<id>.png
Запуск: py -3 tools/generate_patch_icons.py
"""
import os
import struct
import zlib

BASE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(BASE, "pwp-core", "src", "main", "resources", "assets", "pwp_cosmetics", "textures", "patch")

SIZE = 16

METAL = {
    "bronze": ((0xB8, 0x74, 0x3C), (0x7A, 0x48, 0x22)),
    "silver": ((0xD8, 0xDE, 0xE4), (0x8C, 0x96, 0xA0)),
    "gold": ((0xF2, 0xC6, 0x3A), (0xA6, 0x7C, 0x14)),
    # вороная сталь — скрытые и особые
    "steel": ((0x6E, 0x7A, 0x86), (0x2E, 0x36, 0x40)),
}
OUTLINE = (0x14, 0x16, 0x18)

# символы 12x12 внутри каймы; '.' — фон, остальное — из палитры значка
SYMBOLS = {
    "cross": [
        "............",
        "............",
        ".....ww.....",
        ".....ww.....",
        ".....ww.....",
        "..wwwwwwww..",
        "..wwwwwwww..",
        ".....ww.....",
        ".....ww.....",
        ".....ww.....",
        "............",
        "............",
    ],
    "crate": [
        "............",
        "............",
        "..bbbbbbbb..",
        "..bddbbddb..",
        "..bbdbbdbb..",
        "..bbbddbbb..",
        "..bbbddbbb..",
        "..bbdbbdbb..",
        "..bddbbddb..",
        "..bbbbbbbb..",
        "............",
        "............",
    ],
    "chevron2": [
        "............",
        "............",
        "....yyyy....",
        "...yy..yy...",
        "..yy....yy..",
        ".yy......yy.",
        "....yyyy....",
        "...yy..yy...",
        "..yy....yy..",
        ".yy......yy.",
        "............",
        "............",
    ],
    "chevron3": [
        "............",
        "....yyyy....",
        "...yy..yy...",
        "..yy....yy..",
        "....yyyy....",
        "...yy..yy...",
        "..yy....yy..",
        "....yyyy....",
        "...yy..yy...",
        "..yy....yy..",
        "............",
        "............",
    ],
    "shield": [
        "............",
        "..wwwwwwww..",
        "..wbbbbbbw..",
        "..wbbwwbbw..",
        "..wbbwwbbw..",
        "..wwwwwwww..",
        "..wbbwwbbw..",
        "...wbwwbw...",
        "...wbwwbw...",
        "....wwww....",
        ".....ww.....",
        "............",
    ],
    "star": [
        "............",
        ".....yy.....",
        ".....yy.....",
        "....yyyy....",
        "yyyyyyyyyyyy",
        ".yyyyyyyyyy.",
        "..yyyyyyyy..",
        "...yyyyyy...",
        "...yyyyyy...",
        "..yyy..yyy..",
        "..yy....yy..",
        "............",
    ],
    "flag": [
        "............",
        "..p.........",
        "..prrrrrr...",
        "..prrrrrrrr.",
        "..prrrrrrrr.",
        "..prrrrrrr..",
        "..prrrrrrr..",
        "..p...rrrr..",
        "..p.........",
        "..p.........",
        ".ppp........",
        "............",
    ],
    "beta": [
        "............",
        "....www.....",
        "...w...w....",
        "...w...w....",
        "...w..w.....",
        "...www......",
        "...w..ww....",
        "...w....w...",
        "...w....w...",
        "...wwwww....",
        "...w........",
        "...w........",
    ],
    "tree": [
        "............",
        ".....yy.....",
        ".....gg.....",
        "....gggg....",
        "...ggrggg...",
        "....gggg....",
        "...gggggg...",
        "..ggyggrgg..",
        "...gggggg...",
        ".gggggggggg.",
        ".....bb.....",
        ".....bb.....",
    ],
    "snowflake": [
        "............",
        ".....ww.....",
        "..w..ww..w..",
        "...w.ww.w...",
        "....wwww....",
        ".wwwwwwwwww.",
        ".wwwwwwwwww.",
        "....wwww....",
        "...w.ww.w...",
        "..w..ww..w..",
        ".....ww.....",
        "............",
    ],
    "gift": [
        "............",
        "...yy..yy...",
        "....yyyy....",
        ".rrrrryrrrr.",
        ".rrrrryrrrr.",
        ".yyyyyyyyyy.",
        ".rrrrryrrrr.",
        ".rrrrryrrrr.",
        ".rrrrryrrrr.",
        ".rrrrryrrrr.",
        ".rrrrryrrrr.",
        "............",
    ],
    "xstar": [
        ".....yy.....",
        ".....yy.....",
        ".....yy.....",
        "....yyyy....",
        ".yyyyyyyyyy.",
        "....yyyy....",
        ".....yy.....",
        ".....yy.....",
        ".....yy.....",
        ".....yy.....",
        ".....yy.....",
        "............",
    ],
    # контент-план косметики (docs/COSMETICS_CONTENT_PLAN.md §3): серии за командную игру, технику, стаж
    "chevron3star": [
        ".....yy.....",
        "....yyyy....",
        ".....yy.....",
        "....yyyy....",
        "...yy..yy...",
        "..yy....yy..",
        "....yyyy....",
        "...yy..yy...",
        "..yy....yy..",
        "....yyyy....",
        "...yy..yy...",
        "..yy....yy..",
    ],
    "tube": [
        "............",
        ".........ww.",
        "........www.",
        ".......sww..",
        "......ss....",
        ".....ss.....",
        "....ss......",
        "...sss......",
        "..ssks......",
        ".ss..k......",
        ".s..........",
        "............",
    ],
    "helo": [
        ".s........s.",
        "..s......s..",
        "...s.ww.s...",
        "....swws....",
        "....wwww....",
        "....swws....",
        "...s.ww.s...",
        "..s..ww..s..",
        ".s...ww...s.",
        ".....ww.....",
        ".....ww.....",
        "....wwww....",
    ],
    "shovel": [
        "....bbbb....",
        ".....bb.....",
        ".....bb.....",
        ".....bb.....",
        ".....bb.....",
        ".....bb.....",
        "...ssssss...",
        "...ssssss...",
        "...ssssss...",
        "...ssssss...",
        "....ssss....",
        ".....ss.....",
    ],
    "radio": [
        "..w......w..",
        ".w..w..w..w.",
        ".w.w....w.w.",
        ".w.w.ss.w.w.",
        ".w..w..w..w.",
        "..w..ss..w..",
        ".....ss.....",
        ".....ss.....",
        "....ssss....",
        "....s..s....",
        "...ss..ss...",
        "..sss..sss..",
    ],
    "backpack": [
        ".......pr...",
        ".......prr..",
        ".......p....",
        "...gggggg...",
        "..gggggggg..",
        "..gddddddg..",
        "..gggggggg..",
        "..gggwwggg..",
        "..gggwwggg..",
        "..gggggggg..",
        "..gggggggg..",
        "...gggggg...",
    ],
    "wall": [
        "............",
        ".ss.ss.ss.ss",
        ".ss.ss.ss.ss",
        ".sssssssssss",
        ".skssssksss.",
        ".sssssssssss",
        ".sssskssssk.",
        ".sssssssssss",
        ".skssssksss.",
        ".sssssssssss",
        ".sssssssssss",
        "............",
    ],
    "wheel": [
        "....kkkk....",
        "..kkkkkkkk..",
        ".kkk.ss.kkk.",
        ".kk.ssss.kk.",
        "kk.ss..ss.kk",
        "kk.s.ww.s.kk",
        "kk.s.ww.s.kk",
        "kk.ss..ss.kk",
        ".kk.ssss.kk.",
        ".kkk.ss.kkk.",
        "..kkkkkkkk..",
        "....kkkk....",
    ],
    "tank": [
        ".....ww.....",
        ".....ww.....",
        ".....ww.....",
        "..gggwwggg..",
        ".kggggggggk.",
        ".kggwwwwggk.",
        ".kggwwwwggk.",
        ".kggwwwwggk.",
        ".kggggggggk.",
        ".kggggggggk.",
        ".kggggggggk.",
        "..gggggggg..",
    ],
    "crosshair": [
        ".....ww.....",
        ".....ww.....",
        "...wwwwww...",
        "..w......w..",
        "..w......w..",
        "ww...rr...ww",
        "ww...rr...ww",
        "..w......w..",
        "..w......w..",
        "...wwwwww...",
        ".....ww.....",
        ".....ww.....",
    ],
    "bolt": [
        ".......yyy..",
        "......yyy...",
        ".....yyy....",
        "....yyy.....",
        "...yyyyyyy..",
        "..yyyyyyy...",
        ".....yyy....",
        "....yyy.....",
        "...yyy......",
        "..yyy.......",
        "..yy........",
        "..y.........",
    ],
    "calendar": [
        "............",
        "..w..w..w...",
        ".wwwwwwwwww.",
        ".wrrrrrrrrw.",
        ".wwwwwwwwww.",
        ".w........w.",
        ".w......g.w.",
        ".w.....g..w.",
        ".w.g..g...w.",
        ".w..gg....w.",
        ".w........w.",
        ".wwwwwwwwww.",
    ],
    "hourglass": [
        "..wwwwwwww..",
        "..w......w..",
        "...wyyyyw...",
        "....wyyw....",
        ".....ww.....",
        ".....ww.....",
        "....w..w....",
        "...w.yy.w...",
        "..w.yyyy.w..",
        "..wyyyyyyw..",
        "..wwwwwwww..",
        "............",
    ],
    "grid": [
        "............",
        ".ww..ww..ww.",
        ".ww..ww..ww.",
        "............",
        ".ww.yyyy.ww.",
        ".ww.yyyy.ww.",
        ".ww.yyyy.ww.",
        ".ww.yyyy.ww.",
        "............",
        ".ww..ww..ww.",
        ".ww..ww..ww.",
        "............",
    ],
    "dove": [
        "............",
        "......ww....",
        ".....www....",
        "....wwww....",
        ".wwwwwwwww..",
        "..wwwwwwwwy.",
        "...wwwwwww..",
        "....wwwww...",
        ".....www....",
        "....ww.w....",
        "...ww.......",
        "............",
    ],
}

INK = {
    "w": (0xF4, 0xF4, 0xF0),
    "b": (0x8A, 0x5A, 0x2E),
    "d": (0x4E, 0x30, 0x16),
    "y": (0xF2, 0xC6, 0x3A),
    "p": (0x6A, 0x5A, 0x48),
    "r": (0xC8, 0x3A, 0x2E),
    "g": (0x2E, 0x8A, 0x48),
    "s": (0xB4, 0xBC, 0xC4),
    "k": (0x1C, 0x20, 0x24),
}

# id → (кайма, фон, символ, переопределения цветов)
ICONS = {
    "medic_1": ("bronze", (0x2E, 0x7D, 0x46), "cross", {}),
    "medic_2": ("silver", (0x2E, 0x7D, 0x46), "cross", {}),
    "logi_1": ("bronze", (0x4B, 0x55, 0x2E), "crate", {}),
    "logi_2": ("silver", (0x4B, 0x55, 0x2E), "crate", {}),
    "lead_1": ("bronze", (0x2A, 0x34, 0x4A), "chevron2", {}),
    "lead_2": ("silver", (0x2A, 0x34, 0x4A), "chevron3", {"y": (0xE6, 0xEA, 0xEE)}),
    "shield": ("silver", (0x24, 0x2C, 0x38), "shield", {"b": (0x2F, 0x62, 0xB4)}),
    "star": ("gold", (0x1E, 0x24, 0x3A), "star", {}),
    "flag": ("silver", (0x3A, 0x46, 0x52), "flag", {"r": (0xE0, 0xA8, 0x30)}),
    "beta": ("gold", (0x4A, 0x2C, 0x6E), "beta", {}),
    # праздничные события: Новый год (docs/HOLIDAY_EVENTS_PLAN.md §5.1)
    "ny_tree": ("silver", (0x1C, 0x2C, 0x48), "tree", {"b": (0x6A, 0x44, 0x22)}),
    "ny_snowflake": ("silver", (0x2A, 0x52, 0x86), "snowflake", {}),
    "ny_gift": ("gold", (0x1E, 0x40, 0x2C), "gift", {}),
    "ny_star": ("gold", (0x10, 0x16, 0x34), "xstar", {}),
    # контент-план косметики §3: серии (бронза → серебро → золото)
    "medic_3": ("gold", (0x2E, 0x7D, 0x46), "cross", {}),
    "logi_3": ("gold", (0x4B, 0x55, 0x2E), "crate", {}),
    "lead_3": ("gold", (0x2A, 0x34, 0x4A), "chevron3star", {}),
    "at_1": ("bronze", (0x4A, 0x30, 0x26), "tube", {}),
    "at_2": ("silver", (0x4A, 0x30, 0x26), "tube", {}),
    "at_3": ("gold", (0x4A, 0x30, 0x26), "tube", {}),
    "aa_1": ("silver", (0x24, 0x3A, 0x5A), "helo", {}),
    "build_1": ("bronze", (0x3C, 0x34, 0x28), "shovel", {}),
    "build_2": ("silver", (0x3C, 0x34, 0x28), "shovel", {}),
    "build_3": ("gold", (0x3C, 0x34, 0x28), "shovel", {}),
    "fob_1": ("bronze", (0x24, 0x38, 0x34), "radio", {}),
    "fob_2": ("silver", (0x24, 0x38, 0x34), "radio", {}),
    "fob_3": ("gold", (0x24, 0x38, 0x34), "radio", {}),
    "rally_1": ("bronze", (0x2C, 0x30, 0x3C), "backpack", {}),
    "defend_1": ("bronze", (0x2A, 0x34, 0x4A), "wall", {}),
    "defend_2": ("silver", (0x2A, 0x34, 0x4A), "wall", {}),
    "defend_3": ("gold", (0x2A, 0x34, 0x4A), "wall", {}),
    "capture_1": ("bronze", (0x26, 0x30, 0x3A), "flag", {"r": (0x3C, 0x8C, 0xD8)}),
    "capture_2": ("silver", (0x26, 0x30, 0x3A), "flag", {"r": (0x3C, 0x8C, 0xD8)}),
    "capture_3": ("gold", (0x26, 0x30, 0x3A), "flag", {"r": (0x3C, 0x8C, 0xD8)}),
    "transport_1": ("bronze", (0x5A, 0x62, 0x4A), "wheel", {}),
    "transport_2": ("silver", (0x5A, 0x62, 0x4A), "wheel", {}),
    "crew_1": ("bronze", (0x4A, 0x44, 0x30), "tank", {}),
    "crew_2": ("silver", (0x4A, 0x44, 0x30), "tank", {}),
    "crew_3": ("gold", (0x4A, 0x44, 0x30), "tank", {}),
    "marks_1": ("silver", (0x20, 0x28, 0x24), "crosshair", {}),
    "streak_1": ("bronze", (0x2A, 0x22, 0x3E), "bolt", {}),
    "streak_2": ("silver", (0x2A, 0x22, 0x3E), "bolt", {}),
    "days_1": ("bronze", (0x24, 0x3A, 0x4A), "calendar", {}),
    "days_2": ("silver", (0x24, 0x3A, 0x4A), "calendar", {}),
    "days_3": ("gold", (0x24, 0x3A, 0x4A), "calendar", {}),
    "hours_1": ("silver", (0x3A, 0x2C, 0x24), "hourglass", {}),
    "hours_2": ("gold", (0x3A, 0x2C, 0x24), "hourglass", {}),
    "allroles": ("gold", (0x1E, 0x24, 0x3A), "grid", {}),
    "dove": ("steel", (0x2A, 0x3C, 0x52), "dove", {}),
}


def corner_cut(x, y, r):
    """Скруглённый угол: срезаем r пикселей лесенкой."""
    for cx, cy in ((0, 0), (SIZE - 1, 0), (0, SIZE - 1), (SIZE - 1, SIZE - 1)):
        dx = abs(x - cx)
        dy = abs(y - cy)
        if dx + dy < r:
            return True
    return False


def render(metal, bg, symbol, over):
    light, dark = METAL[metal]
    ink = dict(INK)
    ink.update(over)
    px = []
    for y in range(SIZE):
        row = []
        for x in range(SIZE):
            if corner_cut(x, y, 2):
                row.append((0, 0, 0, 0))
                continue
            edge = x == 0 or y == 0 or x == SIZE - 1 or y == SIZE - 1 or corner_cut(x, y, 3)
            if edge:
                row.append(OUTLINE + (255,))
                continue
            border = x == 1 or y == 1 or x == SIZE - 2 or y == SIZE - 2 or corner_cut(x, y, 4)
            if border:
                # свет сверху-слева, тень снизу-справа — «металл»
                row.append((light if x + y < SIZE else dark) + (255,))
                continue
            sx, sy = x - 2, y - 2
            ch = SYMBOLS[symbol][sy][sx] if 0 <= sx < 12 and 0 <= sy < 12 else "."
            row.append((ink[ch] if ch != "." else bg) + (255,))
        px.append(row)
    return px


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
    for sym in SYMBOLS.values():
        assert len(sym) == 12 and all(len(r) == 12 for r in sym), "символ не 12x12"
    for icon, (metal, bg, symbol, over) in ICONS.items():
        write_png(os.path.join(OUT, icon + ".png"), SIZE, SIZE, render(metal, bg, symbol, over))
        print("patch/" + icon + ".png")


if __name__ == "__main__":
    main()
