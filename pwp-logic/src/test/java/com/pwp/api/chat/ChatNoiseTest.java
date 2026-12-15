package com.pwp.api.chat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ChatNoiseTest {
    @Test
    void joinLeaveAndAdvancementsAreDropped() {
        assertTrue(ChatNoise.dropBroadcast("multiplayer.player.joined", false));
        assertTrue(ChatNoise.dropBroadcast("multiplayer.player.left", false));
        assertTrue(ChatNoise.dropBroadcast("chat.type.advancement.task", false));
    }

    @Test
    void everythingElseAndOverlayStay() {
        assertFalse(ChatNoise.dropBroadcast("pwp_lobby.msg.layer_winner", false));
        assertFalse(ChatNoise.dropBroadcast("death.attack.player", false), "смерти выключает gamerule карты");
        assertFalse(ChatNoise.dropBroadcast("multiplayer.player.joined", true), "плашку не трогаем");
        assertFalse(ChatNoise.dropBroadcast(null, false));
    }
}
