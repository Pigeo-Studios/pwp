"""Обустройство баз (мейнов): периметр HESCO с проездами, штабная и жилые палатки, контейнеры, вышки, мешки,
площадки техники и вертолётные «H» на земле — как лагерь в Squad, а не голое поле.

Свободными остаются: место появления (центр), площадки техники (те же координаты, что пишет mapcfg._pads),
дороги через базу и проезд от площадок к воротам в сторону врага. Рельеф базы не меняется (только покрытие).
"""

from __future__ import annotations

import math

import numpy as np

from . import deco
from .buildings import _ladder, lookout_tower
from .mapcfg import MAIN_ROLES, MICRO_ROLES, PAD_LEN, PAD_WID, WARM_ROLES, _pads
from .struct import Room, Struct
from .world import BUILD, FIELD, FOREST, FREE, MAIN, ROAD, SPECIAL

OK_ZONES = (MAIN, FREE, FIELD, FOREST, SPECIAL)


# ---------------------------------------------------------------- постройки
def tent(pal, rng, W=9, D=7, kind="barracks", canvas=None) -> Struct:
    """Армейская палатка: брезентовые стенки 2 блока, двускатный верх ступенями, вход — юг."""
    canvas = canvas or rng.choice(["green_wool", "green_wool", "brown_wool", "lime_terracotta"])
    s = Struct(pal, W, D, 7, -1)
    s.found_state = "coarse_dirt"
    s.fill(0, 0, 0, W - 1, 0, D - 1, "spruce_planks")
    for y in (1, 2):
        for x in range(W):
            s.set(x, y, 0, canvas)
            s.set(x, y, D - 1, canvas)
        for z in range(D):
            s.set(0, y, z, canvas)
            s.set(W - 1, y, z, canvas)
    s.fill(1, 1, 1, W - 2, 3, D - 2, "air")
    # верх: ступени к коньку вдоль x
    half = (D + 1) // 2
    for i in range(half):
        y = 3 + i
        lo, hi = i, D - 1 - i
        for x in range(W):
            s.set(x, y, lo, canvas)
            s.set(x, y, hi, canvas)
            if lo < hi:
                for z in range(lo + 1, hi):
                    if x in (0, W - 1):
                        s.set(x, y, z, canvas)
                    else:
                        s.set(x, y, z, "air")
    # вход
    cx = W // 2
    for y in (1, 2):
        s.set(cx, y, D - 1, "air")
    s.set(cx - 1, 2, D - 1, "spruce_trapdoor[facing=south,half=top,open=true,powered=false,waterlogged=false]")
    s.set(cx, 3, 1, "lantern[hanging=true,waterlogged=false]")
    if kind == "barracks":
        # койки вдоль стен
        for x in range(1, W - 1, 2):
            if x in (cx - 1, cx, cx + 1):
                continue
            s.set(x, 1, 1, f"{'green' if canvas != 'green_wool' else 'brown'}_bed[facing=north,part=head,occupied=false]")
            s.set(x, 1, 2, f"{'green' if canvas != 'green_wool' else 'brown'}_bed[facing=north,part=foot,occupied=false]")
        s.set(1, 1, D - 2, "doomsday_decoration:ammunitionbox[facing=north]")
        s.set(W - 2, 1, D - 2, "doomsday_decoration:weaponbox[facing=north]")
    else:  # штаб
        s.set(cx, 1, 2, "doomsday_decoration:table[facing=north]")
        s.set(cx - 1, 1, 2, "doomsday_decoration:table[facing=north]")
        s.set(cx, 2, 2, "doomsday_decoration:radio[facing=south]")
        s.set(cx - 1, 1, 3, "doomsday_decoration:foldingchair[facing=north]")
        s.set(1, 1, 1, "doomsday_decoration:metalcabinet[facing=east]")
        s.set(W - 2, 1, 1, "doomsday_decoration:ammunitionbox[facing=west]")
        s.set(W - 2, 1, D - 2, "doomsday_decoration:generator[facing=west]")
    # отступ в блок вокруг (земля снаружи — проверка проходимости заходит с угла), комната, фундамент
    out = Struct(pal, W + 2, D + 2, 7, -1)
    out.a[:, 1:-1, 1:-1] = s.a
    out.found[1:-1, 1:-1] = True
    out.found_state = "coarse_dirt"
    out.meta.rooms.append(Room(2, 2, W - 1, D - 1, 0, "tent"))
    out.meta.tags.add("tent")
    return out


