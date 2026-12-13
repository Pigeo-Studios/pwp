package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.pwp.core.social.Presence;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Статус соклановцев в ответе {@code /clans/me}: тот же источник, что у друзей. */
class ClanPresenceTest {
    private static final String A = "00000000-0000-0000-0000-00000000000a";
    private static final String B = "00000000-0000-0000-0000-00000000000b";
    private static final String C = "00000000-0000-0000-0000-00000000000c";

    @Test
    void membersGetLobbyMatchOffline() {
        long t = 1_000_000L;
        Presence.heartbeat("lobby_cp", "", "", List.of(A), List.of("Alpha"), t);
        Presence.heartbeat("match_cp", "takmachka", "aas", List.of(B), List.of("Bravo"), t);
        List<Map<String, Object>> members = new ArrayList<>();
        for (String u : List.of(A, B, C)) {
            Map<String, Object> m = new HashMap<>();
            m.put("uuid", u);
            members.add(m);
        }
        Map<String, Object> clan = new HashMap<>();
        clan.put("members", members);
        Map<String, Object> me = new HashMap<>();
        me.put("clan", clan);

        ClanController.withPresence(me, "", t + 1000);

        assertEquals("LOBBY", members.get(0).get("status"));
        assertEquals("MATCH", members.get(1).get("status"));
        assertEquals("takmachka", members.get(1).get("map"));
        assertEquals("OFFLINE", members.get(2).get("status"));
        assertFalse(members.get(2).containsKey("map"));
    }

    @Test
    void noClanIsUntouched() {
        Map<String, Object> me = new HashMap<>();
        ClanController.withPresence(me, "", 0);
        ClanController.withPresence(null, "", 0);
        assertFalse(me.containsKey("clan"));
    }
}
