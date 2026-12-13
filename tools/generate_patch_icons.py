#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Значки нашивок PWP — PNG 16x16 (они же аватарки в чате через шрифт avatar.json).

Нашивка — плашка со срезанными углами: тёмный контур, кайма (бронза — первая ступень, серебро — вторая, золото —
особые), фон и символ. Медицинский знак — белый крест на ЗЕЛЁНОМ (красный крест на белом — охраняемая эмблема).

Рисунки — не код, а исходники tools/icon_src/patches/NN_<id>.png (вырезаны из листов ChatGPT скриптом
slice_icon_groups.py, серый фон листа прозрачный). Здесь они обрезаются по плашке и уменьшаются до 16x16:
Lanczos, мягкая резкость по цвету, альфа по порогу 50 % (чёткий силуэт, как у пиксельных значков).
Старые 16x16 лежат в tools/icon_src/patches_legacy/<id>.png и берутся как есть, если нового значка нет на листах
(transport_2) или новый на 16 px читается хуже старого (defend_1..3: стена превращается в серый шум).

Список значков ДОЛЖЕН совпадать с CosmeticRules.PATCH_ICONS (тест CosmeticRulesTest.assetsAndLangExist).
Результат детерминирован — повторный запуск даёт те же байты.

Выход: pwp-core/src/main/resources/assets/pwp_cosmetics/textures/patch/<id>.png
Запуск: py -3 tools/generate_patch_icons.py
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from icon_src_common import BASE, downscale_pixel, load, save_png, sources  # noqa: E402

OUT = os.path.join(BASE, "pwp-core", "src", "main", "resources", "assets", "pwp_cosmetics", "textures", "patch")
LEGACY = os.path.join(BASE, "tools", "icon_src", "patches_legacy")
SIZE = 16
COUNT = 49


def main():
    src = sources("patches")
    legacy = {f[:-4]: os.path.join(LEGACY, f) for f in sorted(os.listdir(LEGACY)) if f.endswith(".png")}
    icons = sorted(set(src) | set(legacy))
    assert len(icons) == COUNT, "нашивок %d, ожидалось %d" % (len(icons), COUNT)
    for icon in icons:
        if icon in legacy:
            img = load(legacy[icon])
            assert img.size == (SIZE, SIZE), icon
        else:
            img = downscale_pixel(load(src[icon]), SIZE)
        save_png(img, os.path.join(OUT, icon + ".png"))
        print("patch/" + icon + ".png")


if __name__ == "__main__":
    main()
