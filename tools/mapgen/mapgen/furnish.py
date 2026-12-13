"""Обстановка комнат по назначению: кухня, зал, спальня, сени, санузел, кладовка, подвал, чердак, магазин,
кабинет, класс... Ванильные блоки + мебель мода Doomsday Decoration (стоит на клиенте и серверах PWP).

Предмет ставится к стене «лицом» в комнату. Под окном — только низкое. После каждого предмета проверяется,
что свободный пол комнаты связан и до всех проёмов можно дойти, — иначе предмет снимается. Так комната
никогда не становится ловушкой, а обстановка каждый раз своя (случайный набор и порядок).
"""

from __future__ import annotations

from collections import deque

from .struct import Room, Struct

DIRS = {"north": (0, -1), "south": (0, 1), "west": (-1, 0), "east": (1, 0)}
OPP = {"north": "south", "south": "north", "west": "east", "east": "west"}
LEFT_OF = {"north": "west", "west": "south", "south": "east", "east": "north"}
DD = "doomsday_decoration:"

# Ориентация моделей Doomsday сверена по их JSON (facing=north, без поворота): перед — на север (ручки, экран,
# сиденье), спинка/задняя стенка — на юг, у стены — с южного края клетки. Значит предмету у стены wd — facing=OPP[wd],
# стулу «сидящий смотрит на X» — facing=X. Исключение — складной стул: у него спинка на севере (развёрнут наоборот).
CHAIR_BACKWARD = {"foldingchair"}


def chair(name: str, look: str) -> str:
    """Стул Doomsday, сидящий на котором смотрит в сторону look."""
    return f"{DD}{name}[facing={OPP[look] if name in CHAIR_BACKWARD else look}]"

BED_COLORS = ["red", "white", "light_blue", "blue", "green", "brown", "yellow", "light_gray", "pink", "cyan"]
CARPETS = ["red", "brown", "green", "blue", "gray", "light_gray", "orange", "cyan", "purple", "black", "white",
           "yellow", "magenta"]
POTTED = ["potted_red_tulip", "potted_fern", "potted_dandelion", "potted_poppy", "potted_cornflower",
          "potted_azure_bluet", "potted_oak_sapling", "potted_cactus", "potted_white_tulip", "potted_dead_bush",
          "potted_lily_of_the_valley", "flower_pot"]

# Мебель Doomsday: клетки модели при facing=north в локальных осях (i — вправо от «лица», k — к стене),
# высота в блоках. Модель смотрит «лицом» в facing, задом — к стене (wall_dir).
DDS = {
    "sofa": ([(0, 0)], 1), "sofa_2": ([(-1, 0), (0, 0), (1, 0)], 1), "fridge": ([(0, 0)], 2),
    "fridge_2": ([(0, 0)], 2), "crt": ([(-1, 0), (0, 0)], 1), "oldtv": ([(0, 0)], 1), "oldtv_2": ([(0, 0)], 1),
    "washingmachine": ([(0, 0)], 1), "bathtub": ([(0, 0), (0, 1)], 1), "closestool": ([(0, 0)], 1),
    "washbasin": ([(0, 0)], 1), "chair": ([(0, 0)], 1), "table": ([(0, 0)], 1), "desk": ([(-1, 0), (0, 0)], 1),
    "desk_2": ([(0, 0), (1, 0)], 1), "cabinet": ([(0, 0), (1, 0)], 2), "cabinet_2": ([(0, 0), (1, 0)], 2),
    "woodencabinet": ([(0, 0)], 1), "bed": ([(0, 0), (0, 1)], 1), "tablelamp": ([(0, 0)], 1),
    "radiator": ([(0, 0)], 1), "bookpile": ([(0, 0)], 1), "carton": ([(0, 0)], 1), "carton_2": ([(0, 0)], 1),
    "woodencrate": ([(0, 0)], 1), "woodenpallets": ([(dx, dz) for dx in (-1, 0, 1) for dz in (-1, 0, 1)], 1), "sandbag": ([(-1, 0), (0, 0), (1, 0)], 1),
    "sandbag_2": ([(0, 0)], 1), "trashcan": ([(0, 0)], 1), "trashbag": ([(0, 0)], 1), "oildrum": ([(0, 0)], 1),
    "generator": ([(0, 0)], 1), "kettle": ([(0, 0)], 1), "microwaveoven": ([(0, 0)], 1),
    "electricoven": ([(0, 0)], 1), "shelf": ([(0, 0), (1, 0)], 2), "woodendrawer": ([(0, 0)], 1),
    "woodendrawer_2": ([(0, 0)], 1), "phone": ([(0, 0)], 1), "radio": ([(0, 0)], 1), "teddybear": ([(0, 0)], 1),
    "plasticchair": ([(0, 0)], 1), "foldingchair": ([(0, 0)], 1), "toolbox": ([(0, 0)], 1),
    "jar": ([(0, 0)], 1), "plate": ([(0, 0)], 1), "pan": ([(0, 0)], 1), "teapot": ([(0, 0)], 1),
    "cup": ([(0, 0)], 1), "newspaper": ([(0, 0)], 1), "firstaidkit": ([(0, 0)], 1),
    "classroomdesk": ([(0, 0)], 1), "classroomchairs": ([(0, 0)], 1), "goodsshelves": ([(0, 0)], 1),
    "goodsshelves_2": ([(0, 0)], 1), "cashregister": ([(0, 0)], 1), "freezer": ([(0, 0), (1, 0)], 1),
    "pottedplant": ([(0, 0)], 2), "pottedplant_2": ([(0, 0)], 1), "office_chair": ([(0, 0)], 1),
    "monitor": ([(0, 0)], 1), "printer": ([(0, 0)], 1), "officedrawers_1": ([(0, 0)], 1),
    "metalcabinet": ([(0, 0)], 2), "luggage": ([(0, 0)], 1), "knapsack": ([(0, 0)], 1), "bucket": ([(0, 0)], 1),
    "ammunitionbox": ([(0, 0)], 1), "medicalbox": ([(0, 0)], 1), "gravestone": ([(0, 0)], 1),
    "lockers": ([(0, 0)], 2), "globe": ([(0, 0)], 1), "trophy": ([(0, 0)], 1), "watch": ([(0, 0)], 1),
}
# настенные (плоские, у стены): ставятся в клетку у стены на заданной высоте, проход не занимают
DD_WALL = {"mirror", "calendar", "hangingclothes", "electricbox", "blackboard", "crack", "bullethole",
           "whitecurtains", "redcurtains", "greencurtains", "bluecurtains", "corkboard", "missingpersonnotice"}


