"""Здания райцентра: кирпичная трёхэтажка с подъездами и квартирами, котельная с трубой, навесы (автостанция,
заправка), рынок с павильонами, нефтебаза, стадион, лесопилка.

Канон как в buildings: фасад/вход — юг (z растёт), y=0 — пол первого этажа, земля вокруг — y=-1.
В каждую комнату можно войти и из неё выйти (walk.check_struct); на крыши — люки со стремянкой.
"""

from __future__ import annotations

import math

from . import deco
from .buildings import FH, _door, _flat_roof, _ladder, _slab, _stair, chimney
from .furnish import furnish
from .houses import pick_mats
from .struct import Room, Struct

APT_W = 7  # ширина квартиры (внутри)
STAIR_W = 4  # лестничная клетка: марш 2 + площадка 2
SEC_W = APT_W + 1 + STAIR_W + 1 + APT_W  # секция-подъезд без общих стен
DEPTH = 11  # глубина дома (со стенами)


def apartments(pal, rng, theme, entrances=3, floors=3, war=0.0) -> Struct:
    """Трёхэтажка «хрущёвка»: подъезды в ряд, в каждом — лестница маршами на все этажи и по квартире слева и
    справа на этаже (комната к фасаду, кухня и спальня во двор). Вход в подъезд — с юга, на крышу — люк."""
    m = pick_mats(rng, theme, "kirpich2")
    wall = rng.choice(["bricks", "bricks", "white_terracotta", "light_gray_terracotta", "yellow_terracotta"])
    trim = rng.choice(["smooth_stone", "polished_andesite", "stone_bricks"])
    inner = rng.choice(["white_terracotta", "calcite", "smooth_quartz"])
    m.update({"wall": wall, "trim": trim, "inner": inner,
              "floor": rng.choice(["oak_planks", "spruce_planks", "polished_andesite"])})
    P = 3
    W = entrances * SEC_W + (entrances - 1) + 2  # стены секций общие по 1, торцы
    D = DEPTH
    top = floors * FH
    s = Struct(pal, W + 2 * P, D + 2 * P + 2, top + 6, -1)
    s.found_state = "stone_bricks"
    X0, Z0 = P, P
    X1, Z1 = X0 + W - 1, Z0 + D - 1
    s.fill(X0, 0, Z0, X1, top, Z1, wall)
    for f in range(floors):
        b = f * FH
        s.fill(X0 + 1, b + 1, Z0 + 1, X1 - 1, b + 3, Z1 - 1, "air")
        s.fill(X0 + 1, b, Z0 + 1, X1 - 1, b, Z1 - 1, m["floor"])
        for x in range(X0, X1 + 1):
            s.set(x, b, Z0, trim)
            s.set(x, b, Z1, trim)
    for (x, z) in ((X0, Z0), (X1, Z0), (X0, Z1), (X1, Z1)):
        s.fill(x, 0, z, x, top, z, trim)
    keep = set()
    stairs = []
    for e in range(entrances):
        ex0 = X0 + 1 + e * (SEC_W + 1)  # первая внутренняя клетка секции
        wa0, wa1 = ex0, ex0 + APT_W - 1  # западная квартира
        sx0 = wa1 + 2  # лестничная клетка: марш sx0..sx0+1, площадка sx0+2..sx0+3
        ea0, ea1 = sx0 + STAIR_W + 1, sx0 + STAIR_W + APT_W  # восточная квартира
        stairs.append(sx0)
        for x in range(sx0, sx0 + STAIR_W):
            for z in range(Z0 + 1, Z1):
                keep.add((x, z))
        for f in range(floors):
            b = f * FH
            # стены клетки и стена между секциями
            for x in (sx0 - 1, sx0 + STAIR_W):
                s.fill(x, b + 1, Z0 + 1, x, b + 3, Z1 - 1, inner)
            if e < entrances - 1:
                s.fill(ea1 + 1, b + 1, Z0 + 1, ea1 + 1, b + 3, Z1 - 1, wall)
            for (a0, a1, door_x, facing) in ((wa0, wa1, sx0 - 1, "west"), (ea0, ea1, sx0 + STAIR_W, "east")):
                # перегородки: комната к фасаду (юг), кухня и спальня во двор
                pz = Z0 + 4
                mid = (a0 + a1) // 2
                s.fill(a0, b + 1, pz, a1, b + 3, pz, inner)
                s.fill(mid, b + 1, Z0 + 1, mid, b + 3, pz - 1, inner)
                for (dx, role) in ((a0 + 1, "kitchen"), (a1 - 1, "bedroom")):
                    s.set(dx, b + 1, pz, "air")
                    s.set(dx, b + 2, pz, "air")
                # входная дверь квартиры — у клетки перед маршем (на верхних этажах там пол)
                dz = Z1 - 1
                _door(s, door_x, b + 1, dz, facing, wood=m["wood"])
                s.meta.rooms.append(Room(a0, pz + 1, a1, Z1 - 1, b, "living"))
                k0, k1 = (a0, mid - 1) if facing == "west" else (mid + 1, a1)
                b0, b1 = (mid + 1, a1) if facing == "west" else (a0, mid - 1)
                s.meta.rooms.append(Room(k0, Z0 + 1, k1, pz - 1, b, "kitchen"))
                s.meta.rooms.append(Room(b0, Z0 + 1, b1, pz - 1, b, "bedroom"))
                for z in (dz - 1, dz, dz + 1):
                    keep.add((door_x - 1 if facing == "west" else door_x + 1, z))
            s.meta.rooms.append(Room(sx0 + 2, Z0 + 1, sx0 + 3, Z1 - 1, b, "empty"))
        # марши: вдоль x = sx0, sx0+1, с юга на север, по 4 ступени на этаж. Перед первой ступенью — клетка
        # площадки (Z1-1): на марш заходят с низкой стороны, а не сбоку на висящую ступень
        for f in range(floors - 1):
            b = f * FH
            for i in range(4):
                for dx in (0, 1):
                    s.set(sx0 + dx, b + 1 + i, Z1 - 2 - i, _stair("stone_brick_stairs", "north"))
            for dz in (1, 2, 3):
                for dx in (0, 1):
                    s.set(sx0 + dx, b + FH, Z1 - 1 - dz, "air")
            # перила вдоль проёма; над первой ступенью следующего марша не нужны — она на уровне пола
            last = f == floors - 2
            for dz in ((1, 2, 3) if last else (2, 3)):
                s.set(sx0 + 2, b + FH + 1, Z1 - 1 - dz, "iron_bars")
        # вход в подъезд: двойная дверь на площадку, крыльцо с козырьком
        _door(s, sx0 + 2, 1, Z1, "south", wood=m["wood"], hinge="left")
        _door(s, sx0 + 3, 1, Z1, "south", wood=m["wood"], hinge="right")
        s.meta.doors.append((sx0 + 2, 0, Z1, "south"))
        for x in range(sx0 + 1, sx0 + 5):
            # ступень крыльца: пол подъезда на блок выше земли — заходят без прыжка
            s.set(x, 0, Z1 + 1, _stair("stone_brick_stairs", "north"))
            s.set(x, 4, Z1 + 1, _slab("smooth_stone_slab", "top"))
        s.found[Z1 + 1, sx0 + 1 : sx0 + 5] = True
        # окно клетки между этажами
        for f in range(floors):
            s.set(sx0 + 2, f * FH + 3, Z1, "glass_pane")
            s.set(sx0 + 3, f * FH + 3, Z1, "glass_pane")
        # люк на крышу над площадкой верхнего этажа
        b = (floors - 1) * FH
        for y in range(b + 1, top):
            s.set(sx0 + 3, y, Z0 + 1, _ladder("south"))
        s.set(sx0 + 3, top, Z0 + 1,
              "spruce_trapdoor[facing=south,half=top,open=true,powered=false,waterlogged=false]")
        # окна квартир: фасад и двор
        for f in range(floors):
            b = f * FH
            for (a0, a1) in ((wa0, wa1), (ea0, ea1)):
                for x in (a0 + 1, a0 + 2, a1 - 2, a1 - 1):
                    s.set(x, b + 2, Z1, "glass_pane")
                    s.set(x, b + 2, Z0, "glass_pane")
                if rng.random() < 0.6:  # балкон
                    bx = a0 + 2
                    s.set(bx, b + 1, Z1, "air") if f > 0 else None
                    if f > 0:
                        s.set(bx, b + 2, Z1, "air")
                        s.set(bx + 1, b + 1, Z1, "glass_pane")
                        for x in range(bx - 1, bx + 3):
                            s.set(x, b, Z1 + 1, _slab("smooth_stone_slab", "top"))
                            s.set(x, b + 1, Z1 + 2, "iron_bars")
                        s.set(bx - 1, b + 1, Z1 + 1, "iron_bars")
                        s.set(bx + 2, b + 1, Z1 + 1, "iron_bars")
                        s.meta.rooms.append(Room(bx, Z1 + 1, bx + 1, Z1 + 1, b, "empty"))
    # окна торцов
    for f in range(floors):
        b = f * FH
        for z in (Z0 + 2, Z1 - 3):
            s.set(X0, b + 2, z, "glass_pane")
            s.set(X1, b + 2, z, "glass_pane")
    # двери ещё раз (окна могли перекрыть)
    for sx0 in stairs:
        _door(s, sx0 + 2, 1, Z1, "south", wood=m["wood"], hinge="left")
        _door(s, sx0 + 3, 1, Z1, "south", wood=m["wood"], hinge="right")
    _flat_roof(s, X0, Z0, X1, Z1, top, rng.choice(["gray_concrete", "polished_andesite", "smooth_stone"]),
               "stone_brick_wall" if wall != "bricks" else "brick_wall")
    for sx0 in stairs:
        s.set(sx0 + 3, top, Z0 + 1,
              "spruce_trapdoor[facing=south,half=top,open=true,powered=false,waterlogged=false]")
    for room in s.meta.rooms:
        if room.role != "empty":
            furnish(s, room, room.role, rng, m, reserved=keep, war=war)
    s.found[Z0 : Z1 + 1, X0 : X1 + 1] = True
    s.meta.kind = "apartments"
    s.meta.floors = floors
    s.meta.tags.add("apartments")
    return s


