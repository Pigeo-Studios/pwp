package com.pigeostudios.pwp.warfare.client.gui;

import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.gui.deploy.DeployData;
import com.pigeostudios.pwp.warfare.client.gui.deploy.TeamRoster;
import com.pigeostudios.pwp.warfare.client.gui.map.MapChrome;
import com.pigeostudios.pwp.warfare.client.gui.map.VehicleLegend;
import com.pigeostudios.pwp.warfare.client.gui.ui.SquadList;
import com.pigeostudios.pwp.warfare.client.gui.ui.WDraw;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketPlaceMarker;
import com.pigeostudios.pwp.warfare.network.PacketPlacePath;
import com.pigeostudios.pwp.warfare.network.PacketRemoveMarker;
import com.pigeostudios.pwp.warfare.network.PacketRequestCMD;
import com.pigeostudios.pwp.warfare.squad.SquadPackets;
import com.pigeostudios.pwp.warfare.world.MapMarker;
import com.pigeostudios.pwp.warfare.world.PathPoint;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.util.Parse;
import com.pwp.coreclient.gui.components.PWPButton;
import com.pwp.coreclient.gui.components.PWPContextMenu;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIBackdrop;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIFlatColumn;
import com.pwp.coreclient.ui.UITooltip;
import com.pwp.coreclient.ui.layout.Align;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.MapScreenLayout;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

public class SquadMapScreen extends Screen {

    /**
     * Геометрия экрана: панели и область карты (одна функция для рисования и кликов). {@code full} — раскладка вида
     * по Squad ({@link MapChrome#V2}), иначе null; в ней {@code top/bottom/right} пустые.
     */
    private record Layout(
            Rect top,
            Rect bottom,
            Rect left,
            Rect squadList,
            Rect createRow,
            Rect right,
            Rect map,
            MapScreenLayout.Full full) {}

    /** Способности командира в панели «Поддержка»: id, ключ подписи {@code pwp_ui_map.support.<ключ>}, значок. */
    private static final String[] SUPPORT_IDS = {"UAV", "SUPPLY", "ARTILLERY", "CAS"};

    private static final String[] SUPPORT_KEYS = {"uav", "supply", "artillery", "cas"};
    private static final WarfareIcon[] SUPPORT_ICONS = {
        WarfareIcon.UAV, WarfareIcon.CRATE, WarfareIcon.ARTILLERY, WarfareIcon.CAS
    };

    /** Окно техники открыто (значок в строке над картой). */
    private boolean vehiclesOpen;
    /** Список ударов под кнопкой «Поддержка» раскрыт. */
    private boolean supportOpen;
    /** Способность, для которой ждём точку на карте (выбрана в панели «Поддержка»); null — нет. */
    private String pendingAbility;
    /** Имя карты под шкалой (подобрано по ширине в {@link #layoutV2}); null — не влезло. */
    private Component v2MapName;

    private final SquadMapRenderer map = new SquadMapRenderer();
    private final VehicleLegend legend = new VehicleLegend();
    private final SquadContextMenu ctx = new SquadContextMenu();
    private final PWPContextMenu contextMenu = new PWPContextMenu();
    private final Set<Integer> expandedSquads = new HashSet<>();
    private final Screen parent;
    private int mX, mY, mMapW, mMapH;
    private boolean pathActive;
    private List<List<PathPoint>> activeGroups;
    private int activeSquadId = -1;
    private int activeSquadKey = -1;
    private int pathCounter;
    private PWPButton applyCmdBtn;
    private PWPButton createSquadBtn;
    private EditBox squadInput;
    private int mySquadId = -1;

    private static final ResourceLocation TICKET_ICON =
            new ResourceLocation("pwpwarfare", "textures/gui/minimap_tickets.png");

    public SquadMapScreen() {
        this(null);
    }

    public SquadMapScreen(Screen parent) {
        super(Component.translatable("gui.pwpwarfare.map.title"));
        this.parent = parent;
    }

    /** Последний зум карты M (блоков на пиксель) — переживает закрытие экрана; 0 — «вся карта». */
    private static double savedScale = 0.0;

    /**
     * Свой зум, как у карты деплоя: колесо приближает к курсору глубже «всей карты». Нижняя граница —
     * {@link WTheme#DEPLOY_MAP_MIN_BPP}, верхняя — вся карта с запасом. Повторный init (ресайз) зум не
     * сбрасывает; центрирование на игроке — только при первом открытии.
     */
    private void initZoom() {
        double size = ClientData.mapSizeBlocks;
        double fit = size > 0 ? Math.max(size / Math.max(1, mMapW), size / Math.max(1, mMapH)) : 4.0;
        // вид по Squad: карта заполняет всю (неквадратную) область — по большей стороне, лишнее уходит за край и
        // досматривается сдвигом; «вся зона целиком» остаётся пределом отдаления колесом
        double cover = size > 0 ? Math.min(size / Math.max(1, mMapW), size / Math.max(1, mMapH)) : fit;
        double start = MapChrome.V2 ? cover : fit;
        boolean first = map.localScale <= 0;
        map.fitScale = 0;
        map.localMin = WTheme.DEPLOY_MAP_MIN_BPP;
        map.localMax = Math.max(fit * WTheme.DEPLOY_MAP_FIT_SLACK, WTheme.DEPLOY_MAP_MIN_BPP * 2);
        double want = first ? (savedScale > 0 ? savedScale : start) : map.localScale;
        map.localScale = Math.max(map.localMin, Math.min(map.localMax, want));
        if (first) {
            // вся карта (зум «вписать») — центр карты матча, как в деплое и Squad; приближенная — на игроке
            var lp = net.minecraft.client.Minecraft.getInstance().player;
            if (lp != null && size > 0 && map.localScale >= start * 0.9) {
                map.centerOn(lp, ClientData.mapCenterX, ClientData.mapCenterZ);
            } else {
                map.centerOnPlayer();
            }
        }
    }

    @Override
    public void removed() {
        savedScale = map.localScale;
        super.removed();
    }

    @Override
    protected void init() {
        super.init();
        Rect mapRect = layout().map();
        mX = mapRect.x();
        mY = mapRect.y();
        mMapW = mapRect.w();
        mMapH = mapRect.h();
        map.init(mX, mY, mMapW, mMapH);
        initZoom();

        squadInput = addRenderableWidget(new EditBox(font, 0, 0, 90, WTheme.FIELD_H, Component.empty()));
        squadInput.setMaxLength(12);
        squadInput.setBordered(false);
        squadInput.setHint(Component.translatable("gui.pwpwarfare.deploy.squad.name_hint"));
        squadInput.setVisible(false);

        createSquadBtn = addRenderableWidget(new PWPButton(
                0,
                0,
                50,
                18,
                Component.translatable("gui.pwpwarfare.deploy.squad.create"),
                b -> {
                    // пустое (или скрытое в узкой колонке) поле — имя даст сервер (SquadActions.create →
                    // getAvailableSquadName); отказы сервер шлёт сам с причиной (SquadActions.perform)
                    String n = squadInput.isVisible() ? squadInput.getValue().trim() : "";
                    PacketHandler.INSTANCE.sendToServer(new SquadPackets.Create(n));
                    squadInput.setValue("");
                },
                PWPButton.Style.DARK));
        createSquadBtn.visible = false;

        applyCmdBtn = addRenderableWidget(new PWPButton(
                4,
                2,
                Spacing.BUTTON_WIDTH,
                16,
                Component.translatable("gui.pwpwarfare.deploy.squad.apply_cmd"),
                b -> {
                    PacketHandler.INSTANCE.sendToServer(new PacketRequestCMD());
                    b.visible = false;
                    Minecraft.getInstance()
                            .player
                            .displayClientMessage(
                                    Component.translatable("gui.pwpwarfare.deploy.squad.apply_cmd_sent")
                                            .withStyle(ChatFormatting.GREEN),
                                    true);
                },
                PWPButton.Style.DARK));
        applyCmdBtn.visible = false;
    }

