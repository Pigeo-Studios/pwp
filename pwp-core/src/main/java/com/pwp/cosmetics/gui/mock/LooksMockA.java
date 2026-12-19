package com.pwp.cosmetics.gui.mock;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UISegmented;
import com.pwp.coreclient.ui.UITooltip;
import com.pwp.coreclient.ui.UIWidget;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Rect;
import com.pwp.cosmetics.gui.SkinInventoryScreen;
import com.pwp.cosmetics.gui.SkinInventoryScreen.Item;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Макет A «Конструктор» ({@code docs/ui-mocks/looks.md}): сверху блок «Сейчас на вас» — строка табло и две кнопки-слота
 * «Титул: … ▸» / «Нашивка: … ▸» (они же переключают вкладку), под ним ряд фильтров, ниже список по темам и панель
 * выбранного. Галерея: {@code cosmetics.mock.looks.a}.
 */
@OnlyIn(Dist.CLIENT)
public final class LooksMockA extends LooksMockScreen {
    private Rect nowR = Rect.of(0, 0, 0, 0);
    private Rect seenR = nowR;
    private Rect captionR = nowR;

    public LooksMockA() {}

    @Override
    protected void layout(Font font, Rect area) {
        boolean compact = density == Fit.Density.COMPACT;
        int lh = font.lineHeight;
        int chipH = chipH();
        int seenH = lh + 4;
        int pad = compact ? Spacing.XS : Spacing.SM;
        // на низком экране подпись «На вас:» встаёт слева от строки табло, а не над ней
        int nowH = pad + (compact ? 0 : lh + Spacing.XXS) + seenH + Spacing.XS + chipH + pad;
        nowR = area.withHeight(nowH);
        Rect in = nowR.inset(pad);
        int y = in.y();
        if (compact) {
            int cw = font.width(LooksMockUi.seenCaption(d, true));
            captionR = Rect.of(in.x(), y, cw, seenH);
            seenR = Rect.of(in.x() + cw + Spacing.XS, y, Math.min(in.w() - cw - Spacing.XS, 300), seenH);
        } else {
            captionR = Rect.of(in.x(), y, in.w(), lh);
            y += lh + Spacing.XXS;
            seenR = Rect.of(in.x(), y, Math.min(in.w(), 320), seenH);
        }
        y += seenH + Spacing.XS;
        UIButton title = slotButton(LooksMockData.TITLE);
        UIButton patch = slotButton(LooksMockData.PATCH);
        int half = (in.w() - Spacing.XS) / 2;
        int tw = Math.min(half, title.preferredWidth());
        int pw = Math.min(half, patch.preferredWidth());
        layer.add(title).setBounds(Rect.of(in.x(), y, tw, chipH));
        layer.add(patch).setBounds(Rect.of(in.x() + tw + Spacing.XS, y, pw, chipH));

        // ряд фильтров: вкладки, поиск, «Все | Есть | Почти | Нет», ★
        List<UIWidget> ws = new ArrayList<>();
        List<Integer> widths = new ArrayList<>();
        UISegmented tabs = tabs();
        ws.add(tabs);
        widths.add(tabs.preferredWidth());
        ws.add(search);
        widths.add(Math.min(150, Math.max(compact ? 80 : 90, area.w() / 5)));
        UISegmented have = haveSeg();
        ws.add(have);
        widths.add(have.preferredWidth());
        ws.add(favFilter());
        widths.add(chipH);
        Rect row = Rect.of(area.x(), nowR.bottom() + Spacing.XS, area.w(), chipH);
        int fh = flow(ws, widths, row);
        int top = row.y() + fh + Spacing.SM;
        split(Rect.of(area.x(), top, area.w(), area.bottom() - top));
        fillList(false, "", true);
        placePanelButtons();
    }

    /** «Титул: Основатель ▸» — показывает надетое и переключает вкладку. */
    private UIButton slotButton(String slot) {
        Item eq = d.equippedOf(slot);
        Component name = eq == null ? LooksMockUi.t("none", "нет") : SkinInventoryScreen.name(eq);
        Component label = LooksMockData.TITLE.equals(slot)
                ? LooksMockUi.t("slot_title", "Титул: %s ▸", name)
                : LooksMockUi.t("slot_patch", "Нашивка: %s ▸", name);
        UIButton b = new UIButton(label, () -> setSlot(slot))
                .style(UIButton.Style.DARK)
                .selected(slot.equals(d.slot));
        b.tooltip(UITooltip.Content.of(label));
        return b;
    }

    @Override
    protected void drawBack(GuiGraphics g, Font font) {
        UIDraw.glass(g, nowR, 1F, false);
        boolean compact = density == Fit.Density.COMPACT;
        Component cap = UIDraw.ellipsize(font, LooksMockUi.seenCaption(d, compact), captionR.w());
        int cy = compact ? captionR.y() + (captionR.h() - font.lineHeight) / 2 + 1 : captionR.y();
        UIDraw.text(g, font, cap, captionR.x(), cy, LooksMockUi.seenCaptionColor(d), false);
        LooksMockUi.seen(g, font, seenR, d, true);
        if (!compact && d.look().mode() != 0) {
            // примерка: справа от строки — что надето сейчас (чтобы было с чем сравнить)
            Item eq = d.equippedOf(d.slot);
            int x = seenR.right() + Spacing.SM;
            int room = nowR.right() - Spacing.SM - x;
            if (room > 40) {
                Component was = LooksMockUi.t(
                        "was", "сейчас: %s", eq == null ? LooksMockUi.t("none", "нет") : SkinInventoryScreen.name(eq));
                UIDraw.text(
                        g,
                        font,
                        UIDraw.ellipsize(font, was, room),
                        x,
                        seenR.y() + (seenR.h() - font.lineHeight) / 2 + 1,
                        PWPTheme.Text.CAPTION,
                        false);
            }
        }
    }
}
