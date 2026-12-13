"""Мелочи снаружи: модели Doomsday с поворотом и объёмом, фонари, таблички."""

from __future__ import annotations

from .struct import Struct

DD = "doomsday_decoration:"

# клетки модели при facing=north (dx, dz), высота в блоках; модель стоит в (0, 0)
OUT = {
    "oildrum": ([(0, 0)], 1), "woodencrate": ([(0, 0)], 1), "plasticbox": ([(0, 0)], 1),
    "weaponbox": ([(0, 0)], 1), "trafficcone": ([(0, 0)], 1), "fire_hydrant": ([(0, 0)], 1),
    "gastank": ([(0, 0)], 1), "gravestone": ([(0, 0)], 1), "bench": ([(0, 0)], 1), "toolbox": ([(0, 0)], 1),
    "trashcan": ([(0, 0)], 1), "trashcan_2": ([(0, 0)], 2), "generator": ([(0, 0)], 1),
    "hesco": ([(0, 0), (1, 0), (0, 1), (1, 1)], 2), "sandbag": ([(-1, 0), (0, 0), (1, 0)], 1),
    "sandbag_4": ([(-1, 0), (0, 0), (1, 0)], 1), "woodenpallets": ([(dx, dz) for dx in (-1, 0, 1) for dz in (-1, 0, 1)], 1), "acrate": ([(0, 0)], 1),
    "parkbenches": ([(-1, 0), (0, 0), (1, 0)], 2), "bus_stop_board": ([(0, 0)], 1),
    "floodlight": ([(0, 0)], 1), "trailergenerator": ([(0, 0), (0, 1)], 1),
}
CARS = ["discardgreycar_1", "discardgreycar_2", "discardwhitevan_1", "discardgreenpickuptruck",
        "discardgreystationwagon", "discardbluecar_1", "discardredcar_1", "discardbrownjeep_1",
        "discardkhakicar_1", "discardwhitecar_1", "discardgreenvan_1", "discardbluepickuptruck"]


def rot(dx, dz, facing):
    if facing == "north":
        return dx, dz
    if facing == "east":
        return -dz, dx
    if facing == "south":
        return -dx, -dz
    return dz, -dx


def dd_cells(name, x, z, facing):
    if name in CARS:
        cells = [(dx, dz) for dx in (-1, 0, 1) for dz in (-1, 0, 1)]
        return [(x + a, z + b) for a, b in cells], 2
    cells, h = OUT[name]
    return [(x + rot(a, b, facing)[0], z + rot(a, b, facing)[1]) for a, b in cells], h


def dd_fits(s: Struct, name, x, y, z, facing) -> bool:
    cells, h = dd_cells(name, x, z, facing)
    for (cx, cz) in cells:
        if not (0 <= cx < s.w and 0 <= cz < s.d):
            return False
        for dy in range(h):
            if s.get(cx, y + dy, cz) not in (-1, 0):
                return False
    return True


def dd_put(s: Struct, name, x, y, z, facing, force=False) -> bool:
    """Модель в (x, y, z); остальные клетки её объёма — барьер (не пройти сквозь, пули держит)."""
    if not force and not dd_fits(s, name, x, y, z, facing):
        return False
    cells, h = dd_cells(name, x, z, facing)
    for (cx, cz) in cells:
        for dy in range(h):
            s.set(cx, y + dy, cz, "barrier" if (cx, cz, dy) != (x, z, 0) else f"{DD}{name}[facing={facing}]")
    return True


def lamp_post(s: Struct, x, y, z, h=4, post="spruce_fence", arm=None):
    """Столб с фонарём: на столбе — подвесной фонарь на перекладине (arm — направление)."""
    for dy in range(h):
        s.set(x, y + dy, z, post)
    if arm:
        ax, az = {"north": (0, -1), "south": (0, 1), "east": (1, 0), "west": (-1, 0)}[arm]
        s.set(x, y + h, z, post)
        s.set(x + ax, y + h, z + az, post)
        s.set(x + ax, y + h - 1, z + az, "lantern[hanging=true,waterlogged=false]")
    else:
        s.set(x, y + h, z, "lantern[hanging=false,waterlogged=false]")


def sign_text(lines, color="black"):
    """Данные блок-сущности таблички (1.20): front_text с 4 строками JSON."""
    from . import nbt
    msgs = [f'{{"text":"{t}"}}' for t in (list(lines) + ["", "", "", ""])[:4]]
    return {"front_text": {"messages": nbt.List(8, msgs), "color": color, "has_glowing_text": nbt.Byte(0)},
            "back_text": {"messages": nbt.List(8, ['{"text":""}'] * 4), "color": "black",
                          "has_glowing_text": nbt.Byte(0)},
            "is_waxed": nbt.Byte(1)}
