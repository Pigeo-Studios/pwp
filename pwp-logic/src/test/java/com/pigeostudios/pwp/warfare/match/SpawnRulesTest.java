package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.pigeostudios.pwp.warfare.match.SpawnRules.PlayerState;
import com.pigeostudios.pwp.warfare.match.SpawnRules.SpawnType;
import org.junit.jupiter.api.Test;

class SpawnRulesTest {
    @Test
    void parsesKnownTypes() {
        assertEquals(SpawnType.Kind.MAIN, SpawnRules.parse("MAIN").kind());
        assertEquals(SpawnType.Kind.RALLY, SpawnRules.parse("RALLY").kind());
        assertEquals(new SpawnType(SpawnType.Kind.HUB, 10, -64, -300), SpawnRules.parse("HUB:10:-64:-300"));
    }

    @Test
    void rejectsGarbage() {
        assertNull(SpawnRules.parse(null));
        assertNull(SpawnRules.parse(""));
        assertNull(SpawnRules.parse("main"));
        assertNull(SpawnRules.parse("HUB"));
        assertNull(SpawnRules.parse("HUB:1:2"));
        assertNull(SpawnRules.parse("HUB:1:2:3:4"));
        assertNull(SpawnRules.parse("HUB:a:2:3"));
        assertNull(SpawnRules.parse("HUB:+1:2:3"));
        assertNull(SpawnRules.parse("HUB:1::3"));
        assertNull(SpawnRules.parse("HUB:-:2:3"));
        assertNotNull(SpawnRules.validateType("x".repeat(65)));
    }

    @Test
    void rejectsOutOfWorld() {
        assertNull(SpawnRules.parse("HUB:30000001:0:0"));
        assertNull(SpawnRules.parse("HUB:0:0:-30000001"));
        assertNull(SpawnRules.parse("HUB:0:2048:0"));
        assertNull(SpawnRules.parse("HUB:0:-2049:0"));
        assertNull(SpawnRules.parse("HUB:9999999999:0:0"));
        assertNotNull(SpawnRules.parse("HUB:30000000:2047:-30000000"));
        assertNull(SpawnRules.validateType("HUB:1:2:3"));
    }

    @Test
    void aliveOnFieldIsDenied() {
        assertNotNull(SpawnRules.denyReason(new PlayerState(false, false, false, false)));
    }

    @Test
    void deadOrSpectatorMayDeploy() {
        assertNull(SpawnRules.denyReason(new PlayerState(true, false, false, false)));
        assertNull(SpawnRules.denyReason(new PlayerState(false, true, false, false)));
    }

    @Test
    void downedMayGiveUp() {
        assertNull(SpawnRules.denyReason(new PlayerState(false, false, true, false)));
    }

    @Test
    void teamKillSpectatorIsDenied() {
        assertNotNull(SpawnRules.denyReason(new PlayerState(false, true, false, true)));
    }

    @Test
    void respawnTimerCountedOnServer() {
        // смерть на тике 1000, таймер 10 с, запас 1 с: ждать до тика 1180
        assertEquals(9, SpawnRules.respawnSecondsLeft(1000, 1000, 10));
        assertEquals(1, SpawnRules.respawnSecondsLeft(1000, 1179, 10));
        assertEquals(0, SpawnRules.respawnSecondsLeft(1000, 1180, 10));
        assertEquals(0, SpawnRules.respawnSecondsLeft(-1, 5, 10)); // не умирал — ожидание старта
        assertEquals(0, SpawnRules.respawnSecondsLeft(1000, 1000, 0));
    }

    @Test
    void spawnWaves() {
        assertEquals(0, SpawnRules.waveSecondsLeft(0, 0));
        assertEquals(0, SpawnRules.waveSecondsLeft(SpawnRules.WAVE_WINDOW_TICKS - 1, 0));
        assertEquals(18, SpawnRules.waveSecondsLeft(SpawnRules.WAVE_WINDOW_TICKS + 1, 0)); // 359 тиков
        assertEquals(1, SpawnRules.waveSecondsLeft(SpawnRules.WAVE_TICKS - 5, 0));
        // запас сервера: чуть до и чуть после окна — ещё можно
        assertEquals(0, SpawnRules.waveSecondsLeft(SpawnRules.WAVE_TICKS - 5, 10));
        assertEquals(0, SpawnRules.waveSecondsLeft(SpawnRules.WAVE_WINDOW_TICKS + 5, 10));
        // ралли — волна раз в минуту, ФОБ — раз в 20 с
        int rally = SpawnRules.waveTicks(SpawnRules.SpawnType.Kind.RALLY);
        assertEquals(60 * 20, rally);
        assertEquals(SpawnRules.WAVE_TICKS, SpawnRules.waveTicks(SpawnRules.SpawnType.Kind.HUB));
        assertEquals(0, SpawnRules.waveSecondsLeft(rally + 5, 0, rally));
        assertEquals(40, SpawnRules.waveSecondsLeft(SpawnRules.WAVE_TICKS, 0, rally)); // 400-й тик из 1200
        org.junit.jupiter.api.Assertions.assertTrue(SpawnRules.waved(SpawnRules.SpawnType.Kind.HUB));
        org.junit.jupiter.api.Assertions.assertFalse(SpawnRules.waved(SpawnRules.SpawnType.Kind.MAIN));
    }
}
