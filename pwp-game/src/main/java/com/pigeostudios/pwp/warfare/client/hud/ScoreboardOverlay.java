package com.pigeostudios.pwp.warfare.client.hud;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.client.gui.ui.WDraw;
import com.pigeostudios.pwp.warfare.client.gui.ui.WHud;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.hud.ScoreboardLayout;
import com.pigeostudios.pwp.warfare.stats.ScoreboardData;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.network.data.ClientDataResponses;
import com.pwp.coreclient.network.data.DataRequest;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIType;
import com.pwp.coreclient.ui.layout.DenseScale;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Табло по Tab в матче «как Squad» (этап 4 переписывания UI, кадр {@code F_0655_tab_scoreboard.jpg}): мир затемнён
 * на весь экран, тонкая шапка «ТАБЛО» и время боя, ниже две равные колонки команд — полоса с тикетами (только своим) и
 * численностью, строка флага с значками колонок, отряды строками. Своя команда — SL, ник, ранг роли, роль, состояние,
 * оживления, очки, пинг; <b>убийств и смертей в бою нет</b> (решение владельца №4). Враг — только ники и пинг (по
 * алфавиту). Подвал — карта, режим, всего игроков. Геометрия — {@link ScoreboardLayout} (pwp-logic, тест на окнах и
 * GUI 2/3/4); рисуется в масштабе плотного экрана ({@link DenseScale}: не крупнее GUI 2).
 *
 * <p>Данные — {@link ScoreboardData} (сервер решает, что видно: статов и тикетов врага у клиента нет), запрос раз в
 * секунду, пока Tab зажат. В лобби — ванильный список.
 */
@OnlyIn(Dist.CLIENT)
public final class ScoreboardOverlay {
    private static final Logger LOG = LoggerFactory.getLogger(ScoreboardOverlay.class);
    private static JsonObject state;
    /** Разобранный {@link #state}: строки команд и их порядок — один раз на приход данных (null — данных нет). */
    private static Board board;

    private static int ticks;

    /** Почти непрозрачное затемнение (Squad: мир едва виден). */
    private static final int SCRIM = Colors.withAlpha(PWPTheme.Colors.BACKGROUND, 0xD9);
    /** Подложка полосы команды и строки отряда. */
    private static final int BAND_BG = Colors.withAlpha(0xFF000000, 0x8C);

    private static final int SQUAD_ROW_BG = Colors.withAlpha(0xFFFFFFFF, 0x0F);
    /** Подложка значка колонки (тёмный квадрат, как у Squad). */
    private static final int ICON_CELL_BG = Colors.withAlpha(0xFF000000, 0x99);
    /** Своя строка — лёгкая подсветка акцентом. */
    private static final int ME_ROW_BG = Colors.withAlpha(PWPTheme.Colors.ACCENT, 0x1F);

    private static final int GAP = 6;

