package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PublicServerViewTest {
    @Test
    void lobbyIsTheOneWithSeedingThresholds() {
        assertTrue(PublicServerView.isLobby(20));
        assertTrue(PublicServerView.isLobby(0));
        assertFalse(PublicServerView.isLobby(null));
    }

    @Test
    void prewarmedServerAwaitingSettingsIsReserve() {
        assertTrue(PublicServerView.isReserve("AWAITING_SETTINGS", false));
        assertTrue(PublicServerView.isReserve("ERROR", false));
    }

    @Test
    void matchWithAppliedSettingsIsShown() {
        assertFalse(PublicServerView.isReserve("READY", true));
    }

    @Test
    void serverWithoutLobbyCycleIsShown() {
        // ручной запуск/старый матч-сервер стадию не шлёт
        assertFalse(PublicServerView.isReserve(null, false));
        assertFalse(PublicServerView.isReserve("", false));
    }
}
