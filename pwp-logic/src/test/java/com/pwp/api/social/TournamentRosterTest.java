package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.google.gson.JsonParser;
import java.util.List;
import org.junit.jupiter.api.Test;

class TournamentRosterTest {
    private static final String A = "00000000-0000-0000-0000-00000000000a";
    private static final String B = "00000000-0000-0000-0000-00000000000b";
    private static final String C = "00000000-0000-0000-0000-00000000000c";

    @Test
    void roundTripAndTeams() {
        TournamentRoster r = new TournamentRoster(
                7,
                3,
                "Кубок",
                new TournamentRoster.Side(11, "RED", List.of(A, B)),
                new TournamentRoster.Side(12, "Wolves", List.of(C)));
        TournamentRoster back = TournamentRoster.fromJson(r.toJson());
        assertEquals(r, back);
        assertEquals(TournamentRoster.BLUE, back.teamOf(A.toUpperCase()));
        assertEquals(TournamentRoster.RED, back.teamOf(C));
        assertNull(back.teamOf("00000000-0000-0000-0000-000000000099"));
        assertEquals(11, back.winnerId(true));
        assertEquals(12, back.winnerId(false));
    }

    @Test
    void fromClaimTakesUuids() {
        String json =
                "{\"tournamentId\":5,\"match\":0,\"title\":\"T\",\"a\":{\"id\":1,\"name\":\"X\",\"players\":[{\"uuid\":\""
                        + A + "\",\"name\":\"a\"}]},\"b\":{\"id\":2,\"name\":\"Y\",\"players\":[{\"uuid\":\"" + B
                        + "\",\"name\":\"b\"}]}}";
        TournamentRoster r =
                TournamentRoster.fromClaim(JsonParser.parseString(json).getAsJsonObject());
        assertEquals(List.of(A), r.blue().players());
        assertEquals(List.of(B), r.red().players());
    }

    @Test
    void rejectsBroken() {
        // игрок в обеих командах
        String both = "{\"tournamentId\":5,\"match\":0,\"blue\":{\"id\":1,\"players\":[\"" + A
                + "\"]},\"red\":{\"id\":2,\"players\":[\"" + A + "\"]}}";
        assertNull(TournamentRoster.fromJson(JsonParser.parseString(both).getAsJsonObject()));
        // пустой состав
        String empty =
                "{\"tournamentId\":5,\"match\":0,\"blue\":{\"id\":1,\"players\":[]},\"red\":{\"id\":2,\"players\":[\""
                        + B + "\"]}}";
        assertNull(TournamentRoster.fromJson(JsonParser.parseString(empty).getAsJsonObject()));
        // не uuid
        String junk =
                "{\"tournamentId\":5,\"match\":0,\"blue\":{\"id\":1,\"players\":[\"x\"]},\"red\":{\"id\":2,\"players\":[\""
                        + B + "\"]}}";
        assertNull(TournamentRoster.fromJson(JsonParser.parseString(junk).getAsJsonObject()));
        assertNull(TournamentRoster.fromJson(null));
    }
}
