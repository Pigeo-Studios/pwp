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
  командиры   officer — звезда, mechanic_officer — руль + звезда, pilot_officer — винт + звезда
  пехота      rifleman — автомат, medic — крест, lmg — пулемёт на сошках, assault — двойной шеврон «вперёд»
  специалисты grenadier — выстрел ВОГ, marksman — автомат с оптикой, sniper — перекрестье, hmg — пулемёт на
              треноге, lat — РПГ, hat — РПГ с крупной БЧ, sapper — мина, scout — бинокль
  экипажи     pilot — винт, mechanic — руль, drone_operator — квадрокоптер, anti_air — ракета вверх
  none — перечёркнутый круг (роль не выбрана).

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


# ---------------------------------------------------------------- общие детали

def scale(shape, k, cx=8.0, cy=8.0):
    return lambda x, y: shape(cx + (x - cx) / k, cy + (y - cy) / k)


def star(cx, cy, R, r):
    pts = []
    for i in range(10):
        a = -math.pi / 2 + i * math.pi / 5
        rad = R if i % 2 == 0 else r
        pts.append((cx + rad * math.cos(a), cy + rad * math.sin(a)))
    return poly(*pts)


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


def big(shape):  # символ во всю ячейку
    return scale(shape, 1.38)


def crew_leader(shape):  # командир экипажа: символ экипажа + звезда в углу (вырез — чтобы не слиплась)
    return union(minus(big(shape), circle(12.6, 3.4, 3.6)), star(12.6, 3.4, 3.0, 1.25))


def _rifle():  # автомат стволом вправо
    return union(rect(8.4, 7.1, 13.5, 8.3), rect(8.0, 6.7, 11.4, 8.9), rect(5.4, 6.5, 8.4, 9.2),
                 poly((2.2, 6.9), (5.6, 6.6), (5.6, 9.2), (2.2, 10.6)),
                 poly((6.9, 9.0), (8.7, 9.0), (9.7, 12.2), (7.9, 12.6)),
                 poly((5.5, 9.0), (6.9, 9.0), (6.4, 11.2), (5.0, 11.2)),
                 rect(12.5, 6.0, 13.2, 7.2))


def _launcher(head):  # труба с раструбом, рукоятью и боевой частью
    return rot(union(rect(4.0, 7.3, 10.4, 8.7), poly((4.0, 7.3), (2.4, 6.4), (2.4, 9.6), (4.0, 8.7)),
                     head, rect(6.6, 8.7, 7.6, 10.8), rect(8.4, 6.3, 9.2, 7.4)), 8, 8, -25)


# ---------------------------------------------------------------- роли

def officer():
    return big(star(8, 8.3, 5.2, 2.1))


def mechanic_officer():
    return crew_leader(wheel(8, 8, 4.6))


def pilot_officer():
    return crew_leader(rotor(8, 8.4, 5.0))


def rifleman():
    return big(rot(_rifle(), 8, 8, -28))


def medic():
    return big(union(rect(7.0, 3.6, 9.0, 12.4), rect(3.6, 7.0, 12.4, 9.0)))


def lmg():  # пулемёт на сошках с коробом (длинный — масштаб меньше, чтобы не резался краем ячейки)
    return scale(union(rect(8.2, 6.6, 13.8, 7.6), rect(7.6, 6.2, 10.6, 8.2), rect(4.8, 5.9, 8.0, 8.6),
                     poly((2.0, 6.3), (4.9, 6.0), (4.9, 8.5), (2.0, 9.6)), rect(5.6, 8.5, 8.6, 11.2),
                     poly((4.2, 8.5), (5.2, 8.5), (4.8, 10.2), (3.8, 10.2)),
                     line(11.6, 7.6, 10.4, 11.6, 1.2), line(11.6, 7.6, 13.0, 11.6, 1.2)), 1.24, 7.9, 8.6)


def assault():
    return big(chevrons2(4.6, w=4.4, h=2.8, t=1.7, gap=3.2))


