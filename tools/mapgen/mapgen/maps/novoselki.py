"""«Новосёлки» — маленький райцентр: сетка улиц, кирпичные трёхэтажки с подъездами и квартирами, площадь с
памятником и райисполкомом, школа со стадионом, почта, дом культуры, больница с котельной, автостанция с
заправкой, рынок, микрорайон четырёхэтажек. На окраинах — частный сектор, гаражи у моста через речку на западе,
нефтебаза, лесопилка, автобаза, консервный завод, церковь с кладбищем на бугре. Почти весь бой — в зданиях и на
улицах; технике — окраины и объезды. Поле боя 1536x1536 с центром в (0, 0), мир до ±832.

Синие — с запада (за речкой), красные — с востока. Концепт был «север — юг»; повёрнут: генератор и mapcfg
ставят синих на запад.
"""

from __future__ import annotations

import math

import numpy as np

from .. import buildings as B
from .. import steppe as S
from .. import town as T
from ..layout import Builder
from ..themes import TOWN_EE
from ..world import MAIN, SPECIAL

ID = "novoselki"
THEME = TOWN_EE
EXT = 832
PLAY = 1536
SEED = 20261211

NAMES = {
    "en_us": "Novoselki",
    "ru_ru": "Новосёлки",
    "uk_ua": "Новосілки",
}
DESCRIPTION = ("Маленький райцентр: сетка улиц, кирпичные трёхэтажки с подъездами и квартирами, площадь с "
               "памятником, школа, больница, дом культуры, рынок и автостанция. Частный сектор и гаражи на "
               "окраинах, мост через речку на западе, нефтебаза, лесопилка и консервный завод.")

# Сеть точек как в Squad: 5 «слоёв» от базы к базе (запад -> восток), в каждом 3 места (север / центр / юг).
POINTS = [
    # слой 1 — окраина у синей базы, за речкой
    ("Нефтебаза", -470, -330, 46),
    ("Гаражи у моста", -440, 30, 44),
    ("Лесопилка", -460, 350, 46),
    # слой 2 — западные кварталы
    ("Школа", -200, -165, 44),
    ("Почта", -205, 60, 42),
    ("Стадион", -215, 320, 48),
    # слой 3 — центр
    ("Пятиэтажки", 5, -320, 46),
    ("Площадь", 0, 0, 44),
    ("Рынок", 10, 300, 44),
    # слой 4 — восточные кварталы
    ("Церковь", 235, -330, 44),
    ("Дом культуры", 215, -45, 42),
    ("Больница", 225, 215, 46),
    # слой 5 — окраина у красной базы
    ("Автобаза", 470, -340, 48),
    ("Автостанция", 460, 15, 46),
    ("Консервный завод", 470, 335, 50),
]
LANES = {
    "Центр": ["Гаражи у моста", "Почта", "Площадь", "Дом культуры", "Автостанция"],
    "Север": ["Нефтебаза", "Школа", "Пятиэтажки", "Церковь", "Автобаза"],
    "Юг": ["Лесопилка", "Стадион", "Рынок", "Больница", "Консервный завод"],
    "Райцентр": ["Гаражи у моста", "Школа", "Площадь", "Больница", "Автостанция"],
}
MAINS = {"BLUE": (-660, 0, 70), "RED": (660, 0, 70)}
MICRO = {"points": ["Школа", "Площадь", "Больница"], "BLUE": (-520, -150, 66), "RED": (530, 175, 66)}
WARMUP = {"point": "Площадь", "BLUE": (-285, 150, 30), "RED": (300, -150, 30), "size": 1000}

# речка с севера на юг западнее города
RIVER = [(-330, -900), (-360, -650), (-330, -420), (-370, -200), (-345, 30), (-375, 230), (-340, 450),
         (-370, 650), (-350, 900)]
GRID_X = (-200, -100, 0, 100, 200)  # улицы с севера на юг
GRID_Z = (-220, -110, 0, 110, 220)  # улицы с запада на восток


