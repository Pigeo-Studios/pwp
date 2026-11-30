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
 * Табло по Tab в матче (этап 15 ROADMAP) вместо ванильного списка игроков. Слева своя команда по отрядам
 * (роль, У/С, оживления, очки, пинг), справа враг — ники и очки. Данные — {@link ScoreboardData} (сервер решает,
 * что видно), запрос раз в секунду, пока Tab зажат. В лобби — ванильный список.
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
            int score,
            int ping,
            boolean downed,
            JsonObject badge) {}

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
                    num(p, "score"),
                    p.has("ping") ? num(p, "ping") : -1,
                    p.has("downed") && p.get("downed").getAsBoolean(),
                    p));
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
        // заголовок: команды, тикеты, режим
        UIDraw.glass(g, panel, 0.92F, true);
        String mode = state == null ? "" : modeName(str(state, "mode"));
        Component title = Component.translatable(
                "gui.pwpwarfare.scoreboard.title",
                faction(myTeam),
                tickets(myTeam),
                tickets(enemy),
                faction(enemy),
                mode);
        UIDraw.header(g, font, Rect.of(x, y, w, headerH), UIIcon.PROFILE, title, PWPTheme.Text.HEADING, 1F);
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
        // модератор-наблюдатель (сервер шлёт обе команды полностью) — обе колонки подробные
        boolean observer = com.pigeostudios.pwp.warfare.match.TeamVisibility.ALL.equals(str(state, "viewer"));
        List<Row> own = rows(myTeam);
        List<Row> other = rows(enemy);
        ScoreboardLayout.Metrics m = metrics(font, own, other);
        // колонки команд по ширине (ScoreboardLayout): рядом, если обе влезают с ником целиком, иначе враг под своей
        int inner = w - 2 * ScoreboardLayout.PAD;
        ScoreboardLayout.Split split = ScoreboardLayout.split(inner, observer, m);
        int left = x + ScoreboardLayout.PAD;
        int top = y + headerH + 4;
        int bottom = y + maxH - 4;
        int end = drawTeam(g, font, own, left, top, split.ownW(), bottom, lh, me, true, myTeam, m);
        int enemyTop = split.stacked() ? end + lh / 2 : top;
        drawTeam(g, font, other, left + split.enemyX(), enemyTop, split.enemyW(), bottom, lh, me, observer, enemy, m);
    }

    /**
     * Замеры шрифта для раскладки: ник — самый длинный в списках (со «★ »), не шире 16 символов; меньше 13 символов
     * ник не ужимается, пока есть что прятать; роль — самая длинная, не шире 8 «W».
     */
    private static ScoreboardLayout.Metrics metrics(Font font, List<Row> own, List<Row> other) {
        int cap = font.width("★ " + "0".repeat(16));
        int nick = font.width(Component.translatable("gui.pwpwarfare.scoreboard.player"));
        int role = font.width(Component.translatable("gui.pwpwarfare.scoreboard.role"));
        for (List<Row> list : List.of(own, other)) {
            for (Row r : list) {
                nick = Math.max(nick, font.width("★ " + r.name()));
                role = Math.max(role, font.width(roleName(r)));
            }
        }
        nick = Math.min(nick, cap);
        int nickMin = Math.min(nick, font.width("★ " + "0".repeat(13)));
        role = Math.min(role, font.width("WWWWWWWW"));
        return new ScoreboardLayout.Metrics(
                nick, nickMin, role, font.width("00"), font.width("000ms"), font.width("0000"), 8);
    }

    private static String roleName(Row r) {
        // «Unassigned» — служебное имя «без роли» (CURRENT_KIT), игроку его не показываем
        return r.role().isEmpty() || "Unassigned".equals(r.role())
                ? "—"
                : com.pigeostudios.pwp.warfare.client.gui.deploy.DeployData.getDisplayName(r.role());
    }

    /**
     * Своя команда — отряды и подробности; враг — ники и очки (сервер подробностей не шлёт). Колонки —
     * {@link ScoreboardLayout} (ник главный: при нехватке места прячутся «ms», «Роль», затем «О/С/У»). Возвращает
     * низ нарисованного.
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
        int teamColor = team.equals("BLUE") ? WTheme.TEAM_BLUE : WTheme.TEAM_RED;
        UIDraw.rect(g, Rect.of(x, y, w, 2), teamColor);
        y += 4;
        ScoreboardLayout.Columns col = detailed ? ScoreboardLayout.detailed(w, m) : ScoreboardLayout.brief(w, m);
        int nameX = x + 2;
        int nameW = Math.max(0, col.nameW() - 2);
        int mc = PWPTheme.Text.MUTED;
        if (detailed) {
            text(
                    g,
                    font,
                    UIDraw.ellipsize(font, Component.translatable("gui.pwpwarfare.scoreboard.player"), nameW),
                    nameX,
                    y,
                    mc);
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
            if (col.pingX() >= 0) text(g, font, Component.literal("ms"), x + col.pingX(), y, mc);
        }
        text(g, font, Component.translatable("gui.pwpwarfare.scoreboard.score"), x + col.scoreX(), y, mc);
        y += lh;
        List<Row> sorted = new ArrayList<>(list);
        int shown = 0;
        if (detailed) {
            // по отрядам: сначала отряды по id, «без отряда» в конце; лидер первым
            Map<String, List<Row>> bySquad = new LinkedHashMap<>();
            sorted.sort(Comparator.comparingInt((Row r) -> r.squadId() == 0 ? Integer.MAX_VALUE : r.squadId())
                    .thenComparing(r -> !r.leader())
                    .thenComparing(Comparator.comparingInt(Row::score).reversed()));
            for (Row r : sorted)
                bySquad.computeIfAbsent(r.squadId() == 0 ? "" : r.squad(), k -> new ArrayList<>())
                        .add(r);
            for (var en : bySquad.entrySet()) {
                if (y + lh > bottom) break;
                Component head = en.getKey().isEmpty()
                        ? Component.translatable("gui.pwpwarfare.scoreboard.no_squad")
                        : Component.literal(
                                en.getKey() + "  ·  " + en.getValue().size());
                UIDraw.rect(g, Rect.of(x, y - 1, w, lh), WTheme.MAP_LABEL_BG);
                text(g, font, UIDraw.ellipsize(font, head, w - 4), x + 2, y, PWPTheme.Text.HEADING);
                y += lh;
                for (Row r : en.getValue()) {
                    int c = r.name().equals(me)
                            ? PWPTheme.Colors.TEXT_ACCENT
                            : r.downed() ? PWPTheme.Text.DANGER : PWPTheme.Text.BODY;
                    String name = (r.leader() ? "★ " : "  ") + r.name();
                    // этап 8: нашивка и титул после ника — сервер шлёт их только своей команде. Ник главный и ради
                    // титула не режется; не влезают оба — значки второй строкой под ником (NameBadgeFit), совсем
                    // узко — значков нет (CosmeticBadges.draw сам пропускает, если места меньше «…»)
                    Component full = Component.literal(name);
                    JsonObject b = r.badge();
                    String patch = com.pwp.cosmetics.client.CosmeticBadges.str(b, "patch");
                    int badgeW = com.pwp.cosmetics.client.CosmeticBadges.width(
                            font,
                            com.pwp.cosmetics.client.CosmeticBadges.str(b, "title"),
                            com.pwp.cosmetics.client.CosmeticBadges.str(b, "titleName"),
                            patch);
                    int patchW = com.pwp.cosmetics.client.CosmeticBadges.width(font, "", "", patch);
                    int minBadge = patchW + (patchW > 0 ? 3 : 0) + font.width("WWWWW");
                    var fit = com.pwp.coreclient.ui.layout.NameBadgeFit.fit(
                            nameW, font.width(full), badgeW, minBadge, BADGE_GAP);
                    int rowH = fit.secondLine() ? lh * 2 : lh;
                    if (y + rowH > bottom) break;
                    Component nameC = UIDraw.ellipsize(font, full, fit.nameMax());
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
                    if (col.pingX() >= 0)
                        text(
                                g,
                                font,
                                Component.literal(r.ping() < 0 ? "—" : String.valueOf(r.ping())),
                                x + col.pingX(),
                                y,
                                pingColor(r.ping()));
                    text(
                            g,
                            font,
                            Component.literal(String.valueOf(r.score())),
                            x + col.scoreX(),
                            y,
                            PWPTheme.Text.HEADING);
                    y += rowH;
                    shown++;
                }
            }
        } else {
            sorted.sort(Comparator.comparingInt(Row::score).reversed());
            for (Row r : sorted) {
                if (y + lh > bottom) break;
                text(g, font, UIDraw.ellipsize(font, Component.literal(r.name()), nameW), nameX, y, PWPTheme.Text.BODY);
                text(g, font, Component.literal(String.valueOf(r.score())), x + col.scoreX(), y, PWPTheme.Text.HEADING);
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

    /** Режим из lang ({@code pwp_core.mode.<id>}: «Наступление»), иначе id заглавными. */
    private static String modeName(String id) {
        if (id.isEmpty()) return "";
        return Component.translatableWithFallback(
                        "pwp_core.mode." + id.toLowerCase(java.util.Locale.ROOT), id.toUpperCase(java.util.Locale.ROOT))
                .getString();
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
