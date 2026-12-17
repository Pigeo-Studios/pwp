package com.pwp.cosmetics.gui;

import com.pwp.api.progress.RoleRank;
import com.pwp.coreclient.gui.screens.PWPChrome;
import com.pwp.coreclient.gui.screens.PWPPauseScreen;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.progress.InfoBlock;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UINav;
import com.pwp.coreclient.ui.UIScrollArea;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * «Ранги ролей» из «Арсенала» (фича 9 AAS): по каждой сыгранной роли — ранг 1–20 ({@link RoleRank}), часы и полоса
 * до следующего ранга. Только внешний знак: значок ранга у ника видит своя команда (табло, список отряда). Данные —
 * {@code roleTime} ответа {@code arsenal}.
 */
@OnlyIn(Dist.CLIENT)
public class RoleRanksScreen extends Screen {
    private final Screen parent;
    private final Map<String, Long> roleTime;
    private final UILayer layer = new UILayer();

    public RoleRanksScreen(Screen parent, Map<String, Long> roleTime) {
        super(Component.translatable("pwp_cosmetics.ranks.title"));
        this.parent = parent;
        this.roleTime = roleTime == null ? Map.of() : new LinkedHashMap<>(roleTime);
    }

    @Override
    protected void init() {
        layer.clear();
        Fit.Density d = PWPChrome.density(width, height);
        int m = d == Fit.Density.COMPACT ? Spacing.SM : PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(d);
        int footer = PWPChrome.footerHeight(d);
        int actionH = d == Fit.Density.COMPACT ? Spacing.BUTTON_SMALL_HEIGHT : Spacing.BUTTON_HEIGHT;
        int w = Math.min(width - 2 * m, Spacing.MENU_WIDTH_MAX * 2);
        Rect body = Rect.of((width - w) / 2, top + m / 2, w, height - top - footer - m);
        Rect[] v = Flow.column(body, Spacing.SM, Flow.Justify.START, Flow.flex(1), actionH);
        UIScrollArea area = layer.add(new UIScrollArea());
        area.setBounds(v[0]);
        InfoBlock block = new InfoBlock(() -> Component.translatable("pwp_cosmetics.ranks.block"), this::rows);
        int cw = area.contentWidth(block.measure(v[0].w()));
        area.place(block, Rect.of(0, 0, cw, block.measure(cw)));
        int bw = Math.min(Spacing.BUTTON_WIDTH, w / 3);
        Rect[] foot = Flow.row(v[1], Spacing.SM, Flow.Justify.START, Flow.flex(1), bw);
        layer.add(new UIButton(UINav.backLabel(parent), this::onClose)
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK))
                .setBounds(foot[1]);
    }

    private List<InfoBlock.Row> rows() {
        List<InfoBlock.Row> out = new ArrayList<>();
        out.add(InfoBlock.Row.text(Component.translatable(
                "pwp_cosmetics.ranks.hint",
                RoleRank.MAX_LEVEL,
                com.pwp.coreclient.ui.KeyNames.of(Minecraft.getInstance().options.keyPlayerList))));
        if (roleTime.isEmpty()) {
            out.add(InfoBlock.Row.text(Component.translatable("pwp_cosmetics.ranks.none")));
            return out;
        }
        for (Map.Entry<String, Long> e : roleTime.entrySet()) {
            long secs = e.getValue() == null ? 0 : e.getValue();
            int level = RoleRank.level(secs);
            Component role = Component.translatableWithFallback("gui.pwpwarfare.kit." + e.getKey(), e.getKey());
            Component value = level >= RoleRank.MAX_LEVEL
                    ? Component.translatable("pwp_cosmetics.ranks.max", level, secs / 3600)
                    : Component.translatable("pwp_cosmetics.ranks.value", level, secs / 3600);
            out.add(InfoBlock.Row.bar(role, value, RoleRank.progress(secs), -1F, PWPTheme.Colors.ACCENT));
        }
        return out;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        PWPPauseScreen.renderMenuBackground(g, width, height);
        Fit.Density d = PWPChrome.density(width, height);
        PWPChrome.topBar(g, PWPTheme.Fonts.display(), width, d, 1F, title);
        layer.render(g, mouseX, mouseY, partialTick, width, height);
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
        Minecraft.getInstance().setScreen(parent);
    }
}
