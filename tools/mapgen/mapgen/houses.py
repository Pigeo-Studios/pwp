"""Жилые дома: хата, дом, двухэтажный кирпичный, дача. Каждый — со своей случайной планировкой.

Канон постройки: фасад (улица) — юг (z растёт), двор — север. Ставится поворотом.
План: сени/коридор насквозь от передней двери к задней (две двери — нет ловушек), по бокам комнаты
(стопкой вдоль коридора или анфиладой). Второй этаж — те же несущие стены, лестница вдоль стены
коридора, на краю проёма — перила. Подвал — лаз с лестницей-стремянкой, чердак — лаз под коньком.
"""

from __future__ import annotations

from .furnish import furnish
from .struct import Room, Struct
from .themes import wpick

M = 3  # поля вокруг стен: крыльцо, ступени, свес крыши, веранда
FH = 4  # высота этажа: блок пола + 3 воздуха

SHUTTERS = ["spruce_trapdoor", "dark_oak_trapdoor", "birch_trapdoor", "warped_trapdoor", "oak_trapdoor",
            "crimson_trapdoor", "jungle_trapdoor"]
INNER = {"calcite": "calcite", "white_terracotta": "white_terracotta"}


def pick_mats(rng, theme, kind: str) -> dict:
    walls = theme["walls"]
    if kind == "kirpich2":
        walls = [w for w in walls if w[0]["wall"] in ("bricks", "polished_diorite", "white_terracotta",
                                                       "yellow_terracotta", "light_blue_terracotta",
                                                       "smooth_sandstone", "mud_bricks")] or walls
    w = wpick(rng, walls)
    roof = wpick(rng, theme["roofs"])
    wood = rng.choice(theme["woods"])
    wood_dark = rng.choice(["dark_oak", "spruce", wood])
    log = bool(w.get("log"))
    inner = rng.choice(["calcite", "white_terracotta", "birch_planks", "smooth_quartz"]) if not log \
        else f"{wood}_planks"
    return {
        "wall": w["wall"], "trim": w["trim"], "plinth": w["plinth"], "log": log, "inner": inner,
        "roof": roof, "floor": rng.choice(theme["floors"]), "wood": wood, "wood_dark": wood_dark,
        "door": f"{rng.choice(theme['woods'])}_door", "shutter": rng.choice(SHUTTERS) if rng.random() < 0.55 else None,
        "stove": theme.get("stove", "white_terracotta"),
        "counter": rng.choice(["smooth_stone_slab[type=top]", f"{wood}_slab[type=top]", "polished_andesite_slab[type=top]"]),
        "tile": rng.choice([("white_terracotta", "light_gray_terracotta"), ("smooth_quartz", "gray_concrete"),
                            ("polished_andesite", "polished_diorite"), ("bricks", "bricks")]),
    }


