package com.pwp.coreclient.gui.screens;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.TeamColors;
import com.pwp.coreclient.settings.CoreUiSettings;
import com.pwp.coreclient.settings.FirstRun;
import com.pwp.coreclient.settings.UiSettingsFile;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UIWidget;
import com.pwp.coreclient.ui.color.ColorVision;
import com.pwp.coreclient.ui.color.TeamPalette;
import com.pwp.coreclient.ui.color.TeamShape;
import com.pwp.coreclient.ui.color.TeamShape.Relation;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * «Как вы видите цвета?» — выбор режима для дальтоников (docs/COLORBLIND.md). Шесть карточек режимов: в каждой —
 * свои/враг/мой отряд/приказ команды в ЕЁ цветах и формах; клик — предпросмотр на всём клиенте
 * ({@link TeamColors#preview}: справа живые значки карты перекрашиваются). «Готово» пишет выбор в настройки
 * «Доступность», «Обычные цвета» — оставляет как есть. Спрашивает один раз ({@link FirstRun}) при первом открытии
 * главного меню; потом — карточка «Цвета и дальтонизм» в «Меню PWP» и настройки. Галерея: {@code core.color_vision}.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpcore", value = Dist.CLIENT)
public class ColorVisionScreen extends Screen {
    public static final String FIRST_RUN_ID = "color_vision";

    /** Порядок отметок в образцах карточек и в легенде. */
    private static final Relation[] SAMPLE = {Relation.FRIENDLY, Relation.ENEMY, Relation.SQUAD, Relation.COMMAND};

    /** Живые значки карты (подменяются MapIconRecolor под предпросмотр): свои, враги, команда. */
    private static final String[][] LIVE = {
        {"infantry_g", "tank_g", "hub_icon"},
        {"infantry_r", "tank_r", "light_veh_r"},
        {"supply_request_marker", "fob_y"}
    };

    private static final Relation[] LIVE_REL = {Relation.FRIENDLY, Relation.ENEMY, Relation.COMMAND};

    private final Screen parent;
    private final boolean firstRun;
    /** Выбор при открытии: Esc сохраняет выбор, только если он изменён. */
    private final ColorVision initialVision;

    private final TeamShape.Mode initialShapes;
    private final UILayer layer = new UILayer();
    private ColorVision selected;
    private TeamShape.Mode shapes;
    private Rect intro = Rect.of(0, 0, 0, 0);
    private Rect legend = intro;
    private Rect live = intro;

    public ColorVisionScreen(Screen parent) {
        this(parent, false);
    }

    public ColorVisionScreen(Screen parent, boolean firstRun) {
        super(Component.translatable("pwp_core.color_vision.title"));
        this.parent = parent;
        this.firstRun = firstRun;
        ColorVision shot = TeamColors.forcedVision();
        this.selected = shot != null ? shot : CoreUiSettings.COLOR_VISION.get();
        this.shapes = CoreUiSettings.TEAM_SHAPES.get();
        this.initialVision = selected;
        this.initialShapes = shapes;
    }

    /** Первый запуск: вместо главного меню — вопрос (один раз). Галерея UI и стрельба снимков — без вопроса. */
    @SubscribeEvent
    public static void onOpening(ScreenEvent.Opening e) {
        if (!(e.getNewScreen() instanceof PWPMainMenuScreen menu)) return;
        if (com.pwp.coreclient.gui.devtest.UiGallery.enabled() || FirstRun.asked(FIRST_RUN_ID)) return;
        FirstRun.markAsked(FIRST_RUN_ID);
        e.setNewScreen(new ColorVisionScreen(menu, true));
    }

    private static TeamPalette paletteOf(ColorVision v) {
        return TeamPalette.of(v, CoreUiSettings.COLOR_FRIENDLY.get(), CoreUiSettings.COLOR_ENEMY.get());
    }

    private void applyPreview() {
        TeamColors.preview(paletteOf(selected), TeamShape.enabled(shapes, selected));
    }

    @Override
    protected void init() {
        layer.clear();
        applyPreview();
        Font font = PWPTheme.Fonts.display();
        Fit.Density d = PWPChrome.density(width, height);
        int m = d == Fit.Density.COMPACT ? Spacing.SM : PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(d);
        int footer = PWPChrome.footerHeight(d);
        Rect body = Rect.of(m, top + m / 2, width - 2 * m, height - top - footer - m);
        int actionH = d == Fit.Density.COMPACT ? Spacing.BUTTON_SMALL_HEIGHT : Spacing.BUTTON_HEIGHT;
        int introH = UIDraw.linesHeight(font, introLines(font, body.w()).size());
        int legendH = font.lineHeight + Spacing.SM;
        int liveH = 2 * Spacing.SM + font.lineHeight + Spacing.XS + 20;
        Rect[] v = Flow.column(body, Spacing.SM, Flow.Justify.START, introH, legendH, Flow.flex(1), liveH, actionH);
        intro = v[0];
        legend = v[1];
        live = v[3];
        ColorVision[] modes = ColorVision.values();
        int cols = v[2].w() >= 3 * 150 ? 3 : 2;
        int rows = (modes.length + cols - 1) / cols;
        int cw = (v[2].w() - (cols - 1) * Spacing.SM) / cols;
        int ch = Math.min(64, (v[2].h() - (rows - 1) * Spacing.SM) / rows);
        for (int i = 0; i < modes.length; i++) {
            int cx = v[2].x() + (i % cols) * (cw + Spacing.SM);
            int cy = v[2].y() + (i / cols) * (ch + Spacing.SM);
            layer.add(new ModeCard(modes[i])).setBounds(Rect.of(cx, cy, cw, ch));
        }
        int bw = Math.min(Spacing.BUTTON_WIDTH, (v[4].w() - 2 * Spacing.SM) / 3);
        layer.add(new UIButton(shapesLabel(), this::cycleShapes)
                        .style(UIButton.Style.DARK)
                        .icon(UIIcon.SHAPE_DIAMOND))
                .setBounds(Rect.of(v[4].x(), v[4].y(), bw, v[4].h()));
        layer.add(new UIButton(Component.translatable("pwp_core.color_vision.keep_normal"), this::keepNormal)
                        .style(UIButton.Style.DARK))
                .setBounds(Rect.of(v[4].right() - 2 * bw - Spacing.SM, v[4].y(), bw, v[4].h()));
        layer.add(new UIButton(Component.translatable("pwp_core.ui_settings.done"), this::save)
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK))
                .setBounds(Rect.of(v[4].right() - bw, v[4].y(), bw, v[4].h()));
    }

    private List<FormattedCharSequence> introLines(Font font, int w) {
        return UIDraw.wrap(font, Component.translatable("pwp_core.color_vision.intro"), Math.max(1, w), 3);
    }

    private Component shapesLabel() {
        return Component.translatable(
                "pwp_core.color_vision.shapes",
                Component.translatable(
                        "pwp_core.ui_settings.team_shapes." + shapes.name().toLowerCase(Locale.ROOT)));
    }

    private void cycleShapes() {
        TeamShape.Mode[] all = TeamShape.Mode.values();
        shapes = all[(shapes.ordinal() + 1) % all.length];
        applyPreview();
        rebuildWidgets();
    }

    private void keepNormal() {
        selected = ColorVision.NORMAL;
        shapes = TeamShape.Mode.AUTO;
        save();
    }

    private void save() {
        TeamColors.endPreview();
        CoreUiSettings.COLOR_VISION.set(selected);
        CoreUiSettings.TEAM_SHAPES.set(shapes);
        UiSettingsFile.saveIfDirty();
        FirstRun.markAsked(FIRST_RUN_ID);
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        PWPPauseScreen.renderMenuBackground(g, width, height);
        Font font = PWPTheme.Fonts.display();
        Fit.Density d = PWPChrome.density(width, height);
        PWPChrome.topBar(g, font, width, d, 1F, title);
        UIDraw.lines(g, font, introLines(font, intro.w()), intro, false, PWPTheme.Text.BODY, false);
        renderLegend(g, font);
        layer.render(g, mouseX, mouseY, partialTick, width, height);
        renderLive(g, font);
    }

    /** Легенда: форма и подпись каждой отметки в цветах выбранного режима. */
    private void renderLegend(GuiGraphics g, Font font) {
        TeamPalette p = paletteOf(selected);
        int x = legend.x();
        int s = font.lineHeight;
        for (Relation r : SAMPLE) {
            TeamColors.drawShapeAlways(g, r, x, legend.y(), s, p.mark(r));
            Component label = Component.translatable(
                    "pwp_core.color_vision.rel." + r.name().toLowerCase(Locale.ROOT));
            UIDraw.text(g, font, label, x + s + Spacing.XS, legend.y() + 1, PWPTheme.Text.SECONDARY, false);
            x += s + Spacing.XS + font.width(label) + 2 * Spacing.SM;
        }
    }

    /** Живые значки карты: те же текстуры, что рисует карта, перекрашенные под предпросмотр. */
    private void renderLive(GuiGraphics g, Font font) {
        UIDraw.glass(g, live, 1F, false);
        int y = live.y() + Spacing.SM;
        UIDraw.text(
                g,
                font,
                Component.translatable("pwp_core.color_vision.live"),
                live.x() + Spacing.SM,
                y,
                PWPTheme.Text.SECONDARY,
                false);
        int iy = y + font.lineHeight + Spacing.XS;
        int x = live.x() + Spacing.SM;
        for (int gi = 0; gi < LIVE.length; gi++) {
            for (String name : LIVE[gi]) {
                ResourceLocation tex = new ResourceLocation("pwpwarfare", "textures/gui/map_icons/" + name + ".png");
                g.blit(tex, x, iy, 20, 20, 0, 0, 64, 64, 64, 64);
                x += 22;
            }
            Component label = Component.translatable(
                    "pwp_core.color_vision.rel." + LIVE_REL[gi].name().toLowerCase(Locale.ROOT));
            UIDraw.text(g, font, label, x + 2, iy + (20 - font.lineHeight) / 2 + 1, PWPTheme.Text.MUTED, false);
            x += font.width(label) + 3 * Spacing.SM;
        }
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
    public boolean shouldCloseOnEsc() {
        return !firstRun;
    }

    @Override
    public void onClose() {
        // Esc при изменённом выборе сохраняет его, как кнопка «Готово»; при неизменённом — просто назад.
        if (selected != initialVision || shapes != initialShapes) {
            save();
            return;
        }
        TeamColors.endPreview();
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    public void removed() {
        TeamColors.endPreview();
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return parent == null || parent.isPauseScreen();
    }

    /** Карточка режима: название и образцы отметок в цветах и формах этого режима. */
    private final class ModeCard extends UIWidget {
        private final ColorVision mode;

        ModeCard(ColorVision mode) {
            super(0, 0, 0, 0);
            this.mode = mode;
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            Font font = PWPTheme.Fonts.display();
            Rect c = Rect.of(x, y, width, height);
            boolean sel = mode == selected;
            boolean hover = isMouseOver(mouseX, mouseY);
            UIDraw.glass(g, c, 1F, sel);
            if (sel) UIDraw.accentBar(g, c.x(), c.y(), c.h(), Spacing.ACCENT_BAR, PWPTheme.Colors.ACCENT);
            UIDraw.outline(g, c, sel ? PWPTheme.Colors.ACCENT : hover ? PWPTheme.Colors.BORDER_LIGHT : 0);
            Component name = Component.translatable(
                    "pwp_core.ui_settings.color_vision." + mode.name().toLowerCase(Locale.ROOT));
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, name, c.w() - 2 * Spacing.SM),
                    c.x() + Spacing.SM + (sel ? Spacing.ACCENT_BAR : 0),
                    c.y() + Spacing.XS + 1,
                    sel ? PWPTheme.Text.HEADING : PWPTheme.Text.BODY,
                    true);
            TeamPalette p = paletteOf(mode);
            int s = Math.max(8, Math.min(16, c.h() - font.lineHeight - 3 * Spacing.XS - 2));
            int sx = c.x() + Spacing.SM + (sel ? Spacing.ACCENT_BAR : 0);
            int sy = c.bottom() - s - Spacing.XS - 1;
            for (Relation r : SAMPLE) {
                TeamColors.drawShapeAlways(g, r, sx, sy, s, p.mark(r));
                sx += s + Spacing.SM;
            }
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            if (button != 0 || !isMouseOver(mx, my)) return false;
            selected = mode;
            applyPreview();
            return true;
        }
    }
}
