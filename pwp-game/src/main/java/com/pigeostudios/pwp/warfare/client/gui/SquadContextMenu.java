package com.pigeostudios.pwp.warfare.client.gui;

import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.gui.ui.WDraw;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.util.Parse;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Meaning;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.layout.MarkerMenuLayout;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Меню меток на карте (ПКМ по карте M и карте деплоя) «как Squad» — UI_SPEC UI-26, SQUAD_UI.md §23, кадр
 * G_1153_map_marker_menu. Раскладка — {@link MarkerMenuLayout} (pwp-logic, тест на окнах 854×480…4K).
 *
 * <pre>
 *                      +-------------------------+
 *                      | ▣ ПРИКАЗ: ДВИГАТЬСЯ     |   список группы — над её значком (не влез — под рядом,
 *                      | ▣ ПРИКАЗ: АТАКОВАТЬ     |   длинный — в несколько колонок, без обрезки)
 *                      +-------------------------+
 *   [командир][отряды][приказы][запросы] (•/корзина) [стрелка][пехота][техника][воздух][постройки]
 *    жёлтые (командир) зелёные  жёлтые               красные — враг
 *   имя наведённого значка — плашкой под рядом
 * </pre>
 *
 * Приказы (зелёные) и запросы (жёлтые) — раздельно (прежде один список «команда» из 12 пунктов). Ответ наружу не
 * менялся: {@code (категория, id)} с категориями {@code team} (приказы и запросы), {@code enemy}, {@code cmd_top},
 * {@code cmd_squads} — экраны карты и деплоя разбирают его как раньше.
 */
public class SquadContextMenu {

    public boolean visible;
    /** Точка клика (метку ставит вызывающий по своему клику). */
    public int x, y;

    private BiConsumer<String, String> cb;
    private Runnable deleteCallback;
    private boolean isCMD;
    /** Раскрытая группа (индекс значка) и наведённый значок; -1 — нет. */
    private int expanded = -1;

    private int hoverTile = -1;
    private int hoverRow = -1;
    private long closeTimer = -1;
    private float expandAnim;
    private List<Group> tiles = List.of();
    private int cmdIdForRender = -1;

    private static final int CLOSE_DELAY = 150;
    private static final float ANIM_SPEED = 0.18F;
    private static final int LIST_MIN_W = 110;

    /**
     * Значок первого уровня.
     *
     * @param category категория для обратного вызова
     * @param icon файл значка {@code textures/gui/map_icons/<icon>.png}
     * @param suffix цвет значков списка ({@code _g}, {@code _y}, {@code _r})
     * @param accent цвет смысла (линия над списком)
     * @param direct id для прямого клика по значку (без списка) или null
     */
    record Group(String id, String category, String icon, String suffix, int accent, String label, String direct) {}

    record Item(String id, String label) {
        /** Подпись: ключ перевода или готовая строка (имя отряда). */
        String text() {
            boolean key = label.startsWith("gui.") || label.startsWith("pwp_ui_radial.");
            String base = key ? Component.translatable(label).getString() : label;
            // способности командира — с готовностью («Авиаудар · 3:20» / «· готово»)
            String ability = label.startsWith("gui.pwpwarfare.map.menu.cmd_")
                    ? com.pigeostudios.pwp.warfare.client.CommanderClient.abilityOfMapIcon(id)
                    : null;
            return ability == null
                    ? base
                    : base + " · " + com.pigeostudios.pwp.warfare.client.CommanderClient.readyText(ability);
        }
    }

    private static final String M = "gui.pwpwarfare.map.menu.";
    private static final String R = "pwp_ui_radial.marker.";

    private static final Group CMD =
            new Group("cmd_top", "cmd_top", "player_self_y", "_y", WTheme.CTX_CMD, R + "commander", null);
    private static final Group SQUADS =
            new Group("cmd_squads", "cmd_squads", "player_circle_y", "_y", WTheme.CTX_CMD, R + "squads", null);
    private static final Group ORDERS =
            new Group("orders", "team", "marker_move", "_g", Meaning.SQUAD_OWN, R + "orders", null);
    private static final Group REQUESTS =
            new Group("requests", "team", "supply_request_marker", "_y", Meaning.REQUEST, R + "requests", null);
    private static final Group CENTER = new Group("center", null, null, null, 0, R + "point", null);
    private static final Group ENEMY_ARROW =
            new Group("enemy_arrow", "enemy", "arrow_r", "_r", WTheme.MARKER_ENEMY, R + "enemy.arrow", "arrow");
    private static final Group ENEMY_INF =
            new Group("enemy_infantry", "enemy", "infantry_r", "_r", WTheme.MARKER_ENEMY, R + "enemy.infantry", null);
    private static final Group ENEMY_VEH =
            new Group("enemy_vehicles", "enemy", "light_veh_r", "_r", WTheme.MARKER_ENEMY, R + "enemy.vehicles", null);
    private static final Group ENEMY_AIR =
            new Group("enemy_air", "enemy", "drone_r", "_r", WTheme.MARKER_ENEMY, R + "enemy.air", null);
    private static final Group ENEMY_STRUCT =
            new Group("enemy_structures", "enemy", "hab_r", "_r", WTheme.MARKER_ENEMY, R + "enemy.structures", null);

