package com.pwp.coreclient.social;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Справка «как это работает» в карточках сообщества («Турниры», «Клан»): пункты «значок — заголовок — пояснение»
 * с переносом строк, прокрутка колесом (экран хранит сдвиг и зовёт {@link #scroll}).
 */
@OnlyIn(Dist.CLIENT)
final class SocialHelp {
    private static final int ICON = 8;

    record Item(UIIcon icon, Component title, Component text) {
        static Item of(UIIcon icon, String key, Object... args) {
            return new Item(icon, Component.translatable(key + ".title"), Component.translatable(key + ".text", args));
        }
    }

    private SocialHelp() {}

    /** Полная высота пунктов в ширине {@code w}. */
    static int height(Font font, List<Item> items, int w) {
        int tw = Math.max(10, w - ICON - Spacing.SM - 4);
        int h = 0;
        for (Item it : items) {
            h += font.split(it.title(), tw).size() * (font.lineHeight + 2);
            h += font.split(it.text(), tw).size() * (font.lineHeight + PWPTheme.Text.LINE_GAP);
            h += Spacing.SM;
        }
        return h;
    }

    /** Сдвиг после колеса, зажатый в пределах содержимого. */
    static int scroll(int scroll, double delta, Font font, List<Item> items, Rect r) {
        int max = Math.max(0, height(font, items, r.w()) - r.h());
        return Math.max(0, Math.min(max, scroll - (int) (delta * (font.lineHeight + 2) * 2)));
    }

    /** Рисует пункты в {@code r} со сдвигом {@code scroll}; не влезает — справа полоска прокрутки. */
    static void draw(GuiGraphics g, Font font, Rect r, List<Item> items, int scroll) {
        int total = height(font, items, r.w());
        int max = Math.max(0, total - r.h());
        scroll = Math.max(0, Math.min(scroll, max));
        int tx = r.x() + ICON + Spacing.SM;
        int tw = Math.max(10, r.w() - ICON - Spacing.SM - 4);
        g.enableScissor(r.x(), r.y(), r.right(), r.bottom());
        int y = r.y() - scroll;
        for (Item it : items) {
            UIDraw.icon(g, it.icon(), r.x(), y, ICON, Colors.ACCENT);
            for (var l : font.split(it.title(), tw)) {
                g.drawString(font, l, tx, y, PWPTheme.Text.HEADING, false);
                y += font.lineHeight + 2;
            }
            for (var l : font.split(it.text(), tw)) {
                g.drawString(font, l, tx, y, PWPTheme.Text.MUTED, false);
                y += font.lineHeight + PWPTheme.Text.LINE_GAP;
            }
            y += Spacing.SM;
        }
        g.disableScissor();
        if (max > 0) {
            int barH = Math.max(12, r.h() * r.h() / total);
            int barY = r.y() + (r.h() - barH) * scroll / max;
            g.fill(r.right() - 2, r.y(), r.right(), r.bottom(), Colors.ACCENT_DIM & 0x40FFFFFF);
            g.fill(r.right() - 2, barY, r.right(), barY + barH, Colors.ACCENT_DIM);
        }
    }
}
