package com.pwp.coreclient.hub;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIAnim;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UISound;
import com.pwp.coreclient.ui.UIWidget;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.function.BooleanSupplier;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Пункт левой колонки разделов «Меню PWP»: значок, название, число карточек. Выбранный — светлая подложка и жёлтая
 * черта слева (растёт при выборе), наведение — подсветка и тихий щелчок.
 */
@OnlyIn(Dist.CLIENT)
public final class HubRailItem extends UIWidget {
    private final UIIcon icon;
    private final Component title;
    private final int count;
    private final BooleanSupplier selected;
    private final Runnable onPress;
    private final UIAnim hover = new UIAnim(0F, PWPTheme.Animations.DURATION_FAST, UIAnim.EASE_OUT_CUBIC);
    private final UIAnim select = new UIAnim(0F, PWPTheme.Animations.DURATION_NORMAL, UIAnim.EASE_OUT_CUBIC);
    private boolean hoverSound;

    public HubRailItem(UIIcon icon, Component title, int count, BooleanSupplier selected, Runnable onPress) {
        super(0, 0, 0, 0);
        this.icon = icon;
        this.title = title;
        this.count = count;
        this.selected = selected;
        this.onPress = onPress;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        boolean over = isMouseOver(mouseX, mouseY);
        boolean sel = selected.getAsBoolean();
        hoverSound = UISound.hoverEdge(hoverSound, over && !sel);
        float h = hover.to(over ? 1F : 0F).value();
        float s = select.to(sel ? 1F : 0F).value();
        float a = opacity;
        Rect r = bounds();
        Font font = PWPTheme.Fonts.display();
        if (s > 0.01F) UIDraw.rect(g, r, UIDraw.fade(0x26FFFFFF, a * s));
        if (h > 0.01F) UIDraw.rect(g, r, UIDraw.fade(0x14FFFFFF, a * h));
        int barH = Math.round(r.h() * s);
        if (barH > 0)
            UIDraw.rect(g, Rect.of(r.x(), r.y() + (r.h() - barH) / 2, 2, barH), UIDraw.fade(Colors.ACCENT, a));
        int is = Spacing.ICON_SIZE;
        int ix = r.x() + Spacing.SM;
        int iy = r.y() + (r.h() - is) / 2;
        int iconColor = Colors.lerp(PWPTheme.Text.MUTED, Colors.ACCENT, Math.max(s, h * 0.5F));
        UIDraw.icon(g, icon, ix, iy, is, UIDraw.fade(iconColor, a));
        int tx = ix + is + Spacing.SM;
        Component num = count > 0 ? Component.literal(String.valueOf(count)) : null;
        int numW = num == null ? 0 : font.width(num) + Spacing.SM;
        Component t = UIDraw.ellipsize(font, title, Math.max(1, r.right() - tx - numW - Spacing.XS));
        int ty = r.y() + (r.h() - font.lineHeight) / 2 + 1;
        int tc = Colors.lerp(PWPTheme.Text.MUTED, PWPTheme.Text.HEADING, Math.max(s, h));
        UIDraw.text(g, font, t, tx, ty, UIDraw.fade(tc, a), true);
        if (num != null) {
            UIDraw.text(
                    g,
                    font,
                    num,
                    r.right() - Spacing.SM - font.width(num),
                    ty,
                    UIDraw.fade(PWPTheme.Text.CAPTION, a),
                    false);
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0 || !isMouseOver(mx, my)) return false;
        if (!selected.getAsBoolean()) UISound.click();
        onPress.run();
        return true;
    }
}
