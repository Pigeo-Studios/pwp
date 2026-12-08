package com.pigeostudios.pwp.warfare.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pigeostudios.pwp.warfare.build.BlastRules.Kind;
import com.pigeostudios.pwp.warfare.build.StructureFire.Caliber;
import java.util.Random;
import org.junit.jupiter.api.Test;

class BlastRulesTest {
    // твёрдость Minecraft
    private static final float GLASS = 0.3F, SAND = 0.5F, STONE = 1.5F, CONCRETE = 1.8F, BRICK = 2.0F;

    /** Сколько фугасов автопушки в один и тот же блок уходит до его вылета — по многим блокам. */
    private static int[] autocannonHitsHistogram(float hardness) {
        Random random = new Random(11);
        double power = BlastRules.power(Caliber.AUTOCANNON_HE, 4);
        double breach = BlastRules.breachRadius(Caliber.AUTOCANNON_HE, 4);
        double dmg = BlastRules.blockDamage(power, 0.5, breach); // снаряд разорвался на грани блока
        int[] hist = new int[20];
        BlockWearBook book = new BlockWearBook();
        for (long block = 0; block < 4000; block++) {
            int n = 0;
            BlockWearBook.Hit hit;
            do {
                hit = book.hit(block, dmg, hardness, n, random::nextDouble);
                n++;
            } while (!hit.broken() && n < 19);
            hist[n]++;
        }
        return hist;
    }

    private static double share(int[] hist, int from, int to) {
        int sum = 0, all = 0;
        for (int i = 0; i < hist.length; i++) {
            all += hist[i];
            if (i >= from && i <= to) sum += hist[i];
        }
        return (double) sum / all;
    }

    @Test
    void autocannonRarelyBreaksBrickWithFirstShot() {
        int[] brick = autocannonHitsHistogram(BRICK);
        assertTrue(share(brick, 1, 1) < 0.1, "кирпич с первого — редко");
        assertTrue(share(brick, 4, 7) > 0.8, "кирпич обычно с 4–7");
        int[] concrete = autocannonHitsHistogram(CONCRETE);
        assertTrue(share(concrete, 4, 6) > 0.7, "бетон обычно с 4–6");
        int[] stone = autocannonHitsHistogram(STONE);
        assertTrue(share(stone, 3, 5) > 0.8, "камень обычно с 3–5");
    }

    @Test
    void woodIsWeakerThanBrick() {
        int[] planks = autocannonHitsHistogram(BlastRules.blastHardness(BRICK, true));
        assertTrue(share(planks, 3, 4) > 0.85, "доски — с 3–4");
        assertTrue(share(planks, 1, 4) > share(autocannonHitsHistogram(BRICK), 1, 4));
        assertEquals(-1F, BlastRules.blastHardness(-1F, true)); // неразрушимое остаётся неразрушимым
    }

    /** Сколько прямых попаданий калибра {@code c} держит блок — по многим блокам. */
    private static int[] directHitsHistogram(Caliber c, float hardness) {
        Random random = new Random(3);
        double dmg = BlastRules.directWear(c);
        int[] hist = new int[40];
        BlockWearBook book = new BlockWearBook();
        for (long block = 0; block < 4000; block++) {
            int n = 0;
            BlockWearBook.Hit hit;
            do {
                hit = book.hit(block, dmg, hardness, n, random::nextDouble);
                n++;
            } while (!hit.broken() && n < 39);
            hist[n]++;
        }
        return hist;
    }

    @Test
    void heavyMgChewsWoodAndApIsWorseThanHeAtWalls() {
        float planks = BlastRules.blastHardness(BRICK, true);
        assertTrue(share(directHitsHistogram(Caliber.HEAVY_MG, planks), 6, 12) > 0.85, "КПВТ по доскам — 6–12");
        assertTrue(share(directHitsHistogram(Caliber.HEAVY_MG, BRICK), 10, 19) > 0.85, "КПВТ по кирпичу — 10–19");
        assertTrue(
                share(directHitsHistogram(Caliber.AUTOCANNON_AP, BRICK), 6, 11) > 0.85,
                "бронебойный по кирпичу — 6–11");
        assertEquals(0.0, BlastRules.directWear(Caliber.SMALL_ARMS));
        assertEquals(0.0, BlastRules.directWear(Caliber.AUTOCANNON_HE)); // бьёт взрывом, не дважды
        assertEquals(0.0, BlastRules.directWear(null));
    }

    @Test
    void sandFallsInACoupleAndGlassAtOnce() {
        int[] sand = autocannonHitsHistogram(SAND);
        assertTrue(share(sand, 1, 2) > 0.99 && share(sand, 2, 2) > 0.6, "песок — с пары");
        assertEquals(1.0, share(autocannonHitsHistogram(GLASS), 1, 1));
    }

    @Test
    void autocannonOnlyHitsTheBlockItStruck() {
        double power = BlastRules.power(Caliber.AUTOCANNON_HE, 4);
        double breach = BlastRules.breachRadius(Caliber.AUTOCANNON_HE, 4);
        assertEquals(power, BlastRules.blockDamage(power, 0.5, breach));
        // соседний блок стены: до его центра от точки на грани ≥ √(1 + 0,25)
        assertEquals(0.0, BlastRules.blockDamage(power, Math.sqrt(1.25), breach));
        assertEquals(0.0, BlastRules.power(Caliber.AUTOCANNON_AP, 0));
    }

