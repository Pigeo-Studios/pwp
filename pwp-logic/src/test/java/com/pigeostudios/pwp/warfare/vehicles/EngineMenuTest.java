package com.pigeostudios.pwp.warfare.vehicles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pigeostudios.pwp.warfare.vehicles.EngineMenu.Item;
import org.junit.jupiter.api.Test;

class EngineMenuTest {
    @Test
    void sectionByRoleAndState() {
        assertEquals(Item.NONE, EngineMenu.of(false, false, EngineMenu.FCP_OFF, false), "снаружи — раздела нет");
        assertEquals(Item.NOT_DRIVER, EngineMenu.of(true, false, EngineMenu.FCP_OFF, false), "пассажир — с причиной");
        assertEquals(Item.AUTO, EngineMenu.of(true, true, EngineMenu.FCP_NONE, false), "не FCP — заводится сама");
        assertEquals(Item.START, EngineMenu.of(true, true, EngineMenu.FCP_OFF, false));
        assertEquals(Item.STARTING, EngineMenu.of(true, true, EngineMenu.FCP_OFF, true), "держим запуск за игрока");
        assertEquals(Item.STARTING, EngineMenu.of(true, true, EngineMenu.FCP_STARTING, false));
        assertEquals(Item.STOP, EngineMenu.of(true, true, EngineMenu.FCP_RUNNING, true), "работает — заглушить");
    }

    @Test
    void allowedActions() {
        assertTrue(EngineMenu.canStart(Item.START));
        assertTrue(EngineMenu.canStart(Item.STARTING), "повторное удержание");
        assertFalse(EngineMenu.canStart(Item.STOP));
        assertFalse(EngineMenu.canStart(Item.NOT_DRIVER));
        assertTrue(EngineMenu.canStop(Item.STOP));
        assertFalse(EngineMenu.canStop(Item.AUTO));
    }

    @Test
    void progressWaitsForFcp() {
        assertEquals(0F, EngineMenu.progress(EngineMenu.FCP_OFF, 0, 60));
        assertEquals(0.5F, EngineMenu.progress(EngineMenu.FCP_STARTING, 30, 60), 1e-4);
        assertEquals(0.97F, EngineMenu.progress(EngineMenu.FCP_STARTING, 600, 60), 1e-4, "без RUNNING не 100%");
        assertEquals(1F, EngineMenu.progress(EngineMenu.FCP_RUNNING, 10, 60));
        assertEquals(60, EngineMenu.startTicks(0));
        assertEquals(80, EngineMenu.startTicks(80));
    }
}
