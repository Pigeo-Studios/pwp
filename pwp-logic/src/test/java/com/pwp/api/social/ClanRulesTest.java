package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.social.ClanRules.Action;
import com.pwp.api.social.ClanRules.Role;
import org.junit.jupiter.api.Test;

class ClanRulesTest {
    @Test
    void tagFormat() {
        assertEquals("PWP", ClanRules.normalizeTag(" pwp "));
        assertEquals("ВДВ", ClanRules.normalizeTag("вдв"));
        assertEquals("ЇЖАК", ClanRules.normalizeTag("їжак"));
        assertNull(ClanRules.normalizeTag("P"));
        assertNull(ClanRules.normalizeTag("TOOLONG"));
        assertNull(ClanRules.normalizeTag("P-W"));
        assertNull(ClanRules.normalizeTag("P W"));
        assertNull(ClanRules.normalizeTag(null));
    }

    @Test
    void lookalikeTagsCollide() {
        // кириллические Р и латинские P — один скелет
        assertEquals(ClanRules.tagKey("PWP"), ClanRules.tagKey("РWР"));
        assertEquals(ClanRules.tagKey("COOL"), ClanRules.tagKey("С00L"));
        assertNotEquals(ClanRules.tagKey("ABC"), ClanRules.tagKey("ABD"));
    }

    @Test
    void nameFormat() {
        assertEquals("Red Bears", ClanRules.normalizeName("  Red   Bears "));
        assertEquals("Волки_77", ClanRules.normalizeName("Волки_77"));
        assertNull(ClanRules.normalizeName("ab"));
        assertNull(ClanRules.normalizeName("Bad<script>"));
        assertNull(ClanRules.normalizeName("x".repeat(25)));
    }

    @Test
    void rights() {
        assertNull(ClanRules.deny(Action.INVITE, Role.OFFICER, null));
        assertEquals("no_rights", ClanRules.deny(Action.INVITE, Role.MEMBER, null));
        assertNull(ClanRules.deny(Action.KICK, Role.OFFICER, Role.MEMBER));
        assertEquals("outranked", ClanRules.deny(Action.KICK, Role.OFFICER, Role.OFFICER));
        assertNull(ClanRules.deny(Action.KICK, Role.LEADER, Role.OFFICER));
        assertEquals("kick_leader", ClanRules.deny(Action.KICK, Role.LEADER, Role.LEADER));
        assertNull(ClanRules.deny(Action.PROMOTE, Role.LEADER, Role.MEMBER));
        assertNull(ClanRules.deny(Action.PROMOTE, Role.LEADER, Role.OFFICER));
        assertEquals("bad_target", ClanRules.deny(Action.PROMOTE, Role.LEADER, Role.DEPUTY));
        assertNull(ClanRules.deny(Action.DEMOTE, Role.LEADER, Role.OFFICER));
        assertEquals("no_rights", ClanRules.deny(Action.TRANSFER, Role.OFFICER, Role.MEMBER));
        assertNull(ClanRules.deny(Action.TRANSFER, Role.LEADER, Role.OFFICER));
        assertEquals("leader_leave", ClanRules.deny(Action.LEAVE, Role.LEADER, null));
        assertNull(ClanRules.deny(Action.LEAVE, Role.MEMBER, null));
        assertEquals("no_rights", ClanRules.deny(Action.RENAME, Role.OFFICER, null));
        assertEquals("not_member", ClanRules.deny(Action.EDIT, null, null));
    }

    @Test
    void cooldownsAndJoin() {
        long now = 10 * ClanRules.DAY_MS;
        assertEquals(0, ClanRules.switchCooldownLeft(0, now));
        assertEquals(ClanRules.DAY_MS / 2, ClanRules.switchCooldownLeft(now - ClanRules.DAY_MS / 2, now));
        assertEquals(0, ClanRules.switchCooldownLeft(now - ClanRules.DAY_MS, now));
        // часы назад — не больше полного кулдауна
        assertEquals(ClanRules.SWITCH_COOLDOWN_MS, ClanRules.switchCooldownLeft(now + 5 * ClanRules.DAY_MS, now));
        assertEquals("cooldown", ClanRules.joinDeny(false, 1, 1));
        assertEquals("full", ClanRules.joinDeny(false, 0, ClanRules.MAX_MEMBERS));
        assertEquals("already_in_clan", ClanRules.joinDeny(true, 0, 1));
        assertEquals("low_level", ClanRules.createDeny(1, false, 0));
        assertNull(ClanRules.createDeny(ClanRules.MIN_LEVEL_CREATE, false, 0));
        // клан надо заслужить: уровень → дни → Coins, по порядку
        ClanRules.CreateNeeds ok = new ClanRules.CreateNeeds(5, 5, 7, 7, 1000, 1000);
        assertTrue(ok.ready());
        assertNull(ClanRules.createDeny(false, 0, ok));
        assertEquals("low_level", ClanRules.createDeny(false, 0, new ClanRules.CreateNeeds(4, 5, 0, 7, 0, 1000)));
        assertEquals("few_days", ClanRules.createDeny(false, 0, new ClanRules.CreateNeeds(9, 5, 6, 7, 5000, 1000)));
        assertEquals("no_coins", ClanRules.createDeny(false, 0, new ClanRules.CreateNeeds(9, 5, 7, 7, 999, 1000)));
        assertEquals("cooldown", ClanRules.createDeny(false, 1, ok));
        assertEquals("already_in_clan", ClanRules.createDeny(true, 0, ok));
        // пороги 0 — условие выключено
        assertTrue(new ClanRules.CreateNeeds(1, 1, 0, 0, 0, 0).ready());
        assertEquals(0, ClanRules.renameCooldownLeft(now - ClanRules.RENAME_COOLDOWN_MS, now));
    }

    @Test
    void points() {
        assertEquals(0, ClanRules.matchPoints(1, true));
        assertEquals(6, ClanRules.matchPoints(2, true));
        assertEquals(3, ClanRules.matchPoints(3, false));
        assertEquals(27, ClanRules.matchPoints(12, true));
        assertEquals(100, ClanRules.tournamentPoints(1));
        assertEquals(60, ClanRules.tournamentPoints(2));
        assertEquals(30, ClanRules.tournamentPoints(4));
        assertEquals(10, ClanRules.tournamentPoints(7));
    }
}