def _passable_id(s: Struct, i: int) -> bool:
    if i in (0, -1):
        return True
    name = s.pal.short(i)
    return name.endswith("_door") or name.endswith("_carpet") or name in (
        "lantern", "torch", "wall_torch", "ladder", "light", "vine", "crack", "bullethole", "mirror", "calendar",
        "hangingclothes", "electricbox", "roundlamps", "fluorescentlamp_1")


class RoomCtx:
    def __init__(self, s: Struct, room: Room, rng, mats: dict, reserved: set, dd: bool = True):
        self.s, self.r, self.rng, self.m, self.dd = s, room, rng, mats, dd
        self.y = room.floor_y + 1
        self.used: set = set()
        self.reserved = set(reserved)
        self.doors: set = set()
        self.windows: set = set()
        self.walls: list = []
        self._scan()

    def inside(self, x, z):
        r = self.r
        return r.x0 <= x <= r.x1 and r.z0 <= z <= r.z1

    def _scan(self):
        s, y = self.s, self.y
        for (x, z) in self.r.cells():
            here = s.get(x, y, z)
            if here not in (0, -1) and not _passable_id(s, here):
                self.used.add((x, z))
            if s.get(x, self.r.floor_y, z) == 0 or "ladder" in s.get_name(x, y, z)                     or "ladder" in s.get_name(x, self.r.floor_y, z):
                self.reserved.add((x, z))  # лаз/проём в полу
            if s.get(x, y + 1, z) not in (0, -1) and not _passable_id(s, s.get(x, y + 1, z)):
                self.used.add((x, z))  # что-то над головой (лестничный марш)
            for d, (dx, dz) in DIRS.items():
                nx, nz = x + dx, z + dz
                if self.inside(nx, nz):
                    continue
                low = s.get(nx, y, nz)
                lname = s.pal.short(low) if low > 0 else ""
                if low == 0 or lname.endswith("_door") or lname == "ladder" or lname.endswith("_stairs"):
                    self.doors.add((x, z))
                    self.reserved.add((x, z))
                    bx, bz = x - dx, z - dz
                    if self.inside(bx, bz):
                        self.reserved.add((bx, bz))
                    continue
                if low < 0:
                    continue
                self.walls.append((x, z, d))
                hi = s.get(nx, y + 1, nz)
                if hi == 0 or (hi > 0 and "pane" in s.pal.short(hi)):
                    self.windows.add((x, z, d))

    def free(self, x, z):
        return self.inside(x, z) and (x, z) not in self.used and (x, z) not in self.reserved

    def connected(self, extra_used=()) -> bool:
        used = self.used | set(extra_used)
        cells = [c for c in self.r.cells() if c not in used]
        if not cells:
            return False
        if any(t in used for t in self.doors):
            return False
        start = next(iter(self.doors)) if self.doors else cells[0]
        seen = {start}
        q = deque([start])
        while q:
            x, z = q.popleft()
            for dx, dz in DIRS.values():
                n = (x + dx, z + dz)
                if n not in seen and self.inside(*n) and n not in used:
                    seen.add(n)
                    q.append(n)
        return len(seen) == len(cells)

    def wall_slots(self):
        out = list(self.walls)
        self.rng.shuffle(out)
        return out

    def put(self, x, dy, z, state):
        self.s.set(x, self.y + dy, z, state)

    def try_place(self, cells, writer, tall=False, wall_dir=None) -> bool:
        cells = list(cells)
        if not cells or not all(self.free(*c) for c in cells):
            return False
        if tall and wall_dir and any((x, z, wall_dir) in self.windows for (x, z) in cells):
            return False
        if not self.connected(cells):
            return False
        writer()
        self.used.update(cells)
        return True

    # ---- мебель Doomsday ----
    def dd_cells(self, name, x, z, wd):
        """Клетки модели при постановке к стене wd с якорем в (x,z) (у стены)."""
        local, h = DDS[name]
        ax, az = DIRS[LEFT_OF[wd]]  # локальная +i
        bx, bz = DIRS[wd]  # локальная +k — к стене
        kmax = max(k for _, k in local)
        cells = []
        for (i, k) in local:
            kk = k - kmax
            cells.append((x + ax * i + bx * kk, z + az * i + bz * kk))
        return cells, h

    def dd_place(self, name, x, z, wd, on_top=None) -> bool:
        if not self.dd:
            return False
        cells, h = self.dd_cells(name, x, z, wd)
        # якорь — клетка модели (0,0)
        loc = DDS[name][0]
        kmax = max(k for _, k in loc)
        ax, az = DIRS[LEFT_OF[wd]]
        bx, bz = DIRS[wd]
        px, pz = x - bx * kmax, z - bz * kmax  # (0,0) модели
        face = OPP[wd]

        def w():
            self.put(px, 0, pz, f"{DD}{name}[facing={face}]")
            # клетки, которые модель накрывает, — невидимый барьер: внутрь модели не зайти
            for (cx, cz) in cells:
                if (cx, cz) != (px, pz):
                    self.put(cx, 0, cz, "barrier")
                for dy in range(1, h):
                    self.put(cx, dy, cz, "barrier" if (cx, cz) != (px, pz) else "air")
            if on_top:
                self.put(px, h, pz, on_top)
        return self.try_place(cells, w, tall=h >= 2, wall_dir=wd)

    def dd_wall(self, name, x, z, wd, dy=2):
        """Плоское на стене (зеркало, календарь, трещина) — над головой, проход не занимает."""
        if not self.dd:
            return False
        if self.s.get(x, self.y + dy, z) != 0 or (x, z) in self.used or (x, z) in self.reserved:
            return False
        st = f"{DD}{name}[facing={OPP[wd]}]"
        if dy < 2:
            # на высоте тела — клетка считается занятой (форму столкновения мода не знаем)
            return self.try_place([(x, z)], lambda: self.put(x, dy, z, st))
        self.put(x, dy, z, st)
        return True


