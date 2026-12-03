#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Процедурный генератор иконок ролей китов (чистый Python: zlib + struct).

Выход: pwp-game/src/main/resources/assets/pwpwarfare/textures/gui/kits/<роль>.png — 64x64, БЕЛЫЙ силуэт
(цвет задаёт код при рисовании: сетка ролей — PWPTheme Cell.ICON / SELECTED_ICON / ICON_DISABLED, список
отряда — белый). Имя файла — DeployData.kitIconFileName(имя кита); рисуют RoleGrid / SquadList /
SquadListHud / KitListScreen / DeployScreen целой текстурой в нужный размер (UV нормированы).

Как в Squad, группа роли видна по рамке, роль — по символу внутри (группы — DeployData.KIT_GROUP):
  командиры (COMMANDER)  — щит:            officer — два шеврона, mechanic_officer — руль, pilot_officer — винт
  пехота (INFANTRY)      — ромб:           rifleman — патрон, medic — крест, lmg — два патрона,
                                           assault — двойной шеврон «вперёд»
  специалисты (SPECIALIST) — круг:         grenadier — граната, marksman — оптика, sniper — перекрестье,
                                           hmg — пулемёт на треноге, lat — прямая труба, hat — ракета с крупной БЧ,
                                           sapper — мина, scout — бинокль
  экипажи (CREWMAN)      — скруглённый квадрат: pilot — винт, mechanic — руль, drone_operator — квадрокоптер,
                                           anti_air — ракета вверх
  none — перечёркнутый круг (роль не выбрана).
Офицер и его экипаж делят символ (руль, винт), различаются рамкой: щит — командир.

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

OUT = os.path.join(BASE, "pwp-game", "src", "main", "resources", "assets", "pwpwarfare", "textures", "gui", "kits")
SIZE = 64
COLOR = (255, 255, 255)  # белый: цвет задаёт код (как значки ролей Squad)


def rrect(x0, y0, x1, y1, r):
    def f(x, y):
        if not (x0 <= x <= x1 and y0 <= y <= y1):
            return False
        cx = min(max(x, x0 + r), x1 - r)
        cy = min(max(y, y0 + r), y1 - r)
        return (x - cx) ** 2 + (y - cy) ** 2 <= r * r
    return f


def bullet(x0, y0, x1, y1):
    w = x1 - x0
    tip = y0 + w * 1.1
    return union(rect(x0, tip, x1, y1), poly((x0, tip + 0.05), (x0 + w / 2, y0), (x1, tip + 0.05)))


# ---------------------------------------------------------------- рамки групп (обводка 1.5)

def _diamond(r):
    return poly((8, 8 - r), (8 + r, 8), (8, 8 + r), (8 - r, 8))


def frame_infantry():
    return minus(_diamond(7.8), _diamond(6.0))


def frame_specialist():
    return ring(8, 8, 6.1, 7.6)


def frame_crew():
    return minus(rrect(0.6, 0.6, 15.4, 15.4, 3.2), rrect(2.1, 2.1, 13.9, 13.9, 2.0))


def _shield(inset):
    i = inset
    return poly((1.0 + i, 0.6 + i), (15.0 - i, 0.6 + i), (15.0 - i, 8.4 - i * 0.2),
                (8, 15.6 - i * 1.3), (1.0 + i, 8.4 - i * 0.2))


def frame_leader():
    return minus(_shield(0), _shield(1.5))


# ---------------------------------------------------------------- символы

def chevrons2(cy, w=5.2, h=2.6, t=1.6, gap=2.4):  # два шеврона остриём вверх
    parts = []
    for k in range(2):
        y = cy + k * gap
        parts.append(union(line(8 - w, y + h, 8, y, t), line(8, y, 8 + w, y + h, t)))
    return union(*parts)


def wheel(cx, cy, r):  # руль: обод, ступица, три спицы
    spokes = union(rect(cx - r, cy - 0.55, cx + r, cy + 0.55), rect(cx - 0.55, cy, cx + 0.55, cy + r))
    return union(ring(cx, cy, r - 1.3, r), circle(cx, cy, 1.3), spokes)


def rotor(cx, cy, r):  # винт: ступица и три лопасти
    blades = [rot(rrect(cx - 0.8, cy - r, cx + 0.8, cy, 0.7), cx, cy, a) for a in (0, 120, 240)]
    return union(circle(cx, cy, 1.4), *blades)


# ---------------------------------------------------------------- роли

def officer():
    return union(frame_leader(), chevrons2(4.4))


def mechanic_officer():
    return union(frame_leader(), wheel(8, 6.8, 3.7))


def pilot_officer():
    return union(frame_leader(), rotor(8, 6.9, 4.2))


def rifleman():
    return union(frame_infantry(), bullet(6.9, 3.6, 9.1, 12.4))


