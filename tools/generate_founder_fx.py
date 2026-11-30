"""Текстуры визуалов основателя («демон»): крылья, их свечение, нимб и печать под ногами.

Крылья — драконьи крылья мода Icarus (Cammie, модель cybercat5555; автор разрешил взять с изменениями),
перекрашенные под демона: кости — чёрно-багровые, перепонка — тёмно-кровавая, плюс свой слой свечения
(края перепонки и прожилки). Нимб и печать рисуются здесь с нуля.

Запуск:  py -3 tools/generate_founder_fx.py [--icarus <папка с red_dragon_wings.png и red_dragon_wings_2.png>]
Без --icarus перерисовываются только нимб и печать (крылья уже лежат в ассетах).
Нужен Pillow (py -3 -m pip install --user pillow).
"""

import argparse
import math
import random
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

OUT = Path(__file__).resolve().parent.parent / "pwp-core/src/main/resources/assets/pwp_cosmetics/textures/founder"


def lerp(a, b, t):
    t = max(0.0, min(1.0, t))
    return tuple(round(x + (y - x) * t) for x, y in zip(a, b))


# --- крылья ---------------------------------------------------------------------------------------


def wings(src: Path):
    bones = Image.open(src / "red_dragon_wings.png").convert("RGBA")
    skin = Image.open(src / "red_dragon_wings_2.png").convert("RGBA")
    w, h = bones.size
    out_bones = Image.new("RGBA", (w, h))
    out_skin = Image.new("RGBA", (w, h))
    glow = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    for x in range(w):
        for y in range(h):
            r, g, b, a = bones.getpixel((x, y))
            if a:
                # кости: красные 104..129 → почти чёрные с багровым отливом
                out_bones.putpixel((x, y), lerp((20, 7, 9), (64, 14, 17), (r - 100) / 30) + (a,))
                glow.putpixel((x, y), (34, 4, 2, 255))
            r, g, b, a = skin.getpixel((x, y))
            if not a:
                continue
            t = (r - 140) / 80
            out_skin.putpixel((x, y), lerp((40, 3, 7), (118, 12, 18), t) + (238,))
            # свечение: край перепонки (сосед прозрачный) — раскалённый, тёмные пятна узора — прожилки
            edge = any(
                not (0 <= x + dx < w and 0 <= y + dy < h) or skin.getpixel((x + dx, y + dy))[3] == 0
                for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))
            )
            if edge:
                c = (255, 74, 22)
            elif r < 175:
                c = (196, 28, 8)
            else:
                c = (52, 2, 0)
            glow.putpixel((x, y), c + (255,))
    OUT.mkdir(parents=True, exist_ok=True)
    out_bones.save(OUT / "demon_wings.png")
    out_skin.save(OUT / "demon_wings_2.png")
    glow.save(OUT / "demon_wings_glow.png")


# --- нимб и печать (аддитивные: чёрный фон ничего не добавляет) -----------------------------------


def glow_compose(lines: Image.Image, size: int, core, halo, blur: float) -> Image.Image:
    """Маска линий (L) → RGB: размытое красное свечение + горячая сердцевина; альфа = яркость."""
    lines = lines.resize((size, size), Image.LANCZOS)
    soft = lines.filter(ImageFilter.GaussianBlur(blur))
    wide = lines.filter(ImageFilter.GaussianBlur(blur * 2.6))
    out = Image.new("RGBA", (size, size))
    px = out.load()
    lp, sp, wp = lines.load(), soft.load(), wide.load()
    for x in range(size):
        for y in range(size):
            c = lp[x, y] / 255
            s = min(1.0, sp[x, y] / 255 * 1.8)
            v = min(1.0, wp[x, y] / 255 * 1.4)
            rgb = [0.0, 0.0, 0.0]
            for i in range(3):
                rgb[i] = halo[i] * (s * 0.75 + v * 0.45) + core[i] * c
            rgb = [min(255, round(q)) for q in rgb]
            px[x, y] = (*rgb, max(rgb))
    return out


