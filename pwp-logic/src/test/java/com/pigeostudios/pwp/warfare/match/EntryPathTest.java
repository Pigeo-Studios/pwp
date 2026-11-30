package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pigeostudios.pwp.warfare.match.DeployGuide.Action;
import com.pigeostudios.pwp.warfare.match.DeployGuide.Step;
import com.pigeostudios.pwp.warfare.match.RoleAdvice.Option;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Вход новичка в матч (этап 5 беты): лидер — только кит лидера, рекомендованная роль, «быстро в отряд», готовность. */
class EntryPathTest {
    private static final List<Option> ROLES = List.of(
            new Option("Officer", true, true),
            new Option("Pilot Officer", true, true),
            new Option("Rifleman", true, false),
            new Option("Medic", true, false),
            new Option("LAT", true, false));

    // ── лидер берёт только кит лидера ──

    private static KitLimits.Reason leaderCheck(String kit, boolean leaderOnly, boolean isLeader, boolean required) {
        return KitLimits.reasonOf(
                new KitLimits.Input(kit, -1, -1, 0, "INFANTRY", leaderOnly, isLeader, 0, 0, 1, 0, required));
    }

    @Test
    void leaderCannotTakeRifleman() {
        assertEquals("leader_kit", leaderCheck("Rifleman", false, true, true).code());
        assertNull(leaderCheck("Officer", true, true, true));
        // без правила (requireOfficerForSL выкл.) — как раньше
        assertNull(leaderCheck("Rifleman", false, true, false));
        // не лидеру правило не мешает
        assertNull(leaderCheck("Rifleman", false, false, true));
    }

    @Test
    void oldInputSignatureKeepsLeaderRuleOff() {
        assertNull(KitLimits.reasonOf(new KitLimits.Input("Rifleman", -1, -1, 0, "INFANTRY", false, true, 0, 0, 1, 0)));
    }

    @Test
    void leaderKitPrefersOfficer() {
        assertEquals("Officer", KitLimits.leaderKit(List.of("Pilot Officer", "Officer")));
        assertEquals("Pilot Officer", KitLimits.leaderKit(List.of("Pilot Officer")));
        assertNull(KitLimits.leaderKit(List.of()));
        assertNull(KitLimits.leaderKit(null));
    }

    // ── рекомендованная роль ──

    @Test
    void leaderIsRecommendedOfficer() {
        assertEquals("Officer", RoleAdvice.recommend(true, true, ROLES, List.of()));
    }

    @Test
    void memberGetsMedicWhenSquadHasNone() {
        assertEquals("Medic", RoleAdvice.recommend(false, true, ROLES, List.of("Officer")));
        assertEquals("Rifleman", RoleAdvice.recommend(false, true, ROLES, List.of("Officer", "Medic")));
    }

    @Test
    void withoutSquadRifleman() {
        assertEquals("Rifleman", RoleAdvice.recommend(false, false, ROLES, List.of()));
    }

    @Test
    void unavailableRolesAreSkipped() {
        List<Option> roles = List.of(
                new Option("Officer", false, true),
                new Option("Rifleman", false, false),
                new Option("Medic", false, false),
                new Option("LAT", true, false));
        assertEquals("LAT", RoleAdvice.recommend(false, true, roles, List.of()));
        // лидеру без доступной роли лидера — первая доступная (сервер всё равно откажет с причиной)
        assertEquals("LAT", RoleAdvice.recommend(true, true, roles, List.of()));
        assertNull(RoleAdvice.recommend(false, true, List.of(new Option("Officer", true, true)), List.of()));
        assertNull(RoleAdvice.recommend(false, true, List.of(), List.of()));
    }

    // ── «быстро в отряд» ──

    @Test
    void quickJoinPrefersExistingOpenSquad() {
        List<SquadPick.Squad> squads = List.of(
                new SquadPick.Squad(3, true, true, false, 2),
                new SquadPick.Squad(1, true, true, true, 2), // закрыт
                new SquadPick.Squad(2, false, true, false, 1), // чужая команда
                new SquadPick.Squad(4, true, true, false, 9), // полон
                new SquadPick.Squad(5, true, false, false, 1)); // другое измерение
        assertEquals(3, SquadPick.pick(squads));
    }

    @Test
    void quickJoinCreatesOnlyWhenNoSquad() {
        assertEquals(-1, SquadPick.pick(List.of()));
        assertEquals(-1, SquadPick.pick(List.of(new SquadPick.Squad(1, true, true, true, 3))));
    }

    // ── готовность команд ──

    @Test
    void emptyTeamIsNotReady() {
        assertFalse(ReadyRules.teamReady(0, 0, 100));
        assertTrue(ReadyRules.teamReady(2, 2, 100));
        assertFalse(ReadyRules.teamReady(3, 2, 100));
        assertTrue(ReadyRules.teamReady(3, 2, 60));
    }

    @Test
    void oneTeamAloneDoesNotStartRealMatchEarly() {
        // один игрок выбрал синих и проголосовал «готов» — бой против никого не начинается
        assertFalse(ReadyRules.earlyStart(1, 1, 0, 0, 100, false));
        assertTrue(ReadyRules.earlyStart(1, 1, 1, 1, 100, false));
        assertFalse(ReadyRules.earlyStart(1, 1, 1, 0, 100, false));
    }

    @Test
    void warmupAllowsSoloEarlyStart() {
        assertTrue(ReadyRules.earlyStart(1, 1, 0, 0, 100, true));
        assertFalse(ReadyRules.earlyStart(1, 0, 0, 0, 100, true));
        assertFalse(ReadyRules.earlyStart(0, 0, 0, 0, 100, true));
    }

    // ── «что сейчас делать» в меню K ──

    @Test
    void guideWalksTeamSquadRoleKit() {
        assertEquals(Step.TEAM, DeployGuide.next(false, false, false, false, true, true));
        assertEquals(Step.SQUAD, DeployGuide.next(true, false, true, false, true, true));
        assertEquals(Step.ROLE, DeployGuide.next(true, true, false, false, true, true));
        assertEquals(Step.TAKE_KIT, DeployGuide.next(true, true, true, false, true, false));
        assertEquals(Step.GO_MAIN, DeployGuide.next(true, true, true, false, false, false));
        assertEquals(Step.WAIT_START, DeployGuide.next(true, true, true, true, true, true));
        assertEquals(Step.FIGHT, DeployGuide.next(true, false, true, true, false, false));
    }

    @Test
    void guideActions() {
        assertEquals(Action.QUICK_JOIN, DeployGuide.action(Step.SQUAD));
        assertEquals(Action.TAKE_KIT, DeployGuide.action(Step.TAKE_KIT));
        assertEquals(Action.CLOSE, DeployGuide.action(Step.FIGHT));
        assertEquals(Action.NONE, DeployGuide.action(Step.ROLE));
    }
}