# ---------------- предметы ----------------
# функция (ctx, x, z, wall_dir) -> bool; (x, z) — клетка у стены, wall_dir — где стена.


def _along(x, z, wd, n):
    ax, az = DIRS[LEFT_OF[OPP[wd]]]
    return [(x + ax * i, z + az * i) for i in range(n)]


def _small(ctx):
    """Мелочь на стол/тумбу/столешницу."""
    if ctx.dd and ctx.rng.random() < 0.6:
        return f"{DD}{ctx.rng.choice(['teapot', 'cup', 'plate', 'jar', 'kettle', 'bookpile', 'radio', 'phone', 'newspaper', 'tablelamp', 'pan', 'watch'])}[facing={ctx.rng.choice(list(DIRS))}]"
    return ctx.rng.choice(POTTED + ["lantern", "candle[lit=false]", "air", "air"])


def it_bed(ctx: RoomCtx, x, z, wd, double=False):
    if ctx.dd and not double and ctx.rng.random() < 0.35:
        if ctx.dd_place("bed", x, z, wd):
            return True
    face = OPP[wd]
    dx, dz = DIRS[face]
    color = ctx.rng.choice(BED_COLORS)
    cols = _along(x, z, wd, 2 if double else 1)
    cells = []
    for (cx, cz) in cols:
        cells += [(cx, cz), (cx + dx, cz + dz)]

    def w():
        for (cx, cz) in cols:
            ctx.put(cx, 0, cz, f"{color}_bed[facing={wd},part=head]")
            ctx.put(cx + dx, 0, cz + dz, f"{color}_bed[facing={wd},part=foot]")

    ok = ctx.try_place(cells, w)
    if ok:
        ax, az = DIRS[LEFT_OF[face]]
        for (tx, tz) in ((cols[-1][0] + ax, cols[-1][1] + az), (cols[0][0] - ax, cols[0][1] - az)):
            if ctx.rng.random() < 0.75 and ctx.free(tx, tz):
                if ctx.dd and ctx.rng.random() < 0.5:
                    if ctx.dd_place("woodendrawer", tx, tz, wd, on_top=f"{DD}tablelamp[facing={face}]"):
                        break
                if ctx.try_place([(tx, tz)], lambda tx=tx, tz=tz: (
                        ctx.put(tx, 0, tz, f"{ctx.m['wood']}_trapdoor[half=top,facing={face}]"),
                        ctx.put(tx, 1, tz, _small(ctx)))):
                    break
        rx, rz = cols[0][0] + dx * 2, cols[0][1] + dz * 2
        if ctx.free(rx, rz) and ctx.s.get(rx, ctx.y, rz) == 0:
            ctx.put(rx, 0, rz, f"{ctx.rng.choice(CARPETS)}_carpet")
    return ok


def it_wardrobe(ctx, x, z, wd):
    if ctx.dd and ctx.rng.random() < 0.6:
        if ctx.dd_place(ctx.rng.choice(["cabinet", "cabinet_2", "shelf"]), x, z, wd):
            return True
    face = OPP[wd]
    cells = _along(x, z, wd, ctx.rng.choice([1, 2]))
    wood = ctx.m["wood_dark"]

    def w():
        for (cx, cz) in cells:
            ctx.put(cx, 0, cz, f"barrel[facing={face}]" if ctx.rng.random() < 0.3 else f"{wood}_planks")
            ctx.put(cx, 1, cz, f"{wood}_planks")
            ctx.put(cx, 2, cz, f"{wood}_trapdoor[half=bottom,facing={face}]")
    return ctx.try_place(cells, w, tall=True, wall_dir=wd)


