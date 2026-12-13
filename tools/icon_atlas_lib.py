# -*- coding: utf-8 -*-
"""
Общее для сборки атласов значков из готовых картинок (docs/ui-mocks/icons/regen, ChatGPT-листы).
Значки НЕ рисуются кодом: источник — белый силуэт с альфой (tools/icon_src/<набор>/NN_<имя>.png),
здесь только вписывание в ячейку и качественное уменьшение. Нужен Pillow + numpy.

  load_src(path)                      -> float32 RGBA 0..1 (премультиплицированный не нужен)
  fit_to_cell(rgba, cell, margin)     -> uint8 RGBA cell x cell: силуэт вписан по рамке, центр по рамке,
                                         одинаковый отступ margin, не касается краёв ячейки
  fit_to_size(rgba, w, h, margin)     -> то же для прямоугольного файла (мелочь HUD)
"""
import numpy as np
from PIL import Image

# Подрезка порога альфы после уменьшения: слабый «хвост» (< LO) убираем, почти полное (> HI) делаем полным —
# край на 32 px не мылится, но остаётся сглаженным.
ALPHA_LO, ALPHA_HI = 0.10, 0.90


def load_src(path):
    return np.asarray(Image.open(path).convert("RGBA"), dtype=np.float32) / 255.0


def bbox(rgba, thr=0.05):
    ys, xs = np.where(rgba[..., 3] > thr)
    return xs.min(), ys.min(), xs.max() + 1, ys.max() + 1


def resize_premul(rgba, w, h):
    """Уменьшение Lanczos по премультиплицированным каналам (без тёмной каймы)."""
    a = rgba[..., 3:4]
    pm = np.concatenate([rgba[..., :3] * a, a], axis=2)
    chans = [
        np.asarray(Image.fromarray(pm[..., i], mode="F").resize((w, h), Image.LANCZOS), dtype=np.float32)
        for i in range(4)
    ]
    pm = np.stack(chans, axis=2)
    pm = np.clip(pm, 0, 1)
    a = pm[..., 3]
    rgb = np.where(a[..., None] > 1e-4, pm[..., :3] / np.maximum(a[..., None], 1e-4), 0)
    return np.concatenate([np.clip(rgb, 0, 1), a[..., None]], axis=2)


def trim_alpha(rgba):
    a = np.clip((rgba[..., 3] - ALPHA_LO) / (ALPHA_HI - ALPHA_LO), 0, 1)
    out = rgba.copy()
    out[..., 3] = a
    out[..., :3] = np.where(a[..., None] > 0, out[..., :3], 0)
    return out


def fit_to_size(rgba, w, h, margin=2):
    """Вписывает силуэт (по рамке альфы) в прямоугольник w x h с отступом margin, центрирует."""
    x0, y0, x1, y1 = bbox(rgba)
    crop = rgba[y0:y1, x0:x1]
    ch, cw = crop.shape[:2]
    k = min((w - 2 * margin) / cw, (h - 2 * margin) / ch)
    nw, nh = max(1, round(cw * k)), max(1, round(ch * k))
    small = trim_alpha(resize_premul(crop, nw, nh))
    out = np.zeros((h, w, 4), dtype=np.float32)
    ox, oy = (w - nw) // 2, (h - nh) // 2
    out[oy:oy + nh, ox:ox + nw] = small
    return np.round(out * 255).astype(np.uint8)


def fit_to_cell(rgba, cell=32, margin=2):
    return fit_to_size(rgba, cell, cell, margin)


def white(px):
    """Принудительно белый RGB (значки тонируются shader color): цвет держит только альфа."""
    px = px.copy()
    px[..., :3] = np.where(px[..., 3:4] > 0, 255, 0)
    return px
