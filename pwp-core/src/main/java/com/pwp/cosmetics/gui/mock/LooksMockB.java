package com.pwp.cosmetics.gui.mock;

import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIAction;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UISegmented;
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
 * Макет B «Сборник» ({@code docs/ui-mocks/looks.md}): слева колонка тем со счётчиком и тонкой полосой полноты («Все»
 * сверху, выбранная — акцентная полоска), в центре содержимое темы, справа панель; «Сейчас на вас» — компактно в
 * верхней строке. В узком окне колонка тем — ряд чипов, не влезшие — в «Ещё ▾». Галерея: {@code cosmetics.mock.looks.b}.
 */
@OnlyIn(Dist.CLIENT)
public final class LooksMockB extends LooksMockScreen {
    /** Ширина тела, ниже которой колонка тем сворачивается в чипы. */
    private static final int RAIL_MIN_BODY_W = 400;

    private Rect seenR = Rect.of(0, 0, 0, 0);
    private Rect seenCapR = seenR;
    private Rect railR = seenR;

    public LooksMockB() {}

    @Override
    protected void layout(Font font, Rect area) {
        int chipH = chipH();
        int lh = font.lineHeight;
        // верхняя строка: вкладки | на вас: [строка табло] | поиск | ★
        UISegmented tabs = tabs();
        int tabsW = Math.min(area.w(), tabs.preferredWidth());
        int searchW = Math.min(140, Math.max(80, area.w() / 6));
        layer.add(tabs).setBounds(Rect.of(area.x(), area.y(), tabsW, chipH));
        int right = area.right();
        layer.add(favFilter()).setBounds(Rect.of(right - chipH, area.y(), chipH, chipH));
        right -= chipH + Spacing.XS;
        int capW = font.width(LooksMockUi.seenCaption(d, true));
        int seenRoom = right - searchW - Spacing.SM - (area.x() + tabsW + Spacing.SM);
        int top;
        if (seenRoom - capW - Spacing.XS >= 150 && right - searchW >= area.x() + tabsW + Spacing.XS) {
            layer.add(search).setBounds(Rect.of(right - searchW, area.y(), searchW, chipH));
            int sx = area.x() + tabsW + Spacing.SM;
            seenCapR = Rect.of(sx, area.y(), capW, chipH);
            seenR = Rect.of(
                    sx + capW + Spacing.XS,
                    area.y() + (chipH - lh - 4) / 2,
                    Math.min(seenRoom - capW - Spacing.XS, 300),
                    lh + 4);
            top = area.y() + chipH + Spacing.SM;
        } else {
            // узко: поиск остаётся в строке, если влезает; «На вас» — второй строкой во всю ширину
            int sx = area.x() + tabsW + Spacing.XS;
            int sw = Math.min(searchW, right - sx);
            if (sw >= 60) layer.add(search).setBounds(Rect.of(right - sw, area.y(), sw, chipH));
            int y2 = area.y() + chipH + Spacing.XS;
            seenCapR = Rect.of(area.x(), y2, capW, lh + 4);
            seenR = Rect.of(area.x() + capW + Spacing.XS, y2, Math.min(area.w() - capW - Spacing.XS, 300), lh + 4);
            top = y2 + lh + 4 + Spacing.SM;
        }

        Rect body = Rect.of(area.x(), top, area.w(), area.bottom() - top);
        List<String> themes = d.themes(d.slot);
        int itemH = density == Fit.Density.LARGE ? 22 : 20;
        boolean railFits = (themes.size() + 1) * (itemH + 1) + 2 * Spacing.XS <= body.h();
        if (body.w() >= RAIL_MIN_BODY_W && railFits) {
            int railW = Math.max(110, Math.min(150, body.w() * 24 / 100));
            railR = Rect.of(body.x(), body.y(), railW, body.h());
            int y = railR.y() + Spacing.XS;
            y = railItem(LooksMockUi.t("all", "Все"), "", y, itemH);
            y += Spacing.XS;
            for (String t : themes) y = railItem(LooksMockData.themeName(t), t, y, itemH);
            split(Rect.of(railR.right() + Spacing.SM, body.y(), body.w() - railW - Spacing.SM, body.h()));
        } else {
            railR = Rect.of(0, 0, 0, 0);
            int used = chips(body.withHeight(chipH), themes);
            split(Rect.of(body.x(), body.y() + used + Spacing.XS, body.w(), body.h() - used - Spacing.XS));
        }
        fillList(false, d.theme, true);
        placePanelButtons();
    }