    @Override
    public void tick() {
        super.tick();
        if (applyCmdBtn != null) applyCmdBtn.visible = SquadUIHelper.isApplyCmdVisible();
        mySquadId = -1;
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null) {
            String n = p.getScoreboardName();
            for (var sq : ClientData.clientSquads) {
                if (sq.members.contains(n)) {
                    mySquadId = sq.id;
                    break;
                }
            }
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        if (MapChrome.V2) {
            renderV2(g, mx, my, pt);
            return;
        }
        Layout l = layout();
        UIBackdrop.overlay(g, width, height, UIBackdrop.Shade.NONE);
        renderTopBar(g, l);
        renderLeftPanel(g, l, mx, my);
        map.tickAnim();
        map.render(g, mx, my, pt);
        renderRightPanel(g, l, mx, my);
        renderBottomBar(g, l);
        if (!ctx.visible && !contextMenu.isVisible() && map.hoveredVehicle != null && map.isMouseOver(mx, my))
            UITooltip.render(g, vehicleTip(map.hoveredVehicle), mx, my, width, height, 1F);
        else if (!ctx.visible && !contextMenu.isVisible() && !map.hoveredPlayers.isEmpty() && map.isMouseOver(mx, my))
            UITooltip.render(g, whoTip(map.hoveredPlayers), mx, my, width, height, 1F);
        else if (!ctx.visible && !contextMenu.isVisible() && map.hoveredPad != null && map.isMouseOver(mx, my))
            UITooltip.render(g, padTip(map.hoveredPad), mx, my, width, height, 1F);
        // меню — поверх подписей карты (ники игроков — z 600)
        g.pose().pushPose();
        g.pose().translate(0, 0, 700);
        if (ctx.visible) ctx.render(g, mx, my);
        if (contextMenu.isVisible()) contextMenu.render(g, mx, my);
        g.pose().popPose();
        renderAdminTp(g, mx, my);
        if (pathActive || map.casAim != null || map.artAim != null) {
            Rect hint =
                    // над линейкой масштаба (нижний левый угол карты) — подсказка на неё налезала
                    l.map()
                            .bottomStrip(font.lineHeight + Spacing.SM)
                            .translate(0, -(font.lineHeight + 2 * Spacing.SM))
                            .inset(Spacing.XXL, 0, Spacing.XXL, Spacing.XS);
            UIDraw.rect(g, hint, PWPTheme.Styles.Tooltip.BG);
            WDraw.text(
                    g,
                    font,
                    map.artAim != null
                            ? artHint()
                            : Component.translatable(
                                    map.casAim != null
                                            ? "gui.pwpwarfare.map.cas_aim_hint"
                                            : "gui.pwpwarfare.deploy.map.path_hint"),
                    hint,
                    Align.CENTER,
                    WTheme.STATUS_OK,
                    true,
                    1F);
        }
        super.render(g, mx, my, pt);
    }

    /** Тултип площадки: имя машины пула (или категория), категория, за каким отрядом зарезервирован слот. */
    private static UITooltip.Content padTip(com.pigeostudios.pwp.warfare.world.WarfareWorldData.SpawnerInfo s) {
        String key = com.pigeostudios.pwp.warfare.vehicles.VehicleCategory.langKey(s.category);
        boolean named = s.vehicleName != null && !s.vehicleName.isEmpty();
        Component title = named
                ? Component.literal(s.vehicleName)
                : key != null ? Component.translatable(key) : Component.literal(s.type);
        List<Component> lines = new java.util.ArrayList<>();
        if (named && key != null) lines.add(Component.translatable(key));
        if (s.reservedSquad != 0) {
            WarfareWorldData.Squad sq = null;
            for (var q : ClientData.clientSquads)
                if (q.id == s.reservedSquad && q.team != null && q.team.equalsIgnoreCase(s.team)) sq = q;
            lines.add(claimLine(sq, s.reservedSquad, "reserved"));
        }
        LocalPlayer lp = Minecraft.getInstance().player;
        if (lp != null && (SquadUIHelper.isSquadLeaderOrFTL(lp) || isPlayerCMD(lp))) {
            lines.add(Component.translatable("gui.pwpwarfare.map.vehicle.pad_reserve_hint"));
        }
        return new UITooltip.Content(title, lines);
    }

    /** Тултип значка машины: имя машины пула, категория и за каким отрядом закреплена («Отряд N · имя»). */
    private static UITooltip.Content vehicleTip(WarfareWorldData.VehicleRecord r) {
        // своя поставленная мина (запись «Mine» реестра техники): не машина — ни закрепления, ни экипажа
        if ("Mine".equals(r.type))
            return new UITooltip.Content(
                    Component.translatable("pwpwarfare.vehicle.category.mine"),
                    List.of(Component.translatable("gui.pwpwarfare.map.vehicle.own_mine")));
        String key = com.pigeostudios.pwp.warfare.vehicles.VehicleCategory.langKey(r.category);
        String name = vehicleName(r);
        Component category = key != null ? Component.translatable(key) : Component.literal(r.type);
        Component title = name != null ? Component.literal(name) : category;
        List<Component> lines = new java.util.ArrayList<>();
        if (name != null) lines.add(category);
        var sq = SquadMapRenderer.claimSquad(r);
        lines.add(
                sq != null
                        ? claimLine(sq, r.claimSquad, "claimed")
                        : Component.translatable("gui.pwpwarfare.map.vehicle.unclaimed"));
        // кто внутри (Squad: на машине — все внутри)
        var crew = SquadMapRenderer.crewOf(r);
        if (!crew.isEmpty()) {
            lines.add(Component.translatable("pwp_ui_map.who.crew", crew.size()));
            addWhoRows(lines, crew, true);
        }
        return new UITooltip.Content(title, lines);
    }

    /** Больше стольких строк «кто здесь» — «и ещё N». */
    private static final int WHO_ROWS = 8;

    /**
     * Тултип «кто здесь» над бойцами под курсором (S6/M4, как в Squad): строка на бойца — «[номер отряда] ник ·
     * лидер/ранен». Данные — то, что сервер уже прислал этой команде (MapPlayerInfo), новых пакетов нет.
     */
    private static UITooltip.Content whoTip(List<com.pigeostudios.pwp.warfare.network.MapPlayerInfo> here) {
        List<com.pigeostudios.pwp.warfare.network.MapPlayerInfo> sorted = new java.util.ArrayList<>(here);
        sorted.sort(java.util.Comparator.<com.pigeostudios.pwp.warfare.network.MapPlayerInfo>comparingInt(
                        i -> squadNumber(i) <= 0 ? Integer.MAX_VALUE : squadNumber(i))
                .thenComparing(i -> !i.isLeader)
                .thenComparing(i -> i.name == null ? "" : i.name));
        List<Component> lines = new java.util.ArrayList<>();
        addWhoRows(lines, sorted, false);
        return new UITooltip.Content(Component.translatable("pwp_ui_map.who.title", sorted.size()), lines);
    }

    private static void addWhoRows(
            List<Component> lines, List<com.pigeostudios.pwp.warfare.network.MapPlayerInfo> who, boolean seats) {
        int shown = Math.min(who.size(), who.size() > WHO_ROWS ? WHO_ROWS - 1 : WHO_ROWS);
        for (int i = 0; i < shown; i++) {
            var p = who.get(i);
            int num = squadNumber(p);
            Component row = Component.translatable(
                    "pwp_ui_map.who.row", num > 0 ? String.valueOf(num) : "—", p.name == null ? "?" : p.name);
            if (p.isLeader) row = row.copy().append(Component.translatable("pwp_ui_map.who.leader"));
            if (p.isDowned) row = row.copy().append(Component.translatable("pwp_ui_map.who.downed"));
            if (seats) row = row.copy().append(Component.translatable("pwp_ui_map.who.seat", p.seatIndex + 1));
            lines.add(row);
        }
        if (who.size() > shown) lines.add(Component.translatable("pwp_ui_map.who.more", who.size() - shown));
    }

    /** Номер отряда бойца (SquadUIHelper.displayNumber по id и команде), 0 — без отряда или отряд не найден. */
    private static int squadNumber(com.pigeostudios.pwp.warfare.network.MapPlayerInfo p) {
        if (p.squadId < 0 || p.team == null) return 0;
        return Math.max(0, SquadUIHelper.displayNumber(p.squadId, p.team));
    }

    /** Имя машины пула — с площадки, с которой она выехала (null — неизвестно). */
    static String vehicleName(WarfareWorldData.VehicleRecord r) {
        if (r.spawnerPos == null || ClientData.clientSpawners == null) return null;
        for (var s : ClientData.clientSpawners) {
            if (r.spawnerPos.equals(s.pos) && s.vehicleName != null && !s.vehicleName.isEmpty()) return s.vehicleName;
        }
        return null;
    }