def build(b: Builder):
    p = b.p
    r = b.rng
    th = p.theme
    b.base_terrain(bumps=[
        (235, -330, 90, 9.0),  # церковный бугор
        (-560, -500, 170, 8.0), (560, 520, 160, 7.0), (-560, 520, 150, 6.0), (560, -560, 150, 7.0),
        (380, 120, 120, 4.0), (-120, 520, 130, 4.0), (100, -560, 140, 5.0),
    ])
    # невысокий увал между городом и речкой (берег)
    b.ridge([(-290, -600), (-280, -300), (-275, 0), (-285, 300), (-290, 600)], 70, 4.0)
    b.ravine([(420, 200), (360, 260), (320, 300)], 16, 4.0)
    b.ravine([(-500, 180), (-430, 200), (-380, 210)], 16, 4.0)
    b.river(RIVER, width=20, depth=4)
    b.pond(380, -180, 14)
    # базы
    for team, (x, z, rr) in MAINS.items():
        b.flat_circle(x, z, rr + 10, zone=MAIN, blend=40)
    for key in ("BLUE", "RED"):
        x, z, rr = MICRO[key]
        b.flat_circle(x, z, rr, zone=MAIN, blend=20)
        x, z, rr = WARMUP[key]
        b.flat_circle(x, z, rr, zone=MAIN, blend=20)
    # город — ровная площадка без резких перепадов
    b.flat_circle(0, 0, 16, zone=SPECIAL, blend=30)  # площадь
    b.flat_circle(235, -335, 26, zone=SPECIAL, blend=16)  # верх бугра с церковью

    # ---------- дороги ----------
    # от ворот синей базы до моста — прямо: выехал из ворот, и ты на мосту
    main = b.road("main", [(-840, 0), (-660, 0), (-560, 0), (-440, 0), (-360, 0), (-260, 0), (-200, 0), (0, 0),
                           (200, 0), (300, 5), (400, 10), (460, 0), (560, -5), (660, 0), (840, 0)], 7, "main",
                  bridge="arch")
    ave = b.road("ave", [(0, -840), (0, -560), (0, -400), (0, -220), (0, 0), (0, 220), (0, 400), (0, 560),
                         (0, 840)], 7, "main")
    streets = {}
    for x in GRID_X:
        if x == 0:
            continue
        streets[f"sx{x}"] = b.road(f"sx{x}", [(x, -260), (x, -110), (x, 0), (x, 110), (x, 260)], 5, "secondary",
                                   smooth=4)
    for z in GRID_Z:
        if z == 0:
            continue
        streets[f"sz{z}"] = b.road(f"sz{z}", [(-250, z), (-100, z), (0, z), (100, z), (250, z)], 5, "secondary",
                                   smooth=4)
    # окраинные дороги
    n1 = b.road("n1", [(-600, -60), (-540, -200), (-470, -300), (-380, -330), (-300, -300), (-200, -260)], 5,
                "secondary", bridge="truss")
    n2 = b.road("n2", [(200, -260), (240, -300), (330, -330), (420, -340), (470, -340), (560, -220), (640, -40)],
                5, "secondary")
    s1 = b.road("s1", [(-600, 60), (-540, 200), (-470, 320), (-380, 340), (-260, 330), (-200, 260)], 5, "dirt",
                bridge="truss")
    s2 = b.road("s2", [(200, 260), (230, 300), (330, 330), (470, 330), (560, 220), (640, 40)], 5, "secondary")
    q1 = b.road("q1", [(0, -400), (120, -420), (240, -380), (240, -340)], 4, "dirt")
    q2 = b.road("q2", [(0, 400), (-120, 380), (-200, 340)], 4, "dirt")
    q3 = b.road("q3", [(250, 110), (380, 110), (460, 60)], 4, "dirt")
    q4 = b.road("q4", [(-250, -110), (-330, -140), (-420, -200)], 4, "dirt")

    # ---------- базы ----------
    from ..bases import dress_mains
    dress_mains(b, MAINS, MICRO, WARMUP)

    # ---------- особые здания по точкам ----------
    # Нефтебаза: баки, насосная, заправочный навес, гаражи
    b.struct_centered(T.oil_tanks(p.pal, r, 3), -470, -350, rot=0, name="нефтебаза")
    b.struct_centered(T.oil_tanks(p.pal, r, 2), -500, -300, rot=0, name="нефтебаза 2")
    b.struct_centered(T.canopy(p.pal, r, 14, 8, kind="fuel"), -425, -305, rot=0, name="наливной навес")
    b.struct_centered(B.public(p.pal, r, th, "office", 12, 8, 1), -430, -360, rot=1, name="контора нефтебазы")
    b.struct_centered(B.garages(p.pal, r, 4), -520, -360, rot=1, name="гаражи нефтебазы")
    # Гаражи у моста: ряды гаражей, шиномонтаж, магазин у моста
    for k, (x, z, rot) in enumerate(((-450, 5, 0), (-450, 30, 2), (-450, 58, 0), (-410, 70, 1))):
        b.struct_centered(B.garages(p.pal, r, 7), x, z, rot=rot, name="гаражи у моста")
    b.struct_centered(B.public(p.pal, r, th, "shop", 12, 9, 1), -405, -20, rot=2, name="магазин у моста")
    b.struct_centered(B.barn(p.pal, r, 18, 9), -490, 35, rot=1, name="шиномонтаж")
    # Лесопилка
    b.struct_centered(T.sawmill(p.pal, r), -460, 345, rot=0, name="лесопилка")
    b.struct_centered(B.barn(p.pal, r, 22, 10), -430, 385, rot=0, name="склад досок")
    b.struct_centered(S.field_camp(p.pal, r), -500, 380, rot=1, name="бытовки лесопилки")
    # Школа: школа, двор, спортплощадка
    b.struct_centered(B.public(p.pal, r, th, "school", 34, 13, 2, war=0.1), -150, -165, rot=0, name="школа")
    b.struct_centered(B.school_yard(p.pal, r, 24, 14), -150, -140, name="школьный двор")
    b.struct_centered(B.playground(p.pal, r), -60, -150, name="площадка у школы")
    # Почта: почта, магазин, трёхэтажки рядом
    b.struct_centered(B.public(p.pal, r, th, "post", 18, 10, 1), -150, 30, rot=2, name="почта")
    b.struct_centered(B.public(p.pal, r, th, "shop", 14, 10, 1), -60, 30, rot=2, name="универмаг")
    b.struct_centered(B.bus_stop(p.pal, r), -110, 10, rot=2, name="остановка")
    # Стадион
    b.struct_centered(T.stadium(p.pal, r), -210, 325, rot=0, name="стадион")
    b.struct_centered(B.public(p.pal, r, th, "office", 14, 9, 1), -150, 290, rot=3, name="спортзал")
    # Пятиэтажки: микрорайон четырёхэтажек вокруг двора
    for (x, z, rot, e) in ((-40, -345, 0, 3), (55, -345, 0, 2), (-40, -290, 2, 3), (55, -290, 2, 2)):
        b.struct_centered(T.apartments(p.pal, r, th, e, 4, war=0.1), x, z, rot=rot, name="пятиэтажка",
                          search=12)
    b.struct_centered(B.playground(p.pal, r), 5, -318, name="двор микрорайона")
    b.struct_centered(T.boiler_house(p.pal, r), 110, -330, rot=0, name="котельная микрорайона")
    # Площадь: райисполком, памятник, кафе, универсам
    b.struct_centered(B.public(p.pal, r, th, "rayon", 30, 13, 3), -28, -24, rot=0, name="райисполком")
    b.struct_centered(B.monument(p.pal, r), 11, 11, name="памятник", allow=(0, 6, 7, 8), search=8)
    b.struct_centered(B.public(p.pal, r, th, "shop", 16, 10, 1), 22, -22, rot=0, name="универсам")
    b.struct_centered(B.public(p.pal, r, th, "office", 16, 10, 2), -22, 22, rot=2, name="сбербанк")
    b.struct_centered(B.public(p.pal, r, th, "shop", 12, 9, 1), 20, 20, rot=2, name="кафе")
    # Рынок
    b.struct_centered(T.market(p.pal, r, 4, 3), 30, 300, name="рынок")
    b.struct_centered(B.public(p.pal, r, th, "shop", 16, 10, 1), -40, 290, rot=1, name="крытый рынок")
    b.struct_centered(B.garages(p.pal, r, 5), 30, 345, rot=0, name="склады рынка")
    # Церковь на бугре + кладбище
    b.struct_centered(B.church(p.pal, r), 235, -340, rot=0, name="церковь", allow=(0, 6, 7, 8))
    b.struct_centered(B.cemetery(p.pal, r, 26, 20), 280, -370, name="кладбище")
    # Дом культуры
    b.struct_centered(B.club(p.pal, r, th), 215, -45, rot=2, name="дом культуры")
    b.struct_centered(B.public(p.pal, r, th, "shop", 12, 9, 1), 160, -40, rot=0, name="аптека")
    b.struct_centered(B.monument(p.pal, r), 255, -15, name="стела")
    # Больница: корпус в 3 этажа, поликлиника, котельная с трубой, морг
    b.struct_centered(B.public(p.pal, r, th, "hospital", 40, 14, 3, war=0.1), 220, 200, rot=0, name="больница")
    b.struct_centered(B.public(p.pal, r, th, "clinic", 18, 10, 2), 165, 240, rot=1, name="поликлиника")
    b.struct_centered(T.boiler_house(p.pal, r), 280, 245, rot=0, name="котельная больницы")
    b.struct_centered(B.public(p.pal, r, th, "office", 10, 8, 1), 250, 250, rot=2, name="морг")
    # Автобаза
    b.struct_centered(B.barn(p.pal, r, 30, 12), 470, -355, rot=0, name="мастерские автобазы")
    for k in range(2):
        b.struct_centered(B.garages(p.pal, r, 7), 470, -320 + k * 20, rot=2 * k, name="боксы автобазы")
    b.struct_centered(T.canopy(p.pal, r, 14, 8, kind="fuel"), 520, -330, rot=1, name="колонки автобазы")
    b.struct_centered(B.public(p.pal, r, th, "office", 14, 9, 2), 420, -360, rot=1, name="контора автобазы")
    # Автостанция: вокзальчик, навес-платформа, заправка, кафе
    b.struct_centered(B.public(p.pal, r, th, "busstation", 22, 10, 1), 455, -20, rot=0, name="автостанция")
    b.struct_centered(T.canopy(p.pal, r, 24, 9, kind="bus"), 455, 20, rot=0, name="перрон")
    b.struct_centered(T.canopy(p.pal, r, 14, 9, kind="fuel"), 510, 40, rot=0, name="заправка")
    b.struct_centered(B.public(p.pal, r, th, "shop", 10, 8, 1), 410, 40, rot=2, name="кафе у автостанции")
    # Консервный завод
    b.struct_centered(B.brick_factory(p.pal, r), 470, 335, rot=0, name="консервный завод")
    b.struct_centered(B.barn(p.pal, r, 26, 12), 420, 370, rot=1, name="склад завода")
    b.struct_centered(B.water_tower(p.pal, r), 520, 380, name="водокачка завода")

    # ---------- кварталы: трёхэтажки в центре, частный сектор по краям ----------
    taken = {(-150, -165), (-150, 55), (-50, -55), (50, -55), (-50, 55), (50, 55), (150, -55), (150, 165),
             (-150, 165)}
    for bx in (-150, -50, 50, 150):
        for bz in (-165, -55, 55, 165):
            if (bx, bz) in taken:
                continue
            e = r.choice([2, 3])
            for dz in (-22, 22):
                b.struct_centered(T.apartments(p.pal, r, th, e, 3, war=0.1), bx, bz + dz, rot=0 if dz > 0 else 2,
                                  name="трёхэтажка", search=8, quiet=True)
            b.struct_centered(B.garages(p.pal, r, 4), bx + 30, bz, rot=1, name="сараи во дворе", quiet=True,
                              search=8)
    kinds = th["houses"]
    for name in ("sx-200", "sx200", "sz-220", "sz220"):
        rd = streets[name]
        b.plots_along(rd, 0, rd.length, +1, kinds, war=0.1)
        b.plots_along(rd, 0, rd.length, -1, kinds, war=0.1)
    for rd in (n1, n2, s1, s2, q1, q2, q3, q4):
        b.plots_along(rd, 10, rd.length - 10, +1, kinds, density=0.8, war=0.1)
        b.plots_along(rd, 10, rd.length - 10, -1, kinds, density=0.8, war=0.1)
    b.plots_along(main, _arc(main, -300), _arc(main, -215), +1, kinds, war=0.1)
    b.plots_along(main, _arc(main, -300), _arc(main, -215), -1, kinds, war=0.1)
    b.plots_along(main, _arc(main, 260), _arc(main, 400), +1, kinds, war=0.1)
    b.plots_along(main, _arc(main, 260), _arc(main, 400), -1, kinds, war=0.1)
    for rd, z0, z1 in ((ave, -560, -400), (ave, 360, 560)):
        b.plots_along(rd, _arc_z(rd, z0), _arc_z(rd, z1), +1, kinds, density=0.8)
        b.plots_along(rd, _arc_z(rd, z0), _arc_z(rd, z1), -1, kinds, density=0.8)

    # ---------- укрытия на точках ----------
    for (n, x, z, rr) in POINTS:
        b.cover_point(n, x, z, rr, need=340)

    # ---------- поля, сады, лес ----------
    b.field(-640, -460, -520, -330, "wheat[age=7]")
    b.field(-640, 300, -520, 460, "sunflower")
    b.field(540, -520, 660, -380, "plowed")
    b.field(540, 420, 660, 560, "wheat[age=7]", rows_x=False)
    b.field(-200, -620, -60, -480, "potatoes[age=7]")
    b.field(60, 480, 220, 620, "sunflower", rows_x=False)
    b.field(300, -560, 420, -460, "hay")
    b.field(-260, 460, -120, 600, "meadow")
    for rd, a0, a1 in ((main, 0, _arc(main, -560)), (main, _arc(main, 560), main.length),
                       (ave, 0, _arc_z(ave, -600)), (ave, _arc_z(ave, 600), ave.length)):
        b.tree_line(rd, a0, a1, +1, [("poplar", 3), ("birch", 2), ("oak", 1)], spacing=6)
        b.tree_line(rd, a0, a1, -1, [("poplar", 3), ("birch", 2), ("oak", 1)], spacing=7)
    # деревья во дворах и сквер на площади
    b.scatter(-260, -260, 260, 260, 260, [("birch", 3), ("poplar", 2), ("apple", 2), ("oak", 1)])
    b.scatter(-40, -40, 40, 40, 14, [("birch", 2), ("oak", 1)])
    # ивняк вдоль речки
    P = b.river_pts
    for i in range(0, len(P), 14):
        x, z = P[i]
        for side in (-1, 1):
            b.tree_at(x + side * (16 + r.randint(0, 6)), z + r.randint(-4, 4), r.choice(["oak", "birch", "poplar"]))
    grove = [("oak", 3), ("birch", 2), ("poplar", 1)]
    for (x0, z0, x1, z1) in ((-700, -700, -560, -560), (560, 560, 720, 720), (-720, 560, -600, 720),
                             (600, -720, 720, -600), (-300, -760, -120, -640), (120, 640, 320, 760)):
        b.forest(x0, z0, x1, z1, grove, spacing=5, thresh=-0.1)
    E = EXT
    edge = [("oak", 4), ("birch", 3), ("poplar", 1)]
    for (x0, z0, x1, z1) in ((-E, -E, E, -730), (-E, 730, E, E), (-E, -E, -730, E), (730, -E, E, E)):
        b.forest(x0, z0, x1, z1, edge, spacing=4, thresh=-0.6, bushes=0.2)
    # фонари на улицах
    for rd in list(streets.values()) + [main, ave]:
        b.roadside(rd, 0, rd.length, every=26, things=("lamp", "pole"), side=+1)
    _war_props(b)
    b.fix_lilies()


