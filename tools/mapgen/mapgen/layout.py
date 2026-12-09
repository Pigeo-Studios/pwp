"""Сборка плана карты: рельеф, река, дороги (с мостами и бродом), площадки построек, усадьбы вдоль улиц,
поля, лесополосы, леса. Общие приёмы для всех карт; что где стоит — в описании карты (mapgen/maps/*.py).
"""

from __future__ import annotations

import math
import random

import numpy as np

from . import bridges, deco, trees
from .struct import Struct
from .terrain import box_blur, chaikin, fbm, gauss_bump, polyline_field, resample, smoothstep
from .themes import wpick
from .world import BUILD, FIELD, FOREST, FREE, MAIN, PLOT, RIVER, ROAD, SPECIAL, YARD, Plan
from .yards import build_plot, plot_size


class Road:
    def __init__(self, name, pts, P, arc, prof, width, kind):
        self.name, self.ctrl, self.P, self.arc, self.prof, self.width, self.kind = name, pts, P, arc, prof, width, kind
        self.bridges = []  # (a0, a1)

    def at(self, a):
        i = int(np.clip(np.searchsorted(self.arc, a), 0, len(self.P) - 1))
        j = min(i + 3, len(self.P) - 1)
        k = max(i - 3, 0)
        t = self.P[j] - self.P[k]
        n = float(np.hypot(*t)) or 1.0
        return self.P[i], t / n, float(self.prof[i])

    @property
    def length(self):
        return float(self.arc[-1])