    /** «Закреплена: отряд N · имя» — номер как в списке отрядов, не внутренний id. */
    static Component claimLine(WarfareWorldData.Squad sq, int rawId, String kind) {
        int num = sq != null ? SquadUIHelper.displayNumber(sq) : 0;
        Object shown = num > 0 ? num : rawId;
        String name = sq != null && sq.name != null ? sq.name : "";
        return name.isEmpty()
                ? Component.translatable("gui.pwpwarfare.map.vehicle." + kind + "_num", shown)
                : Component.translatable("gui.pwpwarfare.map.vehicle." + kind + "_by", shown, name);
    }

    private Layout layout() {
        if (MapChrome.V2) return layoutV2();
        Fit.Density d = Fit.Density.of(width, height);
        int margin = Fit.fraction(width, WTheme.MARGIN_FRACTION, WTheme.MARGIN_MIN, WTheme.MARGIN_MAX);
        int topH = d.pick(Spacing.TOP_BAR_H_COMPACT, Spacing.TOP_BAR_H, Spacing.TOP_BAR_H_LARGE);
        int botH = d.pick(Spacing.FOOTER_H_COMPACT, Spacing.FOOTER_H, Spacing.FOOTER_H);
        Rect screen = Rect.screen(width, height);
        Rect top = screen.top(topH);
        Rect bottom = screen.bottomStrip(botH);
        Rect body = Rect.of(
                margin, top.bottom() + WTheme.GAP, width - 2 * margin, bottom.y() - top.bottom() - 2 * WTheme.GAP);
        int leftW = Fit.fraction(width, WTheme.MAP_LEFT_FRACTION, WTheme.MAP_SIDE_MIN_W, WTheme.MAP_LEFT_MAX_W);
        int rightW = Fit.fraction(width, WTheme.MAP_RIGHT_FRACTION, WTheme.MAP_SIDE_MIN_W, WTheme.MAP_RIGHT_MAX_W);
        Rect[] cols = Flow.row(body, WTheme.GAP, Flow.Justify.START, leftW, Flow.flex(1), rightW);
        int headerH = WDraw.headerHeight(height);
        Rect leftIn = cols[0].inset(Spacing.XS, headerH + Spacing.XS, Spacing.XS, Spacing.XS);
        boolean create = Minecraft.getInstance().player != null && !SquadUIHelper.isPlayerInSquad();
        Rect[] lc = Flow.column(leftIn, Spacing.XS, Flow.Justify.START, Flow.flex(1), create ? WTheme.FIELD_H : 0);
        // карта — квадрат по центру средней колонки
        int sz = Math.max(0, Math.min(cols[1].w(), cols[1].h()));
        Rect mapRect = cols[1].centered(sz, sz);
        return new Layout(top, bottom, cols[0], lc[0], lc[1], cols[2], mapRect, null);
    }

    private void renderLeftPanel(GuiGraphics g, Layout l, int mx, int my) {
        if (l.full() != null) {
            // как в Squad: плоская колонка — подпись капсом и жёлтая линия, без значка и рамки
            UIFlatColumn.draw(
                    g,
                    font,
                    l.left(),
                    Component.translatable("gui.pwpwarfare.deploy.squads.title"),
                    Component.literal(String.valueOf(ClientData.clientSquads.size())),
                    1F);
        } else {
            WDraw.panel(
                    g,
                    font,
                    l.left(),
                    WDraw.headerHeight(height),
                    WarfareIcon.SQUAD,
                    Component.translatable("gui.pwpwarfare.deploy.squads.title"),
                    Component.literal(String.valueOf(ClientData.clientSquads.size())),
                    1F);
        }
        Rect list = l.squadList();
        boolean applyVisible = SquadUIHelper.isApplyCmdVisible();
        if (applyCmdBtn != null) {
            applyCmdBtn.setX(list.x());
            applyCmdBtn.setY(list.y() + Spacing.XXS);
            applyCmdBtn.setWidth(Math.min(list.w(), Spacing.BUTTON_WIDTH + Spacing.XXL));
        }
        int inset = applyVisible ? applyCmdBtn.getHeight() + 2 * Spacing.XXS : 0;
        g.enableScissor(list.x(), list.y(), list.right(), list.bottom());
        SquadList.render(g, list, inset, mx, my, expandedSquads);
        g.disableScissor();
        SquadList.renderTooltip(g, mx, my, contextMenu.isVisible() || ctx.visible);

        Rect row = l.createRow();
        if (row.h() > 0) {
            int bw = Math.min(font.width(createSquadBtn.getMessage()) + 3 * Spacing.SM, row.w());
            // узкая колонка: поле не влезает рядом — кнопка во всю ширину (имя отряда даст сервер)
            // поле нужно под имя в 12 знаков узким шрифтом; меньше — кнопка одна, имя даст сервер
            boolean field = row.w() - bw - Spacing.XS >= 2 * Spacing.XXL;
            Rect[] parts = field
                    ? Flow.row(row, Spacing.XS, Flow.Justify.START, Flow.flex(1), bw)
                    : new Rect[] {Rect.of(row.x(), row.y(), 0, row.h()), row};
            if (field) WDraw.field(g, parts[0], squadInput.isFocused(), 1F);
            int ty = parts[0].y() + (parts[0].h() - font.lineHeight) / 2 + 1;
            squadInput.setX(parts[0].x() + Spacing.XS);
            squadInput.setY(ty);
            squadInput.setWidth(Math.max(1, parts[0].w() - 2 * Spacing.XS));
            // подсказку EditBox ваниль не обрезает — в узком поле она наезжала на кнопку «Создать»
            Component hint = Component.translatable("gui.pwpwarfare.deploy.squad.name_hint");
            squadInput.setHint(font.width(hint) <= parts[0].w() - 2 * Spacing.XS ? hint : Component.empty());
            squadInput.setVisible(field);
            createSquadBtn.setX(parts[1].x());
            createSquadBtn.setY(parts[1].y());
            createSquadBtn.setWidth(parts[1].w());
            createSquadBtn.setHeight(parts[1].h());
            createSquadBtn.visible = true;
        } else {
            squadInput.setVisible(false);
            createSquadBtn.visible = false;
        }
    }

    // ================================================================ вид по Squad (MapChrome.V2)

    /**
     * Раскладка вида по Squad ({@link MapScreenLayout#full}): колонка отрядов слева, строка над картой, карта и плашки.
     * Имя «Карта · Режим» под шкалой не режется: не влезло — одно имя карты, не влезло и оно — не рисуется.
     */
    private Layout layoutV2() {
        int lh = font.lineHeight;
        LocalPlayer p = Minecraft.getInstance().player;
        boolean create = p != null && !SquadUIHelper.isPlayerInSquad();
        boolean cmd = p != null && isPlayerCMD(p);
        Component longName = com.pigeostudios.pwp.warfare.client.MatchNames.mapAndMode(
                ClientData.currentMapImage, ClientData.gameMode);
        int need = font.width(longName);
        MapScreenLayout.Full full = MapScreenLayout.full(width, height, lh, needsV2(create, cmd, need));
        v2MapName = longName;
        if (full.overlay().mapName().w() < need) {
            Component shortName = com.pigeostudios.pwp.warfare.client.MatchNames.map(ClientData.currentMapImage);
            int sn = font.width(shortName);
            full = MapScreenLayout.full(width, height, lh, needsV2(create, cmd, sn));
            v2MapName = full.overlay().mapName().w() >= sn ? shortName : null;
        }
        Rect zero = Rect.of(0, 0, 0, 0);
        return new Layout(zero, zero, full.squads(), full.squadList(), full.createRow(), zero, full.map(), full);
    }

    private MapScreenLayout.Needs needsV2(boolean create, boolean cmd, int mapNameW) {
        int rowH = MapScreenLayout.rowHeight(font.lineHeight);
        return new MapScreenLayout.Needs(
                UIFlatColumn.headerHeight(font),
                PWPTheme.Styles.Column.PAD,
                create,
                MapChrome.positionW(font),
                MapChrome.cursorW(font),
                MapChrome.ticketsW(font, rowH, myFlag() != null, myTicketsText()),
                MapChrome.clockW(font),
                1,
                new MapScreenLayout.OverlayNeeds(
                        SquadMapRenderer.gridTopH(font),
                        SquadMapRenderer.gridLeftW(font),
                        mapNameW,
                        SquadMapRenderer.scaleBlockW(font),
                        cmd ? MapChrome.supportW(font) : 0,
                        cmd && supportOpen ? SUPPORT_IDS.length : 0,
                        cmd ? MapChrome.supportListW(font, supportRows()) : 0,
                        adminTp != null ? font.width(adminTpLabel()) + 2 * Spacing.SM + 2 : 0,
                        2));
    }

    private boolean myTeamBlue() {
        return SquadUIHelper.getPlayerTeam().toUpperCase().contains("BLUE");
    }

