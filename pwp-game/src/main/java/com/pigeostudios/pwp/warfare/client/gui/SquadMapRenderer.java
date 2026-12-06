package com.pigeostudios.pwp.warfare.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.InputConstants.Key;
import com.mojang.blaze3d.platform.InputConstants.Type;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat.Mode;
import com.mojang.math.Axis;
import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.ModKeyBindings;
import com.pigeostudios.pwp.warfare.client.WarfareUiSettings;
import com.pigeostudios.pwp.warfare.client.gui.map.MapDraw;
import com.pigeostudios.pwp.warfare.client.gui.map.MapHud;
import com.pigeostudios.pwp.warfare.client.gui.map.MapLayers;
import com.pigeostudios.pwp.warfare.client.gui.map.MapView;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.network.MapPlayerInfo;
import com.pigeostudios.pwp.warfare.world.MapMarker;
import com.pigeostudios.pwp.warfare.world.PathPoint;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

public class SquadMapRenderer {

    /** Шаг зума колесом для {@link #localScale}. */
    private static final double LOCAL_ZOOM_STEP = 1.25;

    public int mapX, mapY, mapWidth, mapHeight;
    public String selectedSpawnId = "";
    // Минимальный скейл (блоков на пиксель) для вписывания всей карты в область рендера.
    // 0 = использовать глобальный ClientData.mapScale (поведение M-меню).
    public double fitScale = 0.0;
    /**
     * Свой масштаб этого рендера (блоков на пиксель), > 0 — колесо зумит его вокруг курсора в
     * пределах [{@link #localMin}, {@link #localMax}], глобальный ClientData.mapScale и fitScale не
     * используются (карта деплоя). 0 — поведение M-меню.
     */
    public double localScale = 0.0;

    public double localMin = 0.25, localMax = 8.0;
    private double panX, panZ;
    private boolean isDraggingMap;
    private double lastMouseX, lastMouseY;
    public PathPoint previewStart, previewEnd;
    /** Прицеливание авиаудара командиром: центр (x,z) и азимут захода; null — не идёт. */
    public double[] casAim;
    /**
     * Прицел артналёта командира: {x, z — центр/начало, форма (ArtilleryPlan.CIRCLE/RECT), x, z — курсор, ширина}.
     * null — не целится.
     */
    public double[] artAim;

    /** Зона из прицела: круг — радиус до курсора, прямоугольник — от начала к курсору (размеры приводит Zone). */
    public static com.pigeostudios.pwp.warfare.match.ArtilleryPlan.Zone artZone(double[] aim) {
        if (aim[2] == com.pigeostudios.pwp.warfare.match.ArtilleryPlan.RECT) {
            return com.pigeostudios.pwp.warfare.match.ArtilleryPlan.Zone.rect(aim[0], aim[1], aim[3], aim[4], aim[5]);
        }
        return com.pigeostudios.pwp.warfare.match.ArtilleryPlan.Zone.circle(
                aim[0], aim[1], Math.hypot(aim[3] - aim[0], aim[4] - aim[1]));
    }

    public List<List<PathPoint>> pathGroups() {
        return com.pigeostudios.pwp.warfare.client.PathCache.groups;
    }

    public List<List<PathPoint>> pathGroupsRed() {
        return com.pigeostudios.pwp.warfare.client.PathCache.groupsRed;
    }

    public List<List<PathPoint>> pathGroupsYellow() {
        return com.pigeostudios.pwp.warfare.client.PathCache.groupsYellow;
    }

    public Map<Integer, List<PathPoint>> pathGroupsSquad() {
        return com.pigeostudios.pwp.warfare.client.PathCache.groupsSquad;
    }

    private static final Map<String, ResourceLocation> TEX = new java.util.concurrent.ConcurrentHashMap<>();

    private static final ResourceLocation MARKER_MOVE =
            new ResourceLocation("pwpwarfare", "textures/gui/map_icons/marker_move.png");
    private static final ResourceLocation MARKER_ATTACK =
            new ResourceLocation("pwpwarfare", "textures/gui/map_icons/marker_attack.png");
    private static final ResourceLocation MARKER_DEFEND =
            new ResourceLocation("pwpwarfare", "textures/gui/map_icons/marker_defend.png");
    private static final ResourceLocation MARKER_BUILD =
            new ResourceLocation("pwpwarfare", "textures/gui/map_icons/marker_build.png");
    private static final ResourceLocation HUB_ICON =
            new ResourceLocation("pwpwarfare", "textures/gui/map_icons/hub_icon.png");
    private static final ResourceLocation HUB_ICON_SELECTED =
            new ResourceLocation("pwpwarfare", "textures/gui/map_icons/hub_icon_selected.png");
    private static final ResourceLocation RALLY_ICON =
            new ResourceLocation("pwpwarfare", "textures/gui/map_icons/rally_icon.png");
    private static final ResourceLocation RALLY_ICON_SELECTED =
            new ResourceLocation("pwpwarfare", "textures/gui/map_icons/rally_icon_selected.png");
    private static final ResourceLocation MAIN_BASE_ICON =
            new ResourceLocation("pwpwarfare", "textures/gui/map_icons/main_base.png");
    private static final ResourceLocation MAIN_BASE_ICON_SELECTED =
            new ResourceLocation("pwpwarfare", "textures/gui/map_icons/main_base_selected.png");
    private static final ResourceLocation STATION_ICON =
            new ResourceLocation("pwpwarfare", "textures/gui/map_icons/vehicle_station.png");
    private static final ResourceLocation FLAG_NEUTRAL =
            new ResourceLocation("pwpwarfare", "textures/gui/flags/neutral.png");
    private static final ResourceLocation ICON_CIRCLE =
            new ResourceLocation("pwpwarfare", "textures/gui/map_icons/player_circle.png");
    private static final ResourceLocation ICON_PLUS =
            new ResourceLocation("pwpwarfare", "textures/gui/map_icons/medic_plus.png");
    /** Белый ромб — точка врага при включённых формах (режим дальтоника, docs/COLORBLIND.md). */
    private static final ResourceLocation ICON_DIAMOND =
            new ResourceLocation("pwpwarfare", "textures/gui/map_icons/player_diamond.png");
    /** Белая стрелка — наконечник маршрутов (красится цветом маршрута). */
    private static final ResourceLocation ICON_ARROW =
            new ResourceLocation("pwpwarfare", "textures/gui/map_icons/player_self.png");
    /** Своя стрелка — в цвете «своих». */
    private static final ResourceLocation ICON_SELF =
            new ResourceLocation("pwpwarfare", "textures/gui/map_icons/player_self_g.png");

    /** Тинт белой текстуры цветом темы (ARGB, альфа 1). */
    private static void tint(int argb) {
        RenderSystem.setShaderColor(
                ((argb >> 16) & 0xFF) / 255F, ((argb >> 8) & 0xFF) / 255F, (argb & 0xFF) / 255F, 1F);
    }

    public void init(int x, int y, int w, int h) {
        mapX = x;
        mapY = y;
        mapWidth = w;
        mapHeight = h;
    }

    public void centerOnPlayer() {
        panX = 0;
        panZ = 0;
    }

    /** Центр вида на мировую точку (смещение от игрока). */
    public void centerOn(LocalPlayer p, double wx, double wz) {
        panX = wx - p.getX();
        panZ = wz - p.getZ();
    }

    /** Мировая точка видна в области карты (с отступом {@code marginPx}). */
    public boolean isVisible(LocalPlayer p, double wx, double wz, int marginPx) {
        MapView v = view(p);
        double sx = v.sx(wx), sy = v.sy(wz);
        return sx >= mapX + marginPx
                && sx <= mapX + mapWidth - marginPx
                && sy >= mapY + marginPx
                && sy <= mapY + mapHeight - marginPx;
    }

    public double effectiveScale() {
        if (localScale > 0) return localScale;
        return fitScale > 0 ? Math.max(ClientData.mapScale, fitScale) : ClientData.mapScale;
    }

    public double getBlocksPerPixel() {
        return effectiveScale();
    }

    public double getCenterX(LocalPlayer p) {
        return p.getX() + panX;
    }

    public double getCenterZ(LocalPlayer p) {
        return p.getZ() + panZ;
    }

    public boolean isMouseOver(double mx, double my) {
        return mx >= mapX && mx <= mapX + mapWidth && my >= mapY && my <= mapY + mapHeight;
    }

    /** Проекция текущего кадра (общая для всех слоёв). */
    public MapView view(LocalPlayer p) {
        double bpp = effectiveScale();
        if (bpp <= 0) bpp = 1.0;
        return new MapView(Rect.of(mapX, mapY, mapWidth, mapHeight), p.getX() + panX, p.getZ() + panZ, bpp);
    }

    /**
     * Карта по слоям (порядок фиксирован, каждый слой — один раз): подложка → текстура → сетка →
     * маска вне зоны и линия границы → подписи квадратов → постройки/техника/игроки/маркеры/пути →
     * HUD (рамка, координаты, масштаб, компас).
     */
    /** Подписи без наложений (этап 12): точки → материалы хабов → ники; не влезла — не рисуется. */
    private final com.pigeostudios.pwp.warfare.map.LabelPlacer labels =
            new com.pigeostudios.pwp.warfare.map.LabelPlacer();

    /**
     * Вид карты по Squad (UI-25): без рамки, розы, плашки зума; шкала из трёх отрезков и имя карты справа внизу в
     * прямоугольниках {@link #overlay} (раскладка {@code MapScreenLayout}). false — прежний вид ({@link MapHud}).
     */
    public boolean squadChrome;

    /** Плашки поверх карты (шкала, имя карты, поддержка, подсказка, телепорт) — подписи карты их обходят. */
    public com.pwp.coreclient.ui.layout.MapScreenLayout.Overlay overlay;

    /** «Карта · Режим» под шкалой (squadChrome); null — не рисуется. */
    public Component mapName;

    /** Полоса букв сетки сверху карты ({@link MapLayers#labels}) — плашки ставятся ниже. */
    public static int gridTopH(Font font) {
        return PWPTheme.Spacing.XXS + font.lineHeight + PWPTheme.Spacing.XXS;
    }

    /** Колонка цифр сетки слева карты. */
    public static int gridLeftW(Font font) {
        return PWPTheme.Spacing.XXS + font.width("00") + 2 * PWPTheme.Spacing.XS;
    }

    public void render(GuiGraphics g, int mx, int my, float pt) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        labels.reset(mapX, mapY, mapWidth, mapHeight);
        MapView v = view(p);
        if (squadChrome) {
            // подписи сетки и плашки по раскладке — подписи точек и ников их обходят
            var f = Minecraft.getInstance().font;
            labels.block(mapX, mapY, mapWidth, gridTopH(f));
            labels.block(mapX, mapY, gridLeftW(f), mapHeight);
            if (overlay != null) for (Rect r : overlay.blocks()) labels.block(r.x(), r.y(), r.w(), r.h());
        } else {
            // плашки карты (координаты/зум, шкала, роза) рисуются поверх — подписи их обходят
            MapHud.blockHud(labels, Minecraft.getInstance().font, v);
        }
        double bpp = v.bpp();
        double cx = v.centerX();
        double cz = v.centerZ();
        var font = Minecraft.getInstance().font;

        g.enableScissor(mapX, mapY, mapX + mapWidth, mapY + mapHeight);
        MapLayers.background(g, v);
        MapLayers.tiles(g, v);
        MapLayers.grid(g, v);
        MapLayers.bounds(g, v, System.currentTimeMillis());
        MapLayers.labels(g, font, v);

        renderLatticeLines(g, cx, cz, bpp);
        blockMainBases(cx, cz);
        renderOverlays(g, cx, cz, bpp);
        renderMainBases(g, cx, cz, bpp);
        renderArtilleryZones(g, cx, cz, bpp);
        renderStructures(g, cx, cz, bpp);
        renderVehiclePads(g, cx, cz, bpp, mx, my);
        hoveredVehicle = null;
        renderVehicles(g, cx, cz, bpp, mx, my);
        hoveredPlayers.clear();
        hoverX = mx;
        hoverY = my;
        renderAllPlayers(g, p, cx, cz, bpp);
        renderSquadMarkerLogic(g, cx, cz, bpp);
        renderTacticalMarkers(g, cx, cz, bpp);
        renderSquadRhombusMarkers(g, cx, cz, bpp);
        renderSquadPings(g, cx, cz, bpp);
        drawMarkers(g, cx, cz);
        drawPath(g, cx, cz);
        drawPreview(g, cx, cz);
        drawCasAim(g, cx, cz);
        if (artAim != null) drawArtZone(g, artZone(artAim), cx, cz, bpp, WTheme.MAP_ART_ZONE, true);

