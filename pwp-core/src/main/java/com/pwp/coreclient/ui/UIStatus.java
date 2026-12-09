package com.pwp.coreclient.ui;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * Статус человека и счётчик «новое» — одним видом во всех списках (друзья, пати, клан, обращения, рейка разделов).
 * Статус различается ФОРМОЙ, не только цветом (дальтонизм): в лобби — залитый круг, в бою — кольцо с точкой,
 * не в сети — пустое кольцо. Рисовать статусы и счётчики только отсюда (docs/DESIGN_SYSTEM_PLAN.md §3.3).
 */
public final class UIStatus {
    private UIStatus() {}

    public enum Kind {
        /** В лобби или на сайте — можно звать. */
        ONLINE,
        /** В бою — занят, но в сети. */
        BUSY,
        OFFLINE
    }

    /** Размер точки статуса, GUI-px. */
    public static final int DOT = 6;

    /** Точка статуса с левым верхним углом в (x, y). */
    public static void dot(GuiGraphics g, Kind kind, int x, int y) {
        switch (kind) {
            case ONLINE -> UIDraw.box(g, x, y, DOT, DOT, DOT / 2, Colors.SUCCESS_LIGHT, 0);
            case BUSY -> {
                UIDraw.box(g, x, y, DOT, DOT, DOT / 2, 0, Colors.ACCENT);
                UIDraw.box(g, x + 2, y + 2, DOT - 4, DOT - 4, 1, Colors.ACCENT, 0);
            }
            default -> UIDraw.box(g, x, y, DOT, DOT, DOT / 2, 0, PWPTheme.Text.CAPTION);
        }
    }

    /** Текст счётчика: 0 — нет счётчика (null), больше 99 — «99+». */
    public static String countText(int count) {
        if (count <= 0) return null;
        return count > 99 ? "99+" : String.valueOf(count);
    }

    /** Ширина счётчика (0 — счётчика нет): под неё резервируют место, чтобы подпись не наезжала. */
    public static int badgeWidth(Font font, int count) {
        String t = countText(count);
        return t == null ? 0 : font.width(t) + 6;
    }

    /**
     * Счётчик «новое/ждёт ответа» — плашка акцента с тёмным числом, правым краем в {@code right}, по центру строки
     * высотой {@code rowH} от {@code y}. Возвращает его ширину (0 — не нарисован).
     */
    public static int badge(GuiGraphics g, Font font, int count, int right, int y, int rowH) {
        String t = countText(count);
        if (t == null) return 0;
        int w = font.width(t) + 6;
        int h = font.lineHeight + 2;
        int by = y + (rowH - h) / 2;
        UIDraw.box(g, right - w, by, w, h, 2, Colors.ACCENT, 0);
        g.drawString(font, Component.literal(t), right - w + 3, by + 2, PWPTheme.Styles.Button.ACCENT_TEXT, false);
        return w;
    }
}
