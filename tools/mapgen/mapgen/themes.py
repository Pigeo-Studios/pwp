"""Темы карт: из чего строить, что сажать, какой рельеф.

Тема — словарь. Генератор не знает про «деревню» или «пустыню»: он берёт отсюда материалы стен и
крыш, набор типов домов с весами, деревья, покрытие дорог и параметры рельефа. Новая тема — новый
словарь здесь (и при надобности новый тип дома в houses.py).
"""

from __future__ import annotations

# ---------- восточноевропейское село ----------
VILLAGE_EE = {
    "id": "village_ee",
    "biome": "plains",
    "surface": "grass_block",
    "subsurface": "dirt",
    "rock": "stone",
    "beach": "gravel",
    "riverbed": ["gravel", "sand", "clay", "dirt"],
    "walls": [
        # wall — стена, trim — углы/наличники/фронтон, plinth — цоколь, log — сруб (бревно вдоль стены)
        ({"wall": "calcite", "trim": "spruce_planks", "plinth": "cobblestone", "name": "белёная"}, 3),
        ({"wall": "white_terracotta", "trim": "dark_oak_planks", "plinth": "stone_bricks", "name": "штукатурка"}, 2),
        ({"wall": "light_blue_terracotta", "trim": "calcite", "plinth": "stone_bricks", "name": "голубая"}, 2),
        ({"wall": "yellow_terracotta", "trim": "white_terracotta", "plinth": "cobblestone", "name": "жёлтая"}, 1),
        ({"wall": "bricks", "trim": "bricks", "plinth": "stone_bricks", "name": "кирпич"}, 3),
        ({"wall": "polished_diorite", "trim": "bricks", "plinth": "stone_bricks", "name": "силикатный"}, 1),
        ({"wall": "spruce_planks", "trim": "spruce_log", "plinth": "cobblestone", "name": "дощатая"}, 2),
        ({"wall": "stripped_spruce_log", "trim": "spruce_log", "plinth": "cobblestone", "log": True,
          "name": "сруб"}, 2),
        ({"wall": "green_terracotta", "trim": "birch_planks", "plinth": "cobblestone", "name": "зелёная"}, 1),
    ],
    "roofs": [
        ({"stairs": "deepslate_tile_stairs", "block": "deepslate_tiles", "slab": "deepslate_tile_slab"}, 2),
        ({"stairs": "brick_stairs", "block": "bricks", "slab": "brick_slab"}, 2),
        ({"stairs": "waxed_weathered_cut_copper_stairs", "block": "waxed_weathered_cut_copper",
          "slab": "waxed_weathered_cut_copper_slab"}, 2),
        ({"stairs": "dark_oak_stairs", "block": "dark_oak_planks", "slab": "dark_oak_slab"}, 2),
        ({"stairs": "polished_andesite_stairs", "block": "polished_andesite", "slab": "polished_andesite_slab"}, 3),
        ({"stairs": "red_nether_brick_stairs", "block": "red_nether_bricks", "slab": "red_nether_brick_slab"}, 1),
        ({"stairs": "spruce_stairs", "block": "spruce_planks", "slab": "spruce_slab"}, 1),
    ],
    "floors": ["oak_planks", "spruce_planks", "birch_planks", "dark_oak_planks", "spruce_planks"],
    "woods": ["oak", "spruce", "birch", "dark_oak", "spruce"],
    "fences": [("spruce_fence", 3), ("oak_fence", 2), ("birch_fence", 1), ("dark_oak_fence", 2),
               ("cobblestone_wall", 1), ("mossy_cobblestone_wall", 1), ("stone_brick_wall", 1)],
    "stove": "white_terracotta",
    "houses": [("hata", 4), ("dom", 5), ("kirpich2", 2), ("dacha", 1)],
    "trees": [("oak", 4), ("birch", 3), ("apple", 3), ("poplar", 2), ("willow", 0)],
    "forest_trees": [("oak", 3), ("birch", 3), ("spruce", 2)],
    "bushes": ["oak_leaves", "birch_leaves", "azalea_leaves", "spruce_leaves"],
    "flowers": ["poppy", "dandelion", "oxeye_daisy", "cornflower", "azure_bluet", "allium", "lilac", "rose_bush",
                "peony"],
    "crops": ["wheat[age=7]", "potatoes[age=7]", "carrots[age=7]", "beetroots[age=3]"],
    "road": {"main": ["gray_concrete", "gray_concrete", "light_gray_concrete_powder"], "edge": "gravel",
             "secondary": ["gravel", "andesite", "gravel", "coarse_dirt"], "dirt": ["dirt_path", "coarse_dirt"]},
    "terrain": {"base": 67, "amp": 10.0, "scale": 240.0, "detail": 2.0, "hills": 9.0, "water": 62},
}

