package com.pigeostudios.pwp.warfare.client.gui.devtest;

import com.pigeostudios.pwp.warfare.client.gui.SquadMapRenderer;
import com.pigeostudios.pwp.warfare.client.gui.map.MapChrome;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pwp.coreclient.gui.devtest.UiGallery;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.ui.KeyNames;
import com.pwp.coreclient.ui.UIBackdrop;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIFlatColumn;
import com.pwp.coreclient.ui.layout.Align;
import com.pwp.coreclient.ui.layout.MapScreenLayout;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/**
 * Фикстуры карты по Squad (UI-25, этап 3.4–3.5): карта M ({@code warfare.map.m}), раскрытая «Поддержка» с выбором
 * цели ({@code warfare.map.m_support}), окно техники ({@code warfare.map.m_vehicles}), быстрая карта
 * ({@code warfare.map.quick}). Раскладка и рисование — те же {@link MapScreenLayout} и {@link MapChrome}, что у живой
 * карты; вместо слоёв карты — заглушка с сеткой (живые слои требуют мира и игрока). Пакетов не шлют.
 *
 * <p>Наборы галереи: «длинные строки» — длинные имена отрядов и «Карта · Режим» (проверка перехода на одно имя карты),
 * «пусто» — нет отрядов, «максимум строк» — 14 отрядов (обрезка ножницами по колонке).
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class MapUiFixtures {
    private MapUiFixtures() {}

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent e) {
        if (UiGallery.enabled()) registerAll();
    }

    public static void registerAll() {
        UiGallery.register("warfare.map.m", () -> new MapPreview(Mode.PLAIN));
        UiGallery.register("warfare.map.m_support", () -> new MapPreview(Mode.SUPPORT));
        UiGallery.register("warfare.map.m_vehicles", () -> new MapPreview(Mode.VEHICLES));
        UiGallery.register("warfare.map.quick", QuickPreview::new);
    }

    enum Mode {
        PLAIN,
        SUPPORT,
        VEHICLES
    }

    private static final ResourceLocation FLAG = new ResourceLocation("pwpwarfare", "textures/gui/flags/ukraine.png");

    /** Масштаб заглушки, блоков на пиксель (шкала считается по нему). */
    private static final double STUB_BPP = 4.0;

    static Component mapName(boolean longStrings) {
        return longStrings
                ? Component.literal("Северная промзона Такмачки · Захват и удержание территории")
                : Component.literal("Такмачка · Разминка");
    }

    static Component mapOnly(boolean longStrings) {
        return Component.literal(longStrings ? "Северная промзона Такмачки" : "Такмачка");
    }

    /** Подложка — снимок карты «Такмачка» из ресурсов проекта (2532 × 2532), зона матча — {@link #STUB_ZONE} блоков. */
    private static final ResourceLocation MAP_IMAGE =
            new ResourceLocation("pwpwarfare", "textures/gui/maps/takmachka.png");

    private static final int STUB_ZONE = 2100;

    private static ResourceLocation icon(String file) {
        return new ResourceLocation("pwpwarfare", "textures/gui/" + file + ".png");
    }

    /**
     * Условная карта матча: снимок «Такмачки» на всю область карты (как в Squad, лишнее срезано), сетка 7 × 7 с
     * буквами и цифрами в зарезервированных полосах, значки: точки захвата с подписями, мейн, ФОБ, ралли, отряд (свой —
     * зелёные, союзники — синие, лидер крупнее), своя стрелка, метки приказа и врага, техника. Возвращает масштаб
     * (блоков на пиксель) — по нему шкала. {@code text = false} — без подписей (под модальным окном).
     */
    static double stubMap(GuiGraphics g, Font f, Rect m, boolean text, List<Rect> blocks) {
        BLOCKS = blocks == null ? List.of() : blocks;
        if (m.w() <= 0 || m.h() <= 0) return STUB_BPP;
        // как у Squad: снимок заполняет всю область карты (по большей стороне, лишнее срезается), сетка — поверх
        int side = Math.max(m.w(), m.h());
        Rect s = Rect.of(m.centerX() - side / 2, m.centerY() - side / 2, side, side);
        g.enableScissor(m.x(), m.y(), m.right(), m.bottom());
        g.fill(m.x(), m.y(), m.right(), m.bottom(), WTheme.MAP_BG);
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        g.blit(MAP_IMAGE, s.x(), s.y(), s.w(), s.h(), 0F, 0F, 1, 1, 1, 1);
        // сетка 7 × 7 по всему снимку: линии во всю область, буквы и цифры у видимых клеток (полосы gridTopH/gridLeftW)
        int left = SquadMapRenderer.gridLeftW(f);
        for (int i = 0; i < 7; i++) {
            int gx = s.x() + side * i / 7, gy = s.y() + side * i / 7;
            int cx = gx + side / 14, cy = gy + side / 14;
            if (i > 0) {
                if (gx > m.x() && gx < m.right()) g.fill(gx, m.y(), gx + 1, m.bottom(), 0x55FFFFFF);
                if (gy > m.y() && gy < m.bottom()) g.fill(m.x(), gy, m.right(), gy + 1, 0x55FFFFFF);
            }
            if (!text) continue;
            Component col = Component.literal(String.valueOf((char) ('A' + i)));
            Rect cr = Rect.of(cx - f.width(col) / 2, m.y() + 2, f.width(col), f.lineHeight);
            if (cr.x() >= m.x() + left && cr.right() <= m.right() && free(cr))
                UIDraw.text(g, f, col, cr.x(), cr.y(), WTheme.MAP_LABEL_TEXT, true);
            Component rowN = Component.literal(String.valueOf(i + 1));
            Rect rr = Rect.of(m.x() + Math.max(2, left / 2 - 3), cy - f.lineHeight / 2, f.width(rowN), f.lineHeight);
            if (rr.y() >= m.y() + SquadMapRenderer.gridTopH(f) && rr.bottom() <= m.bottom() && free(rr))
                UIDraw.text(g, f, rowN, rr.x(), rr.y(), WTheme.MAP_LABEL_TEXT, true);
        }
        // подписи точек — как на живой карте, через LabelPlacer: обходят полосы сетки, плашки и флаги
        var placer = new com.pigeostudios.pwp.warfare.map.LabelPlacer();
        placer.reset(m.x(), m.y(), m.w(), m.h());
        placer.block(m.x(), m.y(), m.w(), SquadMapRenderer.gridTopH(f) + 1);
        placer.block(m.x(), m.y(), left + 1, m.h());
        for (Rect b : BLOCKS) placer.block(b.x() - 2, b.y() - 2, b.w() + 4, b.h() + 4);
        // точки захвата: флаг, подпись белым с тенью без плашки (Squad §3.4)
        float[][] points = {{0.28F, 0.70F}, {0.45F, 0.52F}, {0.62F, 0.36F}, {0.76F, 0.22F}};
        String[] names = {"Элеватор", "Центральная площадь", "Станция", "Карьер"};
        String[] owners = {"ukraine", "neutral", "neutral", "russia"};
        int[][] at = new int[points.length][];
        for (int i = 0; i < points.length; i++) {
            int px = m.x() + Math.round(points[i][0] * m.w()), py = m.y() + Math.round(points[i][1] * m.h());
            at[i] = new int[] {px, py};
            if (i > 0) line(g, at[i - 1][0], at[i - 1][1], px, py, 0x88FFFFFF);
            int r0 = WTheme.MAP_OBJECTIVE_R + 2;
            placer.block(px - r0 - 2, py - r0 - 2, 2 * r0 + 4, 2 * r0 + 4);
        }
        for (int i = 0; i < points.length; i++) {
            int px = at[i][0], py = at[i][1];
            // как на живой карте (SquadMapRenderer): нейтральная — тёмная плашка с флажком или номером цепочки,
            // рамка, кольцо захвата цветом команды, следующая точка — второе кольцо акцентом
            if (free(Rect.of(px - 9, py - 5, 18, 11))) {
                if (owners[i].equals("neutral")) SquadMapRenderer.neutralFlag(g, px, py, 1F, ORDER[i] <= 0);
                else g.blit(icon("flags/" + owners[i]), px - 8, py - 4, 16, 9, 0F, 0F, 64, 36, 64, 36);
                int ring = owners[i].equals("ukraine")
                        ? WTheme.TEAM_BLUE
                        : owners[i].equals("russia") ? WTheme.TEAM_RED : WTheme.MAP_RING_NEUTRAL;
                SquadMapRenderer.objectiveFrame(
                        g, f, px, py, 1F, ring, owners[i].equals("neutral") ? PROGRESS[i] : 1F, i == 1, ORDER[i]);
                // форма владельца при режиме дальтоника — как SquadMapRenderer
                if (!owners[i].equals("neutral")) {
                    com.pwp.coreclient.gui.theme.TeamColors.drawShape(
                            g,
                            owners[i].equals("ukraine")
                                    ? com.pwp.coreclient.ui.color.TeamShape.Relation.FRIENDLY
                                    : com.pwp.coreclient.ui.color.TeamShape.Relation.ENEMY,
                            px + WTheme.MAP_OBJECTIVE_R - 4,
                            py - WTheme.MAP_OBJECTIVE_R - 1,
                            6);
                }
            }
            if (!text) continue;
            Component n = Component.literal(names[i]);
            var spot = placer.place(
                    px,
                    py,
                    6,
                    f.width(n) + 2,
                    f.lineHeight + 2,
                    1,
                    new com.pigeostudios.pwp.warfare.map.LabelPlacer.Side[] {
                        com.pigeostudios.pwp.warfare.map.LabelPlacer.Side.BELOW,
                        com.pigeostudios.pwp.warfare.map.LabelPlacer.Side.ABOVE,
                        com.pigeostudios.pwp.warfare.map.LabelPlacer.Side.RIGHT,
                        com.pigeostudios.pwp.warfare.map.LabelPlacer.Side.LEFT
                    });
            if (spot != null) UIDraw.text(g, f, n, spot.x() + 1, spot.y() + 1, WTheme.MAP_LABEL_TEXT, true);
        } // мейн, ФОБ, ралли
        blitIcon(g, "map_icons/main_base", m, 0.14F, 0.86F, 16, 0xFFFFFFFF);
        blitIcon(g, "map_icons/fob_g", m, 0.36F, 0.60F, 12, 0xFFFFFFFF);
        blitIcon(g, "map_icons/rally_icon", m, 0.50F, 0.64F, 10, PWPTheme.Meaning.SQUAD_OWN);
        // свой отряд — зелёные, лидер крупнее; союзники — синие; своя стрелка — жёлтая
        float[][] squad = {{0.40F, 0.62F}, {0.41F, 0.64F}, {0.385F, 0.645F}, {0.42F, 0.61F}};
        for (int i = 0; i < squad.length; i++)
            blitIcon(
                    g,
                    "map_icons/player_circle",
                    m,
                    squad[i][0],
                    squad[i][1],
                    i == 0 ? 9 : 6,
                    PWPTheme.Meaning.SQUAD_OWN);
        blitIcon(g, "map_icons/player_circle", m, 0.30F, 0.74F, 6, PWPTheme.Meaning.TEAM);
        blitIcon(g, "map_icons/player_circle", m, 0.31F, 0.76F, 6, PWPTheme.Meaning.TEAM);
        // враги, раскрытые разведкой: при формах — ромбы (SquadMapRenderer)
        String enemyDot = com.pwp.coreclient.gui.theme.TeamColors.shapes()
                ? "map_icons/player_diamond"
                : "map_icons/player_circle";
        blitIcon(g, enemyDot, m, 0.63F, 0.36F, 6, WTheme.MAP_DOT_ENEMY);
        blitIcon(g, enemyDot, m, 0.65F, 0.39F, 6, WTheme.MAP_DOT_ENEMY);
        blitIcon(g, "map_icons/player_self_g", m, 0.43F, 0.635F, 9, 0xFFEBCB35);
        // приказ «атаковать» (зелёная линия от игрока), метка врага, техника
        int ax = m.x() + Math.round(0.43F * m.w()), ay = m.y() + Math.round(0.635F * m.h());
        int tx = m.x() + Math.round(0.47F * m.w()), ty = m.y() + Math.round(0.545F * m.h());
        line(g, ax, ay, tx, ty, PWPTheme.Meaning.ORDER);
        blitIcon(g, "map_icons/marker_attack", m, 0.47F, 0.545F, 10, 0xFFFFFFFF);
        blitIcon(g, "map_icons/infantry_r", m, 0.58F, 0.42F, 10, 0xFFFFFFFF);
        blitIcon(g, "map_icons/apc_g", m, 0.33F, 0.66F, 10, 0xFFFFFFFF);
        blitIcon(g, "map_icons/ifv_g", m, 0.20F, 0.80F, 10, 0xFFFFFFFF);
        blitIcon(g, "map_icons/tank_r", m, 0.70F, 0.30F, 10, 0xFFFFFFFF);
        com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
        g.disableScissor();
        return STUB_ZONE / (double) side;
    }

    /** Номер точки в цепочке своей команды (0 — без номера) и захват нейтральных — как в живом матче. */
    private static final int[] ORDER = {0, 1, 2, 0};

    private static final float[] PROGRESS = {1F, 0.35F, 0F, 1F};

    private static void blitIcon(GuiGraphics g, String file, Rect s, float fx, float fy, int size, int tint) {
        int x = s.x() + Math.round(fx * s.w()) - size / 2, y = s.y() + Math.round(fy * s.h()) - size / 2;
        if (!free(Rect.of(x, y, size, size))) return;
        com.mojang.blaze3d.systems.RenderSystem.setShaderColor(
                ((tint >> 16) & 255) / 255F, ((tint >> 8) & 255) / 255F, (tint & 255) / 255F, 1F);
        g.blit(icon(file), x, y, size, size, 0F, 0F, 1, 1, 1, 1);
        com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
    }

    /** Плашки поверх карты (подписи и значки заглушки их обходят). */
    private static List<Rect> BLOCKS = List.of();

    private static boolean free(Rect r) {
        for (Rect b : BLOCKS) if (b.intersects(r)) return false;
        return true;
    }

    /** Линия точками по 1 px (линии порядка точек и приказа). */
    private static void line(GuiGraphics g, int x0, int y0, int x1, int y1, int color) {
        int n = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
        for (int i = 0; i <= n; i++) {
            int x = x0 + (x1 - x0) * i / Math.max(1, n), y = y0 + (y1 - y0) * i / Math.max(1, n);
            g.fill(x, y, x + 1, y + 1, color);
        }
    }

    /** Карта M на фикстуре: колонка отрядов, строка над картой, заглушка карты, плашки. */
    static final class MapPreview extends Screen {
        private final Mode mode;

        MapPreview(Mode mode) {
            super(Component.literal("map_m"));
            this.mode = mode;
        }

        private List<MapChrome.SupportRow> rows() {
            String[] ids = {"UAV", "SUPPLY", "ARTILLERY", "CAS"};
            String[] keys = {"uav", "supply", "artillery", "cas"};
            WarfareIcon[] icons = {WarfareIcon.UAV, WarfareIcon.CRATE, WarfareIcon.ARTILLERY, WarfareIcon.CAS};
            String[] state = {null, "3:20", null, "12:05"};
            List<MapChrome.SupportRow> out = new ArrayList<>();
            for (int i = 0; i < ids.length; i++) {
                boolean ready = state[i] == null;
                out.add(new MapChrome.SupportRow(
                        ids[i],
                        icons[i],
                        Component.translatable("pwp_ui_map.support." + keys[i]),
                        ready ? Component.translatable("gui.pwpwarfare.cmd.ready") : Component.literal(state[i]),
                        ready,
                        mode == Mode.SUPPORT && i == 2));
            }
            return out;
        }

        private MapScreenLayout.Full layout(int mapNameW, List<MapChrome.SupportRow> rows) {
            int rowH = MapScreenLayout.rowHeight(font.lineHeight);
            return MapScreenLayout.full(
                    width,
                    height,
                    font.lineHeight,
                    new MapScreenLayout.Needs(
                            UIFlatColumn.headerHeight(font),
                            PWPTheme.Styles.Column.PAD,
                            UiGallery.emptyData(),
                            MapChrome.positionW(font),
                            MapChrome.cursorW(font),
                            MapChrome.ticketsW(font, rowH, true, "605"),
                            MapChrome.clockW(font),
                            1,
                            new MapScreenLayout.OverlayNeeds(
                                    SquadMapRenderer.gridTopH(font),
                                    SquadMapRenderer.gridLeftW(font),
                                    mapNameW,
                                    SquadMapRenderer.scaleBlockW(font),
                                    MapChrome.supportW(font),
                                    mode == Mode.SUPPORT ? rows.size() : 0,
                                    MapChrome.supportListW(font, rows),
                                    0,
                                    2)));
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float pt) {
            boolean longs = UiGallery.longStrings();
            List<MapChrome.SupportRow> rows = rows();
            Component name = mapName(longs);
            MapScreenLayout.Full l = layout(font.width(name), rows);
            if (l.overlay().mapName().w() < font.width(name)) {
                name = mapOnly(longs);
                l = layout(font.width(name), rows);
                if (l.overlay().mapName().w() < font.width(name)) name = null;
            }
            UIBackdrop.overlay(g, width, height, UIBackdrop.Shade.NONE);
            var ov = l.overlay();
            if (mode == Mode.VEHICLES) {
                // под модальным окном — только поверхности без текста: живой экран под окном тоже не реагирует, а
                // строки списка отрядов не должны ложиться на текст окна (аудит slot4: OVERLAP «2», «9/9»)
                UIDraw.rect(g, l.squads(), PWPTheme.Styles.Column.BG); // поверхность без контейнера аудита
                stubMap(g, font, l.map(), false, List.of());
                vehicles(g, mx, my);
                return;
            }
            squads(g, l);
            double bpp = stubMap(g, font, l.map(), true, ov.blocks());
            SquadMapRenderer.drawSquadScale(g, font, bpp, ov.scale());
            if (name != null)
                UIDraw.text(
                        g,
                        font,
                        name,
                        ov.mapName().right() - font.width(name),
                        ov.mapName().y() + 1,
                        WTheme.MAP_LABEL_TEXT,
                        true);
            boolean overMap = l.map().contains(mx, my);
            var info = new MapChrome.Info(
                    MapChrome.position("C4-7"),
                    overMap || longs ? MapChrome.cursor("D5-1") : null,
                    FLAG,
                    "605",
                    WTheme.TEAM_BLUE,
                    Component.literal("12:40"));
            MapChrome.infoRow(
                    g,
                    font,
                    l.info(),
                    info,
                    List.of(new MapChrome.Icon(
                            WarfareIcon.VEHICLE,
                            Component.translatable("pwp_ui_map.vehicles.button"),
                            mode == Mode.VEHICLES)),
                    mx,
                    my);
            MapChrome.supportButton(
                    g, font, ov.support(), mode == Mode.SUPPORT, ov.support().contains(mx, my));
            if (mode == Mode.SUPPORT) {
                MapChrome.supportList(g, font, ov, rows, mx, my);
                Component esc = KeyNames.of(com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM.getOrCreate(
                        org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE));
                MapChrome.hint(
                        g,
                        font,
                        ov.hint(),
                        Component.translatable(
                                "pwp_ui_map.support.pick", rows.get(2).name(), esc),
                        WTheme.STATUS_OK);
            }
            if (mode == Mode.VEHICLES) vehicles(g, mx, my);
        }

        /** Колонка отрядов: строки «номер · имя · бойцов» (вид строки — забота SquadList, здесь только место). */
        private void squads(GuiGraphics g, MapScreenLayout.Full l) {
            boolean longs = UiGallery.longStrings();
            int n = UiGallery.emptyData() ? 0 : UiGallery.maxRows() ? 14 : 4;
            UIFlatColumn.draw(
                    g,
                    font,
                    l.squads(),
                    Component.translatable("gui.pwpwarfare.deploy.squads.title"),
                    Component.literal(String.valueOf(n)),
                    1F);
            Rect list = l.squadList();
            if (n == 0) {
                UIFlatColumn.emptyLine(g, font, list, Component.translatable("pwp_ui_map.demo.empty"), 1F);
            } else {
                String[] names = {"Альфа", "Браво", "Чарли", "Дельта"};
                int rowH = font.lineHeight + 7;
                g.enableScissor(list.x(), list.y(), list.right(), list.bottom());
                for (int i = 0; i < n; i++) {
                    Rect r = Rect.of(list.x(), list.y() + i * (rowH + 2), list.w(), rowH);
                    UIDraw.rect(g, r, i == 0 ? PWPTheme.Styles.Control.BG_HOVER : MapChrome.PLATE_BG);
                    String count = (9 - i % 9) + "/9";
                    int cw = font.width(count);
                    UIDraw.text(
                            g,
                            font,
                            Component.literal(count),
                            r.right() - 4 - cw,
                            r.y() + 4,
                            PWPTheme.Text.MUTED,
                            false);
                    Component nm = Component.literal((i + 1) + "  ")
                            .append(
                                    longs
                                            ? Component.translatable("pwp_ui_map.demo.squad_long")
                                            : Component.literal(names[i % names.length]));
                    // имя отряда — необязательный текст: «…» допустимо, полное — в подсказке живого SquadList
                    UIDraw.text(
                            g,
                            font,
                            UIDraw.ellipsize(font, nm, r.w() - 12 - cw),
                            r.x() + 4,
                            r.y() + 4,
                            i == 0 ? PWPTheme.Colors.SUCCESS_LIGHT : PWPTheme.Text.BODY,
                            false);
                }
                g.disableScissor();
            }
            if (l.createRow().h() > 0) {
                Rect row = l.createRow();
                Component create = Component.translatable("gui.pwpwarfare.deploy.squad.create");
                int bw = Math.min(font.width(create) + 24, row.w());
                Rect btn = Rect.of(row.right() - bw, row.y(), bw, row.h());
                UIDraw.rect(g, Rect.of(row.x(), row.y(), Math.max(0, btn.x() - 4 - row.x()), row.h()), 0x66000000);
                UIDraw.rect(g, btn, PWPTheme.Colors.SUCCESS);
                com.pigeostudios.pwp.warfare.client.gui.ui.WDraw.text(
                        g, font, create, btn, Align.CENTER, PWPTheme.Text.HEADING, false, 1F);
            }
        }

        private void vehicles(GuiGraphics g, int mx, int my) {
            var w = MapScreenLayout.window(
                    width, height, font.lineHeight, UIFlatColumn.headerHeight(font), PWPTheme.Styles.Column.PAD);
            g.fill(0, 0, width, height, 0x66000000);
            UIFlatColumn.draw(g, font, w.frame(), Component.translatable("pwp_ui_map.vehicles.title"), 1F);
            boolean hover = w.close().contains(mx, my);
            UIDraw.rect(g, w.close(), hover ? PWPTheme.Styles.Control.BG_HOVER : MapChrome.PLATE_BG);
            com.pigeostudios.pwp.warfare.client.gui.ui.WDraw.text(
                    g,
                    font,
                    Component.literal("×"),
                    w.close(),
                    Align.CENTER,
                    hover ? PWPTheme.Text.HEADING : PWPTheme.Text.MUTED,
                    false,
                    1F);
            UIFlatColumn.emptyLine(g, font, w.body(), Component.translatable("gui.pwpwarfare.map.no_vehicles"), 1F);
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }

    /** Быстрая карта: панель справа поверх «мира» (градиент). */
    static final class QuickPreview extends Screen {
        QuickPreview() {
            super(Component.literal("map_quick"));
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float pt) {
            g.fillGradient(0, 0, width, height, PWPTheme.Colors.SURFACE_LIGHT, PWPTheme.Colors.BACKGROUND);
            int lh = font.lineHeight;
            var q = MapScreenLayout.quick(
                    width,
                    height,
                    1F,
                    lh,
                    MapChrome.positionW(font),
                    MapChrome.positionShortW(font),
                    MapChrome.ticketsW(font, MapScreenLayout.rowHeight(lh), true, "605"),
                    MapChrome.clockW(font),
                    new MapScreenLayout.OverlayNeeds(
                            SquadMapRenderer.gridTopH(font),
                            SquadMapRenderer.gridLeftW(font),
                            0,
                            SquadMapRenderer.scaleBlockW(font),
                            0,
                            0,
                            0,
                            0,
                            0));
            UIDraw.rect(g, q.panel(), 0xAA000000);
            boolean full = q.info().position().w() >= MapChrome.positionW(font);
            MapChrome.infoRow(
                    g,
                    font,
                    q.info(),
                    new MapChrome.Info(
                            full ? MapChrome.position("C4-7") : Component.literal("C4-7"),
                            null,
                            FLAG,
                            "605",
                            WTheme.TEAM_BLUE,
                            Component.literal("12:40")),
                    List.of(),
                    -1,
                    -1);
            double bpp = stubMap(g, font, q.map(), true, q.overlay().blocks());
            SquadMapRenderer.drawSquadScale(g, font, bpp, q.overlay().scale());
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }
}