    /** Пункт колонки тем; низ пункта. */
    private int railItem(Component label, String theme, int y, int h) {
        int owned = 0;
        int total = 0;
        boolean secret = false;
        if (theme.isEmpty()) {
            owned = d.ownedCount(d.slot);
            total = d.items(d.slot).size();
        } else {
            int[] c = d.themeCount(d.slot, theme);
            owned = c[0];
            total = c[1];
            secret = c[2] > 0;
        }
        if (y + h > railR.bottom()) return y; // не влезло — макет не прокручивает колонку
        layer.add(new LooksMockUi.ThemeItem(
                        label,
                        theme.isEmpty() ? "" : LooksMockData.themeIcon(theme),
                        owned,
                        total,
                        secret,
                        () -> theme.equals(d.theme),
                        () -> setTheme(theme)))
                .setBounds(Rect.of(railR.x() + Spacing.XXS, y, railR.w() - 2 * Spacing.XXS, h));
        return y + h + 1;
    }

    /** Узко: темы чипами в одну строку, остальное — в «Ещё ▾» (меню). Высота. */
    private int chips(Rect row, List<String> themes) {
        Font font = LooksMockUi.font();
        List<String> all = new ArrayList<>();
        all.add("");
        all.addAll(themes);
        int moreW = font.width(LooksMockUi.t("more", "Ещё ▾")) + 2 * Spacing.SM;
        int x = row.x();
        int i = 0;
        for (; i < all.size(); i++) {
            String t = all.get(i);
            Component label = chipLabel(t);
            int w = font.width(label) + 2 * Spacing.SM;
            boolean last = i == all.size() - 1;
            if (x + w > row.right() - (last ? 0 : moreW + Spacing.XS)) break;
            layer.add(new UIButton(label, () -> setTheme(t))
                            .style(UIButton.Style.DARK)
                            .selected(t.equals(d.theme)))
                    .setBounds(Rect.of(x, row.y(), w, row.h()));
            x += w + Spacing.XS;
        }
        if (i < all.size()) {
            List<String> rest = all.subList(i, all.size());
            boolean selHidden = rest.contains(d.theme);
            Component label = selHidden
                    ? chipLabel(d.theme).copy().append(Component.literal(" ▾"))
                    : LooksMockUi.t("more", "Ещё ▾");
            int w = Math.min(row.right() - x, font.width(label) + 2 * Spacing.SM);
            UIButton[] holder = new UIButton[1];
            holder[0] = new UIButton(label, () -> {
                        List<UIAction> acts = new ArrayList<>();
                        for (String t : rest) acts.add(UIAction.of(chipLabel(t), () -> setTheme(t)));
                        Rect b = holder[0].bounds();
                        layer.contextMenu().openAt(b.x(), b.bottom(), width, height, acts);
                    })
                    .style(UIButton.Style.DARK)
                    .selected(selHidden);
            layer.add(holder[0]).setBounds(Rect.of(x, row.y(), w, row.h()));
        }
        return row.h();
    }

    private Component chipLabel(String theme) {
        if (theme.isEmpty()) {
            return LooksMockUi.t("all", "Все")
                    .append(Component.literal(
                            " " + d.ownedCount(d.slot) + "/" + d.items(d.slot).size()));
        }
        int[] c = d.themeCount(d.slot, theme);
        return LooksMockData.themeName(theme)
                .copy()
                .append(Component.literal(" " + c[0] + "/" + c[1] + (c[2] > 0 ? " ?" : "")));
    }

    private void setTheme(String t) {
        d.theme = t;
        // выбранное вне новой темы — выбираем первое в теме (своё первым)
        List<LooksMockData.Group> gs = d.groups(d.slot, t);
        boolean inside = gs.stream().anyMatch(gr -> gr.items().contains(d.selection()));
        if (!inside && !gs.isEmpty()) d.selected = gs.get(0).items().get(0).id();
        relayout();
    }

    @Override
    protected void drawBack(GuiGraphics g, Font font) {
        if (railR.w() > 0) UIDraw.glass(g, railR, 1F, false);
        Component cap = UIDraw.ellipsize(font, LooksMockUi.seenCaption(d, true), seenCapR.w());
        UIDraw.text(
                g,
                font,
                cap,
                seenCapR.x(),
                seenCapR.y() + (seenCapR.h() - font.lineHeight) / 2 + 1,
                LooksMockUi.seenCaptionColor(d),
                false);
        LooksMockUi.seen(g, font, seenR, d, true);
    }
}
