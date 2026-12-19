package com.pigeostudios.pwp.warfare.training;

import static org.junit.jupiter.api.Assertions.*;

import com.pigeostudios.pwp.warfare.duel.DuelDesign;
import com.pigeostudios.pwp.warfare.duel.DuelRules;
import com.pigeostudios.pwp.warfare.training.LobbyRange.Area;
import com.pigeostudios.pwp.warfare.training.LobbyRange.Lane;
import com.pigeostudios.pwp.warfare.training.LobbyRange.Material;
import com.pigeostudios.pwp.warfare.training.LobbyRange.Pad;
import com.pigeostudios.pwp.warfare.training.LobbyRange.Shape;
import com.pigeostudios.pwp.warfare.training.LobbyRange.Zone;
import com.pigeostudios.pwp.warfare.training.RangeTargets.Spec;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Мир лобби: хаб, пехотное стрельбище, танкодром — мишени, валы, площадки, трасса, переносы, чанки, починка. */
class LobbyRangeTest {
    private static final int G = -61; // суперплоский мир: трава на y = −61
    private static final LobbyRange R = LobbyRange.at(G);

    // ------------------------------------------------------------ зоны

    @Test
    void atRangeMatchesZones() {
        for (Zone z : Zone.values()) {
            double[] at = R.spawn(z);
            assertEquals(
                    z == Zone.INFANTRY || z == Zone.TANKS, LobbyRange.atRange(at[0], at[2]), "точка переноса: " + z);
            assertEquals(z != Zone.HUB, LobbyRange.quiet(at[0], at[2]), "тихо на стрельбищах: " + z);
        }
        // каждая клетка: «на стрельбище» ровно там, где зона пехоты или танкодрома
        for (Area a : R.areas())
            for (int x = a.x0(); x <= a.x1(); x += 3)
                for (int z = a.z0(); z <= a.z1(); z += 3) {
                    Zone zone = R.zoneAt(x, z);
                    assertEquals(zone == Zone.INFANTRY || zone == Zone.TANKS, LobbyRange.atRange(x + 0.5, z + 0.5));
                }
        assertFalse(LobbyRange.atRange(0.5, 0.5), "хаб");
    }

    @Test
    void zonesApartAndHubBetween() {
        assertTrue(LobbyRange.infMinZ() > LobbyRange.HUB_HALF + 50, "пехота далеко от хаба");
        assertTrue(LobbyRange.tankMaxZ() < -LobbyRange.HUB_HALF - 50, "танкодром далеко от хаба, с другой стороны");
        List<Area> areas = R.areas();
        for (int i = 0; i < areas.size(); i++)
            for (int j = i + 1; j < areas.size(); j++) assertFalse(overlap(areas.get(i), areas.get(j)), i + "×" + j);
    }

    @Test
    void zoneSpawnsStandOnFloorInTheirZone() {
        for (Zone z : Zone.values()) {
            double[] s = R.spawn(z);
            int x = (int) Math.floor(s[0]), zz = (int) Math.floor(s[2]);
            assertEquals(G + 1, s[1], 1e-9);
            assertEquals(z, R.zoneAt(x, zz), "перенос в свою зону: " + z);
            assertEquals(Material.FLOOR, R.materialAt(x, G, zz), z + ": под ногами пол");
            assertEquals(Material.AIR, R.materialAt(x, G + 1, zz), z + ": ноги");
            assertEquals(Material.AIR, R.materialAt(x, G + 2, zz), z + ": голова");
        }
        assertArrayEquals(R.spawn(Zone.HUB), R.spawn());
    }

    @Test
    void hubHasExitsTowardBothZones() {
        int h = LobbyRange.HUB_HALF;
        assertEquals(Material.WALL, R.materialAt(h, G + 1, 5), "ограда");
        assertEquals(Material.AIR, R.materialAt(0, G + 1, h), "проход к пехоте");
        assertEquals(Material.AIR, R.materialAt(0, G + 1, -h), "проход к танкодрому");
        assertEquals(Material.PATH, R.materialAt(0, G, h + 30), "тропа к пехоте");
        assertEquals(Material.PATH, R.materialAt(0, G, -h - 30), "тропа к танкодрому");
    }

    // ------------------------------------------------------------ пехота