    private ResourceLocation myFlag() {
        return TeamRoster.flag(myTeamBlue() ? ClientData.BLUE_FACTION : ClientData.RED_FACTION);
    }

    /** Свои тикеты (чужие клиенту не приходят — TeamVisibility). */
    private String myTicketsText() {
        int tickets = myTeamBlue() ? ClientData.BLUE_TICKETS : ClientData.RED_TICKETS;
        return com.pigeostudios.pwp.warfare.match.TeamVisibility.ticketsText(tickets);
    }

    private static Component matchClock() {
        long elapsed =
                ClientData.matchStartTime > 0 ? (System.currentTimeMillis() - ClientData.matchStartTime) / 1000 : 0;
        return Component.literal(String.format("%d:%02d", elapsed / 60, elapsed % 60));
    }

    /** Квадрат с «клавиатурой», как «C4-7» в Squad. */
    private static String kpKeypad(double wx, double wz) {
        return com.pigeostudios.pwp.warfare.map.MapGrid.kpKeypad(
                wx, wz, ClientData.mapCenterX, ClientData.mapCenterZ, ClientData.mapSizeBlocks);
    }

    private List<MapChrome.SupportRow> supportRows() {
        List<MapChrome.SupportRow> rows = new java.util.ArrayList<>();
        for (int i = 0; i < SUPPORT_IDS.length; i++) {
            String a = SUPPORT_IDS[i];
            boolean ready = com.pigeostudios.pwp.warfare.client.CommanderClient.secondsLeft(a) <= 0;
            rows.add(new MapChrome.SupportRow(
                    a,
                    SUPPORT_ICONS[i],
                    Component.translatable("pwp_ui_map.support." + SUPPORT_KEYS[i]),
                    Component.literal(com.pigeostudios.pwp.warfare.client.CommanderClient.readyText(a)),
                    ready,
                    a.equals(pendingAbility)));
        }
        return rows;
    }

    private Component supportName(String ability) {
        for (int i = 0; i < SUPPORT_IDS.length; i++)
            if (SUPPORT_IDS[i].equals(ability)) return Component.translatable("pwp_ui_map.support." + SUPPORT_KEYS[i]);
        return Component.literal(ability);
    }

    private MapScreenLayout.Window vehiclesWindow() {
        return MapScreenLayout.window(
                width, height, font.lineHeight, UIFlatColumn.headerHeight(font), PWPTheme.Styles.Column.PAD);
    }

    /** Подсказка внизу карты: выбор цели способности, прицел артналёта/авиаудара, путь. */
    private Component currentHint() {
        Component esc =
                com.pwp.coreclient.ui.KeyNames.of(com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM.getOrCreate(
                        org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE));
        if (pendingAbility != null)
            return Component.translatable("pwp_ui_map.support.pick", supportName(pendingAbility), esc);
        if (map.artAim != null) return artHint();
        if (map.casAim != null) return Component.translatable("gui.pwpwarfare.map.cas_aim_hint");
        if (pathActive) return Component.translatable("gui.pwpwarfare.deploy.map.path_hint");
        return null;
    }