def grenadier():  # ручная граната: рубчатый корпус, запал, рычаг, кольцо
    body = minus(ellipse(7.6, 10.2, 3.9, 4.3), rect(3, 9.9, 12, 10.6), rect(7.25, 5.5, 7.95, 15))
    return scale(union(body, rect(6.2, 3.6, 9.0, 6.2), line(9.0, 4.2, 11.9, 8.6, 1.4), ring(4.2, 4.6, 1.0, 2.0),
                       rect(4.8, 4.2, 6.4, 5.0)), 1.12, 8, 8.6)


def marksman():  # автомат с оптикой
    scope = union(rect(6.0, 4.9, 10.4, 6.1), rect(5.4, 4.6, 6.4, 6.4), rect(10.0, 4.6, 11.0, 6.4),
                  rect(7.0, 6.0, 7.8, 7.0), rect(9.0, 6.0, 9.8, 7.0))
    return big(rot(union(_rifle(), scope), 8, 8.4, -20))


def sniper():
    return big(union(rect(7.3, 2.0, 8.7, 6.2), rect(7.3, 9.8, 8.7, 14.0), rect(2.0, 7.3, 6.2, 8.7),
                     rect(9.8, 7.3, 14.0, 8.7), circle(8, 8, 1.1), ring(8, 8, 4.3, 5.1)))


def hmg():
    return big(union(rect(4.0, 5.6, 9.4, 7.8), rect(9.2, 6.1, 12.6, 7.3), rect(3.2, 5.8, 4.2, 7.6),
                     line(7.0, 7.6, 4.6, 11.6, 1.3), line(7.0, 7.6, 9.4, 11.6, 1.3)))


def lat():
    return big(_launcher(poly((10.3, 7.1), (11.6, 6.2), (13.8, 8.0), (11.6, 9.8), (10.3, 8.9))))


def hat():  # та же труба, боевая часть вдвое крупнее (тандем)
    head = union(poly((10.2, 6.6), (11.4, 5.0), (12.6, 5.0), (14.6, 8.0), (12.6, 11.0), (11.4, 11.0), (10.2, 9.4)),
                 rect(9.4, 6.2, 10.4, 9.8))
    return big(scale(_launcher(head), 0.92))


def sapper():
    dome = lambda x, y: ((x - 8) / 4.6) ** 2 + ((y - 9.6) / 3.2) ** 2 <= 1 and y <= 9.6
    return big(scale(union(dome, rect(6.9, 5.2, 9.1, 6.8), rect(3.6, 9.6, 12.4, 10.8)), 1.0, 8, 8.4))


def scout():
    left = union(rect(4.0, 7.0, 7.4, 11.6), rect(4.6, 4.6, 6.8, 7.2))
    right = union(rect(8.6, 7.0, 12.0, 11.6), rect(9.2, 4.6, 11.4, 7.2))
    return big(union(left, right, rect(7.2, 7.6, 8.8, 9.4)))


def pilot():
    return big(rotor(8, 8.4, 5.0))


def mechanic():
    return big(wheel(8, 8, 4.6))


def drone_operator():
    arms = union(line(4.6, 4.6, 11.4, 11.4, 1.3), line(11.4, 4.6, 4.6, 11.4, 1.3), rect(6.8, 6.8, 9.2, 9.2))
    rotors = union(*[ring(cx, cy, 0.7, 1.9) for cx in (4.8, 11.2) for cy in (4.8, 11.2)])
    return big(union(arms, rotors))


def anti_air():
    missile = union(poly((6.8, 5.6), (8, 3.0), (9.2, 5.6)), rect(6.8, 5.4, 9.2, 11.0),
                    poly((6.8, 8.6), (5.0, 10.8), (5.0, 12.4), (6.8, 11.6)),
                    poly((9.2, 8.6), (11.0, 10.8), (11.0, 12.4), (9.2, 11.6)))
    return big(union(missile, poly((7.0, 11.8), (9.0, 11.8), (8, 13.4))))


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
        assert SIZE * SIZE // 16 < filled < SIZE * SIZE * 11 // 12, f"{name}: {filled} px"
        path = os.path.join(OUT, name + ".png")
        K.write_png(path, SIZE, SIZE, px)
    print(f"OK kits: {len(KITS)} x {SIZE}x{SIZE} -> {os.path.relpath(OUT, BASE)}")


if __name__ == "__main__":
    main()