        MapLayers.noMap(g, font, v);
        MapLayers.loading(g, font, v);
        if (squadChrome) {
            if (overlay != null) {
                drawSquadScale(g, font, v.bpp(), overlay.scale());
                drawMapName(g, font, overlay.mapName());
            }
        } else {
            MapHud.frame(g, v);
            MapHud.readout(g, font, v, mx, my);
            MapHud.scaleBar(g, font, v);
            MapHud.compass(g, font, v);
        }
        g.disableScissor();
    }

    /**
     * Шкала как в Squad: три линии подряд (1 : 3 : 9), длина — метры при текущем зуме, подпись слева от линии; линии
     * прижаты к правому краю, без плашки (белое с тенью — читается на любой подложке).
     */
    public static void drawSquadScale(GuiGraphics g, Font font, double bpp, Rect r) {
        if (r == null || r.w() <= 0 || r.h() <= 0) return;
        int labelW = scaleLabelW(font);
        int maxPx = r.w() - labelW - PWPTheme.Spacing.XS;
        var segs = com.pwp.coreclient.ui.layout.MapScaleBar.segments(bpp, maxPx, PWPTheme.Spacing.XS);
        if (segs.isEmpty()) return;
        int rowH = font.lineHeight + 1;
        int y = r.bottom() - segs.size() * rowH;
        for (var s : segs) {
            int ly = y + rowH / 2;
            int x1 = r.right(), x0 = x1 - s.px();
            g.fill(x0, ly + 1, x1 + 1, ly + 3, 0x99000000);
            g.fill(x0, ly, x1, ly + 2, WTheme.MAP_LABEL_TEXT);
            g.fill(x0, ly - 2, x0 + 1, ly + 2, WTheme.MAP_LABEL_TEXT);
            g.fill(x1 - 1, ly - 2, x1, ly + 2, WTheme.MAP_LABEL_TEXT);
            Component t = scaleLabel(s.meters());
            UIDraw.text(
                    g,
                    font,
                    t,
                    x0 - PWPTheme.Spacing.XS - font.width(t),
                    ly - font.lineHeight / 2,
                    WTheme.MAP_LABEL_TEXT,
                    true);
            y += rowH;
        }
    }

    /** Самая широкая подпись шкалы («450 м», «4.5 км») — место под подписи резервируется по ней. */
    public static int scaleLabelW(Font font) {
        return Math.max(font.width(scaleLabel(450)), font.width(scaleLabel(4500)));
    }

    /** Ширина блока шкалы для раскладки: подпись, зазор и самая длинная линия. */
    public static int scaleBlockW(Font font) {
        return scaleLabelW(font) + PWPTheme.Spacing.XS + WTheme.MAP_SCALE_MAX_PX;
    }

    /** «100 м» / «1.5 км». */
    public static Component scaleLabel(int meters) {
        return com.pwp.coreclient.ui.layout.MapScaleBar.inKm(meters)
                ? Component.translatable("pwp_ui_map.scale.km", com.pwp.coreclient.ui.layout.MapScaleBar.km(meters))
                : Component.translatable("pwp_ui_map.scale.m", meters);
    }

    /** Имя карты белым с тенью, без плашки, по правому краю (Squad: под шкалой). Ширину подобрал экран — без «…». */
    private void drawMapName(GuiGraphics g, Font font, Rect r) {
        if (mapName == null || r == null || r.w() <= 0) return;
        int w = font.width(mapName);
        if (w > r.w()) return;
        UIDraw.text(g, font, mapName, r.right() - w, r.y() + 1, WTheme.MAP_LABEL_TEXT, true);
    }

    private void setFilter(ResourceLocation tex, boolean smooth) {
        var t = Minecraft.getInstance().getTextureManager().getTexture(tex);
        if (t != null) t.setFilter(smooth, false);
    }

    private void renderLatticeLines(GuiGraphics g, double cx, double cz, double bpp) {
        if (ClientData.allCapturePoints == null || ClientData.allCapturePoints.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        String currentDim = mc.level.dimension().location().toString();
        boolean isRed = mc.player != null
                && mc.player.getTeam() != null
                && mc.player.getTeam().getName().equalsIgnoreCase("Red");
        List<WarfareWorldData.CapturePoint> sortedPoints = new ArrayList<>(ClientData.allCapturePoints);
        if (isRed) sortedPoints.sort(Comparator.comparingInt(p -> p.redPriority));
        else sortedPoints.sort(Comparator.comparingInt(p -> p.bluePriority));
        List<Vec3> path = new ArrayList<>();
        if (isRed) {
            if (ClientData.redSpawns.containsKey(currentDim)) {
                BlockPos rPos = ClientData.redSpawns.get(currentDim);
                path.add(new Vec3(rPos.getX() + 0.5, rPos.getY(), rPos.getZ() + 0.5));
            }
        } else {
            if (ClientData.blueSpawns.containsKey(currentDim)) {
                BlockPos bPos = ClientData.blueSpawns.get(currentDim);
                path.add(new Vec3(bPos.getX() + 0.5, bPos.getY(), bPos.getZ() + 0.5));
            }
        }
        for (var cp : sortedPoints) path.add(cp.area.getCenter());
        if (isRed) {
            if (ClientData.blueSpawns.containsKey(currentDim)) {
                BlockPos bPos = ClientData.blueSpawns.get(currentDim);
                path.add(new Vec3(bPos.getX() + 0.5, bPos.getY(), bPos.getZ() + 0.5));
            }
        } else {
            if (ClientData.redSpawns.containsKey(currentDim)) {
                BlockPos rPos = ClientData.redSpawns.get(currentDim);
                path.add(new Vec3(rPos.getX() + 0.5, rPos.getY(), rPos.getZ() + 0.5));
            }
        }
        int lineColor = WTheme.MAP_LATTICE;
        for (int i = 0; i < path.size() - 1; i++) {
            Vec3 p1 = path.get(i);
            Vec3 p2 = path.get(i + 1);
            int x1 = toScreenX(p1.x, cx);
            int y1 = toScreenZ(p1.z, cz);
            int x2 = toScreenX(p2.x, cx);
            int y2 = toScreenZ(p2.z, cz);
            drawSolidLine(g, x1, y1, x2, y2, lineColor);
        }
    }

    private void drawSolidLine(GuiGraphics g, int x1, int y1, int x2, int y2, int color) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1) return;
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x1, y1, 0);
        pose.mulPose(Axis.ZP.rotationDegrees((float) Math.toDegrees(Math.atan2(dy, dx))));
        g.fill(0, 0, (int) len, 1, color);
        pose.popPose();
    }

    /** Порядок точки для команды игрока (AAS/RAAS: 1, 2, …; 0 — порядка нет). */
    /**
     * Нейтральная точка: тёмная плашка с белым флажком (серое/белое полотно читалось как пустой прямоугольник);
     * {@code withIcon = false} — на флаге будет номер точки цепочки, флажок не нужен. Общая с фикстурами галереи.
     */
    public static void neutralFlag(GuiGraphics g, int pX, int pY, float alpha, boolean withIcon) {
        UIDraw.rect(g, Rect.of(pX - 8, pY - 4, 16, 9), UIDraw.fade(WTheme.MAP_FLAG_NEUTRAL, alpha));
        UIDraw.rect(g, Rect.of(pX - 8, pY - 4, 16, 3), UIDraw.fade(WTheme.MAP_FLAG_NEUTRAL_TOP, alpha));
        if (withIcon) {
            com.pigeostudios.pwp.warfare.client.gui.ui.WHud.icon(
                    g,
                    com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon.FLAG,
                    pX - 3,
                    pY - 4,
                    8,
                    UIDraw.fade(WTheme.MAP_FLAG_NEUTRAL_ICON, alpha));
        }
    }

    /**
     * Рамка флага, кольцо захвата ({@code progress} цветом {@code ringColor}), кольцо «следующая точка» и номер точки
     * в цепочке своей команды ({@code order > 0}) — поверх флага. Общая с фикстурами галереи.
     */
    public static void objectiveFrame(
            GuiGraphics g,
            Font nf,
            int pX,
            int pY,
            float alpha,
            int ringColor,
            float progress,
            boolean next,
            int order) {
        UIDraw.outline(g, Rect.of(pX - 9, pY - 5, 18, 11), UIDraw.fade(WTheme.MAP_FLAG_BORDER, alpha));
        int r0 = WTheme.MAP_OBJECTIVE_R;
        MapDraw.progressRing(g, pX, pY, r0, progress, ringColor);
        // следующая точка команды — второе кольцо акцентом (видно при любом GUI, даже без подписи)
        if (next) MapDraw.progressRing(g, pX, pY, r0 + 2, 1F, PWPTheme.Colors.ACCENT);
        // номер точки в цепочке своей команды прямо на флаге (подпись при GUI 4 часто не помещается)
        if (order > 0) {
            String num = String.valueOf(order);
            g.drawString(nf, num, pX - nf.width(num) / 2, pY - nf.lineHeight / 2 + 1, 0xFFFFFFFF, true);
        }
    }

    private static int myOrder(WarfareWorldData.CapturePoint cp, String myTeam) {
        return "RED".equals(myTeam) ? cp.redPriority : cp.bluePriority;
    }

    /**
     * Следующая точка команды игрока: из ещё не наших — с наименьшим порядком (как в Squad, атаковать по цепочке).
     * null — порядка нет (свободный режим) или все точки наши.
     */
    private static WarfareWorldData.CapturePoint nextPoint(String myTeam) {
        WarfareWorldData.CapturePoint best = null;
        if (!"BLUE".equals(myTeam) && !"RED".equals(myTeam)) return null;
        for (var cp : ClientData.allCapturePoints) {
            int o = myOrder(cp, myTeam);
            if (o <= 0 || myTeam.equalsIgnoreCase(cp.owner)) continue;
            if (best == null || o < myOrder(best, myTeam)) best = cp;
        }
        return best;
    }

    private void renderOverlays(GuiGraphics g, double cx, double cz, double bpp) {
        if (ClientData.allCapturePoints == null) return;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        boolean blinkOn = System.currentTimeMillis() / 400L % 2L == 0L;
        var me = Minecraft.getInstance().player;
        String myTeam =
                me != null && me.getTeam() != null ? me.getTeam().getName().toUpperCase(java.util.Locale.ROOT) : "";
        WarfareWorldData.CapturePoint next = nextPoint(myTeam);
        var nf = Minecraft.getInstance().font;
        for (var cp : ClientData.allCapturePoints) {
            Vec3 center = cp.area.getCenter();
            int pX = toScreenX(center.x, cx);
            int pY = toScreenZ(center.z, cz);
            if (!inMap(pX, pY)) continue;
            String owner = cp.owner.toUpperCase();
            String capTeam = cp.capturingTeam.toUpperCase();
            float progress = cp.progress;
            float alpha = 1;
            String teamToRender;
            if (owner.equals("NEUTRAL")) {
                if (capTeam.equals("NONE") || capTeam.equals("NEUTRAL")) {
                    teamToRender = "NEUTRAL";
                } else if (blinkOn) {
                    teamToRender = capTeam;
                    alpha = 0.1F + progress * 0.9F;
                } else {
                    teamToRender = "NEUTRAL";
                }
            } else if (progress < 1) {
                teamToRender = owner;
                alpha = 0.1F + progress * 0.9F;
            } else {
                teamToRender = owner;
            }
            ResourceLocation flagTex = FLAG_NEUTRAL;
            int tintColor = -1;
            boolean useTint = false;
            if (teamToRender.equals("BLUE")) {
                flagTex = getFlagTexture(ClientData.BLUE_FACTION);
                if (flagTex == null) {
                    flagTex = FLAG_NEUTRAL;
                    tintColor = WTheme.TEAM_BLUE;
                    useTint = true;
                }
            } else if (teamToRender.equals("RED")) {
                flagTex = getFlagTexture(ClientData.RED_FACTION);
                if (flagTex == null) {
                    flagTex = FLAG_NEUTRAL;
                    tintColor = WTheme.TEAM_RED;
                    useTint = true;
                }
            }
            if (!useTint && flagTex == FLAG_NEUTRAL) {
                // нейтральная точка: тёмная плашка с белым флажком (серое/белое полотно читалось как пустой
                // прямоугольник); номер точки цепочки рисуется поверх ниже — тогда флажок не нужен
                neutralFlag(g, pX, pY, alpha, myOrder(cp, myTeam) <= 0);
            } else {
                float r = 1, g2 = 1, b = 1;
                if (useTint) {
                    r = (tintColor >> 16 & 0xFF) / 255f;
                    g2 = (tintColor >> 8 & 0xFF) / 255f;
                    b = (tintColor & 0xFF) / 255f;
                }
                RenderSystem.setShaderColor(r, g2, b, alpha);
                setFilter(flagTex, true);
                g.blit(flagTex, pX - 8, pY - 4, 16, 9, 0, 0, 64, 36, 64, 36);
                setFilter(flagTex, false);
                RenderSystem.setShaderColor(1, 1, 1, 1);
            }
            // кольцо прогресса захвата цветом захватывающей/владеющей команды + подпись-плашка
            String ringTeam = !capTeam.equals("NONE") && !capTeam.equals("NEUTRAL") ? capTeam : owner;
            int ringColor = ringTeam.equals("BLUE")
                    ? WTheme.TEAM_BLUE
                    : (ringTeam.equals("RED") ? WTheme.TEAM_RED : WTheme.MAP_RING_NEUTRAL);
            int r0 = WTheme.MAP_OBJECTIVE_R;
            objectiveFrame(
                    g,
                    nf,
                    pX,
                    pY,
                    alpha,
                    ringColor,
                    owner.equals("NEUTRAL") ? progress : 1F,
                    cp == next,
                    myOrder(cp, myTeam));
            // форма владельца (режим дальтоника): своя — круг, вражеская — ромб, ничья — без значка
            if (!owner.equals("NEUTRAL")) {
                com.pwp.coreclient.gui.theme.TeamColors.drawShape(
                        g,
                        com.pwp.coreclient.gui.theme.TeamColors.relation(owner, myTeam),
                        pX + r0 - 5,
                        pY - r0 - 2,
                        8);
            }
            labels.block(pX - r0 - 2, pY - r0 - 2, 2 * r0 + 4, 2 * r0 + 4);
        }
        RenderSystem.setShaderColor(1, 1, 1, 1);
        // подписи — вторым проходом, когда заблокированы значки ВСЕХ точек (иначе значок следующей точки
        // ложился поверх подписи предыдущей)
        var lf = Minecraft.getInstance().font;
        for (var cp : ClientData.allCapturePoints) {
            Vec3 center = cp.area.getCenter();
            int pX = toScreenX(center.x, cx);
            int pY = toScreenZ(center.z, cz);
            if (!inMap(pX, pY)) continue;
            boolean isNext = cp == next;
            Component name = isNext
                    ? Component.translatable("gui.pwpwarfare.map.point_next", cp.name)
                    : Component.literal(cp.name);
            int r0 = WTheme.MAP_OBJECTIVE_R + 2;
            var spot = labels.place(pX, pY, r0, MapDraw.labelWidth(lf, name), MapDraw.labelHeight(lf), 1);
            // следующей точке подпись важнее: не влезла полная — хотя бы имя
            if (spot == null && isNext) {
                name = Component.literal(cp.name);
                spot = labels.place(pX, pY, r0, MapDraw.labelWidth(lf, name), MapDraw.labelHeight(lf), 1);
            }
            if (spot != null) {
                MapDraw.labelAt(g, lf, name, spot.x(), spot.y(), isNext ? PWPTheme.Text.ACCENT : WTheme.MAP_LABEL_TEXT);
            }
        }
    }

    private ResourceLocation getFlagTexture(String faction) {
        return faction != null && !faction.equalsIgnoreCase("none")
                ? com.pigeostudios.pwp.warfare.client.Tex.of("textures/gui/flags/" + faction.toLowerCase() + ".png")
                : null;
    }

    private void renderMainBases(GuiGraphics g, double cx, double cz, double bpp) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        String currentDim = mc.level.dimension().location().toString();
        RenderSystem.enableBlend();
        if (ClientData.blueSpawns.containsKey(currentDim))
            drawMainBaseIcon(g, ClientData.blueSpawns.get(currentDim), cx, cz, bpp, ClientData.BLUE_FACTION, -13408564);
        if (ClientData.redSpawns.containsKey(currentDim))
            drawMainBaseIcon(g, ClientData.redSpawns.get(currentDim), cx, cz, bpp, ClientData.RED_FACTION, -3394765);
    }

    /**
     * Значки мейнов занимают место до подписей точек: рисуются они позже и поверх (z 150), и подпись
     * «Центральная площадь — следующая» уходила под значок (стенд 30.11, карта M, GUI 3).
     */
    private void blockMainBases(double cx, double cz) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        String dim = mc.level.dimension().location().toString();
        for (BlockPos pos : new BlockPos[] {ClientData.blueSpawns.get(dim), ClientData.redSpawns.get(dim)}) {
            if (pos == null) continue;
            int pX = toScreenX(pos.getX() + 0.5, cx);
            int pY = toScreenZ(pos.getZ() + 0.5, cz);
            // флаг 16×9 (от pY−4), значок 12×12 (от pY−6) и подпись «MAIN» под ним (pY+7, масштаб 0.6) — с запасом 1 px
            if (inMap(pX, pY)) labels.block(pX - 9, pY - 7, 18, 20);
        }
    }

    private void drawMainBaseIcon(
            GuiGraphics g, BlockPos pos, double cx, double cz, double bpp, String faction, int fallbackColor) {
        int pX = toScreenX(pos.getX() + 0.5, cx);
        int pY = toScreenZ(pos.getZ() + 0.5, cz);
        if (!inMap(pX, pY)) return;
        ResourceLocation flagTex = getFlagTexture(faction);
        if (flagTex != null && !faction.equals("none")) {
            RenderSystem.setShaderColor(1, 1, 1, 1);
            setFilter(flagTex, true);
            g.blit(flagTex, pX - 8, pY - 4, 16, 9, 0, 0, 64, 36, 64, 36);
            setFilter(flagTex, false);
        } else {
            g.fill(pX - 8, pY - 4, pX + 8, pY + 5, fallbackColor);
        }
        boolean isSelected = selectedSpawnId.equals("MAIN");
        ResourceLocation mainTex = isSelected ? MAIN_BASE_ICON_SELECTED : MAIN_BASE_ICON;
        setFilter(mainTex, true);
        g.pose().pushPose();
        g.pose().translate(pX, pY, 150);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        g.blit(mainTex, -6, -6, 12, 12, 0, 0, 16, 16, 16, 16);
        g.pose().popPose();
        setFilter(mainTex, false);
        g.pose().pushPose();
        g.pose().translate(pX, pY + 7, 151);
        g.pose().scale(0.6F, 0.6F, 1);
        g.drawCenteredString(
                PWPTheme.Fonts.display(), Component.translatable("gui.pwpwarfare.map.main_short"), 0, 0, -1);
        g.pose().popPose();
    }

    private void renderArtilleryZones(GuiGraphics g, double cx, double cz, double bpp) {
        if (ClientData.activeStrikes == null || ClientData.activeStrikes.isEmpty()) return;
        // зона удара своей команды (врагу удары не уходят — TeamVisibility): круг или прямоугольник командира;
        // цвет «огонь своих», как у прицела, — красный на карте означает врага
        var level = Minecraft.getInstance().level;
        long now = level != null ? level.getGameTime() : ClientData.activeStrikesAt;
        for (var strike : ClientData.activeStrikes) {
            var z = strike.zone();
            drawArtZone(g, z, cx, cz, bpp, WTheme.MAP_ART_ZONE, false);
            // фаза и таймер: ticksLeft — на момент синхронизации, дальше идёт по часам клиента
            int left = (int) (strike.ticksLeft - Math.max(0L, now - ClientData.activeStrikesAt));
            artPhaseLabel(
                    g,
                    z,
                    cx,
                    cz,
                    bpp,
                    com.pigeostudios.pwp.warfare.match.ArtilleryPlan.phase(
                            com.pigeostudios.pwp.warfare.match.ArtilleryPlan.TOTAL_TICKS - left));
        }
    }

    /** Подпись над зоной удара на тёмной плашке: «Пристрелка · 0:05», «Залп 2/3 · 0:12», «Тишина · 0:03». */
    private void artPhaseLabel(
            GuiGraphics g,
            com.pigeostudios.pwp.warfare.match.ArtilleryPlan.Zone z,
            double cx,
            double cz,
            double bpp,
            com.pigeostudios.pwp.warfare.match.ArtilleryPlan.Phase ph) {
        if (ph.stage() == com.pigeostudios.pwp.warfare.match.ArtilleryPlan.Stage.DONE) return;
        int secs = (ph.ticksLeft() + 19) / 20;
        String time = secs / 60 + ":" + String.format(java.util.Locale.ROOT, "%02d", secs % 60);
        Component text =
                switch (ph.stage()) {
                    case RANGING -> Component.translatable("gui.pwpwarfare.map.art.ranging", time);
                    case SILENCE -> Component.translatable("gui.pwpwarfare.map.art.silence", time);
                    default -> Component.translatable(
                            "gui.pwpwarfare.map.art.salvo",
                            ph.salvo(),
                            com.pigeostudios.pwp.warfare.match.ArtilleryPlan.SALVOS,
                            time);
                };
        int ax = toScreenX(z.x(), cx), top = toScreenZ(z.z(), cz);
        if (z.shape() == com.pigeostudios.pwp.warfare.match.ArtilleryPlan.CIRCLE) {
            top -= (int) Math.round(z.size() / bpp);
        } else {
            for (double[] c : z.corners()) top = Math.min(top, toScreenZ(c[1], cz));
            ax = toScreenX((z.x() + z.ex()) / 2, cx);
        }
        if (!inMap(ax, top)) return;
        var lf = Minecraft.getInstance().font;
        var spot = labels.place(
                ax,
                top,
                1,
                MapDraw.labelWidth(lf, text),
                MapDraw.labelHeight(lf),
                1,
                com.pigeostudios.pwp.warfare.map.LabelPlacer.ABOVE_FIRST);
        if (spot == null) return;
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        MapDraw.labelAt(g, lf, text, spot.x(), spot.y(), WTheme.MAP_ART_ZONE);
        g.pose().popPose();
    }

    /** Круг или прямоугольник артналёта; у прямоугольника — стрелка хода огня (от начала к концу). */
    private void drawArtZone(
            GuiGraphics g,
            com.pigeostudios.pwp.warfare.match.ArtilleryPlan.Zone z,
            double cx,
            double cz,
            double bpp,
            int color,
            boolean arrow) {
        if (z.shape() == com.pigeostudios.pwp.warfare.match.ArtilleryPlan.CIRCLE) {
            float sx = (float) toScreenX(z.x(), cx), sy = (float) toScreenZ(z.z(), cz), r = (float) (z.size() / bpp);
            float[][] poly = new float[48][];
            for (int i = 0; i < poly.length; i++) {
                double a = i * Math.PI * 2 / poly.length;
                poly[i] = new float[] {sx + (float) Math.cos(a) * r, sy + (float) Math.sin(a) * r};
            }
            hatch(g, poly, (color & 0x00FFFFFF) | WTheme.MAP_ART_HATCH_ALPHA);
            drawSmoothCircle(g, sx, sy, r, color);
            return;
        }
        double[][] c = z.corners();
        float[][] poly = new float[c.length][];
        for (int i = 0; i < c.length; i++) poly[i] = new float[] {toScreenX(c[i][0], cx), toScreenZ(c[i][1], cz)};
        hatch(g, poly, (color & 0x00FFFFFF) | WTheme.MAP_ART_HATCH_ALPHA);
        for (int i = 0; i < c.length; i++) {
            double[] a = c[i], b = c[(i + 1) % c.length];
            drawPathLine(g, toScreenX(a[0], cx), toScreenZ(a[1], cz), toScreenX(b[0], cx), toScreenZ(b[1], cz), color);
        }
        if (!arrow) return;
        int x1 = toScreenX(z.x(), cx), y1 = toScreenZ(z.z(), cz);
        int x2 = toScreenX(z.ex(), cx), y2 = toScreenZ(z.ez(), cz);
        drawPathLine(g, x1, y1, x2, y2, color);
        double ang = Math.atan2(y2 - y1, x2 - x1);
        for (int s = -1; s <= 1; s += 2) {
            double b = ang + Math.PI + s * Math.toRadians(30);
            drawPathLine(g, x2, y2, (int) (x2 + Math.cos(b) * 8), (int) (y2 + Math.sin(b) * 8), color);
        }
    }

    /**
     * Кольцо толщиной {@link WTheme#MAP_ZONE_LINE} GUI px (полоса треугольников). Прежняя DEBUG_LINE_STRIP давала
     * один физический пиксель — при GUI 3 треть пикселя интерфейса, на рельефе зону было не видно. Смешивание
     * остаётся включённым: раньше оно выключалось, и значок ФОБа поверх колец рисовался без прозрачности краёв.
     */
    /**
     * Косая штриховка внутри выпуклого многоугольника (зона удара: «сюда не заходить»): линии «/» через
     * {@link WTheme#MAP_ART_HATCH_STEP} px, каждая обрезана по многоугольнику (Cyrus–Beck).
     */
    private void hatch(GuiGraphics g, float[][] poly, int color) {
        if (poly.length < 3) return;
        float minS = Float.MAX_VALUE, maxS = -Float.MAX_VALUE;
        for (float[] p : poly) {
            minS = Math.min(minS, p[0] + p[1]);
            maxS = Math.max(maxS, p[0] + p[1]);
        }
        // обход многоугольника: знак площади — чтобы нормали смотрели внутрь при любом порядке вершин
        float area = 0;
        for (int i = 0; i < poly.length; i++) {
            float[] a = poly[i], b = poly[(i + 1) % poly.length];
            area += a[0] * b[1] - b[0] * a[1];
        }
        float sign = area >= 0 ? 1F : -1F;
        int step = WTheme.MAP_ART_HATCH_STEP;
        for (float s = (float) Math.ceil(minS / step) * step; s <= maxS; s += step) {
            // линия x + y = s: точка (s, 0), направление (1, −1)
            float px = s, py = 0, dx = 1, dy = -1;
            float t0 = -1e6F, t1 = 1e6F;
            boolean empty = false;
            for (int i = 0; i < poly.length && !empty; i++) {
                float[] a = poly[i], b = poly[(i + 1) % poly.length];
                float nx = -(b[1] - a[1]) * sign, ny = (b[0] - a[0]) * sign; // внутренняя нормаль ребра
                float num = nx * (px - a[0]) + ny * (py - a[1]);
                float den = nx * dx + ny * dy;
                if (Math.abs(den) < 1e-6F) {
                    if (num < 0) empty = true;
                } else {
                    float t = -num / den;
                    if (den > 0) t0 = Math.max(t0, t);
                    else t1 = Math.min(t1, t);
                    if (t0 > t1) empty = true;
                }
            }
            if (empty) continue;
            drawSolidLine(
                    g,
                    Math.round(px + dx * t0),
                    Math.round(py + dy * t0),
                    Math.round(px + dx * t1),
                    Math.round(py + dy * t1),
                    color);
        }
    }

    private void drawSmoothCircle(GuiGraphics g, float cx, float cy, float radius, int color) {
        if (radius <= 0) return;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        var tesselator = Tesselator.getInstance();
        var buffer = tesselator.getBuilder();
        Matrix4f matrix = g.pose().last().pose();
        float a = (color >> 24 & 0xFF) / 255f;
        float r = (color >> 16 & 0xFF) / 255f;
        float g2 = (color >> 8 & 0xFF) / 255f;
        float b = (color & 0xFF) / 255f;
        float half = WTheme.MAP_ZONE_LINE / 2F;
        float rin = Math.max(0F, radius - half), rout = radius + half;
        // у полосы треугольники идут в разном обходе — без отсечения граней половина кольца не пропадает
        RenderSystem.disableCull();
        buffer.begin(Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        int seg = Mth.clamp((int) (radius * 0.8F), 32, 256);
        for (int i = 0; i <= seg; i++) {
            float angle = i * (float) (Math.PI * 2) / seg;
            float cs = Mth.cos(angle), sn = Mth.sin(angle);
            buffer.vertex(matrix, cx + cs * rout, cy + sn * rout, 0)
                    .color(r, g2, b, a)
                    .endVertex();
            buffer.vertex(matrix, cx + cs * rin, cy + sn * rin, 0)
                    .color(r, g2, b, a)
                    .endVertex();
        }
        tesselator.end();
        RenderSystem.enableCull();
    }

    private static int fobBuildRadius() {
        return com.pigeostudios.pwp.warfare.config.WarfareConfig.HUB_BUILD_RADIUS.get();
    }

    private static int fobSpacing() {
        return com.pigeostudios.pwp.warfare.match.SmallModeRules.minHubDistance(
                ClientData.gameMode, com.pigeostudios.pwp.warfare.config.WarfareConfig.MIN_HUB_DISTANCE.get());
    }

    private void renderStructures(GuiGraphics g, double cx, double cz, double bpp) {
        Minecraft mc = Minecraft.getInstance();
        String myTeam = "NEUTRAL";
        if (mc.player.getTeam() != null) {
            String name = mc.player.getTeam().getName().toUpperCase();
            if (name.contains("BLUE")) myTeam = "BLUE";
            else if (name.contains("RED")) myTeam = "RED";
        }
        boolean isObserver = mc.player.isCreative() || mc.player.isSpectator();

        for (var hub : ClientData.clientHubs) {
            if (!hub.constructed) continue;
            if (!hub.team.equalsIgnoreCase(myTeam) && !isObserver) continue;
            float sx = (float) toScreenX(hub.pos.getX() + 0.5, cx);
            float sy = (float) toScreenZ(hub.pos.getZ() + 0.5, cz);
            g.pose().pushPose();
            g.pose().translate(0, 0, 50);
            // радиус постройки и «другой ФОБ ближе нельзя» — из тех же правил, что проверяет сервер (в малых
            // режимах расстояние между ФОБами меньше — SmallModeRules)
            drawSmoothCircle(g, sx, sy, fobBuildRadius() / (float) bpp, WTheme.MAP_FOB_BUILD_RING);
            int teamCircleColor =
                    hub.team.equalsIgnoreCase("BLUE") ? WTheme.MAP_FOB_SPACING_BLUE : WTheme.MAP_FOB_SPACING_RED;
            drawSmoothCircle(g, sx, sy, fobSpacing() / (float) bpp, teamCircleColor);
            g.pose().popPose();
            if (inMap((int) sx, (int) sy)) {
                String hubPayload = "HUB:" + hub.pos.getX() + ":" + hub.pos.getY() + ":" + hub.pos.getZ();
                boolean isSelected = selectedSpawnId.equals(hubPayload);
                ResourceLocation hubTex = isSelected ? HUB_ICON_SELECTED : HUB_ICON;
                setFilter(hubTex, true);
                g.pose().pushPose();
                g.pose().translate(sx, sy, 160);
                RenderSystem.setShaderColor(1, 1, 1, 1);
                g.blit(hubTex, -6, -6, 12, 12, 0, 0, 16, 16, 16, 16);
                g.pose().popPose();
                setFilter(hubTex, false);
                labels.block((int) sx - 6, (int) sy - 6, 12, 12);
                // стройка и патроны ФОБа (как в Squad: два запаса, логистика возит оба)
                supplyLabel(g, (int) sx, (int) sy, hub.materials, hub.ammo);
            }
        }

        for (var supply : ClientData.clientvehicleStations) {
            if (!supply.team.equalsIgnoreCase(myTeam) && !isObserver) continue;
            float sx = (float) toScreenX(supply.pos.getX() + 0.5, cx);
            float sy = (float) toScreenZ(supply.pos.getZ() + 0.5, cz);
            if (inMap((int) sx, (int) sy)) {
                setFilter(STATION_ICON, true);
                g.pose().pushPose();
                g.pose().translate(sx, sy, 155);
                RenderSystem.setShaderColor(1, 1, 1, 1);
                g.blit(STATION_ICON, -5, -5, 10, 10, 0, 0, 16, 16, 16, 16);
                g.pose().popPose();
                setFilter(STATION_ICON, false);
            }
        }

        for (var squad : ClientData.clientSquads) {
            if (squad.rallyPos == null) continue;
            if (!squad.team.equalsIgnoreCase(myTeam) && !isObserver) continue;
            float sx = (float) toScreenX(squad.rallyPos.getX() + 0.5, cx);
            float sy = (float) toScreenZ(squad.rallyPos.getZ() + 0.5, cz);
            if (inMap((int) sx, (int) sy)) {
                // спавн «RALLY» деплоя — ралли своего отряда; раньше подсвечивались ралли всех отрядов команды
                boolean mine = squad.members.contains(mc.player.getScoreboardName());
                boolean isSelected = mine && selectedSpawnId.equals("RALLY");
                ResourceLocation rallyTex = isSelected ? RALLY_ICON_SELECTED : RALLY_ICON;
                setFilter(rallyTex, true);
                g.pose().pushPose();
                g.pose().translate(sx, sy, 170);
                // своё ралли — ярко, чужих отрядов — приглушённо (номер отряда — бейджем ниже)
                RenderSystem.enableBlend();
                RenderSystem.setShaderColor(1, 1, 1, mine ? 1F : WTheme.MAP_RALLY_OTHER_ALPHA);
                g.blit(rallyTex, -5, -5, 10, 10, 0, 0, 16, 16, 16, 16);
                RenderSystem.setShaderColor(1, 1, 1, 1);
                g.pose().popPose();
                setFilter(rallyTex, false);
                labels.block((int) sx - 5, (int) sy - 5, 10, 10);
                // чьё ралли: номер отряда, как у закреплённой техники (своё — зелёный ободок)
                claimBadge(g, (int) sx, (int) sy, 5, SquadUIHelper.displayNumber(squad), mine);
            }
        }
    }

    /**
     * Что заняло место на карте в последнем кадре (значки мейна, техники, точек, подписи) — {x0, y0, x1, y1}. Экран
     * с собственными подписями поверх карты (точки спавна меню K) блокирует их у себя, чтобы не лечь на значок машины.
     */
    public List<int[]> occupied() {
        return new ArrayList<>(labels.blocked());
    }

    /** Пешие бойцы под курсором (последний кадр) — экран карты показывает «кто здесь». */
    public final List<MapPlayerInfo> hoveredPlayers = new ArrayList<>();

    private int hoverX = Integer.MIN_VALUE / 2, hoverY = Integer.MIN_VALUE / 2;

    /**
     * Экипаж машины для тултипа: бойцы её команды «в технике» не дальше 6 блоков от записи машины, по месту. Клиент не
     * знает id сущности машины в записи (только uuid), поэтому сверка по позиции; рядом стоящие машины в мейне могут
     * перепутать экипажи — у пустых машин в мейне экипажа и нет.
     */
    public static List<MapPlayerInfo> crewOf(WarfareWorldData.VehicleRecord r) {
        List<MapPlayerInfo> out = new ArrayList<>();
        if (r == null || ClientData.mapPlayers == null) return out;
        for (MapPlayerInfo info : ClientData.mapPlayers.values()) {
            if (!info.inVehicle || info.team == null || !info.team.equalsIgnoreCase(r.team)) continue;
            double dx = info.x - r.x, dz = info.z - r.z;
            if (dx * dx + dz * dz <= 36) out.add(info);
        }
        out.sort(Comparator.comparingInt(i -> i.seatIndex));
        return out;
    }

    /** Машина под курсором (последний кадр) — экран карты показывает тултип: тип и отряд-владелец. */
    public WarfareWorldData.VehicleRecord hoveredVehicle;

    /** Отряд своей команды по id (null — нет такого: машина свободна или отряд распался). */
    public static WarfareWorldData.Squad claimSquad(WarfareWorldData.VehicleRecord r) {
        if (r == null || r.claimSquad == 0) return null;
        for (var s : ClientData.clientSquads) {
            if (s.id == r.claimSquad && s.team != null && s.team.equalsIgnoreCase(r.team)) return s;
        }
        return null;
    }

    private void renderVehicles(GuiGraphics g, double cx, double cz, double bpp, int mx, int my) {
        if (ClientData.clientVehicles == null || ClientData.clientVehicles.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        String myTeam = "NEUTRAL";
        if (mc.player.getTeam() != null) {
            String name = mc.player.getTeam().getName().toUpperCase();
            if (name.contains("BLUE")) myTeam = "BLUE";
            else if (name.contains("RED")) myTeam = "RED";
        }
        boolean isObserver = mc.player.isCreative() || mc.player.isSpectator();
        float vs = WarfareUiSettings.MAP_ICON_SCALE.get();
        // 14 px: у каждого класса свой силуэт вида сверху (tools/generate_map_icons.py), при 12 px мелкие
        // машины сливались в тёмные квадратики
        int half = Math.round(7 * vs);
        List<WarfareWorldData.VehicleRecord> shown = new ArrayList<>();
        List<int[]> at = new ArrayList<>();
        for (var record : ClientData.clientVehicles) {
            if (!record.team.equalsIgnoreCase(myTeam) && !isObserver) continue;
            int sx = toScreenX(record.x, cx);
            int sy = toScreenZ(record.z, cz);
            if (!inMap(sx, sy)) continue;
            shown.add(record);
            at.add(new int[] {sx, sy});
        }
        // техника в мейне стоит вплотную — значки раздвигаются от своих точек на наименьшее расстояние (ряд остаётся
        // рядом, верхняя — сверху), большая стопка без курсора сворачивается в значок с числом (MapIconSpread,
        // pwp-logic); приближение разводит точки само
        int[] xs = new int[shown.size()], ys = new int[shown.size()];
        for (int i = 0; i < xs.length; i++) {
            xs[i] = at.get(i)[0];
            ys[i] = at.get(i)[1];
        }
        int gap = 3;
        // курсор вне карты (мини-карта HUD шлёт −1, −1; мышь над боковой панелью) свёрнутую стопку не раскрывает
        boolean pointer = isMouseOver(mx, my);
        int hx = pointer ? mx : Integer.MIN_VALUE / 4, hy = pointer ? my : Integer.MIN_VALUE / 4;
        // тесные в прошлом кадре: свернувшаяся стопка держится с запасом — колонна на пороге не мигает
        boolean[] wasCrowded = new boolean[shown.size()];
        for (int i = 0; i < wasCrowded.length; i++) wasCrowded[i] = crowdedLast.contains(shown.get(i).uuid);
        // без препятствий: машина — главное на карте, её место не уступает ни значку мейна, ни подписям, ни своей
        // стрелке. Раньше их обход отодвигал значок на 15–20 px (40–50 блоков при зуме «Разминки»): машина за спиной
        // «улетала» от подходящего игрока. Техника рисуется поверх декораций, своя стрелка и подпись MAIN — поверх
        // техники; расходятся только слипшиеся машины, а машина игрока стоит на месте — соседи расходятся вокруг неё
        var spread = com.pigeostudios.pwp.warfare.map.MapIconSpread.layout(
                xs,
                ys,
                2 * half,
                gap,
                VEHICLE_COLLAPSE_AT,
                hx,
                hy,
                List.of(),
                new int[] {mapX, mapY, mapX + mapWidth, mapY + mapHeight},
                myVehicleIndex(mc.player, shown, at, cx, cz, half),
                wasCrowded);
        crowdedLast.clear();
        for (var grp : spread.groups()) {
            if (grp.crowded()) for (int i : grp.members()) crowdedLast.add(shown.get(i).uuid);
        }
        for (var grp : spread.groups()) {
            if (grp.collapsed() || !grp.centreFree()) continue;
            // точка стоянки (машины почти в одной точке): значки разошлись вокруг неё — видно, где они на самом деле
            g.pose().pushPose();
            g.pose().translate(0, 0, 145);
            g.fill(grp.cx() - 2, grp.cy() - 2, grp.cx() + 2, grp.cy() + 2, 0xE0101418);
            g.fill(grp.cx() - 1, grp.cy() - 1, grp.cx() + 1, grp.cy() + 1, 0xFFFFFFFF);
            g.pose().popPose();
        }
        for (var p : spread.icons()) {
            var record = shown.get(p.index());
            int sx = p.x(), sy = p.y();
            boolean own = friendly(record.team, myTeam);
            ResourceLocation icon = vehicleIcon(record.type, record.category, own);
            var sq = claimSquad(record);
            // закреплена (как в Squad): кольцо вокруг силуэта — силуэт категории остаётся главным
            if (sq != null) claimRing(g, sx, sy, half, mine(sq), 148);
            // силуэт по категории с тёмным контуром — читается на любом фоне (раньше — квадрат с цветной рамкой)
            setFilter(icon, true);
            g.pose().pushPose();
            g.pose().translate(sx, sy, 150);
            if (!record.type.equals("Mine")) g.pose().mulPose(Axis.ZP.rotationDegrees(record.yaw + 180));
            g.pose().scale(vs, vs, 1F);
            RenderSystem.enableBlend();
            silhouette(g, icon, -7, -7, 14, 0, 0, 16, 16, 1F);
            g.pose().popPose();
            setFilter(icon, false);
            labels.block(sx - half - 2, sy - half - 2, 2 * half + 4, 2 * half + 4);
            // номер отряда — маленький бейдж снаружи у нижнего правого края, силуэт не перекрывает
            if (sq != null) claimBadge(g, sx, sy, half, SquadUIHelper.displayNumber(sq), mine(sq));
            if (own && record.truck) supplyLabel(g, sx, sy, record.cargoBuild, record.cargoAmmo);
            if (Math.abs(mx - sx) <= half + 2 && Math.abs(my - sy) <= half + 2) hoveredVehicle = record;
        }
        for (var grp : spread.groups()) {
            if (!grp.collapsed()) continue;
            // бейдж — у значка, которым свёрнута группа (с машиной игрока он на её точке, а не в центре)
            for (var p : spread.icons()) {
                if (p.index() == grp.members()[0]) stackBadge(g, p.x(), p.y(), half, grp.members().length);
            }
        }
    }

    /** Машины тесных групп прошлого кадра ({@code MapIconSpread.Group#crowded}) — запас сворачивания. */
    private final java.util.Set<java.util.UUID> crowdedLast = new java.util.HashSet<>();

    /** Машина, закреплённая за пешим игроком в прошлом кадре: держится, пока её значок у стрелки. */
    private java.util.UUID pinnedOnFoot;

    /**
     * Машина игрока среди показанных: та, в которой он сидит (своя стрелка тогда не рисуется — он на карте и есть этот
     * значок), иначе ближайшая, чей значок под его стрелкой (не дальше полузначка; прежняя держится до целого значка —
     * идущий вдоль ряда машин не перекладывает раскладку на каждом шаге). −1 — нет такой. Её значок не двигается при
     * разведении стопки: у себя игрок сверяет карту с тем, что видит.
     */
    private int myVehicleIndex(
            LocalPlayer self,
            List<WarfareWorldData.VehicleRecord> shown,
            List<int[]> at,
            double cx,
            double cz,
            int half) {
        if (self == null) return -1;
        int found = findMyVehicle(self, shown, at, cx, cz, half);
        pinnedOnFoot = found >= 0 && self.getVehicle() == null ? shown.get(found).uuid : null;
        return found;
    }

    private int findMyVehicle(
            LocalPlayer self,
            List<WarfareWorldData.VehicleRecord> shown,
            List<int[]> at,
            double cx,
            double cz,
            int half) {
        if (self.getVehicle() != null) {
            java.util.UUID seat = self.getVehicle().getUUID(),
                    root = self.getRootVehicle().getUUID();
            for (int i = 0; i < shown.size(); i++) {
                java.util.UUID u = shown.get(i).uuid;
                if (seat.equals(u) || root.equals(u)) return i;
            }
            return -1;
        }
        int px = toScreenX(self.getX(), cx), py = toScreenZ(self.getZ(), cz);
        if (pinnedOnFoot != null) {
            long keep = 4L * half * half;
            for (int i = 0; i < shown.size(); i++) {
                if (!pinnedOnFoot.equals(shown.get(i).uuid)) continue;
                long dx = at.get(i)[0] - px, dy = at.get(i)[1] - py;
                if (dx * dx + dy * dy <= keep) return i;
            }
        }
        int best = -1;
        long bestD = (long) half * half;
        for (int i = 0; i < at.size(); i++) {
            long dx = at.get(i)[0] - px, dy = at.get(i)[1] - py;
            long d = dx * dx + dy * dy;
            if (d <= bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    /** Больше стольких машин в одной стопке — значок с числом, наведение раскрывает. */
    private static final int VEHICLE_COLLAPSE_AT = 8;

    /** Число машин свёрнутой стопки — бейдж у верхнего правого края значка. */
    private void stackBadge(GuiGraphics g, int x, int y, int half, int count) {
        var font = Minecraft.getInstance().font;
        String n = "×" + count;
        int w = font.width(n) + 4, h = font.lineHeight + 1;
        int bx = x + half - 2, by = y - half - h + 3;
        labels.block(bx - 1, by - 1, w + 2, h + 2);
        g.pose().pushPose();
        g.pose().translate(0, 0, 162);
        g.fill(bx - 1, by - 1, bx + w + 1, by + h + 1, 0xFF000000);
        g.fill(bx, by, bx + w, by + h, 0xF0101418);
        g.drawString(font, n, bx + 2, by + 1, 0xFFFFFFFF, false);
        g.pose().popPose();
    }

    private static boolean mine(WarfareWorldData.Squad sq) {
        return sq != null && sq == SquadUIHelper.mySquad();
    }

    /** Кольцо «закреплена за отрядом» вокруг значка техники/площадки (тёмная подложка + цветной обод). */
    static void claimRing(GuiGraphics g, int x, int y, int half, boolean mine, int z) {
        float r = half + 2.5F;
        g.pose().pushPose();
        g.pose().translate(0, 0, z);
        MapDraw.arc(g, x, y, 0F, r, 0, 360, WTheme.MAP_CLAIM_BACKDROP);
        MapDraw.arc(g, x, y, r - 1.25F, r + 0.25F, 0, 360, mine ? WTheme.MAP_CLAIM_RING_MINE : WTheme.MAP_CLAIM_RING);
        g.pose().popPose();
    }

    /** Бейдж номера отряда у нижнего правого края кольца (мелкий шрифт, не перекрывает силуэт). */
    static void claimBadge(GuiGraphics g, int x, int y, int half, int num, boolean mine) {
        if (num <= 0) return;
        var font = Minecraft.getInstance().font;
        String n = String.valueOf(num);
        float sc = WTheme.MAP_CLAIM_BADGE_SCALE;
        int w = font.width(n) + 3, h = font.lineHeight + 1;
        float bx = x + half + 1, by = y + half - h * sc * 0.4F;
        g.pose().pushPose();
        g.pose().translate(bx, by, 160);
        g.pose().scale(sc, sc, 1F);
        int ring = mine ? WTheme.MAP_CLAIM_RING_MINE : WTheme.MAP_CLAIM_RING;
        g.fill(-1, -1, w + 1, h + 1, ring);
        g.fill(0, 0, w, h, 0xF0101418);
        g.drawString(font, n, 2, 1, 0xFFFFFFFF, false);
        g.pose().popPose();
    }

    /** Подпись «молоток N · патроны M» у ФОБа/грузовика (с раскладкой подписей карты). */
    private void supplyLabel(GuiGraphics g, int x, int y, int build, int ammo) {
        var font = Minecraft.getInstance().font;
        String b = String.valueOf(build), a = String.valueOf(ammo);
        int w = 9 + font.width(b) + 4 + 9 + font.width(a) + 2;
        var spot = labels.place(x, y, 6, w, 10, 2);
        if (spot == null) return;
        int lx = spot.x() + 1, ly = spot.y() + 1;
        g.pose().pushPose();
        g.pose().translate(0, 0, 165);
        UIDraw.rect(g, Rect.of(lx - 1, ly - 1, w, 10), WTheme.MAP_LABEL_BG);
        com.pigeostudios.pwp.warfare.client.gui.ui.WHud.icon(
                g, com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon.HAMMER, lx, ly, 8, WTheme.MAP_MATS_TEXT);
        UIDraw.text(g, font, Component.literal(b), lx + 9, ly, WTheme.MAP_MATS_TEXT, false);
        int ax = lx + 9 + font.width(b) + 4;
        com.pigeostudios.pwp.warfare.client.gui.ui.WHud.icon(
                g, com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon.AMMO, ax, ly, 8, WTheme.STATUS_WARN);
        UIDraw.text(g, font, Component.literal(a), ax + 9, ly, WTheme.STATUS_WARN, false);
        g.pose().popPose();
    }

    /**
     * Значок с тёмным контуром в 1 пиксель (4 смещённые чёрные копии под цветной): читается на траве и крышах без
     * квадратной подложки. {@code size} — сторона на экране, {@code uw/uh} — область текстуры, {@code tex} — её размер.
     */
    static void silhouette(
            GuiGraphics g, ResourceLocation icon, int x, int y, int size, int u, int v, int uw, int tex, float alpha) {
        if (alpha <= 0.01F) return;
        RenderSystem.enableBlend();
        RenderSystem.setShaderColor(0F, 0F, 0F, alpha * 0.85F);
        g.blit(icon, x - 1, y, size, size, u, v, uw, uw, tex, tex);
        g.blit(icon, x + 1, y, size, size, u, v, uw, uw, tex, tex);
        g.blit(icon, x, y - 1, size, size, u, v, uw, uw, tex, tex);
        g.blit(icon, x, y + 1, size, size, u, v, uw, uw, tex, tex);
        RenderSystem.setShaderColor(1F, 1F, 1F, alpha);
        g.blit(icon, x, y, size, size, u, v, uw, uw, tex, tex);
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
    }

    /** Имя фракции для подписей — из lang ({@code pwp_core.faction.<id>}), иначе id заглавными; null — нет фракции. */
    public static String factionName(String f) {
        if (f == null || f.isEmpty() || "none".equals(f)) return null;
        return Component.translatableWithFallback("pwp_core.faction." + f.toLowerCase(), f.toUpperCase())
                .getString();
    }

    /** Своя техника — синий значок (как в Squad), чужая (видит только наблюдатель) — красный; без команды синие — «свои». */
    static boolean friendly(String team, String myTeam) {
        if ("NEUTRAL".equals(myTeam)) return "BLUE".equalsIgnoreCase(team);
        return team != null && team.equalsIgnoreCase(myTeam);
    }

    private static final Map<String, ResourceLocation> CATEGORY_ICONS = new HashMap<>();

    /** Значок машины на карте: по категории пула (ПВО, БМП, танк… как в Squad), иначе по маркеру (тип). */
    public static ResourceLocation vehicleIcon(String type, String category, boolean friendly) {
        String icon = com.pigeostudios.pwp.warfare.vehicles.VehicleCategory.icon(category, friendly);
        if (icon == null) {
            icon = com.pigeostudios.pwp.warfare.vehicles.VehicleCategory.icon(
                    com.pigeostudios.pwp.warfare.vehicles.VehicleCategory.ofLegacyType(type), friendly);
        }
        return CATEGORY_ICONS.computeIfAbsent(
                icon, k -> new ResourceLocation("pwpwarfare", "textures/gui/map_icons/" + k + ".png"));
    }

    /**
     * Площадки своей техники (этап 16b, как в Squad): где машины нет — тусклый значок и таймер выезда, «занято», если
     * время вышло, а площадку загородили. Наблюдателю — обе команды (сервер шлёт врагу только свои площадки).
     */
    /** Площадка своей команды под курсором (последний кадр) — ПКМ резервирует слот за отрядом. */
    public WarfareWorldData.SpawnerInfo hoveredPad;

    private void renderVehiclePads(GuiGraphics g, double cx, double cz, double bpp, int mx, int my) {
        hoveredPad = null;
        if (ClientData.clientSpawners == null || ClientData.clientSpawners.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        String myTeam = "NEUTRAL";
        if (mc.player.getTeam() != null) {
            String name = mc.player.getTeam().getName().toUpperCase();
            if (name.contains("BLUE")) myTeam = "BLUE";
            else if (name.contains("RED")) myTeam = "RED";
        }
        boolean isObserver = mc.player.isCreative() || mc.player.isSpectator();
        long now = mc.level != null ? mc.level.getGameTime() : 0L;
        int half = WTheme.MAP_PAD_ICON / 2;
        record PadLabel(int x, int y, Component text, boolean blocked) {}
        List<PadLabel> pending = new ArrayList<>();
        for (var s : ClientData.clientSpawners) {
            if (s.isAlive || s.pos == null) continue;
            if (!s.team.equalsIgnoreCase(myTeam) && !isObserver) continue;
            long secs = com.pigeostudios.pwp.warfare.vehicles.PadTimer.secondsLeft(s.targetSpawnTick, now);
            Component text;
            if (s.blocked) text = Component.translatable("gui.pwpwarfare.map.vehicle.pad_blocked");
            else if (secs > 0) text = Component.literal(com.pigeostudios.pwp.warfare.vehicles.PadTimer.format(secs));
            else if (s.reservedSquad != 0) text = null; // резерв виден и без таймера
            else continue; // таймер не идёт (до ожидания) или выезд вот-вот
            int sx = toScreenX(s.pos.getX() + 0.5, cx);
            int sy = toScreenZ(s.pos.getZ() + 0.5, cz);
            if (!inMap(sx, sy)) continue;
            ResourceLocation icon = vehicleIcon(s.type, s.category, friendly(s.team, myTeam));
            setFilter(icon, true);
            g.pose().pushPose();
            g.pose().translate(0, 0, 140);
            UIDraw.blitTinted(
                    g,
                    WTheme.MAP_PAD_TINT,
                    () -> g.blit(icon, sx - half, sy - half, 2 * half, 2 * half, 0, 0, 16, 16, 16, 16));
            g.pose().popPose();
            setFilter(icon, false);
            labels.block(sx - half, sy - half, 2 * half, 2 * half);
            if (s.reservedSquad != 0) {
                // слот зарезервирован за отрядом — кольцо и бейдж, как у закреплённой машины
                int num = SquadUIHelper.displayNumber(s.reservedSquad, s.team);
                var own = SquadUIHelper.mySquad();
                boolean mineSq = own != null && own.id == s.reservedSquad && own.team.equalsIgnoreCase(s.team);
                claimRing(g, sx, sy, half, mineSq, 138);
                claimBadge(g, sx, sy, half, num, mineSq);
            }
            if (s.team.equalsIgnoreCase(myTeam) && Math.abs(mx - sx) <= half && Math.abs(my - sy) <= half)
                hoveredPad = s;
            if (text != null) pending.add(new PadLabel(sx, sy, text, s.blocked));
        }
        // подписи — вторым проходом, когда заблокированы значки всех площадок
        var lf = mc.font;
        for (PadLabel p : pending) {
            var spot = labels.place(p.x(), p.y(), half, MapDraw.labelWidth(lf, p.text()), MapDraw.labelHeight(lf), 1);
            if (spot == null) continue;
            g.pose().pushPose();
            g.pose().translate(0, 0, 145);
            MapDraw.labelAt(
                    g, lf, p.text(), spot.x(), spot.y(), p.blocked() ? WTheme.STATUS_WARN : WTheme.MAP_LABEL_TEXT);
            g.pose().popPose();
        }
    }

    private void renderAllPlayers(GuiGraphics g, LocalPlayer self, double cx, double cz, double bpp) {
        Minecraft mc = Minecraft.getInstance();
        String myName = self.getScoreboardName();
        int myInternalSquadId = -1;
        String myTeamForNums = getPlayerTeamStrict();
        // номер отряда игроку — только SquadUIHelper.displayNumber (как в списке отрядов)
        Map<Integer, Integer> idToDisplayNum = new HashMap<>();
        for (var s : ClientData.clientSquads) {
            if (s.team == null || !s.team.equalsIgnoreCase(myTeamForNums)) continue;
            idToDisplayNum.put(s.id, SquadUIHelper.displayNumber(s));
            if (s.members.contains(myName)) myInternalSquadId = s.id;
        }
        boolean isShowNicksHeld = isShowNicknamesHeld();
        long currentTime = mc.level.getGameTime();
        boolean amIMedic = "Medic".equalsIgnoreCase(ClientData.myCurrentKit);
        Map<Integer, List<MapPlayerInfo>> vehicleGroups = new HashMap<>();
        for (MapPlayerInfo info : ClientData.mapPlayers.values()) {
            if (info.inVehicle) {
                vehicleGroups
                        .computeIfAbsent(info.vehicleId, k -> new ArrayList<>())
                        .add(info);
                continue;
            }
            int sx = toScreenX(info.x, cx);
            int sy = toScreenZ(info.z, cz);
            if (!inMap(sx, sy)) continue;
            var f = PWPTheme.Fonts.display();
            // «кто здесь»: свои (и всё — наблюдателю) под курсором; обезличенный враг разведки — без ника, мимо
            int hr = Math.round(5 * WarfareUiSettings.MAP_ICON_SCALE.get());
            boolean visibleName = myTeamForNums == null
                    || info.team == null
                    || info.team.equalsIgnoreCase(myTeamForNums)
                    || self.isCreative()
                    || self.isSpectator();
            if (visibleName && Math.abs(hoverX - sx) <= hr && Math.abs(hoverY - sy) <= hr) hoveredPlayers.add(info);
            // враг, раскрытый разведкой командира (этап 15): красная точка, без ника и номера отряда
            if (myTeamForNums != null
                    && info.team != null
                    && !info.team.equalsIgnoreCase(myTeamForNums)
                    && !self.isCreative()
                    && !self.isSpectator()) {
                // при формах (режим дальтоника) враг — ромб, свои — круги
                tint(WTheme.MAP_DOT_ENEMY);
                pushIconScale(g, sx, sy);
                g.blit(
                        com.pwp.coreclient.gui.theme.TeamColors.shapes() ? ICON_DIAMOND : ICON_CIRCLE,
                        sx - 3,
                        sy - 3,
                        6,
                        6,
                        0,
                        0,
                        16,
                        16,
                        16,
                        16);
                g.pose().popPose();
                RenderSystem.setShaderColor(1, 1, 1, 1);
                continue;
            }
            if (isShowNicksHeld && !info.name.equals(myName) && !info.isDowned) {
                int nickColor = info.squadId != -1 && info.squadId == myInternalSquadId ? WTheme.MAP_NICK_SQUAD : -1;
                drawNick(g, f, info.name, sx, sy, nickColor);
            }
            if (info.name.equals(myName)) continue;
            if (info.isDowned) {
                if (amIMedic || currentTime - info.lastShoutTime < 60) {
                    RenderSystem.setShaderColor(1, 1, 1, 1);
                    pushIconScale(g, sx, sy);
                    g.blit(ICON_PLUS, sx - 4, sy - 4, 8, 8, 0, 0, 16, 16, 16, 16);
                    g.pose().popPose();
                }
            } else {
                tint(
                        info.squadId != -1 && info.squadId == myInternalSquadId
                                ? WTheme.MAP_DOT_SQUAD
                                : WTheme.MAP_DOT_FRIENDLY);
                pushIconScale(g, sx, sy);
                g.blit(ICON_CIRCLE, sx - 3, sy - 3, 6, 6, 0, 0, 16, 16, 16, 16);
                g.pose().popPose();
                RenderSystem.setShaderColor(1, 1, 1, 1);
            }
            Integer displayNum = idToDisplayNum.get(info.squadId);
            if (!info.isDowned && info.isLeader && info.squadId != -1 && displayNum != null) {
                String numStr = String.valueOf(displayNum);
                int textColor = info.squadId == myInternalSquadId ? WTheme.MAP_NICK_SQUAD : WTheme.MAP_SQUAD_NUM;
                g.pose().pushPose();
                g.pose().translate(sx, sy, 350);
                float ns = 0.5F * WarfareUiSettings.MAP_ICON_SCALE.get();
                g.pose().scale(ns, ns, 1);
                int tw = f.width(numStr);
                drawSquadNumber(g, f, numStr, -(tw / 2), -4, textColor);
                g.pose().popPose();
            }
        }

        if (isShowNicksHeld) {
            for (var group : vehicleGroups.values()) {
                if (group.isEmpty()) continue;
                group.sort(Comparator.comparingInt(p -> p.seatIndex));
                var driver = group.get(0);
                int sx = toScreenX(driver.x, cx);
                int sy = toScreenZ(driver.z, cz);
                if (!inMap(sx, sy)) continue;
                // экипаж — одной подписью «водитель +N», чтобы столбик ников не закрывал карту
                int nickColor = -1;
                for (var pInfo : group) {
                    if (pInfo.squadId != -1 && pInfo.squadId == myInternalSquadId) nickColor = WTheme.MAP_NICK_SQUAD;
                }
                String crew = driver.name + (group.size() > 1 ? " +" + (group.size() - 1) : "");
                drawNick(g, PWPTheme.Fonts.display(), crew, sx, sy, nickColor);
            }
        }

        renderSelf(g, self, cx, cz, bpp, myInternalSquadId);
    }

    private void renderSelf(GuiGraphics g, LocalPlayer self, double cx, double cz, double bpp, int mySquadId) {
        boolean inVehicle = self.getVehicle() != null;
        int mySx = toScreenX(self.getX(), cx);
        int mySy = toScreenZ(self.getZ(), cz);
        if (!inMap(mySx, mySy) || inVehicle) return;
        g.pose().pushPose();
        g.pose().translate(mySx, mySy, 300);
        g.pose().mulPose(Axis.ZP.rotationDegrees(self.getYRot() + 180));
        float selfScale = WarfareUiSettings.MAP_ICON_SCALE.get();
        g.pose().scale(selfScale, selfScale, 1F);
        // своя стрелка — синяя, как остальные «свои» (текстура _g уже в цвете команды, без перекраски)
        RenderSystem.setShaderColor(1, 1, 1, 1);
        g.blit(ICON_SELF, -5, -5, 10, 10, 0, 0, 16, 16, 16, 16);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        g.pose().popPose();
        if (isShowNicknamesHeld()) {
            int myColor = mySquadId != -1 ? WTheme.MAP_NICK_SQUAD : WTheme.MAP_NICK_SELF;
            drawNick(g, PWPTheme.Fonts.display(), self.getScoreboardName(), mySx, mySy, myColor);
        }
    }

    /** Ник у иконки игрока, место — через {@link #labels} (над иконкой, иначе сбоку/снизу; нет места — нет). */
    private static final float NICK_SCALE = 0.6F;

    private void drawNick(GuiGraphics g, net.minecraft.client.gui.Font f, String name, int sx, int sy, int color) {
        int w = Math.max(1, Math.round(f.width(name) * NICK_SCALE));
        int h = Math.max(1, Math.round(f.lineHeight * NICK_SCALE));
        var spot = labels.place(sx, sy, 3, w, h, 1, com.pigeostudios.pwp.warfare.map.LabelPlacer.ABOVE_FIRST);
        if (spot == null) return;
        g.pose().pushPose();
        g.pose().translate(spot.x(), spot.y(), 450);
        g.pose().scale(NICK_SCALE, NICK_SCALE, 1);
        g.drawString(f, Component.literal(name), 0, 0, color, true);
        g.pose().popPose();
    }

    private void renderSquadMarkerLogic(GuiGraphics g, double cx, double cz, double bpp) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        String myName = mc.player.getScoreboardName();
        WarfareWorldData.Squad mySquad = null;
        for (var s : ClientData.clientSquads) {
            if (s.members.contains(myName)) {
                mySquad = s;
                break;
            }
        }
        if (mySquad == null) return;
        if (mySquad.marker != null && mySquad.marker.type != 6)
            drawMapMarkerAndLine(
                    g,
                    cx,
                    cz,
                    bpp,
                    mySquad.marker,
                    getSquadMarkerIcon(mySquad.marker.type),
                    getSquadMarkerColor(mySquad.marker.type),
                    mySquad.marker.type != 0);
        if (mySquad.bravoMarker != null && mySquad.bravoMarker.type != 6)
            drawMapMarkerAndLine(
                    g,
                    cx,
                    cz,
                    bpp,
                    mySquad.bravoMarker,
                    getBravoMarkerIcon(mySquad.bravoMarker.type),
                    WTheme.ORDER_BRAVO,
                    mySquad.bravoMarker.type != 0);
        if (mySquad.charlieMarker != null && mySquad.charlieMarker.type != 6)
            drawMapMarkerAndLine(
                    g,
                    cx,
                    cz,
                    bpp,
                    mySquad.charlieMarker,
                    getCharlieMarkerIcon(mySquad.charlieMarker.type),
                    WTheme.ORDER_CHARLIE,
                    mySquad.charlieMarker.type != 0);
        // командир, как в Squad, видит приказы всех отрядов своей команды (без линии к себе, с номером отряда);
        // лидеры и бойцы — только свой отряд
        int cmdId = "RED".equalsIgnoreCase(mySquad.team) ? ClientData.redCMDId : ClientData.blueCMDId;
        if (cmdId == -1 || mySquad.id != cmdId || !myName.equals(mySquad.leader)) return;
        var font = Minecraft.getInstance().font;
        for (var s : ClientData.clientSquads) {
            if (s == mySquad || s.marker == null || s.marker.type == 6) continue;
            if (s.team == null || !s.team.equalsIgnoreCase(mySquad.team)) continue;
            drawMapMarkerAndLine(
                    g,
                    cx,
                    cz,
                    bpp,
                    s.marker,
                    getSquadMarkerIcon(s.marker.type),
                    getSquadMarkerColor(s.marker.type),
                    false);
            int sx = toScreenX(s.marker.x, cx), sy = toScreenZ(s.marker.z, cz);
            if (!inMap(sx, sy)) continue;
            String n = String.valueOf(SquadUIHelper.displayNumber(s));
            // номер отряда у приказа — через раскладку подписей (не на номер точки и не на чужую подпись)
            var spot = labels.place(sx, sy, 6, font.width(n) + 1, font.lineHeight, 1, ORDER_NUMBER_SIDES);
            if (spot == null) continue;
            g.pose().pushPose();
            g.pose().translate(0, 0, 600);
            g.drawString(font, n, spot.x(), spot.y(), 0xFFFFFFFF, true);
            g.pose().popPose();
        }
    }

    /** Номер отряда у приказа — справа сверху, как раньше; занято — по кругу. */
    private static final com.pigeostudios.pwp.warfare.map.LabelPlacer.Side[] ORDER_NUMBER_SIDES = {
        com.pigeostudios.pwp.warfare.map.LabelPlacer.Side.RIGHT,
        com.pigeostudios.pwp.warfare.map.LabelPlacer.Side.ABOVE,
        com.pigeostudios.pwp.warfare.map.LabelPlacer.Side.LEFT,
        com.pigeostudios.pwp.warfare.map.LabelPlacer.Side.BELOW
    };

    private void drawMapMarkerAndLine(
            GuiGraphics g,
            double cx,
            double cz,
            double bpp,
            WarfareWorldData.SquadMarker m,
            ResourceLocation icon,
            int color,
            boolean withDash) {
        Minecraft mc = Minecraft.getInstance();
        int mx = toScreenX(m.x, cx);
        int my = toScreenZ(m.z, cz);
        int px = toScreenX(mc.player.getX(), cx);
        int py = toScreenZ(mc.player.getZ(), cz);
        if (withDash) drawDashedLine(g, px, py, mx, my, color);
        if (inMap(mx, my)) {
            RenderSystem.enableBlend();
            RenderSystem.setShaderColor(1, 1, 1, markerAlpha(1F));
            pushIconScale(g, mx, my);
            g.blit(icon, mx - 6, my - 6, 0, 0, 12, 12, 12, 12);
            g.pose().popPose();
            RenderSystem.setShaderColor(1, 1, 1, 1);
            double distance = Math.sqrt(mc.player.distanceToSqr(m.x, mc.player.getY(), m.z));
            // единица — из lang («м»/«m»), как шкала карты
            String distText = scaleLabel((int) distance).getString();
            // дальномер приказа — через раскладку подписей: раньше висел ровно под значком и ложился на номер
            // точки захвата, если приказ стоял на точке (боковая карта, стенд 03.12)
            var df = PWPTheme.Fonts.display();
            int w = Math.round(df.width(distText) * 0.8F) + 2, h = Math.round(df.lineHeight * 0.8F) + 1;
            labels.block(mx - 6, my - 6, 12, 12);
            // приказ на точке захвата: у значка всё занято кольцом и подписью точки — дальномер не выкидывается,
            // а встаёт дальше (до четырёх строк от значка): ради него приказ и ставят
            var spot = labels.placeNear(
                    mx, my, 6, w, h, 1, com.pigeostudios.pwp.warfare.map.LabelPlacer.DEFAULT_ORDER, 6 + 4 * h);
            if (spot != null) {
                g.pose().pushPose();
                g.pose().translate(spot.x() + 1, spot.y() + 1, 600);
                g.pose().scale(0.8F, 0.8F, 1);
                g.drawString(df, distText, 0, 0, color, true);
                g.pose().popPose();
            }
        }
    }

    private void drawDashedLine(GuiGraphics g, int x1, int y1, int x2, int y2, int color) {
        int dx = x2 - x1;
        int dy = y2 - y1;
        double len = Math.sqrt(dx * dx + dy * dy);
        if (len < 5) return;
        for (int i = 0; i < len; i += 4) {
            double t = i / len;
            int lx = (int) (x1 + dx * t);
            int ly = (int) (y1 + dy * t);
            if (inMap(lx, ly)) g.fill(lx, ly, lx + 2, ly + 2, color);
        }
    }

    private int getSquadMarkerColor(int type) {
        return switch (type) {
            case 1 -> WTheme.ORDER_ATTACK;
            case 2 -> WTheme.ORDER_DEFEND;
            case 3 -> WTheme.ORDER_BUILD;
            default -> WTheme.ORDER_MOVE;
        };
    }

    private ResourceLocation getSquadMarkerIcon(int type) {
        return switch (type) {
            case 1 -> MARKER_ATTACK;
            case 2 -> MARKER_DEFEND;
            case 3 -> MARKER_BUILD;
            default -> MARKER_MOVE;
        };
    }

    private ResourceLocation getBravoMarkerIcon(int type) {
        String pre =
                switch (type) {
                    case 1 -> "marker_attack_bravo";
                    case 2 -> "marker_defend_bravo";
                    case 3 -> "marker_build_bravo";
                    default -> "marker_move_bravo";
                };
        return com.pigeostudios.pwp.warfare.client.Tex.of("textures/gui/map_icons/" + pre + ".png");
    }

    private ResourceLocation getCharlieMarkerIcon(int type) {
        String pre =
                switch (type) {
                    case 1 -> "marker_attack_charlie";
                    case 2 -> "marker_defend_charlie";
                    case 3 -> "marker_build_charlie";
                    default -> "marker_move_charlie";
                };
        return com.pigeostudios.pwp.warfare.client.Tex.of("textures/gui/map_icons/" + pre + ".png");
    }

    private void renderTacticalMarkers(GuiGraphics g, double cx, double cz, double bpp) {
        Minecraft mc = Minecraft.getInstance();
        String myTeam = getPlayerTeamStrict();
        long currentTime = mc.level.getGameTime();
        for (var m : ClientData.activeMarkers) {
            if (!m.team.equalsIgnoreCase(myTeam)) continue;
            long timeLeft = m.expiryTick - currentTime;
            if (timeLeft <= 0) continue;
            float alpha = Mth.clamp((float) timeLeft / 3600f, 0, 1);
            int sx = toScreenX(m.pos.getX(), cx);
            int sy = toScreenZ(m.pos.getZ(), cz);
            if (!inMap(sx, sy)) continue;
            ResourceLocation icon = getMarkerIcon(m.type);
            setFilter(icon, true);
            g.pose().pushPose();
            g.pose().translate(sx, sy, 120);
            float ts = WarfareUiSettings.MAP_ICON_SCALE.get();
            g.pose().scale(ts, ts, 1F);
            RenderSystem.enableBlend();
            RenderSystem.setShaderColor(1, 1, 1, markerAlpha(alpha));
            g.blit(icon, -8, -8, 16, 16, 0, 0, 32, 32, 32, 32);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            g.pose().popPose();
            setFilter(icon, false);
        }
    }

    private ResourceLocation getMarkerIcon(String type) {
        String path = type.toLowerCase().replace("enemy ", "").replace(" ", "_");
        return com.pigeostudios.pwp.warfare.client.Tex.of("textures/gui/map_icons/" + path + "_marker.png");
    }

    private void renderSquadRhombusMarkers(GuiGraphics g, double cx, double cz, double bpp) {
        Minecraft mc = Minecraft.getInstance();
        long time = mc.level.getGameTime();
        String myName = mc.player.getScoreboardName();
        String myTeam = getPlayerTeamStrict();
        boolean amISquadLeader = isSquadLeaderOrFTL(mc.player);
        var rhombusTex = com.pigeostudios.pwp.warfare.client.Tex.of("textures/gui/map_icons/squad_rhombus.png");
        var f = Minecraft.getInstance().font;
        for (var squad : ClientData.clientSquads) {
            if (!squad.team.equalsIgnoreCase(myTeam)) continue;
            boolean canSee = squad.members.contains(myName) || amISquadLeader;
            if (!canSee) continue;
            for (var rm : squad.rhombusMarkers) {
                long timeLeft = rm.expiryTick - time;
                if (timeLeft <= 0) continue;
                float alpha = Mth.clamp((float) timeLeft / 3600f, 0.1f, 1);
                int mx = toScreenX(rm.x, cx);
                int my = toScreenZ(rm.z, cz);
                if (!inMap(mx, my)) continue;
                RenderSystem.enableBlend();
                RenderSystem.setShaderColor(1, 1, 1, markerAlpha(alpha));
                pushIconScale(g, mx, my);
                g.blit(rhombusTex, mx - 8, my - 8, 0, 0, 16, 16, 16, 16);
                g.pose().popPose();
                // номер отряда — по общему правилу (SquadUIHelper), шрифтом в полный размер: при 0.5 выходило ~4 px
                g.pose().pushPose();
                g.pose().translate(mx, my, 500);
                String numStr = String.valueOf(SquadUIHelper.displayNumber(squad));
                int whiteWithAlpha = Math.max(4, (int) (alpha * 255)) << 24 | 0xFFFFFF;
                drawSquadNumber(g, f, numStr, -(f.width(numStr) / 2), -f.lineHeight / 2 + 1, whiteWithAlpha);
                g.pose().popPose();
            }
        }
        RenderSystem.setShaderColor(1, 1, 1, 1);
    }

    private void renderSquadPings(GuiGraphics g, double cx, double cz, double bpp) {
        Minecraft mc = Minecraft.getInstance();
        String myName = mc.player.getScoreboardName();
        WarfareWorldData.Squad mySquad = null;
        for (var s : ClientData.clientSquads) {
            if (s.members.contains(myName)) {
                mySquad = s;
                break;
            }
        }
        if (mySquad == null) return;
        long time = mc.level.getGameTime();
        boolean isSL = mySquad.leader.equals(myName);
        boolean isBravo = mySquad.bravoMembers.contains(myName) || mySquad.bravoLeader.equals(myName);
        boolean isCharlie = mySquad.charlieMembers.contains(myName) || mySquad.charlieLeader.equals(myName);
        if (mySquad.pingPos != null && time < mySquad.pingExpiry)
            drawPingOnMap(
                    g,
                    mySquad.pingPos,
                    com.pigeostudios.pwp.warfare.client.Tex.of("textures/gui/map_icons/ping_eye.png"),
                    cx,
                    cz,
                    bpp);
        if (mySquad.bravoPingPos != null && time < mySquad.bravoPingExpiry && (isSL || isBravo))
            drawPingOnMap(
                    g,
                    mySquad.bravoPingPos,
                    com.pigeostudios.pwp.warfare.client.Tex.of("textures/gui/map_icons/ping_eye_bravo.png"),
                    cx,
                    cz,
                    bpp);
        if (mySquad.charliePingPos != null && time < mySquad.charliePingExpiry && (isSL || isCharlie))
            drawPingOnMap(
                    g,
                    mySquad.charliePingPos,
                    com.pigeostudios.pwp.warfare.client.Tex.of("textures/gui/map_icons/ping_eye_charlie.png"),
                    cx,
                    cz,
                    bpp);
    }

    private void drawPingOnMap(GuiGraphics g, BlockPos pos, ResourceLocation icon, double cx, double cz, double bpp) {
        int px = toScreenX(pos.getX() + 0.5, cx);
        int py = toScreenZ(pos.getZ() + 0.5, cz);
        if (inMap(px, py)) {
            RenderSystem.enableBlend();
            RenderSystem.setShaderColor(1, 1, 1, markerAlpha(1F));
            pushIconScale(g, px, py);
            g.blit(icon, px - 6, py - 6, 0, 0, 12, 12, 12, 12);
            g.pose().popPose();
            RenderSystem.setShaderColor(1, 1, 1, 1);
        }
    }

    private String getPlayerTeamStrict() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.getTeam() != null) {
            String name = mc.player.getTeam().getName().toUpperCase();
            if (name.contains("BLUE")) return "BLUE";
            return name.contains("RED") ? "RED" : name;
        }
        return "NEUTRAL";
    }

    private boolean isSquadLeaderOrFTL(LocalPlayer player) {
        if (player == null) return false;
        String pName = player.getScoreboardName();
        for (var s : ClientData.clientSquads) {
            if (s.leader.equals(pName) || s.bravoLeader.equals(pName) || s.charlieLeader.equals(pName)) return true;
        }
        return false;
    }

    private void drawSquadNumber(GuiGraphics g, Font font, String text, int x, int y, int color) {
        g.drawString(font, text, x - 1, y, -16777216, false);
        g.drawString(font, text, x + 1, y, -16777216, false);
        g.drawString(font, text, x, y - 1, -16777216, false);
        g.drawString(font, text, x, y + 1, -16777216, false);
        g.drawString(font, text, x, y, color, false);
    }

    /** Масштаб иконки вокруг её центра (настройка «Размер иконок»); парный popPose обязателен. */
    private static void pushIconScale(GuiGraphics g, float cx, float cy) {
        float s = WarfareUiSettings.MAP_ICON_SCALE.get();
        g.pose().pushPose();
        g.pose().translate(cx, cy, 0);
        g.pose().scale(s, s, 1F);
        g.pose().translate(-cx, -cy, 0);
    }

    /** Прозрачность меток/маркеров (настройка «Прозрачность меток»). */
    private static float markerAlpha(float a) {
        return a * WarfareUiSettings.MAP_MARKER_OPACITY.get();
    }

    private boolean isShowNicknamesHeld() {
        // настройка «Подписи имён»: всегда / никогда / по клавише (как было)
        switch (WarfareUiSettings.MAP_NAMES.get()) {
            case ALWAYS:
                return true;
            case NEVER:
                return false;
            default:
                break;
        }
        Minecraft mc = Minecraft.getInstance();
        long window = mc.getWindow().getWindow();
        Key nickKey = ModKeyBindings.SHOW_NICKNAMES_KEY.getKey();
        return nickKey.getType() == Type.MOUSE
                ? GLFW.glfwGetMouseButton(window, nickKey.getValue()) == 1
                : InputConstants.isKeyDown(window, nickKey.getValue());
    }

    public MapMarker hitMarker(int mx, int my, double cx, double cz) {
        for (var m : com.pigeostudios.pwp.warfare.client.MarkerClientCache.getAll()) {
            int px = toScreenX(m.pos.getX() + 0.5, cx), py = toScreenZ(m.pos.getZ() + 0.5, cz);
            if (Math.abs(mx - px) < 12 && Math.abs(my - py) < 12) return m;
        }
        return null;
    }

    private void drawMarkers(GuiGraphics g, double cx, double cz) {
        var f = Minecraft.getInstance().font;
        long now = Minecraft.getInstance().level != null
                ? Minecraft.getInstance().level.getGameTime()
                : 0;
        for (var m : com.pigeostudios.pwp.warfare.client.MarkerClientCache.getAll()) {
            int px = toScreenX(m.pos.getX() + 0.5, cx), py = toScreenZ(m.pos.getZ() + 0.5, cz);
            if (!inMap(px, py)) continue;
            // срок жизни — как на сервере (MarkerManager); информационные метки видны только на карте
            float alpha = m.getAlpha(now);
            if (alpha <= 0F) continue;
            // враг — красный значок с тёмным контуром, как свои (раньше — красная рамка-квадрат вокруг)
            RenderSystem.enableBlend();
            pushIconScale(g, px, py);
            ResourceLocation mi = icon(m.iconType, m.team);
            silhouette(g, mi, px - 10, py - 10, 20, 0, 0, 20, 20, markerAlpha(alpha * 0.9F));
            g.pose().popPose();
            RenderSystem.setShaderColor(1, 1, 1, 1);
            if (("hat".equals(m.iconType) || "rally".equals(m.iconType)) && "squad".equals(m.team)) {
                var p = Minecraft.getInstance().player;
                double dist = Math.sqrt(p.distanceToSqr(m.pos.getX() + 0.5, p.getY(), m.pos.getZ() + 0.5));
                String d = distStr(dist);
                int tw = f.width(d);
                // через раскладку подписей — не на номер точки и не на соседние подписи
                labels.block(px - 10, py - 10, 20, 20);
                var spot = labels.placeNear(
                        px, py, 10, tw + 5, 11, 1, com.pigeostudios.pwp.warfare.map.LabelPlacer.DEFAULT_ORDER, 10 + 44);
                if (spot != null) {
                    g.fill(spot.x(), spot.y(), spot.x() + tw + 5, spot.y() + 11, (int) (0xAA * alpha) << 24);
                    g.drawString(f, d, spot.x() + 2, spot.y() + 2, (int) (0xFF * alpha) << 24 | 0xFFFFFF, false);
                }
            }
        }
        RenderSystem.setShaderColor(1, 1, 1, 1);
    }

    static final float PATH_MIN_LENGTH = 50.0F;
    static final float PATH_MAX_LENGTH = 1500.0F;

    public float pathAnimProgress = 1.0F;
    public float pathFadeAlpha = 1.0F;
    private long animStart = -1;

    public void startPathAnim() {
        animStart = System.currentTimeMillis();
        pathAnimProgress = 0;
    }

    public void tickAnim() {
        if (animStart < 0) return;
        pathAnimProgress = Math.min(1, (System.currentTimeMillis() - animStart) / 1000.0F);
        if (pathAnimProgress >= 1) animStart = -1;
    }

    private float pathFadeFor(List<PathPoint> pts) {
        if (pts == null || pts.isEmpty()) return 1.0f;
        long now = Minecraft.getInstance().level != null
                ? Minecraft.getInstance().level.getGameTime()
                : 0;
        int key = System.identityHashCode(pts);
        Long created = com.pigeostudios.pwp.warfare.client.PathCache.pathCreatedAt.get(key);
        if (created == null) {
            // Check if this is a server path with createdAt in ServerPath record
            for (var ep : com.pigeostudios.pwp.warfare.client.PathCache.serverPaths.entrySet()) {
                if (ep.getValue().points() == pts) {
                    created = ep.getValue().createdAt();
                    break;
                }
            }
        }
        if (created == null || created <= 0) return 1.0f;
        return com.pigeostudios.pwp.warfare.map.PathLife.alpha(now - created);
    }

    /** Прозрачность путей (настройка «Прозрачность путей»); вне drawPath — 1 (превью). */
    private float pathOpacity = 1F;

    private void drawPath(GuiGraphics g, double cx, double cz) {
        pathOpacity = WarfareUiSettings.MAP_PATH_OPACITY.get();
        // истёкшие маршруты сервера — убрать из кэша (раньше копились до конца матча)
        long nowTick = Minecraft.getInstance().level != null
                ? Minecraft.getInstance().level.getGameTime()
                : 0L;
        com.pigeostudios.pwp.warfare.client.PathCache.serverPaths
                .values()
                .removeIf(sp -> com.pigeostudios.pwp.warfare.map.PathLife.expired(sp.createdAt(), nowTick));
        pathFadeAlpha = 1.0f;
        drawGroup(g, cx, cz, pathGroups(), WTheme.MAP_LINE_SQUAD);
        drawGroup(g, cx, cz, pathGroupsRed(), WTheme.MAP_LINE_ENEMY);
        drawGroup(g, cx, cz, pathGroupsYellow(), WTheme.MAP_LINE_TEAM);
        drawSquadPaths(g, cx, cz);
        // маршруты с сервера: без анимации, гаснут по времени (PathLife)
        float savedAnim = pathAnimProgress;
        pathAnimProgress = 1.0F;
        for (var entry : com.pigeostudios.pwp.warfare.client.PathCache.serverPaths.entrySet()) {
            var sp = entry.getValue();
            if ("cmd_squads".equals(sp.type())) {
                // Temporarily add to squad paths map for rendering
                var saved = pathGroupsSquad().put(sp.squadNum(), sp.points());
                drawSquadPaths(g, cx, cz);
                if (saved != null) pathGroupsSquad().put(sp.squadNum(), saved);
                else pathGroupsSquad().remove(sp.squadNum());
            } else {
                int c = "squad".equals(sp.type())
                        ? WTheme.MAP_LINE_SQUAD
                        : "enemy".equals(sp.type()) ? WTheme.MAP_LINE_ENEMY : WTheme.MAP_LINE_TEAM;
                drawGroup(g, cx, cz, List.of(sp.points()), c);
            }
        }
        pathAnimProgress = savedAnim;
        pathOpacity = 1F;
    }

    private void drawSquadPaths(GuiGraphics g, double cx, double cz) {
        var font = Minecraft.getInstance().font;
        for (var entry : pathGroupsSquad().entrySet()) {
            int pathKey = entry.getKey();
            int squadNum = com.pigeostudios.pwp.warfare.client.PathCache.squadNumForPath.getOrDefault(pathKey, pathKey);
            var pts = entry.getValue();
            if (pts.size() < 2) continue;
            pathFadeAlpha = pathFadeFor(pts);
            if (pathFadeAlpha <= 0.001f) continue;

            int col = WTheme.MAP_LINE_TEAM;
            int lineCol = (col & 0x00FFFFFF) | 0xE6000000;
            float r = ((col >> 16) & 0xFF) / 255.0F;
            float gr = ((col >> 8) & 0xFF) / 255.0F;
            float b = (col & 0xFF) / 255.0F;

            int n = pts.size();
            double[] segX = new double[n], segY = new double[n];
            double[] segStarts = new double[n - 1];
            double totalLen = 0;
            for (int i = 0; i < n; i++) {
                segX[i] = toScreenX(pts.get(i).x, cx);
                segY[i] = toScreenZ(pts.get(i).z, cz);
                if (i > 0) {
                    segStarts[i - 1] = totalLen;
                    totalLen += Math.hypot(segX[i] - segX[i - 1], segY[i] - segY[i - 1]);
                }
            }
            double prog = pathAnimProgress * totalLen;

            for (int i = 0; i < n - 1; i++) {
                if (prog <= segStarts[i]) break;
                double lx1 = segX[i], ly1 = segY[i];
                if (i == 0 && n > 1) {
                    double dx = segX[1] - segX[0], dy = segY[1] - segY[0];
                    double segLen = Math.hypot(dx, dy);
                    if (segLen > 11) {
                        lx1 += dx * 11 / segLen;
                        ly1 += dy * 11 / segLen;
                    }
                }
                double t = Math.min(
                        1,
                        (prog - segStarts[i])
                                / (segStarts[i]
                                        + Math.hypot(segX[i + 1] - segX[i], segY[i + 1] - segY[i])
                                        - segStarts[i]));
                int lx2 = (int) (lx1 + (segX[i + 1] - lx1) * t);
                int ly2 = (int) (ly1 + (segY[i + 1] - ly1) * t);
                var pose = g.pose();
                pose.pushPose();
                pose.translate((int) lx1, (int) ly1, 200);
                float angle = (float) Math.toDegrees(Math.atan2(ly2 - (int) ly1, lx2 - (int) lx1));
                pose.mulPose(Axis.ZP.rotationDegrees(angle));
                float clen = (float) Math.hypot(lx2 - lx1, ly2 - ly1);
                g.fill(0, -1, (int) clen, 2, UIDraw.fade(0x66000000, pathOpacity * pathFadeAlpha));
                g.fill(0, 0, (int) clen, 1, UIDraw.fade(lineCol, pathOpacity * pathFadeAlpha));
                pose.popPose();
                if (t < 1) break;
            }

            if (pathAnimProgress > 0.05F) {
                int sx = (int) segX[0], sy = (int) segY[0];
                // без смешивания альфа шейдера игнорируется — наконечник был плотным при любом ползунке
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.setShaderColor(r, gr, b, 0.9F * pathFadeAlpha * pathOpacity);
                g.blit(ICON_CIRCLE, sx - 9, sy - 9, 18, 18, 0, 0, 16, 16, 16, 16);
                RenderSystem.setShaderColor(1, 1, 1, 1);
                String numStr = String.valueOf(squadNum);
                int tw = font.width(numStr);
                int tx = sx - tw / 2, ty = sy - 4;
                float na = Math.max(0.05F, pathFadeAlpha * pathOpacity);
                int outline = UIDraw.fade(0xFF000000, na), white = UIDraw.fade(0xFFFFFFFF, na);
                g.drawString(font, numStr, tx - 1, ty, outline, false);
                g.drawString(font, numStr, tx + 1, ty, outline, false);
                g.drawString(font, numStr, tx, ty - 1, outline, false);
                g.drawString(font, numStr, tx, ty + 1, outline, false);
                g.drawString(font, numStr, tx, ty, white, false);
            }

            if (pathAnimProgress > 0.8F) {
                int ex2 = (int) segX[n - 1], ey2 = (int) segY[n - 1];
                int px = (int) segX[n - 2], py = (int) segY[n - 2];
                float edx = ex2 - px, edy = ey2 - py;
                float elen = (float) Math.hypot(edx, edy);
                if (elen >= 5) {
                    var pose = g.pose();
                    pose.pushPose();
                    pose.translate(ex2, ey2, 200);
                    float eAngle = (float) Math.toDegrees(Math.atan2(edy, edx)) + 90;
                    pose.mulPose(Axis.ZP.rotationDegrees(eAngle));
                    // без смешивания альфа шейдера игнорируется — наконечник был плотным при любом ползунке
                    RenderSystem.enableBlend();
                    RenderSystem.defaultBlendFunc();
                    RenderSystem.setShaderColor(r, gr, b, 0.9F * pathFadeAlpha * pathOpacity);
                    g.blit(ICON_ARROW, -7, -7, 14, 14, 0, 0, 16, 16, 16, 16);
                    RenderSystem.setShaderColor(1, 1, 1, 1);
                    pose.popPose();
                }
            }
        }
    }

    private void drawGroup(GuiGraphics g, double cx, double cz, List<List<PathPoint>> groups, int col) {
        float r = ((col >> 16) & 0xFF) / 255.0F;
        float gr2 = ((col >> 8) & 0xFF) / 255.0F;
        float b = (col & 0xFF) / 255.0F;
        int lineCol = (col & 0x00FFFFFF) | 0xE6000000;
        for (var pts : groups) {
            if (pts.size() < 2) continue;
            pathFadeAlpha = pathFadeFor(pts);
            if (pathFadeAlpha <= 0.001f) continue;
            double totalLen = 0;
            int n = pts.size();
            double[] segX = new double[n], segY = new double[n];
            double[] segStarts = new double[n - 1];
            for (int i = 0; i < n; i++) {
                segX[i] = toScreenX(pts.get(i).x, cx);
                segY[i] = toScreenZ(pts.get(i).z, cz);
                if (i > 0) {
                    segStarts[i - 1] = totalLen;
                    totalLen += Math.hypot(segX[i] - segX[i - 1], segY[i] - segY[i - 1]);
                }
            }
            double prog = pathAnimProgress * totalLen;

            // Draw lines up to progress, with 14px gap from circle center
            for (int i = 0; i < n - 1; i++) {
                if (prog <= segStarts[i]) break;
                double lx1 = segX[i], ly1 = segY[i];
                // Offset first line start 14px from circle center
                if (i == 0 && n > 1) {
                    double dx = segX[1] - segX[0], dy = segY[1] - segY[0];
                    double segLen = Math.hypot(dx, dy);
                    if (segLen > 11) {
                        lx1 += dx * 11 / segLen;
                        ly1 += dy * 11 / segLen;
                    }
                }
                double lSegLen = Math.hypot(segX[i + 1] - lx1, segY[i + 1] - ly1);
                if (prog <= segStarts[i]) break;
                double t = Math.min(
                        1,
                        (prog - segStarts[i])
                                / (segStarts[i]
                                        + Math.hypot(segX[i + 1] - segX[i], segY[i + 1] - segY[i])
                                        - segStarts[i]));
                int lx2 = (int) (lx1 + (segX[i + 1] - lx1) * t);
                int ly2 = (int) (ly1 + (segY[i + 1] - ly1) * t);
                drawPathLine(g, (int) lx1, (int) ly1, lx2, ly2, lineCol);
                if (t < 1) break;
            }

            // Start circle (appears at progress > 5% of first segment)
            if (pathAnimProgress > 0.05F) {
                int sx = (int) segX[0], sy = (int) segY[0];
                // без смешивания альфа шейдера игнорируется — наконечник был плотным при любом ползунке
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.setShaderColor(r, gr2, b, 0.9F * pathFadeAlpha * pathOpacity);
                g.blit(ICON_CIRCLE, sx - 8, sy - 8, 16, 16, 0, 0, 16, 16, 16, 16);
                RenderSystem.setShaderColor(1, 1, 1, 1);
            }

            // End arrow (appears at progress > 80%)
            if (pathAnimProgress > 0.8F) {
                int ex2 = (int) segX[n - 1], ey2 = (int) segY[n - 1];
                int px = (int) segX[n - 2], py = (int) segY[n - 2];
                float edx = ex2 - px, edy = ey2 - py;
                float elen = (float) Math.hypot(edx, edy);
                if (elen >= 5) {
                    var pose = g.pose();
                    pose.pushPose();
                    pose.translate(ex2, ey2, 200);
                    float eAngle = (float) Math.toDegrees(Math.atan2(edy, edx)) + 90;
                    pose.mulPose(Axis.ZP.rotationDegrees(eAngle));
                    // без смешивания альфа шейдера игнорируется — наконечник был плотным при любом ползунке
                    RenderSystem.enableBlend();
                    RenderSystem.defaultBlendFunc();
                    RenderSystem.setShaderColor(r, gr2, b, 0.9F * pathFadeAlpha * pathOpacity);
                    g.blit(ICON_ARROW, -7, -7, 14, 14, 0, 0, 16, 16, 16, 16);
                    RenderSystem.setShaderColor(1, 1, 1, 1);
                    pose.popPose();
                }
            }
        }
    }

    private void drawPathLine(GuiGraphics g, int x1, int y1, int x2, int y2, int col) {
        float dx = x2 - x1, dy = y2 - y1, len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1) return;
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x1, y1, 200);
        float angle = (float) Math.toDegrees(Math.atan2(dy, dx));
        pose.mulPose(Axis.ZP.rotationDegrees(angle));
        float a = pathOpacity * pathFadeAlpha;
        g.fill(0, -1, (int) len, 2, UIDraw.fade(0x66000000, a));
        g.fill(0, 0, (int) len, 1, UIDraw.fade(col, a));
        pose.popPose();
    }

    /** Линия авиаудара: точки разрывов и стрелка захода (как в Squad — направление выбирает командир). */
    private void drawCasAim(GuiGraphics g, double cx, double cz) {
        if (casAim == null) return;
        var a = com.pigeostudios.pwp.warfare.match.CommanderRules.Ability.CAS;
        double[][] pts =
                com.pigeostudios.pwp.warfare.match.CommanderRules.casLine(casAim[0], casAim[1], casAim[2], a.radius, 6);
        int x1 = toScreenX(pts[0][0], cx), y1 = toScreenZ(pts[0][1], cz);
        int x2 = toScreenX(pts[pts.length - 1][0], cx), y2 = toScreenZ(pts[pts.length - 1][1], cz);
        drawPathLine(g, x1, y1, x2, y2, WTheme.MAP_STRIKE_AIM);
        for (double[] p : pts) {
            int px = toScreenX(p[0], cx), py = toScreenZ(p[1], cz);
            g.fill(px - 2, py - 2, px + 2, py + 2, WTheme.MAP_STRIKE_AIM);
        }
        // стрелка на конце линии
        double ang = Math.atan2(y2 - y1, x2 - x1);
        for (int s = -1; s <= 1; s += 2) {
            double b = ang + Math.PI + s * Math.toRadians(30);
            drawPathLine(g, x2, y2, (int) (x2 + Math.cos(b) * 8), (int) (y2 + Math.sin(b) * 8), WTheme.MAP_STRIKE_AIM);
        }
    }

    private void drawPreview(GuiGraphics g, double cx, double cz) {
        if (previewStart == null || previewEnd == null) return;
        int x1 = toScreenX(previewStart.x, cx), y1 = toScreenZ(previewStart.z, cz);
        int x2 = toScreenX(previewEnd.x, cx), y2 = toScreenZ(previewEnd.z, cz);
        drawPathLine(g, x1, y1, x2, y2, 0x55FFFFFF);
        RenderSystem.setShaderColor(1, 1, 1, 0.5F);
        g.blit(ICON_CIRCLE, x1 - 8, y1 - 8, 16, 16, 0, 0, 16, 16, 16, 16);
        RenderSystem.setShaderColor(1, 1, 1, 1);
    }

    public static String getKP(double wx, double wz) {
        return MapView.kp(wx, wz);
    }

    /** Дальность «от–до» с единицей из lang (pwp_ui_map.scale.m: «м»/«m»), огрубление как в Squad. */
    public static String distStr(double m) {
        int d, e;
        if (m <= 30) {
            d = (int) Math.round(m);
            e = 1;
        } else if (m <= 100) {
            d = (int) (Math.round(m / 5) * 5);
            e = 5;
        } else if (m <= 300) {
            d = (int) (Math.round(m / 10) * 10);
            e = 10;
        } else {
            d = (int) (Math.round(m / 50) * 50);
            e = 50;
        }
        return Component.translatable("pwp_ui_map.scale.m", Math.max(1, d - e) + "-" + (d + e))
                .getString();
    }

    public int toScreenX(double wx, double cx) {
        return (int) (mapX + mapWidth / 2.0 + (wx - cx) / effectiveScale());
    }

    public int toScreenZ(double wz, double cz) {
        return (int) (mapY + mapHeight / 2.0 + (wz - cz) / effectiveScale());
    }

    private boolean inMap(int sx, int sy) {
        return sx >= mapX && sx <= mapX + mapWidth && sy >= mapY && sy <= mapY + mapHeight;
    }

    public boolean inMap(double mx, double my) {
        return inMap((int) mx, (int) my);
    }

    private ResourceLocation icon(String type, String team) {
        return markerIcon(type, team);
    }

    /** Текстура метки карты: враг — «_r», команда — «_y», отряд — «_g» (только карта — в мире их нет, WorldMarks.inWorld). */
    public static ResourceLocation markerIcon(String type, String team) {
        String file = com.pigeostudios.pwp.warfare.map.MapIcons.file(
                type, com.pigeostudios.pwp.warfare.map.MapIcons.suffix(team));
        return TEX.computeIfAbsent(
                file, k -> new ResourceLocation("pwpwarfare", "textures/gui/map_icons/" + k + ".png"));
    }

    public boolean mouseClicked(double mx, double my, int btn) {
        if (!isMouseOver(mx, my)) return false;
        if (btn == 0) {
            isDraggingMap = true;
            lastMouseX = mx;
            lastMouseY = my;
            return true;
        }
        return false;
    }

    public void mouseReleased(int btn) {
        if (btn == 0) isDraggingMap = false;
    }

    public boolean mouseDragged(double mx, double my, int btn, double dx, double dy) {
        if (!isDraggingMap || btn != 0) return false;
        panX -= (mx - lastMouseX) * effectiveScale();
        panZ -= (my - lastMouseY) * effectiveScale();
        clampPan();
        lastMouseX = mx;
        lastMouseY = my;
        return true;
    }

    /** Центр вида — не дальше края зоны карты (раньше карту утаскивали в чёрную пустоту, квадрат «?0»). */
    private void clampPan() {
        var p = Minecraft.getInstance().player;
        if (p == null || ClientData.mapSizeBlocks <= 0) return;
        double h = ClientData.mapSizeBlocks / 2.0;
        double cx = Math.max(ClientData.mapCenterX - h, Math.min(ClientData.mapCenterX + h, p.getX() + panX));
        double cz = Math.max(ClientData.mapCenterZ - h, Math.min(ClientData.mapCenterZ + h, p.getZ() + panZ));
        panX = cx - p.getX();
        panZ = cz - p.getZ();
    }

    public boolean mouseScrolled(double mx, double my, double delta) {
        if (!isMouseOver(mx, my)) return false;
        if (localScale > 0) {
            // зум вокруг курсора: мировая точка под мышью остаётся на месте
            double cxs = mapX + mapWidth / 2.0, cys = mapY + mapHeight / 2.0;
            double ns = delta > 0 ? localScale / LOCAL_ZOOM_STEP : localScale * LOCAL_ZOOM_STEP;
            ns = Math.max(localMin, Math.min(localMax, ns));
            panX += (mx - cxs) * (localScale - ns);
            panZ += (my - cys) * (localScale - ns);
            localScale = ns;
            clampPan();
            return true;
        }
        ClientData.zoomMap(delta);
        return true;
    }
}
