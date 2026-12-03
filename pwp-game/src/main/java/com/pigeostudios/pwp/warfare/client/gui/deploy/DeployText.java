package com.pigeostudios.pwp.warfare.client.gui.deploy;

import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Текст и силуэты экрана K. Текст всегда ×1 (проверка раскладки считает мельче ×1 нарушением TINY_TEXT — аудит slot4:
 * ужатый до 60 % текст выходил серой полосой 5 px). Смысловой текст переносится по словам в отведённую высоту
 * ({@link #wrap}); однострочный {@link #fit} режет «…» только то, что не влезло и в перенос, — проверка отмечает это
 * сама (ELLIPSIS_MEANING), так что места под смысл надо давать раскладкой. Предмет рисуется увеличенным под блок.
 */
@OnlyIn(Dist.CLIENT)
public final class DeployText {
    private DeployText() {}

    /** Строка в ширину {@code maxW} (×1; шире — «…»). Возвращает занятую ширину. */
    public static int fit(GuiGraphics g, Font font, Component text, int x, int y, int maxW, int color, boolean shadow) {
        if (maxW <= 0) return 0;
        Component t = UIDraw.ellipsize(font, text, maxW);
        UIDraw.text(g, font, t, x, y, color, shadow);
        return font.width(t);
    }

    /** Строка по вертикальному центру {@code area} с выравниванием (×1; замена {@code WDraw.text}). */
    public static int text(
            GuiGraphics g,
            Font font,
            Component text,
            Rect area,
            com.pwp.coreclient.ui.layout.Align align,
            int color,
            boolean shadow,
            float o) {
        if (area.w() <= 0) return 0;
        Component t = UIDraw.ellipsize(font, text, area.w());
        int tw = font.width(t);
        int x = area.x() + align.offset(area.w(), tw);
        UIDraw.text(g, font, t, x, area.y() + (area.h() - font.lineHeight) / 2 + 1, UIDraw.fade(color, o), shadow);
        return tw;
    }

    /** Прижато вправо к {@code right}. */
    public static int fitRight(GuiGraphics g, Font font, Component text, int right, int y, int maxW, int color) {
        Component t = UIDraw.ellipsize(font, text, Math.max(0, maxW));
        return fit(g, font, t, right - font.width(t), y, maxW, color, false);
    }

    /** Сколько строк по {@code lineH} целиком входит в высоту {@code h}. */
    public static int linesIn(Font font, int h) {
        return Math.max(1, (h + 1) / (font.lineHeight + 1));
    }

    /**
     * Перенос по словам в {@code area} (строки по высоте области, сверху; {@code vCenter} — по центру). Не влезло и в
     * перенос — последняя строка с «…». Возвращает число строк.
     */
    public static int wrap(
            GuiGraphics g,
            Font font,
            Component text,
            Rect area,
            int color,
            boolean shadow,
            boolean vCenter,
            boolean right) {
        if (area.w() <= 0 || area.h() <= 0) return 0;
        List<String> lines = lines(font, text, area.w(), linesIn(font, area.h()));
        int lh = font.lineHeight + 1;
        int y = vCenter ? area.y() + (area.h() - (lines.size() * lh - 1)) / 2 : area.y();
        for (String l : lines) {
            Component c = Component.literal(l).withStyle(text.getStyle());
            int x = right ? area.right() - font.width(c) : area.x();
            UIDraw.text(g, font, c, x, y, color, shadow);
            y += lh;
        }
        return lines.size();
    }

    /**
     * Строки переноса только по пробелам ({@link com.pwp.coreclient.ui.layout.WordWrap}): слово, даже с дефисом, не
     * рвётся (CLIP_WORD); не влезло — «…» в последней строке. {@code maxLines <= 0} — без предела. Сообщает перенос
     * проверке раскладки.
     */
    public static List<String> lines(Font font, Component text, int w, int maxLines) {
        String s = text.getString();
        List<String> out = com.pwp.coreclient.ui.layout.WordWrap.wrap(s, w, maxLines, font::width);
        if (com.pwp.coreclient.ui.UIAudit.ON && com.pwp.coreclient.ui.UIAudit.active()) {
            if (out.size() > 1) com.pwp.coreclient.ui.UIAudit.wrapped(s, out);
            if (!out.isEmpty() && out.get(out.size() - 1).endsWith(com.pwp.coreclient.ui.layout.TextFit.ELLIPSIS))
                com.pwp.coreclient.ui.UIAudit.ellipsized(out.get(out.size() - 1));
        }
        return out;
    }

    /** Предмет, вписанный по центру {@code w × h} (масштаб ×0,5…×4). */
    public static void item(GuiGraphics g, ItemStack stack, int x, int y, int w, int h) {
        if (stack == null || stack.isEmpty() || w <= 0 || h <= 0) return;
        float s = Math.max(0.5F, Math.min(4F, Math.min(w, h) / 16F));
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x + w / 2F - 8F * s, y + h / 2F - 8F * s, 0);
        pose.scale(s, s, 1F);
        g.renderFakeItem(stack, 0, 0);
        pose.popPose();
    }
}