def medic():
    return union(frame_infantry(), rect(7.0, 3.6, 9.0, 12.4), rect(3.6, 7.0, 12.4, 9.0))


def lmg():
    return union(frame_infantry(), bullet(5.4, 4.6, 7.4, 11.4), bullet(8.6, 4.6, 10.6, 11.4))


def assault():
    return union(frame_infantry(), chevrons2(5.0, w=3.6, h=2.4, t=1.5, gap=2.8))


def grenadier():
    body = minus(ellipse(7.6, 9.4, 3.1, 3.3), rect(4, 9.0, 11, 9.8))
    return union(frame_specialist(), body, rect(6.6, 4.8, 8.8, 6.4), line(8.8, 5.0, 10.8, 8.0, 1.2))


def marksman():
    scope = union(rect(4.6, 7.1, 10.0, 8.9), poly((9.8, 7.1), (11.0, 5.6), (12.6, 5.6), (12.6, 10.4), (11.0, 10.4),
                                                   (9.8, 8.9)),
                  rect(3.4, 6.3, 4.8, 9.7), rect(6.6, 5.2, 8.2, 7.2))
    return union(frame_specialist(), scope)


def sniper():
    hair = union(rect(7.3, 2.0, 8.7, 6.2), rect(7.3, 9.8, 8.7, 14.0), rect(2.0, 7.3, 6.2, 8.7),
                 rect(9.8, 7.3, 14.0, 8.7), circle(8, 8, 1.1))
    return union(frame_specialist(), hair)


def hmg():
    gun = union(rect(4.0, 5.6, 9.4, 7.8), rect(9.2, 6.1, 12.6, 7.3), rect(3.2, 5.8, 4.2, 7.6),
                line(7.0, 7.6, 4.6, 11.6, 1.3), line(7.0, 7.6, 9.4, 11.6, 1.3))
    return union(frame_specialist(), gun)


def lat():
    tube = union(rect(3.4, 6.9, 12.6, 9.1), rect(8.4, 5.4, 9.6, 7.0), rect(5.6, 9.1, 6.8, 11.0))
    return union(frame_specialist(), tube)


def hat():
    rpg = union(rect(3.2, 7.4, 8.6, 8.6), poly((8.4, 7.6), (9.4, 5.6), (11.0, 5.8), (12.9, 8.0), (11.0, 10.2),
                                              (9.4, 10.4), (8.4, 8.4)), rect(5.2, 8.6, 6.4, 10.6))
    return union(frame_specialist(), rot(rpg, 8, 8, -30))


def sapper():
    dome = lambda x, y: ((x - 8) / 4.6) ** 2 + ((y - 9.6) / 3.2) ** 2 <= 1 and y <= 9.6
    return union(frame_specialist(), dome, rect(6.9, 5.2, 9.1, 6.8), rect(3.6, 9.6, 12.4, 10.8))


def scout():
    left = union(rect(4.0, 7.0, 7.4, 11.6), rect(4.6, 4.6, 6.8, 7.2))
    right = union(rect(8.6, 7.0, 12.0, 11.6), rect(9.2, 4.6, 11.4, 7.2))
    return union(frame_specialist(), left, right, rect(7.2, 7.6, 8.8, 9.4))


def pilot():
    return union(frame_crew(), rotor(8, 8, 5.0))


def mechanic():
    return union(frame_crew(), wheel(8, 8, 4.6))


def drone_operator():
    arms = union(line(4.6, 4.6, 11.4, 11.4, 1.3), line(11.4, 4.6, 4.6, 11.4, 1.3), rect(6.8, 6.8, 9.2, 9.2))
    rotors = union(*[ring(cx, cy, 0.7, 1.9) for cx in (4.8, 11.2) for cy in (4.8, 11.2)])
    return union(frame_crew(), arms, rotors)


def anti_air():
    missile = union(poly((6.8, 5.6), (8, 3.0), (9.2, 5.6)), rect(6.8, 5.4, 9.2, 11.0),
                    poly((6.8, 8.6), (5.0, 10.8), (5.0, 12.4), (6.8, 11.6)),
                    poly((9.2, 8.6), (11.0, 10.8), (11.0, 12.4), (9.2, 11.6)))
    return union(frame_crew(), missile, poly((7.0, 11.8), (9.0, 11.8), (8, 13.4)))


def none():  # роль не выбрана: перечёркнутый круг
    return union(ring(8, 8, 5.4, 7.2), line(3.6, 12.4, 12.4, 3.6, 1.8))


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
        assert SIZE * SIZE // 12 < filled < SIZE * SIZE * 11 // 12, f"{name}: {filled} px"
        path = os.path.join(OUT, name + ".png")
        K.write_png(path, SIZE, SIZE, px)
    print(f"OK kits: {len(KITS)} x {SIZE}x{SIZE} -> {os.path.relpath(OUT, BASE)}")


if __name__ == "__main__":
    main()