def it_chest(ctx, x, z, wd):
    face = OPP[wd]
    if ctx.dd and ctx.rng.random() < 0.5:
        return ctx.dd_place(ctx.rng.choice(["woodendrawer", "woodendrawer_2", "woodencabinet"]), x, z, wd,
                            on_top=_small(ctx))
    return ctx.try_place([(x, z)], lambda: ctx.put(x, 0, z, f"chest[facing={face}]"))


def it_barrels(ctx, x, z, wd):
    n = ctx.rng.choice([1, 2, 3])
    cells = _along(x, z, wd, n)

    def w():
        for (cx, cz) in cells:
            if ctx.dd and ctx.rng.random() < 0.45:
                ctx.put(cx, 0, cz, f"{DD}{ctx.rng.choice(['woodencrate', 'carton', 'carton_2', 'oildrum', 'trashbag', 'bucket', 'toolbox'])}[facing={OPP[wd]}]")
                continue
            ctx.put(cx, 0, cz, ctx.rng.choice(["barrel[facing=up]", "barrel[facing=up]", "composter",
                                                "hay_block[axis=y]", f"{ctx.m['wood']}_planks"]))
            if ctx.rng.random() < 0.4:
                ctx.put(cx, 1, cz, ctx.rng.choice(["barrel[facing=up]", ctx.rng.choice(POTTED), "lantern",
                                                    "cauldron", _small(ctx)]))
    return ctx.try_place(cells, w)


def it_bookshelf(ctx, x, z, wd):
    cells = _along(x, z, wd, ctx.rng.choice([1, 2]))

    def w():
        for (cx, cz) in cells:
            ctx.put(cx, 0, cz, "bookshelf")
            ctx.put(cx, 1, cz, "bookshelf" if ctx.rng.random() < 0.7 else ctx.rng.choice(POTTED))
    return ctx.try_place(cells, w, tall=True, wall_dir=wd)


def it_sofa(ctx, x, z, wd):
    if ctx.dd and ctx.rng.random() < 0.7:
        if ctx.rng.random() < 0.4 and ctx.dd_place("sofa_2", x, z, wd):
            return True
        cells = _along(x, z, wd, ctx.rng.choice([2, 3]))
        if all(ctx.free(*c) for c in cells) and ctx.try_place(
                cells, lambda: [ctx.put(cx, 0, cz, f"{DD}sofa[facing={OPP[wd]}]") for (cx, cz) in cells]):
            return True
    face = OPP[wd]
    cells = _along(x, z, wd, ctx.rng.choice([2, 3]))

    def w():
        for (cx, cz) in cells:
            ctx.put(cx, 0, cz, f"{ctx.m['wood_dark']}_stairs[facing={wd},half=bottom]")
    return ctx.try_place(cells, w)


def it_stove(ctx, x, z, wd):
    face = OPP[wd]
    cells = _along(x, z, wd, 2)

    def w():
        (ax, az), (bx, bz) = cells
        if ctx.dd and ctx.rng.random() < 0.5:
            ctx.put(ax, 0, az, f"{DD}electricoven[facing={face}]")
            ctx.put(ax, 1, az, f"{DD}{ctx.rng.choice(['pan', 'kettle', 'teapot'])}[facing={face}]")
        else:
            ctx.put(ax, 0, az, f"{ctx.rng.choice(['smoker', 'furnace'])}[facing={face},lit=false]")
        ctx.put(bx, 0, bz, f"{DD}washbasin[facing={face}]" if ctx.dd and ctx.rng.random() < 0.5 else
                ctx.rng.choice(["water_cauldron[level=3]", "cauldron", "barrel[facing=up]"]))
        if ctx.rng.random() < 0.7:
            ctx.put(bx, 2, bz, f"{ctx.m['wood']}_trapdoor[half=top,facing={face},open=false]")
    return ctx.try_place(cells, w)


def it_counter(ctx, x, z, wd):
    face = OPP[wd]
    cells = _along(x, z, wd, ctx.rng.choice([2, 3, 4]))

    def w():
        for (cx, cz) in cells:
            r = ctx.rng.random()
            if r < 0.2:
                ctx.put(cx, 0, cz, f"barrel[facing={face}]")
            elif r < 0.3:
                ctx.put(cx, 0, cz, "crafting_table")
            elif r < 0.45 and ctx.dd:
                ctx.put(cx, 0, cz, f"{DD}woodencabinet[facing={face}]")
            else:
                ctx.put(cx, 0, cz, f"{ctx.m['wood']}_planks")
            if ctx.rng.random() < 0.5:
                ctx.put(cx, 1, cz, _small(ctx) if not ctx.dd or ctx.rng.random() < 0.7 else
                        f"{DD}microwaveoven[facing={face}]")
            if ctx.rng.random() < 0.6:
                ctx.put(cx, 2, cz, f"{ctx.m['wood']}_trapdoor[half=top,facing={face},open=false]")
    return ctx.try_place(cells, w)


