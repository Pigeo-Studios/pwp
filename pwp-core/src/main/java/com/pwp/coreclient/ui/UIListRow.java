package com.pwp.coreclient.ui;

import com.pwp.coreclient.gui.theme.PWPTheme.Animations;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.ui.layout.Rect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Строка списка «как Squad» (этап 0.5; отряды, точки спавна, серверы; свод UI_DESIGN_SYSTEM разделы 6, 20, 21).
 * Высота 26 (деплой — 24, меню — 14: {@link Styles.Row}). Слева — слот значка 22 (значок 16 или точка цвета по смыслу),
 * затем имя и под ним одна серая подпись; справа — короткое значение («2/9», «FULL»).
 *
 * <p>Состояния: наведение — вся строка светлее, ничего не сдвигается; выбор — черта 2 px акцентом слева и светлая
 * подложка; недоступно — текст приглушён, у значка красная подложка (причину показывает экран рядом или подсказкой);
 * срочно — строка становится красной плашкой. Текст на панели — без тени.
 *
 * <p>Есть и статический {@link #paint} — фон строки для экранов, которые рисуют содержимое сами.
 */
@OnlyIn(Dist.CLIENT)
public class UIListRow extends UIWidget {
    protected Component label;
    protected Component subtitle;
    protected Component value;
    protected UIIcon icon;
    protected int iconColor = Styles.Row.TEXT;
    protected int dot;
    protected int valueColor = Styles.Row.SUBTEXT;
    protected boolean selected;
    protected boolean urgent;
    protected Runnable onPress;
    protected final UIAnim hover = new UIAnim(0F, Animations.DURATION_FAST, UIAnim.EASE_OUT_CUBIC);
    protected final UIAnim select = new UIAnim(0F, Animations.DURATION_FAST, UIAnim.EASE_OUT_CUBIC);

    public UIListRow(Component label, Runnable onPress) {
        super(0, 0, 0, Styles.Row.H);
        this.label = label;
        this.onPress = onPress;
    }

    public UIListRow label(Component label) {
        this.label = label;
        return this;
    }

    public UIListRow subtitle(Component subtitle) {
        this.subtitle = subtitle;
        return this;
    }

    /** Значение справа и его цвет (по смыслу: {@code PWPTheme.Meaning}). */
    public UIListRow value(Component value, int color) {
        this.value = value;
        this.valueColor = color;
        return this;
    }

    /** Значок 16 в слоте 22 слева (белый по своду; категория — акцент). */
    public UIListRow icon(UIIcon icon, int color) {
        this.icon = icon;
        this.iconColor = color;
        return this;
    }

    /** Точка-метка слева (цвет по смыслу); 0 — без точки. Значок, если задан, важнее. */
    public UIListRow dot(int color) {
        this.dot = color;
        return this;
    }

    public UIListRow selected(boolean selected) {
        this.selected = selected;
        return this;
    }

    /** «Срочно»: строка перекрашивается в красную плашку, место не меняется. */
    public UIListRow urgent(boolean urgent) {
        this.urgent = urgent;
        return this;
    }

    public boolean isSelected() {
        return selected;
    }

    /** Витрина и превью: рисовать как наведённую без мыши ({@code core.styleguide}). */
    protected boolean hoverPreview;

    public UIListRow hoverPreview(boolean hoverPreview) {
        this.hoverPreview = hoverPreview;
        return this;
    }

    /** Высота строки: 26 (с подписью и без; деплой — {@link Styles.Row#H_DENSE}). */
    public static int preferredHeight(boolean withSubtitle) {
        return Styles.Row.H;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        boolean hovered = enabled && (hoverPreview || isMouseOver(mouseX, mouseY));
        float h = hover.to(hovered ? 1F : 0F).value();
        float s = select.to(selected ? 1F : 0F).value();
        Rect r = bounds();
        if (UIAudit.ON) UIAudit.box(g, com.pwp.coreclient.ui.layout.LayoutAudit.Kind.ROW, r.x(), r.y(), r.w(), r.h());
        paint(g, r, h, s, enabled, urgent, opacity);
        Font font = font();
        boolean hasLead = icon != null || dot != 0;
        int x = r.x() + Styles.Row.MARK_W + Spacing.XS;
        if (hasLead) {
            int slot = Math.min(Styles.Row.ICON_SLOT, r.h());
            Rect lead = Rect.of(x, r.y() + (r.h() - slot) / 2, slot, slot);
            if (!enabled) UIDraw.rect(g, lead, UIDraw.fade(Styles.Row.DISABLED_ICON_BG, opacity));
            if (icon != null) {
                int is = Math.min(Styles.Row.ICON, slot);
                int c = enabled ? iconColor : Styles.Row.TEXT_DISABLED;
                UIDraw.icon(
                        g, icon, lead.x() + (slot - is) / 2, lead.y() + (slot - is) / 2, is, UIDraw.fade(c, opacity));
            } else {
                int d = Spacing.SM;
                UIDraw.rect(
                        g,
                        Rect.of(lead.x() + (slot - d) / 2, lead.y() + (slot - d) / 2, d, d),
                        UIDraw.fade(enabled ? dot : Styles.Row.TEXT_DISABLED, opacity));
            }
            x += slot + Spacing.XS;
        }
        int vw = value == null ? 0 : font.width(value);
        int right = r.right() - Spacing.SM - (vw > 0 ? vw + Spacing.SM : 0);
        int textColor = urgent ? Styles.Control.URGENT_TEXT : enabled ? Styles.Row.TEXT : Styles.Row.TEXT_DISABLED;
        int lh = font.lineHeight;
        int blockH = subtitle == null ? lh : 2 * lh + Spacing.XXS;
        int ty = r.y() + (r.h() - blockH) / 2 + 1;
        UIDraw.text(g, font, UIDraw.ellipsize(font, label, right - x), x, ty, UIDraw.fade(textColor, opacity), false);
        if (subtitle != null) {
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, subtitle, right - x),
                    x,
                    ty + lh + Spacing.XXS,
                    UIDraw.fade(urgent ? Styles.Control.URGENT_TEXT : Styles.Row.SUBTEXT, opacity),
                    false);
        }
        if (vw > 0) {
            int vc = urgent ? Styles.Control.URGENT_TEXT : valueColor;
            UIDraw.text(g, font, value, r.right() - Spacing.SM - vw, ty, UIDraw.fade(vc, opacity), false);
        }
    }

    /** Фон строки без «срочно». */
    public static void paint(GuiGraphics g, Rect r, float hover, float selected, boolean enabled, float a) {
        paint(g, r, hover, selected, enabled, false, a);
    }

    /**
     * Фон строки: подсветка наведения на всю строку ({@code hover} 0..1), выбранная — светлая подложка и черта 2 px
     * акцентом слева ({@code selected} 0..1), срочная — красная плашка. Недоступная фона не меняет (красная подложка — у
     * значка, её рисует строка).
     */
    public static void paint(
            GuiGraphics g, Rect r, float hover, float selected, boolean enabled, boolean urgent, float a) {
        if (r.w() <= 0 || r.h() <= 0 || a <= 0F) return;
        if (urgent) UIDraw.rect(g, r, UIDraw.fade(Styles.Row.URGENT, a));
        if (!enabled) return;
        if (selected > 0.01F) UIDraw.rect(g, r, UIDraw.fade(Styles.Row.SELECTED, a * selected));
        if (hover > 0.01F) UIDraw.rect(g, r, UIDraw.fade(Styles.Row.HOVER, a * hover));
        int mark = Math.round(Styles.Row.MARK_W * selected);
        if (mark > 0) UIDraw.accentBar(g, r.x(), r.y(), r.h(), mark, UIDraw.fade(Styles.Row.MARK, a));
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (!enabled || button != 0 || !isMouseOver(mx, my)) return false;
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        if (onPress != null) onPress.run();
        return true;
    }
}
