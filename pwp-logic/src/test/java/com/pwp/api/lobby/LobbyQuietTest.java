package com.pwp.api.lobby;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class LobbyQuietTest {
    @Test
    void hubAsBefore() {
        assertTrue(LobbyQuiet.autoOpen(false));
        assertTrue(LobbyQuiet.cycleChat(false));
        assertTrue(LobbyQuiet.autoTransfer(false, false));
    }

    @Test
    void rangeLeftAlone() {
        assertFalse(LobbyQuiet.autoOpen(true), "меню само не всплывает");
        assertFalse(LobbyQuiet.cycleChat(true), "чат цикла не сыплется");
        assertFalse(LobbyQuiet.autoTransfer(true, false), "не голосовал — не перебрасывать");
    }

    @Test
    void voterGoesEvenFromRange() {
        assertTrue(LobbyQuiet.autoTransfer(true, true));
    }
}