def it_fridge(ctx, x, z, wd):
    if ctx.dd and ctx.dd_place(ctx.rng.choice(["fridge", "fridge_2"]), x, z, wd):
        return True
    face = OPP[wd]

    def w():
        ctx.put(x, 0, z, "quartz_pillar[axis=y]")
        ctx.put(x, 1, z, "quartz_pillar[axis=y]")
    return ctx.try_place([(x, z)], w, tall=True, wall_dir=wd)


def it_russian_stove(ctx, x, z, wd):
    """Печь 2x2 белёная, с устьем и лежанкой."""
    face = OPP[wd]
    a = _along(x, z, wd, 2)
    dx, dz = DIRS[face]
    cells = a + [(cx + dx, cz + dz) for (cx, cz) in a]
    body = ctx.m.get("stove", "white_terracotta")

    def w():
        for (cx, cz) in cells:
            ctx.put(cx, 0, cz, body)
            ctx.put(cx, 1, cz, body)
        ctx.put(a[0][0] + dx, 0, a[0][1] + dz, f"furnace[facing={face},lit=false]")
        ctx.put(a[1][0] + dx, 1, a[1][1] + dz, f"{ctx.rng.choice(CARPETS)}_carpet")
        ctx.put(a[1][0], 2, a[1][1], "bricks")
    return ctx.try_place(cells, w, tall=True, wall_dir=wd)


def it_desk(ctx, x, z, wd):
    face = OPP[wd]
    if ctx.dd and ctx.rng.random() < 0.5:
        nm = ctx.rng.choice(["desk", "desk_2"])
        cells, _ = ctx.dd_cells(nm, x, z, wd)
        if ctx.dd_place(nm, x, z, wd, on_top=None):
            dx, dz = DIRS[face]
            for (cx, cz) in cells[:1]:
                if ctx.free(cx + dx, cz + dz):
                    ctx.try_place([(cx + dx, cz + dz)], lambda cx=cx, cz=cz: ctx.put(
                        cx + dx, 0, cz + dz, chair(ctx.rng.choice(['office_chair', 'chair', 'foldingchair']), wd)))
            ctx.put(cells[0][0], 1, cells[0][1], f"{DD}{ctx.rng.choice(['monitor', 'tablelamp', 'bookpile', 'phone'])}[facing={face}]")
            return True
    dx, dz = DIRS[face]
    cells = [(x, z), (x + dx, z + dz)]

    def w():
        ctx.put(x, 0, z, f"{ctx.m['wood_dark']}_trapdoor[half=top,facing={face}]" if ctx.rng.random() < 0.5
                else f"{ctx.m['wood']}_slab[type=top]")
        ctx.put(x, 1, z, _small(ctx))
        ctx.put(x + dx, 0, z + dz, f"{ctx.m['wood']}_stairs[facing={face},half=bottom]")
    return ctx.try_place(cells, w)


def it_bench(ctx, x, z, wd):
    cells = _along(x, z, wd, ctx.rng.choice([2, 3]))

    def w():
        for (cx, cz) in cells:
            ctx.put(cx, 0, cz, f"{ctx.m['wood']}_slab[type=bottom]")
    return ctx.try_place(cells, w)


def it_coatrack(ctx, x, z, wd):
    if ctx.dd and ctx.dd_wall("hangingclothes", x, z, wd, dy=1) and ctx.rng.random() < 0.7:
        # вешалка на стене не мешает проходу; под ней — сумка или обувь
        if ctx.free(x, z) and ctx.rng.random() < 0.5:
            ctx.try_place([(x, z)], lambda: ctx.put(x, 0, z, f"{DD}{ctx.rng.choice(['knapsack', 'luggage', 'bucket'])}[facing={OPP[wd]}]"))
        return True

    def w():
        ctx.put(x, 0, z, f"{ctx.m['wood_dark']}_fence")
        ctx.put(x, 1, z, f"{ctx.rng.choice(['brown', 'black', 'gray', 'green'])}_carpet")
    return ctx.try_place([(x, z)], w)


def it_firewood(ctx, x, z, wd):
    cells = _along(x, z, wd, ctx.rng.choice([1, 2]))
    axis = "x" if wd in ("north", "south") else "z"

    def w():
        for (cx, cz) in cells:
            ctx.put(cx, 0, cz, f"{ctx.rng.choice(['oak', 'birch', 'spruce'])}_log[axis={axis}]")
            if ctx.rng.random() < 0.5:
                ctx.put(cx, 1, cz, f"{ctx.rng.choice(['oak', 'birch', 'spruce'])}_log[axis={axis}]")
    return ctx.try_place(cells, w)


def it_shelf_jars(ctx, x, z, wd):
    cells = _along(x, z, wd, ctx.rng.choice([2, 3]))
    face = OPP[wd]

    def w():
        for (cx, cz) in cells:
            ctx.put(cx, 0, cz, ctx.rng.choice(["barrel[facing=up]", f"{ctx.m['wood']}_planks", "composter"]))
            ctx.put(cx, 1, cz, f"{DD}jar[facing={face}]" if ctx.dd and ctx.rng.random() < 0.6 else
                    ctx.rng.choice(["flower_pot", "flower_pot", "air", "lantern"]))
            if ctx.rng.random() < 0.6:
                ctx.put(cx, 2, cz, f"{ctx.m['wood']}_slab[type=top]")
    return ctx.try_place(cells, w)


