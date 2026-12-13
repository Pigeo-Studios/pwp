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
    /** Непроверенный аккаунт (SQL отдаёт ему пустой ник) в рекорды не попадает, хоть и лучший; бой и игрок считаются. */
    @Test
    void unverifiedPlayerIsNotARecordHolder() {
        LocalDate today = LocalDate.of(2026, 11, 30);
        var matches = List.of(new PublicStats.MatchRow(10, msk(2026, 11, 30, 20), null, "aas", "x", "BLUE", 600));
        var players = List.of(
                new PublicStats.PlayerRow(10, "a", "Rifleman", "Alpha", 3, 1, 1, 100, 50),
                new PublicStats.PlayerRow(10, "e", "Rifleman", "", 99, 99, 99, 9999, 999));
        Map<String, Object> m = PublicStats.aggregate(matches, players, today, 7);
        for (Map<String, Object> r : list(m, "records")) assertEquals("Alpha", r.get("nickname"), String.valueOf(r.get("kind")));
        assertEquals(2, ((Map<?, ?>) m.get("summary")).get("players"));
    }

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
    @SuppressWarnings("unchecked")
    void aggregateSummarySidesHeatRecordsAndRecent() {
        LocalDate today = LocalDate.of(2026, 11, 30); // понедельник
        var matches = List.of(
                new PublicStats.MatchRow(10, msk(2026, 11, 29, 21), null, "micro", "Takmachka", "BLUE", 1200),
                new PublicStats.MatchRow(11, msk(2026, 11, 30, 20), null, "aas", "takmachka", "red", 1800),
                new PublicStats.MatchRow(12, msk(2026, 11, 30, 20), null, "aas", "other", "NONE", 0));
        var players = List.of(
                new PublicStats.PlayerRow(10, "a", "Officer", "Alpha", 7, 0, 2, 300, 120.6),
                new PublicStats.PlayerRow(10, "b", "Unassigned", "Bravo", 1, 4, 0, 90, 0),
                new PublicStats.PlayerRow(11, "a", "Medic", "Alpha", 3, 4, 1, 500, 40),
                new PublicStats.PlayerRow(11, "c", " ", "Charlie", 7, 1, 0, 100, 0, 2, 50, 20, 3));
        Map<String, Object> m = PublicStats.aggregate(matches, players, today, 7);

        var summary = (Map<String, Object>) m.get("summary");
        assertEquals(3, summary.get("matches"));
        assertEquals(3, summary.get("players"));
        assertEquals(0.8, summary.get("hours")); // 50 минут
        assertEquals(25L, summary.get("avgMinutes")); // бой без длительности не считается
        assertEquals(2, summary.get("activeDays"));

        var sides = (Map<String, Object>) m.get("sides");
        assertEquals(1, sides.get("blue"));
        assertEquals(1, sides.get("red"));
        assertEquals(1, sides.get("draw"));

        var heat = (List<List<Integer>>) m.get("heat");
        assertEquals(7, heat.size());
        assertEquals(1, heat.get(6).get(21)); // воскресенье 21:00
        assertEquals(2, heat.get(0).get(20)); // понедельник 20:00

        var maps = list(m, "maps");
        assertEquals("takmachka", maps.get(0).get("name")); // регистр карты не делит её надвое
        assertEquals(2, maps.get(0).get("count"));
        assertEquals(25L, maps.get(0).get("avgMinutes"));

        var roles = list(m, "roles");
        assertEquals(2, roles.size()); // Unassigned и пустая — не роли

        var records = list(m, "records");
        assertEquals("kills", records.get(0).get("kind"));
        assertEquals(7L, records.get(0).get("value"));
        assertEquals("Alpha", records.get(0).get("nickname")); // равенство — более ранний бой
        assertEquals("revives", records.get(1).get("kind"));
        assertEquals("Bravo", records.get(1).get("nickname"));
        assertEquals("longestKill", records.get(4).get("kind"));
        assertEquals(121L, records.get(4).get("value"));

        var longest = (Map<String, Object>) summary.get("longest");
        assertEquals(30L, longest.get("minutes"));
        assertEquals("takmachka", longest.get("map"));

        var combat = (Map<String, Object>) m.get("combat");
        assertEquals(18L, combat.get("kills"));
        assertEquals(50L, combat.get("shots"));
        assertEquals(20L, combat.get("hits"));
        assertEquals(3L, combat.get("headshots"));

        // 20 мин — корзина [20,30), 30 мин — [30,45); бой без длительности не считается
        assertEquals(List.of(0, 0, 0, 0, 1, 1, 0), m.get("durations"));
        // бой 10 — 2 бойца, бой 11 — 2, бой 12 без участников не попадает
        assertEquals(List.of(0, 2, 0, 0, 0, 0), m.get("sizes"));

        var recent = list(m, "recent");
        assertEquals(3, recent.size());
        assertEquals("aas", recent.get(0).get("mode")); // свежие сверху: 30-е, больший id
        assertEquals("draw", recent.get(0).get("winner"));
        assertEquals(0, recent.get(0).get("players"));
        assertEquals(2, recent.get(1).get("players"));
        assertEquals("blue", recent.get(2).get("winner"));
    }

    @Test
    void hourOfUsesMoscowThenEndedAt() {
        assertEquals(23, PublicStats.hourOf(new PublicStats.MatchRow(1, msk(2026, 11, 29, 23), null, "aas")));
        assertEquals(21, PublicStats.hourOf(new PublicStats.MatchRow(1, 0, "2026-11-03 21:05:00", "aas")));
        assertEquals(-1, PublicStats.hourOf(new PublicStats.MatchRow(1, 0, "2026-11-03", "aas")));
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
