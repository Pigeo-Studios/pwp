package com.pwp.core.api;

import com.pwp.core.db.LogRepository;
import com.pwp.core.db.RankRepository;
import com.pwp.core.db.XpRepository;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.RankDefinition;
import io.javalin.Javalin;

import java.util.List;

public class RankController {

    public RankController(Javalin app) {
        app.get("/api/v1/ranks", ctx -> {
            ctx.json(ApiResponse.ok(RankRepository.getAll()));
        });

        app.get("/api/v1/ranks/player/{uuid}", ctx -> {
            String uuid = ctx.pathParam("uuid");
            List<RankDefinition> ranks = RankRepository.getPlayerRanks(uuid);
            ctx.json(ApiResponse.ok(ranks));
        });

        app.post("/api/v1/ranks/check", ctx -> {
            CheckRequest req = ctx.bodyAsClass(CheckRequest.class);

            XpRepository.XpData xpData = XpRepository.get(req.uuid);
            if (xpData == null) {
                ctx.json(ApiResponse.error("player not found"));
                return;
            }

            // все звания до текущего уровня: за матч можно перешагнуть несколько порогов — раньше выдавалось только
            // старшее, промежуточные (и награды за них) терялись. Повтор запроса ничего не выдаёт дважды (hasRank).
            RankDefinition newest = null;
            for (RankDefinition r : dueRanks(RankRepository.getAll(), xpData.level)) {
                if (RankRepository.hasRank(req.uuid, r.rankId)) continue;
                RankRepository.grantRank(req.uuid, r.rankId);
                LogRepository.log(req.uuid, "RANK_UP", 0,
                        "{\"rank_id\":" + r.rankId + ",\"rank_name\":\"" + r.rankName + "\"}");
                newest = r;
            }
            ctx.json(ApiResponse.ok(newest == null
                    ? new CheckResult(false, null, false)
                    : new CheckResult(true, newest.rankName, true)));
        });
    }

    /** Звания, положенные на уровне {@code level}, по возрастанию порога (последнее — старшее). */
    static List<RankDefinition> dueRanks(List<RankDefinition> all, int level) {
        return all.stream()
                .filter(r -> r.levelRequired <= level)
                .sorted(java.util.Comparator.comparingInt((RankDefinition r) -> r.levelRequired)
                        .thenComparingInt(r -> r.rankId))
                .toList();
    }

    private static class CheckRequest {
        public String uuid;
    }

    private static class CheckResult {
        public boolean rankUp;
        public String rankName;
        public boolean isNew;
        CheckResult(boolean rankUp, String rankName, boolean isNew) {
            this.rankUp = rankUp;
            this.rankName = rankName;
            this.isNew = isNew;
        }
    }
}
