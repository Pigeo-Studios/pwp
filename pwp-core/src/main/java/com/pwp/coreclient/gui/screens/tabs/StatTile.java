package com.pwp.coreclient.gui.screens.tabs;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.layout.Rect;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * Плитка «главной цифры» лобби (K/D, винрейт, матчи, наиграно): крупное значение (шрифт ×2, если влезает) и мелкая
 * подпись под ним. Профиль раньше был четырьмя карточками по ~10 чисел одного веса — глазу не за что зацепиться.
 */
final class StatTile {
    private StatTile() {}

    /** Высота плитки с крупным значением и подписью. */
    static int height(Font font) {
        return 2 * Spacing.XS + 2 * font.lineHeight + Spacing.XXS + font.lineHeight;
    }

    /** Плитка в {@code r}: стекло, акцентная полоса, значение по центру, подпись под ним; всё в пределах {@code r}. */
    static void render(
            GuiGraphics g, Font font, Rect r, Component value, Component caption, int valueColor, float fade) {
        if (r.w() <= 0 || r.h() <= 0 || fade <= 0F) return;
        UIDraw.glass(g, r, fade, false);
        UIDraw.accentBar(g, r.x(), r.y(), r.h(), Spacing.ACCENT_BAR, UIDraw.fade(Styles.Control.ACCENT_BAR, fade));
        Rect in = r.inset(Spacing.SM, Spacing.XS);
        int lh = font.lineHeight;
        // ×2 — только если значение и подпись целиком помещаются; иначе обычный размер, но без «…» у цифры
        int scale = font.width(value) * 2 <= in.w() && in.h() >= 3 * lh + Spacing.XXS ? 2 : 1;
        int blockH = lh * scale + Spacing.XXS + lh;
        int y = in.y() + Math.max(0, (in.h() - blockH) / 2);
        int vw = font.width(value) * scale;
        UIDraw.textScaled(
                g, font, value, in.centerX() - Math.min(vw, in.w()) / 2, y, scale, UIDraw.fade(valueColor, fade), true);
        Component cap = UIDraw.ellipsize(font, caption, in.w());
        UIDraw.text(
                g,
                font,
                cap,
                in.centerX() - font.width(cap) / 2,
                y + lh * scale + Spacing.XXS,
                UIDraw.fade(PWPTheme.Text.CAPTION, fade),
                false);
    }
}
