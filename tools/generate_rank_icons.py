#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Значки рангов ролей PWP (фича 9 AAS). Ранг 1–20 (RoleRank) — знак у ника в Tab и списке отряда, прогресс — в «Арсенале».

  1–4    — 1–4 лычки, бронза
  5–7    — 1–3 лычки и планка, серебро
  8–10   — 1–3 лычки и две планки, серебро
  11–12  — 1–2 звезды, серебро
  13–14  — 1–2 звезды, золото
  15–16  — 1–2 звезды над планкой, золото
  17–19  — 1–3 звезды в венке, золото
  20     — большая звезда в венке, золото с акцентной каймой

Рисунки — не код, а исходники tools/icon_src/ranks/NN_rank_<N>.png (вырезаны из листа ChatGPT скриптом
slice_icon_groups.py, серый фон листа прозрачный). Здесь плашка обрезается и вписывается в 48x48 (клиент рисует
со сглаживанием).
Выход: pwp-core/src/main/resources/assets/pwp_cosmetics/textures/rank/rank_<N>.png (N = 1…20).

Запуск: py -3 tools/generate_rank_icons.py
"""
import os
import sys

from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from icon_src_common import BASE, load, save_png, sources, trim  # noqa: E402

OUT = os.path.join(BASE, "pwp-core", "src", "main", "resources", "assets", "pwp_cosmetics", "textures", "rank")
SIZE = 48


def main():
    src = sources("ranks")
    names = ["rank_%d" % i for i in range(1, 21)]
    assert list(src) == names, "исходники рангов не совпали со списком"
    for name in names:
        save_png(trim(load(src[name])).resize((SIZE, SIZE), Image.LANCZOS), os.path.join(OUT, name + ".png"))
    print("OK", os.path.relpath(OUT, BASE), "rank_1..20")


if __name__ == "__main__":
    main()
