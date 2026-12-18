package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SquadNudgeTest {

    @Test
    void firstHintAfterDelayThenEveryTwoMinutes() {
        SquadNudge n = new SquadNudge();
        assertFalse(n.update("a", true, 0));
        assertFalse(n.update("a", true, SquadNudge.DELAY_TICKS - 1));
        assertTrue(n.update("a", true, SquadNudge.DELAY_TICKS));
        assertFalse(n.update("a", true, SquadNudge.DELAY_TICKS + 20));
        assertFalse(n.update("a", true, SquadNudge.DELAY_TICKS + SquadNudge.REPEAT_TICKS - 1));
        assertTrue(n.update("a", true, SquadNudge.DELAY_TICKS + SquadNudge.REPEAT_TICKS));
    }

    @Test
    void joiningSquadResetsCount() {
        SquadNudge n = new SquadNudge();
        n.update("a", true, 0);
        assertFalse(n.update("a", false, 1000));
        assertEquals(0, n.tracked());
        // снова без отряда — ждать полный срок заново
        assertFalse(n.update("a", true, 2000));
        assertFalse(n.update("a", true, 2000 + SquadNudge.DELAY_TICKS - 1));
        assertTrue(n.update("a", true, 2000 + SquadNudge.DELAY_TICKS));
    }

    @Test
    void clockRestartStartsOver() {
        SquadNudge n = new SquadNudge();
        n.update("a", true, 10_000);
        assertFalse(n.update("a", true, 5), "новый бой: часы матча меньше начала отсчёта");
        assertTrue(n.update("a", true, 5 + SquadNudge.DELAY_TICKS));
    }

    @Test
    void forgetAndClear() {
        SquadNudge n = new SquadNudge();
        n.update("a", true, 0);
        n.update("b", true, 0);
        n.forget("a");
        assertEquals(1, n.tracked());
        n.clear();
        assertEquals(0, n.tracked());
    }
}