def it_washstand(ctx, x, z, wd):
    if ctx.dd and ctx.dd_place("washbasin", x, z, wd):
        ctx.dd_wall("mirror", x, z, wd, dy=2)
        return True
    return ctx.try_place([(x, z)], lambda: ctx.put(x, 0, z, ctx.rng.choice(["water_cauldron[level=3]", "cauldron"])))


def it_toilet(ctx, x, z, wd):
    if ctx.dd and ctx.dd_place("closestool", x, z, wd):
        return True
    return ctx.try_place([(x, z)], lambda: ctx.put(x, 0, z, f"quartz_stairs[facing={wd},half=bottom]"))


def it_bathtub(ctx, x, z, wd):
    if ctx.dd and ctx.dd_place("bathtub", x, z, wd):
        return True
    cells = _along(x, z, wd, 2)
    return ctx.try_place(cells, lambda: [ctx.put(cx, 0, cz, "water_cauldron[level=3]") for (cx, cz) in cells])


def it_washer(ctx, x, z, wd):
    return ctx.dd_place("washingmachine", x, z, wd)


def it_tv(ctx, x, z, wd):
    face = OPP[wd]
    if ctx.dd:
        tv = ctx.rng.choice(["oldtv", "oldtv_2"])
        if ctx.dd_place(ctx.rng.choice(["woodendrawer", "woodencabinet"]), x, z, wd, on_top=f"{DD}{tv}[facing={face}]"):
            return True

    def w():
        ctx.put(x, 0, z, f"{ctx.m['wood_dark']}_planks")
        ctx.put(x, 1, z, ctx.rng.choice(["jukebox", "black_concrete", f"dropper[facing={face}]"]))
    return ctx.try_place([(x, z)], w, tall=True, wall_dir=wd)


def it_radiator(ctx, x, z, wd):
    """Батарея под окном."""
    if (x, z, wd) not in ctx.windows:
        return False
    return ctx.dd_place("radiator", x, z, wd)


def it_plant(ctx, x, z, wd):
    if ctx.dd:
        return ctx.dd_place(ctx.rng.choice(["pottedplant", "pottedplant_2"]), x, z, wd)
    return ctx.try_place([(x, z)], lambda: ctx.put(x, 0, z, ctx.rng.choice(POTTED)))


def it_shop_shelf(ctx, x, z, wd):
    cells = _along(x, z, wd, ctx.rng.choice([2, 3, 4]))
    face = OPP[wd]

    def w():
        for (cx, cz) in cells:
            if ctx.dd and ctx.rng.random() < 0.7:
                ctx.put(cx, 0, cz, f"{DD}{ctx.rng.choice(['goodsshelves', 'goodsshelves_2'])}[facing={face}]")
                ctx.put(cx, 1, cz, f"{DD}{ctx.rng.choice(['goodsshelves', 'goodsshelves_2'])}[facing={face}]"
                        if ctx.rng.random() < 0.5 else "air")
            else:
                ctx.put(cx, 0, cz, "barrel[facing=up]" if ctx.rng.random() < 0.5 else "bookshelf")
                ctx.put(cx, 1, cz, ctx.rng.choice(["bookshelf", "barrel[facing=up]", "flower_pot", "melon",
                                                    "pumpkin"]))
    return ctx.try_place(cells, w, tall=True, wall_dir=wd)


def it_shop_counter(ctx, x, z, wd):
    face = OPP[wd]
    cells = _along(x, z, wd, 3)

    def w():
        for i, (cx, cz) in enumerate(cells):
            ctx.put(cx, 0, cz, f"{ctx.m['wood_dark']}_planks")
            if i == 1:
                ctx.put(cx, 1, cz, f"{DD}cashregister[facing={face}]" if ctx.dd else "lectern[facing=" + face + "]")
    return ctx.try_place(cells, w)


def it_freezer(ctx, x, z, wd):
    return ctx.dd_place("freezer", x, z, wd)


def it_crates(ctx, x, z, wd):
    cells = _along(x, z, wd, ctx.rng.choice([1, 2, 3]))

    def w():
        for (cx, cz) in cells:
            if ctx.dd and ctx.rng.random() < 0.5:
                ctx.put(cx, 0, cz, f"{DD}{ctx.rng.choice(['woodencrate', 'carton', 'carton_2', 'luggage', 'knapsack', 'oildrum'])}[facing={OPP[wd]}]")
                continue
            ctx.put(cx, 0, cz, ctx.rng.choice(["barrel[facing=up]", "spruce_planks", "oak_planks", "hay_block",
                                                "chest[facing=" + OPP[wd] + "]"]))
            if ctx.rng.random() < 0.5:
                ctx.put(cx, 1, cz, ctx.rng.choice(["barrel[facing=up]", "spruce_planks", "white_wool",
                                                    "brown_wool", _small(ctx)]))
    return ctx.try_place(cells, w)


def it_kidsroom(ctx, x, z, wd):
    return ctx.dd_place(ctx.rng.choice(["teddybear", "teddybear", "globe"]), x, z, wd)


def it_lockers(ctx, x, z, wd):
    if ctx.dd and ctx.dd_place(ctx.rng.choice(["lockers", "metalcabinet"]), x, z, wd):
        return True
    return it_wardrobe(ctx, x, z, wd)