def sigil(size=256, ss=4):
    n = size * ss
    c = n / 2
    img = Image.new("L", (n, n), 0)
    d = ImageDraw.Draw(img)

    def ring(r, wdt):
        rr = r * c
        d.ellipse((c - rr, c - rr, c + rr, c + rr), outline=255, width=max(1, round(wdt * c)))

    ring(0.95, 0.022)
    ring(0.80, 0.014)
    ring(0.58, 0.016)
    ring(0.20, 0.012)
    # перевёрнутая пентаграмма по внутреннему кругу
    pts = [
        (c + 0.58 * c * math.sin(math.pi + k * 2 * math.pi / 5), c - 0.58 * c * math.cos(math.pi + k * 2 * math.pi / 5))
        for k in range(5)
    ]
    for k in range(5):
        a, b = pts[k], pts[(k + 2) % 5]
        d.line((a, b), fill=255, width=round(0.014 * c))
    for p in pts:
        rr = 0.05 * c
        d.ellipse((p[0] - rr, p[1] - rr, p[0] + rr, p[1] + rr), outline=255, width=round(0.01 * c))
    # руны в поясе между кольцами: штрихи в своей ячейке, сид фиксирован — картинка повторяема
    rnd = random.Random(1337)
    count = 22
    for k in range(count):
        ang = k * 2 * math.pi / count
        mid = 0.875 * c
        cx, cy = c + mid * math.sin(ang), c - mid * math.cos(ang)
        cell = 0.045 * c
        # своя система координат ячейки: «вверх» — к центру
        ux, uy = math.sin(ang), -math.cos(ang)
        vx, vy = math.cos(ang), math.sin(ang)

        def pt(a, b):
            return (cx + vx * a * cell + ux * b * cell, cy + vy * a * cell + uy * b * cell)

        for _ in range(rnd.randint(2, 4)):
            a1, b1 = rnd.choice((-1, 0, 1)), rnd.choice((-1, 0, 1))
            a2, b2 = rnd.choice((-1, 0, 1)), rnd.choice((-1, 0, 1))
            if (a1, b1) != (a2, b2):
                d.line((pt(a1, b1), pt(a2, b2)), fill=255, width=round(0.008 * c))
    # засечки по внешнему кольцу
    for k in range(72):
        ang = k * 2 * math.pi / 72
        r1, r2 = (0.95 if k % 6 else 0.99), 0.92
        d.line(
            (
                (c + r1 * c * math.sin(ang), c - r1 * c * math.cos(ang)),
                (c + r2 * c * math.sin(ang), c - r2 * c * math.cos(ang)),
            ),
            fill=255,
            width=round(0.006 * c),
        )
    return glow_compose(img, size, core=(255, 170, 110), halo=(255, 24, 8), blur=size / 90)


def halo(size=128, ss=4):
    """Нимб демона: кольцо с шипами (длинные и короткие вперемешку), внутреннее тонкое кольцо."""
    n = size * ss
    c = n / 2
    img = Image.new("L", (n, n), 0)
    d = ImageDraw.Draw(img)
    rr = 0.52 * c
    d.ellipse((c - rr, c - rr, c + rr, c + rr), outline=255, width=round(0.07 * c))
    rr = 0.40 * c
    d.ellipse((c - rr, c - rr, c + rr, c + rr), outline=255, width=round(0.022 * c))
    spikes = 12
    for k in range(spikes):
        ang = k * 2 * math.pi / spikes
        length = 0.94 if k % 2 == 0 else 0.74
        base = 0.55
        half = 0.11 if k % 2 == 0 else 0.08
        tip = (c + length * c * math.sin(ang), c - length * c * math.cos(ang))
        l = (c + base * c * math.sin(ang - half), c - base * c * math.cos(ang - half))
        r = (c + base * c * math.sin(ang + half), c - base * c * math.cos(ang + half))
        d.polygon((l, tip, r), fill=255)
    return glow_compose(img, size, core=(255, 150, 90), halo=(255, 20, 6), blur=size / 40)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--icarus", type=Path, help="папка с исходными red_dragon_wings*.png")
    args = ap.parse_args()
    OUT.mkdir(parents=True, exist_ok=True)
    if args.icarus:
        wings(args.icarus)
    sigil().save(OUT / "demon_sigil.png")
    halo().save(OUT / "demon_halo.png")
    print("готово:", OUT)


if __name__ == "__main__":
    main()
