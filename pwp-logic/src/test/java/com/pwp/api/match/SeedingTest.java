package com.pwp.api.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class SeedingTest {
    private final List<GameModes.Mode> withSkirmish = List.of(GameModes.AAS, GameModes.INVASION, GameModes.SKIRMISH);

    @Test
    void lowOnlineLeavesOnlySmallModes() {
        assertTrue(Seeding.active(5, 12));
        assertEquals(List.of(GameModes.SKIRMISH), Seeding.modes(withSkirmish, 5, 12));
    }

    @Test
    void enoughOnlineOrDisabledKeepsAll() {
        assertEquals(withSkirmish, Seeding.modes(withSkirmish, 12, 12));
        assertFalse(Seeding.active(1, 0));
        assertEquals(withSkirmish, Seeding.modes(withSkirmish, 1, 0));
    }

    @Test
    void mapWithoutSmallModeKeepsNormalModes() {
        List<GameModes.Mode> big = List.of(GameModes.AAS, GameModes.INVASION);
        assertEquals(big, Seeding.modes(big, 2, 12));
    }

    private final List<GameModes.Mode> microMap =
            List.of(GameModes.AAS, GameModes.INVASION, GameModes.RAAS, GameModes.MICRO);

    @Test
    void warmupBelowSixWhenMapDeclaresIt() {
        java.util.Set<String> declared = java.util.Set.of("micro", "warmup");
        for (int online = 1; online < Seeding.WARMUP_BELOW; online++) {
            assertEquals(List.of(GameModes.WARMUP), Seeding.modes(microMap, declared, online, 12), "online " + online);
        }
        // с 6 игроков — «Плацдарм» (сидинг: только малые режимы)
        assertEquals(List.of(GameModes.MICRO), Seeding.modes(microMap, declared, 6, 12));
        assertEquals(List.of(GameModes.MICRO), Seeding.modes(microMap, declared, 11, 12));
        // 12+ — всё, кроме разминки
        assertEquals(microMap, Seeding.modes(microMap, declared, 12, 12));
    }

    @Test
    void noWarmupWithoutDeclarationOrSeeding() {
        assertEquals(List.of(GameModes.MICRO), Seeding.modes(microMap, java.util.Set.of("micro"), 3, 12));
        // сидинг выключен — разминки тоже нет
        assertEquals(microMap, Seeding.modes(microMap, java.util.Set.of("micro", "warmup"), 3, 0));
        // сидинг ниже 6 — разминка только ниже seedingBelow
        assertFalse(Seeding.warmupTier(4, 4));
        assertTrue(Seeding.warmupTier(3, 4));
    }

    @Test
    void microVotableUpToTwentyRegardlessOfSeeding() {
        java.util.Set<String> declared = java.util.Set.of("micro");
        List<GameModes.Mode> votable = GameModes.votable(declared);
        assertTrue(votable.contains(GameModes.MICRO));
        // сидинг выключен: «Плацдарм» вместе с большими режимами при онлайне ≤ 20
        for (int online : new int[] {1, 6, 12, GameModes.MICRO_MAX_PLAYERS}) {
            assertEquals(votable, Seeding.modes(votable, declared, online, 0), "online " + online);
        }
        // сидинг включён, но онлайн выше порога — тоже вместе с большими
        assertEquals(votable, Seeding.modes(votable, declared, 15, 12));
        // больше 20 — без «Плацдарма» (лимит матча отрезал бы часть лобби)
        List<GameModes.Mode> big = Seeding.modes(votable, declared, GameModes.MICRO_MAX_PLAYERS + 1, 0);
        assertFalse(big.contains(GameModes.MICRO));
        assertEquals(List.of(GameModes.AAS, GameModes.INVASION, GameModes.RAAS), big);
        // и при сидинге с высоким порогом: малых не осталось — большие, а не пустой список
        assertEquals(big, Seeding.modes(votable, declared, 25, 30));
    }

    @Test
    void microOnlyMapKeepsMicroAboveCap() {
        List<GameModes.Mode> onlyMicro = List.of(GameModes.MICRO);
        assertEquals(onlyMicro, Seeding.withinPlayerCap(onlyMicro, 40));
        assertEquals(onlyMicro, Seeding.modes(onlyMicro, 40, 0));
    }

    @Test
    void warmupEndsAtSixPlayers() {
        assertFalse(Seeding.warmupOver("warmup", 5));
        assertTrue(Seeding.warmupOver("warmup", 6));
        assertFalse(Seeding.warmupOver("micro", 20), "только разминка");
    }
}