class Builder:
    def __init__(self, plan: Plan, seed: int):
        self.p = plan
        self.rng = random.Random(seed)
        self.nrng = np.random.default_rng(seed)
        self.roads: dict[str, Road] = {}
        self.river_pts = None
        self.tree_pool: dict[str, list] = {}
        self.log = []

    # ================= рельеф =================
    def base_terrain(self, bumps=()):
        t = self.p.theme["terrain"]
        n = self.p.n
        h = t["base"] + t["amp"] * fbm(n, t["scale"], self.nrng, octaves=4)
        h += t.get("detail", 1.0) * fbm(n, 40.0, self.nrng, octaves=2)
        # холмистость: гребневой шум (вытянутые увалы, а не ровные «блины»)
        ridged = 1.0 - np.abs(fbm(n, t["scale"] * 0.7, self.nrng, octaves=3) * 2.0 - 1.0)
        h += t.get("hills", 0.0) * (ridged ** 2 - 0.35)
        for (cx, cz, r, hh) in bumps:
            h += gauss_bump(self.p.grid, cx, cz, r, hh)
        self.p.h[:] = h

    def ridge(self, pts, width, height):
        """Гряда/увал вдоль ломаной: гребень высотой height, склоны на width в каждую сторону."""
        P, _ = resample(chaikin(pts, 3), 2.0)
        dist, _ = polyline_field(self.p.grid, P, width)
        k = 1 - smoothstep(0, width, np.where(np.isfinite(dist), dist, width))
        wob = 0.75 + 0.5 * fbm(self.p.n, 60.0, self.nrng, octaves=2)
        self.p.h += height * k * wob

    def ravine(self, pts, width, depth, floor=4):
        """Балка (овраг): дно шириной floor, крутые склоны до width, глубина depth к устью растёт."""
        P, arc = resample(chaikin(pts, 3), 1.0)
        dist, arcf = polyline_field(self.p.grid, P, width)
        fin = np.isfinite(dist)
        d = np.where(fin, dist, width)
        L = max(float(arc[-1]), 1.0)
        grow = np.clip(np.where(fin, arcf, 0) / L, 0, 1) * 0.6 + 0.4  # исток мельче устья
        k = 1 - smoothstep(floor / 2, width, d)
        k = k ** 0.7  # склоны круче к дну
        self.p.h -= depth * grow * k * fin

    def river(self, pts, width=22, depth=4, fords=(), valley=70):
        p = self.p
        water = p.theme["terrain"]["water"]
        pts = chaikin(pts, 4)
        P, arc = resample(pts, 1.0)
        self.river_pts = P
        maxd = width / 2 + valley
        dist, arcf = polyline_field(p.grid, P, maxd)
        # местная ширина/глубина: броды шире и мельче
        wloc = np.full(dist.shape, width / 2, dtype=np.float32)
        dloc = np.full(dist.shape, float(depth), dtype=np.float32)
        xs, zs = p.grid.coords()
        for (fx, fz, fr) in fords:
            dd = np.hypot(xs[None, :] - fx, zs[:, None] - fz)
            k = 1 - smoothstep(fr * 0.5, fr, dd)
            wloc += k * 5
            dloc = dloc * (1 - k) + 1.0 * k
        h = p.h
        # долина: берега плавно спускаются к воде
        vk = 1 - smoothstep(0, valley, np.maximum(dist - wloc, 0))
        target = water + 2.0
        h[:] = np.where(np.isfinite(dist), h * (1 - vk * 0.85) + target * vk * 0.85, h)
        # русло
        inside = dist < wloc
        bed = water - dloc * (1 - (dist / np.maximum(wloc, 1)) ** 2) - 0.5
        h[inside] = np.minimum(h[inside], bed[inside])
        bank = (dist >= wloc) & (dist < wloc + 3)
        h[bank] = np.minimum(h[bank], water + 1 + (dist[bank] - wloc[bank]) * 0.4)
        p.water[inside] = water
        p.zone[inside] = RIVER
        # дно и берега
        pal = p.pal
        bedmats = [pal.id(m) for m in p.theme["riverbed"]]
        r = self.nrng.random(dist.shape)
        sel = (r * len(bedmats)).astype(int).clip(0, len(bedmats) - 1)
        bedarr = np.array(bedmats, dtype=np.uint16)[sel]
        p.surf[inside] = bedarr[inside]
        p.sub[inside] = pal.id("gravel")
        shore = (dist >= wloc) & (dist < wloc + 2.5)
        p.surf[shore & (r < 0.6)] = pal.id(p.theme["beach"])
        p.surf[shore & (r >= 0.6) & (r < 0.8)] = pal.id("sand")
        p.plants[shore] = 0.2
        # тростник и кувшинки
        cane = pal.id("sugar_cane[age=0]")
        lily = pal.id("lily_pad")
        reed = shore & (r > 0.93)
        self._reeds = reed
        p.over[reed] = cane
        p.over2[reed & (r > 0.965)] = cane
        edge_water = inside & (dist > wloc - 3) & (self.nrng.random(dist.shape) < 0.04) & (dloc > 1.5)
        p.over[edge_water] = lily  # над водой: h — дно, но over кладётся на h+1 — поправим ниже
        self._lily = edge_water
        self.river_dist = dist
        self.river_w = wloc

    def fix_lilies(self):
        """Кувшинки — на поверхность воды (over пишется над дном, поэтому перенесём в постройки)."""
        p = self.p
        lily = p.pal.id("lily_pad")
        zz, xx = np.nonzero(self._lily)
        p.over[zz, xx] = 0
        if len(zz) == 0:
            return
        s = Struct(p.pal, 1, 1, 1, 0)
        s.set(0, 0, 0, lily)
        water = p.theme["terrain"]["water"]
        for z, x in zip(zz, xx):
            p.place(s, int(x) - p.ext, water + 1, int(z) - p.ext, soft=True)

    def pond(self, cx, cz, r):
        p = self.p
        xs, zs = p.grid.coords()
        d = np.hypot(xs[None, :] - cx, zs[:, None] - cz)
        noise = fbm(p.n, 12.0, self.nrng, octaves=2) * r * 0.25
        dd = d + noise
        m = dd <= r
        ring = (dd > r) & (dd <= r + 8)
        if not m.any() or np.isin(p.zone[m], (ROAD, PLOT, BUILD, MAIN, RIVER)).any():
            self.log.append(f"пруд не влез у ({cx},{cz})")
            return
        lvl = int(np.floor(p.h[ring].min())) - 1
        p.h[m] = np.minimum(p.h[m], lvl - 1 - 2.5 * (1 - (dd[m] / r) ** 2))
        k = ring
        t = (dd[k] - r) / 8
        p.h[k] = np.minimum(p.h[k], lvl + 0.3 + t * (p.h[k] - lvl))
        p.water[m] = lvl
        p.zone[m] = RIVER
        p.surf[m] = p.pal.id("mud") if self.rng.random() < 0.5 else p.pal.id("clay")
        p.plants[ring & (dd < r + 2)] = 0.3
        reed = ring & (dd < r + 1.5) & (self.nrng.random(d.shape) < 0.25)
        p.over[reed] = p.pal.id("sugar_cane[age=0]")
        p.surf[ring & (dd < r + 1.5)] = p.pal.id("sand")

    # ================= площадки =================
    def flat_circle(self, cx, cz, r, zone=MAIN, level=None, blend=20):
        p = self.p
        xs, zs = p.grid.coords()
        d = np.hypot(xs[None, :] - cx, zs[:, None] - cz)
        m = d <= r
        lvl = level if level is not None else int(round(float(np.median(p.h[m]))))
        w = 1 - smoothstep(r, r + blend, d)
        p.h[:] = p.h * (1 - w) + lvl * w
        p.zone[m & (p.zone == FREE)] = zone
        return lvl

    def flat_rect(self, x0, z0, x1, z1, level, blend=6, protect=(ROAD, RIVER, PLOT, BUILD, MAIN)):
        p = self.p
        a, b = p.iz(z0), p.iz(z1)
        c, d = p.ix(x0), p.ix(x1)
        A, B = max(a - blend, 0), min(b + blend, p.n - 1)
        C, D = max(c - blend, 0), min(d + blend, p.n - 1)
        sub = p.h[A : B + 1, C : D + 1]
        zs = np.arange(A, B + 1)[:, None]
        xs = np.arange(C, D + 1)[None, :]
        dz = np.maximum(np.maximum(a - zs, zs - b), 0)
        dx = np.maximum(np.maximum(c - xs, xs - d), 0)
        dist = np.hypot(dx, dz)
        w = 1 - smoothstep(0, blend + 0.01, dist)
        zone = p.zone[A : B + 1, C : D + 1]
        inside = dist == 0
        keep = np.isin(zone, protect) & ~inside
        new = sub * (1 - w) + level * w
        sub[~keep] = new[~keep]
        sub[inside] = level

    def place_struct(self, s: Struct, x: int, z: int, level: int, zone=BUILD, name="", flatten=True, blend=6,
                     soft=False):
        """Постройка углом в (x, z), земля под ней — level (пол y=0 на level+1)."""
        p = self.p
        x1, z1 = x + s.w - 1, z + s.d - 1
        if flatten:
            self.flat_rect(x, z, x1, z1, level, blend=blend)
        if zone is not None:
            sub = p.rect_zone(x, z, x1, z1)
            sub[~np.isin(sub, (ROAD, RIVER))] = zone
        p.place(s, x, level + 1, z, soft=soft, name=name)
        # трава под постройкой не нужна там, где явные блоки: её перекроет постройка
        return True

    def struct_centered(self, s: Struct, cx, cz, rot=0, level=None, zone=BUILD, name="", allow=(FREE, FIELD, FOREST),
                        force=False, blend=6, search=24, quiet=False):
        s = s.rotated(rot)
        p = self.p
        found = None
        offs = [(0, 0)] + [(dx, dz) for rr in range(4, search + 1, 4) for dx in range(-rr, rr + 1, 4)
                           for dz in range(-rr, rr + 1, 4) if max(abs(dx), abs(dz)) == rr]
        for (dx, dz) in offs:
            x, z = int(round(cx + dx - s.w / 2)), int(round(cz + dz - s.d / 2))
            if force or p.rect_free(x, z, x + s.w - 1, z + s.d - 1, allowed=allow):
                found = (x, z)
                break
        if found is None:
            if not quiet:
                self.log.append(f"не влезло: {name} у ({cx},{cz})")
            return None
        x, z = found
        if level is None:
            sub = p.h[p.iz(z) : p.iz(z + s.d - 1) + 1, p.ix(x) : p.ix(x + s.w - 1) + 1]
            level = int(round(float(np.median(sub))))
        self.place_struct(s, x, z, level, zone=zone, name=name, blend=blend)
        return (x, z, level, s)

    # ================= дороги =================
    def road(self, name, pts, width, kind, smooth=40, max_slope=0.16, ford=None, bridge=None, deck_rise=3):
        """kind: main | secondary | dirt | rail. bridge: 'arch' | 'truss' | 'blown' | None (через реку)."""
        p = self.p
        pts = chaikin(pts, 3)
        P, arc = resample(pts, 1.0)
        ix = np.clip(np.round(P[:, 0]).astype(int) + p.ext, 0, p.n - 1)
        iz = np.clip(np.round(P[:, 1]).astype(int) + p.ext, 0, p.n - 1)
        hs = p.h[iz, ix].astype(np.float64)
        wet = p.water[iz, ix] > 0
        water = p.theme["terrain"]["water"]
        # пролёты моста — где центр дороги над водой (+ запас)
        spans = []
        i = 0
        while i < len(wet):
            if wet[i]:
                j = i
                while j < len(wet) and wet[j]:
                    j += 1
                spans.append((i, j - 1))
                i = j
            else:
                i += 1
        prof = hs.copy()
        bridge_spans = []
        for (a, b) in spans:
            if ford is not None:
                fx, fz, fr = ford
                mid = P[(a + b) // 2]
                if math.hypot(mid[0] - fx, mid[1] - fz) < fr * 1.5:
                    prof[a : b + 1] = water - 1
                    continue
            bk = bridge or ("truss" if kind == "rail" else "arch")
            ramp = deck_rise * 4 if bk == "arch" else 3
            c0, c1 = max(a - 3, 0), min(b + 3, len(P) - 1)
            a0, b0 = max(c0 - ramp, 0), min(c1 + ramp, len(P) - 1)
            bank = max(hs[max(a0 - 3, 0)], hs[min(b0 + 3, len(P) - 1)], water + 2)
            prof[a0 : b0 + 1] = bank
            bridge_spans.append((a0, b0, int(round(bank)), c0, c1, ramp, bk))
        # сглаживание (мосты — фиксированы)
        fixed = np.zeros(len(P), dtype=bool)
        for bs in bridge_spans:
            fixed[bs[0] : bs[1] + 1] = True
        # по базе дорога идёт по её ровной площадке, не перекапывает её
        on_main = p.zone[iz, ix] == MAIN
        prof[on_main] = np.round(hs[on_main])
        fixed |= on_main
        k = smooth
        if k > 1 and kind != "rail":
            pad = np.pad(prof, k, mode="edge")
            c = np.cumsum(pad)
            sm = (c[2 * k :] - c[: -2 * k]) / (2 * k)
            sm = sm[: len(prof)]
            prof = np.where(fixed, prof, sm)
        elif kind == "rail":
            pad = np.pad(prof, 80, mode="edge")
            c = np.cumsum(pad)
            sm = ((c[160:] - c[:-160]) / 160)[: len(prof)]
            prof = np.where(fixed, prof, np.maximum(sm, water + 2.5))
        # ограничение уклона
        for _ in range(2):
            for i in range(1, len(prof)):
                if not fixed[i]:
                    prof[i] = np.clip(prof[i], prof[i - 1] - max_slope, prof[i - 1] + max_slope)
            for i in range(len(prof) - 2, -1, -1):
                if not fixed[i]:
                    prof[i] = np.clip(prof[i], prof[i + 1] - max_slope, prof[i + 1] + max_slope)
        r = Road(name, pts, P, arc, prof, width, kind)
        self.roads[name] = r
        # растр
        half = width / 2
        sh = 5 if kind != "rail" else 6
        dist, arcf = polyline_field(p.grid, P, half + sh)
        m = np.isfinite(dist)
        hr = np.interp(arcf, arc, prof)
        in_bridge = np.zeros(dist.shape, dtype=bool)
        for bs in bridge_spans:
            in_bridge |= m & (arcf >= arc[bs[0]] - 0.5) & (arcf <= arc[bs[1]] + 0.5)
        core = m & (dist <= half) & ~in_bridge
        shoulder = m & (dist > half) & ~in_bridge
        t = np.clip((dist - half) / sh, 0, 1)
        tt = t * t * (3 - 2 * t)
        river = p.zone == RIVER
        # насыпь/выемка: ядро — ровно по профилю
        hf = p.h
        mainz = p.zone == MAIN
        hf[core & ~river & ~mainz] = hr[core & ~river & ~mainz]
        sm_ = shoulder & ~river & ~np.isin(p.zone, (PLOT, BUILD, MAIN))
        hf[sm_] = hr[sm_] * (1 - tt[sm_]) + hf[sm_] * tt[sm_]
        # брод: дорога по дну
        if ford is not None:
            fcore = m & (dist <= half) & river
            hf[fcore] = water - 1
            p.surf[fcore] = p.pal.id("gravel")
            p.zone[fcore] = ROAD
        pal = p.pal
        rs = p.theme["road"]
        if kind == "main":
            mats = [pal.id(x) for x in rs["main"]]
            edge = pal.id(rs["edge"])
        elif kind == "secondary":
            mats = [pal.id(x) for x in rs["secondary"]]
            edge = pal.id(rs["secondary"][0])
        elif kind == "rail":
            mats = [pal.id("gravel")]
            edge = pal.id("gravel")
        else:
            mats = [pal.id(x) for x in rs["dirt"]]
            edge = pal.id("coarse_dirt")
        rr = self.nrng.random(dist.shape)
        core_land = core & ~river
        idx = (rr * len(mats)).astype(int).clip(0, len(mats) - 1)
        if kind == "main":
            idx[:] = 0
            idx[rr < 0.06] = min(1, len(mats) - 1)
        p.surf[core_land] = np.array(mats, dtype=np.uint16)[idx][core_land]
        e = m & (dist > half - 1.0) & (dist <= half) & ~river & ~in_bridge
        if kind in ("main", "rail"):
            p.surf[e] = edge
        if kind == "dirt":
            # колея: трава по центру
            mid = core_land & (dist < 0.7) & (rr < 0.6)
            p.surf[mid] = pal.id("grass_block")
        p.plants[core_land] = 0
        p.plants[shoulder & (dist < half + 1.5)] *= 0.3
        # плиты на полублоках (асфальт и гравий-щебень)
        p.over[core_land] = 0
        if kind in ("main", "secondary"):
            frac = hr - np.floor(hr)
            slab = pal.id(("polished_andesite_slab" if kind == "main" else "andesite_slab") +
                          "[type=bottom,waterlogged=false]")
            up = core_land & (frac >= 0.5)
            hf[up] = np.floor(hr[up])
            p.over[up] = slab
            dn = core_land & (frac < 0.5)
            hf[dn] = np.floor(hr[dn])
        if kind == "rail":
            hf[core_land] = np.floor(hr[core_land])
            rail = pal.id("rail[shape=east_west,waterlogged=false]")
            sleeper = core_land & (dist < 0.6)
            p.over[sleeper] = rail
        z = p.zone
        z[core_land] = ROAD
        z[m & (dist <= half + 1.5) & np.isin(z, (FREE, FIELD, FOREST))] = ROAD
        # мосты: под пандусами земля не выше берега
        for (a0, b0, bank, c0, c1, ramp, bk) in bridge_spans:
            seg = m & (dist <= half + 2) & (arcf >= arc[a0] - 0.5) & (arcf <= arc[b0] + 0.5) & ~river
            hf[seg] = np.minimum(hf[seg], bank)
            p.plants[seg] = 0
            self._bridge(r, c0, c1, bank, bk, width, kind, deck_rise, ramp)
        r.bridges = [(arc[bs[0]], arc[bs[1]]) for bs in bridge_spans]
        return r

    def _bridge(self, road: Road, a0, b0, bank, kind, width, rkind, rise, ramp):
        p = self.p
        span = b0 - a0 + 1
        P = road.P
        d = P[b0] - P[a0]
        along_x = abs(d[0]) >= abs(d[1])
        mid = (P[a0] + P[b0]) / 2
        if kind == "arch":
            s = bridges.arch_bridge(p.pal, self.rng, span, width=width + 2, rise=rise, ramp=ramp)
        elif kind == "blown":
            g0 = ramp + span // 2 - 6
            s = bridges.truss_bridge(p.pal, self.rng, span, width=max(5, width), rail=rkind == "rail",
                                     blown=(g0, g0 + 11), ramp=ramp)
        else:
            s = bridges.truss_bridge(p.pal, self.rng, span, width=width + 2, rail=rkind == "rail", ramp=ramp)
        if not along_x:
            s = s.rotated(1)
        x = int(round(mid[0] - s.w / 2))
        z = int(round(mid[1] - s.d / 2))
        p.place(s, x, bank, z, name=f"мост {road.name}")
        # дорога-подъезд выше на rise у концов — пандусы входят в постройку
        sub = p.rect_zone(x, z, x + s.w - 1, z + s.d - 1)
        sub[:] = ROAD  # настил над рекой — тоже дорога (связность, тактическая карта)
        self.log.append(f"мост {kind} на {road.name}: {span} блоков у ({int(mid[0])},{int(mid[1])})")

    # ================= усадьбы =================
    def plots_along(self, road: Road, a0, a1, side: int, kinds, war=0.0, setback=2, gap=(1, 4), density=1.0,
                    names=None):
        """Усадьбы с одной стороны улицы (side=+1 — слева по ходу, -1 — справа). Возвращает число."""
        p, r = self.p, self.rng
        a = a0 + r.uniform(0, 4)
        n = 0
        while a < a1:
            kind = wpick(r, kinds)
            PW, PD = plot_size(r, kind)
            pt, t, hroad = road.at(a + PW / 2)
            along_x = abs(t[0]) >= abs(t[1])
            nx, nz = -t[1] * side, t[0] * side  # нормаль в сторону участков
            placed = False
            if r.random() > density:
                a += PW + r.randint(*gap)
                continue
            for off in range(int(road.width / 2 + setback), int(road.width / 2 + setback + 7)):
                if along_x:
                    w, d = PW, PD
                    cx = pt[0]
                    if nz < 0:  # участок к северу
                        z1 = int(round(pt[1] - off))
                        z0 = z1 - d + 1
                        rot = 0
                    else:
                        z0 = int(round(pt[1] + off))
                        z1 = z0 + d - 1
                        rot = 2
                    x0 = int(round(cx - w / 2))
                    x1 = x0 + w - 1
                else:
                    w, d = PD, PW
                    cz = pt[1]
                    if nx > 0:  # к востоку: улица на западе
                        x0 = int(round(pt[0] + off))
                        x1 = x0 + w - 1
                        rot = 1
                    else:
                        x1 = int(round(pt[0] - off))
                        x0 = x1 - w + 1
                        rot = 3
                    z0 = int(round(cz - d / 2))
                    z1 = z0 + d - 1
                if not p.rect_free(x0, z0, x1, z1, allowed=(FREE, FIELD, FOREST)):
                    continue
                sub = p.h[p.iz(z0) : p.iz(z1) + 1, p.ix(x0) : p.ix(x1) + 1]
                if float(sub.max() - sub.min()) > 7:
                    break
                level = int(round(0.5 * float(np.median(sub)) + 0.5 * hroad))
                level = int(np.clip(level, math.floor(hroad) - 1, math.floor(hroad) + 1))
                s = build_plot(p.pal, r, p.theme, kind, PW, PD, war=war).rotated(rot)
                assert s.w == x1 - x0 + 1 and s.d == z1 - z0 + 1, (s.w, s.d, x0, x1, z0, z1)
                self.place_struct(s, x0, z0, level, zone=PLOT, name=f"усадьба {kind}", blend=5)
                # въезд-дорожка от калитки до дороги
                self._driveway(x0, z0, x1, z1, rot, off - road.width / 2, level)
                placed = True
                n += 1
                break
            a += (PW if along_x else PW) + r.randint(*gap)
        return n

    def _driveway(self, x0, z0, x1, z1, rot, gapw, level):
        """Полоса между забором и дорогой — трава с тропинкой, выровнена к уровню участка."""
        p = self.p
        g = int(math.ceil(gapw)) + 1
        if rot == 0:
            self.flat_rect(x0, z1 + 1, x1, z1 + g, level, blend=0, protect=(ROAD, RIVER, PLOT, BUILD, MAIN))
            sub = p.rect_zone(x0, z1 + 1, x1, z1 + g)
        elif rot == 2:
            self.flat_rect(x0, z0 - g, x1, z0 - 1, level, blend=0, protect=(ROAD, RIVER, PLOT, BUILD, MAIN))
            sub = p.rect_zone(x0, z0 - g, x1, z0 - 1)
        elif rot == 1:
            self.flat_rect(x0 - g, z0, x0 - 1, z1, level, blend=0, protect=(ROAD, RIVER, PLOT, BUILD, MAIN))
            sub = p.rect_zone(x0 - g, z0, x0 - 1, z1)
        else:
            self.flat_rect(x1 + 1, z0, x1 + g, z1, level, blend=0, protect=(ROAD, RIVER, PLOT, BUILD, MAIN))
            sub = p.rect_zone(x1 + 1, z0, x1 + g, z1)
        sub[sub == FREE] = YARD

    # ================= поля, леса, деревья =================
    def point_cover(self, x, z, r) -> int:
        """Клеток под стенами/крышами твёрдых построек (h ≥ 3) в круге точки — грубая мера укрытий."""
        p = self.p
        xs, zs = p.grid.coords()
        circ = np.hypot(xs[None, :] - x, zs[:, None] - z) <= r
        m = np.zeros_like(circ)
        for pl in p.places:
            if pl.soft or pl.s.h < 3 or "bridge" in pl.s.meta.tags:
                continue
            if pl.x > x + r or pl.z > z + r or pl.x + pl.s.w < x - r or pl.z + pl.s.d < z - r:
                continue
            ys = slice(max(0 - pl.s.ylo + 2, 0), pl.s.h)
            top = (pl.s.a[ys] > 0).sum(axis=0) >= 2  # как footprint_map: стены и крыши, не двор
            a, c = pl.z + p.ext, pl.x + p.ext
            sub = m[max(a, 0):a + pl.s.d, max(c, 0):c + pl.s.w]
            sub |= top[:sub.shape[0], :sub.shape[1]]
        return int((m & circ).sum())

    def cover_point(self, name, x, z, r, need=340, tries=40):
        """Мало укрытий на точке — дописать мелкую застройку в свободные места круга: сараи, гаражи,
        разбитые дома, склады. Набор и места случайны (своё лицо у каждой точки)."""
        from . import buildings as B
        from .houses import HouseBuilder, build_house
        from .yards import shed
        p, rng = self.p, self.rng
        th = p.theme
        have = self.point_cover(x, z, r)
        added = 0
        for _ in range(tries):
            if have >= need:
                break
            k = rng.random()
            if k < 0.35:
                s = B.ruin(build_house(p.pal, rng, th, rng.choice(["hata", "dom"]), war=0.5), rng, 0.35)
                nm = "руины"
            elif k < 0.55:
                s = B.garages(p.pal, rng, rng.randint(2, 4))
                nm = "гаражи"
            elif k < 0.75:
                s = B.barn(p.pal, rng, rng.randint(14, 20), rng.randint(8, 10))
                nm = "склад"
            else:
                s = shed(p.pal, rng, rng.randint(5, 8), rng.randint(4, 6), HouseBuilder(p.pal, rng, th, "hata").m)
                nm = "сарай"
            ang = rng.random() * 6.283
            rad = r * (0.2 + 0.65 * rng.random())
            cx, cz = int(x + rad * np.cos(ang)), int(z + rad * np.sin(ang))
            pl = self.struct_centered(s, cx, cz, rot=rng.randrange(4), name=nm, search=8, quiet=True)
            if pl is not None:
                have = self.point_cover(x, z, r)
                added += 1
        if have < need:
            self.log.append(f"мало укрытий: {name} ({have})")
        elif added:
            self.log.append(f"укрытия {name}: +{added}")

    def field(self, x0, z0, x1, z1, crop: str, rows_x=True):
        p = self.p
        sub = p.rect_zone(x0, z0, x1, z1)
        ok = sub == FREE
        a, b = p.iz(z0), p.iz(z1)
        c, d = p.ix(x0), p.ix(x1)
        pal = p.pal
        S = p.surf[a : b + 1, c : d + 1]
        O = p.over[a : b + 1, c : d + 1]
        O2 = p.over2[a : b + 1, c : d + 1]
        PL = p.plants[a : b + 1, c : d + 1]
        zz, xx = np.mgrid[a : b + 1, c : d + 1]
        row = (zz if rows_x else xx) % 4
        if crop == "meadow":
            PL[ok] = 1.6
            sub[ok] = FIELD
            return
        if crop == "plowed":
            S[ok & (row < 2)] = pal.id("coarse_dirt")
            S[ok & (row >= 2)] = pal.id("rooted_dirt")
            PL[ok] = 0
            sub[ok] = FIELD
            return
        if crop == "sunflower":
            S[ok] = pal.id("grass_block")
            m = ok & (row < 3)
            O[m] = pal.id("sunflower[half=lower]")
            O2[m] = pal.id("sunflower[half=upper]")
            PL[ok] = 0.3
            sub[ok] = FIELD
            return
        if crop == "hay":
            S[ok] = pal.id("grass_block")
            PL[ok] = 0.5
            rr = self.nrng.random(S.shape)
            O[ok & (rr < 0.004)] = pal.id("hay_block[axis=y]")
            sub[ok] = FIELD
            return
        # посевы: пашня под культурой, межа через 9 рядов
        S[ok] = pal.id("farmland[moisture=7]")
        O[ok] = pal.id(crop)
        mez = ok & (((zz if rows_x else xx) % 12) == 11)
        S[mez] = pal.id("dirt_path")
        O[mez] = 0
        PL[ok] = 0
        sub[ok] = FIELD

    def _tree_variant(self, kind):
        pool = self.tree_pool.setdefault(kind, [])
        if len(pool) < 8:
            pool.append(trees.make(self.p.pal, self.rng, kind))
            return pool[-1]
        return self.rng.choice(pool)

    def tree_at(self, x, z, kind):
        p = self.p
        i, k = p.iz(z), p.ix(x)
        if not (0 <= i < p.n and 0 <= k < p.n):
            return False
        if p.zone[i, k] not in (FREE, FOREST, FIELD, YARD) or p.water[i, k] > 0:
            return False
        s = self._tree_variant(kind)
        y = int(round(p.h[i, k])) + 1
        p.place(s, int(x) - s.w // 2, y, int(z) - s.d // 2, soft=True, name="дерево")
        return True

    def forest(self, x0, z0, x1, z1, kinds, spacing=5, thresh=-0.1, noise_scale=90.0, bushes=0.3):
        p = self.p
        n = fbm(p.n, noise_scale, self.nrng, octaves=3)
        cnt = 0
        for z in range(int(z0), int(z1), spacing):
            for x in range(int(x0), int(x1), spacing):
                jx = x + self.rng.randint(0, spacing - 1)
                jz = z + self.rng.randint(0, spacing - 1)
                i, k = p.iz(jz), p.ix(jx)
                if not (0 <= i < p.n and 0 <= k < p.n):
                    continue
                if n[i, k] < thresh:
                    continue
                if p.zone[i, k] not in (FREE, FOREST):
                    continue
                if self.rng.random() < bushes:
                    self.tree_at(jx, jz, "bush")
                elif self.tree_at(jx, jz, wpick(self.rng, kinds)):
                    cnt += 1
                    p.zone[max(i - 1, 0) : i + 2, max(k - 1, 0) : k + 2] = FOREST
                    p.surf[i, k] = p.pal.id("podzol") if self.rng.random() < 0.3 else p.surf[i, k]
        return cnt

    def tree_line(self, road: Road, a0, a1, side, kind_w, spacing=6, offset=None):
        off = offset if offset is not None else road.width / 2 + 5
        a = a0
        c = 0
        while a < a1:
            pt, t, _ = road.at(a)
            nx, nz = -t[1] * side, t[0] * side
            if self.tree_at(pt[0] + nx * off, pt[1] + nz * off, wpick(self.rng, kind_w)):
                c += 1
            a += spacing + self.rng.randint(-1, 1)
        return c

    def scatter(self, x0, z0, x1, z1, n, kinds, zones=(FREE, FIELD, YARD)):
        c = 0
        for _ in range(n):
            x = self.rng.randint(int(x0), int(x1))
            z = self.rng.randint(int(z0), int(z1))
            i, k = self.p.iz(z), self.p.ix(x)
            if 0 <= i < self.p.n and 0 <= k < self.p.n and self.p.zone[i, k] in zones:
                if self.tree_at(x, z, wpick(self.rng, kinds)):
                    c += 1
        return c

    # ================= мелочи у дорог =================
    def roadside(self, road: Road, a0, a1, every=40, things=("lamp",), side=1):
        p = self.p
        a = a0
        while a < a1:
            pt, t, hroad = road.at(a)
            nx, nz = -t[1] * side, t[0] * side
            off = road.width / 2 + 1.5
            x, z = int(round(pt[0] + nx * off)), int(round(pt[1] + nz * off))
            i, k = p.iz(z), p.ix(x)
            if 0 <= i < p.n and 0 <= k < p.n and p.zone[i, k] in (FREE, YARD, FIELD, ROAD) and p.water[i, k] == 0 \
                    and p.surf[i, k] == p.pal.id("grass_block"):
                thing = self.rng.choice(things)
                s = Struct(p.pal, 3, 3, 7, 0)
                facing = None
                if thing == "lamp":
                    arm = None
                    if abs(nx) > abs(nz):
                        arm = "west" if nx > 0 else "east"
                    else:
                        arm = "north" if nz > 0 else "south"
                    deco.lamp_post(s, 1, 0, 1, h=4, post="spruce_fence", arm=arm)
                elif thing == "pole":
                    for y in range(0, 6):
                        s.set(1, y, 1, "stripped_spruce_log[axis=y]" if y < 5 else "spruce_fence")
                elif thing in ("bench",):
                    s.set(1, 0, 1, "doomsday_decoration:bench[facing=north]")
                y = int(round(p.h[i, k])) + 1
                p.place(s, x - 1, y, z - 1, soft=True, name=thing)
            a += every

