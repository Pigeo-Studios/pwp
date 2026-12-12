package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.*;

import com.pwp.api.social.TagStyle.Effect;
import com.pwp.api.social.TagStyle.Frame;
import com.pwp.coreclient.ui.color.Cvd;
import com.pwp.coreclient.ui.color.TeamPalette;
import org.junit.jupiter.api.Test;

class TagStyleTest {
    private static final SocialConfig ON = SocialConfig.defaults();
    private static final SocialConfig OFF = SocialConfig.defaults().with(SocialConfig.CLAN_LEVELS, 0);

    /** Тег не должен читаться как «свои/враг/мой отряд» и как текст команды на табло (план §4.1). */
    private static final double TEAM_MIN = 25;
    /** Цвета палитры тега различимы между собой. */
    private static final double PAIR_MIN = 20;

    @Test
    void paletteIsReadableOnPanel() {
        for (int c : ClanLevels.TAG_COLORS) {
            double k = TagStyle.contrast(c, TagStyle.PANEL);
            assertTrue(k >= TagStyle.MIN_CONTRAST, Integer.toHexString(c) + ": контраст " + k);
            // своя формула контраста совпадает с Cvd (тот же WCAG)
            assertEquals(Cvd.contrast(c, TagStyle.PANEL), k, 1e-9);
        }
    }

    @Test
    void paletteIsNotMistakenForTeamColors() {
        TeamPalette p = TeamPalette.NORMAL;
        int[] team = {p.friendly(), p.enemy(), p.squad(), p.teamBlueText(), p.teamRedText(), p.dangerText()};
        for (int c : ClanLevels.TAG_COLORS) {
            for (int t : team) {
                double d = Cvd.deltaE(c | 0xFF000000, t);
                assertTrue(
                        d >= TEAM_MIN,
                        "тег " + Integer.toHexString(c) + " похож на цвет команды " + Integer.toHexString(t) + ": ΔE="
                                + d);
            }
        }
    }

    @Test
    void paletteColorsAreDistinct() {
        int[] cs = ClanLevels.TAG_COLORS;
        for (int i = 0; i < cs.length; i++) {
            for (int j = i + 1; j < cs.length; j++) {
                double d = Cvd.deltaE(cs[i], cs[j]);
                assertTrue(d >= PAIR_MIN, Integer.toHexString(cs[i]) + " / " + Integer.toHexString(cs[j]) + ": " + d);
            }
        }
    }

