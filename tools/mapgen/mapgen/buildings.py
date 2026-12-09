"""Особые здания и ориентиры: школа, сельсовет, магазин, вокзал, церковь, элеватор, кирпичный завод с трубой,
водокачка, коровник, гаражи, кладбище, стройка с башенным краном, памятник, остановка.

Канон: фасад/вход — юг (z растёт), y=0 — пол первого этажа, земля вокруг — y=-1.
На высокие ориентиры можно залезть: колокольня — лестница, элеватор — винтовая лестница в башне,
труба и водокачка — скобы снаружи, кран — лестница в мачте до кабины и стрелы.
"""

from __future__ import annotations

import math

from . import deco
from .furnish import furnish
from .houses import pick_mats
from .struct import Room, Struct

FH = 4
OPP = {"north": "south", "south": "north", "east": "west", "west": "east"}


def _door(s, x, y, z, facing, wood="oak", hinge="left", open_=False):
    s.set(x, y, z, f"{wood}_door[facing={facing},half=lower,hinge={hinge},open={str(open_).lower()},powered=false]")
    s.set(x, y + 1, z, f"{wood}_door[facing={facing},half=upper,hinge={hinge},open={str(open_).lower()},powered=false]")


def _stair(name, facing, half="bottom"):
    return f"{name}[facing={facing},half={half},shape=straight,waterlogged=false]"


def _slab(name, t="bottom"):
    return f"{name}[type={t},waterlogged=false]"


def _ladder(facing):
    return f"ladder[facing={facing},waterlogged=false]"


def _flat_roof(s, x0, z0, x1, z1, y, mat, parapet, hatch=None):
    s.fill(x0, y, z0, x1, y, z1, mat)
    for x in range(x0, x1 + 1):
        for z in (z0, z1):
            s.set(x, y + 1, z, parapet)
    for z in range(z0, z1 + 1):
        for x in (x0, x1):
            s.set(x, y + 1, z, parapet)
    if hatch:
        hx, hz, facing = hatch
        s.set(hx, y, hz, f"spruce_trapdoor[facing={facing},half=top,open=true,powered=false,waterlogged=false]")


