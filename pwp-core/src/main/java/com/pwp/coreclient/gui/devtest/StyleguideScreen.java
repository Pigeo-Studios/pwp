package com.pwp.coreclient.gui.devtest;

import com.mojang.blaze3d.platform.InputConstants;
import com.pwp.coreclient.gui.screens.PWPRotatingBackground;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Meaning;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.ui.KeyNames;
import com.pwp.coreclient.ui.ScreenScale;
import com.pwp.coreclient.ui.UIBanner;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIChoice;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIFlatColumn;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UIIconCell;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UIListRow;
import com.pwp.coreclient.ui.UIProgressBar;
import com.pwp.coreclient.ui.UISlider;
import com.pwp.coreclient.ui.UITabs;
import com.pwp.coreclient.ui.UITextField;
import com.pwp.coreclient.ui.UIToast;
import com.pwp.coreclient.ui.UIToggle;
import com.pwp.coreclient.ui.UITooltip;
import com.pwp.coreclient.ui.UIType;
import com.pwp.coreclient.ui.hud.HudChip;
import com.pwp.coreclient.ui.hud.HudPrompt;
import com.pwp.coreclient.ui.hud.HudTheme;
import com.pwp.coreclient.ui.layout.Align;
import com.pwp.coreclient.ui.layout.GridGuide;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;

/**
 * Витрина дизайн-системы {@code core.styleguide} (UI_DESIGN_SYSTEM, раздел 14): все компоненты раздела 6 во всех
 * состояниях — эталон, который проверяется раньше экранов. Плотный экран ({@link ScreenScale.Dense}, GUI ≤ 2).
 *
 * <p>Разделы: кнопки (шесть видов × пять состояний), вкладки, строки списка (пять состояний), ячейки роли и пустая
 * колонка, текст и цвета, поля и HUD (поле, переключатель, ползунок, выбор, прогресс, подсказка действия, срочная
 * подсказка, карточка запроса, фишки, тултип). Широкий экран — четыре плоские колонки и баннер события сверху; узкий
 * (минимальное окно 854 × 480 при GUI 2 = 427 × 240) — по одному разделу, вкладки разделов сверху: весь лист туда не
 * помещается без наложений (проверка 02.12). Слева внизу «назад», справа — единственная кнопка действия, обе внутри
 * поля экрана. Радиальное меню — {@code warfare.radial.folder} (pwp-game). Пакетов нет.
 */
@OnlyIn(Dist.CLIENT)
public class StyleguideScreen extends Screen implements ScreenScale.Dense {
    private static final UIButton.Style[] STYLES = {
        UIButton.Style.ACCENT,
        UIButton.Style.ACTION,
        UIButton.Style.JOIN,
        UIButton.Style.OUTLINE,
        UIButton.Style.LINK,
        UIButton.Style.DARK
    };
    private static final String[] STYLE_KEYS = {"accent", "action", "join", "outline", "link", "dark"};
    private static final String[] STATE_KEYS = {"normal", "hover", "selected", "disabled", "urgent"};

    /** Разделы витрины (в узком режиме — страницы). */
    private static final String[] PAGES = {"buttons", "tabs", "lists", "cells", "text", "fields"};

    private static final int BUTTONS = 0, TABS = 1, LISTS = 2, CELLS = 3, TEXT = 4, FIELDS = 5;
    /** Уже этого контент — узкий режим (страницы). */
    private static final int WIDE_MIN_W = 600;

    private static final int WIDE_MIN_H = 300;

    private final UILayer layer = new UILayer();
    private final Rect[] section = new Rect[PAGES.length];
    private final List<Rect> columns = new ArrayList<>();
    private final List<String> columnKeys = new ArrayList<>();
    private boolean narrow;
    private int page;
    private int bannerY;
    private Rect buttonsGrid = Rect.of(0, 0, 0, 0);
    private int buttonsLabelW;
    private Rect controlsR;
    private boolean toggle = true;
    private double slider = 0.6;
    private int choice;

    public StyleguideScreen() {
        super(Component.translatable("pwp_ui.sg.title"));
    }

    private static Component t(String key) {
        return Component.translatable(key);
    }

    private static Component caps(String key) {
        return UIType.caps(Component.translatable(key));
    }

