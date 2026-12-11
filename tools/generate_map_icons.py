#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Процедурный генератор значков карты, компаса и меток в мире (чистый Python: zlib + struct).

Выход: pwp-game/src/main/resources/assets/pwpwarfare/textures/gui/map_icons/<имя>.png — 64x64 RGBA.
Код рисует текстуру целиком (UV нормированы), поэтому размер файла не влияет на экранный размер.

Стиль — смысл и читаемость легенды Squad, но свои силуэты (чужую графику не берём):
  * техника — вид сверху носом вверх, у каждого класса свой силуэт (гусеницы — тёмные полосы по бокам,
    колёса — выступы, башня и ствол — белым); цвет корпуса — сторона;
  * пехота и расчёты — силуэт оружия сбоку; постройки — свой символ;
  * всё с тёмным ободком (читается на траве, песке и крышах), детали — белые.
Суффиксы стороны (MapIcons.suffix): «_g» — свои/отряд (синий), «_r» — враг, «_y» — команда (жёлтый).
Приказы, пинги и спавны — одним цветом: цвета приказов совпадают с WTheme.ORDER_* (линия и дальномер
рисуются тем же цветом), значки спавнов — плашка с белым символом.

Какие файлы нужны — по коду: SquadMapRenderer (константы, VehicleCategory.iconBase + суффикс,
MapIcons.file для меток), SquadContextMenu (значки меню меток), CompassMarks, WorldMarkersHud,
devtest/MapUiFixtures. Новый тип метки или категория техники — функция здесь и запись в SETS/SINGLES.