    /** Приказы отряду — та же система, что Y → приказы (звено лидера/FTL, метка в мире). */
    private static final List<Item> ORDER_ITEMS = List.of(
            new Item("order_move", M + "order_move"),
            new Item("order_attack", M + "order_attack"),
            new Item("order_defend", M + "order_defend"),
            new Item("order_build", M + "order_build"),
            new Item("player_self", M + "move_mark"));

    /** Запросы и разведметки команды — общая система с метками врага и споттингом. */
    private static final List<Item> REQUEST_ITEMS = List.of(
            new Item("art_request", M + "art_request"),
            new Item("fob_m", M + "fob"),
            new Item("hab_m", M + "hab"),
            new Item("mortar_m", M + "mortar"),
            new Item("ammo_m", M + "ammo"),
            new Item("repair_m", M + "repair"),
            new Item("pickup_m", M + "capture"));

    /** Командир: метки и способности (этап 3.5 перенесёт способности в панель поддержки). */
    private static final List<Item> CMD_ITEMS = List.of(
            new Item("player_self", M + "move_mark"),
            new Item("fob_m", M + "fob"),
            new Item("hab_m", M + "hab"),
            new Item("mortar_m", M + "mortar"),
            new Item("ammo_m", M + "ammo"),
            new Item("repair_m", M + "repair"),
            new Item("pickup_m", M + "capture"),
            new Item("logistic_m", M + "logistics"),
            new Item("transport_m", M + "transport"),
            new Item("drone", M + "cmd_uav"),
            new Item("transport_helo", M + "cmd_supply"),
            new Item("attack_helo", M + "cmd_cas"),
            new Item("mortar", M + "cmd_artillery"));

    /** Враг: слова вместо LAT/HAT/LTV/APC/IFV/HMG (UI_SPEC UI-26). */
    private static final List<Item> ENEMY_INF_ITEMS = List.of(
            new Item("infantry", M + "infantry"),
            new Item("mg", M + "mg"),
            new Item("marksman", M + "marksman"),
            new Item("lat", R + "lat"),
            new Item("hat", R + "hat"));

    private static final List<Item> ENEMY_VEH_ITEMS = List.of(
            new Item("light_veh", R + "ltv"),
            new Item("apc", R + "apc"),
            new Item("ifv", R + "ifv"),
            new Item("tank", M + "tank"),
            new Item("tracked_ifv", M + "tracked"),
            new Item("aaa", M + "aa"));

    private static final List<Item> ENEMY_AIR_ITEMS = List.of(
            new Item("drone", M + "drone"),
            new Item("transport_helo", M + "transport_helo"),
            new Item("attack_helo", M + "attack_helo"));

    private static final List<Item> ENEMY_STRUCT_ITEMS = List.of(
            new Item("hab", M + "hab"),
            new Item("hmg", R + "hmg"),
            new Item("mortar", M + "mortar"),
            new Item("mine", M + "mine"));

    private List<Item> items(Group g) {
        return switch (g.id()) {
            case "orders" -> ORDER_ITEMS;
            case "requests" -> REQUEST_ITEMS;
            case "cmd_top" -> CMD_ITEMS;
            case "cmd_squads" -> squadItems();
            case "enemy_infantry" -> ENEMY_INF_ITEMS;
            case "enemy_vehicles" -> ENEMY_VEH_ITEMS;
            case "enemy_air" -> ENEMY_AIR_ITEMS;
            case "enemy_structures" -> ENEMY_STRUCT_ITEMS;
            default -> List.of();
        };
    }

    // ───── Open ─────
    public void open(int mx, int my, BiConsumer<String, String> callback) {
        open(mx, my, false, callback, null);
    }

    public void open(int mx, int my, boolean isCMD, BiConsumer<String, String> callback) {
        if (isCMD) com.pigeostudios.pwp.warfare.client.CommanderClient.request();
        open(mx, my, isCMD, callback, null);
    }

