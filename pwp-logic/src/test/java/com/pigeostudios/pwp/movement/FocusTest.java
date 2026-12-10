package com.pigeostudios.pwp.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FocusTest {
    @Test
    void breathRunsOutAndRecovers() {
        float b = 1F;
        boolean on = false;
        int held = 0;
        for (int i = 0; i < 400; i++) {
            on = Focus.active(true, on, b);
            if (!on) break;
            b = Focus.tick(b, true);
            held++;
        }
        assertTrue(Math.abs(held - Focus.HOLD_TICKS) <= 1, "держится ~6 с: " + held);
        // выдохся: пока не восстановится до RESUME — не включается
        assertFalse(Focus.active(true, false, 0.1F));
        assertTrue(Focus.active(true, false, Focus.RESUME));
        // уже действующий фокус держится и ниже порога
        assertTrue(Focus.active(true, true, 0.1F));
        for (int i = 0; i < Focus.RECOVER_TICKS + 1; i++) b = Focus.tick(b, false);
        assertEquals(1F, b);
    }

    @Test
    void suppressedCannotHoldBreath() {
        assertEquals(Focus.SWAY_FACTOR, Focus.swayFactor(true, false));
        assertEquals(1F, Focus.swayFactor(true, true));
        assertEquals(1F, Focus.swayFactor(false, false));
        assertFalse(Focus.active(false, true, 1F));
    }
}
