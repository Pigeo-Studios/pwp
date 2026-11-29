package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LeaveRulesTest {
    @Test
    void leavingAliveInBattleIsDeath() {
        assertTrue(LeaveRules.countsAsDeath(true, false, true, false, true, false));
    }

    @Test
    void exceptions() {
        assertFalse(LeaveRules.countsAsDeath(false, false, true, false, true, false)); // ожидание / после победы
        assertFalse(LeaveRules.countsAsDeath(true, true, true, false, true, false)); // перевод в лобби
        assertFalse(LeaveRules.countsAsDeath(true, false, false, false, true, false)); // уже мёртв
        assertFalse(LeaveRules.countsAsDeath(true, false, true, true, true, false)); // наблюдатель
        assertFalse(LeaveRules.countsAsDeath(true, false, true, false, false, false)); // без команды
        assertFalse(LeaveRules.countsAsDeath(true, false, true, false, true, true)); // в своём мейне
    }
}
