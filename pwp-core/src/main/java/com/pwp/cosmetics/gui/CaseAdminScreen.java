package com.pwp.cosmetics.gui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.cosmetics.CaseAdminRules;
import com.pwp.api.cosmetics.CaseGrade;
import com.pwp.api.cosmetics.CaseOdds;
import com.pwp.api.util.Parse;
import com.pwp.coreclient.gui.screens.PWPChrome;
import com.pwp.coreclient.gui.screens.PWPRotatingBackground;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.network.ClientResponseCache;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.CaseAdmin;
import com.pwp.coreclient.network.data.ClientDataResponses;
import com.pwp.coreclient.network.data.DataRequest;
import com.pwp.coreclient.ui.UIBackdrop;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UIScrollArea;
import com.pwp.coreclient.ui.UITextField;
import com.pwp.coreclient.ui.UIToast;
import com.pwp.coreclient.ui.UITooltip;
import com.pwp.coreclient.ui.UIWidget;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Rect;
import com.pwp.coreclient.ui.layout.TextFit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Админ-форма кейсов («Меню PWP» → Админ → «Кейсы», ADMIN+): слева — кейсы и «Новый», в центре — название, цена,
 * «включён» и содержимое (ступень — кнопкой по кругу, вес — «−/+», шанс пересчитывается сразу той же формулой
 * {@link CaseOdds}, что у выпадения), справа — каталог ножей и скинов стволов: предмет добавляется кликом, id руками не
 * вводятся. «Сохранить» — {@link CaseAdmin.Save} (права и аудит — сервер, запись — core одной транзакцией).
 */
@OnlyIn(Dist.CLIENT)
public class CaseAdminScreen extends Screen {
    private static final Logger LOG = LoggerFactory.getLogger(CaseAdminScreen.class);

    /** Предмет черновика кейса. */
    static final class DraftItem {
        final String skinId;
        final String name;
        CaseGrade grade;
        int weight;

        DraftItem(String skinId, String name, CaseGrade grade, int weight) {
            this.skinId = skinId;
            this.name = name;
            this.grade = grade;
            this.weight = weight;
        }
    }

    /** Черновик кейса. */
    static final class Draft {
        String id;
        String name;
        String description;
        int price;
        boolean enabled;
        final List<DraftItem> items = new ArrayList<>();
    }

    /** Кандидат из каталога. */
    record Cand(String skinId, String name, String slot, CaseGrade grade) {}

    private final Screen parent;
    private final boolean preview;
    private final UILayer layer = new UILayer();
    private final UIScrollArea itemsArea = new UIScrollArea();
    private final UIScrollArea catalogArea = new UIScrollArea();
    private final UITextField nameField =
            new UITextField(Component.translatable("pwp_cosmetics.caseadmin.name"), CaseAdminRules.MAX_NAME);
    private final UITextField priceField = new UITextField(Component.literal("400"), 6);
    private final List<Draft> cases = new ArrayList<>();
    private final List<Cand> catalog = new ArrayList<>();
    private int current;
    private boolean loading = true;
    private boolean ok = true;
    private volatile JsonObject last;
    /** Слушатель ответов поставлен (один на запуск клиента; экран он не держит — ответ идёт открытому). */
    private static boolean listening;

    private int capLines = 1;
    private Rect summaryR = Rect.of(0, 0, 0, 0);
    private Rect itemsR = summaryR;
    private Rect catalogR = summaryR;

    public CaseAdminScreen(Screen parent) {
        this(parent, false);
    }

    private CaseAdminScreen(Screen parent, boolean preview) {
        super(Component.translatable("pwp_cosmetics.caseadmin.title"));
        this.parent = parent;
        this.preview = preview;
        nameField.responder(v -> {
            Draft d = draft();
            if (d != null) d.name = v;
        });
        priceField.responder(v -> {
            Draft d = draft();
            if (d != null) d.price = Parse.intOr(v.trim(), 0);
        });
    }

    /** Галерея: фикстура вместо сети. */
    public static CaseAdminScreen preview(JsonObject fixture) {
        CaseAdminScreen s = new CaseAdminScreen(null, true);
        s.last = fixture;
        return s;
    }

    @Override
    protected void init() {
        if (!preview && cases.isEmpty()) request();
        relayout();
    }

