#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Значки ступеней и крыло «Поддержки PWP» (docs/SUPPORT.md) — из картинок владельца (генерация ChatGPT) в стиль PWP.

Рисунки — не код: исходники tools/icon_src/support/badges_sheet.png (три значка в ряд на прозрачном) и wing.png
(правое крыло со спины, сустав слева). Здесь только перевод в наш стиль, как у рангов ролей:
- плоская палитра без фасок и градиентов: тёмная плашка (--bg2 сайта), золото — акцент PWPTheme.ACCENT #EBCB35,
  кайма младшей ступени — тусклое золото ACCENT_BORDER, контур почти чёрный;
- значки — квадрат 48x48 со сглаживанием (рисуются в строке ника, как ранги ролей);
- крыло — в родную пиксельную сетку (шаг WING_BLOCK пикселей исходника на клетку, голосование 3x3 по клетке),
  перья — оливковые сайта (--olive2/--olive/темнее), кромка — акцент; сустав (левый край) ставится на 0.3 высоты —
  WingMesh.HINGE: картинка добивается прозрачным сверху или снизу.

Лист клякс пейнтбола paint_splat.png (4 клетки 32x32: три кляксы и шарик) — не значок, а текстура эффекта: белая
(красится цветом игрока), по детерминированному зерну — капля с брызгами, светлее к середине, блик.

