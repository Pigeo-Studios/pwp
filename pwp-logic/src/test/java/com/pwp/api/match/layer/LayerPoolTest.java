package com.pwp.api.match.layer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class LayerPoolTest {
    private static Layer layer(String id, String map, String mode) {
        return Layer.basic(id, map, mode);
    }

    private static Layer night(String id, String map, String mode, int minPlayers) {
        return new Layer(
                id,
                map,
                mode,
                null,
                List.of(),
                LayerTime.NIGHT,
                false,
                LayerWeather.CLEAR,
                0,
                null,
                minPlayers,
                0,
                0,
                null);
    }

    private static Layer event(String id, String map, String mode, String event) {
        return new Layer(
                id, map, mode, null, List.of(), LayerTime.NIGHT, false, LayerWeather.FOG, 0, null, 0, 0, 0, event);
    }

    private final List<Layer> layers = List.of(
            layer("a_aas", "a", "aas"),
            layer("a_raas", "a", "raas"),
            night("a_aas_night", "a", "aas", 16),
            layer("a_invasion", "a", "invasion"),
            layer("a_micro", "a", "micro"),
            layer("a_warmup", "a", "warmup"),
            layer("b_aas", "b", "aas"),
            layer("b_skirmish", "b", "skirmish"),
            event("a_halloween", "a", "aas", "halloween"));

    private static LayerPool.Request req(
            List<Layer> layers, int online, int seedingBelow, List<String> recent, Set<String> events) {
        return new LayerPool.Request(layers, Set.of(), online, seedingBelow, events, recent, 2, 3);
    }

    private static List<String> ids(List<Layer> l) {
        return l.stream().map(Layer::id).toList();
    }

    @Test
    void warmupTierOffersOnlyWarmupAndNoVote() {
        for (int online = 1; online < 6; online++) {
            List<Layer> c = LayerPool.candidates(req(layers, online, 12, List.of(), Set.of()), new Random(1));
            assertEquals(List.of("a_warmup"), ids(c), "online " + online);
        }
    }

    @Test
    void battleInsteadOfWarmupGivesBridgeheadToFewPlayers() {
        List<Layer> noWarm = LayerPool.battleInsteadOfWarmup(layers);
        assertFalse(noWarm.stream().anyMatch(Layer::warmup));
        for (int online = 1; online <= 5; online++) {
            List<Layer> c = LayerPool.candidates(req(noWarm, online, 12, List.of(), Set.of()), new Random(online));
            assertEquals(List.of("a_micro"), ids(c), "online " + online);
        }
        // кроме разминки слоёв нет — оставить её
        List<Layer> only = List.of(layer("a_warmup", "a", "warmup"));
        assertEquals(only, LayerPool.battleInsteadOfWarmup(only));
    }

    @Test
    void normalVoteHasThreeDistinctOptionsWithoutSkirmishWarmupOrEvent() {
        for (int seed = 0; seed < 200; seed++) {
            List<Layer> c = LayerPool.candidates(req(layers, 40, 12, List.of(), Set.of()), new Random(seed));
            assertEquals(3, c.size());
            assertEquals(3, new HashSet<>(ids(c)).size());
            for (Layer l : c) {
                assertFalse(l.warmup() || l.mode().equals("skirmish") || l.event() != null, l.id());
                assertFalse(l.mode().equals("micro"), "Плацдарм при онлайне 40: " + l.id());
            }
        }
    }

    @Test
    void seedingKeepsOnlySmallLayers() {
        // 8 игроков, сидинг до 12: только «Плацдарм» — голосовать не за что
        List<Layer> c = LayerPool.candidates(req(layers, 8, 12, List.of(), Set.of()), new Random(3));
        assertEquals(List.of("a_micro"), ids(c));
    }

    @Test
    void onlineFrameHidesNightBelowMinimum() {
        for (int seed = 0; seed < 100; seed++) {
            List<Layer> c = LayerPool.candidates(req(layers, 12, 0, List.of(), Set.of()), new Random(seed));
            assertFalse(ids(c).contains("a_aas_night"));
        }
        assertTrue(
                ids(LayerPool.eligible(req(layers, 30, 0, List.of(), Set.of()))).contains("a_aas_night"));
    }

    @Test
    void recentLayersAreNotOfferedAgain() {
        for (int seed = 0; seed < 200; seed++) {
            List<Layer> c =
                    LayerPool.candidates(req(layers, 40, 0, List.of("a_aas", "a_raas"), Set.of()), new Random(seed));
            assertFalse(ids(c).contains("a_aas"));
            assertFalse(ids(c).contains("a_raas"));
        }
    }

    @Test
    void repeatRuleRelaxesWhenNothingElseLeft() {
        List<Layer> two = List.of(layer("x_aas", "x", "aas"), layer("x_raas", "x", "raas"));
        List<Layer> c = LayerPool.candidates(req(two, 40, 0, List.of("x_aas", "x_raas"), Set.of()), new Random(1));
        // оба недавние: «не два последних» ослабляется до «не последний» — остаётся x_raas
        assertEquals(List.of("x_raas"), ids(c));
        List<Layer> one = List.of(layer("y_aas", "y", "aas"));
        assertEquals(
                List.of("y_aas"),
                ids(LayerPool.candidates(req(one, 40, 0, List.of("y_aas"), Set.of()), new Random(1))));
    }

    @Test
    void activeEventPutsItsLayerFirst() {
        for (int seed = 0; seed < 50; seed++) {
            List<Layer> c = LayerPool.candidates(req(layers, 40, 0, List.of(), Set.of("halloween")), new Random(seed));
            assertEquals("a_halloween", c.get(0).id());
            assertEquals(3, c.size());
        }
    }

    @Test
    void poolRestrictsToEnabledLayers() {
        LayerPool.Request r =
                new LayerPool.Request(layers, Set.of("b_aas", "a_invasion"), 40, 0, Set.of(), List.of(), 2, 3);
        assertEquals(Set.of("b_aas", "a_invasion"), new HashSet<>(ids(LayerPool.candidates(r, new Random(5)))));
    }

    @Test
    void varietyPrefersDifferentModes() {
        // 3 слоя AAS на разных картах и 1 RAAS: RAAS почти всегда среди вариантов
        List<Layer> l = List.of(
                layer("p_aas", "p", "aas"),
                layer("q_aas", "q", "aas"),
                layer("r_aas", "r", "aas"),
                layer("p_raas", "p", "raas"));
        int withRaas = 0;
        for (int seed = 0; seed < 500; seed++) {
            LayerPool.Request r = new LayerPool.Request(l, Set.of(), 40, 0, Set.of(), List.of(), 0, 2);
            if (ids(LayerPool.candidates(r, new Random(seed))).contains("p_raas")) withRaas++;
        }
        assertTrue(withRaas > 380, "RAAS в " + withRaas + " из 500");
    }

    @Test
    void historyIsNewestFirstWithoutDuplicatesAndBounded() {
        List<String> h = List.of();
        for (int i = 0; i < 15; i++) h = LayerPool.remember(h, "l" + i);
        assertEquals(LayerPool.HISTORY, h.size());
        assertEquals("l14", h.get(0));
        h = LayerPool.remember(h, "l10");
        assertEquals("l10", h.get(0));
        assertEquals(1, h.stream().filter("l10"::equals).count());
    }

    @Test
    void noLayersMeansNoCandidates() {
        assertTrue(LayerPool.candidates(req(List.of(), 10, 0, List.of(), Set.of()), new Random())
                .isEmpty());
        assertNull(LayerPool.next(req(List.of(), 10, 0, List.of(), Set.of()), new Random()));
    }

    @Test
    void togglePoolTreatsEmptyAsAll() {
        List<Layer> all = List.of(layer("a", "m", "aas"), layer("b", "m", "raas"), layer("c", "m", "invasion"));
        List<String> p = LayerPool.togglePool(List.of(), all, "b");
        assertEquals(List.of("a", "c"), p);
        assertFalse(LayerPool.inPool(p, "b"));
        p = LayerPool.togglePool(p, all, "a");
        assertEquals(List.of("c"), p);
        p = LayerPool.togglePool(p, all, "a");
        p = LayerPool.togglePool(p, all, "b");
        assertTrue(p.isEmpty()); // снова все
        assertTrue(LayerPool.inPool(p, "b"));
    }

    // ---------- Squad 10.3: карта — 2 раунда, фракция — 5 раундов ----------

    private static final List<Layer> MAPS = List.of(
            layer("m1_aas", "m1", "aas"),
            layer("m1_raas", "m1", "raas"),
            layer("m2_aas", "m2", "aas"),
            layer("m3_aas", "m3", "aas"),
            layer("m4_aas", "m4", "aas"),
            layer("m5_aas", "m5", "aas"));

    @Test
    void mapOfLastTwoRoundsNotOfferedWhenEnoughOptions() {
        // сыграли m1 (другой слой той же карты тоже нельзя) и до того m2
        for (int seed = 0; seed < 100; seed++) {
            List<Layer> c =
                    LayerPool.candidates(req(MAPS, 40, 0, List.of("m1_aas", "m2_aas"), Set.of()), new Random(seed));
            for (Layer l : c) {
                assertFalse(l.map().equals("m1") || l.map().equals("m2"), l.id());
            }
        }
    }

    @Test
    void mapRuleRelaxesOneRoundAtATime() {
        List<Layer> three =
                List.of(layer("m1_aas", "m1", "aas"), layer("m2_aas", "m2", "aas"), layer("m3_aas", "m3", "aas"));
        // 3 варианта нужны, свежая только m3 → запрет на 2 раунда ослаблен до 1: m1 (прошлый раунд) нельзя, m2 можно
        var r = new LayerPool.Request(three, Set.of(), 40, 0, Set.of(), List.of("m1_aas", "m2_aas"), 0, 2);
        List<Layer> fresh = LayerPool.avoidRecentMaps(three, r, 2);
        assertEquals(List.of("m2_aas", "m3_aas"), ids(fresh));
        // совсем не хватает — без запрета
        var r1 = new LayerPool.Request(three, Set.of(), 40, 0, Set.of(), List.of("m1_aas"), 0, 3);
        assertEquals(3, LayerPool.avoidRecentMaps(three, r1, 3).size());
    }

    @Test
    void forgottenLayerInHistoryDoesNotBlockMaps() {
        var r = new LayerPool.Request(MAPS, Set.of(), 40, 0, Set.of(), List.of("gone_layer", "m1_aas"), 0, 3);
        List<Layer> fresh = LayerPool.avoidRecentMaps(MAPS, r, 3);
        assertFalse(ids(fresh).contains("m1_aas"));
        assertEquals(4, fresh.size()); // m2..m5
    }

    @Test
    void factionsOfLastFiveRoundsSkippedWhileEnough() {
        List<String> all = List.of(
                "usa", "russia", "nato", "ukraine", "pmc", "germany", "militia", "insurgency", "a", "b", "c", "d");
        List<String> recent = List.of("usa", "russia", "nato", "ukraine", "pmc", "germany");
        List<String> v = FactionRotation.forVote(all, recent);
        assertEquals(List.of("militia", "insurgency", "a", "b", "c", "d"), v);
    }

    @Test
    void factionRuleRelaxesOneRoundAtATime() {
        List<String> all = List.of("usa", "russia", "nato", "ukraine", "pmc", "germany", "militia", "insurgency");
        // последние 3 раунда: (usa, russia) новейший, (nato, ukraine), (pmc, germany) — для 6 вариантов запрет
        // ослабляется: забываются (pmc, germany), затем (nato, ukraine); остаются без usa/russia
        List<String> recent = List.of("usa", "russia", "nato", "ukraine", "pmc", "germany");
        List<String> v = FactionRotation.forVote(all, recent);
        assertEquals(List.of("nato", "ukraine", "pmc", "germany", "militia", "insurgency"), v);
        // фракций меньше шести — все, без запрета
        assertEquals(List.of("usa", "russia"), FactionRotation.forVote(List.of("usa", "russia"), List.of("usa")));
    }

    @Test
    void factionHistoryKeepsFiveRounds() {
        List<String> h = List.of();
        for (int i = 0; i < 7; i++) h = FactionRotation.remember(h, "b" + i, "r" + i);
        assertEquals(FactionRotation.HISTORY, h.size());
        assertEquals(List.of("b6", "r6"), h.subList(0, 2));
        LayerSettings s = LayerSettings.DEFAULT.playedFactions("USA", "Russia");
        assertEquals(List.of("usa", "russia"), s.factionHistory());
        // сохраняется и читается из pwp-layers.json
        assertEquals(s, LayerSettings.fromJson(s.toJson(), new java.util.ArrayList<>()));
    }
}