    private static boolean longs() {
        return UiGallery.longStrings();
    }

    @Override
    protected void init() {
        layer.clear();
        columns.clear();
        columnKeys.clear();
        java.util.Arrays.fill(section, null);
        controlsR = null;
        int m = GridGuide.margin(width);
        int gap = GridGuide.gap(width);
        int titleH = UIType.lineHeight(font, UIType.Role.TITLE, height);
        int footH = Styles.Control.SQUAD_BUTTON_H;
        // низ: кнопки внутри поля экрана (низ кнопки = высота − поле), контент — над ними
        int footY = height - m - footH;
        int contentBottom = Math.min(GridGuide.footerTop(height), footY) - gap;
        narrow = width - 2 * m < WIDE_MIN_W || height < WIDE_MIN_H;
        bannerY = m + titleH + Spacing.XS;
        int contentTop =
                narrow ? bannerY : Math.max(GridGuide.headerBottom(height), bannerY + UIBanner.height(height) + gap);
        Rect content = Rect.of(m, contentTop, width - 2 * m, Math.max(40, contentBottom - contentTop));
        if (narrow) {
            // вкладки разделов + одна колонка на весь контент
            List<Component> labels = new ArrayList<>();
            for (String p : PAGES) labels.add(t("pwp_ui.sg.page." + p));
            int th = Styles.NavTab.SECOND_H;
            UITabs pages = new UITabs(content.x(), content.y(), content.w(), labels, i -> {
                page = i;
                init(minecraft, width, height);
            });
            pages.setBounds(Rect.of(content.x(), content.y(), content.w(), th));
            pages.select(page, false);
            layer.add(pages);
            Rect col = Rect.of(content.x(), content.y() + th + Spacing.XS, content.w(), content.h() - th - Spacing.XS);
            columns.add(col);
            columnKeys.add("pwp_ui.sg.page." + PAGES[page]);
            section[page] = UIFlatColumn.bodyOf(col, font);
        } else {
            Rect[] cols = GridGuide.columns(content, gap, 28, 24, 20, 28);
            String[] keys = {"buttons", "lists", "text", "controls"};
            for (int i = 0; i < cols.length; i++) {
                columns.add(cols[i]);
                columnKeys.add("pwp_ui.sg.col." + keys[i]);
            }
            Rect b0 = UIFlatColumn.bodyOf(cols[0], font);
            int buttonsH = buttonsHeight();
            section[BUTTONS] = b0.top(Math.min(b0.h(), buttonsH));
            section[TABS] = Rect.of(
                    b0.x(), b0.y() + buttonsH + Spacing.LG, b0.w(), Math.max(0, b0.h() - buttonsH - Spacing.LG));
            Rect b1 = UIFlatColumn.bodyOf(cols[1], font);
            int listsH = 5 * (Styles.Row.H + Spacing.XXS);
            section[LISTS] = b1.top(Math.min(b1.h(), listsH));
            section[CELLS] =
                    Rect.of(b1.x(), b1.y() + listsH + Spacing.LG, b1.w(), Math.max(0, b1.h() - listsH - Spacing.LG));
            section[TEXT] = UIFlatColumn.bodyOf(cols[2], font);
            section[FIELDS] = UIFlatColumn.bodyOf(cols[3], font);
        }
        if (section[BUTTONS] != null) buildButtons(section[BUTTONS]);
        if (section[TABS] != null) buildTabs(section[TABS]);
        if (section[LISTS] != null) buildLists(section[LISTS]);
        if (section[FIELDS] != null) buildFields(section[FIELDS]);

        // низ: «назад» слева, одна кнопка действия справа — внутри поля экрана
        UIButton back = new UIButton(t("pwp_ui.sg.back"), this::onClose)
                .style(UIButton.Style.LINK)
                .align(Align.START);
        back.setBounds(
                Rect.of(m, footY + (footH - Styles.Control.LINK_H) / 2, back.squadWidth(), Styles.Control.LINK_H));
        layer.add(back);
        UIButton action = new UIButton(caps("pwp_ui.sg.action"), () -> {}).style(UIButton.Style.ACTION);
        int aw = action.actionWidth();
        action.setBounds(Rect.of(width - m - aw, footY, aw, footH));
        layer.add(action);

        // тост — только на широком: на узком ему негде встать, не закрыв вкладки разделов или кнопки
        if (!narrow) UIToast.show("pwp_ui.sg.toast", t("pwp_ui.sg.toast"), UIToast.Kind.INFO, 60_000L);
    }

