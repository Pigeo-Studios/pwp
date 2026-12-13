#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Процедурный генератор иконок ролей китов (чистый Python: zlib + struct).

Выход: pwp-game/src/main/resources/assets/pwpwarfare/textures/gui/kits/<роль>.png — 64x64, БЕЛЫЙ силуэт
(цвет задаёт код при рисовании: сетка ролей — PWPTheme Cell.ICON / SELECTED_ICON / ICON_DISABLED, список
отряда — белый). Имя файла — DeployData.kitIconFileName(имя кита); рисуют RoleGrid / SquadList /
SquadListHud / KitListScreen / DeployScreen целой текстурой в нужный размер (UV нормированы).

Как в Squad: рамок нет, символ роли занимает всю ячейку (читается и в 10 GUI-пикселях строки отряда); группу
показывает ряд сетки ролей (DeployData.KIT_GROUP), командира — звезда:
  командиры   officer — звезда, mechanic_officer — руль + звезда, pilot_officer — вертолёт + звезда
  пехота      rifleman — боец в шлеме, medic — крест, lmg — пулемёт, assault — двойной шеврон «вперёд»
  специалисты grenadier — граната, marksman — винтовка с оптикой, sniper — перекрестье, hmg — станковый пулемёт,
              lat — гранатомёт, hat — РПГ с выстрелом, sapper — мина, scout — бинокль
  экипажи     pilot — вертолёт, mechanic — руль, drone_operator — квадрокоптер, anti_air — ракета вверх
Оружие, боец, мина, вертолёт и дрон (rifleman…drone_operator) — силуэты меток карты (маски tools/icon_src, mask()).
Остальные роли (командиры, медик, штурмовик, гранатомётчик, снайпер, разведчик, механик, ПВО, none — перечёркнутый
круг) — источники tools/icon_src/kits/<роль>.png из листа генератора картинок (tools/slice_kit_sheet.py, photo());
кодом их не рисовать.

Фигуры — в дизайн-сетке 16x16 (как атласы UI: tools/generate_ui_textures.py), растеризация с суперсэмплингом.

Запуск: py -3 tools/generate_kit_icons.py
"""
import importlib.util
import math
import os

HERE = os.path.dirname(os.path.abspath(__file__))
BASE = os.path.dirname(HERE)


def _load(name, file):
    spec = importlib.util.spec_from_file_location(name, os.path.join(HERE, file))
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


K = _load("pwp_ui_tex", "generate_ui_textures.py")
W = _load("pwp_warfare_tex", "generate_warfare_ui_textures.py")

rect, circle, ring, poly, union, minus = K.rect, K.circle, K.ring, K.poly, K.union, K.minus
line, ellipse, arc, rot = W.line, W.ellipse, W.arc, W.rot
mask = W.mask_shape  # нарисованные силуэты значков карты (tools/icon_src): роль выглядит как её метка на карте

OUT = os.path.join(BASE, "pwp-game", "src", "main", "resources", "assets", "pwpwarfare", "textures", "gui", "kits")
SIZE = 64
COLOR = (255, 255, 255)  # белый: цвет задаёт код (как значки ролей Squad)


def photo(name):
    """Символ из файла-источника tools/icon_src/kits/<имя>.png (нарезка листа генератора картинок,
    tools/slice_kit_sheet.py): 256x256 «L», светлее половины — символ. Вписан в ячейку при нарезке."""
    from PIL import Image
    im = Image.open(os.path.join(HERE, "icon_src", "kits", name + ".png")).convert("L")
    w, h = im.size
    px = im.load()

    def f(x, y):
        i, j = int(x / 16.0 * w), int(y / 16.0 * h)
        return 0 <= i < w and 0 <= j < h and px[i, j] >= 128
    return f


# ---------------------------------------------------------------- роли

def officer():
    return photo("officer")


def mechanic_officer():
    return photo("mechanic_officer")


def pilot_officer():
    return photo("pilot_officer")


def rifleman():  # боец в шлеме (прорезь — очки)
    return mask("m_infantry", values=(1,), fit=14.4)


def medic():
    return photo("medic")


def lmg():
    return mask("m_mg", fit=15.4)


def assault():
    return photo("assault")


def grenadier():
    return photo("grenadier")


def marksman():
    return mask("m_marksman", fit=15.0)


def sniper():
    return photo("sniper")


def hmg():
    return mask("m_hmg", fit=15.4)


def lat():
    return mask("m_lat", fit=14.6)


def hat():
    return mask("m_hat", fit=15.0)


def sapper():
    return mask("m_mine", values=(1, 3), fit=15.0)


def scout():
    return photo("scout")


def pilot():
    return mask("v_heli_transport", fit=15.0)


def mechanic():
    return photo("mechanic")


def drone_operator():
    return mask("v_drone", values=(1,), fit=15.0)


def anti_air():
    return photo("anti_air")


def none():
    return photo("none")


KITS = {
    "officer": officer, "mechanic_officer": mechanic_officer, "pilot_officer": pilot_officer,
    "rifleman": rifleman, "medic": medic, "lmg": lmg, "assault": assault,
    "grenadier": grenadier, "marksman": marksman, "sniper": sniper, "hmg": hmg, "lat": lat, "hat": hat,
    "sapper": sapper, "scout": scout,
    "pilot": pilot, "mechanic": mechanic, "drone_operator": drone_operator, "anti_air": anti_air,
    "none": none,
}


def main():
    os.makedirs(OUT, exist_ok=True)
    for name, fn in KITS.items():
        px = K.rasterize(fn(), SIZE, COLOR)
        filled = sum(1 for row in px for p in row if p[3] >= 128)
        assert SIZE * SIZE // 16 < filled < SIZE * SIZE * 11 // 12, f"{name}: {filled} px"
        path = os.path.join(OUT, name + ".png")
        K.write_png(path, SIZE, SIZE, px)
    print(f"OK kits: {len(KITS)} x {SIZE}x{SIZE} -> {os.path.relpath(OUT, BASE)}")


if __name__ == "__main__":
    main()