    public void open(int mx, int my, boolean isCMD, BiConsumer<String, String> callback, Runnable deleteCb) {
        x = mx;
        y = my;
        visible = true;
        cb = callback;
        this.isCMD = isCMD;
        this.deleteCallback = deleteCb;
        List<Group> t = new ArrayList<>();
        if (isCMD) {
            t.add(CMD);
            t.add(SQUADS);
        }
        t.add(ORDERS);
        t.add(REQUESTS);
        t.add(CENTER);
        t.add(ENEMY_ARROW);
        t.add(ENEMY_INF);
        t.add(ENEMY_VEH);
        t.add(ENEMY_AIR);
        t.add(ENEMY_STRUCT);
        tiles = t;
        expanded = -1;
        hoverTile = -1;
        hoverRow = -1;
        closeTimer = -1;
        expandAnim = 0;
    }

    public void close() {
        visible = false;
        expanded = -1;
        expandAnim = 0;
        closeTimer = -1;
        deleteCallback = null;
    }

    // ───── Отряды (командир) ─────
    private List<Item> squadItems() {
        var p = Minecraft.getInstance().player;
        if (p == null) return List.of();
        String team = p.getTeam() != null ? p.getTeam().getName() : "";
        boolean isBlue = team.toUpperCase(Locale.ROOT).contains("BLUE");
        cmdIdForRender = isBlue ? ClientData.blueCMDId : ClientData.redCMDId;
        List<WarfareWorldData.Squad> sqs = new ArrayList<>();
        for (var s : ClientData.clientSquads) if (s.team.equalsIgnoreCase(team)) sqs.add(s);
        sqs.sort(Comparator.comparingInt(s -> s.id));
        List<Item> result = new ArrayList<>();
        for (int i = 0; i < sqs.size(); i++) {
            var s = sqs.get(i);
            result.add(new Item(String.valueOf(s.id), (i + 1) + "  " + s.name));
        }
        return result;
    }

    // ───── Раскладка ─────
    private int screenW() {
        return Minecraft.getInstance().getWindow().getGuiScaledWidth();
    }

    private int screenH() {
        return Minecraft.getInstance().getWindow().getGuiScaledHeight();
    }

    private int centerIndex() {
        return tiles.indexOf(CENTER);
    }

    private MarkerMenuLayout.Row row() {
        int c = centerIndex();
        return MarkerMenuLayout.row(screenW(), screenH(), x, y, c, tiles.size() - c - 1);
    }

    /** Список группы: колонки (длинный список не режется экраном — встаёт в несколько колонок). */
    private record Popup(Rect rect, int cols, int perCol, int colW, int rowH) {
        int index(double mx, double my, int count) {
            if (!rect.contains(mx, my)) return -1;
            int c = (int) ((mx - rect.x()) / colW);
            int r = (int) ((my - rect.y() - 2) / rowH);
            if (c < 0 || c >= cols || r < 0 || r >= perCol) return -1;
            int i = c * perCol + r;
            return i < count ? i : -1;
        }
    }

    private Popup popup(MarkerMenuLayout.Row row, int tile) {
        if (tile < 0 || tile >= tiles.size()) return null;
        List<Item> its = items(tiles.get(tile));
        if (its.isEmpty()) return null;
        Font f = Minecraft.getInstance().font;
        int h = screenH(), w = screenW();
        int rowH = MarkerMenuLayout.listRow(h);
        int icon = rowH - 4;
        int maxLabel = 0;
        for (Item it : its) maxLabel = Math.max(maxLabel, f.width(caps(it.text())));
        int colW = Math.max(LIST_MIN_W, Spacing.XS + icon + Spacing.XS + maxLabel + Spacing.SM);
        int perCol = Math.min(its.size(), MarkerMenuLayout.maxRows(row, h));
        int cols = (its.size() + perCol - 1) / perCol;
        // не шире экрана: колонка ужимается, подпись тогда переносится не будет — сокращается словарём ключей
        colW = Math.min(colW, (w - 2 * MarkerMenuLayout.EDGE) / Math.max(1, cols));
        Rect r = MarkerMenuLayout.popup(row, tile, cols * colW, perCol * rowH + 2, w, h);
        return new Popup(r, cols, perCol, colW, rowH);
    }

    private static String caps(String s) {
        return s.toUpperCase(Locale.ROOT);
    }