    @Test
    void lanesLeftToRightStaticThenMoving() {
        List<Lane> lanes = LobbyRange.lanes();
        assertEquals(LobbyRange.DISTANCES.length + LobbyRange.MOVING.length, lanes.size());
        assertTrue(LobbyRange.DISTANCES.length >= 16, "дорожек на толпу");
        for (int i = 1; i < lanes.size(); i++) {
            assertTrue(lanes.get(i).x0() > lanes.get(i - 1).x1() - 1, "дорожки не наезжают");
            assertTrue(lanes.get(i).centerX() > lanes.get(i - 1).centerX());
        }
        for (int i = 1; i < LobbyRange.DISTANCES.length; i++)
            assertTrue(LobbyRange.DISTANCES[i] >= LobbyRange.DISTANCES[i - 1], "дальности растут слева направо");
        assertTrue(lanes.get(lanes.size() - 1).moving());
    }

    @Test
    void infantryTargetPerLaneAtItsDistanceFacingShooter() {
        List<Lane> lanes = LobbyRange.lanes();
        List<Spec> targets = LobbyRange.infantryTargets();
        assertEquals(lanes.size(), targets.size());
        for (int i = 0; i < lanes.size(); i++) {
            Lane l = lanes.get(i);
            Spec t = targets.get(i);
            double[] at = RangeTargets.positionAt(t, 0);
            assertEquals(l.distance(), at[1] - LobbyRange.INF_SHOOTER_Z, 1.0, "мишень на дальности дорожки");
            assertEquals(LobbyRange.TARGET_YAW, t.facing(1, 0), "лицом к стрелку, даже на ходу");
            if (!l.moving()) assertEquals(l.centerX(), at[0], 1e-9);
        }
    }

    @Test
    void movingTargetsStayInTheirLanes() {
        List<Lane> lanes = LobbyRange.lanes();
        List<Spec> targets = LobbyRange.infantryTargets();
        for (int i = 0; i < lanes.size(); i++) {
            Lane l = lanes.get(i);
            if (!l.moving()) {
                assertArrayEquals(
                        RangeTargets.positionAt(targets.get(i), 0), RangeTargets.positionAt(targets.get(i), 9999));
                continue;
            }
            for (long t = 0; t < 20 * 60; t += 7) {
                double x = RangeTargets.positionAt(targets.get(i), t)[0];
                assertTrue(x > l.x0() && x < l.x1() + 1, "в своей дорожке: " + x);
            }
        }
    }

    @Test
    void boardAndBermBehindEveryInfantryTarget() {
        for (Spec t : LobbyRange.infantryTargets()) {
            for (long tick : new long[] {0, 77, 300}) {
                double[] at = RangeTargets.positionAt(t, tick);
                int x = (int) Math.floor(at[0]), z = (int) Math.floor(at[1]);
                assertEquals(Material.AIR, R.materialAt(x, G + 1, z), "над мишенью пусто");
                assertNotEquals(Material.AIR, R.materialAt(x, G, z), "под мишенью земля");
                assertEquals(Material.BERM, R.materialAt(x, G + 2, z + 2), "вал за мишенью " + x + "," + z);
            }
            double[] at = RangeTargets.positionAt(t, 0);
            assertEquals(
                    Material.BOARD,
                    R.materialAt((int) Math.floor(at[0]), G + 2, (int) Math.floor(at[1]) + 1),
                    "светлый щит за мишенью");
        }
    }

    @Test
    void parapetLowEnoughToShootOver() {
        for (Lane l : LobbyRange.lanes()) {
            int x = (int) Math.floor(l.centerX());
            assertEquals(Material.PARAPET, R.materialAt(x, G + 1, LobbyRange.INF_PARAPET_Z));
            assertEquals(Material.AIR, R.materialAt(x, G + 2, LobbyRange.INF_PARAPET_Z), "глаза над бруствером");
            assertEquals(Material.AIR, R.materialAt(x, G + 1, LobbyRange.INF_SHOOTER_Z), "где стоит стрелок");
        }
    }

    // ------------------------------------------------------------ танкодром

