package com.pwp.coreclient.gui.devtest;

import com.mojang.blaze3d.platform.InputConstants;
import com.pwp.coreclient.gui.screens.PWPRotatingBackground;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Meaning;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.ui.KeyNames;
import com.pwp.coreclient.ui.ScreenScale;
import com.pwp.coreclient.ui.UIAudit;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIFlatColumn;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UIListRow;
import com.pwp.coreclient.ui.UIType;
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
 * Образец этапа 0 «как Squad» ({@code core.type_scale}): плотный экран ({@link ScreenScale.Dense} — GUI не крупнее 2)
 * из новых кирпичей кита. Три колонки как у деплоя Squad (A_0820_deploy.jpg): «Отряды» — строки списка ({@link
 * UIListRow}: наведение, выбранная, недоступная), «Выбор роли» — роли текста ({@link UIType}) и цвета по смыслу
 * ({@link Meaning}), «Кнопки» — три уровня кнопок, подсказка действия и карточка запроса ({@link HudPrompt}). Главная
 * кнопка — одна, справа внизу. Пакетов нет.
 */
@OnlyIn(Dist.CLIENT)
public class TypeScaleDemoScreen extends Screen implements ScreenScale.Dense {
    private final UILayer layer = new UILayer();
    private Rect eventR = Rect.of(0, 0, 0, 0);
    private Rect[] cols = new Rect[0];
    private Rect footR = Rect.of(0, 0, 0, 0);
    private Rect squadsBody = Rect.of(0, 0, 0, 0);
    private Rect rolesBody = Rect.of(0, 0, 0, 0);
    private Rect buttonsBody = Rect.of(0, 0, 0, 0);
    private int selected = 1;
    /** Скрыто строк отрядов (под «…и ещё N») и верх этой строки. */
    private int hiddenSquads;

    private int moreY;
    /** Низ последней строки кнопок — под ним подсказки. */
    private int buttonsEnd;

    private final List<UIListRow> rows = new ArrayList<>();

    public TypeScaleDemoScreen() {
        super(Component.translatable("pwp_ui.demo.title"));
    }

    private static boolean longs() {
        return UiGallery.longStrings();
    }

    private static Component t(String key) {
        return Component.translatable(key);
    }