Выход: pwp-core/src/main/resources/assets/pwp_cosmetics/textures/support/badge_1..3.png, wings_3.png, paint_splat.png
Запуск: py -3 tools/generate_support_icons.py   (нужен Pillow; результат детерминирован)
"""
import colorsys
import math
import os
import random
from collections import Counter

from PIL import Image, ImageDraw, ImageFilter

BASE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(BASE, "tools", "icon_src", "support")
OUT = os.path.join(BASE, "pwp-core", "src", "main", "resources", "assets", "pwp_cosmetics", "textures", "support")

ACC = (0xEB, 0xCB, 0x35)  # PWPTheme.ACCENT / --acc
ACC_DIM = (0xB8, 0x9A, 0x26)  # ACCENT_DIM
ACC_BORDER = (0x8A, 0x76, 0x20)  # ACCENT_BORDER
PLATE = (0x16, 0x19, 0x14)  # --bg2
OUTLINE = (0x0A, 0x09, 0x08)
OLIVE_HI = (0x8A, 0x9A, 0x52)  # --olive2
OLIVE = (0x5F, 0x6B, 0x3A)  # --olive
OLIVE_LO = (0x45, 0x4E, 0x2A)

BADGE_SIZE = 48
WING_BLOCK = 20  # шаг сетки сгенерированного крыла: 62x30 клеток — чище всего (16 — шум, 26 — теряет перья)
HINGE = 0.3  # WingMesh.HINGE


def lum(c):
    return 0.299 * c[0] + 0.587 * c[1] + 0.114 * c[2]


def golden(c):
    h, s, v = colorsys.rgb_to_hsv(*(x / 255 for x in c))
    return 0.09 <= h <= 0.17 and s > 0.45 and v > 0.55


def badge_color(c):
    if golden(c):
        return ACC
    l = lum(c)
    if l < 22:
        return OUTLINE
    if l > 62:
        return ACC_BORDER  # светлая оливковая кайма младшей ступени
    return PLATE


def wing_color(c):
    l = lum(c)
    if l < 40:
        return OUTLINE
    if golden(c):
        return ACC if l > 150 else ACC_DIM
    if l > 100:
        return OLIVE_HI
    if l > 72:
        return OLIVE
    return OLIVE_LO


def opaque_bbox(im, thr):
    return im.split()[3].point(lambda v: 255 if v >= thr else 0).getbbox()


def badges():
    im = Image.open(os.path.join(SRC, "badges_sheet.png")).convert("RGBA")
    w, h = im.size
    px = im.load()
    cols = [any(px[x, y][3] > 40 for y in range(h)) for x in range(w)]
    spans, x = [], 0
    while x < w:
        if cols[x]:
            s = x
            while x < w and cols[x]:
                x += 1
            if x - s > 50:
                spans.append((s, x))
        x += 1
    if len(spans) != 3:
        raise SystemExit(f"на листе значков ожидалось 3 значка, найдено {len(spans)}")
    for i, (a, b) in enumerate(spans, 1):
        part = im.crop((a, 0, b, h))
        part = part.crop(opaque_bbox(part, 40))
        qp = part.load()
        for yy in range(part.height):
            for xx in range(part.width):
                r, g, bb, al = qp[xx, yy]
                qp[xx, yy] = (0, 0, 0, 0) if al < 40 else badge_color((r, g, bb)) + (255 if al > 200 else al,)
        side = max(part.size)
        sq = Image.new("RGBA", (side, side), (0, 0, 0, 0))
        sq.alpha_composite(part, ((side - part.width) // 2, (side - part.height) // 2))
        sq.resize((BADGE_SIZE, BADGE_SIZE), Image.LANCZOS).save(os.path.join(OUT, f"badge_{i}.png"), optimize=True)
        print(f"badge_{i}.png  {BADGE_SIZE}x{BADGE_SIZE}")


def wing():
    im = Image.open(os.path.join(SRC, "wing.png")).convert("RGBA")
    im = im.crop(opaque_bbox(im, 200))
    b = WING_BLOCK
    w, h = round(im.width / b), round(im.height / b)
    px = im.load()
    small = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    sp = small.load()
    for y in range(h):
        for x in range(w):
            votes = Counter()
            for dy in (0.3, 0.5, 0.7):
                for dx in (0.3, 0.5, 0.7):
                    c = px[min(im.width - 1, int((x + dx) * b)), min(im.height - 1, int((y + dy) * b))]
                    votes[None if c[3] < 200 else wing_color(c[:3])] += 1
            c = votes.most_common(1)[0][0]
            if c is not None:
                sp[x, y] = c + (255,)
    rows = [y for y in range(h) if sp[0, y][3] or sp[1, y][3]]
    hinge = sum(rows) / len(rows) if rows else HINGE * h
    if hinge > HINGE * h:  # сустав ниже нужного — прозрачное снизу
        shift, total = 0, max(h, round(hinge / HINGE))
    else:  # выше — прозрачное сверху
        shift = round((HINGE * h - hinge) / (1 - HINGE))
        total = h + shift
    out = Image.new("RGBA", (w, total), (0, 0, 0, 0))
    out.alpha_composite(small, (0, shift))
    out.save(os.path.join(OUT, "wings_3.png"), optimize=True)
    print(f"wings_3.png  {w}x{total} (крыло {w}x{h}, сустав — строка {hinge + shift:.0f})")


def splat_cell(seed, ss=8):
    """Клякса 32x32: суперсэмплинг ss, маска из кругов (тело + лучи + капли), тон — светлее к центру."""
    n = 32 * ss
    rnd = random.Random(seed)
    mask = Image.new("L", (n, n), 0)
    d = ImageDraw.Draw(mask)
    c = n / 2
    body = n * 0.26
    for _ in range(9):  # неровное тело
        a = rnd.uniform(0, math.tau)
        r = rnd.uniform(0, body * 0.35)
        rr = body * rnd.uniform(0.55, 0.85)
        x, y = c + math.cos(a) * r, c + math.sin(a) * r
        d.ellipse((x - rr, y - rr, x + rr, y + rr), fill=255)
    for _ in range(rnd.randint(6, 9)):  # лучи-потёки
        a = rnd.uniform(0, math.tau)
        length = body * rnd.uniform(1.15, 1.75)
        w = body * rnd.uniform(0.12, 0.22)
        for t in range(0, 11):
            k = t / 10
            rr = w * (1 - 0.55 * k)
            x, y = c + math.cos(a) * length * k, c + math.sin(a) * length * k
            d.ellipse((x - rr, y - rr, x + rr, y + rr), fill=255)
        rr = w * 0.75  # капля на конце
        x, y = c + math.cos(a) * length, c + math.sin(a) * length
        d.ellipse((x - rr, y - rr, x + rr, y + rr), fill=255)
    for _ in range(rnd.randint(5, 8)):  # отдельные брызги
        a = rnd.uniform(0, math.tau)
        r = body * rnd.uniform(1.5, 1.85)
        rr = body * rnd.uniform(0.06, 0.13)
        x, y = c + math.cos(a) * r, c + math.sin(a) * r
        d.ellipse((x - rr, y - rr, x + rr, y + rr), fill=255)
    return tone(mask, ss, highlight=(c - body * 0.3, c - body * 0.35, body * 0.22))


def ball_cell(ss=8):
    n = 32 * ss
    mask = Image.new("L", (n, n), 0)
    c, r = n / 2, n * 0.42
    ImageDraw.Draw(mask).ellipse((c - r, c - r, c + r, c + r), fill=255)
    return tone(mask, ss, highlight=(c - r * 0.35, c - r * 0.35, r * 0.3))


def tone(mask, ss, highlight):
    """Белая краска: к краю темнее (объём мокрой капли), блик; уменьшение до 32x32."""
    n = mask.width
    blur = mask.filter(ImageFilter.GaussianBlur(ss * 1.6))
    lum = blur.point(lambda v: int(196 + 59 * (v / 255)))
    hl = Image.new("L", (n, n), 0)
    hx, hy, hr = highlight
    ImageDraw.Draw(hl).ellipse((hx - hr, hy - hr, hx + hr, hy + hr), fill=255)
    hl = hl.filter(ImageFilter.GaussianBlur(ss * 1.2))
    out = Image.merge("RGBA", (lum, lum, lum, mask))
    white = Image.new("RGBA", (n, n), (255, 255, 255, 255))
    out = Image.composite(white, out, Image.eval(hl, lambda v: int(v * 0.6)).point(lambda v: v)).copy()
    out.putalpha(mask)
    return out.resize((32, 32), Image.LANCZOS)


def paint_splat():
    sheet = Image.new("RGBA", (128, 32), (0, 0, 0, 0))
    for i, seed in enumerate((11, 23, 37)):
        sheet.alpha_composite(splat_cell(seed), (i * 32, 0))
    sheet.alpha_composite(ball_cell(), (96, 0))
    sheet.save(os.path.join(OUT, "paint_splat.png"), optimize=True)
    print("paint_splat.png  128x32 (3 кляксы + шарик)")


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    badges()
    wing()
    paint_splat()