    @Test
    void padsFreeFlatAndInsideTankZone() {
        List<Pad> pads = LobbyRange.pads();
        assertEquals(LobbyRange.PAD_COUNT, pads.size());
        for (Pad p : pads) {
            int x = (int) Math.floor(p.x()), z = (int) Math.floor(p.z());
            assertEquals(Zone.TANKS, R.zoneAt(x, z));
            assertTrue(LobbyRange.inTankZone(p.x(), p.z()));
            int half = LobbyRange.PAD_SIZE / 2;
            for (int dx = -half; dx <= half; dx++)
                for (int dz = -half; dz <= half; dz++) {
                    assertEquals(Material.PAD, R.materialAt(x + dx, G, z + dz), "площадка ровная");
                    for (int y = G + 1; y <= G + 4; y++)
                        assertEquals(Material.AIR, R.materialAt(x + dx, y, z + dz), "над площадкой пусто");
                }
        }
        for (int i = 1; i < pads.size(); i++)
            assertTrue(pads.get(i).x() - pads.get(i - 1).x() > LobbyRange.PAD_SIZE, "между машинами зазор");
    }

    @Test
    void hullsDownRangeBehindFireLineWithBerms() {
        List<Spec> hulls = LobbyRange.hullTargets().stream()
                .filter(h -> h.kind() == RangeTargets.Kind.HULL)
                .toList();
        assertEquals(LobbyRange.HULLS.length, hulls.size());
        for (int i = 0; i < hulls.size(); i++) {
            Spec h = hulls.get(i);
            double d = LobbyRange.TANK_FIRE_Z - h.z();
            assertTrue(d >= 74 && d <= 201, "75–200 м от рубежа: " + d);
            int x = (int) Math.floor(h.x()), z = (int) Math.floor(h.z());
            assertEquals(Material.AIR, R.materialAt(x, G + 2, z), "корпус стоит на свободной земле");
            assertEquals(Material.BERM, R.materialAt(x, G + 3, z - 6), "вал за корпусом");
            assertTrue(LobbyRange.inTankZone(h.x(), h.z()));
        }
    }

    @Test
    void layoutsFillEverySlotAndKeepAircraftOverField() {
        for (LobbyRange.Layout l : LobbyRange.Layout.values()) {
            List<Spec> ts = LobbyRange.hullTargets(l);
            List<Spec> ground =
                    ts.stream().filter(t -> t.kind() == RangeTargets.Kind.HULL).toList();
            assertEquals(LobbyRange.HULLS.length, ground.size(), l + ": корпус на каждом месте");
            for (int i = 0; i < ground.size(); i++) {
                assertFalse(ground.get(i).vehicle().isBlank(), l + ": вид машины на месте " + i);
                assertEquals(LobbyRange.hullTargets().get(i).x(), ground.get(i).x(), "места у всех раскладок одни");
                assertEquals(LobbyRange.hullTargets().get(i).z(), ground.get(i).z());
            }
            for (Spec a : ts) {
                if (a.kind() != RangeTargets.Kind.AIR) continue;
                assertTrue(com.pigeostudios.pwp.warfare.vehicles.VehicleCategory.isAir(a.vehicle()), l + ": " + a);
                assertTrue(a.height() > LobbyRange.CLEAR_HEIGHT, "выше расчищенного поля и валов: " + a.height());
                // весь путь — над огневой частью (там чанки держатся, на хаб не залетает)
                for (double[] at : new double[][] {{a.x(), a.z()}, {a.x2(), a.z2()}}) {
                    assertTrue(at[0] >= LobbyRange.tankFireMinX() && at[0] <= LobbyRange.tankFireMaxX() + 1, l + ": x");
                    assertTrue(at[1] < LobbyRange.TANK_FIRE_Z - 50 && at[1] >= LobbyRange.tankMinZ(), l + ": z");
                }
            }
        }
        assertTrue(
                LobbyRange.hullTargets(LobbyRange.Layout.AIR).stream()
                                .filter(t -> t.kind() == RangeTargets.Kind.AIR)
                                .count()
                        >= 3,
                "в «Авиации» — вертолёты и самолёт");
        assertTrue(LobbyRange.hullTargets(LobbyRange.Layout.AIR).stream()
                .anyMatch(t -> t.kind() == RangeTargets.Kind.AIR && t.moves()));
        assertEquals(LobbyRange.Layout.LIGHT, LobbyRange.Layout.parse(" light "));
        assertNull(LobbyRange.Layout.parse("nope"));
    }

