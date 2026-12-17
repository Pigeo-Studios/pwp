package com.pwp.api.lobby;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.lobby.LobbySit.Deny;
import org.junit.jupiter.api.Test;

class LobbySitTest {
    @Test
    void seatSitsBelowSurfaceSoThighsRestOnIt() {
        // нижняя половина ступеньки на y=64 — поверхность 64,5
        assertEquals(64.26, LobbySit.seatY(64.5), 1e-9);
        // седок: сиденье −0,35 + шарнир 0,70 − полноги 0,12 = низ бедра на поверхности
        assertEquals(64.5, LobbySit.seatY(64.5) - 0.35 + 0.704 - 0.117, 0.01);
    }

    @Test
    void standingOnGroundMaySit() {
        assertEquals(Deny.OK, LobbySit.check(true, false, false, false, true, false, false));
    }

    @Test
    void midAirOnlyByClickingBlock() {
        assertEquals(Deny.NOT_GROUNDED, LobbySit.check(true, false, false, false, false, false, false));
        assertEquals(Deny.OK, LobbySit.check(true, false, false, false, false, true, false));
    }

    @Test
    void takenSeatRefused() {
        assertEquals(Deny.TAKEN, LobbySit.check(true, false, false, false, true, true, true));
    }

    @Test
    void deadSpectatorRidingOrSleepingIgnored() {
        assertEquals(Deny.BUSY, LobbySit.check(false, false, false, false, true, false, false));
        assertEquals(Deny.BUSY, LobbySit.check(true, true, false, false, true, false, false));
        assertEquals(Deny.BUSY, LobbySit.check(true, false, true, false, true, false, false));
        assertEquals(Deny.BUSY, LobbySit.check(true, false, false, true, true, false, false));
    }

    @Test
    void reach() {
        assertTrue(LobbySit.inReach(3.5 * 3.5));
        assertFalse(LobbySit.inReach(3.6 * 3.6));
    }
}
