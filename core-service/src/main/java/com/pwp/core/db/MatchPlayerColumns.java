package com.pwp.core.db;

import com.pwp.core.model.MatchPlayer;
import com.pwp.core.model.PlayerStats;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ToLongFunction;

/**
 * Счётчики матча сверх базовых — одна таблица на вставку в {@code match_players}, накопление в {@code player_stats} и
 * миграции {@link DatabaseManager}: новая колонка добавляется сюда одной строкой (и в {@code sql/schema.sql}).
 *
 * <p>Все колонки — {@code NOT NULL DEFAULT 0}: старый мод без этих полей пишет нули, старые строки остаются нулями.
 * Отрицательное от сервера матча не пишется (0).
 */
public final class MatchPlayerColumns {
    private MatchPlayerColumns() {}

    /** Колонка: имя, тип SQL, значение из записи. */
    public record Col<T>(String name, String type, ToLongFunction<T> value) {
        long of(T row) {
            return Math.max(0, value.applyAsLong(row));
        }
    }

    private static Col<MatchPlayer> mp(String name, ToLongFunction<MatchPlayer> v) {
        return new Col<>(name, "INT", v);
    }

    private static Col<PlayerStats> ps(String name, ToLongFunction<PlayerStats> v) {
        return new Col<>(name, "INT", v);
    }

    /** {@code match_players}: командная игра, серия, время жизни, лидерство, логистика. */
    public static final List<Col<MatchPlayer>> MATCH = List.of(
            mp("team_kills", p -> p.teamKills),
            mp("best_kill_streak", p -> p.bestKillStreak),
            new Col<>("survival_time", "BIGINT", p -> p.survivalTime),
            mp("led_squad", p -> p.ledSquad),
            mp("build_ticks", p -> p.buildTicks),
            mp("logistics_points", p -> p.logisticsPoints),
            mp("fobs_built", p -> p.fobsBuilt),
            mp("rallies_placed", p -> p.ralliesPlaced),
            mp("spawns_on", p -> p.spawnsOn),
            mp("fob_kills", p -> p.fobKills),
            mp("rally_kills", p -> p.rallyKills),
            mp("defends", p -> p.defends),
            mp("transports", p -> p.transports),
            mp("vehicle_assists", p -> p.vehicleAssists));

    /** {@code player_stats}: командная игра за всё время (прибавляется за каждый матч, что идёт в статистику). */
    public static final List<Col<PlayerStats>> CAREER = List.of(
            ps("build_ticks", s -> s.buildTicks),
            ps("fobs_built", s -> s.fobsBuilt),
            ps("rallies_placed", s -> s.ralliesPlaced),
            ps("spawns_on", s -> s.spawnsOn),
            ps("fob_kills", s -> s.fobKills),
            ps("rally_kills", s -> s.rallyKills),
            ps("defends", s -> s.defends),
            ps("transports", s -> s.transports),
            ps("vehicle_assists", s -> s.vehicleAssists));

    /** Миграции: {@code ALTER TABLE … ADD COLUMN}; уже есть — MySQL отвечает 1060, {@link DatabaseManager} пропускает. */
    public static List<String> migrations() {
        List<String> out = new ArrayList<>();
        for (Col<MatchPlayer> c : MATCH) out.add(addColumn("match_players", c));
        for (Col<PlayerStats> c : CAREER) out.add(addColumn("player_stats", c));
        return out;
    }

    private static String addColumn(String table, Col<?> c) {
        return "ALTER TABLE " + table + " ADD COLUMN " + c.name() + " " + c.type() + " NOT NULL DEFAULT 0";
    }

    /** Базовые колонки {@code match_players} (были до счётчиков командной игры) — в порядке вставки. */
    static final List<String> BASE = List.of(
            "match_id", "uuid", "team", "kills", "deaths", "assists", "score",
            "vehicle_kills", "captures", "revives", "shots_fired", "shots_hit",
            "damage_dealt", "healing_done", "supplies_delivered", "longest_kill",
            "role", "squad_id", "was_squad_leader",
            "vehicles_destroyed", "air_vehicles_destroyed", "headshots");

    /** {@code INSERT INTO match_players}: базовые колонки, затем {@link #MATCH}. */
    static String insertSql() {
        List<String> cols = new ArrayList<>(BASE);
        for (Col<MatchPlayer> c : MATCH) cols.add(c.name());
        return "INSERT INTO match_players (" + String.join(", ", cols) + ") VALUES ("
                + String.join(", ", java.util.Collections.nCopies(cols.size(), "?")) + ")";
    }

    /** Колонки {@link #CAREER} для SELECT с псевдонимом таблицы ({@code ps.build_ticks, ps.fobs_built, …}). */
    static String careerSelect(String alias) {
        List<String> parts = new ArrayList<>();
        for (Col<PlayerStats> c : CAREER) parts.add(alias + "." + c.name());
        return String.join(", ", parts);
    }

    /** Кусок {@code UPDATE player_stats SET …}: {@code col = col + ?} для каждой колонки {@link #CAREER}. */
    static String careerSetSql() {
        List<String> parts = new ArrayList<>();
        for (Col<PlayerStats> c : CAREER) parts.add(c.name() + " = " + c.name() + " + ?");
        return String.join(", ", parts);
    }
}
