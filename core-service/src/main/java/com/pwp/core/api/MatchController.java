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
 * founder}}}} — сервер матча показывает прогресс на экране итогов. Сбой заданий матч не отменяет.
 */
public class MatchController {
    private static final Logger LOG = LoggerFactory.getLogger(MatchController.class);

    public MatchController(Javalin app) {
        app.post("/api/v1/match/save", ctx -> {
            MatchResult match = ctx.bodyAsClass(MatchResult.class);
            long matchId = MatchRepository.saveMatch(match);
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
            ctx.json(ApiResponse.ok(new MatchSavedResponse(matchId, players)));
        });
    }

    static String founderUntil() {
        CoreApplication.Config c = CoreApplication.config;
        return c == null || c.beta == null ? "" : c.beta.founderUntil;
    }

    private static class MatchSavedResponse {
        public long matchId;
        public Map<String, QuestService.Outcome> players;

        MatchSavedResponse(long id, Map<String, QuestService.Outcome> players) {
            this.matchId = id;
            this.players = players;
        }
    }
}
