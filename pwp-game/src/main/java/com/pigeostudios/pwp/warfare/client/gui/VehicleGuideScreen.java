package com.pigeostudios.pwp.warfare.client.gui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.client.VehicleGuideHud;
import com.pigeostudios.pwp.warfare.server.VehicleGuideData;
import com.pigeostudios.pwp.warfare.vehicles.VehicleCategory;
import com.pigeostudios.pwp.warfare.vehicles.VehicleGuide;
import com.pwp.coreclient.gui.screens.PWPChrome;
import com.pwp.coreclient.gui.screens.PWPPauseScreen;
import com.pwp.coreclient.gui.screens.tabs.LobbyText;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.network.data.ClientDataResponses;
import com.pwp.coreclient.network.data.DataRequest;
import com.pwp.coreclient.progress.InfoBlock;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UIScrollArea;
import com.pwp.coreclient.ui.UIWidget;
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
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Справочник «Техника» в «Меню PWP» (docs/VEHICLE_GUIDE.md): вся техника своей фракции по видам — силуэт категории
 * (как на карте), машины вида (сколько у дивизии, респаун) и строки {@link VehicleGuide#reference}: что это, кто
 * водит, как чинить. Данные — тип {@link VehicleGuideData#TYPE}. Тест-стенд: {@code /pwpui} → {@code warfare.vehicles}.
 */
@OnlyIn(Dist.CLIENT)
public class VehicleGuideScreen extends Screen implements com.pwp.coreclient.ui.UINav.Child {
    private static final Logger LOG = LoggerFactory.getLogger(VehicleGuideScreen.class);
    private static final int TILE = 44;
    private static JsonObject data;
    private static int version;
    private static boolean listening;

    private final Screen parent;
    private final boolean preview;
    /** Данные уже запрошены: init зовётся и на ресайз — запрос один раз за показ (ui.md). */
    private boolean requested;

    private final UILayer layer = new UILayer();
    private UIScrollArea area;
    private Rect panel = Rect.of(0, 0, 0, 0);
    private int laidOutFor = -1;

    public VehicleGuideScreen(Screen parent) {
        this(parent, false);
    }

    private VehicleGuideScreen(Screen parent, boolean preview) {
        super(Component.translatable("pwp_core.hub.vehicles.title"));
        this.parent = parent;
        this.preview = preview;
    }

    /** Ответы сервера — в кэш экрана (один раз за запуск клиента). */
    public static void listen() {
        if (listening) return;
        listening = true;
        ClientDataResponses.listen((type, json) -> {
            if (!VehicleGuideData.TYPE.equals(type)) return;
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                Minecraft.getInstance().execute(() -> {
                    data = o;
                    version++;
                });
            } catch (RuntimeException e) {
                LOG.warn("Справочник техники: битый ответ", e);
            }
        });
    }

    /** Превью без сети: пример пула. */
    public static VehicleGuideScreen preview() {
        data = JsonParser.parseString("{\"team\":\"BLUE\",\"faction\":\"russia\",\"division\":\"Мотострелковая\","
                        + "\"training\":false,\"vehicles\":["
                        + "{\"name\":\"supply\",\"display\":\"Урал (снабжение)\",\"id\":\"fcp:ural\",\"category\":\"SUPPLY\","
                        + "\"crew\":\"ANY\",\"count\":2,\"respawn\":90},"
                        + "{\"name\":\"transport\",\"display\":\"УАЗ\",\"id\":\"fcp:uaz\",\"category\":\"TRANSPORT\","
                        + "\"crew\":\"ANY\",\"count\":2,\"respawn\":60},"
                        + "{\"name\":\"apc\",\"display\":\"БТР-82А\",\"id\":\"fcp:btr82\",\"category\":\"APC\","
                        + "\"crew\":\"CREWMAN\",\"count\":1,\"respawn\":300},"
                        + "{\"name\":\"tank\",\"display\":\"Т-72Б3\",\"id\":\"fcp:t72b3\",\"category\":\"TANK\","
                        + "\"crew\":\"CREWMAN\",\"count\":0,\"respawn\":600},"
                        + "{\"name\":\"heli_attack\",\"display\":\"Ка-52\",\"id\":\"fcp:ka52\",\"category\":\"HELI_ATTACK\","
                        + "\"crew\":\"PILOT\",\"count\":1,\"respawn\":600}]}")
                .getAsJsonObject();
        version++;
        return new VehicleGuideScreen(null, true);
    }

    @Override
    protected void init() {
        if (!preview && !requested) {
            requested = true;
            listen();
            com.pwp.coreclient.network.PacketHandler.INSTANCE.sendToServer(
                    new DataRequest(VehicleGuideData.TYPE, "{}"));
        }
        layer.clear();
        Fit.Density d = PWPChrome.density(width, height);
        int m = d == Fit.Density.COMPACT ? Spacing.SM : PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(d);
        int footer = PWPChrome.footerHeight(d);
        int actionH = d == Fit.Density.COMPACT ? Spacing.BUTTON_SMALL_HEIGHT : Spacing.BUTTON_HEIGHT;
        int w = Math.min(width - 2 * m, Spacing.MENU_WIDTH_MAX * 2);
        Rect body = Rect.of((width - w) / 2, top + m / 2, w, height - top - footer - m);
        Rect[] v = Flow.column(body, Spacing.SM, Flow.Justify.START, Flow.flex(1), actionH);
        panel = v[0];
        area = layer.add(new UIScrollArea());
        area.setBounds(panel);
        layoutBlocks();
        int bw = Math.min(Spacing.BUTTON_WIDTH, w / 3);
        Rect[] foot = Flow.row(v[1], Spacing.SM, Flow.Justify.START, Flow.flex(1), bw);
        layer.add(new UIButton(com.pwp.coreclient.ui.UINav.backLabel(parent), this::onClose)
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK))
                .setBounds(foot[1]);
    }

    /** Карточки по видам: силуэт слева, блок справа; в две колонки, если влезают. */
    private void layoutBlocks() {
        area.clear();
        laidOutFor = version;
        int gap = Spacing.SM;
        List<InfoBlock> blocks = new ArrayList<>();
        List<String> cats = new ArrayList<>();
        blocks.add(new InfoBlock(() -> Component.translatable("gui.pwpwarfare.vguide.screen.head"), this::headRows));
        cats.add(null);
        for (Map.Entry<String, List<JsonObject>> e : groups().entrySet()) {
            String cat = e.getKey();
            List<JsonObject> list = e.getValue();
            blocks.add(new InfoBlock(() -> categoryTitle(cat), () -> rows(cat, list)));
            cats.add(cat);
        }
        int cols = panel.w() >= 2 * 300 + gap ? 2 : 1;
        // высоты колонок считаются по ширине содержимого (полоса прокрутки съедает край)
        int[] colY = new int[cols];
        int total = 0;
        int cw0 = (panel.w() - gap * (cols - 1)) / cols;
        for (InfoBlock b : blocks) total += b.measure(cw0 - TILE - gap) + gap;
        int full = area.contentWidth(total / cols + TILE);
        int cw = (full - gap * (cols - 1)) / cols;
        for (int i = 0; i < blocks.size(); i++) {
            int col = 0;
            for (int c = 1; c < cols; c++) if (colY[c] < colY[col]) col = c;
            int x = col * (cw + gap);
            InfoBlock b = blocks.get(i);
            String cat = cats.get(i);
            int bx = cat == null ? x : x + TILE + gap;
            int bw = cat == null ? cw : cw - TILE - gap;
            int h = b.measure(bw);
            if (cat != null) area.place(new IconTile(cat), Rect.of(x, colY[col], TILE, TILE));
            area.place(b, Rect.of(bx, colY[col], bw, h));
            colY[col] += Math.max(h, cat == null ? 0 : TILE) + gap;
        }
    }

    private List<InfoBlock.Row> headRows() {
        List<InfoBlock.Row> rows = new ArrayList<>();
        if (data == null) {
            rows.add(InfoBlock.Row.text(Component.translatable("pwp_core.ui.loading")));
            return rows;
        }
        String faction = str(data, "faction");
        if (!faction.isEmpty())
            rows.add(InfoBlock.Row.accent(
                    Component.translatable("pwpwarfare.divisions.faction"), LobbyText.faction(faction)));
        String div = str(data, "division");
        if (!div.isEmpty())
            rows.add(InfoBlock.Row.kv(Component.translatable("pwpwarfare.divisions.division"), Component.literal(div)));
        rows.add(InfoBlock.Row.text(Component.translatable(
                data.has("training") && data.get("training").getAsBoolean()
                        ? "gui.pwpwarfare.vguide.screen.training"
                        : "gui.pwpwarfare.vguide.screen.hint")));
        return rows;
    }

    /** Машины по категориям в порядке «логистика → авиация». */
    private static Map<String, List<JsonObject>> groups() {
        Map<String, List<JsonObject>> out = new LinkedHashMap<>();
        if (data == null || !data.has("vehicles")) return out;
        String[] order = {
            "SUPPLY",
            "TRANSPORT",
            "MOTORCYCLE",
            "MRAP",
            "APC",
            "IFV",
            "TANK",
            "AA",
            "HELI_TRANSPORT",
            "HELI_ATTACK",
            "CAS_FIGHTER"
        };
        for (String c : order) out.put(c, new ArrayList<>());
        for (JsonElement e : data.getAsJsonArray("vehicles")) {
            JsonObject v = e.getAsJsonObject();
            out.computeIfAbsent(str(v, "category").toUpperCase(java.util.Locale.ROOT), k -> new ArrayList<>())
                    .add(v);
        }
        out.values().removeIf(List::isEmpty);
        return out;
    }

    private static Component categoryTitle(String cat) {
        String key = VehicleCategory.langKey(cat);
        return key == null ? Component.literal(cat) : Component.translatable(key);
    }

    private List<InfoBlock.Row> rows(String cat, List<JsonObject> list) {
        List<InfoBlock.Row> rows = new ArrayList<>();
        boolean training =
                data != null && data.has("training") && data.get("training").getAsBoolean();
        for (JsonObject v : list) {
            int count = v.has("count") ? v.get("count").getAsInt() : -1;
            int respawn = v.has("respawn") ? v.get("respawn").getAsInt() : 0;
            Component value;
            if (training) value = Component.translatable("gui.pwpwarfare.vguide.screen.on_range");
            else if (count == 0) value = Component.translatable("gui.pwpwarfare.vguide.screen.not_in_division");
            else if (count < 0) value = Component.translatable("gui.pwpwarfare.vguide.screen.respawn", respawn);
            else value = Component.translatable("gui.pwpwarfare.vguide.screen.count", count, respawn);
            rows.add(InfoBlock.Row.kv(name(v), value));
        }
        JsonObject first = list.get(0);
        Minecraft mc = Minecraft.getInstance();
        for (VehicleGuide.Line line : VehicleGuide.reference(cat, str(first, "type"))) {
            Object[] args = new Object[line.keys().size()];
            for (int i = 0; i < args.length; i++)
                args[i] = VehicleGuideHud.keyName(mc, line.keys().get(i));
            rows.add(InfoBlock.Row.text(Component.translatable(line.key(), args)));
        }
        return rows;
    }

    /** Имя машины: перевод сущности мода, без перевода — подпись пула. */
    private static Component name(JsonObject v) {
        Component n = com.pigeostudios.pwp.warfare.client.gui.map.VehicleNames.of(str(v, "id"), str(v, "display"));
        return n != null ? n : Component.literal(str(v, "display"));
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    /** Силуэт категории — тот же значок, что на карте (своя техника). */
    private static final class IconTile extends UIWidget {
        private final ResourceLocation tex;

        IconTile(String category) {
            super(0, 0, 0, 0);
            String icon = VehicleCategory.icon(category, true);
            this.tex =
                    icon == null ? null : new ResourceLocation("pwpwarfare", "textures/gui/map_icons/" + icon + ".png");
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            Rect b = bounds();
            UIDraw.glass(g, b, opacity(), false);
            if (tex == null) return;
            int s = b.w() - 8;
            g.setColor(1F, 1F, 1F, opacity());
            g.blit(tex, b.x() + 4, b.y() + 4, s, s, 0, 0, 256, 256, 256, 256);
            g.setColor(1F, 1F, 1F, 1F);
        }
    }

    @Override
    public void tick() {
        if (laidOutFor != version && area != null) layoutBlocks();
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
        com.pwp.coreclient.ui.UINav.back(this);
    }

    @Override
    public Screen navParent() {
        return parent;
    }
}
