package com.pwp.coreclient.ui.color;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.coreclient.ui.color.TeamShape.Relation;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class TeamPaletteTest {
    /** Фон панелей PWPTheme.Colors.BACKGROUND и подложка HUD — на них пишется текст команды. */
    private static final int BG = 0xFF0D0C0B;

    private static final double MARKS_MIN = 20;
    private static final double FRIEND_FOE_MIN = 50;

    private static int[] marks(TeamPalette p) {
        return new int[] {p.friendly(), p.enemy(), p.squad(), p.command(), p.neutral()};
    }

    private static double worstPair(int[] cs, Cvd.Kind kind) {
        double w = Double.MAX_VALUE;
        for (int i = 0; i < cs.length; i++) {
            for (int j = i + 1; j < cs.length; j++) w = Math.min(w, Cvd.deltaE(cs[i], cs[j], kind));
        }
        return w;
    }

    @Test
    void normalKeepsLegacyThemeColors() {
        TeamPalette p = TeamPalette.of(ColorVision.NORMAL, null, null);
        assertSame(TeamPalette.NORMAL, p);
        // прежние PWPTheme.Colors: обычный режим не должен менять ни пикселя
        assertEquals(0xFF2E87C1, p.teamBlue());
        assertEquals(0xFFA23124, p.teamRed());
        assertEquals(0xFF7DBDE8, p.teamBlueText());
        assertEquals(0xFF5DAA35, p.successLight());
        assertEquals(0xFFE2594A, p.dangerText());
    }

    @Test
    void normalPaletteFailsDeuteranopiaThatIsWhyModesExist() {
        // свой отряд (зелёный) и враг (красный) у дейтеранопа почти одного цвета — исходная проблема
        assertTrue(Cvd.deltaE(TeamPalette.NORMAL.squad(), TeamPalette.NORMAL.enemy(), Cvd.Kind.DEUTAN) < 10);
    }

    @Test
    void everyModeMarksAreDistinctInItsOwnSimulation() {
        for (ColorVision v : ColorVision.values()) {
            TeamPalette p = TeamPalette.of(v, TeamHue.BLUE, TeamHue.ORANGE);
            double own = worstPair(marks(p), v.simulated());
            assertTrue(own >= MARKS_MIN, v + ": худшая пара меток ΔE=" + own);
            assertTrue(worstPair(marks(p), Cvd.Kind.NONE) >= MARKS_MIN, v + ": без симуляции");
            double ff = Cvd.deltaE(p.friendly(), p.enemy(), v.simulated());
            assertTrue(ff >= FRIEND_FOE_MIN, v + ": свои/враги ΔE=" + ff);
        }
    }

    @Test
    void colorblindModesSeparateTeamsAndOkBad() {
        for (ColorVision v : List.of(ColorVision.PROTANOPIA, ColorVision.DEUTERANOPIA, ColorVision.TRITANOPIA)) {
            TeamPalette p = TeamPalette.of(v, null, null);
            Cvd.Kind k = v.simulated();
            assertTrue(Cvd.deltaE(p.teamBlue(), p.teamRed(), k) >= 40, v + ": BLUE/RED");
            assertTrue(Cvd.deltaE(p.successLight(), p.dangerText(), k) >= 30, v + ": успех/опасность");
            assertTrue(Cvd.deltaE(p.success(), p.danger(), k) >= 25, v + ": заливки успех/опасность");
        }
    }

    @Test
    void highContrastHoldsForRedGreenToo() {
        TeamPalette p = TeamPalette.of(ColorVision.HIGH_CONTRAST, null, null);
        for (Cvd.Kind k : List.of(Cvd.Kind.PROTAN, Cvd.Kind.DEUTAN)) {
            assertTrue(Cvd.deltaE(p.friendly(), p.enemy(), k) >= FRIEND_FOE_MIN, "high/" + k);
        }
    }

    @Test
    void teamTextReadableOnDarkPanels() {
        for (ColorVision v : ColorVision.values()) {
            TeamPalette p = TeamPalette.of(v, TeamHue.BLUE, TeamHue.ORANGE);
            for (int c : new int[] {p.teamBlueText(), p.teamRedText(), p.dangerText(), p.successLight()}) {
                double cr = Cvd.contrast(c, BG);
                assertTrue(cr >= 4.5, v + String.format(": текст %08X на фоне — %.2f", c, cr));
            }
        }
    }

    @Test
    void serverGreenRedFollowOkBad() {
        assertEquals(0x55FF55, TeamPalette.NORMAL.recolorText(0x55FF55), "обычный режим не трогает");
        for (ColorVision v : ColorVision.values()) {
            if (v == ColorVision.NORMAL) continue;
            TeamPalette p = TeamPalette.of(v, TeamHue.BLUE, TeamHue.ORANGE);
            int ok = p.recolorText(0x55FF55), bad = p.recolorText(0xFF5555);
            assertEquals(ok, p.recolorText(0x00AA00), v + ": DARK_GREEN как GREEN");
            assertEquals(bad, p.recolorText(0xAA0000), v + ": DARK_RED как RED");
            assertEquals(0xFFFF55, p.recolorText(0xFFFF55), v + ": жёлтый не трогаем");
            Cvd.Kind k = v.simulated();
            assertTrue(Cvd.deltaE(0xFF000000 | ok, 0xFF000000 | bad, k) >= 30, v + ": успех/опасность в тексте");
        }
    }

    @Test
    void customPairsNeverCollide() {
        List<String> bad = new ArrayList<>();
        for (TeamHue f : TeamHue.values()) {
            for (TeamHue e : TeamHue.values()) {
                TeamPalette p = TeamPalette.of(ColorVision.CUSTOM, f, e);
                assertNotEquals(p.friendly(), p.enemy(), f + "/" + e);
                if (Cvd.deltaE(p.friendly(), p.enemy()) < 25) bad.add(f + "/" + e);
                int[] cs = marks(p);
                // отряд и команда подобраны так, чтобы не совпасть со своими/врагами
                for (int c : new int[] {p.squad(), p.command()}) {
                    for (int o : cs) {
                        if (o != c) assertTrue(Cvd.deltaE(c, o) >= 15, f + "/" + e + String.format(" %08X~%08X", c, o));
                    }
                }
            }
        }
        assertTrue(bad.isEmpty(), "слишком похожие пары: " + bad);
    }

    @Test
    void sameHueTwiceFallsBackToFarthest() {
        TeamPalette p = TeamPalette.of(ColorVision.CUSTOM, TeamHue.BLUE, TeamHue.BLUE);
        assertEquals(TeamHue.BLUE.mark, p.friendly());
        assertNotEquals(TeamHue.BLUE.mark, p.enemy());
        assertTrue(Cvd.deltaE(p.friendly(), p.enemy(), Cvd.Kind.DEUTAN) >= FRIEND_FOE_MIN);
    }

    @Test
    void simulationMatchesReference() {
        // чистые цвета через матрицы Machado (те же числа — tools/colorblind_sim.py)
        int white = Cvd.simulate(0xFFFFFFFF, Cvd.Kind.DEUTAN);
        assertTrue(Cvd.deltaE(white, 0xFFFFFFFF) < 2, "белый остаётся белым");
        int red = Cvd.simulate(0xFFFF0000, Cvd.Kind.PROTAN);
        assertTrue(((red >> 16) & 0xFF) < 140, "красный у протанопа темнеет");
        assertEquals(0xFF123456, Cvd.simulate(0xFF123456, Cvd.Kind.NONE));
    }

    @Test
    void shapesAndRelations() {
        assertEquals(TeamShape.Shape.DIAMOND, TeamShape.of(Relation.ENEMY));
        assertEquals(TeamShape.Shape.CIRCLE, TeamShape.of(Relation.FRIENDLY));
        assertEquals(TeamShape.Shape.NONE, TeamShape.of(Relation.NEUTRAL));
        assertFalse(TeamShape.enabled(TeamShape.Mode.AUTO, ColorVision.NORMAL));
        assertTrue(TeamShape.enabled(TeamShape.Mode.AUTO, ColorVision.DEUTERANOPIA));
        assertTrue(TeamShape.enabled(TeamShape.Mode.ON, ColorVision.NORMAL));
        assertFalse(TeamShape.enabled(TeamShape.Mode.OFF, ColorVision.TRITANOPIA));
        assertEquals(Relation.FRIENDLY, TeamShape.relation("RED", "RED"));
        assertEquals(Relation.ENEMY, TeamShape.relation("RED", "BLUE"));
        assertEquals(Relation.ENEMY, TeamShape.relation("RED", "SPECTATOR"));
        assertEquals(Relation.NEUTRAL, TeamShape.relation("NEUTRAL", "BLUE"));
        assertEquals(Relation.NEUTRAL, TeamShape.relation(null, "BLUE"));
    }
}
