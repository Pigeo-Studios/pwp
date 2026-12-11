#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Генератор моделей спавн-бункера ФОБа (HAB, блок pwpwarfare:hab) и его blockstate.

Бункер — одна клетка-ядро (столкновение — только оно, опора 10x29x10, см. HabBlock), а модель рисует низкий бункер из
мешков на 3x3 блока (Java-блокмодель допускает координаты -16..32):
  - по краю 3x3 — стена из мешков по грудь (22 px) с проходом посередине каждой стороны
    (4 выхода, как «нужны >= 3 выхода» у HAB в Squad);
  - по углам — стойки до крыши, между стеной и крышей — щель-амбразура;
  - крыша-плита на все 3x3 (29..32 px, девять плиток 16x16), в центре — опора из мешков до крыши (ядро).

Варианты (как у станции техники и стен — BuildStages):
  hab_ghost    — чертёж до первого удара лопатой (вся форма, wall_ghost, полупрозрачно);
  hab_invalid  — макет на занятом месте (wall_invalid);
  hab_stage1   — первая стадия: стена вполовину и нижняя половина опоры;
  hab_stage2   — вторая стадия: стена, стойки и опора целиком, без крыши;
  hab_solid    — готовый бункер (мешки wall_solid, крыша wall_slab_solid).
Текстуры — существующие текстуры стен PWP, новых картинок генератор не рисует.

blockstates/hab.json — те же 48 вариантов, что у станции техники (facing x build_stage x constructed x valid).

