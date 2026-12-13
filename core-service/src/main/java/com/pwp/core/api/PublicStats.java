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

    /**
     * Строка матча: id, когда сохранён в core (мс, 0 — нет), конец по серверу матча, режим, карта, победитель
     * ({@code BLUE}/{@code RED}, иначе ничья), длительность.
     */
    public record MatchRow(
            long id, long savedAt, String endedAt, String mode, String map, String winner, int durationSeconds) {
        public MatchRow(long id, long savedAt, String endedAt, String mode) {
            this(id, savedAt, endedAt, mode, "", "", 0);
        }
    }

    /**
     * Участник матча: id матча, uuid (наружу не уходит — только счёт уникальных), роль, ник (публичный, для
     * рекордов) и счётчики матча.
     */
    public record PlayerRow(
            long matchId,
            String uuid,
            String role,
            String nickname,
            int kills,
            int revives,
            int captures,
            int score,
            double longestKill,
            int deaths,
            int shotsFired,
            int shotsHit,
            int headshots) {
        public PlayerRow(long matchId, String uuid, String role) {
            this(matchId, uuid, role, "", 0, 0, 0, 0, 0);
        }

        public PlayerRow(
                long matchId,
                String uuid,
                String role,
                String nickname,
                int kills,
                int revives,
                int captures,
                int score,
                double longestKill) {
            this(matchId, uuid, role, nickname, kills, revives, captures, score, longestKill, 0, 0, 0, 0);
        }
    }

    /** Границы корзин длительности боя, минуты: [0,5), [5,10) … [45,∞). */
    public static final int[] DURATION_EDGES = {5, 10, 15, 20, 30, 45};

    /** Границы корзин размера боя (бойцов): 1, 2, 3–5, 6–10, 11–20, 21+. */
    public static final int[] SIZE_EDGES = {1, 2, 5, 10, 20};

    /** Индекс корзины: первая граница, которой значение не больше ({@code inclusive}) или меньше. */
    static int bucket(int[] edges, double v, boolean inclusive) {
        for (int i = 0; i < edges.length; i++) if (inclusive ? v <= edges[i] : v < edges[i]) return i;
        return edges.length;
    }

    /** Сколько последних боёв отдаёт сайт. */
    public static final int RECENT = 8;

    /** Роли, которых в статистике нет: игрок не выбрал роль. */
    static boolean countedRole(String role) {
        return role != null && !role.isBlank() && !"unassigned".equalsIgnoreCase(role.trim());
    }

    /** Час конца матча по МСК (0..23) или -1. */
    public static int hourOf(MatchRow m) {
        if (m.savedAt() > 0) return Instant.ofEpochMilli(m.savedAt()).atZone(MSK).getHour();
        String e = m.endedAt();
        if (e == null || e.length() < 13) return -1;
        try {
            int h = Integer.parseInt(e.substring(11, 13));
            return h >= 0 && h < 24 ? h : -1;
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    /** Сторона-победитель: "blue", "red" или "draw". */
    static String side(String winner) {
        if (winner == null) return "draw";
        String w = winner.trim().toLowerCase(java.util.Locale.ROOT);
        return w.equals("blue") || w.equals("red") ? w : "draw";
    }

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
     * Всё для страницы статистики за {@code days} дней до {@code today} включительно: по дням — матчи и уникальные
     * игроки (пустые дни — нули), сводка периода, «когда играют» (день недели × час МСК), стороны, карты, режимы и
     * роли по убыванию, рекорды одного боя (ник — публичный), последние бои.
     */
    public static Map<String, Object> aggregate(
            List<MatchRow> matches, List<PlayerRow> players, LocalDate today, int days) {
        int n = Math.max(1, Math.min(90, days));
        LocalDate from = today.minusDays(n - 1L);
        Map<Long, LocalDate> dayById = new HashMap<>();
        Map<Long, MatchRow> byId = new HashMap<>();
        Map<LocalDate, Integer> matchesByDay = new HashMap<>();
        Map<String, Integer> modes = new HashMap<>();
        Map<String, Integer> maps = new HashMap<>();
        Map<String, Long> mapSeconds = new HashMap<>();
        Map<String, Integer> sides = new LinkedHashMap<>();
        sides.put("blue", 0);
        sides.put("red", 0);
        sides.put("draw", 0);
        int[][] heat = new int[7][24];
        long seconds = 0;
        int timed = 0;
        for (MatchRow m : matches) {
            LocalDate d = dayOf(m);
            if (d == null || d.isBefore(from) || d.isAfter(today)) continue;
            dayById.put(m.id(), d);
            byId.put(m.id(), m);
            matchesByDay.merge(d, 1, Integer::sum);
            modes.merge(key(m.mode()), 1, Integer::sum);
            String map = key(m.map());
            maps.merge(map, 1, Integer::sum);
            if (m.durationSeconds() > 0) {
                seconds += m.durationSeconds();
                timed++;
                mapSeconds.merge(map, (long) m.durationSeconds(), Long::sum);
            }
            sides.merge(side(m.winner()), 1, Integer::sum);
            int h = hourOf(m);
            if (h >= 0) heat[d.getDayOfWeek().getValue() - 1][h]++;
        }
        Map<LocalDate, Set<String>> playersByDay = new HashMap<>();
        Set<String> unique = new HashSet<>();
        Map<Long, Integer> playersByMatch = new HashMap<>();
        Map<String, Integer> roles = new HashMap<>();
        Map<String, PlayerRow> best = new LinkedHashMap<>();
        long[] combat = new long[7];
        for (PlayerRow p : players) {
            LocalDate d = dayById.get(p.matchId());
            if (d == null) continue;
            playersByDay.computeIfAbsent(d, k -> new HashSet<>()).add(p.uuid());
            unique.add(p.uuid());
            playersByMatch.merge(p.matchId(), 1, Integer::sum);
            combat[0] += Math.max(0, p.kills());
            combat[1] += Math.max(0, p.deaths());
            combat[2] += Math.max(0, p.revives());
            combat[3] += Math.max(0, p.captures());
            combat[4] += Math.max(0, p.shotsFired());
            combat[5] += Math.max(0, p.shotsHit());
            combat[6] += Math.max(0, p.headshots());
            if (countedRole(p.role())) roles.merge(p.role().trim(), 1, Integer::sum);
            for (String kind : RECORDS) record(best, kind, p);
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
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("matches", byId.size());
        summary.put("players", unique.size());
        summary.put("hours", Math.round(seconds / 360.0) / 10.0);
        summary.put("avgMinutes", timed == 0 ? 0 : Math.round(seconds / (double) timed / 60.0));
        summary.put("activeDays", matchesByDay.size());
        MatchRow longest = null;
        for (MatchRow m : byId.values())
            if (m.durationSeconds() > 0
                    && (longest == null
                            || m.durationSeconds() > longest.durationSeconds()
                            || (m.durationSeconds() == longest.durationSeconds() && m.id() < longest.id())))
                longest = m;
        if (longest != null) {
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("minutes", Math.round(longest.durationSeconds() / 60.0));
            l.put("map", key(longest.map()));
            l.put("mode", key(longest.mode()));
            l.put("date", dayById.get(longest.id()).toString());
            summary.put("longest", l);
        }

        int[] durations = new int[DURATION_EDGES.length + 1];
        for (MatchRow m : byId.values())
            if (m.durationSeconds() > 0) durations[bucket(DURATION_EDGES, m.durationSeconds() / 60.0, false)]++;
        int[] sizes = new int[SIZE_EDGES.length + 1];
        for (int cnt : playersByMatch.values()) sizes[bucket(SIZE_EDGES, cnt, true)]++;

        Map<String, Object> combatOut = new LinkedHashMap<>();
        String[] combatKeys = {"kills", "deaths", "revives", "captures", "shots", "hits", "headshots"};
        for (int i = 0; i < combatKeys.length; i++) combatOut.put(combatKeys[i], combat[i]);

        List<Map<String, Object>> mapList = top(maps, 6);
        for (Map<String, Object> e : mapList) {
            int cnt = (Integer) e.get("count");
            long sec = mapSeconds.getOrDefault((String) e.get("name"), 0L);
            e.put("avgMinutes", Math.round(sec / (double) Math.max(1, cnt) / 60.0));
        }

        List<Map<String, Object>> records = new ArrayList<>();
        for (String kind : RECORDS) {
            PlayerRow p = best.get(kind);
            if (p == null) continue;
            MatchRow m = byId.get(p.matchId());
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("kind", kind);
            r.put("value", Math.round(value(kind, p)));
            r.put("nickname", p.nickname() == null ? "" : p.nickname());
            r.put("map", key(m.map()));
            r.put("mode", key(m.mode()));
            r.put("date", dayById.get(p.matchId()).toString());
            r.put("matchId", p.matchId()); // ссылка на страницу матча #match/<id>
            records.add(r);
        }

        List<MatchRow> recent = new ArrayList<>(byId.values());
        recent.sort((a, b) -> {
            int c = dayById.get(b.id()).compareTo(dayById.get(a.id()));
            return c != 0 ? c : Long.compare(b.id(), a.id());
        });
        List<Map<String, Object>> last = new ArrayList<>();
        for (int i = 0; i < recent.size() && i < RECENT; i++) {
            MatchRow m = recent.get(i);
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("id", m.id()); // страница матча #match/<id>
            r.put("map", key(m.map()));
            r.put("mode", key(m.mode()));
            r.put("winner", side(m.winner()));
            r.put("durationSeconds", Math.max(0, m.durationSeconds()));
            r.put("players", playersByMatch.getOrDefault(m.id(), 0));
            r.put("date", dayById.get(m.id()).toString());
            r.put("at", m.savedAt());
            last.add(r);
        }

        List<List<Integer>> heatList = new ArrayList<>();
        for (int[] row : heat) {
            List<Integer> r = new ArrayList<>(24);
            for (int v : row) r.add(v);
            heatList.add(r);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("days", n);
        out.put("series", series);
        out.put("summary", summary);
        out.put("heat", heatList);
        out.put("sides", sides);
        out.put("maps", mapList);
        out.put("modes", top(modes, 6));
        out.put("roles", top(roles, 8));
        out.put("records", records);
        out.put("recent", last);
        out.put("combat", combatOut);
        out.put("durations", toList(durations));
        out.put("durationEdges", toList(DURATION_EDGES));
        out.put("sizes", toList(sizes));
        out.put("sizeEdges", toList(SIZE_EDGES));
        return out;
    }

    /** Рекорды одного боя — в этом порядке на сайте. */
    static final List<String> RECORDS = List.of("kills", "revives", "captures", "score", "longestKill");

    private static List<Integer> toList(int[] a) {
        List<Integer> l = new ArrayList<>(a.length);
        for (int v : a) l.add(v);
        return l;
    }

    private static String key(String s) {
        return s == null || s.isBlank() ? "?" : s.trim().toLowerCase(java.util.Locale.ROOT);
    }

    /** Лучший участник по показателю: больше — лучше, при равенстве — раньше (меньший id матча); ноль — не рекорд. */
    private static void record(Map<String, PlayerRow> best, String kind, PlayerRow p) {
        // без ника — непроверенный аккаунт (SQL отдаёт ник только проверенным, PlayerRepository.RANKED): не в рекордах
        if (p.nickname() == null || p.nickname().isBlank()) return;
        double v = value(kind, p);
        if (v <= 0) return;
        PlayerRow cur = best.get(kind);
        double c = cur == null ? 0 : value(kind, cur);
        if (cur == null || v > c || (v == c && p.matchId() < cur.matchId())) best.put(kind, p);
    }

    private static double value(String kind, PlayerRow p) {
        return switch (kind) {
            case "kills" -> p.kills();
            case "revives" -> p.revives();
            case "captures" -> p.captures();
            case "score" -> p.score();
            default -> p.longestKill();
        };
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
