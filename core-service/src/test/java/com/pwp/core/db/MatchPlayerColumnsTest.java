package com.pwp.core.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.pwp.core.model.MatchPlayer;
import com.pwp.core.model.MatchResult;
import com.pwp.core.model.PlayerStats;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Запись матча со старым набором полей (мод до 03.12) и с новым (командная игра, серия, время жизни, лидерство):
 * старый пишет нули, новый — свои значения; SQL, миграции и schema.sql — из одного списка колонок.
 */
class MatchPlayerColumnsTest {
    private static final Gson GSON = new Gson();

    /** Игрок, как его слал мод до 03.12 (без счётчиков командной игры). */
    private static final String OLD_PLAYER = "{\"uuid\":\"u1\",\"team\":\"BLUE\",\"kills\":3,\"deaths\":1,"
            + "\"assists\":2,\"score\":420,\"vehicleKills\":0,\"captures\":1,\"revives\":4,\"damageDealt\":55.5,"
            + "\"healingDone\":12.0,\"suppliesDelivered\":300,\"longestKill\":87.2,\"role\":\"medic\",\"squadId\":2,"
            + "\"wasSquadLeader\":false,\"vehiclesDestroyed\":0,\"airVehiclesDestroyed\":0,\"teamKills\":1,"
            + "\"survivalTime\":600000,\"logisticsPoints\":30,\"roleSeconds\":{\"medic\":900}}";

    /** Тот же игрок от нового мода: плюс серия, лидерство, стройка и командная игра. */
    private static final String NEW_PLAYER = OLD_PLAYER.substring(0, OLD_PLAYER.length() - 1)
            + ",\"bestKillStreak\":3,\"ledSquad\":2,\"buildTicks\":140,\"fobsBuilt\":1,\"ralliesPlaced\":2,"
            + "\"spawnsOn\":7,\"fobKills\":1,\"rallyKills\":3,\"defends\":5,\"transports\":4,\"vehicleAssists\":2}";

    private static MatchResult match(String player) {
        return GSON.fromJson("{\"mapName\":\"m\",\"mode\":\"AAS\",\"winner\":\"BLUE\",\"durationSeconds\":1800,"
                + "\"players\":[" + player + "]}", MatchResult.class);
    }

    private static long value(MatchPlayer p, String column) {
        for (MatchPlayerColumns.Col<MatchPlayer> c : MatchPlayerColumns.MATCH) if (c.name().equals(column)) return c.of(p);
        throw new AssertionError("нет колонки " + column);
    }

    @Test
    void oldModWritesZeros() {
        MatchPlayer p = match(OLD_PLAYER).players.get(0);
        // что старый мод слал и раньше — не теряется (teamKills, survivalTime, logisticsPoints прежде отбрасывались)
        assertEquals(1, value(p, "team_kills"));
        assertEquals(600000, value(p, "survival_time"));
        assertEquals(30, value(p, "logistics_points"));
        for (String col : List.of("best_kill_streak", "led_squad", "build_ticks", "fobs_built", "rallies_placed",
                "spawns_on", "fob_kills", "rally_kills", "defends", "transports", "vehicle_assists")) {
            assertEquals(0, value(p, col), col);
        }
        assertEquals(4, p.revives);
        assertEquals(900L, p.roleSeconds.get("medic"));
    }

    @Test
    void newModWritesCounters() {
        MatchPlayer p = match(NEW_PLAYER).players.get(0);
        assertEquals(3, value(p, "best_kill_streak"));
        assertEquals(2, value(p, "led_squad"));
        assertEquals(140, value(p, "build_ticks"));
        assertEquals(1, value(p, "fobs_built"));
        assertEquals(2, value(p, "rallies_placed"));
        assertEquals(7, value(p, "spawns_on"));
        assertEquals(1, value(p, "fob_kills"));
        assertEquals(3, value(p, "rally_kills"));
        assertEquals(5, value(p, "defends"));
        assertEquals(4, value(p, "transports"));
        assertEquals(2, value(p, "vehicle_assists"));
        // начисления по записи матча читают поля прямо из MatchResult
        assertEquals(5, p.defends);
        assertEquals(1, p.fobsBuilt);
    }

