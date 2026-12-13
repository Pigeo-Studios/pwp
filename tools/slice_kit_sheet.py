#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Нарезка листа ролей китов от генератора картинок (белое на чёрном) в источники tools/icon_src/kits/<роль>.png.

Источник — 256x256 «L»-картинка: 255 — символ, 0 — пусто (по яркости, без цвета: красное тоже светлое). Символ
вписан по центру с полем --pad и без искажения пропорций. tools/generate_kit_icons.py берёт такие файлы вместо
нарисованных кодом фигур и уменьшает до 64 px с суперсэмплингом. Найденные значки — по пятнам
(slice_icon_sheet.find_icons на инвертированном листе), порядок: ряд за рядом, слева направо.

  py -3 tools/slice_kit_sheet.py <лист.png> --pick officer=0,mechanic_officer=1,... [--index idx.png]
"""
import argparse
import importlib.util
import os
import sys

from PIL import Image, ImageOps

HERE = os.path.dirname(os.path.abspath(__file__))
OUT_DIR = os.path.join(HERE, "icon_src", "kits")
SIZE = 256


def _load_slicer():
    spec = importlib.util.spec_from_file_location("pwp_slice_sheet", os.path.join(HERE, "slice_icon_sheet.py"))
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def main():
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    ap = argparse.ArgumentParser()
    ap.add_argument("sheet")
    ap.add_argument("--pick", help="имя=номер через запятую (номера — из --index)")
    ap.add_argument("--index", help="картинка листа с рамками и номерами найденных значков")
    ap.add_argument("--gap", type=int, default=14)
    ap.add_argument("--pad", type=float, default=0.05, help="поле вокруг символа, доли стороны")
    ap.add_argument("--out", default=OUT_DIR)
    a = ap.parse_args()

    sl = _load_slicer()
    sheet = Image.open(a.sheet).convert("RGB")
    inv = ImageOps.invert(sheet)          # find_icons ищет тёмное на белом
    boxes = sl.find_icons(inv, a.gap)
    print(f"найдено значков: {len(boxes)}")
    if a.index:
        sl.index_preview(inv, boxes, a.index)
    gray = sheet.convert("L")
    os.makedirs(a.out, exist_ok=True)
    for item in (a.pick or "").split(","):
        if not item.strip():
            continue
        name, num = item.split("=")
        n = int(num)
        if not 0 <= n < len(boxes):
            sys.exit(f"{name}: нет значка с номером {n}")
        x0, y0, x1, y1 = boxes[n]
        x0, y0, x1, y1 = max(0, x0 - 2), max(0, y0 - 2), min(sheet.width, x1 + 2), min(sheet.height, y1 + 2)
        crop = gray.crop((x0, y0, x1, y1))
        # соседние значки в рамку не попадают (зазоры листа > 2 px), серые плитки фона срезаем порогом
        crop = crop.point(lambda v: 0 if v < 70 else (255 if v > 150 else int((v - 70) * 255 / 80)))
        w, h = crop.size
        k = SIZE * (1 - 2 * a.pad) / max(w, h)
        crop = crop.resize((max(1, round(w * k)), max(1, round(h * k))), Image.LANCZOS)
        out = Image.new("L", (SIZE, SIZE), 0)
        out.paste(crop, ((SIZE - crop.width) // 2, (SIZE - crop.height) // 2))
        out.save(os.path.join(a.out, name + ".png"))
        print("OK", name)


if __name__ == "__main__":
    main()