    private int buttonsHeight() {
        return font.lineHeight + Spacing.XS + STYLES.length * (Styles.Control.ROW_BUTTON_H + Spacing.XS);
    }

    /** Кнопки: шесть видов × пять состояний (строки, которые не помещаются по высоте, не ставятся). */
    private void buildButtons(Rect b) {
        buttonsLabelW = 0;
        for (String k : STYLE_KEYS) buttonsLabelW = Math.max(buttonsLabelW, font.width(t("pwp_ui.sg.style." + k)));
        buttonsLabelW = Math.min(buttonsLabelW + Spacing.XS, b.w() / 3);
        int bh = Styles.Control.ROW_BUTTON_H;
        int rowStep = bh + Spacing.XS;
        int gridTop = b.y() + font.lineHeight + Spacing.XS; // строка подписей состояний
        buttonsGrid = Rect.of(b.x() + buttonsLabelW, gridTop, b.w() - buttonsLabelW, STYLES.length * rowStep);
        int cellW = (buttonsGrid.w() - (STATE_KEYS.length - 1) * Spacing.XXS) / STATE_KEYS.length;
        for (int si = 0; si < STYLES.length; si++) {
            int y = gridTop + si * rowStep;
            if (y + bh > b.bottom()) break;
            for (int st = 0; st < STATE_KEYS.length; st++) {
                UIButton btn = new UIButton(caps("pwp_ui.sg.ok"), () -> {})
                        .style(STYLES[si])
                        .hoverPreview(st == 1)
                        .selected(st == 2)
                        .urgent(st == 4);
                btn.setEnabled(st != 3);
                btn.setBounds(Rect.of(buttonsGrid.x() + st * (cellW + Spacing.XXS), y, cellW, bh));
                layer.add(btn);
            }
        }
    }

    /** Вкладки: верхняя навигация (лестница ширины TabFit) и вкладки раздела. */
    private void buildTabs(Rect b) {
        if (b.h() < Styles.NavTab.H + Spacing.SM + Styles.NavTab.SECOND_H) return;
        List<Component> tabLabels =
                List.of(t("pwp_ui.sg.tab.deploy"), t("pwp_ui.sg.tab.teams"), t("pwp_ui.sg.tab.rules"));
        UITabs nav = new UITabs(b.x(), b.y(), b.w(), tabLabels, i -> {}).nav(true);
        nav.setBounds(Rect.of(b.x(), b.y(), Math.min(b.w(), nav.preferredWidth()), Styles.NavTab.H));
        layer.add(nav);
        int sy = b.y() + Styles.NavTab.H + Spacing.SM;
        UITabs sec = new UITabs(b.x(), sy, b.w(), tabLabels, i -> {});
        sec.setBounds(Rect.of(b.x(), sy, b.w(), Styles.NavTab.SECOND_H));
        sec.select(1, false);
        layer.add(sec);
    }

    /** Строки списка: пять состояний (те, что не помещаются по высоте, не ставятся). */
    private void buildLists(Rect l) {
        String[] names = {
            "1  Альфа",
            longs() ? "2  Штурмовая группа «Северный рубеж» особого назначения" : "2  Браво",
            "3  Чарли",
            "4  Танкисты",
            "5  Дельта"
        };
        int rh = narrow && 5 * (Styles.Row.H + Spacing.XXS) > l.h() ? Styles.Row.H_DENSE : Styles.Row.H;
        int step = rh + (narrow ? 0 : Spacing.XXS);
        for (int i = 0; i < 5; i++) {
            int y = l.y() + i * step;
            if (y + rh > l.bottom()) break;
            UIListRow row = new UIListRow(Component.literal(names[i]), () -> {})
                    .subtitle(t("pwp_ui.sg.state." + STATE_KEYS[i]))
                    .value(Component.literal(i == 3 ? "9/9" : (i + 2) + "/9"), PWPTheme.Text.SECONDARY)
                    .icon(UIIcon.DIRECT_COMBAT, i == 0 ? Meaning.SQUAD_OWN : Styles.Row.TEXT)
                    .hoverPreview(i == 1)
                    .selected(i == 2)
                    .urgent(i == 4);
            row.setEnabled(i != 3);
            row.setBounds(Rect.of(l.x(), y, l.w(), rh));
            layer.add(row);
        }
    }

