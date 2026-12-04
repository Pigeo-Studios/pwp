package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SocialConfigTest {
    @Test
    void defaultsAreValidAndUnique() {
        Set<String> keys = new HashSet<>();
        for (SocialConfig.Field f : SocialConfig.FIELDS) {
            assertTrue(keys.add(f.key()), "дубль " + f.key());
            assertTrue(f.valid(f.def()), f.key());
            if (f.flag()) assertEquals(1, f.max() - f.min(), f.key());
        }
        assertEquals(50, SocialConfig.defaults().get(SocialConfig.CLAN_MAX_MEMBERS));
        assertTrue(SocialConfig.defaults().changedKeys().isEmpty());
    }

    @Test
    void partyMaxMatchesSquad() {
        assertEquals(PartyBook.MAX_SIZE, SocialConfig.PartyLimits.SQUAD_MAX);
        assertEquals(
                PartyBook.MAX_SIZE, SocialConfig.field(SocialConfig.PARTY_MAX).max());
    }

    @Test
    void fromMapIgnoresJunk() {
        Map<String, Object> raw = new HashMap<>();
        raw.put(SocialConfig.FRIENDS_MAX, "250");
        raw.put(SocialConfig.CLAN_MAX_MEMBERS, 100_000); // вне пределов — умолчание
        raw.put(SocialConfig.DIRECT_MESSAGES, false);
        raw.put("hack", 1);
        raw.put(SocialConfig.ELO_K, "x");
        SocialConfig c = SocialConfig.fromMap(raw);
        assertEquals(250, c.get(SocialConfig.FRIENDS_MAX));
        assertEquals(50, c.get(SocialConfig.CLAN_MAX_MEMBERS));
        assertFalse(c.on(SocialConfig.DIRECT_MESSAGES));
        assertEquals(32, c.get(SocialConfig.ELO_K));
        assertEquals(List.of(SocialConfig.FRIENDS_MAX, SocialConfig.DIRECT_MESSAGES), c.changedKeys());
    }

    @Test
    void denyAndWith() {
        assertEquals("unknown", SocialConfig.deny("nope", 1));
        assertEquals("range", SocialConfig.deny(SocialConfig.PARTY_MAX, 10));
        assertNull(SocialConfig.deny(SocialConfig.PARTY_MAX, 5));
        assertEquals(5, SocialConfig.defaults().with(SocialConfig.PARTY_MAX, 5).get(SocialConfig.PARTY_MAX));
        assertThrows(
                IllegalArgumentException.class, () -> SocialConfig.defaults().with(SocialConfig.PARTY_MAX, 1));
    }

    @Test
    void clanLevelsPerks() {
        SocialConfig c = SocialConfig.defaults();
        assertEquals(1, ClanLevels.level(0));
        assertEquals(2, ClanLevels.level(300));
        assertEquals(10, ClanLevels.level(1_000_000));
        assertEquals(20, ClanLevels.slots(1, c));
        assertEquals(50, ClanLevels.slots(7, c));
        assertEquals(50, ClanLevels.slots(10, c));
        assertEquals(2, ClanLevels.officers(1, c));
        assertEquals(5, ClanLevels.officers(7, c));
        assertEquals(1, ClanLevels.colorsUnlocked(2, c));
        assertEquals(5, ClanLevels.colorsUnlocked(3, c));
        assertEquals(9, ClanLevels.colorsUnlocked(6, c));
        assertEquals(10, ClanLevels.colorsUnlocked(10, c));
        assertTrue(ClanLevels.colorAllowed(9, 10, c));
        assertFalse(ClanLevels.colorAllowed(9, 9, c));
        assertEquals(10, ClanLevels.TAG_COLORS.length);
        // уровни выключены — всё по пределам сразу
        SocialConfig off = c.with(SocialConfig.CLAN_LEVELS, 0);
        assertEquals(50, ClanLevels.slots(1, off));
        assertEquals(5, ClanLevels.officers(1, off));
        assertTrue(ClanLevels.colorAllowed(9, 1, off));
        assertEquals(800, ClanLevels.nextLevelAt(2));
        assertEquals(-1, ClanLevels.nextLevelAt(10));
        assertEquals(300, ClanLevels.levelStart(2));
    }

    @Test
    void clanXpAndElo() {
        assertEquals(0, ClanLevels.matchXp(5, true));
        assertEquals(20, ClanLevels.matchXp(200, false));
        assertEquals(30, ClanLevels.matchXp(1000, false));
        assertEquals(45, ClanLevels.matchXp(1000, true));
        assertEquals(16, ClanLevels.eloGain(1000, 1000, 32));
        assertTrue(ClanLevels.eloGain(1000, 1400, 32) > ClanLevels.eloGain(1400, 1000, 32));
        assertTrue(ClanLevels.eloGain(2000, 0, 32) >= 1);
    }

    @Test
    void clanQuestsStableAndDistinct() {
        LocalDate w = LocalDate.of(2026, 12, 7);
        List<ClanQuests.Quest> a = ClanQuests.forWeek(w, 5, 12);
        assertEquals(a, ClanQuests.forWeek(w, 5, 12));
        assertEquals(3, a.stream().map(ClanQuests.Quest::kind).distinct().count());
        for (ClanQuests.Quest q : a) assertEquals(q.kind().perFive * 3, q.target());
        assertEquals(1, ClanQuests.scale(1));
        assertEquals(2, ClanQuests.scale(6));
        assertEquals(6, ClanQuests.scale(500));
        // разные недели дают не один и тот же набор всегда
        Set<List<ClanQuests.Kind>> sets = new HashSet<>();
        for (int i = 0; i < 10; i++)
            sets.add(ClanQuests.forWeek(w.plusWeeks(i), 5, 1).stream()
                    .map(ClanQuests.Quest::kind)
                    .toList());
        assertTrue(sets.size() > 2);
    }

    @Test
    void clanQuestsApply() {
        List<ClanQuests.Quest> qs = List.of(
                new ClanQuests.Quest(ClanQuests.Kind.KILLS, 10),
                new ClanQuests.Quest(ClanQuests.Kind.WINS_TOGETHER, 1));
        ClanQuests.ClanMatch m = new ClanQuests.ClanMatch(
                true, true, List.of(new ClanQuests.Line(4, 0, 0, 0), new ClanQuests.Line(8, 1, 0, 0)));
        List<ClanQuests.Update> u = ClanQuests.apply(qs, Map.of("kills", 3), m);
        assertEquals(10, u.get(0).after());
        assertTrue(u.get(0).justDone());
        assertTrue(u.get(1).justDone());
        List<ClanQuests.Update> again = ClanQuests.apply(qs, Map.of("kills", 10, "wins_together", 1), m);
        assertFalse(again.get(0).justDone());
        assertFalse(again.get(1).justDone());
    }

    @Test
    void friendRules() {
        SocialConfig c = SocialConfig.defaults();
        String a = "aaaaaaaa-0000-0000-0000-000000000001", b = "BBBBBBBB-0000-0000-0000-000000000002";
        assertArrayEquals(FriendRules.pair(b, a), FriendRules.pair(a, b));
        assertEquals("self", FriendRules.requestDeny(a, a, false, false, false, 0, 0, 0, false, c));
        assertEquals("bot", FriendRules.requestDeny(a, b, true, false, false, 0, 0, 0, false, c));
        assertEquals("already_friends", FriendRules.requestDeny(a, b, false, true, false, 0, 0, 0, false, c));
        assertEquals("blocked", FriendRules.requestDeny(a, b, false, false, true, 0, 0, 0, false, c));
        assertEquals("friends_full", FriendRules.requestDeny(a, b, false, false, false, 100, 0, 0, false, c));
        assertEquals("target_full", FriendRules.requestDeny(a, b, false, false, false, 0, 100, 0, false, c));
        assertEquals("requests_full", FriendRules.requestDeny(a, b, false, false, false, 0, 0, 20, false, c));
        assertEquals("already_requested", FriendRules.requestDeny(a, b, false, false, false, 0, 0, 0, true, c));
        assertNull(FriendRules.requestDeny(a, b, false, false, false, 0, 0, 0, false, c));
        assertEquals("not_friends", FriendRules.dmDeny(false, false, "hi", c));
        assertEquals("empty", FriendRules.dmDeny(true, false, "  ", c));
        assertEquals("dm_off", FriendRules.dmDeny(true, false, "hi", c.with(SocialConfig.DIRECT_MESSAGES, 0)));
        assertNull(FriendRules.dmDeny(true, false, "hi", c));
        assertEquals(10, FriendRules.togetherPercent(true, false, false, c));
        assertEquals(10, FriendRules.togetherPercent(true, true, true, c));
        assertEquals(0, FriendRules.togetherPercent(false, false, false, c));
        assertEquals(110, FriendRules.withBonus(100, 10));
        assertEquals(6, FriendRules.withBonus(5, 10));
        assertEquals(0, FriendRules.withBonus(0, 10));
    }
}