def boiler_house(pal, rng) -> Struct:
    """Котельная: кирпичный цех с котлами и труба со скобами (ориентир)."""
    W, D, H = 14, 10, 6
    s = Struct(pal, W + 10, D + 6, 30, -1)
    s.found_state = "bricks"
    X0, Z0 = 2, 2
    X1, Z1 = X0 + W - 1, Z0 + D - 1
    s.fill(X0, 0, Z0, X1, H, Z1, "bricks")
    s.fill(X0 + 1, 1, Z0 + 1, X1 - 1, H - 1, Z1 - 1, "air")
    s.fill(X0 + 1, 0, Z0 + 1, X1 - 1, 0, Z1 - 1, "smooth_stone")
    for x in range(X0 + 2, X1 - 1, 3):
        for y in (2, 3, 4):
            s.set(x, y, Z1, "glass_pane")
            s.set(x, y, Z0, "glass_pane")
    # котлы
    for x in (X0 + 3, X0 + 8):
        s.fill(x, 1, Z0 + 2, x + 2, 3, Z0 + 4, "iron_block")
        s.set(x + 1, 4, Z0 + 3, "doomsday_decoration:oildrum[facing=north]")
    _door(s, X0 + W // 2, 1, Z1, "south", hinge="left")
    _door(s, X0 + W // 2 + 1, 1, Z1, "south", hinge="right")
    s.meta.doors.append((X0 + W // 2, 0, Z1, "south"))
    s.meta.rooms.append(Room(X0 + 1, Z0 + 5, X1 - 1, Z1 - 1, 0, "workshop"))
    _flat_roof(s, X0, Z0, X1, Z1, H, "gray_concrete", "brick_wall")
    s.found[Z0 : Z1 + 1, X0 : X1 + 1] = True
    chimney(s, X1 + 4, Z0 + 4, 0, 26)
    return s


def canopy(pal, rng, L=18, W=9, H=5, kind="bus") -> Struct:
    """Навес на столбах: платформа автостанции (скамейки) или заправка (колонки)."""
    s = Struct(pal, L + 2, W + 2, H + 2, -1)
    X0, Z0, X1, Z1 = 1, 1, L, W
    s.fill(X0, 0, Z0, X1, 0, Z1, "smooth_stone" if kind == "bus" else "gray_concrete")
    s.found[Z0 : Z1 + 1, X0 : X1 + 1] = True
    for x in range(X0, X1 + 1, 5):
        for z in (Z0, Z1):
            s.fill(x, 1, z, x, H - 1, z, "iron_bars" if kind == "fuel" else "stone_brick_wall")
    s.fill(X0, H, Z0, X1, H, Z1, _slab("smooth_stone_slab", "bottom"))
    for x in range(X0, X1 + 1):
        s.set(x, H, Z0, "white_concrete" if kind == "fuel" else "light_gray_concrete")
        s.set(x, H, Z1, "red_concrete" if kind == "fuel" else "light_gray_concrete")
    if kind == "bus":
        for x in range(X0 + 2, X1 - 1, 4):
            s.set(x, 1, Z0 + 1, "doomsday_decoration:parkbenches[facing=south]")
        s.set(X0 + 1, 1, Z1 - 1, "doomsday_decoration:bus_stop_board[facing=south]")
    else:
        for x in range(X0 + 3, X1 - 2, 5):
            s.set(x, 1, (Z0 + Z1) // 2, "doomsday_decoration:gastank[facing=south]")
            s.set(x, 2, (Z0 + Z1) // 2, "doomsday_decoration:gastank[facing=south]")
    for x in range(X0 + 1, X1, 5):
        s.set(x, H - 1, (Z0 + Z1) // 2, "lantern[hanging=true,waterlogged=false]")
    return s


def market(pal, rng, cols=4, rows=3) -> Struct:
    """Рынок: ряды павильонов с цветными навесами и прилавками, проходы между рядами."""
    sw, sd, gap = 5, 4, 3
    W = cols * sw + (cols + 1) * gap
    D = rows * sd + (rows + 1) * gap
    s = Struct(pal, W, D, 6, -1)
    s.fill(0, -1, 0, W - 1, -1, D - 1, "gray_concrete_powder")
    awn = ["red_wool", "blue_wool", "yellow_wool", "green_wool", "white_wool", "orange_wool"]
    goods = ["barrel[facing=up,open=false]", "doomsday_decoration:woodencrate[facing=south]", "melon",
             "pumpkin", "hay_block", "doomsday_decoration:plasticbox[facing=south]"]
    for r in range(rows):
        for c in range(cols):
            x0 = gap + c * (sw + gap)
            z0 = gap + r * (sd + gap)
            col = rng.choice(awn)
            for (x, z) in ((x0, z0), (x0 + sw - 1, z0), (x0, z0 + sd - 1), (x0 + sw - 1, z0 + sd - 1)):
                s.fill(x, 0, z, x, 2, z, "spruce_fence")
            s.fill(x0, 3, z0, x0 + sw - 1, 3, z0 + sd - 1, col)
            # прилавок по южной стороне, задняя стенка — доски
            for x in range(x0 + 1, x0 + sw - 1):
                s.set(x, 0, z0 + sd - 1, "spruce_slab[type=top,waterlogged=false]")
                s.set(x, 0, z0, "spruce_planks")
                s.set(x, 1, z0, rng.choice(goods))
            s.meta.rooms.append(Room(x0 + 1, z0 + 1, x0 + sw - 2, z0 + sd - 2, -1, "empty"))
    s.meta.tags.add("market")
    return s


def oil_tanks(pal, rng, n=3) -> Struct:
    """Нефтебаза: цилиндрические баки с лестницей-скобами на крышу, обвалование, трубы."""
    R, H, gap = 5, 9, 4
    W = n * (2 * R + 1) + (n + 1) * gap
    D = 2 * R + 1 + 2 * gap
    s = Struct(pal, W, D, H + 3, -1)
    cz = D // 2
    for i in range(n):
        cx = gap + R + i * (2 * R + 1 + gap)
        col = rng.choice(["light_gray_concrete", "white_concrete", "iron_block"])
        for y in range(0, H):
            for z in range(cz - R, cz + R + 1):
                for x in range(cx - R, cx + R + 1):
                    d = math.hypot(x - cx, z - cz)
                    if d <= R + 0.3:
                        s.set(x, y, z, col if d > R - 0.8 or y == 0 else "air")
        for z in range(cz - R, cz + R + 1):
            for x in range(cx - R, cx + R + 1):
                if math.hypot(x - cx, z - cz) <= R + 0.3:
                    s.set(x, H, z, "smooth_stone_slab[type=bottom,waterlogged=false]")
                    s.found[z, x] = True
        # скобы на юге до крыши
        for y in range(0, H + 1):
            s.set(cx, y, cz + R + 1, _ladder("south"))
        s.set(cx, H + 1, cz + R + 1, "air")
        for x in range(cx - 1, cx + 2):
            s.set(x, H + 1, cz + R, "iron_bars")
    # обвалование — низкий вал по периметру
    for x in range(W):
        for z in (0, D - 1):
            s.set(x, 0, z, "coarse_dirt")
    for z in range(D):
        for x in (0, W - 1):
            s.set(x, 0, z, "coarse_dirt")
    s.set(W // 2, 0, D - 1, "air")
    return s


def stadium(pal, rng, L=48, W=30) -> Struct:
    """Стадион: травяное поле с воротами, беговая дорожка, трибуна ступенями с одной стороны."""
    s = Struct(pal, L + 2, W + 8, 7, -1)
    s.fill(0, -1, 0, L + 1, -1, W + 1, "red_terracotta")
    s.fill(3, -1, 3, L - 2, -1, W - 2, "grass_block")
    for z in range(3, W - 1):
        s.set(L // 2, -1, z, "white_concrete")
    for (x, d) in ((3, 1), (L - 2, -1)):
        for z in range(W // 2 - 3, W // 2 + 4):
            s.set(x, 2, z, "white_concrete")
        for z in (W // 2 - 3, W // 2 + 3):
            s.fill(x, 0, z, x, 1, z, "white_concrete")
    # трибуна: 4 ряда ступеней к северу от поля (z < 0 нет — ставим с юга: z = W+2 .. W+5)
    for i in range(4):
        for x in range(4, L - 3):
            s.set(x, i, W + 2 + i, _stair("stone_brick_stairs", "north"))
            for y in range(i):
                s.set(x, y, W + 2 + i, "stone_bricks")
    s.found[W + 2 : W + 6, 4 : L - 3] = True
    for x in range(1, L + 1, 4):
        s.set(x, 0, 0, "white_concrete")
    return s


def sawmill(pal, rng) -> Struct:
    """Лесопилка: открытый навес с пилорамой, штабеля брёвен и досок."""
    L, W = 22, 10
    s = Struct(pal, L + 16, W + 12, 8, -1)
    X0, Z0 = 2, 2
    X1, Z1 = X0 + L - 1, Z0 + W - 1
    s.fill(X0, 0, Z0, X1, 0, Z1, "spruce_planks")
    for x in range(X0, X1 + 1, 4):
        for z in (Z0, Z1):
            s.fill(x, 1, z, x, 4, z, "spruce_log")
    for x in range(X0 - 1, X1 + 2):
        for z in range(Z0 - 1, Z1 + 2):
            s.set(x, 5, z, "spruce_slab[type=bottom,waterlogged=false]")
    for x in range(X0 + 3, X1 - 3):
        s.set(x, 1, (Z0 + Z1) // 2, "spruce_slab[type=top,waterlogged=false]")
    s.set((X0 + X1) // 2, 2, (Z0 + Z1) // 2, "stonecutter[facing=north]")
    s.found[Z0 : Z1 + 1, X0 : X1 + 1] = True
    # штабеля
    for k in range(4):
        x0 = X1 + 3 + (k % 2) * 6
        z0 = Z0 + (k // 2) * 6
        log = rng.choice(["oak_log", "spruce_log", "birch_log"])
        for y in range(0, rng.randint(2, 4)):
            for z in range(z0, z0 + 4):
                s.fill(x0, y, z, x0 + 4, y, z, f"{log}[axis=x]")
        s.found[z0 : z0 + 4, x0 : x0 + 5] = True
    for k in range(3):
        x0 = X0 + k * 6
        s.fill(x0, 0, Z1 + 4, x0 + 4, 1, Z1 + 6, "stripped_oak_wood")
        s.found[Z1 + 4 : Z1 + 7, x0 : x0 + 5] = True
    return s