    @Override
    protected void init() {
        layer.clear();
        rows.clear();
        // разметка — шаблон А свода (GridGuide): поле 1,5 %, шапка 15 %, колонки 25,5 / 21,5 / 52, низ с 94 %
        int m = GridGuide.margin(width);
        int gap = GridGuide.gap(width);
        // шапка вмещает «событие» и подзаголовок под ним: на 854×480 подзаголовок ложился на подписи колонок
        // (проверка 02.12)
        int headH = Math.max(
                m + UIType.lineHeight(font, UIType.Role.EVENT, height) + Spacing.XXS + font.lineHeight + Spacing.XS,
                GridGuide.headerBottom(height));
        eventR = Rect.of(m, m, width - 2 * m, headH - m);
        // нижняя полоса — до поля экрана (кнопка у самого края заходила в поле, проверка 02.12), колонки — над ней
        int footH = Math.max(Styles.Control.SQUAD_BUTTON_H, font.lineHeight);
        int footTop = Math.min(GridGuide.footerTop(height), height - m - footH);
        Rect body = Rect.of(m, headH, width - 2 * m, Math.max(40, footTop - headH - gap));
        cols = GridGuide.columns(body, gap, GridGuide.COLUMNS_A);
        footR = Rect.of(m, footTop, width - 2 * m, footH);
        squadsBody = UIFlatColumn.bodyOf(cols[0], font);
        rolesBody = UIFlatColumn.bodyOf(cols[1], font);
        buttonsBody = UIFlatColumn.bodyOf(cols[2], font);

        // колонка «Отряды»: строки списка (пустые данные — пустое состояние)
        if (!UiGallery.emptyData()) {
            String[][] squads = {
                {"Альфа", "Sgt. Boris", "2/9"},
                {longs() ? WarfareLong.RU : "Браво", "HanzoStyle", "5/9"},
                {"Командование", "Офицер", "1/1"},
                {"Танкисты", "MaxPower", "FULL"},
                {"Дельта", "—", "0/9"}
            };
            if (UiGallery.maxRows()) {
                // «максимум строк»: 20 отрядов — колонка показывает сколько влезает и «…и ещё N» на своей строке
                String[][] many = new String[20][];
                for (int i = 0; i < many.length; i++) many[i] = squads[i % squads.length];
                squads = many;
            }
            int rh = UIListRow.preferredHeight(true);
            int y = squadsBody.y();
            int fit = Math.max(0, (squadsBody.h() + Spacing.XXS) / (rh + Spacing.XXS));
            // резерв под «…и ещё N» (свод, раздел 24 п. 5): если все не влезут — на строку меньше
            int show = squads.length <= fit ? squads.length : Math.max(0, fit - 1);
            hiddenSquads = squads.length - show;
            for (int i = 0; i < show; i++) {
                int idx = i;
                boolean full = "FULL".equals(squads[i][2]);
                UIListRow row = new UIListRow(Component.literal((i + 1) + "  " + squads[i][0]), () -> select(idx))
                        .subtitle(Component.literal(squads[i][1]))
                        .value(Component.literal(squads[i][2]), full ? Meaning.FORBIDDEN : PWPTheme.Text.SECONDARY)
                        .dot(i == 0 ? Meaning.SQUAD_OWN : Meaning.TEAM)
                        .selected(i == selected);
                row.setEnabled(!full);
                row.setBounds(Rect.of(squadsBody.x(), y, squadsBody.w(), rh));
                rows.add(layer.add(row));
                y += rh + Spacing.XXS;
            }
            moreY = y;
        } else hiddenSquads = 0;

        // колонка «Кнопки»: три уровня (+ прежние ACCENT/PRIMARY/DARK для сравнения). Раскладка — по ширине подписи,
        // не по равным долям: на 854×480 пары резали «Правила сер…»/«ВСТУПИ…» (проверка 02.12) — не влезла в строку
        // — переносится на следующую
        int bh = Math.max(14, font.lineHeight + 7);
        UIButton disabled = new UIButton(caps("pwp_ui.demo.btn.outline"), () -> {}).style(UIButton.Style.OUTLINE);
        disabled.setEnabled(false);
        List<UIButton> demo = List.of(
                new UIButton(caps("pwp_ui.demo.btn.outline"), () -> {}).style(UIButton.Style.OUTLINE),
                new UIButton(caps("pwp_ui.demo.btn.outline_selected"), () -> {})
                        .style(UIButton.Style.OUTLINE)
                        .selected(true),
                new UIButton(t("pwp_ui.demo.btn.link"), () -> {})
                        .style(UIButton.Style.LINK)
                        .align(Align.START),
                new UIButton(caps("pwp_ui.demo.btn.accent"), () -> {}).style(UIButton.Style.ACCENT),
                new UIButton(Component.literal("PRIMARY"), () -> {}).style(UIButton.Style.PRIMARY),
                new UIButton(Component.literal("DARK"), () -> {}).style(UIButton.Style.DARK),
                new UIButton(Component.literal("GHOST"), () -> {}).style(UIButton.Style.GHOST),
                disabled,
                new UIButton(caps("pwp_ui.demo.btn.outline_selected"), () -> {}).style(UIButton.Style.JOIN));
        int bx = buttonsBody.x(), by = buttonsBody.y();
        for (UIButton btn : demo) {
            boolean join = btn == demo.get(demo.size() - 1);
            int w = Math.min(buttonsBody.w(), join ? btn.rowWidth() : btn.squadWidth());
            int h = join ? Styles.Control.ROW_BUTTON_H : bh;
            if (bx > buttonsBody.x() && bx + w > buttonsBody.right()) {
                bx = buttonsBody.x();
                by += bh + Spacing.XXS;
            }
            if (by + h > buttonsBody.bottom()) break;
            btn.setBounds(Rect.of(bx, by, w, h));
            layer.add(btn);
            bx += w + Spacing.XS;
        }
        buttonsEnd = by + bh;

        // главная кнопка — одна, справа внизу (свод, раздел 6: 125–140 × 20)
        UIButton actionBtn = new UIButton(caps("pwp_ui.demo.btn.action"), () -> {}).style(UIButton.Style.ACTION);
        int aw = actionBtn.actionWidth();
        int ah = Styles.Control.SQUAD_BUTTON_H;
        actionBtn.setBounds(Rect.of(footR.right() - aw, footR.y() + (footR.h() - ah) / 2, aw, ah));
        layer.add(actionBtn);
    }

