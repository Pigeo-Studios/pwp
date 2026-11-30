package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SmallModeRulesTest {
    @Test
    void waitingCappedInSmallModes() {
        assertEquals(90, SmallModeRules.waitingSeconds("micro", 300));
        assertEquals(90, SmallModeRules.waitingSeconds("warmup", 300));
        assertEquals(60, SmallModeRules.waitingSeconds("micro", 60), "короче — как настроено");
        assertEquals(300, SmallModeRules.waitingSeconds("aas", 300));
        assertEquals(300, SmallModeRules.waitingSeconds("invasion", 300));
        assertEquals(0, SmallModeRules.waitingSeconds("micro", -5));
    }

    @Test
    void fobWithoutTruckWhereNoLogistics() {
        assertFalse(SmallModeRules.fobNeedsLogistics("micro", true));
        assertFalse(SmallModeRules.fobNeedsLogistics("skirmish", true));
        assertTrue(SmallModeRules.fobNeedsLogistics("aas", true));
        assertTrue(SmallModeRules.fobNeedsLogistics("raas", true));
        assertFalse(SmallModeRules.fobNeedsLogistics("aas", false), "правило выключено в конфиге");
        assertEquals(SmallModeRules.NO_LOGISTICS_FOB_SUPPLY, SmallModeRules.fobStartSupply("micro"));
        assertEquals(0, SmallModeRules.fobStartSupply("aas"), "в AAS запас везёт логистика, как в Squad");
    }

    @Test
    void shorterDistancesOnSmallArea() {
        assertEquals(50, SmallModeRules.minRallyPointDistance("micro", 150));
        assertEquals(150, SmallModeRules.minRallyPointDistance("aas", 150));
        assertEquals(30, SmallModeRules.minRallyPointDistance("micro", 30), "меньше настроенного не поднимаем");
        assertEquals(100, SmallModeRules.minHubDistance("micro", 150));
        assertEquals(150, SmallModeRules.minHubDistance("aas", 150));
        // участок «Микро»: соседние точки в ~240 блоках — между ними есть место для ралли
        assertTrue(240 / 2 > SmallModeRules.minRallyPointDistance("micro", 150));
    }
}
