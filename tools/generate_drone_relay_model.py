#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Генератор 3D-модели ретранслятора связи дронов (PWP, мод uncomplicated-fpv, сущность drone_relay).

Модель — мачта связи у ФОБа (~5,5 блока до верхушки штыря):
- тренога из трёх ног и опорная плита, нижняя секция мачты 2x2 px;
- верхняя телескопическая секция (кость mast_upper): выключенный ретранслятор опускает её в нижнюю (анимация off);
  на ней — направленная антенна «волновой канал» (yagi: штанга и 6 элементов), две секторные панели в стороны,
  штырь с катушкой и красный маяк (lamp_top, мигает, светится — glowmask);
- три растяжки до колышков (кость guys; на каркас стройки не идут — слишком широкий след);
- у основания — защищённый ящик с аппаратурой (зелёный/красный индикатор — lamp_on/lamp_off) и батарея,
  кабель к мачте.

Пишет (всё — генерация, руками не править):
- pwp-fpv/.../geo/drone_relay.geo.json            — геометрия GeckoLib (Bedrock 1.12, развёртка по граням);
- pwp-fpv/.../textures/entity/drone_relay.png      — текстура 64x64 (участки материалов, без внешних картинок);
- pwp-fpv/.../textures/entity/drone_relay_glowmask.png — светящиеся индикаторы (AutoGlowingGeoLayer);
- pwp-fpv/.../animations/drone_relay.animation.json — on (маяк мигает) / off (мачта опускается);
- pwp-fpv/.../textures/item/drone_relay.png + models/item/drone_relay.json — значок предмета (вид сбоку по модели).

Каркас стройки PWP (зелёная/красная голограмма) строит tools/generate_reb_blueprint.py из этого geo.json.

