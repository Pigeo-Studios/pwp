package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.social.Privacy.Audience;
import com.pwp.api.social.Privacy.Field;
import com.pwp.api.social.Privacy.Relation;
import org.junit.jupiter.api.Test;

class PrivacyTest {
    @Test
    void defaultsAreOpenExceptMessages() {
        for (Field f : Field.values()) {
            Audience want = f == Field.MESSAGES ? Audience.CIRCLE : Audience.ALL;
            assertEquals(want, Privacy.DEFAULT.get(f), f.key);
            assertTrue(f.options.contains(f.def), f.key);
        }
    }

    @Test
    void encodeParseRoundTrip() {
        Privacy.Settings s =
                Privacy.DEFAULT.with(Field.PROFILE, Audience.NOBODY).with(Field.ONLINE, Audience.CIRCLE);
        assertEquals(s, Privacy.parse(s.encode()));
        assertEquals("NOBODY", s.toMap().get("profile"));
    }

    @Test
    void parseIgnoresJunkAndForbiddenOptions() {
        Privacy.Settings s = Privacy.parse("profile=CIRCLE,messages=ALL,bogus=NOBODY,online=xx,=,friendRequests");
        assertEquals(Audience.CIRCLE, s.get(Field.PROFILE));
        assertEquals(Audience.CIRCLE, s.get(Field.MESSAGES)); // ALL для ЛС не бывает — по умолчанию
        assertEquals(Audience.ALL, s.get(Field.ONLINE));
        assertEquals(Privacy.DEFAULT, Privacy.parse(null));
        assertEquals(Privacy.DEFAULT, Privacy.parse(""));
    }

    @Test
    void withRejectsOptionOutsideField() {
        assertNull(Privacy.DEFAULT.with(Field.MESSAGES, Audience.ALL));
        assertNull(Privacy.DEFAULT.with(Field.PROFILE, null));
    }

    @Test
    void circleMeansFriendsAndClanmates() {
        assertTrue(Privacy.allows(Field.PROFILE, Audience.CIRCLE, Relation.FRIEND));
        assertTrue(Privacy.allows(Field.PROFILE, Audience.CIRCLE, Relation.CLANMATE));
        assertFalse(Privacy.allows(Field.PROFILE, Audience.CIRCLE, Relation.FRIEND_OF_FRIEND));
        assertFalse(Privacy.allows(Field.PROFILE, Audience.CIRCLE, Relation.STRANGER));
        // заявки в друзья: «свои» — ещё и друзья друзей
        assertTrue(Privacy.allows(Field.FRIEND_REQUESTS, Audience.CIRCLE, Relation.FRIEND_OF_FRIEND));
        assertFalse(Privacy.allows(Field.FRIEND_REQUESTS, Audience.CIRCLE, Relation.STRANGER));
    }

    @Test
    void selfAlwaysAllowedNobodyBlocksEveryoneElse() {
        for (Field f : Field.values()) {
            assertTrue(Privacy.allows(f, Audience.NOBODY, Relation.SELF));
            assertFalse(Privacy.allows(f, Audience.NOBODY, Relation.FRIEND));
            assertTrue(Privacy.allows(f, Audience.ALL, Relation.STRANGER));
        }
        assertEquals(
                Privacy.DENY,
                Privacy.deny(
                        Privacy.DEFAULT.with(Field.CLAN_INVITES, Audience.NOBODY),
                        Field.CLAN_INVITES,
                        Relation.FRIEND));
        assertNull(Privacy.deny(Privacy.DEFAULT, Field.CLAN_INVITES, Relation.STRANGER));
    }

    @Test
    void relationPriority() {
        assertEquals(Relation.SELF, Privacy.relation(true, true, true, true));
        assertEquals(Relation.FRIEND, Privacy.relation(false, true, true, true));
        assertEquals(Relation.CLANMATE, Privacy.relation(false, false, true, true));
        assertEquals(Relation.FRIEND_OF_FRIEND, Privacy.relation(false, false, false, true));
        assertEquals(Relation.STRANGER, Privacy.relation(false, false, false, false));
    }

    @Test
    void shownStatusHidesOnlineThenPlace() {
        WhereNow.Status match = WhereNow.Status.MATCH;
        // по умолчанию: свои — место, чужие — «в сети»
        assertEquals(match, Privacy.shownStatus(match, Privacy.DEFAULT, Relation.FRIEND));
        assertEquals(WhereNow.Status.ONLINE, Privacy.shownStatus(match, Privacy.DEFAULT, Relation.STRANGER));
        Privacy.Settings circle = Privacy.DEFAULT.with(Field.ONLINE, Audience.CIRCLE);
        assertEquals(WhereNow.Status.OFFLINE, Privacy.shownStatus(match, circle, Relation.STRANGER));
        assertEquals(match, Privacy.shownStatus(match, circle, Relation.CLANMATE));
        Privacy.Settings nobody = Privacy.DEFAULT.with(Field.ONLINE, Audience.NOBODY);
        assertEquals(WhereNow.Status.OFFLINE, Privacy.shownStatus(match, nobody, Relation.FRIEND));
        assertEquals(match, Privacy.shownStatus(match, nobody, Relation.SELF));
    }

    @Test
    void clanRoster() {
        assertEquals(Audience.ALL, Privacy.clanRoster(0));
        assertEquals(Audience.CIRCLE, Privacy.clanRoster(1));
        assertEquals(Audience.ALL, Privacy.clanRoster(7));
        assertEquals(1, Privacy.clanRosterCode(Audience.CIRCLE));
        assertTrue(Privacy.clanRosterShown(Audience.ALL, false));
        assertFalse(Privacy.clanRosterShown(Audience.CIRCLE, false));
        assertTrue(Privacy.clanRosterShown(Audience.CIRCLE, true));
    }
}