def it_board(ctx, x, z, wd):
    cells = _along(x, z, wd, 3)
    ax, az = DIRS[wd]

    def w():
        for (cx, cz) in cells:
            if ctx.dd:
                ctx.put(cx, 1, cz, f"{DD}blackboard[facing={OPP[wd]}]")
            else:
                ctx.s.set(cx + ax, ctx.y + 1, cz + az, "black_concrete")
                ctx.s.set(cx + ax, ctx.y + 2, cz + az, "black_concrete")
        ctx.put(cells[1][0], 0, cells[1][1], f"{DD}desk[facing={OPP[wd]}]" if ctx.dd else
                f"{ctx.m['wood']}_slab[type=bottom]")
    if not all(ctx.free(*c) for c in cells):
        return False
    return ctx.try_place([cells[1]], w)


def it_office(ctx, x, z, wd):
    if not ctx.dd:
        return it_desk(ctx, x, z, wd)
    return ctx.dd_place(ctx.rng.choice(["officedrawers_1", "metalcabinet", "printer"]), x, z, wd)


def it_ammo(ctx, x, z, wd):
    cells = _along(x, z, wd, ctx.rng.choice([1, 2]))
    if not ctx.dd:
        return False
    return ctx.try_place(cells, lambda: [ctx.put(cx, 0, cz, f"{DD}{ctx.rng.choice(['ammunitionbox', 'medicalbox', 'firstaidkit', 'woodencrate', 'sandbag_2'])}[facing={OPP[wd]}]") for (cx, cz) in cells])


KITS = {
    "kitchen": [(it_stove, 1, 1.0), (it_counter, 1, 0.9), (it_fridge, 1, 0.75), (it_barrels, 1, 0.5),
                (it_shelf_jars, 1, 0.4), (it_radiator, 1, 0.5), (it_chest, 1, 0.3)],
    "living": [(it_sofa, 1, 0.95), (it_tv, 1, 0.8), (it_bookshelf, 1, 0.5), (it_wardrobe, 1, 0.5),
               (it_plant, 1, 0.6), (it_radiator, 2, 0.6), (it_chest, 1, 0.4), (it_desk, 1, 0.25)],
    "hata_main": [(it_russian_stove, 1, 1.0), (it_bed, 1, 0.8), (it_bench, 2, 0.8), (it_chest, 1, 0.7),
                  (it_shelf_jars, 1, 0.5), (it_tv, 1, 0.3), (it_plant, 1, 0.4)],
    "bedroom": [(it_bed, 1, 1.0), (it_wardrobe, 1, 0.85), (it_chest, 1, 0.5), (it_desk, 1, 0.45),
                (it_radiator, 1, 0.5), (it_kidsroom, 1, 0.25), (it_bed, 1, 0.3), (it_bookshelf, 1, 0.3)],
    "bedroom_double": [(lambda c, x, z, d: it_bed(c, x, z, d, double=True), 1, 1.0), (it_wardrobe, 1, 0.85),
                       (it_chest, 1, 0.5), (it_tv, 1, 0.35), (it_radiator, 1, 0.5), (it_plant, 1, 0.4)],
    "hall": [(it_coatrack, 1, 0.85), (it_bench, 1, 0.6), (it_barrels, 1, 0.4), (it_firewood, 1, 0.3),
             (it_plant, 1, 0.4), (it_chest, 1, 0.25)],
    "storage": [(it_barrels, 2, 1.0), (it_crates, 2, 0.9), (it_shelf_jars, 1, 0.7), (it_firewood, 1, 0.5),
                (it_washer, 1, 0.3), (it_chest, 1, 0.5)],
    "bath": [(it_bathtub, 1, 0.8), (it_washstand, 1, 1.0), (it_toilet, 1, 0.9), (it_washer, 1, 0.5)],
    "basement": [(it_shelf_jars, 2, 1.0), (it_barrels, 2, 1.0), (it_crates, 1, 0.8), (it_chest, 1, 0.6),
                 (it_ammo, 1, 0.25), (it_firewood, 1, 0.3)],
    "attic": [(it_crates, 2, 1.0), (it_barrels, 1, 0.7), (it_chest, 1, 0.6), (it_kidsroom, 1, 0.3)],
    "shop": [(it_shop_shelf, 3, 1.0), (it_fridge, 2, 0.8), (it_freezer, 1, 0.7), (it_shop_counter, 1, 1.0),
             (it_barrels, 1, 0.5), (it_plant, 1, 0.4)],
    "office": [(it_desk, 2, 1.0), (it_office, 2, 0.8), (it_bookshelf, 1, 0.6), (it_lockers, 1, 0.5),
               (it_plant, 1, 0.6), (it_radiator, 2, 0.5)],
    "classroom": [(it_board, 1, 1.0), (it_bookshelf, 1, 0.6), (it_lockers, 1, 0.4), (it_plant, 1, 0.5),
                  (it_radiator, 2, 0.7)],
    "workshop": [(it_crates, 2, 1.0), (it_barrels, 1, 0.8), (it_counter, 1, 0.6), (it_ammo, 1, 0.3)],
    "barracks": [(it_bed, 3, 1.0), (it_lockers, 2, 0.8), (it_ammo, 2, 0.9), (it_crates, 1, 0.6)],
    "empty": [],
}

CENTER_TABLE_ROLES = {"kitchen", "living", "hata_main", "office"}
RUG_ROLES = {"living", "bedroom", "bedroom_double", "office"}


