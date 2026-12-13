"""Свойства блоков, которые нужны генератору: проходимость, опора, «полный куб», повороты.

Классы по короткому имени без «minecraft:». Таблица грубая, но консервативная: что не знаем —
считаем сплошным полным блоком.
"""

from __future__ import annotations

import re

FLOWERS = {
    "dandelion", "poppy", "blue_orchid", "allium", "azure_bluet", "red_tulip", "orange_tulip", "white_tulip",
    "pink_tulip", "oxeye_daisy", "cornflower", "lily_of_the_valley",
}
TALL_PLANTS = {"sunflower", "lilac", "rose_bush", "peony", "tall_grass", "large_fern"}
SMALL_PLANTS = {"grass", "fern", "dead_bush", "sweet_berry_bush", "wheat", "carrots", "potatoes", "beetroots",
                "sugar_cane", "brown_mushroom", "red_mushroom", "spruce_sapling", "oak_sapling"} | FLOWERS

_PASSABLE_EXACT = {
    "air", "cave_air", "void_air", "torch", "wall_torch", "lantern", "soul_lantern", "ladder", "vine", "rail",
    "powered_rail", "redstone_wire", "water", "snow", "cobweb", "tripwire", "light", "lever", "chain",
} | SMALL_PLANTS | TALL_PLANTS
_PASSABLE_SUFFIX = ("_door", "_carpet", "_pressure_plate", "_button", "_sign", "_wall_sign", "_banner",
                    "_wall_banner", "_hanging_sign")

# не полный куб: к ним забор не цепляется, на них нельзя «стоять как на полу» без оговорок
_PARTIAL_SUFFIX = ("_stairs", "_slab", "_fence", "_fence_gate", "_wall", "_pane", "_trapdoor", "_bed", "_door",
                   "_carpet", "_pressure_plate", "_button", "_sign", "_wall_sign", "_banner", "_wall_banner",
                   "_candle", "_head", "_skull", "_rail")
_PARTIAL_EXACT = {"iron_bars", "chest", "trapped_chest", "ender_chest", "flower_pot", "cauldron", "water_cauldron",
                  "lantern", "bell", "anvil", "chipped_anvil", "damaged_anvil", "grindstone", "lectern",
                  "brewing_stand", "enchanting_table", "end_rod", "lightning_rod", "chain", "ladder", "scaffolding",
                  "campfire", "composter", "hopper", "snow", "dirt_path", "farmland", "stonecutter", "cake",
                  "daylight_detector", "conduit", "glass_pane", "torch", "wall_torch", "turtle_egg",
                  "pointed_dripstone", "bamboo"} | _PASSABLE_EXACT

# «высокие» (1.5 блока) — не перепрыгнуть, на них не встать
_TALL_SUFFIX = ("_fence", "_fence_gate", "_wall")


def short(name: str) -> str:
    return name.split(":", 1)[1] if ":" in name else name


def passable(name: str, props: dict | None = None) -> bool:
    s = short(name)
    if s.endswith("_fence_gate"):
        return (props or {}).get("open") == "true"
    if s.endswith("_trapdoor"):
        # открытый люк у стены не мешает идти
        return (props or {}).get("open") == "true"
    if s in _PASSABLE_EXACT:
        return True
    return s.endswith(_PASSABLE_SUFFIX)


def tall(name: str) -> bool:
    s = short(name)
    return s.endswith(_TALL_SUFFIX) or s in ("iron_bars",) or s.endswith("_pane") or s == "glass_pane"


def full_cube(name: str) -> bool:
    s = short(name)
    if s in _PARTIAL_EXACT or s.endswith(_PARTIAL_SUFFIX):
        return False
    return True


def connectable(name: str) -> str | None:
    """Семейство для расчёта соединений: fence / pane / wall / None."""
    s = short(name)
    if s.endswith("_fence") and not s.endswith("_fence_gate"):
        return "fence"
    if s.endswith("_pane") or s in ("iron_bars", "glass_pane"):
        return "pane"
    if s.endswith("_wall") and not s.endswith("_wall_sign") and not s.endswith("_wall_banner") \
            and not s.endswith("_wall_torch") and not s.endswith("_wall_head"):
        return "wall"
    return None


# ---------- поворот по часовой (вид сверху: x — восток, z — юг) ----------

_DIR_CW = {"north": "east", "east": "south", "south": "west", "west": "north", "up": "up", "down": "down"}
_RAIL_CW = {
    "north_south": "east_west", "east_west": "north_south",
    "ascending_north": "ascending_east", "ascending_east": "ascending_south",
    "ascending_south": "ascending_west", "ascending_west": "ascending_north",
    "south_east": "south_west", "south_west": "north_west", "north_west": "north_east", "north_east": "south_east",
}


def rotate_props_cw(name: str, props: dict) -> dict:
    if not props:
        return props
    p = dict(props)
    if "facing" in p:
        p["facing"] = _DIR_CW.get(p["facing"], p["facing"])
    if "axis" in p:
        p["axis"] = {"x": "z", "z": "x"}.get(p["axis"], p["axis"])
    if "rotation" in p:
        p["rotation"] = str((int(p["rotation"]) + 4) % 16)
    if "shape" in p and short(name).endswith("rail"):
        p["shape"] = _RAIL_CW.get(p["shape"], p["shape"])
    sides = {k: p[k] for k in ("north", "east", "south", "west") if k in p}
    if sides:
        for k, v in sides.items():
            p[_DIR_CW[k]] = v
    return p


_WOODS = ("oak", "spruce", "birch", "dark_oak", "jungle", "acacia", "mangrove", "cherry")


def is_wood_family(s: str) -> bool:
    return any(s.startswith(w + "_") for w in _WOODS)


_NUM = re.compile(r"\d+")
