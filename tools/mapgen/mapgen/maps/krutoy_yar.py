"""«Крутой Яр» — степь на мелу: глубокий яр через всю карту с севера на юг (40+ блоков, меловые обрывы на
внешних изгибах, пологие склоны на внутренних), по дну — ручей. На высоком западном краю — село Крутой Яр
(школа, сельсовет), на восточном — Заярье (клуб, церковь). Через яр: кирпичный виадук железной дороги на севере,
земляная дамба со ставком в центре, брод у водяной мельницы на юге (дорога спускается балками). Ветряки на бугре,
меловой карьер с дробилкой, птичник, мехдвор, курган с окопами, совхоз, элеватор у станции. Лесополосы между
полями подсолнуха и пшеницы, байрачные рощи по балкам. Поле боя 1536x1536 с центром в (0, 0), мир до ±832.
"""

from __future__ import annotations

import math

import numpy as np

from .. import buildings as B
from .. import steppe as S
from ..layout import Builder
from ..themes import STEPPE_YAR
from ..world import MAIN, SPECIAL

ID = "krutoy_yar"
THEME = STEPPE_YAR
EXT = 832
PLAY = 1536
SEED = 20261210

NAMES = {
    "en_us": "Krutoy Yar",
    "ru_ru": "Крутой Яр",
    "uk_ua": "Крутий Яр",
}
DESCRIPTION = ("Степь на мелу и глубокий яр через всю карту: меловые обрывы, ручей по дну, виадук железной "
               "дороги, дамба со ставком и брод у водяной мельницы. Сёла на обоих краях яра, ветряки на бугре, "
               "меловой карьер, курган с окопами.")

# Сеть точек как в Squad: 5 «слоёв» от базы к базе (запад -> восток), в каждом 3 места (север / центр / юг).
POINTS = [
    # слой 1 — у синей базы
    ("Ветряки", -470, -360, 44),
    ("Птичник", -470, 110, 46),
    ("Меловой карьер", -440, 445, 50),
    # слой 2 — село Крутой Яр на западном краю
    ("Мехдвор", -250, -300, 46),
    ("Школа", -215, -40, 44),
    ("Водокачка", -240, 300, 44),
    # слой 3 — переправы через яр
    ("Виадук", 35, -480, 48),
    ("Дамба", -12, 28, 46),
    ("Мельница", 5, 420, 46),
    # слой 4 — Заярье на восточном краю
    ("Церковь", 235, -300, 44),
    ("Клуб", 245, 40, 44),
    ("Кошара", 255, 345, 46),
    # слой 5 — у красной базы
    ("Элеватор", 470, -450, 52),
    ("Курган", 480, -80, 46),
    ("Совхоз", 470, 330, 48),
]
LANES = {
    "Центр": ["Птичник", "Школа", "Дамба", "Клуб", "Курган"],
    "Север": ["Ветряки", "Мехдвор", "Виадук", "Церковь", "Элеватор"],
    "Юг": ["Меловой карьер", "Водокачка", "Мельница", "Кошара", "Совхоз"],
    "Плотина": ["Ветряки", "Школа", "Дамба", "Церковь", "Курган"],
}
MAINS = {"BLUE": (-660, -20, 70), "RED": (660, 20, 70)}
MICRO = {"points": ["Школа", "Дамба", "Клуб"], "BLUE": (-480, -190, 60), "RED": (500, 170, 60)}
WARMUP = {"point": "Дамба", "BLUE": (-300, 140, 30), "RED": (290, -130, 30), "size": 1000}

