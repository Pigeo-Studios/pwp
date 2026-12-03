package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ToastSlotTest {
    private static final int W = 800, H = 450, M = 12;
    /** Экран K: карта по центру, «Роли» справа, отряды слева. */
    private static final Rect MAP = Rect.of(180, 40, 360, 290);

    private static final Rect ROLES = Rect.of(550, 40, 238, 180);
    private static final Rect SQUADS = Rect.of(12, 40, 160, 380);

    private static boolean inScreen(Rect r) {
        return r.x() >= M && r.y() >= M && r.right() <= W - M && r.bottom() <= H - M;
    }

    @Test
    void toastStaysInSlotAndAvoidsColumns() {
        Rect r = ToastSlot.place(220, 22, MAP.y(), MAP, W, H, M, List.of(ROLES, SQUADS));
        assertNotNull(r);
        assertFalse(r.intersects(ROLES), "тост на «Ролях»");
        assertFalse(r.intersects(SQUADS));
        assertTrue(inScreen(r));
        assertTrue(LayoutAudit.contains(MAP, r));
        assertEquals(MAP.centerX(), r.centerX(), 1);
    }

    @Test
    void protectedAreaInsideSlotPushesDown() {
        Rect mapLabel = Rect.of(180, 40, 360, 16); // строка-подсказка карты наверху
        Rect r = ToastSlot.place(220, 22, MAP.y(), MAP, W, H, M, List.of(mapLabel));
        assertNotNull(r);
        assertFalse(r.intersects(mapLabel));
        assertEquals(mapLabel.bottom() + ToastSlot.GAP, r.y());
    }

    @Test
    void widerThanSlotShrinks() {
        Rect r = ToastSlot.place(500, 22, MAP.y(), MAP, W, H, M, List.of());
        assertEquals(MAP.w(), r.w());
    }

    @Test
    void noRoomIsNull() {
        Rect tiny = Rect.of(180, 40, 360, 20);
        assertNull(ToastSlot.place(220, 22, 40, tiny, W, H, M, List.of()));
        assertNull(ToastSlot.place(220, 22, 40, null, W, H, M, List.of()));
        // стопка ниже низа области — не рисуется
        assertNull(ToastSlot.place(220, 22, MAP.bottom() - 10, MAP, W, H, M, List.of()));
    }
}
