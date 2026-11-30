package com.pwp.api.match;

import static org.junit.jupiter.api.Assertions.*;

import com.pwp.api.match.GameModes.PointState;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class GameModesTest {
    // цепочка из трёх точек: BLUE 1→2→3, RED 3→2→1
    private static PointState a(String owner) {
        return new PointState(1, 3, owner, false);
    }

    private static PointState b(String owner) {
        return new PointState(2, 2, owner, false);
    }

    private static PointState c(String owner) {
        return new PointState(3, 1, owner, false);
    }

    @Test
    void byIdOrName() {
        assertEquals(GameModes.AAS, GameModes.byIdOrName("Advance and Secure"));
        assertEquals(GameModes.INVASION, GameModes.byIdOrName("INVASION"));
        assertEquals(GameModes.INVASION, GameModes.byIdOrName(" invasion "));
        assertNull(GameModes.byIdOrName("Неизвестный"));
        assertNull(GameModes.byIdOrName(null));
    }

    @Test
    void aasChainAsBefore() {
        List<PointState> all = List.of(a("NEUTRAL"), b("NEUTRAL"), c("NEUTRAL"));
        assertTrue(GameModes.canCapture(GameModes.AAS, all.get(0), "BLUE", all, "RED"));
        assertFalse(GameModes.canCapture(GameModes.AAS, all.get(1), "BLUE", all, "RED"));
        List<PointState> afterA = List.of(a("BLUE"), b("NEUTRAL"), c("NEUTRAL"));
        assertTrue(GameModes.canCapture(GameModes.AAS, afterA.get(1), "BLUE", afterA, "RED"));
        assertTrue(GameModes.canCapture(GameModes.AAS, afterA.get(2), "RED", afterA, "RED"));
    }

    @Test
    void invasionLocksAndDefenderRules() {
        PointState locked = new PointState(1, 3, "BLUE", true);
        List<PointState> all = List.of(locked, b("RED"), c("RED"));
        assertFalse(GameModes.canCapture(GameModes.INVASION, locked, "RED", all, "RED"), "отбить взятую нельзя");
        PointState neutral = new PointState(2, 2, "NEUTRAL", false);
        assertFalse(GameModes.canCapture(GameModes.INVASION, neutral, "RED", List.of(locked, neutral), "RED"));
    }

    @Test
    void skirmishAnyOrder() {
        List<PointState> all = List.of(a("NEUTRAL"), b("NEUTRAL"), c("RED"));
        for (PointState p : all) assertTrue(GameModes.canCapture(GameModes.SKIRMISH, p, "BLUE", all, "RED"));
        assertTrue(GameModes.SKIRMISH.vehicles(), "техника во всех режимах");
        assertTrue(GameModes.SKIRMISH.small());
    }

    @Test
    void registryAndVoting() {
        assertEquals(GameModes.INVASION, GameModes.byId(" Invasion "));
        assertNull(GameModes.byId("tdm"));
        assertEquals(GameModes.AAS, GameModes.orAas(null));
        assertEquals(List.of(GameModes.AAS, GameModes.INVASION, GameModes.RAAS), GameModes.votable(null));
        // «Стычка» в голосовании не предлагается, даже если карта её объявила (30.11.2026: малый онлайн — «Плацдарм»)
        assertEquals(
                List.of(GameModes.AAS, GameModes.INVASION, GameModes.RAAS),
                GameModes.votable(Set.of("invasion", "SKIRMISH")));
        assertEquals(GameModes.SKIRMISH, GameModes.byId("skirmish"), "режим остаётся в реестре");
        // стрельбище — только если карта объявила
        assertEquals(
                List.of(GameModes.AAS, GameModes.INVASION, GameModes.RAAS, GameModes.TRAINING),
                GameModes.votable(Set.of("training")));
        assertTrue(GameModes.isTraining(" training"));
        assertTrue(GameModes.isRaas("RAAS"));
        assertFalse(GameModes.isRaas("aas"));
    }

    @Test
    void smallModeHasShorterBattleByDefault() {
        assertEquals(800, GameModes.ticketsFor("aas", 800));
        assertEquals(800, GameModes.ticketsFor("invasion", 800));
        assertEquals(400, GameModes.ticketsFor("skirmish", 800));
        assertEquals(GameModes.SMALL_MODE_MIN_TICKETS, GameModes.ticketsFor("skirmish", 120));
        assertEquals(500, GameModes.ticketsFor("unknown", 500));
    }

    @Test
    void microModeIsSmallAndCapped() {
        assertEquals(GameModes.MICRO, GameModes.byId("MICRO"));
        assertTrue(GameModes.MICRO.vehicles(), "«Плацдарм» — с техникой (площадки своего участка)");
        assertEquals(GameModes.MICRO, GameModes.byIdOrName("ПЛАЦДАРМ"), "подпись лобби → режим");
        assertEquals(
                List.of(GameModes.AAS, GameModes.INVASION, GameModes.RAAS, GameModes.MICRO),
                GameModes.votable(Set.of("micro")));
        assertEquals(20, GameModes.playerCap("micro", 80));
        assertEquals(16, GameModes.playerCap("micro", 16));
        assertEquals(20, GameModes.playerCap("micro", 0));
        assertEquals(80, GameModes.playerCap("aas", 80));
        assertEquals(240, GameModes.ticketsFor("micro", 960));
        assertEquals(GameModes.SMALL_MODE_MIN_TICKETS, GameModes.ticketsFor("micro", 200));
    }

    @Test
    void warmupIsNeverVotedAndUnscored() {
        assertEquals(GameModes.WARMUP, GameModes.byId("Warmup"));
        assertEquals(
                List.of(GameModes.AAS, GameModes.INVASION, GameModes.RAAS, GameModes.MICRO),
                GameModes.votable(Set.of("warmup", "micro")));
        assertTrue(GameModes.isWarmup(" warmup"));
        assertTrue(GameModes.isUnscored("warmup"));
        assertTrue(GameModes.isUnscored("training"));
        assertFalse(GameModes.isUnscored("micro"));
        assertTrue(GameModes.isSmall("micro"));
        assertTrue(GameModes.isSmall("warmup"));
        assertTrue(GameModes.isSmall("skirmish"));
        assertFalse(GameModes.isSmall("aas"));
        assertFalse(GameModes.isSmall(null), "неизвестный режим — как AAS");
        assertTrue(GameModes.declared(Set.of("WARMUP"), GameModes.WARMUP));
        assertFalse(GameModes.declared(null, GameModes.WARMUP));
    }

    @Test
    void vehiclesInEveryMode() {
        for (GameModes.Mode m : GameModes.all()) {
            assertTrue(m.vehicles(), m.id() + ": техника во всех режимах (в разминке — пара лёгких машин)");
            assertEquals(m.vehicles(), GameModes.hasVehicles(m.id()));
        }
        assertTrue(GameModes.hasVehicles(null), "неизвестный режим — как AAS");
        // «малый» — размер боя, а не отсутствие техники
        assertTrue(GameModes.isSmall("micro") && GameModes.hasVehicles("micro"));
        assertFalse(GameModes.isSmall("training"));
        assertFalse(GameModes.isSmall("raas"));
        assertFalse(GameModes.isSmall("invasion"));
    }

    @Test
    void iconPerMode() {
        for (GameModes.Mode m : GameModes.all()) assertEquals(m.id(), GameModes.icon(m.id()));
        assertEquals("aas", GameModes.icon("Advance and Secure"));
        assertEquals("invasion", GameModes.icon("INVASION"));
        assertEquals("aas", GameModes.icon("tdm"), "неизвестный — значок AAS");
        assertEquals("aas", GameModes.icon(null));
    }

    @Test
    void descriptionsShortAndSelfContained() {
        for (GameModes.Mode m : GameModes.all()) {
            assertTrue(
                    m.description().length() <= 110,
                    m.id() + ": " + m.description().length());
            for (GameModes.Mode other : GameModes.all()) {
                if (other == m) continue;
                assertFalse(
                        m.description()
                                .toLowerCase()
                                .contains(other.displayName().toLowerCase()),
                        m.id() + " ссылается на " + other.id());
            }
        }
    }
}
