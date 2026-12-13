"""Проверки генератора без игры: дома проходимы, точки с укрытиями, дороги связаны, базы ровные.

    py -3 -m unittest discover -s tools/mapgen/tests        (из корня репозитория, ~1 мин)
"""

from __future__ import annotations

import math
import os
import random
import sys
import unittest
from collections import deque

import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))

from mapgen import anvil, buildings as B, nbt  # noqa: E402
from mapgen.anvil import Palette  # noqa: E402
from mapgen.houses import build_house  # noqa: E402
from mapgen.themes import VILLAGE_EE  # noqa: E402
from mapgen.walk import check_struct  # noqa: E402
from mapgen.world import MAIN, ROAD, connect  # noqa: E402
from mapgen.yards import Plot, plot_size  # noqa: E402


class FormatTest(unittest.TestCase):
    def test_nbt_roundtrip(self):
        root = {"a": nbt.Int(5), "s": "текст", "l": nbt.List(8, ["x", "y"]), "arr": nbt.LongArray([1, -2, 3])}
        back = nbt.loads(nbt.dumps(root))
        self.assertEqual(back["a"], 5)
        self.assertEqual(back["s"], "текст")

    def test_pack_unpack(self):
        rng = np.random.default_rng(1)
        for bits in (4, 5, 7, 9):
            idx = rng.integers(0, 1 << bits, 4096)
            self.assertTrue((anvil.unpack(anvil._pack(idx, bits), bits)[:4096] == idx).all())

    def test_fence_connect(self):
        pal = Palette()
        vol = np.zeros((3, 3, 3), dtype=np.uint16)
        f = pal.id("oak_fence")
        vol[1, 1, 0] = f
        vol[1, 1, 1] = f
        vol[1, 1, 2] = pal.id("stone")
        connect(vol, pal)
        self.assertIn("east=true", pal.states[vol[1, 1, 0]])
        self.assertIn("east=true", pal.states[vol[1, 1, 1]])
        self.assertIn("west=true", pal.states[vol[1, 1, 1]])


class HousesTest(unittest.TestCase):
    """Каждая клетка пола каждой комнаты достижима с улицы и обратно (BFS шагами игрока)."""

    def test_houses_walkable(self):
        pal = Palette()
        for kind in ("hata", "dom", "kirpich2", "dacha"):
            for seed in range(25):
                s = build_house(pal, random.Random(seed), VILLAGE_EE, kind)
                pr, _ = check_struct(s, pal)
                self.assertEqual(pr, [], f"{kind} seed={seed}: {pr[:5]}")

    def test_base_tents_walkable(self):
        from mapgen.bases import tent
        pal = Palette()
        for kind in ("hq", "barracks"):
            for W, D in ((7, 7), (9, 7), (11, 9)):
                for seed in range(4):
                    s = tent(pal, random.Random(seed), W, D, kind=kind)
                    pr, _ = check_struct(s, pal)
                    self.assertEqual(pr, [], f"палатка {kind} {W}x{D} seed={seed}: {pr[:5]}")

    def test_plots_walkable(self):
        pal = Palette()
        for kind in ("hata", "dom", "kirpich2", "dacha"):
            for seed in range(12):
                r = random.Random(seed * 7 + 1)
                PW, PD = plot_size(r, kind)
                p = Plot(pal, r, VILLAGE_EE, kind, PW, PD)
                s = p.build()
                pr, _ = check_struct(s, pal, start=(p.gate_x, 0, PD - 2))
                self.assertEqual(pr, [], f"усадьба {kind} seed={seed}: {pr[:5]}")

    def test_houses_not_empty(self):
        """Комнаты обставлены: в доме не меньше 6 предметов мебели (не «коробка с кроватью»)."""
        pal = Palette()
        furn = ("doomsday", "bed", "chest", "barrel", "bookshelf", "stairs", "lantern", "carpet", "furnace", "smoker",
                "cauldron", "flower_pot", "composter", "lectern", "loom")
        for kind in ("hata", "dom", "kirpich2"):
            for seed in range(10):
                s = build_house(pal, random.Random(seed), VILLAGE_EE, kind)
                ids = np.unique(s.a[s.a > 0])
                names = [pal.states[i] for i in ids]
                cnt = sum(int((s.a == i).sum()) for i, n in zip(ids, names) if any(k in n for k in furn))
                self.assertGreaterEqual(cnt, 6, f"{kind} seed={seed}")


