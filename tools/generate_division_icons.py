#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Значки дивизий PWP: щит с медной каймой и силуэт рода войск. 128x128 — клиент рисует со сглаживанием.
Рисунки — не код, а исходники tools/icon_src/divisions/NN_<ключ>.png (вырезаны из листа ChatGPT скриптом
slice_icon_groups.py, серый фон листа прозрачный). Исходник, уже имеющий размер 128x128, берётся как есть
(motorized — старый значок: на листе ChatGPT его не было); остальные обрезаются по щиту, вписываются в 118x118
(пропорции сохраняются) и ставятся по центру.

Выход: pwp-game/src/main/resources/assets/pwpwarfare/textures/gui/divisions/<ключ>.png (128x128)
Ключи — DivisionIcon.KEYS (pwp-logic); новый ключ — исходник в icon_src/divisions и запуск (тест DivisionIconTest
проверяет PNG).

  armored     — танк (бронетанковая)
  mechanized  — БМП (механизированная)
  motorized   — колёсный броневик (мотопехота)
  combined    — танк под звездой (общевойсковая)
  air         — вертолёт (аэромобильная)
  logistics   — грузовик снабжения (тыловая)
  infantry    — каска (пехотная)

Запуск: py -3 tools/generate_division_icons.py
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from icon_src_common import BASE, fit, load, save_png, sources, trim  # noqa: E402

OUT = os.path.join(BASE, "pwp-game", "src", "main", "resources", "assets", "pwpwarfare", "textures", "gui", "divisions")
SIZE = 128
BOX = 118
KEYS = ["air", "armored", "combined", "infantry", "logistics", "mechanized", "motorized"]


def main():
    src = sources("divisions")
    assert list(src) == KEYS, "исходники дивизий не совпали со списком"
    for key in KEYS:
        img = load(src[key])
        if img.size != (SIZE, SIZE):
            img = fit(trim(img), BOX, BOX, SIZE, SIZE)
        path = os.path.join(OUT, key + ".png")
        save_png(img, path)
        print("OK", os.path.relpath(path, BASE))


if __name__ == "__main__":
    main()
