package com.pigeostudios.pwp.warfare.map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pigeostudios.pwp.warfare.map.MapMarks.Kind;
import com.pigeostudios.pwp.warfare.map.MapMarks.Side;
import org.junit.jupiter.api.Test;

class MapMarksTest {
    @Test
    void colourIsDecidedByServerFromCategoryAndRole() {
        // враг — красный у всех, командир — жёлтый только со своей вкладки, остальное лидеров — зелёное
        assertEquals(Side.ENEMY, MapMarks.side("enemy", false));
        assertEquals(Side.ENEMY, MapMarks.side("enemy", true));
        assertEquals(Side.COMMAND, MapMarks.side("cmd_top", true));
        assertEquals(Side.SQUAD, MapMarks.side("cmd_top", false)); // не командир жёлтую не поставит
        assertEquals(Side.SQUAD, MapMarks.side("team", true)); // запросы — зелёные и у командира
        assertEquals(Side.SQUAD, MapMarks.side(null, false));
        assertEquals("_y", Side.COMMAND.suffix);
        assertEquals("team", Side.COMMAND.wire);
        assertEquals(Side.COMMAND, Side.of(MapMarks.PATH_TO_SQUAD));
        assertEquals(Side.SQUAD, Side.of("garbage"));
    }

    @Test
    void yellowPathsOnlyForCommander() {
        assertEquals("enemy", MapMarks.pathType("enemy", false));
        assertEquals("squad", MapMarks.pathType("squad", false));
        assertEquals("team", MapMarks.pathType("team", true));
        assertEquals("squad", MapMarks.pathType("team", false));
        assertEquals(MapMarks.PATH_TO_SQUAD, MapMarks.pathType(MapMarks.PATH_TO_SQUAD, true));
        assertEquals("squad", MapMarks.pathType(MapMarks.PATH_TO_SQUAD, false));
        assertNull(MapMarks.pathType("hack", true));
    }

    @Test
    void whoPlacesSeesAndRemoves() {
        assertTrue(MapMarks.canPlace(true, false));
        assertTrue(MapMarks.canPlace(false, true));
        assertFalse(MapMarks.canPlace(false, false));
        assertTrue(MapMarks.canRemove(true, false));
        assertTrue(MapMarks.canRemove(false, true));
        assertFalse(MapMarks.canRemove(false, false));
        assertTrue(MapMarks.teamWide(Kind.MARK));
        assertTrue(MapMarks.teamWide(Kind.PATH));
        assertTrue(MapMarks.teamWide(Kind.ART_REQUEST));
        assertFalse(MapMarks.teamWide(Kind.ORDER));
        assertFalse(MapMarks.teamWide(Kind.PING));
    }

    @Test
    void everyKindFadesToZeroAndExpires() {
        for (Kind k : Kind.values()) {
            assertEquals(1F, MapMarks.alpha(k, 0), k.name());
            assertEquals(1F, MapMarks.alpha(k, -50), k.name()); // часы разошлись — не прятать
            assertEquals(1F, MapMarks.alpha(k, (long) (k.life * 0.5)), k.name());
            float mid = MapMarks.alpha(k, (long) (k.life * 0.8));
            assertTrue(mid > 0F && mid < 1F, k.name());
            assertTrue(
                    MapMarks.alpha(k, k.life - k.life / 100) < 0.05F,
                    k.name()); // к концу почти не видно — без «щелчка»
            assertEquals(0F, MapMarks.alpha(k, k.life), k.name());
            // монотонно гаснет
            float prev = 1F;
            for (long t = 0; t <= k.life; t += k.life / 50) {
                float a = MapMarks.alpha(k, t);
                assertTrue(a <= prev + 1e-6F, k.name() + " t=" + t);
                prev = a;
            }
            assertTrue(MapMarks.expired(k, 100, 100 + k.life));
            assertFalse(MapMarks.expired(k, 100, 200));
            assertFalse(MapMarks.expired(k, 0, 1_000_000)); // без времени создания — не истекает по часам
        }
        assertEquals(1F, MapMarks.alphaUntil(Kind.ORDER, 10_000, 10_000 - Kind.ORDER.life));
        assertEquals(0F, MapMarks.alphaUntil(Kind.ORDER, 10_000, 10_000));
        assertTrue(MapMarks.expiredUntil(10_000, 10_000));
        assertEquals(Kind.MARK.life, MapMarks.remaining(Kind.MARK, 500, 400));
        assertEquals(0L, MapMarks.remaining(Kind.MARK, 0, 1_000_000));
    }