    private ScoreboardOverlay() {}

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(ScoreboardOverlay::onTick);
        // раньше limit/ClientEvents, который гасит ванильный список игроков в выживании: иначе табло не рисовалось
        MinecraftForge.EVENT_BUS.addListener(
                net.minecraftforge.eventbus.api.EventPriority.HIGH,
                false,
                RenderGuiOverlayEvent.Pre.class,
                ScoreboardOverlay::onOverlay);
        // выход с сервера: табло прошлого сервера (и все кэши строк) не переезжает на следующий
        MinecraftForge.EVENT_BUS.addListener(ScoreboardOverlay::onLogout);
        ClientDataResponses.listen((type, json) -> {
            if (!ScoreboardData.TYPE.equals(type)) return;
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                Minecraft.getInstance().execute(() -> setState(o));
            } catch (RuntimeException e) {
                LOG.warn("Табло: битый ответ", e);
            }
        });
    }

    private static void onLogout(ClientPlayerNetworkEvent.LoggingOut e) {
        setState(null);
    }

    /** Новые данные табло: разбор в {@link Board} здесь, а не в каждом кадре; кэши раскладки сбрасываются. */
    private static void setState(JsonObject o) {
        Board b = null;
        if (o != null) {
            try {
                b = new Board(o);
            } catch (RuntimeException e) {
                LOG.warn("Табло: битый ответ", e);
                return; // прежние данные остаются на экране
            }
        }
        state = o;
        board = b;
        GROUPED[0] = null;
        GROUPED[1] = null;
        metricsBoard = null;
    }

    /** Табло матча сейчас на экране (Tab в матче): HUD верха и боков под ним не рисуется. */
    public static boolean isOpen() {
        return active();
    }

    private static boolean active() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null
                && mc.getConnection() != null
                && !com.pwp.coreclient.lobby.LobbyHud.isOnLobby()
                && mc.options.keyPlayerList.isDown();
    }

    private static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        if (!active()) {
            ticks = 19; // при следующем нажатии — запрос сразу
            return;
        }
        if (++ticks >= 20) {
            ticks = 0;
            com.pwp.coreclient.network.PacketHandler.INSTANCE.sendToServer(new DataRequest(ScoreboardData.TYPE, ""));
        }
    }

    private static void onOverlay(RenderGuiOverlayEvent.Pre e) {
        if (!e.getOverlay().id().equals(VanillaGuiOverlay.PLAYER_LIST.id())) return;
        if (!active() || !WHud.hudVisible()) return;
        e.setCanceled(true);
        render(
                e.getGuiGraphics(),
                e.getWindow().getGuiScaledWidth(),
                e.getWindow().getGuiScaledHeight());
    }

    /**
     * Строка бойца — разобрана из JSON один раз на приход данных. Перевод роли и обрезки «…» кэшируются в строке: ключ
     * — язык, шрифт и ширина (смена языка, масштаба GUI или окна — пересчёт); строка живёт до следующего ответа.
     */
    private static final class Row {
        private final String name;
        private final String squad;
        private final int squadId;
        private final boolean leader;
        private final String role;
        private final int revives;
        private final int score;
        private final int ping;
        private final boolean downed;
        /** Ник с тегом клана «[TAG] Ник» — как в Squad, тег видят обе команды. */
        final String tagged;
        /** То же с тегом цветом клана (цвет открывается уровнем клана, ClanLevels). */
        final Component taggedText;

        final boolean founder;
        final int rank;
        final com.pwp.api.social.Avatar avatar;
        final String revivesText;
        final String scoreText;
        final String pingText;

        private String roleLang;
        private String roleText;
        private Font nameFont;
        private int nameW = Integer.MIN_VALUE;
        private Component nameFit;
        private Font roleFont;
        private int roleW = Integer.MIN_VALUE;
        private String roleFitLang;
        private Component roleFit;

        Row(JsonObject p) {
            name = str(p, "name");
            squad = str(p, "squad");
            squadId = num(p, "squadId");
            leader = p.has("leader") && p.get("leader").getAsBoolean();
            role = str(p, "role");
            revives = num(p, "revives");
            score = num(p, "score");
            ping = p.has("ping") ? num(p, "ping") : -1;
            downed = p.has("downed") && p.get("downed").getAsBoolean();
            String clan = str(p, "clan");
            tagged = clan.isEmpty() ? name : "[" + clan + "] " + name;
            if (clan.isEmpty()) taggedText = Component.literal(name);
            else {
                int rgb = p.has("clanColor") && p.get("clanColor").isJsonPrimitive()
                        ? p.get("clanColor").getAsInt()
                        : -1;
                Component tag = Component.literal("[" + clan + "] ");
                if (rgb > 0) tag = tag.copy().withStyle(st -> st.withColor(rgb));
                taggedText = tag.copy().append(Component.literal(name));
            }
            founder = p.has("founder");
            rank = com.pwp.cosmetics.client.CosmeticBadges.rankOf(p);
            avatar = com.pwp.api.social.Avatar.choose(
                    p.has("patch") ? p.get("patch").getAsString() : "", role, true, false);
            revivesText = String.valueOf(revives);
            scoreText = String.valueOf(score);
            pingText = ping < 0 ? "—" : String.valueOf(ping);
        }

        String name() {
            return name;
        }

        String squad() {
            return squad;
        }

        int squadId() {
            return squadId;
        }

        boolean leader() {
            return leader;
        }

        String role() {
            return role;
        }

        int revives() {
            return revives;
        }

        int score() {
            return score;
        }

        int ping() {
            return ping;
        }

        boolean downed() {
            return downed;
        }

        /** Имя роли игроку — перевод на текущий язык (пересчёт при смене языка). */
        String roleName(String lang) {
            if (!lang.equals(roleLang)) {
                roleLang = lang;
                roleText = ScoreboardOverlay.roleName(this);
            }
            return roleText;
        }

        /** Ник с тегом, обрезанный «…» в {@code w}. */
        Component nameFit(Font font, int w) {
            if (com.pwp.coreclient.ui.UIAudit.ON) return UIDraw.ellipsize(font, taggedText, w);
            if (font != nameFont || w != nameW) {
                nameFont = font;
                nameW = w;
                nameFit = UIDraw.ellipsize(font, taggedText, w);
            }
            return nameFit;
        }

        /** Роль, обрезанная «…» в {@code w}. */
        Component roleFit(Font font, int w, String lang) {
            if (com.pwp.coreclient.ui.UIAudit.ON) return UIDraw.ellipsize(font, Component.literal(roleName(lang)), w);
            if (font != roleFont || w != roleW || !lang.equals(roleFitLang)) {
                roleFont = font;
                roleW = w;
                roleFitLang = lang;
                roleFit = UIDraw.ellipsize(font, Component.literal(roleName(lang)), w);
            }
            return roleFit;
        }
    }

    /** Ответ табло, разобранный один раз: строки команд в порядке сервера и по алфавиту (список врага). */
    private static final class Board {
        final List<Row> blue;
        final List<Row> red;
        final List<Row> blueByName;
        final List<Row> redByName;

        Board(JsonObject o) {
            blue = parse(o, "BLUE");
            red = parse(o, "RED");
            blueByName = byName(blue);
            redByName = byName(red);
        }

        List<Row> rows(String team) {
            return team.equals("BLUE") ? blue : red;
        }

        List<Row> byName(String team) {
            return team.equals("BLUE") ? blueByName : redByName;
        }

        private static List<Row> parse(JsonObject o, String team) {
            List<Row> out = new ArrayList<>();
            if (!o.has(team) || !o.get(team).isJsonArray()) return List.of();
            for (JsonElement el : o.getAsJsonArray(team)) out.add(new Row(el.getAsJsonObject()));
            return List.copyOf(out);
        }

        private static List<Row> byName(List<Row> rows) {
            List<Row> sorted = new ArrayList<>(rows);
            sorted.sort(Comparator.comparing(Row::name, String.CASE_INSENSITIVE_ORDER));
            return List.copyOf(sorted);
        }
    }

    private static List<Row> rows(String team) {
        return board == null ? List.of() : board.rows(team);
    }

    private static List<Row> rowsByName(String team) {
        return board == null ? List.of() : board.byName(team);
    }

    /** Текущий язык клиента — ключ кэшей переводов. */
    private static String lang() {
        return Minecraft.getInstance().getLanguageManager().getSelected();
    }

    /**
     * Табло на весь экран {@code sw × sh} (GUI окна): затемнение — во весь экран, раскладка — в масштабе плотного
     * экрана (при GUI 3–4 табло рисуется так же, как при GUI 2, и строки встают в те же доли кадра, что у Squad).
     */
    static void render(GuiGraphics g, int sw, int sh) {
        Minecraft mc = Minecraft.getInstance();
        g.fill(0, 0, sw, sh, SCRIM);
        var win = mc.getWindow();
        double gui = win.getGuiScale();
        double dense = DenseScale.target(gui, win.getWidth(), win.getHeight());
        float k = gui > 0 ? (float) (dense / gui) : 1F;
        int w = Math.max(1, Math.round(sw / k));
        int h = Math.max(1, Math.round(sh / k));
        g.pose().pushPose();
        g.pose().scale(k, k, 1F);
        try {
            draw(g, mc.font, w, h);
        } finally {
            g.pose().popPose();
        }
    }

    private static void draw(GuiGraphics g, Font font, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        String me = mc.player == null ? "" : mc.player.getGameProfile().getName();
        String myTeam = mc.player != null && mc.player.getTeam() != null
                ? mc.player.getTeam().getName().toUpperCase(Locale.ROOT)
                : "BLUE";
        if (!myTeam.equals("RED")) myTeam = "BLUE";
        String enemy = myTeam.equals("BLUE") ? "RED" : "BLUE";
        // кто смотрит: команда видит себя подробно, модератор-наблюдатель — обе, без команды — только списки
        String viewer = state == null ? "" : str(state, "viewer");
        boolean observer = com.pigeostudios.pwp.warfare.match.TeamVisibility.ALL.equals(viewer);
        boolean leftFull = observer || viewer.equals(myTeam);
        List<Row> own = rows(myTeam);
        List<Row> other = rows(enemy);

        int lh = font.lineHeight;
        ScoreboardLayout.Metrics m = metrics(font);
        int timerW = timerWidth(font, h);
        ScoreboardLayout.Frame f = ScoreboardLayout.frame(
                w, h, lh, UIType.lineHeight(font, UIType.Role.TITLE, h), timerW, ScoreboardLayout.minDetailed(m));

        // шапка: «ТАБЛО» слева, время боя справа — крупно только они (Squad)
        Component title = UIType.caps(Component.translatable("gui.pwpwarfare.keyhelp.scoreboard"));
        UIType.draw(g, font, title, UIType.Role.TITLE, f.title().x(), f.title().y(), h, PWPTheme.Text.PRIMARY, 1F);
        drawTimer(g, font, f.timer(), h);

        if (state == null) {
            UIDraw.text(
                    g,
                    font,
                    Component.translatable("pwp_core.ui.loading"),
                    f.leftList().x() + ScoreboardLayout.NAME_INSET,
                    f.leftList().y(),
                    PWPTheme.Text.MUTED,
                    false);
            return;
        }

        int minRow = lh + ScoreboardLayout.ROW_PAD;
        int prefRow = ScoreboardLayout.preferredRow(h, lh);
        int rowH = leftFull
                ? drawSquads(g, font, f.leftList(), own, myTeam, me, m, minRow, prefRow)
                : drawBrief(
                        g,
                        font,
                        f.leftList(),
                        rowsByName(myTeam),
                        m,
                        ScoreboardLayout.fitRow(f.leftList().h(), minRow, prefRow, own.size()));
        if (observer) {
            drawSquads(g, font, f.rightList(), other, enemy, me, m, minRow, prefRow);
        } else {
            // враг — той же высотой строки, что своя колонка (строки двух колонок на одной сетке)
            drawBrief(g, font, f.rightList(), rowsByName(enemy), m, rowH);
        }
        drawBand(g, font, f.leftBand(), myTeam, own.size(), leftFull);
        drawBand(g, font, f.rightBand(), enemy, other.size(), observer);
        drawFaction(g, font, f.leftFaction(), myTeam, true, leftFull, m, null);
        drawFaction(
                g,
                font,
                f.rightFaction(),
                enemy,
                false,
                observer,
                m,
                observer
                        ? null
                        : ScoreboardLayout.enemyPlan(
                                f.rightList().h(), f.rightList().w(), rowH, other.size(), m));
        drawFooter(g, font, f.footer(), own.size() + other.size());
    }

    /**
     * Время боя «как Squad» (F_0655: «00:29:37»): значок часов и «чч:мм:сс» в роли «название», ширина зарезервирована
     * под «00:00:00». До старта боя (времени старта ещё нет) — «00:00:00», место не пустует. Превью галереи
     * подставляет время полем {@code previewElapsedSec} фикстуры (сервер его не шлёт).
     */
    private static void drawTimer(GuiGraphics g, Font font, Rect r, int h) {
        long sec = state != null && state.has("previewElapsedSec")
                ? num(state, "previewElapsedSec")
                : com.pigeostudios.pwp.warfare.match.MatchClock.elapsedSeconds(
                        com.pigeostudios.pwp.warfare.client.ClientData.matchStartTime, System.currentTimeMillis());
        String time = com.pigeostudios.pwp.warfare.match.MatchClock.format(sec);
        Component t = Component.literal(time);
        int tw = UIType.width(font, t, UIType.Role.TITLE, h);
        int x = r.right() - tw;
        UIType.draw(g, font, t, UIType.Role.TITLE, x, r.y(), h, PWPTheme.Text.PRIMARY, 1F);
        int icon = r.h() - 4;
        WDraw.icon(g, WarfareIcon.CLOCK, x - 4 - icon, r.y() + (r.h() - icon) / 2, icon, PWPTheme.Text.PRIMARY);
    }

    private static int timerWidth(Font font, int h) {
        int iconW = UIType.lineHeight(font, UIType.Role.TITLE, h);
        return UIType.width(font, Component.literal("00:00:00"), UIType.Role.TITLE, h) + 4 + iconW;
    }

    /**
     * Полоса команды: тонкая линия цвета команды сверху, справа плашка цвета команды — тикеты (своим и наблюдателю) и
     * численность. Тикетов врага у клиента нет (TeamVisibility).
     */
    private static void drawBand(GuiGraphics g, Font font, Rect band, String team, int players, boolean tickets) {
        if (band.h() <= 0) return;
        int color = teamColor(team);
        UIDraw.rect(g, band, BAND_BG);
        UIDraw.rect(g, Rect.of(band.x(), band.y(), band.w(), 1), color);
        Component info = Component.translatable("pwp_ui_game.scoreboard.players", players);
        if (tickets && state.has(team.equals("BLUE") ? "blueTickets" : "redTickets")) {
            info = Component.translatable("pwp_ui_game.scoreboard.tickets", tickets(team))
                    .append("     ")
                    .append(info);
        }
        Rect box = ScoreboardLayout.bandInfo(band, font.width(info));
        UIDraw.rect(g, box, Colors.withAlpha(color, WTheme.SCOREBOARD_BAND_ALPHA));
        Component shown = UIDraw.ellipsize(font, info, box.w() - 12);
        text(g, font, shown, box.right() - 6 - font.width(shown), textY(box, font), PWPTheme.Text.PRIMARY);
    }

    /**
     * Строка флага: полоса цвета команды с именем фракции слева, справа — значки колонок в тёмных квадратах (состояние,
     * оживления, очки, пинг; у врага — только пинг над каждой подколонкой).
     */
    private static void drawFaction(
            GuiGraphics g,
            Font font,
            Rect r,
            String team,
            boolean mine,
            boolean detailed,
            ScoreboardLayout.Metrics m,
            ScoreboardLayout.EnemyPlan enemy) {
        if (r.h() <= 0) return;
        int color = teamColor(team);
        int flagW = Math.min(r.w() / 2, Math.max(120, r.w() * 2 / 5));
        UIDraw.gradientH(
                g, Rect.of(r.x(), r.y(), flagW, r.h()), Colors.withAlpha(color, 0xCC), Colors.withAlpha(color, 0));
        int cellH = r.h() - 4;
        int y = r.y() + 2;
        int nameX = r.x() + 6;
        // форма стороны (режим дальтоника): своя команда — круг, враг — ромб, перед именем фракции
        if (com.pwp.coreclient.gui.theme.TeamColors.shapes()) {
            int sz = Math.max(6, Math.min(10, cellH - 2));
            com.pwp.coreclient.gui.theme.TeamColors.drawShape(
                    g,
                    mine
                            ? com.pwp.coreclient.ui.color.TeamShape.Relation.FRIENDLY
                            : com.pwp.coreclient.ui.color.TeamShape.Relation.ENEMY,
                    nameX,
                    r.y() + (r.h() - sz) / 2,
                    sz);
            nameX += sz + 4;
        }
        if (detailed) {
            ScoreboardLayout.Columns c = ScoreboardLayout.detailed(r.w(), m);
            // имя фракции не заходит под значки колонок
            int firstCell = r.x() + c.stateX() + m.state() - Math.max(m.state(), cellH);
            drawFactionName(g, font, team, nameX, textY(r, font), firstCell - 6 - nameX);
            iconCell(g, r.x() + c.stateX(), y, m.state(), cellH, WarfareIcon.PERSON);
            if (c.revivesX() >= 0) iconCell(g, r.x() + c.revivesX(), y, m.num(), cellH, WarfareIcon.PLUS);
            iconCell(g, r.x() + c.scoreX(), y, m.num(), cellH, WarfareIcon.FLAG);
            pingCell(g, r.x() + c.pingX(), y, m.ping(), cellH);
        } else {
            int sub = enemy == null ? 1 : enemy.subColumns();
            int subW = enemy == null ? r.w() : enemy.subW();
            ScoreboardLayout.Columns c = ScoreboardLayout.brief(subW, m);
            int cellW = Math.max(m.ping(), cellH);
            int nameEnd = drawFactionName(g, font, team, nameX, textY(r, font), r.w() - cellW - 18);
            for (int i = 0; i < sub; i++) {
                int sx = r.x() + (enemy == null ? 0 : enemy.subX(i, 2 * m.gap()));
                int cellX = sx + c.pingX() + m.ping() - cellW;
                if (cellX < nameEnd + 6) continue; // значок пинга не ложится на имя фракции
                pingCell(g, sx + c.pingX(), y, m.ping(), cellH);
            }
        }
    }

    /** Имя фракции капсом в ширине {@code maxW} (необязательное — режется «…»). Возвращает правый край. */
    private static int drawFactionName(GuiGraphics g, Font font, String team, int x, int y, int maxW) {
        Component name = UIDraw.ellipsize(font, UIType.caps(Component.literal(faction(team))), Math.max(0, maxW));
        text(g, font, name, x, y, PWPTheme.Text.PRIMARY);
        return x + font.width(name);
    }

    private static void iconCell(GuiGraphics g, int x, int y, int w, int h, WarfareIcon icon) {
        int cw = Math.max(w, h);
        int cx = x + w - cw; // по правому краю колонки — числа выровнены вправо
        UIDraw.rect(g, Rect.of(cx, y, cw, h), ICON_CELL_BG);
        int size = Math.min(h - 2, cw - 2);
        WDraw.icon(g, icon, cx + (cw - size) / 2, y + (h - size) / 2, size, PWPTheme.Text.PRIMARY);
    }

    /** Значок связи: четыре столбика нарастающей высоты (у Squad — «антенна» над пингом). */
    private static void pingCell(GuiGraphics g, int x, int y, int w, int h) {
        int cw = Math.max(w, h);
        int cx = x + w - cw;
        UIDraw.rect(g, Rect.of(cx, y, cw, h), ICON_CELL_BG);
        int bars = 4, bw = 2, gap = 1;
        int total = bars * bw + (bars - 1) * gap;
        int bx = cx + (cw - total) / 2;
        int base = y + h - 3;
        int maxH = h - 6;
        for (int i = 0; i < bars; i++) {
            int bh = Math.max(2, maxH * (i + 1) / bars);
            UIDraw.rect(g, Rect.of(bx + i * (bw + gap), base - bh, bw, bh), PWPTheme.Text.PRIMARY);
        }
    }

    /**
     * Своя команда (и обе у наблюдателя): отряды по номерам, «Без отряда» в конце; лидер первым. Высота строки и
     * свёртка чужих отрядов — {@link ScoreboardLayout#plan}. Возвращает высоту строки.
     */
    private static int drawSquads(
            GuiGraphics g,
            Font font,
            Rect list,
            List<Row> rows,
            String team,
            String me,
            ScoreboardLayout.Metrics m,
            int minRow,
            int prefRow) {
        Grouped gd = grouped(rows, team, me);
        List<List<Row>> groups = gd.groups;
        List<ScoreboardLayout.Squad> plan = gd.plan;
        ScoreboardLayout.Plan p = ScoreboardLayout.plan(list.h(), minRow, prefRow, plan);
        int rowH = p.rowH();
        if (rows.isEmpty()) {
            empty(g, font, list, rowH);
            return rowH;
        }
        ScoreboardLayout.Columns c = ScoreboardLayout.detailed(list.w(), m);
        int y = list.y();
        for (int i = 0; i < groups.size(); i++) {
            if (!p.headerShown()[i]) break;
            List<Row> members = groups.get(i);
            drawSquadHead(
                    g,
                    font,
                    Rect.of(list.x(), y, list.w(), rowH),
                    members,
                    team,
                    plan.get(i).mine(),
                    c,
                    gd.sums[i]);
            y += rowH;
            for (int j = 0; j < p.membersShown()[i]; j++) {
                drawPlayer(g, font, Rect.of(list.x(), y, list.w(), rowH), members.get(j), me, c, m);
                y += rowH;
            }
        }
        if (p.moreLine()) more(g, font, Rect.of(list.x(), y, list.w(), rowH), p.hiddenPlayers());
        return rowH;
    }

    /** Отряды команды по порядку для {@link #drawSquads}: группы, план раскладки и суммы очков. */
    private static final class Grouped {
        List<Row> rows;
        String team;
        String me;
        /** Отряды команды (id) и их место в списке отрядов на момент сборки — сверяются каждый кадр. */
        int[] squadIds;

        int[] orders;
        List<List<Row>> groups;
        List<ScoreboardLayout.Squad> plan;
        String[] sums;
    }

    /** Кэш групп: [0] — синие, [1] — красные (у наблюдателя рисуются обе). Сброс — {@link #setState}. */
    private static final Grouped[] GROUPED = new Grouped[2];

    /**
     * Группы отрядов: пересборка только при новых данных, другом нике или смене порядка отрядов (командир, роспуск —
     * {@link #squadOrder} сверяется по разу на отряд, а не на каждое сравнение сортировки).
     */
    private static Grouped grouped(List<Row> rows, String team, String me) {
        int slot = team.equals("BLUE") ? 0 : 1;
        Grouped gd = GROUPED[slot];
        if (gd != null && gd.rows == rows && gd.team.equals(team) && gd.me.equals(me)) {
            boolean same = true;
            for (int i = 0; i < gd.squadIds.length && same; i++)
                same = squadOrder(gd.squadIds[i], team) == gd.orders[i];
            if (same) return gd;
        }
        gd = new Grouped();
        gd.rows = rows;
        gd.team = team;
        gd.me = me;
        Map<Integer, Integer> order = new LinkedHashMap<>();
        for (Row r : rows) order.computeIfAbsent(r.squadId(), id -> squadOrder(id, team));
        gd.squadIds = new int[order.size()];
        gd.orders = new int[order.size()];
        int k = 0;
        for (Map.Entry<Integer, Integer> e : order.entrySet()) {
            gd.squadIds[k] = e.getKey();
            gd.orders[k++] = e.getValue();
        }
        List<Row> sorted = new ArrayList<>(rows);
        sorted.sort(Comparator.comparingInt((Row r) -> order.get(r.squadId()))
                .thenComparingInt(Row::squadId)
                .thenComparing(r -> !r.leader())
                .thenComparing(Comparator.comparingInt(Row::score).reversed()));
        Map<Integer, List<Row>> bySquad = new LinkedHashMap<>();
        for (Row r : sorted)
            bySquad.computeIfAbsent(r.squadId(), x -> new ArrayList<>()).add(r);
        gd.groups = new ArrayList<>(bySquad.values());
        gd.plan = new ArrayList<>();
        gd.sums = new String[gd.groups.size()];
        for (int i = 0; i < gd.groups.size(); i++) {
            List<Row> gr = gd.groups.get(i);
            boolean mine = false;
            int sum = 0;
            for (Row r : gr) {
                mine |= r.name().equals(me);
                sum += r.score();
            }
            gd.plan.add(new ScoreboardLayout.Squad(gr.size(), mine));
            gd.sums[i] = String.valueOf(sum);
        }
        GROUPED[slot] = gd;
        return gd;
    }

    /** Строка отряда: квадрат с номером (свой отряд — зелёный), название, численность, «КМД»; под «очки» — сумма. */
    private static void drawSquadHead(
            GuiGraphics g,
            Font font,
            Rect row,
            List<Row> members,
            String team,
            boolean mine,
            ScoreboardLayout.Columns c,
            String sum) {
        int id = members.get(0).squadId();
        UIDraw.rect(g, Rect.of(row.x(), row.y() + 1, row.w(), row.h() - 1), SQUAD_ROW_BG);
        int sq = Math.max(font.lineHeight + 1, row.h() - 4);
        Rect badge = Rect.of(row.x(), row.y() + (row.h() - sq) / 2 + 1, sq, sq);
        int badgeColor = id == 0 ? PWPTheme.Text.SECONDARY : mine ? Colors.SUCCESS : teamColor(team);
        UIDraw.rect(g, badge, badgeColor);
        int n = id == 0 ? 0 : com.pigeostudios.pwp.warfare.client.gui.SquadUIHelper.displayNumber(id, team);
        if (n > 0) {
            String num = String.valueOf(n);
            text(
                    g,
                    font,
                    Component.literal(num),
                    badge.x() + (sq - font.width(num) + 1) / 2,
                    textY(badge, font),
                    PWPTheme.Text.PRIMARY);
        }
        Component name = id == 0
                ? Component.translatable("gui.pwpwarfare.scoreboard.no_squad")
                : Component.literal(members.get(0).squad());
        Component tail = Component.literal("  ·  " + members.size());
        int cmd = team.equals("BLUE")
                ? com.pigeostudios.pwp.warfare.client.ClientData.blueCMDId
                : com.pigeostudios.pwp.warfare.client.ClientData.redCMDId;
        if (id != 0 && id == cmd)
            tail = tail.copy().append("  ·  ").append(Component.translatable("gui.pwpwarfare.scoreboard.commander"));
        int nx = badge.right() + 4;
        int room = Math.max(0, c.scoreX() - GAP - nx - font.width(tail));
        Component shown = UIDraw.ellipsize(font, UIType.caps(name), room);
        int ty = textY(row, font);
        text(g, font, shown, nx, ty, mine ? Colors.SUCCESS_LIGHT : PWPTheme.Text.PRIMARY);
        text(g, font, tail, nx + font.width(shown), ty, PWPTheme.Text.SECONDARY);
        // ширина колонки очков = от её левого края до пинга без зазора
        right(g, font, sum, row.x() + c.scoreX(), c.pingX() - GAP - c.scoreX(), ty, PWPTheme.Text.SECONDARY);
    }

    /** Строка бойца своей команды: SL · ник · ранг · роль · ранен · оживления · очки · пинг (без У/С — решение №4). */
    private static void drawPlayer(
            GuiGraphics g,
            Font font,
            Rect row,
            Row r,
            String me,
            ScoreboardLayout.Columns c,
            ScoreboardLayout.Metrics m) {
        boolean mine = r.name().equals(me);
        boolean founder = r.founder;
        if (founder) UIDraw.rect(g, row, WTheme.SCOREBOARD_FOUNDER_BG);
        else if (mine) UIDraw.rect(g, row, ME_ROW_BG);
        int ty = textY(row, font);
        int x = row.x();
        if (r.leader())
            text(
                    g,
                    font,
                    Component.translatable("pwp_ui_game.scoreboard.sl"),
                    x + c.tagX(),
                    ty,
                    PWPTheme.Text.SECONDARY);
        int nameColor = mine ? PWPTheme.Colors.TEXT_ACCENT : r.downed() ? PWPTheme.Text.DANGER : PWPTheme.Text.PRIMARY;
        // аватарка (Avatar, как в чате): нашивка, иначе значок роли цветом стороны — табло своей команды
        int aw = com.pwp.coreclient.chat.AvatarIcon.draw(
                g,
                font,
                r.avatar,
                x + c.nameX(),
                ty,
                mine
                        ? com.pwp.coreclient.gui.theme.TeamColors.squad()
                        : com.pwp.coreclient.gui.theme.TeamColors.friendly());
        Component name = r.nameFit(font, Math.max(1, c.nameW() - aw));
        if (founder) {
            // основатель в креативе: ник переливом адского огня (FounderFx)
            name = com.pwp.cosmetics.client.founder.FounderText.shimmer(name.getString(), System.currentTimeMillis());
        }
        text(g, font, name, x + c.nameX() + aw, ty, nameColor);
        int rank = r.rank;
        if (c.badgeX() >= 0 && rank > 0)
            com.pwp.cosmetics.client.CosmeticBadges.rank(
                    g, rank, x + c.badgeX(), row.y() + (row.h() - m.badge()) / 2, m.badge());
        if (c.showRole()) text(g, font, r.roleFit(font, c.roleW(), lang()), x + c.roleX(), ty, PWPTheme.Text.SECONDARY);
        if (r.downed()) cross(g, x + c.stateX(), row.y() + (row.h() - m.state()) / 2, m.state());
        if (c.revivesX() >= 0) right(g, font, r.revivesText, x + c.revivesX(), m.num(), ty, PWPTheme.Text.BODY);
        right(g, font, r.scoreText, x + c.scoreX(), m.num(), ty, PWPTheme.Text.PRIMARY);
        drawPing(g, font, r, x + c.pingX(), m.ping(), ty);
    }

    /** Значок «ранен» — красный крест в колонке состояния (цвет не единственный носитель: и ник красный). */
    private static void cross(GuiGraphics g, int x, int y, int size) {
        int t = Math.max(2, size / 3);
        int mid = (size - t) / 2;
        UIDraw.rect(g, Rect.of(x + mid, y, t, size), PWPTheme.Text.DANGER);
        UIDraw.rect(g, Rect.of(x, y + mid, size, t), PWPTheme.Text.DANGER);
    }

    /**
     * Враг (или игрок без команды): ники по алфавиту и пинг — порядок не выдаёт, кто как играет. {@code sorted} — уже
     * по алфавиту ({@link Board#byName}).
     */
    private static int drawBrief(
            GuiGraphics g, Font font, Rect list, List<Row> sorted, ScoreboardLayout.Metrics m, int rowH) {
        if (sorted.isEmpty()) {
            empty(g, font, list, rowH);
            return rowH;
        }
        ScoreboardLayout.EnemyPlan p = ScoreboardLayout.enemyPlan(list.h(), list.w(), rowH, sorted.size(), m);
        ScoreboardLayout.Columns c = ScoreboardLayout.brief(p.subW(), m);
        for (int i = 0; i < p.shown(); i++) {
            int sub = p.perColumn() <= 0 ? 0 : i / p.perColumn();
            int line = p.perColumn() <= 0 ? 0 : i % p.perColumn();
            Rect row = Rect.of(list.x() + p.subX(sub, 2 * m.gap()), list.y() + line * rowH, p.subW(), rowH);
            Row r = sorted.get(i);
            int ty = textY(row, font);
            text(g, font, r.nameFit(font, c.nameW()), row.x() + c.nameX(), ty, PWPTheme.Text.PRIMARY);
            drawPing(g, font, r, row.x() + c.pingX(), m.ping(), ty);
        }
        if (p.hidden() > 0 && p.perColumn() > 0) {
            int i = p.shown();
            int sub = i / p.perColumn();
            int line = i % p.perColumn();
            more(
                    g,
                    font,
                    Rect.of(list.x() + p.subX(sub, 2 * m.gap()), list.y() + line * rowH, p.subW(), rowH),
                    p.hidden());
        }
        return rowH;
    }

    private static void empty(GuiGraphics g, Font font, Rect list, int rowH) {
        if (list.h() < rowH) return;
        Rect row = Rect.of(list.x(), list.y(), list.w(), rowH);
        Component t = UIDraw.ellipsize(
                font,
                Component.translatable("pwp_ui_game.scoreboard.empty"),
                list.w() - 2 * ScoreboardLayout.NAME_INSET);
        text(g, font, t, row.x() + ScoreboardLayout.NAME_INSET, textY(row, font), PWPTheme.Text.SECONDARY);
    }

    /** «…и ещё N» — на строке, оставленной под неё раскладкой (NO_RESERVE в проверке наложений). */
    private static void more(GuiGraphics g, Font font, Rect row, int hidden) {
        if (com.pwp.coreclient.ui.UIAudit.ON)
            com.pwp.coreclient.ui.UIAudit.kind(com.pwp.coreclient.ui.layout.LayoutAudit.Kind.MORE);
        text(
                g,
                font,
                Component.translatable("gui.pwpwarfare.scoreboard.more", hidden),
                row.x() + ScoreboardLayout.NAME_INSET,
                textY(row, font),
                PWPTheme.Text.SECONDARY);
        if (com.pwp.coreclient.ui.UIAudit.ON) com.pwp.coreclient.ui.UIAudit.kind(null);
    }

    /**
     * Подвал «как строка сервера у Squad»: ячейки справа налево — подпись капсом серым над значением. Карта, режим,
     * всего игроков (своих и врагов — численность врага видна и в его полосе).
     */
    private static void drawFooter(GuiGraphics g, Font font, Rect footer, int players) {
        Component[] labels = {
            UIType.caps(Component.translatable("pwp_ui_game.scoreboard.footer.map")),
            UIType.caps(Component.translatable("pwp_ui_game.scoreboard.footer.mode")),
            UIType.caps(Component.translatable("pwp_ui_game.scoreboard.footer.players"))
        };
        Component[] values = {
            com.pigeostudios.pwp.warfare.client.MatchNames.map(str(state, "map")),
            com.pigeostudios.pwp.warfare.client.MatchNames.mode(str(state, "mode")),
            Component.literal(String.valueOf(players))
        };
        int[] widths = new int[labels.length];
        for (int i = 0; i < labels.length; i++) widths[i] = Math.max(font.width(labels[i]), font.width(values[i]));
        Rect[] cells = ScoreboardLayout.footerCells(footer, 16, widths);
        for (int i = 0; i < cells.length; i++) {
            Rect c = cells[i];
            if (c.w() <= 0) continue;
            Component l = UIDraw.ellipsize(font, labels[i], c.w());
            Component v = UIDraw.ellipsize(font, values[i], c.w());
            text(g, font, l, c.right() - font.width(l), c.y(), PWPTheme.Text.SECONDARY);
            text(g, font, v, c.right() - font.width(v), c.y() + font.lineHeight + 2, PWPTheme.Text.PRIMARY);
        }
    }

    /**
     * Замеры шрифта для раскладки: ник — самый длинный в списках, не шире 16 символов; меньше 13 символов ник не
     * ужимается, пока есть что прятать; роль — самая длинная, от 8 до 18 «W».
     */
    private static ScoreboardLayout.Metrics metrics(Font font) {
        String lang = lang();
        if (metrics != null && metricsBoard == boardKey() && metricsFont == font && lang.equals(metricsLang))
            return metrics;
        metricsBoard = boardKey();
        metricsFont = font;
        metricsLang = lang;
        metrics = metrics(font, rows("BLUE"), rows("RED"), lang);
        return metrics;
    }

    // кэш замеров: новые данные ({@link #setState}), шрифт или язык — пересчёт; от окна и GUI замеры не зависят
    // (ширины в единицах шрифта, масштаб плотного экрана — в render)
    private static ScoreboardLayout.Metrics metrics;
    private static Object metricsBoard;
    private static Font metricsFont;
    private static String metricsLang;
    /** Ключ «нет данных» для кэша замеров (board == null). */
    private static final Object NO_BOARD = new Object();

    private static Object boardKey() {
        return board == null ? NO_BOARD : board;
    }

    private static ScoreboardLayout.Metrics metrics(Font font, List<Row> own, List<Row> other, String lang) {
        int cap = font.width("[WWWWW] " + "0".repeat(16));
        int nick = font.width("0".repeat(8));
        int role = font.width("WWWW");
        for (List<Row> list : List.of(own, other)) {
            for (Row r : list) {
                nick = Math.max(nick, font.width(r.tagged));
                role = Math.max(role, font.width(r.roleName(lang)));
            }
        }
        nick = Math.min(nick, cap);
        int nickMin = Math.min(nick, font.width("0".repeat(13)));
        int roleMax = Math.min(role, font.width("W".repeat(18)));
        role = Math.min(role, font.width("W".repeat(8)));
        int lh = font.lineHeight;
        int num = Math.max(font.width("0000"), lh + 4);
        int tag = font.width(Component.translatable("pwp_ui_game.scoreboard.sl"));
        return new ScoreboardLayout.Metrics(tag, nick, nickMin, lh, role, roleMax, lh, num, num, GAP);
    }

    private static String roleName(Row r) {
        // «Unassigned» — служебное имя «без роли» (CURRENT_KIT), игроку его не показываем
        return r.role().isEmpty() || "Unassigned".equals(r.role())
                ? "—"
                : com.pigeostudios.pwp.warfare.client.gui.deploy.DeployData.getDisplayName(r.role());
    }

    /** Порядок отрядов — как в списке отрядов (отряд командира первым), «без отряда» в конце. */
    private static int squadOrder(int squadId, String team) {
        if (squadId == 0) return Integer.MAX_VALUE;
        int n = com.pigeostudios.pwp.warfare.client.gui.SquadUIHelper.displayNumber(squadId, team);
        return n > 0 ? n : Integer.MAX_VALUE - 1;
    }

    private static void drawPing(GuiGraphics g, Font font, Row r, int x, int w, int y) {
        right(g, font, r.pingText, x, w, y, pingColor(r.ping()));
    }

    private static int pingColor(int ping) {
        if (ping < 0) return PWPTheme.Text.MUTED;
        if (ping < 80) return PWPTheme.Text.BODY;
        return ping < 200 ? PWPTheme.Text.ACCENT : PWPTheme.Text.DANGER;
    }

    /** Число по правому краю колонки {@code [x, x + w)} (свод, раздел 3). */
    private static void right(GuiGraphics g, Font font, String s, int x, int w, int y, int color) {
        if (w <= 0) return;
        text(g, font, Component.literal(s), x + w - font.width(s), y, color);
    }

    /** Верх текста по центру строки: по высоте глифа (шрифт − 1), нечётный остаток — вверх (свод, раздел 20). */
    private static int textY(Rect r, Font font) {
        return r.y() + (r.h() - (font.lineHeight - 1)) / 2;
    }

    private static int teamColor(String team) {
        return team.equals("BLUE") ? WTheme.TEAM_BLUE : WTheme.TEAM_RED;
    }

    private static void text(GuiGraphics g, Font font, Component c, int x, int y, int color) {
        UIDraw.text(g, font, c, x, y, color, false);
    }

    /** Фракция команды из lang («ЧВК», «Россия»); нет фракции — «Синие»/«Красные». */
    private static String faction(String team) {
        String f = state == null ? "" : str(state, team.equals("BLUE") ? "blueFaction" : "redFaction");
        if (f.isEmpty() || f.equals("none")) {
            return Component.translatable(
                            team.equals("BLUE") ? "gui.pwpwarfare.map.team_blue" : "gui.pwpwarfare.map.team_red")
                    .getString();
        }
        return com.pwp.coreclient.gui.screens.tabs.LobbyText.faction(f).getString();
    }

    private static int tickets(String team) {
        return state == null ? 0 : num(state, team.equals("BLUE") ? "blueTickets" : "redTickets");
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    private static int num(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsInt() : 0;
    }

    /** Для превью: подставить данные. */
    public static void setPreviewState(JsonObject o) {
        setState(o);
    }
}
