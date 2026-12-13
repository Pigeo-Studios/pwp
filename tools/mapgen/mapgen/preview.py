"""Картинки для проверки глазами: срезы этажей домов и вид карты сверху."""

from __future__ import annotations

import numpy as np
from PIL import Image, ImageDraw

# цвет блока по ключевым словам имени (первое совпадение)
_COLORS = [
    ("trapdoor", (150, 110, 70)), ("door", (60, 200, 80)), ("ladder", (250, 220, 40)), ("stairs", (240, 140, 40)), ("pane", (90, 170, 255)),
    ("glass", (90, 170, 255)), ("water", (40, 90, 220)), ("bed", (220, 60, 60)), ("carpet", (200, 120, 160)),
    ("lantern", (255, 255, 120)), ("fence", (150, 100, 60)), ("doomsday", (230, 90, 230)), ("leaves", (60, 140, 50)),
    ("log", (110, 80, 50)), ("planks", (190, 150, 100)), ("slab", (170, 170, 170)), ("trapdoor", (150, 110, 70)),
    ("barrel", (140, 100, 60)), ("chest", (160, 110, 50)), ("bookshelf", (120, 80, 40)), ("grass_block", (90, 160, 60)),
    ("dirt", (130, 95, 60)), ("terracotta", (200, 180, 160)), ("calcite", (235, 235, 230)), ("brick", (170, 70, 60)),
    ("diorite", (220, 220, 220)), ("concrete", (130, 130, 135)), ("stone", (120, 120, 120)), ("cobble", (110, 110, 110)),
]


def block_color(name: str):
    for k, c in _COLORS:
        if k in name:
            return c
    return (90, 90, 90)


def struct_slices(s, path: str, cell: int = 10, reach=None, ylo=None):
    """Срезы на уровне ног каждого этажа (+ подвал и чердак): что стоит на высоте ног."""
    pal = s.pal
    levels = sorted({r.floor_y + 1 for r in s.meta.rooms} | {1})
    H, D, W = s.a.shape
    pad = 6
    img = Image.new("RGB", (len(levels) * (W * cell + pad) + pad, D * cell + pad * 2 + 14), (25, 25, 30))
    dr = ImageDraw.Draw(img)
    cache = {}
    for li, y in enumerate(levels):
        ox = pad + li * (W * cell + pad)
        dr.text((ox, 2), f"y={y}", fill=(255, 255, 255))
        for z in range(D):
            for x in range(W):
                i = s.get(x, y, z)
                below = s.get(x, y - 1, z)
                if i > 0:
                    nm = cache.setdefault(i, pal.states[i])
                    col = block_color(nm)
                elif below > 0:
                    col = tuple(int(v * 0.45) for v in block_color(cache.setdefault(below, pal.states[below])))
                else:
                    col = (25, 25, 30)
                x0, y0 = ox + x * cell, 14 + pad + z * cell
                dr.rectangle([x0, y0, x0 + cell - 1, y0 + cell - 1], fill=col)
                if reach is not None and i in (0,) and below > 0:
                    if (x, y - s.ylo, z) not in reach:
                        dr.line([x0, y0, x0 + cell - 1, y0 + cell - 1], fill=(255, 0, 0))
    img.save(path)


def top_view(top_ids: np.ndarray, pal, path: str, scale: int = 1, height=None):
    """Карта сверху по массиву id верхних блоков (Z, X); тень по высоте."""
    uniq = np.unique(top_ids)
    lut = np.zeros((int(uniq.max()) + 1, 3), dtype=np.uint8)
    for u in uniq:
        lut[u] = block_color(pal.states[int(u)])
    rgb = lut[top_ids].astype(np.float32)
    if height is not None:
        h = height.astype(np.float32)
        gx = np.zeros_like(h)
        gx[:, 1:] = h[:, 1:] - h[:, :-1]
        gz = np.zeros_like(h)
        gz[1:, :] = h[1:, :] - h[:-1, :]
        shade = np.clip(1.0 + (gx + gz) * 0.08, 0.6, 1.4)
        rgb *= shade[:, :, None]
    img = Image.fromarray(np.clip(rgb, 0, 255).astype(np.uint8))
    if scale != 1:
        img = img.resize((img.width * scale, img.height * scale), Image.NEAREST)
    img.save(path)
