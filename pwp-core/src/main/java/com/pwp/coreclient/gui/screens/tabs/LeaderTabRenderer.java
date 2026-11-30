package com.pwp.coreclient.gui.screens.tabs;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Animations;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.network.ClientResponseCache;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UIMath;
import com.pwp.coreclient.ui.UIScrollList;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * Вкладка «Лидеры»: полоса «Вы: №N» (если я есть в ответе core — он отдаёт только верх таблицы; баннер «ЛИДЕР»
 * дублировал строку №1 и убран), переключатель метрики (кнопки-«пилюли»: активная — заливкой акцента, остальные —
 * светлым текстом; не влезают в строку — «‹ МЕТРИКА ›»), таблица с прокруткой.
 * Колонки фиксированной ширины (#, значение, K/D, Win%) + гибкое имя; на узком экране
 * K/D и Win% скрываются. Своя строка подсвечена. Данные — ответ DataRequest "leaderboard".
 */
public class LeaderTabRenderer implements LobbyTabView {

    public enum State {
        LOADING,
        LOADED,
        /** Сервер статистики (core) не ответил: ответ без данных или нет ответа {@link #TIMEOUT_MS}. */
        UNAVAILABLE
    }

    private static final long TIMEOUT_MS = 8000;
    private long requestedAt;

    private static final String[] CAT_KEYS = {
        "score", "kills", "kd", "wins", "winrate", "captures", "damage", "healing", "playtime"
    };

    static final class Entry implements Comparable<Entry> {
        final String name, uuid;
        /** Этап 8: надетые титул (skinId + запасной текст) и значок нашивки — из ответа core. */
        final String title, titleName, patch;

        final int kills, deaths, wins, losses, captures, revives, vehicleKills;
        final int damage, healing, score, playtimeSec, kd100, wr100;
        int catVal;

        Entry(JsonObject json) {
            JsonObject p = json.has("player") ? json.getAsJsonObject("player") : json;
            JsonObject s = json.has("stats") ? json.getAsJsonObject("stats") : json;
            name = p.has("nickname") ? p.get("nickname").getAsString() : "—";
            uuid = p.has("uuid") ? p.get("uuid").getAsString() : "";
            title = com.pwp.cosmetics.client.CosmeticBadges.str(json, "title");
            titleName = com.pwp.cosmetics.client.CosmeticBadges.str(json, "titleName");
            patch = com.pwp.cosmetics.client.CosmeticBadges.str(json, "patch");
            kills = getInt(s, "kills");
            deaths = getInt(s, "deaths");
            wins = getInt(s, "wins");
            losses = getInt(s, "losses");
            captures = getInt(s, "captures");
            revives = getInt(s, "revives");
            vehicleKills = getInt(s, "vehicleKills");
            damage = getInt(s, "damageDealt");
            healing = getInt(s, "healingDone");
            playtimeSec = getInt(s, "playtimeSeconds");
            score = kills * 100 + vehicleKills * 150 + captures * 200 + revives * 75 + healing;
            kd100 = deaths > 0 ? (int) (kills * 1000f / deaths) : (kills * 1000);
            wr100 = (wins + losses) > 0 ? (int) (wins * 10000f / (wins + losses)) : 0;
        }

        @Override
        public int compareTo(Entry o) {
            return Integer.compare(o.catVal, this.catVal);
        }

        private static int getInt(JsonObject o, String k) {
            return o.has(k) ? o.get(k).getAsInt() : 0;
        }

        String kd() {
            return String.format("%.2f", deaths > 0 ? kills / (double) deaths : (double) kills);
        }

        String winrate() {
            return (wins + losses) > 0 ? String.format("%.0f%%", wins * 100f / (wins + losses)) : "0%";
        }
    }

    private LobbyBackend backend = LobbyBackend.NETWORK;
    /** Источник ответа: в игре — кэш ответа сервера; в тест-стенде — фикстура. */
    private Supplier<JsonObject> source = () -> ClientResponseCache.leaderboardData;

    private Runnable consumeSource = () -> ClientResponseCache.leaderboardData = null;
    /** Свой uuid — подсветка строки и полоса «Вы: №N»; в тест-стенде — из фикстуры. */
    private Supplier<String> myUuid = () -> {
        var p = Minecraft.getInstance().player;
        return p != null ? p.getStringUUID() : null;
    };

    private State state = State.LOADING;
    private final List<Entry> entries = new ArrayList<>();
    private int sortCat = 0;
    private long shownAt = System.currentTimeMillis();

    private final UILayer layer = new UILayer();
    private final List<UIButton> pills = new ArrayList<>();
    private UIButton catLabel;
    private final UIScrollList<Entry> table = new UIScrollList<>(0, 0, 0, 0, Spacing.LEADER_ROW_H, this::renderRow);
    private Rect area = Rect.of(0, 0, 0, 0);
    private Rect topR = area, headerR = area, bodyR = area;
    private boolean wideColumns;

    public void setBackend(LobbyBackend backend) {
        this.backend = backend;
    }

    /** Тест-стенд: данные из фикстуры (null — «пусто»), без запросов на сервер. */
    public void setPreviewSource(Supplier<JsonObject> source) {
        this.source = source;
        this.consumeSource = () -> {};
    }

    /** Тест-стенд: «свой» uuid (в игре — текущий игрок). */
    public void setMyUuid(Supplier<String> uuid) {
        this.myUuid = uuid;
    }

    private boolean isMe(Entry e) {
        String me = myUuid.get();
        return me != null && !e.uuid.isEmpty() && e.uuid.equalsIgnoreCase(me);
    }

    /** Мой индекс в текущей сортировке; нет в ответе (core отдаёт только верх таблицы) — -1. */
    private int myIndex() {
        for (int i = 0; i < entries.size(); i++) if (isMe(entries.get(i))) return i;
        return -1;
    }

    public void requestData(String orderBy, int page) {
        state = State.LOADING;
        requestedAt = System.currentTimeMillis();
        entries.clear();
        table.setItems(entries);
        backend.requestLeaderboard(orderBy, page);
    }

    public void tick() {
        if (state != State.LOADING) return;
        JsonObject data = source.get();
        if (data == null) {
            if (System.currentTimeMillis() - requestedAt > TIMEOUT_MS) state = State.UNAVAILABLE;
            return;
        }
        if (data.has(ClientResponseCache.ERROR_KEY)) {
            state = State.UNAVAILABLE;
            consumeSource.run();
            return;
        }
        JsonArray players = data.has("players") ? data.getAsJsonArray("players") : new JsonArray();
        entries.clear();
        for (JsonElement e : players) entries.add(new Entry(e.getAsJsonObject()));
        state = State.LOADED;
        consumeSource.run();
        sortBy(sortCat);
        // полоса «Вы: №N» — только если я есть в ответе; иначе её место отдаётся таблице
        if ((myIndex() >= 0) != (topR.h() > 0) && area.w() > 0) rebuild();
    }

    private void sortBy(int cat) {
        sortCat = cat;
        for (Entry e : entries) {
            e.catVal = switch (cat) {
                case 1 -> e.kills;
                case 2 -> e.kd100;
                case 3 -> e.wins;
                case 4 -> e.wr100;
                case 5 -> e.captures;
                case 6 -> e.damage;
                case 7 -> e.healing;
                case 8 -> e.playtimeSec;
                default -> e.score;
            };
        }
        Collections.sort(entries);
        table.setItems(entries);
        // активная метрика — заливкой акцента, остальные — светлым текстом на стекле (раньше GHOST сливался с фоном)
        for (int i = 0; i < pills.size(); i++) {
            pills.get(i).style(i == cat ? UIButton.Style.ACCENT : UIButton.Style.DARK);
        }
        if (catLabel != null) catLabel.label(catName(cat));
    }

    private static Component catName(int cat) {
        return Component.translatable("pwp_core.lobby.leaders.cat." + CAT_KEYS[cat]);
    }

    // ================================================================ раскладка

    @Override
    public void layout(Rect area) {
        this.area = area;
        rebuild();
    }

    @Override
    public void onShow() {
        shownAt = System.currentTimeMillis();
    }

    private void rebuild() {
        layer.clear();
        pills.clear();
        catLabel = null;
        Font font = PWPTheme.Fonts.display();
        boolean compact = area.h() < Spacing.LOBBY_COMPACT_H;
        // вместо баннера «ЛИДЕР» (дубль строки №1) — полоса «Вы: №N», если я есть в ответе
        boolean me = state == State.LOADED && myIndex() >= 0;
        int topH = me ? font.lineHeight + 2 * Spacing.XS + 2 : 0;
        int pillH = Math.max(Spacing.LEADER_PILL_H, font.lineHeight + 2 * Spacing.XS);
        Rect[] col = Flow.column(
                area,
                0,
                Flow.Justify.START,
                topH,
                me ? (compact ? Spacing.XS : Spacing.SM) : 0,
                pillH,
                Spacing.SM,
                font.lineHeight,
                Spacing.XXS,
                Flow.flex(1));
        topR = col[0];
        Rect pillRow = col[2];
        headerR = col[4];
        bodyR = col[6];

        // пилюли в одну строку, если влезают; иначе «‹ категория ›»
        int[] widths = new int[CAT_KEYS.length];
        for (int i = 0; i < CAT_KEYS.length; i++) widths[i] = font.width(catName(i)) + 2 * Spacing.SM;
        if (Flow.naturalLength(Spacing.XXS, widths) <= pillRow.w()) {
            // слева, по краю таблицы (раньше по центру — «сдвинуты вправо»)
            Rect[] cells = Flow.row(pillRow, Spacing.XXS, Flow.Justify.START, widths);
            for (int i = 0; i < CAT_KEYS.length; i++) {
                final int cat = i;
                UIButton b = new UIButton(catName(i), () -> sortBy(cat))
                        .style(i == sortCat ? UIButton.Style.ACCENT : UIButton.Style.DARK);
                b.setBounds(cells[i]);
                pills.add(layer.add(b));
            }
        } else {
            int arrow = pillH + Spacing.XS;
            Rect[] cells = Flow.row(pillRow, Spacing.XXS, Flow.Justify.START, arrow, Flow.flex(1), arrow);
            UIButton prev = new UIButton(
                            Component.literal("‹"), () -> sortBy((sortCat + CAT_KEYS.length - 1) % CAT_KEYS.length))
                    .style(UIButton.Style.DARK);
            UIButton next = new UIButton(Component.literal("›"), () -> sortBy((sortCat + 1) % CAT_KEYS.length))
                    .style(UIButton.Style.DARK);
            catLabel = new UIButton(catName(sortCat), () -> sortBy((sortCat + 1) % CAT_KEYS.length))
                    .style(UIButton.Style.ACCENT);
            prev.setBounds(cells[0]);
            catLabel.setBounds(cells[1]);
            next.setBounds(cells[2]);
            layer.add(prev);
            layer.add(catLabel);
            layer.add(next);
        }
        table.setBounds(bodyR);
        layer.add(table);
        wideColumns = bodyR.w() >= Spacing.LEADER_WIDE_MIN_W;
    }

    /** Колонки строки: #, имя (гибкое), значение, [K/D, Win%]. */
    private Rect[] columns(Rect row) {
        Font font = PWPTheme.Fonts.display();
        int rank = font.width("000") + Spacing.SM;
        int val = font.width("00 000 000");
        int small = font.width("00.00") + Spacing.SM;
        Rect in = row.inset(Spacing.XS, 0);
        return wideColumns
                ? Flow.row(in, Spacing.SM, Flow.Justify.START, rank, Flow.flex(1), val, small, small)
                : Flow.row(in, Spacing.SM, Flow.Justify.START, rank, Flow.flex(1), val);
    }

    // ================================================================ рисование

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        Font font = PWPTheme.Fonts.display();
        float fade = UIMath.stagger(System.currentTimeMillis() - shownAt, 0, 0, 0, Animations.ENTER);
        if (state == State.LOADING) {
            UIDraw.emptyState(g, font, area, UIIcon.INFO, Component.translatable("pwp_core.ui.loading"), null, fade);
            return;
        }
        if (state == State.UNAVAILABLE) {
            UIDraw.emptyState(
                    g,
                    font,
                    area,
                    UIIcon.INFO,
                    Component.translatable("pwp_core.lobby.leaders.unavailable"),
                    Component.translatable("pwp_core.profile.unavailable_hint"),
                    fade);
            return;
        }
        if (entries.isEmpty()) {
            UIDraw.emptyState(
                    g,
                    font,
                    area,
                    UIIcon.PROFILE,
                    Component.translatable("pwp_core.lobby.leaders.empty"),
                    Component.translatable("pwp_core.lobby.leaders.empty_hint"),
                    fade);
            return;
        }
        int mine = myIndex();
        if (topR.h() > 0 && mine >= 0) renderMe(g, font, mine, entries.get(mine), fade);
        renderHeader(g, font, fade);
        var win = Minecraft.getInstance().getWindow();
        layer.render(g, mx, my, pt, win.getGuiScaledWidth(), win.getGuiScaledHeight());
    }

    /** Полоса «Вы: №N · метрика: значение» — где я в таблице по выбранной метрике (строка в таблице — подсвечена). */
    private void renderMe(GuiGraphics g, Font font, int index, Entry me, float fade) {
        UIDraw.rect(g, topR, UIDraw.fade(Styles.Control.BG_SELECTED, fade));
        UIDraw.outline(g, topR, UIDraw.fade(Colors.ACCENT_DIM, fade));
        UIDraw.accentBar(
                g,
                topR.x(),
                topR.y(),
                topR.h(),
                Spacing.ACCENT_BAR_SELECTED,
                UIDraw.fade(Styles.Control.ACCENT_BAR, fade));
        Rect in = topR.inset(Spacing.SM + Spacing.ACCENT_BAR_SELECTED, 0, Spacing.SM, 0);
        int ty = in.y() + (in.h() - font.lineHeight) / 2 + 1;
        Component value = Component.translatable(
                "pwp_core.lobby.leaders.you_value", catName(sortCat), formatCatValue(sortCat, me));
        int vw = Math.min(font.width(value), in.w() / 2);
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, value, vw),
                in.right() - vw,
                ty,
                UIDraw.fade(PWPTheme.Text.ACCENT, fade),
                true);
        Component rank = Component.translatable("pwp_core.lobby.leaders.you", index + 1);
        int room = in.w() - vw - Spacing.SM;
        Component shownRank = UIDraw.ellipsize(font, rank, room);
        UIDraw.text(g, font, shownRank, in.x(), ty, UIDraw.fade(PWPTheme.Text.ACCENT, fade), true);
        int nx = in.x() + font.width(shownRank) + Spacing.SM;
        if (in.x() + room - nx > font.width("…") * 3) {
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, Component.literal(me.name), in.x() + room - nx),
                    nx,
                    ty,
                    UIDraw.fade(PWPTheme.Text.HEADING, fade),
                    false);
        }
    }

    private void renderHeader(GuiGraphics g, Font font, float fade) {
        // ширина — как у строк таблицы (полоса прокрутки — только когда строки не влезают), иначе K/D и Win% «гуляют»
        boolean scrolls = entries.size() * Spacing.LEADER_ROW_H > bodyR.h();
        Rect[] c = columns(headerR.withWidth(bodyR.w() - (scrolls ? Spacing.SCROLLBAR_WIDTH + Spacing.XXS : 0)));
        int color = UIDraw.fade(PWPTheme.Text.CAPTION, fade);
        UIDraw.text(g, font, Component.literal("#"), c[0].x(), headerR.y(), color, false);
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, Component.translatable("pwp_core.lobby.leaders.player"), c[1].w()),
                c[1].x(),
                headerR.y(),
                color,
                false);
        rightText(g, font, UIDraw.ellipsize(font, catName(sortCat), c[2].w()), c[2], headerR.y(), color);
        if (c.length > 3) {
            rightText(g, font, Component.literal("K/D"), c[3], headerR.y(), color);
            rightText(g, font, Component.literal("Win%"), c[4], headerR.y(), color);
        }
        UIDraw.hline(
                g, headerR.x(), headerR.right(), headerR.bottom() + 1, UIDraw.fade(Styles.Glass.HEADER_DIVIDER, fade));
    }

    private static void rightText(GuiGraphics g, Font font, Component t, Rect col, int y, int color) {
        UIDraw.text(g, font, t, col.right() - font.width(t), y, color, false);
    }

    private void renderRow(GuiGraphics g, Entry e, int x, int y, int w, int h, boolean hovered, boolean selected) {
        Font font = PWPTheme.Fonts.display();
        int index = entries.indexOf(e);
        Rect row = Rect.of(x, y, w, h);
        boolean me = isMe(e);
        if (me) {
            UIDraw.rect(g, row, Styles.Control.BG_SELECTED);
            UIDraw.outline(g, row, Colors.ACCENT_DIM);
            UIDraw.accentBar(g, x, y, h, Spacing.ACCENT_BAR_SELECTED, Styles.Control.ACCENT_BAR);
        } else if (hovered) {
            UIDraw.rect(g, row, Styles.Control.BG_HOVER);
        } else if (index % 2 == 0) {
            UIDraw.rect(g, row, Styles.Control.BG_DISABLED);
        }
        Rect[] c = columns(row);
        int ty = y + (h - font.lineHeight) / 2 + 1;
        int rank = index + 1;
        int rc =
                switch (rank) {
                    case 1 -> PWPTheme.Colors.RARITY_LEGENDARY;
                    case 2 -> PWPTheme.Text.HEADING;
                    case 3 -> PWPTheme.Colors.ACCENT_SOFT;
                    default -> PWPTheme.Text.CAPTION;
                };
        UIDraw.text(g, font, Component.literal(String.valueOf(rank)), c[0].x(), ty, rc, false);
        // ник — главный; нашивке оставляем место, титул — сколько влезет после ника
        int patchW = e.patch.isEmpty() ? 0 : font.lineHeight + Spacing.XS;
        Component nameC = UIDraw.ellipsize(font, Component.literal(e.name), c[1].w() - patchW);
        UIDraw.text(g, font, nameC, c[1].x(), ty, me ? PWPTheme.Text.ACCENT : PWPTheme.Text.BODY, false);
        int bx = c[1].x() + font.width(nameC) + Spacing.XS;
        com.pwp.cosmetics.client.CosmeticBadges.draw(
                g, font, bx, ty, e.title, e.titleName, e.patch, c[1].right() - bx, PWPTheme.Text.MUTED);
        rightText(
                g,
                font,
                UIDraw.ellipsize(font, Component.literal(formatCatValue(sortCat, e)), c[2].w()),
                c[2],
                ty,
                PWPTheme.Text.BODY);
        if (c.length > 3) {
            rightText(g, font, Component.literal(e.kd()), c[3], ty, Colors.TEXT_SECONDARY);
            rightText(g, font, Component.literal(e.winrate()), c[4], ty, Colors.TEXT_SECONDARY);
        }
    }

    private static String formatCatValue(int cat, Entry e) {
        return switch (cat) {
            case 1 -> String.format("%,d", e.kills);
            case 2 -> e.kd();
            case 3 -> String.valueOf(e.wins);
            case 4 -> e.winrate();
            case 5 -> String.valueOf(e.captures);
            case 6 -> String.format("%,d", e.damage);
            case 7 -> String.format("%,d", e.healing);
            case 8 -> Component.translatable("pwp_core.lobby.leaders.hours", e.playtimeSec / 3600)
                    .getString();
            default -> String.format("%,d", e.score);
        };
    }

    // ================================================================ ввод

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        return state == State.LOADED && !entries.isEmpty() && layer.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        return layer.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        return layer.mouseScrolled(mx, my, delta);
    }
}
