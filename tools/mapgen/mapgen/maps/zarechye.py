"""«Заречье» — село на реке: школа и сельсовет на западном берегу, арочный мост в центре, церковь на бугре на
востоке, элеватор со станцией на севере у железной дороги (ж/д мост взорван), кирпичный завод с трубой на юго-востоке,
брод на юге. Поле боя 1536x1536 с центром в (0, 0), мир с полями до ±832 (лес по краю).
"""

from __future__ import annotations

from .. import buildings as B
from ..layout import Builder
from ..themes import VILLAGE_EE
from ..world import BUILD, MAIN, SPECIAL

ID = "zarechye"
THEME = VILLAGE_EE
EXT = 832
PLAY = 1536
SEED = 20261209

NAMES = {
    "en_us": "Zarechye",
    "ru_ru": "Заречье",
    "uk_ua": "Заріччя",
}
DESCRIPTION = ("Село по обе стороны реки: школа и сельсовет на западном берегу, старый арочный мост, церковь на бугре, "
               "элеватор у взорванного железнодорожного моста и кирпичный завод с трубой. Брод на юге.")

# Сеть точек как в Squad: 5 «слоёв» от базы к базе, в каждом 3 места (север / центр / юг).
# RAAS берёт по одной случайной точке из слоя (RaasChain), AAS и «Вторжение» — одну из готовых линий LANES.
POINTS = [
    # слой 1 — у синей базы
    ("Лесничество", -500, -560, 44),
    ("Хутор Ольховка", -478, 350, 44),
    ("Элеватор", -405, -372, 52),
    # слой 2 — западное село
    ("Стройка", -240, 222, 44),
    ("Школа", -166, 30, 44),
    ("Колхоз", -150, -240, 48),
    # слой 3 — переправы
    ("Брод", -10, 392, 44),
    ("Мост", 59, -10, 44),
    ("Ж/д мост", 70, -432, 44),
    # слой 4 — восточное село
    ("Хутор у пруда", 290, 470, 44),
    ("Дом культуры", 300, 56, 44),
    ("Церковь на бугре", 294, -164, 44),
    # слой 5 — у красной базы
    ("Ферма", 372, -596, 44),
    ("Водокачка", 430, -110, 44),
    ("Кирпичный завод", 450, 196, 50),
]
LANES = {
    "Центр": ["Элеватор", "Школа", "Мост", "Церковь на бугре", "Кирпичный завод"],
    "Север": ["Лесничество", "Колхоз", "Ж/д мост", "Церковь на бугре", "Ферма"],
    "Юг": ["Хутор Ольховка", "Стройка", "Брод", "Хутор у пруда", "Кирпичный завод"],
    "Река": ["Элеватор", "Колхоз", "Мост", "Дом культуры", "Водокачка"],
}
MAINS = {"BLUE": (-650, 20, 70), "RED": (650, -20, 70)}
MICRO = {"points": ["Школа", "Мост", "Церковь на бугре"], "BLUE": (-450, 150, 66), "RED": (560, -290, 66)}
WARMUP = {"point": "Мост", "BLUE": (-280, -70, 30), "RED": (360, 160, 30), "size": 1000}

RIVER = [(60, -900), (30, -640), (75, -430), (40, -230), (59, -10), (110, 140), (40, 290), (-10, 390),
         (-60, 560), (-20, 900)]
FORD = (-10, 390, 26)


