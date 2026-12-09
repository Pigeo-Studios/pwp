"""Деревья и кусты — постройки «мягкие»: ставятся только в воздух и траву, листва постоянная (не опадает).

y=0 постройки — первый блок ствола (на блок выше земли).
"""

from __future__ import annotations

import math

from .struct import Struct

LOG = "{w}_log[axis=y]"


def leaf(kind: str) -> str:
    return f"{kind}_leaves[distance=1,persistent=true,waterlogged=false]"


def _blob(s: Struct, cx, cy, cz, rx, ry, rz, state, rng, holes=0.12):
    for y in range(int(cy - ry - 1), int(cy + ry + 2)):
        for z in range(int(cz - rz - 1), int(cz + rz + 2)):
            for x in range(int(cx - rx - 1), int(cx + rx + 2)):
                d = ((x - cx) / rx) ** 2 + ((y - cy) / ry) ** 2 + ((z - cz) / rz) ** 2
                if d <= 1.0:
                    if d > 0.55 and rng.random() < holes:
                        continue
                    if s.get(x, y, z) in (-1, 0):
                        s.set(x, y, z, state)


def _trunk(s, x, z, h, wood, y0=0):
    for y in range(y0, y0 + h):
        s.set(x, y, z, LOG.format(w=wood))


def oak(pal, rng, wood="oak", leaves="oak", small=False):
    h = rng.randint(3, 4) if small else rng.randint(4, 6)
    r = rng.uniform(1.8, 2.4) if small else rng.uniform(2.4, 3.4)
    R = int(r) + 2
    s = Struct(pal, 2 * R + 1, 2 * R + 1, h + int(r) + 4, 0)
    c = R
    _trunk(s, c, c, h, wood)
    _blob(s, c, h - 0.5, c, r, r * 0.8, r, leaf(leaves), rng)
    # пара веток с собственной кроной
    for _ in range(rng.randint(0, 2)):
        a = rng.uniform(0, 2 * math.pi)
        bx, bz = c + round(math.cos(a) * r * 0.7), c + round(math.sin(a) * r * 0.7)
        by = max(3, h - rng.randint(1, 2))
        ax = "x" if abs(bx - c) >= abs(bz - c) else "z"
        s.set(bx, by, bz, f"{wood}_log[axis={ax}]")
        _blob(s, bx, by + 1, bz, 1.6, 1.2, 1.6, leaf(leaves), rng, holes=0.2)
    return s


def apple(pal, rng):
    s = oak(pal, rng, small=True)
    # цвет и «плоды»: часть листвы — цветущая азалия
    pal_bloom = pal.id(leaf("flowering_azalea"))
    pal_oak = pal.id(leaf("oak"))
    m = s.a == pal_oak
    import numpy as np
    pick = m & (np.random.default_rng(rng.randint(0, 1 << 30)).random(s.a.shape) < 0.22)
    s.a[pick] = pal_bloom
    return s


def birch(pal, rng):
    h = rng.randint(6, 9)
    s = Struct(pal, 7, 7, h + 4, 0)
    _trunk(s, 3, 3, h, "birch")
    _blob(s, 3, h - 1.5, 3, rng.uniform(1.7, 2.3), 2.6, rng.uniform(1.7, 2.3), leaf("birch"), rng)
    return s


def poplar(pal, rng):
    h = rng.randint(9, 12)
    s = Struct(pal, 5, 5, h + 4, 0)
    _trunk(s, 2, 2, h, "oak")
    _blob(s, 2, h / 2 + 1.5, 2, 1.4, h / 2 + 0.5, 1.4, leaf("oak"), rng, holes=0.08)
    return s


