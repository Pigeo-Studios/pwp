"""План мира (рельеф, покрытие, вода, постройки) и его запись регионами.

План — массивы на всю карту [z, x]: высота верхнего блока, блок покрытия, уровень воды, занятость.
Постройки — список (Struct, x, y, z) в мировых координатах (x, z — угол массива, y — уровень y=0 постройки).
Запись идёт по регионам 512x512: рельеф -> трава/цветы -> постройки -> деревья -> соединения заборов.
"""

from __future__ import annotations

import os
import time

import numpy as np

from . import anvil, blocks
from .anvil import STORE_H, STORE_Y0, Palette
from .struct import SKIP, Struct
from .terrain import Grid

FREE, ROAD, RIVER, PLOT, BUILD, MAIN, FIELD, SPECIAL, FOREST, YARD = range(10)


class Placement:
    __slots__ = ("s", "x", "y", "z", "soft", "name")

    def __init__(self, s: Struct, x: int, y: int, z: int, soft: bool = False, name: str = ""):
        self.s, self.x, self.y, self.z, self.soft, self.name = s, x, y, z, soft, name

    def bbox(self):
        return self.x, self.z, self.x + self.s.w - 1, self.z + self.s.d - 1


class Plan:
    def __init__(self, ext: int, theme: dict, seed: int, pal: Palette | None = None):
        self.ext = ext
        self.n = 2 * ext
        self.grid = Grid(-ext, -ext, self.n)
        self.theme = theme
        self.seed = seed
        self.pal = pal or Palette()
        n = self.n
        self.h = np.zeros((n, n), dtype=np.float32)
        self.surf = np.full((n, n), self.pal.id(theme["surface"]), dtype=np.uint16)
        self.sub = np.full((n, n), self.pal.id(theme["subsurface"]), dtype=np.uint16)
        # голая порода: верх колонки (поверхность и подпочва) — пласты по высоте, а не surf/sub (обрывы полосами)
        self.bare = np.zeros((n, n), dtype=bool)
        self.water = np.zeros((n, n), dtype=np.int16)
        self.zone = np.zeros((n, n), dtype=np.uint8)
        self.plants = np.ones((n, n), dtype=np.float32)  # плотность травы/цветов 0..1
        self.over = np.zeros((n, n), dtype=np.uint16)  # блок над поверхностью (посевы, плиты дорог, рельсы)
        self.over2 = np.zeros((n, n), dtype=np.uint16)  # второй блок (верх подсолнуха)
        self.places: list[Placement] = []
        self.be_extra: dict[tuple[int, int, int], dict] = {}
        self.features: dict = {}  # точки, мейны и т.п. для map_config
        self.biome = theme["biome"]

    # ---- координаты ----
    def ix(self, x):
        return int(round(x)) + self.ext

    def iz(self, z):
        return int(round(z)) + self.ext

    def height_at(self, x, z) -> int:
        i, k = self.iz(z), self.ix(x)
        if 0 <= i < self.n and 0 <= k < self.n:
            return int(self.h[i, k])
        return 64

    def rect_zone(self, x0, z0, x1, z1):
        a, b = self.iz(z0), self.iz(z1)
        c, d = self.ix(x0), self.ix(x1)
        a, c = max(a, 0), max(c, 0)
        b, d = min(b, self.n - 1), min(d, self.n - 1)
        return self.zone[a : b + 1, c : d + 1]

    def rect_free(self, x0, z0, x1, z1, allowed=(FREE, FIELD)) -> bool:
        z = self.rect_zone(x0, z0, x1, z1)
        if z.size == 0:
            return False
        if self.iz(z0) < 0 or self.ix(x0) < 0 or self.iz(z1) >= self.n or self.ix(x1) >= self.n:
            return False
        return bool(np.isin(z, allowed).all())

    def mark(self, x0, z0, x1, z1, zone):
        self.rect_zone(x0, z0, x1, z1)[:] = zone

    def place(self, s: Struct, x: int, y: int, z: int, soft=False, name=""):
        self.places.append(Placement(s, x, y, z, soft, name))

    # ---------------- запись ----------------
    def write(self, out_dir: str, log=print):
        os.makedirs(os.path.join(out_dir, "region"), exist_ok=True)
        pal = self.pal
        hi = np.round(self.h).astype(np.int32)
        r0 = (-self.ext) >> 9
        r1 = (self.ext - 1) >> 9
        # разложим постройки по регионам
        by_region: dict = {}
        for p in self.places:
            x0, z0, x1, z1 = p.bbox()
            for rx in range(x0 >> 9, (x1 >> 9) + 1):
                for rz in range(z0 >> 9, (z1 >> 9) + 1):
                    by_region.setdefault((rx, rz), []).append(p)
        rng = np.random.default_rng(self.seed + 7)
        plants = self._plant_ids()
        total = 0
        for rz in range(r0, r1 + 1):
            for rx in range(r0, r1 + 1):
                t = time.time()
                n = self._write_region(out_dir, rx, rz, hi, by_region.get((rx, rz), []), rng, plants)
                total += n
                log(f"  регион {rx},{rz}: {n} чанков, {time.time() - t:.1f} с")
        return total

    def _rock_by_y(self):
        """Порода по высоте: тема может задать пласты (мел с прослойками) — видны в обрывах."""
        pal = self.pal
        st = self.theme.get("strata")
        ys = np.arange(STORE_H) + STORE_Y0
        out = np.full(STORE_H, pal.id(self.theme["rock"]), dtype=np.uint16)
        if not st:
            return out
        below, y0 = st["below"]
        out[:] = pal.id(st["base"])
        k = (ys - y0) % st["period"]
        for (off, blk) in st["bands"]:
            out[k == off] = pal.id(blk)
        out[ys < y0] = pal.id(below)
        return out

    def _plant_ids(self):
        pal = self.pal
        th = self.theme
        short = [pal.id("grass")] * 12 + [pal.id("fern")] * 1
        tall_lo = pal.id("tall_grass[half=lower]")
        tall_hi = pal.id("tall_grass[half=upper]")
        flowers = [pal.id(f) for f in th.get("flowers", []) if f not in ("lilac", "rose_bush", "peony")]
        return {"short": np.array(short, dtype=np.uint16), "tall": (tall_lo, tall_hi),
                "flowers": np.array(flowers or short, dtype=np.uint16)}

    def _write_region(self, out_dir, rx, rz, hi, places, rng, plants) -> int:
        pal = self.pal
        wx0, wz0 = rx * 512, rz * 512
        # пересечение региона с картой
        gx0 = max(wx0, -self.ext)
        gz0 = max(wz0, -self.ext)
        gx1 = min(wx0 + 512, self.ext)
        gz1 = min(wz0 + 512, self.ext)
        if gx0 >= gx1 or gz0 >= gz1:
            return 0
        # объём региона (по чанкам карты)
        W, D = gx1 - gx0, gz1 - gz0
        sl = (slice(gz0 + self.ext, gz1 + self.ext), slice(gx0 + self.ext, gx1 + self.ext))
        h = hi[sl]
        surf = self.surf[sl]
        sub = self.sub[sl]
        water = self.water[sl]
        y = (np.arange(STORE_H, dtype=np.int32) + STORE_Y0)[:, None, None]
        hh = h[None]
        vol = np.zeros((STORE_H, D, W), dtype=np.uint16)
        deep = y <= hh - 4
        vol[deep] = np.broadcast_to(self._rock_by_y()[:, None, None], vol.shape)[deep]
        del deep
        m = (y > hh - 4) & (y < hh)
        vol[m] = np.broadcast_to(sub[None], vol.shape)[m]
        m = y == hh
        vol[m] = np.broadcast_to(surf[None], vol.shape)[m]
        bare = self.bare[sl]
        if bare.any():
            m = (y > hh - 4) & (y <= hh) & bare[None]
            vol[m] = np.broadcast_to(self._rock_by_y()[:, None, None], vol.shape)[m]
        wid = pal.id("water[level=0]")
        m = (y > hh) & (y <= water[None])
        vol[m] = wid
        del m
        # трава и цветы
        grass_ids = {pal.id("grass_block"), pal.id("podzol")}
        dens = self.plants[sl]
        is_grass = np.isin(surf, list(grass_ids)) & (water <= h)
        r = rng.random(h.shape)
        put_short = is_grass & (r < 0.33 * dens)
        put_tall = is_grass & (r >= 0.33 * dens) & (r < 0.40 * dens)
        put_flower = is_grass & (r >= 0.40 * dens) & (r < 0.43 * dens)
        zz, xx = np.nonzero(put_short)
        vol_y = h[zz, xx] + 1 - STORE_Y0
        ok = vol_y < STORE_H
        vol[vol_y[ok], zz[ok], xx[ok]] = plants["short"][rng.integers(0, len(plants["short"]), ok.sum())]
        zz, xx = np.nonzero(put_flower)
        vol_y = h[zz, xx] + 1 - STORE_Y0
        vol[vol_y, zz, xx] = plants["flowers"][rng.integers(0, len(plants["flowers"]), len(zz))]
        zz, xx = np.nonzero(put_tall)
        vol_y = h[zz, xx] + 1 - STORE_Y0
        vol[vol_y, zz, xx] = plants["tall"][0]
        vol[vol_y + 1, zz, xx] = plants["tall"][1]
        # посевы, плиты, рельсы
        for arr, dy in ((self.over[sl], 1), (self.over2[sl], 2)):
            zz, xx = np.nonzero(arr)
            if len(zz):
                vy = h[zz, xx] + dy - STORE_Y0
                ok = (vy >= 0) & (vy < STORE_H)
                vol[vy[ok], zz[ok], xx[ok]] = arr[zz[ok], xx[ok]]

        # постройки: сначала жёсткие, потом мягкие (деревья)
        plant_ids = np.zeros(len(pal.states) + 4096, dtype=bool)
        for i in range(len(pal.states)):
            nm = pal.short(i)
            plant_ids[i] = nm in blocks.SMALL_PLANTS or nm in blocks.TALL_PLANTS
        for p in sorted(places, key=lambda q: q.soft):
            self._stamp(vol, gx0, gz0, h, p, plant_ids)
        # соединения заборов/стёкол/стен
        connect(vol, pal)
        # запись чанков
        be_ids = pal.be_ids()
        rf = anvil.RegionFile(os.path.join(out_dir, "region", f"r.{rx}.{rz}.mca"))
        count = 0
        for cz in range(gz0 >> 4, (gz1 - 1 >> 4) + 1):
            for cx in range(gx0 >> 4, (gx1 - 1 >> 4) + 1):
                lx, lz = cx * 16 - gx0, cz * 16 - gz0
                col = vol[:, lz : lz + 16, lx : lx + 16]
                if col.shape[1:] != (16, 16):
                    full = np.zeros((STORE_H, 16, 16), dtype=np.uint16)
                    full[:, : col.shape[1], : col.shape[2]] = col
                    col = full
                root = anvil.chunk_nbt(cx, cz, col, pal, self.biome, be_ids)
                self._be_extra(root)
                rf.put(cx, cz, root)
                count += 1
        rf.write()
        return count

    def _be_extra(self, root):
        if not self.be_extra:
            return
        for be in root["block_entities"].items:
            k = (be["x"], be["y"], be["z"])
            extra = self.be_extra.get(k)
            if extra:
                be.update(extra)

    def _stamp(self, vol, gx0, gz0, h, p: Placement, plant_ids):
        s = p.s
        for (bx, by, bz), v in s.be.items():
            self.be_extra[(p.x + bx, p.y + by, p.z + bz)] = v
        D, W = vol.shape[1], vol.shape[2]
        # пересечение в мировых xz
        x0 = max(p.x, gx0)
        z0 = max(p.z, gz0)
        x1 = min(p.x + s.w, gx0 + W)
        z1 = min(p.z + s.d, gz0 + D)
        if x0 >= x1 or z0 >= z1:
            return
        sx0, sz0 = x0 - p.x, z0 - p.z
        vx0, vz0 = x0 - gx0, z0 - gz0
        w, d = x1 - x0, z1 - z0
        # фундамент: от земли до y-1
        if s.found.any():
            f = s.found[sz0 : sz0 + d, sx0 : sx0 + w]
            fid = self.pal.id(s.found_state)
            zz, xx = np.nonzero(f)
            for z, x in zip(zz, xx):
                top = h[vz0 + z, vx0 + x]
                for yy in range(top + 1, p.y):
                    iy = yy - STORE_Y0
                    if 0 <= iy < STORE_H:
                        cur = vol[iy, vz0 + z, vx0 + x]
                        if cur == 0 or plant_ids[cur] or self.pal.short(int(cur)) == "water":
                            vol[iy, vz0 + z, vx0 + x] = fid
        # слои
        for iy in range(s.h):
            wy = p.y + s.ylo + iy
            vy = wy - STORE_Y0
            if not (0 <= vy < STORE_H):
                continue
            src = s.a[iy, sz0 : sz0 + d, sx0 : sx0 + w]
            dst = vol[vy, vz0 : vz0 + d, vx0 : vx0 + w]
            m = src != SKIP
            if p.soft:
                m &= (dst == 0) | plant_ids[dst]
            if m.any():
                dst[m] = src[m].astype(np.uint16)
        # стереть траву над полом постройки не нужно — внутри стоит явный воздух


