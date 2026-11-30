#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Процедурный генератор иконок ролей китов (чистый Python: zlib + struct).

Выход: pwp-game/src/main/resources/assets/pwpwarfare/textures/gui/kits/<роль>.png — 32x32, цветной
силуэт (салатовый, как прежние 16x16 иконки). Имя файла — DeployData.kitIconFileName(имя кита);
рисуют RoleGrid / SquadList / KitListScreen целой текстурой в нужный размер (UV нормированы),
поэтому плотность текселей меняется без правки кода.

Фигуры — в дизайн-сетке 16x16 (как атласы UI: tools/generate_ui_textures.py), растеризация с
суперсэмплингом в 32x32. Каждая роль — свой предмет, различимый с первого взгляда:
  rifleman — автомат с изогнутым магазином      assault — боевой нож
  grenadier — граната с чекой                   lat — одноразовая труба (лёгкий ПТ)
  hat — РПГ с крупной боевой частью наискось    anti_air — ракета ПЗРК вверх с дымом
  lmg — пулемёт на сошках с коробом             hmg — крупнокалиберный на треноге
  marksman — оптический прицел                  sniper — сетка прицела
  scout — бинокль                               sapper — противотанковая мина
  medic — крест                                 officer — звезда над шевроном
  mechanic — гаечный ключ                       mechanic_officer — ключ + звезда
  pilot — «крылышки»                            pilot_officer — крылышки + звезда
  drone_operator — квадрокоптер                 none — перечёркнутый круг
Офицерские варианты помечены одной и той же звездой — «командир» читается одинаково.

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
SIZE = 32
COLOR = (173, 232, 0)  # цвет прежних иконок ролей


def star(cx, cy, r_out, r_in=None):
    r_in = r_in if r_in is not None else r_out * 0.45
    pts = []
    for i in range(10):
        a = math.pi * 2 * i / 10 - math.pi / 2
        r = r_out if i % 2 == 0 else r_in
        pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
    return poly(*pts)


# ---------------------------------------------------------------- роли

def rifleman():  # автомат: приклад, ствольная коробка, изогнутый магазин, ствол с мушкой
    return union(
        poly((0.4, 6.6), (4.2, 7), (4.2, 9.4), (0.4, 11.2)),  # приклад
        rect(4, 6.2, 10.6, 9.2),  # ствольная коробка
        rect(10.4, 6.6, 13.4, 8.8),  # цевьё
        rect(13.2, 7, 15.7, 8.5),  # ствол
        rect(14.3, 5.4, 15.3, 7.2),  # мушка
        poly((7.4, 9), (9.6, 9), (10.4, 12.8), (8.2, 13.8)),  # изогнутый магазин
        poly((4.6, 9), (6.2, 9), (5.8, 12), (4.2, 12)),  # рукоять
    )


def assault():  # боевой нож наискось: рукоять, гарда, клинок со скосом
    knife = union(
        rect(0.8, 6.8, 5.2, 9.6),  # рукоять
        circle(0.9, 8.2, 1.5),  # навершие
        rect(5.2, 5.2, 6.8, 11.2),  # гарда
        poly((6.8, 6.8), (12, 6.8), (15.6, 8.4), (13.4, 9.8), (6.8, 9.8)),  # клинок
    )
    return minus(rot(knife, 8, 8.2, -40), rot(rect(7.4, 7.9, 12.2, 8.7), 8, 8.2, -40))


def grenadier():  # граната: овальный корпус с поясом, запал, рычаг вдоль корпуса, кольцо чеки
    body = minus(ellipse(7.4, 10.4, 5, 5.2), rect(2, 9.8, 13, 11))
    fuse = rect(5.6, 3.4, 9.2, 5.6)
    lever = poly((9.2, 3.4), (11.4, 3.8), (13.4, 7.4), (12.2, 8), (10.6, 5.4), (9.2, 5.2))
    pin = ring(4.2, 3.2, 1.0, 2.3)
    return union(body, fuse, lever, pin)


