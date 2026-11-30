package com.pwp.core.api;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Статистика публичного сайта (этап 11): сборка из строк БД без SQL — тестируется без базы. Дни — по Москве
 * (как задания недели и D1/D7). Матч относится к дню сохранения в core ({@code saved_at}, мс), у старых матчей —
 * к дате из {@code ended_at} сервера матча.
 *
 * <p>Кэш — {@link Cached}: агрегаты считаются не чаще раза в {@link #TTL_MS} на ключ, сайт может опрашивать часто.
 */
public final class PublicStats {
    public static final ZoneId MSK = ZoneId.of("Europe/Moscow");
    /** Кэш агрегатов сайта — 60 с. */
    public static final long TTL_MS = 60_000;

    private PublicStats() {}

    /** Строка матча: id, когда сохранён в core (мс, 0 — нет), конец по серверу матча, режим. */
    public record MatchRow(long id, long savedAt, String endedAt, String mode) {}

    /** Участник матча: id матча, uuid (наружу не уходит — только счёт уникальных), роль. */
    public record PlayerRow(long matchId, String uuid, String role) {}

    /** День матча по МСК или null (нет даты). */
    public static LocalDate dayOf(MatchRow m) {
        if (m.savedAt() > 0) return Instant.ofEpochMilli(m.savedAt()).atZone(MSK).toLocalDate();
        String e = m.endedAt();
        if (e == null || e.length() < 10) return null;
        try {
            return LocalDate.parse(e.substring(0, 10));
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    /**
     * График и популярное за {@code days} дней до {@code today} включительно: по дням — матчи и уникальные игроки
     * (пустые дни — нули), режимы и роли — по убыванию.
     */
    public static Map<String, Object> aggregate(
            List<MatchRow> matches, List<PlayerRow> players, LocalDate today, int days) {
        int n = Math.max(1, Math.min(90, days));
        LocalDate from = today.minusDays(n - 1L);
        Map<Long, LocalDate> dayById = new HashMap<>();
        Map<LocalDate, Integer> matchesByDay = new HashMap<>();
        Map<String, Integer> modes = new HashMap<>();
        for (MatchRow m : matches) {
            LocalDate d = dayOf(m);
            if (d == null || d.isBefore(from) || d.isAfter(today)) continue;
            dayById.put(m.id(), d);
            matchesByDay.merge(d, 1, Integer::sum);
            String mode = m.mode() == null || m.mode().isBlank() ? "?" : m.mode().toLowerCase(java.util.Locale.ROOT);
            modes.merge(mode, 1, Integer::sum);
        }
        Map<LocalDate, Set<String>> playersByDay = new HashMap<>();
        Map<String, Integer> roles = new HashMap<>();
        for (PlayerRow p : players) {
            LocalDate d = dayById.get(p.matchId());
            if (d == null) continue;
            playersByDay.computeIfAbsent(d, k -> new HashSet<>()).add(p.uuid());
            if (p.role() != null && !p.role().isBlank()) roles.merge(p.role(), 1, Integer::sum);
        }
        List<Map<String, Object>> series = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            LocalDate d = from.plusDays(i);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", d.toString());
            row.put("matches", matchesByDay.getOrDefault(d, 0));
            row.put("players", playersByDay.getOrDefault(d, Set.of()).size());
            series.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("days", n);
        out.put("series", series);
        out.put("modes", top(modes, 6));
        out.put("roles", top(roles, 8));
        return out;
    }

    /** Ключи по убыванию счёта (при равенстве — по имени), не больше {@code limit}: [{name, count}]. */
    public static List<Map<String, Object>> top(Map<String, Integer> counts, int limit) {
        List<Map.Entry<String, Integer>> e = new ArrayList<>(counts.entrySet());
        e.sort((a, b) -> b.getValue().equals(a.getValue())
                ? a.getKey().compareTo(b.getKey())
                : Integer.compare(b.getValue(), a.getValue()));
        List<Map<String, Object>> out = new ArrayList<>();
        for (int i = 0; i < e.size() && i < limit; i++) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", e.get(i).getKey());
            m.put("count", e.get(i).getValue());
            out.add(m);
        }
        return out;
    }

    /** Любимая роль: самая частая (при равенстве — по имени), "" — нет данных. */
    public static String favorite(Map<String, Integer> roleCounts) {
        List<Map<String, Object>> t = top(roleCounts, 1);
        return t.isEmpty() ? "" : (String) t.get(0).get("name");
    }

    /** Доля уровня 0..1 (XP внутри уровня из стоимости уровня). */
    public static double levelProgress(long xp, long cost) {
        if (cost <= 0) return 0;
        return Math.max(0, Math.min(1, xp / (double) cost));
    }

    /** Кэш значения по ключу на {@link #TTL_MS} (часы подставляются — для теста). */
    public static final class Cached {
        private final long ttlMs;
        private final java.util.function.LongSupplier clock;
        private final Map<String, Object[]> map = new java.util.concurrent.ConcurrentHashMap<>();

        public Cached(long ttlMs, java.util.function.LongSupplier clock) {
            this.ttlMs = ttlMs;
            this.clock = clock;
        }

        @SuppressWarnings("unchecked")
        public <T> T get(String key, Supplier<T> load) {
            long now = clock.getAsLong();
            Object[] e = map.get(key);
            if (e != null && now - (Long) e[0] < ttlMs) return (T) e[1];
            T v = load.get();
            if (map.size() > 512) map.clear(); // ники в ключах: книга не растёт без меры
            if (v != null) map.put(key, new Object[] {now, v});
            return v;
        }
    }
}