class BuildingsTest(unittest.TestCase):
    def test_special_buildings_walkable(self):
        pal = Palette()
        makers = {
            "school": lambda r: B.public(pal, r, VILLAGE_EE, "school", 34, 13, 2),
            "selsovet": lambda r: B.public(pal, r, VILLAGE_EE, "selsovet", 20, 11, 2),
            "shop": lambda r: B.public(pal, r, VILLAGE_EE, "shop", 14, 10, 1),
            "elevator": lambda r: B.elevator(pal, r),
            "barn": lambda r: B.barn(pal, r),
            "garages": lambda r: B.garages(pal, r),
            "construction": lambda r: B.construction(pal, r),
        }
        for name, mk in makers.items():
            for seed in range(4):
                s = mk(random.Random(seed))
                pr, _ = check_struct(s, pal)
                self.assertEqual(pr, [], f"{name} seed={seed}: {pr[:5]}")

    def test_elevator_top_reachable(self):
        """На верх башни элеватора можно подняться пешком (винтовая лестница)."""
        pal = Palette()
        s = B.elevator(pal, random.Random(3))
        _, fwd = check_struct(s, pal)
        top = max(iy for (_, iy, _) in fwd) + s.ylo
        self.assertGreater(top, 30)


class VehiclePadsTest(unittest.TestCase):
    """Площадок в мейне хватает всей технике любой дивизии (одна машина на площадку — DivisionPlan)."""

    AIR = {"HELI_TRANSPORT", "HELI_ATTACK", "CAS_FIGHTER"}

    def _divisions(self):
        import glob
        import tomllib
        root = os.path.join(os.path.dirname(__file__), "..", "..", "..", "content", "factions")
        for f in glob.glob(os.path.join(root, "*", "divisions", "*.toml")):
            with open(f, "rb") as fh:
                d = tomllib.load(fh)
            g = sum(v["count"] for v in d.get("vehicles", []) if v["role"] not in self.AIR)
            a = sum(v["count"] for v in d.get("vehicles", []) if v["role"] in self.AIR)
            yield os.path.basename(os.path.dirname(os.path.dirname(f))) + "/" + os.path.basename(f), d, g, a

    def test_main_pads_fit_every_division(self):
        from mapgen.mapcfg import MAIN_ROLES
        g_pads, a_pads = sum(r != "AIR" for r in MAIN_ROLES), MAIN_ROLES.count("AIR")
        divs = list(self._divisions())
        self.assertTrue(divs, "дивизии не найдены")
        for name, _, g, a in divs:
            self.assertLessEqual(g, g_pads, f"{name}: {g} наземных, площадок {g_pads}")
            self.assertLessEqual(a, a_pads, f"{name}: {a} воздушных, площадок {a_pads}")

    def test_micro_pads_fit_small_divisions(self):
        from mapgen.mapcfg import MICRO_ROLES
        g_pads, a_pads = sum(r != "AIR" for r in MICRO_ROLES), MICRO_ROLES.count("AIR")
        for name, d, g, a in self._divisions():
            sizes = d.get("map_sizes", "")
            if sizes and "SMALL" not in sizes:
                continue
            self.assertLessEqual(g, g_pads, f"{name}: {g} наземных, площадок «Плацдарма» {g_pads}")
            self.assertLessEqual(a, a_pads, f"{name}: {a} воздушных, площадок «Плацдарма» {a_pads}")