# яр: (x, z, полуширина запад, полуширина восток, дно, обрыв запад, обрыв восток, полуширина дна), с севера на юг
YAR = [
    (-40, -900, 46, 46, 62, 0.3, 0.3, 8),
    (0, -700, 52, 46, 60, 0.3, 0.6, 9),
    (45, -560, 56, 38, 58, 0.2, 1.0, 10),
    (35, -480, 56, 56, 56, 0.5, 0.5, 11),
    (-35, -280, 46, 60, 54, 0.8, 0.3, 12),
    (-70, -130, 40, 66, 53, 1.0, 0.1, 13),
    (-30, 0, 50, 62, 52, 0.8, 0.3, 13),
    (12, 60, 60, 60, 51, 0.5, 0.4, 13),
    (60, 170, 62, 38, 51, 0.1, 1.0, 14),
    (55, 300, 62, 46, 51, 0.3, 0.7, 15),
    (5, 420, 72, 72, 51, 0.2, 0.2, 24),
    (-35, 560, 40, 62, 51, 0.9, 0.2, 14),
    (5, 720, 58, 42, 51, 0.3, 0.8, 12),
    (0, 900, 50, 50, 51, 0.3, 0.3, 10),
]
DAM_A, DAM_B = (-84, 76), (60, -20)  # гребень дамбы (по нему главная дорога)
DAM_TOP = 82
POND_LEVEL = 56
FORD = (5, 420, 22)
RAIL_Z = -480