    @Test
    void negativeIsZero() {
        MatchPlayer p = match(NEW_PLAYER.replace("\"defends\":5", "\"defends\":-9")).players.get(0);
        assertEquals(0, value(p, "defends"));
    }

    @Test
    void insertHasPlaceholderPerColumn() {
        String sql = MatchPlayerColumns.insertSql();
        int columns = MatchPlayerColumns.BASE.size() + MatchPlayerColumns.MATCH.size();
        assertEquals(columns, sql.chars().filter(ch -> ch == '?').count(), sql);
        for (MatchPlayerColumns.Col<MatchPlayer> c : MatchPlayerColumns.MATCH) assertTrue(sql.contains(", " + c.name()), c.name());
        assertTrue(sql.startsWith("INSERT INTO match_players (match_id, uuid, team, kills,"), sql);
    }

    @Test
    void careerStats() {
        String set = MatchPlayerColumns.careerSetSql();
        assertEquals(MatchPlayerColumns.CAREER.size(), set.chars().filter(ch -> ch == '?').count(), set);
        assertTrue(set.contains("fobs_built = fobs_built + ?"), set);
        assertTrue(MatchPlayerColumns.careerSelect("ps").startsWith("ps.build_ticks, ps.fobs_built"));
        // старый мод: дельта без новых полей — нули; новый — свои
        PlayerStats old = GSON.fromJson("{\"kills\":3,\"teamKills\":1,\"matchesPlayed\":1}", PlayerStats.class);
        for (MatchPlayerColumns.Col<PlayerStats> c : MatchPlayerColumns.CAREER) assertEquals(0, c.of(old), c.name());
        PlayerStats now = GSON.fromJson("{\"fobsBuilt\":2,\"defends\":4,\"vehicleAssists\":1}", PlayerStats.class);
        assertEquals(2, now.fobsBuilt);
        assertEquals(4, now.defends);
        assertEquals(1, now.vehicleAssists);
    }

    @Test
    void migrationsAddEveryColumnWithDefault() throws IOException {
        List<String> m = MatchPlayerColumns.migrations();
        assertEquals(MatchPlayerColumns.MATCH.size() + MatchPlayerColumns.CAREER.size(), m.size());
        for (String sql : m) {
            assertTrue(sql.matches("ALTER TABLE (match_players|player_stats) ADD COLUMN \\w+ (INT|BIGINT) NOT NULL DEFAULT 0"), sql);
        }
        // файл для ручного импорта повторяет миграции core
        String file = Files.readString(Path.of("sql", "migration_add_match_teamplay.sql"), StandardCharsets.UTF_8);
        for (String sql : m) assertTrue(file.contains(sql + ";"), sql);
    }

    @Test
    void schemaSqlHasMatchColumns() throws IOException {
        String schema = Files.readString(Path.of("sql", "schema.sql"), StandardCharsets.UTF_8);
        int start = schema.indexOf("CREATE TABLE match_players (");
        String table = schema.substring(start, schema.indexOf(");", start));
        for (MatchPlayerColumns.Col<MatchPlayer> c : MatchPlayerColumns.MATCH) {
            assertTrue(table.contains(" " + c.name() + " " + c.type() + " NOT NULL DEFAULT 0"), c.name());
        }
        int ps = schema.indexOf("CREATE TABLE player_stats (");
        String stats = schema.substring(ps, schema.indexOf(");", ps));
        for (MatchPlayerColumns.Col<PlayerStats> c : MatchPlayerColumns.CAREER) {
            assertTrue(stats.contains(" " + c.name() + " INT NOT NULL DEFAULT 0"), c.name());
        }
    }
}
