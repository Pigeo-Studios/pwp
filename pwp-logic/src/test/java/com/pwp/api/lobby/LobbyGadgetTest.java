package com.pwp.api.lobby;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class LobbyGadgetTest {
    @Test
    void sitForAllPopperForAllyMarkerForVeteran() {
        assertTrue(LobbyGadget.SIT.allowed(0));
        assertFalse(LobbyGadget.POPPER.allowed(0));
        assertTrue(LobbyGadget.POPPER.allowed(1));
        assertFalse(LobbyGadget.PAINT.allowed(1));
        assertTrue(LobbyGadget.PAINT.allowed(2));
        assertTrue(LobbyGadget.PAINT.allowed(3));
    }

    @Test
    void idRoundTrip() {
        for (LobbyGadget g : LobbyGadget.values()) assertEquals(g, LobbyGadget.byId(g.id()));
        assertNull(LobbyGadget.byId("nope"));
        assertNull(LobbyGadget.byId(null));
    }

    @Test
    void ownHotbarSlotWhenFree() {
        boolean[] empty = new boolean[LobbyGadget.MAIN_SLOTS];
        Arrays.fill(empty, true);
        assertEquals(6, LobbyGadget.SIT.place(empty));
        assertEquals(7, LobbyGadget.PAINT.place(empty));
        assertEquals(8, LobbyGadget.POPPER.place(empty));
    }

    @Test
    void kitInHotbarPushesToBackpack() {
        boolean[] empty = new boolean[LobbyGadget.MAIN_SLOTS];
        Arrays.fill(empty, true);
        for (int i = 0; i < 9; i++) empty[i] = false;
        empty[9] = false;
        assertEquals(10, LobbyGadget.SIT.place(empty));
    }

    @Test
    void lastResortHotbarThenNothing() {
        boolean[] empty = new boolean[LobbyGadget.MAIN_SLOTS];
        empty[2] = true;
        assertEquals(2, LobbyGadget.POPPER.place(empty));
        assertEquals(-1, LobbyGadget.POPPER.place(new boolean[LobbyGadget.MAIN_SLOTS]));
    }
}