    // ───── Hover ─────
    public void updateHover(int mx, int my, boolean skipState) {
        if (!visible) return;
        MarkerMenuLayout.Row row = row();
        hoverTile = -1;
        hoverRow = -1;
        Popup p = expanded >= 0 ? popup(row, expanded) : null;
        if (p != null) {
            hoverRow = p.index(mx, my, items(tiles.get(expanded)).size());
            if (p.rect().contains(mx, my)) {
                closeTimer = -1;
                return; // над списком — он главнее значков под ним
            }
        }
        for (int i = 0; i < tiles.size(); i++)
            if (row.tile(i).contains(mx, my)) {
                hoverTile = i;
                break;
            }
        if (hoverTile >= 0) {
            closeTimer = -1;
            Group g = tiles.get(hoverTile);
            if (hoverTile != expanded) {
                expanded = items(g).isEmpty() ? -1 : hoverTile;
                expandAnim = 0;
            }
        } else if (expanded >= 0 && closeTimer < 0) closeTimer = System.currentTimeMillis();
    }

    // ───── Click ─────
    public boolean mouseClicked(double mx, double my, int btn) {
        if (!visible || btn != 0) return false;
        MarkerMenuLayout.Row row = row();
        Popup p = expanded >= 0 ? popup(row, expanded) : null;
        if (p != null) {
            Group g = tiles.get(expanded);
            List<Item> its = items(g);
            int i = p.index(mx, my, its.size());
            if (i >= 0) {
                cb.accept(g.category(), its.get(i).id());
                close();
                return true;
            }
            if (p.rect().contains(mx, my)) return true;
        }
        for (int i = 0; i < tiles.size(); i++) {
            if (!row.tile(i).contains(mx, my)) continue;
            Group g = tiles.get(i);
            if (g == CENTER) {
                if (deleteCallback != null) {
                    deleteCallback.run();
                    close();
                }
                return true;
            }
            if (g.direct() != null) {
                cb.accept(g.category(), g.direct());
                close();
                return true;
            }
            expanded = i; // клик по значку группы — раскрыть (на тачпаде без наведения)
            return true;
        }
        close();
        return false;
    }

    // ───── Render ─────
    public void render(GuiGraphics g, int mx, int my) {
        if (!visible) return;
        var pose = g.pose();
        pose.pushPose();
        pose.translate(0, 0, 300);
        updateHover(mx, my, false);
        long now = System.currentTimeMillis();
        if (expanded >= 0 && closeTimer > 0 && now - closeTimer > CLOSE_DELAY) {
            expanded = -1;
            closeTimer = -1;
        }
        expandAnim = expanded >= 0 ? Math.min(1, expandAnim + ANIM_SPEED) : 0;
        Font f = Minecraft.getInstance().font;
        MarkerMenuLayout.Row row = row();

        // точка клика — маленький ромб на самом клике (ряд мог сдвинуться от края)
        UIDraw.rect(g, Rect.of(x - 1, y - 1, 3, 3), PWPTheme.Text.HEADING);

        for (int i = 0; i < tiles.size(); i++) drawTile(g, row.tile(i), tiles.get(i), i == hoverTile, i == expanded);

        Popup p = expanded >= 0 ? popup(row, expanded) : null;
        if (p != null && expandAnim > 0.01F) drawPopup(g, f, p, tiles.get(expanded));
        else if (hoverTile >= 0) drawTileName(g, f, row, hoverTile);
        pose.popPose();
    }

    private void drawTile(GuiGraphics g, Rect r, Group gr, boolean hov, boolean open) {
        UIDraw.rect(g, r, hov || open ? 0xF0262421 : WTheme.CTX_BG);
        if (gr == CENTER) {
            if (deleteCallback != null) {
                int is = r.w() - 6;
                WDraw.icon(
                        g,
                        WarfareIcon.TRASH,
                        r.x() + 3,
                        r.y() + 3,
                        is,
                        hov ? WTheme.STATUS_BAD : Colors.withAlpha(WTheme.STATUS_BAD, 0xB0));
            } else {
                UIDraw.rect(g, Rect.of(r.centerX() - 1, r.centerY() - 1, 3, 3), PWPTheme.Text.HEADING);
                UIDraw.outline(
                        g, Rect.of(r.centerX() - 3, r.centerY() - 3, 7, 7), Colors.withAlpha(Colors.ACCENT, 0x99));
            }
            return;
        }
        int is = r.w() - 4;
        g.blit(
                new ResourceLocation("pwpwarfare", "textures/gui/map_icons/" + gr.icon() + ".png"),
                r.x() + 2,
                r.y() + 2,
                0,
                0,
                is,
                is,
                is,
                is);
        // выбор — черта 2 px цветом смысла под значком (свод, раздел 21)
        if (open) g.fill(r.x(), r.bottom() - 2, r.right(), r.bottom(), gr.accent());
    }

