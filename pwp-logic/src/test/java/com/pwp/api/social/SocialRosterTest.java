package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.social.ClanRules.Role;
import com.pwp.api.social.SocialMenu.Presence;
import com.pwp.api.social.SocialRoster.Group;
import com.pwp.api.social.SocialRoster.Row;
import java.util.List;
import org.junit.jupiter.api.Test;

class SocialRosterTest {
    private static final String ME = "00000000-0000-0000-0000-000000000001";
    private static final String A = "00000000-0000-0000-0000-00000000000a";
    private static final String B = "00000000-0000-0000-0000-00000000000b";
    private static final String C = "00000000-0000-0000-0000-00000000000c";
    private static final String D = "00000000-0000-0000-0000-00000000000d";
    private static final String E = "00000000-0000-0000-0000-00000000000e";

    private static List<String> names(List<Row> rows, Group g) {
        return rows.stream()
                .filter(r -> r.group() == g)
                .map(r -> r.person().name())
                .toList();
    }

    @Test
    void personAppearsOnceInFirstGroupWithMergedFacts() {
        List<Row> rows = new SocialRoster.Builder()
                .me(ME)
                .party(ME, "Me", Presence.LOBBY, true)
                .party(A, "Alpha", Presence.LOBBY, false)
                .friend(A, "Alpha", Presence.LOBBY, "", 0)
                .clan(A, "Alpha", Role.OFFICER, false, false, Presence.LOBBY, "")
                .friend(B, "Bravo", Presence.MATCH, "fallujah", 0)
                .clan(B, "Bravo", Role.MEMBER, false, false, Presence.MATCH, "fallujah")
                .build();
        assertEquals(List.of("Me", "Alpha"), names(rows, Group.PARTY));
        assertEquals(List.of("Bravo"), names(rows, Group.CLAN));
        assertTrue(names(rows, Group.FRIENDS).isEmpty());
        SocialRoster.Person alpha = rows.get(1).person();
        assertTrue(alpha.friend());
        assertEquals(Role.OFFICER, alpha.clanRole());
        assertTrue(alpha.inMyParty());
        assertTrue(rows.get(0).person().me());
    }

    @Test
    void clanShowsOnlyKnownOnlineAndLobbyFirst() {
        List<Row> rows = new SocialRoster.Builder()
                .me(ME)
                .clan(ME, "Me", Role.LEADER, false, false, Presence.LOBBY, "")
                .clan(A, "Zulu", Role.MEMBER, false, false, Presence.MATCH, "x")
                .clan(B, "Yankee", Role.MEMBER, false, false, Presence.LOBBY, "")
                .clan(C, "Xray", Role.MEMBER, false, false, Presence.OFFLINE, "")
                .clan(D, "Whiskey", Role.MEMBER, false, false, null, "")
                .build();
        assertEquals(List.of("Yankee", "Zulu"), names(rows, Group.CLAN));
    }

    @Test
    void friendsOrderedOnlineThenRecentlySeen() {
        List<Row> rows = new SocialRoster.Builder()
                .me(ME)
                .friend(A, "Old", Presence.OFFLINE, "", 100)
                .friend(B, "Fresh", Presence.OFFLINE, "", 900)
                .friend(C, "Fighter", Presence.MATCH, "m", 0)
                .friend(D, "Waiting", Presence.LOBBY, "", 0)
                .build();
        assertEquals(List.of("Waiting", "Fighter", "Fresh", "Old"), names(rows, Group.FRIENDS));
    }

    @Test
    void recentSkipsShownBlockedAndCaps() {
        SocialRoster.Builder b = new SocialRoster.Builder().me(ME).friend(A, "Friend", Presence.LOBBY, "", 0);
        b.recent(A, "Friend").recent(B, "Blocked").recent(ME, "Me");
        b.blocked(B);
        for (int i = 0; i < 9; i++) b.recent(String.format("00000000-0000-0000-0000-0000000001%02d", i), "R" + i);
        List<Row> rows = b.build();
        List<String> rec = names(rows, Group.RECENT);
        assertEquals(SocialRoster.RECENT_MAX, rec.size());
        assertEquals("R0", rec.get(0));
        assertFalse(rec.contains("Friend"));
        assertFalse(rec.contains("Blocked"));
    }

    @Test
    void presenceMergePrefersMatchWithMap() {
        List<Row> rows = new SocialRoster.Builder()
                .me(ME)
                .friend(E, "Echo", Presence.OFFLINE, "", 0)
                .clan(E, "Echo", Role.MEMBER, false, false, Presence.MATCH, "kursk")
                .build();
        SocialRoster.Person p = rows.get(0).person();
        assertEquals(Presence.MATCH, p.presence());
        assertEquals("kursk", p.map());
        assertEquals(Group.CLAN, rows.get(0).group());
    }

    @Test
    void targetFeedsSocialMenu() {
        List<Row> rows = new SocialRoster.Builder()
                .me(ME)
                .friend(A, "Alpha", Presence.LOBBY, "", 0)
                .build();
        var menu = SocialMenu.menuFor(
                SocialMenu.Viewer.ALONE, rows.get(0).person().target(), new ClanPermissions.Capacity(0, 3, 0, 1));
        assertTrue(menu.stream().anyMatch(e -> e.item() == SocialMenu.Item.PARTY_INVITE && e.enabled()));
        assertTrue(menu.stream().anyMatch(e -> e.item() == SocialMenu.Item.FRIEND_REMOVE));
    }

    @Test
    void uuidCaseAndBlanksIgnored() {
        List<Row> rows = new SocialRoster.Builder()
                .me(ME.toUpperCase())
                .friend(A.toUpperCase(), "Alpha", Presence.LOBBY, "", 0)
                .clan(A, "Alpha", Role.MEMBER, false, false, Presence.LOBBY, "")
                .friend("", "Ghost", Presence.LOBBY, "", 0)
                .friend(null, "Ghost2", Presence.LOBBY, "", 0)
                .build();
        assertEquals(1, rows.size());
        assertEquals(1, SocialRoster.count(rows, Group.CLAN));
    }
}