    @Test
    void newPathReplacesSameAuthorTypeSquad() {
        assertTrue(MapMarks.replaces("Bob", "squad", 2, "Bob", "squad", 2));
        assertFalse(MapMarks.replaces("Bob", "squad", 2, "Bob", "squad", 3));
        assertFalse(MapMarks.replaces("Bob", "squad", 2, "Ann", "squad", 2));
        assertFalse(MapMarks.replaces("", "squad", 2, "", "squad", 2));
    }

    @Test
    void pathHitAndLength() {
        double[] xs = {0, 100, 100}, ys = {0, 0, 100};
        assertEquals(0, MapMarks.distanceToPath(50, 0, xs, ys), 1e-9);
        assertEquals(5, MapMarks.distanceToPath(50, 5, xs, ys), 1e-9);
        assertEquals(3, MapMarks.distanceToPath(103, 60, xs, ys), 1e-9);
        assertEquals(5, MapMarks.distanceToPath(-3, -4, xs, ys), 1e-9); // за концом — до конца
        assertEquals(Double.POSITIVE_INFINITY, MapMarks.distanceToPath(0, 0, new double[] {1}, new double[] {1}));
        assertFalse(MapMarks.pathLengthOk(10));
        assertTrue(MapMarks.pathLengthOk(200));
        assertFalse(MapMarks.pathLengthOk(5000));
    }

    @org.junit.jupiter.api.Test
    void observeByAnyMember() {
        org.junit.jupiter.api.Assertions.assertEquals(0, MapMarks.observeWait(1000, -1));
        org.junit.jupiter.api.Assertions.assertEquals(150, MapMarks.observeWait(1050, 1000));
        org.junit.jupiter.api.Assertions.assertEquals(0, MapMarks.observeWait(1000 + MapMarks.OBSERVE_COOLDOWN, 1000));
        org.junit.jupiter.api.Assertions.assertTrue(MapMarks.observeReplaces(false, false));
        org.junit.jupiter.api.Assertions.assertTrue(MapMarks.observeReplaces(true, true));
        org.junit.jupiter.api.Assertions.assertFalse(MapMarks.observeReplaces(true, false));
    }

    @Test
    void enemySubtypesAndOwnMarks() {
        // подтипы врага как в Squad: пехота, пулемёт, ПТ-расчёт, лёгкая и бронетехника, вертолёт
        for (String icon : new String[] {
            "infantry", "mg", "lat", "hat", "light_veh", "apc", "ifv", "tank", "attack_helo", "transport_helo"
        }) {
            assertTrue(MapMarks.iconAllowed(MapMarks.Side.ENEMY, icon), icon);
        }
        // свои: огневая задача миномёту и планируемый ФОБ — зелёные и жёлтые
        assertTrue(MapMarks.iconAllowed(MapMarks.Side.SQUAD, "fire_mission"));
        assertTrue(MapMarks.iconAllowed(MapMarks.Side.COMMAND, "fob"));
        // огневая задача — не метка врага, пехота — не своя
        assertFalse(MapMarks.iconAllowed(MapMarks.Side.ENEMY, "fire_mission"));
        assertFalse(MapMarks.iconAllowed(MapMarks.Side.SQUAD, "infantry"));
        assertFalse(MapMarks.iconAllowed(MapMarks.Side.SQUAD, null));
        assertFalse(MapMarks.iconAllowed(MapMarks.Side.ENEMY, "../../evil"));
    }

    @Test
    void authorLimitDropsOldest() {
        assertEquals(0, MapMarks.overflow(0, MapMarks.MAX_MARKS_PER_PLAYER));
        assertEquals(0, MapMarks.overflow(MapMarks.MAX_MARKS_PER_PLAYER - 1, MapMarks.MAX_MARKS_PER_PLAYER));
        assertEquals(1, MapMarks.overflow(MapMarks.MAX_MARKS_PER_PLAYER, MapMarks.MAX_MARKS_PER_PLAYER));
        // после смены правил на лету (меньший предел) — снимается сразу весь лишек
        assertEquals(5, MapMarks.overflow(12, 8));
    }

    @Test
    void marksLiveFiveMinutes() {
        assertEquals(20L * 60 * 5, MapMarks.Kind.MARK.life);
    }
}
