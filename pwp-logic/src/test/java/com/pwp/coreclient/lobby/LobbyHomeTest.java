package com.pwp.coreclient.lobby;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.pwp.coreclient.lobby.LobbyHome.Action;
import com.pwp.coreclient.lobby.LobbyHome.Hero;
import com.pwp.coreclient.lobby.LobbyHome.Step;
import org.junit.jupiter.api.Test;

class LobbyHomeTest {

    @Test
    void goalCountsPlayersToStartMicroAndFull() {
        // 1 из 2 — до старта голосования
        assertEquals(new LobbyHome.Goal(LobbyHome.GoalKind.START, 1, 2), LobbyHome.goal(1, 2, 12, 6));
        // 3 онлайн, разминка до 6 — ещё 3 до «Плацдарм»
        assertEquals(new LobbyHome.Goal(LobbyHome.GoalKind.MICRO, 3, 6), LobbyHome.goal(3, 2, 12, 6));
        // 8 онлайн, сидинг до 12 — ещё 4 до больших режимов
        assertEquals(new LobbyHome.Goal(LobbyHome.GoalKind.FULL, 4, 12), LobbyHome.goal(8, 2, 12, 6));
        assertEquals(LobbyHome.GoalKind.NONE, LobbyHome.goal(12, 2, 12, 6).kind());
        // сидинг выключен или неизвестен — только старт
        assertEquals(LobbyHome.GoalKind.NONE, LobbyHome.goal(3, 2, 0, 6).kind());
        assertEquals(LobbyHome.GoalKind.NONE, LobbyHome.goal(3, 2, -1, 6).kind());
        // порог сидинга ниже порога разминки — разминка до него
        assertEquals(new LobbyHome.Goal(LobbyHome.GoalKind.MICRO, 1, 4), LobbyHome.goal(3, 2, 4, 6));
    }

    @Test
    void goalFollowsModesTheMapsDeclared() {
        LobbyHome.Goal micro = new LobbyHome.Goal(LobbyHome.GoalKind.MICRO, 3, 6);
        // разминка и «Плацдарм» объявлены — как прежде
        assertEquals(micro, LobbyHome.goal(3, 2, 12, 6, true, true));
        // карта без разминки, но с «Плацдармом»: сидинг сразу даёт «Плацдарм» — ждём больших режимов (финал 30.11)
        assertEquals(new LobbyHome.Goal(LobbyHome.GoalKind.FULL, 9, 12), LobbyHome.goal(3, 2, 12, 6, false, true));
        // разминка без «Плацдарма» — до обычного боя
        assertEquals(new LobbyHome.Goal(LobbyHome.GoalKind.WARMUP, 3, 6), LobbyHome.goal(3, 2, 12, 6, true, false));
        // ни разминки, ни малых режимов — сидинг ничего не меняет, ждать нечего
        assertEquals(
                LobbyHome.GoalKind.NONE,
                LobbyHome.goal(3, 2, 12, 6, false, false).kind());
        assertEquals(
                LobbyHome.GoalKind.NONE,
                LobbyHome.goal(8, 2, 12, 6, true, false).kind());
        // «Плацдарм» есть — до больших режимов, как прежде
        assertEquals(new LobbyHome.Goal(LobbyHome.GoalKind.FULL, 4, 12), LobbyHome.goal(8, 2, 12, 6, false, true));
        // старт голосования — независимо от режимов
        assertEquals(new LobbyHome.Goal(LobbyHome.GoalKind.START, 1, 2), LobbyHome.goal(1, 2, 12, 6, false, false));
    }

    @Test
    void idleWaitsForPlayersUntilMinimum() {
        var v = LobbyHome.of(LobbyHome.PHASE_IDLE, 0, false, 1, 4, false);
        assertEquals(Hero.WAITING_PLAYERS, v.hero());
        assertEquals(Step.PLAYERS, v.step());
        assertEquals(Action.NONE, v.action());
        assertEquals(
                Hero.READY,
                LobbyHome.of(LobbyHome.PHASE_IDLE, 0, false, 4, 4, false).hero());
        assertEquals(
                Hero.READY,
                LobbyHome.of(LobbyHome.PHASE_IDLE, 0, false, 1, 0, false).hero());
    }

    @Test
    void votingOffersVoteUntilVoted() {
        var v = LobbyHome.of(LobbyHome.PHASE_MODE_VOTE, 2, false, 3, 2, false);
        assertEquals(Hero.VOTE_NOW, v.hero());
        assertEquals(Step.MODE, v.step());
        assertEquals(Action.VOTE, v.action());
        assertEquals(
                Hero.VOTED,
                LobbyHome.of(LobbyHome.PHASE_FACTION_VOTE, 2, true, 3, 2, false).hero());
        assertEquals(Step.FACTIONS, LobbyHome.stepOf(LobbyHome.PHASE_FACTION_VOTE));
        assertEquals(Step.MAP, LobbyHome.stepOf(LobbyHome.PHASE_MAP_VOTE));
    }

    @Test
    void matchJoinOnlyWhenAllowed() {
        assertEquals(
                Action.JOIN,
                LobbyHome.of(LobbyHome.PHASE_MATCH_PLAYING, 0, false, 1, 2, true)
                        .action());
        var closed = LobbyHome.of(LobbyHome.PHASE_MATCH_PLAYING, 0, false, 1, 2, false);
        assertEquals(Hero.MATCH_CLOSED, closed.hero());
        assertEquals(Action.NONE, closed.action());
        assertEquals(
                Hero.STARTING,
                LobbyHome.of(LobbyHome.PHASE_MATCH_STARTING, 4, false, 1, 2, false)
                        .hero());
    }

    @Test
    void failedPrepShownExceptDuringMatch() {
        assertEquals(
                Hero.FAILED,
                LobbyHome.of(LobbyHome.PHASE_MAP_VOTE, LobbyHome.PREP_FAILED, false, 2, 2, false)
                        .hero());
        assertEquals(
                Hero.JOIN,
                LobbyHome.of(LobbyHome.PHASE_MATCH_PLAYING, LobbyHome.PREP_FAILED, false, 2, 2, true)
                        .hero());
    }

    @Test
    void numbers() {
        assertEquals(0.25F, LobbyHome.playersProgress(1, 4));
        assertEquals(1F, LobbyHome.playersProgress(9, 4));
        assertEquals(1F, LobbyHome.playersProgress(0, 0));
        assertEquals(3.0, LobbyHome.kd(3, 0));
        assertEquals(1.5, LobbyHome.kd(3, 2));
        assertEquals(67, LobbyHome.winrate(2, 3));
        assertEquals(0, LobbyHome.winrate(0, 0));
    }
}
