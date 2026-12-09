package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.*;

import com.pwp.api.social.ClanRules.Role;
import com.pwp.api.social.SocialMenu.Entry;
import com.pwp.api.social.SocialMenu.Item;
import com.pwp.api.social.SocialMenu.Presence;
import com.pwp.api.social.SocialMenu.Section;
import com.pwp.api.social.SocialMenu.Target;
import com.pwp.api.social.SocialMenu.Viewer;
import java.util.List;
import org.junit.jupiter.api.Test;

class SocialMenuTest {
    private static final ClanPermissions.Capacity CAP = ClanPermissions.Capacity.UNLIMITED;

    /** Незнакомец в лобби. */
    private static Target stranger() {
        return new Target(
                false,
                Presence.LOBBY,
                true,
                false,
                false,
                false,
                false,
                false,
                null,
                false,
                false,
                false,
                false,
                false,
                false);
    }

    private static Target with(Target t, String field, Object v) {
        return new Target(
                field.equals("self") ? (Boolean) v : t.self(),
                field.equals("presence") ? (Presence) v : t.presence(),
                field.equals("sameServer") ? (Boolean) v : t.sameServer(),
                field.equals("matchHasSlots") ? (Boolean) v : t.matchHasSlots(),
                field.equals("friend") ? (Boolean) v : t.friend(),
                field.equals("friendRequestSent") ? (Boolean) v : t.friendRequestSent(),
                field.equals("inMyParty") ? (Boolean) v : t.inMyParty(),
                field.equals("inOtherParty") ? (Boolean) v : t.inOtherParty(),
                field.equals("clanRole") ? (Role) v : t.clanRole(),
                field.equals("inOtherClan") ? (Boolean) v : t.inOtherClan(),
                field.equals("recruit") ? (Boolean) v : t.recruit(),
                field.equals("clanMuted") ? (Boolean) v : t.clanMuted(),
                field.equals("blockedByMe") ? (Boolean) v : t.blockedByMe(),
                field.equals("blocksMe") ? (Boolean) v : t.blocksMe(),
                field.equals("bot") ? (Boolean) v : t.bot());
    }

    private static Entry find(List<Entry> m, Item item) {
        return m.stream().filter(e -> e.item() == item).findFirst().orElse(null);
    }

    private static List<Item> items(List<Entry> m) {
        return m.stream().map(Entry::item).toList();
    }

    @Test
    void selfGetsOnlyProfile() {
        List<Entry> m = SocialMenu.menuFor(Viewer.ALONE, with(stranger(), "self", true), CAP);
        assertEquals(List.of(Item.PROFILE), items(m));
    }

    @Test
    void strangerInLobby() {
        List<Entry> m = SocialMenu.menuFor(Viewer.ALONE, stranger(), CAP);
        assertEquals(
                List.of(Item.MESSAGE, Item.PROFILE, Item.PARTY_INVITE, Item.FRIEND_ADD, Item.REPORT, Item.BLOCK),
                items(m));
        assertEquals("dm_friends", find(m, Item.MESSAGE).reason());
        assertTrue(find(m, Item.PARTY_INVITE).enabled());
    }

    @Test
    void groupsKeepTheirOrderEverywhere() {
        // любое сочетание: порядок групп связь → пати → друзья → клан → прочее не нарушается
        List<Item> order = List.of(Item.values());
        Viewer officer = new Viewer(true, true, false, Role.OFFICER, false, true);
        for (Presence p : Presence.values()) {
            for (boolean friend : new boolean[] {false, true}) {
                for (Role r : new Role[] {null, Role.MEMBER, Role.LEADER}) {
                    Target t = with(with(with(stranger(), "presence", p), "friend", friend), "clanRole", r);
                    t = with(t, "sameServer", false);
                    List<Entry> m = SocialMenu.menuFor(officer, t, CAP);
                    int last = -1;
                    for (Entry e : m) {
                        int i = order.indexOf(e.item());
                        // действия клана идут подряд, поэтому сравниваем «не меньше»
                        assertTrue(i >= last, p + " " + friend + " " + r + ": " + items(m));
                        last = i;
                    }
                }
            }
        }
    }

    @Test
    void friendCanBeMessagedAndJoinedInMatch() {
        Target f = with(with(with(stranger(), "friend", true), "presence", Presence.MATCH), "sameServer", false);
        List<Entry> m = SocialMenu.menuFor(Viewer.ALONE, f, CAP);
        assertTrue(find(m, Item.MESSAGE).enabled());
        assertEquals("match_full", find(m, Item.JOIN_GAME).reason());
        assertTrue(find(SocialMenu.menuFor(Viewer.ALONE, with(f, "matchHasSlots", true), CAP), Item.JOIN_GAME)
                .enabled());
        assertEquals("in_match", find(m, Item.PARTY_INVITE).reason());
        assertNotNull(find(m, Item.FRIEND_REMOVE));
        assertNull(find(m, Item.FRIEND_ADD));
        // на том же сервере «К нему» не нужно
        assertNull(find(SocialMenu.menuFor(Viewer.ALONE, with(f, "sameServer", true), CAP), Item.JOIN_GAME));
        // незнакомца в матче не догоняют
        Target s = with(with(stranger(), "presence", Presence.MATCH), "sameServer", false);
        assertNull(find(SocialMenu.menuFor(Viewer.ALONE, s, CAP), Item.JOIN_GAME));
    }

    @Test
    void dmSwitchedOffByServer() {
        Viewer noDm = new Viewer(false, false, false, null, false, false);
        assertEquals(
                "dm_off",
                find(SocialMenu.menuFor(noDm, with(stranger(), "friend", true), CAP), Item.MESSAGE)
                        .reason());
    }

