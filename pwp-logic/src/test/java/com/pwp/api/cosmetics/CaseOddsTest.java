package com.pwp.api.cosmetics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

class CaseOddsTest {
    /** Полный ножевой кейс: в каждой ступени по 2–3 предмета. */
    static List<CaseOdds.Entry> knifeCase() {
        List<CaseOdds.Entry> l = new ArrayList<>();
        int n = 0;
        for (CaseGrade g : CaseGrade.values()) {
            int count = g == CaseGrade.EXTRAORDINARY ? 3 : 2;
            for (int i = 0; i < count; i++) l.add(new CaseOdds.Entry("s" + (n++), g, 100));
        }
        return l;
    }

    @Test
    void gradeWeightsSumToTotalAndGoUpInValue() {
        int sum = 0;
        for (CaseGrade g : CaseGrade.values()) sum += g.weight;
        assertEquals(CaseGrade.TOTAL_WEIGHT, sum);
        for (int i = 1; i < CaseGrade.values().length; i++) {
            CaseGrade lo = CaseGrade.values()[i - 1], hi = CaseGrade.values()[i];
            assertTrue(hi.weight < lo.weight, "реже " + hi);
            assertTrue(hi.salvage > lo.salvage, "дороже " + hi);
        }
    }

    @Test
    void fullCaseShowsTablePercents() {
        List<CaseOdds.Entry> c = knifeCase();
        assertEquals(0.50, CaseOdds.gradeChance(c, CaseGrade.CONSUMER), 1e-9);
        assertEquals(0.0025, CaseOdds.gradeChance(c, CaseGrade.EXTRAORDINARY), 1e-9);
        double sum = 0;
        for (CaseOdds.Chance ch : CaseOdds.chances(c)) sum += ch.p();
        assertEquals(1.0, sum, 1e-9);
        // ★ делится на три ножа поровну
        for (CaseOdds.Chance ch : CaseOdds.chances(c))
            if (ch.entry().grade() == CaseGrade.EXTRAORDINARY) assertEquals(0.0025 / 3, ch.p(), 1e-12);
    }

    @Test
    void missingGradeShareSpreadsProportionally() {
        List<CaseOdds.Entry> c = List.of(
                new CaseOdds.Entry("a", CaseGrade.CONSUMER, 100), new CaseOdds.Entry("b", CaseGrade.MILSPEC, 100));
        // 5000 : 1500 → 0.769 : 0.231
        assertEquals(5000.0 / 6500, CaseOdds.gradeChance(c, CaseGrade.CONSUMER), 1e-9);
        assertEquals(0, CaseOdds.gradeChance(c, CaseGrade.COVERT), 1e-12);
    }

    @Test
    void itemWeightSplitsInsideGrade() {
        List<CaseOdds.Entry> c = List.of(
                new CaseOdds.Entry("a", CaseGrade.CONSUMER, 300), new CaseOdds.Entry("b", CaseGrade.CONSUMER, 100));
        assertEquals(0.75, CaseOdds.chances(c).get(0).p(), 1e-9);
        assertEquals("a", CaseOdds.pick(c, 0.0).skinId());
        assertEquals("a", CaseOdds.pick(c, 0.7499).skinId());
        assertEquals("b", CaseOdds.pick(c, 0.7501).skinId());
        assertEquals("b", CaseOdds.pick(c, 1.0).skinId(), "край не вылетает за ступень");
    }

    @Test
    void pickMatchesChancesOverManyRolls() {
        List<CaseOdds.Entry> c = knifeCase();
        Map<CaseGrade, Integer> hits = new EnumMap<>(CaseGrade.class);
        Random r = new Random(42);
        int n = 2_000_000;
        for (int i = 0; i < n; i++) hits.merge(CaseOdds.pick(c, r.nextDouble()).grade(), 1, Integer::sum);
        for (CaseGrade g : CaseGrade.values()) {
            double expected = (double) g.weight / CaseGrade.TOTAL_WEIGHT;
            double got = hits.getOrDefault(g, 0) / (double) n;
            assertEquals(expected, got, Math.max(0.0005, expected * 0.05), g.name());
        }
    }

    @Test
    void pickCoversEveryGradeSegmentExactly() {
        List<CaseOdds.Entry> c = knifeCase();
        // границы ступеней: 0.5, 0.75, 0.9, 0.965, 0.99, 0.9975
        assertEquals(CaseGrade.CONSUMER, CaseOdds.pick(c, 0.4999).grade());
        assertEquals(CaseGrade.INDUSTRIAL, CaseOdds.pick(c, 0.5).grade());
        assertEquals(CaseGrade.COVERT, CaseOdds.pick(c, 0.997).grade());
        assertEquals(CaseGrade.EXTRAORDINARY, CaseOdds.pick(c, 0.99751).grade());
        Map<String, Integer> stars = new HashMap<>();
        for (double u = 0.99751; u < 1.0; u += 0.00001)
            stars.merge(CaseOdds.pick(c, u).skinId(), 1, Integer::sum);
        assertEquals(3, stars.size(), "все три ножа достижимы");
    }

    @Test
    void emptyOrBrokenCase() {
        assertNull(CaseOdds.pick(List.of(), 0.5));
        assertNull(CaseOdds.pick(null, 0.5));
        assertTrue(CaseOdds.chances(List.of(new CaseOdds.Entry("x", null, 100))).isEmpty());
        assertEquals("pwp_cosmetics.case.error.empty", CaseOdds.validate(List.of()));
        assertEquals(
                "pwp_cosmetics.case.error.duplicate",
                CaseOdds.validate(List.of(
                        new CaseOdds.Entry("a", CaseGrade.CONSUMER, 1), new CaseOdds.Entry("a", CaseGrade.COVERT, 1))));
        assertEquals(
                "pwp_cosmetics.case.error.weight",
                CaseOdds.validate(List.of(new CaseOdds.Entry("a", CaseGrade.CONSUMER, 0))));
        assertEquals("pwp_cosmetics.case.error.grade", CaseOdds.validate(List.of(new CaseOdds.Entry("a", null, 1))));
        assertNull(CaseOdds.validate(knifeCase()));
    }

    @Test
    void caseIsCoinSinkSalvageAroundFifthOfPrice() {
        double ev = CaseOdds.expectedSalvage(knifeCase());
        assertEquals(81.25, ev, 1e-9);
        // при цене кейса от 400 распыление возвращает ≤ 25 %
        assertTrue(ev <= 400 * 0.25);
    }

    @Test
    void gradeParsingTradeUpAndAnnounce() {
        assertEquals(CaseGrade.MILSPEC, CaseGrade.of(" milspec "));
        assertNull(CaseGrade.of("RARE"), "старая редкость — не ступень кейса");
        assertNull(CaseGrade.of(null));
        assertEquals(CaseGrade.INDUSTRIAL, CaseGrade.CONSUMER.tradeUpTarget());
        assertEquals(CaseGrade.COVERT, CaseGrade.CLASSIFIED.tradeUpTarget());
        assertNull(CaseGrade.COVERT.tradeUpTarget(), "★ — только из кейса");
        assertNull(CaseGrade.EXTRAORDINARY.tradeUpTarget());
        assertFalse(CaseGrade.RESTRICTED.announced());
        assertTrue(CaseGrade.CLASSIFIED.announced());
        assertTrue(CaseGrade.EXTRAORDINARY.star());
        assertEquals("pwp_cosmetics.grade.extraordinary", CaseGrade.EXTRAORDINARY.langKey());
        assertNotNull(CaseGrade.valueOf("CONSUMER"));
    }
}