    /** Поля и переключатели; под ними — HUD-компоненты (рисуются в render). */
    private void buildFields(Rect c) {
        int fh = 16;
        int y = c.y();
        if (y + fh + Spacing.XS + Spacing.SWITCH_H + Spacing.XS + Spacing.VOTE_BAR_H > c.bottom()) return;
        UITextField field = new UITextField(t("pwp_ui.sg.field"), 32);
        field.setBounds(Rect.of(c.x(), y, c.w(), fh));
        layer.add(field);
        y += fh + Spacing.XS;
        int third = (c.w() - 2 * Spacing.XS) / 3;
        UIToggle tg = new UIToggle(() -> toggle, () -> toggle = !toggle);
        tg.setBounds(Rect.of(c.x(), y, Spacing.SWITCH_W, Spacing.SWITCH_H));
        layer.add(tg);
        UISlider sl =
                new UISlider(() -> slider, v -> slider = v, () -> Component.literal(Math.round(slider * 100) + "%"));
        sl.setBounds(Rect.of(c.x() + Spacing.SWITCH_W + Spacing.SM, y, third + Spacing.SM, Spacing.SWITCH_H));
        layer.add(sl);
        UIChoice ch = new UIChoice(
                () -> t(choice % 2 == 0 ? "pwp_ui.sg.choice.normal" : "pwp_ui.sg.choice.compact"), d -> choice += d);
        ch.setBounds(Rect.of(c.right() - third, y, third, Spacing.SWITCH_H));
        layer.add(ch);
        y += Spacing.SWITCH_H + Spacing.XS;
        UIProgressBar bar = new UIProgressBar(0, 0, 0, 0).progress(0.62F, false);
        bar.setBounds(Rect.of(c.x(), y, c.w(), Spacing.VOTE_BAR_H));
        layer.add(bar);
        y += Spacing.VOTE_BAR_H + Spacing.LG;
        controlsR = Rect.of(c.x(), y, c.w(), Math.max(0, c.bottom() - y));
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        PWPRotatingBackground.render(g, 0, 0, width, height);
        if (columns.isEmpty()) return;
        int m = GridGuide.margin(width);
        UIType.draw(g, font, UIType.caps(title), UIType.Role.TITLE, m, m, height, PWPTheme.Text.PRIMARY, 1F);
        if (!narrow) {
            UIBanner.draw(
                    g,
                    font,
                    width,
                    height,
                    bannerY,
                    t("pwp_ui.demo.event"),
                    longs()
                            ? Component.literal("Штурмовик-гранатомётчик тяжёлой огневой поддержки")
                            : t("pwp_ui.sg.banner"),
                    PWPTheme.Colors.ACCENT,
                    1F);
        }
        for (int i = 0; i < columns.size(); i++) UIFlatColumn.draw(g, font, columns.get(i), t(columnKeys.get(i)), 1F);
        if (section[BUTTONS] != null) renderButtonLabels(g, section[BUTTONS]);
        if (section[CELLS] != null) renderCells(g, section[CELLS]);
        if (section[TEXT] != null) renderText(g, section[TEXT]);
        layer.render(g, mx, my, pt, width, height);
        if (controlsR != null) renderHud(g, controlsR);
    }

