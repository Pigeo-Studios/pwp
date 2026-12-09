"""Постройка — объём блоков в локальных координатах + разметка (комнаты, двери, укрытия).

Локальные оси: x — восток, z — юг, y — вверх; y=0 — блок пола первого этажа (подвал — отрицательные y).
Ячейка -1 — «не трогать» (останется рельеф/воздух мира). Поворот — по часовой на 90°*k вокруг Y.
"""

from __future__ import annotations

from dataclasses import dataclass, field

import numpy as np

from . import blocks
from .anvil import Palette, state_str

SKIP = -1


@dataclass
class Room:
    x0: int
    z0: int
    x1: int  # включительно, внутренние клетки
    z1: int
    floor_y: int  # y блока пола
    role: str = "room"

    def cells(self):
        for z in range(self.z0, self.z1 + 1):
            for x in range(self.x0, self.x1 + 1):
                yield x, z

    @property
    def w(self):
        return self.x1 - self.x0 + 1

    @property
    def d(self):
        return self.z1 - self.z0 + 1


@dataclass
class Meta:
    rooms: list = field(default_factory=list)  # Room
    doors: list = field(default_factory=list)  # внешние двери (x, y_пола, z, dir)
    kind: str = ""
    floors: int = 1
    basement: bool = False
    attic: bool = False
    tags: set = field(default_factory=set)


class Struct:
    def __init__(self, pal: Palette, w: int, d: int, h: int, ylo: int = 0):
        self.pal = pal
        self.w, self.d, self.h, self.ylo = w, d, h, ylo
        self.a = np.full((h, d, w), SKIP, dtype=np.int32)
        # фундамент: клетки, под которыми до земли досыпается found_state
        self.found = np.zeros((d, w), dtype=bool)
        self.found_state = "stone_bricks"
        self.meta = Meta()
        self.be: dict = {}  # (x, y, z) -> доп. данные блок-сущности (текст таблички и т.п.)

    # ---------- запись ----------
    def _id(self, s):
        if isinstance(s, (int, np.integer)):
            return int(s)
        return self.pal.id(s)

    def inb(self, x, y, z):
        return 0 <= x < self.w and 0 <= z < self.d and self.ylo <= y < self.ylo + self.h

    def set(self, x, y, z, s):
        if self.inb(x, y, z):
            self.a[y - self.ylo, z, x] = self._id(s)

    def get(self, x, y, z) -> int:
        if not self.inb(x, y, z):
            return SKIP
        return int(self.a[y - self.ylo, z, x])

    def get_name(self, x, y, z) -> str:
        i = self.get(x, y, z)
        return "" if i < 0 else self.pal.short(i)

    def is_air(self, x, y, z) -> bool:
        i = self.get(x, y, z)
        return i == 0

    def fill(self, x0, y0, z0, x1, y1, z1, s):
        if x0 > x1:
            x0, x1 = x1, x0
        if y0 > y1:
            y0, y1 = y1, y0
        if z0 > z1:
            z0, z1 = z1, z0
        x0, x1 = max(x0, 0), min(x1, self.w - 1)
        z0, z1 = max(z0, 0), min(z1, self.d - 1)
        y0, y1 = max(y0, self.ylo), min(y1, self.ylo + self.h - 1)
        if x0 > x1 or y0 > y1 or z0 > z1:
            return
        self.a[y0 - self.ylo : y1 - self.ylo + 1, z0 : z1 + 1, x0 : x1 + 1] = self._id(s)

    def hollow(self, x0, y0, z0, x1, y1, z1, wall, inside="air"):
        self.fill(x0, y0, z0, x1, y1, z1, wall)
        self.fill(x0 + 1, y0, z0 + 1, x1 - 1, y1, z1 - 1, inside)

    def set_if_skip(self, x, y, z, s):
        if self.get(x, y, z) == SKIP:
            self.set(x, y, z, s)

    # ---------- поворот ----------
    def rotated(self, k: int) -> "Struct":
        k %= 4
        s = self
        for _ in range(k):
            s = s._rot_cw()
        return s

    def _rot_cw(self) -> "Struct":
        pal = self.pal
        n = Struct(pal, self.d, self.w, self.h, self.ylo)
        a = self.a.transpose(0, 2, 1)[:, :, ::-1]
        # свойства блоков
        uniq = np.unique(a)
        lut = {}
        for u in uniq:
            if u < 0:
                continue
            name, props = pal.parsed[int(u)]
            p2 = blocks.rotate_props_cw(name, props)
            lut[int(u)] = pal.id(state_str(name, p2)) if p2 != props else int(u)
        out = a.copy()
        for u, v in lut.items():
            if u != v:
                out[a == u] = v
        n.a = np.ascontiguousarray(out)
        n.found = np.ascontiguousarray(self.found.T[:, ::-1])
        n.found_state = self.found_state
        D = self.d

        def pt(x, z):
            return D - 1 - z, x

        m = Meta(kind=self.meta.kind, floors=self.meta.floors, basement=self.meta.basement,
                 attic=self.meta.attic, tags=set(self.meta.tags))
        for r in self.meta.rooms:
            ax, az = pt(r.x0, r.z0)
            bx, bz = pt(r.x1, r.z1)
            m.rooms.append(Room(min(ax, bx), min(az, bz), max(ax, bx), max(az, bz), r.floor_y, r.role))
        for (x, y, z, d) in self.meta.doors:
            nx, nz = pt(x, z)
            m.doors.append((nx, y, nz, blocks._DIR_CW[d]))
        n.meta = m
        n.be = {(pt(x, z)[0], y, pt(x, z)[1]): v for (x, y, z), v in self.be.items()}
        return n


def paste(dst: Struct, src: Struct, ox: int, oz: int, oy: int = 0, soft: bool = False):
    """Вставить src в dst со сдвигом (ox, oy, oz). SKIP из src не пишется; soft — только в SKIP dst."""
    for iy in range(src.h):
        y = src.ylo + iy + oy
        if not (dst.ylo <= y < dst.ylo + dst.h):
            continue
        dy = y - dst.ylo
        x0, z0 = max(ox, 0), max(oz, 0)
        x1, z1 = min(ox + src.w, dst.w), min(oz + src.d, dst.d)
        if x0 >= x1 or z0 >= z1:
            continue
        s = src.a[iy, z0 - oz : z1 - oz, x0 - ox : x1 - ox]
        d = dst.a[dy, z0:z1, x0:x1]
        m = s != SKIP
        if soft:
            m &= d == SKIP
        d[m] = s[m]
    x0, z0 = max(ox, 0), max(oz, 0)
    x1, z1 = min(ox + src.w, dst.w), min(oz + src.d, dst.d)
    if x0 < x1 and z0 < z1 and not soft:
        f = src.found[z0 - oz : z1 - oz, x0 - ox : x1 - ox]
        dst.found[z0:z1, x0:x1] |= f
    for (x, y, z), v in src.be.items():
        dst.be[(x + ox, y + oy, z + oz)] = v
    for r in src.meta.rooms:
        dst.meta.rooms.append(Room(r.x0 + ox, r.z0 + oz, r.x1 + ox, r.z1 + oz, r.floor_y + oy, r.role))
    for (x, y, z, d) in src.meta.doors:
        dst.meta.doors.append((x + ox, y + oy, z + oz, d))
