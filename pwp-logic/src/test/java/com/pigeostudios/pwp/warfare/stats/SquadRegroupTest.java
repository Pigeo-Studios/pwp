package com.pigeostudios.pwp.warfare.stats;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pigeostudios.pwp.warfare.stats.SquadRegroup.Plan;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SquadRegroupTest {
    @Test
    void targetsSkipSelfDuplicatesAndBadNicks() {
        List<String> t =
                SquadRegroup.targets(List.of("Me", "Alex", "alex", "Bad Nick", "Steve_2", "", "Очень", "me"), "me");
        assertEquals(List.of("Alex", "Steve_2"), t);
        assertTrue(SquadRegroup.targets(null, "me").isEmpty());
    }

    @Test
    void targetsAreCapped() {
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 20; i++) many.add("p" + i);
        assertEquals(SquadRegroup.MAX_INVITES, SquadRegroup.targets(many, "me").size());
    }

    @Test
    void nothingIsSentBeforeLobby() {
        Plan p = new Plan(List.of("A", "B"), 0);
        assertNull(p.next(100_000));
        assertFalse(p.started());
    }

    @Test
    void lobbyStartsAfterDelayAndStepsOneByOne() {
        Plan p = new Plan(List.of("A", "B"), 0);
        p.onLobby(1_000, true, List.of());
        assertNull(p.next(1_000 + SquadRegroup.LOBBY_DELAY_MS - 1));
        long t = 1_000 + SquadRegroup.LOBBY_DELAY_MS;
        assertEquals("A", p.next(t));
        assertNull(p.next(t + SquadRegroup.STEP_MS - 1));
        assertEquals("B", p.next(t + SquadRegroup.STEP_MS));
        assertTrue(p.done());
    }

    @Test
    void secondLobbySignalDoesNotRestart() {
        Plan p = new Plan(List.of("A", "B"), 0);
        p.onLobby(0, true, List.of());
        assertEquals("A", p.next(SquadRegroup.LOBBY_DELAY_MS));
        p.onLobby(SquadRegroup.LOBBY_DELAY_MS, true, List.of());
        assertEquals("B", p.next(SquadRegroup.LOBBY_DELAY_MS + SquadRegroup.STEP_MS));
    }

    @Test
    void partyMembersAreSkippedAndNonLeaderSendsOne() {
        Plan p = new Plan(List.of("A", "B", "C"), 0);
        p.onLobby(0, true, List.of("b"));
        assertEquals(List.of("A", "C"), p.pending());

        Plan q = new Plan(List.of("A", "B", "C"), 0);
        q.onLobby(0, false, List.of());
        assertEquals(List.of("A"), q.pending());
    }

    @Test
    void intentExpiresOnlyBeforeLobby() {
        Plan p = new Plan(List.of("A"), 0);
        assertFalse(p.expired(SquadRegroup.EXPIRE_MS));
        assertTrue(p.expired(SquadRegroup.EXPIRE_MS + 1));
        Plan q = new Plan(List.of("A"), 0);
        q.onLobby(10, true, List.of());
        assertFalse(q.expired(SquadRegroup.EXPIRE_MS * 2));
    }
}
