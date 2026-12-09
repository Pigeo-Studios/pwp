"""Мосты: каменный арочный (дорога), стальной ферменный, взорванный железнодорожный (пешком по обломкам).

Ось моста — x. y=0 — уровень дороги на берегах (въезды), настил поднят на rise. Под пролётами — SKIP
(остаются вода и русло), опоры досыпаются до дна фундаментом.
"""

from __future__ import annotations

import math

from .struct import Struct

OPP = {"north": "south", "south": "north", "east": "west", "west": "east"}


def _stair(name, facing, half="bottom"):
    return f"{name}[facing={facing},half={half},shape=straight,waterlogged=false]"


def _slab(name, t="bottom"):
    return f"{name}[type={t},waterlogged=false]"


def arch_bridge(pal, rng, span_len: int, width: int = 9, rise: int = 3, depth: int = 7, ramp: int = None) -> Struct:
    """span_len — длина над водой; въезды-пандусы по ramp с каждой стороны (полублоками)."""
    ramp = ramp if ramp is not None else rise * 2 + 2
    L = span_len + 2 * ramp
    stone = rng.choice(["stone_bricks", "stone_bricks", "bricks", "polished_andesite", "mossy_stone_bricks"])
    st_stairs = {"stone_bricks": "stone_brick_stairs", "bricks": "brick_stairs",
                 "polished_andesite": "polished_andesite_stairs", "mossy_stone_bricks": "mossy_stone_brick_stairs"}[stone]
    st_slab = st_stairs.replace("_stairs", "_slab")
    wall = {"stone_bricks": "stone_brick_wall", "bricks": "brick_wall", "polished_andesite": "andesite_wall",
            "mossy_stone_bricks": "mossy_stone_brick_wall"}[stone]
    road = rng.choice(["polished_andesite", "gray_concrete", "stone_bricks"])
    road_slab = {"polished_andesite": "polished_andesite_slab", "gray_concrete": "smooth_stone_slab",
                 "stone_bricks": "stone_brick_slab"}[road]
    s = Struct(pal, L, width, rise + depth + 6, -depth - 1)
    s.found_state = stone
    # профиль настила: 2*высота в полублоках
    def deck_half(x):
        if x < ramp:
            return min(2 * rise, int(round((x + 0.5) / ramp * 2 * rise)))
        if x >= L - ramp:
            return min(2 * rise, int(round((L - x - 0.5) / ramp * 2 * rise)))
        return 2 * rise

    # опоры и арки
    n_arch = max(1, round(span_len / 11))
    piers = [ramp + round(i * span_len / n_arch) for i in range(n_arch + 1)]
    for x in range(L):
        hh = deck_half(x)
        top = hh // 2  # блок дороги
        half = hh % 2
        for z in range(width):
            parapet = z in (0, width - 1)
            # тело под настилом
            if ramp <= x < L - ramp:
                # пролёт: ищем арку
                k = max(i for i in range(len(piers)) if piers[i] <= x) if x >= piers[0] else 0
                k = min(k, len(piers) - 2)
                a, b = piers[k] + 1, piers[k + 1] - 1
                cx = (a + b) / 2
                r = (b - a + 1) / 2
                crown = top - 1
                spring = crown - r
                pier = x in piers or (x - 1) in piers and False
                for y in range(-depth, top):
                    if x <= piers[k] + 0 or x >= piers[k + 1]:
                        s.set(x, y, z, stone)  # опора
                        s.found[z, x] = True
                        continue
                    dx = abs(x + 0.5 - (cx + 0.5))
                    if y >= spring:
                        inside = (y - spring) < math.sqrt(max(r * r - dx * dx, 0)) - 0.3
                        if not inside:
                            s.set(x, y, z, stone)
                # вода опор: рёбра-волнорезы
            else:
                for y in range(0, top):
                    s.set(x, y, z, stone)
                s.found[z, x] = True
            # настил
            if half:
                s.set(x, top, z, stone if parapet else road)
                s.set(x, top + 1, z, _slab(st_slab if parapet else road_slab))
                surf = top + 1
            else:
                s.set(x, top, z, stone if parapet else road)
                surf = top
            if parapet:
                s.set(x, surf + 1, z, wall)
    # волнорезы у опор
    for px in piers[1:-1]:
        for z in (-1, width):
            pass
    # фонари на парапетах
    for x in range(ramp, L - ramp, 8):
        for z in (0, width - 1):
            top = deck_half(x) // 2
            s.set(x, top + 1, z, wall)
            s.set(x, top + 2, z, wall)
            s.set(x, top + 3, z, "lantern[hanging=false,waterlogged=false]")
    s.meta.tags.add("bridge")
    return s


