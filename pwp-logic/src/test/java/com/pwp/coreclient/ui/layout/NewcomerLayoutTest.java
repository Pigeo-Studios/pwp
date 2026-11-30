package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.coreclient.ui.UIMath;
import java.util.List;
import java.util.function.ToIntFunction;
import org.junit.jupiter.api.Test;

/**
 * Раскладка экранов пути новичка (этап 5 беты) расчётом при GUI 2, 3, 4 для окна 1600×1000 (GUI-ширина 800/533/400):
 * кнопки диалога в рамке окна, причина недоступности роли с подсказкой — переносом, без троеточия.
 */
class NewcomerLayoutTest {
    /** GUI-размеры окна 1600×1000 при GUI 2, 3, 4. */
    private static final int[][] GUI = {{800, 500}, {533, 333}, {400, 250}};

    // значения PWPTheme.Spacing (pwp-core): BUTTON_WIDTH, SM, PANEL_PADDING
    private static final int BUTTON_W = 120;
    private static final int GAP = 8;
    private static final int PADDING = 12;

    /** Ширина строки шрифтом Minecraft: ~6 px на символ (кириллица и латиница в среднем). */
    private static final ToIntFunction<String> MC_WIDTH = s -> s.length() * 6;

    @Test
    void modalButtonsStayInsideFrame() {
        for (int[] gui : GUI) {
            // ширина окна UIModal.show: 60% меньшей стороны в [200, 360]
            int w = UIMath.scaled(gui[0], gui[1], 0.6F, 200, 360);
            int avail = w - 2 * PADDING;
            for (int n = 1; n <= 3; n++) {
                int bw = UIMath.shareWidth(avail, n, BUTTON_W, GAP);
                int total = n * bw + (n - 1) * GAP;
                assertTrue(total <= avail, "GUI " + gui[0] + ": " + n + " кнопок " + total + " > " + avail);
                // диалоги PWP — две кнопки («Отмена» + действие): не уже 60 px
                if (n <= 2) assertTrue(bw >= 60, "кнопка слишком узкая для «Отмена» при GUI " + gui[0]);
            }
        }
        // при GUI 2 кнопки прежней ширины
        assertEquals(BUTTON_W, UIMath.shareWidth(300 - 2 * PADDING, 2, BUTTON_W, GAP));
        assertEquals(0, UIMath.shareWidth(100, 0, BUTTON_W, GAP));
    }

    @Test
    void roleReasonWithHintWrapsWithoutEllipsis() {
        // самая длинная причина с подсказкой (ru) в подписи роли; колонка ролей под текст ~110 px при GUI 4,
        // ~160 при GUI 3, ~220 при GUI 2. RoleGrid.MAX_SUB_LINES = 5: при любом GUI — целиком, без «…»
        String reason = "нужно 4 игроков в отряде — позовите друга или вступите в отряд побольше";
        for (int width : new int[] {110, 160, 220}) {
            List<String> lines = TextFit.wrap(reason, width, 5, MC_WIDTH);
            for (String l : lines) assertFalse(l.endsWith(TextFit.ELLIPSIS), width + ": " + l);
            assertTrue(lines.size() <= 5);
        }
    }
}
