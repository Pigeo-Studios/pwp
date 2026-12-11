#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Макеты значков ролей — лист вариантов на оценку (нужен Pillow). Живые ассеты не трогает.

  A — как сейчас (рамка группы + символ);
  B — без рамок, символ во всю ячейку (как в Squad), группа — цветом в коде, командир — звезда;
  C — рамки групп остаются, символы новые (звезда, автомат, пулемёт на сошках, РПГ, ПТРК, выстрел ВОГ).

  py -3 tools/kit_icon_variants.py [--out docs/ui-mocks/icons/kit_variants.png]
"""
import argparse
import math
import os

from PIL import Image, ImageDraw, ImageFont

import generate_kit_icons as G

K = G.K
rect, circle, ring, poly, union, minus = G.rect, G.circle, G.ring, G.poly, G.union, G.minus
line, ellipse, rot, rrect = G.line, G.ellipse, G.rot, G.rrect

GROUP = {
    "officer": "leader", "mechanic_officer": "leader", "pilot_officer": "leader",
    "rifleman": "infantry", "medic": "infantry", "lmg": "infantry", "assault": "infantry",
    "grenadier": "specialist", "marksman": "specialist", "sniper": "specialist", "hmg": "specialist",
    "lat": "specialist", "hat": "specialist", "sapper": "specialist", "scout": "specialist",
    "pilot": "crew", "mechanic": "crew", "drone_operator": "crew", "anti_air": "crew",
}
FRAME = {"leader": G.frame_leader, "infantry": G.frame_infantry, "specialist": G.frame_specialist,
         "crew": G.frame_crew}
NAMES = {
    "officer": "Офицер", "mechanic_officer": "Офицер-механик", "pilot_officer": "Пилот-офицер",
    "rifleman": "Стрелок", "medic": "Медик", "lmg": "Пулемётчик", "assault": "Штурмовик",
    "grenadier": "Гранатомётчик", "marksman": "Марксман", "sniper": "Снайпер", "hmg": "Тяжёлый пулемётчик",
    "lat": "Лёгкий ПТ", "hat": "Тяжёлый ПТ", "sapper": "Сапёр", "scout": "Разведчик",
    "pilot": "Пилот", "mechanic": "Механик-водитель", "drone_operator": "Оператор дронов", "anti_air": "ПВО",
}
# цвет группы в варианте B (в игре — константы темы): командир — жёлтый, пехота — белый, спец — голубой, экипаж — песочный
GROUP_COLOR = {"leader": (235, 203, 53), "infantry": (240, 240, 240), "specialist": (140, 200, 255),
               "crew": (222, 190, 140)}


def scale(shape, k, cx=8.0, cy=8.0, dx=0.0, dy=0.0):
    return lambda x, y: shape(cx + (x - dx - cx) / k, cy + (y - dy - cy) / k)


def star(cx, cy, R, r):
    pts = []
    for i in range(10):
        a = -math.pi / 2 + i * math.pi / 5
        rad = R if i % 2 == 0 else r
        pts.append((cx + rad * math.cos(a), cy + rad * math.sin(a)))
    return poly(*pts)


def old_glyph(name):
    return minus(G.KITS[name](), FRAME[GROUP[name]]())


# ---------------------------------------------------------------- новые символы (центр 8,8; размах ~3..13)

def rifle():
    g = union(rect(8.4, 7.3, 13.4, 8.1), rect(8.0, 7.0, 11.2, 8.7), rect(5.6, 6.8, 8.4, 9.0),
              poly((2.4, 7.2), (5.7, 6.9), (5.7, 9.0), (2.4, 10.2)),
              poly((7.0, 8.9), (8.4, 8.9), (9.2, 11.8), (7.8, 12.1)),
              poly((5.8, 8.9), (6.9, 8.9), (6.4, 10.8), (5.3, 10.8)),
              rect(12.5, 6.4, 13.1, 7.4))
    return rot(g, 8, 8, -28)


def machinegun():
    return union(rect(8.2, 6.6, 13.8, 7.6), rect(7.6, 6.2, 10.6, 8.2), rect(4.8, 5.9, 8.0, 8.6),
                 poly((2.0, 6.3), (4.9, 6.0), (4.9, 8.5), (2.0, 9.6)),
                 rect(5.6, 8.5, 8.6, 11.2),  # короб с лентой
                 poly((4.2, 8.5), (5.2, 8.5), (4.8, 10.2), (3.8, 10.2)),
                 line(11.6, 7.6, 10.4, 11.6, 1.0), line(11.6, 7.6, 13.0, 11.6, 1.0))


def rpg():
    g = union(rect(4.0, 7.3, 10.4, 8.7), poly((4.0, 7.3), (2.4, 6.4), (2.4, 9.6), (4.0, 8.7)),
              poly((10.3, 7.1), (11.6, 6.2), (13.8, 8.0), (11.6, 9.8), (10.3, 8.9)),
              rect(6.6, 8.7, 7.6, 10.8), rect(8.4, 6.3, 9.2, 7.4))
    return rot(g, 8, 8, -25)


def atgm():
    return union(rect(3.4, 6.6, 12.6, 9.2), rect(2.4, 5.8, 4.4, 10.0), rect(11.6, 5.8, 13.6, 10.0),
                 rect(6.4, 4.2, 9.2, 6.7), rect(7.0, 9.2, 8.1, 11.8), rect(5.6, 11.2, 9.6, 12.0))


def vog():
    body = union(rrect(6.0, 6.4, 10.0, 12.8, 0.7), ellipse(8, 6.5, 2.0, 3.0))
    return minus(body, rect(5.5, 9.8, 10.5, 10.5))


def new_glyph(name):
    if name == "officer":
        return star(8, 8.3, 5.2, 2.1)
    if name == "mechanic_officer":
        return G.wheel(8, 8, 4.6)
    if name == "pilot_officer":
        return G.rotor(8, 8.4, 5.0)
    if name == "rifleman":
        return rifle()
    if name == "lmg":
        return machinegun()
    if name == "lat":
        return rpg()
    if name == "hat":
        return atgm()
    if name == "grenadier":
        return vog()
    if name == "assault":
        return G.chevrons2(4.6, w=4.4, h=2.8, t=1.7, gap=3.2)
    return old_glyph(name)


def variant_a(name):
    return G.KITS[name]()


def variant_b(name):
    g = scale(new_glyph(name), 1.38)
    if GROUP[name] == "leader" and name != "officer":
        # командир экипажа: тот же символ, что у экипажа, + звезда в углу (вырез вокруг — чтобы не слиплась)
        g = union(minus(g, circle(12.6, 3.4, 3.6)), star(12.6, 3.4, 3.0, 1.25))
    return g


def variant_c(name):
    k = {"leader": 0.74, "infantry": 0.70, "specialist": 0.80, "crew": 0.86}[GROUP[name]]
    dy = -1.0 if GROUP[name] == "leader" else 0.0
    if name in ("medic", "assault", "marksman", "sniper", "hmg", "sapper", "scout", "drone_operator", "anti_air"):
        glyph = old_glyph(name)  # эти и так читаются — не трогаем
    elif name in ("mechanic_officer", "pilot_officer"):
        glyph = old_glyph(name)
    elif name in ("pilot", "mechanic"):
        glyph = old_glyph(name)
    else:
        glyph = scale(new_glyph(name), k, dy=dy)
    return union(FRAME[GROUP[name]](), glyph)


VARIANTS = [("A — сейчас", variant_a, False), ("B — без рамок, крупно", variant_b, True),
            ("C — рамки + новые символы", variant_c, False)]


def tile(shape, px, color):
    rows = K.rasterize(shape, 64, color)
    im = Image.new("RGBA", (64, 64))
    im.putdata([p for row in rows for p in row])
    return im.resize((px, px), Image.LANCZOS)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=os.path.join(G.BASE, "docs", "ui-mocks", "icons", "kit_variants.png"))
    a = ap.parse_args()
    font = ImageFont.truetype("arial.ttf", 15)
    head = ImageFont.truetype("arialbd.ttf", 17)
    names = list(NAMES)
    big, mid, small = 96, 48, 30  # крупно; сетка ролей (16 GUI-px x3); список отряда (10 GUI-px x3)
    col_w = big + mid + small + 44
    left, row_h, top = 190, big + 14, 46
    w, h = left + col_w * len(VARIANTS) + 10, top + row_h * len(names) + 10
    sheet = Image.new("RGB", (w, h), (24, 26, 30))
    d = ImageDraw.Draw(sheet)
    for vi, (title, _, _) in enumerate(VARIANTS):
        d.text((left + vi * col_w, 12), title, font=head, fill=(235, 203, 53))
    for ri, name in enumerate(names):
        y = top + ri * row_h
        d.text((10, y + big // 2 - 9), NAMES[name], font=font, fill=(220, 220, 220))
        for vi, (_, fn, tint) in enumerate(VARIANTS):
            color = GROUP_COLOR[GROUP[name]] if tint else (255, 255, 255)
            shape = fn(name)
            x = left + vi * col_w
            # ячейка сетки ролей: тёмная плитка, как в игре
            d.rectangle((x + big + 10, y + (big - mid) // 2 - 6, x + big + 10 + mid + 12, y + (big + mid) // 2 + 6),
                        fill=(46, 44, 40))
            for px, ox in ((big, 0), (mid, big + 16), (small, big + mid + 34)):
                im = tile(shape, px, color)
                sheet.paste(im, (x + ox, y + (big - px) // 2), im)
    os.makedirs(os.path.dirname(a.out), exist_ok=True)
    sheet.save(a.out)
    print("OK", os.path.relpath(a.out, G.BASE), sheet.size)


if __name__ == "__main__":
    main()
