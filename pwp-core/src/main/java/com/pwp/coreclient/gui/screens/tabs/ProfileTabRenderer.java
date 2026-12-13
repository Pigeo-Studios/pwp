package com.pwp.coreclient.gui.screens.tabs;

import com.google.gson.JsonObject;
import com.pwp.coreclient.PlayerData;
import com.pwp.coreclient.PlayerData.CachedProfile;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Animations;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.ui.UIAnim;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UIMath;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Grid;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * Вкладка «Профиль»: шапка (ник + уровень), ряд главных цифр крупно ({@link StatTile}: K/D, винрейт, матчи,
 * наиграно), под ним секции подробностей (бой / матчи / поддержка / техника) стеклянными панелями в 1–2 колонки
 * (раскладка «кирпичиком») на всю высоту: строки «ключ … значение» по одной (подписи целиком), по две — только если
 * иначе не влезает. Подробности прокручиваются колесом. Пустые
 * состояния: загрузка, профиль недоступен (нет ответа {@link #TIMEOUT_MS}). Данные — ответ
 * DataRequest "profile" из {@link PlayerData}.
 */
public class ProfileTabRenderer implements LobbyTabView {

    public enum State {
        LOADING,
        LOADED,
        UNAVAILABLE
    }

    /** Плитка главной цифры не уже — иначе ряд 2×2. */
    private static final int HERO_MIN_W = 80;

    /** Строка подробностей не выше — растяжка до низа экрана не превращает таблицу в «лесенку». */
    private static final int ROW_H_MAX = 18;

    /** Нет ответа дольше — показываем «профиль недоступен». */
    private static final long TIMEOUT_MS = 8000;

    private LobbyBackend backend = LobbyBackend.NETWORK;
    private Function<String, JsonObject> source = uuid -> {
        CachedProfile cp = PlayerData.get(java.util.UUID.fromString(uuid));
        return cp != null ? cp.data : null;
    };

    private State state = State.LOADING;
    private JsonObject profileData;
    private String currentUuid;
    private long requestedAt = System.currentTimeMillis();
    private long shownAt = System.currentTimeMillis();
    private Rect area = Rect.of(0, 0, 0, 0);
    private double scrollTarget;
    private final UIAnim scroll = new UIAnim(0F, 120, UIAnim.EASE_OUT_CUBIC);
    private int contentHeight;
    /** Высота прокручиваемой области подробностей (под главными цифрами). */
    private int viewH;
    /** Ссылка «Мой вид» в шапке своего профиля (пусто — чужой профиль или не нарисована). */
    private Rect looksR = Rect.of(0, 0, 0, 0);

    public void setBackend(LobbyBackend backend) {
        this.backend = backend;
    }

    /** Тест-стенд: профиль из фикстуры (null — «недоступен» после таймаута). */
    public void setPreviewSource(Function<String, JsonObject> source) {
        this.source = source;
    }

    public void requestProfile(String uuid) {
        currentUuid = uuid;
        state = State.LOADING;
        requestedAt = System.currentTimeMillis();
        backend.requestProfile();
    }

    public void tick() {
        if (state != State.LOADING || currentUuid == null) return;
        JsonObject data = source.apply(currentUuid);
        if (data != null) {
            profileData = data;
            state = State.LOADED;
        } else if (System.currentTimeMillis() - requestedAt > TIMEOUT_MS) {
            state = State.UNAVAILABLE;
        }
    }

    public State state() {
        return state;
    }

    @Override
    public void layout(Rect area) {
        this.area = area;
    }

    @Override
    public void onShow() {
        shownAt = System.currentTimeMillis();
    }

    // ================================================================ данные

    private record Section(String titleKey, List<Component[]> rows) {}

    private JsonObject stats() {
        return profileData.has("stats") ? profileData.getAsJsonObject("stats") : profileData;
    }

    /** Главные цифры сверху: K/D, винрейт, матчи, наиграно — {значение, подпись}. */
    private List<Component[]> heroes() {
        JsonObject st = stats();
        int kills = i(st, "kills"), deaths = i(st, "deaths"), matches = i(st, "matchesPlayed"), wins = i(st, "wins");
        List<Component[]> out = new ArrayList<>();
        out.add(hero(String.format("%.2f", deaths > 0 ? kills / (double) deaths : (double) kills), "kd"));
        out.add(hero(matches > 0 ? String.format("%.0f%%", wins * 100f / matches) : "0%", "winrate"));
        out.add(hero(String.valueOf(matches), "played"));
        out.add(hero(playtime(i(st, "playtimeSeconds")), "playtime"));
        return out;
    }

    private static Component[] hero(String value, String key) {
        return new Component[] {Component.literal(value), Component.translatable("pwp_core.profile.stat." + key)};
    }

    /** Подробности под главными цифрами (их самих здесь нет — не дублируем). */
    private List<Section> sections() {
        JsonObject st = stats();
        int kills = i(st, "kills"), matches = i(st, "matchesPlayed");
        List<Section> out = new ArrayList<>();
        out.add(new Section(
                "pwp_core.profile.section.combat",
                rows(
                        "kills", "" + kills,
                        "deaths", "" + i(st, "deaths"),
                        "assists", "" + i(st, "assists"),
                        "revives", "" + i(st, "revives"),
                        "vehicle_kills", "" + i(st, "vehicleKills"),
                        "captures", "" + i(st, "captures"),
                        "best_streak", "" + i(st, "bestKillStreak"),
                        "team_kills", "" + i(st, "teamKills"))));
        out.add(new Section(
                "pwp_core.profile.section.matches",
                rows(
                        "wins", "" + i(st, "wins"),
                        "losses", "" + i(st, "losses"),
                        "kills_per_match", matches > 0 ? String.format("%.1f", kills / (double) matches) : "0",
                        "best_win_streak", "" + i(st, "bestWinStreak"),
                        "win_streak", "" + i(st, "currentWinStreak"))));
        double longest = st.has("longestKill") ? st.get("longestKill").getAsDouble() : 0;
        out.add(new Section(
                "pwp_core.profile.section.support",
                rows(
                        "damage", String.format("%,d", i(st, "damageDealt")),
                        "healing", String.format("%,d", i(st, "healingDone")),
                        "supplies", "" + i(st, "suppliesDelivered"),
                        "longest_kill",
                                Component.translatable("pwp_core.profile.meters", Math.round(longest))
                                        .getString())));
        out.add(new Section(
                "pwp_core.profile.section.vehicles",
                rows(
                        "vehicles_destroyed", "" + i(st, "vehiclesDestroyed"),
                        "air_destroyed", "" + i(st, "airVehiclesDestroyed"))));
        return out;
    }

    private static List<Component[]> rows(String... kv) {
        List<Component[]> out = new ArrayList<>();
        for (int k = 0; k + 1 < kv.length; k += 2) {
            out.add(new Component[] {
                Component.translatable("pwp_core.profile.stat." + kv[k]), Component.literal(kv[k + 1])
            });
        }
        return out;
    }

    private static String playtime(int s) {
        int h = s / 3600;
        if (h >= 24)
            return Component.translatable("pwp_core.profile.days_hours", h / 24, h % 24)
                    .getString();
        return Component.translatable("pwp_core.profile.hours_minutes", h, s % 3600 / 60)
                .getString();
    }

    private static int i(JsonObject o, String k) {
        return o.has(k) ? o.get(k).getAsInt() : 0;
    }

    private static String str(JsonObject o, String k, String d) {
        return o != null && o.has(k) ? o.get(k).getAsString() : d;
    }

    // ================================================================ рисование

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        Font font = PWPTheme.Fonts.display();
        float fade = UIMath.stagger(System.currentTimeMillis() - shownAt, 0, 0, 0, Animations.ENTER);
        if (state == State.LOADING) {
            UIDraw.emptyState(
                    g, font, area, UIIcon.PROFILE, Component.translatable("pwp_core.gui.loading_profile"), null, fade);
            return;
        }
        if (state == State.UNAVAILABLE || profileData == null) {
            UIDraw.emptyState(
                    g,
                    font,
                    area,
                    UIIcon.PROFILE,
                    Component.translatable("pwp_core.profile.unavailable"),
                    Component.translatable("pwp_core.profile.unavailable_hint"),
                    fade);
            return;
        }
        JsonObject player = profileData.has("player") ? profileData.getAsJsonObject("player") : null;
        String name = str(player, "nickname", "—");
        int level = i(profileData, "level");

        // шапка: ник слева, «УР. N» справа
        int lh = font.lineHeight;
        Rect head = area.top(lh);
        Component lvl = Component.translatable("pwp_core.profile.level", Math.max(1, level));
        int lw = font.width(lvl);
        UIDraw.text(g, font, lvl, head.right() - lw, head.y(), UIDraw.fade(PWPTheme.Text.ACCENT, fade), true);
        // свой профиль: ссылка «Мой вид» (титул, нашивка, ранги) — рядом с уровнем, слева от него
        looksR = Rect.of(0, 0, 0, 0);
        if (mine(player)) {
            Component link = Component.translatable("pwp_core.profile.looks");
            int kw = font.width(link);
            if (kw + lw + Spacing.SM < head.w() / 2) {
                looksR = Rect.of(head.right() - lw - Spacing.SM - kw, head.y() - 1, kw, font.lineHeight + 2);
                boolean hover = looksR.contains(mx, my);
                UIDraw.text(
                        g,
                        font,
                        link,
                        looksR.x(),
                        head.y(),
                        UIDraw.fade(hover ? PWPTheme.Text.HEADING : PWPTheme.Text.ACCENT, fade),
                        false);
                lw += kw + Spacing.SM; // имя и значки не заезжают на ссылку
            }
        }
        // этап 8: нашивка и титул — сразу после ника, как их видят другие
        String title = com.pwp.cosmetics.client.CosmeticBadges.str(profileData, "title");
        String patch = com.pwp.cosmetics.client.CosmeticBadges.str(profileData, "patch");
        int badgeW = Math.min(
                com.pwp.cosmetics.client.CosmeticBadges.width(
                        font, title, com.pwp.cosmetics.client.CosmeticBadges.str(profileData, "titleName"), patch),
                (head.w() - lw) / 2);
        int nameW = head.w() - lw - Spacing.SM - (badgeW > 0 ? badgeW + Spacing.SM : 0);
        // «✓ проверен» у ника — аккаунт подтверждён в Telegram (AccountTrust, поле verified профиля core)
        Component nameC = Component.literal(name);
        if (profileData.has("verified") && profileData.get("verified").getAsBoolean())
            nameC = nameC.copy()
                    .append(Component.translatable("pwp_core.profile.verified")
                            .withStyle(s -> s.withColor(PWPTheme.Colors.SUCCESS_LIGHT & 0xFFFFFF)));
        UIDraw.sectionTitle(g, font, head.withWidth(nameW), nameC, PWPTheme.Text.HEADING, fade);
        if (badgeW > 0) {
            int pad = Spacing.ACCENT_BAR + Spacing.XS; // как в sectionTitle
            int bx = head.x() + pad + Math.min(font.width(nameC), nameW - pad) + Spacing.SM;
            com.pwp.cosmetics.client.CosmeticBadges.draw(
                    g,
                    font,
                    bx,
                    head.y(),
                    profileData,
                    head.right() - lw - Spacing.SM - bx,
                    UIDraw.fade(PWPTheme.Text.MUTED, fade));
        }

        // главные цифры — крупно, одним рядом (узко — 2×2); не прокручиваются
        Rect rest = area.below(lh, Spacing.SM);
        int gap = Spacing.GRID_GAP;
        List<Component[]> heroes = heroes();
        int heroCols = rest.w() >= 4 * HERO_MIN_W + 3 * gap ? 4 : 2;
        int tileH = StatTile.height(font);
        int heroH = Grid.height(heroes.size(), heroCols, tileH, gap);
        Rect[] tiles = Grid.cells(rest.top(heroH), heroes.size(), heroCols, tileH, gap);
        long since = System.currentTimeMillis() - shownAt;
        for (int k = 0; k < tiles.length; k++) {
            float o = fade * UIMath.stagger(since, k, 0, Animations.STAGGER_FAST, Animations.ENTER);
            StatTile.render(g, font, tiles[k], heroes.get(k)[0], heroes.get(k)[1], PWPTheme.Text.ACCENT, o);
        }
        renderSections(g, font, rest.below(heroH, gap), fade, since);
    }

    /** Подробности: панели в 1–2 колонки «кирпичиком» на всю оставшуюся высоту. */
    private void renderSections(GuiGraphics g, Font font, Rect view, float fade, long since) {
        if (view.h() <= 0) return;
        List<Section> sections = sections();
        int lh = font.lineHeight;
        int gap = Spacing.GRID_GAP;
        int pad = Spacing.SM;
        int cols = view.w() >= 2 * Spacing.PROFILE_PANEL_MIN_W + gap ? 2 : 1;
        Plan plan = plan(font, sections, view, cols, view.w());
        if (plan.height() > view.h()) {
            plan = plan(font, sections, view, cols, view.w() - Spacing.SCROLLBAR_WIDTH - Spacing.XS);
        }
        contentHeight = plan.height();
        viewH = view.h();

        int off = Math.round(scroll.to((float) UIMath.clampScroll(scrollTarget, contentHeight, view.h()))
                .value());
        g.enableScissor(view.x(), view.y(), view.right(), view.bottom());
        int rowH = plan.rowH();
        for (int si = 0; si < sections.size(); si++) {
            Section s = sections.get(si);
            Rect panel = plan.panels()[si].translate(0, -off);
            int perRow = plan.perRow()[si];
            if (panel.bottom() < view.y() || panel.y() > view.bottom()) continue;
            float o = fade * UIMath.stagger(since, si + 2, 0, Animations.STAGGER_NORMAL, Animations.ENTER);
            UIDraw.glass(g, panel, o, false);
            Rect header = panel.top(Spacing.PANEL_HEADER_COMPACT)
                    .inset(Spacing.HAIRLINE, Spacing.HAIRLINE, Spacing.HAIRLINE, 0);
            UIDraw.header(g, font, header, null, Component.translatable(s.titleKey()), PWPTheme.Text.ACCENT, o);
            Rect body = panel.below(Spacing.PANEL_HEADER_COMPACT, 0).inset(pad, pad / 2, pad, 0);
            int[][] cells = Flow.spans(
                    body.w(), Spacing.MD, Flow.Justify.START, perRow == 2 ? new int[] {-1, -1} : new int[] {-1});
            for (int r = 0; r < s.rows().size(); r++) {
                int line = r / perRow, cell = r % perRow;
                int ry = body.y() + line * rowH;
                if (line % 2 == 1 && cell == 0) {
                    UIDraw.rect(
                            g,
                            Rect.of(body.x() - Spacing.XXS, ry, body.w() + Spacing.XS, rowH),
                            UIDraw.fade(Styles.Control.BG_DISABLED, o));
                }
                Rect rr = Rect.of(body.x() + cells[cell][0], ry + (rowH - lh) / 2, cells[cell][1], lh);
                UIDraw.keyValue(g, font, rr, s.rows().get(r)[0], s.rows().get(r)[1], o);
            }
        }
        g.disableScissor();
        if (contentHeight > view.h()) {
            int sbw = Spacing.SCROLLBAR_WIDTH;
            int tx = view.right() - sbw;
            UIDraw.rect(g, Rect.of(tx, view.y(), sbw, view.h()), Styles.Loader.TRACK);
            int thumb = UIMath.thumbHeight(contentHeight, view.h(), Spacing.LG);
            int ty = view.y() + UIMath.thumbOffset(scroll.value(), contentHeight, view.h(), thumb);
            UIDraw.rect(g, Rect.of(tx, ty, sbw, thumb), Styles.ScrollBar.THUMB);
        }
    }

    /** Раскладка панелей: прямоугольники, пар «подпись … значение» в строке у каждой, высота строки, общая высота. */
    private record Plan(Rect[] panels, int[] perRow, int rowH, int height) {}

    /**
     * Сначала — по одной паре в строке (подписи целиком, «Макс. дистанц…» больше не режется); не влезает по высоте —
     * по две пары там, где обе помещаются без обрезки. Строки растягиваются до низа области (раньше нижняя половина
     * экрана пустовала), но не выше {@link #ROW_H_MAX}.
     */
    private static Plan plan(Font font, List<Section> sections, Rect view, int cols, int innerW) {
        int gap = Spacing.GRID_GAP;
        int pad = Spacing.SM;
        int rowMin = font.lineHeight + Spacing.XS;
        int[] widths = new int[cols];
        java.util.Arrays.fill(widths, -1);
        int[][] spans = Flow.spans(innerW, gap, Flow.Justify.START, widths);
        int n = sections.size();
        int[] perRow = new int[n];
        java.util.Arrays.fill(perRow, 1);
        int[] col = assign(sections, perRow, cols);
        if (columnHeight(sections, perRow, col, cols, rowMin, -1) > view.h()) {
            for (int si = 0; si < n; si++) {
                int cellW = (spans[col[si]][1] - 2 * pad - Spacing.MD) / 2;
                perRow[si] = pairsFit(font, sections.get(si), cellW) ? 2 : 1;
            }
            col = assign(sections, perRow, cols);
        }
        // растяжка строк: самая «тесная» колонка — ровно до низа области
        int rowH = ROW_H_MAX;
        for (int c = 0; c < cols; c++) {
            int fixed = columnHeight(sections, perRow, col, cols, 0, c);
            int lines = 0;
            for (int si = 0; si < n; si++) if (col[si] == c) lines += lines(sections.get(si), perRow[si]);
            if (lines > 0) rowH = Math.min(rowH, (view.h() - fixed) / lines);
        }
        rowH = Math.max(rowMin, rowH);
        Rect[] panels = new Rect[n];
        int[] colY = new int[cols];
        for (int si = 0; si < n; si++) {
            int c = col[si];
            int ph = Spacing.PANEL_HEADER_COMPACT + pad + lines(sections.get(si), perRow[si]) * rowH;
            panels[si] = Rect.of(view.x() + spans[c][0], view.y() + colY[c], spans[c][1], ph);
            colY[c] += ph + gap;
        }
        int total = 0;
        for (int y : colY) total = Math.max(total, y - gap);
        return new Plan(panels, perRow, rowH, Math.max(0, total));
    }

    /** Колонка каждой панели — самая короткая на момент постановки (по числу строк). */
    private static int[] assign(List<Section> sections, int[] perRow, int cols) {
        int[] col = new int[sections.size()];
        int[] h = new int[cols];
        for (int si = 0; si < sections.size(); si++) {
            int c = 0;
            for (int k = 1; k < cols; k++) if (h[k] < h[c]) c = k;
            col[si] = c;
            h[c] += 3 + lines(sections.get(si), perRow[si]); // шапка панели ≈ три строки
        }
        return col;
    }

    /** Высота колонки {@code only} (или самой высокой при -1) при высоте строки {@code rowH}. */
    private static int columnHeight(List<Section> sections, int[] perRow, int[] col, int cols, int rowH, int only) {
        int best = 0;
        for (int c = 0; c < cols; c++) {
            if (only >= 0 && c != only) continue;
            int h = 0, count = 0;
            for (int si = 0; si < sections.size(); si++) {
                if (col[si] != c) continue;
                h += (count++ > 0 ? Spacing.GRID_GAP : 0)
                        + Spacing.PANEL_HEADER_COMPACT
                        + Spacing.SM
                        + lines(sections.get(si), perRow[si]) * rowH;
            }
            best = Math.max(best, h);
        }
        return best;
    }

    private static int lines(Section s, int perRow) {
        return (s.rows().size() + perRow - 1) / perRow;
    }

    /** Все пары секции помещаются в ячейку {@code cellW} без обрезки подписи. */
    private static boolean pairsFit(Font font, Section s, int cellW) {
        for (Component[] r : s.rows()) {
            if (font.width(r[0]) + Spacing.SM + font.width(r[1]) > cellW) return false;
        }
        return true;
    }

    /** Профиль — свой (по uuid игрока клиента); в галерее без мира — да, чтобы ссылку было видно на снимках. */
    private static boolean mine(JsonObject player) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.player == null) return true;
        String uuid = str(player, "uuid", "");
        return uuid.replace("-", "").equalsIgnoreCase(mc.player.getStringUUID().replace("-", ""));
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0 && looksR.w() > 0 && looksR.contains(mx, my)) {
            var mc = net.minecraft.client.Minecraft.getInstance();
            mc.setScreen(com.pwp.cosmetics.gui.SkinInventoryScreen.looks(mc.screen));
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (!area.contains(mx, my) || state != State.LOADED) return false;
        scrollTarget = UIMath.clampScroll(scrollTarget - delta * Spacing.XXL, contentHeight, viewH);
        return true;
    }
}
