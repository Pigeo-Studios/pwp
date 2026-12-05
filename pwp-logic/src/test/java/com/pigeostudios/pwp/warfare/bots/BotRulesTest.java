package com.pigeostudios.pwp.warfare.bots;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class BotRulesTest {
    @Test
    void namesAreRecognisedAndReused() {
        assertEquals("BOT_01", BotRules.freeName(List.of()));
        assertEquals("BOT_02", BotRules.freeName(List.of("bot_01", "Steve", "BOT_03")));
        assertTrue(BotRules.isBotName("BOT_64"));
        assertFalse(BotRules.isBotName("BOT_1"));
        assertFalse(BotRules.isBotName("BOT_xx"));
        assertFalse(BotRules.isBotName("Steve"));
        assertFalse(BotRules.isBotName(null));
    }

    @Test
    void travellingBotKeepsItsNameWhenFree() {
        assertEquals("BOT_05", BotRules.nameFor("BOT_05", List.of("BOT_01")));
        assertEquals("BOT_02", BotRules.nameFor("bot_01".toUpperCase(), List.of("bot_01")));
        assertEquals("BOT_01", BotRules.nameFor("Steve", List.of()));
        assertEquals("BOT_01", BotRules.nameFor(null, List.of()));
    }

    @Test
    void noNameWhenAllTaken() {
        List<String> all = new ArrayList<>();
        for (int i = 1; i <= BotRules.MAX_BOTS; i++) all.add(BotRules.name(i));
        assertNull(BotRules.freeName(all));
    }

    @Test
    void uuidIsStablePerName() {
        assertEquals(BotRules.uuidOf("BOT_01"), BotRules.uuidOf("BOT_01"));
        assertFalse(BotRules.uuidOf("BOT_01").equals(BotRules.uuidOf("BOT_02")));
    }

    @Test
    void botsKeepSlotsOnlyWhenAsked() {
        assertEquals(8, BotRules.canAdd(8, 0, 1, 100, 0));
        assertEquals(19, BotRules.canAdd(40, 0, 1, 20, 0));
        assertEquals(17, BotRules.canAdd(40, 0, 1, 20, BotRules.FREE_SLOTS));
        assertEquals(0, BotRules.canAdd(5, 10, 19, 20, BotRules.FREE_SLOTS));
        assertEquals(4, BotRules.canAdd(40, BotRules.MAX_BOTS - 4, 96, 200, 0));
        assertEquals(0, BotRules.canAdd(-3, 0, 1, 100, 0));
    }

    @Test
    void realPlayerEvictsBotsWhenServerIsAlmostFull() {
        assertEquals(0, BotRules.toEvict(18, 20, 10));
        assertEquals(1, BotRules.toEvict(19, 20, 10));
        assertEquals(2, BotRules.toEvict(20, 20, 10));
        assertEquals(0, BotRules.toEvict(20, 20, 0));
    }

    @Test
    void steeringUsesMinecraftYaw() {
        assertEquals(0F, BotSteering.toward(0, 0, 0, 10, 1).yaw(), 0.01F);
        assertEquals(-90F, BotSteering.toward(0, 0, 10, 0, 1).yaw(), 0.01F);
        assertEquals(90F, BotSteering.toward(0, 0, -10, 0, 1).yaw(), 0.01F);
        assertTrue(BotSteering.toward(0, 0, 10, 0, 1).walk());
        assertFalse(BotSteering.toward(0, 0, 0.5, 0.5, 1).walk());
    }

    @Test
    void stuckBotSidestepsThenGetsNudged() {
        BotSteering.Stuck s = new BotSteering.Stuck();
        assertEquals(BotSteering.Unstick.NONE, s.step(0, 0));
        assertEquals(BotSteering.Unstick.NONE, s.step(0, 0));
        assertEquals(BotSteering.Unstick.SIDESTEP, s.step(0, 0));
        BotSteering.Unstick last = BotSteering.Unstick.NONE;
        for (int i = 0; i < 6; i++) last = s.step(0, 0);
        assertEquals(BotSteering.Unstick.NUDGE, last);
        assertEquals(BotSteering.Unstick.NONE, s.step(0, 0));
    }

    @Test
    void movingBotIsNotStuck() {
        BotSteering.Stuck s = new BotSteering.Stuck();
        for (int i = 0; i < 20; i++) assertEquals(BotSteering.Unstick.NONE, s.step(i * 2.0, 0));
    }

    @Test
    void behaviorIds() {
        assertEquals(BotBehavior.CAPTURE, BotBehavior.byId("capture"));
        assertNull(BotBehavior.byId("CAPTURE"));
        assertNull(BotBehavior.byId("fly"));
    }
}
