package com.pigeostudios.pwp.warfare.map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PathLifeTest {
    @Test
    void fadesAndExpires() {
        assertEquals(1F, PathLife.alpha(0));
        assertEquals(1F, PathLife.alpha(-50)); // часы разошлись — не прятать
        assertEquals(1F, PathLife.alpha(PathLife.LIFETIME_TICKS / 10));
        float mid = PathLife.alpha(PathLife.LIFETIME_TICKS * 6 / 10);
        assertTrue(mid > 0F && mid < 1F);
        assertEquals(0F, PathLife.alpha(PathLife.LIFETIME_TICKS));
        assertTrue(PathLife.expired(100, 100 + PathLife.LIFETIME_TICKS));
        assertFalse(PathLife.expired(100, 200));
        assertFalse(PathLife.expired(0, 1_000_000)); // без времени создания — не истекает по часам
    }

    @Test
    void newPathReplacesSameAuthorTypeSquad() {
        assertTrue(PathLife.replaces("Bob", "squad", 2, "Bob", "squad", 2));
        assertFalse(PathLife.replaces("Bob", "squad", 2, "Bob", "squad", 3));
        assertFalse(PathLife.replaces("Bob", "squad", 2, "Ann", "squad", 2));
        assertFalse(PathLife.replaces("", "squad", 2, "", "squad", 2));
    }
}
