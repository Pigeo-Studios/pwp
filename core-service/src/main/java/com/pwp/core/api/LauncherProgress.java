package com.pwp.core.api;

import com.pwp.api.progress.LevelCurve;
import com.pwp.api.progress.RoleRank;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Тело {@code GET /api/v1/launcher/progress} (лаунчер 5.1, карточка «после матча»): лаунчер снимает его перед
 * игрой и после выхода и показывает разницу — XP и уровень, задания недели, ранг роли, последний бой.
 *
 * <pre>
 * {level, prestige, xp, xpNext, xpTotal, quests: [{id, kind, target, progress, done, rewardXp}],
 *  lastMatch: {map, mode, result, endedAt, score, kills, deaths, assists, revives, captures, role} | null,
 *  roles: [{role, seconds, level, progress}] (до 5, больше всего времени — первым)}
 * </pre>
 *
 * Только своё (сессия игрока), без uuid. {@code xpTotal} — весь XP с первого уровня: разница «до/после»
 * верна и через повышение уровня.
 */
final class LauncherProgress {
    private LauncherProgress() {}

    static final int MAX_ROLES = 5;

    /** Весь XP с первого уровня: Σ cost(1..level-1) + xp. */
    static long xpTotal(int level, long xp) {
        long l = Math.max(LevelCurve.FIRST_LEVEL, level);
        return LevelCurve.XP_PER_LEVEL * (l - 1) * l / 2 + Math.max(0, xp);
    }

    static Map<String, Object> build(int level, int prestige, long xp, List<?> quests, Map<String, Object> lastMatch,
            Map<String, Long> roleTime) {
        Map<String, Object> m = new LinkedHashMap<>();
        int lvl = Math.max(LevelCurve.FIRST_LEVEL, level);
        m.put("level", lvl);
        m.put("prestige", prestige);
        m.put("xp", Math.max(0, xp));
        m.put("xpNext", LevelCurve.cost(lvl));
        m.put("xpTotal", xpTotal(lvl, xp));
        m.put("quests", quests == null ? List.of() : quests);
        m.put("lastMatch", lastMatch);
        List<Map<String, Object>> roles = new ArrayList<>();
        if (roleTime != null) {
            roleTime.entrySet().stream()
                    .sorted((a, b) -> Long.compare(b.getValue(), a.getValue()))
                    .limit(MAX_ROLES)
                    .forEach(e -> {
                        Map<String, Object> r = new LinkedHashMap<>();
                        long s = Math.max(0, e.getValue());
                        r.put("role", e.getKey());
                        r.put("seconds", s);
                        r.put("level", RoleRank.level(s));
                        r.put("progress", RoleRank.progress(s));
                        roles.add(r);
                    });
        }
        m.put("roles", roles);
        return m;
    }
}
