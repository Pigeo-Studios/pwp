package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.*;

import com.pwp.api.social.ClanContracts.ClanMatch;
import com.pwp.api.social.ClanContracts.Contract;
import com.pwp.api.social.ClanContracts.Kind;
import com.pwp.api.social.ClanContracts.Line;
import com.pwp.api.social.ClanContracts.Tier;
import com.pwp.api.social.ClanRules.Role;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ClanContractsTest {
    private static final LocalDate WEEK = LocalDate.of(2026, 12, 14);

    @Test
    void optionsStableDistinctAndChangeByWeek() {
        List<Contract> a = ClanContracts.options(WEEK, 5, 12);
        assertEquals(a, ClanContracts.options(WEEK, 5, 12));
        assertEquals(
                ClanContracts.OPTIONS, a.stream().map(Contract::kind).distinct().count());
        Set<List<Kind>> sets = new HashSet<>();
        for (int i = 0; i < 10; i++)
            sets.add(ClanContracts.options(WEEK.plusWeeks(i), 5, 3).stream()
                    .map(Contract::kind)
                    .toList());
        assertTrue(sets.size() > 2);
    }

    @Test
    void noKillContracts() {
        for (Kind k : Kind.values()) assertFalse(k.id().contains("kill"), k.id());
    }

    @Test
    void targetsGrowWithActiveNotAllMembers() {
        assertEquals(1, ClanContracts.scale(0));
        assertEquals(1, ClanContracts.scale(5));
        assertEquals(2, ClanContracts.scale(6));
        assertEquals(6, ClanContracts.scale(500));
        Contract c = ClanContracts.contract(Kind.REVIVES, 3);
        assertEquals(20, c.bronze());
        assertEquals(40, c.silver());
        assertEquals(60, c.gold());
        assertEquals(40, ClanContracts.contract(Kind.REVIVES, 8).bronze());
    }

    @Test
    void tiersAndRewards() {
        Contract c = ClanContracts.contract(Kind.CAPTURES, 4); // 8 / 16 / 24
        assertEquals(Tier.NONE, c.tier(7));
        assertEquals(Tier.BRONZE, c.tier(8));
        assertEquals(Tier.SILVER, c.tier(23));
        assertEquals(Tier.GOLD, c.tier(99));
        assertEquals(Tier.SILVER, c.next(9));
        assertEquals(Tier.GOLD, c.next(24));
        assertEquals(300, ClanContracts.reward(Tier.NONE, Tier.BRONZE));
        assertEquals(700, ClanContracts.reward(Tier.BRONZE, Tier.GOLD));
        assertEquals(1000, ClanContracts.reward(Tier.NONE, Tier.GOLD));
        assertEquals(0, ClanContracts.reward(Tier.GOLD, Tier.SILVER));
        assertEquals(1000, ClanContracts.rewardTotal(Tier.GOLD));
    }

    @Test
    void applyCountsTeamplayAndCapsAtGold() {
        List<Contract> opts = List.of(
                ClanContracts.contract(Kind.WINS_TOGETHER, 2),
                ClanContracts.contract(Kind.REVIVES, 2),
                ClanContracts.contract(Kind.LOGISTICS, 2));
        ClanMatch m = new ClanMatch(true, true, List.of(new Line(4, 1, 0, 0, 30), new Line(5, 0, 1, 2, 90)));
        List<ClanContracts.Update> u = ClanContracts.apply(opts, Map.of("revives", 55), m);
        assertEquals(1, u.get(0).after());
        assertEquals(60, u.get(1).after()); // 55 + 9, не выше золота
        assertTrue(u.get(1).tierUp());
        assertEquals(Tier.GOLD, u.get(1).now());
        assertEquals(120, u.get(2).after());
        assertEquals(Tier.BRONZE, u.get(2).now());
        // поражение без отряда — побед и матчей вместе нет
        ClanMatch lone = new ClanMatch(false, false, List.of(new Line(1, 0, 0, 0, 0)));
        assertEquals(0, ClanContracts.gain(Kind.WINS_TOGETHER, lone));
        assertEquals(0, ClanContracts.gain(Kind.SQUAD_MATCHES, lone));
    }

    @Test
    void autoChoiceIsFirstOptionWithBronze() {
        List<Contract> opts = List.of(
                ClanContracts.contract(Kind.FOBS, 1), // 3
                ClanContracts.contract(Kind.DEFENDS, 1), // 15
                ClanContracts.contract(Kind.CAPTURES, 1)); // 8
        assertNull(ClanContracts.autoChoice(opts, Map.of("fobs", 2, "captures", 7)));
        assertEquals(
                Kind.CAPTURES,
                ClanContracts.autoChoice(opts, Map.of("fobs", 2, "captures", 8)).kind());
        assertEquals(
                Kind.FOBS,
                ClanContracts.autoChoice(opts, Map.of("fobs", 3, "captures", 8)).kind());
    }

    @Test
    void chooseNeedsOfficerOncePerWeekAndOfferedKind() {
        List<Contract> opts = ClanContracts.options(WEEK, 9, 4);
        Kind offered = opts.get(1).kind();
        Kind other = null;
        for (Kind k : Kind.values()) if (opts.stream().noneMatch(c -> c.kind() == k)) other = k;
        assertEquals("no_rights", ClanContracts.chooseDeny(Role.MEMBER, false, offered, opts));
        assertEquals("not_member", ClanContracts.chooseDeny(null, false, offered, opts));
        assertNull(ClanContracts.chooseDeny(Role.OFFICER, false, offered, opts));
        assertNull(ClanContracts.chooseDeny(Role.LEADER, false, offered, opts));
        assertEquals("contract_chosen", ClanContracts.chooseDeny(Role.LEADER, true, offered, opts));
        assertEquals("bad_contract", ClanContracts.chooseDeny(Role.LEADER, false, other, opts));
        assertEquals("bad_contract", ClanContracts.chooseDeny(Role.LEADER, false, null, opts));
    }

    @Test
    void activityLeaguesAndRating() {
        assertFalse(ClanActivity.isActive(2));
        assertTrue(ClanActivity.isActive(3));
        assertEquals(ClanActivity.League.ZVENO, ClanActivity.league(0));
        assertEquals(ClanActivity.League.ZVENO, ClanActivity.league(5));
        assertEquals(ClanActivity.League.VZVOD, ClanActivity.league(6));
        assertEquals(ClanActivity.League.VZVOD, ClanActivity.league(15));
        assertEquals(ClanActivity.League.ROTA, ClanActivity.league(16));
        assertEquals(30, ClanActivity.rating(60, 1)); // делитель не меньше 2
        assertEquals(10, ClanActivity.rating(250, 25));
        assertEquals(ClanActivity.League.VZVOD, ClanActivity.League.byId("vzvod"));
    }

    @Test
    void eloOncePerPairPerWeek() {
        assertTrue(ChallengeRules.rated(0));
        assertFalse(ChallengeRules.rated(1));
    }
}