def build(b: Builder):
    p = b.p
    r = b.rng
    th = p.theme
    b.base_terrain(bumps=[
        (-470, -360, 90, 14.0),  # бугор ветряков
        (480, -80, 55, 12.0),  # курган
        (235, -300, 80, 7.0),  # бугор церкви
        (70, -480, 120, 10.0), (-60, -480, 110, 10.0),  # высокие бровки у виадука
        (-560, 300, 160, 8.0), (560, -300, 150, 9.0), (-300, -560, 150, 7.0), (330, 620, 160, 8.0),
        (-200, 600, 120, 6.0), (400, 200, 140, 5.0), (-380, -120, 120, 5.0),
    ])
    # гребни-увалы степи
    b.ridge([(-620, 520), (-520, 600), (-380, 640), (-260, 700)], 90, 7.0)
    b.ridge([(320, -620), (420, -640), (560, -600), (680, -520)], 100, 8.0)
    b.ridge([(380, 80), (420, 180), (470, 250)], 70, 4.0)
    # балки-отвершки: стекают в яр; по двум южным (head=0) дорога спускается к броду
    b.ravine([(-310, 290), (-210, 355), (-110, 400), (-40, 418)], 36, 40.0, floor=14, head=0.0, steep=0.9)
    b.ravine([(300, 470), (200, 452), (110, 432), (50, 422)], 36, 40.0, floor=14, head=0.0, steep=0.9)
    b.ravine([(-330, -200), (-230, -190), (-140, -170)], 26, 18.0, floor=6, head=0.35)
    b.ravine([(330, -140), (230, -120), (130, -110), (60, -100)], 26, 22.0, floor=6, head=0.3)
    b.ravine([(-260, -620), (-160, -600), (-60, -620)], 24, 20.0, floor=6, head=0.3)
    b.ravine([(260, 200), (180, 190), (120, 190)], 24, 18.0, floor=6, head=0.35)
    b.ravine([(-300, 640), (-180, 620), (-70, 600)], 26, 22.0, floor=6, head=0.3)
    b.ravine([(320, 700), (200, 690), (80, 700)], 24, 20.0, floor=6, head=0.3)
    b.ravine([(380, -330), (300, -380), (200, -420), (110, -440)], 22, 16.0, floor=5, head=0.4)
    # сам яр
    b.yar(YAR)
    # дамба и ставок за ней (с севера)
    b.dam(DAM_A, DAM_B, DAM_TOP, crest=14, batter=1.7)
    # ручей по дну ниже дамбы
    P, arc, fy = b.yar_P, b.yar_arc, b.yar_floor
    i0 = int(np.argmin(np.hypot(P[:, 0] - 20, P[:, 1] - 95)))
    stream = [tuple(map(float, P[i])) for i in range(i0, len(P), 25)] + [tuple(map(float, P[-1]))]
    b.river(stream, width=5, depth=2, fords=[FORD], valley=5)
    b.reservoir((-40, -40), POND_LEVEL, (-220, -700, 140, 120))
    # пруды в балках
    b.pond(-200, -186, 9)
    b.pond(190, 191, 8)
    # базы
    for team, (x, z, rr) in MAINS.items():
        b.flat_circle(x, z, rr + 10, zone=MAIN, blend=40)
    for key in ("BLUE", "RED"):
        x, z, rr = MICRO[key]
        b.flat_circle(x, z, rr, zone=MAIN, blend=20)
        x, z, rr = WARMUP[key]
        b.flat_circle(x, z, rr, zone=MAIN, blend=20)
    # верхушки бугров ровные
    b.flat_circle(-470, -360, 34, zone=SPECIAL, blend=20)
    b.flat_circle(480, -80, 14, zone=SPECIAL, blend=14)
    b.flat_circle(235, -305, 26, zone=SPECIAL, blend=16)
    # карьер
    b.pit(-440, 480, 72, 48, 16, steps=3)

    # ---------- дороги ----------
    main = b.road("main", [(-840, -20), (-660, -20), (-560, -10), (-470, 55), (-380, 40), (-300, -5), (-215, -8),
                           (-150, 40), (-120, 80), DAM_A, DAM_B, (110, -10), (170, 20), (245, 12), (330, 0),
                           (420, -10), (530, 5), (660, 20), (840, 20)], 7, "main")
    rail = b.road("rail", [(-840, RAIL_Z), (-400, RAIL_Z), (0, RAIL_Z), (400, RAIL_Z), (840, RAIL_Z)], 5, "rail",
                  gaps=[((-38, RAIL_Z), (108, RAIL_Z))])
    n1 = b.road("n1", [(-600, -80), (-540, -200), (-470, -300), (-400, -330), (-300, -310), (-250, -280),
                       (-170, -330), (-110, -420), (-70, -470)], 5, "secondary")
    n2 = b.road("n2", [(130, -470), (180, -400), (235, -340), (300, -260), (400, -250), (470, -410),
                       (520, -300), (580, -140), (650, 0)], 5, "secondary")
    s1 = b.road("s1", [(-560, -8), (-520, 120), (-430, 220), (-330, 285), (-260, 300), (-200, 356), (-110, 400),
                       (-40, 418), (5, 420), (50, 422), (110, 432), (200, 452), (255, 420), (340, 390),
                       (470, 330), (560, 220), (640, 40)], 5, "dirt", ford=FORD)
    q1 = b.road("q1", [(-430, 220), (-470, 330), (-500, 410)], 4, "dirt")
    # улицы Крутого Яра (западный край)
    stW1 = b.road("stW1", [(-150, -230), (-170, -140), (-160, -60), (-145, 20)], 5, "dirt")
    stW2 = b.road("stW2", [(-320, -70), (-250, -70), (-170, -70)], 5, "dirt")
    stW3 = b.road("stW3", [(-240, -180), (-240, -110), (-240, 60), (-250, 150)], 5, "dirt")
    stW4 = b.road("stW4", [(-330, 80), (-250, 80), (-170, 80)], 5, "dirt")
    # улицы Заярья (восточный край)
    stE1 = b.road("stE1", [(140, -60), (165, 40), (150, 150), (175, 250)], 5, "dirt")
    stE2 = b.road("stE2", [(170, 100), (260, 100), (350, 100)], 5, "dirt")
    stE3 = b.road("stE3", [(250, 12), (255, -120), (240, -240), (235, -290)], 5, "dirt")
    stE4 = b.road("stE4", [(160, -160), (255, -170), (350, -170)], 5, "dirt")
    # хутора
    h1 = b.road("h1", [(-470, -300), (-520, -440), (-560, -560)], 4, "dirt")
    h2 = b.road("h2", [(330, 0), (480, -40), (480, -60)], 4, "dirt")
    h3 = b.road("h3", [(-260, 300), (-330, 420), (-280, 520)], 4, "dirt")
    h4 = b.road("h4", [(400, -250), (430, -560)], 4, "dirt")
    h5 = b.road("h5", [(340, 390), (420, 520), (480, 600)], 4, "dirt")
    # тропы-спуски в яр (полублоки — ступени)
    trails = [
        [(-150, -110), (-115, -125), (-135, -150), (-100, -160), (-115, -185), (-90, -170)],  # к ставку от школы
        [(-125, 60), (-95, 40), (-110, 15), (-78, 2), (-86, -16)],  # от села к дамбе (верхний бьеф)
        [(60, 30), (85, 50), (70, 75), (95, 95), (75, 115), (55, 112)],  # Заярье -> низ дамбы
        [(-60, -430), (-40, -455), (-55, -480), (-30, -500), (-10, -490), (15, -485)],  # к виадуку с запада
        [(105, -520), (90, -500), (100, -470), (75, -455), (60, -470)],  # к виадуку с востока
        [(150, 220), (120, 245), (130, 270), (100, 290), (85, 305)],  # Заярье -> дно у кошары
    ]
    for i, t in enumerate(trails):
        b.road(f"trail{i}", t, 3, "trail", smooth=6, max_slope=0.5)

    # ---------- базы: лагерь, а не голое поле ----------
    from ..bases import dress_mains
    dress_mains(b, MAINS, MICRO, WARMUP)

    # ---------- особые здания по точкам ----------
    # Ветряки: три мельницы на бугре, хутор мельника
    for (x, z, rot) in ((-490, -375, 0), (-452, -342, 0), (-470, -398, 0)):
        b.struct_centered(S.windmill(p.pal, r), x, z, rot=rot, name="ветряк", allow=(0, 6, 7, 8), search=12)
    b.struct_centered(B.barn(p.pal, r, 20, 10), -420, -350, rot=1, name="амбар мельника")
    b.struct_centered(B.garages(p.pal, r, 3), -505, -335, rot=1, name="сараи ветряков")
    # Птичник: три длинных корпуса, водокачка, контора
    for k in range(3):
        b.struct_centered(B.barn(p.pal, r, 34, 11), -470, 80 + k * 18, rot=0, name="птичник")
    b.struct_centered(B.water_tower(p.pal, r), -420, 140, name="водокачка птичника")
    b.struct_centered(B.public(p.pal, r, th, "office", 14, 9, 1), -520, 140, rot=1, name="контора птичника")
    # Меловой карьер: дробилка на бровке, гаражи, полевой стан
    b.struct_centered(S.crusher(p.pal, r), -455, 425, rot=0, name="дробилка", allow=(0, 6, 7, 8))
    b.struct_centered(B.garages(p.pal, r, 4), -395, 418, rot=2, name="гаражи карьера")
    b.struct_centered(S.field_camp(p.pal, r), -500, 408, rot=1, name="стан карьера")
    b.struct_centered(B.barn(p.pal, r, 18, 9), -380, 450, rot=1, name="склад карьера", allow=(0, 6, 7, 8))
    # Мехдвор
    b.struct_centered(B.barn(p.pal, r, 30, 12), -250, -318, rot=0, name="мастерские")
    b.struct_centered(B.garages(p.pal, r, 6), -260, -280, rot=2, name="гаражи мехдвора")
    b.struct_centered(B.garages(p.pal, r, 5), -205, -300, rot=1, name="боксы")
    b.struct_centered(S.field_camp(p.pal, r), -295, -295, rot=3, name="бытовки мехдвора")
    b.struct_centered(B.water_tower(p.pal, r), -215, -340, name="водокачка мехдвора")
    # Школа (центр села): школа, сельсовет, магазин, памятник, остановка
    b.struct_centered(B.public(p.pal, r, th, "school", 32, 13, 2, war=0.1), -215, -32, rot=0, name="школа")
    b.struct_centered(B.school_yard(p.pal, r, 24, 14), -215, -55, name="школьный двор")
    b.struct_centered(B.public(p.pal, r, th, "selsovet", 20, 11, 2), -195, 20, rot=2, name="сельсовет")
    b.struct_centered(B.public(p.pal, r, th, "shop", 14, 10, 1), -275, 15, rot=2, name="магазин")
    b.struct_centered(B.monument(p.pal, r), -240, 22, name="памятник")
    b.struct_centered(B.bus_stop(p.pal, r), -175, 5, rot=2, name="остановка")
    # Водокачка у вершины балки
    b.struct_centered(B.water_tower(p.pal, r), -240, 290, name="водокачка")
    b.struct_centered(B.public(p.pal, r, th, "shop", 12, 9, 1), -210, 270, rot=3, name="магазин у балки")
    b.struct_centered(B.barn(p.pal, r, 22, 10), -280, 330, rot=1, name="сарай у водокачки")
    # Виадук: на дне будка обходчика и сарай, на бровках — пост
    b.struct_centered(B.public(p.pal, r, th, "office", 10, 8, 1), 20, -455, rot=0, name="будка обходчика",
                      allow=(0, 1, 6, 7, 8), search=16)
    b.struct_centered(B.garages(p.pal, r, 3), 50, -505, rot=2, name="сарай у виадука", allow=(0, 1, 6, 7, 8),
                      search=16)
    b.struct_centered(B.public(p.pal, r, th, "station", 14, 8, 1), -80, -505, rot=0, name="разъезд")
    b.struct_centered(B.barn(p.pal, r, 18, 9), 150, -505, rot=0, name="путейский склад")
    # Дамба: шлюз у подножия, насосная, лодочные сараи у ставка
    b.struct_centered(S.sluice(p.pal, r), 30, 60, rot=0, name="шлюз", allow=(0, 6, 7, 8), search=16)
    b.struct_centered(B.barn(p.pal, r, 16, 9), 50, 85, rot=1, name="насосная", allow=(0, 6, 7, 8), search=16)
    b.struct_centered(B.garages(p.pal, r, 4), -55, 0, rot=1, name="лодочные сараи", allow=(0, 6, 7, 8),
                      search=16)
    # Мельница у брода: мельница, хутор на дне
    b.struct_centered(S.watermill(p.pal, r), -22, 440, rot=0, name="мельница", allow=(0, 6, 7, 8), search=16)
    b.struct_centered(B.barn(p.pal, r, 18, 9), 30, 450, rot=0, name="амбар у мельницы", allow=(0, 6, 7, 8),
                      search=16)
    # Церковь на бугре Заярья + кладбище
    b.struct_centered(B.church(p.pal, r), 235, -310, rot=0, name="церковь", allow=(0, 6, 7, 8))
    b.struct_centered(B.cemetery(p.pal, r, 24, 18), 275, -340, name="кладбище")
    # Клуб (центр Заярья)
    b.struct_centered(B.club(p.pal, r, th), 250, 50, rot=2, name="клуб")
    b.struct_centered(B.public(p.pal, r, th, "shop", 14, 10, 1), 205, -12, rot=0, name="магазин Заярья")
    b.struct_centered(B.public(p.pal, r, th, "clinic", 16, 10, 1), 295, -12, rot=0, name="медпункт")
    b.struct_centered(B.bus_stop(p.pal, r), 225, 2, rot=0, name="остановка Заярья")
    # Кошара
    b.struct_centered(S.kosara(p.pal, r), 255, 330, rot=0, name="кошара")
    b.struct_centered(S.field_camp(p.pal, r), 300, 375, rot=0, name="стан у кошары")
    b.struct_centered(B.garages(p.pal, r, 3), 215, 370, rot=1, name="сараи кошары")
    # Элеватор у станции
    b.struct_centered(B.elevator(p.pal, r), 470, -440, rot=0, name="элеватор")
    b.struct_centered(B.public(p.pal, r, th, "station", 22, 10, 1), 400, -455, rot=0, name="станция")
    b.struct_centered(B.barn(p.pal, r, 30, 12), 530, -410, rot=1, name="зерносклад")
    b.struct_centered(B.garages(p.pal, r, 5), 440, -400, rot=2, name="гаражи элеватора")
    # Курган: обелиск и бабы на макушке, окопы по склонам, стан у подножия
    b.struct_centered(S.kurgan_top(p.pal, r), 480, -80, name="курган", allow=(0, 6, 7, 8), search=4)
    b.struct_centered(S.field_camp(p.pal, r), 450, -30, rot=2, name="полевой стан")
    b.struct_centered(B.barn(p.pal, r, 20, 10), 520, -40, rot=1, name="навес у кургана")
    b.struct_centered(B.garages(p.pal, r, 3), 455, -102, rot=0, name="блиндажи у кургана")
    b.struct_centered(S.field_camp(p.pal, r), 508, -104, rot=3, name="стан у кургана")
    for ring in ((26, 0.0, 4.4), (40, 0.6, 5.6)):
        rr, a0, span = ring
        pts = [(480 + rr * math.cos(a0 + t * span / 8), -80 + rr * math.sin(a0 + t * span / 8)) for t in range(9)]
        b.trench(pts)
    b.trench([(440, -130), (470, -140), (500, -125), (530, -130)])
    # Совхоз
    b.struct_centered(B.barn(p.pal, r, 32, 12), 470, 310, rot=0, name="коровник совхоза")
    b.struct_centered(B.barn(p.pal, r, 32, 12), 470, 340, rot=0, name="коровник совхоза 2")
    b.struct_centered(B.garages(p.pal, r, 6), 420, 370, rot=1, name="гаражи совхоза")
    b.struct_centered(B.water_tower(p.pal, r), 520, 360, name="водокачка совхоза")
    b.struct_centered(B.public(p.pal, r, th, "office", 16, 9, 2), 520, 290, rot=3, name="контора совхоза")

    # ---------- усадьбы ----------
    kinds = th["houses"]
    for rd in (stW1, stW2, stW3, stW4, stE1, stE2, stE3, stE4):
        b.plots_along(rd, 0, rd.length, +1, kinds, war=0.1)
        b.plots_along(rd, 0, rd.length, -1, kinds, war=0.1)
    b.plots_along(main, _arc(main, -330), _arc(main, -150), +1, kinds, war=0.1)
    b.plots_along(main, _arc(main, -330), _arc(main, -150), -1, kinds, war=0.1)
    b.plots_along(main, _arc(main, 140), _arc(main, 380), +1, kinds, war=0.15)
    b.plots_along(main, _arc(main, 140), _arc(main, 380), -1, kinds, war=0.15)
    hut = [("hata", 5), ("dom", 2), ("dacha", 1)]
    for rd in (h1, h3, h5):
        b.plots_along(rd, 15, rd.length - 10, +1, hut, density=0.7, gap=(3, 10))
        b.plots_along(rd, 15, rd.length - 10, -1, hut, density=0.7, gap=(3, 10))
    # хутор у мельницы на дне яра и хаты над бродом
    b.plots_along(s1, _arc_pt(s1, -60, 412), _arc_pt(s1, 60, 424), +1, [("hata", 4), ("dacha", 1)], density=0.8)
    b.plots_along(s1, _arc_pt(s1, -60, 412), _arc_pt(s1, 60, 424), -1, [("hata", 4), ("dacha", 1)], density=0.8)
    b.plots_along(s1, _arc_pt(s1, -330, 285), _arc_pt(s1, -200, 356), +1, hut, density=0.8)
    b.plots_along(s1, _arc_pt(s1, 200, 452), _arc_pt(s1, 340, 390), -1, hut, density=0.8)
    b.plots_along(n1, _arc_pt(n1, -300, -310), _arc_pt(n1, -170, -330), -1, hut, density=0.6)
    b.plots_along(n2, _arc_pt(n2, 180, -400), _arc_pt(n2, 300, -260), +1, hut, density=0.6)

    # ---------- укрытия на точках ----------
    for (n, x, z, rr) in POINTS:
        b.cover_point(n, x, z, rr, need=340)

    # ---------- поля ----------
    b.field(-640, -320, -540, -160, "sunflower")
    b.field(-380, -260, -280, -150, "wheat[age=7]", rows_x=False)
    b.field(-380, 160, -280, 250, "sunflower", rows_x=False)
    b.field(-620, 160, -540, 300, "wheat[age=7]")
    b.field(-640, 360, -560, 470, "hay")
    b.field(-360, -520, -200, -420, "sunflower")
    b.field(-180, -620, -90, -520, "plowed")
    b.field(-420, 520, -300, 620, "wheat[age=7]")
    b.field(-160, 470, -60, 560, "sunflower", rows_x=False)
    b.field(150, -620, 300, -540, "wheat[age=7]")
    b.field(340, -380, 430, -280, "sunflower", rows_x=False)
    b.field(560, -460, 660, -300, "plowed")
    b.field(330, -60, 420, 60, "sunflower")
    b.field(560, 60, 660, 160, "wheat[age=7]")
    b.field(350, 150, 450, 240, "hay")
    b.field(120, 520, 260, 620, "sunflower")
    b.field(380, 450, 520, 560, "wheat[age=7]", rows_x=False)
    b.field(560, 300, 660, 460, "meadow")
    b.field(-90, -380, -10, -300, "meadow")
    # лесополосы: вдоль дорог и по межам полей
    for rd, a0, a1 in ((main, 0, _arc(main, -480)), (main, _arc(main, 540), main.length), (n1, 0, n1.length * 0.6),
                       (n2, n2.length * 0.4, n2.length), (s1, 0, s1.length * 0.3), (s1, s1.length * 0.75, s1.length),
                       (rail, 0, rail.length * 0.4), (rail, rail.length * 0.6, rail.length)):
        b.tree_line(rd, a0, a1, +1, [("poplar", 3), ("oak", 2), ("acacia", 2)], spacing=6)
        b.tree_line(rd, a0, a1, -1, [("poplar", 3), ("oak", 2), ("acacia", 2)], spacing=7)
    for (x0, z0, x1, z1) in ((-640, -150, -540, -150), (-380, -270, -280, -270), (-640, 310, -540, 310),
                             (150, -530, 300, -530), (330, 70, 420, 70), (560, 50, 660, 50), (380, 440, 520, 440),
                             (-420, 510, -300, 510), (-360, -410, -200, -410), (120, 510, 260, 510)):
        _belt(b, x0, z0, x1, z1)
    # сёла в садах
    b.scatter(-330, -240, -130, 160, 160, [("apple", 3), ("acacia", 3), ("oak", 2), ("poplar", 1)])
    b.scatter(140, -260, 360, 260, 160, [("apple", 3), ("acacia", 3), ("oak", 2), ("poplar", 1)])
    # байрачные рощи: по склонам яра и балок
    grove = [("oak", 4), ("acacia", 1), ("birch", 1)]
    for (x0, z0, x1, z1) in ((-120, -800, 120, -560), (-150, 120, 150, 380), (-150, 460, 150, 800),
                             (-340, 330, -80, 440), (60, 400, 320, 500), (100, -160, 340, -80),
                             (-300, -660, -40, -560), (-320, 590, -60, 680), (60, 660, 340, 740),
                             (60, -460, 400, -300)):
        b.forest(x0, z0, x1, z1, grove, spacing=5, thresh=0.05, bushes=0.35)
    # редкие рощи в степи
    b.forest(-700, -700, -560, -560, grove, spacing=5, thresh=-0.1)
    b.forest(560, 560, 720, 720, grove, spacing=5, thresh=-0.1)
    b.forest(-720, 560, -600, 720, grove, spacing=5, thresh=-0.1)
    b.forest(600, -720, 720, -600, grove, spacing=5, thresh=-0.1)
    # лес по краю мира — прячет край
    E = EXT
    edge = [("oak", 4), ("birch", 2), ("acacia", 1), ("poplar", 1)]
    for (x0, z0, x1, z1) in ((-E, -E, E, -730), (-E, 730, E, E), (-E, -E, -730, E), (730, -E, E, E)):
        b.forest(x0, z0, x1, z1, edge, spacing=4, thresh=-0.6, bushes=0.2)
    # фонари в сёлах
    for rd in (stW1, stW3, stE1, stE3):
        b.roadside(rd, 0, rd.length, every=30, things=("lamp", "pole"), side=+1)
    b.roadside(main, _arc(main, -330), _arc(main, -150), every=32, things=("lamp", "pole"), side=+1)
    b.roadside(main, _arc(main, 140), _arc(main, 380), every=32, things=("lamp", "pole"), side=+1)
    b.chalk_slopes()
    _war_props(b)
    b.fix_lilies()


