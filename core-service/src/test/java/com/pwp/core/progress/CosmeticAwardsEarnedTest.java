package com.pwp.core.progress;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.cosmetics.CosmeticRules;
import com.pwp.core.model.MatchPlayer;
import com.pwp.core.model.MatchResult;
import com.pwp.core.model.PlayerStats;
import com.pwp.core.progress.CosmeticAwards.ArsenalItem;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Заработанная косметика по счётчикам core: карта статистики, «сейчас N» в Арсенале, факты матча для подвигов. */
class CosmeticAwardsEarnedTest {
    @Test
    void statsMapCoversEveryStatTrack() {
        PlayerStats s = new PlayerStats();
        s.kills = 120;
        s.buildTicks = 2400;
        s.longestKill = 180.7;
        Map<String, Long> m = CosmeticAwards.stats(s);
        for (CosmeticRules.Track t : CosmeticRules.Track.values()) {
            if (t.src == CosmeticRules.Src.STAT) assertTrue(m.containsKey(t.key), "нет колонки " + t.key);
        }
        assertEquals(120L, m.get("kills"));
        assertEquals(2400L, m.get("build_ticks"));
        assertEquals(180L, m.get("longest_kill"));
        assertTrue(CosmeticAwards.stats(null).isEmpty());
    }

    @Test
    void arsenalCarriesProgressThemeAndHidden() {
        CosmeticRules.Progress p = new CosmeticRules.Progress(
                3, new CosmeticRules.Mastery(40, 0, 0), Map.of("defends", 70L), Map.of("sapper", 7200L), 12);
        List<ArsenalItem> items = CosmeticAwards.arsenal(List.of(), Map.of(), List.of(), p);
        ArsenalItem medic = find(items, "patch_medic_2");
        assertEquals(40, medic.cur);
        assertEquals("medic", medic.how);
        assertEquals(100, medic.howN);
        assertEquals("medic", medic.theme);
        assertEquals(70, find(items, "title_tp_sentry").cur);
        assertEquals(2, find(items, "title_sap_sapper").cur, "часы роли");
        assertEquals(12, find(items, "patch_days_1").cur);
        ArsenalItem hidden = find(items, "title_fn_pacifist");
        assertTrue(hidden.hidden);
        assertEquals("feat", hidden.how);
        assertEquals(-1, hidden.cur, "у подвига числа «сейчас» нет");
        assertFalse(find(items, "title_med_shift").hidden);
        assertEquals(-1, find(items, "title_tournament_champion").cur);
        // без прогресса (старый вызов) — сетка та же, «сейчас» нет
        assertEquals(-1, find(CosmeticAwards.arsenal(List.of(), Map.of(), List.of()), "patch_medic_2").cur);
    }

    @Test
    void matchFactsFromRecord() {
        MatchResult m = new MatchResult();
        m.mode = "aas";
        m.winner = "RED";
        m.durationSeconds = 2400;
        m.teamBlueScore = 0;
        m.teamRedScore = 8;
        MatchPlayer p = new MatchPlayer();
        p.team = "red";
        p.kills = 9;
        p.revives = 16;
        p.transports = 3;
        p.roleSeconds = Map.of("medic", 1500L, "rifleman", 500L);
        CosmeticRules.MatchFacts f = CosmeticAwards.facts(m, p, 14, false);
        assertTrue(f.won());
        assertEquals(8, f.ownTickets());
        assertEquals(2000, f.roleSeconds());
        assertEquals(
                List.of("title_med_shift", "title_cb_untouchable", "title_fn_photo_finish"), CosmeticRules.feats(f));
        assertTrue(CosmeticRules.feats(CosmeticAwards.facts(m, p, 14, true)).isEmpty(), "матч с ботами");
    }

    private static ArsenalItem find(List<ArsenalItem> items, String id) {
        return items.stream().filter(a -> a.skinId.equals(id)).findFirst().orElseThrow();
    }
}
