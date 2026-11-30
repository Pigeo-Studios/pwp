package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import org.junit.jupiter.api.Test;

class FireteamRulesTest {
    @Test
    void fireteamPassesToNextMemberNotSquadLeader() {
        assertEquals("b", FireteamRules.nextLeader(List.of("a", "SL", "b", "c"), "a", "SL"));
        assertEquals("c", FireteamRules.nextLeader(List.of("a", "c"), "a", "SL"));
        assertNull(FireteamRules.nextLeader(List.of("a"), "a", "SL"));
        assertNull(FireteamRules.nextLeader(List.of("SL", "a"), "a", "SL"));
        assertNull(FireteamRules.nextLeader(null, "a", "SL"));
    }
}
