"""Проходимость для игрока (рост 2 блока): BFS по позициям «стою здесь».

Позиция (x, y, z) — ноги в клетке y: клетки y и y+1 проходимы, а под ногами опора (или это лестница-
стремянка). Ход в соседнюю клетку: тот же уровень, шаг вниз (до 3 блоков — падение), шаг вверх на 1
(ступенька или прыжок, если над головой есть место). Стремянка — вверх/вниз по столбу.
"""

from __future__ import annotations

from collections import deque

import numpy as np

from . import blocks
from .struct import SKIP, Struct


class Classes:
    """Классы блоков по палитре: passable / support / ladder (массивы bool по id)."""

    def __init__(self, pal):
        n = len(pal.states)
        self.passable = np.zeros(n + 1, dtype=bool)
        self.support = np.zeros(n + 1, dtype=bool)
        self.ladder = np.zeros(n + 1, dtype=bool)
        self.step = np.zeros(n + 1, dtype=bool)  # ступень/полублок — шаг вверх без прыжка
        for i in range(n):
            name, props = pal.parsed[i]
            s = blocks.short(name)
            p = blocks.passable(name, props)
            self.passable[i] = p
            self.support[i] = (not p) and not blocks.tall(name)
            self.ladder[i] = s == "ladder"
            self.step[i] = s.endswith("_stairs") or (s.endswith("_slab") and props.get("type") == "bottom")
        # SKIP (-1) -> последний индекс: воздух
        self.passable[n] = True


def struct_volume(s: Struct, ground: str = "dirt") -> tuple[np.ndarray, int]:
    """Объём постройки на ровной земле: SKIP -> воздух, ниже y=0 вне дома — земля, фундамент — цоколь."""
    a = s.a.copy()
    air = 0
    gid = s.pal.id(ground)
    fid = s.pal.id(s.found_state)
    for iy in range(a.shape[0]):
        y = iy + s.ylo
        layer = a[iy]
        if y <= -1:
            m = layer == SKIP
            layer[m & s.found] = fid
            layer[m & ~s.found] = gid
        else:
            layer[layer == SKIP] = air
    return a, s.ylo


class Walker:
    def __init__(self, vol: np.ndarray, ylo: int, cls: Classes):
        self.v, self.ylo, self.c = vol, ylo, cls
        self.H, self.D, self.W = vol.shape
        n = len(cls.passable) - 1
        v = np.where(vol < 0, n, vol)
        self.P = cls.passable[v]
        self.S = cls.support[v]
        self.L = cls.ladder[v]
        self.T = cls.step[v]

    def _p(self, iy, z, x):
        if iy >= self.H:
            return True
        if iy < 0 or not (0 <= z < self.D and 0 <= x < self.W):
            return False
        return bool(self.P[iy, z, x])

    def valid(self, x, iy, z):
        if not (0 <= x < self.W and 0 <= z < self.D and 1 <= iy < self.H):
            return False
        if not (self._p(iy, z, x) and self._p(iy + 1, z, x)):
            return False
        return bool(self.S[iy - 1, z, x] or self.L[iy, z, x] or self.L[iy - 1, z, x])

    def neighbors(self, x, iy, z):
        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            nx, nz = x + dx, z + dz
            if not (0 <= nx < self.W and 0 <= nz < self.D):
                continue
            if self.valid(nx, iy, nz):
                yield nx, iy, nz
                continue
            # вверх на 1: ступень или прыжок (над головой свободно)
            if self.valid(nx, iy + 1, nz) and (self.T[iy, nz, nx] or self._p(iy + 2, z, x)):
                yield nx, iy + 1, nz
                continue
            # вниз до 3 (если проход в клетку соседа на нашем уровне открыт)
            if self._p(iy, nz, nx) and self._p(iy + 1, nz, nx):
                for d in (1, 2, 3):
                    if self.valid(nx, iy - d, nz):
                        yield nx, iy - d, nz
                        break
                    if not self._p(iy - d, nz, nx):
                        break
        # стремянка
        if self.L[iy, z, x] or (iy + 1 < self.H and self.L[min(iy + 1, self.H - 1), z, x]):
            if self.valid(x, iy + 1, z):
                yield x, iy + 1, z
        if iy - 1 >= 1 and (self.L[iy - 1, z, x] or self.L[iy, z, x]) and self.valid(x, iy - 1, z):
            yield x, iy - 1, z

    def reach(self, start) -> set:
        seen = {start}
        q = deque([start])
        while q:
            p = q.popleft()
            for n in self.neighbors(*p):
                if n not in seen:
                    seen.add(n)
                    q.append(n)
        return seen

    def reach_back(self, target, universe) -> set:
        """Из каких позиций можно дойти до target (обратный BFS по графу universe)."""
        rev = {}
        for p in universe:
            for n in self.neighbors(*p):
                rev.setdefault(n, []).append(p)
        seen = {target}
        q = deque([target])
        while q:
            p = q.popleft()
            for n in rev.get(p, ()):
                if n not in seen:
                    seen.add(n)
                    q.append(n)
        return seen


def check_struct(s: Struct, pal, cls: Classes | None = None, start=None):
    """Все комнаты дома: каждая свободная клетка пола достижима снаружи и из неё можно выйти.

    Возвращает список проблем [(роль, этаж, (x, z), 'не дойти'|'не выйти')].
    """
    vol, ylo = struct_volume(s)
    if cls is None or len(cls.passable) != len(pal.states) + 1:
        cls = Classes(pal)
    w = Walker(vol, ylo, cls)
    start = (0, 0 - ylo, 0) if start is None else (start[0], start[1] - ylo, start[2])  # угол полей на уровне земли
    assert w.valid(*start), "старт вне земли"
    fwd = w.reach(start)
    back = w.reach_back(start, fwd)
    problems = []
    for r in s.meta.rooms:
        iy = r.floor_y + 1 - ylo
        cells = [(x, iy, z) for (x, z) in r.cells() if w.valid(x, iy, z)]
        if not cells:
            problems.append((r.role, r.floor_y, (r.x0, r.z0), "нет пола"))
            continue
        for c in cells:
            if c not in fwd:
                problems.append((r.role, r.floor_y, (c[0], c[2]), "не дойти"))
            elif c not in back:
                problems.append((r.role, r.floor_y, (c[0], c[2]), "не выйти"))
    return problems, fwd
