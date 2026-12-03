package com.pwp.coreclient.ui.hud;

import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Фишка с числом и подложка HUD-списка «как Squad» (свод UI_DESIGN_SYSTEM раздел 6; виджет ФОБа: красная фишка
 * патронов #EA553F, жёлтая стройки #F8D227). Координаты — текущие (обычно внутри {@link HudDraw#begin} в зоне
 * {@code HudZones}); без аллокаций в кадре (строка числа — от вызывающего).
 */
@OnlyIn(Dist.CLIENT)
public final class HudChip {
    private HudChip() {}

    /** Фишка 40 × 10: заливка цветом, число по центру тёмным (на жёлтой) или светлым (на красной). */
    public static void chip(GuiGraphics g, Font font, int x, int y, String value, int color, float a) {
        if (a <= 0F) return;
        int w = HudTheme.CHIP_W, h = HudTheme.CHIP_H;
        g.fill(x, y, x + w, y + h, com.pwp.coreclient.ui.UIDraw.fade(color, a));
        // тёмный текст на светлой заливке, светлый — на тёмной (яркость по формуле BT.601)
        int lum = (Colors.red(color) * 299 + Colors.green(color) * 587 + Colors.blue(color) * 114) / 1000;
        int tc = lum > 150 ? HudTheme.CHIP_TEXT_DARK : HudTheme.CHIP_TEXT_LIGHT;
        if (value == null) return;
        int tw = font.width(value);
        HudDraw.text(
                g,
                font,
                value,
                x + (w - tw) / 2,
                y + (h - font.lineHeight) / 2 + 1,
                com.pwp.coreclient.ui.UIDraw.fade(tc, a),
                false);
    }

    /** Подложка HUD-списка (чёрный 0,45) на {@code rows} строк по {@link HudTheme#LIST_ROW_H}. */
    public static void listBg(GuiGraphics g, int x, int y, int w, int rows, float a) {
        if (a <= 0F || rows <= 0) return;
        g.fill(x, y, x + w, y + rows * HudTheme.LIST_ROW_H, com.pwp.coreclient.ui.UIDraw.fade(HudTheme.LIST_BG, a));
    }
}