def spruce(pal, rng, big=False):
    h = rng.randint(10, 14) if big else rng.randint(7, 10)
    R = 4 if big else 3
    s = Struct(pal, 2 * R + 1, 2 * R + 1, h + 3, 0)
    c = R
    _trunk(s, c, c, h, "spruce")
    lf = leaf("spruce")
    y = h + 1
    s.set(c, y, c, lf)
    s.set(c, h, c, lf)
    rad = 0.5
    for yy in range(h - 1, 1, -1):
        rad = min(R, rad + (0.55 if (h - yy) % 2 else 0.25))
        rr = rad if (h - yy) % 3 else rad * 0.6
        for z in range(-R, R + 1):
            for x in range(-R, R + 1):
                if x * x + z * z <= rr * rr + 0.3 and (x, z) != (0, 0):
                    s.set(c + x, yy, c + z, lf)
    return s


def willow(pal, rng):
    h = rng.randint(4, 5)
    R = 5
    s = Struct(pal, 2 * R + 1, 2 * R + 1, h + 5, 0)
    c = R
    _trunk(s, c, c, h + 1, "oak")
    lf = leaf("oak")
    _blob(s, c, h + 0.5, c, 3.8, 1.6, 3.8, lf, rng, holes=0.05)
    # свисающие пряди
    for z in range(1, 2 * R):
        for x in range(1, 2 * R):
            d = math.hypot(x - c, z - c)
            if 2.5 < d <= 3.9 and rng.random() < 0.55:
                for y in range(h - rng.randint(1, 3), h + 1):
                    if s.get(x, y, z) in (-1, 0):
                        s.set(x, y, z, lf)
    return s


def dead(pal, rng):
    h = rng.randint(4, 7)
    s = Struct(pal, 5, 5, h + 2, 0)
    _trunk(s, 2, 2, h, rng.choice(["oak", "dark_oak", "spruce"]))
    for _ in range(rng.randint(1, 3)):
        dx, dz = rng.choice([(1, 0), (-1, 0), (0, 1), (0, -1)])
        y = rng.randint(h // 2, h - 1)
        s.set(2 + dx, y, 2 + dz, f"oak_log[axis={'x' if dx else 'z'}]")
    return s


def bush(pal, rng, kind=None):
    kind = kind or rng.choice(["oak", "azalea", "birch", "spruce", "flowering_azalea"])
    big = rng.random() < 0.4
    s = Struct(pal, 3, 3, 2, 0)
    s.set(1, 0, 1, leaf(kind))
    for (dx, dz) in ((1, 0), (-1, 0), (0, 1), (0, -1)):
        if big or rng.random() < 0.45:
            s.set(1 + dx, 0, 1 + dz, leaf(kind))
    if big and rng.random() < 0.6:
        s.set(1, 1, 1, leaf(kind))
    return s


def acacia(pal, rng):
    """Белая акация степных сёл: наклонный ствол, раскидистая плоская крона."""
    h = rng.randint(4, 6)
    r = rng.uniform(2.6, 3.6)
    R = int(r) + 3
    s = Struct(pal, 2 * R + 1, 2 * R + 1, h + 5, 0)
    c = R
    dx, dz = rng.choice([(1, 0), (-1, 0), (0, 1), (0, -1)])
    x, z = c, c
    for y in range(h):
        if y == h // 2 + 1:
            x, z = x + dx, z + dz
        s.set(x, y, z, LOG.format(w="acacia"))
    _blob(s, x, h, z, r, 1.3, r, leaf("acacia"), rng, holes=0.18)
    if rng.random() < 0.6:
        bx, bz = c - dx * 2, c - dz * 2
        s.set(c - dx, h // 2, c - dz, f"acacia_log[axis={'x' if dx else 'z'}]")
        _blob(s, bx, h // 2 + 1.5, bz, 1.8, 1.0, 1.8, leaf("acacia"), rng, holes=0.2)
    return s


TREES = {"acacia": acacia, "oak": oak, "birch": birch, "apple": apple, "poplar": poplar, "spruce": spruce, "willow": willow,
         "dead": dead}


def make(pal, rng, kind: str):
    if kind == "spruce_big":
        return spruce(pal, rng, big=True)
    if kind == "bush":
        return bush(pal, rng)
    return TREES[kind](pal, rng)
