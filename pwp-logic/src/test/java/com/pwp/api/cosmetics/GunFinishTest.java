package com.pwp.api.cosmetics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class GunFinishTest {
    @Test
    void idsAndParsing() {
        Set<String> ids = new HashSet<>();
        for (GunFinish f : GunFinish.values()) {
            assertTrue(ids.add(f.id()), "id уникален");
            assertTrue(f.skinId().matches("[a-z0-9_]{3,48}"), f.skinId());
            assertSame(f, GunFinish.of(f.id()));
            assertSame(f, GunFinish.parse(GunFinish.SLOT, f.modelPath()));
        }
        assertNull(GunFinish.of("nope"));
        assertNull(GunFinish.parse("WEAPON", "finish:woodland"));
        assertEquals("pwp_cosmetics.finish.woodland", GunFinish.WOODLAND.langKey());
    }

    @Test
    void everyGradeCoveredStarIsAnimated() {
        Set<CaseGrade> grades = EnumSet.noneOf(CaseGrade.class);
        for (GunFinish f : GunFinish.values()) {
            grades.add(f.grade);
            assertEquals(
                    f.grade == CaseGrade.EXTRAORDINARY, f.animated, "★ — анимированные, остальные статичные: " + f);
        }
        assertEquals(EnumSet.allOf(CaseGrade.class), grades, "в оружейном кейсе есть все ступени");
    }

    @Test
    void animatedFinishesMoveStaticOnesDoNot() {
        for (GunFinish f : GunFinish.values()) {
            boolean changed = false;
            for (int i = 0; i < 400 && !changed; i++) {
                int x = (i * 37) % 256, y = (i * 61) % 256;
                changed = f.apply(0xFFB0B0B0, x, y, 256, 256, 0.0) != f.apply(0xFFB0B0B0, x, y, 256, 256, 1.37);
            }
            assertEquals(f.animated, changed, f.toString());
        }
    }

    @Test
    void darkMetalStaysDark() {
        for (GunFinish f : GunFinish.values()) {
            if (f.animated) continue; // у ★ светящиеся детали горят и по металлу
            int out = f.apply(0xFF141414, 9, 9, 64, 64);
            assertTrue(lum(out) < 3 * 85, "металл остаётся тёмным: " + f);
        }
    }

    @Test
    void wearGrowsWithWearAndZeroIsClean() {
        GunFinish f = GunFinish.COBALT;
        long light = 0, battle = 0;
        for (int y = 0; y < 128; y++) {
            for (int x = 0; x < 128; x++) {
                int clean = f.apply(0xFFB0B0B0, x, y, 128, 128, 0, 0);
                light += diff(f.apply(0xFFB0B0B0, x, y, 128, 128, 0, 100), clean);
                battle += diff(f.apply(0xFFB0B0B0, x, y, 128, 128, 0, 900), clean);
            }
        }
        assertEquals(f.apply(0xFFB0B0B0, 5, 5, 64, 64), f.apply(0xFFB0B0B0, 5, 5, 64, 64, 0, 0), "износ 0 — чистая");
        assertTrue(battle > 4 * light, "боевой износ намного заметнее лёгкого: " + light + " / " + battle);
    }

    private static int diff(int a, int b) {
        return Math.abs(((a >> 16) & 0xFF) - ((b >> 16) & 0xFF))
                + Math.abs(((a >> 8) & 0xFF) - ((b >> 8) & 0xFF))
                + Math.abs((a & 0xFF) - (b & 0xFF));
    }

    @Test
    void cubeCamoIsCoherentAcrossNeighbours() {
        // соседние кубики (сдвиг на 1 единицу модели) чаще всего одного цвета — узор не рвётся в месиво
        for (GunFinish f : new GunFinish[] {GunFinish.WOODLAND, GunFinish.SPLINTER, GunFinish.GRAFFITI}) {
            int same = 0, n = 0;
            for (int z = -30; z < 30; z++) {
                for (int y = -6; y < 6; y++) {
                    GunFinish.CubeTint a = f.cube(0, y, z, 2, 0, 0), b = f.cube(0, y, z + 1, 2, 0, 0);
                    if (a.equals(b)) same++;
                    n++;
                }
            }
            assertTrue(same > n * 0.6, f + ": соседи одного цвета " + same + "/" + n);
        }
    }

    @Test
    void cubeGlowOnlyForStarsAndStarsMove() {
        for (GunFinish f : GunFinish.values()) {
            boolean glow = false, moved = false;
            for (int z = -30; z < 30 && !(glow && moved); z++) {
                for (double t = 0; t < 4; t += 0.05) {
                    GunFinish.CubeTint c = f.cube(0, z % 5, z, 0.3, t, 0);
                    glow |= c.glow();
                    moved |= !c.equals(f.cube(0, z % 5, z, 0.3, 0, 0));
                }
            }
            if (f.animated) assertTrue(moved, "★ меняется со временем: " + f);
            else {
                assertTrue(!glow, "светятся только ★: " + f);
                assertTrue(!moved, "статичные не двигаются: " + f);
            }
        }
    }

    @Test
    void paintCoversDarkAndLightPartsEvenly() {
        // чёрная рамка и светлый кожух: средний пиксель каждой детали даёт один и тот же тон краски
        int frame = GunFinish.neutralOnPart(0xFF181818, GunFinish.luminance(0xFF181818), 1, 1, 64, 64, 0);
        int slide = GunFinish.neutralOnPart(0xFFA0A0A0, GunFinish.luminance(0xFFA0A0A0), 1, 1, 64, 64, 0);
        assertEquals(frame & 0xFF, slide & 0xFF, "одинаковый тон на чёрном и светлом");
        assertTrue((frame & 0xFF) >= 0.78 * 255, "краска не чернеет на чёрном пластике: " + (frame & 0xFF));
        // шов темнее своей детали — остаётся темнее
        double mean = GunFinish.luminance(0xFF181818);
        int seam = GunFinish.neutralOnPart(0xFF080808, mean, 1, 1, 64, 64, 0);
        assertTrue((seam & 0xFF) < (frame & 0xFF), "швы и тени детали видны");
        assertEquals(0, GunFinish.neutralOnPart(0x00FFFFFF, 0.5, 1, 1, 64, 64, 0) >>> 24, "прозрачное — прозрачное");
    }

    @Test
    void neutralTextureKeepsDetailInOwnContrast() {
        double lo = 0.1, hi = 0.6;
        int light = GunFinish.neutral(0xFF909090, lo, hi, 1, 1, 64, 64, 0),
                dark = GunFinish.neutral(0xFF202020, lo, hi, 1, 1, 64, 64, 0);
        assertEquals((light >> 16) & 0xFF, light & 0xFF, "серая");
        assertTrue((light & 0xFF) > (dark & 0xFF), "тени остаются");
        assertTrue((dark & 0xFF) >= 0.44 * 255, "тёмный металл не чернит ствол: " + (dark & 0xFF));
        assertEquals(0, GunFinish.neutral(0x00FFFFFF, lo, hi, 1, 1, 64, 64, 0) >>> 24);
        int walnut = GunFinish.neutral(0xFF8A4A2E, lo, hi, 1, 1, 64, 64, 0);
        assertEquals((walnut >> 16) & 0xFF, walnut & 0xFF, "под крашеным кубиком и дерево серое");
    }

    @Test
    void lumRangeAndWrap() {
        int[] px = new int[100];
        for (int i = 0; i < 100; i++) px[i] = 0xFF000000 | (i * 2 << 16) | (i * 2 << 8) | (i * 2);
        double[] r = GunFinish.lumRange(px);
        assertTrue(r[0] < 0.06 && r[1] > 0.7 && r[1] < 0.8, r[0] + ".." + r[1]);
        double[] flat = GunFinish.lumRange(new int[] {0xFF404040, 0xFF404040});
        assertTrue(flat[1] - flat[0] >= 0.05, "плоская текстура — не делим на ноль");
        assertTrue(GunFinish.GILDED.wrap() && GunFinish.MAGMA.wrap() && GunFinish.CHROME.wrap());
        assertFalse(GunFinish.WOODLAND.wrap() || GunFinish.HORNET.wrap());
    }

    @Test
    void densityDoesNotDependOnTextureSize() {
        // одна и та же доля текстуры — один и тот же цвет узора на 64 и 256 px
        GunFinish f = GunFinish.HORNET;
        assertEquals(f.apply(0xFFC0C0C0, 16, 16, 64, 64), f.apply(0xFFC0C0C0, 64, 64, 256, 256));
    }

    @Test
    void applyKeepsAlphaAndShadowsAndIsDeterministic() {
        GunFinish f = GunFinish.WOODLAND;
        assertEquals(0x00123456, f.apply(0x00123456, 3, 4, 64, 64), "прозрачное не трогаем");
        int dark = f.apply(0xFF202020, 10, 10, 64, 64);
        int light = f.apply(0xFFE0E0E0, 10, 10, 64, 64);
        assertEquals(0xFF, dark >>> 24);
        assertTrue(lum(light) > lum(dark), "тени родной текстуры сохраняются");
        assertEquals(f.apply(0xFF808080, 5, 7, 64, 64), f.apply(0xFF808080, 5, 7, 64, 64));
        assertNotEquals(
                GunFinish.SUNSET.apply(0xFF808080, 0, 0, 64, 64), GunFinish.SUNSET.apply(0xFF808080, 63, 0, 64, 64));
    }

    @Test
    void onlyAllowedPacksGetFinishes() {
        assertTrue(GunFinish.packAllowed("cib:ak74", java.util.List.of("*")));
        assertTrue(GunFinish.packAllowed("tacz:ak47", java.util.List.of("cib", " TACZ ")));
        assertTrue(!GunFinish.packAllowed("maxstuff:m4", java.util.List.of("cib", "tacz")), "автор не согласился");
        assertTrue(!GunFinish.packAllowed("tacz:ak47", java.util.List.of()), "пусто — ни один");
        assertTrue(!GunFinish.packAllowed(null, java.util.List.of("*")));
    }

    @Test
    void everyFinishHasNameInThreeLanguages() throws Exception {
        for (String code : new String[] {"en_us", "ru_ru", "uk_ua"}) {
            String json = java.nio.file.Files.readString(java.nio.file.Path.of(
                    "..", "pwp-core", "src", "main", "resources", "assets", "pwp_cosmetics", "lang", code + ".json"));
            for (GunFinish f : GunFinish.values()) assertTrue(json.contains("\"" + f.langKey() + "\""), code + " " + f);
        }
    }

    private static int lum(int argb) {
        return ((argb >> 16) & 0xFF) + ((argb >> 8) & 0xFF) + (argb & 0xFF);
    }
}
