package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class BanDurationTest {
    @Test
    void parsesUnits() {
        assertEquals(30, BanDuration.minutes("30m"));
        assertEquals(120, BanDuration.minutes("2h"));
        assertEquals(120, BanDuration.minutes("2"));
        assertEquals(7 * 1440, BanDuration.minutes(" 7D "));
        assertEquals(14 * 1440, BanDuration.minutes("2w"));
    }

    @Test
    void permanentOnlyWhenAsked() {
        assertEquals(BanDuration.PERMANENT, BanDuration.minutes(null));
        assertEquals(BanDuration.PERMANENT, BanDuration.minutes(""));
        assertEquals(BanDuration.PERMANENT, BanDuration.minutes("perm"));
        assertEquals(BanDuration.PERMANENT, BanDuration.minutes("0"));
    }

    @Test
    void garbageIsErrorNotForever() {
        assertEquals(BanDuration.INVALID, BanDuration.minutes("7дн"));
        assertEquals(BanDuration.INVALID, BanDuration.minutes("abc"));
        assertEquals(BanDuration.INVALID, BanDuration.minutes("-5h"));
        assertEquals(BanDuration.INVALID, BanDuration.minutes("0m"));
        assertEquals(BanDuration.INVALID, BanDuration.minutes("9999999w"));
    }
}
