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
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UIScrollArea;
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
 * «Стрельбище» в «Меню PWP» (только в лобби). Сверху — три зоны лобби (хаб, пехотное стрельбище, танкодром): клик
 * переносит, своя помечена «Вы здесь». Ниже — «Снаряжение» или «Техника»: фракция флагом, роли («Взять» — снаряжение
 * роли и бесконечный ящик патронов) или машины («На площадку» — машина на свободную площадку танкодрома, ты за рулём).
 * Данные — тип {@link LobbyRangeService#TYPE}, действия — {@link LobbyRangePackets}. Тест-стенд: {@code /pwpui} →
 * {@code warfare.lobby_range}.
 */
@OnlyIn(Dist.CLIENT)
public class LobbyRangeScreen extends Screen {
    private static final Logger LOG = LoggerFactory.getLogger(LobbyRangeScreen.class);
    private static final int ROW_H = 40;
    private static final int TAKE_W = 84;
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
                        + "\"pads\":8,\"padsBusy\":3,\"factions\":["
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
        if (!preview) {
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
        int listMin = 3 * (ROW_H + Spacing.XS);
        int full = ZONE_H + actionH + font.lineHeight * 2 + Spacing.XS + FLAG_H + actionH + 5 * Spacing.SM;
        boolean tight = body.h() - full < listMin;
        Rect[] v;
        if (tight) {
            int hintH = font.lineHeight + 2;
            v = Flow.column(
                    body, Spacing.XS, Flow.Justify.START, ZONE_H_TIGHT, FLAG_H_TIGHT, hintH, Flow.flex(1), actionH);
            zonesRect = v[0];
            int modeW = Math.max(
                            font.width(Component.translatable("gui.pwpwarfare.lobby_range.mode.gear")),
                            font.width(Component.translatable("gui.pwpwarfare.lobby_range.mode.vehicles")))
                    + Spacing.ICON_SIZE
                    + 40;
            Rect row = v[1];
            modeRect = Rect.of(row.x(), row.y() + (row.h() - actionH) / 2, 2 * modeW + Spacing.XS, actionH);
            int fx = modeRect.right() + Spacing.SM;
            flagsRect = Rect.of(fx, row.y(), Math.max(0, row.right() - fx), row.h());
            hintRect = v[2];
            area = layer.add(new UIScrollArea());
            area.setBounds(v[3]);
            v = new Rect[] {v[0], v[1], v[2], v[1], v[3], v[4]};
        } else {
            int hintH = font.lineHeight * 2 + Spacing.XS;
            v = Flow.column(
                    body, Spacing.SM, Flow.Justify.START, ZONE_H, actionH, hintH, FLAG_H, Flow.flex(1), actionH);
            zonesRect = v[0];
            modeRect = v[1];
            hintRect = v[2];
            flagsRect = v[3];
            area = layer.add(new UIScrollArea());
            area.setBounds(v[4]);
        }
        int bw = Math.min(Spacing.BUTTON_WIDTH + Spacing.LG, w / 3);
        Rect[] foot =
                Flow.row(v[5], Spacing.SM, Flow.Justify.START, bw, Flow.flex(1), Math.min(Spacing.BUTTON_WIDTH, w / 4));
        layer.add(new UIButton(Component.translatable("gui.pwpwarfare.lobby_range.strip"), this::strip)
                        .style(UIButton.Style.GHOST)
                        .icon(UIIcon.CLOSE))
                .setBounds(foot[0]);
        statusRect = foot[1];
        layer.add(new UIButton(Component.translatable("pwp_core.ui_settings.done"), this::onClose)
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

    /** «Снаряжение» | «Техника». */
    private void layoutModes() {
        // вкладка не уже своей надписи (иначе «Снаряжен…»)
        int need = Math.max(
                        font.width(Component.translatable("gui.pwpwarfare.lobby_range.mode.gear")),
                        font.width(Component.translatable("gui.pwpwarfare.lobby_range.mode.vehicles")))
                + Spacing.ICON_SIZE
                + 40;
        int bw = Math.min(Math.max(Spacing.BUTTON_WIDTH + Spacing.LG, need), (modeRect.w() - Spacing.XS) / 2);
        Rect[] r = Flow.row(modeRect, Spacing.XS, Flow.Justify.START, bw, bw, Flow.flex(1));
        dyn(new UIButton(Component.translatable("gui.pwpwarfare.lobby_range.mode.gear"), () -> setMode(Mode.GEAR))
                        .icon(UIIcon.DIRECT_COMBAT)
                        .style(mode == Mode.GEAR ? UIButton.Style.ACCENT : UIButton.Style.DARK)
                        .selected(mode == Mode.GEAR))
                .setBounds(r[0]);
        dyn(new UIButton(
                                Component.translatable("gui.pwpwarfare.lobby_range.mode.vehicles"),
                                () -> setMode(Mode.VEHICLES))
                        .icon(UIIcon.VEHICLE)
                        .style(mode == Mode.VEHICLES ? UIButton.Style.ACCENT : UIButton.Style.DARK)
                        .selected(mode == Mode.VEHICLES))
                .setBounds(r[1]);
    }

    private void setMode(Mode m) {
        mode = m;
        relayout();
    }

    /** Фракции флагами (флаг сверху, имя снизу); выбранная — в рамке. */
    private void layoutFlags(List<JsonObject> fs) {
        if (fs.isEmpty()) return;
        int n = fs.size();
        int tw = Math.min(96, (flagsRect.w() - Spacing.XS * (n - 1)) / n);
        // имена под флагами — у всех или ни у кого
        flagNames = fs.stream().allMatch(f -> font.width(LobbyText.faction(str(f, "id"))) <= tw - 4);
        for (int i = 0; i < n; i++) {
            String id = str(fs.get(i), "id");
            dyn(new FlagTab(id))
                    .setBounds(Rect.of(flagsRect.x() + i * (tw + Spacing.XS), flagsRect.y(), tw, flagsRect.h()));
        }
    }

    /** Строки в одну-две колонки по ширине. */
    private Rect[] grid(int count) {
        int gap = Spacing.XS;
        Rect box = area.bounds();
        int cols = box.w() >= 2 * 280 + gap ? 2 : 1;
        int rows = (count + cols - 1) / cols;
        int full = area.contentWidth(rows * (ROW_H + gap));
        int cw = (full - gap * (cols - 1)) / cols;
        Rect[] out = new Rect[count];
        for (int i = 0; i < count; i++)
            out[i] = Rect.of((i % cols) * (cw + gap), (i / cols) * (ROW_H + gap), cw, ROW_H);
        return out;
    }

    private Rect takeButton(Rect row) {
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        return Rect.of(row.x() + row.w() - TAKE_W - Spacing.XS, row.y() + (ROW_H - bh) / 2, TAKE_W, bh);
    }

    private void layoutKits() {
        area.clear();
        List<JsonObject> kits = list(currentFaction(), "kits");
        Rect[] cells = grid(kits.size());
        String f = faction;
        for (int i = 0; i < kits.size(); i++) {
            String kit = str(kits.get(i), "name");
            area.place(
                    new Row(
                            KitListScreen.kitIcon(kit),
                            null,
                            com.pigeostudios.pwp.warfare.network.KitAccess.displayName(kit),
                            RoleGrid.whatYouDo(kit)),
                    cells[i]);
            area.place(
                    new UIButton(Component.translatable("gui.pwpwarfare.lobby_range.take"), () -> take(f, kit))
                            .style(UIButton.Style.PRIMARY),
                    takeButton(cells[i]));
        }
    }

    private void layoutVehicles() {
        area.clear();
        List<JsonObject> vs = list(currentFaction(), "vehicles");
        Rect[] cells = grid(vs.size());
        String f = faction;
        for (int i = 0; i < vs.size(); i++) {
            JsonObject v = vs.get(i);
            String name = str(v, "name");
            String cat = str(v, "category");
            String icon = VehicleCategory.icon(cat, true);
            String key = VehicleCategory.langKey(cat);
            area.place(
                    new Row(
                            null,
                            icon == null
                                    ? null
                                    : com.pigeostudios.pwp.warfare.client.Tex.of(
                                            "textures/gui/map_icons/" + icon + ".png"),
                            Component.literal(str(v, "display")),
                            key == null ? null : Component.translatable(key)),
                    cells[i]);
            area.place(
                    new UIButton(
                                    Component.translatable("gui.pwpwarfare.lobby_range.to_pad"),
                                    () -> takeVehicle(f, name))
                            .style(UIButton.Style.PRIMARY),
                    takeButton(cells[i]));
        }
    }

    // ================================================================ действия

    private void send(Object packet) {
        if (preview) return;
        com.pigeostudios.pwp.warfare.network.PacketHandler.INSTANCE.sendToServer(packet);
    }

    private void take(String f, String kit) {
        send(new LobbyRangePackets.Take(f, kit));
        if (!preview) onClose();
    }

    private void takeVehicle(String f, String name) {
        send(new LobbyRangePackets.TakeVehicle(f, name));
        if (!preview) onClose();
    }

    private void goZone(LobbyRange.Zone z) {
        send(new LobbyRangePackets.GoZone((byte) z.ordinal()));
        if (!preview) onClose();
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

    /** Строка списка: значок роли (белый) или значок машины, имя и пояснение в две строки; справа — кнопка. */
    private final class Row extends UIWidget {
        private final ResourceLocation roleIcon;
        private final ResourceLocation vehicleIcon;
        private final Component name;
        private final Component what;

        Row(ResourceLocation roleIcon, ResourceLocation vehicleIcon, Component name, Component what) {
            super(0, 0, 0, 0);
            this.roleIcon = roleIcon;
            this.vehicleIcon = vehicleIcon;
            this.name = name;
            this.what = what;
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            Rect b = bounds();
            UIDraw.glass(g, b, opacity(), false);
            int s = Spacing.ICON_SIZE + 6;
            int x = b.x() + Spacing.XS;
            int iy = b.y() + (b.h() - s) / 2;
            ResourceLocation icon = roleIcon != null ? roleIcon : vehicleIcon;
            if (icon != null) {
                RenderSystem.enableBlend();
                int tex = roleIcon != null ? 32 : 64;
                g.blit(icon, x, iy, s, s, 0, 0, tex, tex, tex, tex);
                RenderSystem.disableBlend();
            }
            int tx = x + s + Spacing.XS;
            int tw = Math.max(0, b.right() - TAKE_W - 2 * Spacing.XS - tx);
            if (what == null) {
                g.drawString(
                        font,
                        cut(font, name, tw),
                        tx,
                        b.y() + (b.h() - font.lineHeight) / 2,
                        PWPTheme.Colors.TEXT_PRIMARY);
                return;
            }
            List<FormattedCharSequence> lines = font.split(what, tw);
            int shown = Math.min(2, lines.size());
            int total = font.lineHeight + 2 + shown * (font.lineHeight + 1);
            int y = b.y() + (b.h() - total) / 2;
            g.drawString(font, cut(font, name, tw), tx, y, PWPTheme.Colors.TEXT_PRIMARY);
            y += font.lineHeight + 2;
            for (int i = 0; i < shown; i++) {
                FormattedCharSequence line = lines.get(i);
                // не влезло в две строки — вторая с «…»
                if (i == 1 && lines.size() > 2) line = cutEllipsis(font, lines, tw);
                g.drawString(font, line, tx, y, PWPTheme.Colors.TEXT_SECONDARY);
                y += font.lineHeight + 1;
            }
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
        PWPChrome.topBar(g, PWPTheme.Fonts.display(), width, d, 1F, title);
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
        layer.render(g, mouseX, mouseY, partialTick, width, height);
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
        Minecraft.getInstance().setScreen(parent);
    }
}