def _arc(road, x):
    """Длина дуги дороги у мировой координаты x (для дорог с запада на восток)."""
    i = int(np.argmin(np.abs(road.P[:, 0] - x)))
    return float(road.arc[i])


def _arc_pt(road, x, z):
    i = int(np.argmin(np.hypot(road.P[:, 0] - x, road.P[:, 1] - z)))
    return float(road.arc[i])


def _belt(b: Builder, x0, z0, x1, z1, rows=2):
    """Лесополоса по меже: 2 ряда тополей/акаций/дубов вдоль отрезка."""
    L = math.hypot(x1 - x0, z1 - z0)
    tx, tz = (x1 - x0) / L, (z1 - z0) / L
    nx, nz = -tz, tx
    for k in range(rows):
        off = (k - (rows - 1) / 2) * 5
        a = 0.0
        while a < L:
            x = x0 + tx * a + nx * off
            z = z0 + tz * a + nz * off
            b.tree_at(x, z, b.rng.choice(["poplar", "poplar", "acacia", "oak", "birch"]))
            a += 5 + b.rng.randint(0, 2)


def _war_props(b: Builder):
    """Следы боёв: брошенные машины у дорог, мешки на дамбе и у виадука, hesco у мехдвора."""
    from .. import deco
    from ..struct import Struct
    p = b.p
    r = b.rng
    spots = [(-160, 30), (-10, 40), (120, -12), (300, 8), (-300, -300), (450, -60), (-30, 410), (470, -400),
             (-470, 40)]
    for (x, z) in spots:
        s = Struct(p.pal, 3, 3, 3, 0)
        deco.dd_put(s, r.choice(deco.CARS), 1, 0, 1, r.choice(["north", "south", "east", "west"]), force=True)
        p.place(s, x - 1, p.height_at(x, z) + 1, z - 1, name="машина")
    # мешки на концах дамбы и у западного устоя виадука
    for (x, z, f) in ((-70, 58, "east"), (-60, 72, "east"), (45, -4, "west"), (52, -18, "west"),
                      (-45, -470, "east"), (-45, -490, "east"), (112, -470, "west"), (112, -490, "west")):
        s = Struct(p.pal, 3, 3, 2, 0)
        deco.dd_put(s, "sandbag", 1, 0, 1, f, force=True)
        p.place(s, x - 1, p.height_at(x, z) + 1, z - 1, name="мешки")
    for (x, z) in ((-280, -270), (-300, -265), (450, -110), (505, -105)):
        s = Struct(p.pal, 2, 2, 2, 0)
        deco.dd_put(s, "hesco", 0, 0, 0, "north", force=True)
        p.place(s, x, p.height_at(x, z) + 1, z, name="hesco")
