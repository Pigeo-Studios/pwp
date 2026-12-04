package com.pwp.coreclient.ui;

import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.ui.layout.Rect;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Баннер события «как Squad» (свод UI_DESIGN_SYSTEM разделы 5–6: исход матча, захват, начало боя): полоса цвета события
 * на всю ширину экрана высотой 60–120, к краям гаснет; по центру — событие (роль {@link UIType.Role#EVENT}, если
 * влезает, иначе {@code TITLE}) и одна строка пояснения. Ни рамок, ни значков.
 */
@OnlyIn(Dist.CLIENT)
public final class UIBanner {
    private UIBanner() {}

    /** Высота полосы для экрана высоты {@code screenH}: 12 % высоты в пределах 60–120. */
    public static int height(int screenH) {
        return Math.max(Styles.Banner.H_MIN, Math.min(Styles.Banner.H_MAX, screenH * 12 / 100));
    }

    /**
     * Нарисовать баннер с верхним краем {@code y} на всю ширину {@code screenW}. {@code color} — цвет события
     * ({@code Meaning}/акцент), {@code sub} — пояснение или null. Возвращает высоту.
     */
    public static int draw(
            GuiGraphics g,
            Font font,
            int screenW,
            int screenH,
            int y,
            Component event,
            Component sub,
            int color,
            float a) {
        if (a <= 0F) return 0;
        int h = height(screenH);
        int band = Colors.withAlpha(color, Styles.Banner.BAND_ALPHA);
        int half = screenW / 2;
        UIDraw.gradientH(g, Rect.of(0, y, half, h), UIDraw.fade(Colors.withAlpha(color, 0), a), UIDraw.fade(band, a));
        UIDraw.gradientH(
                g,
                Rect.of(half, y, screenW - half, h),
                UIDraw.fade(band, a),
                UIDraw.fade(Colors.withAlpha(color, 0), a));
        UIType.Role role = UIType.width(font, event, UIType.Role.EVENT, screenH) <= screenW - 2 * Spacing.LG
                ? UIType.Role.EVENT
                : UIType.Role.TITLE;
        int eh = UIType.lineHeight(font, role, screenH);
        int block = eh + (sub == null ? 0 : Spacing.XS + font.lineHeight);
        int ty = y + (h - block) / 2;
        int ew = UIType.width(font, event, role, screenH);
        UIType.drawOnWorld(g, font, event, role, (screenW - ew) / 2, ty, screenH, Styles.Banner.TEXT, a);
        if (sub != null) {
            Component s = UIDraw.ellipsize(font, sub, screenW - 2 * Spacing.LG);
            UIDraw.text(
                    g,
                    font,
                    s,
                    (screenW - font.width(s)) / 2,
                    ty + eh + Spacing.XS,
                    UIDraw.fade(Styles.Banner.SUB, a),
                    true);
        }
        return h;
    }
}
