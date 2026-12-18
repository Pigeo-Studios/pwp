package com.pigeostudios.pwp.warfare.client.gui.map;

import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.gui.SquadMapRenderer;
import com.pigeostudios.pwp.warfare.client.gui.SquadUIHelper;
import com.pigeostudios.pwp.warfare.client.gui.ui.AnimMap;
import com.pigeostudios.pwp.warfare.client.gui.ui.WDraw;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.vehicles.VehicleCategory;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UITooltip;
import com.pwp.coreclient.ui.layout.Align;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Легенда техники карты M: по командам — тип техники с иконкой и «живых/всего» (цвет: все целы /
 * часть потеряна / ни одной), тултип — боеготовность и таймеры респавна своей команды. Заголовок
 * рисует панель-владелец; тултип возвращается вызывающему (рисуется вне scissor).
 */
@OnlyIn(Dist.CLIENT)
public final class VehicleLegend {
    private final AnimMap hover = new AnimMap();

    /**
     * Группа легенды: категория пула (площадки 16b) или, у старых спавнеров, тип по маркеру. Ключ, ключ наведения,
     * подписи и номера держащих отрядов посчитаны один раз — пересчёт только при новых списках с сервера.
     */
    private static final class Group {
        private final String team;
        private final String type;
        private final String category;
        private final int alive;
        private final int total;
        private final boolean allSpawned;
        private final String key;
        private final String hoverKey;
        private final Component label;
        private final Component count;
        /** Номера держащих отрядов (зависят и от списка отрядов — см. {@link #refreshHolders}). */
        private List<Integer> holders = List.of();
        /** Бейдж «1,3» перед счётчиком; null — машины группы никто не держит. */
        private Component holdText;

        Group(String team, String type, String category, int alive, int total, boolean allSpawned) {
            this.team = team;
            this.type = type;
            this.category = category;
            this.alive = alive;
            this.total = total;
            this.allSpawned = allSpawned;
            this.key = category.isEmpty() ? type : category;
            this.hoverKey = team + key;
            String k = VehicleCategory.langKey(category);
            this.label = k != null && I18n.exists(k) ? Component.translatable(k) : Component.literal(type);
            this.count = Component.literal(alive + "/" + total);
        }

        String team() {
            return team;
        }

        String type() {
            return type;
        }

        String category() {
            return category;
        }

        int alive() {
            return alive;
        }

        int total() {
            return total;
        }

        boolean allSpawned() {
            return allSpawned;
        }

        String key() {
            return key;
        }

        Component label() {
            return label;
        }
    }

    // ── кэш групп: списки площадок и техники сервер присылает новыми целиком — сверяем по экземпляру
    private static List<WarfareWorldData.SpawnerInfo> cachedSpawners;
    private static List<WarfareWorldData.VehicleRecord> cachedVehicles;
    private static Language cachedLang;
    private static List<Group> cachedGroups = List.of();
    private static boolean holdersValid;
    // снимок отрядов (номер отряда = порядок id в команде и командир) — список отрядов меняется на месте
    private static int[] sqIds = new int[0];
    private static String[] sqTeams = new String[0];
    private static String[] sqDims = new String[0];
    private static int sqCmdBlue = Integer.MIN_VALUE;
    private static int sqCmdRed = Integer.MIN_VALUE;

    /** Группы с номерами держащих отрядов; пересчёт — только если сменились площадки, техника, отряды или язык. */
    private static List<Group> cached() {
        List<WarfareWorldData.SpawnerInfo> sp = ClientData.clientSpawners;
        Language lang = Language.getInstance();
        if (sp != cachedSpawners || lang != cachedLang) {
            cachedSpawners = sp;
            cachedLang = lang;
            cachedGroups = groups();
            holdersValid = false;
        }
        if (ClientData.clientVehicles != cachedVehicles) {
            cachedVehicles = ClientData.clientVehicles;
            holdersValid = false;
        }
        if (squadsChanged()) holdersValid = false;
        if (!holdersValid) {
            for (Group gr : cachedGroups) refreshHolders(gr);
            holdersValid = true;
        }
        return cachedGroups;
    }

