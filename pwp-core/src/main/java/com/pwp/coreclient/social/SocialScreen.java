package com.pwp.coreclient.social;

import com.pwp.coreclient.gui.screens.PWPChrome;
import com.pwp.coreclient.gui.screens.PWPPauseScreen;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UINav;
import com.pwp.coreclient.ui.UITextField;
import com.pwp.coreclient.ui.UIWidget;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;

/**
 * Общая рамка экранов «Пати», «Клан», «Турниры» ({@code docs/SOCIAL_PLAN.md}): верхняя полоса, стеклянная панель,
 * «Готово» внизу, строка состояния, ввод (Esc снимает фокус поля до закрытия экрана). Наследник строит содержимое
 * в {@link #build(Rect)} и пересобирается, когда меняется {@link #dataVersion()}.
 */
@OnlyIn(Dist.CLIENT)
public abstract class SocialScreen extends Screen {
    protected final Screen parent;
    protected final boolean preview;
    protected final UILayer layer = new UILayer();
    protected Rect panel = Rect.of(0, 0, 0, 0);
    protected Fit.Density density = Fit.Density.NORMAL;
    private Component status = Component.empty();
    private int statusColor = PWPTheme.Text.MUTED;
    private int builtVersion = -1;
    /** Раздел «Сообщества», если экран открыт из него (слева — колонка разделов); null — сам по себе. */
    protected SocialHub.Section hubSection;

    protected Rect railRect = Rect.of(0, 0, 0, 0);

    protected SocialScreen(Component title, Screen parent, boolean preview) {
        super(title);
        this.parent = parent;
        this.preview = preview;
    }

    /** Показать экран разделом «Сообщества»: слева колонка разделов, Esc — туда, откуда «Сообщество» открыли. */
    public SocialScreen inHub(SocialHub.Section section) {
        this.hubSection = section;
        return this;
    }

    /** Содержимое панели (без рамки и «Готово»). */
    protected abstract void build(Rect content);

    /** Версия данных: изменилась — экран пересобирается. */
    protected abstract int dataVersion();

    /** Раз в тик (запросы данных); превью — без пакетов. */
    protected void onTick() {}

    @Override
    protected void init() {
        layer.clear();
        density = PWPChrome.density(width, height);
        int m = density == Fit.Density.COMPACT ? Spacing.SM : PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(density);
        int footer = PWPChrome.footerHeight(density);
        int actionH = density == Fit.Density.COMPACT ? Spacing.BUTTON_SMALL_HEIGHT : Spacing.BUTTON_HEIGHT;
        int railW = hubSection == null ? 0 : SocialHub.railWidth(width, width - 2 * m);
        int gap = railW > 0 ? Spacing.SM : 0;
        int w = Math.min(width - 2 * m, Spacing.MENU_WIDTH_MAX * 2 + railW + gap);
        Rect all = Rect.of((width - w) / 2, top + m / 2, w, height - top - footer - m);
        Rect body = Rect.of(all.x() + railW + gap, all.y(), all.w() - railW - gap, all.h());
        if (railW > 0) {
            railRect = Rect.of(all.x(), all.y(), railW, all.h());
            SocialHub.rail(layer, railRect, hubSection, parent, preview);
        }
        Rect[] v = Flow.column(body, Spacing.SM, Flow.Justify.START, Flow.flex(1), actionH);
        panel = v[0];
        builtVersion = dataVersion();
        build(panel.inset(Spacing.SM));
        int bw = Math.min(Spacing.BUTTON_WIDTH, w / 3);
        add(
                new UIButton(UINav.backLabel(parent), this::onClose)
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK),
                Flow.row(v[1], Spacing.SM, Flow.Justify.START, Flow.flex(1), bw)[1]);
    }

    protected <T extends UIWidget> T add(T widget, Rect r) {
        widget.setBounds(r);
        layer.add(widget);
        return widget;
    }

    protected void status(Component text, boolean ok) {
        status = text;
        statusColor = ok ? PWPTheme.Text.ACCENT : PWPTheme.Text.DANGER;
    }

    /** Подпись мелким серым (для пустых мест и подсказок). */
    protected static void caption(GuiGraphics g, Font font, Component text, Rect r, int color) {
        int y = r.y();
        for (var line : font.split(text, Math.max(10, r.w()))) {
            if (y + font.lineHeight > r.bottom()) break;
            g.drawString(font, line, r.x(), y, color, false);
            y += font.lineHeight + PWPTheme.Text.LINE_GAP;
        }
    }

    @Override
    public void tick() {
        UITextField.tickFocused();
        if (dataVersion() != builtVersion && !UITextField.hasFocus()) rebuildWidgets();
        if (!preview && Minecraft.getInstance().getConnection() != null) onTick();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        PWPPauseScreen.renderMenuBackground(g, width, height);
        PWPChrome.topBar(g, PWPTheme.Fonts.display(), width, density, 1F, title);
        UIDraw.glass(g, panel, 1F, false);
        renderUnder(g, mouseX, mouseY, partialTick);
        layer.render(g, mouseX, mouseY, partialTick, width, height);
        if (!status.getString().isEmpty()) {
            Font f = PWPTheme.Fonts.display();
            UIDraw.text(
                    g,
                    f,
                    UIDraw.ellipsize(f, status, panel.w() - 2 * Spacing.SM),
                    panel.x() + Spacing.SM,
                    panel.bottom() + 2,
                    statusColor,
                    false);
        }
    }

    /** Рисунок под виджетами (заголовки секций, крупный код). */
    protected void renderUnder(GuiGraphics g, int mouseX, int mouseY, float partialTick) {}

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (UITextField.hasFocus()) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                UITextField.clearFocus();
                return true;
            }
            if (UITextField.keyPressedFocused(keyCode, scanCode, modifiers)) return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        return UITextField.charTypedFocused(c, modifiers) || super.charTyped(c, modifiers);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (layer.mouseClicked(mx, my, button)) return true;
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        layer.mouseReleased(mx, my, button);
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (layer.mouseDragged(mx, my, button, dx, dy)) return true;
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (layer.mouseScrolled(mx, my, delta)) return true;
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public boolean isPauseScreen() {
        return parent == null || parent.isPauseScreen();
    }

    @Override
    public void onClose() {
        UITextField.clearFocus();
        Minecraft.getInstance().setScreen(parent);
    }
}
