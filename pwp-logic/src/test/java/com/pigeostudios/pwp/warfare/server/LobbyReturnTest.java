package com.pigeostudios.pwp.warfare.server;

import static org.junit.jupiter.api.Assertions.*;

import com.pigeostudios.pwp.warfare.server.LobbyReturn.Step;
import org.junit.jupiter.api.Test;

class LobbyReturnTest {
    private static final int AFTER_TRANSFER = 40;

    @Test
    void emptyServerHaltsAtOnce() {
        assertEquals(Step.HALT, LobbyReturn.beforeProbe(0, 0, 0));
        // и даже за пределом ожидания — кикать некого
        assertEquals(
                Step.HALT, LobbyReturn.beforeProbe(0, LobbyReturn.maxWaitTicks() + 100, LobbyReturn.MAX_TRANSFERS));
    }

    @Test
    void peopleOnServerAskLobbyFirst() {
        assertEquals(Step.PROBE, LobbyReturn.beforeProbe(3, 0, 0));
        assertEquals(Step.TRANSFER, LobbyReturn.afterProbe(true));
        assertEquals(Step.WAIT, LobbyReturn.afterProbe(false));
    }

    @Test
    void normalReturnHaltsAfterTransferDelayLikeBefore() {
        // лобби отвечает: переброс, через 40 тиков людей нет — halt (как старый таймер «перенос → 2 с → halt»)
        assertEquals(AFTER_TRANSFER, LobbyReturn.nextCheckTicks(Step.TRANSFER, 0, AFTER_TRANSFER));
        assertEquals(Step.HALT, LobbyReturn.beforeProbe(0, AFTER_TRANSFER, 1));
    }

    @Test
    void stuckPlayersGetLimitedRetransfersThenKick() {
        assertEquals(Step.PROBE, LobbyReturn.beforeProbe(1, 40, 1));
        assertEquals(Step.PROBE, LobbyReturn.beforeProbe(1, 80, LobbyReturn.MAX_TRANSFERS - 1));
        assertEquals(Step.KICK, LobbyReturn.beforeProbe(1, 120, LobbyReturn.MAX_TRANSFERS));
    }

    @Test
    void newcomerAfterOthersRanOutGetsOwnTransfer() {
        // трое уже получили по 3 переброса и всё ещё здесь, вошёл новичок: проверка и его переброс, не общий кик
        assertEquals(Step.PROBE, LobbyReturn.beforeProbe(4, 3L * AFTER_TRANSFER, 0));
        assertTrue(LobbyReturn.exhausted(LobbyReturn.MAX_TRANSFERS));
        assertFalse(LobbyReturn.exhausted(0));
        assertFalse(LobbyReturn.exhausted(LobbyReturn.MAX_TRANSFERS - 1));
        // у новичка кончились свои — теперь кик
        assertEquals(Step.KICK, LobbyReturn.beforeProbe(1, 6L * AFTER_TRANSFER, LobbyReturn.MAX_TRANSFERS));
    }

    @Test
    void kickReasonDependsOnLastProbe() {
        // лобби отвечало, переброс не увёл — не «лобби недоступно»
        assertEquals(LobbyReturn.KICK_NOT_MOVED, LobbyReturn.kickKey(true));
        assertEquals(LobbyReturn.KICK_LOBBY_UNAVAILABLE, LobbyReturn.kickKey(false));
        assertNotEquals(LobbyReturn.KICK_NOT_MOVED, LobbyReturn.KICK_LOBBY_UNAVAILABLE);
    }

    @Test
    void unreachableLobbyRetriesUntilCapThenKicks() {
        long elapsed = 0;
        int probes = 0;
        Step step = LobbyReturn.beforeProbe(5, elapsed, 0);
        while (step == Step.PROBE) {
            probes++;
            Step after = LobbyReturn.afterProbe(false);
            elapsed += LobbyReturn.nextCheckTicks(after, elapsed, AFTER_TRANSFER);
            step = LobbyReturn.beforeProbe(5, elapsed, 0);
        }
        assertEquals(Step.KICK, step);
        // кик ровно на пределе, не раньше и не позже
        assertEquals(LobbyReturn.maxWaitTicks(), elapsed);
        assertEquals(LobbyReturn.MAX_WAIT_SECONDS / LobbyReturn.RETRY_SECONDS, probes);
    }

    @Test
    void retryNeverOvershootsCap() {
        long almost = LobbyReturn.maxWaitTicks() - 30;
        assertEquals(30, LobbyReturn.nextCheckTicks(Step.WAIT, almost, AFTER_TRANSFER));
        assertEquals(1, LobbyReturn.nextCheckTicks(Step.WAIT, LobbyReturn.maxWaitTicks() + 5, AFTER_TRANSFER));
        // переброс у самого предела получает своё время на переход
        assertEquals(AFTER_TRANSFER, LobbyReturn.nextCheckTicks(Step.TRANSFER, almost, AFTER_TRANSFER));
    }

    @Test
    void lobbyComingBackMidWaitTransfers() {
        // лобби поднялось на третьей проверке — переброс, а не кик
        long elapsed = 2L * LobbyReturn.RETRY_SECONDS * LobbyReturn.TICKS_PER_SECOND;
        assertEquals(Step.PROBE, LobbyReturn.beforeProbe(4, elapsed, 0));
        assertEquals(Step.TRANSFER, LobbyReturn.afterProbe(true));
    }

    @Test
    void secondsForPlayerRoundUp() {
        assertEquals(0, LobbyReturn.secondsCeil(0));
        assertEquals(1, LobbyReturn.secondsCeil(1));
        assertEquals(1, LobbyReturn.secondsCeil(20));
        assertEquals(2, LobbyReturn.secondsCeil(21));
        assertEquals(LobbyReturn.MAX_WAIT_SECONDS, LobbyReturn.secondsUntilGiveUp(0));
        assertEquals(0, LobbyReturn.secondsUntilGiveUp(LobbyReturn.maxWaitTicks() + 40));
    }
}