    @Test
    void courseRingClearOfFireLaneAndPads() {
        RangeCourse c = LobbyRange.course();
        assertTrue(c.valid());
        RangeCourse.Gate start = c.gates().get(0);
        assertEquals(start, c.gates().get(c.gates().size() - 1), "старт = финиш");
        for (RangeCourse.Gate g : c.gates()) {
            assertTrue(LobbyRange.inTankZone(g.x(), g.z()), "ворота на танкодроме");
            assertTrue(g.x() + g.r() < -45, "ворота вне огневой полосы и стоянки: " + g.x());
            assertEquals(Material.TRACK, R.materialAt((int) Math.floor(g.x()), G, (int) Math.floor(g.z())), "колея");
        }
        // старт — ближайшие к стоянке ворота
        double best = Double.MAX_VALUE;
        for (RangeCourse.Gate g : c.gates()) best = Math.min(best, dist(g, LobbyRange.PAD_X0, LobbyRange.PAD_Z));
        assertEquals(best, dist(start, LobbyRange.PAD_X0, LobbyRange.PAD_Z), 1e-6);
    }

    @Test
    void vehicleLeavingTankZoneIsCaught() {
        assertFalse(LobbyRange.inTankZone(0.5, 0.5), "хаб");
        assertFalse(LobbyRange.inTankZone(0.5, LobbyRange.INF_SHOOTER_Z), "рубеж пехоты");
        assertFalse(LobbyRange.inTankZone(0.5, -LobbyRange.HUB_HALF - 5), "у входа в хаб");
        double[] t = R.spawn(Zone.TANKS);
        assertTrue(LobbyRange.inTankZone(t[0], t[2]));
    }

    // ------------------------------------------------------------ дуэльные комнатки

    private static final long[] SEEDS = {0, 1, 7, 42, -5, 123456789L, Long.MAX_VALUE, 2024};

    @Test
    void duelSlotsFarApartAndFindable() {
        assertTrue(LobbyRange.duelMinX() > 16 * LobbyRange.VIEW_DISTANCE, "арены за прорисовкой хаба");
        assertTrue(LobbyRange.duelMinX() > LobbyRange.infMaxX() + 16 * LobbyRange.VIEW_DISTANCE / 2);
        assertTrue(LobbyRange.DUEL_SLOTS >= DuelRules.MAX_ROOMS, "у каждой комнаты свой слот");
        int h = LobbyRange.DUEL_HALF;
        java.util.Set<Long> centers = new java.util.HashSet<>();
        for (int s = 0; s < LobbyRange.DUEL_SLOTS; s++) {
            int cx = LobbyRange.duelCenterX(s), cz = LobbyRange.duelCenterZ(s);
            centers.add(((long) cx << 32) ^ (cz & 0xffffffffL));
            assertEquals(s, LobbyRange.duelRoomAt(cx + 0.5, cz + 0.5));
            assertEquals(s, LobbyRange.duelRoomAt(cx - h + 0.1, cz + h + 0.9), "угол пола");
            assertEquals(s, LobbyRange.duelRoomAt(cx + h + 1.5, cz - h - 0.5), "стена — ещё арена");
            assertEquals(-1, LobbyRange.duelRoomAt(cx + h + 2.5, cz), "за стеной — уже нет");
            assertEquals(-1, LobbyRange.duelRoomAt(cx, cz - h - 2.5));
            assertNull(R.zoneAt(cx, cz), "арены не в зонах стрельбища");
            assertNull(R.materialAt(cx, G, cz), "общая починка арены не трогает");
            assertTrue(LobbyRange.quiet(cx, cz));
            assertFalse(LobbyRange.atRange(cx, cz), "арена — не стрельбище");
        }
        assertEquals(LobbyRange.DUEL_SLOTS, centers.size());
        assertTrue(LobbyRange.DUEL_STEP > 2 * (h + 2) + 4, "между аренами зазор");
        assertEquals(-1, LobbyRange.duelRoomAt(0.5, 0.5), "хаб");
        assertEquals(-1, LobbyRange.duelRoomAt(LobbyRange.DUEL_X0 - 1000, LobbyRange.DUEL_Z0));
    }