class MapPlanTest(unittest.TestCase):
    """Общие проверки плана карты; подклассы задают MAP (каждая карта генератора)."""
    MAP = "zarechye"

    @classmethod
    def setUpClass(cls):
        sys.path.insert(0, os.path.dirname(HERE))
        from gen import make_plan
        cls.spec, cls.plan, cls.b = make_plan(cls.MAP)

    def _near_road(self, x, z, r):
        p = self.plan
        a, b = p.iz(z - r), p.iz(z + r)
        c, d = p.ix(x - r), p.ix(x + r)
        zz, xx = np.nonzero(p.zone[a:b, c:d] == ROAD)
        return [(int(i + a), int(k + c)) for i, k in zip(zz, xx)]

    def test_roads_connected(self):
        """Из синей базы по дорогам (вкл. мосты) — до красной базы и каждой точки."""
        p = self.plan
        road = (p.zone == ROAD) | (p.zone == MAIN)  # по ровной базе машина проедет
        bx, bz, br = self.spec.MAINS["BLUE"]
        start = self._near_road(bx, bz, br)[0]
        seen = np.zeros_like(road)
        q = deque([start])
        seen[start] = True
        while q:
            i, k = q.popleft()
            for di, dk in ((1, 0), (-1, 0), (0, 1), (0, -1), (1, 1), (1, -1), (-1, 1), (-1, -1)):
                a, b = i + di, k + dk
                if 0 <= a < p.n and 0 <= b < p.n and road[a, b] and not seen[a, b]:
                    seen[a, b] = True
                    q.append((a, b))
        targets = [("RED", *self.spec.MAINS["RED"])] + [(n, x, z, r) for (n, x, z, r) in self.spec.POINTS]
        bad = [n for (n, x, z, r) in targets if not any(seen[c] for c in self._near_road(x, z, r + 20))]
        self.assertEqual(bad, [], "нет дороги до точек")

    def test_mains_flat(self):
        p = self.plan
        xs, zs = p.grid.coords()
        for team, (x, z, r) in self.spec.MAINS.items():
            m = np.hypot(xs[None, :] - x, zs[:, None] - z) <= r
            h = np.round(p.h[m])
            self.assertLessEqual(float(h.max() - h.min()), 1.0, f"база {team} не ровная")
            self.assertTrue((p.water[m] <= p.h[m]).all(), f"вода на базе {team}")

    def test_mains_dressed(self):
        """База — лагерь: палатки, штаб, HESCO; место появления и площадки техники свободны."""
        from mapgen.mapcfg import MAIN_ROLES, _pads
        p = self.plan
        for team, (x, z, r) in self.spec.MAINS.items():
            near = [pl for pl in p.places if math.hypot(pl.x + pl.s.w / 2 - x, pl.z + pl.s.d / 2 - z) <= r]
            names = [pl.name for pl in near]
            self.assertGreaterEqual(names.count("палатка"), 5, f"база {team}: мало палаток")
            self.assertIn("штаб", names, f"база {team}: нет штаба")
            self.assertGreaterEqual(names.count("hesco"), 60, f"база {team}: нет периметра")
            keep = [(x, z, 7)] + [(pd["x"], pd["z"], 6) for pd in
                                  _pads(p, x, z, MAIN_ROLES, 1 if x < 0 else -1, spacing=13)]
            for pl in near:
                for (kx, kz, kr) in keep:
                    cx = min(max(kx, pl.x), pl.x + pl.s.w - 1)
                    cz = min(max(kz, pl.z), pl.z + pl.s.d - 1)
                    self.assertGreater(math.hypot(cx - kx, cz - kz), kr,
                                       f"база {team}: {pl.name} у ({pl.x},{pl.z}) на месте появления/площадке")

    def test_points_have_cover(self):
        """В каждой точке есть постройки — укрытия (не голое поле)."""
        from mapgen.mapcfg import footprint_map
        p = self.plan
        fp = footprint_map(p)
        xs, zs = p.grid.coords()
        bad = {}
        for (n, x, z, r) in self.spec.POINTS:
            m = np.hypot(xs[None, :] - x, zs[:, None] - z) <= r
            c = int((fp[m] == 1).sum())
            if c <= 300:
                bad[n] = c
        self.assertEqual(bad, {}, "мало укрытий в точках")

    def test_mode_distances(self):
        """«Плацдарм» и «Разминка»: 250–400 блоков от базы до ближайшей точки (как ModeLayoutTest)."""
        for lane, names in self.spec.LANES.items():
            self.assertEqual(len(names), 5, lane)
            self.assertTrue(all(n in {q[0] for q in self.spec.POINTS} for n in names), lane)
        pts = {n: (x, z) for (n, x, z, _) in self.spec.POINTS}
        for team in ("BLUE", "RED"):
            mx, mz, _ = self.spec.MICRO[team]
            d = min(np.hypot(pts[n][0] - mx, pts[n][1] - mz) for n in self.spec.MICRO["points"])
            self.assertTrue(250 <= d <= 400, f"micro {team}: {d:.0f}")
            wx, wz, _ = self.spec.WARMUP[team]
            px, pz = pts[self.spec.WARMUP["point"]]
            d = np.hypot(px - wx, pz - wz)
            self.assertTrue(250 <= d <= 400, f"warmup {team}: {d:.0f}")


