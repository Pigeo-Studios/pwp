#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Общие функции генераторов значков, которые собирают файлы игры из исходников tools/icon_src/<группа>/NN_<имя>.png
(вырезаны из листов ChatGPT скриптом slice_icon_groups.py; рисовать значки кодом нельзя). Нужны Pillow и numpy.
"""
import glob
import os

import numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
BASE = os.path.dirname(HERE)
SRC = os.path.join(HERE, "icon_src")


def sources(group):
    """{имя: путь} исходников группы; имя — часть после «NN_» без расширения."""
    out = {}
    for p in sorted(glob.glob(os.path.join(SRC, group, "*.png"))):
        stem = os.path.splitext(os.path.basename(p))[0]
        out[stem.split("_", 1)[1]] = p
    return out


def load(path):
    return Image.open(path).convert("RGBA")


def trim(img, thr=8):
    """Обрезка по рамке непрозрачных пикселей (альфа > thr)."""
    a = np.array(img)[:, :, 3]
    ys, xs = np.where(a > thr)
    return img.crop((xs.min(), ys.min(), xs.max() + 1, ys.max() + 1))


def fit(img, box_w, box_h, canvas_w, canvas_h, resample=Image.LANCZOS):
    """Вписать img в box_w x box_h с сохранением пропорций и положить по центру холста canvas_w x canvas_h."""
    w, h = img.size
    k = min(box_w / w, box_h / h)
    nw, nh = max(1, round(w * k)), max(1, round(h * k))
    small = img.resize((nw, nh), resample)
    out = Image.new("RGBA", (canvas_w, canvas_h), (0, 0, 0, 0))
    out.paste(small, ((canvas_w - nw) // 2, (canvas_h - nh) // 2))
    return out


def save_png(img, path):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path, optimize=True)


def downscale_pixel(img, size, sharpen=True):
    """Уменьшение до size x size (16): Lanczos, лёгкая резкость по RGB, альфа по порогу 50 % (чёткий силуэт)."""
    from PIL import ImageFilter
    t = trim(img).resize((size, size), Image.LANCZOS)
    a = t.getchannel("A")
    rgb = t.convert("RGB")
    if sharpen:
        rgb = rgb.filter(ImageFilter.UnsharpMask(radius=0.7, percent=45, threshold=0))
    out = rgb.convert("RGBA")
    out.putalpha(a.point(lambda v: 255 if v >= 128 else 0))
    return out
