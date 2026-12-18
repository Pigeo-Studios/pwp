package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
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
    void prepTimeBySizeOfLayer() {
        // как в Squad: PrepTimeStandard / PrepTimeSmallScale — свои настройки
        assertEquals(300, SmallModeRules.waitingSeconds("aas", 300, 60));
        assertEquals(300, SmallModeRules.waitingSeconds("raas", 300, 60));
        assertEquals(60, SmallModeRules.waitingSeconds("micro", 300, 60));
        assertEquals(60, SmallModeRules.waitingSeconds("warmup", 300, 60));
        assertEquals(120, SmallModeRules.waitingSeconds("micro", 300, 120));
        // малый не ждёт дольше обычного (админ укоротил ожидание для проверки)
        assertEquals(30, SmallModeRules.waitingSeconds("micro", 30, 90));
        assertEquals(0, SmallModeRules.waitingSeconds("micro", 300, -1));
        assertEquals(0, SmallModeRules.waitingSeconds("aas", -1, 90));
        // старая форма — малый по умолчанию SMALL_WAITING_SECONDS
        assertEquals(
                SmallModeRules.waitingSeconds("micro", 300, SmallModeRules.SMALL_WAITING_SECONDS),
                SmallModeRules.waitingSeconds("micro", 300));
    }

    @Test
    void fobWithoutTruckOnlyWithoutLogistics() {
        // как в Squad: есть грузовик снабжения — радио у грузовика, ФОБ с нуля (в любом режиме, и в «Плацдарме»)
        assertTrue(SmallModeRules.fobNeedsLogistics(true, true));
        assertEquals(0, SmallModeRules.fobStartSupply(true), "запас везёт логистика");
        // логистики нет («Разминка», дивизия без снабжения) — радио без грузовика, ФОБ с запасом одного грузовика
        assertFalse(SmallModeRules.fobNeedsLogistics(true, false));
        assertEquals(SmallModeRules.NO_LOGISTICS_FOB_SUPPLY, SmallModeRules.fobStartSupply(false));
        assertFalse(SmallModeRules.fobNeedsLogistics(false, true), "правило выключено в конфиге");
    }

    @Test
    void logisticsIsSupplyPadOfTheTeam() {
        assertTrue(SmallModeRules.teamHasLogistics(List.of("MRAP", " supply ")));
        assertTrue(SmallModeRules.teamHasLogistics(Arrays.asList(null, "SUPPLY")));
        assertFalse(SmallModeRules.teamHasLogistics(List.of("TRANSPORT", "MRAP", "GROUND")));
        assertFalse(SmallModeRules.teamHasLogistics(List.of()), "площадок нет (Разминка)");
        assertFalse(SmallModeRules.teamHasLogistics(null));
    }

    @Test
    void shorterDistancesOnSmallArea() {
        assertEquals(50, SmallModeRules.minRallyPointDistance("micro", 150));
        assertEquals(150, SmallModeRules.minRallyPointDistance("aas", 150));
        assertEquals(30, SmallModeRules.minRallyPointDistance("micro", 30), "меньше настроенного не поднимаем");
        assertEquals(100, SmallModeRules.minHubDistance("micro", 150));
        assertEquals(150, SmallModeRules.minHubDistance("aas", 150));
        // участок «Плацдарм»: соседние точки в ~240 блоках — между ними есть место для ралли
        assertTrue(240 / 2 > SmallModeRules.minRallyPointDistance("micro", 150));
    }
}