def furnish(s: Struct, room: Room, role: str, rng, mats: dict, reserved=(), light=True, dd=True, war=0.0):
    ctx = RoomCtx(s, room, rng, mats, reserved, dd)
    for fn, count, prob in KITS.get(role, []):
        for _ in range(count):
            if rng.random() > prob:
                continue
            for (x, z, wd) in ctx.wall_slots():
                if fn(ctx, x, z, wd):
                    break
    if role == "classroom":
        _school_rows(ctx)
    elif role in CENTER_TABLE_ROLES and room.w >= 4 and room.d >= 4:
        _center_table(ctx)
    if role in RUG_ROLES and rng.random() < 0.7:
        _rug(ctx)
    if dd and rng.random() < 0.25:
        _wall_bits(ctx)
    if war > 0:
        _war(ctx, war)
    if light:
        _light(ctx)
    return ctx


def _center_table(ctx: RoomCtx):
    r = ctx.r
    cx, cz = (r.x0 + r.x1) // 2, (r.z0 + r.z1) // 2
    big = r.w >= 6 and ctx.rng.random() < 0.5
    tcells = [(cx, cz)] + ([(cx + 1, cz)] if big else [])
    if not all(ctx.free(*c) for c in tcells):
        return
    wood = ctx.m["wood_dark"]
    use_dd = ctx.dd and ctx.rng.random() < 0.5
    cloth = ctx.rng.choice(["white_carpet", "white_carpet", "red_carpet", "light_gray_carpet", None, None])

    def w():
        for (x, z) in tcells:
            if use_dd:
                ctx.put(x, 0, z, f"{DD}table")
                ctx.put(x, 1, z, _small(ctx))
            else:
                ctx.put(x, 0, z, f"{wood}_fence")
                ctx.put(x, 1, z, cloth or f"{ctx.m['wood']}_pressure_plate")
    if not ctx.try_place(tcells, w):
        return
    for (tx, tz) in tcells:
        for d, (dx, dz) in DIRS.items():
            x, z = tx + dx, tz + dz
            if ctx.rng.random() < 0.65 and ctx.free(x, z):
                st = chair(ctx.rng.choice(['chair', 'plasticchair', 'foldingchair']), OPP[d]) if use_dd \
                    else f"{ctx.m['wood']}_stairs[facing={d},half=bottom]"
                ctx.try_place([(x, z)], lambda x=x, z=z, st=st: ctx.put(x, 0, z, st))


def _school_rows(ctx: RoomCtx):
    r = ctx.r
    for z in range(r.z0 + 2, r.z1, 2):
        for x in range(r.x0 + 1, r.x1, 2):
            if ctx.free(x, z) and ctx.free(x, z + 1):
                if ctx.dd:
                    ctx.try_place([(x, z), (x, z + 1)], lambda x=x, z=z: (
                        ctx.put(x, 0, z, f"{DD}classroomdesk[facing=south]"),
                        ctx.put(x, 0, z + 1, f"{DD}classroomchairs[facing=north]")))
                else:
                    ctx.try_place([(x, z), (x, z + 1)], lambda x=x, z=z: (
                        ctx.put(x, 0, z, f"{ctx.m['wood']}_slab[type=top]"),
                        ctx.put(x, 0, z + 1, f"{ctx.m['wood']}_stairs[facing=south,half=bottom]")))


def _rug(ctx: RoomCtx):
    r = ctx.r
    if r.w < 4 or r.d < 4:
        return
    col = ctx.rng.choice(CARPETS)
    for z in range(r.z0 + 1, r.z1):
        for x in range(r.x0 + 1, r.x1):
            if ctx.s.get(x, ctx.y, z) in (0, -1) and (x, z) not in ctx.used and ctx.s.get(x, r.floor_y, z) > 0:
                ctx.put(x, 0, z, f"{col}_carpet")


def _wall_bits(ctx: RoomCtx):
    for (x, z, wd) in ctx.wall_slots()[:2]:
        if (x, z, wd) in ctx.windows:
            continue
        ctx.dd_wall(ctx.rng.choice(["calendar", "mirror", "electricbox"]), x, z, wd, dy=1 if ctx.rng.random() < 0.3 else 2)


def _war(ctx: RoomCtx, war: float):
    """Следы боя: трещины, пулевые дыры над головой, мешки с песком у окон."""
    for (x, z, wd) in ctx.wall_slots():
        if ctx.rng.random() < war * 0.5:
            ctx.dd_wall(ctx.rng.choice(["crack", "bullethole", "bullethole"]), x, z, wd, dy=2)
    if ctx.rng.random() < war:
        for (x, z, wd) in list(ctx.windows):
            if ctx.rng.random() < 0.6 and ctx.free(x, z):
                ctx.try_place([(x, z)], lambda x=x, z=z, wd=wd: ctx.put(
                    x, 0, z, f"{DD}sandbag_2[facing={OPP[wd]}]" if ctx.dd else "sandstone_wall"))


def _light(ctx: RoomCtx):
    r = ctx.r
    cx, cz = (r.x0 + r.x1) // 2, (r.z0 + r.z1) // 2
    top = ctx.y + 2
    if ctx.s.get(cx, top, cz) == 0 and ctx.s.get(cx, top + 1, cz) > 0:
        ctx.s.set(cx, top, cz, "lantern[hanging=true]")