def lat():  # лёгкий ПТ: одноразовая труба во всю ширину, откидной прицел, рукоять
    tube = union(rect(1.4, 6.2, 15.6, 9.6), poly((0.2, 5.6), (1.6, 6.2), (1.6, 9.6), (0.2, 10.2)))
    return union(tube, rect(8.6, 3.8, 10.6, 6.2), rect(5.6, 9.6, 7.6, 13))


def hat():  # тяжёлый ПТ: РПГ наискось — труба с раструбом и крупная боевая часть
    rpg = union(
        rect(1.8, 7.3, 9.6, 9.3),  # труба
        poly((0.2, 6.2), (1.9, 7.3), (1.9, 9.3), (0.2, 10.4)),  # раструб
        poly((9.4, 7.6), (10.8, 5.2), (13.2, 5.6), (15.9, 8.3), (13.2, 11), (10.8, 11.4), (9.4, 9)),  # БЧ
        rect(4, 9.3, 5.6, 12.2), rect(6.8, 9.3, 8.2, 11.4),  # рукояти
        rect(4.8, 5.4, 7.8, 7.4),  # прицел
    )
    return rot(rpg, 8, 8.3, -32)


def anti_air():  # ПЗРК: ракета носом вверх во всю высоту, оперение, пламя
    missile = union(
        poly((6.4, 4.4), (8, 0.4), (9.6, 4.4)),  # нос
        rect(6.4, 4.2, 9.6, 11.6),  # корпус
        poly((6.4, 7.6), (3.8, 10.6), (3.8, 12.4), (6.4, 11.6)),  # оперение
        poly((9.6, 7.6), (12.2, 10.6), (12.2, 12.4), (9.6, 11.6)),
    )
    flame = poly((6.6, 12.4), (9.4, 12.4), (8.8, 14), (8, 15.8), (7.2, 14))
    return union(minus(missile, rect(6.4, 6, 9.6, 6.9)), flame)


def lmg():  # ручной пулемёт: короб снизу, ствол, сошки
    return union(
        poly((0.4, 5.8), (3.6, 6.2), (3.6, 8.6), (0.4, 10)),  # приклад
        rect(3.4, 5.6, 11.2, 8.6),  # ствольная коробка
        rect(11, 6.4, 15.7, 7.8),  # ствол
        rect(5, 8.6, 9, 12.6),  # короб с лентой
        line(12.8, 7.6, 10.6, 14.6, 1.5), line(12.8, 7.6, 15, 14.6, 1.5),  # сошки
    )


def hmg():  # крупнокалиберный пулемёт на треноге: толстый ствол с кожухом, рукояти сзади
    return union(
        rect(2.4, 3.6, 10.4, 7),  # коробка
        minus(rect(10.2, 4.2, 15.7, 6.4), rect(12, 4.2, 12.8, 6.4)),  # ствол с кожухом
        rect(0.4, 4, 2.6, 6.6),  # рукояти
        rect(3.6, 7, 6, 9.2),  # патронный короб
        rect(6.4, 7, 8, 10.4),  # вертлюг
        line(7.2, 9.6, 1.6, 15.2, 1.8), line(7.2, 9.6, 12.8, 15.2, 1.8),  # тренога
        rect(6.4, 9.6, 8, 15.2),
    )


def marksman():  # оптический прицел сбоку: объектив, трубка, барабаны, окуляр, кольца крепления
    scope = union(
        poly((10.4, 6.4), (12.2, 4.6), (15.6, 4.6), (15.6, 10.6), (12.2, 10.6), (10.4, 8.8)),  # объектив
        rect(3.6, 6.4, 10.6, 8.8),  # трубка
        poly((0.4, 5.2), (2.4, 5.2), (3.8, 6.4), (3.8, 8.8), (2.4, 10), (0.4, 10)),  # окуляр
        rect(6.2, 3.6, 8.2, 6.4),  # барабан
        rect(4.4, 8.8, 5.8, 12.2), rect(8.4, 8.8, 9.8, 12.2), rect(3.2, 11.4, 11, 13),  # кольца и планка
    )
    return minus(scope, rect(13.6, 6.2, 14.4, 9))


