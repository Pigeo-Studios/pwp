package com.pwp.cosmetics.gui.mock;

import com.pwp.coreclient.gui.screens.PWPChrome;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UISegmented;
import com.pwp.coreclient.ui.UIWidget;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Макет C «Аккуратная сетка» ({@code docs/ui-mocks/looks.md}): живой экран, приведённый в порядок — вкладки Титулы /
 * Нашивки (без «Все» и «Купить»), заголовки тем прямо в сетке с «3 / 9», титул — плашка в одну строку без дубля текста,
 * нашивка — квадрат ~40 px, полоса прогресса на плитке, «Сейчас на вас» — в подвале вместо подписи о видимости.
 * Галерея: {@code cosmetics.mock.looks.c}.
 */
@OnlyIn(Dist.CLIENT)
public final class LooksMockC extends LooksMockScreen {
    public LooksMockC() {}

    @Override
    protected void layout(Font font, Rect area) {
        int chipH = chipH();
        List<UIWidget> ws = new ArrayList<>();
        List<Integer> widths = new ArrayList<>();
        UISegmented tabs = tabs();
        ws.add(tabs);
        widths.add(tabs.preferredWidth());
        ws.add(search);
        widths.add(Math.min(150, Math.max(density == Fit.Density.COMPACT ? 80 : 90, area.w() / 5)));
        UISegmented have = haveSeg();
        ws.add(have);
        widths.add(have.preferredWidth());
        ws.add(favFilter());
        widths.add(chipH);
        int fh = flow(ws, widths, Rect.of(area.x(), area.y(), area.w(), chipH));
        int top = area.y() + fh + Spacing.SM;
        split(Rect.of(area.x(), top, area.w(), area.bottom() - top));
        fillList(true, "", true);
        placePanelButtons();
    }

    /** Подвал: «Сейчас на вас:» и строка табло (с примеркой выбранного) прямо на полосе. */
    @Override
    protected void drawFooter(GuiGraphics g, Font font) {
        Rect bar = PWPChrome.footer(g, font, width, height, density, null, null);
        Rect in = bar.inset(PWPChrome.margin(width), 0);
        boolean compact = density == Fit.Density.COMPACT;
        Component cap = LooksMockUi.seenCaption(d, compact);
        int ty = bar.y() + (bar.h() - font.lineHeight) / 2 + 1;
        int cw = Math.min(font.width(cap), in.w() / 2);
        UIDraw.text(g, font, UIDraw.ellipsize(font, cap, cw), in.x(), ty, LooksMockUi.seenCaptionColor(d), false);
        int sx = in.x() + cw + Spacing.SM;
        LooksMockUi.seen(g, font, Rect.of(sx, bar.y(), in.right() - sx, bar.h()), d, false);
    }
}