Запуск: py -3 tools/generate_hab_blueprint.py
"""
import json
import os

BASE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(BASE, "pwp-game", "src", "main", "resources", "assets", "pwpwarfare")
MODELS = os.path.join(ASSETS, "models", "block")
STATES = os.path.join(ASSETS, "blockstates")

# Геометрия в пикселях модели (клетка ядра — 0..16, вокруг — по блоку в каждую сторону)
CORE = ((3, 0, 3), (13, 29, 13))
ROOF_Y = (29, 32)
RING_H = 22
GAP = (1, 15)  # проход посередине стороны (почти блок)
LO, HI, T = -16, 32, 5  # край 3x3 и толщина стены
POST = 4  # угловая стойка от стены до крыши


def roof():
    """Крыша на все 3x3 — девять плиток по клетке, чтобы текстура не растягивалась."""
    cells = (-16, 0, 16)
    return [((x, ROOF_Y[0], z), (x + 16, ROOF_Y[1], z + 16)) for x in cells for z in cells]


def posts():
    out = []
    for x in (LO, HI - POST):
        for z in (LO, HI - POST):
            out.append(((x, RING_H, z), (x + POST, ROOF_Y[0], z + POST)))
    return out


def ring(height):
    """Вал по краю 3x3 с проходами посередине сторон: список (from, to)."""
    out = []
    for z0, z1 in ((LO, LO + T), (HI - T, HI)):  # север и юг — во всю длину без углов-дыр
        out.append(((LO, 0, z0), (GAP[0], height, z1)))
        out.append(((GAP[1], 0, z0), (HI, height, z1)))
    for x0, x1 in ((LO, LO + T), (HI - T, HI)):  # запад и восток — между северным и южным валом
        out.append(((x0, 0, LO + T), (x1, height, GAP[0])))
        out.append(((x0, 0, GAP[1]), (x1, height, HI - T)))
    return out


def uv_span(a, b):
    """Отрезок UV под сторону длиной |b-a| px: 4 px текстуры (64x64) = 1 UV, не больше одной плитки 0..4."""
    return min(4.0, abs(b - a) / 4.0)


def faces(frm, to, kind):
    (x0, y0, z0), (x1, y1, z1) = frm, to
    w, h, d = x1 - x0, y1 - y0, z1 - z0
    if kind == "roof":
        # плита крыши — как wall_slab_solid: верх — плитка 0..4, бока — полоса 7.5..11.5
        side = lambda length: [7.5, 0, 7.5 + min(4.0, length / 5.5), 1.75 * min(1.0, h / 7.0)]
        return {
            "north": {"uv": side(w), "texture": "#roof"},
            "south": {"uv": side(w), "texture": "#roof"},
            "east": {"uv": side(d), "texture": "#roof"},
            "west": {"uv": side(d), "texture": "#roof"},
            "up": {"uv": [uv_span(0, w), uv_span(0, d), 0, 0], "texture": "#roof"},
            "down": {"uv": [uv_span(0, w), uv_span(0, d), 0, 0], "texture": "#roof"},
        }
    f = {}
    for name, a, b in (("north", w, h), ("south", w, h), ("east", d, h), ("west", d, h), ("up", w, d), ("down", w, d)):
        f[name] = {"uv": [0, 0, uv_span(0, a), uv_span(0, b)], "texture": "#0"}
    return f


def element(frm, to, kind="bags"):
    return {"from": list(frm), "to": list(to), "faces": faces(frm, to, kind)}


def model(elements, textures, translucent=False):
    m = {"credit": "tools/generate_hab_blueprint.py", "parent": "block/block"}
    if translucent:
        m["render_type"] = "minecraft:translucent"
    m["textures"] = textures
    m["elements"] = elements
    return m


def walls():
    return [element(*CORE)] + [element(*r) for r in ring(RING_H)] + [element(*p) for p in posts()]


def full_shape(roof_kind):
    return walls() + [element(*r, kind=roof_kind) for r in roof()]


def build():
    bags = {"0": "pwpwarfare:block/wall_solid", "roof": "pwpwarfare:block/wall_slab_solid",
            "particle": "pwpwarfare:block/wall_solid"}
    ghost = {"0": "pwpwarfare:block/wall_ghost", "roof": "pwpwarfare:block/wall_ghost",
             "particle": "pwpwarfare:block/wall_ghost"}
    invalid = {"0": "pwpwarfare:block/wall_invalid", "roof": "pwpwarfare:block/wall_invalid",
               "particle": "pwpwarfare:block/wall_invalid"}
    (cx0, cy0, cz0), (cx1, cy1, cz1) = CORE
    half_core = ((cx0, cy0, cz0), (cx1, cy1 // 2, cz1))
    return {
        # у чертежа и красного макета крыша — той же текстурой (однотонной), не своей UV-полосой
        "hab_ghost": model(full_shape("bags"), ghost, True),
        "hab_invalid": model(full_shape("bags"), invalid, True),
        "hab_stage1": model([element(*half_core)] + [element(*r) for r in ring(RING_H // 2)], bags),
        "hab_stage2": model(walls(), bags),
        "hab_solid": model(full_shape("roof"), bags),
    }


def blockstate():
    # как у станции техники: стадия 0 — чертёж/красный макет; построенная — стадия по разбору
    pick = {
        (0, False, True): "hab_ghost", (0, True, True): "hab_stage1",
        (0, False, False): "hab_invalid", (0, True, False): "hab_stage1",
        (1, False, True): "hab_stage1", (1, True, True): "hab_stage2",
        (1, False, False): "hab_stage1", (1, True, False): "hab_stage2",
        (2, False, True): "hab_stage2", (2, True, True): "hab_solid",
        (2, False, False): "hab_stage2", (2, True, False): "hab_solid",
    }
    variants = {}
    for stage in range(3):
        for facing, rot in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
            for constructed in (False, True):
                for valid in (True, False):
                    key = "facing=%s,build_stage=%d,constructed=%s,valid=%s" % (
                        facing, stage, str(constructed).lower(), str(valid).lower())
                    v = {"model": "pwpwarfare:block/" + pick[(stage, constructed, valid)]}
                    if rot:
                        v["y"] = rot
                    variants[key] = v
    return {"variants": variants}


def check(models):
    for name, m in models.items():
        for e in m["elements"]:
            for a, b in zip(e["from"], e["to"]):
                assert -16 <= a < b <= 32, (name, e["from"], e["to"])
        assert m["elements"], name


def main():
    models = build()
    check(models)
    os.makedirs(MODELS, exist_ok=True)
    for name, m in models.items():
        with open(os.path.join(MODELS, name + ".json"), "w", encoding="utf-8", newline="\n") as f:
            json.dump(m, f, ensure_ascii=False, indent=2)
            f.write("\n")
        print("OK", name, len(m["elements"]), "кубов")
    bs = blockstate()
    assert len(bs["variants"]) == 48
    with open(os.path.join(STATES, "hab.json"), "w", encoding="utf-8", newline="\n") as f:
        json.dump(bs, f, ensure_ascii=False, indent=2)
        f.write("\n")
    print("OK blockstates/hab.json", len(bs["variants"]), "вариантов")


if __name__ == "__main__":
    main()