def container(pal, rng) -> Struct:
    """Морской контейнер 7x3x3, торцевые двери распахнуты, внутри ящики."""
    col = rng.choice(["green_terracotta", "blue_terracotta", "orange_terracotta", "gray_concrete",
                      "red_terracotta", "cyan_terracotta"])
    s = Struct(pal, 7, 3, 4, -1)
    s.fill(0, 0, 0, 6, 0, 2, "iron_block")
    s.fill(0, 1, 0, 6, 3, 2, col)
    s.fill(0, 1, 1, 5, 2, 1, "air")
    s.set(6, 1, 1, "air")
    s.set(6, 2, 1, "air")
    s.set(1, 1, 1, rng.choice(["doomsday_decoration:woodencrate[facing=north]", "barrel[facing=up,open=false]",
                               "doomsday_decoration:ammunitionbox[facing=north]"]))
    s.found[:, :] = True
    s.found_state = "gravel"
    return s


def sandbag_nest(pal, rng) -> Struct:
    """Пулемётное гнездо из мешков: подкова 5x5 высотой 2, вход сзади."""
    s = Struct(pal, 5, 5, 3, 0)
    for x in range(5):
        for z in range(5):
            edge = x in (0, 4) or z == 0
            if edge and not (z == 4):
                s.set(x, 0, z, "doomsday_decoration:sandbag_2[facing=north]")
                if z == 0:
                    s.set(x, 1, z, "doomsday_decoration:sandbag_2[facing=north]")
    return s


def helipad(plan, x, z, r=5):
    """Вертолётная площадка на покрытии: квадрат бетона, жёлтая «H»."""
    pal = plan.pal
    for dz in range(-r, r + 1):
        for dx in range(-r, r + 1):
            i, k = plan.iz(z + dz), plan.ix(x + dx)
            if plan.zone[i, k] == ROAD:
                continue
            st = "smooth_stone"
            if abs(dz) == r or abs(dx) == r:
                st = "yellow_concrete"
            elif (abs(dx) == 2 and abs(dz) <= 2) or (dz == 0 and abs(dx) <= 2):
                st = "yellow_concrete"
            plan.surf[i, k] = pal.id(st)
            plan.plants[i, k] = 0
            plan.over[i, k] = 0