    /** Подписи столбцов состояний и строк видов кнопок (только у поставленных строк). */
    private void renderButtonLabels(GuiGraphics g, Rect b) {
        int cellW = (buttonsGrid.w() - (STATE_KEYS.length - 1) * Spacing.XXS) / STATE_KEYS.length;
        for (int st = 0; st < STATE_KEYS.length; st++) {
            Component c = UIDraw.ellipsize(font, t("pwp_ui.sg.state." + STATE_KEYS[st]), cellW);
            UIDraw.text(
                    g, font, c, buttonsGrid.x() + st * (cellW + Spacing.XXS), b.y(), PWPTheme.Text.SECONDARY, false);
        }
        int rowStep = Styles.Control.ROW_BUTTON_H + Spacing.XS;
        for (int si = 0; si < STYLE_KEYS.length; si++) {
            int rowY = buttonsGrid.y() + si * rowStep;
            if (rowY + Styles.Control.ROW_BUTTON_H > b.bottom()) break;
            int y = rowY + (Styles.Control.ROW_BUTTON_H - font.lineHeight) / 2 + 1;
            Component c = UIDraw.ellipsize(font, t("pwp_ui.sg.style." + STYLE_KEYS[si]), buttonsLabelW - Spacing.XS);
            UIDraw.text(g, font, c, b.x(), y, PWPTheme.Text.SECONDARY, false);
        }
    }

    /** Пустая колонка одной серой строкой и ячейки роли в четырёх состояниях (если помещаются). */
    private void renderCells(GuiGraphics g, Rect l) {
        int y = l.y();
        if (y + font.lineHeight > l.bottom()) return;
        UIFlatColumn.emptyLine(g, font, Rect.of(l.x(), y, l.w(), font.lineHeight), t("pwp_ui.demo.empty"), 1F);
        y += font.lineHeight + Spacing.LG;
        int s = Styles.Cell.SIZE;
        if (y + s + 1 + font.lineHeight > l.bottom()) return;
        UIIcon[] icons = {UIIcon.DIRECT_COMBAT, UIIcon.FIRE_SUPPORT, UIIcon.SPECIALIST, UIIcon.SUPPORT};
        UIIconCell.State[] states = UIIconCell.State.values();
        String[] counts = {"1/6", "1/2", "2/2", "0/1"};
        for (int i = 0; i < states.length; i++) {
            Rect r = Rect.of(l.x() + i * (s + Styles.Cell.GAP), y, s, s);
            if (r.right() > l.right()) break;
            UIIconCell.paint(g, font, r, icons[i % icons.length], states[i], 0F, Component.literal(counts[i]), 1F);
        }
    }

    /** «Текст и цвета»: четыре роли и таблица цветов по смыслу (что не помещается по высоте — не рисуется). */
    private void renderText(GuiGraphics g, Rect r) {
        int y = r.y();
        Component ev = t("pwp_ui.demo.event");
        UIType.Role evRole =
                UIType.width(font, ev, UIType.Role.EVENT, height) <= r.w() ? UIType.Role.EVENT : UIType.Role.TITLE;
        if (y + UIType.lineHeight(font, evRole, height) > r.bottom()) return;
        UIType.draw(g, font, ev, evRole, r.x(), y, height, PWPTheme.Colors.ACCENT, 1F);
        y += UIType.lineHeight(font, evRole, height) + Spacing.XS;
        Component title = t("pwp_ui.demo.role");
        UIType.Role tr =
                UIType.width(font, title, UIType.Role.TITLE, height) <= r.w() ? UIType.Role.TITLE : UIType.Role.BODY;
        if (y + UIType.lineHeight(font, tr, height) > r.bottom()) return;
        UIType.draw(g, font, title, tr, r.x(), y, height, 1F);
        y += UIType.lineHeight(font, tr, height) + Spacing.XS;
        for (var line : UIDraw.wrap(font, t("pwp_ui.demo.body"), r.w(), 0)) {
            if (y + font.lineHeight > r.bottom()) return;
            UIDraw.text(g, font, line, r.x(), y, PWPTheme.Text.PRIMARY, false);
            y += font.lineHeight + PWPTheme.Text.LINE_GAP;
        }
        for (var line : UIDraw.wrap(font, t("pwp_ui.demo.secondary"), r.w(), 0)) {
            if (y + font.lineHeight > r.bottom()) return;
            UIDraw.text(g, font, line, r.x(), y, PWPTheme.Text.SECONDARY, false);
            y += font.lineHeight + PWPTheme.Text.LINE_GAP;
        }
        y += Spacing.SM;
        int[] colors = {
            Meaning.SQUAD_OWN, Meaning.TEAM, Meaning.ENEMY, Meaning.FIRETEAM_B,
            Meaning.FIRETEAM_C, Meaning.ORDER, Meaning.REQUEST, Meaning.SELECTED
        };
        String[] keys = {"squad", "team", "enemy", "ft_b", "ft_c", "order", "request", "selected"};
        int sw = font.lineHeight - 1;
        // на узком — цвета в две колонки, чтобы все восемь поместились
        int colCount = narrow ? 2 : 1;
        int colW = r.w() / colCount;
        for (int i = 0; i < colors.length; i++) {
            int cx = r.x() + (i % colCount) * colW;
            int cy = y + (i / colCount) * (font.lineHeight + PWPTheme.Text.LINE_GAP);
            if (cy + font.lineHeight > r.bottom()) break;
            UIDraw.rect(g, Rect.of(cx, cy, sw, sw), colors[i]);
            int tc = i == 1 ? Meaning.TEAM_TEXT : i == 2 ? Meaning.ENEMY_TEXT : PWPTheme.Text.PRIMARY;
            Component label = UIDraw.ellipsize(font, t("pwp_ui.meaning." + keys[i]), colW - sw - Spacing.XS);
            UIDraw.text(g, font, label, cx + sw + Spacing.XS, cy, tc, false);
        }
    }

