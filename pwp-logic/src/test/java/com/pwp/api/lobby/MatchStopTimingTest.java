package com.pwp.api.lobby;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class MatchStopTimingTest {
    @Test
    void lobbyWaitsLongerThanEndScreenAndHalt() {
        // сигнал замечен, итоги показаны, игроки перенесены, halt — и ещё запас на сохранение
        long matchNeedsMs = MatchStopTiming.END_SCREEN_SECONDS * 1000L
                + (MatchStopTiming.SIGNAL_POLL_TICKS + MatchStopTiming.HALT_AFTER_TRANSFER_TICKS) * 50L;
        assertTrue(MatchStopTiming.lobbyKillAfterMs() >= matchNeedsMs + 30_000L);
    }

    @Test
    void hungMatchIsStillKilledSoon() {
        assertTrue(MatchStopTiming.lobbyKillAfterMs() <= 180_000L);
    }
}