def connect(vol: np.ndarray, pal: Palette):
    """Соединения заборов, стёкол-панелей, стен по соседям (как после обновления блоков)."""
    n = len(pal.states)
    fam = np.zeros(n + 1, dtype=np.uint8)  # 1 забор, 2 панель, 3 стена
    full = np.zeros(n + 1, dtype=bool)
    gate = np.zeros(n + 1, dtype=bool)
    for i in range(n):
        name, props = pal.parsed[i]
        s = blocks.short(name)
        c = blocks.connectable(name)
        fam[i] = {"fence": 1, "pane": 2, "wall": 3}.get(c, 0)
        full[i] = blocks.full_cube(name) and not s.endswith("leaves") and s not in (
            "barrier", "pumpkin", "melon", "water", "air", "lava") and not s.startswith("doomsday") \
            and pal.name(i).startswith("minecraft:")
        gate[i] = s.endswith("_fence_gate")
    idx = np.nonzero(fam[vol] > 0)
    if len(idx[0]) == 0:
        return
    ys, zs, xs = idx
    ids = vol[ys, zs, xs]
    H, D, W = vol.shape

    def nb(dz, dx):
        z2, x2 = zs + dz, xs + dx
        ok = (z2 >= 0) & (z2 < D) & (x2 >= 0) & (x2 < W)
        out = np.zeros(len(zs), dtype=np.uint16)
        out[ok] = vol[ys[ok], z2[ok], x2[ok]]
        return out

    nbs = {"north": nb(-1, 0), "south": nb(1, 0), "west": nb(0, -1), "east": nb(0, 1)}
    f_self = fam[ids]
    conn = {}
    for d, nid in nbs.items():
        fn = fam[nid]
        c = full[nid].copy()
        c |= (fn == f_self)
        c |= (f_self == 1) & gate[nid]
        c |= (f_self == 3) & ((fn == 2) | gate[nid])
        c |= (f_self == 2) & (fn == 3)
        conn[d] = c
    code = (conn["north"].astype(np.int32) | (conn["east"] << 1) | (conn["south"] << 2) | (conn["west"] << 3))
    key = ids.astype(np.int64) * 16 + code
    uniq, inv = np.unique(key, return_inverse=True)
    newid = np.zeros(len(uniq), dtype=np.uint16)
    for j, k in enumerate(uniq):
        i, c = int(k // 16), int(k % 16)
        name, props = pal.parsed[i]
        p = dict(props)
        flags = {"north": c & 1, "east": c & 2, "south": c & 4, "west": c & 8}
        if fam[i] == 3:
            for d, v in flags.items():
                p[d] = "low" if v else "none"
            straight = (flags["north"] and flags["south"] and not flags["east"] and not flags["west"]) or \
                       (flags["east"] and flags["west"] and not flags["north"] and not flags["south"])
            p["up"] = "false" if straight else "true"
        else:
            for d, v in flags.items():
                p[d] = "true" if v else "false"
        newid[j] = pal.id(anvil.state_str(name, p))
    vol[ys, zs, xs] = newid[inv]
