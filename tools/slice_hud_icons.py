#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Мелочь HUD из листа генератора картинок: ячейки 21–39 листа docs/ui-mocks/icons/regen/out/02.png
(таблица — 02_names_kitshud_1.txt) -> готовые текстуры с прежними именами и размерами. Значки НЕ рисуются кодом:
вырезка, чистка, масштаб (tools/icon_atlas_lib.py). Источники в полном размере — tools/icon_src/hud/NN_<имя>.png.
Ячейки 1–20 листа (киты) тут не трогаются.

  py -3 tools/slice_hud_icons.py

kind: white — белый силуэт, альфа = яркость; fill — цветной значок: альфа = залитая маска (дырки внутри — тёмные
элементы вроде линии пульса — остаются непрозрачными), цвет как на листе; outline — белый с чёрной обводкой 1 px.
"""
import os
import sys

import numpy as np
from PIL import Image
from scipy import ndimage as ndi

HERE = os.path.dirname(os.path.abspath(__file__))
BASE = os.path.dirname(HERE)
sys.path.insert(0, HERE)
import icon_atlas_lib as L  # noqa: E402
import slice_icon_grid as G  # noqa: E402

SHEET = os.path.join(BASE, "docs", "ui-mocks", "icons", "regen", "out", "02.png")
SRC = os.path.join(HERE, "icon_src", "hud")
RES = os.path.join(BASE, "pwp-game", "src", "main", "resources", "assets")
MED = os.path.join(RES, "pwp_medicine", "textures", "gui")
WAR = os.path.join(RES, "pwpwarfare", "textures", "gui")

# номер ячейки листа, имя, папка, размер, поле, вид
TABLE = [
    (21, "bleeding_icon", MED, 32, 1, "fill"),
    (22, "bleeding_target", MED, 32, 1, "white"),
    (23, "medkit_icon", MED, 32, 1, "white"),
    (24, "minimap_tickets", WAR, 32, 1, "white"),
    (25, "voice_icon", WAR, 16, 1, "white"),
    (26, "voice_icon_radio", WAR, 17, 1, "white"),
    (27, "voice_icon_star", WAR, 8, 0, "white"),
    (28, "heartbeat", WAR, 32, 0, "fill"),
    (29, "medic_plus", WAR, 16, 0, "fill"),
    (30, "capture_arrow", WAR, 36, 3, "outline"),
    (31, "squad_lock", WAR, 16, 0, "fill"),
    (32, "arrow_up", WAR, 16, 1, "white"),
    (33, "arrow_down", WAR, 16, 1, "white"),
    (34, "build_icon", WAR, 32, 0, "fill"),
    (35, "dig_icon", WAR, 32, 0, "fill"),
    (36, "mats_icon", WAR, 32, 1, "white"),
    (37, "shovel_icon", WAR, 32, 1, "white"),
    (38, "icon_confirm", WAR, 32, 1, "white"),
    (39, "icon_rotate", WAR, 32, 1, "white"),
]


def crop_src(rgb, box, kind, pad=0.04):
    x0, y0, x1, y1 = box
    side = int(round(max(x1 - x0, y1 - y0) * (1 + 2 * pad)))
    cx, cy = (x0 + x1) // 2, (y0 + y1) // 2
    sx0, sy0 = cx - side // 2, cy - side // 2
    out = np.zeros((side, side, 4), dtype=np.float32)
    ys, xs = max(sy0, y0 - 1), max(sx0, x0 - 1)
    ye, xe = min(sy0 + side, y1 + 1), min(sx0 + side, x1 + 1)
    tile = rgb[ys:ye, xs:xe]
    if kind == "fill":
        mask = ndi.binary_fill_holes(tile.max(axis=2) > 0.24)
        mask = ndi.binary_erosion(mask, iterations=1)
        a = mask.astype(np.float32)
        out[ys - sy0:ye - sy0, xs - sx0:xe - sx0, :3] = tile
        out[ys - sy0:ye - sy0, xs - sx0:xe - sx0, 3] = a
    else:
        lum = tile.max(axis=2)
        a = np.clip((lum - 0.09) / (0.91 - 0.09), 0, 1)
        out[ys - sy0:ye - sy0, xs - sx0:xe - sx0, :3] = 1.0
        out[ys - sy0:ye - sy0, xs - sx0:xe - sx0, 3] = a
    return out


def outline(px):
    """Чёрная обводка 1 px вокруг непрозрачного (белый значок с контуром, как у старого capture_arrow)."""
    a = px[..., 3] > 100
    ring = ndi.binary_dilation(a, iterations=1) & ~a
    out = px.copy()
    out[ring] = (0, 0, 0, 255)
    return out


def main():
    rgb = np.asarray(Image.open(SHEET).convert("RGB"), dtype=np.float32) / 255.0
    lum = rgb.max(axis=2) * 255
    boxes = []
    for r0, r1 in G.runs((lum > 60).any(1), 15):
        for c0, c1 in G.runs((lum[r0:r1] > 60).any(0), 15):
            boxes.append((c0, r0, c1, r1))
    if len(boxes) != 39:
        sys.exit(f"на листе 02 найдено {len(boxes)} значков, ждали 39")
    os.makedirs(SRC, exist_ok=True)
    for num, name, folder, size, margin, kind in TABLE:
        src = crop_src(rgb, boxes[num - 1], kind)
        Image.fromarray(np.round(src * 255).astype(np.uint8)).save(os.path.join(SRC, f"{num:02d}_{name}.png"))
        px = L.fit_to_size(src, size, size, margin)
        if kind == "white":
            px = L.white(px)
        if kind == "outline":
            px = outline(L.white(px))
        Image.fromarray(px).save(os.path.join(folder, name + ".png"))
        print(f"OK {name} {size}x{size}")


if __name__ == "__main__":
    main()