    private void request() {
        loading = true;
        listen();
        PacketHandler.INSTANCE.sendToServer(new DataRequest(CaseAdmin.TYPE, ""));
    }

    /**
     * Ответы сервера — открытому экрану админа кейсов (слушатель ставится один раз за запуск клиента и экран не
     * захватывает: закрытые экраны не копятся в списке слушателей).
     */
    private static void listen() {
        if (listening) return;
        listening = true;
        ClientDataResponses.listen((type, json) -> {
            if (!CaseAdmin.TYPE.equals(type)) return;
            JsonObject parsed;
            try {
                parsed = JsonParser.parseString(json).getAsJsonObject();
            } catch (RuntimeException e) {
                LOG.warn("Админ кейсов: не разобран ответ", e);
                parsed = new JsonObject();
            }
            JsonObject o = parsed;
            Minecraft.getInstance().execute(() -> {
                if (Minecraft.getInstance().screen instanceof CaseAdminScreen s && !s.preview) s.last = o;
            });
        });
    }

    private Draft draft() {
        return cases.isEmpty() ? null : cases.get(Math.min(current, cases.size() - 1));
    }

    // ================================================================ данные

    @Override
    public void tick() {
        super.tick();
        UITextField.tickFocused();
        JsonObject o = last;
        if (o != null) {
            last = null;
            loading = false;
            apply(o);
            relayout();
        }
    }

