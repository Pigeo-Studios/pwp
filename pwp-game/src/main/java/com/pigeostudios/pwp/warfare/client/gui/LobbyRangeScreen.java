package com.pigeostudios.pwp.warfare.client.gui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.systems.RenderSystem;
import com.pigeostudios.pwp.warfare.client.gui.deploy.RoleGrid;
import com.pigeostudios.pwp.warfare.client.gui.deploy.TeamRoster;
import com.pigeostudios.pwp.warfare.server.LobbyRangePackets;
import com.pigeostudios.pwp.warfare.server.LobbyRangeService;
import com.pigeostudios.pwp.warfare.training.LobbyRange;
import com.pigeostudios.pwp.warfare.vehicles.VehicleCategory;
import com.pwp.coreclient.gui.screens.PWPChrome;
import com.pwp.coreclient.gui.screens.PWPPauseScreen;
import com.pwp.coreclient.gui.screens.tabs.LobbyText;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.network.data.ClientDataResponses;
import com.pwp.coreclient.network.data.DataRequest;
import com.pwp.coreclient.ui.UIAnim;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UIScrollArea;
import com.pwp.coreclient.ui.UISegmented;
import com.pwp.coreclient.ui.UISound;
import com.pwp.coreclient.ui.UIWidget;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * «Стрельбище» в «Меню PWP» и в лобби (только в лобби). Сверху — три зоны лобби (хаб, пехотное стрельбище, танкодром):
 * клик переносит, своя помечена «Вы здесь». Ниже — переключатель «Снаряжение | Техника» и фракции флагами, под ними
 * плитки, как выбор роли в Squad (переделка 09.12, docs/ui-mocks/lobby.md): клик по роли — её снаряжение и бесконечный
 * ящик патронов, по машине — машина на свободную площадку танкодрома, ты за рулём.
 * Данные — тип {@link LobbyRangeService#TYPE}, действия — {@link LobbyRangePackets}. Тест-стенд: {@code /pwpui} →
 * {@code warfare.lobby_range}.
 */
@OnlyIn(Dist.CLIENT)
public class LobbyRangeScreen extends Screen implements com.pwp.coreclient.ui.UINav.Child {
    private static final Logger LOG = LoggerFactory.getLogger(LobbyRangeScreen.class);
    private static final int TILE_MIN_W = 100;
    private static final int TILE_H = 74;
    private static final int TILE_H_TIGHT = 52;
    private static final int ZONE_H = 46;
    private static final int FLAG_H = 40;
    private static final int ZONE_H_TIGHT = 30;
    private static final int FLAG_H_TIGHT = 32;
    private static JsonObject data;
    private static int version;
    private static boolean listening;
    /** Выбранная фракция и вкладка — помнятся между открытиями (вкладку выбрал сам — не подменяем по зоне). */
    private static String faction = "";

    private static Mode mode;
    private static final Map<String, Boolean> FLAG_EXISTS = new HashMap<>();

    private enum Mode {
        GEAR,
        VEHICLES
    }

    private final Screen parent;
    private final boolean preview;
    /** Данные уже запрошены: init зовётся и на ресайз — запрос один раз за показ (ui.md). */
    private boolean requested;

    private final UILayer layer = new UILayer();
    private UIScrollArea area;
    private Rect hintRect = Rect.of(0, 0, 0, 0);
    private Rect zonesRect = Rect.of(0, 0, 0, 0);
    private Rect modeRect = Rect.of(0, 0, 0, 0);
    private Rect flagsRect = Rect.of(0, 0, 0, 0);
    private Rect statusRect = Rect.of(0, 0, 0, 0);
    private final List<UIWidget> dynamic = new ArrayList<>();
    private int laidOutFor = -1;
    /** Имена фракций под флагами влезают целиком (иначе — только флаги, имя при наведении и над списком). */
    private boolean flagNames = true;
    /** Пояснение плитки под мышью, если на плитке оно не влезло (подсказкой). */
    private Component hoveredWhat;
    /** Низкий экран: зоны и плитки ниже. */
    private boolean tight;
    /** Фракция под мышью в этом кадре — для подсказки с именем. */
    private String hoveredFaction;

    public LobbyRangeScreen(Screen parent) {
        this(parent, false);
    }

    private LobbyRangeScreen(Screen parent, boolean preview) {
        super(Component.translatable("pwp_core.hub.lobby_range.title"));
        this.parent = parent;
        this.preview = preview;
    }

    /** Ответы сервера — в кэш экрана (один раз за запуск клиента). */
    public static void listen() {
        if (listening) return;
        listening = true;
        ClientDataResponses.listen((type, json) -> {
            if (!LobbyRangeService.TYPE.equals(type)) return;
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                Minecraft.getInstance().execute(() -> {
                    data = o;
                    version++;
                });
            } catch (RuntimeException e) {
                LOG.warn("Стрельбище: битый ответ", e);
            }
        });
    }

    /** Превью без сети: игрок на танкодроме, три фракции, у одной — техника. */
    public static LobbyRangeScreen preview() {
        data = JsonParser.parseString("{\"active\":true,\"ready\":true,\"zone\":\"TANKS\",\"myVehicle\":\"Т-72Б3\","
                        + "\"pads\":8,\"padsBusy\":3,\"layout\":\"AIR\",\"factions\":["
                        + "{\"id\":\"russia\",\"kits\":[{\"name\":\"Squad Leader\"},{\"name\":\"Rifleman\"},"
                        + "{\"name\":\"Medic\"},{\"name\":\"Automatic Rifleman\"},{\"name\":\"Grenadier\"},"
                        + "{\"name\":\"LAT\"},{\"name\":\"HAT\"},{\"name\":\"Marksman\"},{\"name\":\"Sapper\"},"
                        + "{\"name\":\"Crewman\"},{\"name\":\"Pilot\"}],\"vehicles\":["
                        + "{\"name\":\"t72\",\"display\":\"Т-72Б3\",\"category\":\"TANK\"},"
                        + "{\"name\":\"bmp2\",\"display\":\"БМП-2\",\"category\":\"IFV\"},"
                        + "{\"name\":\"btr82\",\"display\":\"БТР-82А\",\"category\":\"APC\"},"
                        + "{\"name\":\"tigr\",\"display\":\"Тигр\",\"category\":\"MRAP\"},"
                        + "{\"name\":\"kamaz\",\"display\":\"КамАЗ снабжения\",\"category\":\"SUPPLY\"}]},"
                        + "{\"id\":\"usa\",\"kits\":[{\"name\":\"Rifleman\"},{\"name\":\"Medic\"}],\"vehicles\":[]},"
                        + "{\"id\":\"ukraine\",\"kits\":[{\"name\":\"Rifleman\"}],\"vehicles\":[]}]}")
                .getAsJsonObject();
        version++;
        mode = null;
        return new LobbyRangeScreen(null, true);
    }

    @Override
    protected void init() {
        if (!preview && !requested) {
            requested = true;
            listen();
            com.pwp.coreclient.network.PacketHandler.INSTANCE.sendToServer(
                    new DataRequest(LobbyRangeService.TYPE, "{}"));
        }
        layer.clear();
        dynamic.clear();
        Fit.Density d = PWPChrome.density(width, height);
        int m = d == Fit.Density.COMPACT ? Spacing.SM : PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(d);
        int footer = PWPChrome.footerHeight(d);
        int actionH = d == Fit.Density.COMPACT ? Spacing.BUTTON_SMALL_HEIGHT : Spacing.BUTTON_HEIGHT;
        int w = Math.min(width - 2 * m, Spacing.MENU_WIDTH_MAX * 2);
        Rect body = Rect.of((width - w) / 2, top + m / 2, w, height - top - footer - m);
        // низкий экран (GUI 3–4 на 900 px): зоны ниже, вкладки и флаги в одну строку, подсказка в строку —
        // иначе на список остаётся полторы строки
        // зоны, строка «Снаряжение | Техника» + флаги, подсказка, плитки, подвал; низкий экран — зоны ниже
        int segW = new UISegmented(
                        List.of(
                                Component.translatable("gui.pwpwarfare.lobby_range.mode.gear"),
                                Component.translatable("gui.pwpwarfare.lobby_range.mode.vehicles")),
                        () -> 0,
                        i -> {})
                .icon(0, UIIcon.DIRECT_COMBAT)
                .icon(1, UIIcon.VEHICLE)
                .preferredWidth();
        int listMin = 2 * (TILE_H + Spacing.XS);
        tight = body.h() - (ZONE_H + FLAG_H + 2 * font.lineHeight + 3 + actionH + 4 * Spacing.SM) < listMin;
        int zoneH = tight ? ZONE_H_TIGHT : ZONE_H;
        int rowH = tight ? FLAG_H_TIGHT : FLAG_H;
        // подсказка в две строки (имя фракции и что делает клик) — целиком, без обрезки
        int hintH = 2 * font.lineHeight + 3;
        Rect[] v = Flow.column(body, Spacing.SM, Flow.Justify.START, zoneH, rowH, hintH, Flow.flex(1), actionH);
        zonesRect = v[0];
        Rect row = v[1];
        segW = Math.min(segW, row.w() / 2);
        modeRect = Rect.of(row.x(), row.y() + (row.h() - actionH) / 2, segW, actionH);
        int fx = modeRect.right() + Spacing.MD;
        flagsRect = Rect.of(fx, row.y(), Math.max(0, row.right() - fx), row.h());
        hintRect = v[2];
        area = layer.add(new UIScrollArea());
        area.setBounds(v[3]);
        v = new Rect[] {v[0], v[1], v[2], v[1], v[3], v[4]};
        UIButton stripBtn = new UIButton(Component.translatable("gui.pwpwarfare.lobby_range.strip"), this::strip)
                .style(UIButton.Style.GHOST)
                .icon(UIIcon.CLOSE);
        // «Здати спорядження» целиком: по подписи, но не шире трети
        int bw = Math.min(Math.max(Spacing.BUTTON_WIDTH + Spacing.LG, stripBtn.preferredWidth()), w / 3);
        Rect[] foot =
                Flow.row(v[5], Spacing.SM, Flow.Justify.START, bw, Flow.flex(1), Math.min(Spacing.BUTTON_WIDTH, w / 4));
        layer.add(stripBtn).setBounds(foot[0]);
        statusRect = foot[1];
        layer.add(new UIButton(com.pwp.coreclient.ui.UINav.backLabel(parent), this::onClose)
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK))
                .setBounds(foot[2]);
        relayout();
    }

    // ================================================================ данные

    private List<JsonObject> factions() {
        List<JsonObject> out = new ArrayList<>();
        if (data == null || !data.has("factions")) return out;
        for (JsonElement e : data.getAsJsonArray("factions")) if (e.isJsonObject()) out.add(e.getAsJsonObject());
        return out;
    }

    private JsonObject currentFaction() {
        for (JsonObject f : factions()) if (str(f, "id").equals(faction)) return f;
        return null;
    }

    private static List<JsonObject> list(JsonObject f, String key) {
        List<JsonObject> out = new ArrayList<>();
        if (f == null || !f.has(key) || !f.get(key).isJsonArray()) return out;
        for (JsonElement e : f.getAsJsonArray(key)) if (e.isJsonObject()) out.add(e.getAsJsonObject());
        return out;
    }

    private static String zone() {
        return data == null ? "" : str(data, "zone");
    }

    // ================================================================ раскладка

    private void relayout() {
        laidOutFor = version;
        dynamic.forEach(layer::remove);
        dynamic.clear();
        List<JsonObject> fs = factions();
        if (!fs.isEmpty() && fs.stream().noneMatch(f -> str(f, "id").equals(faction))) faction = str(fs.get(0), "id");
        if (mode == null && data != null) mode = "TANKS".equals(zone()) ? Mode.VEHICLES : Mode.GEAR;
        if (mode == null) mode = Mode.GEAR;
        layoutZones();
        layoutModes();
        layoutFlags(fs);
        if (mode == Mode.GEAR) layoutKits();
        else layoutVehicles();
    }

    private <T extends UIWidget> T dyn(T w) {
        dynamic.add(layer.add(w));
        return w;
    }

    /** Три зоны лобби в ряд. */
    private void layoutZones() {
        LobbyRange.Zone[] zones = LobbyRange.Zone.values();
        Rect[] cells = Flow.row(zonesRect, Spacing.SM, Flow.Justify.START, Flow.flex(1), Flow.flex(1), Flow.flex(1));
        for (int i = 0; i < zones.length; i++) dyn(new ZoneCard(zones[i])).setBounds(cells[i]);
    }

    /** «Снаряжение | Техника» — один выбор из двух, сегментным переключателем. */
    private void layoutModes() {
        dyn(new UISegmented(
                                List.of(
                                        Component.translatable("gui.pwpwarfare.lobby_range.mode.gear"),
                                        Component.translatable("gui.pwpwarfare.lobby_range.mode.vehicles")),
                                () -> mode == Mode.VEHICLES ? 1 : 0,
                                i -> setMode(i == 1 ? Mode.VEHICLES : Mode.GEAR))
                        .icon(0, UIIcon.DIRECT_COMBAT)
                        .icon(1, UIIcon.VEHICLE))
                .setBounds(modeRect);
    }

    private void setMode(Mode m) {
        mode = m;
        relayout();
    }

    /** Фракции флагами (флаг сверху, имя снизу); выбранная — в рамке. */
    private void layoutFlags(List<JsonObject> fs) {
        if (fs.isEmpty()) return;
        int n = fs.size();
        int tw = Math.min(80, (flagsRect.w() - Spacing.XS * (n - 1)) / n);
        // имена под флагами — у всех или ни у кого
        flagNames = fs.stream().allMatch(f -> font.width(LobbyText.faction(str(f, "id"))) <= tw - 4);
        for (int i = 0; i < n; i++) {
            String id = str(fs.get(i), "id");
            dyn(new FlagTab(id))
                    .setBounds(Rect.of(flagsRect.x() + i * (tw + Spacing.XS), flagsRect.y(), tw, flagsRect.h()));
        }
    }

    /** Плитки сеткой: колонок — сколько влезает (2–6), высота — от высоты экрана. */
    private Rect[] grid(int count) {
        return grid(count, 0);
    }

    /** Плитки сеткой ниже строки высотой {@code top} (строка «Мишени» на вкладке «Техника»). */
    private Rect[] grid(int count, int top) {
        int gap = Spacing.XS;
        Rect box = area.bounds();
        int cols = Math.max(2, Math.min(6, (box.w() + gap) / (TILE_MIN_W + gap)));
        int th = tight ? TILE_H_TIGHT : TILE_H;
        int rows = (count + cols - 1) / cols;
        int full = area.contentWidth(top + rows * (th + gap));
        int cw = (full - gap * (cols - 1)) / cols;
        Rect[] out = new Rect[count];
        for (int i = 0; i < count; i++)
            out[i] = Rect.of((i % cols) * (cw + gap), top + (i / cols) * (th + gap), cw, th);
        return out;
    }

    private void layoutKits() {
        area.clear();
        List<JsonObject> kits = list(currentFaction(), "kits");
        Rect[] cells = grid(kits.size());
        String f = faction;
        for (int i = 0; i < kits.size(); i++) {
            String kit = str(kits.get(i), "name");
            area.place(
                    new PickTile(
                            KitListScreen.kitIcon(kit),
                            32,
                            com.pigeostudios.pwp.warfare.network.KitAccess.displayName(kit),
                            RoleGrid.whatYouDo(kit),
                            Component.translatable("gui.pwpwarfare.lobby_range.take"),
                            () -> take(f, kit)),
                    cells[i]);
        }
    }

    private void layoutVehicles() {
        area.clear();
        int top = layoutTargets();
        List<JsonObject> vs = list(currentFaction(), "vehicles");
        Rect[] cells = grid(vs.size(), top);
        String f = faction;
        for (int i = 0; i < vs.size(); i++) {
            JsonObject v = vs.get(i);
            String name = str(v, "name");
            String cat = str(v, "category");
            String icon = VehicleCategory.icon(cat, true);
            String key = VehicleCategory.langKey(cat);
            area.place(
                    new PickTile(
                            icon == null
                                    ? null
                                    : com.pigeostudios.pwp.warfare.client.Tex.of(
                                            "textures/gui/map_icons/" + icon + ".png"),
                            64,
                            Component.literal(str(v, "display")),
                            key == null ? null : Component.translatable(key),
                            Component.translatable("gui.pwpwarfare.lobby_range.to_pad"),
                            () -> takeVehicle(f, name)),
                    cells[i]);
        }
    }

    /**
     * Строка над машинами: «Мишени:» и раскладка мишеней танкодрома (одна на всех) — смешанные, лёгкие, тяжёлые,
     * авиация. Возвращает высоту строки с отступом (0 — сервер раскладку не прислал).
     */
    private int layoutTargets() {
        if (data == null || !data.has("layout")) return 0;
        LobbyRange.Layout[] all = LobbyRange.Layout.values();
        List<Component> labels = new ArrayList<>();
        for (LobbyRange.Layout l : all)
            labels.add(Component.translatable(
                    "gui.pwpwarfare.lobby_range.layout." + l.name().toLowerCase(java.util.Locale.ROOT)));
        UISegmented seg = new UISegmented(
                labels,
                () -> {
                    LobbyRange.Layout l = LobbyRange.Layout.parse(str(data, "layout"));
                    return l == null ? 0 : l.ordinal();
                },
                i -> setLayout(all[i]));
        int h = tight ? Spacing.BUTTON_SMALL_HEIGHT : Spacing.BUTTON_HEIGHT;
        int w = area.contentWidth(1000);
        Component cap = Component.translatable("gui.pwpwarfare.lobby_range.targets");
        int capW = font.width(cap) + Spacing.SM;
        int segW = Math.min(seg.preferredWidth(), w);
        // подпись — если влезает рядом с переключателем целиком
        boolean withCap = capW + segW <= w;
        if (withCap) area.place(new Caption(cap), Rect.of(0, 0, capW, h));
        area.place(seg, Rect.of(withCap ? capW : 0, 0, segW, h));
        return h + Spacing.SM;
    }

    private void setLayout(LobbyRange.Layout l) {
        if (preview) {
            data.addProperty("layout", l.name());
            return;
        }
        send(new LobbyRangePackets.SetLayout((byte) l.ordinal()));
        // ответ с новой раскладкой (или прежней, если сервер отказал) — после пакета: порядок сохраняется
        com.pwp.coreclient.network.PacketHandler.INSTANCE.sendToServer(new DataRequest(LobbyRangeService.TYPE, "{}"));
    }

    /** Подпись слева от переключателя, по центру строки. */
    private final class Caption extends UIWidget {
        private final Component text;

        Caption(Component text) {
            super(0, 0, 0, 0);
            this.text = text;
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            Rect b = bounds();
            g.drawString(font, text, b.x(), b.y() + (b.h() - font.lineHeight) / 2 + 1, PWPTheme.Colors.TEXT_SECONDARY);
        }
    }

    // ================================================================ действия

    private void send(Object packet) {
        if (preview) return;
        com.pigeostudios.pwp.warfare.network.PacketHandler.INSTANCE.sendToServer(packet);
    }

    private void take(String f, String kit) {
        send(new LobbyRangePackets.Take(f, kit));
        if (!preview) closeToWorld();
    }

    private void takeVehicle(String f, String name) {
        send(new LobbyRangePackets.TakeVehicle(f, name));
        if (!preview) closeToWorld();
    }

    private void goZone(LobbyRange.Zone z) {
        send(new LobbyRangePackets.GoZone((byte) z.ordinal()));
        if (!preview) closeToWorld();
    }

    /**
     * Действие сделано (роль, машина, перенос) — в мир, а не обратно в меню лобби: лобби под мышью ловило
     * следующий клик (плитка «Профиль» на месте плиток ролей). «Готово» и Esc по-прежнему возвращают к родителю.
     */
    private void closeToWorld() {
        if (parent instanceof com.pwp.coreclient.gui.screens.PWPLobbyScreen lobby) lobby.onClose();
        else Minecraft.getInstance().setScreen(null);
    }

    private void strip() {
        send(new LobbyRangePackets.Strip());
    }

    // ================================================================ виджеты

    /** Зона: значок, имя, что там; своя — «Вы здесь» и акцент. Клик — перенос. */
    private final class ZoneCard extends UIWidget {
        private final LobbyRange.Zone zone;
        private boolean hover;

        ZoneCard(LobbyRange.Zone zone) {
            super(0, 0, 0, 0);
            this.zone = zone;
        }

        private boolean here() {
            return zone.name().equals(zone());
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float pt) {
            Rect b = bounds();
            boolean h = isMouseOver(mx, my) && !here();
            hover = UISound.hoverEdge(hover, h);
            UIDraw.glass(g, b, opacity(), h || here());
            int accent =
                    here() ? PWPTheme.Colors.ACCENT : h ? PWPTheme.Colors.TEXT_PRIMARY : PWPTheme.Colors.TEXT_SECONDARY;
            UIDraw.accentBar(g, b.x(), b.y(), b.h(), Spacing.ACCENT_BAR, accent);
            String id = zone.name().toLowerCase(java.util.Locale.ROOT);
            UIIcon icon =
                    switch (zone) {
                        case HUB -> UIIcon.PROFILE;
                        case INFANTRY -> UIIcon.DIRECT_COMBAT;
                        case TANKS -> UIIcon.VEHICLE;
                    };
            int s = 20;
            int x = b.x() + Spacing.SM;
            UIDraw.icon(g, icon, x, b.y() + (b.h() - s) / 2, s, accent);
            int tx = x + s + Spacing.SM;
            int tw = Math.max(0, b.right() - Spacing.XS - tx);
            Component title = Component.translatable("gui.pwpwarfare.lobby_range.zone." + id);
            Component sub = here()
                    ? Component.translatable("gui.pwpwarfare.lobby_range.here")
                    : Component.translatable("gui.pwpwarfare.lobby_range.zone." + id + ".desc");
            int ty = b.y() + (b.h() - font.lineHeight * 2 - 3) / 2;
            g.drawString(font, cut(font, title, tw), tx, ty, PWPTheme.Colors.TEXT_PRIMARY);
            g.drawString(
                    font,
                    cut(font, sub, tw),
                    tx,
                    ty + font.lineHeight + 3,
                    here() ? PWPTheme.Colors.TEXT_ACCENT : PWPTheme.Colors.TEXT_SECONDARY);
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            if (button != 0 || !isMouseOver(mx, my) || here()) return false;
            UISound.click();
            goZone(zone);
            return true;
        }
    }

    /** Фракция: флаг (нет картинки — первая буква) и имя под ним. */
    private final class FlagTab extends UIWidget {
        private final String id;
        private final ResourceLocation flag;
        private boolean hover;

        FlagTab(String id) {
            super(0, 0, 0, 0);
            this.id = id;
            ResourceLocation f = TeamRoster.flag(id);
            this.flag = f != null && flagExists(f) ? f : null;
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float pt) {
            Rect b = bounds();
            boolean sel = id.equals(faction);
            boolean h = isMouseOver(mx, my);
            hover = UISound.hoverEdge(hover, h && !sel);
            UIDraw.glass(g, b, opacity(), sel || h);
            if (h) hoveredFaction = id;
            Component name = LobbyText.faction(id);
            // имя — только целиком (обрубки «Гер…» хуже, чем ничего): не влезло — флаг крупнее, имя в подсказке
            // при наведении и в строке над списком
            boolean named = flagNames;
            int fh = Math.max(10, b.h() - (named ? font.lineHeight + 8 : 6));
            int fw = Math.min(b.w() - 6, fh * 64 / 36);
            fh = fw * 36 / 64;
            int fy = named ? b.y() + 3 : b.y() + (b.h() - fh) / 2;
            Rect fr = Rect.of(b.x() + (b.w() - fw) / 2, fy, fw, fh);
            if (flag != null) {
                RenderSystem.enableBlend();
                g.blit(flag, fr.x(), fr.y(), fr.w(), fr.h(), 0, 0, 64, 36, 64, 36);
                RenderSystem.disableBlend();
                if (!sel) UIDraw.rect(g, fr, 0x55000000);
            } else {
                UIDraw.rect(g, fr, 0x66000000);
            }
            if (named) {
                int lw = font.width(name);
                g.drawString(
                        font,
                        name,
                        b.x() + (b.w() - lw) / 2,
                        b.bottom() - font.lineHeight - 2,
                        sel ? PWPTheme.Colors.TEXT_ACCENT : PWPTheme.Colors.TEXT_SECONDARY);
            }
            if (sel) UIDraw.outline(g, b, PWPTheme.Colors.ACCENT);
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            if (button != 0 || !isMouseOver(mx, my) || id.equals(faction)) return false;
            UISound.click();
            faction = id;
            relayout();
            return true;
        }
    }

    private static boolean flagExists(ResourceLocation rl) {
        return FLAG_EXISTS.computeIfAbsent(rl.toString(), k -> Minecraft.getInstance()
                .getResourceManager()
                .getResource(rl)
                .isPresent());
    }

    /**
     * Плитка роли или машины, как выбор роли в Squad: силуэт крупно по центру, имя и что делает; при наведении — подпись
     * действия («Взять» / «На площадку») вместо пояснения и жёлтая линия снизу. Клик — действие.
     */
    private final class PickTile extends UIWidget {
        private final ResourceLocation icon;
        private final int tex;
        private final Component name;
        private final Component what;
        private final Component action;
        private final Runnable onPress;
        private final UIAnim hover = new UIAnim(0F, PWPTheme.Animations.DURATION_FAST, UIAnim.EASE_OUT_CUBIC);
        private boolean hoverSound;

        PickTile(ResourceLocation icon, int tex, Component name, Component what, Component action, Runnable onPress) {
            super(0, 0, 0, 0);
            this.icon = icon;
            this.tex = tex;
            this.name = name;
            this.what = what;
            this.action = action;
            this.onPress = onPress;
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            boolean over = isMouseOver(mouseX, mouseY);
            hoverSound = UISound.hoverEdge(hoverSound, over);
            float h = hover.to(over ? 1F : 0F).value();
            Rect b = bounds();
            UIDraw.rect(g, b, PWPTheme.Colors.lerp(PWPTheme.Colors.SURFACE, PWPTheme.Colors.SURFACE_LIGHT, h));
            int lh = font.lineHeight;
            int s = Math.max(16, Math.min(32, b.h() - 2 * lh - 10));
            if (icon != null) {
                RenderSystem.enableBlend();
                int ix = b.x() + (b.w() - s) / 2;
                g.blit(icon, ix, b.y() + 4 - Math.round(h), s, s, 0, 0, tex, tex, tex, tex);
                RenderSystem.disableBlend();
            }
            // имя целиком — в две строки, если надо («Механик-водитель», «Тяжёлый пулемётчик»), без «…»;
            // пояснение — строкой под именем, только если влезает целиком, иначе подсказкой при наведении
            int tw = b.w() - 6;
            int ny = b.y() + 4 + s + 3;
            List<FormattedCharSequence> nameLines = font.split(name, tw);
            int shown = Math.min(2, nameLines.size());
            int room = (b.bottom() - 2 - ny) / (lh + 1);
            if (shown > room) shown = Math.max(1, room);
            for (int i = 0; i < shown; i++) {
                FormattedCharSequence line = i == shown - 1 && nameLines.size() > shown
                        ? (i == 0
                                ? cut(font, name, tw)
                                : cutEllipsis(font, nameLines.subList(i - 1, nameLines.size()), tw))
                        : nameLines.get(i);
                g.drawString(
                        font, line, b.x() + (b.w() - font.width(line)) / 2, ny, PWPTheme.Colors.TEXT_PRIMARY, true);
                ny += lh + 1;
            }
            boolean whatFits = what != null && font.width(what) <= tw;
            Component sub = h > 0.5F ? action : whatFits ? what : null;
            if (sub != null && ny + lh <= b.bottom() - 2) {
                Component t = UIDraw.ellipsize(font, sub, tw);
                int c = h > 0.5F ? PWPTheme.Colors.TEXT_ACCENT : PWPTheme.Colors.TEXT_SECONDARY;
                UIDraw.text(g, font, t, b.x() + (b.w() - font.width(t)) / 2, ny, c, false);
            }
            if (over && what != null && !whatFits) hoveredWhat = what;
            int lw = Math.round(b.w() * h);
            if (lw > 0) UIDraw.rect(g, Rect.of(b.x(), b.bottom() - 2, lw, 2), PWPTheme.Colors.ACCENT);
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            if (button != 0 || !isMouseOver(mx, my)) return false;
            UISound.click();
            onPress.run();
            return true;
        }
    }

    private static FormattedCharSequence cut(Font f, Component c, int w) {
        if (f.width(c) <= w) return c.getVisualOrderText();
        String ell = "…";
        return net.minecraft.locale.Language.getInstance()
                .getVisualOrder(net.minecraft.network.chat.FormattedText.composite(
                        f.substrByWidth(c, Math.max(0, w - f.width(ell))),
                        net.minecraft.network.chat.FormattedText.of(ell)));
    }

    /** Вторая строка из оставшегося текста, обрезанная с «…». */
    private static FormattedCharSequence cutEllipsis(Font f, List<FormattedCharSequence> lines, int w) {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < lines.size(); i++) {
            lines.get(i).accept((idx, style, cp) -> {
                sb.appendCodePoint(cp);
                return true;
            });
            sb.append(' ');
        }
        return cut(f, Component.literal(sb.toString().trim()), w);
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    /** Подсказка под вкладками: как пользоваться, либо почему пусто. */
    private Component hint() {
        if (data == null) return Component.translatable("pwp_core.ui.loading");
        if (data.has("active") && !data.get("active").getAsBoolean())
            return Component.translatable("gui.pwpwarfare.lobby_range.lobby_only");
        if (!data.has("ready") || !data.get("ready").getAsBoolean())
            return Component.translatable("gui.pwpwarfare.lobby_range.loading");
        // имя выбранной фракции — первым: под флагами его может не быть
        Component f = LobbyText.faction(faction).copy().withStyle(s -> s.withColor(PWPTheme.Colors.TEXT_PRIMARY));
        if (mode == Mode.VEHICLES) {
            if (list(currentFaction(), "vehicles").isEmpty())
                return Component.translatable("gui.pwpwarfare.lobby_range.no_vehicles");
            return Component.translatable("gui.pwpwarfare.lobby_range.hint_vehicles", f);
        }
        return Component.translatable(
                "gui.pwpwarfare.lobby_range.hint", f, LobbyRange.DISTANCES[0], LobbyRange.maxDistance());
    }

    /** Строка в подвале: своя машина и занятые площадки. */
    private Component status() {
        if (data == null) return Component.empty();
        String mine = str(data, "myVehicle");
        int busy = data.has("padsBusy") ? data.get("padsBusy").getAsInt() : 0;
        int pads = data.has("pads") ? data.get("pads").getAsInt() : LobbyRange.PAD_COUNT;
        return mine.isEmpty()
                ? Component.translatable("gui.pwpwarfare.lobby_range.pads", busy, pads)
                : Component.translatable("gui.pwpwarfare.lobby_range.my_vehicle", mine, busy, pads);
    }

    @Override
    public void tick() {
        if (laidOutFor != version && area != null) relayout();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        PWPPauseScreen.renderMenuBackground(g, width, height);
        Fit.Density d = PWPChrome.density(width, height);
        Rect bar = PWPChrome.topBar(g, PWPTheme.Fonts.display(), width, d, 1F, null);
        PWPChrome.profileStrip(g, PWPTheme.Fonts.display(), bar, width, preview);
        int y = hintRect.y();
        for (FormattedCharSequence line : font.split(hint(), hintRect.w())) {
            if (y + font.lineHeight > hintRect.y() + hintRect.h()) break;
            g.drawString(font, line, hintRect.x(), y, PWPTheme.Colors.TEXT_SECONDARY);
            y += font.lineHeight + 2;
        }
        // подвал: строка, а длинное (имя машины) — в две строки, третья не влезет
        int sw = Math.max(0, statusRect.w() - Spacing.XS);
        List<FormattedCharSequence> st = font.split(status(), sw);
        int shown = Math.min(2, st.size());
        int lh = font.lineHeight + 1;
        int sy = statusRect.y() + (statusRect.h() - shown * lh + 1) / 2;
        for (int i = 0; i < shown; i++) {
            FormattedCharSequence line = i == 1 && st.size() > 2 ? cutEllipsis(font, st, sw) : st.get(i);
            g.drawString(font, line, statusRect.x() + Spacing.XS, sy + i * lh, PWPTheme.Colors.TEXT_SECONDARY);
        }
        hoveredFaction = null;
        hoveredWhat = null;
        layer.render(g, mouseX, mouseY, partialTick, width, height);
        if (hoveredWhat != null) g.renderTooltip(font, font.split(hoveredWhat, 200), mouseX, mouseY);
        if (hoveredFaction != null && !flagNames)
            g.renderTooltip(font, LobbyText.faction(hoveredFaction), mouseX, mouseY);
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