# ---------- райцентр (тот же край, плотная застройка) ----------
TOWN_EE = dict(VILLAGE_EE)
TOWN_EE.update({
    "id": "town_ee",
    "houses": [("dom", 4), ("kirpich2", 4), ("hata", 2)],
    "terrain": {"base": 66, "amp": 4.0, "scale": 320.0, "detail": 1.0, "water": 62},
})

# ---------- заготовки следующих тем (материалы; типы домов дописываются по мере карт) ----------
DESERT = {
    "id": "desert",
    "biome": "desert",
    "surface": "sand",
    "subsurface": "sandstone",
    "rock": "sandstone",
    "beach": "sand",
    "riverbed": ["sand", "gravel"],
    "walls": [({"wall": "mud_bricks", "trim": "packed_mud", "plinth": "packed_mud", "name": "саман"}, 3),
              ({"wall": "smooth_sandstone", "trim": "cut_sandstone", "plinth": "sandstone", "name": "песчаник"}, 2),
              ({"wall": "terracotta", "trim": "packed_mud", "plinth": "packed_mud", "name": "глина"}, 2)],
    "roofs": [({"stairs": "mud_brick_stairs", "block": "packed_mud", "slab": "mud_brick_slab", "flat": True}, 1)],
    "floors": ["packed_mud", "smooth_sandstone", "terracotta"],
    "woods": ["acacia", "jungle", "oak"],
    "fences": [("mud_brick_wall", 3), ("sandstone_wall", 1)],
    "stove": "packed_mud",
    "houses": [("dom", 1)],
    "trees": [("acacia", 2), ("palm", 3)],
    "forest_trees": [("acacia", 1)],
    "bushes": ["jungle_leaves", "acacia_leaves"],
    "flowers": ["dead_bush"],
    "crops": ["wheat[age=7]"],
    "road": {"main": ["packed_mud"], "edge": "sand", "secondary": ["coarse_dirt"], "dirt": ["coarse_dirt"]},
    "terrain": {"base": 66, "amp": 6.0, "scale": 300.0, "detail": 1.0, "water": 61},
}

TAIGA_WINTER = dict(VILLAGE_EE)
TAIGA_WINTER.update({
    "id": "taiga_winter",
    "biome": "snowy_taiga",
    "surface": "snow_block",
    "walls": [({"wall": "stripped_spruce_log", "trim": "spruce_log", "plinth": "cobblestone", "log": True,
                "name": "сруб"}, 5),
              ({"wall": "spruce_planks", "trim": "dark_oak_log", "plinth": "cobblestone", "name": "доски"}, 2)],
    "trees": [("spruce", 6), ("birch", 1)],
    "forest_trees": [("spruce", 1)],
    "terrain": {"base": 68, "amp": 12.0, "scale": 260.0, "detail": 2.0, "water": 62},
})

