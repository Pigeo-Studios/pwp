package com.pwp.coreclient.ui;

import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.ui.layout.Rect;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Ячейка роли / значка «как Squad» (свод UI_DESIGN_SYSTEM раздел 6, сетка ролей деплоя «ROLE SELECT»): квадрат 22 × 22,
 * зазор 5, значок 16 по центру. Выбор — жёлтая заливка и тёмный значок; лимит/недоступно — красная подложка; наведение —
 * светлее. Подпись под значком — только лимит {@code N/M} (в правом нижнем углу, мелко не делаем — шрифт ×1).
 *
 * <p>Только рисование ({@link #paint}): сетку и клики держит экран (например, {@code RoleGrid}).
 */
@OnlyIn(Dist.CLIENT)
public final class UIIconCell {
    private UIIconCell() {}

    /** Состояние ячейки. */
    public enum State {
        NORMAL,
        SELECTED,
        LIMIT,
        DISABLED
    }

    /**
     * Нарисовать ячейку в {@code r} (обычно {@link Styles.Cell#SIZE}²). {@code hover} 0..1, {@code count} — «N/M» или
     * null (рисуется под ячейкой, по её правому краю).
     */
    public static void paint(
            GuiGraphics g, Font font, Rect r, UIIcon icon, State state, float hover, Component count, float a) {
        if (r.w() <= 0 || r.h() <= 0 || a <= 0F) return;
        int bg =
                switch (state) {
                    case SELECTED -> Styles.Cell.SELECTED_BG;
                    case LIMIT, DISABLED -> Styles.Cell.LIMIT_BG;
                    default -> Styles.Cell.BG;
                };
        UIDraw.rect(g, r, UIDraw.fade(bg, a));
        if (state == State.NORMAL && hover > 0.01F) UIDraw.rect(g, r, UIDraw.fade(Styles.Cell.BG_HOVER, a * hover));
        if (icon != null) {
            int is = Math.min(Styles.Row.ICON, Math.min(r.w(), r.h()));
            int c =
                    switch (state) {
                        case SELECTED -> Styles.Cell.SELECTED_ICON;
                        case DISABLED -> Styles.Cell.ICON_DISABLED;
                        default -> Styles.Cell.ICON;
                    };
            UIDraw.icon(g, icon, r.x() + (r.w() - is) / 2, r.y() + (r.h() - is) / 2, is, UIDraw.fade(c, a));
        }
        if (count != null) {
            int cw = font.width(count);
            UIDraw.text(g, font, count, r.right() - cw, r.bottom() + 1, UIDraw.fade(Styles.Cell.COUNT, a), false);
        }
    }
}