def build(b: Builder):
    p = b.p
    r = b.rng
    b.base_terrain(bumps=[(294, -164, 95, 16.0), (-520, -520, 170, 12.0), (520, 480, 160, 10.0),
                          (-160, 330, 120, -3.0), (430, -420, 150, 14.0), (-300, -150, 130, 9.0),
                          (180, 250, 110, 8.0), (-560, 260, 120, 7.0)])
    # высокий правый (восточный) берег: гряда вдоль реки, на ней церковь
    b.ridge([(150, -620), (170, -380), (200, -200), (230, -60), (220, 120), (200, 300), (230, 520)], 110, 9.0)
    # западный увал между селом и элеватором
    b.ridge([(-600, -200), (-450, -230), (-330, -260), (-250, -330)], 90, 8.0)
    # балки (овраги), стекают к реке — укрытия для пехоты
    b.ravine([(-330, -60), (-220, -90), (-120, -110), (-40, -100)], 22, 7.0)
    b.ravine([(420, 360), (330, 330), (240, 300), (130, 330)], 20, 6.0)
    b.ravine([(330, -330), (240, -300), (150, -300), (110, -280)], 18, 6.0)
    b.ravine([(-560, 120), (-470, 220), (-380, 260)], 16, 5.0)
    b.river(RIVER, width=22, depth=4, fords=[FORD])
    # пруды
    b.pond(-360, 300, 18)
    b.pond(230, -480, 14)
    b.pond(345, 432, 15)
    # базы: ровные круги
    lv = {}
    for team, (x, z, rr) in MAINS.items():
        lv[team] = b.flat_circle(x, z, rr + 10, zone=MAIN, blend=40)
    for key in ("BLUE", "RED"):
        x, z, rr = MICRO[key]
        b.flat_circle(x, z, rr, zone=MAIN, blend=20)
        x, z, rr = WARMUP[key]
        b.flat_circle(x, z, rr, zone=MAIN, blend=20)
    # церковный бугор: верхушка ровная
    b.flat_circle(294, -160, 30, zone=SPECIAL, blend=18)

    # ---------- дороги ----------
    main = b.road("main", [(-840, 22), (-650, 20), (-520, 30), (-400, 52), (-260, 66), (-166, 74), (-60, 52),
                           (0, 8), (59, -6), (120, -10), (190, -40), (250, -84), (320, -96), (420, -60),
                           (530, -30), (650, -20), (840, -14)], 7, "main", bridge="arch")
    rail = b.road("rail", [(-840, -440), (-400, -440), (0, -440), (400, -440), (840, -440)], 5, "rail",
                  bridge="blown")
    s1 = b.road("s1", [(-230, 70), (-262, -40), (-320, -190), (-380, -290), (-410, -330), (-470, -330),
                       (-560, -260), (-630, -120), (-650, -40)], 5, "secondary")
    s2 = b.road("s2", [(330, -96), (400, -10), (440, 110), (510, 150), (560, 140), (630, 60),
                       (650, 0)], 5, "secondary")
    s3 = b.road("s3", [(500, 152), (500, 250), (420, 262), (330, 300), (160, 380), (40, 392), (-60, 386), (-170, 330), (-310, 240),
                       (-460, 160), (-600, 70), (-650, 30)], 5, "dirt", ford=FORD)
    s4 = b.road("s4", [(95, -10), (120, -150), (135, -300), (110, -415)], 4, "dirt")
    s5 = b.road("s5", [(-30, 40), (-30, -120), (-40, -250), (-90, -330), (-200, -380), (-340, -400)], 4, "dirt")
    # улицы
    stA = b.road("stA", [(-330, 160), (-240, 160), (-150, 160), (-60, 160)], 5, "dirt")
    stB = b.road("stB", [(-260, 66), (-260, 160)], 5, "dirt")
    stC = b.road("stC", [(-110, 70), (-110, 160), (-110, 230)], 5, "dirt")
    stE = b.road("stE", [(250, -84), (262, -130), (294, -128), (330, -132), (350, -96)], 5, "dirt")
    stF = b.road("stF", [(200, -40), (210, 40), (300, 40), (390, 40)], 5, "dirt")
    stG = b.road("stG", [(360, 290), (440, 310), (540, 310)], 5, "dirt")
    # хутора
    h1 = b.road("h1", [(135, -560), (260, -600), (380, -640)], 4, "dirt")
    h1b = b.road("h1b", [(130, -300), (135, -560)], 4, "dirt")
    h2 = b.road("h2", [(-452, 140), (-455, 170), (-470, 330), (-520, 460)], 4, "dirt")
    h3 = b.road("h3", [(200, 470), (290, 482), (380, 470)], 4, "dirt")
    h4 = b.road("h4", [(-320, -440), (-300, -560), (-200, -640)], 4, "dirt")
    h5 = b.road("h5", [(-580, -240), (-560, -270), (-530, -420), (-505, -530)], 4, "dirt")
    h6 = b.road("h6", [(330, 300), (300, 420), (290, 470)], 4, "dirt")
    stH = b.road("stH", [(-560, -300), (-480, -300)], 5, "dirt")
    stR = b.road("stR", [(-10, -130), (-10, 120)], 4, "dirt")

    # ---------- базы: лагерь, а не голое поле ----------
    from ..bases import dress_mains
    dress_mains(b, MAINS, MICRO, WARMUP)

    # ---------- особые здания ----------
    th = p.theme
    # Школа (центр точки), рядом сельсовет, магазин, памятник
    b.struct_centered(B.public(p.pal, r, th, "school", 34, 13, 2, war=0.15), -166, 34, rot=0, name="школа")
    b.struct_centered(B.school_yard(p.pal, r, 26, 16), -166, 6, name="школьный двор")
    b.struct_centered(B.public(p.pal, r, th, "selsovet", 20, 11, 2), -60, 100, rot=3, name="сельсовет")
    b.struct_centered(B.public(p.pal, r, th, "shop", 14, 10, 1), -222, 96, rot=2, name="магазин")
    b.struct_centered(B.monument(p.pal, r), -160, 108, name="памятник")
    b.struct_centered(B.playground(p.pal, r), -290, 110, name="площадка")
    b.struct_centered(B.bus_stop(p.pal, r), -190, 82, rot=2, name="остановка")
    # стройка с краном — одна на карту
    b.struct_centered(B.construction(p.pal, r), -240, 220, rot=0, name="стройка")
    # Элеватор, вокзал, склады
    b.struct_centered(B.elevator(p.pal, r), -420, -388, rot=0, name="элеватор")
    b.struct_centered(B.public(p.pal, r, th, "station", 22, 10, 1), -372, -424, rot=0, name="вокзал")
    b.struct_centered(B.barn(p.pal, r, 30, 12), -480, -410, rot=0, name="склад")
    b.struct_centered(B.garages(p.pal, r, 6), -350, -332, rot=2, name="гаражи")
    b.struct_centered(B.public(p.pal, r, th, "office", 16, 9, 2), -455, -345, rot=2, name="контора элеватора")
    b.struct_centered(B.barn(p.pal, r, 22, 11), -375, -350, rot=1, name="зерносклад")
    # Мост: магазин у моста, медпункт
    b.struct_centered(B.public(p.pal, r, th, "shop", 12, 9, 1), 140, 12, rot=2, name="магазин у моста")
    b.struct_centered(B.bus_stop(p.pal, r), 10, 22, rot=2, name="остановка у моста")
    # Церковь на бугре + кладбище
    b.struct_centered(B.church(p.pal, r), 294, -175, rot=0, name="церковь", allow=(0, 6, 7, 8))
    b.struct_centered(B.cemetery(p.pal, r, 26, 20), 334, -214, name="кладбище")
    b.struct_centered(B.water_tower(p.pal, r), 420, -120, name="водокачка")
    # Кирпичный завод
    b.struct_centered(B.brick_factory(p.pal, r), 450, 196, rot=0, name="кирпичный завод")
    b.struct_centered(B.public(p.pal, r, th, "office", 14, 9, 1), 380, 128, rot=1, name="заводская контора")
    b.struct_centered(B.garages(p.pal, r, 5), 392, 205, rot=1, name="гаражи завода")
    b.struct_centered(B.water_tower(p.pal, r), 530, 210, name="водокачка завода")
    b.struct_centered(B.barn(p.pal, r, 24, 11), 560, 260, rot=1, name="склад завода")
    # Колхоз: коровники и водокачка у дороги на элеватор
    b.struct_centered(B.barn(p.pal, r), -150, -250, rot=0, name="коровник")
    b.struct_centered(B.barn(p.pal, r), -150, -222, rot=0, name="коровник 2")
    b.struct_centered(B.water_tower(p.pal, r), -100, -270, name="водокачка колхоза")
    b.struct_centered(B.garages(p.pal, r, 7), -200, -290, rot=0, name="мехдвор")

    # новые точки сети
    b.struct_centered(B.forester(p.pal, r, th), -500, -556, rot=2, name="лесничество")
    b.struct_centered(B.barn(p.pal, r, 20, 10), -470, -585, rot=1, name="пилорама")
    b.struct_centered(B.garages(p.pal, r, 4), -535, -530, rot=1, name="сараи лесничества")
    b.struct_centered(B.club(p.pal, r, th), 300, 60, rot=2, name="дом культуры")
    b.struct_centered(B.public(p.pal, r, th, "station", 14, 8, 1), 30, -424, rot=0, name="разъезд")
    b.struct_centered(B.barn(p.pal, r, 22, 11), 120, -420, rot=0, name="депо")
    b.struct_centered(B.garages(p.pal, r, 4), 45, -400, rot=2, name="гаражи у разъезда")
    b.struct_centered(B.garages(p.pal, r, 5), 30, 360, rot=2, name="лодочные сараи")
    b.struct_centered(B.barn(p.pal, r, 20, 10), -40, 425, rot=0, name="мельница")
    b.struct_centered(B.barn(p.pal, r, 22, 11), -520, 345, rot=1, name="ферма Ольховки")
    b.struct_centered(B.barn(p.pal, r, 20, 10), 250, 450, rot=0, name="ферма у пруда")
    b.struct_centered(B.public(p.pal, r, th, "shop", 12, 9, 1), 420, -84, rot=0, name="магазин восток")

    # ---------- усадьбы ----------
    kinds = th["houses"]
    near = lambda pt, war: war  # noqa: E731
    # западное село вдоль главной
    b.plots_along(main, main_arc(main, -330), main_arc(main, -70), +1, kinds, war=0.1)
    b.plots_along(main, main_arc(main, -330), main_arc(main, -70), -1, kinds, war=0.1)
    b.plots_along(stA, 0, stA.length, +1, kinds)
    b.plots_along(stA, 0, stA.length, -1, kinds)
    b.plots_along(stB, 0, stB.length, +1, kinds)
    b.plots_along(stB, 0, stB.length, -1, kinds)
    b.plots_along(stC, 0, stC.length, +1, kinds)
    b.plots_along(stC, 0, stC.length, -1, kinds)
    # у моста — оба берега
    b.plots_along(main, main_arc(main, -60), main_arc(main, 20), +1, kinds, war=0.25)
    b.plots_along(main, main_arc(main, -60), main_arc(main, 20), -1, kinds, war=0.25)
    b.plots_along(main, main_arc(main, 100), main_arc(main, 230), +1, kinds, war=0.2)
    b.plots_along(main, main_arc(main, 100), main_arc(main, 230), -1, kinds, war=0.2)
    b.plots_along(stR, 0, stR.length, -1, [("hata", 3), ("dacha", 2)])
    # восточное село у церкви
    b.plots_along(stE, 0, stE.length, +1, kinds, war=0.15)
    b.plots_along(stE, 0, stE.length, -1, kinds, war=0.15)
    b.plots_along(main, main_arc(main, 260), main_arc(main, 520), +1, kinds)
    b.plots_along(main, main_arc(main, 260), main_arc(main, 520), -1, kinds)
    b.plots_along(stF, 0, stF.length, +1, kinds)
    b.plots_along(stF, 0, stF.length, -1, kinds)
    # заводской посёлок и хутор у элеватора
    b.plots_along(stG, 0, stG.length, +1, [("dom", 3), ("kirpich2", 2), ("hata", 2)])
    b.plots_along(stG, 0, stG.length, -1, [("dom", 3), ("kirpich2", 2), ("hata", 2)])
    b.plots_along(stH, 0, stH.length, +1, [("hata", 3), ("dom", 2)])
    b.plots_along(stH, 0, stH.length, -1, [("hata", 3), ("dom", 2)])
    b.plots_along(s1, 0, 160, +1, [("hata", 3), ("dacha", 1)], density=0.6)
    hut = [("hata", 4), ("dom", 2), ("dacha", 1)]
    for rd in (h1, h2, h3, h4, h6):
        b.plots_along(rd, 20, rd.length - 10, +1, hut, density=0.7, gap=(3, 10))
        b.plots_along(rd, 20, rd.length - 10, -1, hut, density=0.7, gap=(3, 10))
    b.struct_centered(B.barn(p.pal, r, 26, 11), 372, -585, rot=0, name="ферма")
    # дачи у брода
    b.plots_along(s3, s3.length * 0.45, s3.length * 0.62, +1, [("dacha", 4), ("hata", 1)], density=0.8)

    # ---------- укрытия на точках: дополнить застройку (сараи, руины, гаражи) ----------
    for (n, x, z, rr) in POINTS:
        b.cover_point(n, x, z, rr, need=340)

    # ---------- поля, лесополосы, леса ----------
    b.field(-560, -240, -440, -90, "wheat[age=7]")
    b.field(-420, -260, -300, -120, "sunflower", rows_x=False)
    b.field(-240, -180, -60, -100, "wheat[age=7]")
    b.field(-40, -400, 30, -280, "potatoes[age=7]", rows_x=False)
    b.field(150, -380, 320, -260, "wheat[age=7]")
    b.field(500, -220, 640, -100, "plowed")
    b.field(170, 80, 380, 160, "sunflower")
    b.field(-620, 160, -530, 240, "hay")
    b.field(-60, 230, 120, 330, "wheat[age=7]", rows_x=False)
    b.field(140, 530, 260, 630, "plowed")
    b.field(540, 300, 680, 420, "hay")
    b.field(-640, 300, -540, 420, "meadow")
    b.field(-300, 420, -120, 560, "beetroots[age=3]")
    b.field(-420, -650, -330, -540, "meadow")
    # лесополосы вдоль дорог
    for rd, a0, a1 in ((main, 0, main_arc(main, -360)), (main, main_arc(main, 540), main.length),
                       (s1, 160, s1.length), (s2, 0, s2.length * 0.5), (s3, 0, s3.length * 0.4),
                       (s3, s3.length * 0.65, s3.length), (s5, 0, s5.length)):
        b.tree_line(rd, a0, a1, +1, [("poplar", 4), ("oak", 2), ("birch", 2)], spacing=7)
        b.tree_line(rd, a0, a1, -1, [("poplar", 3), ("oak", 2), ("birch", 2)], spacing=8)
    # деревья в сёлах и по полям
    b.scatter(-340, 40, -40, 250, 120, [("oak", 3), ("birch", 2), ("apple", 2), ("poplar", 1)])
    b.scatter(180, -220, 460, 60, 120, [("oak", 3), ("birch", 2), ("apple", 2), ("poplar", 1)])
    # ивы у реки
    _willows(b, 160)
    # рощи и леса
    forest_kinds = [("oak", 3), ("birch", 3), ("spruce", 2), ("spruce_big", 1)]
    b.forest(-700, -720, -420, -480, forest_kinds, spacing=5, thresh=-0.25)
    b.forest(300, -720, 700, -480, forest_kinds, spacing=5, thresh=-0.2)
    b.forest(-700, 430, -380, 700, forest_kinds, spacing=5, thresh=-0.25)
    b.forest(420, 440, 720, 720, forest_kinds, spacing=5, thresh=-0.2)
    b.forest(-180, -220, 40, -140, [("oak", 2), ("birch", 3)], spacing=6, thresh=0.05)
    b.forest(120, 180, 330, 260, [("oak", 2), ("birch", 3)], spacing=6, thresh=0.0)
    b.forest(-320, -720, -40, -560, forest_kinds, spacing=5, thresh=0.0)
    b.forest(-120, 560, 160, 720, forest_kinds, spacing=5, thresh=-0.1)
    b.forest(560, -380, 720, -260, [("oak", 2), ("birch", 3)], spacing=5, thresh=0.0)
    b.forest(-720, 100, -620, 280, [("oak", 2), ("birch", 3)], spacing=5, thresh=0.0)

    # лес по краю мира — прячет край
    E = EXT
    for (x0, z0, x1, z1) in ((-E, -E, E, -730), (-E, 730, E, E), (-E, -E, -730, E), (730, -E, E, E)):
        b.forest(x0, z0, x1, z1, forest_kinds, spacing=4, thresh=-0.6, bushes=0.15)
    # фонари в сёлах
    for rd, a0, a1 in ((main, main_arc(main, -330), main_arc(main, -70)),
                       (main, main_arc(main, 100), main_arc(main, 520)), (stA, 0, stA.length)):
        b.roadside(rd, a0, a1, every=32, things=("lamp", "lamp", "pole"), side=+1)
    _war_props(b)
    b.fix_lilies()


