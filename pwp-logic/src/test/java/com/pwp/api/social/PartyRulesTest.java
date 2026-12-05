package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.lobby.MatchHandoff;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PartyRulesTest {
    @Test
    void partyTeamIsLeadersElseMajority() {
        assertEquals("Red", PartyRules.partyTeam("RED", List.of("Blue", "Blue")));
        assertEquals("Blue", PartyRules.partyTeam("", List.of("Blue", "Red", "Blue")));
        assertEquals("Red", PartyRules.partyTeam("NEUTRAL", List.of("Red")));
        assertEquals("Blue", PartyRules.partyTeam(null, List.of("Red", "Blue")));
        assertNull(PartyRules.partyTeam(null, List.of("", "NEUTRAL")));
    }

    @Test
    void followLeadersSquadElseMostPartyMembers() {
        assertEquals(3, PartyRules.squadToFollow(3, Map.of(1, 5), id -> false));
        // отряд лидера полон — туда, где больше своих
        assertEquals(1, PartyRules.squadToFollow(3, Map.of(1, 2, 2, 1), id -> id == 3));
        // поровну — меньший id
        assertEquals(2, PartyRules.squadToFollow(-1, Map.of(5, 1, 2, 1), id -> false));
        assertEquals(-1, PartyRules.squadToFollow(-1, Map.of(5, 1), id -> true));
        assertEquals(-1, PartyRules.squadToFollow(-1, Map.of(), id -> false));
    }

    @Test
    void waitOnlyForPartyTeamWhenFull() {
        assertTrue(PartyRules.shouldWait("BLUE", "Blue", true));
        assertFalse(PartyRules.shouldWait("RED", "Blue", true));
        assertFalse(PartyRules.shouldWait("BLUE", "Blue", false));
        assertFalse(PartyRules.shouldWait("BLUE", null, true));
    }

    private static final String U1 = "00000000-0000-0000-0000-000000000001";
    private static final String U2 = "00000000-0000-0000-0000-000000000002";
    private static final String U3 = "00000000-0000-0000-0000-000000000003";

    @Test
    void partiesFileRoundTripAndRejectsBadEntries() {
        JsonObject o = MatchHandoff.partiesToJson(List.of(
                new MatchHandoff.PartyEntry(1, U1, List.of(U1, U2)), new MatchHandoff.PartyEntry(2, U3, List.of(U3))));
        List<MatchHandoff.PartyEntry> back = MatchHandoff.partiesFromJson(
                JsonParser.parseString(o.toString()).getAsJsonObject());
        assertEquals(2, back.size());
        assertEquals(List.of(U1, U2), back.get(0).members());

        String bad = "{\"parties\":["
                + "{\"id\":1,\"leader\":\"" + U3 + "\",\"members\":[\"" + U1 + "\"]}," // лидер не в составе
                + "{\"id\":2,\"leader\":\"x\",\"members\":[\"x\"]}," // не uuid
                + "{\"id\":3,\"leader\":\"" + U1 + "\",\"members\":[\"" + U1 + "\"]},"
                + "{\"id\":4,\"leader\":\"" + U1 + "\",\"members\":[\"" + U1 + "\"]}" // уже в пати 3
                + "]}";
        List<MatchHandoff.PartyEntry> parsed =
                MatchHandoff.partiesFromJson(JsonParser.parseString(bad).getAsJsonObject());
        assertEquals(1, parsed.size());
        assertEquals(3, parsed.get(0).id());
    }

    @Test
    void onlineFileRoundTrip() {
        JsonObject o = MatchHandoff.onlineToJson(List.of(U1, "junk", U2), 123);
        assertEquals(List.of(U1, U2), MatchHandoff.onlineFromJson(o));
        assertEquals(123, MatchHandoff.onlineWrittenAt(o));
        assertEquals(List.of(), MatchHandoff.onlineFromJson(null));
    }
}
