"""Постройки степи с ярами («Крутой Яр»): ветряк, водяная мельница, шлюз дамбы, дробилка мелового карьера,
курган с памятником, полевой стан, кошара.

Канон как в buildings.py: вход — юг (z растёт), y=0 — пол, земля вокруг — y=-1. На ветряк и дробилку можно
залезть: в ветряке стремянки по валу до галереи, в дробилке — винтовая лестница до верхней площадки.
"""

from __future__ import annotations

import math

from .buildings import _door, _gable_roof, _ladder, _slab, _stair, spiral
from .struct import Room, Struct


def _wood(rng):
    w = rng.choice(["spruce", "dark_oak", "oak", "spruce"])
    return w, f"{w}_planks", f"{w}_log"


# ======================================================================
# Ветряк: шатровая деревянная мельница, 3 яруса, галерея вокруг верхнего, крылья на северной стороне
# ======================================================================
def windmill(pal, rng) -> Struct:
    W, D = 19, 15
    s = Struct(pal, W, D, 27, -1)
    s.found_state = "cobblestone"
    wood, planks, log = _wood(rng)
    X0, Z0, X1, Z1 = 6, 5, 12, 11
    cx, cz = X0 + 3, Z0 + 3
    s.fill(X0, 0, Z0, X1, 0, Z1, "cobblestone")
    s.found[Z0 : Z1 + 1, X0 : X1 + 1] = True
    # нижние ярусы: стены 7x7, углы — брёвна
    for y in range(1, 8):
        for x in range(X0, X1 + 1):
            for z in (Z0, Z1):
                s.set(x, y, z, planks)
        for z in range(Z0, Z1 + 1):
            for x in (X0, X1):
                s.set(x, y, z, planks)
        for (x, z) in ((X0, Z0), (X1, Z0), (X0, Z1), (X1, Z1)):
            s.set(x, y, z, f"{log}[axis=y]")
    s.fill(X0 + 1, 1, Z0 + 1, X1 - 1, 7, Z1 - 1, "air")
    s.fill(X0 + 1, 4, Z0 + 1, X1 - 1, 4, Z1 - 1, planks)  # пол второго яруса
    # пол третьего яруса с галереей по кругу
    s.fill(X0 - 1, 8, Z0 - 1, X1 + 1, 8, Z1 + 1, planks)
    for x in range(X0 - 1, X1 + 2):
        for z in (Z0 - 1, Z1 + 1):
            s.set(x, 9, z, f"{wood}_fence")
    for z in range(Z0 - 1, Z1 + 2):
        for x in (X0 - 1, X1 + 1):
            s.set(x, 9, z, f"{wood}_fence")
    # верхний ярус 5x5
    for y in range(9, 12):
        for x in range(X0 + 1, X1):
            for z in (Z0 + 1, Z1 - 1):
                s.set(x, y, z, planks)
        for z in range(Z0 + 1, Z1):
            for x in (X0 + 1, X1 - 1):
                s.set(x, y, z, planks)
    s.fill(X0 + 2, 9, Z0 + 2, X1 - 2, 11, Z1 - 2, "air")
    roof = {"stairs": f"{wood}_stairs", "block": planks, "slab": f"{wood}_slab"}
    _gable_roof(s, X0 + 1, Z0 + 1, X1 - 1, Z1 - 1, 12, roof, along_x=False, overhang=1)
    # вал по центру от пола до крыши, стремянки на нём
    for y in range(1, 13):
        s.set(cx, y, cz, f"{log}[axis=y]")
    for y in range(1, 5):
        s.set(cx - 1, y, cz, _ladder("west"))
    for y in range(5, 9):
        s.set(cx, y, cz + 1, _ladder("south"))
    # дверь снизу и выход на галерею с верхнего яруса
    _door(s, cx, 1, Z1, "south", wood=wood)
    s.set(cx, 0, Z1 + 1, "cobblestone")
    s.found[Z1 + 1, cx] = True
    s.meta.doors.append((cx, 0, Z1, "south"))
    _door(s, cx, 9, Z1 - 1, "south", wood=wood)
    # окна
    for y in (2, 6):
        for x in (X0 + 1, X1 - 1):
            s.set(x, y, Z0, "glass_pane")
            s.set(x, y, Z1, "glass_pane") if x != cx else None
        for z in (Z0 + 2, Z1 - 2):
            s.set(X0, y, z, "glass_pane")
            s.set(X1, y, z, "glass_pane")
    for (x, z) in ((X0 + 1, cz), (X1 - 1, cz)):
        s.set(x, 10, z, "glass_pane")
    # мука и жернова
    s.set(X0 + 1, 1, Z0 + 1, "barrel[facing=up,open=false]")
    s.set(X0 + 1, 1, Z0 + 2, "barrel[facing=up,open=false]")
    s.set(X1 - 1, 1, Z0 + 1, "hay_block[axis=y]")
    s.set(X1 - 1, 5, Z0 + 1, _slab("smooth_stone_slab"))
    s.set(X0 + 1, 5, Z1 - 1, "doomsday_decoration:woodencrate[facing=north]")
    s.set(X1 - 1, 5, Z1 - 1, "doomsday_decoration:carton[facing=north]")
    s.meta.rooms.append(Room(X0 + 1, Z0 + 1, X1 - 1, Z1 - 1, 0, "storage"))
    s.meta.rooms.append(Room(X0 + 1, Z0 + 1, X1 - 1, Z1 - 1, 4, "storage"))
    s.meta.rooms.append(Room(X0 + 2, Z0 + 2, X1 - 2, Z1 - 2, 8, "attic"))
    # ось и крылья (плоскость z = Z0 - 2, ступица на y=11)
    hy = 11
    for z in range(Z0 - 2, Z0 + 2):
        s.set(cx, hy, z, f"{log}[axis=z]")
    sail = rng.choice(["white_wool", "white_wool", "light_gray_wool"])
    zs = Z0 - 2
    for i in range(1, 9):
        s.set(cx + i, hy, zs, f"{log}[axis=x]")
        s.set(cx - i, hy, zs, f"{log}[axis=x]")
        s.set(cx, hy + i, zs, f"{log}[axis=y]")
        s.set(cx, hy - i, zs, f"{log}[axis=y]")
        if i >= 3:
            for k in (1, 2):
                st = sail if k == 1 or i % 2 else f"{wood}_fence"
                s.set(cx + i, hy + k, zs, st)
                s.set(cx - i, hy - k, zs, st)
                s.set(cx - k, hy + i, zs, st)
                s.set(cx + k, hy - i, zs, st)
    s.meta.tags.add("windmill")
    return s


