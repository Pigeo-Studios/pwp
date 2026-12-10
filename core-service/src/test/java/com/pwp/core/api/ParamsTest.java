package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ParamsTest {
    @Test
    void clampsAndFallsBack() {
        assertEquals(50, Params.clampInt(null, 50, 1, 100));
        assertEquals(50, Params.clampInt("abc", 50, 1, 100));
        assertEquals(1, Params.clampInt("0", 50, 1, 100));
        assertEquals(1, Params.clampInt("-7", 50, 1, 100));
        assertEquals(100, Params.clampInt("1000000", 50, 1, 100));
        assertEquals(100, Params.clampInt("99999999999999", 50, 1, 100));
        assertEquals(25, Params.clampInt(" 25 ", 50, 1, 100));
    }

    @Test
    void longOrFallsBack() {
        assertEquals(7L, Params.longOr(" 7 ", -1));
        assertEquals(-1L, Params.longOr(null, -1));
        assertEquals(-1L, Params.longOr("  ", -1));
        assertEquals(0L, Params.longOr("abc", 0));
        assertEquals(1_700_000_000_000L, Params.longOr("1700000000000", 0));
    }
}