    @Test
    void partyRules() {
        Viewer member = new Viewer(true, false, false, null, false, true);
        assertEquals(
                "not_leader",
                find(SocialMenu.menuFor(member, stranger(), CAP), Item.PARTY_INVITE)
                        .reason());
        Viewer fullLeader = new Viewer(true, true, true, null, false, true);
        assertEquals(
                "party_full",
                find(SocialMenu.menuFor(fullLeader, stranger(), CAP), Item.PARTY_INVITE)
                        .reason());
        assertEquals(
                "offline",
                find(
                                SocialMenu.menuFor(Viewer.ALONE, with(stranger(), "presence", Presence.OFFLINE), CAP),
                                Item.PARTY_INVITE)
                        .reason());
        // участник моей пати: лидер повышает и исключает, рядовой — ничего
        Target mate = with(stranger(), "inMyParty", true);
        Viewer leader = new Viewer(true, true, false, null, false, true);
        List<Entry> lm = SocialMenu.menuFor(leader, mate, CAP);
        assertNotNull(find(lm, Item.PARTY_PROMOTE));
        assertNotNull(find(lm, Item.PARTY_KICK));
        assertNull(find(lm, Item.PARTY_INVITE));
        List<Entry> mm = SocialMenu.menuFor(member, mate, CAP);
        assertNull(find(mm, Item.PARTY_PROMOTE));
        assertNull(find(mm, Item.PARTY_KICK));
    }

    @Test
    void askToJoinFriendsParty() {
        Target f = with(with(stranger(), "friend", true), "inOtherParty", true);
        assertTrue(find(SocialMenu.menuFor(Viewer.ALONE, f, CAP), Item.PARTY_REQUEST)
                .enabled());
        // сам в пати — не просится в чужую
        Viewer inParty = new Viewer(true, true, false, null, false, true);
        assertNull(find(SocialMenu.menuFor(inParty, f, CAP), Item.PARTY_REQUEST));
        // незнакомцу не навязываемся
        assertNull(find(
                SocialMenu.menuFor(Viewer.ALONE, with(stranger(), "inOtherParty", true), CAP), Item.PARTY_REQUEST));
        assertEquals(
                "in_match",
                find(
                                SocialMenu.menuFor(
                                        Viewer.ALONE,
                                        with(with(f, "presence", Presence.MATCH), "sameServer", false),
                                        CAP),
                                Item.PARTY_REQUEST)
                        .reason());
    }

    @Test
    void clanInviteOnlyWithRight() {
        Viewer plain = new Viewer(false, false, false, Role.MEMBER, false, true);
        assertNull(find(SocialMenu.menuFor(plain, stranger(), CAP), Item.CLAN_INVITE), "рядовому не показываем");
        Viewer officer = new Viewer(false, false, false, Role.OFFICER, false, true);
        assertTrue(find(SocialMenu.menuFor(officer, stranger(), CAP), Item.CLAN_INVITE)
                .enabled());
        Viewer full = new Viewer(false, false, false, Role.OFFICER, true, true);
        assertEquals(
                "clan_full",
                find(SocialMenu.menuFor(full, stranger(), CAP), Item.CLAN_INVITE)
                        .reason());
        assertNull(find(SocialMenu.menuFor(officer, with(stranger(), "inOtherClan", true), CAP), Item.CLAN_INVITE));
    }

    @Test
    void clanmateGetsClanPermissionsMenu() {
        Viewer leader = new Viewer(false, false, false, Role.LEADER, false, true);
        Target mate = with(stranger(), "clanRole", Role.MEMBER);
        List<Entry> m = SocialMenu.menuFor(leader, mate, CAP);
        List<ClanPermissions.MenuItem> expected =
                ClanPermissions.menuFor(Role.LEADER, Role.MEMBER, false, false, false, CAP);
        List<ClanPermissions.MenuItem> got = m.stream()
                .filter(e -> e.item() == Item.CLAN_ACTION)
                .map(Entry::clan)
                .toList();
        assertEquals(expected, got);
        assertNull(find(m, Item.CLAN_INVITE));
    }

    @Test
    void blockHidesContactWithoutRevealingIt() {
        Target blockedMe = with(with(stranger(), "blocksMe", true), "friend", false);
        List<Entry> m = SocialMenu.menuFor(Viewer.ALONE, blockedMe, CAP);
        assertEquals(List.of(Item.PROFILE, Item.REPORT, Item.BLOCK), items(m));
        Target iBlocked = with(stranger(), "blockedByMe", true);
        assertEquals(
                List.of(Item.PROFILE, Item.REPORT, Item.UNBLOCK),
                items(SocialMenu.menuFor(Viewer.ALONE, iBlocked, CAP)));
    }

    @Test
    void botsAreNotInvited() {
        List<Entry> m = SocialMenu.menuFor(Viewer.ALONE, with(stranger(), "bot", true), CAP);
        assertEquals(List.of(Item.PROFILE, Item.BLOCK), items(m));
    }

    @Test
    void primaryActionPerSection() {
        Target f = with(stranger(), "friend", true);
        assertEquals(Item.MESSAGE, SocialMenu.primary(SocialMenu.menuFor(Viewer.ALONE, f, CAP), Section.FRIENDS));
        assertEquals(
                Item.FRIEND_ADD, SocialMenu.primary(SocialMenu.menuFor(Viewer.ALONE, stranger(), CAP), Section.RECENT));
        assertEquals(
                Item.PARTY_INVITE,
                SocialMenu.primary(SocialMenu.menuFor(Viewer.ALONE, stranger(), CAP), Section.LOBBY));
        assertEquals(Item.PROFILE, SocialMenu.primary(SocialMenu.menuFor(Viewer.ALONE, stranger(), CAP), Section.CLAN));
        assertNull(SocialMenu.primary(null, Section.CLAN));
    }
}
