package com.pigeostudios.pwp.warfare.client.gui.map;

import com.pigeostudios.pwp.warfare.client.gui.ui.WDraw;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.layout.Rect;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * HUD тактической карты поверх всех слоёв: рамка со скобами, плашка «квадрат под курсором ·
 * зум», шкала масштаба (круглая длина под текущий зум) и роза «С» в правом верхнем углу.
 */
@OnlyIn(Dist.CLIENT)
public final class MapHud {
    private MapHud() {}

    /** Круглые длины шкалы масштаба, м. */
    private static final int[] SCALE_STEPS = {25, 50, 100, 200, 300, 500, 1000, 2000, 5000};

    public static void frame(GuiGraphics g, MapView v) {
        Rect a = v.area();
        UIDraw.outline(g, a.outset(1), PWPTheme.Styles.Glass.BORDER);
        UIDraw.frame(g, a.outset(1), PWPTheme.Styles.Glass.FRAME_TINT);
        // лёгкая внутренняя виньетка по краям карты (читаемость подписей)
        int band = Math.min(WTheme.MAP_INNER_SHADE, Math.min(a.w(), a.h()) / 6);
        int shade = WTheme.MAP_INNER_SHADE_COLOR;
        int clear = Colors.withAlpha(shade, 0);
        UIDraw.gradientV(g, a.top(band), shade, clear);
        UIDraw.gradientV(g, a.bottomStrip(band), clear, shade);
    }

    /** Запретить подписям карты зоны плашек (координаты/зум, шкала масштаба, роза) — до {@code place}. */
    public static void blockHud(com.pigeostudios.pwp.warfare.map.LabelPlacer labels, Font font, MapView v) {
        Rect a = v.area();
        int lh = font.lineHeight + Spacing.XS;
        // буквы и цифры сетки (MapLayers.labels): полоса сверху и колонка слева — подписи их обходят
        int gridH = Spacing.XXS + font.lineHeight + Spacing.XXS;
        labels.block(a.x(), a.y(), a.w(), gridH);
        labels.block(a.x(), a.y(), Spacing.XXS + font.width("00") + 2 * Spacing.XS, a.h());
        // координаты/зум: вторая строка сверху слева, до половины ширины
        labels.block(a.x() + Spacing.XS + WTheme.MAP_LABEL_COL_W, a.y() + Spacing.XS + lh, a.w() / 2, lh);
        // шкала масштаба внизу слева
        int sh = font.lineHeight + 2 * Spacing.XS + WTheme.BAR_H + Spacing.SM;
        labels.block(a.x(), a.bottom() - sh, WTheme.MAP_SCALE_MAX_PX + 2 * Spacing.SM, sh);
        // роза в правом верхнем углу
        int s = Spacing.ICON_SIZE;
        labels.block(
                a.right() - s - Spacing.SM - Spacing.XXS,
                a.y() + Spacing.SM + font.lineHeight + Spacing.XS - Spacing.XXS,
                s + 2 * Spacing.XXS,
                s + font.lineHeight + 2 * Spacing.XXS);
    }

