package com.pwp.coreclient.ui;

import com.pwp.coreclient.gui.theme.PWPTheme.Animations;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Горизонтальные вкладки равной ширины в тактическом стиле: без плашек, при наведении —
 * блик, у активной — акцентный текст и подчёркивание, которое плавно переезжает; снизу 1px
 * линия. Подписи обрезаются «…» по ширине вкладки.
 */
@OnlyIn(Dist.CLIENT)
public class UITabs extends UIWidget {
    private final List<Component> labels = new ArrayList<>();
    private final IntConsumer onSelect;
    private final UIAnim indicator = new UIAnim(0F, Animations.DURATION_NORMAL, UIAnim.EASE_OUT_CUBIC);
    private int selected;

    public UITabs(int x, int y, int width, List<Component> labels, IntConsumer onSelect) {
        super(x, y, width, Spacing.BUTTON_TAB_HEIGHT);
        this.labels.addAll(labels);
        this.onSelect = onSelect;
    }

    /** Вид «верхняя навигация» (свод, раздел 6): вкладки 90 × 16 с зазором 8, активная — белая, остальные — контур. */
    private boolean nav;

    /**
     * Включить вид «верхняя навигация» (DEPLOY / TEAMS / RULES у Squad): высота 16, вкладки по 90 (шире — по подписи),
     * зазор 8, слева направо. Прежний вид (подчёркивание) — вкладки раздела.
     */
    public UITabs nav(boolean nav) {
        this.nav = nav;
        if (nav) this.height = Styles.NavTab.H;
        return this;
    }

    public int selected() {
        return selected;
    }

    public void select(int index, boolean animate) {
        if (index < 0 || index >= labels.size()) return;
        selected = index;
        if (animate) indicator.to(index);
        else indicator.snap(index);
    }

    /** Ширина, при которой все подписи помещаются без обрезки. */
    public int preferredWidth() {
        if (nav) return navFit(Integer.MAX_VALUE).total();
        int max = 0;
        for (Component c : labels) max = Math.max(max, font().width(c));
        return labels.size() * (max + 2 * Spacing.LOBBY_TAB_PAD);
    }

    private int tabWidth() {
        return labels.isEmpty() ? width : width / labels.size();
    }

    /**
     * Раскладка вкладок «навигации» в ширине виджета по лестнице {@link com.pwp.coreclient.ui.layout.TabFit} (90 →
     * по подписи → меньший зазор); не влезает и так — {@code fits() == false}, рисуются вкладки раздела.
     */
    private com.pwp.coreclient.ui.layout.TabFit.Fit navFit(int avail) {
        int[] tw = new int[labels.size()];
        for (int i = 0; i < tw.length; i++) tw[i] = font().width(UIType.caps(labels.get(i)));
        return com.pwp.coreclient.ui.layout.TabFit.nav(
                tw, avail, Styles.NavTab.W, 2 * Spacing.SM, Styles.NavTab.GAP, Spacing.XS);
    }

    /** Вкладка {@code i} вида «навигация» в ширине виджета. */
    private Rect navTab(int i) {
        var fit = navFit(width);
        int tx = x;
        for (int k = 0; k < i; k++) tx += fit.widths()[k] + fit.gap();
        return Rect.of(tx, y, fit.widths()[i], height);
    }

    private int navWidth(int i) {
        return navFit(Integer.MAX_VALUE).widths()[i];
    }

    /** Навигация влезает в ширину виджета (иначе — вид вкладок раздела). */
    private boolean navFits() {
        return nav && navFit(width).fits();
    }

    private void renderNav(GuiGraphics g, int mouseX, int mouseY) {
        for (int i = 0; i < labels.size(); i++) {
            Rect tab = navTab(i);
            boolean hovered = enabled && tab.contains(mouseX, mouseY);
            boolean active = i == selected;
            Component text = UIType.caps(labels.get(i));
            if (active) {
                UIDraw.rect(g, tab, UIDraw.fade(Styles.NavTab.ACTIVE_BG, opacity));
            } else {
                UIDraw.outline(
                        g, tab, UIDraw.fade(hovered ? Styles.NavTab.BORDER_HOVER : Styles.NavTab.BORDER, opacity));
            }
            int color = active ? Styles.NavTab.ACTIVE_TEXT : Styles.NavTab.TEXT;
            int tw = font().width(text);
            UIDraw.text(
                    g,
                    font(),
                    text,
                    tab.x() + (tab.w() - tw) / 2,
                    tab.y() + (tab.h() - font().lineHeight) / 2 + 1,
                    UIDraw.fade(color, opacity),
                    false);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (navFits()) {
            UIToast.avoid(bounds());
            renderNav(g, mouseX, mouseY);
            return;
        }
        // тосты экрана обходят вкладки (раньше закрывали «ПРОФИЛЬ» лобби — UX-аудит 30.11)
        UIToast.avoid(bounds());
        int tw = tabWidth();
        for (int i = 0; i < labels.size(); i++) {
            int tx = x + i * tw;
            Rect tab = Rect.of(tx, y, tw, height);
            boolean hovered = enabled && tab.contains(mouseX, mouseY);
            boolean active = i == selected;
            if (hovered || active) {
                UIDraw.gradientV(
                        g,
                        tab,
                        UIDraw.fade(Styles.Control.SHEEN_TOP, opacity),
                        UIDraw.fade(active ? Styles.Control.BG_SELECTED : Styles.Control.BG_HOVER, opacity * 0.6F));
            }
            int color = active ? Styles.Tab.TEXT_ACTIVE : hovered ? Styles.Control.TEXT_HOVER : Styles.Tab.TEXT;
            Component shown = UIDraw.ellipsize(font(), labels.get(i), tw - 2 * Spacing.XS);
            UIDraw.centered(g, font(), shown, tx + tw / 2, y + height / 2 + 1, UIDraw.fade(color, opacity));
        }
        UIDraw.hline(
                g,
                x,
                x + width,
                y + height - 1,
                UIDraw.fade(Colors.withAlpha(Styles.Glass.HEADER_DIVIDER, 0x33), opacity));
        int ix = x + Math.round(indicator.value() * tw);
        UIDraw.accentBarH(
                g,
                ix,
                y + height - Spacing.ACCENT_BAR,
                tw,
                Spacing.ACCENT_BAR,
                UIDraw.fade(Styles.Tab.BORDER_ACTIVE, opacity));
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (!enabled || button != 0 || !isMouseOver(mx, my) || labels.isEmpty()) return false;
        int index = Math.min(labels.size() - 1, (int) ((mx - x) / tabWidth()));
        if (navFits()) {
            index = -1;
            for (int i = 0; i < labels.size(); i++) if (navTab(i).contains(mx, my)) index = i;
            if (index < 0) return false;
        }
        if (index != selected) {
            select(index, true);
            if (onSelect != null) onSelect.accept(index);
        }
        return true;
    }
}
