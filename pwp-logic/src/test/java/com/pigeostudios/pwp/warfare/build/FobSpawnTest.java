package com.pigeostudios.pwp.warfare.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FobSpawnTest {
    @Test
    void habOnlyInBigModesWithLogistics() {
        assertTrue(FobSpawn.needsHab(false, false, true), "большой режим с грузовиком — как в Squad");
        assertFalse(FobSpawn.needsHab(true, false, true), "малый режим — спавн у рации");
        assertFalse(FobSpawn.needsHab(false, true, true), "стрельбище");
        assertFalse(FobSpawn.needsHab(false, false, false), "без логистики ФОБ с запасом — бункер не нужен");
    }

    @Test
    void scaleIsLinearFromTwoInTwentyToEightInEighty() {
        assertEquals(2, FobSpawn.enemiesNeeded(5), 1e-9);
        assertEquals(2, FobSpawn.enemiesNeeded(20), 1e-9);
        assertEquals(5, FobSpawn.enemiesNeeded(50), 1e-9);
        assertEquals(8, FobSpawn.enemiesNeeded(80), 1e-9);
        assertEquals(8, FobSpawn.enemiesNeeded(200), 1e-9);
    }

    @Test
    void overrunBySquadScale() {
        assertFalse(FobSpawn.habOverrun(null));
        assertFalse(FobSpawn.habOverrun(new double[] {3}), "один враг вплотную бункер не выключает");
        assertTrue(FobSpawn.habOverrun(new double[] {10, 19}), "двое в 20 блоках");
        assertTrue(FobSpawn.habOverrun(new double[] {20, 20}), "ровно на границе — выключен");
        assertFalse(FobSpawn.habOverrun(new double[] {10, 25}), "второй дальше 20 — мало");
        assertTrue(FobSpawn.habOverrun(new double[] {25, 26, 30}), "трое в 30");
        assertFalse(FobSpawn.habOverrun(new double[] {25, 26, 31}), "трое, но третий в 31 (нужно 3,1)");
        assertTrue(FobSpawn.habOverrun(new double[] {70, 71, 72, 73, 74, 75, 76, 80}), "восемь в 80");
        assertFalse(FobSpawn.habOverrun(new double[] {70, 71, 72, 73, 74, 75, 76, 81}), "восьмой за 80");
        assertFalse(FobSpawn.habOverrun(new double[] {79, 79, 79, 79, 79, 79, 79}), "семь в 79 — нужно почти 8");
        assertTrue(FobSpawn.habOverrun(new double[] {90, 15, 95, 12}), "порядок не важен");
        assertFalse(FobSpawn.habOverrun(new double[] {Double.NaN, 5}), "NaN не считается");
    }

    @Test
    void radioRuleIsTheOldOne() {
        assertTrue(FobSpawn.radioOverrun(3, 3));
        assertFalse(FobSpawn.radioOverrun(2, 3));
        assertTrue(FobSpawn.radioOverrun(1, 0), "порог не ниже одного");
    }

    @Test
    void reasonsInOrderRadioThenHabThenEnemies() {
        assertNull(FobSpawn.denyReason(new FobSpawn.State(true, false, true, true, true, false)));
        assertNull(FobSpawn.denyReason(new FobSpawn.State(true, false, false, false, false, false)), "без бункера");
        assertEquals(
                FobSpawn.Reason.RADIO_BURNING,
                FobSpawn.denyReason(new FobSpawn.State(false, true, true, false, false, true)));
        assertEquals(
                FobSpawn.Reason.RADIO_DAMAGED,
                FobSpawn.denyReason(new FobSpawn.State(false, false, true, true, true, false)));
        assertEquals(
                FobSpawn.Reason.NO_HAB, FobSpawn.denyReason(new FobSpawn.State(true, false, true, false, false, true)));
        assertEquals(
                FobSpawn.Reason.HAB_DOWN,
                FobSpawn.denyReason(new FobSpawn.State(true, false, true, true, false, false)));
        assertEquals(
                FobSpawn.Reason.ENEMIES, FobSpawn.denyReason(new FobSpawn.State(true, false, true, true, true, true)));
        assertEquals(
                FobSpawn.Reason.ENEMIES,
                FobSpawn.denyReason(new FobSpawn.State(true, false, false, false, false, true)));
    }

    @Test
    void codesAreStableAndUnique() {
        Set<Integer> seen = new HashSet<>();
        for (FobSpawn.Reason r : FobSpawn.Reason.values()) {
            assertTrue(r.code > 0 && seen.add(r.code), r.name());
            assertEquals(r, FobSpawn.Reason.byCode(r.code));
            assertTrue(r.langKey.startsWith("pwpwarfare.msg.spawn."), r.name());
        }
        assertEquals(0, FobSpawn.code(null));
        assertNull(FobSpawn.Reason.byCode(0));
        assertNull(FobSpawn.Reason.byCode(99));
    }

    @Test
    void footprintIsThreeByThreeTwoHigh() {
        var cells = FobSpawn.habFootprint();
        assertEquals(18, cells.size());
        Set<String> uniq = new HashSet<>();
        for (int[] c : cells) {
            assertTrue(Math.abs(c[0]) <= 1 && Math.abs(c[2]) <= 1 && c[1] >= 0 && c[1] <= 1);
            uniq.add(c[0] + "," + c[1] + "," + c[2]);
        }
        assertEquals(18, uniq.size());
        assertTrue(uniq.contains("0,0,0"), "ядро");
        assertTrue(FobSpawn.HAB_SPAWN_MIN_OFFSET > 1, "появляются за мешками, не в них");
    }

    @Test
    void habInCatalog() {
        assertEquals(Structure.HAB, Structure.byWireId(19));
        assertEquals(Structure.Category.LOGISTICS, Structure.HAB.category);
        assertEquals(Structure.HAB, Structure.of(Structure.Category.LOGISTICS).get(0), "первым в разделе");
        assertEquals(1, Structure.HAB.perFob);
        assertTrue(
                Structure.HAB.cost <= TruckSupply.half(TruckSupply.CAPACITY), "один рейс грузовика покрывает бункер");
        assertEquals(
                StructureRules.FOB_LIMIT,
                StructureRules.check(Structure.HAB, new StructureRules.Facts(false, 1, false)));
    }
}