    private void renderV2(GuiGraphics g, int mx, int my, float pt) {
        Layout l = layout();
        MapScreenLayout.Full full = l.full();
        var ov = full.overlay();
        Rect mr = full.map();
        if (mr.x() != mX || mr.y() != mY || mr.w() != mMapW || mr.h() != mMapH) {
            mX = mr.x();
            mY = mr.y();
            mMapW = mr.w();
            mMapH = mr.h();
            map.init(mX, mY, mMapW, mMapH);
        }
        // окно техники модально: под ним карта не реагирует на наведение
        int amx = vehiclesOpen ? -1 : mx, amy = vehiclesOpen ? -1 : my;
        UIBackdrop.overlay(g, width, height, UIBackdrop.Shade.NONE);
        if (vehiclesOpen) {
            // под окном — только поверхность колонки: строки и кнопки отрядов не ложатся на текст окна
            UIDraw.rect(g, l.left(), PWPTheme.Styles.Column.BG); // без контейнера аудита: окно — единственный
            squadInput.setVisible(false);
            createSquadBtn.visible = false;
            if (applyCmdBtn != null) applyCmdBtn.visible = false;
        } else {
            renderLeftPanel(g, l, amx, amy);
        }

        map.squadChrome = true;
        map.overlay = ov;
        map.mapName = v2MapName;
        map.tickAnim();
        map.render(g, amx, amy, pt);

        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null) {
            // вне карты матча квадрата нет (колонка «?») — плашку курсора не показывать
            Component cursor = mr.contains(amx, amy)
                            && com.pigeostudios.pwp.warfare.client.gui.map.MapView.inGrid(toWorldX(amx), toWorldZ(amy))
                    ? MapChrome.cursor(kpKeypad(toWorldX(amx), toWorldZ(amy)))
                    : null;
            var info = new MapChrome.Info(
                    MapChrome.position(kpKeypad(p.getX(), p.getZ())),
                    cursor,
                    myFlag(),
                    myTicketsText(),
                    myTeamBlue() ? WTheme.TEAM_BLUE : WTheme.TEAM_RED,
                    matchClock());
            List<MapChrome.Icon> icons = List.of(new MapChrome.Icon(
                    WarfareIcon.VEHICLE, Component.translatable("pwp_ui_map.vehicles.button"), vehiclesOpen));
            int hoveredIcon = MapChrome.infoRow(g, font, full.info(), info, icons, amx, amy);

            // плашки поверх карты — выше ников игроков (z 600), ниже меню меток (z 700)
            g.pose().pushPose();
            g.pose().translate(0, 0, 650);
            if (isPlayerCMD(p)) {
                MapChrome.supportButton(
                        g, font, ov.support(), supportOpen, ov.support().contains(amx, amy));
                if (supportOpen) MapChrome.supportList(g, font, ov, supportRows(), amx, amy);
            }
            Component hint = currentHint();
            if (hint != null) MapChrome.hint(g, font, ov.hint(), hint, WTheme.STATUS_OK);
            g.pose().popPose();

            if (hoveredIcon >= 0 && !ctx.visible && !contextMenu.isVisible())
                UITooltip.render(
                        g, new UITooltip.Content(icons.get(hoveredIcon).tip(), List.of()), mx, my, width, height, 1F);
        }
        if (!ctx.visible && !contextMenu.isVisible() && map.hoveredVehicle != null && map.isMouseOver(amx, amy))
            UITooltip.render(g, vehicleTip(map.hoveredVehicle), mx, my, width, height, 1F);
        else if (!ctx.visible && !contextMenu.isVisible() && !map.hoveredPlayers.isEmpty() && map.isMouseOver(amx, amy))
            UITooltip.render(g, whoTip(map.hoveredPlayers), mx, my, width, height, 1F);
        else if (!ctx.visible && !contextMenu.isVisible() && map.hoveredPad != null && map.isMouseOver(amx, amy))
            UITooltip.render(g, padTip(map.hoveredPad), mx, my, width, height, 1F);
        g.pose().pushPose();
        g.pose().translate(0, 0, 700);
        if (ctx.visible) ctx.render(g, mx, my);
        if (contextMenu.isVisible()) contextMenu.render(g, mx, my);
        g.pose().popPose();
        renderAdminTp(g, amx, amy);
        super.render(g, mx, my, pt);
        if (vehiclesOpen) renderVehiclesWindow(g, mx, my);
    }

    /** Окно техники (Squad «Vehicles» по кнопке): своя команда; техника противника клиенту не приходит. */
    private void renderVehiclesWindow(GuiGraphics g, int mx, int my) {
        MapScreenLayout.Window w = vehiclesWindow();
        g.pose().pushPose();
        g.pose().translate(0, 0, 750);
        g.fill(0, 0, width, height, 0x66000000);
        UIFlatColumn.draw(g, font, w.frame(), Component.translatable("pwp_ui_map.vehicles.title"), 1F);
        Rect body = w.body();
        boolean hoverClose = w.close().contains(mx, my);
        UIDraw.rect(g, w.close(), hoverClose ? PWPTheme.Styles.Control.BG_HOVER : MapChrome.PLATE_BG);
        WDraw.text(
                g,
                font,
                Component.literal("×"),
                w.close(),
                Align.CENTER,
                hoverClose ? PWPTheme.Text.HEADING : PWPTheme.Text.MUTED,
                false,
                1F);
        UITooltip.Content tip = null;
        if (VehicleLegend.isEmpty()) {
            UIFlatColumn.emptyLine(g, font, body, Component.translatable("gui.pwpwarfare.map.no_vehicles"), 1F);
        } else {
            g.enableScissor(body.x(), body.y(), body.right(), body.bottom());
            tip = legend.render(g, body, mx, my);
            g.disableScissor();
        }
        g.pose().popPose();
        if (tip != null) UITooltip.render(g, tip, mx, my, width, height, 1F);
        else if (hoverClose)
            UITooltip.render(
                    g,
                    new UITooltip.Content(Component.translatable("pwp_ui_map.close"), List.of()),
                    mx,
                    my,
                    width,
                    height,
                    1F);
    }

    /**
     * Клики вида по Squad до общей обработки: окно техники, значок в строке, «Поддержка» и выбор цели способности.
     * true — клик съеден.
     */
    private boolean clickV2(double mx, double my, int btn) {
        Layout l = layout();
        MapScreenLayout.Full full = l.full();
        if (vehiclesOpen) {
            MapScreenLayout.Window w = vehiclesWindow();
            if (w.close().contains(mx, my) || !w.frame().contains(mx, my)) vehiclesOpen = false;
            return true;
        }
        Rect[] icons = full.info().icons();
        if (icons.length > 0 && icons[0].contains(mx, my)) {
            if (btn == 0) {
                vehiclesOpen = true;
                supportOpen = false;
            }
            return true;
        }
        var ov = full.overlay();
        LocalPlayer p = Minecraft.getInstance().player;
        boolean cmd = p != null && isPlayerCMD(p);
        if (cmd && ov.support().contains(mx, my)) {
            if (btn == 0) {
                supportOpen = !supportOpen;
                // готовность ударов — с сервера (тип commanderState), дальше считает клиент
                if (supportOpen) com.pigeostudios.pwp.warfare.client.CommanderClient.request();
            }
            return true;
        }
        if (cmd && supportOpen && ov.supportList().contains(mx, my)) {
            if (btn != 0) return true;
            List<MapChrome.SupportRow> rows = supportRows();
            for (int i = 0; i < ov.supportRows() && i < rows.size(); i++) {
                if (!ov.supportRow(i, font.lineHeight).contains(mx, my)) continue;
                MapChrome.SupportRow r = rows.get(i);
                if (r.ready()) {
                    // точку укажет следующий ЛКМ по карте; право и кулдаун проверит сервер (CommanderAbilities)
                    pendingAbility = r.ability();
                    map.casAim = null;
                    map.artAim = null;
                    supportOpen = false;
                } else if (p != null) {
                    p.displayClientMessage(
                            Component.translatable("pwp_ui_map.support.cooldown", r.name(), r.state())
                                    .withStyle(ChatFormatting.RED),
                            true);
                }
                break;
            }
            return true;
        }
        if (pendingAbility != null) {
            if (btn == 1) {
                pendingAbility = null;
                return true;
            }
            if (btn == 0 && map.isMouseOver(mx, my)) {
                String a = pendingAbility;
                pendingAbility = null;
                beginAbility(a, toWorldX(mx), toWorldZ(my));
                return true;
            }
        }
        return false;
    }

    /**
     * Способность командира на точке (wx, wz): авиаудар — второй клик задаёт заход, артналёт — прицел формы, остальные
     * — сразу пакет. Одна ветка для меню меток (ПКМ) и панели «Поддержка».
     */
    private void beginAbility(String ability, int wx2, int wz2) {
        if ("CAS".equals(ability)) {
            map.casAim = new double[] {wx2 + 0.5, wz2 + 0.5, defaultCasHeading(wx2 + 0.5, wz2 + 0.5)};
        } else if ("ARTILLERY".equals(ability)) {
            map.artAim = new double[] {
                wx2 + 0.5,
                wz2 + 0.5,
                com.pigeostudios.pwp.warfare.match.ArtilleryPlan.CIRCLE,
                wx2 + 0.5 + com.pigeostudios.pwp.warfare.match.ArtilleryPlan.RADIUS_DEFAULT,
                wz2 + 0.5,
                com.pigeostudios.pwp.warfare.match.ArtilleryPlan.WIDTH_DEFAULT
            };
        } else {
            PacketHandler.INSTANCE.sendToServer(
                    new com.pigeostudios.pwp.warfare.server.CommanderAbilities.Use(ability, wx2, wz2));
        }
    }

    private Component adminTpLabel() {
        return adminTp == null
                ? Component.empty()
                : Component.translatable("gui.pwpwarfare.map.admin.teleport_btn", adminTp[0], adminTp[1]);
    }

    private void renderTopBar(GuiGraphics g, Layout l) {
        Rect top = l.top();
        UIBackdrop.bar(g, top, true);
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        Rect inner = top.inset(l.left().x(), 0, l.left().x(), 0);
        // слева: квадрат игрока
        WDraw.icon(
                g,
                WarfareIcon.TARGET,
                inner.x(),
                inner.centerY() - WTheme.ICON_ROW / 2,
                WTheme.ICON_ROW,
                PWPTheme.Colors.ACCENT);
        WDraw.text(
                g,
                font,
                Component.literal(SquadMapRenderer.getKP(p.getX(), p.getZ())),
                inner.inset(WTheme.ICON_ROW + Spacing.XS, 0, inner.w() / 2, 0),
                Align.START,
                PWPTheme.Text.HEADING,
                true,
                1F);
        // центр: флаг, тикеты, время матча
        String team = SquadUIHelper.getPlayerTeam().toUpperCase();
        boolean blue = team.contains("BLUE");
        int tickets = blue ? ClientData.BLUE_TICKETS : ClientData.RED_TICKETS;
        ResourceLocation flag = TeamRoster.flag(blue ? ClientData.BLUE_FACTION : ClientData.RED_FACTION);
        long elapsed =
                ClientData.matchStartTime > 0 ? (System.currentTimeMillis() - ClientData.matchStartTime) / 1000 : 0;
        Component tk = Component.literal(com.pigeostudios.pwp.warfare.match.TeamVisibility.ticketsText(tickets));
        Component timer = Component.literal(String.format("%d:%02d", elapsed / 60, elapsed % 60));
        int fw = flag != null ? WTheme.FLAG_W + Spacing.SM : 0;
        int total = fw
                + WTheme.ICON_ROW
                + Spacing.XXS
                + font.width(tk)
                + Spacing.LG
                + WTheme.ICON_ROW
                + Spacing.XXS
                + font.width(timer);
        int x = top.centerX() - total / 2;
        int cy = top.centerY();
        if (flag != null) {
            TeamRoster.drawFlag(g, flag, Rect.of(x, cy - WTheme.FLAG_H / 2, WTheme.FLAG_W, WTheme.FLAG_H));
            x += fw;
        }
        WDraw.icon(g, WarfareIcon.TICKET, x, cy - WTheme.ICON_ROW / 2, WTheme.ICON_ROW, PWPTheme.Colors.TEXT_ACCENT);
        x += WTheme.ICON_ROW + Spacing.XXS;
        UIDraw.text(g, font, tk, x, cy - font.lineHeight / 2 + 1, blue ? WTheme.TEAM_BLUE : WTheme.TEAM_RED, true);
        x += font.width(tk) + Spacing.LG;
        WDraw.icon(g, WarfareIcon.CLOCK, x, cy - WTheme.ICON_ROW / 2, WTheme.ICON_ROW, PWPTheme.Text.MUTED);
        x += WTheme.ICON_ROW + Spacing.XXS;
        UIDraw.text(g, font, timer, x, cy - font.lineHeight / 2 + 1, PWPTheme.Text.BODY, true);
    }

    private void renderRightPanel(GuiGraphics g, Layout l, int mx, int my) {
        Rect c = WDraw.panel(
                g,
                font,
                l.right(),
                WDraw.headerHeight(height),
                WarfareIcon.VEHICLE,
                Component.translatable("gui.pwpwarfare.map.vehicles"),
                null,
                1F);
        if (VehicleLegend.isEmpty()) {
            WDraw.emptyState(
                    g,
                    font,
                    c,
                    WarfareIcon.VEHICLE,
                    Component.translatable("gui.pwpwarfare.map.no_vehicles"),
                    null,
                    1F);
            return;
        }
        g.enableScissor(c.x(), c.y(), c.right(), c.bottom());
        UITooltip.Content tip = legend.render(g, c, mx, my);
        g.disableScissor();
        if (tip != null) UITooltip.render(g, tip, mx, my, width, height, 1F);
    }

    private void renderBottomBar(GuiGraphics g, Layout l) {
        Rect bar = l.bottom();
        UIBackdrop.bar(g, bar, false);
        // «Такмачка · Наступление» на языке игрока (раньше id: «takmachka · AAS»)
        Component mapInfo = com.pigeostudios.pwp.warfare.client.MatchNames.mapAndMode(
                ClientData.currentMapImage, ClientData.gameMode);
        Rect inner = bar.inset(l.left().x(), 0, l.left().x(), 0);
        int tw = WDraw.text(g, font, mapInfo, inner, Align.END, PWPTheme.Text.MUTED, false, 1F);
        // значок режима перед «Карта · Режим» — только в правой половине (левая — подсказка клавиш)
        int icon = Math.min(bar.h() - 2, font.lineHeight + 3);
        int ix = inner.right() - tw - Spacing.XS - icon;
        if (ClientData.gameMode != null
                && !ClientData.gameMode.isBlank()
                && icon >= font.lineHeight
                && ix >= inner.x() + inner.w() / 2) {
            UIDraw.image(
                    g,
                    com.pwp.coreclient.gui.ModeIcons.of(ClientData.gameMode, icon),
                    Rect.of(ix, bar.y() + (bar.h() - icon) / 2, icon, icon),
                    0xFFFFFFFF);
        }
        WDraw.text(
                g,
                font,
                Component.translatable("gui.pwpwarfare.map.controls"),
                inner.withWidth(inner.w() / 2),
                Align.START,
                PWPTheme.Text.CAPTION,
                false,
                1F);
    }

    @Override
    public void mouseMoved(double mx, double my) {
        if (map.casAim != null && map.inMap(mx, my)) map.casAim[2] = casHeadingAt(mx, my);
        if (map.artAim != null && map.inMap(mx, my)) {
            map.artAim[3] = toWorldX(mx) + 0.5;
            map.artAim[4] = toWorldZ(my) + 0.5;
        }
        if (pathActive && map.previewStart != null && map.inMap(mx, my))
            map.previewEnd = new PathPoint(toWorldX(mx), toWorldZ(my));
        super.mouseMoved(mx, my);
    }

    /** Точка «Телепорт сюда» админа (мир x, z) после ПКМ по карте; null — кнопки нет. */
    private int[] adminTp;

    private Rect adminTpRect = Rect.of(0, 0, 0, 0);

    /** Кнопка админа «Телепорт сюда» — маленькая плашка в нижнем левом углу карты и крестик на точке. */
    private void renderAdminTp(GuiGraphics g, int mx, int my) {
        if (adminTp == null) return;
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        int tx = map.toScreenX(adminTp[0] + 0.5, map.getCenterX(p));
        int ty = map.toScreenZ(adminTp[1] + 0.5, map.getCenterZ(p));
        Component label = adminTpLabel();
        Layout lay = layout();
        Rect m = lay.map();
        int w = font.width(label) + 2 * Spacing.SM + 2, h = font.lineHeight + 2 * Spacing.XS;
        Rect planned = lay.full() != null ? lay.full().overlay().adminTp() : Rect.of(0, 0, 0, 0);
        // вид по Squad — место из раскладки (над подсказкой, слева от шкалы); прежний — над линейкой внизу слева
        adminTpRect = planned.w() > 0
                ? planned
                : Rect.of(m.x() + Spacing.SM, m.bottom() - h - 3 * font.lineHeight - Spacing.SM, w, h);
        if (planned.w() > 0) label = UIDraw.ellipsize(font, label, Math.max(0, planned.w() - 2 * Spacing.SM - 2));
        boolean hover = adminTpRect.contains(mx, my);
        g.pose().pushPose();
        g.pose().translate(0, 0, 690);
        if (map.inMap(tx, ty)) {
            g.fill(tx - 4, ty, tx + 5, ty + 1, WTheme.STATUS_WARN);
            g.fill(tx, ty - 4, tx + 1, ty + 5, WTheme.STATUS_WARN);
        }
        UIDraw.rect(g, adminTpRect, PWPTheme.Styles.Tooltip.BG | 0xFF000000);
        UIDraw.rect(
                g,
                Rect.of(adminTpRect.x(), adminTpRect.y(), 2, adminTpRect.h()),
                hover ? WTheme.STATUS_WARN : PWPTheme.Colors.ACCENT);
        UIDraw.text(
                g,
                font,
                label,
                adminTpRect.x() + Spacing.SM + 2,
                adminTpRect.y() + Spacing.XS + 1,
                hover ? PWPTheme.Styles.Control.TEXT_HOVER : PWPTheme.Styles.Control.TEXT,
                false);
        g.pose().popPose();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int btn) {
        if (adminTp != null) {
            if (btn == 0 && adminTpRect.contains(mx, my)) {
                PacketHandler.INSTANCE.sendToServer(
                        new com.pigeostudios.pwp.warfare.admin.MapTeleport.Request(adminTp[0], adminTp[1]));
                adminTp = null;
                onClose();
                return true;
            }
            adminTp = null;
        }
        if (ctx.visible) return ctx.mouseClicked(mx, my, btn);
        if (contextMenu.isVisible()) {
            contextMenu.mouseClicked(mx, my, btn);
            return true;
        }
        if (MapChrome.V2 && clickV2(mx, my, btn)) return true;

        Layout l = layout();
        if (btn == 0 && l.left().contains(mx, my)) {
            if (super.mouseClicked(mx, my, btn)) return true;
            Rect list = l.squadList();
            if (list.contains(mx, my)) {
                int inset = SquadUIHelper.isApplyCmdVisible() ? applyCmdBtn.getHeight() + 2 * Spacing.XXS : 0;
                SquadList.click(list, inset, mx, my, expandedSquads, contextMenu);
            }
            return true;
        }

        if (map.artAim != null) {
            double[] aim = map.artAim;
            map.artAim = null;
            if (btn == 0 && map.isMouseOver(mx, my)) {
                var z = SquadMapRenderer.artZone(aim);
                PacketHandler.INSTANCE.sendToServer(
                        new com.pigeostudios.pwp.warfare.server.CommanderAbilities.UseArtillery(
                                (int) Math.floor(z.x()),
                                (int) Math.floor(z.z()),
                                z.shape(),
                                (int) Math.round(z.size()),
                                (int) Math.floor(z.ex()),
                                (int) Math.floor(z.ez())));
            }
            return true;
        }
        if (map.casAim != null) {
            double[] aim = map.casAim;
            map.casAim = null;
            if (btn == 0 && map.isMouseOver(mx, my)) {
                aim[2] = casHeadingAt(aim, mx, my);
                PacketHandler.INSTANCE.sendToServer(new com.pigeostudios.pwp.warfare.server.CommanderAbilities.Use(
                        "CAS", (int) Math.floor(aim[0]), (int) Math.floor(aim[1]), (float) aim[2]));
            }
            return true;
        }
        if (!map.isMouseOver(mx, my)) return super.mouseClicked(mx, my, btn);
        int wx = toWorldX(mx), wz = toWorldZ(my);

        if (pathActive) {
            if (map.previewStart != null && map.previewEnd != null) {
                if (activeSquadKey >= 0) {
                    var sq = map.pathGroupsSquad().get(activeSquadKey);
                    if (sq != null) sq.add(new PathPoint(wx, wz));
                } else if (activeGroups != null && !activeGroups.isEmpty()) {
                    activeGroups.get(activeGroups.size() - 1).add(new PathPoint(wx, wz));
                }
            }
            map.previewStart = null;
            map.previewEnd = null;
            pathActive = false;
            activeSquadId = -1;
            activeSquadKey = -1;
            return true;
        }

        if (btn == 0) {
            String sid = getSpawnAt(mx, my);
            if (sid != null) {
                onDeploy(sid);
                return true;
            }
            return map.mouseClicked(mx, my, btn);
        }

        if (btn == 1 && map.hoveredPad != null) {
            LocalPlayer lp = Minecraft.getInstance().player;
            if (lp != null && (SquadUIHelper.isSquadLeaderOrFTL(lp) || isPlayerCMD(lp))) {
                // резерв слота площадки за отрядом (как в Squad — техника за отрядом до выезда); право решает сервер
                PacketHandler.INSTANCE.sendToServer(
                        new com.pigeostudios.pwp.warfare.server.VehiclePadService.Reserve(map.hoveredPad.pos));
                return true;
            }
        }
        if (btn == 1) {
            LocalPlayer p = Minecraft.getInstance().player;
            BiConsumer<String, String> pathCb = (cat, icon) -> {
                int wx2 = toWorldX(mx), wz2 = toWorldZ(my);
                String ability = !"cmd_top".equals(cat)
                        ? null
                        : com.pigeostudios.pwp.warfare.client.CommanderClient.abilityOfMapIcon(icon);
                if ("team".equals(cat) && icon.startsWith("order_")) {
                    // приказ отряда (движение/атака/оборона/стройка) — одна система с Y → «Приказы»
                    int type =
                            switch (icon) {
                                case "order_attack" -> 1;
                                case "order_defend" -> 2;
                                case "order_build" -> 3;
                                default -> 0;
                            };
                    PacketHandler.INSTANCE.sendToServer(
                            new com.pigeostudios.pwp.warfare.network.PacketSquadMarker(wx2, wz2, type));
                    ctx.close();
                } else if ("team".equals(cat) && "art_request".equals(icon)) {
                    // запрос арты лидером — командир получает окно «подтвердить / отклонить»
                    PacketHandler.INSTANCE.sendToServer(new com.pigeostudios.pwp.warfare.network.PacketPlaceMapMarker(
                            wx2, wz2, "Artillery Request"));
                    ctx.close();
                } else if (ability != null) {
                    // авиаудар: второй клик задаёт заход; артналёт: форма и размер на карте (Tab, колесо), ЛКМ — огонь;
                    // остальные — сразу пакет (beginAbility, общая с панелью «Поддержка»)
                    beginAbility(ability, wx2, wz2);
                    ctx.close();
                } else if ("cmd_squads".equals(cat)) {
                    int squadId = Parse.intOr(icon, Integer.MIN_VALUE);
                    if (squadId != Integer.MIN_VALUE) startSquadPath(wx2, wz2, squadId);
                    ctx.close();
                } else if ("arrow".equals(icon) || "player_self".equals(icon)) {
                    if ("team".equals(cat)) startPath(wx2, wz2, map.pathGroups());
                    else if ("enemy".equals(cat)) startPath(wx2, wz2, map.pathGroupsRed());
                    else startPath(wx2, wz2, map.pathGroupsYellow());
                    ctx.close();
                } else place(cat, icon, wx2, wz2);
            };
            if (p != null) {
                MapMarker hit = map.hitMarker((int) mx, (int) my, map.getCenterX(p), map.getCenterZ(p));
                if (hit != null) {
                    Runnable del = () -> PacketHandler.INSTANCE.sendToServer(new PacketRemoveMarker(hit.id));
                    boolean cmd2 = p != null && isPlayerCMD(p);
                    ctx.open((int) mx, (int) my, cmd2, pathCb, del);
                    return true;
                }
            }
            boolean leader = p != null && SquadUIHelper.isSquadLeaderOrFTL(p);
            boolean cmd = p != null && isPlayerCMD(p);
            if (com.pwp.coreclient.admin.AdminPanel.level().ordinal()
                    >= com.pwp.api.security.AccessLevel.ADMIN.ordinal()) {
                // админ: метки — сразу обычным меню (если он лидер), телепорт — отдельная кнопка внизу карты
                adminTp = new int[] {wx, wz};
                if (leader) ctx.open((int) mx, (int) my, cmd, pathCb);
                return true;
            }
            if (!leader) {
                // рядовому — причина, а не тишина (правило проекта «отказ — всегда с причиной»; ставят SL/FTL)
                com.pwp.coreclient.ui.UIToast.show(
                        "pwp_ui_map.deny.marks_leader_only",
                        Component.translatable("pwp_ui_map.deny.marks_leader_only"),
                        com.pwp.coreclient.ui.UIToast.Kind.ERROR,
                        com.pwp.coreclient.ui.UIToast.DEFAULT_MS);
                return true;
            }
            ctx.open((int) mx, (int) my, cmd, pathCb);
            return true;
        }
        return super.mouseClicked(mx, my, btn);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int btn, double dx, double dy) {
        if (vehiclesOpen) return false;
        return !ctx.visible && !pathActive && map.mouseDragged(mx, my, btn, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int btn) {
        map.mouseReleased(btn);
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double d) {
        if (vehiclesOpen) return true;
        if (map.artAim != null && map.artAim[2] == com.pigeostudios.pwp.warfare.match.ArtilleryPlan.RECT) {
            // ширина прямоугольника артналёта — колесом, шаг 5 блоков
            map.artAim[5] = Math.max(
                    com.pigeostudios.pwp.warfare.match.ArtilleryPlan.WIDTH_MIN,
                    Math.min(
                            com.pigeostudios.pwp.warfare.match.ArtilleryPlan.WIDTH_MAX,
                            map.artAim[5] + Math.signum(d) * 5));
            return true;
        }
        return !ctx.visible && map.isMouseOver(mx, my) && map.mouseScrolled(mx, my, d);
    }

    /** Подсказка прицела артналёта: форма, размер и клавиши. */
    private Component artHint() {
        var z = SquadMapRenderer.artZone(map.artAim);
        Component tab = com.pwp.coreclient.ui.KeyNames.of(
                com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM.getOrCreate(org.lwjgl.glfw.GLFW.GLFW_KEY_TAB));
        return z.shape() == com.pigeostudios.pwp.warfare.match.ArtilleryPlan.RECT
                ? Component.translatable(
                        "gui.pwpwarfare.map.art_aim_rect", Math.round(z.length()), Math.round(z.size()), tab)
                : Component.translatable("gui.pwpwarfare.map.art_aim_circle", Math.round(z.size()), tab);
    }

    @Override
    public boolean keyPressed(int k, int sc, int mod) {
        if (map.artAim != null && k == org.lwjgl.glfw.GLFW.GLFW_KEY_TAB) {
            // форма артналёта: круг ↔ прямоугольник
            map.artAim[2] = map.artAim[2] == com.pigeostudios.pwp.warfare.match.ArtilleryPlan.RECT
                    ? com.pigeostudios.pwp.warfare.match.ArtilleryPlan.CIRCLE
                    : com.pigeostudios.pwp.warfare.match.ArtilleryPlan.RECT;
            return true;
        }
        // только Esc: прежнее «k == 50» (цифра 2) закрывало карту при наборе «2» в поле имени отряда — в Squad
        // такой клавиши нет (SQUAD_MAP_DETAIL §5: карта закрывается Esc или той же клавишей)
        if (k == 256) {
            adminTp = null;
            // вид по Squad: сначала окно техники, выбор цели способности, список ударов
            if (vehiclesOpen) {
                vehiclesOpen = false;
                return true;
            }
            if (pendingAbility != null) {
                pendingAbility = null;
                return true;
            }
            if (supportOpen && !ctx.visible) {
                supportOpen = false;
                return true;
            }
            if (ctx.visible) {
                ctx.close();
                return true;
            }
            if (contextMenu.isVisible()) {
                contextMenu.hide();
                return true;
            }
            if (map.casAim != null) {
                map.casAim = null;
                return true;
            }
            if (map.artAim != null) {
                map.artAim = null;
                return true;
            }
            if (pathActive) {
                if (activeSquadKey >= 0) {
                    map.pathGroupsSquad().remove(activeSquadKey);
                } else if (activeGroups != null && !activeGroups.isEmpty()) {
                    activeGroups.get(activeGroups.size() - 1).clear();
                }
                map.previewStart = null;
                map.previewEnd = null;
                pathActive = false;
                activeSquadId = -1;
                activeSquadKey = -1;
                return true;
            }
            backToParent();
            return true;
        }
        // повторное M закрывает карту, как в Squad («закрывается той же клавишей»); пока в поле имени отряда
        // идёт ввод — клавиша уходит в поле
        if (!squadInput.isFocused() && com.pigeostudios.pwp.warfare.client.ModKeyBindings.OPEN_MAP_KEY.matches(k, sc)) {
            closedByKeyAt = System.currentTimeMillis();
            backToParent();
            return true;
        }
        if ((k == 257 || k == 335) && pathActive) {
            if (map.previewStart != null && map.previewEnd != null) {
                double dx = map.previewEnd.x - map.previewStart.x;
                double dz = map.previewEnd.z - map.previewStart.z;
                double segLen = Math.sqrt(dx * dx + dz * dz);
                if (segLen < SquadMapRenderer.PATH_MIN_LENGTH || segLen > SquadMapRenderer.PATH_MAX_LENGTH) {
                    if (Minecraft.getInstance().player != null)
                        Minecraft.getInstance()
                                .player
                                .displayClientMessage(
                                        Component.translatable(
                                                "gui.pwpwarfare.deploy.map.path_length",
                                                (int) segLen,
                                                (int) SquadMapRenderer.PATH_MIN_LENGTH,
                                                (int) SquadMapRenderer.PATH_MAX_LENGTH),
                                        true);
                    map.previewStart = null;
                    map.previewEnd = null;
                    pathActive = false;
                    activeSquadId = -1;
                    activeSquadKey = -1;
                    return true;
                }
                List<PathPoint> finalPoints;
                String pathType;
                int squadNum = -1;
                if (activeSquadKey >= 0) {
                    var sq = map.pathGroupsSquad().get(activeSquadKey);
                    if (sq == null) {
                        map.previewStart = null;
                        map.previewEnd = null;
                        pathActive = false;
                        activeSquadId = -1;
                        activeSquadKey = -1;
                        return true;
                    }
                    sq.add(new PathPoint(map.previewEnd.x, map.previewEnd.z));
                    finalPoints = new java.util.ArrayList<>(sq);
                    pathType = "cmd_squads";
                    squadNum = activeSquadId;
                } else if (activeGroups != null && !activeGroups.isEmpty()) {
                    var grp = activeGroups.get(activeGroups.size() - 1);
                    grp.add(new PathPoint(map.previewEnd.x, map.previewEnd.z));
                    finalPoints = new java.util.ArrayList<>(grp);
                    if (activeGroups == map.pathGroups()) pathType = "squad";
                    else if (activeGroups == map.pathGroupsRed()) pathType = "enemy";
                    else pathType = "team";
                } else {
                    map.previewStart = null;
                    map.previewEnd = null;
                    pathActive = false;
                    activeSquadId = -1;
                    activeSquadKey = -1;
                    return true;
                }
                // Track creation time for path fade
                long gameTime = Minecraft.getInstance().level != null
                        ? Minecraft.getInstance().level.getGameTime()
                        : 0;
                if (activeSquadKey >= 0) {
                    com.pigeostudios.pwp.warfare.client.PathCache.pathCreatedAt.put(activeSquadKey, gameTime);
                } else if (activeGroups != null && !activeGroups.isEmpty()) {
                    int idx = activeGroups.size() - 1;
                    com.pigeostudios.pwp.warfare.client.PathCache.pathCreatedAt.put(
                            System.identityHashCode(activeGroups.get(idx)), gameTime);
                }
                map.startPathAnim();
                // Sync to server
                LocalPlayer p = Minecraft.getInstance().player;
                String team = p != null && p.getTeam() != null ? p.getTeam().getName() : "";
                java.util.UUID pathId = java.util.UUID.randomUUID();
                PacketHandler.INSTANCE.sendToServer(new PacketPlacePath(pathId, team, pathType, squadNum, finalPoints));
            }
            map.previewStart = null;
            map.previewEnd = null;
            pathActive = false;
            activeSquadId = -1;
            return true;
        }
        return super.keyPressed(k, sc, mod);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Когда карту закрыли клавишей M — то же нажатие (Forge шлёт его и в ClientEvents) не открывает её снова. */
    private static long closedByKeyAt;

    /** Карту только что закрыли клавишей карты (≤ 250 мс назад). */
    public static boolean justClosedByKey() {
        return System.currentTimeMillis() - closedByKeyAt <= 250L;
    }

    /**
     * Назад: к экрану, из которого открыли (деплой, карточка «Ранен»), или в игру. Карточка «Ранен» — только если
     * игрок всё ещё ранен: подняли, пока смотрел карту, — в игру.
     */
    private void backToParent() {
        Minecraft mc = Minecraft.getInstance();
        Screen back = parent;
        if (back instanceof DownedScreen
                && (mc.player == null || !ClientData.DOWNED_PLAYERS.contains(mc.player.getId()))) back = null;
        mc.setScreen(back);
    }

    private void place(String cat, String icon, int wx, int wz) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        String cleanIcon = icon.endsWith("_m") ? icon.substring(0, icon.length() - 2) : icon;
        String type = "squad";
        if ("enemy".equals(cat)) type = "enemy";
        else if ("cmd_top".equals(cat)) type = icon.endsWith("_m") ? "team" : "squad";
        // LEFT (team) = always green
        PacketHandler.INSTANCE.sendToServer(new PacketPlaceMarker(type, cat, cleanIcon, new BlockPos(wx, 64, wz)));
    }

    private void startPath(int wx, int wz, List<List<PathPoint>> groups) {
        List<PathPoint> sub = new java.util.ArrayList<>();
        sub.add(new PathPoint(wx, wz));
        groups.add(sub);
        activeGroups = groups;
        activeSquadId = -1;
        map.previewStart = new PathPoint(wx, wz);
        map.previewEnd = null;
        pathActive = true;
    }

    private void startSquadPath(int wx, int wz, int squadId) {
        List<PathPoint> sub = new java.util.ArrayList<>();
        sub.add(new PathPoint(wx, wz));
        int key = pathCounter++;
        map.pathGroupsSquad().put(key, sub);
        com.pigeostudios.pwp.warfare.client.PathCache.squadNumForPath.put(key, squadId);
        activeGroups = null;
        activeSquadId = squadId;
        activeSquadKey = key;
        map.previewStart = new PathPoint(wx, wz);
        map.previewEnd = null;
        pathActive = true;
    }

    private static boolean isPlayerCMD(LocalPlayer p) {
        String name = p.getScoreboardName();
        String team = p.getTeam() != null ? p.getTeam().getName().toUpperCase() : "NEUTRAL";
        int cmdId = team.contains("BLUE") ? ClientData.blueCMDId : ClientData.redCMDId;
        if (cmdId == -1) return false;
        for (var sq : ClientData.clientSquads) {
            if (sq.id == cmdId && sq.members.contains(name)) return true;
        }
        return false;
    }

    private String getSpawnAt(double mx, double my) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || !map.isMouseOver(mx, my)) return null;
        double bpp = map.getBlocksPerPixel();
        double cx = map.getCenterX(mc.player);
        double cz = map.getCenterZ(mc.player);
        String best = null;
        double bestD = 18;
        for (var sp : DeployData.spawns) {
            double sx = mX + mMapW / 2.0 + (sp.pos().getX() - cx) / bpp;
            double sy = mY + mMapH / 2.0 + (sp.pos().getZ() - cz) / bpp;
            double d = Math.sqrt((mx - sx) * (mx - sx) + (my - sy) * (my - sy));
            if (d < bestD && !com.pigeostudios.pwp.warfare.client.gui.deploy.SpawnPanel.blocked(sp)) {
                bestD = d;
                best = sp.id();
            }
        }
        return best;
    }

    private void onDeploy(String spawnId) {
        map.selectedSpawnId = spawnId;
        if (parent instanceof com.pigeostudios.pwp.warfare.client.gui.DeployScreen)
            ((com.pigeostudios.pwp.warfare.client.gui.DeployScreen) parent).selectedSpawn = spawnId;
        Minecraft.getInstance().setScreen(parent);
    }

    private double casHeadingAt(double mx, double my) {
        return map.casAim == null ? 0 : casHeadingAt(map.casAim, mx, my);
    }

    /** Азимут захода авиаудара от центра к курсору; у самого центра — от командира к цели. */
    private double casHeadingAt(double[] aim, double mx, double my) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return aim[2];
        double wx = map.getCenterX(p) + (mx - (mX + mMapW / 2.0)) * map.getBlocksPerPixel();
        double wz = map.getCenterZ(p) + (my - (mY + mMapH / 2.0)) * map.getBlocksPerPixel();
        double dx = wx - aim[0], dz = wz - aim[1];
        double min = com.pigeostudios.pwp.warfare.match.CommanderRules.CAS_AIM_MIN;
        if (dx * dx + dz * dz < min * min) return defaultCasHeading(aim[0], aim[1]);
        return com.pigeostudios.pwp.warfare.match.CommanderRules.bearing(aim[0], aim[1], wx, wz);
    }

    private static double defaultCasHeading(double tx, double tz) {
        LocalPlayer p = Minecraft.getInstance().player;
        return p == null
                ? 0
                : com.pigeostudios.pwp.warfare.match.CommanderRules.casHeading(Float.NaN, p.getX(), p.getZ(), tx, tz);
    }

    private int toWorldX(double mx) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return 0;
        return (int) (map.getCenterX(p) + (mx - (mX + mMapW / 2.0)) * map.getBlocksPerPixel());
    }

    private int toWorldZ(double my) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return 0;
        return (int) (map.getCenterZ(p) + (my - (mY + mMapH / 2.0)) * map.getBlocksPerPixel());
    }
}