def _gable_roof(s, x0, z0, x1, z1, y, roof, along_x=True, overhang=1):
    """Двускатная крыша над прямоугольником стен; конёк вдоль x (along_x) или z."""
    st, blk = roof["stairs"], roof["block"]
    if along_x:
        a0, a1 = z0 - overhang, z1 + overhang
        b0, b1 = x0 - overhang, x1 + overhang
    else:
        a0, a1 = x0 - overhang, x1 + overhang
        b0, b1 = z0 - overhang, z1 + overhang
    n = (a1 - a0 + 1)
    for i in range((n + 1) // 2):
        lo, hi = a0 + i, a1 - i
        yy = y + i
        for b in range(b0, b1 + 1):
            if along_x:
                if lo == hi:
                    s.set(b, yy, lo, _slab(roof["slab"]))
                else:
                    s.set(b, yy, lo, _stair(st, "south"))
                    s.set(b, yy, hi, _stair(st, "north"))
            else:
                if lo == hi:
                    s.set(lo, yy, b, _slab(roof["slab"]))
                else:
                    s.set(lo, yy, b, _stair(st, "east"))
                    s.set(hi, yy, b, _stair(st, "west"))
        # фронтоны
        if lo < hi:
            for c in range(lo + 1, hi):
                if along_x:
                    for b in (x0, x1):
                        if s.get(b, yy, c) in (-1, 0):
                            s.set(b, yy, c, blk)
                else:
                    for b in (z0, z1):
                        if s.get(c, yy, b) in (-1, 0):
                            s.set(c, yy, b, blk)
    return y + (n + 1) // 2


def _windows_row(s, x0, x1, z, y, step=3, pane="glass_pane", w=2):
    x = x0 + 1
    while x + w - 1 <= x1 - 1:
        for i in range(w):
            s.set(x + i, y, z, pane)
            s.set(x + i, y + 1, z, pane)
        x += w + step - 1


def _windows_col(s, z0, z1, x, y, step=3, pane="glass_pane", w=2):
    z = z0 + 1
    while z + w - 1 <= z1 - 1:
        for i in range(w):
            s.set(x, y, z + i, pane)
            s.set(x, y + 1, z + i, pane)
        z += w + step - 1


# ======================================================================
# Общественное здание: коридор вдоль фасада, комнаты сзади, лестницы в торцах, плоская крыша с люком
# ======================================================================
def public(pal, rng, theme, kind: str, W: int, D: int, floors: int, war=0.0) -> Struct:
    roles = {"school": ["classroom"], "selsovet": ["office", "office", "storage", "hall"],
             "shop": ["shop"], "station": ["hall", "office", "storage"], "office": ["office", "storage"],
             "clinic": ["office", "storage", "bath"], "post": ["office", "storage", "hall"],
             "busstation": ["hall", "office", "shop"], "hospital": ["barracks", "office", "barracks", "bath", "storage"],
             "rayon": ["office", "office", "hall", "storage"]}[kind]
    m = pick_mats(rng, theme, "kirpich2")
    wall = {"school": rng.choice(["white_terracotta", "bricks", "light_gray_terracotta", "yellow_terracotta"]),
            "selsovet": rng.choice(["white_terracotta", "yellow_terracotta", "bricks"]),
            "shop": rng.choice(["white_terracotta", "light_blue_terracotta", "bricks", "polished_diorite"]),
            "station": rng.choice(["yellow_terracotta", "white_terracotta", "bricks"]),
            "office": rng.choice(["polished_andesite", "white_terracotta"]),
            "clinic": "white_terracotta",
            "post": rng.choice(["light_blue_terracotta", "white_terracotta"]),
            "busstation": rng.choice(["yellow_terracotta", "white_terracotta", "light_gray_terracotta"]),
            "hospital": rng.choice(["white_terracotta", "white_terracotta", "bricks"]),
            "rayon": rng.choice(["yellow_terracotta", "white_terracotta", "polished_diorite"])}[kind]
    trim = rng.choice(["smooth_quartz", "polished_andesite", "stone_bricks", "calcite"])
    m.update({"wall": wall, "trim": trim, "inner": rng.choice(["white_terracotta", "calcite", "smooth_quartz"]),
              "floor": rng.choice(["polished_andesite", "spruce_planks", "oak_planks", "smooth_stone"])})
    P = 3
    top = floors * FH
    s = Struct(pal, W + 2 * P, D + 2 * P, top + 6, -1)
    s.found_state = "stone_bricks"
    ox, oz = P, P
    X0, Z0, X1, Z1 = ox, oz, ox + W - 1, oz + D - 1
    # оболочка
    s.fill(X0, 0, Z0, X1, top, Z1, wall)
    for f in range(floors):
        b = f * FH
        s.fill(X0 + 1, b + 1, Z0 + 1, X1 - 1, b + 3, Z1 - 1, "air")
        s.fill(X0 + 1, b, Z0 + 1, X1 - 1, b, Z1 - 1, m["floor"])
        # пояс-карниз между этажами
        for x in range(X0, X1 + 1):
            s.set(x, b, Z0, trim)
            s.set(x, b, Z1, trim)
    # углы-пилястры
    for (x, z) in ((X0, Z0), (X1, Z0), (X0, Z1), (X1, Z1)):
        s.fill(x, 0, z, x, top, z, trim)
    # коридор (юг): z от Z1-3 до Z1-1; комнаты: Z0+1 .. Z1-5; лестничные клетки — торцы шириной 4
    cz0, cz1 = Z1 - 3, Z1 - 1
    sx0, sx1 = X0 + 1, X0 + 4  # западная лестница
    ex0, ex1 = X1 - 4, X1 - 1  # восточная
    rooms_x0, rooms_x1 = sx1 + 2, ex0 - 2
    for f in range(floors):
        b = f * FH
        # стена коридора
        s.fill(X0 + 1, b + 1, cz0 - 1, X1 - 1, b + 3, cz0 - 1, m["inner"])
        # стены лестничных клеток
        s.fill(sx1 + 1, b + 1, Z0 + 1, sx1 + 1, b + 3, cz0 - 1, m["inner"])
        s.fill(ex0 - 1, b + 1, Z0 + 1, ex0 - 1, b + 3, cz0 - 1, m["inner"])
        # лестничные клетки открыты в коридор
        for x in range(sx0, sx1 + 1):
            s.set(x, b + 1, cz0 - 1, "air")
            s.set(x, b + 2, cz0 - 1, "air")
        for x in range(ex0, ex1 + 1):
            s.set(x, b + 1, cz0 - 1, "air")
            s.set(x, b + 2, cz0 - 1, "air")
        # комнаты
        span = rooms_x1 - rooms_x0 + 1
        nrooms = max(1, span // rng.choice([7, 8, 9])) if kind != "shop" else 1
        if kind == "shop":
            # магазин — один зал до фасада: снести стену коридора
            s.fill(rooms_x0, b + 1, cz0 - 1, rooms_x1, b + 3, cz0 - 1, "air")
        widths = [span // nrooms] * nrooms
        for i in range(span - sum(widths)):
            widths[i] += 1
        x = rooms_x0
        for i, wdt in enumerate(widths):
            rx0, rx1 = x, x + wdt - 1 - (1 if i < nrooms - 1 else 0)
            if i < nrooms - 1:
                s.fill(rx1 + 1, b + 1, Z0 + 1, rx1 + 1, b + 3, cz0 - 2, m["inner"])
            # дверь в коридор
            if kind != "shop":
                dx = rng.randint(rx0 + 1, max(rx0 + 1, rx1 - 1))
                if rng.random() < 0.6:
                    _door(s, dx, b + 1, cz0 - 1, "south", wood=m["wood"])
                else:
                    s.set(dx, b + 1, cz0 - 1, "air")
                    s.set(dx, b + 2, cz0 - 1, "air")
            role = roles[(i + f) % len(roles)]
            zz1 = cz0 - 2 if kind != "shop" else cz1
            if rx1 >= rx0:  # узкое здание: между лестничными клетками комнате места нет
                s.meta.rooms.append(Room(rx0, Z0 + 1, rx1, zz1, b, role))
            x += wdt
        if kind == "shop":
            s.meta.rooms.append(Room(sx0, cz0, sx1, cz1, b, "hall"))
        elif ex0 - 2 >= sx1 + 2:
            s.meta.rooms.append(Room(sx1 + 2, cz0, ex0 - 2, cz1, b, "hall"))
    # лестницы: марш вдоль торцевой стены (x = sx0, sx0+1), с юга на север
    for (lx0, side) in ((sx0, "w"), (ex1 - 1, "e")):
        for f in range(floors - 1):
            b = f * FH
            for i in range(4):
                for dx in (0, 1):
                    s.set(lx0 + dx, b + 1 + i, cz1 - 1 - i, _stair("stone_brick_stairs" if m["floor"] != "spruce_planks"
                                                                   else "spruce_stairs", "north"))
                    for yy in range(b + 2 + i, b + 5 + i):
                        if yy == b + FH and i < 3:
                            s.set(lx0 + dx, yy, cz1 - 1 - i, "air")
                        elif yy > b + FH and i < 3 and yy <= b + FH + 2:
                            pass
            # проём над маршем (3 клетки) и перила наверху
            for dz in (0, 1, 2):
                for dx in (0, 1):
                    s.set(lx0 + dx, b + FH, cz1 - dz, "air")
            rail_x = lx0 + 2 if side == "w" else lx0 - 1
            # проём над маршем: открыта только клетка у торца (cz1), над остальными — ступени следующего марша,
            # на них заходят с площадки; перила — над открытой клеткой, на верхнем этаже — вдоль всего проёма
            for dz in ((0, 1, 2) if f == floors - 2 else (0,)):
                s.set(rail_x, b + FH + 1, cz1 - dz, "iron_bars")
            for dx in (0, 1):
                s.set(lx0 + dx, b + FH + 1, cz1 + 0, "iron_bars") if False else None
    # двери наружу: главный вход посередине фасада (двойная), торцевые выходы
    mx = (X0 + X1) // 2
    _door(s, mx, 1, Z1, "south", wood=m["wood"], hinge="left")
    _door(s, mx + 1, 1, Z1, "south", wood=m["wood"], hinge="right")
    s.meta.doors.append((mx, 0, Z1, "south"))
    s.set(X0, 1, cz0 + 1, "air"); s.set(X0, 2, cz0 + 1, "air")
    s.set(X1, 1, cz0 + 1, "air"); s.set(X1, 2, cz0 + 1, "air")
    _door(s, X0, 1, cz0 + 1, "west", wood=m["wood"])
    _door(s, X1, 1, cz0 + 1, "east", wood=m["wood"])
    # крыльцо с козырьком
    for x in range(mx - 2, mx + 4):
        s.set(x, 0, Z1 + 1, "stone_bricks")
        s.set(x, 0, Z1 + 2, _stair("stone_brick_stairs", "south") if x not in (mx - 2, mx + 3) else "stone_bricks")
        s.set(x, 4, Z1 + 1, _slab("smooth_stone_slab", "top"))
        s.set(x, 4, Z1 + 2, _slab("smooth_stone_slab", "top"))
    for x in (mx - 2, mx + 3):
        for y in (1, 2, 3):
            s.set(x, y, Z1 + 2, "stone_brick_wall")
    s.found[Z1 + 1 : Z1 + 3, mx - 2 : mx + 4] = True
    # окна
    for f in range(floors):
        b = f * FH
        _windows_row(s, X0, X1, Z1, b + 2 if kind != "shop" else b + 1, step=2, w=2)
        _windows_row(s, rooms_x0 - 1, rooms_x1 + 1, Z0, b + 2, step=2, w=2)
        _windows_col(s, Z0, Z1, X0, b + 2, step=4, w=2)
        _windows_col(s, Z0, Z1, X1, b + 2, step=4, w=2)
    # витрины магазина
    if kind == "shop":
        for x in range(X0 + 2, X1 - 1):
            if s.get(x, 1, Z1) == pal.id(wall) and abs(x - mx) > 1:
                s.set(x, 1, Z1, "glass_pane")
                s.set(x, 2, Z1, "glass_pane")
    # двери снова (окна могли перекрыть)
    _door(s, mx, 1, Z1, "south", wood=m["wood"], hinge="left")
    _door(s, mx + 1, 1, Z1, "south", wood=m["wood"], hinge="right")
    _door(s, X0, 1, cz0 + 1, "west", wood=m["wood"])
    _door(s, X1, 1, cz0 + 1, "east", wood=m["wood"])
    # крыша: плоская с парапетом, люк над западной лестницей (лестница-стремянка с верхнего этажа)
    _flat_roof(s, X0, Z0, X1, Z1, top, rng.choice(["gray_concrete", "polished_andesite", "smooth_stone"]),
               "stone_brick_wall" if wall != "bricks" else "brick_wall")
    hx, hz = sx0, Z0 + 1
    b = (floors - 1) * FH
    for y in range(b + 1, top):
        s.set(hx, y, hz, _ladder("south"))
    s.set(hx, top, hz, "spruce_trapdoor[facing=south,half=top,open=true,powered=false,waterlogged=false]")
    # вывеска
    title = {"school": ["ШКОЛА"], "selsovet": ["СЕЛЬСОВЕТ"], "shop": ["ПРОДУКТЫ"], "station": ["ВОКЗАЛ"],
             "office": ["КОНТОРА"], "clinic": ["МЕДПУНКТ"], "post": ["ПОЧТА"], "busstation": ["АВТОСТАНЦИЯ"],
             "hospital": ["БОЛЬНИЦА"], "rayon": ["РАЙИСПОЛКОМ"]}[kind]
    sx, sy, sz = mx, 3, Z1 + 1
    s.set(sx, sy, sz, "spruce_wall_sign[facing=south,waterlogged=false]")
    s.be[(sx, sy, sz)] = deco.sign_text(["", title[0]])
    # мебель
    keep = set()
    for f in range(floors):
        for x in range(sx0, sx1 + 1):
            for z in range(Z0 + 1, Z1):
                keep.add((x, z))
        for x in range(ex0, ex1 + 1):
            for z in range(Z0 + 1, Z1):
                keep.add((x, z))
    for room in s.meta.rooms:
        furnish(s, room, room.role, rng, m, reserved=keep, war=war)
    s.found[Z0 : Z1 + 1, X0 : X1 + 1] = True
    s.meta.kind = kind
    s.meta.floors = floors
    return s


def school_yard(pal, rng, W, D) -> Struct:
    """Школьный двор: спортплощадка с воротами, турники, клумбы. Канон: школа к северу."""
    s = Struct(pal, W, D, 5, -1)
    s.fill(1, -1, 1, W - 2, -1, D - 2, "coarse_dirt")
    gw = 3
    cx = W // 2
    for z in (1, D - 2):
        for x in range(cx - gw // 2 - 1, cx + gw // 2 + 2):
            edge = x in (cx - gw // 2 - 1, cx + gw // 2 + 1)
            s.set(x, 0, z, "white_concrete_powder" if False else ("iron_bars" if edge else "air"))
            s.set(x, 1, z, "iron_bars" if edge else "air")
            s.set(x, 2, z, "iron_bars")
    for x in range(1, W - 1):
        s.set(x, -1, D // 2, "white_concrete")
    # турник
    s.set(2, 0, 2, "iron_bars"); s.set(2, 1, 2, "iron_bars"); s.set(2, 2, 2, "iron_bars")
    s.set(4, 0, 2, "iron_bars"); s.set(4, 1, 2, "iron_bars"); s.set(4, 2, 2, "iron_bars")
    s.set(3, 2, 2, "iron_bars")
    return s


# ======================================================================
# Церковь с колокольней
# ======================================================================
def church(pal, rng) -> Struct:
    W = rng.choice([9, 11])
    D = rng.choice([15, 17])
    wall = rng.choice(["calcite", "white_terracotta", "smooth_quartz", "stone_bricks"])
    trim = rng.choice(["yellow_terracotta", "light_blue_terracotta", "polished_diorite", "stone_bricks"])
    dome = rng.choice(["gold_block", "waxed_oxidized_cut_copper", "waxed_weathered_cut_copper", "lapis_block"])
    roof = rng.choice([{"stairs": "waxed_oxidized_cut_copper_stairs", "block": "waxed_oxidized_cut_copper",
                        "slab": "waxed_oxidized_cut_copper_slab"},
                       {"stairs": "deepslate_tile_stairs", "block": "deepslate_tiles", "slab": "deepslate_tile_slab"},
                       {"stairs": "dark_prismarine_stairs", "block": "dark_prismarine", "slab": "dark_prismarine_slab"}])
    TW = 5  # колокольня 5x5 спереди
    P = 4
    H = 9  # высота стен нефа
    tower_h = 20
    TOT = tower_h + 14
    s = Struct(pal, W + 2 * P + 6, D + TW + 2 * P + 4, TOT, -1)
    s.found_state = "stone_bricks"
    X0 = P + 3
    X1 = X0 + W - 1
    Z0 = P + 3  # апсида севернее
    Z1 = Z0 + D - 1
    # неф
    s.fill(X0, 0, Z0, X1, H, Z1, wall)
    s.fill(X0 + 1, 1, Z0 + 1, X1 - 1, H, Z1 - 1, "air")
    s.fill(X0 + 1, 0, Z0 + 1, X1 - 1, 0, Z1 - 1, rng.choice(["polished_andesite", "spruce_planks", "smooth_stone"]))
    for (x, z) in ((X0, Z0), (X1, Z0), (X0, Z1), (X1, Z1)):
        s.fill(x, 0, z, x, H, z, trim)
    for x in range(X0, X1 + 1):
        s.set(x, H, Z0, trim); s.set(x, H, Z1, trim)
    for z in range(Z0, Z1 + 1):
        s.set(X0, H, z, trim); s.set(X1, H, z, trim)
    # высокие узкие окна
    for z in range(Z0 + 2, Z1 - 1, 3):
        for x in (X0, X1):
            for y in (3, 4, 5, 6):
                s.set(x, y, z, "glass_pane" if y < 6 else ("yellow_stained_glass_pane"))
    # апсида — полукруг на севере
    cx = (X0 + X1) / 2
    r = (W - 1) / 2 - 1
    for z in range(Z0 - int(r) - 1, Z0 + 1):
        for x in range(X0, X1 + 1):
            d = math.hypot(x - cx, (z - Z0) * 1.2)
            if d <= r + 0.5 and z < Z0:
                if d > r - 0.6:
                    s.fill(x, 0, z, x, H - 2, z, wall)
                else:
                    s.set(x, 0, z, "polished_andesite")
                    s.fill(x, 1, z, x, H - 2, z, "air")
                s.set(x, H - 1, z, roof["block"])
                s.found[z, x] = True
    s.fill(X0 + 2, 1, Z0, X1 - 2, H - 3, Z0, "air")
    # иконостас и алтарь
    for x in range(X0 + 1, X1):
        if x in (int(cx), int(cx) + (1 if W % 2 == 0 else 0)):
            continue
        s.set(x, 1, Z0 + 2, "yellow_terracotta")
        s.set(x, 2, Z0 + 2, "gold_block" if x % 2 else "yellow_terracotta")
        s.set(x, 3, Z0 + 2, "yellow_terracotta")
    s.set(int(cx), 1, Z0 - 1, "lectern[facing=south,has_book=false,powered=false]")
    for x in (X0 + 1, X1 - 1):
        s.set(x, 1, Z0 + 3, "candle[candles=3,lit=true,waterlogged=false]")
    # скамьи с проходом посередине
    for z in range(Z0 + 5, Z1 - 2, 2):
        for x in range(X0 + 1, X1):
            if abs(x - cx) < 1.2:
                continue
            s.set(x, 1, z, _stair("dark_oak_stairs", "south"))
    # люстра
    for y in range(H - 3, H):
        s.set(int(cx), y, (Z0 + Z1) // 2, "chain[axis=y,waterlogged=false]")
    s.set(int(cx), H - 4, (Z0 + Z1) // 2, "lantern[hanging=true,waterlogged=false]")
    # крыша нефа
    ry = _gable_roof(s, X0, Z0, X1, Z1, H + 1, roof, along_x=False, overhang=1)
    # малый купол над нефом
    _onion(s, int(cx), ry, (Z0 + Z1) // 2, 2, dome)
    # колокольня спереди (юг)
    tx0 = int(cx) - TW // 2
    tz0 = Z1 + 1
    tx1, tz1 = tx0 + TW - 1, tz0 + TW - 1
    s.fill(tx0, 0, tz0, tx1, tower_h, tz1, wall)
    s.fill(tx0 + 1, 1, tz0 + 1, tx1 - 1, tower_h - 1, tz1 - 1, "air")
    s.fill(tx0 + 1, 0, tz0 + 1, tx1 - 1, 0, tz1 - 1, "polished_andesite")
    for (x, z) in ((tx0, tz0), (tx1, tz0), (tx0, tz1), (tx1, tz1)):
        s.fill(x, 0, z, x, tower_h, z, trim)
    s.found[tz0 : tz1 + 1, tx0 : tx1 + 1] = True
    s.found[Z0 : Z1 + 1, X0 : X1 + 1] = True
    # проход из колокольни в неф и вход с юга
    mx = int(cx)
    for y in (1, 2, 3):
        s.set(mx, y, Z1, "air")
        s.set(mx, y, tz1, "air")
    _door(s, mx, 1, tz1, "south", wood="dark_oak", open_=False)
    s.set(mx, 3, tz1, "air")
    s.set(mx, 0, tz1 + 1, _stair("stone_brick_stairs", "south"))
    s.found[tz1 + 1, mx] = True
    s.meta.doors.append((mx, 0, tz1, "south"))
    # боковой выход из нефа
    _door(s, X1, 1, Z1 - 3, "east", wood="dark_oak")
    s.set(X1 + 1, 0, Z1 - 3, _stair("stone_brick_stairs", "east"))
    s.found[Z1 - 3, X1 + 1] = True
    # лестница на звонницу: у западной стены башни
    lx, lz = tx0 + 1, tz0 + 1
    belfry = tower_h - 6
    for y in range(1, belfry + 1):
        s.set(lx, y, lz, _ladder("east") if False else _ladder("south"))
    # пол звонницы с люком
    s.fill(tx0 + 1, belfry, tz0 + 1, tx1 - 1, belfry, tz1 - 1, "spruce_planks")
    s.set(lx, belfry, lz, "spruce_trapdoor[facing=south,half=top,open=true,powered=false,waterlogged=false]")
    # промежуточная площадка (отдых на лестнице, окно-бойница)
    mid = belfry // 2 + 1
    s.fill(tx0 + 2, mid, tz0 + 1, tx1 - 1, mid, tz1 - 1, "spruce_planks")
    s.set(tx1, mid + 1, tz0 + 2, "air"); s.set(tx1, mid + 2, tz0 + 2, "air")
    s.set(tx0 + 2, mid + 1, tz1, "air"); s.set(tx0 + 2, mid + 2, tz1, "air")
    # арки звонницы
    for y in range(belfry + 1, belfry + 4):
        for (x, z) in ((mx, tz0), (mx, tz1), (tx0, tz0 + 2), (tx1, tz0 + 2)):
            s.set(x, y, z, "air")
        for (x, z) in ((mx - 1, tz0), (mx + 1, tz0), (mx - 1, tz1), (mx + 1, tz1),
                       (tx0, tz0 + 1), (tx0, tz0 + 3), (tx1, tz0 + 1), (tx1, tz0 + 3)):
            s.set(x, y, z, "air" if y > belfry + 1 else "stone_brick_wall")
    for (x, z) in ((mx, tz0), (mx, tz1), (tx0, tz0 + 2), (tx1, tz0 + 2)):
        s.set(x, belfry + 1, z, "stone_brick_wall")
    # колокол
    s.set(mx, belfry + 4, tz0 + 2, "chain[axis=y,waterlogged=false]") if False else None
    s.set(mx, belfry + 3, tz0 + 2, "bell[attachment=ceiling,facing=north,powered=false]")
    s.set(mx, belfry + 4, tz0 + 2, "spruce_planks")
    # шатёр и купол
    s.fill(tx0, tower_h, tz0, tx1, tower_h, tz1, trim)
    for i in range(3):
        y = tower_h + 1 + i
        a0, a1 = tx0 + i, tx1 - i
        b0, b1 = tz0 + i, tz1 - i
        for x in range(a0, a1 + 1):
            s.set(x, y, b0, _stair(roof["stairs"], "south"))
            s.set(x, y, b1, _stair(roof["stairs"], "north"))
        for z in range(b0 + 1, b1):
            s.set(a0, y, z, _stair(roof["stairs"], "east"))
            s.set(a1, y, z, _stair(roof["stairs"], "west"))
    _onion(s, mx, tower_h + 3, tz0 + 2, 2, dome)
    return s


def _onion(s, cx, y0, cz, r, mat):
    """Луковичный купол с крестом."""
    prof = [r - 0.5, r + 0.3, r + 0.5, r + 0.3, r - 0.3, r - 1.0, 0.6, 0.3]
    for i, rr in enumerate(prof):
        y = y0 + i
        for z in range(cz - r - 1, cz + r + 2):
            for x in range(cx - r - 1, cx + r + 2):
                if math.hypot(x - cx, z - cz) <= rr:
                    s.set(x, y, z, mat)
    top = y0 + len(prof)
    s.set(cx, top, cz, "chain[axis=y,waterlogged=false]")
    s.set(cx, top + 1, cz, "chain[axis=y,waterlogged=false]")
    s.set(cx, top + 2, cz, "iron_bars")
    s.set(cx, top + 3, cz, "chain[axis=y,waterlogged=false]")
    s.set(cx - 1, top + 2, cz, "iron_bars")
    s.set(cx + 1, top + 2, cz, "iron_bars")


def cemetery(pal, rng, W, D) -> Struct:
    s = Struct(pal, W, D, 4, -1)
    wall = rng.choice(["iron_bars", "stone_brick_wall", "cobblestone_wall"])
    for x in range(W):
        for z in (0, D - 1):
            s.set(x, 0, z, wall)
    for z in range(D):
        for x in (0, W - 1):
            s.set(x, 0, z, wall)
    gx = W // 2
    s.set(gx, 0, D - 1, "air")
    s.set(gx + 1, 0, D - 1, "air")
    for z in range(2, D - 2, 3):
        for x in range(2, W - 2, 2):
            if abs(x - gx) <= 1 or rng.random() < 0.15:
                continue
            s.set(x, -1, z + 1, rng.choice(["coarse_dirt", "podzol", "rooted_dirt"]))
            if rng.random() < 0.6:
                s.set(x, 0, z, "doomsday_decoration:gravestone[facing=south]")
            else:
                s.set(x, 0, z, "spruce_fence")
                s.set(x, 1, z, "spruce_fence")
            if rng.random() < 0.35:
                s.set(x, 0, z + 1, rng.choice(["poppy", "cornflower", "oxeye_daisy", "lily_of_the_valley"]))
    return s


# ======================================================================
# Элеватор: 4 силоса + башня с винтовой лестницей + галерея по верху + приёмный навес
# ======================================================================
def spiral(s, x0, z0, y0, y1, step="stone_brick_stairs", core="stone_bricks"):
    """Квадратная винтовая лестница в шахте 4x4 (угол x0, z0) от y0 до y1. Возвращает {y: (x, z)}."""
    per = [(1, 0), (2, 0), (3, 0), (3, 1), (3, 2), (3, 3), (2, 3), (1, 3), (0, 3), (0, 2), (0, 1), (0, 0)]
    dirs = []
    for i in range(len(per)):
        a, b = per[i], per[(i + 1) % len(per)]
        dx, dz = b[0] - a[0], b[1] - a[1]
        dirs.append({(1, 0): "east", (-1, 0): "west", (0, 1): "south", (0, -1): "north"}[(dx, dz)])
    for y in range(y0, y1 + 3):
        s.set(x0 + 1, y, z0 + 1, core); s.set(x0 + 2, y, z0 + 1, core)
        s.set(x0 + 1, y, z0 + 2, core); s.set(x0 + 2, y, z0 + 2, core)
    at = {}
    k = 0
    y = y0 + 1
    while y <= y1:
        px, pz = per[k % 12]
        x, z = x0 + px, z0 + pz
        s.set(x, y, z, _stair(step, dirs[k % 12]))
        for yy in range(y + 1, y + 4):
            if s.get(x, yy, z) not in (-1,) and yy <= y1 + 3:
                pass
            s.set(x, yy, z, "air")
        at[y] = (x, z)
        k += 1
        y += 1
    return at


def elevator(pal, rng) -> Struct:
    n = 4
    R = 4
    Hs = 26
    tower_w, tower_d = 8, 9
    Ht = 38
    L = n * (2 * R + 1) + tower_w + 2
    Dd = max(2 * R + 1, tower_d) + 14
    s = Struct(pal, L + 4, Dd + 4, Ht + 6, -1)
    s.found_state = "stone_bricks"
    conc = rng.choice(["light_gray_concrete", "smooth_stone", "white_concrete", "polished_andesite"])
    zc = 2 + R
    # силосы
    for i in range(n):
        cx = 2 + R + i * (2 * R + 1)
        for z in range(zc - R, zc + R + 1):
            for x in range(cx - R, cx + R + 1):
                d = math.hypot(x - cx, z - zc)
                if d <= R + 0.3:
                    s.found[z, x] = True
                    if d >= R - 0.7:
                        s.fill(x, 0, z, x, Hs, z, conc)
                    else:
                        s.set(x, 0, z, conc)
                        s.fill(x, 1, z, x, Hs - 1, z, "air")
                        s.set(x, Hs, z, conc)
        # лючок на крыше силоса и ржавые пояса
        for y in range(4, Hs, 6):
            for z in range(zc - R, zc + R + 1):
                for x in range(cx - R, cx + R + 1):
                    if R - 0.7 <= math.hypot(x - cx, z - zc) <= R + 0.3:
                        s.set(x, y, z, "light_gray_terracotta" if conc != "light_gray_terracotta" else "stone")
    # башня (рабочая): с востока от силосов
    tx0 = 2 + n * (2 * R + 1)
    tz0 = zc - tower_d // 2
    tx1, tz1 = tx0 + tower_w - 1, tz0 + tower_d - 1
    s.fill(tx0, 0, tz0, tx1, Ht, tz1, conc)
    s.fill(tx0 + 1, 1, tz0 + 1, tx1 - 1, Ht - 1, tz1 - 1, "air")
    s.fill(tx0 + 1, 0, tz0 + 1, tx1 - 1, 0, tz1 - 1, "polished_andesite")
    s.found[tz0 : tz1 + 1, tx0 : tx1 + 1] = True
    # винтовая лестница в северо-восточном углу
    shx, shz = tx1 - 4, tz0 + 1
    at = spiral(s, shx, shz, 0, Ht - 4, step="cobblestone_stairs", core="stone_bricks")
    # этажи: где ступень у края шахты, обращённого в комнату (запад/юг)
    floors = []
    for y in sorted(at):
        if y < 6 or y > Ht - 4:
            continue
        x, z = at[y]
        if floors and y - floors[-1][0] < 6:
            continue
        if x == shx or z == shz + 3:
            floors.append((y, x, z))
    top_y = max(at)
    if not floors or floors[-1][0] != top_y:
        x, z = at[top_y]
        floors.append((top_y, x, z))
    for (y, x, z) in floors:
        for zz in range(tz0 + 1, tz1):
            for xx in range(tx0 + 1, tx1):
                if shx <= xx <= shx + 3 and shz <= zz <= shz + 3:
                    continue
                s.set(xx, y, zz, "spruce_planks" if y != top_y else "polished_andesite")
                for yy in (y + 1, y + 2):
                    if s.get(xx, yy, zz) == 0:
                        pass
        # окна-щели на этаже
        for xx in range(tx0 + 1, tx1, 2):
            s.set(xx, y + 2, tz0, "air")
            s.set(xx, y + 2, tz1, "air")
        for zz in range(tz0 + 1, tz1, 2):
            s.set(tx0, y + 2, zz, "air")
            s.set(tx1, y + 2, zz, "air")
        s.meta.rooms.append(Room(tx0 + 1, tz0 + 4, shx - 1, tz1 - 1, y, "storage"))
    # верхний этаж — смотровой: широкие окна и выход на галерею
    ty = floors[-1][0]
    for xx in range(tx0 + 1, tx1):
        s.set(xx, ty + 1, tz1, "air"); s.set(xx, ty + 2, tz1, "air")
    # крыша башни с будкой
    s.fill(tx0, Ht, tz0, tx1, Ht, tz1, conc)
    # галерея по верху силосов: на уровне Hs+1 .. Hs+3, вход в башню
    gz0, gz1 = zc - 1, zc + 1
    s.fill(2, Hs + 1, gz0, tx0, Hs + 4, gz1, "light_gray_terracotta")
    s.fill(3, Hs + 1, gz0 + 1, tx0, Hs + 3, gz1 - 1, "air")
    for x in range(3, tx0, 3):
        s.set(x, Hs + 2, gz0, "glass_pane")
        s.set(x, Hs + 2, gz1, "glass_pane")
    # вход галереи в башню на ближайшем этаже
    gy = min((f for f in floors), key=lambda f: abs(f[0] - Hs))[0]
    s.fill(3, Hs + 1, gz0 + 1, tx0 - 1, Hs + 1, gz0 + 1, "air")
    # пол галереи совпадает с этажом башни
    s.fill(3, gy, gz0 + 1, tx0, gy, gz0 + 1, "spruce_planks")
    s.fill(3, gy + 1, gz0 + 1, tx0, gy + 2, gz0 + 1, "air")
    s.fill(2, gy + 3, gz0, tx0, gy + 3, gz1, "light_gray_terracotta")
    for x in range(3, tx0 + 1):
        for z in (gz0, gz1):
            s.set(x, gy + 1, z, "light_gray_terracotta")
            s.set(x, gy + 2, z, "glass_pane" if x % 3 == 0 else "light_gray_terracotta")
    # вход в башню снизу (с юга) и приёмный навес
    ex = tx0 + 2
    _door(s, ex, 1, tz1, "south", wood="spruce")
    s.set(ex + 1, 1, tz1, "air"); s.set(ex + 1, 2, tz1, "air")
    s.meta.doors.append((ex, 0, tz1, "south"))
    s.meta.rooms.append(Room(tx0 + 1, tz0 + 4, shx - 1, tz1 - 1, 0, "workshop"))
    # навес для машин: на юг от силосов
    nz0, nz1 = zc + R + 3, zc + R + 10
    nx0, nx1 = 3, tx0 - 2
    for x in range(nx0, nx1 + 1, 4):
        for z in (nz0, nz1):
            s.fill(x, 0, z, x, 5, z, "iron_bars" if False else "stone_brick_wall")
    s.fill(nx0, 6, nz0, nx1, 6, nz1, _slab("smooth_stone_slab"))
    for x in range(nx0 + 1, nx1, 6):
        s.set(x, 0, nz0 + 3, "doomsday_decoration:woodencrate[facing=north]")
        s.set(x + 2, 0, nz0 + 3, "hay_block[axis=y]")
    return s


# ======================================================================
# Кирпичный завод: печь (длинный корпус с тоннелями), труба со скобами, сушильные навесы, контора
# ======================================================================
def chimney(s, cx, cz, y0, h, mat="bricks", band="nether_bricks", ladder_side="south"):
    for i in range(h):
        y = y0 + i
        t = i / h
        r = 2.6 - 1.1 * t
        for z in range(cz - 3, cz + 4):
            for x in range(cx - 3, cx + 4):
                d = math.hypot(x - cx, z - cz)
                if r - 1.05 <= d <= r:
                    s.set(x, y, z, band if i % 9 == 8 else mat)
                elif d < r - 1.05:
                    s.set(x, y, z, "air")
    for z in range(cz - 3, cz + 4):
        for x in range(cx - 3, cx + 4):
            if math.hypot(x - cx, z - cz) <= 2.6:
                s.found[z, x] = True
    # скобы снаружи: стремянка на южной стороне
    lz = None
    for i in range(h):
        y = y0 + i
        t = i / h
        r = 2.6 - 1.1 * t
        z = cz + int(math.floor(r)) + 1
        if s.get(cx, y, z - 1) in (-1, 0):
            z -= 1
        s.set(cx, y, z, _ladder("south"))
        lz = z
    return lz


def brick_factory(pal, rng) -> Struct:
    L, D = 40, 14
    H = 7
    s = Struct(pal, L + 30, D + 30, 48, -1)
    s.found_state = "stone_bricks"
    X0, Z0 = 4, 12
    X1, Z1 = X0 + L - 1, Z0 + D - 1
    s.fill(X0, 0, Z0, X1, H, Z1, "bricks")
    s.fill(X0 + 1, 1, Z0 + 1, X1 - 1, H - 1, Z1 - 1, "air")
    s.fill(X0 + 1, 0, Z0 + 1, X1 - 1, 0, Z1 - 1, "packed_mud")
    s.found[Z0 : Z1 + 1, X0 : X1 + 1] = True
    # кольцевая печь: массив по центру с арочными камерами
    kz0, kz1 = Z0 + 4, Z1 - 4
    s.fill(X0 + 4, 1, kz0, X1 - 4, 4, kz1, "nether_bricks")
    for x in range(X0 + 5, X1 - 4, 4):
        s.fill(x, 1, kz0, x + 1, 2, kz1, "air")  # сквозные камеры
        s.set(x, 3, kz0, "air") if False else None
    # ворота в торцах и проёмы вдоль
    for z in (Z0 + 2, Z1 - 2):
        for y in (1, 2, 3):
            s.set(X0, y, z, "air"); s.set(X0, y, z + (1 if z < Z1 - 2 else -1), "air")
            s.set(X1, y, z, "air"); s.set(X1, y, z + (1 if z < Z1 - 2 else -1), "air")
    for x in range(X0 + 3, X1 - 2, 5):
        for y in (1, 2):
            s.set(x, y, Z0, "air"); s.set(x, y, Z1, "air")
        s.set(x, 4, Z0, "glass_pane"); s.set(x + 1, 4, Z0, "glass_pane")
        s.set(x, 4, Z1, "glass_pane"); s.set(x + 1, 4, Z1, "glass_pane")
    s.meta.rooms.append(Room(X0 + 1, Z0 + 1, X1 - 1, kz0 - 1, 0, "workshop"))
    # крыша: двускатная, на ней площадка у трубы
    roof = {"stairs": "waxed_weathered_cut_copper_stairs", "block": "waxed_weathered_cut_copper",
            "slab": "waxed_weathered_cut_copper_slab"} if rng.random() < 0.5 else \
        {"stairs": "deepslate_tile_stairs", "block": "deepslate_tiles", "slab": "deepslate_tile_slab"}
    _gable_roof(s, X0, Z0, X1, Z1, H + 1, roof, along_x=True, overhang=1)
    # труба: к северу от корпуса, у середины
    cx, cz = (X0 + X1) // 2, Z0 - 6
    s.fill(cx - 3, 0, cz - 3, cx + 3, 3, cz + 3, "stone_bricks")
    s.fill(cx - 2, 1, cz - 2, cx + 2, 3, cz + 2, "air")
    chimney(s, cx, cz, 4, 40)
    # скоба начинается с крыши цоколя: ступени на цоколь
    s.set(cx, 0, cz + 4, _stair("stone_brick_stairs", "north"))
    s.set(cx, 1, cz + 4, _stair("stone_brick_stairs", "north")) if False else None
    s.set(cx, 1, cz + 4, "air")
    for y in range(1, 4):
        s.set(cx, y, cz + 4, _ladder("south"))
    # сушильные навесы к югу
    for k in range(2):
        nz0 = Z1 + 4 + k * 8
        nx0, nx1 = X0 + 2, X1 - 8
        for x in range(nx0, nx1 + 1, 4):
            for z in (nz0, nz0 + 5):
                s.fill(x, 0, z, x, 3, z, "spruce_fence")
        s.fill(nx0 - 1, 4, nz0 - 1, nx1 + 1, 4, nz0 + 6, _slab("spruce_slab"))
        for x in range(nx0 + 1, nx1, 3):
            for z in (nz0 + 2, nz0 + 3):
                if rng.random() < 0.7:
                    s.set(x, 0, z, "bricks")
                    if rng.random() < 0.5:
                        s.set(x, 1, z, "bricks")
    # контора
    return s


def water_tower(pal, rng) -> Struct:
    """Башня Рожновского: столб, бак сверху, скобы до бака и площадка с перилами."""
    s = Struct(pal, 11, 11, 32, -1)
    c = 5
    H = 18
    col = rng.choice(["light_gray_concrete", "bricks", "iron_block"])
    tank = rng.choice(["light_gray_concrete", "iron_block", "cyan_terracotta", "light_blue_terracotta"])
    for y in range(0, H):
        for (dx, dz) in ((0, 0), (1, 0), (-1, 0), (0, 1), (0, -1)):
            s.set(c + dx, y, c + dz, col)
    s.found[c - 1 : c + 2, c - 1 : c + 2] = True
    # площадка
    for z in range(c - 4, c + 5):
        for x in range(c - 4, c + 5):
            d = math.hypot(x - c, z - c)
            if d <= 4.4:
                s.set(x, H, z, "iron_trapdoor[facing=north,half=top,open=false,powered=false,waterlogged=false]"
                      if d > 3.4 else tank)
                if 3.6 < d <= 4.4:
                    s.set(x, H + 1, z, "iron_bars")
    # бак
    for y in range(H + 1, H + 7):
        for z in range(c - 3, c + 4):
            for x in range(c - 3, c + 4):
                d = math.hypot(x - c, z - c)
                if d <= 3.2 - (0.8 if y == H + 6 else 0):
                    s.set(x, y, z, tank)
    for y in range(H + 7, H + 9):
        rr = 2.2 if y == H + 7 else 1.0
        for z in range(c - 3, c + 4):
            for x in range(c - 3, c + 4):
                if math.hypot(x - c, z - c) <= rr:
                    s.set(x, y, z, tank)
    # скобы
    for y in range(0, H):
        s.set(c, y, c + 2, _ladder("south"))
    s.set(c, H, c + 2, "iron_trapdoor[facing=south,half=top,open=true,powered=false,waterlogged=false]")
    s.set(c, H + 1, c + 4, "air")
    for y in range(H + 1, H + 9):
        if s.get(c, y, c + 3) != 0 and s.get(c, y, c + 4) in (-1, 0, pal.id("iron_bars")):
            s.set(c, y, c + 4, _ladder("south"))
    return s


def barn(pal, rng, L=None, D=None) -> Struct:
    L = L or rng.randint(26, 34)
    D = D or rng.randint(11, 13)
    H = 4
    s = Struct(pal, L + 4, D + 4, 12, -1)
    X0, Z0 = 2, 2
    X1, Z1 = X0 + L - 1, Z0 + D - 1
    wall = rng.choice(["white_terracotta", "bricks", "calcite", "stone_bricks", "cobblestone"])
    s.fill(X0, 0, Z0, X1, H, Z1, wall)
    s.fill(X0 + 1, 1, Z0 + 1, X1 - 1, H, Z1 - 1, "air")
    s.fill(X0 + 1, 0, Z0 + 1, X1 - 1, 0, Z1 - 1, rng.choice(["packed_mud", "cobblestone", "coarse_dirt"]))
    s.found[Z0 : Z1 + 1, X0 : X1 + 1] = True
    zm = (Z0 + Z1) // 2
    # ворота в торцах 3x3
    for z in range(zm - 1, zm + 2):
        for y in (1, 2, 3):
            s.set(X0, y, z, "air")
            s.set(X1, y, z, "air")
    # стойла
    for x in range(X0 + 2, X1 - 1):
        for z in (zm - 3, zm + 3):
            if (x - X0) % 4 != 0:
                s.set(x, 1, z, "spruce_fence")
        if (x - X0) % 4 == 0:
            for z in list(range(Z0 + 1, zm - 2)) + list(range(zm + 3, Z1)):
                s.set(x, 1, z, "spruce_fence")
    for x in range(X0 + 3, X1 - 1, 4):
        if rng.random() < 0.5:
            s.set(x, 1, Z0 + 1, "hay_block[axis=y]")
        if rng.random() < 0.5:
            s.set(x, 1, Z1 - 1, "hay_block[axis=y]")
        s.set(x, 3, Z0, "glass_pane" if rng.random() < 0.7 else "air")
        s.set(x, 3, Z1, "glass_pane" if rng.random() < 0.7 else "air")
    # боковые двери
    for x in (X0 + L // 3, X0 + 2 * L // 3):
        s.set(x, 1, Z1, "air"); s.set(x, 2, Z1, "air")
    s.meta.rooms.append(Room(X0 + 1, zm - 2, X1 - 1, zm + 2, 0, "storage"))
    roof = rng.choice([{"stairs": "spruce_stairs", "block": "spruce_planks", "slab": "spruce_slab"},
                       {"stairs": "waxed_weathered_cut_copper_stairs", "block": "waxed_weathered_cut_copper",
                        "slab": "waxed_weathered_cut_copper_slab"},
                       {"stairs": "polished_andesite_stairs", "block": "polished_andesite",
                        "slab": "polished_andesite_slab"}])
    _gable_roof(s, X0, Z0, X1, Z1, H + 1, roof, along_x=True, overhang=1)
    s.meta.doors.append((X0, 0, zm, "west"))
    return s


def garages(pal, rng, n=None) -> Struct:
    n = n or rng.randint(4, 8)
    bw, bd = 4, 6
    s = Struct(pal, n * bw + 3, bd + 4, 6, -1)
    wall = rng.choice(["bricks", "stone_bricks", "light_gray_concrete", "white_terracotta"])
    X0, Z0 = 1, 1
    s.fill(X0, 0, Z0, X0 + n * bw, 3, Z0 + bd, wall)
    s.found[Z0 : Z0 + bd + 1, X0 : X0 + n * bw + 1] = True
    for i in range(n):
        x0 = X0 + i * bw + 1
        s.fill(x0, 1, Z0 + 1, x0 + bw - 2, 2, Z0 + bd - 1, "air")
        s.fill(x0, 0, Z0 + 1, x0 + bw - 2, 0, Z0 + bd - 1, "polished_andesite")
        state = rng.random()
        for dx in range(bw - 1):
            for y in (1, 2):
                if state < 0.45:
                    s.set(x0 + dx, y, Z0 + bd,
                          "iron_trapdoor[facing=south,half=bottom,open=true,powered=false,waterlogged=false]")
                else:
                    s.set(x0 + dx, y, Z0 + bd, "air")
        if state >= 0.45:
            stuff = rng.choice(["DD:oildrum", "DD:woodencrate", "barrel[facing=up,open=false]", "DD:toolbox",
                                "DD:gastank"])
            st = f"doomsday_decoration:{stuff[3:]}[facing=south]" if stuff.startswith("DD:") else stuff
            s.set(x0, 1, Z0 + 1, st)
            s.meta.rooms.append(Room(x0, Z0 + 1, x0 + bw - 2, Z0 + bd - 1, 0, "garage"))
    s.fill(X0, 3, Z0, X0 + n * bw, 3, Z0 + bd, _slab("smooth_stone_slab", "top"))
    return s


# ======================================================================
# Стройка: каркас 3 этажа, лестница, леса, кран
# ======================================================================
def construction(pal, rng) -> Struct:
    W, D = 18, 12
    floors = 3
    s = Struct(pal, W + 30, D + 12, 52, -1)
    s.found_state = "gray_concrete"
    X0, Z0 = 4, 4
    X1, Z1 = X0 + W - 1, Z0 + D - 1
    c = "gray_concrete"
    for f in range(floors + 1):
        y = f * FH
        if f < floors or rng.random() < 0.5:
            s.fill(X0, y, Z0, X1, y, Z1, c if f > 0 else "smooth_stone")
    for x in range(X0, X1 + 1, 4 if (X1 - X0) % 4 == 0 else 3):
        for z in (Z0, Z0 + D // 2, Z1):
            s.fill(x, 0, z, x, floors * FH - (0 if rng.random() < 0.8 else 2), z, c)
    s.found[Z0 : Z1 + 1, X0 : X1 + 1] = True
    # кладка первого этажа частично
    for x in range(X0, X1 + 1):
        for z in (Z0, Z1):
            for y in (1, 2, 3):
                if rng.random() < 0.55 - y * 0.1:
                    s.set(x, y, z, "bricks")
    # лестница: марши у восточного торца
    for f in range(floors):
        b = f * FH
        for i in range(4):
            s.set(X1 - 1, b + 1 + i, Z0 + 2 + i, _stair("smooth_stone_stairs" if False else "stone_stairs", "south"))
            s.set(X1 - 2, b + 1 + i, Z0 + 2 + i, _stair("stone_stairs", "south"))
        for dz in (1, 2, 3):  # над 1–3-й ступенью: голова при спуске
            s.set(X1 - 1, b + FH, Z0 + 1 + dz, "air")
            s.set(X1 - 2, b + FH, Z0 + 1 + dz, "air")
        s.meta.rooms.append(Room(X0 + 1, Z0 + 1, X1 - 4, Z1 - 1, b, "construction"))
    # ограждение стройки
    for x in range(1, W + 8):
        for z in (0, D + 9):
            if rng.random() < 0.85 and not (W // 2 <= x <= W // 2 + 3 and z == D + 9):
                s.set(x, 0, z, "doomsday_decoration:isolationbarrier_1[facing=north]")
    # материалы
    for _ in range(8):
        x, z = rng.randint(X0, X1), rng.randint(Z1 + 2, Z1 + 7)
        if s.get(x, 0, z) == -1:
            s.set(x, 0, z, rng.choice(["doomsday_decoration:woodencrate[facing=north]",
                                        "doomsday_decoration:cement[facing=north]" if False else "bricks",
                                        "gravel", "doomsday_decoration:plasticbox[facing=east]", "stone_bricks"]))
    # кран рядом
    cr = crane(pal, rng)
    from .struct import paste
    paste(s, cr, X1 + 3, Z0 - 1)
    return s


def crane(pal, rng, H=None, jib=None) -> Struct:
    H = H or rng.randint(36, 42)
    jib = jib or rng.randint(22, 28)
    cj = 9
    s = Struct(pal, 3 + jib + cj + 2, 5, H + 8, -1)
    s.found_state = "gray_concrete"
    mx0 = cj + 1
    ycol = "yellow_concrete"
    # фундамент
    s.fill(mx0 - 1, -1, 0, mx0 + 3, -1, 4, "gray_concrete")
    # мачта 3x3: углы — бетон, грани — решётка, лестница внутри
    for y in range(0, H):
        for dx in range(3):
            for dz in range(3):
                x, z = mx0 + dx, 1 + dz
                if dx in (0, 2) and dz in (0, 2):
                    s.set(x, y, z, ycol)
                elif (dx, dz) == (1, 1):
                    s.set(x, y, z, _ladder("south") if False else "air")
                else:
                    s.set(x, y, z, "iron_bars" if (y // 2) % 2 == 0 else "air")
    for y in range(0, H):
        s.set(mx0 + 1, y, 2, _ladder("south"))
        s.set(mx0 + 1, y, 3, "iron_bars")
    s.found[1:4, mx0 : mx0 + 3] = True
    # кабина и поворотный круг
    yt = H
    s.fill(mx0 - 1, yt, 0, mx0 + 3, yt, 4, ycol)
    s.set(mx0 + 1, yt, 2, "spruce_trapdoor[facing=south,half=top,open=true,powered=false,waterlogged=false]")
    s.fill(mx0 + 3, yt + 1, 0, mx0 + 3, yt + 2, 1, "glass")
    # стрела: на восток, по нижнему поясу — мостки
    for x in range(mx0 + 3, mx0 + 3 + jib):
        s.set(x, yt, 1, ycol)
        s.set(x, yt, 3, ycol)
        s.set(x, yt, 2, _slab("smooth_stone_slab", "top"))
        if (x - mx0) % 3 == 0:
            s.set(x, yt + 1, 2, ycol)
        s.set(x, yt + 2, 2, ycol if (x - mx0) % 3 == 0 or x == mx0 + 3 + jib - 1 else "air")
        s.set(x, yt + 1, 1, "iron_bars" if (x - mx0) % 3 else "air")
        s.set(x, yt + 1, 3, "iron_bars" if (x - mx0) % 3 else "air")
    for x in range(mx0 + 3, mx0 + 3 + jib):
        s.set(x, yt + 2, 2, ycol)
    # противовес на запад
    for x in range(mx0 - cj, mx0):
        s.set(x, yt, 1, ycol)
        s.set(x, yt, 3, ycol)
        s.set(x, yt, 2, _slab("smooth_stone_slab", "top"))
    s.fill(mx0 - cj, yt + 1, 1, mx0 - cj + 2, yt + 2, 3, "gray_concrete")
    # оголовок
    for y in range(yt + 1, yt + 6):
        s.set(mx0 + 1, y, 2, ycol)
    # тележка и крюк
    hx = mx0 + 3 + jib * 2 // 3
    for y in range(yt - 12, yt):
        s.set(hx, y, 2, "chain[axis=y,waterlogged=false]")
    s.set(hx, yt - 13, 2, "anvil[facing=north]")
    return s


# ======================================================================
# Мелкие: остановка, памятник, детская площадка
# ======================================================================
def bus_stop(pal, rng) -> Struct:
    s = Struct(pal, 5, 3, 5, -1)
    wall = rng.choice(["light_gray_concrete", "white_terracotta", "bricks", "cyan_terracotta"])
    s.fill(0, 0, 0, 4, 2, 0, wall)
    s.fill(0, 0, 1, 0, 2, 1, wall)
    s.fill(4, 0, 1, 4, 2, 1, wall)
    s.fill(0, 3, 0, 4, 3, 2, _slab("smooth_stone_slab"))
    for x in (1, 2, 3):
        s.set(x, 0, 1, _stair("spruce_stairs", "south"))
    s.set(2, 1, 0, "glass_pane") if False else None
    return s


def monument(pal, rng) -> Struct:
    """Памятник: обелиск со звездой, клумбы, лавочки, вечный огонь."""
    s = Struct(pal, 11, 11, 12, -1)
    s.fill(0, -1, 0, 10, -1, 10, "stone_bricks")
    for z in range(11):
        for x in range(11):
            if x in (0, 10) or z in (0, 10):
                s.set(x, -1, z, "polished_andesite")
    s.fill(4, 0, 4, 6, 1, 6, "polished_andesite")
    s.fill(5, 2, 5, 5, 8, 5, "smooth_quartz")
    s.set(5, 9, 5, "red_concrete")
    s.set(5, 2, 7, "campfire[facing=south,lit=true,signal_fire=false,waterlogged=false]")
    s.set(5, 1, 7, "stone_bricks") if False else None
    for (x, z) in ((2, 2), (8, 2), (2, 8), (8, 8)):
        s.set(x, 0, z, rng.choice(["red_tulip", "poppy", "cornflower"]))
    for x in (2, 3):
        s.set(x, 0, 5, _stair("spruce_stairs", "east"))
    for x in (7, 8):
        s.set(x, 0, 5, _stair("spruce_stairs", "west"))
    s.found[4:7, 4:7] = True
    return s


def playground(pal, rng) -> Struct:
    s = Struct(pal, 8, 8, 4, -1)
    s.fill(0, -1, 0, 7, -1, 7, "sand")
    # качели
    for z in (1, 4):
        s.set(1, 0, z, "spruce_fence"); s.set(1, 1, z, "spruce_fence"); s.set(1, 2, z, "spruce_fence")
    for z in (2, 3):
        s.set(1, 2, z, "spruce_fence")
        s.set(1, 1, z, "chain[axis=y,waterlogged=false]")
        s.set(1, 0, z, _slab("spruce_slab"))
    # горка
    s.set(5, 0, 5, "ladder[facing=west,waterlogged=false]") if False else None
    s.fill(6, 0, 5, 6, 1, 5, "red_concrete")
    s.set(6, 2, 5, _slab("smooth_stone_slab"))
    s.set(5, 0, 5, _stair("smooth_quartz_stairs", "east"))
    return s


def ruin(s_house: Struct, rng, amount=0.3) -> Struct:
    """Разрушить постройку: пробить крышу и стены (снаряды), насыпать обломков внутри."""
    s = s_house
    import numpy as np
    H, D, W = s.a.shape
    pal = s.pal
    for _ in range(rng.randint(1, 3)):
        cx, cz = rng.randint(0, W - 1), rng.randint(0, D - 1)
        cy = rng.randint(H // 2, H - 1)
        r = rng.uniform(2.0, 3.5) * (0.6 + amount)
        yy, zz, xx = np.ogrid[:H, :D, :W]
        m = ((xx - cx) ** 2 + (yy - cy) ** 2 * 0.8 + (zz - cz) ** 2) <= r * r
        m &= s.a > 0
        s.a[m] = 0
    return s


def lookout_tower(pal, rng, H=None) -> Struct:
    """Пожарная вышка лесничества: 4 опоры, стремянка с площадками, будка наверху. Залезть можно."""
    H = H or rng.randint(14, 18)
    s = Struct(pal, 7, 7, H + 6, -1)
    s.found_state = "cobblestone"
    log = rng.choice(["spruce_log", "dark_oak_log", "oak_log"])
    wood = log.replace("_log", "")
    for (x, z) in ((1, 1), (5, 1), (1, 5), (5, 5)):
        for y in range(0, H):
            s.set(x, y, z, f"{log}[axis=y]")
        s.found[z, x] = True
    for y in range(3, H, 4):
        for i in range(1, 6):
            for (a, b) in ((i, 1), (i, 5), (1, i), (5, i)):
                s.set(a, y, b, f"{wood}_fence")
    for y in range(0, H):
        s.set(3, y, 2, _ladder("south"))
        s.set(3, y, 1, f"{wood}_planks")
    # площадка и будка
    s.fill(0, H, 0, 6, H, 6, f"{wood}_planks")
    s.set(3, H, 2, f"{wood}_trapdoor[facing=south,half=top,open=true,powered=false,waterlogged=false]")
    for x in range(0, 7):
        for z in (0, 6):
            s.set(x, H + 1, z, f"{wood}_fence")
    for z in range(0, 7):
        for x in (0, 6):
            s.set(x, H + 1, z, f"{wood}_fence")
    for (x, z) in ((0, 0), (6, 0), (0, 6), (6, 6)):
        s.set(x, H + 2, z, f"{wood}_fence")
        s.set(x, H + 3, z, f"{wood}_fence")
    roof = {"stairs": f"{wood}_stairs", "block": f"{wood}_planks", "slab": f"{wood}_slab"}
    _gable_roof(s, 0, 0, 6, 6, H + 4, roof, along_x=True, overhang=0)
    return s


def forester(pal, rng, theme) -> Struct:
    """Лесничество: дом лесника (сруб), сарай, вышка, штабели брёвен."""
    from .struct import paste
    from .yards import Plot
    s = Struct(pal, 44, 34, 34, -6)
    p = Plot(pal, rng, dict(theme, walls=[w for w in theme["walls"] if w[0].get("log")] or theme["walls"]),
             "dom", 26, 30)
    plot = p.build()
    paste(s, plot, 0, 2)
    s.found_state = plot.found_state
    paste(s, lookout_tower(pal, rng), 32, 4)
    for k in range(3):
        for i in range(6):
            for y in range(0, 2 - (k == 2)):
                s.set(30 + i, y, 18 + k * 3, f"{rng.choice(['spruce', 'oak', 'birch'])}_log[axis=x]")
    s.meta.tags.add("forester")
    return s


def club(pal, rng, theme) -> Struct:
    """Дом культуры: зал со сценой и колоннами на фасаде, сбоку библиотека и кабинет."""
    W, D = 22, 16
    s = public(pal, rng, theme, "office", W, D, 1)
    P = 3
    X0, Z0, X1, Z1 = P, P, P + W - 1, P + D - 1
    # зал: снести перегородки комнат, сцена у северной стены
    hall_x0, hall_x1 = X0 + 6, X1 - 6
    s.fill(hall_x0, 1, Z0 + 1, hall_x1, 3, Z1 - 4, "air")
    s.fill(hall_x0, 0, Z0 + 1, hall_x1, 0, Z0 + 3, "dark_oak_planks")
    s.fill(hall_x0, 1, Z0 + 1, hall_x1, 1, Z0 + 2, _slab("dark_oak_slab"))
    s.fill(hall_x0, 3, Z0 + 1, hall_x1, 3, Z0 + 1, "red_wool")
    for z in range(Z0 + 5, Z1 - 4, 2):
        for x in range(hall_x0 + 1, hall_x1):
            if x != (hall_x0 + hall_x1) // 2:
                s.set(x, 1, z, _stair("dark_oak_stairs", "south"))
    s.meta.rooms = [r for r in s.meta.rooms if not (hall_x0 <= r.x0 <= hall_x1)]
    # колонны на фасаде
    for x in range(X0 + 2, X1 - 1, 3):
        for y in range(1, 4):
            s.set(x, y, Z1 + 3, "quartz_pillar[axis=y]")
        s.set(x, 0, Z1 + 3, "smooth_quartz")
        s.found[Z1 + 3, x] = True
    s.fill(X0 + 1, 4, Z1 + 1, X1 - 1, 4, Z1 + 3, _slab("smooth_quartz_slab", "top"))
    sx, sy, sz = (X0 + X1) // 2, 3, Z1 + 1
    s.set(sx, sy, sz, "spruce_wall_sign[facing=south,waterlogged=false]")
    s.be[(sx, sy, sz)] = deco.sign_text(["ДОМ", "КУЛЬТУРЫ"])
    return s