    private void apply(JsonObject o) {
        ok = o.has("ok") && o.get("ok").getAsBoolean();
        String keep = draft() == null ? "" : draft().id;
        cases.clear();
        catalog.clear();
        Map<String, String> names = new java.util.HashMap<>();
        if (o.has("catalog") && o.get("catalog").isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray("catalog")) {
                JsonObject c = e.getAsJsonObject();
                catalog.add(
                        new Cand(str(c, "skinId"), str(c, "name"), str(c, "slotType"), CaseGrade.of(str(c, "grade"))));
                names.put(str(c, "skinId"), str(c, "name"));
            }
        }
        if (o.has("cases") && o.get("cases").isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray("cases")) {
                JsonObject c = e.getAsJsonObject();
                Draft d = new Draft();
                d.id = str(c, "caseId");
                d.name = str(c, "name");
                d.description = str(c, "description");
                d.price = c.has("price") ? c.get("price").getAsInt() : 0;
                d.enabled = c.has("enabled") && c.get("enabled").getAsBoolean();
                if (c.has("items") && c.get("items").isJsonArray()) {
                    for (JsonElement ie : c.getAsJsonArray("items")) {
                        JsonObject it = ie.getAsJsonObject();
                        CaseGrade g = CaseGrade.of(str(it, "grade"));
                        int w = it.has("weight") ? it.get("weight").getAsInt() : 100;
                        d.items.add(new DraftItem(
                                str(it, "skinId"), str(it, "name"), g == null ? CaseGrade.CONSUMER : g, w));
                    }
                }
                cases.add(d);
            }
        }
        current = 0;
        for (int i = 0; i < cases.size(); i++) if (cases.get(i).id.equals(keep)) current = i;
        syncFields();
    }

    private void syncFields() {
        Draft d = draft();
        nameField.value(d == null ? "" : d.name);
        priceField.value(d == null ? "" : String.valueOf(d.price));
    }

    private List<CaseOdds.Entry> entries(Draft d) {
        List<CaseOdds.Entry> out = new ArrayList<>();
        for (DraftItem it : d.items) out.add(new CaseOdds.Entry(it.skinId, it.grade, it.weight));
        return out;
    }

    // ================================================================ раскладка

    private void relayout() {
        layer.clear();
        itemsArea.clear();
        catalogArea.clear();
        Font font = PWPTheme.Fonts.display();
        Fit.Density dn = PWPChrome.density(width, height);
        int m = PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(dn) + Spacing.SM;
        Rect area = Rect.of(m, top, width - 2 * m, height - top - PWPChrome.footerHeight(dn) - Spacing.SM);
        int btnH = dn == Fit.Density.COMPACT ? Spacing.BUTTON_SMALL_HEIGHT : Spacing.BUTTON_HEIGHT;
        // узко (GUI 3–4): колонки уже, центру — минимум ~240 px
        int leftW = Math.max(80, Math.min(150, area.w() / 5));
        int rightW = Math.max(96, Math.min(190, area.w() / 4));
        Rect left = Rect.of(area.x(), area.y(), leftW, area.h());
        Rect right = Rect.of(area.right() - rightW, area.y(), rightW, area.h());
        Rect mid = Rect.of(left.right() + Spacing.SM, area.y(), right.x() - left.right() - 2 * Spacing.SM, area.h());

        // кейсы слева
        int y = left.y();
        for (int i = 0; i < cases.size() && y + btnH <= left.bottom() - btnH - Spacing.XS; i++) {
            int idx = i;
            Draft d = cases.get(i);
            UIButton b = new UIButton(Component.literal(d.name.isBlank() ? d.id : d.name), () -> {
                        current = idx;
                        syncFields();
                        relayout();
                    })
                    .style(UIButton.Style.DARK)
                    .selected(i == current);
            if (!d.enabled) b.tooltip(UITooltip.Content.of(Component.translatable("pwp_cosmetics.caseadmin.disabled")));
            layer.add(b).setBounds(Rect.of(left.x(), y, left.w(), btnH));
            y += btnH + Spacing.XS;
        }
        layer.add(new UIButton(Component.translatable("pwp_cosmetics.caseadmin.new"), this::newCase)
                        .style(UIButton.Style.GHOST))
                .setBounds(Rect.of(left.x(), left.bottom() - btnH, left.w(), btnH));

        Draft d = draft();
        // центр: поля, содержимое, итог, «Сохранить»
        int priceW = 48;
        int toggleW = Math.max(
                70, font.width(Component.translatable("pwp_cosmetics.caseadmin.enabled")) + 2 * Spacing.SM + 12);
        Rect row = Rect.of(mid.x(), mid.y(), mid.w(), btnH);
        boolean twoRows =
                row.w() - priceW - toggleW - 2 * Spacing.XS < 120; // название не влезает — цена и «в продаже» ниже
        Rect nameR = twoRows ? row : Rect.of(row.x(), row.y(), row.w() - priceW - toggleW - 2 * Spacing.XS, btnH);
        layer.add(nameField).setBounds(nameR);
        if (twoRows) row = Rect.of(mid.x(), nameR.bottom() + Spacing.XS, mid.w(), btnH);
        int priceX = twoRows ? row.x() : nameR.right() + Spacing.XS;
        layer.add(priceField).setBounds(Rect.of(priceX, row.y(), priceW, btnH));
        if (d != null) {
            UIButton tg = new UIButton(
                            Component.translatable(
                                    d.enabled ? "pwp_cosmetics.caseadmin.enabled" : "pwp_cosmetics.caseadmin.off"),
                            () -> {
                                d.enabled = !d.enabled;
                                relayout();
                            })
                    .style(d.enabled ? UIButton.Style.ACCENT : UIButton.Style.DARK)
                    .icon(d.enabled ? UIIcon.CHECK : UIIcon.CLOSE);
            layer.add(tg).setBounds(Rect.of(row.right() - toggleW, row.y(), toggleW, btnH));
        }
        int lh = font.lineHeight;
        // подписи колонок переносятся (две строки), обе колонки начинаются на одной высоте
        capLines = Math.max(
                TextFit.wrap(
                                Component.translatable("pwp_cosmetics.caseadmin.items")
                                        .getString(),
                                mid.w(),
                                2,
                                font::width)
                        .size(),
                TextFit.wrap(
                                Component.translatable("pwp_cosmetics.caseadmin.catalog")
                                        .getString(),
                                right.w(),
                                2,
                                font::width)
                        .size());
        int capH = capLines * (lh + 1) + Spacing.XXS;
        Rect save = Rect.of(mid.right() - 120, mid.bottom() - btnH, 120, btnH);
        layer.add(new UIButton(Component.translatable("pwp_cosmetics.admin.save"), this::save)
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK))
                .setBounds(save);
        summaryR = Rect.of(mid.x(), save.y(), mid.w() - save.w() - Spacing.SM, btnH);
        itemsR = Rect.of(
                mid.x(),
                row.bottom() + Spacing.SM + capH,
                mid.w(),
                save.y() - Spacing.SM - (row.bottom() + Spacing.SM + capH));
        itemsArea.setBounds(itemsR);
        layer.add(itemsArea);
        if (d != null) {
            List<CaseOdds.Chance> ch = CaseOdds.chances(entries(d));
            int rowH = 2 * lh + 4; // имя предмета — до двух строк
            int cw = itemsArea.contentWidth(d.items.size() * (rowH + 2));
            for (int i = 0; i < d.items.size(); i++) {
                DraftItem it = d.items.get(i);
                double p = 0;
                for (CaseOdds.Chance c : ch) if (c.entry().skinId().equals(it.skinId)) p = c.p();
                itemsArea.place(new Row(it, p), Rect.of(0, i * (rowH + 2), cw, rowH));
            }
        }

        // каталог справа
        catalogR = Rect.of(right.x(), right.y() + capH, right.w(), right.h() - capH);
        catalogArea.setBounds(catalogR);
        layer.add(catalogArea);
        Set<String> inCase = new HashSet<>();
        if (d != null) for (DraftItem it : d.items) inCase.add(it.skinId);
        List<Cand> free = new ArrayList<>();
        for (Cand c : catalog) if (!inCase.contains(c.skinId())) free.add(c);
        int ch2 = btnH;
        int ccw = catalogArea.contentWidth(free.size() * (ch2 + 2));
        for (int i = 0; i < free.size(); i++) {
            Cand c = free.get(i);
            UIButton b = new UIButton(Component.literal("+ " + display(c.skinId(), c.name())), () -> add(c))
                    .style(UIButton.Style.DARK);
            b.tooltip(new UITooltip.Content(
                    Component.literal(display(c.skinId(), c.name())),
                    List.of(Component.translatable("pwp_cosmetics.slot." + c.slot()))));
            catalogArea.place(b, Rect.of(0, i * (ch2 + 2), ccw, ch2));
        }
    }

    private static String display(String skinId, String name) {
        Component c = Component.translatableWithFallback("pwp.melee." + skinId, name.isBlank() ? skinId : name);
        return c.getString();
    }

    // ================================================================ действия

    private void newCase() {
        Set<String> ids = new HashSet<>();
        for (Draft x : cases) ids.add(x.id);
        Draft d = new Draft();
        d.id = CaseAdminRules.newId(ids);
        d.name = Component.translatable("pwp_cosmetics.caseadmin.new_name").getString();
        d.description = "";
        d.price = 400;
        d.enabled = false; // новый — выключен, пока админ не наполнит и не включит
        cases.add(d);
        current = cases.size() - 1;
        syncFields();
        relayout();
    }

    private void add(Cand c) {
        Draft d = draft();
        if (d == null) return;
        d.items.add(new DraftItem(c.skinId(), c.name(), c.grade() == null ? CaseGrade.CONSUMER : c.grade(), 100));
        relayout();
    }

    private void save() {
        Draft d = draft();
        if (d == null) return;
        UITextField.clearFocus();
        String bad = CaseAdminRules.validate(d.id, d.name, d.price, entries(d));
        if (bad != null) {
            UIToast.show(Component.translatable(bad), UIToast.Kind.ERROR);
            return;
        }
        JsonObject o = new JsonObject();
        o.addProperty("caseId", d.id);
        o.addProperty("name", d.name.strip());
        o.addProperty("description", d.description == null ? "" : d.description);
        o.addProperty("price", d.price);
        o.addProperty("enabled", d.enabled);
        JsonArray items = new JsonArray();
        for (DraftItem it : d.items) {
            JsonObject j = new JsonObject();
            j.addProperty("skinId", it.skinId);
            j.addProperty("grade", it.grade.name());
            j.addProperty("weight", it.weight);
            items.add(j);
        }
        o.add("items", items);
        if (preview) {
            LOG.info("[PWPUI] preview: кейс {} не отправлен", d.id);
            return;
        }
        ClientResponseCache.actionResultListener = json -> {
            if (json == null
                    || !json.has("action")
                    || !CaseAdmin.SAVE.equals(json.get("action").getAsString())) return;
            ClientResponseCache.actionResultListener = null;
            boolean success = json.has("success") && json.get("success").getAsBoolean();
            String err = json.has("error") ? json.get("error").getAsString() : "";
            Minecraft.getInstance()
                    .execute(() -> UIToast.show(
                            Component.translatable(
                                    success
                                            ? "pwp_cosmetics.caseadmin.saved"
                                            : err.isEmpty() ? "pwp_core.admin.error.core_down" : err),
                            success ? UIToast.Kind.SUCCESS : UIToast.Kind.ERROR));
        };
        PacketHandler.INSTANCE.sendToServer(new CaseAdmin.Save(o.toString()));
    }

    // ================================================================ рисование

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        if (Minecraft.getInstance().level != null) UIBackdrop.overlay(g, width, height, UIBackdrop.Shade.NONE);
        else PWPRotatingBackground.render(g, 0, 0, width, height);
        Font font = PWPTheme.Fonts.display();
        Fit.Density dn = PWPChrome.density(width, height);
        PWPChrome.topBar(g, font, width, dn, 1F, this.title);
        int lh = font.lineHeight;
        caption(g, font, Component.translatable("pwp_cosmetics.caseadmin.items"), itemsR);
        caption(g, font, Component.translatable("pwp_cosmetics.caseadmin.catalog"), catalogR);
        layer.render(g, mx, my, pt, width, height);
        Draft d = draft();
        if (loading && cases.isEmpty() && !preview) {
            UIDraw.emptyState(g, font, itemsR, UIIcon.INFO, Component.translatable("pwp_core.ui.loading"), null, 1F);
        } else if (!ok && cases.isEmpty()) {
            UIDraw.emptyState(
                    g,
                    font,
                    itemsR,
                    UIIcon.WARNING,
                    Component.translatable("pwp_cosmetics.case.unavailable"),
                    null,
                    1F);
        } else if (d != null && d.items.isEmpty()) {
            UIDraw.emptyState(
                    g, font, itemsR, UIIcon.INFO, Component.translatable("pwp_cosmetics.caseadmin.empty"), null, 1F);
        }
        if (d != null) {
            List<CaseOdds.Entry> e = entries(d);
            String bad = CaseAdminRules.validate(d.id, d.name, d.price, e);
            int pct = CaseAdminRules.salvagePercent(e, d.price);
            Component sum = bad != null
                    ? Component.translatable(bad)
                    : Component.translatable("pwp_cosmetics.caseadmin.summary", d.items.size(), pct);
            int color = bad != null ? PWPTheme.Text.DANGER : pct > 25 ? PWPTheme.Text.ACCENT : PWPTheme.Text.BODY;
            java.util.List<String> sl = TextFit.wrap(sum.getString(), summaryR.w(), 2, font::width);
            int sy = summaryR.y() + (summaryR.h() - sl.size() * (lh + 1) + 1) / 2 + 1;
            for (String line : sl) {
                g.drawString(font, line, summaryR.x(), sy, color, false);
                sy += lh + 1;
            }
        }
        PWPChrome.footer(g, font, width, height, dn, Component.translatable("pwp_cosmetics.caseadmin.footer"), null);
    }

    /** Подпись колонки над её областью: до двух строк по ширине колонки, без «…». */
    private void caption(GuiGraphics g, Font font, Component text, Rect col) {
        int lh = font.lineHeight + 1;
        int y = col.y() - capLines * lh - Spacing.XXS;
        for (String line : TextFit.wrap(text.getString(), col.w(), 2, font::width)) {
            g.drawString(font, line, col.x(), y, PWPTheme.Text.CAPTION, false);
            y += lh;
        }
    }

    // ================================================================ ввод

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && UITextField.hasFocus()) { // Esc — сначала снять фокус поля
            UITextField.clearFocus();
            return true;
        }
        if (UITextField.keyPressedFocused(keyCode, scanCode, modifiers)) return true;
        if (layer.keyPressed(keyCode, scanCode, modifiers)) return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        return UITextField.charTypedFocused(c, modifiers) || super.charTyped(c, modifiers);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (layer.mouseClicked(mx, my, button)) return true;
        UITextField.clearFocus();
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
    public void removed() {
        super.removed();
        UITextField.clearFocus();
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    /**
     * Строка предмета кейса: [ступень ↻] название … шанс [− вес +] [✕]. Клики — по своим зонам строки.
     */
    private final class Row extends UIWidget {
        private final DraftItem it;
        private final double chance;
        private Rect gradeR, minusR, plusR, delR;

        Row(DraftItem it, double chance) {
            super(0, 0, 0, 0);
            this.it = it;
            this.chance = chance;
            tooltip(new UITooltip.Content(
                    Component.literal(display(it.skinId, it.name)),
                    List.of(Component.translatable(it.grade.langKey()), CaseScreen.chanceText(chance))));
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            Font font = font();
            Rect r = bounds();
            int lh = font.lineHeight;
            UIDraw.rect(g, r, Styles.Control.BG);
            int ty = r.y() + (r.h() - lh) / 2 + 1;
            // узко — короткое имя ступени («Шир.», «★»), полное — в подсказке строки
            Component gname = Component.translatable(it.grade.langKey());
            if (font.width(gname) + 2 * Spacing.XS > r.w() / 4) gname = Component.translatable(it.grade.shortKey());
            int gw = font.width(gname) + 2 * Spacing.XS + 2;
            gradeR = Rect.of(r.x() + 2, r.y() + 2, gw, r.h() - 4);
            UIDraw.rect(g, gradeR, Colors.withAlpha(it.grade.color, gradeR.contains(mouseX, mouseY) ? 0x88 : 0x44));
            UIDraw.outline(g, gradeR, it.grade.color);
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, gname, gw - 2 * Spacing.XS),
                    gradeR.x() + Spacing.XS,
                    ty,
                    PWPTheme.Text.HEADING,
                    false);
            int bw = lh + 4;
            delR = Rect.of(r.right() - bw - 2, r.y() + 2, bw, r.h() - 4);
            plusR = Rect.of(delR.x() - Spacing.XS - bw, delR.y(), bw, delR.h());
            Component wt = Component.literal(String.valueOf(it.weight));
            int ww = Math.max(font.width("1000"), font.width(wt)) + 4;
            int wx = plusR.x() - Spacing.XXS - ww;
            minusR = Rect.of(wx - Spacing.XXS - bw, delR.y(), bw, delR.h());
            button(g, font, minusR, "−", mouseX, mouseY);
            UIDraw.text(g, font, wt, wx + (ww - font.width(wt)) / 2, ty, PWPTheme.Text.BODY, false);
            button(g, font, plusR, "+", mouseX, mouseY);
            button(g, font, delR, "✕", mouseX, mouseY);
            Component pct = CaseScreen.chanceText(chance);
            int pw = font.width(pct);
            int nx = gradeR.right() + Spacing.SM;
            int px = Math.max(nx, minusR.x() - Spacing.SM - pw); // шанс не заезжает на ступень
            UIDraw.text(g, font, pct, px, ty, PWPTheme.Text.ACCENT, false);
            int nameW = px - Spacing.SM - nx;
            if (nameW >= 16) { // совсем узко — имя только в подсказке строки
                String nm = display(it.skinId, it.name);
                java.util.List<String> nl = TextFit.wrap(nm, nameW, 2, font::width);
                int ny = r.y() + (r.h() - nl.size() * lh) / 2 + 1;
                for (String line : nl) {
                    g.drawString(font, line, nx, ny, PWPTheme.Text.HEADING, false);
                    ny += lh;
                }
            }
        }

        private void button(GuiGraphics g, Font font, Rect b, String s, int mx, int my) {
            UIDraw.rect(g, b, b.contains(mx, my) ? Styles.Control.BG_HOVER : Styles.Control.BG_DISABLED);
            UIDraw.outline(g, b, Styles.Control.BORDER);
            Component t = Component.literal(s);
            UIDraw.text(
                    g,
                    font,
                    t,
                    b.centerX() - font.width(t) / 2,
                    b.y() + (b.h() - font.lineHeight) / 2 + 1,
                    PWPTheme.Text.HEADING,
                    false);
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            if (button != 0 || !bounds().contains(mx, my) || gradeR == null) return false;
            Draft d = draft();
            if (gradeR.contains(mx, my)) it.grade = CaseAdminRules.nextGrade(it.grade);
            else if (minusR.contains(mx, my)) it.weight = CaseAdminRules.stepWeight(it.weight, -1);
            else if (plusR.contains(mx, my)) it.weight = CaseAdminRules.stepWeight(it.weight, 1);
            else if (delR.contains(mx, my) && d != null) d.items.remove(it);
            else return true;
            Minecraft.getInstance().execute(CaseAdminScreen.this::relayout);
            return true;
        }
    }
}
