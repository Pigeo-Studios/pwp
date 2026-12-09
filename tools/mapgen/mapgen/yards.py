"""Усадьба: дом + двор. Забор с калиткой и воротами, дорожка к двери, палисадник, хозпостройки, огород, сад.

Канон: улица — юг (z = PD-1 — линия забора по улице). Земля двора — y=-1 (рельеф под усадьбой выровнен),
пол дома — y=0. Каждая усадьба своя: набор и место построек случайны, материалы — от дома и темы.
"""

from __future__ import annotations

import numpy as np

from . import deco, trees
from .houses import FH, M, HouseBuilder
from .struct import SKIP, Struct, paste
from .themes import wpick

GROUND = -1


def _fence_kind(rng, theme, m):
    f = wpick(rng, theme["fences"])
    gate = None
    if f.endswith("_fence"):
        gate = f.replace("_fence", "_fence_gate")
    else:
        gate = f"{m['wood']}_fence_gate"
    return f, gate


class Plot:
    def __init__(self, pal, rng, theme, kind, PW, PD, war=0.0, dd=True):
        self.pal, self.rng, self.theme, self.kind = pal, rng, theme, kind
        self.PW, self.PD, self.war = PW, PD, war
        hb = HouseBuilder(pal, rng, theme, kind, dd=dd, war=war)
        self.house = hb.build()
        self.hb = hb
        self.m = hb.m
        h = self.house
        ylo = min(h.ylo, -3)
        top = h.ylo + h.h
        self.s = Struct(pal, PW, PD, top - ylo, ylo)
        self.s.found_state = h.found_state
        self.occ = np.zeros((PD, PW), dtype=bool)  # занято (постройки, проходы)

    # ---------- раскладка ----------
    def build(self) -> Struct:
        r, s, h = self.rng, self.s, self.house
        PW, PD = self.PW, self.PD
        W, D = self.hb.W, self.hb.D
        fg = r.randint(5, 7)  # палисадник между забором и фасадом
        front_wall = PD - 1 - fg
        oz = front_wall - (M + D - 1)
        free_x = PW - 2 - W
        ox_wall = 1 + (free_x // 2 + r.randint(-free_x // 3, free_x // 3) if free_x > 2 else free_x // 2)
        ox = ox_wall - M
        paste(s, h, ox, oz)
        self.ox, self.oz = ox, oz
        # клетки дома с полями (крыльцо, свес, отмостка)
        self.occ[max(oz, 0) : oz + h.d, max(ox, 0) : ox + h.w] = True
        # двери дома снаружи
        front_door = None
        back_door = None
        for (x, y, z, d) in h.meta.doors:
            if d == "south" and front_door is None:
                front_door = (x + ox, z + oz)
            elif d == "north" and back_door is None:
                back_door = (x + ox, z + oz)
        if front_door is None:
            front_door = (ox + M + W // 2, oz + M + D - 1)
        self.front_door, self.back_door = front_door, back_door
        self._fence(front_door)
        self._path(front_door)
        self._front_garden(front_wall)
        self._backyard(oz + M)
        self._side_strips()
        return s

    def _fence(self, front_door):
        r, s = self.rng, self.s
        PW, PD = self.PW, self.PD
        fence, gate = _fence_kind(r, self.theme, self.m)
        street_fence = fence
        if r.random() < 0.3:  # по улице — штакетник другого цвета или кирпичные столбы
            street_fence = r.choice([f"{self.m['wood']}_fence", "birch_fence", "spruce_fence"])
        broken = 0.04 + self.war * 0.25
        gx = min(max(front_door[0], 2), PW - 3)
        self.gate_x = gx
        # ворота для машины (две створки) — не у всех
        car_gate = None
        if r.random() < 0.55:
            cands = [x for x in range(2, PW - 3) if abs(x - gx) >= 3]
            if cands:
                car_gate = r.choice(cands)
        self.car_gate = car_gate
        for x in range(PW):
            for z in (0, PD - 1):
                st = street_fence if z == PD - 1 else fence
                if z == PD - 1 and (x == gx or (car_gate is not None and x in (car_gate, car_gate + 1))):
                    face = "south"
                    opn = "true" if r.random() < 0.35 else "false"
                    s.set(x, 0, z, f"{gate}[facing={face},in_wall=false,open={opn},powered=false]")
                    continue
                if r.random() < broken:
                    continue
                s.set(x, 0, z, st)
                self.occ[z, x] = True
        for z in range(PD):
            for x in (0, PW - 1):
                if r.random() < broken and 0 < z < PD - 1:
                    continue
                s.set(x, 0, z, fence)
                self.occ[z, x] = True
        # калитка во двор сбоку/сзади — второй выход (не ловушка)
        bz = r.randint(1, max(1, self.oz))
        side = r.choice([0, PW - 1])
        s.set(side, 0, bz, f"{gate}[facing={'west' if side == 0 else 'east'},in_wall=false,open=true,powered=false]")
        # столбики у калитки
        if street_fence.endswith("_fence") and r.random() < 0.5:
            for x in (gx - 1, gx + 1):
                if 0 < x < PW - 1:
                    s.set(x, 0, PD - 1, self.m["plinth"])
                    s.set(x, 1, PD - 1, f"{self.m['plinth'].replace('_bricks', '_brick')}_slab[type=bottom]"
                          if "bricks" in self.m["plinth"] else "stone_slab[type=bottom]")

    def _path(self, front_door):
        r, s = self.rng, self.s
        mat = r.choice(["dirt_path", "gravel", "stone_bricks", "cobblestone", "dirt_path", "mud_bricks"])
        x, z = self.gate_x, self.PD - 1
        tx, tz = front_door
        # от калитки на север до уровня двери, потом вбок
        cells = []
        zz = z
        while zz > tz + 1:
            zz -= 1
            cells.append((x, zz))
        step = 1 if tx > x else -1
        xx = x
        while xx != tx:
            xx += step
            cells.append((xx, zz))
        for (cx, cz) in cells:
            if 0 <= cx < self.PW and 0 <= cz < self.PD and s.get(cx, 0, cz) in (SKIP, 0):
                s.set(cx, GROUND, cz, mat)
                for yy in (0, 1, 2):
                    if s.get(cx, yy, cz) == SKIP:
                        s.set(cx, yy, cz, "air")
                self.occ[cz, cx] = True
        if self.car_gate is not None:
            for zz in range(self.PD - 2, max(self.PD - 9, 1), -1):
                for cx in (self.car_gate, self.car_gate + 1):
                    if s.get(cx, 0, zz) in (SKIP, 0) and not self.occ[zz, cx]:
                        s.set(cx, GROUND, zz, "gravel" if mat != "gravel" else "coarse_dirt")
                        s.set(cx, 0, zz, "air")
                        self.occ[zz, cx] = True

    def _front_garden(self, front_wall):
        r, s = self.rng, self.s
        flowers = self.theme.get("flowers", [])
        z0, z1 = front_wall + M + 1, self.PD - 2
        for z in range(z0, z1 + 1):
            for x in range(1, self.PW - 1):
                if self.occ[z, x] or s.get(x, 0, z) not in (SKIP,):
                    continue
                v = r.random()
                if v < 0.18 and flowers:
                    f = r.choice(flowers)
                    if f in ("lilac", "rose_bush", "peony"):
                        s.set(x, 0, z, f"{f}[half=lower]")
                        s.set(x, 1, z, f"{f}[half=upper]")
                    else:
                        s.set(x, 0, z, f)
                elif v < 0.24:
                    s.set(x, 0, z, trees.leaf(r.choice(["oak", "azalea", "flowering_azalea"])))
                    self.occ[z, x] = True
        # дерево в палисаднике
        if r.random() < 0.5:
            x = r.choice([2, self.PW - 3])
            z = min(self.PD - 3, z0 + 1)
            if not self.occ[z, x]:
                paste(s, trees.make(self.pal, r, r.choice(["apple", "birch", "oak"])),
                      x - 3, z - 3, 0, soft=True)
        # лавочка у забора снаружи нельзя (за пределами участка) — ставим внутри у калитки
        if r.random() < 0.4:
            bx = self.gate_x + r.choice([-2, 2])
            bz = self.PD - 2
            if 0 < bx < self.PW - 1 and not self.occ[bz, bx]:
                s.set(bx, 0, bz, f"{self.m['wood']}_stairs[facing=south,half=bottom,shape=straight,waterlogged=false]")
                self.occ[bz, bx] = True

    def _side_strips(self):
        r, s = self.rng, self.s
        # кусты вдоль боковых заборов
        for z in range(2, self.PD - 2):
            for x in (1, self.PW - 2):
                if not self.occ[z, x] and s.get(x, 0, z) == SKIP and r.random() < 0.12:
                    s.set(x, 0, z, trees.leaf(r.choice(["oak", "azalea", "birch"])))

    # ---------- задний двор ----------
    def _backyard(self, back_wall_z):
        r = self.rng
        y_z1 = back_wall_z - 3  # до заднего крыльца
        if y_z1 < 3:
            return
        items = [("shed", 0.85), ("outhouse", 0.55), ("woodpile", 0.6), ("garden", 0.75), ("well", 0.35),
                 ("greenhouse", 0.2), ("doghouse", 0.25), ("coop", 0.25), ("trees", 0.8), ("hay", 0.2),
                 ("junk", 0.35), ("car", 0.12 + self.war * 0.2)]
        r.shuffle(items)
        for name, p in items:
            if r.random() < p:
                getattr(self, "_y_" + name)(1, 1, self.PW - 2, y_z1)

    def _find(self, w, d, x0, z0, x1, z1, tries=40, pad=1):
        r = self.rng
        for _ in range(tries):
            if x1 - x0 + 1 < w or z1 - z0 + 1 < d:
                return None
            x = r.randint(x0, x1 - w + 1)
            z = r.randint(z0, z1 - d + 1)
            a = self.occ[max(z - pad, 0) : z + d + pad, max(x - pad, 0) : x + w + pad]
            if not a.any():
                return x, z
        return None

    def _claim(self, x, z, w, d):
        self.occ[z : z + d, x : x + w] = True

    def _y_shed(self, x0, z0, x1, z1):
        r = self.rng
        w, d = r.randint(4, 6), r.randint(4, 5)
        pos = self._find(w, d, x0, z0, x1, z1)
        if not pos:
            return
        x, z = pos
        sh = shed(self.pal, r, w, d, self.m)
        paste(self.s, sh, x, z)
        self._claim(x, z, w, d)
        # перед дверью (юг) — пусто
        self.occ[min(z + d, self.PD - 1), x : x + w] = True

    def _y_outhouse(self, x0, z0, x1, z1):
        pos = self._find(3, 3, x0, z0, x1, z1)
        if not pos:
            return
        x, z = pos
        paste(self.s, outhouse(self.pal, self.rng, self.m), x, z)
        self._claim(x, z, 3, 4)

    def _y_woodpile(self, x0, z0, x1, z1):
        r = self.rng
        L = r.randint(3, 5)
        pos = self._find(L, 2, x0, z0, x1, z1)
        if not pos:
            return
        x, z = pos
        wood = r.choice(["oak", "birch", "spruce"])
        s = self.s
        for i in range(L):
            for y in range(0, r.randint(1, 2) + 1):
                s.set(x + i, y, z, f"{wood}_log[axis=z]")
        for i in range(L):
            s.set(x + i, 3, z, f"{self.m['wood']}_slab[type=bottom,waterlogged=false]")
            s.set(x + i, 3, z + 1, f"{self.m['wood']}_slab[type=bottom,waterlogged=false]")
        for xx in (x, x + L - 1):
            s.set(xx, 0, z + 1, f"{self.m['wood']}_fence")
            s.set(xx, 1, z + 1, f"{self.m['wood']}_fence")
            s.set(xx, 2, z + 1, f"{self.m['wood']}_fence")
        s.set(x + 1, 0, z + 1, "chopping_block" if False else f"{wood}_log[axis=y]")
        self._claim(x, z, L, 2)

    def _y_garden(self, x0, z0, x1, z1):
        r = self.rng
        w, d = r.randint(5, 10), r.randint(4, 8)
        pos = self._find(w, d, x0, z0, x1, z1, pad=0)
        if not pos:
            w, d = 4, 4
            pos = self._find(w, d, x0, z0, x1, z1, pad=0)
            if not pos:
                return
        x, z = pos
        s = self.s
        crops = self.theme.get("crops", ["wheat[age=7]"])
        along_x = r.random() < 0.5
        for zz in range(z, z + d):
            for xx in range(x, x + w):
                row = (zz - z) if along_x else (xx - x)
                if row % 3 == 2:
                    s.set(xx, GROUND, zz, "dirt_path" if r.random() < 0.7 else "coarse_dirt")
                    s.set(xx, 0, zz, "air")
                    continue
                crop = crops[(row // 3) % len(crops)]
                s.set(xx, GROUND, zz, "farmland[moisture=7]")
                s.set(xx, 0, zz, crop if r.random() < 0.92 else "air")
        # чучело или компостер
        if r.random() < 0.35:
            cx, cz = x + w // 2, z + d // 2
            s.set(cx, GROUND, cz, "coarse_dirt")
            s.set(cx, 0, cz, f"{self.m['wood']}_fence")
            s.set(cx, 1, cz, "hay_block[axis=y]")
            s.set(cx, 2, cz, "carved_pumpkin[facing=south]")
        if r.random() < 0.5:
            s.set(x, 0, z, "composter[level=4]")
        self._claim(x, z, w, d)

    def _y_well(self, x0, z0, x1, z1):
        pos = self._find(3, 3, x0, z0, x1, z1)
        if not pos:
            return
        x, z = pos
        s = self.s
        st = self.rng.choice(["cobblestone", "mossy_cobblestone", "stone_bricks"])
        for dz in range(3):
            for dx in range(3):
                if (dx, dz) == (1, 1):
                    s.set(x + 1, GROUND, z + 1, "water[level=0]")
                    s.set(x + 1, GROUND - 1, z + 1, "water[level=0]")
                    s.set(x + 1, 0, z + 1, "air")
                else:
                    s.set(x + dx, GROUND, z + dz, st)
                    s.set(x + dx, 0, z + dz, st if (dx + dz) % 2 else f"{st.replace('stone_bricks', 'stone_brick')}_wall"
                          if st == "stone_bricks" else f"{st}_wall")
        for dx, dz in ((0, 0), (2, 2)):
            s.set(x + dx, 1, z + dz, f"{self.m['wood']}_fence")
            s.set(x + dx, 2, z + dz, f"{self.m['wood']}_fence")
        for dz in range(3):
            for dx in range(3):
                s.set(x + dx, 3, z + dz, f"{self.m['wood']}_slab[type=bottom,waterlogged=false]")
        s.set(x + 1, 2, z + 1, "chain[axis=y,waterlogged=false]")
        self._claim(x, z, 3, 3)

    def _y_greenhouse(self, x0, z0, x1, z1):
        r = self.rng
        w, d = r.randint(4, 5), r.randint(6, 8)
        pos = self._find(w, d, x0, z0, x1, z1)
        if not pos:
            return
        x, z = pos
        paste(self.s, greenhouse(self.pal, r, w, d, self.theme), x, z)
        self._claim(x, z, w, d + 1)

    def _y_doghouse(self, x0, z0, x1, z1):
        pos = self._find(2, 3, x0, z0, x1, z1)
        if not pos:
            return
        x, z = pos
        s, m = self.s, self.m
        for dx in range(2):
            s.set(x + dx, 0, z, f"{m['wood']}_planks")
            s.set(x + dx, 0, z + 1, f"{m['wood']}_planks" if dx == 0 else "air")
            s.set(x + dx, 1, z, f"{m['wood']}_stairs[facing=south,half=bottom,shape=straight,waterlogged=false]")
            s.set(x + dx, 1, z + 1, f"{m['wood']}_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]")
        s.set(x, 0, z + 2, "cauldron" if self.rng.random() < 0.3 else SKIP)
        self._claim(x, z, 2, 3)

    def _y_coop(self, x0, z0, x1, z1):
        r = self.rng
        w, d = 5, 5
        pos = self._find(w, d, x0, z0, x1, z1)
        if not pos:
            return
        x, z = pos
        s, m = self.s, self.m
        for dz in range(d):
            for dx in range(w):
                edge = dx in (0, w - 1) or dz in (0, d - 1)
                if edge:
                    s.set(x + dx, 0, z + dz, f"{m['wood']}_fence")
        s.set(x + w // 2, 0, z + d - 1,
              f"{m['wood']}_fence_gate[facing=south,in_wall=false,open=false,powered=false]")
        # курятник в углу
        for dx in (1, 2):
            s.set(x + dx, 0, z + 1, "hay_block[axis=y]")
            s.set(x + dx, 1, z + 1, f"{m['wood']}_slab[type=bottom,waterlogged=false]")
        s.set(x + 3, 0, z + 1, "barrel[facing=up,open=false]")
        self._claim(x, z, w, d)

    def _y_trees(self, x0, z0, x1, z1):
        r = self.rng
        for _ in range(r.randint(1, 4)):
            pos = self._find(1, 1, x0 + 1, z0 + 1, x1 - 1, z1 - 1, pad=2)
            if not pos:
                return
            x, z = pos
            t = trees.make(self.pal, r, r.choice(["apple", "apple", "oak", "birch", "poplar"]))
            paste(self.s, t, x - t.w // 2, z - t.d // 2, 0, soft=True)
            self._claim(x, z, 1, 1)

    def _y_hay(self, x0, z0, x1, z1):
        pos = self._find(3, 2, x0, z0, x1, z1)
        if not pos:
            return
        x, z = pos
        s = self.s
        for dx in range(3):
            for dz in range(2):
                s.set(x + dx, 0, z + dz, "hay_block[axis=y]")
        s.set(x + 1, 1, z, "hay_block[axis=x]")
        self._claim(x, z, 3, 2)

    def _y_junk(self, x0, z0, x1, z1):
        r = self.rng
        for _ in range(r.randint(1, 3)):
            pos = self._find(1, 1, x0, z0, x1, z1, pad=1)
            if not pos:
                return
            x, z = pos
            name = r.choice(["oildrum", "woodencrate", "plasticbox", "woodenpallets", "gastank", "toolbox"])
            if deco.dd_put(self.s, name, x, 0, z, r.choice(["north", "south", "east", "west"])):
                self._claim(x, z, 1, 1)

    def _y_car(self, x0, z0, x1, z1):
        pos = self._find(3, 3, x0, z0, x1, z1)
        if not pos:
            return
        x, z = pos
        if deco.dd_put(self.s, self.rng.choice(deco.CARS), x + 1, 0, z + 1,
                       self.rng.choice(["north", "east", "south", "west"])):
            self._claim(x, z, 3, 3)


# ---------- хозпостройки ----------
def shed(pal, rng, w, d, m) -> Struct:
    """Сарай: дверь на юг, односкатная крыша, внутри хозяйство."""
    s = Struct(pal, w, d, 6, -1)
    wood = m["wood"]
    wall = rng.choice([f"{wood}_planks", f"{m['wood_dark']}_planks", "stripped_spruce_log", m["plinth"]])
    s.fill(0, 0, 0, w - 1, 2, d - 1, wall)
    s.fill(1, 0, 1, w - 2, 2, d - 2, "air")
    s.fill(0, -1, 0, w - 1, -1, d - 1, rng.choice(["cobblestone", "packed_mud", f"{wood}_planks", "gravel"]))
    dx = rng.randint(1, w - 2)
    s.set(dx, 0, d - 1, f"{m['door'].split('_door')[0]}_door[facing=north,half=lower,hinge=left,open=false,powered=false]")
    s.set(dx, 1, d - 1, f"{m['door'].split('_door')[0]}_door[facing=north,half=upper,hinge=left,open=false,powered=false]")
    # окошко
    if w > 4:
        s.set(0, 1, d // 2, "glass_pane")
    # крыша: ступени на север вниз (односкат)
    roof = m["roof"]
    for x in range(-0, w):
        for z in range(d):
            s.set(x, 3, z, f"{roof['slab']}[type=bottom,waterlogged=false]" if z < d // 2 else
                  f"{roof['slab']}[type=top,waterlogged=false]")
    # внутри
    inside = [(x, z) for x in range(1, w - 1) for z in range(1, d - 2)]
    rng.shuffle(inside)
    stuff = ["barrel[facing=up,open=false]", "chest[facing=south,type=single,waterlogged=false]", "hay_block[axis=y]",
             "composter[level=0]", "grindstone[face=floor,facing=south]", "smithing_table", "cauldron",
             f"{wood}_planks", "DD:toolbox", "DD:woodencrate", "DD:oildrum", "anvil[facing=east]", "DD:plasticbox"]
    for (x, z) in inside[: max(1, len(inside) // 2)]:
        st = rng.choice(stuff)
        if st.startswith("DD:"):
            s.set(x, 0, z, f"doomsday_decoration:{st[3:]}[facing={rng.choice(['north', 'south', 'east', 'west'])}]")
        else:
            s.set(x, 0, z, st)
    s.set(w // 2, 2, d // 2, "lantern[hanging=true,waterlogged=false]") if False else None
    return s


def outhouse(pal, rng, m) -> Struct:
    s = Struct(pal, 3, 4, 5, -1)
    wood = m["wood"]
    s.fill(0, 0, 0, 2, 2, 2, f"{wood}_planks")
    s.set(1, 0, 1, f"{wood}_trapdoor[facing=south,half=top,open=false,powered=false,waterlogged=false]")
    s.set(1, 1, 1, "air")
    s.set(1, 2, 1, "air")
    s.set(1, 0, 2, f"{wood}_door[facing=north,half=lower,hinge=left,open=false,powered=false]")
    s.set(1, 1, 2, f"{wood}_door[facing=north,half=upper,hinge=left,open=false,powered=false]")
    s.set(1, 2, 2, f"{wood}_planks")
    s.set(1, 2, 0, f"{wood}_trapdoor[facing=north,half=top,open=true,powered=false,waterlogged=false]") if False else None
    for x in range(3):
        for z in range(3):
            s.set(x, 3, z, f"{wood}_slab[type=bottom,waterlogged=false]")
    s.set(1, 3, 3, "air")
    return s


def greenhouse(pal, rng, w, d, theme) -> Struct:
    s = Struct(pal, w, d + 1, 5, -1)
    frame = rng.choice(["oak_fence", "spruce_fence", "iron_bars"])
    for z in range(d):
        for x in range(w):
            edge = x in (0, w - 1) or z in (0, d - 1)
            if edge:
                s.set(x, 0, z, "glass_pane" if (x + z) % 3 else frame)
                s.set(x, 1, z, "glass_pane")
            else:
                s.set(x, -1, z, "farmland[moisture=7]")
                s.set(x, 0, z, rng.choice(theme.get("crops", ["wheat[age=7]"])) if x % 2 else "air")
                if x % 2 == 0:
                    s.set(x, -1, z, "dirt_path")
                s.set(x, 1, z, "air")
            s.set(x, 2, z, "glass")
    s.set(w // 2, 0, d - 1, "oak_door[facing=north,half=lower,hinge=left,open=false,powered=false]")
    s.set(w // 2, 1, d - 1, "oak_door[facing=north,half=upper,hinge=left,open=false,powered=false]")
    s.set(w // 2, -1, d - 1, "dirt_path")
    return s


def build_plot(pal, rng, theme, kind, PW, PD, war=0.0, dd=True) -> Struct:
    p = Plot(pal, rng, theme, kind, PW, PD, war=war, dd=dd)
    s = p.build()
    s.meta.kind = kind
    s.meta.tags.add("plot")
    return s


def plot_size(rng, kind) -> tuple[int, int]:
    """Размер участка под тип дома (ширина по улице, глубина)."""
    base = {"dacha": (14, 20), "hata": (18, 26), "dom": (20, 28), "kirpich2": (22, 30)}[kind]
    return base[0] + rng.randint(0, 6), base[1] + rng.randint(0, 10)