def vehicle_pad(plan, x, z, w=PAD_LEN // 2, d=PAD_WID // 2):
    pal = plan.pal
    for dz in range(-d, d + 1):
        for dx in range(-w, w + 1):
            i, k = plan.iz(z + dz), plan.ix(x + dx)
            if plan.zone[i, k] == ROAD:
                continue
            edge = abs(dx) == w or abs(dz) == d
            plan.surf[i, k] = pal.id("white_concrete" if edge else "gray_concrete")
            plan.plants[i, k] = 0
            plan.over[i, k] = 0


# ---------------------------------------------------------------- раскладка
class _Camp:
    def __init__(self, b, cx, cz, r, toward):
        self.b, self.p = b, b.p
        self.cx, self.cz, self.r, self.t = cx, cz, r, toward
        n = self.p.n
        self.keep = np.zeros((n, n), dtype=bool)  # клетки, которые нельзя занимать

    def w(self, u, v):
        """Локальные координаты: u — к врагу (вдоль x), v — поперёк (z)."""
        return int(round(self.cx + self.t * u)), int(round(self.cz + v))

    def reserve_rect(self, x0, z0, x1, z1):
        p = self.p
        a, b_ = max(p.iz(min(z0, z1)), 0), min(p.iz(max(z0, z1)), p.n - 1)
        c, d = max(p.ix(min(x0, x1)), 0), min(p.ix(max(x0, x1)), p.n - 1)
        self.keep[a:b_ + 1, c:d + 1] = True

    def reserve_circle(self, x, z, rr):
        p = self.p
        xs, zs = p.grid.coords()
        sub = (xs[None, :] - x) ** 2 + (zs[:, None] - z) ** 2 <= rr * rr
        self.keep |= sub

    def claim(self, x0, z0, x1, z1):
        """Вне круга базы — пометить постройкой, чтобы туда не легли усадьбы и здания."""
        sub = self.p.rect_zone(x0, z0, x1, z1)
        sub[np.isin(sub, (FREE, FIELD, FOREST))] = BUILD

    def free(self, x0, z0, w, d, pad=1, ring=True):
        p = self.p
        a, b_ = p.iz(z0 - pad), p.iz(z0 + d - 1 + pad)
        c, e = p.ix(x0 - pad), p.ix(x0 + w - 1 + pad)
        if a < 0 or c < 0 or b_ >= p.n or e >= p.n:
            return False
        lim = (self.r - 5) ** 2 if ring else 1e12  # внутри периметра
        for (qx, qz) in ((x0, z0), (x0 + w - 1, z0), (x0, z0 + d - 1), (x0 + w - 1, z0 + d - 1)):
            if (qx - self.cx) ** 2 + (qz - self.cz) ** 2 > lim:
                return False
        zone = p.zone[a:b_ + 1, c:e + 1]
        if not np.isin(zone, OK_ZONES).all() or self.keep[a:b_ + 1, c:e + 1].any():
            return False
        h = p.h[a:b_ + 1, c:e + 1]
        return float(h.max() - h.min()) <= 1.5 and (p.water[a:b_ + 1, c:e + 1] <= h).all()

    def put(self, s: Struct, u, v, rot=0, name="лагерь", pad=1, search=6):
        s = s.rotated(rot)
        for (du, dv) in [(0, 0)] + [(a, c) for rr in range(2, search + 1, 2) for a in range(-rr, rr + 1, 2)
                                    for c in range(-rr, rr + 1, 2) if max(abs(a), abs(c)) == rr]:
            x, z = self.w(u + du, v + dv)
            x0, z0 = x - s.w // 2, z - s.d // 2
            if self.free(x0, z0, s.w, s.d, pad):
                p = self.p
                lvl = int(round(float(np.median(p.h[p.iz(z0):p.iz(z0 + s.d - 1) + 1,
                                                    p.ix(x0):p.ix(x0 + s.w - 1) + 1]))))
                p.place(s, x0, lvl + 1, z0, name=name)
                self.reserve_rect(x0 - 1, z0 - 1, x0 + s.w, z0 + s.d)
                self.claim(x0, z0, x0 + s.w - 1, z0 + s.d - 1)
                return True
        return False


def dress_main(b, cx, cz, r, roles, toward, spacing=13, big=True):
    """Обустроить базу в (cx, cz) радиуса r — как мейн в Squad. Оси базы: u — к врагу (ворота), v — поперёк.
    Спереди назад: ворота и площадь перед ними, ряды площадок техники с проездами между рядами и боковыми
    объездами, место появления в центре, позади — вертолётное поле, по бокам и в тылу — штаб, палатки, склад.
    Площадки — те же, что пишет mapcfg (_pads)."""
    p, rng = b.p, b.rng
    c = _Camp(b, cx, cz, r, toward)
    pads = _pads(p, cx, cz, roles, toward, spacing=spacing)
    gate = 14
    # покрытие площадок
    us_g, vs_g = [], []
    for pd in pads:
        u, v = toward * (pd["x"] - cx), pd["z"] - cz
        if pd["role"] == "AIR":
            helipad(p, pd["x"], pd["z"], 5)
            c.reserve_circle(pd["x"], pd["z"], 13)  # винты «Чинука» не задевают палатки
        else:
            vehicle_pad(p, pd["x"], pd["z"])
            us_g.append(u)
            vs_g.append(v)
    c.reserve_circle(cx, cz, 8)  # место появления
    half = (max(abs(v) for v in vs_g) + PAD_WID / 2) if vs_g else gate
    u_back = (min(us_g) - PAD_LEN / 2 - 2) if us_g else 0
    # дороги через базу: запас 3 блока (их пересечение с кольцом — выезды)
    a0, a1 = p.iz(cz - r - 6), p.iz(cz + r + 6)
    k0, k1 = p.ix(cx - r - 6), p.ix(cx + r + 6)
    road = p.zone[a0:a1, k0:k1] == ROAD
    if road.any():
        from .terrain import box_blur
        c.keep[a0:a1, k0:k1] |= box_blur(road.astype(np.float32), 3) > 0
    # ворота: не ставить ничего в створе
    c.reserve_rect(*c.w(r - 8, -gate), *c.w(r + 6, gate))
    # периметр HESCO: кольцо r-3, разрывы у ворот и дорог
    n = int(2 * math.pi * (r - 3) / 2)
    for i in range(n):
        ang = 2 * math.pi * i / n
        u, v = (r - 3) * math.cos(ang), (r - 3) * math.sin(ang)
        x, z = c.w(u, v)
        if not c.free(x, z, 2, 2, pad=0, ring=False):
            continue
        s = Struct(p.pal, 2, 2, 2, 0)
        deco.dd_put(s, "hesco", 0, 0, 0, "north", force=True)
        p.place(s, x, p.height_at(x, z) + 1, z, name="hesco")
        c.reserve_rect(x, z, x + 1, z + 1)
        c.claim(x, z, x + 1, z + 1)
    # у ворот: гнёзда из мешков по бокам створа, вышки чуть глубже
    nest_rot = 1 if toward > 0 else 3
    for vv in (-(gate + 4), gate + 4):
        c.put(sandbag_nest(p.pal, rng), r - 9, vv, rot=nest_rot, name="гнездо", search=3)
    if big:
        for vv in (-(gate + 16), gate + 16):
            c.put(lookout_tower(p.pal, rng, rng.randint(8, 10)), r - 12, vv, name="вышка базы", search=4)
    # автопарк: ряды, проезды между ними, площадь до ворот и боковые объезды — пусто
    c.reserve_rect(*c.w(u_back, -half - 12), *c.w(r - 6, half + 12))
    if big:
        # тыловые вышки
        for vv in (r * 0.6, -r * 0.6):
            c.put(lookout_tower(p.pal, rng, rng.randint(8, 10)), -r * 0.6, vv, name="вышка базы", search=8)
        # штаб — у места появления сбоку
        hq = tent(p.pal, rng, 11, 9, kind="hq")
        for (u, v) in ((-8, 22), (-8, -22), (-18, 24), (-18, -24), (-2, 30), (-2, -30)):
            if c.put(hq, u, v, rot=0, name="штаб", search=4):
                break
        c.put(tent(p.pal, rng, 9, 7, kind="barracks", canvas="white_wool"), -8, -22, rot=2, name="палатка",
              search=6)  # медпункт
        # жилые палатки рядами в тылу по бокам от вертолётного поля
        for side in (1, -1):
            for v in (37, 48):
                for u in range(-12, -int(r * 0.85), -11):
                    c.put(tent(p.pal, rng, rng.choice([7, 9]), 7), u, side * v, rot=0 if side > 0 else 2,
                          name="палатка", search=3)
        # склад: контейнеры за вертолётным полем
        for u in (-58, -52):
            for v in range(-24, 25, 4):
                if rng.random() < 0.7:
                    c.put(container(p.pal, rng), u, v, rot=0, name="контейнер", search=2)
        _props(c, rng, 40)
    else:
        for (u, v, t) in ((-8, 20, "hq"), (-8, -20, "barracks"), (-19, 20, "barracks"), (-19, -20, "barracks")):
            c.put(tent(p.pal, rng, 9 if t == "hq" else 7, 7, kind=t), u, v, rot=0 if v > 0 else 2,
                  name="штаб" if t == "hq" else "палатка", search=5)
        for v in (-6, 0, 6):
            c.put(container(p.pal, rng), -r + 14, v, rot=0, name="контейнер", search=3)
        c.put(lookout_tower(p.pal, rng, 7), -r * 0.55, r * 0.55, name="вышка базы", search=6)
        _props(c, rng, 10)


def _props(c: _Camp, rng, n):
    """Мелочь по лагерю: ящики, бочки, поддоны, генераторы, прожекторы, мешки."""
    things = ["woodencrate", "oildrum", "weaponbox", "generator", "floodlight", "woodenpallets", "gastank",
              "sandbag", "acrate", "plasticbox", "trafficcone"]
    placed = 0
    for _ in range(n * 6):
        if placed >= n:
            break
        ang = math.pi / 2 + rng.random() * math.pi  # тыловая половина базы
        rad = c.r * (0.25 + 0.6 * rng.random())
        name = rng.choice(things)
        f = rng.choice(["north", "south", "east", "west"])
        s = Struct(c.p.pal, 3, 3, 2, 0)
        if not deco.dd_put(s, name, 1, 0, 1, f):
            continue
        if c.put(s, rad * math.cos(ang), rad * math.sin(ang), name="ящики", pad=0, search=2):
            placed += 1


def dress_mains(b, mains, micro, warmup):
    """Все базы карты: большие мейны, «Плацдарм» и «Разминка» (площадки — mapcfg.*_ROLES)."""
    for team, (x, z, rr) in mains.items():
        dress_main(b, x, z, rr, MAIN_ROLES, 1 if x < 0 else -1, spacing=13, big=True)
    for team in ("BLUE", "RED"):
        x, z, rr = micro[team]
        dress_main(b, x, z, rr, MICRO_ROLES, 1 if x < 0 else -1, spacing=12, big=False)
        x, z, rr = warmup[team]
        dress_main(b, x, z, rr, WARM_ROLES, 1 if x < 0 else -1, spacing=12, big=False)
