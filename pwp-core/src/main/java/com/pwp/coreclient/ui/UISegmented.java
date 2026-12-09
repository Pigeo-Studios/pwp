package com.pwp.coreclient.ui;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Animations;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Сегментный переключатель UI-кита: 2–5 вариантов в одну полосу («Снаряжение | Техника», «Хаб | Пехота |
 * Танкодром»), выбранный — на акцентной плашке, которая плавно переезжает к новому выбору. Вместо пары кнопок
 * ACCENT/DARK: видно, что это один выбор из нескольких. Значение хранит владелец ({@code selected}); клик — {@code
 * onSelect}.
 */
@OnlyIn(Dist.CLIENT)
public class UISegmented extends UIWidget {
    private final List<Component> labels;
    private final List<UIIcon> icons = new ArrayList<>();
    private final IntSupplier selected;
    private final IntConsumer onSelect;
    private final UIAnim thumb = new UIAnim(0F, Animations.DURATION_KNOB, UIAnim.EASE_OUT_CUBIC);
    private boolean thumbInit;
    private int hovered = -1;
    private boolean hoverSound;

    public UISegmented(List<Component> labels, IntSupplier selected, IntConsumer onSelect) {
        super(0, 0, 0, Spacing.BUTTON_HEIGHT);
        this.labels = List.copyOf(labels);
        this.selected = selected;
        this.onSelect = onSelect;
        for (int i = 0; i < this.labels.size(); i++) icons.add(null);
    }

    /** Значок перед подписью варианта {@code i}. */
    public UISegmented icon(int i, UIIcon icon) {
        if (i >= 0 && i < icons.size()) icons.set(i, icon);
        return this;
    }

    /** Ширина, при которой подписи помещаются целиком. */
    public int preferredWidth() {
        Font font = PWPTheme.Fonts.display();
        int w = 0;
        for (int i = 0; i < labels.size(); i++) {
            int iw = icons.get(i) != null ? Spacing.ICON_SIZE + Spacing.XS : 0;
            w = Math.max(w, font.width(labels.get(i)) + iw);
        }
        return labels.size() * (w + 2 * Spacing.MD) + 2;
    }

    private int segW() {
        return Math.max(1, (width - 2) / Math.max(1, labels.size()));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        float o = opacity;
        int n = labels.size();
        if (n == 0) return;
        int sel = Math.max(0, Math.min(n - 1, selected.getAsInt()));
        if (!thumbInit) {
            thumb.snap(sel);
            thumbInit = true;
        } else thumb.to(sel);
        boolean over = enabled && isMouseOver(mouseX, mouseY);
        int sw = segW();
        hovered = over ? Math.max(0, Math.min(n - 1, (mouseX - x - 1) / sw)) : -1;
        hoverSound = UISound.hoverEdge(hoverSound, over && hovered != sel);

        Rect r = Rect.of(x, y, width, height);
        UIDraw.rect(g, r, UIDraw.fade(Colors.SURFACE, o));
        UIDraw.outline(g, r, UIDraw.fade(over ? Styles.Control.BORDER_HOVER : Styles.Control.BORDER, o));
        // плашка выбора едет между вариантами
        int tx = x + 1 + Math.round(thumb.value() * sw);
        Rect t = Rect.of(tx, y + 1, sw, height - 2);
        UIDraw.rect(g, t, UIDraw.fade(Colors.ACCENT, o));
        UIDraw.rect(g, Rect.of(t.x(), t.bottom() - 1, t.w(), 1), UIDraw.fade(Colors.ACCENT_BORDER, o));
        if (hovered >= 0 && hovered != sel) {
            UIDraw.rect(g, Rect.of(x + 1 + hovered * sw, y + 1, sw, height - 2), UIDraw.fade(0x14FFFFFF, o));
        }
        Font font = PWPTheme.Fonts.display();
        for (int i = 0; i < n; i++) {
            if (i > 0 && i != sel && i - 1 != sel) {
                UIDraw.vline(g, x + 1 + i * sw, y + 5, y + height - 5, UIDraw.fade(Colors.BORDER, o));
            }
            // цвет текста — по тому, насколько плашка над этим вариантом (плавно при переезде)
            float on = Math.max(0F, 1F - Math.abs(thumb.value() - i));
            int color = Colors.lerp(i == hovered ? PWPTheme.Text.HEADING : PWPTheme.Text.MUTED, 0xFF1A1813, on);
            UIIcon icon = icons.get(i);
            int iw = icon != null ? Spacing.ICON_SIZE + Spacing.XS : 0;
            int avail = Math.max(1, sw - 2 * Spacing.XS - iw);
            Component label = UIDraw.ellipsize(font, labels.get(i), avail);
            int cw = iw + font.width(label);
            int cx = x + 1 + i * sw + (sw - cw) / 2;
            int cy = y + (height - font.lineHeight) / 2 + 1;
            if (icon != null) {
                UIDraw.icon(
                        g, icon, cx, y + (height - Spacing.ICON_SIZE) / 2, Spacing.ICON_SIZE, UIDraw.fade(color, o));
            }
            UIDraw.text(g, font, label, cx + iw, cy, UIDraw.fade(color, o), on < 0.5F);
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (!enabled || button != 0 || !isMouseOver(mx, my) || labels.isEmpty()) return false;
        int i = Math.max(0, Math.min(labels.size() - 1, (int) ((mx - x - 1) / segW())));
        if (i != selected.getAsInt()) {
            UISound.click();
            onSelect.accept(i);
        }
        return true;
    }
}