    private static Component caps(String key) {
        return UIType.caps(Component.translatable(key));
    }

    private void select(int idx) {
        selected = idx;
        for (int i = 0; i < rows.size(); i++) rows.get(i).selected(i == idx);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        PWPRotatingBackground.render(g, 0, 0, width, height);
        if (cols.length < 3) return;
        // «событие» ×4 (×3 на тесном экране) + название ×2 — в шапке
        Component event = longs() ? Component.literal(WarfareLong.RU) : t("pwp_ui.demo.event");
        int evW = UIType.width(font, event, UIType.Role.EVENT, height);
        UIType.Role evRole = evW <= eventR.w() ? UIType.Role.EVENT : UIType.Role.TITLE;
        UIType.draw(g, font, event, evRole, eventR.x(), eventR.y(), height, PWPTheme.Colors.ACCENT, 1F);
        int titleY = eventR.y() + UIType.lineHeight(font, evRole, height) + Spacing.XXS;
        UIDraw.text(g, font, t("pwp_ui.demo.title"), eventR.x(), titleY, PWPTheme.Text.SECONDARY, false);

        UIFlatColumn.draw(g, font, cols[0], t("pwp_ui.demo.col.squads"), Component.literal(rows.size() + "/" + 5), 1F);
        UIFlatColumn.draw(g, font, cols[1], t("pwp_ui.demo.col.roles"), 1F);
        UIFlatColumn.draw(g, font, cols[2], t("pwp_ui.demo.col.buttons"), 1F);
        if (hiddenSquads > 0) {
            UIAudit.kind(com.pwp.coreclient.ui.layout.LayoutAudit.Kind.MORE);
            UIDraw.text(
                    g,
                    font,
                    Component.translatable("pwp_ui.demo.more", hiddenSquads),
                    squadsBody.x(),
                    moreY + (Styles.Row.H - font.lineHeight) / 2,
                    PWPTheme.Text.SECONDARY,
                    false);
            UIAudit.kind(null);
        }
        if (rows.isEmpty()) {
            UIFlatColumn.emptyLine(g, font, squadsBody, t("pwp_ui.demo.empty"), 1F);
        }
        renderRoles(g);
        renderPrompts(g);
        // низ: что сейчас за масштаб (образец решения №1)
        int scale = (int) Math.round(Minecraft.getInstance().getWindow().getGuiScale());
        UIDraw.text(
                g,
                font,
                Component.translatable("pwp_ui.demo.dense", scale),
                footR.x(),
                footR.y() + (footR.h() - font.lineHeight) / 2 + 1,
                PWPTheme.Text.SECONDARY,
                false);
        layer.render(g, mx, my, pt, width, height);
    }