    private static void refreshHolders(Group gr) {
        gr.holders = holders(gr);
        if (gr.holders.isEmpty()) {
            gr.holdText = null;
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (int n : gr.holders) sb.append(sb.length() == 0 ? "" : ",").append(n);
        gr.holdText = Component.literal(sb.toString());
    }

    /** Сменились отряды (id, команда, измерение, порядок) или командиры — запоминает новый снимок. */
    private static boolean squadsChanged() {
        List<WarfareWorldData.Squad> l = ClientData.clientSquads;
        boolean same = sqIds.length == l.size() && sqCmdBlue == ClientData.blueCMDId && sqCmdRed == ClientData.redCMDId;
        for (int i = 0; same && i < l.size(); i++) {
            WarfareWorldData.Squad q = l.get(i);
            same = q.id == sqIds[i]
                    && java.util.Objects.equals(q.team, sqTeams[i])
                    && java.util.Objects.equals(q.dimension, sqDims[i]);
        }
        if (same) return false;
        int n = l.size();
        sqIds = new int[n];
        sqTeams = new String[n];
        sqDims = new String[n];
        for (int i = 0; i < n; i++) {
            WarfareWorldData.Squad q = l.get(i);
            sqIds[i] = q.id;
            sqTeams[i] = q.team;
            sqDims[i] = q.dimension;
        }
        sqCmdBlue = ClientData.blueCMDId;
        sqCmdRed = ClientData.redCMDId;
        return true;
    }

    private static String keyOf(WarfareWorldData.SpawnerInfo s) {
        return s.category == null || s.category.isEmpty() ? s.type : s.category;
    }

    private static List<Group> groups() {
        List<Group> out = new ArrayList<>();
        if (ClientData.clientSpawners == null) return out;
        for (String team : new String[] {"BLUE", "RED"}) {
            Map<String, int[]> counts = new LinkedHashMap<>();
            Map<String, Boolean> spawned = new LinkedHashMap<>();
            Map<String, WarfareWorldData.SpawnerInfo> first = new LinkedHashMap<>();
            for (WarfareWorldData.SpawnerInfo s : ClientData.clientSpawners) {
                if (!s.team.equalsIgnoreCase(team)) continue;
                String key = keyOf(s);
                first.putIfAbsent(key, s);
                int[] c = counts.computeIfAbsent(key, k -> new int[2]);
                c[1]++;
                if (s.isAlive) c[0]++;
                spawned.merge(key, s.hasSpawnedOnce, Boolean::logicalAnd);
            }
            for (var e : counts.entrySet()) {
                var f = first.get(e.getKey());
                out.add(new Group(
                        team,
                        f.type,
                        f.category == null ? "" : f.category,
                        e.getValue()[0],
                        e.getValue()[1],
                        spawned.getOrDefault(e.getKey(), false)));
            }
        }
        return out;
    }

    /** Номера отрядов (как в списке), держащих машины/слоты группы: закреплённые машины и резервы площадок. */
    private static List<Integer> holders(Group gr) {
        List<Integer> out = new ArrayList<>();
        for (WarfareWorldData.SpawnerInfo s : ClientData.clientSpawners) {
            if (!s.team.equalsIgnoreCase(gr.team()) || !keyOf(s).equals(gr.key())) continue;
            int id = s.reservedSquad;
            if (s.isAlive && ClientData.clientVehicles != null) {
                for (var r : ClientData.clientVehicles) {
                    if (s.pos != null && s.pos.equals(r.spawnerPos) && r.claimSquad != 0) id = r.claimSquad;
                }
            }
            if (id == 0) continue;
            int num = SquadUIHelper.displayNumber(id, gr.team());
            if (num > 0 && !out.contains(num)) out.add(num);
        }
        out.sort(null);
        return out;
    }

    /** Строки тултипа «машина — кто держит» по каждой площадке группы. */
    private static void holderLines(Group gr, List<Component> lines) {
        for (WarfareWorldData.SpawnerInfo s : ClientData.clientSpawners) {
            if (!s.team.equalsIgnoreCase(gr.team()) || !keyOf(s).equals(gr.key())) continue;
            WarfareWorldData.Squad sq = null;
            boolean vehicle = false;
            int id = s.reservedSquad;
            if (s.isAlive && ClientData.clientVehicles != null) {
                for (var r : ClientData.clientVehicles) {
                    if (s.pos != null && s.pos.equals(r.spawnerPos) && r.claimSquad != 0) {
                        id = r.claimSquad;
                        vehicle = true;
                    }
                }
            }
            if (id == 0) continue;
            for (var q : ClientData.clientSquads)
                if (q.id == id && q.team != null && q.team.equalsIgnoreCase(s.team)) sq = q;
            int num = sq != null ? SquadUIHelper.displayNumber(sq) : id;
            String name = sq != null && sq.name != null ? sq.name : "";
            String kind = vehicle ? "claimed" : "reserved";
            Component who = name.isEmpty()
                    ? Component.translatable("gui.pwpwarfare.map.vehicle." + kind + "_num", num)
                    : Component.translatable("gui.pwpwarfare.map.vehicle." + kind + "_by", num, name);
            Component vn = VehicleNames.of(s);
            net.minecraft.network.chat.MutableComponent line = vn == null
                    ? who.copy()
                    : vn.copy().append(Component.literal(" — ")).append(who);
            lines.add(line.withStyle(st -> st.withColor(WTheme.MAP_CLAIM_RING)));
        }
    }

    public static boolean isEmpty() {
        return ClientData.clientSpawners == null || ClientData.clientSpawners.isEmpty();
    }

    /** Рисует легенду в области; возвращает тултип наведённой строки или null. */
    public UITooltip.Content render(GuiGraphics g, Rect area, int mx, int my) {
        Font font = Minecraft.getInstance().font;
        int rh = WTheme.SQUAD_ROW_H;
        int y = area.y();
        String team = null;
        UITooltip.Content tip = null;
        for (Group gr : cached()) {
            if (!gr.team().equals(team)) {
                team = gr.team();
                boolean blue = team.equals("BLUE");
                String faction = SquadMapRenderer.factionName(blue ? ClientData.BLUE_FACTION : ClientData.RED_FACTION);
                Component name = faction != null
                        ? Component.literal(faction)
                        : Component.translatable(blue ? "gui.pwpwarfare.map.team_blue" : "gui.pwpwarfare.map.team_red");
                WDraw.section(
                        g,
                        font,
                        Rect.of(area.x(), y, area.w(), font.lineHeight + Spacing.XS),
                        name,
                        blue ? WTheme.TEAM_BLUE : WTheme.TEAM_RED,
                        1F);
                y += font.lineHeight + Spacing.XS + Spacing.XXS;
            }
            Rect r = Rect.of(area.x(), y, area.w(), rh);
            y += rh + 1;
            if (r.y() > area.bottom()) continue;
            boolean over = area.contains(mx, my) && r.contains(mx, my);
            float h = hover.get(gr.hoverKey, over);
            if (h > 0.01F) UIDraw.rect(g, r, UIDraw.fade(WTheme.ROW_HOVER, h));
            String myTeam = Minecraft.getInstance().player != null
                            && Minecraft.getInstance().player.getTeam() != null
                    ? Minecraft.getInstance().player.getTeam().getName()
                    : "";
            ResourceLocation icon = SquadMapRenderer.vehicleIcon(
                    gr.type(),
                    gr.category(),
                    myTeam.isEmpty() ? gr.team().equals("BLUE") : gr.team().equalsIgnoreCase(myTeam));
            int is = WTheme.ICON_ROW - 2;
            UIDraw.blitTinted(
                    g,
                    0xFFFFFFFF,
                    () -> g.blit(icon, r.x() + Spacing.XXS, r.centerY() - is / 2, is, is, 0, 0, 16, 16, 16, 16));
            Component cnt = gr.count;
            int cw = font.width(cnt);
            int color = gr.alive() == 0
                    ? (gr.allSpawned() ? WTheme.STATUS_BAD : WTheme.TEAM_BLUE)
                    : (gr.alive() < gr.total() ? WTheme.STATUS_WARN : WTheme.STATUS_OK);
            UIDraw.text(
                    g, font, cnt, r.right() - cw - Spacing.XXS, r.centerY() - font.lineHeight / 2 + 1, color, false);
            // кто держит (номера отрядов) — бейджем перед счётчиком, как на значке карты
            int right = r.right() - cw - Spacing.XXS - Spacing.XS;
            Component hc = gr.holdText;
            if (hc != null) {
                int hw = font.width(hc) + 4;
                int bx = right - hw, by = r.centerY() - font.lineHeight / 2;
                UIDraw.rect(g, Rect.of(bx - 1, by - 1, hw + 2, font.lineHeight + 2), WTheme.MAP_CLAIM_RING);
                UIDraw.rect(g, Rect.of(bx, by, hw, font.lineHeight), 0xF0101418);
                UIDraw.text(g, font, hc, bx + 2, by + 1, 0xFFFFFFFF, false);
                right = bx - Spacing.XS;
            }
            int tx = r.x() + Spacing.XXS + is + Spacing.XS;
            WDraw.text(
                    g,
                    font,
                    gr.label(),
                    Rect.of(tx, r.y(), right - tx, r.h()),
                    Align.START,
                    PWPTheme.Text.BODY,
                    false,
                    1F);
            if (over) tip = tooltip(gr);
        }
        return tip;
    }

    private static UITooltip.Content tooltip(Group gr) {
        var mc = Minecraft.getInstance();
        String myTeam = mc.player != null && mc.player.getTeam() != null
                ? mc.player.getTeam().getName()
                : "";
        long now = mc.level != null ? mc.level.getGameTime() : 0;
        List<Component> lines = new ArrayList<>();
        boolean neverSpawned = false;
        boolean blocked = false;
        int alive = 0;
        List<String> timers = new ArrayList<>();
        for (WarfareWorldData.SpawnerInfo s : ClientData.clientSpawners) {
            if (!s.team.equalsIgnoreCase(gr.team()) || !keyOf(s).equals(gr.key())) continue;
            if (s.isAlive) alive++;
            if (s.blocked && myTeam.equalsIgnoreCase(gr.team())) blocked = true;
            if (!s.hasSpawnedOnce) neverSpawned = true;
            if (myTeam.equalsIgnoreCase(gr.team()) && !s.isAlive && s.targetSpawnTick > now) {
                long sec = (s.targetSpawnTick - now) / 20;
                String t = sec >= 60 ? (sec / 60) + ":" + String.format("%02d", sec % 60) : sec + "s";
                timers.add(Component.translatable(
                                s.hasSpawnedOnce
                                        ? "gui.pwpwarfare.map.vehicle.respawn"
                                        : "gui.pwpwarfare.map.vehicle.appears",
                                t)
                        .getString());
            }
        }
        timers.sort(null);
        lines.add(Component.translatable("gui.pwpwarfare.map.vehicle.ready", alive)
                .withStyle(st -> st.withColor(Colors.SUCCESS_LIGHT)));
        if (neverSpawned) lines.add(Component.translatable("gui.pwpwarfare.map.vehicle.not_spawned"));
        if (blocked)
            lines.add(Component.translatable("gui.pwpwarfare.map.vehicle.pad_blocked_hint")
                    .withStyle(st -> st.withColor(Colors.WARNING)));
        if (myTeam.equalsIgnoreCase(gr.team()) || myTeam.isEmpty()) holderLines(gr, lines);
        int max = WTheme.LEGEND_TIMER_LINES;
        for (int i = 0; i < Math.min(max, timers.size()); i++) lines.add(Component.literal(timers.get(i)));
        if (timers.size() > max) lines.add(Component.literal("…"));
        return new UITooltip.Content(gr.label(), lines);
    }
}