    @Test
    void everyStyleEveryLetterEveryMomentIsReadable() {
        int n = ClanLevels.TAG_COLORS.length;
        for (Effect e : Effect.values()) {
            for (int a = 0; a < n; a++) {
                for (int b = 0; b < n; b++) {
                    TagStyle s = new TagStyle(e, a, b, Frame.SQUARE);
                    for (int len = 1; len <= 7; len++) {
                        for (int i = 0; i < len; i++) {
                            for (long t = 0; t < 2 * TagStyle.SHIMMER_MS; t += 150) {
                                int rgb = s.rgbAt(i, len, t, false);
                                double k = TagStyle.contrast(rgb, TagStyle.PANEL);
                                assertTrue(
                                        k >= TagStyle.MIN_CONTRAST - 1e-6, s + " буква " + i + "/" + len + " t=" + t);
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    void stillFrameIgnoresTimeAndSolidIsFlat() {
        TagStyle sh = new TagStyle(Effect.SHIMMER, 1, 2, Frame.SQUARE);
        for (int i = 0; i < 5; i++) {
            assertEquals(sh.rgbAt(i, 5, 0, true), sh.rgbAt(i, 5, 777, true));
        }
        TagStyle solid = TagStyle.solid(3);
        for (int i = 0; i < 5; i++) assertEquals(ClanLevels.rgb(3), solid.rgbAt(i, 5, 1234, false));
    }

    @Test
    void gradientRunsFromFirstToSecondColor() {
        TagStyle g = new TagStyle(Effect.GRADIENT, 6, 9, Frame.SQUARE); // бирюзовый → золотой (оба светлые)
        assertEquals(ClanLevels.rgb(6), g.rgbAt(0, 6, 0, false));
        assertEquals(ClanLevels.rgb(9), g.rgbAt(5, 6, 0, false));
        // одна буква — первый цвет, не деление на ноль
        assertEquals(ClanLevels.rgb(6), g.rgbAt(0, 1, 0, false));
    }

    @Test
    void animatedEffectsActuallyMove() {
        for (Effect e : Effect.values()) {
            if (!e.animated()) continue;
            TagStyle s = new TagStyle(e, 1, 6, Frame.SQUARE);
            boolean moved = false;
            for (long t = 0; t < TagStyle.SHIMMER_MS && !moved; t += 100) {
                if (s.rgbAt(2, 5, t, false) != s.rgbAt(2, 5, 0, false)) moved = true;
            }
            assertTrue(moved, e.name());
            // отрицательное время (часы клиента) не ломает
            assertDoesNotThrow(() -> s.rgbAt(2, 5, -5_000, false));
        }
    }

    @Test
    void roundTripLegacyAndJunk() {
        TagStyle s = new TagStyle(Effect.PULSE, 2, 7, Frame.ANGLE);
        assertEquals(s, TagStyle.parse(s.encode(), 0));
        assertEquals(s, TagStyle.parse("pulse:2:7:angle", 0));
        assertEquals(TagStyle.solid(4), TagStyle.parse(null, 4));
        assertEquals(TagStyle.solid(4), TagStyle.parse("", 4));
        assertEquals(TagStyle.solid(4), TagStyle.parse("RAINBOW:1:2:SQUARE", 4));
        assertEquals(TagStyle.solid(4), TagStyle.parse("SOLID:1:99:SQUARE", 4));
        assertEquals(TagStyle.solid(4), TagStyle.parse("SOLID:1:2", 4));
        assertEquals(TagStyle.solid(0), TagStyle.parse(null, 42));
        assertEquals(3, TagStyle.solid(3).legacyColor());
        assertEquals("[ABC]", TagStyle.DEFAULT.framed("ABC"));
        assertEquals("«ABC»", s.framed("ABC"));
    }

    @Test
    void denyByLevelAwardAndServerSwitch() {
        // градиент — с 5-го, цвета — по ClanLevels
        TagStyle grad = new TagStyle(Effect.GRADIENT, 1, 2, Frame.SQUARE);
        assertEquals("style_locked", TagStyle.deny(grad, 4, ON, false, false, true));
        assertNull(TagStyle.deny(grad, 5, ON, false, false, true));
        assertEquals(
                "color_locked",
                TagStyle.deny(new TagStyle(Effect.GRADIENT, 1, 7, Frame.SQUARE), 5, ON, false, false, true));
        assertEquals("color_locked", TagStyle.deny(TagStyle.solid(9), 9, ON, false, false, true));
        // рамки по наборам
        assertEquals(
                "style_locked",
                TagStyle.deny(new TagStyle(Effect.SOLID, 0, 0, Frame.ANGLE), 3, ON, false, false, true));
        assertNull(TagStyle.deny(new TagStyle(Effect.SOLID, 0, 0, Frame.ANGLE), 4, ON, false, false, true));
        assertEquals(
                "style_locked", TagStyle.deny(new TagStyle(Effect.SOLID, 0, 0, Frame.STAR), 8, ON, false, false, true));
        // награды — не по уровню
        TagStyle gold = new TagStyle(Effect.SEASON_GOLD, 0, 0, Frame.SQUARE);
        assertEquals("style_award", TagStyle.deny(gold, 10, ON, false, true, true));
        assertNull(TagStyle.deny(gold, 1, ON, true, false, true));
        TagStyle cup = new TagStyle(Effect.CUP, 0, 0, Frame.SQUARE);
        assertEquals("style_award", TagStyle.deny(cup, 10, ON, true, false, true));
        assertNull(TagStyle.deny(cup, 1, ON, false, true, true));
        // сервер выключил анимацию — анимированное нельзя, застывшее можно
        assertEquals(
                "style_off",
                TagStyle.deny(new TagStyle(Effect.SHIMMER, 1, 2, Frame.SQUARE), 10, ON, false, false, false));
        assertNull(TagStyle.deny(grad, 10, ON, false, false, false));
        // уровни выключены — всё открыто, кроме наград
        assertNull(TagStyle.deny(new TagStyle(Effect.SHIMMER, 9, 1, Frame.DIAMOND), 1, OFF, false, false, true));
        assertEquals("style_award", TagStyle.deny(gold, 1, OFF, false, false, true));
        assertEquals("style_bad", TagStyle.deny(null, 10, ON, true, true, true));
    }

    @Test
    void framesUseCharactersWithoutSectionCodes() {
        for (Frame f : Frame.values()) {
            assertFalse(f.open.contains("§") || f.close.contains("§"), f.name());
            assertFalse(f.open.isEmpty() || f.close.isEmpty(), f.name());
        }
    }

    @Test
    void shownFallsBackWhenLevelDropped() {
        String grad = new TagStyle(Effect.GRADIENT, 1, 2, Frame.SQUARE).encode();
        assertEquals(
                Effect.GRADIENT,
                TagStyle.shown(grad, 1, 5, ON, false, false, true).effect());
        // уровень упал ниже градиента — один цвет, старый номер открыт
        TagStyle low = TagStyle.shown(grad, 1, 4, ON, false, false, true);
        assertEquals(Effect.SOLID, low.effect());
        assertEquals(1, low.c1());
        // награда истекла — тоже откат
        String gold = new TagStyle(Effect.SEASON_GOLD, 0, 0, Frame.SQUARE).encode();
        assertEquals(
                Effect.SOLID,
                TagStyle.shown(gold, 0, 10, ON, false, false, true).effect());
        assertEquals(
                Effect.SEASON_GOLD,
                TagStyle.shown(gold, 0, 10, ON, true, false, true).effect());
        // пусто — старый цвет; старый цвет не открыт — обычный
        assertEquals(0, TagStyle.shown("", 9, 1, ON, false, false, true).c1());
    }
}