# ======================================================================
# Водяная мельница: сруб на каменном цоколе у ручья, колесо на восточной стене, чердак со стремянкой
# ======================================================================
def watermill(pal, rng) -> Struct:
    L, D = 11, 9
    s = Struct(pal, L + 12, D + 6, 18, -3)
    s.found_state = "cobblestone"
    wood, planks, log = _wood(rng)
    X0, Z0 = 2, 3
    X1, Z1 = X0 + L - 1, Z0 + D - 1
    s.fill(X0, 0, Z0, X1, 0, Z1, "cobblestone")
    s.found[Z0 : Z1 + 1, X0 : X1 + 1] = True
    for y in range(1, 9):
        for x in range(X0, X1 + 1):
            for z in (Z0, Z1):
                s.set(x, y, z, f"{log}[axis=x]" if y < 5 else planks)
        for z in range(Z0, Z1 + 1):
            for x in (X0, X1):
                s.set(x, y, z, f"{log}[axis=z]" if y < 5 else planks)
    s.fill(X0 + 1, 1, Z0 + 1, X1 - 1, 8, Z1 - 1, "air")
    s.fill(X0 + 1, 4, Z0 + 1, X1 - 1, 4, Z1 - 1, planks)
    roof = {"stairs": "dark_oak_stairs", "block": "dark_oak_planks", "slab": "dark_oak_slab"}
    _gable_roof(s, X0, Z0, X1, Z1, 9, roof, along_x=True, overhang=1)
    cx = (X0 + X1) // 2
    _door(s, cx, 1, Z1, "south", wood=wood)
    s.set(cx, 0, Z1 + 1, "cobblestone")
    s.found[Z1 + 1, cx] = True
    s.meta.doors.append((cx, 0, Z1, "south"))
    _door(s, X0, 1, Z0 + 2, "west", wood=wood)
    s.set(X0 - 1, 0, Z0 + 2, "cobblestone")
    s.found[Z0 + 2, X0 - 1] = True
    for x in range(X0 + 2, X1 - 1, 3):
        s.set(x, 2, Z0, "glass_pane")
        s.set(x, 6, Z0, "glass_pane")
        s.set(x, 6, Z1, "glass_pane")
    # стремянка на чердак у северной стены
    lx = X1 - 2
    for y in range(1, 5):
        s.set(lx, y, Z0 + 1, _ladder("south"))
    # жернова, мешки
    s.fill(X0 + 2, 1, Z0 + 3, X0 + 3, 1, Z0 + 4, "smooth_stone")
    s.set(X0 + 2, 2, Z0 + 3, _slab("smooth_stone_slab"))
    s.set(X1 - 1, 1, Z1 - 1, "barrel[facing=up,open=false]")
    s.set(X1 - 2, 1, Z1 - 1, "barrel[facing=up,open=false]")
    s.set(X0 + 1, 5, Z1 - 1, "hay_block[axis=y]")
    s.set(X0 + 2, 5, Z1 - 1, "doomsday_decoration:woodencrate[facing=north]")
    s.meta.rooms.append(Room(X0 + 1, Z0 + 1, X1 - 1, Z1 - 1, 0, "workshop"))
    s.meta.rooms.append(Room(X0 + 1, Z0 + 2, X1 - 1, Z1 - 1, 4, "attic"))
    # колесо: плоскость x = X1 + 3, центр y = 2, радиус 4; вал сквозь стену
    wx, wy, wz = X1 + 3, 2, (Z0 + Z1) // 2
    for x in range(X1 + 1, wx + 1):
        s.set(x, wy, wz, f"{log}[axis=x]")
    R = 4
    for z in range(wz - R - 1, wz + R + 2):
        for y in range(wy - R - 1, wy + R + 2):
            d = math.hypot(z - wz, y - wy)
            if R - 0.6 <= d <= R + 0.4:
                s.set(wx, y, z, planks)
            elif d < R - 0.6 and (z == wz or y == wy):
                s.set(wx, y, z, f"{log}[axis=z]" if y == wy else f"{log}[axis=y]")
    for y in range(wy - R - 1, wy + R + 2):
        for z in range(wz - R - 1, wz + R + 2):
            d = math.hypot(z - wz, y - wy)
            if R - 0.6 <= d <= R + 0.4 and (y + z) % 3 == 0:
                s.set(wx + 1, y, z, f"{wood}_trapdoor[facing=east,half=bottom,open=true,powered=false,waterlogged=false]")
    s.meta.tags.add("watermill")
    return s


