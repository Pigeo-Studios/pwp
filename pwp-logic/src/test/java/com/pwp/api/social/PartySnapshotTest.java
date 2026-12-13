package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** Волна 3Б: книга пати в core, зеркало в лобби — снимок туда-обратно, свои часы зеркала, мусор не роняет. */
class PartySnapshotTest {
    static final String A = "aaaaaaaa-0000-0000-0000-000000000001";
    static final String B = "aaaaaaaa-0000-0000-0000-000000000002";
    static final String C = "aaaaaaaa-0000-0000-0000-000000000003";

    @Test
    void roundTripKeepsPartiesInvitesAndClockOffset() {
        PartyBook core = new PartyBook(new Random(1));
        long coreNow = 1_000_000;
        assertNull(core.invite(A, "Alpha", B, true, false, coreNow));
        assertNull(core.accept(B, "Bravo", coreNow));
        assertNull(core.invite(A, "Alpha", C, true, false, coreNow + 200)); // ещё 60 с с этого тика
        core.presence(B, PartyBook.Presence.APP, coreNow);

        String json = PartyJson.write(core.snapshot(coreNow + 200)).toString();
        PartyBook mirror = new PartyBook();
        long localNow = 5_000; // у лобби свои тики
        mirror.load(PartyJson.read(JsonParser.parseString(json).getAsJsonObject()), localNow);

        PartyBook.Party p = mirror.partyOf(B);
        assertNotNull(p);
        assertEquals(A, p.leader);
        assertEquals(core.partyOf(A).code, p.code);
        assertEquals(PartyBook.Presence.APP, p.member(B).presence);
        assertEquals(core.revision(), mirror.revision());
        PartyBook.Invite inv = mirror.inviteOf(C, localNow);
        assertNotNull(inv);
        assertEquals("Alpha", inv.inviterName());
        assertEquals(60, inv.secondsLeft(localNow));
        assertNotNull(mirror.joinByCode(C, "Charlie", "??????")); // код чужой — отказ, книга живая
    }

    @Test
    void appPresenceKeepsMemberAndLeadership() {
        PartyBook b = new PartyBook(new Random(2));
        assertNull(b.create(A, "Alpha"));
        assertNull(b.invite(A, "Alpha", B, true, false, 0));
        assertNull(b.accept(B, "Bravo", 0));
        b.presence(A, PartyBook.Presence.APP, 0); // лидер ушёл в лаунчер — он на связи
        b.tick(PartyBook.OFFLINE_GRACE_TICKS + 1);
        assertEquals(A, b.partyOf(B).leader);
        assertTrue(b.partyOf(A).has(A));
    }

    @Test
    void garbageIsSkipped() {
        assertNull(PartyJson.read(JsonParser.parseString("{\"x\":1}").getAsJsonObject()));
        PartyBook.Snapshot s = PartyJson.read(
                JsonParser.parseString("{\"parties\":[{\"id\":3,\"leader\":\"zz\",\"members\":[{\"id\":\"" + A
                                + "\",\"presence\":\"WAT\"},{}]},{\"id\":4,\"members\":[]}],\"invites\":[{\"to\":\"" + B
                                + "\",\"partyId\":99}]}")
                        .getAsJsonObject());
        PartyBook m = new PartyBook();
        m.load(s, 0);
        assertEquals(1, m.parties().size());
        assertEquals(A, m.partyOf(A).leader);
        assertEquals(PartyBook.Presence.OFFLINE, m.partyOf(A).member(A).presence);
        assertNull(m.inviteOf(B, 0));
        assertNull(m.create(B, "Bravo")); // id не столкнулся с загруженной пати
        assertTrue(m.partyOf(B).id != 3);
    }
}
