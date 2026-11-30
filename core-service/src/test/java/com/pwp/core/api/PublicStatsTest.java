package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class PublicStatsTest {
    private static long msk(int y, int mo, int d, int h) {
        return ZonedDateTime.of(y, mo, d, h, 0, 0, 0, PublicStats.MSK).toInstant().toEpochMilli();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Map<String, Object> m, String k) {
        return (List<Map<String, Object>>) m.get(k);
    }

    @Test
    void dayOfUsesSavedAtInMoscowThenEndedAt() {
        // 23:30 МСК 29.11 — это 20:30 UTC: день — 29-е по Москве
        assertEquals(LocalDate.of(2026, 11, 29), PublicStats.dayOf(new PublicStats.MatchRow(1, msk(2026, 11, 29, 23), "x", "aas")));
        assertEquals(LocalDate.of(2026, 11, 3), PublicStats.dayOf(new PublicStats.MatchRow(1, 0, "2026-11-03 21:00:00", "aas")));
        assertNull(PublicStats.dayOf(new PublicStats.MatchRow(1, 0, "bad", "aas")));
        assertNull(PublicStats.dayOf(new PublicStats.MatchRow(1, 0, null, "aas")));
    }

    @Test
    void aggregateFillsEmptyDaysAndCountsUniquePlayers() {
        LocalDate today = LocalDate.of(2026, 11, 30);
        var matches = List.of(
                new PublicStats.MatchRow(1, msk(2026, 11, 30, 20), null, "MICRO"),
                new PublicStats.MatchRow(2, msk(2026, 11, 30, 21), null, "micro"),
                new PublicStats.MatchRow(3, 0, "2026-11-28 20:00:00", "aas"),
                new PublicStats.MatchRow(4, 0, "2026-10-01 20:00:00", "aas")); // вне окна
        var players = List.of(
                new PublicStats.PlayerRow(1, "a", "Rifleman"),
                new PublicStats.PlayerRow(1, "b", "Medic"),
                new PublicStats.PlayerRow(2, "a", "Rifleman"), // тот же игрок за день — один
                new PublicStats.PlayerRow(3, "c", ""),
                new PublicStats.PlayerRow(4, "d", "Sniper"));
        Map<String, Object> m = PublicStats.aggregate(matches, players, today, 7);
        var series = list(m, "series");
        assertEquals(7, series.size());
        assertEquals("2026-11-24", series.get(0).get("date"));
        var last = series.get(6);
        assertEquals("2026-11-30", last.get("date"));
        assertEquals(2, last.get("matches"));
        assertEquals(2, last.get("players"));
        assertEquals(1, series.get(4).get("matches")); // 28-е
        assertEquals(0, series.get(5).get("matches")); // 29-е — пусто, но есть
        var modes = list(m, "modes");
        assertEquals("micro", modes.get(0).get("name"));
        assertEquals(2, modes.get(0).get("count"));
        assertEquals(2, modes.size()); // октябрьский матч не в окне
        var roles = list(m, "roles");
        assertEquals("Rifleman", roles.get(0).get("name"));
        assertEquals(2, roles.get(0).get("count"));
        assertEquals(2, roles.size()); // пустая роль и роль матча вне окна не считаются
    }

    @Test
    void favoriteAndProgress() {
        assertEquals("Medic", PublicStats.favorite(Map.of("Medic", 5, "Rifleman", 3)));
        assertEquals("A", PublicStats.favorite(Map.of("B", 2, "A", 2))); // равенство — по имени
        assertEquals("", PublicStats.favorite(Map.of()));
        assertEquals(0.25, PublicStats.levelProgress(500, 2000), 1e-9);
        assertEquals(1.0, PublicStats.levelProgress(5000, 2000), 1e-9);
        assertEquals(0.0, PublicStats.levelProgress(5, 0), 1e-9);
    }

    @Test
    void cacheReloadsAfterTtl() {
        AtomicLong now = new AtomicLong(0);
        AtomicInteger loads = new AtomicInteger();
        var c = new PublicStats.Cached(60_000, now::get);
        c.get("k", loads::incrementAndGet);
        now.set(59_999);
        c.get("k", loads::incrementAndGet);
        assertEquals(1, loads.get());
        now.set(60_000);
        assertEquals(2, (int) c.get("k", loads::incrementAndGet));
        // сбой загрузки (null) не кэшируется
        assertNull(c.get("x", () -> null));
        assertEquals(3, (int) c.get("x", loads::incrementAndGet));
    }
}
