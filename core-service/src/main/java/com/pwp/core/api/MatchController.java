package com.pwp.core.api;

import com.pwp.core.CoreApplication;
import com.pwp.core.db.MatchRepository;
import com.pwp.core.db.ProgressRepository;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.MatchResult;
import com.pwp.core.progress.QuestService;
import io.javalin.Javalin;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@code POST /api/v1/match/save} (только сервер): матч и игроки в БД, затем — задания недели и «Основатель»
 * ({@link QuestService}, этап 6 беты). Ответ: {@code {matchId, players: {uuid: {quests, rewardXp, rewardCoins,
 * founder}}, event: {uuid: {tokens, balance, items, quests}}}} — сервер матча показывает прогресс на экране итогов. Сбой заданий матч не отменяет.
 * Ключ матча ({@code matchKey} в теле или {@code Idempotency-Key}) — одна запись на ключ: повтор отвечает тем же
 * {@code matchId} с пустыми {@code players}/{@code event} и ничего не начисляет ({@code MatchRepository.saveMatch}).
 */
public class MatchController {
    private static final Logger LOG = LoggerFactory.getLogger(MatchController.class);

    public MatchController(Javalin app) {
        app.post("/api/v1/match/save", ctx -> {
            MatchResult match = ctx.bodyAsClass(MatchResult.class);
            // пустое тело — отказ 400, а не 500: мод 5xx повторяет до конца бюджета, 4xx — нет
            if (match == null) throw new io.javalin.http.BadRequestResponse("match required");
            MatchRepository.Saved saved = MatchRepository.saveMatch(
                    match, MatchRepository.matchKey(match.matchKey, ctx.header(Idempotency.HEADER)));
            long matchId = saved.matchId();
            if (saved.duplicate()) {
                // повтор уже записанного матча (ответ Idempotency истёк или не сохранился): награды второй раз не идут
                LOG.info("Матч {} с тем же ключом уже записан — повтор без начислений", matchId);
                ctx.json(ApiResponse.ok(new MatchSavedResponse(matchId, Map.of(), Map.of())));
                return;
            }
            long now = System.currentTimeMillis();
            try {
                ProgressRepository.markMatchSaved(matchId, now);
            } catch (Exception e) {
                LOG.warn("match_history.saved_at не записан для матча {}: {}", matchId, e.getMessage());
            }
            Map<String, QuestService.Outcome> players = Map.of();
            try {
                players = QuestService.applyMatch(match, now, founderUntil());
            } catch (RuntimeException e) {
                LOG.warn("Задания недели по матчу {} не начислены: {}", matchId, e.getMessage());
            }
            // этап 8: мастерство ролей и титулы/нашивки за пороги (сбой матч не отменяет — догонит следующий)
            try {
                com.pwp.core.progress.CosmeticAwards.applyMatch(match, now);
            } catch (RuntimeException e) {
                LOG.warn("Косметика по матчу {} не выдана: {}", matchId, e.getMessage());
            }
            // фича 9 AAS: время ролями → ранги ролей (сбой матч не отменяет)
            addRoleTime(match, matchId);
            // кланы: очки сезона за игру вместе (сбой матч не отменяет)
            addClanPoints(match, matchId, now);
            // праздничное событие: валюта, дорожка, задания события, общая цель (сбой матч не отменяет)
            Map<String, com.pwp.core.holiday.HolidayService.Outcome> event = Map.of();
            try {
                event = com.pwp.core.holiday.HolidayService.applyMatch(match, now);
            } catch (RuntimeException e) {
                LOG.warn("Праздничное событие по матчу {} не начислено: {}", matchId, e.getMessage());
            }
            ctx.json(ApiResponse.ok(new MatchSavedResponse(matchId, players, event)));
        });
    }

    /** Секунды ролей игроков матча в {@code player_role_time}; роль — только известный ключ, не больше 4 ч за матч. */
    static void addRoleTime(MatchResult match, long matchId) {
        if (match == null || match.players == null) return;
        for (com.pwp.core.model.MatchPlayer p : match.players) {
            if (!QuestService.played(p) || p.roleSeconds == null) continue;
            for (Map.Entry<String, Long> e : p.roleSeconds.entrySet()) {
                String role = com.pwp.api.progress.RoleRank.roleKey(e.getKey());
                long secs = e.getValue() == null ? 0 : Math.min(4 * 3600L, e.getValue());
                if (role.isEmpty() || secs <= 0) continue;
                try {
                    com.pwp.core.db.RoleTimeRepository.add(p.uuid, role, secs);
                } catch (Exception ex) {
                    LOG.warn("Время роли {} игрока {} (матч {}) не записано: {}", role, p.uuid, matchId, ex.getMessage());
                }
            }
        }
    }

    /**
     * Кланы: очки сезона ({@code ClanRules.matchPoints}), опыт, активность и контракт недели ({@code ClanProgress}); разминка и
     * стрельбище не идут ({@code StatModes}).
     */
    static void addClanPoints(MatchResult match, long matchId, long now) {
        if (match == null || match.players == null || !com.pwp.api.progress.StatModes.counts(match.mode)) return;
        java.util.List<com.pwp.core.db.ClanProgress.Line> lines = new java.util.ArrayList<>();
        for (com.pwp.core.model.MatchPlayer p : match.players) {
            if (!QuestService.played(p)) continue;
            lines.add(new com.pwp.core.db.ClanProgress.Line(
                    p.uuid,
                    p.team.toUpperCase(java.util.Locale.ROOT),
                    p.squadId,
                    p.score,
                    p.revives,
                    p.captures,
                    p.fobsBuilt,
                    p.defends,
                    p.logisticsPoints));
        }
        try {
            com.pwp.core.db.ClanProgress.applyMatch(lines, match.winner == null ? "" : match.winner, matchId, now);
        } catch (Exception e) {
            LOG.warn("Очки кланов по матчу {} не начислены: {}", matchId, e.getMessage());
        }
    }

    static String founderUntil() {
        CoreApplication.Config c = CoreApplication.config;
        return c == null || c.beta == null ? "" : c.beta.founderUntil;
    }

    private static class MatchSavedResponse {
        public long matchId;
        public Map<String, QuestService.Outcome> players;
        /** Праздничное событие по игрокам ({@code HolidayService.Outcome}); пусто — события нет. */
        public Map<String, com.pwp.core.holiday.HolidayService.Outcome> event;

        MatchSavedResponse(
                long id, Map<String, QuestService.Outcome> players,
                Map<String, com.pwp.core.holiday.HolidayService.Outcome> event) {
            this.matchId = id;
            this.players = players;
            this.event = event;
        }
    }
}