    @Test
    void everyDesignAndSeedFairAndPlayable() {
        int h = LobbyRange.DUEL_HALF;
        int slot = 5;
        int cx = LobbyRange.duelCenterX(slot), cz = LobbyRange.duelCenterZ(slot);
        for (DuelDesign d : DuelDesign.values())
            for (long seed : SEEDS) {
                DuelDesign t = d.theme(seed);
                String tag = d + "/" + seed;
                assertNotEquals(DuelDesign.GENERATED, t, "материалы — готового дизайна");
                // стены кругом, без прохода
                for (int k = -h - 1; k <= h + 1; k++)
                    for (int y = G + 1; y <= G + LobbyRange.DUEL_WALL_H; y++) {
                        assertEquals(t.wall, R.duelMaterialAt(slot, d, seed, cx + k, y, cz - h - 1), tag);
                        assertEquals(t.wall, R.duelMaterialAt(slot, d, seed, cx + k, y, cz + h + 1), tag);
                        assertEquals(t.wall, R.duelMaterialAt(slot, d, seed, cx - h - 1, y, cz + k), tag);
                        assertEquals(t.wall, R.duelMaterialAt(slot, d, seed, cx + h + 1, y, cz + k), tag);
                    }
                int[][] covers = d.covers(seed);
                assertTrue(covers.length >= 4, tag + ": есть укрытия");
                for (int[] c : covers) {
                    assertTrue(c[4] >= 1 && LobbyRange.DUEL_WALL_H - c[4] >= 3, tag + ": с укрытия не перепрыгнуть");
                    assertTrue(
                            c[0] >= -h + 1 && c[2] <= h - 1 && c[1] >= -h + 1 && c[3] <= h - 1,
                            tag + ": укрытие не вплотную к стене");
                }
                // одинаково у обеих сторон (поворот на 180° вокруг центра)
                for (int dx = -h; dx <= h; dx++)
                    for (int dz = -h; dz <= h; dz++) {
                        assertEquals(d.coverHeight(dx, dz, seed), d.coverHeight(-dx, -dz, seed), tag);
                        assertEquals(
                                R.duelMaterialAt(slot, d, seed, cx + dx, G + 1, cz + dz),
                                R.duelMaterialAt(slot, d, seed, cx - dx, G + 1, cz - dz));
                    }
                double[] a = R.duelSpawn(slot, 0), b = R.duelSpawn(slot, 1);
                for (double[] sp : new double[][] {a, b}) {
                    int x = (int) Math.floor(sp[0]), z = (int) Math.floor(sp[2]);
                    assertEquals(slot, LobbyRange.duelRoomAt(sp[0], sp[2]));
                    assertEquals(G + 1, sp[1], 1e-9);
                    assertEquals(t.floor, R.duelMaterialAt(slot, d, seed, x, G, z), tag + ": под ногами пол");
                    for (int dx = -1; dx <= 1; dx++)
                        for (int dz = -1; dz <= 1; dz++)
                            for (int y = G + 1; y <= G + 2; y++)
                                assertEquals(
                                        Material.AIR,
                                        R.duelMaterialAt(slot, d, seed, x + dx, y, z + dz),
                                        tag + ": вокруг места пусто");
                }
                assertTrue(a[2] < b[2], "хозяин — у южного торца");
                assertEquals(0, a[3], 1e-9);
                assertEquals(180, b[3], 1e-9);
                // с места на место по оси не простреливается: укрытие на высоте глаз (≈ G + 2.6)
                boolean blocked = false;
                int x = (int) Math.floor(a[0]);
                for (int z = (int) Math.floor(a[2]) + 1; z < (int) Math.floor(b[2]); z++)
                    if (R.duelMaterialAt(slot, d, seed, x, G + 2, z) == t.cover) blocked = true;
                assertTrue(blocked, tag + ": с места на место не простреливается");
            }
        assertEquals(DuelDesign.WAREHOUSE, DuelDesign.byId("нет такого"));
        assertEquals(DuelDesign.RUINS, DuelDesign.byId("ruins"));
        assertEquals(DuelDesign.values().length - 1, DuelDesign.fixed().length);
    }

    @Test
    void generatedLayoutFollowsSeed() {
        DuelDesign g = DuelDesign.GENERATED;
        assertArrayEquals(g.covers(42), g.covers(42), "то же зерно — та же планировка");
        java.util.Set<String> layouts = new java.util.HashSet<>();
        for (long seed = 0; seed < 30; seed++) layouts.add(java.util.Arrays.deepToString(g.covers(seed)));
        assertTrue(layouts.size() >= 25, "зёрна дают разные планировки: " + layouts.size());
        assertArrayEquals(
                DuelDesign.RUINS.covers(1), DuelDesign.RUINS.covers(99), "готовый дизайн от зерна не зависит");
    }

