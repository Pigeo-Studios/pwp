#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Значки игровых режимов PWP: плашка на тёмном фоне (акцент, светлые точки). Рисунки — не код, а исходники
tools/icon_src/modes/NN_<режим>.png (вырезаны из листа ChatGPT скриптом slice_icon_groups.py, серый фон листа
прозрачный); здесь они только обрезаются по плашке и уменьшаются до 32 и 64 px.

Выход: pwp-core/src/main/resources/assets/pwp_core_client/textures/gui/modes/<режим>_32.png и <режим>_64.png
Имена режимов — id из com.pwp.api.match.GameModes (GameModes.icon); новый режим — исходник в icon_src/modes и
запуск скрипта (тест GameModesIconsTest проверяет, что у каждого режима реестра есть оба файла).

  aas       — стрелка над цепочкой точек (берут по очереди)
  raas      — кубик над цепочкой (порядок точек случайный)
  invasion  — щит против двух стрелок (оборона и штурм)
  skirmish  — скрещённые стрелки (любые точки в любом порядке)
  training  — мишень (стрельбище)
  micro     — флаг на холме («Плацдарм»)
  warmup    — секундомер («Разминка»)

Запуск: py -3 tools/generate_mode_icons.py
"""
import os
import sys

from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from icon_src_common import BASE, load, save_png, sources, trim  # noqa: E402

OUT = os.path.join(
    BASE, "pwp-core", "src", "main", "resources", "assets", "pwp_core_client", "textures", "gui", "modes"
)
SIZES = (32, 64)
MODES = ["aas", "raas", "invasion", "skirmish", "training", "micro", "warmup"]


def main():
    src = sources("modes")
    assert list(src) == MODES, "исходники режимов не совпали со списком"
    for mode in MODES:
        plate = trim(load(src[mode]))
        for size in SIZES:
            path = os.path.join(OUT, "%s_%d.png" % (mode, size))
            save_png(plate.resize((size, size), Image.LANCZOS), path)
            print("OK", os.path.relpath(path, BASE))


if __name__ == "__main__":
    main()