def sniper():  # сетка прицела: кольцо, нити с разрывом у центра, точка
    return union(
        ring(8, 8, 5.4, 7),
        rect(7.2, 0.4, 8.8, 5.6), rect(7.2, 10.4, 8.8, 15.6),
        rect(0.4, 7.2, 5.6, 8.8), rect(10.4, 7.2, 15.6, 8.8),
        circle(8, 8, 1.4),
    )


def scout():  # бинокль: два окуляра, мост, объективы шире
    left = union(rect(1.2, 6, 6.6, 14.4), rect(2, 2.6, 5.8, 6))
    right = union(rect(9.4, 6, 14.8, 14.4), rect(10.2, 2.6, 14, 6))
    lenses = union(rect(2.4, 11.4, 5.4, 12.8), rect(10.6, 11.4, 13.6, 12.8))
    return minus(union(left, right, rect(6.6, 7, 9.4, 10)), lenses)


def sapper():  # противотанковая мина, прикопанная в грунт: купол корпуса, взрыватель, земля
    dome = lambda x, y: ((x - 8) / 7) ** 2 + ((y - 11.2) / 4.4) ** 2 <= 1 and y <= 11.2
    fuse = union(rect(6.4, 4.2, 9.6, 6.4), rect(7.2, 3.4, 8.8, 4.4))
    return union(dome, fuse, poly((0.4, 12.6), (15.6, 12.6), (14.4, 15), (1.6, 15)))


def medic():  # крест
    return union(rect(5.6, 1.2, 10.4, 14.8), rect(1.2, 5.6, 14.8, 10.4))


def officer():  # лидер: звезда над шевроном
    chevron = union(line(2, 15, 8, 11, 2.4), line(8, 11, 14, 15, 2.4))
    return union(star(8, 6.4, 6.2, 2.7), chevron)


def _wrench(cx, cy, scale, deg):
    w = union(
        line(cx - 5.2 * scale, cy + 5.2 * scale, cx + 1.6 * scale, cy - 1.6 * scale, 2.6 * scale),
        minus(circle(cx + 2.8 * scale, cy - 2.8 * scale, 3.6 * scale),
              circle(cx + 4.1 * scale, cy - 4.1 * scale, 2.0 * scale)),
    )
    return rot(w, cx, cy, deg)


def mechanic():  # экипаж/механик: гаечный ключ
    return _wrench(8, 8, 1.0, 0)


def mechanic_officer():  # командир экипажа: ключ + звезда
    return union(minus(_wrench(6.6, 9.4, 0.92, 0), circle(12.2, 3.8, 4.3)), star(12.2, 3.8, 3.6, 1.6))


def _wings(cy):
    left = poly((6, cy - 1.6), (0.4, cy - 3.2), (1.4, cy - 1.4), (0.6, cy - 1), (2.2, cy + 0.4), (1.4, cy + 0.8),
                (3.6, cy + 1.8), (6, cy + 1.6))
    right = poly((10, cy - 1.6), (15.6, cy - 3.2), (14.6, cy - 1.4), (15.4, cy - 1), (13.8, cy + 0.4),
                 (14.6, cy + 0.8), (12.4, cy + 1.8), (10, cy + 1.6))
    return union(left, right, minus(circle(8, cy, 2.8), circle(8, cy, 1.2)))


def pilot():  # пилот: крылышки с эмблемой
    return _wings(8.6)


def pilot_officer():  # командир экипажа ЛА: крылышки + звезда
    return union(_wings(11), star(8, 3.6, 3.4, 1.5))


def drone_operator():  # оператор дрона: квадрокоптер сверху
    return W.uav()


def none():  # роль не выбрана: перечёркнутый круг
    return union(ring(8, 8, 5.4, 7.2), line(3.6, 12.4, 12.4, 3.6, 1.8))


KITS = {
    "rifleman": rifleman, "assault": assault, "grenadier": grenadier, "lat": lat, "hat": hat,
    "anti_air": anti_air, "lmg": lmg, "hmg": hmg, "marksman": marksman, "sniper": sniper,
    "scout": scout, "sapper": sapper, "medic": medic, "officer": officer, "mechanic": mechanic,
    "mechanic_officer": mechanic_officer, "pilot": pilot, "pilot_officer": pilot_officer,
    "drone_operator": drone_operator, "none": none,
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