Запуск: py -3 tools/generate_map_icons.py   (--prune — удалить из папки файлы, которых генератор не делает)
"""
import importlib.util
import math
import os
import sys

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

OUT = os.path.join(BASE, "pwp-game", "src", "main", "resources", "assets", "pwpwarfare", "textures", "gui", "map_icons")
SIZE = 64          # текселей на сторону
SS = 3             # суперсэмплинг на тексель (по оси)
RIM = 0.65         # толщина тёмного ободка в единицах дизайн-сетки 16x16

WHITE = (255, 255, 255, 255)

# стороны: корпус, ободок (тёмный того же тона)
SIDES = {
    "_g": ((61, 142, 240), (8, 22, 42)),     # свои / отряд — синий
    "_r": ((229, 65, 58), (40, 10, 9)),      # враг — красный
    "_y": ((242, 182, 48), (44, 32, 6)),     # команда (запросы, командир) — жёлтый
}
# WTheme.ORDER_* — приказы: цвет — чей приказ (лидер отряда / звено Bravo / Charlie), тип — форма значка
# (вариант A макетов 03.12: тёплая гамма на тип путала атаку с Bravo и сливалась при дальтонизме)
ORDER_SQUAD = (242, 210, 78)
ORDER_MOVE = ORDER_ATTACK = ORDER_DEFEND = ORDER_BUILD = ORDER_SQUAD
ORDER_BRAVO, ORDER_CHARLIE = (255, 122, 182), (166, 140, 255)
ORDER_RIM = 1.0    # ободок приказов и пингов толще: они висят в мире на траве, песке, снегу и небе
SQUAD_GREEN = (93, 170, 53)        # MapUiFixtures / свой отряд
TEAM_BLUE = (61, 142, 240)
ACCENT = (235, 203, 53)            # выбранный спавн
DARK_PLATE = (30, 33, 38)
RIM_DARK = (10, 12, 14)


def rrect(x0, y0, x1, y1, r):
    def f(x, y):
        if not (x0 <= x <= x1 and y0 <= y <= y1):
            return False
        cx = min(max(x, x0 + r), x1 - r)
        cy = min(max(y, y0 + r), y1 - r)
        return (x - cx) ** 2 + (y - cy) ** 2 <= r * r
    return f


def bullet(x0, y0, x1, y1):
    """Патрон стоя: гильза и острая пуля (верх — нос)."""
    w = x1 - x0
    tip = y0 + w * 1.1
    return union(rect(x0, tip, x1, y1), poly((x0, tip + 0.05), (x0 + w / 2, y0), (x1, tip + 0.05)))


# ================================================================ растеризация слоями

def _mix(a, b, t):
    return tuple(int(round(a[i] + (b[i] - a[i]) * t)) for i in range(3))


def raster_index(layers):
    """Индекс верхнего слоя для каждого сэмпла (−1 — пусто)."""
    n = SIZE * SS
    k = 16.0 / n
    idx = [[-1] * n for _ in range(n)]
    rev = list(range(len(layers) - 1, -1, -1))
    for j in range(n):
        y = (j + 0.5) * k
        row = idx[j]
        for i in range(n):
            x = (i + 0.5) * k
            for li in rev:
                if layers[li][0](x, y):
                    row[i] = li
                    break
    return idx


def distance_out(idx):
    """Расстояние (в сэмплах) от пустого сэмпла до ближайшего закрашенного — два прохода фаски."""
    n = len(idx)
    inf = 1e9
    d = [[0.0 if idx[j][i] >= 0 else inf for i in range(n)] for j in range(n)]
    s2 = 1.4142
    for j in range(n):
        for i in range(n):
            v = d[j][i]
            if v == 0.0:
                continue
            if i > 0:
                v = min(v, d[j][i - 1] + 1)
            if j > 0:
                v = min(v, d[j - 1][i] + 1)
                if i > 0:
                    v = min(v, d[j - 1][i - 1] + s2)
                if i < n - 1:
                    v = min(v, d[j - 1][i + 1] + s2)
            d[j][i] = v
    for j in range(n - 1, -1, -1):
        for i in range(n - 1, -1, -1):
            v = d[j][i]
            if v == 0.0:
                continue
            if i < n - 1:
                v = min(v, d[j][i + 1] + 1)
            if j < n - 1:
                v = min(v, d[j + 1][i] + 1)
                if i < n - 1:
                    v = min(v, d[j + 1][i + 1] + s2)
                if i > 0:
                    v = min(v, d[j + 1][i - 1] + s2)
            d[j][i] = v
    return d


class Icon:
    """Фигура слоями: (shape, роль). Роли: B — корпус (цвет стороны), W — белый, S — тень корпуса,
    L — светлый корпус, D — тёмный (как ободок), или явный (r, g, b)."""

    def __init__(self, layers, rim=RIM):
        self.layers = layers
        self.rim = rim
        self._idx = None
        self._dist = None

    def _prep(self):
        if self._idx is None:
            self._idx = raster_index(self.layers)
            self._dist = distance_out(self._idx) if self.rim > 0 else None

    def render(self, body, rim_color):
        self._prep()
        pal = {
            "B": body, "W": WHITE[:3], "S": _mix(body, (0, 0, 0), 0.3), "L": _mix(body, (255, 255, 255), 0.55),
            "D": rim_color,
        }
        cols = []
        for _, role in self.layers:
            cols.append(pal[role] if isinstance(role, str) else role)
        n = SIZE * SS
        rim_s = self.rim * n / 16.0
        idx, dist = self._idx, self._dist
        out = []
        inv = 1.0 / (SS * SS)
        for ty in range(SIZE):
            row = []
            for tx in range(SIZE):
                r = g = b = a = 0.0
                for sj in range(SS):
                    jj = ty * SS + sj
                    for si in range(SS):
                        ii = tx * SS + si
                        li = idx[jj][ii]
                        if li >= 0:
                            c = cols[li]
                        elif dist is not None and dist[jj][ii] <= rim_s:
                            c = rim_color
                        else:
                            continue
                        r += c[0]
                        g += c[1]
                        b += c[2]
                        a += 1
                if a == 0:
                    row.append((0, 0, 0, 0))
                else:
                    row.append((int(r / a + 0.5), int(g / a + 0.5), int(b / a + 0.5), int(255 * a * inv + 0.5)))
            out.append(row)
        return out


    def render_roles(self):
        """Карта ролей для перекраски на клиенте (MapIconRecolor, docs/COLORBLIND.md): каналы R/G/B — доля корпуса,
        белого и ободка в пикселе, A — покрытие. Цвет пикселя = R·корпус + G·белый + B·ободок(корпус): все роли
        линейны по цвету стороны, поэтому перекраска точна (S — 0.7 корпуса, L — смесь с белым)."""
        self._prep()
        coef = {"B": (1.0, 0.0, 0.0), "W": (0.0, 1.0, 0.0), "S": (0.7, 0.0, 0.0), "L": (0.45, 0.55, 0.0),
                "D": (0.0, 0.0, 1.0)}
        cols = []
        for _, role in self.layers:
            if isinstance(role, str):
                cols.append(coef[role])
            else:  # явный цвет — как серый той же яркости
                cols.append((0.0, (0.2126 * role[0] + 0.7152 * role[1] + 0.0722 * role[2]) / 255.0, 0.0))
        n = SIZE * SS
        rim_s = self.rim * n / 16.0
        idx, dist = self._idx, self._dist
        out = []
        inv = 1.0 / (SS * SS)
        for ty in range(SIZE):
            row = []
            for tx in range(SIZE):
                cb = cw = cr = a = 0.0
                for sj in range(SS):
                    jj = ty * SS + sj
                    for si in range(SS):
                        ii = tx * SS + si
                        li = idx[jj][ii]
                        if li >= 0:
                            c = cols[li]
                        elif dist is not None and dist[jj][ii] <= rim_s:
                            c = (0.0, 0.0, 1.0)
                        else:
                            continue
                        cb += c[0]
                        cw += c[1]
                        cr += c[2]
                        a += 1
                if a == 0:
                    row.append((0, 0, 0, 0))
                else:
                    row.append((int(255 * cb / a + 0.5), int(255 * cw / a + 0.5), int(255 * cr / a + 0.5),
                                int(255 * a * inv + 0.5)))
            out.append(row)
        return out


# ================================================================ форма врага (режим дальтоника, TeamShape)

ENEMY_SCALE = 0.56    # фигура внутри ромба
ENEMY_DIAMOND = 7.7   # «радиус» ромба |x-8|+|y-8| в дизайн-сетке


def _scaled(shape, k, cx=8.0, cy=8.0):
    return lambda x, y: shape(cx + (x - cx) / k, cy + (y - cy) / k)


def enemy_diamond(ic):
    """Вражеский значок с формой: ромб цвета врага, фигура в нём — тёмная, белые детали остаются белыми.
    Свой значок — силуэт без плашки, враг — ромб: различимо без цвета (docs/COLORBLIND.md)."""
    layers = [(lambda x, y: abs(x - 8) + abs(y - 8) <= ENEMY_DIAMOND, "B")]
    for shape, role in ic.layers:
        layers.append((_scaled(shape, ENEMY_SCALE), "D" if role in ("B", "S", "L") else role))
    return Icon(layers)


# ================================================================ техника (вид сверху, нос вверх)

def _tracks(x_in, x_out, y0=1.4, y1=15.0):
    return union(rect(x_out, y0, x_in, y1), rect(16 - x_in, y0, 16 - x_out, y1))


def _wedge_hull(x0, x1, y0, y1, nose=1.8):
    return poly((x0 + 0.8, y0), (x1 - 0.8, y0), (x1, y0 + nose), (x1, y1), (x0, y1), (x0, y0 + nose))


def v_light():  # лёгкая машина (MRAP/джип): короткий корпус, четыре колеса-выступа, лобовое стекло
    wheels = union(rrect(2.9, 3.2, 4.8, 6.6, 0.6), rrect(11.2, 3.2, 13.1, 6.6, 0.6),
                   rrect(2.9, 10.2, 4.8, 13.6, 0.6), rrect(11.2, 10.2, 13.1, 13.6, 0.6))
    body = rrect(4.2, 2.0, 11.8, 14.6, 1.9)
    return Icon([(wheels, "S"), (body, "B"), (rect(5.4, 5.0, 10.6, 6.6), "W"), (circle(8, 10.0, 1.5), "W")])


def _truck(cargo):
    cab = rrect(4.8, 0.8, 11.2, 5.0, 1.3)
    bed = rrect(4.0, 5.9, 12.0, 15.3, 0.7)
    layers = [(cab, "B"), (bed, "B"), (rect(5.8, 1.8, 10.2, 3.0), "W")]
    return Icon(layers + cargo)


def v_transport():  # грузовик-транспорт: кабина, кузов со скамьями вдоль бортов
    return _truck([(rect(5.1, 7.1, 6.7, 14.3), "W"), (rect(9.3, 7.1, 10.9, 14.3), "W")])


def v_logistic():  # грузовик снабжения: в кузове ящик (белый с перекрестьем)
    return _truck([(rect(5.2, 7.2, 10.8, 14.2), "W"),
                   (union(line(6.0, 8.0, 10.0, 13.4, 1.1), line(10.0, 8.0, 6.0, 13.4, 1.1)), "B")])


def v_apc():  # колёсный БТР: длинный корпус с клиновым носом, по три колеса, малая башенка
    wheels = union(*[rrect(x, y, x + 1.6, y + 2.4, 0.5) for x in (2.5, 11.9) for y in (3.4, 7.4, 11.4)])
    hull = poly((5.4, 0.9), (10.6, 0.9), (12.3, 3.2), (12.3, 15.1), (3.7, 15.1), (3.7, 3.2))
    return Icon([(wheels, "S"), (hull, "B"), (circle(8, 9.2, 2.2), "W"), (rect(7.45, 3.6, 8.55, 8.0), "W")])


def v_ifv():  # БМП: гусеницы, корпус, башня со средним стволом (в пределах корпуса)
    return Icon([(_tracks(4.5, 2.3), "S"), (_wedge_hull(4.3, 11.7, 0.9, 15.2), "B"),
                 (rrect(5.5, 6.6, 10.5, 11.0, 1.2), "W"), (rect(7.35, 1.5, 8.65, 7.0), "W")])


def v_tracked():  # гусеничный транспортёр (МТ-ЛБ): гусеницы, длинный корпус, без башни — два люка и пулемёт
    return Icon([(_tracks(4.5, 2.3), "S"), (_wedge_hull(4.3, 11.7, 1.4, 15.2), "B"),
                 (rect(5.5, 9.4, 7.5, 12.6), "W"), (rect(8.5, 9.4, 10.5, 12.6), "W"),
                 (circle(8, 5.6, 1.5), "W")])


def v_tank():  # танк: широкие гусеницы, крупная круглая башня, длинный ствол за нос корпуса
    return Icon([(_tracks(4.4, 1.6, 2.0, 15.4), "S"), (rect(4.2, 2.6, 11.8, 15.0), "B"),
                 (circle(8, 10.0, 3.6), "W"), (rect(7.25, 0.2, 8.75, 7.6), "W")])


def v_aa():  # ЗСУ: гусеницы, башня со спаренными стволами и тарелкой радара сзади
    return Icon([(_tracks(4.5, 2.3), "S"), (_wedge_hull(4.3, 11.7, 2.0, 15.2), "B"),
                 (rrect(5.3, 6.4, 10.7, 10.8, 1.2), "W"), (rect(5.5, 0.6, 6.9, 7.0), "W"),
                 (rect(9.1, 0.6, 10.5, 7.0), "W"), (circle(8, 13.0, 1.7), "W")])


def v_motorbike():  # мотоцикл: узкий корпус, руль поперёк
    return Icon([(rect(4.0, 3.9, 12.0, 5.3), "S"), (rrect(6.6, 1.2, 9.4, 14.8, 1.3), "B"),
                 (rect(7.3, 7.0, 8.7, 11.0), "W")])


def _rotor(cx, cy, r, w=1.25):
    d = r / math.sqrt(2)
    return union(line(cx - d, cy - d, cx + d, cy + d, w), line(cx + d, cy - d, cx - d, cy + d, w))


def v_heli_transport():  # транспортный вертолёт: толстый фюзеляж, хвостовая балка, винт крестом
    body = union(ellipse(8, 6.8, 3.4, 5.4), rect(7.25, 10.0, 8.75, 15.2), rect(5.4, 13.4, 10.6, 14.8))
    return Icon([(body, "B"), (_rotor(8, 6.6, 7.4, 0.95), "W"), (circle(8, 6.6, 1.3), "B")])


def v_heli_attack():  # ударный вертолёт: узкий фюзеляж, крылышки с блоками, винт крестом
    body = union(ellipse(8, 6.4, 1.8, 5.0), rect(7.35, 10.0, 8.65, 15.2), rect(5.6, 13.6, 10.4, 14.8),
                 rect(3.6, 7.4, 12.4, 8.9))
    pods = union(rect(3.0, 6.6, 4.6, 9.8), rect(11.4, 6.6, 13.0, 9.8))
    return Icon([(body, "B"), (pods, "S"), (_rotor(8, 6.4, 7.2, 0.85), "W"), (circle(8, 6.4, 1.1), "B")])


def v_drone():  # дрон: квадрокоптер сверху — рама крестом, четыре винта
    frame = union(line(3.6, 3.6, 12.4, 12.4, 1.8), line(12.4, 3.6, 3.6, 12.4, 1.8), rrect(5.8, 5.8, 10.2, 10.2, 1.2))
    rotors = union(*[ring(cx, cy, 1.1, 2.9) for cx in (3.6, 12.4) for cy in (3.6, 12.4)])
    return Icon([(frame, "B"), (rotors, "B"), (circle(8, 8, 1.2), "W")])


# ================================================================ пехота и расчёты (сбоку)

def m_infantry():  # пехота: голова в каске и плечи (бюст бойца)
    helmet = lambda x, y: ((x - 8) / 4.4) ** 2 + ((y - 5.4) / 4.4) ** 2 <= 1 and y <= 5.6
    head = union(helmet, rrect(3.2, 4.8, 12.8, 6.2, 0.6), rrect(5.2, 5.6, 10.8, 9.4, 1.6))
    shoulders = rrect(1.8, 10.0, 14.2, 17.5, 4.0)
    return Icon([(head, "B"), (minus(shoulders, rect(0, 15.4, 16, 18)), "B"), (rect(5.8, 6.6, 10.2, 7.6), "W")])


def m_mg():  # пулемёт на сошках с коробом
    gun = union(poly((0.8, 5.8), (3.8, 6.2), (3.8, 8.8), (0.8, 10.2)), rect(3.6, 5.6, 10.8, 8.8),
                rect(10.6, 6.4, 15.4, 7.9), line(12.6, 7.6, 10.6, 14.4, 1.5), line(12.6, 7.6, 14.8, 14.4, 1.5))
    return Icon([(gun, "B"), (rect(5.0, 8.8, 8.8, 12.4), "W")])


def m_marksman():  # винтовка с оптикой
    rifle = union(poly((0.6, 7.6), (3.8, 7.9), (3.8, 10.2), (0.6, 11.6)), rect(3.6, 7.6, 10.6, 9.8),
                  rect(10.4, 8.1, 15.4, 9.2), rect(6.8, 9.8, 8.6, 12.6), poly((4.2, 9.8), (5.8, 9.8), (5.2, 12.4), (3.8, 12.4)),
                  rect(5.6, 6.0, 6.6, 7.8), rect(8.6, 6.0, 9.6, 7.8))
    scope = union(rrect(4.0, 3.6, 11.2, 6.2, 1.0), rect(10.4, 3.0, 12.0, 6.8))
    return Icon([(rifle, "B"), (scope, "W")])


def m_lat():  # лёгкий гранатомёт: прямая труба, откидной прицел, рукоять
    tube = union(rect(1.4, 6.0, 15.0, 9.6), poly((0.4, 5.4), (1.6, 6.0), (1.6, 9.6), (0.4, 10.2)),
                 rect(9.0, 3.8, 10.6, 6.0), rect(5.4, 9.6, 7.0, 12.8))
    return Icon([(tube, "B"), (rect(12.0, 6.0, 12.9, 9.6), "W")])


def m_hat():  # тяжёлый гранатомёт: РПГ наискось с крупной боевой частью
    rpg = union(rect(1.8, 7.3, 9.6, 9.3), poly((0.2, 6.2), (1.9, 7.3), (1.9, 9.3), (0.2, 10.4)),
                rect(4.0, 9.3, 5.6, 12.2), rect(6.8, 9.3, 8.2, 11.4), rect(4.8, 5.4, 7.8, 7.4))
    head = poly((9.4, 7.6), (10.8, 5.0), (13.2, 5.4), (15.9, 8.3), (13.2, 11.2), (10.8, 11.6), (9.4, 9.0))
    return Icon([(rot(rpg, 8, 8.3, -32), "B"), (rot(head, 8, 8.3, -32), "W")])


def m_hmg():  # крупнокалиберный пулемёт на треноге
    gun = union(rect(2.4, 3.6, 10.4, 7.0), rect(10.2, 4.2, 15.7, 6.4), rect(0.4, 4.0, 2.6, 6.6),
                rect(6.4, 7.0, 8.0, 10.4), line(7.2, 9.6, 1.6, 15.2, 1.8), line(7.2, 9.6, 12.8, 15.2, 1.8),
                rect(6.4, 9.6, 8.0, 15.2))
    return Icon([(gun, "B"), (rect(3.4, 7.0, 6.0, 9.4), "W")])


def m_atgm():  # ПТРК на треноге («Эмплейсмент ПТ»): толстая пусковая труба, блок наведения сверху
    tube = union(rect(0.8, 4.4, 15.2, 8.0), rect(0.2, 3.9, 2.4, 8.5), rect(13.4, 3.9, 15.6, 8.5),
                 rect(6.6, 2.4, 11.0, 4.4), rect(6.6, 8.0, 8.2, 11.0), line(7.4, 10.4, 2.0, 15.2, 1.8),
                 line(7.4, 10.4, 12.8, 15.2, 1.8), rect(6.6, 10.4, 8.2, 15.2))
    return Icon([(tube, "B"), (rect(3.6, 5.4, 6.0, 7.0), "W")])


def m_mortar():  # миномёт: труба под углом на плите, двунога
    return Icon([(W.mortar(), "B")])


def m_fire_mission():  # огневая задача миномёту: перекрестье прицела с точкой разрыва
    ret = union(ring(8, 8, 4.6, 6.4), rect(7.2, 0.6, 8.8, 4.4), rect(7.2, 11.6, 8.8, 15.4),
                rect(0.6, 7.2, 4.4, 8.8), rect(11.6, 7.2, 15.4, 8.8))
    return Icon([(ret, "B"), (circle(8, 8, 2.2), "W")])


def m_mine():  # противотанковая мина сбоку: низкий купол на грунте, взрыватель сверху
    dome = lambda x, y: ((x - 8) / 7.0) ** 2 + ((y - 11.4) / 5.0) ** 2 <= 1 and y <= 11.4
    fuse = union(rect(6.2, 4.4, 9.8, 6.8), rect(7.2, 3.2, 8.8, 4.6))
    return Icon([(dome, "B"), (fuse, "B"), (rrect(0.6, 11.0, 15.4, 14.6, 0.8), "B"), (rect(2.6, 12.2, 13.4, 13.4), "W")])


# ================================================================ постройки и метки

def s_fob():  # ФОБ: рация с антенной и волнами связи
    body = rrect(2.0, 7.0, 14.0, 15.0, 1.0)
    ant = union(line(10.8, 7.2, 13.2, 1.4, 1.6), arc(13.2, 1.6, 1.8, 3.2, 200, 290))
    return Icon([(body, "B"), (ant, "B"), (rect(3.8, 9.0, 8.6, 10.4), "W"), (rect(3.8, 11.6, 8.6, 13.0), "W"),
                 (circle(11.4, 11.0, 1.6), "W")])


def s_hab():  # спавн-укрытие (HAB): купол из мешков со входом
    dome = lambda x, y: ((x - 8) / 7.2) ** 2 + ((y - 14.6) / 11.0) ** 2 <= 1 and y <= 14.6
    return Icon([(dome, "B"), (rect(1.0, 13.4, 15.0, 15.2), "B"), (rrect(6.2, 9.0, 9.8, 15.2, 1.4), "D"),
                 (rect(3.0, 6.4, 13.0, 7.4), "W")])


def s_ammo():  # боеприпасы: ящик, в нём три патрона
    box = rrect(1.2, 4.6, 14.8, 15.0, 1.0)
    rounds = union(*[bullet(x, 6.2, x + 2.4, 13.4) for x in (3.2, 6.8, 10.4)])
    return Icon([(box, "B"), (rounds, "W")])


def _wrench_shape(scale=1.0):
    return rot(union(line(3.2, 12.8, 9.6, 6.4, 2.8 * scale),
                     minus(circle(11.0, 5.0, 3.9), circle(12.5, 3.5, 2.1), rot(rect(11.8, 1.0, 13.4, 5.6), 12.5, 3.5, 45))),
               8, 8, 0)


def s_repair():  # ремонт: гаечный ключ
    return Icon([(_wrench_shape(), "B"), (circle(4.0, 12.0, 0.9), "W")])


def s_flag():  # захват: флаг на древке
    cloth = poly((4.4, 1.4), (8.0, 0.9), (11.4, 2.1), (15.0, 1.4), (15.0, 8.6), (11.4, 9.4), (8.0, 8.1), (4.4, 8.9))
    return Icon([(rect(2.4, 0.8, 4.4, 15.4), "B"), (cloth, "B"), (rect(1.2, 14.0, 6.6, 15.4), "B"),
                 (rect(5.6, 3.4, 13.6, 4.4), "W")])


def s_rally():  # ралли: вымпел на древке, у основания — круг сбора
    gather = minus(ellipse(8, 13.6, 7.0, 2.2), ellipse(8, 13.6, 4.4, 0.9))
    return Icon([(gather, "B"), (rect(7.1, 0.8, 8.9, 13.8), "B"), (poly((8.9, 0.8), (15.2, 3.9), (8.9, 7.0)), "B")])


def s_arrow():  # направление движения врага
    return Icon([(poly((8, 0.8), (14.8, 8.4), (10.4, 8.4), (10.4, 15.2), (5.6, 15.2), (5.6, 8.4), (1.2, 8.4)), "B")])


def s_pointer():  # стрелка игрока/метки движения: наконечник с вырезом
    return Icon([(poly((8, 0.8), (14.4, 15.0), (8, 11.4), (1.6, 15.0)), "B")])


def s_disc():
    return Icon([(circle(8, 8, 6.4), "B")])


def s_diamond():  # точка врага (раскрыт разведкой) — ромб вместо круга своих
    return Icon([(lambda x, y: abs(x - 8) + abs(y - 8) <= 7.4, "B")])


# ================================================================ приказы, пинги, спавны (один цвет)

def o_move():  # двигаться: булавка с точкой
    pin = union(circle(8, 6.0, 5.4), poly((3.4, 8.4), (12.6, 8.4), (8, 15.4)))
    return Icon([(pin, "B"), (circle(8, 6.0, 2.1), "D")])


def o_attack():  # атаковать: перекрестье прицела
    marks = union(ring(8, 8, 4.4, 6.6), rect(7.1, 0.6, 8.9, 5.0), rect(7.1, 11.0, 8.9, 15.4),
                  rect(0.6, 7.1, 5.0, 8.9), rect(11.0, 7.1, 15.4, 8.9))
    return Icon([(marks, "B"), (circle(8, 8, 1.7), "B")])


def o_defend():  # оборонять: щит
    shield = poly((8, 0.8), (14.6, 3.2), (13.8, 9.6), (8, 15.4), (2.2, 9.6), (1.4, 3.2))
    inner = poly((8, 3.6), (11.8, 5.0), (11.2, 9.0), (8, 12.4))
    return Icon([(shield, "B"), (inner, "S")])


def o_build():  # строить: молоток наискось
    hammer = union(rect(2.0, 2.4, 12.2, 6.6), rect(11.6, 3.4, 14.6, 5.6), rect(6.0, 6.4, 8.8, 15.2))
    return Icon([(rot(hammer, 8, 8, -30), "B")])


def o_eye():  # пинг «смотри сюда»: глаз
    lens = poly((0.8, 8), (4, 4.4), (8, 3.2), (12, 4.4), (15.2, 8), (12, 11.6), (8, 12.8), (4, 11.6))
    return Icon([(lens, "B"), (circle(8, 8, 3.4), "D"), (circle(8, 8, 2.0), "B"), (circle(9.0, 7.0, 0.7), "W")])


def o_art_request():  # запрос арты: перекрестье с разрывом в центре
    burst = []
    for i in range(12):
        a = math.pi * 2 * i / 12
        rr = 3.8 if i % 2 == 0 else 1.9
        burst.append((8 + rr * math.cos(a), 8 + rr * math.sin(a)))
    marks = union(ring(8, 8, 5.4, 7.0), rect(7.2, 0.4, 8.8, 3.2), rect(7.2, 12.8, 8.8, 15.6),
                  rect(0.4, 7.2, 3.2, 8.8), rect(12.8, 7.2, 15.6, 8.8))
    return Icon([(marks, "B"), (poly(*burst), "W")])


def o_supply_request():  # запрос снабжения: ящик с восклицательным знаком
    return Icon([(rrect(1.4, 3.0, 14.6, 14.6, 1.2), "B"), (rect(7.1, 5.0, 8.9, 10.2), "D"),
                 (rect(7.1, 11.4, 8.9, 13.0), "D")])


def o_uav_request():  # запрос разведки (UAV): квадрокоптер в кольце
    frame = union(line(5.0, 5.0, 11.0, 11.0, 1.4), line(11.0, 5.0, 5.0, 11.0, 1.4), circle(8, 8, 1.8))
    rotors = union(*[circle(cx, cy, 1.5) for cx in (5.0, 11.0) for cy in (5.0, 11.0)])
    return Icon([(ring(8, 8, 6.0, 7.6), "B"), (union(frame, rotors), "W")])


def o_cas_request():  # запрос авиаудара (CAS): самолёт сверху в кольце
    jet = union(poly((8, 2.6), (9.0, 5.0), (9.0, 12.4), (7.0, 12.4), (7.0, 5.0)),
                poly((3.0, 9.2), (8, 6.4), (13.0, 9.2), (13.0, 10.2), (3.0, 10.2)),
                poly((5.6, 13.4), (8, 11.6), (10.4, 13.4), (10.4, 14.0), (5.6, 14.0)))
    return Icon([(ring(8, 8, 6.0, 7.6), "B"), (jet, "W")])


def o_rhombus():  # ромб отряда (номер пишет код поверх): тёмная середина, ободок цвета
    outer = poly((8, 0.4), (15.6, 8), (8, 15.6), (0.4, 8))
    inner = poly((8, 2.6), (13.4, 8), (8, 13.4), (2.6, 8))
    return Icon([(outer, "B"), (inner, DARK_PLATE)])


def o_medic():  # раненый: белый круг с красным крестом
    return Icon([(circle(8, 8, 6.8), "W"), (union(rect(6.5, 3.2, 9.5, 12.8), rect(3.2, 6.5, 12.8, 9.5)), (214, 40, 40))])


def _plate(symbol, body):
    """Плашка спавна/постройки: скруглённый квадрат цвета, символ — белым (на светлой плашке — тёмным)."""
    sym_role = DARK_PLATE if sum(body) > 560 else "W"
    return Icon([(rrect(0.9, 0.9, 15.1, 15.1, 3.0), body), (symbol, sym_role)])


def sym_fob():  # палатка с мачтой связи
    tent = minus(poly((8, 6.0), (13.6, 13.4), (2.4, 13.4)), poly((8, 9.6), (9.8, 13.5), (6.2, 13.5)))
    mast = rect(7.25, 2.4, 8.75, 6.4)
    waves = union(arc(8, 3.4, 1.9, 3.1, -45, 45), arc(8, 3.4, 1.9, 3.1, 135, 225))
    return union(tent, mast, waves)


def sym_rally():  # вымпел
    return union(rect(5.0, 2.6, 6.6, 13.4), poly((6.6, 2.6), (12.8, 5.4), (6.6, 8.2)), rect(3.4, 12.2, 9.0, 13.4))


def sym_main():  # главная база: башня с зубцами и воротами
    tower = union(rect(3.2, 5.6, 12.8, 13.4), rect(3.2, 3.0, 5.2, 5.8), rect(7.0, 3.0, 9.0, 5.8), rect(10.8, 3.0, 12.8, 5.8))
    return minus(tower, rrect(6.6, 8.8, 9.4, 13.6, 1.3))


def sym_station():  # станция техники: ключ
    return rot(union(line(4.0, 12.0, 9.2, 6.8, 2.2), minus(circle(10.4, 5.6, 3.1), circle(11.6, 4.4, 1.6))), 8, 8, 0)


# ================================================================ состав

SETS = {  # база -> фигура; файлы <база>_g/_r/_y
    # техника (VehicleCategory.iconBase) и метки врага/команды
    "light_veh": v_light, "transport": v_transport, "logistic": v_logistic, "apc": v_apc, "ifv": v_ifv,
    "tracked_ifv": v_tracked, "tank": v_tank, "aaa": v_aa, "motorbike": v_motorbike,
    "transport_helo": v_heli_transport, "attack_helo": v_heli_attack, "drone": v_drone,
    # пехота и расчёты
    "infantry": m_infantry, "mg": m_mg, "marksman": m_marksman, "lat": m_lat, "hat": m_hat, "hmg": m_hmg,
    "atgm": m_atgm, "mortar": m_mortar, "mine": m_mine, "fire_mission": m_fire_mission,
    # постройки, запросы, направления
    "fob": s_fob, "hab": s_hab, "ammo": s_ammo, "repair": s_repair, "pickup": s_flag, "rally": s_rally,
    "arrow": s_arrow, "player_self": s_pointer, "player_circle": s_disc,
}

SINGLES = {  # имя файла -> (фигура, цвет корпуса, цвет ободка)
    "player_self": (s_pointer, (255, 255, 255), RIM_DARK),       # белая — наконечник маршрутов (красится)
    "player_circle": (s_disc, (255, 255, 255), RIM_DARK),        # белый кружок бойца (красится цветом)
    "circle": (s_disc, (255, 255, 255), RIM_DARK),               # запасной значок метки
    "player_diamond": (s_diamond, (255, 255, 255), RIM_DARK),    # белый ромб врага (красится цветом)
    "medic_plus": (o_medic, None, RIM_DARK),
    "squad_rhombus": (o_rhombus, ORDER_MOVE, RIM_DARK),
    "artillery_request_marker": (o_art_request, SIDES["_y"][0], SIDES["_y"][1]),
    "supply_request_marker": (o_supply_request, SIDES["_y"][0], SIDES["_y"][1]),
    "uav_request_marker": (o_uav_request, SIDES["_y"][0], SIDES["_y"][1]),
    "cas_request_marker": (o_cas_request, SIDES["_y"][0], SIDES["_y"][1]),
    "marker_move": (o_move, ORDER_MOVE, RIM_DARK),
    "marker_attack": (o_attack, ORDER_ATTACK, RIM_DARK),
    "marker_defend": (o_defend, ORDER_DEFEND, RIM_DARK),
    "marker_build": (o_build, ORDER_BUILD, RIM_DARK),
    "ping_eye": (o_eye, ORDER_MOVE, RIM_DARK),
}
for _team, _col in (("bravo", ORDER_BRAVO), ("charlie", ORDER_CHARLIE)):
    for _kind, _fn in (("move", o_move), ("attack", o_attack), ("defend", o_defend), ("build", o_build)):
        SINGLES[f"marker_{_kind}_{_team}"] = (_fn, _col, RIM_DARK)
    SINGLES[f"ping_eye_{_team}"] = (o_eye, _col, RIM_DARK)

PLATES = {  # плашки спавнов и построек на карте: имя -> (символ, цвет плашки)
    "hub_icon": (sym_fob, TEAM_BLUE), "hub_icon_selected": (sym_fob, ACCENT),
    "rally_icon": (sym_rally, SQUAD_GREEN), "rally_icon_selected": (sym_rally, ACCENT),
    "main_base": (sym_main, DARK_PLATE), "main_base_selected": (sym_main, ACCENT),
    "vehicle_station": (sym_station, TEAM_BLUE),
}


# ================================================================ формы из масок (tools/icon_src)

SRC = os.path.join(HERE, "icon_src")


def _read_pgm(path):
    """Маска tools/slice_icon_sheet.py: P5, значения 0 / 85 / 170 / 255 -> 0 пусто, 1 корпус, 2 тёмная, 3 белая."""
    with open(path, "rb") as f:
        data = f.read()
    parts = data.split(b"\n", 3)
    w, h = (int(v) for v in parts[1].split())
    px = parts[3]
    return w, h, [[(px[y * w + x] + 42) // 85 for x in range(w)] for y in range(h)]


def _mask_pred(mask, w, h, values):
    def f(x, y):
        i, j = int(x / 16.0 * w), int(y / 16.0 * h)
        return 0 <= i < w and 0 <= j < h and mask[j][i] in values
    return f


def mask_file(fn):
    """Маска формы для функции фигуры: tools/icon_src/<имя функции>.pgm (нарезка листа генератора картинок)."""
    p = os.path.join(SRC, fn.__name__ + ".pgm")
    return p if os.path.isfile(p) else None


ORDER_SHAPES = {"o_move", "o_attack", "o_defend", "o_build", "o_eye"}


def shape_icon(fn):
    """Значок фигуры: из маски, если она есть (форма нарисована по листу), иначе процедурный."""
    p = mask_file(fn)
    if p is None:
        ic = fn()
    else:
        w, h, m = _read_pgm(p)
        ic = Icon([(_mask_pred(m, w, h, (1, 2, 3)), "B"), (_mask_pred(m, w, h, (2,)), "D"),
                   (_mask_pred(m, w, h, (3,)), "W")])
    if fn.__name__ in ORDER_SHAPES:
        ic.rim = ORDER_RIM
    return ic


def shape_symbol(fn):
    """Символ плашки: из маски (всё непустое), иначе процедурный."""
    p = mask_file(fn)
    if p is None:
        return fn()
    w, h, m = _read_pgm(p)
    return _mask_pred(m, w, h, (1, 3))


def outputs():
    """Все файлы генератора: имя -> (Icon, корпус, ободок)."""
    res = {}
    cache = {}
    for base, fn in SETS.items():
        ic = cache.setdefault(fn, shape_icon(fn))
        for suf, (body, rimc) in SIDES.items():
            res[base + suf] = (ic, body, rimc)
    for name, (fn, body, rimc) in SINGLES.items():
        ic = cache.setdefault(fn, shape_icon(fn))
        res[name] = (ic, body or (255, 255, 255), rimc)
    for name, (sym, body) in PLATES.items():
        res[name] = (_plate(shape_symbol(sym), body), body, RIM_DARK)
    return res


ROLES = os.path.join(OUT, "roles")
# какие файлы перекрашивает клиент: цель -> слот палитры (TeamPalette): свои / враг / команда / отряд
SINGLE_SLOTS = {"artillery_request_marker": "command", "supply_request_marker": "command"}
PLATE_SLOTS = {"hub_icon": "friendly", "vehicle_station": "friendly", "rally_icon": "squad"}
SIDE_SLOTS = {"_g": "friendly", "_r": "enemy", "_y": "command"}


def role_outputs():
    """Карты ролей и индекс для MapIconRecolor: (файлы роли {имя: Icon}, строки индекса)."""
    files, lines = {}, []
    cache = {}
    for base, fn in SETS.items():
        ic = cache.setdefault(fn, shape_icon(fn))
        files[base] = ic
        files[base + "_x"] = enemy_diamond(ic)
        for suf, slot in SIDE_SLOTS.items():
            lines.append(f"{base}{suf} {slot} {base}" + (f" {base}_x" if suf == "_r" else ""))
    for name, slot in SINGLE_SLOTS.items():
        fn = SINGLES[name][0]
        files[name] = cache.setdefault(fn, shape_icon(fn))
        lines.append(f"{name} {slot} {name}")
    for name, slot in PLATE_SLOTS.items():
        sym = PLATES[name][0]
        files[name] = Icon([(rrect(0.9, 0.9, 15.1, 15.1, 3.0), "B"), (shape_symbol(sym), "W")])
        lines.append(f"{name} plate_{slot} {name}")
    return files, lines


def write_roles():
    os.makedirs(ROLES, exist_ok=True)
    files, lines = role_outputs()
    for name, ic in sorted(files.items()):
        K.write_png(os.path.join(ROLES, name + ".png"), SIZE, SIZE, ic.render_roles())
    with open(os.path.join(ROLES, "index.txt"), "w", encoding="utf-8", newline="\n") as f:
        f.write("# generate_map_icons.py: <файл значка> <слот палитры> <карта ролей> [карта ролей с формой врага]\n")
        f.write("\n".join(lines) + "\n")
    extra = sorted(f for f in os.listdir(ROLES) if f.endswith(".png") and f[:-4] not in files)
    for f in extra:
        os.remove(os.path.join(ROLES, f))
    print(f"OK map_icons/roles: {len(files)} карт ролей, {len(lines)} перекрашиваемых значков")


def recolor(role_px, body, white_symbol_dark=False):
    """Та же перекраска, что у клиента (MapIconRecolor.compose): для превью и проверки."""
    rim = tuple(int(round(c * 0.16)) for c in body)
    wcol = DARK_PLATE if white_symbol_dark else (255, 255, 255)
    out = []
    for row in role_px:
        o = []
        for (cb, cw, cr, a) in row:
            if a == 0:
                o.append((0, 0, 0, 0))
                continue
            px = tuple(min(255, int(round(body[i] * cb / 255 + wcol[i] * cw / 255 + rim[i] * cr / 255))) for i in range(3))
            o.append(px + (a,))
        out.append(o)
    return out


def main():
    os.makedirs(OUT, exist_ok=True)
    write_roles()
    res = outputs()
    for name, (ic, body, rimc) in sorted(res.items()):
        px = ic.render(body, rimc)
        filled = sum(1 for row in px for p in row if p[3] >= 128)
        assert SIZE * SIZE // 14 < filled < SIZE * SIZE * 31 // 32, f"{name}: {filled} px"
        K.write_png(os.path.join(OUT, name + ".png"), SIZE, SIZE, px)
    print(f"OK map_icons: {len(res)} x {SIZE}x{SIZE} -> {os.path.relpath(OUT, BASE)}")
    extra = sorted(f[:-4] for f in os.listdir(OUT) if f.endswith(".png") and f[:-4] not in res)
    if extra:
        if "--prune" in sys.argv:
            for f in extra:
                os.remove(os.path.join(OUT, f + ".png"))
            print("удалены (не делает генератор, кодом не используются):", " ".join(extra))
        else:
            print("в папке есть файлы не от генератора (--prune удалит):", " ".join(extra))


if __name__ == "__main__":
    main()