    /** Имя наведённого значка — плашкой под рядом (значки первого уровня без подписей, как в Squad). */
    private void drawTileName(GuiGraphics g, Font f, MarkerMenuLayout.Row row, int tile) {
        Group gr = tiles.get(tile);
        if (gr == CENTER && deleteCallback == null) return;
        Component name = Component.translatable(gr == CENTER ? R + "delete" : gr.label());
        int w = f.width(name) + 2 * Spacing.XS;
        int h = f.lineHeight + 2 * Spacing.XXS + 1;
        Rect t = row.tile(tile);
        int sx = Math.max(MarkerMenuLayout.EDGE, Math.min(t.x(), screenW() - MarkerMenuLayout.EDGE - w));
        int sy = row.row().bottom() + MarkerMenuLayout.GAP;
        if (sy + h > screenH() - MarkerMenuLayout.EDGE) sy = row.row().y() - MarkerMenuLayout.GAP - h;
        Rect r = Rect.of(sx, sy, w, h);
        UIDraw.rect(g, r, WTheme.CTX_BG);
        UIDraw.text(g, f, name, r.x() + Spacing.XS, r.y() + Spacing.XXS + 1, PWPTheme.Text.PRIMARY, true);
    }

    private void drawPopup(GuiGraphics g, Font f, Popup p, Group gr) {
        Rect r = p.rect();
        UIDraw.rect(g, r, WTheme.CTX_BG);
        g.fill(r.x(), r.y(), r.right(), r.y() + 2, gr.accent()); // цвет смысла — тонкой линией сверху
        List<Item> its = items(gr);
        int icon = p.rowH() - 4;
        for (int i = 0; i < its.size(); i++) {
            int c = i / p.perCol(), rr = i % p.perCol();
            Rect cell = Rect.of(r.x() + c * p.colW(), r.y() + 2 + rr * p.rowH(), p.colW(), p.rowH());
            boolean ho = i == hoverRow;
            if (ho) {
                UIDraw.rect(g, cell, WTheme.ROW_HOVER);
                UIDraw.accentBar(g, cell.x(), cell.y(), cell.h(), Spacing.ACCENT_BAR, Colors.ACCENT);
            }
            Item it = its.get(i);
            int tx = cell.x() + Spacing.XS;
            if ("cmd_squads".equals(gr.id())) {
                int sid = Parse.intOr(it.id(), -1);
                int numColor = sid == cmdIdForRender ? WTheme.CTX_CMD : Meaning.SQUAD_OWN;
                UIDraw.rect(g, Rect.of(tx, cell.y() + 2, icon, icon), Colors.withAlpha(numColor, 0x40));
                String num = it.label().split(" ", 2)[0];
                UIDraw.text(
                        g,
                        f,
                        Component.literal(num),
                        tx + (icon - f.width(num)) / 2,
                        cell.y() + (p.rowH() - 8) / 2,
                        numColor,
                        true);
                String name = it.label().contains("  ")
                        ? it.label().substring(it.label().indexOf("  ") + 2)
                        : "";
                UIDraw.text(
                        g,
                        f,
                        UIDraw.ellipsize(f, Component.literal(caps(name)), p.colW() - icon - 3 * Spacing.XS),
                        tx + icon + Spacing.XS,
                        cell.y() + (p.rowH() - 8) / 2,
                        ho ? PWPTheme.Text.HEADING : PWPTheme.Text.SECONDARY,
                        true);
                continue;
            }
            String id = it.id().endsWith("_m") ? it.id().substring(0, it.id().length() - 2) : it.id();
            g.blit(
                    new ResourceLocation(
                            "pwpwarfare",
                            "textures/gui/map_icons/" + com.pigeostudios.pwp.warfare.map.MapIcons.file(id, gr.suffix())
                                    + ".png"),
                    tx,
                    cell.y() + 2,
                    0,
                    0,
                    icon,
                    icon,
                    icon,
                    icon);
            // колонка ужата экраном только у списка командира на минимальном окне (этап 3.5 уносит его в панель
            // поддержки) — там лучше «…», чем наезд на соседнюю колонку
            UIDraw.text(
                    g,
                    f,
                    UIDraw.ellipsize(f, Component.literal(caps(it.text())), p.colW() - icon - 3 * Spacing.XS),
                    tx + icon + Spacing.XS,
                    cell.y() + (p.rowH() - 8) / 2,
                    ho ? PWPTheme.Text.HEADING : PWPTheme.Text.SECONDARY,
                    true);
        }
    }
}
