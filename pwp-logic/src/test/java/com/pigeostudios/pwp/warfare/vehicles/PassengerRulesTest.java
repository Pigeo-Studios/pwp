package com.pigeostudios.pwp.warfare.vehicles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PassengerRulesTest {
    @Test
    void enter() {
        assertTrue(PassengerRules.canEnter(true, false, 2));
        assertFalse(PassengerRules.canEnter(false, false, 2), "чужая команда");
        assertFalse(PassengerRules.canEnter(true, true, 2), "уже внутри");
        assertFalse(PassengerRules.canEnter(true, false, 0), "мест нет");
    }

    @Test
    void manage() {
        assertTrue(PassengerRules.canManage(true, true, true, true, false), "лидер, машина его отряда");
        assertTrue(PassengerRules.canManage(true, true, false, false, true), "незакреплённая, лидер внутри");
        assertFalse(PassengerRules.canManage(true, true, false, true, true), "чужой отряд");
        assertFalse(PassengerRules.canManage(true, false, true, true, true), "не лидер");
        assertFalse(PassengerRules.canManage(false, true, true, true, true), "чужая команда");
    }

    @Test
    void freeSeatPrefersPassengerSeats() {
        assertEquals(2, PassengerRules.freeSeat(new boolean[] {true, true, false, false}));
        assertEquals(0, PassengerRules.freeSeat(new boolean[] {false, true}), "свободно только место водителя");
        assertEquals(-1, PassengerRules.freeSeat(new boolean[] {true, true}));
        assertEquals(1, PassengerRules.freeSeat(new boolean[] {false, false}));
    }
}