    /** HUD-компоненты под полями: подсказка действия, срочная подсказка, запрос, фишки, тултип (что помещается). */
    private void renderHud(GuiGraphics g, Rect r) {
        Minecraft mc = Minecraft.getInstance();
        int y = r.y();
        List<HudPrompt.Row> rows = List.of(
                HudPrompt.Row.of(KeyNames.of(mc.options.keyUse), t("pwp_ui.demo.prompt.build")),
                new HudPrompt.Row(KeyNames.of(mc.options.keyAttack), t("pwp_ui.demo.prompt.unbuild"), false));
        Component title = t("pwp_ui.demo.prompt.title");
        float progress = (System.currentTimeMillis() % 3000L) / 3000F;
        int ph = HudPrompt.actionHeight(font, title, rows.size(), progress);
        if (y + ph > r.bottom()) return;
        HudPrompt.action(g, font, r.x(), y, title, rows, progress, 1F);
        y += ph + Spacing.SM;
        // срочная подсказка (перевязка): клавиша + глагол оранжевым
        if (y + HudTheme.PROMPT_KEY > r.bottom()) return;
        int kw = HudPrompt.key(g, font, r.x(), y, KeyNames.of(mc.options.keyHotbarSlots[4]), true, 1F);
        UIDraw.text(
                g,
                font,
                t("pwp_ui.sg.bandage"),
                r.x() + kw + HudTheme.PROMPT_GAP,
                y + (HudTheme.PROMPT_KEY - font.lineHeight) / 2 + 1,
                HudTheme.URGENT_HINT,
                true);
        y += HudTheme.PROMPT_KEY + Spacing.SM;
        Component who = Component.literal(longs() ? "VeryLongNicknameRequester" : "alasady381");
        int rh = HudPrompt.requestHeight(font, who);
        if (y + rh > r.bottom()) return;
        HudPrompt.request(
                g,
                font,
                r.x(),
                y,
                Math.min(r.w(), HudTheme.REQUEST_W),
                t("pwp_ui.demo.request.title"),
                who,
                KeyNames.of(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_PAGE_UP)),
                KeyNames.of(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_PAGE_DOWN)),
                1F);
        y += rh + Spacing.SM;
        if (y + HudTheme.CHIP_H > r.bottom()) return;
        HudChip.chip(g, font, r.x(), y, "300", HudTheme.CHIP_AMMO, 1F);
        HudChip.chip(g, font, r.x() + HudTheme.CHIP_W + Spacing.XS, y, "1200", HudTheme.CHIP_BUILD, 1F);
        y += HudTheme.CHIP_H + Spacing.SM;
        if (y + 3 * font.lineHeight > r.bottom()) return;
        UITooltip.render(
                g,
                new UITooltip.Content(t("pwp_ui.sg.tooltip"), List.of(t("pwp_ui.sg.tooltip_line"))),
                r.x(),
                y,
                width,
                height,
                1F);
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
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // Esc — назад до поля ввода (AGENTS: Esc обрабатывать до делегирования в EditBox)
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (layer.keyPressed(keyCode, scanCode, modifiers)) return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
