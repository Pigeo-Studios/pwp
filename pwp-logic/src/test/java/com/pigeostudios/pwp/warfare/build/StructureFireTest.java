package com.pigeostudios.pwp.warfare.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pigeostudios.pwp.warfare.build.StructureFire.Caliber;
import com.pigeostudios.pwp.warfare.build.StructureFire.Target;
import org.junit.jupiter.api.Test;

class StructureFireTest {

    /** Сколько попаданий уйдёт на целую постройку по шагам прогресса разбора (как в игре). */
    private static int hitsToBreak(Target target, Caliber caliber, int maxProgress) {
        int step = StructureFire.dismantleStep(StructureFire.directHit(target, caliber), maxProgress);
        if (step <= 0) return 0;
        int n = 0;
        for (int progress = 0; progress < maxProgress; progress += step) n++;
        return n;
    }

    @Test
    void smallArmsNeverBreakStructures() {
        for (Target t : Target.values()) {
            assertEquals(0F, StructureFire.directHit(t, Caliber.SMALL_ARMS), t.name());
        }
    }

    @Test
    void btrCannonBreaksRadioInAburst() {
        // жалоба: 30-мм бронебойный БТР держался ~140 попаданий; теперь — пара очередей (не 3 секунды: ФОБ — рейс
        // грузовика)
        assertEquals(30, hitsToBreak(Target.FOB_RADIO, Caliber.AUTOCANNON_AP, 1000));
        assertEquals(15, hitsToBreak(Target.FOB_RADIO, Caliber.AUTOCANNON_HE, 1000));
        assertEquals(2, hitsToBreak(Target.FOB_RADIO, Caliber.TANK_HE, 1000));
    }

    @Test
    void stepsMatchTableForRealStructureSizes() {
        // прогресс разбора в игре: стены 300/600/1200, колючка 1200, станция 3000; рация копит урон дробно
        java.util.Map<Target, Integer> max = java.util.Map.of(
                Target.WALL_SMALL, 300,
                Target.WALL, 600,
                Target.WALL_LARGE, 1200,
                Target.WIRE, 1200,
                Target.VEHICLE_STATION, 3000,
                Target.HAB, 3000);
        for (Target t : Target.values()) {
            for (Caliber c : Caliber.values()) {
                int expected = StructureFire.hits(t, c);
                if (t == Target.FOB_RADIO) {
                    float hp = 1000F, wear = StructureFire.directHit(t, c) * hp, taken = 0F;
                    int n = 0;
                    while (wear > 0 && taken < hp - 1e-3F) {
                        taken += wear;
                        n++;
                    }
                    assertEquals(expected, n, t + " " + c);
                } else {
                    assertEquals(expected, hitsToBreak(t, c, max.get(t)), t + " " + c);
                }
            }
        }
    }

    @Test
    void biggerCaliberNeverWeaker() {
        for (Target t : Target.values()) {
            int hmg = StructureFire.hits(t, Caliber.HEAVY_MG);
            int he = StructureFire.hits(t, Caliber.AUTOCANNON_HE);
            int tank = StructureFire.hits(t, Caliber.TANK_HE);
            assertTrue(tank > 0 && (he == 0 || tank <= he) && (hmg == 0 || he <= hmg), t.name());
        }
    }

    @Test
    void wireIgnoresBulletsAndArmorPiercing() {
        assertEquals(0, StructureFire.hits(Target.WIRE, Caliber.HEAVY_MG));
        assertEquals(0, StructureFire.hits(Target.WIRE, Caliber.AUTOCANNON_AP));
        assertEquals(0, StructureFire.hits(Target.WIRE, Caliber.TANK_AP));
        assertTrue(StructureFire.hits(Target.WIRE, Caliber.AUTOCANNON_HE) > 0);
    }

    @Test
    void splashFallsOffAndCoverHelps() {
        float direct = StructureFire.directHit(Target.WALL, Caliber.AUTOCANNON_HE);
        assertEquals(direct, StructureFire.splash(Target.WALL, Caliber.AUTOCANNON_HE, 4.3, 0.5, false), 1e-6);
        float mid = StructureFire.splash(Target.WALL, Caliber.AUTOCANNON_HE, 4.3, 2.5, false);
        assertTrue(mid > 0 && mid < direct);
        assertEquals(0F, StructureFire.splash(Target.WALL, Caliber.AUTOCANNON_HE, 4.3, 4.3, false));
        assertTrue(StructureFire.splash(Target.WALL, Caliber.AUTOCANNON_HE, 4.3, 2.5, true) < mid);
        assertEquals(0F, StructureFire.splash(Target.WALL, Caliber.AUTOCANNON_AP, 0, 0, false));
    }

    @Test
    void blastWithoutCaliberUsesRadioScale() {
        // C4 рядом с радио — около 1000 единиц: снимает рацию; маленькой стене — тем более
        float c4 = 250F;
        assertTrue(StructureFire.blast(Target.FOB_RADIO, c4, 6, 0.5, false) >= 1F);
        assertTrue(StructureFire.blast(Target.WALL_SMALL, c4, 6, 0.5, false) >= 1F);
        assertTrue(StructureFire.blast(Target.WALL_LARGE, 20F, 4, 1.5, false) < 0.1F);
    }

    @Test
    void classifiesFcpAndSbwProjectiles() {
        assertEquals(Caliber.HEAVY_MG, StructureFire.sbwBullet(21.3F)); // КПВТ
        assertEquals(Caliber.HEAVY_MG, StructureFire.sbwBullet(14.8F)); // M2
        assertEquals(Caliber.SMALL_ARMS, StructureFire.sbwBullet(9.4F)); // ПКТ
        assertEquals(Caliber.AUTOCANNON_AP, StructureFire.autocannon(29F, 0F)); // 2А72 бронебойный
        assertEquals(Caliber.AUTOCANNON_HE, StructureFire.autocannon(9.7F, 12.1F)); // 2А72 фугас
        assertEquals(Caliber.MISSILE, StructureFire.autocannon(174.2F, 9.7F)); // 73 мм «Гром»
        assertEquals(Caliber.TANK_AP, StructureFire.tankShell(0F)); // 125 мм бронебойный
        assertEquals(Caliber.TANK_HE, StructureFire.tankShell(19.5F)); // 125 мм фугас
        assertEquals(Caliber.SMALL_ARMS, StructureFire.gunBullet(8F));
    }

    @Test
    void wallSizeFromProgress() {
        assertEquals(Target.WALL_SMALL, StructureFire.wallBySize(300));
        assertEquals(Target.WALL, StructureFire.wallBySize(600));
        assertEquals(Target.WALL_LARGE, StructureFire.wallBySize(1200));
    }
}