    /** Плашка координат: квадрат под курсором и (на широкой карте) зум; курсор не над картой — не рисуется. */
    public static void readout(GuiGraphics g, Font font, MapView v, int mx, int my) {
        Rect a = v.area();
        // только под курсором: без него «-- Зум 22.6» висела поверх значка игрока на малой карте меню K (GUI 3–4)
        if (!a.contains(mx, my)) return;
        // курсор над картой, но вне карты матча (поля за краем зоны) — квадрата нет: раньше колонка «?» («?3 Зум 3.0»)
        boolean inGrid = MapView.inGrid(v.worldX(mx), v.worldZ(my));
        boolean wide = a.w() >= WTheme.MAP_SCALE_MAX_PX * 3;
        if (!inGrid && !wide) return;
        String kp = inGrid ? MapView.kp(v.worldX(mx), v.worldZ(my)) : "";
        Component t = Component.literal(kp);
        // зум — только на широкой карте: на малой плашка короче и не закрывает метки
        if (wide)
            t = Component.literal(inGrid ? kp + "  " : "")
                    .append(Component.translatable("gui.pwpwarfare.map.zoom", String.format("%.1f", v.bpp())));
        int lh = font.lineHeight + Spacing.XS;
        int w = font.width(t) + WTheme.ICON_SMALL + 3 * Spacing.XS;
        Rect r = Rect.of(
                a.x() + Spacing.XS + WTheme.MAP_LABEL_COL_W, a.y() + Spacing.XS + lh, Math.min(w, a.w() / 2), lh);
        UIDraw.rect(g, r, WTheme.MAP_LABEL_BG);
        UIDraw.outline(g, r, WTheme.MAP_LABEL_BORDER);
        WDraw.icon(
                g,
                WarfareIcon.TARGET,
                r.x() + Spacing.XS,
                r.centerY() - WTheme.ICON_SMALL / 2,
                WTheme.ICON_SMALL,
                Colors.ACCENT);
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, t, r.w() - WTheme.ICON_SMALL - 2 * Spacing.XS),
                r.x() + 2 * Spacing.XS + WTheme.ICON_SMALL,
                r.y() + 3,
                WTheme.MAP_LABEL_TEXT,
                false);
    }

    /** Шкала масштаба внизу слева: длина — круглое число метров, ~[MIN..MAX] px. */
    public static void scaleBar(GuiGraphics g, Font font, MapView v) {
        Rect a = v.area();
        int meters = SCALE_STEPS[0];
        for (int s : SCALE_STEPS) {
            if (s / v.bpp() <= WTheme.MAP_SCALE_MAX_PX) meters = s;
        }
        int px = (int) Math.round(meters / v.bpp());
        if (px < WTheme.MAP_SCALE_MIN_PX || px > a.w() / 2) return;
        int x = a.x() + Spacing.SM;
        int y = a.bottom() - Spacing.SM - WTheme.BAR_H;
        Component t = Component.translatable("gui.pwpwarfare.map.scale", meters);
        Rect bg = Rect.of(
                x - Spacing.XS,
                y - font.lineHeight - Spacing.XS,
                Math.max(px, font.width(t)) + 2 * Spacing.XS,
                font.lineHeight + Spacing.XS + WTheme.BAR_H + Spacing.XS);
        UIDraw.rect(g, bg, WTheme.MAP_LABEL_BG);
        // полосатая шкала: половины разного цвета
        UIDraw.rect(g, Rect.of(x, y, px / 2, WTheme.BAR_H), WTheme.MAP_LABEL_TEXT);
        UIDraw.rect(g, Rect.of(x + px / 2, y, px - px / 2, WTheme.BAR_H), Colors.ACCENT);
        UIDraw.vline(g, x, y - Spacing.XXS, y + WTheme.BAR_H, WTheme.MAP_LABEL_TEXT);
        UIDraw.vline(g, x + px - 1, y - Spacing.XXS, y + WTheme.BAR_H, WTheme.MAP_LABEL_TEXT);
        UIDraw.text(g, font, t, x, y - font.lineHeight - 1, WTheme.MAP_LABEL_TEXT, true);
    }

    /** Роза «С» (север = −Z) в правом верхнем углу. */
    public static void compass(GuiGraphics g, Font font, MapView v) {
        Rect a = v.area();
        int s = Spacing.ICON_SIZE;
        int x = a.right() - s - Spacing.SM;
        int y = a.y() + Spacing.SM + font.lineHeight + Spacing.XS;
        Rect bg = Rect.of(x - Spacing.XXS, y - Spacing.XXS, s + 2 * Spacing.XXS, s + font.lineHeight + 2 * Spacing.XXS);
        UIDraw.rect(g, bg, WTheme.MAP_LABEL_BG);
        UIDraw.outline(g, bg, WTheme.MAP_LABEL_BORDER);
        WDraw.icon(g, WarfareIcon.COMPASS, x, y, s, WTheme.MAP_LABEL_TEXT);
        Component n = Component.translatable("gui.pwpwarfare.map.north");
        UIDraw.text(g, font, n, x + (s - font.width(n)) / 2, y + s + 1, Colors.ACCENT, true);
    }
}