class HouseBuilder:
    def __init__(self, pal, rng, theme, kind: str, dd: bool = True, war: float = 0.0):
        self.pal, self.rng, self.theme, self.kind = pal, rng, theme, kind
        self.dd, self.war = dd, war
        r = rng
        self.m = pick_mats(r, theme, kind)
        if kind == "dacha":
            self.W, self.D, self.floors = r.randint(6, 8), r.randint(6, 7), 1
            self.basement, self.roof = False, "gable"
            self.hw, self.hall_edge = 2, True
        elif kind == "hata":
            self.W, self.D, self.floors = r.randint(9, 12), r.randint(7, 9), 1
            self.basement = r.random() < 0.35
            self.roof = r.choice(["gable", "gable", "hip"])
            self.hw, self.hall_edge = 2, r.random() < 0.6
        elif kind == "dom":
            self.W, self.D, self.floors = r.randint(10, 13), r.randint(9, 11), 1
            self.basement = r.random() < 0.55
            self.roof = r.choice(["gable", "gable", "hip"])
            self.hw, self.hall_edge = r.choice([2, 3]), r.random() < 0.25
        elif kind == "kirpich2":
            self.W, self.D, self.floors = r.randint(13, 15), r.randint(9, 12), 2
            self.basement = r.random() < 0.6
            self.roof = r.choice(["gable", "hip", "hip", "flat"])
            self.hw, self.hall_edge = 3, False
        else:
            raise ValueError(kind)
        self.top = self.floors * FH  # y чердачного перекрытия
        roof_h = (min(self.W, self.D) + 3) // 2 + 3
        ylo = -5 if self.basement else -1
        self.s = Struct(pal, self.W + 2 * M, self.D + 2 * M, self.top + roof_h + 4 - ylo, ylo)
        self.s.found_state = self.m["plinth"]
        self.doors_ext = []
        self.rooms_by_floor: list[list[tuple[Room, str]]] = []
        self.blocked: dict[tuple[int, int], set] = {}  # (floor, wall_x) -> z, где нельзя дверь
        self.keep: set = set()  # клетки (fx, fz), где мебели не место: марш, площадки, лазы

    # ---- координаты фасада -> структуры ----
    def P(self, fx, y, fz, st):
        self.s.set(fx + M, y, fz + M, st)

    def G(self, fx, y, fz):
        return self.s.get(fx + M, y, fz + M)

    def F(self, x0, y0, z0, x1, y1, z1, st):
        self.s.fill(x0 + M, y0, z0 + M, x1 + M, y1, z1 + M, st)

    # ---------------- сборка ----------------
    def build(self) -> Struct:
        self._plan()
        self._shell()
        self._partitions()
        if self.floors >= 2:
            self._stairs()
        self._doors()
        self._windows()
        self._porches()
        if self.basement:
            self._basement()
        self._roof()
        self._attic_access()
        self._chimney()
        self._furnish()
        s = self.s
        s.meta.kind = self.kind
        s.meta.floors = self.floors
        s.meta.basement = self.basement
        s.meta.doors = [(x + M, y, z + M, d) for (x, y, z, d) in self.doors_ext]
        # фундамент под всем пятном дома и под ступенями
        s.found[M : M + self.D, M : M + self.W] = True
        for (x, y, z, d) in self.doors_ext:
            dz = 1 if d == "south" else -1
            s.found[z + dz + M, x + M] = True
        return s

    def _plan(self):
        W, D, r = self.W, self.D, self.rng
        hw = self.hw
        if self.hall_edge:
            self.hx0 = 1 if r.random() < 0.5 else W - 1 - hw
        else:
            lo, hi = 5, W - 5 - hw  # по бокам комнаты не уже 3
            self.hx0 = r.randint(lo, hi) if hi >= lo else max(1, (W - hw) // 2)
        self.hx1 = self.hx0 + hw - 1
        # стороны: (x0, x1, стена_к_коридору)
        self.sides = []
        if self.hx0 - 2 >= 1:
            self.sides.append((1, self.hx0 - 2, self.hx0 - 1))
        if self.hx1 + 2 <= W - 2:
            self.sides.append((self.hx1 + 2, W - 2, self.hx1 + 1))
        # разбиение сторон на комнаты
        self.side_rooms = []  # [(x0, z0, x1, z1, wall_x, mode)]
        for (x0, x1, wx) in self.sides:
            depth = D - 2
            width = x1 - x0 + 1
            mode = "stack"
            if width >= 7 and r.random() < 0.5:
                mode = "enfilade"
            rooms = []
            if mode == "stack":
                cuts = []
                if depth >= 7 and r.random() < 0.85:
                    c = r.randint(4, depth - 3)
                    cuts.append(c)
                    if depth - c >= 8 and r.random() < 0.4:
                        cuts.append(r.randint(c + 4, depth - 3))
                z = 1
                for c in cuts + [depth + 1]:
                    rooms.append((x0, z, x1, c - 1 if c != depth + 1 else D - 2))
                    z = c + 1
            else:
                c = r.randint(x0 + 3, x1 - 3) if x1 - x0 >= 6 else (x0 + x1) // 2
                near = (x0, 1, c - 1, D - 2) if wx > x1 else (c + 1, 1, x1, D - 2)
                far = (c + 1, 1, x1, D - 2) if wx > x1 else (x0, 1, c - 1, D - 2)
                rooms = [near, far]
            self.side_rooms.append((rooms, wx, mode))

    def _shell(self):
        W, D, m = self.W, self.D, self.m
        for f in range(self.floors):
            b = f * FH
            # пол
            self.F(1, b, 1, W - 2, b, D - 2, m["floor"])
            # стены
            ring = m["plinth"] if f == 0 else m["trim"] if not m["log"] else m["wall"].replace("stripped_", "")
            self._ring(b, ring)
            for y in range(b + 1, b + FH):
                self._ring(y, None)
            # воздух внутри
            self.F(1, b + 1, 1, W - 2, b + FH - 1, D - 2, "air")
        # перекрытие под чердаком/крышей и венец
        self.F(1, self.top, 1, W - 2, self.top, D - 2, m["floor"] if self.roof != "flat" else m["roof"]["block"])
        self._ring(self.top, m["trim"] if not m["log"] else m["wall"])
        # углы
        for (cx, cz) in ((0, 0), (W - 1, 0), (0, D - 1), (W - 1, D - 1)):
            for y in range(1, self.top + 1):
                st = m["trim"]
                if st.endswith("_log"):
                    st += "[axis=y]"
                self.P(cx, y, cz, st)
        # первая плитка в санузлах/кухнях задаётся позже обстановкой

    def _ring(self, y, st):
        W, D, m = self.W, self.D, self.m
        if st is None:
            if m["log"]:
                self.F(1, y, 0, W - 2, y, 0, m["wall"] + "[axis=x]")
                self.F(1, y, D - 1, W - 2, y, D - 1, m["wall"] + "[axis=x]")
                self.F(0, y, 1, 0, y, D - 2, m["wall"] + "[axis=z]")
                self.F(W - 1, y, 1, W - 1, y, D - 2, m["wall"] + "[axis=z]")
                return
            st = m["wall"]
        if st.endswith("_log"):
            self.F(0, y, 0, W - 1, y, 0, st + "[axis=x]")
            self.F(0, y, D - 1, W - 1, y, D - 1, st + "[axis=x]")
            self.F(0, y, 0, 0, y, D - 1, st + "[axis=z]")
            self.F(W - 1, y, 0, W - 1, y, D - 1, st + "[axis=z]")
            return
        self.F(0, y, 0, W - 1, y, 0, st)
        self.F(0, y, D - 1, W - 1, y, D - 1, st)
        self.F(0, y, 0, 0, y, D - 1, st)
        self.F(W - 1, y, 0, W - 1, y, D - 1, st)

    def _partitions(self):
        inner = self.m["inner"]
        D = self.D
        for f in range(self.floors):
            b = f * FH
            for (x0, x1, wx) in self.sides:
                self.F(wx, b + 1, 1, wx, b + FH - 1, D - 2, inner)
            for (rooms, wx, mode) in self.side_rooms:
                if mode == "stack":
                    for (x0, z0, x1, z1) in rooms[:-1]:
                        self.F(x0, b + 1, z1 + 1, x1, b + FH - 1, z1 + 1, inner)
                else:
                    a, bb = rooms
                    cx = a[2] + 1 if a[2] < bb[0] else bb[2] + 1
                    self.F(cx, b + 1, 1, cx, b + FH - 1, D - 2, inner)

    def _stairs(self):
        """Марш вдоль стены коридора: 4 ступени, подъём к задней стене."""
        D, m = self.D, self.m
        lane = self.hx0 if self.rng.random() < 0.5 else self.hx1
        self.stair_lane = lane
        for z in range(D - 7, D - 1):
            self.keep.add((lane, z))
        other_lane = self.hx0 + 1 if lane == self.hx0 else self.hx1 - 1
        self.keep.add((other_lane, D - 7))
        self.keep.add((other_lane, D - 2))
        st = f"{m['wood']}_stairs"
        for k in range(1, 5):
            z = D - 2 - k
            self.P(lane, k, z, f"{st}[facing=north,half=bottom]")
            if k < 4:
                self.F(lane, 1, z, lane, k - 1, z, f"{m['wood']}_planks") if k > 1 else None
        # проём в перекрытии над 1–3-й ступенью (иначе при спуске голова упирается в потолок)
        for z in (D - 3, D - 4, D - 5):
            self.P(lane, FH, z, "air")
        # перила на втором этаже
        other = self.hx0 + 1 if lane == self.hx0 else self.hx1 - 1
        fence = f"{m['wood_dark']}_fence"
        for z in (D - 3, D - 4, D - 5):
            self.P(other, FH + 1, z, fence)
        self.P(lane, FH + 1, D - 2, fence)
        self.P(other, FH + 1, D - 2, fence)
        # где нельзя дверь: стена у лестничной полосы
        wall_x = self.hx0 - 1 if lane == self.hx0 else self.hx1 + 1
        self.blocked[(0, wall_x)] = set(range(D - 6, D - 2))
        self.blocked[(1, wall_x)] = set(range(D - 6, D - 1))
        # с другой стороны коридора на 2-м этаже у перил — тоже нет (полоса other занята перилами только при hw=3)
        if self.hw < 3:
            ow = self.hx1 + 1 if lane == self.hx0 else self.hx0 - 1
            self.blocked[(1, ow)] = set(range(D - 6, D - 2))

    def _door(self, fx, y, fz, facing, real=None):
        real = self.rng.random() < 0.45 if real is None else real
        if real:
            d = self.m["door"]
            hinge = self.rng.choice(["left", "right"])
            self.P(fx, y, fz, f"{d}[facing={facing},half=lower,hinge={hinge},open=false]")
            self.P(fx, y + 1, fz, f"{d}[facing={facing},half=upper,hinge={hinge},open=false]")
        else:
            self.P(fx, y, fz, "air")
            self.P(fx, y + 1, fz, "air")

    def _doors(self):
        W, D, r = self.W, self.D, self.rng
        lanes = list(range(self.hx0, self.hx1 + 1))
        sl = getattr(self, "stair_lane", None)
        free_lanes = [l for l in lanes if l != sl] or lanes
        self.front_lane = free_lanes[len(free_lanes) // 2]
        self.back_lane = r.choice(free_lanes)
        self._door(self.front_lane, 1, D - 1, "south", real=True)
        self._door(self.back_lane, 1, 0, "north", real=r.random() < 0.7)
        self.doors_ext += [(self.front_lane, 0, D - 1, "south"), (self.back_lane, 0, 0, "north")]
        self.door_cells = {(self.front_lane, D - 2), (self.back_lane, 1)}
        for f in range(self.floors):
            b = f * FH
            for (rooms, wx, mode) in self.side_rooms:
                bl = self.blocked.get((f, wx), set())
                if mode == "stack":
                    no_hall = set()
                    for i, (x0, z0, x1, z1) in enumerate(rooms):
                        cand = [z for z in range(z0, z1 + 1) if z not in bl]
                        if not cand:
                            no_hall.add(i)  # вся стена комнаты занята маршем — вход через соседа
                            continue
                        z = r.choice(cand)
                        self._door(wx, b + 1, z, "east" if wx > x1 else "west")
                        self.door_cells.add((wx, z))
                    # двери между соседними комнатами — кольца, а не тупики (и вход для отрезанных маршем)
                    for i in range(len(rooms) - 1):
                        if r.random() < 0.5 or i in no_hall or i + 1 in no_hall:
                            a = rooms[i]
                            x = r.randint(a[0], a[2])
                            self._door(x, b + 1, a[3] + 1, "south", real=False)
                else:
                    near, far = rooms
                    cand = [z for z in range(near[1], near[3] + 1) if z not in bl] or list(range(near[1], near[3] + 1))
                    z = r.choice(cand)
                    self._door(wx, b + 1, z, "east" if wx > near[2] else "west")
                    cx = near[2] + 1 if near[2] < far[0] else far[2] + 1
                    z2 = r.randint(2, D - 3)
                    self._door(cx, b + 1, z2, "east", real=r.random() < 0.4)
                    # выход наружу из дальней комнаты на первом этаже (вторая дорога из анфилады)
                    if f == 0 and r.random() < 0.5:
                        ex = far[0] if far[0] == 1 else far[2]
                        wall = 0 if ex == 1 else W - 1
                        ez = r.randint(far[1] + 1, far[3] - 1)
                        self._door(wall, 1, ez, "west" if wall == 0 else "east", real=True)
                        self.doors_ext.append((wall, 0, ez, "west" if wall == 0 else "east"))

    def _windows(self):
        W, D, r, m = self.W, self.D, self.rng, self.m
        broken = r.random() * 0.4
        for f in range(self.floors):
            b = f * FH
            # стены: (ось, константа, длина, наружу)
            for side in ("north", "south", "west", "east"):
                if side in ("north", "south"):
                    fz = 0 if side == "north" else D - 1
                    spans = self._spans_x(fz)
                else:
                    fx = 0 if side == "west" else W - 1
                    spans = self._spans_z(fx)
                for (a, bb) in spans:
                    n = bb - a + 1
                    if n < 3:
                        continue
                    if n >= 7:
                        pos = [a + n // 3, bb - n // 3]
                    elif n >= 5 and r.random() < 0.5:
                        pos = [a + n // 2 - 1, a + n // 2]  # двойное окно
                    else:
                        pos = [a + n // 2]
                    for p in pos:
                        if side in ("north", "south"):
                            x, z = p, fz
                        else:
                            x, z = fx, p
                        if self.G(x, b + 1, z) in (0,) or "door" in self.s.pal.short(max(0, self.G(x, b + 1, z))):
                            continue
                        pane = "air" if r.random() < broken else "glass_pane"
                        self.P(x, b + 2, z, pane)
                        self.P(x, b + 3, z, pane)
                        self._shutters(x, b, z, side)

    def _spans_x(self, fz):
        """Отрезки стены вдоль x (без углов и примыканий перегородок)."""
        W = self.W
        ok = []
        for x in range(1, W - 1):
            inner_side = 1 if fz == 0 else self.D - 2
            # примыкание перегородки: клетка изнутри — стена
            cell = self.G(x, 2, inner_side)
            if cell > 0 and self.s.pal.short(cell) not in ("air",) and not self.s.pal.short(cell).endswith("door"):
                ok.append(None)
                continue
            if fz == self.D - 1 and abs(x - self.front_lane) <= 1:
                ok.append(None)
                continue
            if fz == 0 and abs(x - self.back_lane) <= 1:
                ok.append(None)
                continue
            ok.append(x)
        return _runs(ok)

    def _spans_z(self, fx):
        D = self.D
        ok = []
        inner_side = 1 if fx == 0 else self.W - 2
        for z in range(1, D - 1):
            cell = self.G(inner_side, 2, z)
            if cell > 0 and not self.s.pal.short(cell).endswith("door"):
                ok.append(None)
                continue
            ok.append(z)
        return _runs(ok)

    def _shutters(self, x, b, z, side):
        sh = self.m["shutter"]
        out = {"north": (0, -1), "south": (0, 1), "west": (-1, 0), "east": (1, 0)}[side]
        along = (1, 0) if side in ("north", "south") else (0, 1)
        if self.m["shutter"]:
            for sgn in (-1, 1):
                ax, az = x + along[0] * sgn, z + along[1] * sgn
                cell = self.G(ax, b + 2, az)
                if cell > 0 and "pane" not in self.s.pal.short(cell) and self.G(ax, b + 2, az) != 0:
                    ox, oz = ax + out[0], az + out[1]
                    for y in (b + 2, b + 3):
                        if self.G(ox, y, oz) in (-1, 0):
                            self.P(ox, y, oz, f"{sh}[facing={side},half=bottom,open=true]")
        # отлив под окном
        if self.rng.random() < 0.5:
            ox, oz = x + out[0], z + out[1]
            if self.G(ox, b + 1, oz) in (-1, 0):
                self.P(ox, b + 1, oz, f"{self.m['wood']}_trapdoor[facing={side},half=top,open=false]")

    def _porches(self):
        D, W, r, m = self.D, self.W, self.rng, self.m
        # ступенька у каждой внешней двери
        for (x, y, z, d) in self.doors_ext:
            dx, dz = {"south": (0, 1), "north": (0, -1), "west": (-1, 0), "east": (1, 0)}[d]
            back = {"south": "north", "north": "south", "west": "east", "east": "west"}[d]
            self.P(x + dx, 0, z + dz, f"{m['plinth'].replace('cobblestone', 'cobblestone')}_stairs[facing={back},half=bottom]"
                   if m["plinth"] in ("cobblestone", "stone_bricks") else f"stone_brick_stairs[facing={back},half=bottom]")
        fx = self.front_lane
        if self.kind == "dacha" or (self.kind in ("hata", "dom") and r.random() < 0.35):
            # веранда во всю ширину, с перилами и навесом
            deck = f"{m['wood']}_planks"
            self.F(0, 0, D, W - 1, 0, D + 1, deck)
            self.P(fx, 0, D, deck)
            fence = f"{m['wood']}_fence"
            for x in range(0, W):
                if abs(x - fx) > 0:
                    self.P(x, 1, D + 1, fence)
            for z in (D, D + 1):
                self.P(0, 1, z, fence)
                self.P(W - 1, 1, z, fence)
            for x in (0, W - 1):
                self.P(x, 2, D + 1, fence)
                self.P(x, 3, D + 1, fence)
            self.F(0, 4, D, W - 1, 4, D + 1, f"{m['roof']['slab']}[type=bottom]")
            self.P(fx, 0, D + 2, f"stone_brick_stairs[facing=north,half=bottom]")
            self.s.found[D + M : D + M + 2, M : M + W] = True
            self.s.found[D + 2 + M, fx + M] = True
            self.doors_ext = [(x, y, z, d) for (x, y, z, d) in self.doors_ext if not (z == D - 1)] + \
                [(fx, 0, D + 1, "south")]
        elif r.random() < 0.7:
            # козырёк над входом на столбиках
            fence = f"{m['wood_dark']}_fence"
            for x in (fx - 1, fx + 1):
                for y in (0, 1, 2):
                    self.P(x, y, D + 1, fence if y > 0 else m["plinth"])
            self.F(fx - 1, 3, D, fx + 1, 3, D + 1, f"{m['roof']['slab']}[type=bottom]")
            self.s.found[D + 1 + M, fx - 1 + M] = True
            self.s.found[D + 1 + M, fx + 1 + M] = True
        # балкон у двухэтажного
        if self.floors >= 2 and r.random() < 0.5:
            bx = r.randint(2, W - 4)
            if abs(bx + 1 - fx) > 1:
                y = FH
                self.F(bx, y, D, bx + 2, y, D + 1, f"{m['roof']['slab']}[type=top]")
                fence = "iron_bars" if r.random() < 0.5 else f"{m['wood_dark']}_fence"
                for x in range(bx, bx + 3):
                    self.P(x, y + 1, D + 1, fence)
                self.P(bx, y + 1, D, fence)
                self.P(bx + 2, y + 1, D, fence)
                self._door(bx + 1, y + 1, D - 1, "south", real=r.random() < 0.6)

    def _basement(self):
        W, D, m, r = self.W, self.D, self.m, self.rng
        stone = r.choice(["cobblestone", "stone_bricks", "mossy_cobblestone", "andesite"])
        self.F(0, -5, 0, W - 1, -1, D - 1, stone)
        self.F(1, -4, 1, W - 2, -2, D - 2, "air")
        self.F(1, -5, 1, W - 2, -5, D - 2, r.choice(["cobblestone", "stone_bricks", "packed_mud", "gravel"]))
        self.F(1, -1, 1, W - 2, -1, D - 2, "air")
        # лаз: в коридоре у стены, подальше от дверей
        lane = self.hx0 if getattr(self, "stair_lane", None) != self.hx0 else self.hx1
        wall_x = lane - 1 if lane == self.hx0 else lane + 1
        facing = "east" if lane == self.hx0 else "west"
        cands = [z for z in range(2, D - 2)
                 if (lane, z) not in self.door_cells and (lane, z + 1) not in self.door_cells
                 and (lane, z - 1) not in self.door_cells and self.G(wall_x, 1, z) > 0
                 and "door" not in self.s.pal.short(self.G(wall_x, 1, z))
                 and z not in self.blocked.get((0, wall_x), set()) and z < D - 6]
        if not cands:
            cands = [z for z in range(2, D - 2) if (lane, z) not in self.door_cells]
        z = cands[0] if cands else 2
        self.P(lane, 0, z, "air")
        for y in range(-4, 1):
            self.P(wall_x, y, z, stone if y < 0 else self.G(wall_x, y, z))
            self.P(lane, y, z, f"ladder[facing={facing}]")
        self.P(wall_x, 0, z, self.m["plinth"] if wall_x in (0, W - 1) else self.m["floor"])
        self.basement_hatch = (lane, z)
        self.door_cells.add((lane, z))
        for dz in (-1, 0, 1):
            self.keep.add((lane, z + dz))
        self.keep.add((lane + (1 if lane == self.hx0 else -1), z))
        self.P(lane, -2, z + 1 if z + 1 < D - 1 else z - 1, "air")
        self.basement_room = Room(1 + M, 1 + M, W - 2 + M, D - 2 + M, -5, "basement")
        # лампа
        self.P(W // 2, -2, D // 2, "lantern[hanging=true]")

    def _roof(self):
        W, D, m = self.W, self.D, self.m
        R = m["roof"]
        y0 = self.top
        if self.roof == "flat":
            par = m["trim"] if not m["trim"].endswith("_log") else m["wall"]
            if par.endswith("_log"):
                par += "[axis=y]"
            self._ring(y0 + 1, par)
            self.flat_top = y0
            return
        ridge_x = W >= D or self.roof == "hip"
        for fz in range(-1, D + 1):
            for fx in range(-1, W + 1):
                dW, dE, dN, dS = fx + 1, W - fx, fz + 1, D - fz
                if self.roof == "gable":
                    if ridge_x:
                        lv = min(dN, dS)
                        near = {"N"} if dN < dS else {"S"} if dS < dN else {"N", "S"}
                    else:
                        lv = min(dW, dE)
                        near = {"W"} if dW < dE else {"E"} if dE < dW else {"W", "E"}
                else:
                    lv = min(dW, dE, dN, dS)
                    near = {k for k, v in (("W", dW), ("E", dE), ("N", dN), ("S", dS)) if v == lv}
                y = y0 + lv
                if ({"N", "S"} <= near) or ({"W", "E"} <= near):
                    st = f"{R['slab']}[type=bottom]"
                elif len(near) == 2:
                    fac = {frozenset("SE"): "north", frozenset("SW"): "east", frozenset("NW"): "south",
                           frozenset("NE"): "west"}[frozenset(near)]
                    st = f"{R['stairs']}[facing={fac},half=bottom,shape=outer_left]"
                else:
                    k = next(iter(near))
                    fac = {"N": "south", "S": "north", "W": "east", "E": "west"}[k]
                    st = f"{R['stairs']}[facing={fac},half=bottom,shape=straight]"
                self.P(fx, y, fz, st)
                # под скатом внутри — чердак (воздух), на торцах — фронтон
                inside = 0 <= fx < W and 0 <= fz < D
                if inside:
                    edge = fx in (0, W - 1) if ridge_x else fz in (0, D - 1)
                    for yy in range(y0 + 1, y):
                        if self.roof == "gable" and edge:
                            g = m["trim"] if not m["trim"].endswith("_log") else f"{m['wood']}_planks"
                            self.P(fx, yy, fz, g)
                        elif 1 <= fx <= W - 2 and 1 <= fz <= D - 2:
                            self.P(fx, yy, fz, "air")
                        elif self.roof == "hip":
                            self.P(fx, yy, fz, m["trim"] if not m["trim"].endswith("_log") else f"{m['wood']}_planks")
        self.roof_level = lambda fx, fz: (min(fz + 1, D - fz) if ridge_x else min(fx + 1, W - fx)) \
            if self.roof == "gable" else min(fx + 1, W - fx, fz + 1, D - fz)
        # окно во фронтоне
        if self.roof == "gable":
            if ridge_x:
                for fx in (0, W - 1):
                    zc = D // 2
                    if self.roof_level(fx, zc) >= 3:
                        self.P(fx, y0 + 2, zc, "glass_pane")
                        if D % 2 == 0:
                            self.P(fx, y0 + 2, zc - 1, "glass_pane")
            else:
                for fz in (0, D - 1):
                    xc = W // 2
                    if self.roof_level(xc, fz) >= 3:
                        self.P(xc, y0 + 2, fz, "glass_pane")

    def _attic_access(self):
        W, D, r = self.W, self.D, self.rng
        b = (self.floors - 1) * FH
        self.attic_room = None
        if self.roof == "flat":
            # лаз на плоскую крышу
            lane = self.hx1 if getattr(self, "stair_lane", None) != self.hx1 else self.hx0
            wall_x = lane + 1 if lane == self.hx1 else lane - 1
            facing = "west" if lane == self.hx1 else "east"
            z = 2
            for y in range(b + 1, self.top + 1):
                self.P(lane, y, z, f"ladder[facing={facing}]")
            self.door_cells.add((lane, z))
            return
        if self.roof != "gable":
            return
        lane = self.hx1 if getattr(self, "stair_lane", None) != self.hx1 else self.hx0
        wall_x = lane + 1 if lane == self.hx1 else lane - 1
        if wall_x in (0, W - 1) or self.G(wall_x, b + 1, 1) <= 0:
            pass
        facing = "west" if lane == self.hx1 else "east"
        best = None
        for z in sorted(range(2, D - 2), key=lambda z: abs(z - D // 2)):
            if (lane, z) in self.door_cells or (lane, z - 1) in self.door_cells or (lane, z + 1) in self.door_cells:
                continue
            wc = self.G(wall_x, b + 1, z)
            if wc <= 0 or "door" in self.s.pal.short(wc) or "pane" in self.s.pal.short(wc):
                continue
            if self.floors >= 2 and z in range(D - 6, D - 1):
                continue
            if self.roof_level(lane, z) < 3:
                continue
            best = z
            break
        if best is None:
            return
        z = best
        for y in range(b + 1, self.top + 1):
            self.P(lane, y, z, f"ladder[facing={facing}]")
        self.door_cells.add((lane, z))
        for dz in (-1, 0, 1):
            self.keep.add((lane, z + dz))
        self.keep.add((lane + (1 if lane == self.hx0 else -1), z))
        # чердак — полоса, где можно стоять (высота >= 3)
        cells = [(fx, fz) for fz in range(1, D - 1) for fx in range(1, W - 1) if self.roof_level(fx, fz) >= 3]
        if cells:
            xs = [c[0] for c in cells]
            zs = [c[1] for c in cells]
            self.attic_room = Room(min(xs) + M, min(zs) + M, max(xs) + M, max(zs) + M, self.top, "attic")
            self.s.meta.attic = True

    def _chimney(self):
        if self.roof == "flat" or self.rng.random() < 0.25:
            return
        W, D = self.W, self.D
        # на перегородке, ближе к середине
        xs = [wx for (_, _, wx) in self.sides] or [W // 2]
        x = self.rng.choice(xs)
        z = self.rng.randint(2, D - 3)
        lv = self.roof_level(x, z)
        top = self.top + lv + 2
        for y in range(self.top, top):
            self.P(x, y, z, "bricks")
        self.P(x, top, z, "campfire[lit=true,signal_fire=false]" if self.rng.random() < 0.3 else "brick_slab[type=bottom]")

    def _furnish(self):
        r, m = self.rng, self.m
        D = self.D
        res = set()
        for (x, z) in self.keep | self.door_cells:
            res.add((x + M, z + M))
        for f in range(self.floors):
            b = f * FH
            hall = Room(self.hx0 + M, 1 + M, self.hx1 + M, D - 2 + M, b, "hall")
            rooms = [(hall, "hall")]
            side = []
            for (rr, wx, mode) in self.side_rooms:
                for (x0, z0, x1, z1) in rr:
                    side.append(Room(x0 + M, z0 + M, x1 + M, z1 + M, b))
            side.sort(key=lambda q: -(q.w * q.d))
            for i, room in enumerate(side):
                a = room.w * room.d
                if f == 0:
                    if i == 0:
                        role = "hata_main" if self.kind in ("hata", "dacha") else "living"
                    elif i == 1:
                        role = "kitchen"
                    elif a <= 12:
                        role = r.choice(["storage", "bath"])
                    else:
                        role = r.choice(["bedroom", "bedroom", "storage", "office"])
                else:
                    if a <= 12:
                        role = r.choice(["bath", "storage"])
                    else:
                        role = r.choice(["bedroom", "bedroom_double", "bedroom", "office", "living"])
                if role in ("kitchen", "bath"):
                    t1, t2 = m["tile"]
                    for (x, z) in room.cells():
                        self.s.set(x, b, z, t1 if (x + z) % 2 == 0 else t2)
                rooms.append((room, role))
            for room, role in rooms:
                room.role = role
                furnish(self.s, room, role, r, m, reserved=res, dd=self.dd, war=self.war)
                self.s.meta.rooms.append(room)
        if self.basement:
            furnish(self.s, self.basement_room, "basement", r, m, reserved=res, light=False, dd=self.dd)
            self.s.meta.rooms.append(self.basement_room)
        if self.attic_room is not None:
            furnish(self.s, self.attic_room, "attic", r, m, reserved=res, dd=self.dd)
            self.s.meta.rooms.append(self.attic_room)


def _runs(seq):
    out, start, prev = [], None, None
    for v in seq + [None]:
        if v is None:
            if start is not None:
                out.append((start, prev))
            start = None
        else:
            if start is None:
                start = v
            prev = v
    return out


def build_house(pal, rng, theme, kind, dd=True, war=0.0) -> Struct:
    return HouseBuilder(pal, rng, theme, kind, dd=dd, war=war).build()
