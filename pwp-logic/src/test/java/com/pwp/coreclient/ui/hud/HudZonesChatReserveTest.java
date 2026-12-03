package com.pwp.coreclient.ui.hud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Чат над чужим блоком низ-лево (места в технике SBW) — живая игра 02.12. */
class HudZonesChatReserveTest {
    @Test
    void chatStaysAboveVehicleSeatList() {
        HudZones z = HudZones.layout(800, 450, 1F);
        int vanilla = 450 - 40;
        int reserve = 64;
        int chat = z.chatBottom(vanilla, reserve);
        assertTrue(chat <= 450 - reserve, "низ чата " + chat + " заходит на список мест");
        assertTrue(chat <= z.chatBottom(vanilla), "не ниже обычного правила");
    }

    @Test
    void noReserveIsOldRule() {
        HudZones z = HudZones.layout(800, 450, 1F);
        assertEquals(z.chatBottom(410), z.chatBottom(410, 0));
        assertEquals(100, z.chatBottom(100, 64), "поднятый выше чат не трогаем");
    }
}
