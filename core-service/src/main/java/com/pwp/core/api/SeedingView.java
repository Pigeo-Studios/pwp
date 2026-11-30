package com.pwp.core.api;

import com.pwp.api.progress.SeedingGoal;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Тело {@code GET /api/v1/public/seeding} (этап 9): «до боя не хватает N» для сайта и бота-призыва. Правило —
 * {@link SeedingGoal} (то же, что на главной лобби). Считаем по всей сети (лобби + матч-серверы): во время
 * разминки игроки сидят на матч-сервере, а не в лобби.
 *
 * <pre>
 * {available, online, lobby, inMatch, match: {map, mode, phase, players} | null,
 *  goal: {kind: NONE|START|MICRO|FULL, need, target},
 *  thresholds: {start, micro, full},
 *  battle: {target, half, halfway}}
 * </pre>
 */
final class SeedingView {
    private SeedingView() {}

    static Map<String, Object> build(
            boolean available,
            int lobbyOnline,
            int inMatch,
            int minPlayers,
            int seedingBelow,
            int warmupBelow,
            Map<String, Object> match) {
        int online = Math.max(0, lobbyOnline) + Math.max(0, inMatch);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("available", available);
        m.put("online", online);
        m.put("lobby", Math.max(0, lobbyOnline));
        m.put("inMatch", Math.max(0, inMatch));
        m.put("match", match);
        if (!available) {
            m.put("goal", null);
            m.put("thresholds", null);
            m.put("battle", null);
            return m;
        }
        SeedingGoal.Goal g = SeedingGoal.of(online, minPlayers, seedingBelow, warmupBelow);
        Map<String, Object> goal = new LinkedHashMap<>();
        goal.put("kind", g.kind().name().toUpperCase(Locale.ROOT));
        goal.put("need", g.need());
        goal.put("target", g.target());
        m.put("goal", goal);

        Map<String, Object> th = new LinkedHashMap<>();
        th.put("start", Math.max(0, minPlayers));
        th.put("micro", seedingBelow > 0 ? SeedingGoal.microTarget(seedingBelow, warmupBelow) : 0);
        th.put("full", Math.max(0, seedingBelow));
        m.put("thresholds", th);

        int target = SeedingGoal.battleTarget(minPlayers, seedingBelow, warmupBelow);
        Map<String, Object> battle = new LinkedHashMap<>();
        battle.put("target", target);
        battle.put("half", SeedingGoal.half(target));
        battle.put("halfway", SeedingGoal.halfway(online, target));
        m.put("battle", battle);
        return m;
    }
}
