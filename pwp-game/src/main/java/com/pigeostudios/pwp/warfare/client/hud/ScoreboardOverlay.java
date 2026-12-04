package com.pigeostudios.pwp.warfare.client.hud;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.client.gui.ui.WHud;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.hud.ScoreboardLayout;
import com.pigeostudios.pwp.warfare.stats.ScoreboardData;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.network.data.ClientDataResponses;
import com.pwp.coreclient.network.data.DataRequest;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Табло по Tab в матче (этап 15 ROADMAP) вместо ванильного списка игроков. Слева широкая колонка своей команды по
 * отрядам (роль, У/С, оживления, помощь, очки, пинг), справа узкая колонка врага — ники и пинг; снизу личный вклад.
 * Данные — {@link ScoreboardData} (сервер решает, что видно: статов и тикетов врага у клиента нет), запрос раз в
 * секунду, пока Tab зажат. В лобби — ванильный список.
 */
@OnlyIn(Dist.CLIENT)
public final class ScoreboardOverlay {
    private static final Logger LOG = LoggerFactory.getLogger(ScoreboardOverlay.class);
    private static JsonObject state;
    private static int ticks;

    private ScoreboardOverlay() {}

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(ScoreboardOverlay::onTick);
        // раньше limit/ClientEvents, который гасит ванильный список игроков в выживании: иначе табло не рисовалось
        MinecraftForge.EVENT_BUS.addListener(
                net.minecraftforge.eventbus.api.EventPriority.HIGH,
                false,
                RenderGuiOverlayEvent.Pre.class,
                ScoreboardOverlay::onOverlay);
        ClientDataResponses.listen((type, json) -> {
            if (!ScoreboardData.TYPE.equals(type)) return;
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                Minecraft.getInstance().execute(() -> state = o);
            } catch (RuntimeException e) {
                LOG.warn("Табло: битый ответ", e);
            }
        });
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

    private record Row(
            String name,
            String squad,
            int squadId,
            boolean leader,
            String role,
            int k,
            int d,
            int r,
            int a,
            int score,
            int ping,
            boolean downed,
            JsonObject badge,
            String clan) {
        /** Ник с тегом клана «[TAG] Ник» — как в Squad, тег видят обе команды. */
        String tagged() {
            return clan.isEmpty() ? name : "[" + clan + "] " + name;
        }
    }

    private static List<Row> rows(String team) {
        List<Row> out = new ArrayList<>();
        if (state == null || !state.has(team) || !state.get(team).isJsonArray()) return out;
        for (JsonElement el : state.getAsJsonArray(team)) {
            JsonObject p = el.getAsJsonObject();
            out.add(new Row(
                    str(p, "name"),
                    str(p, "squad"),
                    num(p, "squadId"),
                    p.has("leader") && p.get("leader").getAsBoolean(),
                    str(p, "role"),
                    num(p, "kills"),
                    num(p, "deaths"),
                    num(p, "revives"),
                    num(p, "assists"),
                    num(p, "score"),
                    p.has("ping") ? num(p, "ping") : -1,
                    p.has("downed") && p.get("downed").getAsBoolean(),
                    p,
                    str(p, "clan")));
        }
        return out;
    }

    static void render(GuiGraphics g, int sw, int sh) {
        Font font = Minecraft.getInstance().font;
        String me = Minecraft.getInstance().player == null
                ? ""
                : Minecraft.getInstance().player.getGameProfile().getName();
        String myTeam = Minecraft.getInstance().player != null
                        && Minecraft.getInstance().player.getTeam() != null
                ? Minecraft.getInstance().player.getTeam().getName().toUpperCase(java.util.Locale.ROOT)
                : "BLUE";
        if (!myTeam.equals("RED")) myTeam = "BLUE";
        String enemy = myTeam.equals("BLUE") ? "RED" : "BLUE";

        // по Tab справа открыта быстрая карта — табло занимает место слева от неё
        boolean mapOpen = com.pigeostudios.pwp.warfare.client.ClientData.isMapOpen;
        int sideMapX = com.pigeostudios.pwp.warfare.client.WarfareOverlay.sideMapX(sw, sh);
        int area = ScoreboardLayout.area(sw, mapOpen, sideMapX);
        int w = ScoreboardLayout.panelWidth(sw, mapOpen, sideMapX);
        int x = (area - w) / 2;
        int y = Math.max(8, sh / 10);
        // плашка голосования / кровотечения слева сверху — табло под ней, если колонки пересекаются
        var zones = com.pigeostudios.pwp.warfare.client.gui.ui.WHud.zones();
        if (SideHud.topLeftBottom() > 0 && x < zones.leftColumn().right())
            y = Math.max(y, SideHud.topLeftBottom() + com.pwp.coreclient.ui.hud.HudZones.GAP * 2);
        int lh = font.lineHeight + 2;
        int maxH = sh - y - 12;
        int headerH = lh + 6;
        Rect panel = Rect.of(x, y, w, maxH);
        UIDraw.glass(g, panel, 0.92F, true);
        // кто смотрит: команда видит себя подробно, модератор-наблюдатель — обе, без команды — только списки
        String viewer = state == null ? "" : str(state, "viewer");
        drawHeader(g, font, Rect.of(x, y, w, headerH), viewer, myTeam, enemy);
        if (state == null) {
            UIDraw.text(
                    g,
                    font,
                    Component.translatable("pwp_core.ui.loading"),
                    x + 8,
                    y + headerH + 6,
                    PWPTheme.Text.MUTED,
                    false);
            return;
        }
        boolean observer = com.pigeostudios.pwp.warfare.match.TeamVisibility.ALL.equals(viewer);
        boolean leftFull = observer || viewer.equals(myTeam);
        List<Row> own = rows(myTeam);
        List<Row> other = rows(enemy);
        ScoreboardLayout.Metrics m = metrics(font, own, other);
        // колонки команд по ширине (ScoreboardLayout): рядом, если обе влезают с ником целиком, иначе враг под своей
        int inner = w - 2 * ScoreboardLayout.PAD;
        ScoreboardLayout.Split split = ScoreboardLayout.split(inner, leftFull, observer, m);
        int left = x + ScoreboardLayout.PAD;
        int top = y + headerH + 4;
        int bottom = y + maxH - 4;
        if (state.has("me")) {
            bottom -= lh + 3;
            drawMyStats(g, font, state.getAsJsonObject("me"), left, bottom + 3, inner);
        }
        int end = drawTeam(g, font, own, left, top, split.leftW(), bottom, lh, me, leftFull, myTeam, m);
        int enemyTop = split.stacked() ? end + lh / 2 : top;
        drawTeam(g, font, other, left + split.rightX(), enemyTop, split.rightW(), bottom, lh, me, observer, enemy, m);
    }

    /**
     * Заголовок: слева своя команда и её тикеты (наблюдателю — обе), справа карта, режим и время боя — что не влезло
     * по ширине, отбрасывается (сначала карта, затем режим).
     */
    private static void drawHeader(GuiGraphics g, Font font, Rect r, String viewer, String myTeam, String enemy) {
        Component title;
        if (com.pigeostudios.pwp.warfare.match.TeamVisibility.ALL.equals(viewer)) {
            title = Component.translatable(
                    "gui.pwpwarfare.scoreboard.title_observer",
                    faction(myTeam),
                    tickets(myTeam),
                    tickets(enemy),
                    faction(enemy));
        } else if (viewer.equals(myTeam)) {
            title = Component.translatable("gui.pwpwarfare.scoreboard.title", faction(myTeam), tickets(myTeam));
        } else {
            title = Component.translatable("gui.pwpwarfare.keyhelp.scoreboard");
        }
        UIDraw.header(g, font, r, UIIcon.PROFILE, title, PWPTheme.Text.HEADING, 1F);
        if (state == null) return;
        String map = com.pigeostudios.pwp.warfare.client.MatchNames.map(str(state, "map"))
                .getString();
        String mode = com.pigeostudios.pwp.warfare.client.MatchNames.mode(str(state, "mode"))
                .getString();
        long start = com.pigeostudios.pwp.warfare.client.ClientData.matchStartTime;
        long sec = start > 0L ? (System.currentTimeMillis() - start) / 1000L : -1L;
        String time = sec < 0 ? "" : String.format(java.util.Locale.ROOT, "%d:%02d", sec / 60, sec % 60);
        int room = r.w() - font.width(title) - 40; // значок и поля заголовка
        for (String[] parts : new String[][] {{map, mode, time}, {mode, time}, {time}}) {
            String info = java.util.Arrays.stream(parts)
                    .filter(s -> !s.isEmpty())
                    .collect(java.util.stream.Collectors.joining("  ·  "));
            if (info.isEmpty() || font.width(info) > room) continue;
            text(
                    g,
                    font,
                    Component.literal(info),
                    r.right() - 8 - font.width(info),
                    r.y() + (r.h() - font.lineHeight) / 2 + 1,
                    PWPTheme.Text.MUTED);
            return;
        }
    }

    /** Личный вклад за матч — то, чего нет в колонках: захваты, техника, логистика, лечение. */
    private static void drawMyStats(GuiGraphics g, Font font, JsonObject s, int x, int y, int w) {
        UIDraw.rect(g, Rect.of(x, y - 2, w, 1), WTheme.MAP_LABEL_BG);
        Component line = Component.translatable(
                "gui.pwpwarfare.scoreboard.my_stats",
                num(s, "captures"),
                num(s, "vehicles"),
                num(s, "logistics"),
                num(s, "healing"));
        text(g, font, UIDraw.ellipsize(font, line, w - 4), x + 2, y + 1, PWPTheme.Text.MUTED);
    }

    /**
     * Замеры шрифта для раскладки: ник — самый длинный в списках (со «★ »), не шире 16 символов; меньше 13 символов
     * ник не ужимается, пока есть что прятать; роль — самая длинная, не шире 8 «W».
     */
    private static ScoreboardLayout.Metrics metrics(Font font, List<Row> own, List<Row> other) {
        int cap = font.width("★ [WWWWW] " + "0".repeat(16));
        int nick = font.width(Component.translatable("gui.pwpwarfare.scoreboard.player"));
        int role = font.width(Component.translatable("gui.pwpwarfare.scoreboard.role"));
        int ping = Math.max(font.width("0000"), font.width(Component.translatable("gui.pwpwarfare.scoreboard.ping")));
        int score = Math.max(font.width("0000"), font.width(Component.translatable("gui.pwpwarfare.scoreboard.score")));
        for (List<Row> list : List.of(own, other)) {
            for (Row r : list) {
                nick = Math.max(nick, font.width("★ " + r.tagged()));
                role = Math.max(role, font.width(roleName(r)));
            }
        }
        nick = Math.min(nick, cap);
        int nickMin = Math.min(nick, font.width("★ " + "0".repeat(13)));
        int roleMax = Math.min(role, font.width("W".repeat(18)));
        role = Math.min(role, font.width("WWWWWWWW"));
        return new ScoreboardLayout.Metrics(nick, nickMin, role, roleMax, font.width("00"), ping, score, 8);
    }

    private static String roleName(Row r) {
        // «Unassigned» — служебное имя «без роли» (CURRENT_KIT), игроку его не показываем
        return r.role().isEmpty() || "Unassigned".equals(r.role())
                ? "—"
                : com.pigeostudios.pwp.warfare.client.gui.deploy.DeployData.getDisplayName(r.role());
    }

    /**
     * Своя команда — отряды и подробности; враг — ники и пинг по алфавиту (порядок не выдаёт, кто как играет). Колонки
     * — {@link ScoreboardLayout} (ник главный: при нехватке места прячутся «П», «Роль», затем «О/С/У»). Возвращает низ
     * нарисованного.
     */
    private static int drawTeam(
            GuiGraphics g,
            Font font,
            List<Row> list,
            int x,
            int y,
            int w,
            int bottom,
            int lh,
            String me,
            boolean detailed,
            String team,
            ScoreboardLayout.Metrics m) {
        if (y + lh * 3 > bottom) return y;
        int teamColor = team.equals("BLUE") ? WTheme.TEAM_BLUE : WTheme.TEAM_RED;
        UIDraw.rect(g, Rect.of(x, y, w, 2), teamColor);
        y += 4;
        ScoreboardLayout.Columns col = detailed ? ScoreboardLayout.detailed(w, m) : ScoreboardLayout.brief(w, m);
        int nameX = x + ScoreboardLayout.NAME_INSET;
        int nameW = Math.max(0, col.nameW() - ScoreboardLayout.NAME_INSET);
        int mc = PWPTheme.Text.MUTED;
        Component caption = Component.translatable("gui.pwpwarfare.scoreboard.team", faction(team), list.size());
        text(g, font, UIDraw.ellipsize(font, caption, w - 4), nameX, y, PWPTheme.Text.HEADING);
        y += lh;
        text(
                g,
                font,
                UIDraw.ellipsize(font, Component.translatable("gui.pwpwarfare.scoreboard.player"), nameW),
                nameX,
                y,
                mc);
        if (detailed) {
            if (col.showRole())
                text(
                        g,
                        font,
                        UIDraw.ellipsize(font, Component.translatable("gui.pwpwarfare.scoreboard.role"), col.roleW()),
                        x + col.roleX(),
                        y,
                        mc);
            if (col.kX() >= 0)
                text(g, font, Component.translatable("gui.pwpwarfare.scoreboard.kills_short"), x + col.kX(), y, mc);
            if (col.dX() >= 0)
                text(g, font, Component.translatable("gui.pwpwarfare.scoreboard.deaths_short"), x + col.dX(), y, mc);
            if (col.rX() >= 0)
                text(g, font, Component.translatable("gui.pwpwarfare.scoreboard.revives_short"), x + col.rX(), y, mc);
            if (col.aX() >= 0)
                text(g, font, Component.translatable("gui.pwpwarfare.scoreboard.assists_short"), x + col.aX(), y, mc);
            text(g, font, Component.translatable("gui.pwpwarfare.scoreboard.score"), x + col.scoreX(), y, mc);
        }
        text(g, font, Component.translatable("gui.pwpwarfare.scoreboard.ping"), x + col.pingX(), y, mc);
        y += lh;
        List<Row> sorted = new ArrayList<>(list);
        int shown = 0;
        if (detailed) {
            // по отрядам: сначала отряды по id, «без отряда» в конце; лидер первым
            Map<Integer, List<Row>> bySquad = new LinkedHashMap<>();
            sorted.sort(Comparator.comparingInt((Row r) -> squadOrder(r.squadId(), team))
                    .thenComparingInt(Row::squadId)
                    .thenComparing(r -> !r.leader())
                    .thenComparing(Comparator.comparingInt(Row::score).reversed()));
            for (Row r : sorted)
                bySquad.computeIfAbsent(r.squadId(), k -> new ArrayList<>()).add(r);
            for (var en : bySquad.entrySet()) {
                if (y + lh > bottom) break;
                drawSquadHead(g, font, en.getValue(), team, x, y, w, col, lh);
                y += lh;
                for (Row r : en.getValue()) {
                    int c = r.name().equals(me)
                            ? PWPTheme.Colors.TEXT_ACCENT
                            : r.downed() ? PWPTheme.Text.DANGER : PWPTheme.Text.BODY;
                    String name = (r.leader() ? "★ " : "  ") + r.tagged();
                    // этап 8: нашивка и титул после ника — сервер шлёт их только своей команде. Ник главный и ради
                    // титула не режется; не влезают оба — значки второй строкой под ником (NameBadgeFit), совсем
                    // узко — значков нет (CosmeticBadges.draw сам пропускает, если места меньше «…»)
                    Component full = Component.literal(name);
                    JsonObject b = r.badge();
                    String patch = com.pwp.cosmetics.client.CosmeticBadges.str(b, "patch");
                    // ранг роли, нашивка и титул — одной шириной (ранг и нашивка не режутся)
                    int badgeW = com.pwp.cosmetics.client.CosmeticBadges.width(font, b);
                    int rankW = com.pwp.cosmetics.client.CosmeticBadges.rankOf(b) > 0 ? font.lineHeight + 3 : 0;
                    int patchW = rankW + com.pwp.cosmetics.client.CosmeticBadges.width(font, "", "", patch);
                    int minBadge = patchW + (patchW > 0 ? 3 : 0) + font.width("WWWWW");
                    var fit = com.pwp.coreclient.ui.layout.NameBadgeFit.fit(
                            nameW, font.width(full), badgeW, minBadge, BADGE_GAP);
                    int rowH = fit.secondLine() ? lh * 2 : lh;
                    if (y + rowH > bottom) break;
                    Component nameC = UIDraw.ellipsize(font, full, fit.nameMax());
                    if (b.has("founder")) {
                        // основатель в креативе: подложка тлеющего угля и ник переливом адского огня
                        UIDraw.rect(g, Rect.of(x, y - 1, w, rowH), 0x2AD8180E);
                        nameC = com.pwp.cosmetics.client.founder.FounderText.shimmer(
                                nameC.getString(), System.currentTimeMillis());
                    }
                    text(g, font, nameC, nameX, y, c);
                    if (badgeW > 0) {
                        if (fit.secondLine()) {
                            int indent = font.width("  ");
                            com.pwp.cosmetics.client.CosmeticBadges.draw(
                                    g, font, nameX + indent, y + lh, b, nameW - indent, PWPTheme.Text.MUTED);
                        } else {
                            int bx = nameX + font.width(nameC) + BADGE_GAP;
                            com.pwp.cosmetics.client.CosmeticBadges.draw(
                                    g, font, bx, y, b, fit.badgeMax(), PWPTheme.Text.MUTED);
                        }
                    }
                    if (col.showRole())
                        text(
                                g,
                                font,
                                UIDraw.ellipsize(font, Component.literal(roleName(r)), col.roleW()),
                                x + col.roleX(),
                                y,
                                PWPTheme.Text.MUTED);
                    if (col.kX() >= 0) text(g, font, Component.literal(String.valueOf(r.k())), x + col.kX(), y, c);
                    if (col.dX() >= 0) text(g, font, Component.literal(String.valueOf(r.d())), x + col.dX(), y, c);
                    if (col.rX() >= 0) text(g, font, Component.literal(String.valueOf(r.r())), x + col.rX(), y, c);
                    if (col.aX() >= 0) text(g, font, Component.literal(String.valueOf(r.a())), x + col.aX(), y, c);
                    text(
                            g,
                            font,
                            Component.literal(String.valueOf(r.score())),
                            x + col.scoreX(),
                            y,
                            PWPTheme.Text.HEADING);
                    drawPing(g, font, r.ping(), x + col.pingX(), y);
                    y += rowH;
                    shown++;
                }
            }
        } else {
            sorted.sort(Comparator.comparing(Row::name, String.CASE_INSENSITIVE_ORDER));
            for (Row r : sorted) {
                if (y + lh > bottom) break;
                text(
                        g,
                        font,
                        UIDraw.ellipsize(font, Component.literal(r.tagged()), nameW),
                        nameX,
                        y,
                        PWPTheme.Text.BODY);
                drawPing(g, font, r.ping(), x + col.pingX(), y);
                y += lh;
                shown++;
            }
        }
        if (shown < list.size() && y <= bottom) {
            text(
                    g,
                    font,
                    Component.translatable("gui.pwpwarfare.scoreboard.more", list.size() - shown),
                    x + 2,
                    Math.min(y, bottom - lh),
                    PWPTheme.Text.MUTED);
            y += lh;
        }
        return y;
    }

    /** Порядок отрядов — как в списке отрядов (отряд командира первым), «без отряда» в конце. */
    private static int squadOrder(int squadId, String team) {
        if (squadId == 0) return Integer.MAX_VALUE;
        int n = com.pigeostudios.pwp.warfare.client.gui.SquadUIHelper.displayNumber(squadId, team);
        return n > 0 ? n : Integer.MAX_VALUE - 1;
    }

    /** Плашка отряда: номер, название, численность, пометка командира; под «Очки» — сумма отряда. */
    private static void drawSquadHead(
            GuiGraphics g,
            Font font,
            List<Row> members,
            String team,
            int x,
            int y,
            int w,
            ScoreboardLayout.Columns col,
            int lh) {
        int id = members.get(0).squadId();
        UIDraw.rect(g, Rect.of(x, y - 1, w, lh), WTheme.MAP_LABEL_BG);
        var head = Component.empty();
        if (id == 0) {
            head.append(Component.translatable("gui.pwpwarfare.scoreboard.no_squad"))
                    .append("  ·  " + members.size());
        } else {
            int n = com.pigeostudios.pwp.warfare.client.gui.SquadUIHelper.displayNumber(id, team);
            head.append((n > 0 ? n + "  " : "") + members.get(0).squad() + "  ·  " + members.size());
            int cmd = team.equals("BLUE")
                    ? com.pigeostudios.pwp.warfare.client.ClientData.blueCMDId
                    : com.pigeostudios.pwp.warfare.client.ClientData.redCMDId;
            if (id == cmd) head.append("  ·  ").append(Component.translatable("gui.pwpwarfare.scoreboard.commander"));
        }
        text(g, font, UIDraw.ellipsize(font, head, col.scoreX() - 6), x + 2, y, PWPTheme.Text.HEADING);
        int sum = members.stream().mapToInt(Row::score).sum();
        text(g, font, Component.literal(String.valueOf(sum)), x + col.scoreX(), y, PWPTheme.Text.MUTED);
    }

    private static void drawPing(GuiGraphics g, Font font, int ping, int x, int y) {
        text(g, font, Component.literal(ping < 0 ? "—" : String.valueOf(ping)), x, y, pingColor(ping));
    }

    /** Зазор между ником и нашивкой/титулом. */
    private static final int BADGE_GAP = 4;

    private static int pingColor(int ping) {
        if (ping < 0) return PWPTheme.Text.MUTED;
        if (ping < 80) return PWPTheme.Text.BODY;
        return ping < 200 ? PWPTheme.Text.ACCENT : PWPTheme.Text.DANGER;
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
        state = o;
    }
}