def _arc(road, x):
    """Длина дуги дороги у мировой координаты x (для дорог с запада на восток)."""
    i = int(np.argmin(np.abs(road.P[:, 0] - x)))
    return float(road.arc[i])


def _arc_z(road, z):
    i = int(np.argmin(np.abs(road.P[:, 1] - z)))
    return float(road.arc[i])


def _war_props(b: Builder):
    """Следы боёв: брошенные машины на улицах, мешки и hesco у перекрёстков, у моста и больницы."""
    from .. import deco
    from ..struct import Struct
    p = b.p
    r = b.rng
    spots = [(-120, 4), (40, -6), (130, 5), (-6, 150), (6, -160), (-200, 70), (205, -110), (-450, -10),
             (300, 3), (420, 8), (-60, -225), (90, 225), (-205, -60), (205, 160)]
    for (x, z) in spots:
        s = Struct(p.pal, 3, 3, 3, 0)
        deco.dd_put(s, r.choice(deco.CARS), 1, 0, 1, r.choice(["north", "south", "east", "west"]), force=True)
        p.place(s, x - 1, p.height_at(x, z) + 1, z - 1, name="машина")
    for (x, z, f) in ((-20, -14, "north"), (20, 14, "south"), (-16, 18, "east"), (16, -18, "west"),
                      (-330, -10, "east"), (-330, 14, "east"), (190, 185, "west"), (190, 215, "west"),
                      (-110, -105, "south"), (110, 105, "north")):
        s = Struct(p.pal, 3, 3, 2, 0)
        deco.dd_put(s, "sandbag", 1, 0, 1, f, force=True)
        p.place(s, x - 1, p.height_at(x, z) + 1, z - 1, name="мешки")
    for (x, z) in ((-14, -26), (14, 26), (-300, 20), (-300, -24), (440, -10), (440, 30)):
        s = Struct(p.pal, 2, 2, 2, 0)
        deco.dd_put(s, "hesco", 0, 0, 0, "north", force=True)
        p.place(s, x, p.height_at(x, z) + 1, z, name="hesco")