# ---------- степь с ярами (лесостепь на мелу): белёные мазанки с синей отделкой, кирпич, шифер ----------
STEPPE_YAR = dict(VILLAGE_EE)
STEPPE_YAR.update({
    "id": "steppe_yar",
    "biome": "savanna",  # выгоревшая трава конца лета
    "rock": "calcite",
    # пласты под почвой (y -> блок): мел с кремнёвыми и глинистыми прослойками, ниже — камень
    "strata": {"below": ("stone", 44), "base": "calcite",
               "bands": [(3, "white_terracotta"), (7, "tuff"), (11, "white_terracotta"), (13, "diorite"),
                         (17, "light_gray_terracotta"), (20, "white_terracotta"), (23, "tuff"), (27, "diorite"),
                         (31, "white_terracotta"), (35, "light_gray_terracotta"), (38, "tuff")],
               "period": 41},
    "cliff": ["calcite", "calcite", "calcite", "diorite", "white_terracotta", "coarse_dirt"],
    "walls": [
        ({"wall": "calcite", "trim": "light_blue_terracotta", "plinth": "cobblestone", "name": "мазанка синяя"}, 4),
        ({"wall": "white_terracotta", "trim": "blue_terracotta", "plinth": "stone_bricks", "name": "мазанка"}, 3),
        ({"wall": "calcite", "trim": "spruce_planks", "plinth": "cobblestone", "name": "белёная"}, 2),
        ({"wall": "packed_mud", "trim": "spruce_log", "plinth": "cobblestone", "name": "саман"}, 1),
        ({"wall": "bricks", "trim": "white_terracotta", "plinth": "stone_bricks", "name": "кирпич"}, 3),
        ({"wall": "polished_diorite", "trim": "bricks", "plinth": "stone_bricks", "name": "силикатный"}, 1),
        ({"wall": "yellow_terracotta", "trim": "calcite", "plinth": "cobblestone", "name": "жёлтая"}, 1),
        ({"wall": "light_blue_terracotta", "trim": "calcite", "plinth": "stone_bricks", "name": "голубая"}, 1),
    ],
    "roofs": [
        # шифер — серый, его больше всего
        ({"stairs": "polished_andesite_stairs", "block": "polished_andesite", "slab": "polished_andesite_slab"}, 4),
        ({"stairs": "stone_stairs", "block": "stone", "slab": "stone_slab"}, 2),
        ({"stairs": "waxed_weathered_cut_copper_stairs", "block": "waxed_weathered_cut_copper",
          "slab": "waxed_weathered_cut_copper_slab"}, 2),
        ({"stairs": "brick_stairs", "block": "bricks", "slab": "brick_slab"}, 1),
        ({"stairs": "dark_oak_stairs", "block": "dark_oak_planks", "slab": "dark_oak_slab"}, 1),
        ({"stairs": "deepslate_tile_stairs", "block": "deepslate_tiles", "slab": "deepslate_tile_slab"}, 1),
    ],
    "fences": [("spruce_fence", 2), ("oak_fence", 2), ("acacia_fence", 2), ("dark_oak_fence", 1),
               ("cobblestone_wall", 1), ("stone_brick_wall", 1)],
    "woods": ["oak", "spruce", "acacia", "dark_oak", "birch"],
    "houses": [("hata", 6), ("dom", 4), ("kirpich2", 1), ("dacha", 1)],
    "trees": [("oak", 3), ("apple", 3), ("acacia", 3), ("poplar", 2), ("birch", 1)],
    "forest_trees": [("oak", 4), ("birch", 1), ("acacia", 1)],
    "flowers": ["poppy", "dandelion", "oxeye_daisy", "cornflower", "azure_bluet", "allium", "lilac", "peony"],
    "terrain": {"base": 92, "amp": 7.0, "scale": 300.0, "detail": 1.5, "hills": 10.0, "water": 50},
})

THEMES = {t["id"]: t for t in (VILLAGE_EE, TOWN_EE, DESERT, TAIGA_WINTER, STEPPE_YAR)}


def wpick(rng, items):
    """Случайный выбор из [(значение, вес)]."""
    total = sum(w for _, w in items)
    r = rng.random() * total
    for v, w in items:
        r -= w
        if r <= 0:
            return v
    return items[-1][0]