    @Test
    void arenaShapesStayInsideItsSlot() {
        for (int s = 0; s < LobbyRange.DUEL_SLOTS; s++)
            for (LobbyRange.Shape sh : R.duelRoomShapes(s, DuelDesign.GENERATED, s)) {
                int cx = LobbyRange.duelCenterX(s), cz = LobbyRange.duelCenterZ(s), e = LobbyRange.DUEL_HALF + 1;
                assertTrue(sh.minX() >= cx - e && sh.maxX() <= cx + e && sh.minZ() >= cz - e && sh.maxZ() <= cz + e);
                assertTrue(sh.minY() >= R.fieldMinY() && sh.maxY() <= R.fieldMaxY());
            }
    }

    // ------------------------------------------------------------ мир

    @Test
    void chunksCoverTargetsAndStayModest() {
        Set<Long> chunks = new HashSet<>();
        for (int[] c : LobbyRange.chunks()) chunks.add(key(c[0], c[1]));
        for (Spec t : all()) {
            double[] at = RangeTargets.positionAt(t, 0);
            assertTrue(
                    chunks.contains(key(
                            Math.floorDiv((int) Math.floor(at[0]), 16), Math.floorDiv((int) Math.floor(at[1]), 16))),
                    "чанк мишени держится загруженным");
        }
        for (Pad p : LobbyRange.pads())
            assertTrue(chunks.contains(
                    key(Math.floorDiv((int) Math.floor(p.x()), 16), Math.floorDiv((int) Math.floor(p.z()), 16))));
        assertEquals(chunks.size(), LobbyRange.chunks().size(), "без повторов");
        assertTrue(chunks.size() <= 260, "держим немного чанков: " + chunks.size());
    }

    @Test
    void lobbyViewDistanceShowsFarthestTarget() {
        assertTrue(
                LobbyRange.VIEW_DISTANCE >= LobbyRange.viewDistanceNeeded(),
                "нужно " + LobbyRange.viewDistanceNeeded() + " чанков");
    }

    @Test
    void shapesInsideTheirAreas() {
        for (Area a : R.areas())
            for (Shape s : a.shapes()) {
                assertTrue(s.minX() >= a.x0() && s.maxX() <= a.x1(), a.zone() + " " + s);
                assertTrue(s.minZ() >= a.z0() && s.maxZ() <= a.z1(), a.zone() + " " + s);
                assertTrue(s.minY() >= R.fieldMinY() && s.maxY() <= R.fieldMaxY(), s.toString());
            }
    }

    @Test
    void labelsUseLangKeysAndSitInZones() {
        List<LobbyRange.Label> labels = R.labels();
        assertTrue(labels.size() >= LobbyRange.lanes().size() + 6);
        for (LobbyRange.Label l : labels) {
            assertTrue(l.key().startsWith("gui.pwpwarfare.lobby_range."), l.key());
            assertNotNull(R.zoneAt((int) Math.floor(l.x()), (int) Math.floor(l.z())), "подпись в зоне: " + l);
        }
    }

    @Test
    void everyFieldBlockHasMaterialForRepair() {
        for (Area a : R.areas())
            for (int x = a.x0(); x <= a.x1(); x += 7)
                for (int z = a.z0(); z <= a.z1(); z += 11)
                    for (int y = R.fieldMinY(); y <= R.fieldMaxY(); y++)
                        assertNotNull(R.materialAt(x, y, z), x + "," + y + "," + z);
        assertNull(R.materialAt(LobbyRange.infMaxX() + 1, G, LobbyRange.INF_SHOOTER_Z), "вне поля — не чинить");
        assertNull(R.materialAt(0, R.fieldMaxY() + 1, 0));
        assertNull(R.materialAt(200, G, 60), "между зонами — не чинить");
    }

    private static List<Spec> all() {
        List<Spec> out = new java.util.ArrayList<>(LobbyRange.infantryTargets());
        for (LobbyRange.Layout l : LobbyRange.Layout.values()) out.addAll(LobbyRange.hullTargets(l));
        return out;
    }

    private static boolean overlap(Area a, Area b) {
        return a.x0() <= b.x1() && b.x0() <= a.x1() && a.z0() <= b.z1() && b.z0() <= a.z1();
    }

    private static double dist(RangeCourse.Gate g, double x, double z) {
        return Math.hypot(g.x() - x, g.z() - z);
    }

    private static long key(int cx, int cz) {
        return ((long) cx << 32) ^ (cz & 0xffffffffL);
    }
}
