#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Симуляция дальтонизма по снимкам галереи UI — проверка режима для дальтоников (docs/COLORBLIND.md).

Матрицы Machado, Oliveira, Fernandes (2009), полная тяжесть, в линейном sRGB — те же числа, что в
pwp-logic Cvd.java (тест палитры TeamPaletteTest). Нужны Pillow и numpy.

Снимки — UiGalleryShooter с перебором режимов цвета:
  -Dpwp.uitest=true -Dpwp.uitest.shoot=warfare.map,warfare.scoreboard,warfare.hud,core.color_vision
  -Dpwp.uitest.shoot.visions=normal,protanopia,deuteranopia,tritanopia,high_contrast
  -Dpwp.uitest.shoot.dir=colorblind -Dpwp.uitest.shoot.quit=true
→ screenshots/colorblind/<язык>/<режим>/<экран>_g<N>.png

Команды:
  py -3 tools/colorblind_sim.py pairs <screenshots/colorblind/ru_ru> <выход>
      для каждого экрана и каждого нарушения (протан/дейтан/тритан) — пара «до/после»: слева обычный режим глазами
      дальтоника, справа его режим глазами того же дальтоника; плюс лист high_contrast без симуляции.
  py -3 tools/colorblind_sim.py image <снимок.png> <protan|deutan|tritan> <выход.png>
      один снимок глазами дальтоника.
  py -3 tools/colorblind_sim.py crop <пара.png> x0,y0,x1,y1 <выход.png>
      вырезать участок (доля 0..1 от ширины/высоты половины пары) из обеих половин — крупно.
"""
import os
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFont

MATRICES = {
    "protan": np.array([[0.152286, 1.052583, -0.204868],
                        [0.114503, 0.786281, 0.099216],
                        [-0.003882, -0.048116, 1.051998]]),
    "deutan": np.array([[0.367322, 0.860646, -0.227968],
                        [0.280085, 0.672501, 0.047413],
                        [-0.011820, 0.042940, 0.968881]]),
    "tritan": np.array([[1.255528, -0.076749, -0.178779],
                        [-0.078411, 0.930809, 0.147602],
                        [0.004733, 0.691367, 0.303900]]),
}
# нарушение -> режим PWP, который для него сделан
MODE_FOR = {"protan": "protanopia", "deutan": "deuteranopia", "tritan": "tritanopia"}
TITLES = {"protan": "протанопия", "deutan": "дейтеранопия", "tritan": "тританопия"}


def _lin(a):
    return np.where(a <= 0.04045, a / 12.92, ((a + 0.055) / 1.055) ** 2.4)


def _unlin(a):
    a = np.clip(a, 0.0, 1.0)
    return np.where(a <= 0.0031308, 12.92 * a, 1.055 * a ** (1 / 2.4) - 0.055)


def simulate(img, kind):
    """PIL RGB(A) -> PIL RGB глазами нарушения kind."""
    rgb = np.asarray(img.convert("RGB"), dtype=np.float64) / 255.0
    lin = _lin(rgb)
    out = _unlin(lin @ MATRICES[kind].T)
    return Image.fromarray((out * 255.0 + 0.5).astype(np.uint8), "RGB")


def _font(size):
    for name in ("arial.ttf", "DejaVuSans.ttf", "segoeui.ttf"):
        try:
            return ImageFont.truetype(name, size)
        except OSError:
            continue
    return ImageFont.load_default()


def side_by_side(left, right, l_title, r_title, max_w=1600):
    """Две картинки рядом с подписями сверху; ширина всего листа не больше max_w."""
    w, h = left.size
    k = min(1.0, (max_w / 2 - 6) / w)
    lw, lh = int(w * k), int(h * k)
    left = left.resize((lw, lh), Image.LANCZOS)
    right = right.resize((lw, lh), Image.LANCZOS)
    bar = 34
    sheet = Image.new("RGB", (2 * lw + 12, lh + bar), (24, 24, 24))
    sheet.paste(left, (0, bar))
    sheet.paste(right, (lw + 12, bar))
    d = ImageDraw.Draw(sheet)
    f = _font(20)
    d.text((8, 6), l_title, fill=(235, 235, 235), font=f)
    d.text((lw + 20, 6), r_title, fill=(235, 235, 235), font=f)
    return sheet


def pairs(root, out):
    """root = screenshots/<dir>/<язык>: подпапки режимов normal/protanopia/... с одинаковыми именами файлов."""
    normal_dir = os.path.join(root, "normal")
    if not os.path.isdir(normal_dir):
        sys.exit(f"нет {normal_dir}: снимите галерею с -Dpwp.uitest.shoot.visions=normal,...")
    os.makedirs(out, exist_ok=True)
    n = 0
    for name in sorted(os.listdir(normal_dir)):
        if not name.endswith(".png"):
            continue
        before = Image.open(os.path.join(normal_dir, name))
        stem = name[:-4]
        for kind, mode in MODE_FOR.items():
            p = os.path.join(root, mode, name)
            if not os.path.isfile(p):
                continue
            after = Image.open(p)
            sheet = side_by_side(
                simulate(before, kind), simulate(after, kind),
                f"ДО: обычные цвета глазами ({TITLES[kind]})",
                f"ПОСЛЕ: режим «{mode}» глазами ({TITLES[kind]})")
            sheet.save(os.path.join(out, f"{stem}__{kind}.png"))
            n += 1
        hc = os.path.join(root, "high_contrast", name)
        if os.path.isfile(hc):
            sheet = side_by_side(before.convert("RGB"), Image.open(hc).convert("RGB"),
                                 "ДО: обычные цвета", "ПОСЛЕ: высокий контраст")
            sheet.save(os.path.join(out, f"{stem}__high_contrast.png"))
            n += 1
    print(f"OK: {n} пар «до/после» -> {out}")


def crop(src, box, dst):
    """Вырезать участок (доли половины пары) из обеих половин пары и сложить рядом крупно."""
    img = Image.open(src).convert("RGB")
    bar = 34
    half = (img.width - 12) // 2
    x0, y0, x1, y1 = (float(v) for v in box.split(","))
    h = img.height - bar
    parts = []
    for ox in (0, half + 12):
        parts.append(img.crop((ox + int(x0 * half), bar + int(y0 * h), ox + int(x1 * half), bar + int(y1 * h))))
    w, hh = parts[0].size
    k = max(1, min(4, 760 // max(1, w)))
    parts = [p.resize((w * k, hh * k), Image.NEAREST) for p in parts]
    sheet = Image.new("RGB", (2 * w * k + 12, hh * k + bar), (24, 24, 24))
    sheet.paste(parts[0], (0, bar))
    sheet.paste(parts[1], (w * k + 12, bar))
    title = Image.open(src).convert("RGB").crop((0, 0, img.width, bar)).resize((2 * w * k + 12, bar))
    sheet.paste(title, (0, 0))
    sheet.save(dst)
    print(f"OK: {dst}")


def main(argv):
    if len(argv) < 2:
        sys.exit(__doc__)
    cmd = argv[1]
    if cmd == "pairs" and len(argv) == 4:
        pairs(argv[2], argv[3])
    elif cmd == "image" and len(argv) == 5:
        if argv[3] not in MATRICES:
            sys.exit("нарушение: protan | deutan | tritan")
        simulate(Image.open(argv[2]), argv[3]).save(argv[4])
        print(f"OK: {argv[4]}")
    elif cmd == "crop" and len(argv) == 5:
        crop(argv[2], argv[3], argv[4])
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main(sys.argv)
