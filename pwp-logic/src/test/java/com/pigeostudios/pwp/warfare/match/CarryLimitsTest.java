package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class CarryLimitsTest {
    @Test
    void onlyAboveLimitIsExcess() {
        assertEquals(0, CarryLimits.excess(0, CarryLimits.MORTAR_SHELLS));
        assertEquals(0, CarryLimits.excess(8, CarryLimits.MORTAR_SHELLS));
        assertEquals(12, CarryLimits.excess(20, CarryLimits.MORTAR_SHELLS));
    }
}
