package com.pwp.api.cosmetics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CaseAdminRulesTest {
    static final List<CaseOdds.Entry> ITEMS = List.of(
            new CaseOdds.Entry("a", CaseGrade.CONSUMER, 100), new CaseOdds.Entry("b", CaseGrade.EXTRAORDINARY, 100));

    @Test
    void validate() {
        assertNull(CaseAdminRules.validate("knife_case_1", "Ножевой", 400, ITEMS));
        assertEquals("pwp_cosmetics.case.error.id", CaseAdminRules.validate("Кейс 1", "x", 400, ITEMS));
        assertEquals("pwp_cosmetics.case.error.name", CaseAdminRules.validate("case_2", "  ", 400, ITEMS));
        assertEquals("pwp_cosmetics.case.error.name", CaseAdminRules.validate("case_2", "x".repeat(65), 400, ITEMS));
        assertEquals("pwp_cosmetics.case.error.price", CaseAdminRules.validate("case_2", "x", 0, ITEMS));
        assertEquals("pwp_cosmetics.case.error.price", CaseAdminRules.validate("case_2", "x", 100_001, ITEMS));
        assertEquals("pwp_cosmetics.case.error.empty", CaseAdminRules.validate("case_2", "x", 400, List.of()));
    }

    @Test
    void helpers() {
        assertEquals("case_2", CaseAdminRules.newId(Set.of("knife_case_1")));
        assertEquals("case_3", CaseAdminRules.newId(Set.of("case_2")));
        assertEquals(CaseGrade.INDUSTRIAL, CaseAdminRules.nextGrade(CaseGrade.CONSUMER));
        assertEquals(CaseGrade.CONSUMER, CaseAdminRules.nextGrade(CaseGrade.EXTRAORDINARY));
        assertEquals(CaseGrade.CONSUMER, CaseAdminRules.nextGrade(null));
        assertEquals(150, CaseAdminRules.stepWeight(100, 1));
        assertEquals(50, CaseAdminRules.stepWeight(100, -1));
        assertEquals(1, CaseAdminRules.stepWeight(50, -1));
        assertEquals(50, CaseAdminRules.stepWeight(1, 1));
        assertEquals(CaseOdds.MAX_ITEM_WEIGHT, CaseAdminRules.stepWeight(CaseOdds.MAX_ITEM_WEIGHT, 1));
        // ширпотреб 20 × 0,95… + ★ 5000 × 0,0476… (две ступени) — честный процент от цены
        int pct = CaseAdminRules.salvagePercent(ITEMS, 400);
        assertEquals(Math.round(CaseOdds.expectedSalvage(ITEMS) * 100 / 400), pct);
        assertEquals(0, CaseAdminRules.salvagePercent(ITEMS, 0));
    }
}