Запуск: py -3 tools/generate_drone_relay_model.py   (нужен Pillow)
"""
import json
import math
import os
import random

from PIL import Image, ImageDraw

BASE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(BASE, "pwp-fpv", "src", "main", "resources", "assets", "uncomplicatedfpv")
GEO = os.path.join(ASSETS, "geo", "drone_relay.geo.json")
TEX = os.path.join(ASSETS, "textures", "entity", "drone_relay.png")
GLOW = os.path.join(ASSETS, "textures", "entity", "drone_relay_glowmask.png")
ANIM = os.path.join(ASSETS, "animations", "drone_relay.animation.json")
ITEM_TEX = os.path.join(ASSETS, "textures", "item", "drone_relay.png")
ITEM_MODEL = os.path.join(ASSETS, "models", "item", "drone_relay.json")

TEX_SIZE = 64
SW = 16  # сторона участка материала

# участки материалов в текстуре: (u, v) левого верхнего угла
MAT = {
    "olive": (0, 0),  # мачта, ноги
    "case": (16, 0),  # ящик аппаратуры
    "black": (32, 0),  # резина, штырь, катушка
    "alu": (48, 0),  # штанга и элементы «волнового канала»
    "radome": (0, 16),  # секторные панели
    "led_green": (16, 16),
    "led_red": (32, 16),
    "panel": (48, 16),  # лицевая панель ящика
    "cable": (0, 32),  # растяжки, кабель
    "battery": (16, 32),
    "steel": (32, 32),  # плита, колышки, хомуты
}

# Высота мачты: верх верхней секции; антенна сигнала в моде — relay_antenna_height (4,5 блока = 72 px)
MAST_LOWER_TOP = 40.0
MAST_UPPER = (38.0, 70.0)
MAST_DROP = 26.0  # насколько опускается верхняя секция в выключенном состоянии


def faces_uv(size, mat):
    """Развёртка по граням: каждая грань — кусок участка материала размером с грань (не больше участка)."""
    u, v = MAT[mat]
    sx, sy, sz = size

    def face(w, h):
        w = max(1.0, min(SW, round(w, 2)))
        h = max(1.0, min(SW, round(h, 2)))
        return {"uv": [u, v], "uv_size": [w, h]}

    return {
        "north": face(sx, sy),
        "south": face(sx, sy),
        "east": face(sz, sy),
        "west": face(sz, sy),
        "up": face(sx, sz),
        "down": face(sx, sz),
    }


def cube(origin, size, mat, pivot=None, rotation=None):
    c = {"origin": [round(x, 4) for x in origin], "size": [round(x, 4) for x in size], "uv": faces_uv(size, mat)}
    if rotation:
        c["pivot"] = [round(x, 4) for x in pivot]
        c["rotation"] = [round(x, 4) for x in rotation]
    return c


def centered(cx, y0, cz, sx, sy, sz, mat):
    return cube([cx - sx / 2, y0, cz - sz / 2], [sx, sy, sz], mat)


def bone(name, pivot, cubes=None, parent=None, rotation=None):
    b = {"name": name, "pivot": [round(x, 4) for x in pivot]}
    if parent:
        b["parent"] = parent
    if rotation:
        b["rotation"] = rotation
    if cubes:
        b["cubes"] = cubes
    return b


def leaning_leg(radius, top_height, thickness, mat):
    """Нога/растяжка от земли на расстоянии radius (по +z) к оси мачты на высоте top_height."""
    length = math.hypot(radius, top_height)
    lean = math.degrees(math.atan2(radius, top_height))
    # Bedrock: rx > 0 у куба на +z наклоняет верх к центру (GeckoLib зеркалит углы в Java)
    return cube(
        [-thickness / 2, 0.0, radius - thickness / 2],
        [thickness, length, thickness],
        mat,
        pivot=[0.0, 0.0, radius],
        rotation=[lean, 0.0, 0.0],
    )


def build_bones():
    bones = [bone("relay", [0, 0, 0])]

    # опорная плита и тренога
    bones.append(bone("base", [0, 0, 0], parent="relay", cubes=[centered(0, 0, 0, 6, 1, 6, "steel")]))
    for i, ang in enumerate((60, 180, 300)):
        bones.append(bone(f"leg{i}", [0, 0, 0], parent="relay", rotation=[0, ang, 0],
                          cubes=[leaning_leg(10.0, 14.5, 1.0, "olive"),
                                 centered(0, 0, 10.0, 2.0, 0.6, 2.0, "black")]))

    # нижняя секция мачты и хомуты
    bones.append(bone("mast_lower", [0, 0, 0], parent="relay", cubes=[
        centered(0, 1, 0, 2.0, MAST_LOWER_TOP - 1, 2.0, "olive"),
        centered(0, 14, 0, 2.8, 1.2, 2.8, "steel"),
        centered(0, MAST_LOWER_TOP - 1.5, 0, 2.8, 1.5, 2.8, "steel"),
    ]))

    # растяжки: от хомута на 36 px к колышкам на радиусе 26
    for i, ang in enumerate((0, 120, 240)):
        bones.append(bone(f"guy{i}", [0, 0, 0], parent="guys", rotation=[0, ang, 0],
                          cubes=[leaning_leg(26.0, 36.0, 0.3, "cable"),
                                 centered(0, 0, 26.0, 1.0, 1.5, 1.0, "steel")]))
    bones.insert(len(bones) - 3, bone("guys", [0, 0, 0], parent="relay"))

    # верхняя телескопическая секция со всем, что на ней
    lo, hi = MAST_UPPER
    bones.append(bone("mast_upper", [0, lo, 0], parent="relay", cubes=[
        centered(0, lo, 0, 1.4, hi - lo, 1.4, "olive"),
        centered(0, hi, 0, 2.2, 1.0, 2.2, "steel"),  # оголовок
    ]))
    # штырь с катушкой и маяк
    bones.append(bone("omni", [0, hi, 0], parent="mast_upper", cubes=[
        centered(0, hi + 1, 0, 1.2, 2.5, 1.2, "black"),
        centered(0, hi + 3.5, 0, 0.5, 14.0, 0.5, "black"),
    ]))
    bones.append(bone("lamp_top", [0, hi + 18.0, 0], parent="omni", cubes=[
        centered(0, hi + 17.5, 0, 1.2, 1.2, 1.2, "led_red"),
    ]))
    # «волновой канал»: штанга вдоль z на хомуте, рефлектор сзади длиннее, директоры короче
    yagi_y = hi - 6.0
    yagi = [
        centered(0, yagi_y - 1.0, 0, 2.0, 2.0, 2.0, "steel"),  # хомут
        cube([-0.4, yagi_y - 0.4, -13.0], [0.8, 0.8, 18.0], "alu"),  # штанга (вперёд — к -z)
    ]
    for k, (z, length) in enumerate(((4.0, 11.0), (1.0, 9.5), (-2.5, 8.6), (-6.0, 7.8), (-9.5, 7.0), (-12.5, 6.2))):
        yagi.append(cube([-length / 2, yagi_y - 0.25, z - 0.25], [length, 0.5, 0.5], "alu"))
    bones.append(bone("yagi", [0, yagi_y, 0], parent="mast_upper", cubes=yagi))
    # секторные панели на кронштейнах в стороны (+x и -x)
    panel_y = lo + 12.0
    panels = []
    for side in (-1, 1):
        x_br = 0.7 if side > 0 else -2.2
        panels.append(cube([x_br, panel_y + 4.0, -0.5], [1.5, 1.0, 1.0], "steel"))
        x_p = 2.2 if side > 0 else -3.4
        panels.append(cube([x_p, panel_y, -1.6], [1.2, 9.0, 3.2], "radome"))
    bones.append(bone("panels", [0, panel_y, 0], parent="mast_upper", cubes=panels))

    # ящик аппаратуры и батарея у основания, кабель к мачте
    case = [
        cube([4.0, 0.0, -4.0], [9.0, 6.5, 7.0], "case"),
        cube([4.6, 6.5, -1.5], [7.8, 0.6, 2.0], "black"),  # ручка
        cube([3.6, 1.5, -3.0], [0.4, 3.5, 5.0], "panel"),  # лицевая панель к мачте
        cube([4.0, 3.0, -4.6], [1.6, 1.6, 0.6], "steel"),  # разъём
    ]
    bones.append(bone("case", [8, 0, 0], parent="relay", cubes=case))
    bones.append(bone("lamp_on", [3.4, 4.0, -1.5], parent="case", cubes=[
        cube([3.2, 3.6, -2.2], [0.5, 0.8, 0.8], "led_green")]))
    bones.append(bone("lamp_off", [3.4, 4.0, 1.5], parent="case", cubes=[
        cube([3.2, 3.6, 0.8], [0.5, 0.8, 0.8], "led_red")]))
    bones.append(bone("battery", [8, 0, 6], parent="relay", cubes=[
        cube([5.0, 0.0, 3.5], [6.0, 4.5, 4.5], "battery"),
        cube([6.0, 4.5, 4.5], [1.0, 0.5, 1.0], "steel"),
        cube([9.0, 4.5, 4.5], [1.0, 0.5, 1.0], "steel"),
    ]))
    bones.append(bone("cable", [2, 0, 0], parent="relay", cubes=[
        cube([1.0, 0.0, -0.3], [3.0, 0.6, 0.6], "cable"),
        cube([0.7, 0.0, -0.3], [0.6, 6.0, 0.6], "cable"),
    ]))
    return bones


def write_geo(bones):
    geo = {
        "format_version": "1.12.0",
        "minecraft:geometry": [{
            "description": {
                "identifier": "geometry.drone_relay",
                "texture_width": TEX_SIZE,
                "texture_height": TEX_SIZE,
                "visible_bounds_width": 5,
                "visible_bounds_height": 7,
                "visible_bounds_offset": [0, 3, 0],
            },
            "bones": bones,
        }],
    }
    with open(GEO, "w", encoding="utf-8", newline="\n") as f:
        json.dump(geo, f, ensure_ascii=False, indent="\t")


# ---------- текстура ----------

def shade(rgb, k):
    return tuple(max(0, min(255, int(c * k))) for c in rgb)


def fill_swatch(img, mat, base, noise=0.06, seed=0, streaks=False, edge=0.0):
    rnd = random.Random(seed)
    u0, v0 = MAT[mat]
    px = img.load()
    for y in range(SW):
        col_k = 1.0 + (rnd.uniform(-noise, noise) if streaks else 0.0)
        for x in range(SW):
            k = 1.0 + rnd.uniform(-noise, noise)
            if streaks:
                k = (k + col_k) / 2.0
            if edge and (x in (0, SW - 1) or y in (0, SW - 1)):
                k *= 1.0 - edge
            px[u0 + x, v0 + y] = shade(base, k) + (255,)


def make_texture():
    img = Image.new("RGBA", (TEX_SIZE, TEX_SIZE), (0, 0, 0, 0))
    fill_swatch(img, "olive", (92, 98, 62), 0.07, 1, streaks=True)
    fill_swatch(img, "case", (78, 84, 54), 0.05, 2, edge=0.25)
    px = img.load()
    u, v = MAT["case"]
    for x, y in ((2, 2), (13, 2), (2, 13), (13, 13)):  # заклёпки
        px[u + x, v + y] = (140, 140, 120, 255)
    for x in range(3, 13):  # шов крышки
        px[u + x, v + 5] = shade((78, 84, 54), 0.7) + (255,)
    fill_swatch(img, "black", (34, 34, 36), 0.08, 3)
    fill_swatch(img, "alu", (168, 172, 176), 0.05, 4, streaks=True)
    fill_swatch(img, "radome", (214, 214, 206), 0.03, 5, edge=0.12)
    fill_swatch(img, "led_green", (70, 255, 90), 0.0, 6)
    fill_swatch(img, "led_red", (255, 40, 30), 0.0, 7)
    fill_swatch(img, "panel", (44, 48, 40), 0.05, 8, edge=0.2)
    u, v = MAT["panel"]
    for x in range(2, 14, 3):  # гнёзда разъёмов
        for y in (3, 4):
            px[u + x, v + y] = (18, 18, 18, 255)
    for x in range(2, 14):  # полоска шильдика
        px[u + x, v + 9] = (190, 182, 120, 255)
    fill_swatch(img, "cable", (52, 52, 52), 0.05, 9)
    fill_swatch(img, "battery", (120, 112, 76), 0.05, 10, edge=0.2)
    u, v = MAT["battery"]
    for x in range(SW):  # жёлто-чёрная полоса
        for y in range(6, 9):
            px[u + x, v + y] = (220, 190, 40, 255) if (x + y) % 4 < 2 else (30, 30, 30, 255)
    fill_swatch(img, "steel", (88, 90, 94), 0.07, 11, edge=0.15)
    img.save(TEX)

    glow = Image.new("RGBA", (TEX_SIZE, TEX_SIZE), (0, 0, 0, 0))
    for mat in ("led_green", "led_red"):
        u, v = MAT[mat]
        glow.paste(img.crop((u, v, u + SW, v + SW)), (u, v))
    glow.save(GLOW)
    return img


# ---------- анимации ----------

def write_animation():
    anim = {
        "format_version": "1.8.0",
        "animations": {
            # включён: мачта поднята, маяк вспыхивает раз в 2 с, зелёный индикатор
            "on": {
                "loop": True,
                "animation_length": 2.0,
                "bones": {
                    "lamp_top": {"scale": {
                        "0.0": [1.4, 1.4, 1.4], "0.15": [1.4, 1.4, 1.4], "0.2": [0.6, 0.6, 0.6],
                        "2.0": [0.6, 0.6, 0.6]}},
                    "lamp_on": {"scale": [1, 1, 1]},
                    "lamp_off": {"scale": [0, 0, 0]},
                },
            },
            # выключен: верхняя секция уходит в нижнюю, маяк гаснет, красный индикатор
            "off": {
                "loop": "hold_on_last_frame",
                "animation_length": 1.5,
                "bones": {
                    "mast_upper": {"position": {"0.0": [0, 0, 0], "1.5": [0, -MAST_DROP, 0]}},
                    "lamp_top": {"scale": {"0.0": [1, 1, 1], "0.1": [0, 0, 0]}},
                    "lamp_on": {"scale": [0, 0, 0]},
                    "lamp_off": {"scale": [1, 1, 1]},
                },
            },
        },
    }
    with open(ANIM, "w", encoding="utf-8", newline="\n") as f:
        json.dump(anim, f, ensure_ascii=False, indent="\t")


# ---------- значок предмета: вид сбоку по геометрии ----------

def rot_java(v, deg):
    x, y, z = v
    rx, ry, rz = (math.radians(a) for a in deg)
    y, z = y * math.cos(rx) - z * math.sin(rx), y * math.sin(rx) + z * math.cos(rx)
    x, z = x * math.cos(ry) + z * math.sin(ry), -x * math.sin(ry) + z * math.cos(ry)
    x, y = x * math.cos(rz) - y * math.sin(rz), x * math.sin(rz) + y * math.cos(rz)
    return x, y, z


def world_cubes(bones):
    """Кубы в мировых координатах (Java-оси, как рисует GeckoLib): поворот куба, затем поворот кости по Y."""
    out = []
    for b in bones:
        bone_rot = b.get("rotation", [0, 0, 0])
        for c in b.get("cubes", []):
            o, s = c["origin"], c["size"]
            ox = -(o[0] + s[0])
            rot = c.get("rotation", [0, 0, 0])
            piv = c.get("pivot", [0, 0, 0])
            pv = [-piv[0], piv[1], piv[2]]
            jr = [-rot[0], -rot[1], rot[2]]
            pts = []
            for cx in (0, 1):
                for cy in (0, 1):
                    for cz in (0, 1):
                        p = [ox + s[0] * cx, o[1] + s[1] * cy, o[2] + s[2] * cz]
                        r = rot_java([p[i] - pv[i] for i in range(3)], jr)
                        p = [pv[i] + r[i] for i in range(3)]
                        p = rot_java(p, [0, -bone_rot[1], 0])
                        pts.append(p)
            mat = next(m for m, (u, v) in MAT.items() if (u, v) == tuple(c["uv"]["north"]["uv"]))
            out.append((pts, mat))
    return out


def hull(points):
    pts = sorted(set(points))
    if len(pts) <= 2:
        return pts

    def cross(o, a, b):
        return (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0])

    lower, upper = [], []
    for p in pts:
        while len(lower) >= 2 and cross(lower[-2], lower[-1], p) <= 0:
            lower.pop()
        lower.append(p)
    for p in reversed(pts):
        while len(upper) >= 2 and cross(upper[-2], upper[-1], p) <= 0:
            upper.pop()
        upper.append(p)
    return lower[:-1] + upper[:-1]


def make_item_icon(bones, tex):
    cubes = [c for c in world_cubes(bones) if c[1] != "cable"]
    # вид три четверти: поворот на 35° вокруг Y, проекция на (x, y)
    proj = []
    for pts, mat in cubes:
        p2 = [rot_java(p, [0, 35, 0]) for p in pts]
        depth = sum(p[2] for p in p2) / len(p2)
        proj.append(([(p[0], p[1]) for p in p2], depth, mat))
    xs = [x for pts, _, _ in proj for x, _ in pts]
    ys = [y for pts, _, _ in proj for _, y in pts]
    big = 64
    scale = (big - 4) / max(max(xs) - min(xs), max(ys) - min(ys))
    x0 = (min(xs) + max(xs)) / 2
    img = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)
    for pts, _, mat in sorted(proj, key=lambda t: -t[1]):
        u, v = MAT[mat]
        color = tex.getpixel((u + 4, v + 4))
        poly = [(big / 2 + (x - x0) * scale, big - 2 - (y - min(ys)) * scale) for x, y in pts]
        h = hull(poly)
        if len(h) >= 3:
            draw.polygon(h, fill=color)
        # тонкие детали — хотя бы линия
        ys_sorted = sorted(poly, key=lambda p: p[1])
        draw.line([ys_sorted[0], ys_sorted[-1]], fill=color, width=2)
    small = img.resize((16, 16), Image.LANCZOS)
    px = small.load()
    for y in range(16):
        for x in range(16):
            r, g, b, a = px[x, y]
            px[x, y] = (r, g, b, 255) if a >= 70 else (0, 0, 0, 0)
    # тёмная обводка по силуэту, как у ванильных предметов
    out = small.copy()
    po = out.load()
    for y in range(16):
        for x in range(16):
            if px[x, y][3]:
                continue
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, ny = x + dx, y + dy
                if 0 <= nx < 16 and 0 <= ny < 16 and px[nx, ny][3]:
                    po[x, y] = (24, 26, 20, 255)
                    break
    out.save(ITEM_TEX)
    with open(ITEM_MODEL, "w", encoding="utf-8", newline="\n") as f:
        json.dump({"parent": "minecraft:item/generated",
                   "textures": {"layer0": "uncomplicatedfpv:item/drone_relay"}}, f, indent=2)


def main():
    bones = build_bones()
    write_geo(bones)
    tex = make_texture()
    write_animation()
    make_item_icon(bones, tex)
    n = sum(len(b.get("cubes", [])) for b in bones)
    print(f"drone_relay: {len(bones)} костей, {n} кубов -> {os.path.relpath(GEO, BASE)}")


if __name__ == "__main__":
    main()
