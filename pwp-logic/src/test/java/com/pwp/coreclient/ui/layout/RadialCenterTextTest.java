package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.function.ToIntFunction;
import org.junit.jupiter.api.Test;

class RadialCenterTextTest {
    /** Моноширинный «шрифт»: 6 px на символ (как средняя буква Minecraft). */
    private static final ToIntFunction<String> W = s -> s.codePointCount(0, s.length()) * 6;

    private static final int LINE = 10;

    @Test
    void wordIsNeverBroken() {
        // регрессия 01.12: «Колючк / а» — слово рвалось посреди
        RadialCenterText.Fit f = RadialCenterText.fit("Колючая проволока", 40, LINE, 3, W);
        for (String line : f.lines()) {
            assertTrue(
                    line.equals("Колючая") || line.equals("проволока") || line.equals("Колючая проволока"),
                    "слово порвано: " + line);
        }
        assertEquals(1F, f.scale());
    }

    @Test
    void noEllipsis() {
        RadialCenterText.Fit f = RadialCenterText.fit("Противотанковая управляемая ракетная установка", 34, LINE, 3, W);
        String joined = String.join(" ", f.lines());
        assertFalse(joined.contains(TextFit.ELLIPSIS));
        assertEquals("Противотанковая управляемая ракетная установка", joined);
    }

    @Test
    void longWordShrinksInsteadOfBreaking() {
        // «Противотанковая» = 90 px не влезает в хорду круга r=40 при масштабе 1 → мельче
        RadialCenterText.Fit f = RadialCenterText.fit("Противотанковая", 40, LINE, 2, W);
        assertTrue(f.scale() < 1F);
        assertEquals(List.of("Противотанковая"), f.lines());
    }

    @Test
    void shortTextOneLineFullScale() {
        RadialCenterText.Fit f = RadialCenterText.fit("Ралли", 40, LINE, 3, W);
        assertEquals(List.of("Ралли"), f.lines());
        assertEquals(1F, f.scale());
    }

    @Test
    void chordShrinksWithBlockHeight() {
        assertTrue(RadialCenterText.chordWidth(40, 10) > RadialCenterText.chordWidth(40, 30));
        assertEquals(0, RadialCenterText.chordWidth(10, 30));
    }

    @Test
    void noTinyTextAtGuiTwo() {
        // GUI 2: мельче ×1 нельзя — «Противотанковая» (90 px) в круг r=40 не влезает → null (полный текст — сбоку)
        float min2 = RadialCenterText.minScaleFor(2.0);
        assertEquals(1F, min2);
        assertTrue(RadialCenterText.fitMin("Противотанковая", 40, LINE, 2, W, min2) == null);
        // GUI 3: можно 2/3 → ступень 0,75 подходит
        RadialCenterText.Fit f =
                RadialCenterText.fitMin("Противотанковая", 40, LINE, 2, W, RadialCenterText.minScaleFor(3.0));
        assertEquals(0.75F, f.scale());
        // короткая подпись — как обычно
        assertEquals(
                List.of("Ралли"),
                RadialCenterText.fitMin("Ралли", 40, LINE, 3, W, 1F).lines());
        assertEquals(1F, RadialCenterText.minScaleFor(1.5));
    }

    @Test
    void blankIsEmpty() {
        assertTrue(RadialCenterText.fit(" ", 40, LINE, 3, W).lines().isEmpty());
        assertTrue(RadialCenterText.fit(null, 40, LINE, 3, W).lines().isEmpty());
    }

    @Test
    void bigScaleOnlyWhenWholeWordsFit() {
        // ×1,5: «Ралли» (30 px → 45) в круг r=40 встаёт; «Противотанковая» (90 → 135) — нет
        RadialCenterText.Fit f = RadialCenterText.fitAt("Ралли", 40, LINE, 2, W, 1.5F);
        assertEquals(1.5F, f.scale());
        assertEquals(List.of("Ралли"), f.lines());
        assertTrue(RadialCenterText.fitAt("Противотанковая", 40, LINE, 2, W, 1.5F) == null);
        // перенос по словам при крупном масштабе
        RadialCenterText.Fit two = RadialCenterText.fitAt("Хаб точка", 40, LINE, 2, W, 1.5F);
        assertEquals(List.of("Хаб", "точка"), two.lines());
    }

    @Test
    void crispScaleIsWholeWindowPixels() {
        assertEquals(1.5F, RadialCenterText.crisp(1.5F, 2.0));
        assertEquals(4F / 3F, RadialCenterText.crisp(1.5F, 3.0), 1e-6);
        assertEquals(1.5F, RadialCenterText.crisp(1.5F, 4.0));
        assertEquals(2F, RadialCenterText.crisp(2F, 3.0));
        assertEquals(1F, RadialCenterText.crisp(1.2F, 1.0));
        assertEquals(1F, RadialCenterText.crisp(0.5F, 2.0));
    }
}