class NovoselkiPlanTest(MapPlanTest):
    MAP = "novoselki"

    def test_town_buildings_walkable(self):
        """Каждая поставленная трёхэтажка, больница, школа и т. п. проходима на всех этажах."""
        pal = self.plan.pal
        kinds = ("apartments", "hospital", "rayon", "school", "post", "busstation", "clinic", "office", "shop")
        seen = 0
        for pl in self.plan.places:
            if getattr(pl.s.meta, "kind", None) in kinds:
                pr, _ = check_struct(pl.s, pal)
                self.assertEqual(pr, [], f"{pl.name} у ({pl.x},{pl.z}): {pr[:5]}")
                seen += 1
        self.assertGreater(seen, 25)

    def test_apartment_blocks(self):
        names = [pl.name for pl in self.plan.places]
        self.assertGreaterEqual(names.count("трёхэтажка"), 10)
        self.assertGreaterEqual(names.count("пятиэтажка"), 4)
        for n in ("больница", "райисполком", "школа", "автостанция", "рынок"):
            self.assertIn(n, names)

    def test_town_structures_walkable(self):
        from mapgen import town as T
        pal = Palette()
        for name, mk in (("котельная", T.boiler_house), ("рынок", T.market)):
            for seed in range(3):
                pr, _ = check_struct(mk(pal, random.Random(seed)), pal)
                self.assertEqual(pr, [], f"{name} seed={seed}: {pr[:5]}")
        for e in (2, 3, 4):
            for fl in (3, 4):
                for seed in range(3):
                    s = T.apartments(pal, random.Random(seed), VILLAGE_EE, e, fl)
                    pr, fwd = check_struct(s, pal)
                    self.assertEqual(pr, [], f"дом {e} подъезда {fl} эт. seed={seed}: {pr[:5]}")
                    top = max(iy for (_, iy, _) in fwd) + s.ylo
                    self.assertGreaterEqual(top, fl * 4, "на крышу не выйти")


class KrutoyYarPlanTest(MapPlanTest):
    MAP = "krutoy_yar"

    def test_yar_deep(self):
        """Яр глубокий: от бровки до дна 35+ блоков у виадука и выше мельницы, обрывы круче 2 блоков на блок."""
        p = self.plan
        for (x, z) in ((35, -480), (40, 350), (60, 170)):
            row = p.h[p.iz(z), p.ix(x - 130):p.ix(x + 130)]
            self.assertGreaterEqual(float(row.max() - row.min()), 35, f"мелко у ({x},{z})")
        self.assertGreater(float(self.b.slope.max()), 2.0, "нет обрывов")

    def test_viaduct_and_dam(self):
        names = [pl.name for pl in self.plan.places]
        self.assertTrue(any(n.startswith("виадук") for n in names), "нет виадука")
        self.assertTrue((self.plan.water > 0).sum() > 5000, "нет ставка")
        main = self.b.roads["main"]
        self.assertGreaterEqual(float(main.prof.min()), 75, "главная дорога ныряет в яр — дамба низкая")

    def test_steppe_buildings_walkable(self):
        from mapgen import steppe as S
        from mapgen.themes import STEPPE_YAR
        pal = Palette()
        for mk in (S.windmill, S.watermill, S.sluice, S.crusher, S.field_camp, S.kosara):
            for seed in range(3):
                s = mk(pal, random.Random(seed))
                pr, fwd = check_struct(s, pal)
                self.assertEqual(pr, [], f"{mk.__name__} seed={seed}: {pr[:5]}")
        # на ветряк (галерея) и дробилку (крыша) можно залезть
        _, fwd = check_struct(S.windmill(pal, random.Random(1)), pal)
        self.assertGreaterEqual(max(iy for (_, iy, _) in fwd) - 1, 8)
        _, fwd = check_struct(S.crusher(pal, random.Random(1)), pal)
        self.assertGreaterEqual(max(iy for (_, iy, _) in fwd) - 1, 20)
        for kind in ("hata", "dom", "kirpich2", "dacha"):
            for seed in range(8):
                s = build_house(pal, random.Random(seed), STEPPE_YAR, kind)
                pr, _ = check_struct(s, pal)
                self.assertEqual(pr, [], f"степь {kind} seed={seed}: {pr[:5]}")


