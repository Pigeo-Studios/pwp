package com.pigeostudios.pwp.warfare.client.gui.devtest;

import com.pigeostudios.pwp.warfare.client.gui.SquadContextMenu;
import com.pigeostudios.pwp.warfare.client.gui.ui.WDraw;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareRadialScreen;
import com.pigeostudios.pwp.warfare.client.hud.ScoreboardPreviewScreen;
import com.pwp.coreclient.gui.devtest.UiGallery;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Meaning;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.KeyNames;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.hud.Hud;
import com.pwp.coreclient.ui.hud.HudDraw;
import com.pwp.coreclient.ui.hud.HudPrompt;
import com.pwp.coreclient.ui.hud.HudTheme;
import com.pwp.coreclient.ui.hud.HudZones;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/**
 * Фикстуры этапа 0 «как Squad» (пункт 0.8) — то, чего не было в галерее: меню меток на карте, табло Tab, HUD техники,
 * список отряда в HUD, подсказки действия и карточка запроса, радиальное меню 2 с «папкой» и длинными подписями.
 *
 * <p>Регистрируется сама (своя подписка на {@link FMLClientSetupEvent}), только при {@link UiGallery#enabled()}.
 * Экраны пакетов не шлют. HUD техники и список отряда — <b>превью-заглушки</b> новых элементов этапа 1 (в матче их
 * пока нет): рисуются китом {@link HudPrompt}/{@link HudDraw} в зонах {@link HudZones} на фикстурных данных.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class SquadUiFixtures {
    private SquadUiFixtures() {}

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent e) {
        if (UiGallery.enabled()) registerAll();
    }

    public static void registerAll() {
        UiGallery.register("warfare.map.marker_menu", MarkerMenuPreview::new);
        UiGallery.register("warfare.scoreboard", ScoreboardPreviewScreen::new);
        UiGallery.register("warfare.hud.vehicle", () -> new HudStub(HudStub.Kind.VEHICLE));
        UiGallery.register("warfare.hud.squad_list", () -> new HudStub(HudStub.Kind.SQUAD_LIST));
        UiGallery.register("warfare.hud.prompts", () -> new HudStub(HudStub.Kind.PROMPTS));
        UiGallery.register("warfare.radial.folder", () -> new PreviewRadial().asPreview());
        // экран K по Squad: режим «снаряжение» (кит и боец на месте карты) поверх фикстуры warfare.deploy
        UiGallery.register("warfare.deploy.kit", () -> {
            var base = UiGallery.factory("warfare.deploy");
            Screen s = base != null ? base.get() : new com.pigeostudios.pwp.warfare.client.gui.DeployScreen(true);
            if (s instanceof com.pigeostudios.pwp.warfare.client.gui.DeployScreen d) d.previewKitView();
            return s;
        });
    }

    private static boolean longs() {
        return UiGallery.longStrings();
    }

    private static final String LONG_RU = "Штурмовик-гранатомётчик тяжёлой огневой поддержки с биноклем";

    // ================================================================ меню меток на карте

    /** Меню меток (ПКМ по карте, {@link SquadContextMenu}) поверх заглушки карты; клики — без действий. */
    static final class MarkerMenuPreview extends Screen {
        private final SquadContextMenu menu = new SquadContextMenu();

        MarkerMenuPreview() {
            super(Component.literal("marker_menu"));
        }

        @Override
        protected void init() {
            // 5-аргументный open: без запроса готовности командира (пакет), обратные вызовы пустые
            menu.open(width / 2, height / 2, false, (group, id) -> {}, null);
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float pt) {
            // подложка — та же условная карта «Такмачки», что у фикстур карты M (без подписей: меню поверх)
            MapUiFixtures.stubMap(g, font, Rect.of(0, 0, width, height), false, List.of());
            // для съёмки, как G_1153: наведение на «запросы» (список КАПСОМ над значком); мышь над рядом — настоящая
            var row = com.pwp.coreclient.ui.layout.MarkerMenuLayout.row(width, height, menu.x, menu.y, 2, 5);
            Rect t = row.tile(Math.min(1, row.tiles().length - 1));
            boolean real = row.row().contains(mx, my);
            menu.render(g, real ? mx : t.centerX(), real ? my : t.centerY());
        }

        @Override
        public boolean mouseClicked(double mx, double my, int button) {
            if (menu.visible) {
                menu.mouseClicked(mx, my, button);
                if (!menu.visible) init(); // выбрали пункт или закрыли — снова открыть для съёмки
                return true;
            }
            init();
            return true;
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }

    /** Заглушка тактической карты: фон и сетка 300 блоков (как у карты PWP). */
    static void mapBackdrop(GuiGraphics g, int w, int h) {
        g.fill(0, 0, w, h, WTheme.MAP_BG);
        int cell = Math.max(24, Math.min(w, h) / 8);
        for (int x = (w / 2) % cell; x < w; x += cell) g.fill(x, 0, x + 1, h, WTheme.MAP_GRID_MAJOR);
        for (int y = (h / 2) % cell; y < h; y += cell) g.fill(0, y, w, y + 1, WTheme.MAP_GRID_MAJOR);
    }

    // ================================================================ HUD-заглушки этапа 1

    /** Превью новых элементов HUD на фикстуре: «мир» — тёмный градиент, раскладка — {@link HudZones}. */
    static final class HudStub extends Screen {
        enum Kind {
            VEHICLE,
            SQUAD_LIST,
            PROMPTS
        }

        private final Kind kind;

        HudStub(Kind kind) {
            super(Component.literal("hud_stub"));
            this.kind = kind;
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float pt) {
            g.fillGradient(0, 0, width, height, PWPTheme.Colors.SURFACE_LIGHT, PWPTheme.Colors.BACKGROUND);
            HudZones z = Hud.zones(width, height);
            // пометка «заглушка» — по центру сверху под компасом, мелко
            Rect top = z.topBand();
            UIDraw.centered(
                    g,
                    font,
                    Component.translatable("pwp_ui_game.demo.stub"),
                    width / 2,
                    top.bottom() + font.lineHeight,
                    PWPTheme.Text.MUTED);
            switch (kind) {
                case VEHICLE -> vehicle(g, z);
                case SQUAD_LIST -> squadList(g, z);
                default -> prompts(g, z);
            }
        }

        /** Места техники (Squad D_0358_driver_hud.jpg): строки «[клавиша] место — кто», внизу — клавиши выхода. */
        private void vehicle(GuiGraphics g, HudZones z) {
            Minecraft mc = Minecraft.getInstance();
            Font f = font;
            String[] seats = {"driver", "gunner", "commander", "passenger", "passenger"};
            String[] who = {longs() ? "VeryLongNicknameDriver" : "Maksym", "HanzoStyle", null, null, "Sgt. Boris"};
            if (UiGallery.emptyData()) who = new String[] {"Maksym", null, null, null, null};
            List<HudPrompt.Row> rows = new ArrayList<>();
            for (int i = 0; i < seats.length; i++) {
                Component seat = Component.translatable("pwp_ui_game.seat." + seats[i]);
                Component line = who[i] == null
                        ? Component.empty()
                                .append(seat)
                                .append(" · ")
                                .append(Component.translatable("pwp_ui_game.seat.empty"))
                        : Component.empty().append(seat).append(" · " + who[i]);
                rows.add(new HudPrompt.Row(KeyNames.of(mc.options.keyHotbarSlots[i]), line, who[i] == null || i == 0));
            }
            Component title = Component.literal(longs() ? LONG_RU : "БТР-82А");
            float s = z.scale();
            Rect col = z.rightColumn();
            // название машины — переносом в ширину правой колонки: длинное тянуло плашку мест влево, в контекстную
            // зону, и на неё ложилась «Shift — Выйти» (warfare.hud.vehicle, 1920×1080 GUI 3, long; проверка 02.12)
            int rowsW = HudPrompt.actionWidth(f, null, rows);
            int maxW = Math.max(rowsW, (int) (col.w() / s));
            List<String> titleLines = com.pwp.coreclient.ui.layout.TextFit.wrap(title.getString(), maxW, 0, f::width);
            int w = rowsW;
            for (String l : titleLines) w = Math.max(w, f.width(l));
            int titleH = titleLines.size() * (f.lineHeight + HudTheme.PROMPT_ROW_GAP);
            int h = titleH + HudPrompt.actionHeight(f, null, rows.size(), -1F);
            int x = (int) (col.right() - w * s);
            int y = (int) (col.bottom() - h * s);
            HudDraw.begin(g, x, y, s);
            int ty = 0;
            for (String l : titleLines) {
                HudDraw.text(g, f, l, 0, ty, HudTheme.PROMPT_TITLE, true);
                ty += f.lineHeight + HudTheme.PROMPT_ROW_GAP;
            }
            HudPrompt.action(g, f, 0, titleH, null, rows, -1F, 1F);
            HudDraw.end(g);
            Rect seatsR = Rect.of(x, y, Math.round(w * s), Math.round(h * s));
            // клавиша выхода — подсказкой действия в контекстной зоне; встала бы на список мест — над ним
            List<HudPrompt.Row> exit = List.of(HudPrompt.Row.of(
                    KeyNames.of(mc.options.keyShift), Component.translatable("pwp_ui_game.vehicle.exit")));
            Rect ctx = z.context();
            int ew = HudPrompt.actionWidth(f, null, exit);
            int eh = HudPrompt.actionHeight(f, null, exit.size(), -1F);
            Rect exitR =
                    Rect.of(Math.round(ctx.centerX() - ew * s / 2F), ctx.y(), Math.round(ew * s), Math.round(eh * s));
            if (exitR.intersects(seatsR))
                exitR = Rect.of(
                        col.right() - exitR.w(),
                        seatsR.y() - Math.round(Spacing.XS * s) - exitR.h(),
                        exitR.w(),
                        exitR.h());
            HudDraw.begin(g, exitR.x(), exitR.y(), s);
            HudPrompt.action(g, f, 0, 0, null, exit, -1F, 1F);
            HudDraw.end(g);
        }

        /** Список отряда низ-лево (UI-32, Squad: номер и имя отряда зелёным, черта звена, роль, ник, состояние). */
        private void squadList(GuiGraphics g, HudZones z) {
            Font f = font;
            String[][] members = {
                {"A", "officer", longs() ? "VeryLongNicknameLeader" : "Maksym", ""},
                {"A", "medic", "Sgt. Boris", "down"},
                {"A", "rifleman", "alasady381", ""},
                {"B", "lmg", "HanzoStyle", "talk"},
                {"B", "lat", "RaMsiNo", ""},
                {"B", "rifleman", "Тучка", ""}
            };
            if (UiGallery.emptyData()) members = new String[][] {members[0]};
            if (UiGallery.maxRows()) {
                // «максимум строк»: полный отряд из 9 бойцов в двух звеньях
                String[][] full = new String[9][];
                for (int i = 0; i < 9; i++) {
                    String[] base = members[i % members.length];
                    full[i] = new String[] {
                        i < 5 ? "A" : "B", base[1], base[2] + (i >= members.length ? " " + (i + 1) : ""), base[3]
                    };
                }
                members = full;
            }
            float s = z.scale();
            Rect col = z.leftColumn();
            int rowH = f.lineHeight + 3;
            int w = 118;
            int h = Spacing.XS + f.lineHeight + Spacing.XS + members.length * rowH + Spacing.XXS;
            HudDraw.begin(g, col.x(), col.bottom() - h * s, s);
            HudDraw.plateBg(g, 0, 0, w, h, 1F);
            String head = "1  " + (longs() ? LONG_RU : "Альфа");
            UIDraw.text(
                    g,
                    f,
                    UIDraw.ellipsize(f, Component.literal(head), w - 2 * Spacing.XS),
                    Spacing.XS,
                    Spacing.XS,
                    Meaning.SQUAD_OWN,
                    true);
            int y = Spacing.XS + f.lineHeight + Spacing.XS;
            for (String[] m : members) {
                int ft = "B".equals(m[0]) ? Meaning.FIRETEAM_B : Meaning.SQUAD_OWN;
                g.fill(Spacing.XS, y, Spacing.XS + 2, y + rowH - 1, ft);
                WDraw.icon(g, WarfareIcon.PERSON, Spacing.XS + 4, y + 1, 8, PWPTheme.Text.SECONDARY);
                boolean down = "down".equals(m[3]);
                int nameColor = down ? PWPTheme.Text.DANGER : PWPTheme.Text.PRIMARY;
                Component nick = UIDraw.ellipsize(f, Component.literal(m[2]), w - 30);
                UIDraw.text(g, f, nick, Spacing.XS + 14, y + 1, nameColor, true);
                if ("talk".equals(m[3]))
                    WDraw.icon(g, WarfareIcon.CHAT, w - Spacing.XS - 8, y + 1, 8, Meaning.TEAM_TEXT);
                if (down) WDraw.icon(g, WarfareIcon.TARGET, w - Spacing.XS - 8, y + 1, 8, PWPTheme.Text.DANGER);
                y += rowH;
            }
            HudDraw.end(g);
        }

        /** Подсказка действия (лопата у постройки) в контекстной зоне и карточка запроса слева. */
        private void prompts(GuiGraphics g, HudZones z) {
            Minecraft mc = Minecraft.getInstance();
            Font f = font;
            float s = z.scale();
            Component title =
                    longs() ? Component.literal(LONG_RU) : Component.translatable("pwp_ui_game.demo.prompt.title");
            List<HudPrompt.Row> rows = List.of(
                    HudPrompt.Row.of(
                            KeyNames.of(mc.options.keyUse), Component.translatable("pwp_ui_game.demo.prompt.build")),
                    HudPrompt.Row.of(
                            KeyNames.of(mc.options.keyAttack),
                            Component.translatable("pwp_ui_game.demo.prompt.unbuild")));
            float progress = (System.currentTimeMillis() % 3000L) / 3000F;
            Rect ctx = z.context();
            int w = HudPrompt.actionWidth(f, title, rows);
            int h = HudPrompt.actionHeight(f, title, rows.size(), progress);
            HudDraw.begin(g, ctx.centerX() - w * s / 2F, ctx.bottom() - h * s, s);
            HudPrompt.action(g, f, 0, 0, title, rows, progress, 1F);
            HudDraw.end(g);
            Rect left = z.leftColumn();
            Component req = Component.translatable("pwp_ui_game.demo.request.title");
            Component who = Component.literal(longs() ? "VeryLongNicknameRequester" : "alasady381");
            HudDraw.begin(g, left.x(), left.y() + left.h() / 3F, s);
            HudPrompt.request(
                    g,
                    f,
                    0,
                    0,
                    HudTheme.REQUEST_W,
                    req,
                    who,
                    KeyNames.of(com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM.getOrCreate(
                            org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_UP)),
                    KeyNames.of(com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM.getOrCreate(
                            org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_DOWN)),
                    1F);
            HudDraw.end(g);
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }

    // ================================================================ радиальное меню 2

    /**
     * Радиальное меню 2 на фикстуре: «папка» (подуровень), длинные подписи (регрессия «Колючк/а»), пункт с причиной
     * отказа (подсказка сбоку), выключенный пункт, инфо центра.
     */
    static final class PreviewRadial extends WarfareRadialScreen {
        PreviewRadial() {
            super(Component.translatable("pwp_ui_game.demo.radial.title"));
        }

        private static Component t(String key) {
            return longs() ? Component.literal(LONG_RU) : Component.translatable("pwp_ui_game.demo.radial." + key);
        }

        @Override
        protected List<Entry> entries() {
            Runnable noop = () -> {};
            List<Entry> list = new ArrayList<>();
            list.add(Entry.of(t("defense"), WarfareIcon.SHIELD, noop).asFolder());
            list.add(Entry.of(t("wire"), WarfareIcon.WIRE, noop).detail(Component.literal("150")));
            list.add(Entry.of(t("sandbags"), WarfareIcon.WALL, noop).detail(Component.literal("0 / ∞")));
            list.add(Entry.of(t("hmg"), WarfareIcon.GUN, noop)
                    .detail(Component.translatable("pwp_ui_game.demo.radial.need"))
                    .warn(true));
            list.add(new Entry(
                    t("crate"), WarfareIcon.CRATE, Component.literal("500"), PWPTheme.Colors.ACCENT, false, null));
            list.add(Entry.of(t("logistics"), WarfareIcon.RADIO, noop).asFolder());
            if (UiGallery.emptyData()) return List.of(list.get(0));
            return list;
        }

        @Override
        protected Component centerInfo() {
            return Component.translatable("pwp_ui_game.demo.radial.info");
        }

        @Override
        protected boolean hasBack() {
            return true;
        }
    }
}