# ======================================================================
# Шлюз на гребне дамбы: кирпичная будка, ворота шлюза с цепями, перила
# ======================================================================
def sluice(pal, rng) -> Struct:
    s = Struct(pal, 11, 11, 10, -1)
    s.found_state = "stone_bricks"
    X0, Z0, X1, Z1 = 3, 3, 7, 7
    wall = rng.choice(["bricks", "white_terracotta", "light_gray_concrete"])
    s.fill(X0, 0, Z0, X1, 4, Z1, wall)
    s.fill(X0 + 1, 1, Z0 + 1, X1 - 1, 3, Z1 - 1, "air")
    s.fill(X0 + 1, 0, Z0 + 1, X1 - 1, 0, Z1 - 1, "polished_andesite")
    s.found[Z0 : Z1 + 1, X0 : X1 + 1] = True
    s.fill(X0 - 1, 5, Z0 - 1, X1 + 1, 5, Z1 + 1, _slab("smooth_stone_slab"))
    _door(s, (X0 + X1) // 2, 1, Z1, "south", wood="spruce")
    s.meta.doors.append(((X0 + X1) // 2, 0, Z1, "south"))
    for z in (Z0 + 2,):
        s.set(X0, 2, z, "glass_pane")
        s.set(X1, 2, z, "glass_pane")
    s.set((X0 + X1) // 2, 2, Z0, "glass_pane")
    s.set(X0 + 1, 1, Z0 + 1, "doomsday_decoration:generator[facing=south]")
    s.set(X1 - 1, 1, Z0 + 1, "doomsday_decoration:metalcabinet[facing=south]")
    s.set(X1 - 1, 1, Z1 - 1, "lever[face=wall,facing=west,powered=false]")
    s.meta.rooms.append(Room(X0 + 1, Z0 + 1, X1 - 1, Z1 - 1, 0, "workshop"))
    # ворота шлюза к северу (сторона ставка): стойки, цепи
    for x in (X0, X1):
        for y in range(0, 7):
            s.set(x, y, 0, "stone_bricks")
        s.found[0, x] = True
    for x in range(X0 + 1, X1):
        s.set(x, 6, 0, "stone_bricks")
        s.set(x, 5, 0, "chain[axis=y,waterlogged=false]")
        s.set(x, 4, 0, "iron_trapdoor[facing=south,half=top,open=false,powered=false,waterlogged=false]")
    return s


# ======================================================================
# Дробилка мелового карьера: каркасная башня 8x8 с винтовой лестницей, площадка наверху, наклонный транспортёр
# ======================================================================
def crusher(pal, rng) -> Struct:
    H = 20
    s = Struct(pal, 30, 12, H + 6, -1)
    s.found_state = "stone_bricks"
    X0, Z0 = 2, 2
    X1, Z1 = X0 + 7, Z0 + 7
    col = rng.choice(["gray_concrete", "light_gray_concrete", "cyan_terracotta"])
    clad = "waxed_weathered_cut_copper"
    s.fill(X0, 0, Z0, X1, 0, Z1, "smooth_stone")
    s.found[Z0 : Z1 + 1, X0 : X1 + 1] = True
    for (x, z) in ((X0, Z0), (X1, Z0), (X0, Z1), (X1, Z1)):
        s.fill(x, 1, z, x, H, z, col)
    # обшивка верхней половины, низ — открытый каркас с бункером
    for y in range(9, H):
        for x in range(X0 + 1, X1):
            for z in (Z0, Z1):
                s.set(x, y, z, clad if (x + y) % 5 else "glass_pane")
        for z in range(Z0 + 1, Z1):
            for x in (X0, X1):
                s.set(x, y, z, clad if (z + y) % 5 else "glass_pane")
    for y in (8, 14):
        s.fill(X0, y, Z0, X1, y, Z1, col)
    shx, shz = X0 + 1, Z0 + 1
    at = spiral(s, shx, shz, 0, H - 1, step="stone_brick_stairs", core=col)
    floors = []
    for y in sorted(at):
        x, z = at[y]
        if y in (8, 14):
            floors.append((y, x, z))
    top = max(at)
    for (y, x, z) in floors:
        for zz in range(Z0 + 1, Z1):
            for xx in range(X0 + 1, X1):
                if shx <= xx <= shx + 3 and shz <= zz <= shz + 3:
                    continue
                s.set(xx, y, zz, "spruce_planks" if y < top else "polished_andesite")
        s.meta.rooms.append(Room(X0 + 5, Z0 + 1, X1 - 1, Z1 - 1, y, "workshop"))
    # выход на крышу-площадку: верх шахты открыт, площадка с перилами
    s.fill(X0, H, Z0, X1, H, Z1, col)
    for yy in (top - 2, top - 1, top):
        x, z = at[yy]
        s.set(x, H, z, "air")
    s.meta.rooms.append(Room(X0 + 5, Z0 + 1, X1 - 1, Z1 - 1, H, "attic"))
    for xx in range(X0, X1 + 1):
        for zz in (Z0, Z1):
            s.set(xx, H + 1, zz, "iron_bars")
    for zz in range(Z0, Z1 + 1):
        for xx in (X0, X1):
            s.set(xx, H + 1, zz, "iron_bars")
    # вход снизу
    for y in (1, 2):
        s.set(X0 + 5, y, Z1, "air")
    s.meta.doors.append((X0 + 5, 0, Z1, "south"))
    s.meta.rooms.append(Room(X0 + 5, Z0 + 1, X1 - 1, Z1 - 1, 0, "workshop"))
    # бункер под башней
    s.fill(X0 + 5, 4, Z0 + 2, X1 - 1, 6, Z0 + 4, "iron_block")
    # транспортёр: от отметки y=12 на восток вниз до земли, на опорах
    zc = (Z0 + Z1) // 2
    x = X1 + 1
    for i in range(s.w):
        x = X1 + 1 + i
        y = 12 - i // 2
        if y < 3 or x >= s.w - 3:
            break
        s.set(x, y, zc, _slab("smooth_stone_slab", "top"))
        s.set(x, y, zc - 1, "iron_bars")
        s.set(x, y, zc + 1, "iron_bars")
        if i % 5 == 2:
            s.fill(x, 0, zc, x, y - 1, zc, "iron_bars")
            s.found[zc, x] = True
    # куча мела в конце транспортёра
    ex = min(x + 1, s.w - 3)
    for dz in range(-2, 3):
        for dx in range(-2, 3):
            hh = 3 - max(abs(dx), abs(dz))
            for yy in range(0, hh):
                s.set(ex + dx, yy, zc + dz, "calcite")
    s.meta.tags.add("crusher")
    return s


# ======================================================================
# Курган: на макушке каменная баба и обелиск, вокруг — старые окопы (их копает Builder.trench)
# ======================================================================
def kurgan_top(pal, rng) -> Struct:
    s = Struct(pal, 9, 9, 8, -1)
    s.found_state = "cobblestone"
    c = 4
    # обелиск
    s.fill(c - 1, 0, c - 1, c + 1, 0, c + 1, "polished_andesite")
    s.found[c - 1 : c + 2, c - 1 : c + 2] = True
    for y in range(1, 6):
        s.set(c, y, c, "smooth_quartz" if y < 5 else "quartz_pillar[axis=y]")
    s.set(c, 6, c, "red_terracotta")
    s.set(c, 1, c + 1, "flower_pot")
    # каменные бабы
    for (x, z) in ((1, 1), (7, 6)):
        s.set(x, 0, z, "cobblestone")
        s.set(x, 1, z, "mossy_cobblestone")
        s.set(x, 2, z, "chiseled_stone_bricks")
        s.found[z, x] = True
    return s


def field_camp(pal, rng) -> Struct:
    """Полевой стан: навес на столбах, вагончик-бытовка, бочки с соляркой, будка."""
    s = Struct(pal, 22, 14, 8, -1)
    s.found_state = "cobblestone"
    # навес
    for x in range(1, 14, 4):
        for z in (1, 8):
            s.fill(x, 0, z, x, 3, z, "spruce_fence")
    s.fill(0, 4, 0, 14, 4, 9, _slab("waxed_weathered_cut_copper_slab"))
    for x in range(2, 13, 3):
        s.set(x, 0, 4, rng.choice(["hay_block[axis=x]", "barrel[facing=up,open=false]",
                                   "doomsday_decoration:oildrum[facing=north]"]))
    # бытовка
    X0, Z0, X1, Z1 = 15, 2, 20, 10
    s.fill(X0, 0, Z0, X1, 3, Z1, "light_blue_terracotta")
    s.fill(X0 + 1, 1, Z0 + 1, X1 - 1, 2, Z1 - 1, "air")
    s.fill(X0 + 1, 0, Z0 + 1, X1 - 1, 0, Z1 - 1, "spruce_planks")
    s.fill(X0, 4, Z0, X1, 4, Z1, _slab("smooth_stone_slab"))
    s.found[Z0 : Z1 + 1, X0 : X1 + 1] = True
    _door(s, X0, 1, Z0 + 2, "west", wood="spruce")
    s.meta.doors.append((X0, 0, Z0 + 2, "west"))
    s.set(X1, 2, Z0 + 5, "glass_pane")
    s.set(X0, 2, Z1 - 2, "glass_pane")
    s.set(X1 - 1, 1, Z0 + 1, "doomsday_decoration:table[facing=north]")
    s.set(X1 - 1, 1, Z0 + 2, "doomsday_decoration:chair[facing=north]")
    s.set(X0 + 1, 1, Z1 - 1, "doomsday_decoration:metalcabinet[facing=north]")
    s.meta.rooms.append(Room(X0 + 1, Z0 + 1, X1 - 1, Z1 - 1, 0, "office"))
    return s


def kosara(pal, rng) -> Struct:
    """Кошара (овчарня): длинный низкий саманный сарай с загоном из жердей."""
    L, D = 30, 10
    s = Struct(pal, L + 4, D + 14, 9, -1)
    s.found_state = "cobblestone"
    X0, Z0 = 2, 2
    X1, Z1 = X0 + L - 1, Z0 + D - 1
    wall = rng.choice(["packed_mud", "calcite", "white_terracotta"])
    s.fill(X0, 0, Z0, X1, 3, Z1, wall)
    s.fill(X0 + 1, 1, Z0 + 1, X1 - 1, 3, Z1 - 1, "air")
    s.fill(X0 + 1, 0, Z0 + 1, X1 - 1, 0, Z1 - 1, "coarse_dirt")
    s.found[Z0 : Z1 + 1, X0 : X1 + 1] = True
    zm = (Z0 + Z1) // 2
    for z in (zm - 1, zm, zm + 1):
        for y in (1, 2):
            s.set(X0, y, z, "air")
            s.set(X1, y, z, "air")
    for x in range(X0 + 4, X1 - 2, 6):
        for y in (1, 2):
            s.set(x, y, Z1, "air")
        s.set(x + 2, 2, Z0, "glass_pane")
    for x in range(X0 + 3, X1 - 1, 5):
        s.set(x, 1, Z0 + 1, "hay_block[axis=y]")
    s.meta.rooms.append(Room(X0 + 1, zm - 1, X1 - 1, zm + 1, 0, "storage"))
    roof = {"stairs": "polished_andesite_stairs", "block": "polished_andesite", "slab": "polished_andesite_slab"}
    _gable_roof(s, X0, Z0, X1, Z1, 4, roof, along_x=True, overhang=1)
    # загон к югу
    for x in range(X0, X1 + 1):
        if x % 7 != 3:
            s.set(x, 0, Z1 + 11, "spruce_fence")
    for z in range(Z1 + 1, Z1 + 12):
        s.set(X0, 0, z, "spruce_fence")
        s.set(X1, 0, z, "spruce_fence")
    s.meta.doors.append((X0, 0, zm, "west"))
    return s