if __name__ == "__main__":
    unittest.main()


DD_JAR = os.path.join(os.environ.get("APPDATA", ""), "PrismLauncher", "instances", "1.20.1", "minecraft", "mods",
                      "doomsday_decoration-1.1.3-forge-1.20.1.jar")


@unittest.skipUnless(os.path.exists(DD_JAR), "нет jar Doomsday Decoration")
class DoomsdayAxesTest(unittest.TestCase):
    """Клетки, которые генератор отводит модели Doomsday, совпадают с её JSON-моделью (facing=north, без поворота):
    не путаем оси — двухклеточная кровать тянется к стене, стол влево, и т. д."""

    @classmethod
    def setUpClass(cls):
        import json
        import zipfile
        cls.z = zipfile.ZipFile(DD_JAR)
        cls.json = json

    def _elements(self, name):
        path = f"assets/doomsday_decoration/models/block/{name}.json"
        seen = set()
        while path and path not in seen:
            seen.add(path)
            try:
                m = self.json.loads(self.z.read(path))
            except KeyError:
                return None
            if m.get("elements"):
                return m["elements"]
            par = m.get("parent", "")
            path = f"assets/doomsday_decoration/models/{par.split(':')[1]}.json" if par.startswith("doomsday_decoration:") else None
        return None

    def _cells(self, el):
        """Клетки, в которые заходит модель хотя бы на 4/16 (мелкие выступы ручек не считаем)."""
        cells = set()
        for e in el:
            for cx in range(-2, 3):
                for cz in range(-2, 3):
                    ox = min(e["to"][0], cx * 16 + 16) - max(e["from"][0], cx * 16)
                    oz = min(e["to"][2], cz * 16 + 16) - max(e["from"][2], cz * 16)
                    if ox >= 4 and oz >= 4:
                        cells.add((cx, cz))
        return cells

    def test_footprints_match_models(self):
        from mapgen import deco
        from mapgen.furnish import DDS
        bad = []
        for table in (DDS, deco.OUT):
            for name, (cells, _h) in table.items():
                el = self._elements(name)
                if not el:
                    continue
                model = self._cells(el)
                if not model <= set(cells):
                    bad.append(f"{name}: модель {sorted(model)} ⊄ отведено {sorted(cells)}")
        self.assertEqual(bad, [])

    def test_chairs_face_where_told(self):
        """Спинка стула — с противоположной стороны от взгляда сидящего (по высоким элементам модели)."""
        from mapgen.furnish import chair
        for name in ("chair", "plasticchair", "foldingchair", "office_chair", "classroomchairs"):
            el = self._elements(name)
            top = max(e["to"][1] for e in el)
            hi = [e for e in el if e["from"][1] >= 0.55 * top]
            back_z = sum((e["from"][2] + e["to"][2]) / 2 for e in hi) / len(hi)
            back = "south" if back_z > 8 else "north"  # где спинка при facing=north
            st = chair(name, "north")
            facing = st.split("facing=")[1].rstrip("]")
            # при facing=north спинка на back; при развороте на 180° — наоборот
            back_now = back if facing == "north" else {"north": "south", "south": "north"}[back]
            self.assertEqual(back_now, "south", f"{name}: смотрит не туда ({st})")