def truss_bridge(pal, rng, span_len: int, width: int = 7, rise: int = 1, depth: int = 7, rail=False,
                 blown: tuple | None = None, ramp: int = 3) -> Struct:
    """Ферменный стальной мост; blown=(x0, x1) — вырванный пролёт с упавшими в воду концами."""
    L = span_len + 2 * ramp
    chord = rng.choice(["gray_concrete", "black_concrete", "light_gray_concrete"]) if not rail else "gray_concrete"
    deck = "smooth_stone" if not rail else "gravel"
    s = Struct(pal, L, width, rise + depth + 10, -depth - 1)
    s.found_state = "stone_bricks"
    piers = [ramp + round(i * span_len / max(1, round(span_len / 14))) for i in range(round(span_len / 14) + 1)]
    for x in range(L):
        for z in range(width):
            if x < ramp or x >= L - ramp:
                for y in range(0, rise + 1):
                    s.set(x, y, z, "stone_bricks" if y < rise else deck)
                s.found[z, x] = True
                continue
            s.set(x, rise, z, deck if 0 < z < width - 1 else chord)
            if x in piers:
                for y in range(-depth, rise):
                    s.set(x, y, z, "stone_bricks")
                s.found[z, x] = True
        if rail and ramp <= x < L - ramp or (rail and True):
            s.set(x, rise + 1, width // 2, "rail[shape=east_west,waterlogged=false]")
    # фермы
    th = 6
    for x in range(ramp, L - ramp):
        for z in (0, width - 1):
            s.set(x, rise + 1, z, "iron_bars")
            s.set(x, rise + th, z, chord)
            k = (x - ramp) % 6
            if k == 0:
                for y in range(rise + 1, rise + th):
                    s.set(x, y, z, chord)
            else:
                yy = rise + 1 + (k if k <= 3 else 6 - k)
                s.set(x, yy, z, "iron_bars")
        if (x - ramp) % 6 == 0:
            for z in range(1, width - 1):
                s.set(x, rise + th, z, chord)
    if blown:
        x0, x1 = blown
        for x in range(x0, x1 + 1):
            for z in range(width):
                for y in range(rise, rise + th + 1):
                    s.set(x, y, z, -1)
        # упавшие концы: наклонные плиты настила в воду с каждой стороны
        steps = max(1, (x1 - x0 + 1) // 2 - 1)
        mat = "waxed_weathered_cut_copper_stairs"
        for i in range(steps):
            y = rise - 1 - i
            if y < -depth + 1:
                break
            for z in range(1, width - 1):
                s.set(x0 + i, y, z, _stair(mat, "west"))
                s.set(x1 - i, y, z, _stair(mat, "east"))
            # погнутые фермы
            s.set(x0 + i, y + 1, 0, "iron_bars")
            s.set(x1 - i, y + 1, width - 1, "iron_bars")
        s.meta.tags.add("blown")
    s.meta.tags.add("bridge")
    return s


def viaduct(pal, rng, ground, width: int = 9, rail: bool = True, pier_step: int = 15) -> Struct:
    """Кирпичный арочный виадук. ground[x] — высота земли под осью относительно настила (y=0 — блок настила,
    отрицательная — глубже). Опоры уходят до земли (фундамент), между ними полуциркульные арки под настилом,
    у глубоких пролётов — второй ярус арок-распорок. На двух опорах — стремянка с люком в настиле."""
    L = len(ground)
    depth = max(2, -min(ground) + 1)
    s = Struct(pal, L, width, depth + 8, -depth - 1)
    brick = rng.choice(["bricks", "bricks", "mud_bricks"])
    trim = "stone_bricks"
    wall = {"bricks": "brick_wall", "mud_bricks": "mud_brick_wall"}[brick]
    s.found_state = brick
    # опоры: по краям — устои, между ними через pier_step
    n = max(1, round((L - 6) / pier_step))
    piers = [0] + [round(3 + i * (L - 6) / n) for i in range(1, n)] + [L - 3]
    pier_cells = set()
    for px in piers:
        for x in range(px, min(px + 3, L)):
            pier_cells.add(x)
    deep_tier = depth > 22
    for x in range(L):
        g = ground[x]
        for z in range(width):
            s.set(x, -1, z, trim if z in (0, width - 1) else brick)  # плита под настилом
        if x in pier_cells or g >= -3:
            for z in range(width):
                for y in range(max(g + 1, -depth), -1):
                    s.set(x, y, z, brick)
                s.found[z, x] = True
            continue
        # пролёт: ближайшие опоры
        left = max(px + 2 for px in piers if px + 2 < x)
        right = min(px for px in piers if px > x)
        a, b = left + 1, right - 1
        r = (b - a + 1) / 2
        cx = (a + b) / 2
        crown = -2
        spring = crown - r
        dx = abs(x - cx)
        yarch = spring + math.sqrt(max(r * r - dx * dx, 0.0))
        gmin = min(ground[a : b + 1])
        ytie = (gmin + spring) / 2 + 0.5 * math.sqrt(max(r * r - dx * dx, 0.0)) * 0.5
        for z in range(width):
            for y in range(max(g + 1, -depth), -1):
                if y >= yarch - 0.2:
                    s.set(x, y, z, brick)
                elif deep_tier and ytie <= y <= ytie + 1.2 and y > g + 4:
                    s.set(x, y, z, brick)
    # карниз и настил
    deck = "gravel" if rail else "polished_andesite"
    for x in range(L):
        for z in range(width):
            if z in (0, width - 1):
                s.set(x, 0, z, trim)
                s.set(x, 1, z, wall)
            else:
                s.set(x, 0, z, deck)
        if rail:
            s.set(x, 1, width // 2, "rail[shape=east_west,waterlogged=false]")
    for x in range(4, L - 4, 16):
        for z in (0, width - 1):
            s.set(x, 2, z, wall)
            s.set(x, 3, z, "lantern[hanging=false,waterlogged=false]")
    # стремянки: на западной грани двух внутренних опор, люк в настиле у парапета
    inner = [px for px in piers[1:-1] if ground[px] < -8]
    for px in inner[:: max(1, len(inner) // 2)][:2]:
        lx = px - 1
        if lx < 0:
            continue
        g = max(ground[lx], -depth)
        for y in range(g + 1, 1):
            s.set(lx, y, 1, _ladder_w())
        s.set(lx, 1, 1, "air")
    s.meta.tags.add("bridge")
    s.meta.tags.add("viaduct")
    return s


def _ladder_w():
    return "ladder[facing=west,waterlogged=false]"