    @Test
    void tankShellBlowsAHoleInOneShot() {
        double power = BlastRules.power(Caliber.TANK_HE, 19.5);
        double breach = BlastRules.breachRadius(Caliber.TANK_HE, 19.5);
        Random random = new Random(5);
        double avg = 0;
        int trials = 500;
        for (int t = 0; t < trials; t++) {
            BlockWearBook book = new BlockWearBook();
            int broken = 0;
            for (int y = -4; y <= 4; y++) {
                for (int z = -4; z <= 4; z++) {
                    double d = Math.sqrt(0.25 + y * y + z * z);
                    double dmg = BlastRules.blockDamage(power, d, breach);
                    if (book.hit(y * 100L + z, dmg, BRICK, 0, random::nextDouble)
                            .broken()) broken++;
                }
            }
            avg += broken;
        }
        avg /= trials;
        assertTrue(avg >= 5 && avg <= 13, "танковый фугас по кирпичу — дыра около 3×3: " + avg);
    }

    @Test
    void biggerShellsHitHarder() {
        double ac = BlastRules.power(Caliber.AUTOCANNON_HE, 4);
        double missile = BlastRules.power(Caliber.MISSILE, 5);
        double tank = BlastRules.power(Caliber.TANK_HE, 19.5);
        assertTrue(ac < missile && missile < tank && tank <= BlastRules.power(null, 100));
        assertTrue(BlastRules.breachRadius(Caliber.AUTOCANNON_HE, 4) < BlastRules.breachRadius(Caliber.TANK_HE, 19.5));
    }

    @Test
    void radiusOnlyExplosionsAreClamped() {
        assertEquals(0.0, BlastRules.breachRadius(null, 0));
        assertEquals(0.0, BlastRules.power(null, 0));
        assertEquals(BlastRules.MIN_BREACH, BlastRules.breachRadius(null, 1));
        assertEquals(BlastRules.MAX_BREACH, BlastRules.breachRadius(null, 100));
        assertEquals(BlastRules.MAX_POWER, BlastRules.power(null, 100));
        assertEquals(1.2, BlastRules.breachRadius(null, 4), 1e-9); // TNT
    }

    @Test
    void wearAccumulatesShowsCracksAndExpires() {
        BlockWearBook book = new BlockWearBook();
        BlockWearBook.Hit first = book.hit(1, 1.0, BRICK, 0, () -> 0.5); // прочность 5
        assertFalse(first.broken());
        assertEquals(2, first.crackStage());
        assertEquals(4, book.hit(1, 1.0, BRICK, 10, () -> 0.5).crackStage());
        // долго не трогали — забыл
        BlockWearBook.Hit later = book.hit(1, 1.0, BRICK, 10 + BlockWearBook.TTL_TICKS + 1, () -> 0.5);
        assertEquals(2, later.crackStage());
        assertFalse(book.hit(2, 1.0, -1F, 0, () -> 0.0).broken()); // бедрок
        assertEquals(1, book.size());
    }

    @Test
    void wearBookMemoryIsBounded() {
        BlockWearBook book = new BlockWearBook();
        for (long key = 0; key < 200_000; key++) book.hit(key, 0.1, BRICK, key / 50, () -> 0.5);
        assertTrue(book.size() < BlockWearBook.MAX_ENTRIES, "книга не растёт без предела: " + book.size());
        // через 5 минут тишины старое уходит при первой чистке
        BlockWearBook quiet = new BlockWearBook();
        for (long key = 0; key < 5000; key++) quiet.hit(key, 0.1, BRICK, 0, () -> 0.5);
        quiet.hit(-1, 0.1, BRICK, BlockWearBook.TTL_TICKS + 1, () -> 0.5);
        assertEquals(1, quiet.size());
    }

    @Test
    void outsideBreachNoDamage() {
        assertEquals(0.0, BlastRules.blockDamage(8, 2.6, 2.5));
        assertEquals(0.0, BlastRules.blockDamage(8, 0.1, 0.0));
        assertTrue(BlastRules.blockDamage(8, 1.7, 2.5) < 8);
    }

    @Test
    void cratersDigOnlyGroundStructuresNever() {
        assertTrue(BlastRules.craterBreaks(Kind.SOFT, true));
        assertFalse(BlastRules.craterBreaks(Kind.SOFT, false));
        assertFalse(BlastRules.craterBreaks(Kind.OTHER, true));
        assertFalse(BlastRules.craterBreaks(Kind.HARD, true));
        assertFalse(BlastRules.craterBreaks(Kind.STRUCTURE, true));
        assertTrue(BlastRules.craterBreaks(Kind.FRAGILE_STRUCTURE, false));
    }

    @Test
    void directHitNeverBreaksStructures() {
        assertFalse(BlastRules.directHitBreaks(Kind.STRUCTURE, true));
        assertFalse(BlastRules.directHitBreaks(Kind.OTHER, false));
        assertTrue(BlastRules.directHitBreaks(Kind.OTHER, true));
        assertTrue(BlastRules.directHitBreaks(Kind.FRAGILE_STRUCTURE, true));
    }
}