def main_arc(road, x):
    """Длина дуги главной дороги у мировой координаты x (дорога идёт с запада на восток)."""
    import numpy as np
    i = int(np.argmin(np.abs(road.P[:, 0] - x)))
    return float(road.arc[i])


def _willows(b: Builder, n):
    import numpy as np
    P = b.river_pts
    for _ in range(n):
        i = b.rng.randrange(len(P))
        x, z = P[i]
        side = b.rng.choice([-1, 1])
        off = 15 + b.rng.random() * 10
        j = min(i + 3, len(P) - 1)
        t = P[j] - P[max(i - 3, 0)]
        t = t / (np.hypot(*t) or 1)
        b.tree_at(x - t[1] * off * side, z + t[0] * off * side, b.rng.choice(["willow", "willow", "oak", "poplar"]))


def _war_props(b: Builder):
    """Следы боёв: брошенные машины у дорог, мешки и hesco у моста, воронки нет (мир цел)."""
    from .. import deco
    from ..struct import Struct
    p = b.p
    r = b.rng
    spots = [(-10, 14), (130, -2), (-120, 78), (240, -70), (410, -40), (-380, -300), (470, 230), (-330, 60)]
    for (x, z) in spots:
        s = Struct(p.pal, 3, 3, 3, 0)
        deco.dd_put(s, r.choice(deco.CARS), 1, 0, 1, r.choice(["north", "south", "east", "west"]), force=True)
        y = p.height_at(x, z) + 1
        p.place(s, x - 1, y, z - 1, name="машина")
    # позиции у моста: мешки на обоих въездах
    for (x, z, f) in ((22, -16, "east"), (22, 4, "east"), (98, -18, "west"), (98, 0, "west")):
        s = Struct(p.pal, 3, 3, 2, 0)
        deco.dd_put(s, "sandbag", 1, 0, 1, f, force=True)
        p.place(s, x - 1, p.height_at(x, z) + 1, z - 1, name="мешки")
    for (x, z) in ((-400, -300), (-430, -305), (420, 160), (460, 150)):
        s = Struct(p.pal, 2, 2, 2, 0)
        deco.dd_put(s, "hesco", 0, 0, 0, "north", force=True)
        p.place(s, x, p.height_at(x, z) + 1, z, name="hesco")