    /** Колонка «Выбор роли»: название ×2, основной ×1, второстепенный, затем таблица цветов по смыслу. */
    private void renderRoles(GuiGraphics g) {
        Rect r = rolesBody;
        int y = r.y();
        Component role = longs() ? Component.literal(WarfareLong.RU) : t("pwp_ui.demo.role");
        UIType.Role rr =
                UIType.width(font, role, UIType.Role.TITLE, height) <= r.w() ? UIType.Role.TITLE : UIType.Role.BODY;
        UIType.draw(g, font, role, rr, r.x(), y, height, 1F);
        y += UIType.lineHeight(font, rr, height) + Spacing.XS;
        for (var line : UIDraw.wrap(font, t("pwp_ui.demo.body"), r.w(), 2)) {
            UIDraw.text(g, font, line, r.x(), y, PWPTheme.Text.PRIMARY, false);
            y += font.lineHeight + PWPTheme.Text.LINE_GAP;
        }
        for (var line : UIDraw.wrap(font, t("pwp_ui.demo.secondary"), r.w(), 2)) {
            UIDraw.text(g, font, line, r.x(), y, PWPTheme.Text.SECONDARY, false);
            y += font.lineHeight + PWPTheme.Text.LINE_GAP;
        }
        y += Spacing.XS;
        // подпись таблицы — переносом в ширину колонки: на 854×480 «ЦВЕТА ПО СМЫСЛУ» вылезала на кнопки соседней
        // колонки (проверка 02.12)
        for (var line : UIDraw.wrap(font, caps("pwp_ui.demo.col.colors"), r.w(), 2)) {
            UIDraw.text(g, font, line, r.x(), y, PWPTheme.Text.PRIMARY, false);
            y += font.lineHeight + PWPTheme.Text.LINE_GAP;
        }
        y += Spacing.XXS - PWPTheme.Text.LINE_GAP;
        UIDraw.accentBarH(g, r.x(), y, r.w(), 1, PWPTheme.Styles.Glass.BORDER);
        y += Spacing.XXS;
        int[] colors = {
            Meaning.SQUAD_OWN,
            Meaning.TEAM,
            Meaning.ENEMY,
            Meaning.FIRETEAM_B,
            Meaning.FIRETEAM_C,
            Meaning.ORDER,
            Meaning.REQUEST,
            Meaning.SELECTED
        };
        String[] keys = {"squad", "team", "enemy", "ft_b", "ft_c", "order", "request", "selected"};
        int sw = font.lineHeight - 2;
        int colW = r.w() / 2;
        for (int i = 0; i < colors.length; i++) {
            int cx = r.x() + (i % 2) * colW;
            int cy = y + (i / 2) * (font.lineHeight + 2);
            if (cy + font.lineHeight > r.bottom()) break;
            UIDraw.rect(g, Rect.of(cx, cy, sw, sw), colors[i]);
            Component label = UIDraw.ellipsize(font, t("pwp_ui.meaning." + keys[i]), colW - sw - Spacing.XS - 2);
            int tc = i == 1 ? Meaning.TEAM_TEXT : i == 2 ? Meaning.ENEMY_TEXT : colors[i];
            UIDraw.text(g, font, label, cx + sw + Spacing.XS, cy, tc, false);
        }
    }

    /** Под кнопками: подсказка действия (лопата у постройки) и карточка запроса. */
    private void renderPrompts(GuiGraphics g) {
        Rect r = buttonsBody;
        int y = buttonsEnd + Spacing.SM;
        Minecraft mc = Minecraft.getInstance();
        List<HudPrompt.Row> prompt = List.of(
                HudPrompt.Row.of(KeyNames.of(mc.options.keyUse), t("pwp_ui.demo.prompt.build")),
                HudPrompt.Row.of(KeyNames.of(mc.options.keyAttack), t("pwp_ui.demo.prompt.unbuild")));
        Component title = t("pwp_ui.demo.prompt.title");
        float progress = (System.currentTimeMillis() % 3000L) / 3000F;
        int ph = HudPrompt.actionHeight(font, title, prompt.size(), progress);
        if (y + ph <= r.bottom()) {
            HudPrompt.action(g, font, r.x(), y, title, prompt, progress, 1F);
            y += ph + Spacing.SM;
        }
        Component reqTitle = t("pwp_ui.demo.request.title");
        Component reqSub = Component.literal(longs() ? WarfareLong.UK : "alasady381");
        int rh = HudPrompt.requestHeight(font, reqSub);
        if (y + rh <= r.bottom()) {
            HudPrompt.request(
                    g,
                    font,
                    r.x(),
                    y,
                    Math.min(r.w(), HudTheme.REQUEST_W),
                    reqTitle,
                    reqSub,
                    KeyNames.of(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_PAGE_UP)),
                    KeyNames.of(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_PAGE_DOWN)),
                    1F);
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
    public boolean isPauseScreen() {
        return false;
    }

    /** Длинные строки галереи (как WarfareUiFixtures.LONG_RU/UK). */
    private static final class WarfareLong {
        static final String RU = "Штурмовик-гранатомётчик тяжёлой огневой поддержки с биноклем";
        static final String UK = "Штурмовик-гранатометник важкої вогневої підтримки з біноклем";
    }
}
