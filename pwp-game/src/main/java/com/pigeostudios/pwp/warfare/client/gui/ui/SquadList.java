package com.pigeostudios.pwp.warfare.client.gui.ui;

import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.gui.SquadUIHelper;
import com.pigeostudios.pwp.warfare.client.gui.deploy.DeployData;
import com.pigeostudios.pwp.warfare.match.SquadColumn;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.squad.SquadPackets;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.coreclient.gui.components.PWPContextMenu;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UITooltip;
import com.pwp.coreclient.ui.layout.Align;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Список отрядов команды на ширину колонки (деплой, карта M, выбор отряда): строка отряда —
 * номер, имя «…», занятость N/9, замок, раскрытие и действие (вступить/покинуть/закрыт/полный);
 * раскрытый отряд — участники с иконкой кита и цветом звена. Раскладка — одна функция
 * {@link #layout} для рисования и клика; действия — те же SquadPackets, что раньше.
 *
 * <p>Экран K (высокие строки), как в Squad: бойца лидер перетаскивает мышью в зоны ({@link #renderDrag}, без сдвига —
 * меню бойца), ПКМ по строке отряда — меню отряда ({@link #rightClick}), внизу — свёрнутый список «Без отряда» с
 * «Позвать» у лидера. Что показывать — {@link SquadColumn} (pwp-logic); права и отказы — на сервере.
 */
@OnlyIn(Dist.CLIENT)
public final class SquadList {
    private SquadList() {}

    /** Максимум бойцов в отряде (как в прежнем UI). */
    public static final int MAX_MEMBERS = 9;

    private enum Act {
        NONE,
        JOIN,
        LEAVE,
        LOCKED,
        FULL
    }

    private record Row(
            WarfareWorldData.Squad squad,
            String member,
            Rect rect,
            Rect action,
            Rect arrow,
            Rect lock,
            Act act,
            com.pwp.coreclient.ui.layout.DeployLayout.SquadRow parts) {
        Row(WarfareWorldData.Squad squad, String member, Rect rect, Rect action, Rect arrow, Rect lock, Act act) {
            this(squad, member, rect, action, arrow, lock, act, null);
        }
    }

    private static List<Row> tallLayout(
            Rect area,
            int topInset,
            Set<Integer> expanded,
            Font font,
            int screenH,
            List<WarfareWorldData.Squad> squads,
            String me,
            boolean inSquad) {
        List<Row> rows = new ArrayList<>();
        int rh = com.pwp.coreclient.ui.layout.DeployLayout.squadRowH(screenH, font.lineHeight);
        int mh = com.pwp.coreclient.ui.layout.DeployLayout.memberRowH(screenH, font.lineHeight);
        int y = area.y() + topInset;
        for (WarfareWorldData.Squad sq : squads) {
            Rect r = Rect.of(area.x(), y, area.w(), rh);
            Act act = actionOf(sq, sq.members.contains(me), inSquad);
            int aw = actionWidth(font, act, r.w());
            boolean lock = sq.leader.equals(me) || sq.isLocked;
            var p = com.pwp.coreclient.ui.layout.DeployLayout.squadRow(
                    r, font.lineHeight, font.width(sq.name), font.width(countText(sq)), aw, lock);
            if (p.mode() == com.pwp.coreclient.ui.layout.DeployLayout.SquadRowMode.NAME_TWO_LINES) {
                // имя длиннее двух строк — строка растёт под все строки имени (аудит slot4: «…» в имени отряда)
                int n = com.pwp.coreclient.ui.layout.WordWrap.wrap(
                                sq.name, Math.max(1, p.name().w()), 0, font::width)
                        .size();
                if (n > 2) {
                    r = Rect.of(r.x(), r.y(), r.w(), rh + (n - 2) * (font.lineHeight + 1));
                    var q = com.pwp.coreclient.ui.layout.DeployLayout.squadRow(
                            r, font.lineHeight, font.width(sq.name), font.width(countText(sq)), aw, lock);
                    p = new com.pwp.coreclient.ui.layout.DeployLayout.SquadRow(
                            q.badge(),
                            Rect.of(q.name().x(), r.y() + 3, q.name().w(), r.h() - 6),
                            q.sub(),
                            q.arrow(),
                            q.count(),
                            q.lock(),
                            q.action(),
                            q.mode());
                }
            }
            rows.add(new Row(sq, null, r, p.action(), p.arrow(), p.lock(), act, p));
            y += r.h() + 1;
            if (expanded.contains(sq.id)) {
                for (String m : SquadUIHelper.getSortedMembers(sq)) {
                    rows.add(new Row(
                            sq,
                            m,
                            Rect.of(area.x() + Spacing.XS, y, area.w() - Spacing.XS, mh),
                            null,
                            null,
                            null,
                            Act.NONE,
                            null));
                    y += mh + 1;
                }
            }
            y += Spacing.XXS;
        }
        return rows;
    }

    private static Component countText(WarfareWorldData.Squad sq) {
        return Component.literal(sq.members.size() + "/" + MAX_MEMBERS);
    }

    private static final AnimMap HOVER = new AnimMap();

    /**
     * Тест-стенд (галерея без мира): отряды и «я» фикстуры. В игре — null: список берётся из {@code clientSquads} и
     * игрока. Клик в превью ничего не шлёт (без игрока {@link #click} не срабатывает).
     */
    public static List<WarfareWorldData.Squad> previewSquads;

    public static String previewMe = "";

    /** Отряд командира в превью (-1 — нет). */
    public static int previewCmdId = -1;

    private static boolean previewMode() {
        var mc = Minecraft.getInstance();
        return previewSquads != null && (mc.player == null || mc.level == null);
    }

    /** Есть ли что показать (в превью — отряды фикстуры, в игре — отряды клиента в мире). */
    public static boolean hasSquads() {
        if (previewMode()) return !previewSquads.isEmpty();
        return Minecraft.getInstance().level != null && !ClientData.clientSquads.isEmpty();
    }

    private static final Map<String, Boolean> ICON_EXISTS = new HashMap<>();

    private static Act actionOf(WarfareWorldData.Squad squad, boolean mine, boolean inSquad) {
        if (mine) return Act.LEAVE;
        if (inSquad) return Act.NONE;
        if (squad.isLocked) return Act.LOCKED;
        if (squad.members.size() >= MAX_MEMBERS) return Act.FULL;
        return Act.JOIN;
    }

    private static Component actionLabel(Act a) {
        return Component.translatable("gui.pwpwarfare.squad.action." + a.name().toLowerCase());
    }

    /**
     * Ширина кнопки действия: подпись целиком с полями, в тесноте — с полем в пиксель; не шире половины строки (живая
     * игра 03.12: при пределе в треть строки выходило «Покин…», «Вступ…»).
     */
    private static int actionWidth(Font font, Act act, int rowW) {
        if (act == Act.NONE) return 0;
        int lw = font.width(actionLabel(act));
        int half = rowW / 2;
        if (lw + 2 * Spacing.XS <= half) return lw + 2 * Spacing.XS;
        return Math.min(lw + 2, half);
    }

    /**
     * Высокие строки экрана K (Squad A_0820): отряд — 5 % высоты экрана в две строки (имя / раскрытие и лидер), боец —
     * ник и силуэт оружия под ним ({@link com.pwp.coreclient.ui.layout.DeployLayout#squadRowH}). {@code screenH = 0} —
     * прежние компактные строки (карта M).
     */
    private static List<Row> layout(Rect area, int topInset, Set<Integer> expanded, Font font, int screenH) {
        var mc = Minecraft.getInstance();
        List<Row> rows = new ArrayList<>();
        boolean pv = previewMode();
        if (!pv && (mc.player == null || mc.level == null)) return rows;
        String me = pv ? previewMe : mc.player.getScoreboardName();
        List<WarfareWorldData.Squad> squads = pv ? previewSquads : SquadUIHelper.getSortedSquads();
        boolean inSquad = false;
        for (WarfareWorldData.Squad sq : squads) inSquad |= sq.members.contains(me);
        if (screenH > 0) return tallLayout(area, topInset, expanded, font, screenH, squads, me, inSquad);
        int rh = WTheme.SQUAD_ROW_H;
        int y = area.y() + topInset;
        for (WarfareWorldData.Squad sq : squads) {
            Rect r = Rect.of(area.x(), y, area.w(), rh);
            Act act = actionOf(sq, sq.members.contains(me), inSquad);
            int right = r.right() - Spacing.XXS;
            Rect action = Rect.of(right, r.y(), 0, 0);
            if (act != Act.NONE) {
                int aw = actionWidth(font, act, r.w());
                action = Rect.of(right - aw, r.y() + 1, aw, rh - 2);
                right = action.x() - Spacing.XXS;
            }
            Rect arrow = Rect.of(right - WTheme.ICON_SMALL - Spacing.XXS, r.y(), WTheme.ICON_SMALL + Spacing.XXS, rh);
            right = arrow.x();
            Rect lock = Rect.of(right, r.y(), 0, rh);
            if (sq.leader.equals(me) || sq.isLocked) {
                lock = Rect.of(right - WTheme.ICON_SMALL - Spacing.XXS, r.y(), WTheme.ICON_SMALL + Spacing.XXS, rh);
            }
            rows.add(new Row(sq, null, r, action, arrow, lock, act));
            y += rh + 1;
            if (expanded.contains(sq.id)) {
                for (String m : SquadUIHelper.getSortedMembers(sq)) {
                    rows.add(new Row(
                            sq,
                            m,
                            Rect.of(area.x() + Spacing.SM, y, area.w() - Spacing.SM, rh - 2),
                            null,
                            null,
                            null,
                            Act.NONE));
                    y += rh - 1;
                }
                y += Spacing.XXS;
            }
            y += Spacing.XXS;
        }
        return rows;
    }

    /** Высота содержимого (для прокрутки). */
    public static int contentHeight(Rect area, int topInset, Set<Integer> expanded) {
        return contentHeight(area, topInset, expanded, 0);
    }

    /** Высота содержимого для прокрутки; {@code screenH > 0} — высокие строки экрана K. */
    public static int contentHeight(Rect area, int topInset, Set<Integer> expanded, int screenH) {
        Font font = Minecraft.getInstance().font;
        List<Row> rows = layout(area, topInset, expanded, font, screenH);
        int h = rows.isEmpty() ? topInset : rows.get(rows.size() - 1).rect().bottom() - area.y();
        List<URow> un = unassignedLayout(area, squadsBottom(rows, area, topInset), font, screenH);
        if (!un.isEmpty()) h = Math.max(h, un.get(un.size() - 1).rect().bottom() - area.y());
        return h;
    }

    public static void render(GuiGraphics g, Rect area, int topInset, int mx, int my, Set<Integer> expanded) {
        render(g, area, topInset, mx, my, expanded, 0);
    }

    /** {@code screenH > 0} — высокие строки экрана K (см. {@link #layout}). */
    public static void render(
            GuiGraphics g, Rect area, int topInset, int mx, int my, Set<Integer> expanded, int screenH) {
        Font font = Minecraft.getInstance().font;
        var mc = Minecraft.getInstance();
        boolean pv = previewMode();
        if (!pv && mc.player == null) return;
        String myTeam = SquadUIHelper.getPlayerTeam().toUpperCase();
        int cmdId = pv ? previewCmdId : myTeam.contains("BLUE") ? ClientData.blueCMDId : ClientData.redCMDId;
        String me = pv ? previewMe : mc.player.getScoreboardName();
        int idx = 0;
        UITooltip.Content tip = null;
        List<Row> rows = layout(area, topInset, expanded, font, screenH);
        if (!pv)
            renderUnassigned(
                    g, font, area, unassignedLayout(area, squadsBottom(rows, area, topInset), font, screenH), mx, my);
        for (Row row : rows) {
            Rect r = row.rect();
            // только целые строки (свод, раздел 24 п. 6): срезанная краем — видна после прокрутки
            boolean whole = r.y() >= area.y() && r.bottom() <= area.bottom();
            if (screenH > 0 ? !whole : (r.bottom() < area.y() || r.y() > area.bottom())) {
                if (row.member() == null) idx++;
                continue;
            }
            WarfareWorldData.Squad sq = row.squad();
            boolean hovered = r.contains(mx, my) && area.contains(mx, my);
            if (row.member() != null) {
                if (screenH > 0) renderMemberTall(g, font, r, sq, row.member(), me);
                else renderMember(g, font, r, sq, row.member(), me);
                if (hovered && row.member().equals(sq.leader)) tip = leaderTip(sq);
                continue;
            }
            if (row.parts() != null) {
                idx++;
                boolean cmd = sq.id == cmdId && cmdId != -1;
                if (hovered && !row.action().contains(mx, my) && !row.lock().contains(mx, my)) tip = leaderTip(sq);
                renderSquadTall(
                        g,
                        font,
                        row,
                        pv ? idx : SquadUIHelper.displayNumber(sq),
                        cmd,
                        sq.members.contains(me),
                        expanded.contains(sq.id),
                        mx,
                        my);
                continue;
            }
            // строка отряда (не кнопки замка, раскрытия и действия) — подсказка о лидере
            if (hovered
                    && !row.lock().contains(mx, my)
                    && !row.arrow().contains(mx, my)
                    && !row.action().contains(mx, my)) {
                tip = leaderTip(sq);
            }
            idx++;
            boolean cmd = sq.id == cmdId && cmdId != -1;
            boolean mine = sq.members.contains(me);
            float h = HOVER.get("sq" + sq.id, r.contains(mx, my));
            WDraw.tile(g, r, h, mine ? 1F : 0F, 1F, 1F);
            int x = r.x() + Spacing.XS + Spacing.ACCENT_BAR;
            Component num = Component.literal(idx + ".");
            UIDraw.text(g, font, num, x, r.centerY() - font.lineHeight / 2 + 1, PWPTheme.Text.MUTED, false);
            x += font.width(num) + Spacing.XS;
            Component count = Component.literal(sq.members.size() + "/" + MAX_MEMBERS);
            int nameRight = row.lock().x() - Spacing.XS;
            int cw = font.width(count);
            Component name = Component.literal((cmd ? "[CMD] " : "") + sq.name);
            int nameColor = cmd ? PWPTheme.Colors.TEXT_ACCENT : WTheme.STATUS_OK;
            // имя важнее счётчика (он и в подсказке, и в раскрытии): счётчик — только если остаётся место после имени
            // (живая игра 03.12: место под счётчик резервировалось всегда — выходило «2. Б…»)
            int nw = WDraw.text(
                    g,
                    font,
                    name,
                    Rect.of(x, r.y(), Math.max(0, nameRight - x), r.h()),
                    Align.START,
                    nameColor,
                    false,
                    1F);
            int full = sq.members.size() >= MAX_MEMBERS ? WTheme.STATUS_BAD : PWPTheme.Text.MUTED;
            if (nameRight - x - nw - Spacing.XS >= cw) {
                UIDraw.text(g, font, count, x + nw + Spacing.XS, r.centerY() - font.lineHeight / 2 + 1, full, false);
            }
            if (row.lock().w() > 0) {
                WDraw.icon(
                        g,
                        WarfareIcon.LOCK,
                        row.lock().x() + 1,
                        r.centerY() - WTheme.ICON_SMALL / 2,
                        WTheme.ICON_SMALL,
                        sq.isLocked ? PWPTheme.Colors.TEXT_ACCENT : PWPTheme.Text.MUTED);
            }
            boolean open = expanded.contains(sq.id);
            float ah = HOVER.get("ar" + sq.id, row.arrow().contains(mx, my));
            WDraw.icon(
                    g,
                    open ? WarfareIcon.MINUS : WarfareIcon.PLUS,
                    row.arrow().x() + 1,
                    r.centerY() - WTheme.ICON_SMALL / 2,
                    WTheme.ICON_SMALL,
                    Colors.lerp(open ? Colors.ACCENT : PWPTheme.Text.MUTED, PWPTheme.Text.HEADING, ah));
            if (row.act() != Act.NONE) renderAction(g, font, row, mx, my);
        }
        hoverTip = tip;
    }

    /**
     * Строка отряда как у Squad (A_0820, A_2149): кружок с номером (свой — зелёный, чужие — синие, командный — жёлтый),
     * имя отряда; под ним раскрытие и лидер со значком роли; справа замок, «N/9» и действие. Имя не режется «…»
     * ({@link com.pwp.coreclient.ui.layout.DeployLayout#squadRow}).
     */
    private static void renderSquadTall(
            GuiGraphics g, Font font, Row row, int number, boolean cmd, boolean mine, boolean open, int mx, int my) {
        var p = row.parts();
        Rect r = row.rect();
        WarfareWorldData.Squad sq = row.squad();
        float h = HOVER.get("sq" + sq.id, r.contains(mx, my));
        WDraw.tile(g, r, h, mine ? 1F : 0F, 1F, 1F);
        // кружок с номером
        Rect b = p.badge();
        int disc = cmd ? PWPTheme.Colors.ACCENT : mine ? WTheme.STATUS_OK : PWPTheme.Colors.INFO;
        float rad = b.w() / 2F;
        com.pigeostudios.pwp.warfare.client.gui.map.MapDraw.arc(g, b.x() + rad, b.y() + rad, 0F, rad, 0, 360, disc);
        if (cmd) {
            int is = Math.max(6, b.w() - 4);
            WDraw.icon(g, WarfareIcon.STAR, b.centerX() - is / 2, b.centerY() - is / 2, is, 0xFF1A1A1A);
        } else {
            Component n = Component.literal(String.valueOf(number));
            UIDraw.text(
                    g,
                    font,
                    n,
                    b.centerX() - font.width(n) / 2 + 1,
                    b.centerY() - font.lineHeight / 2 + 1,
                    0xFF101010,
                    false);
        }
        // имя отряда: одна строка или две (не влезло рядом с кнопкой)
        int nameColor = cmd ? PWPTheme.Colors.TEXT_ACCENT : mine ? WTheme.STATUS_OK : PWPTheme.Text.HEADING;
        Component name = Component.literal(sq.name);
        if (p.mode() == com.pwp.coreclient.ui.layout.DeployLayout.SquadRowMode.NAME_TWO_LINES) {
            com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.wrap(
                    g, font, name, p.name(), nameColor, false, true, false);
        } else {
            com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.fit(
                    g, font, name, p.name().x(), p.name().y() + 1, p.name().w(), nameColor, false);
        }
        // строка 2: раскрытие и лидер (значок роли + ник)
        if (p.arrow().w() > 0) {
            float ah = HOVER.get("ar" + sq.id, p.arrow().contains(mx, my));
            int is = com.pwp.coreclient.ui.layout.DeployLayout.ROW_ICON;
            WDraw.icon(
                    g,
                    open ? WarfareIcon.MINUS : WarfareIcon.PLUS,
                    p.arrow().x(),
                    p.arrow().centerY() - is / 2,
                    is,
                    Colors.lerp(open ? Colors.ACCENT : PWPTheme.Text.MUTED, PWPTheme.Text.HEADING, ah));
        }
        Rect sub = p.sub();
        if (sub.w() > 0 && sq.leader != null && !sq.leader.isEmpty()) {
            int x = sub.x();
            String kit = ClientData.playerKits.getOrDefault(sq.leader, "Unassigned");
            ResourceLocation tex = kit.isEmpty() || kit.equals("Unassigned") ? null : kitIcon(kit);
            int is = com.pwp.coreclient.ui.layout.DeployLayout.ROW_ICON;
            if (tex != null && sub.w() > is + 20) {
                int ix = x, iy = sub.centerY() - is / 2;
                UIDraw.blitTinted(g, PWPTheme.Text.MUTED, () -> g.blit(tex, ix, iy, 0, 0, is, is, is, is));
                x += is + Spacing.XXS;
            }
            // ник — необязательный текст: ужимается, не режется
            com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.fit(
                    g, font, Component.literal(sq.leader), x, sub.y() + 1, sub.right() - x, PWPTheme.Text.MUTED, false);
        }
        // замок, счётчик, действие
        if (p.lock().w() > 0) {
            int is = com.pwp.coreclient.ui.layout.DeployLayout.ROW_ICON;
            WDraw.icon(
                    g,
                    WarfareIcon.LOCK,
                    p.lock().x() + 1,
                    p.lock().centerY() - is / 2,
                    is,
                    sq.isLocked ? WTheme.STATUS_BAD : PWPTheme.Text.MUTED);
        }
        int full = sq.members.size() >= MAX_MEMBERS ? WTheme.STATUS_BAD : PWPTheme.Text.MUTED;
        UIDraw.text(g, font, countText(sq), p.count().x(), p.count().y() + 1, full, false);
        if (row.act() != Act.NONE) renderAction(g, font, row, mx, my);
    }

    /**
     * Боец раскрытого отряда (Squad A_0820): цветная черта звена слева, значок роли и ранг, ник; под ником — силуэт
     * основного оружия его роли; у лидера — звезда справа.
     */
    private static void renderMemberTall(
            GuiGraphics g, Font font, Rect r, WarfareWorldData.Squad sq, String member, String me) {
        var conn = Minecraft.getInstance().getConnection();
        boolean online = previewMode() || (conn != null && conn.getPlayerInfo(member) != null);
        int ft = member.equals(sq.bravoLeader) || sq.bravoMembers.contains(member)
                ? WTheme.FT_BRAVO
                : member.equals(sq.charlieLeader) || sq.charlieMembers.contains(member)
                        ? WTheme.FT_CHARLIE
                        : WTheme.STATUS_OK;
        UIDraw.rect(g, Rect.of(r.x(), r.y() + 1, 2, r.h() - 2), ft);
        int x = r.x() + 2 + Spacing.XS;
        int y1 = r.y() + 3;
        String kit = ClientData.playerKits.getOrDefault(member, "Unassigned");
        ResourceLocation tex = kit.isEmpty() || kit.equals("Unassigned") ? null : kitIcon(kit);
        int is = font.lineHeight;
        if (tex != null) {
            int ix = x;
            UIDraw.blitTinted(g, 0xFFFFFFFF, () -> g.blit(tex, ix, y1, 0, 0, is, is, is, is));
        }
        x += is + Spacing.XXS;
        int rank = sq.memberRanks.getOrDefault(member, 0);
        if (rank > 0) {
            com.pwp.cosmetics.client.CosmeticBadges.rank(g, rank, x, y1, is);
            x += is + Spacing.XXS;
        }
        int right = r.right() - Spacing.XXS;
        if (member.equals(sq.leader)) {
            WDraw.icon(g, WarfareIcon.STAR, right - WTheme.ICON_SMALL, y1, WTheme.ICON_SMALL, WTheme.STATUS_OK);
            right -= WTheme.ICON_SMALL + Spacing.XXS;
        }
        int color = memberColor(sq, member, online);
        if (member.equals(me)) color = PWPTheme.Colors.TEXT_ACCENT;
        com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.fit(
                g, font, Component.literal(member), x, y1 + 1, right - x, color, false);
        // силуэт оружия роли под ником
        ItemStack gun = weaponOf(kit);
        int top = y1 + font.lineHeight + 1;
        int gh = r.bottom() - 2 - top;
        if (!gun.isEmpty() && gh >= 8) {
            com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.item(
                    g, gun, r.x() + 2 + Spacing.XS, top, Math.max(gh, 2 * gh), gh);
        }
    }

    /** Основное оружие роли (выбранный вариант PRIMARY из китов своей команды) или пусто. */
    private static ItemStack weaponOf(String kit) {
        for (var k : DeployData.kits) {
            if (!k.name().equals(kit)) continue;
            for (var s : k.loadout()) {
                if (!"PRIMARY".equals(s.label()) || s.options().isEmpty()) continue;
                int i = DeployData.getSelectedIndex(k.name(), s.label());
                if (i < 0 || i >= s.options().size())
                    i = Math.max(0, Math.min(s.options().size() - 1, s.defaultIndex()));
                return s.options().get(i).stack();
            }
        }
        return ItemStack.EMPTY;
    }

    /** Подсказка под курсором из последнего {@link #render} — рисовать после {@code disableScissor}. */
    private static UITooltip.Content hoverTip;

    public static void renderTooltip(GuiGraphics g, int mx, int my) {
        renderTooltip(g, mx, my, false);
    }

    /**
     * {@code covered} — открыто контекстное меню / подтверждение: подсказку не рисовать (живая проба 03.12: «Командир
     * отряда: …» ложилась поверх меню и подтверждения роспуска). Пока несут бойца — тоже не рисуется.
     */
    public static void renderTooltip(GuiGraphics g, int mx, int my, boolean covered) {
        UITooltip.Content tip = hoverTip;
        hoverTip = null;
        if (tip == null || covered || dragging()) return;
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        UITooltip.render(g, tip, mx, my, g.guiWidth(), g.guiHeight(), 1F);
        g.pose().popPose();
    }

    /** Подсказка у лидера: «Командир отряда: ник · N ч на сервере» (часы — с сервера, неизвестны — без них). */
    private static UITooltip.Content leaderTip(WarfareWorldData.Squad sq) {
        if (sq.leader == null || sq.leader.isEmpty()) return null;
        Component title = Component.translatable("gui.pwpwarfare.squad.leader_tip", sq.leader);
        if (sq.leaderHours < 0) return UITooltip.Content.of(title);
        return new UITooltip.Content(
                title, List.of(Component.translatable("gui.pwpwarfare.squad.leader_hours", sq.leaderHours)));
    }

    private static void renderAction(GuiGraphics g, Font font, Row row, int mx, int my) {
        Rect a = row.action();
        boolean live = row.act() == Act.JOIN || row.act() == Act.LEAVE;
        float h = HOVER.get("act" + row.squad().id, live && a.contains(mx, my));
        int color =
                switch (row.act()) {
                    case JOIN -> WTheme.STATUS_OK;
                    case LEAVE -> Colors.lerp(PWPTheme.Text.MUTED, WTheme.STATUS_BAD, h);
                    default -> Colors.TEXT_DIM;
                };
        if (live) {
            UIDraw.rect(g, a, Colors.withAlpha(color, WTheme.PILL_ALPHA + Math.round(0x30 * h)));
            UIDraw.outline(g, a, Colors.withAlpha(color, 0x80));
        }
        com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.text(
                g, font, actionLabel(row.act()), a, Align.CENTER, color, false, 1F);
    }

    private static void renderMember(
            GuiGraphics g, Font font, Rect r, WarfareWorldData.Squad sq, String member, String me) {
        var conn = Minecraft.getInstance().getConnection();
        boolean online = previewMode() || (conn != null && conn.getPlayerInfo(member) != null);
        int x = r.x() + Spacing.XS;
        UIDraw.vline(g, r.x(), r.y(), r.bottom(), PWPTheme.Styles.Glass.BORDER);
        String kit = ClientData.playerKits.getOrDefault(member, "Unassigned");
        ResourceLocation tex = kit.isEmpty() || kit.equals("Unassigned") ? null : kitIcon(kit);
        int is = WTheme.ICON_ROW - 2;
        if (tex != null) {
            UIDraw.blitTinted(
                    g, 0xFFFFFFFF, () -> g.blit(tex, r.x() + Spacing.XS, r.centerY() - is / 2, 0, 0, is, is, is, is));
            x += is + Spacing.XS;
        }
        // ранг роли бойца (фича 9 AAS) — перед ником
        int rank = sq.memberRanks.getOrDefault(member, 0);
        if (rank > 0) {
            int rs = font.lineHeight;
            com.pwp.cosmetics.client.CosmeticBadges.rank(g, rank, x, r.centerY() - rs / 2, rs);
            x += rs + Spacing.XXS;
        }
        int right = r.right() - Spacing.XXS;
        if (member.equals(sq.leader)) {
            WDraw.icon(
                    g,
                    WarfareIcon.STAR,
                    right - WTheme.ICON_SMALL,
                    r.centerY() - WTheme.ICON_SMALL / 2,
                    WTheme.ICON_SMALL,
                    WTheme.STATUS_OK);
            right -= WTheme.ICON_SMALL + Spacing.XXS;
        }
        int color = memberColor(sq, member, online);
        if (member.equals(me)) color = PWPTheme.Colors.TEXT_ACCENT;
        WDraw.text(
                g, font, Component.literal(member), Rect.of(x, r.y(), right - x, r.h()), Align.START, color, false, 1F);
    }

    private static int memberColor(WarfareWorldData.Squad squad, String member, boolean online) {
        if (!online) return Colors.TEXT_DIM;
        if (member.equals(squad.leader)) return WTheme.STATUS_OK;
        if (member.equals(squad.bravoLeader)) return WTheme.FT_BRAVO_LEAD;
        if (squad.bravoMembers.contains(member)) return WTheme.FT_BRAVO;
        if (member.equals(squad.charlieLeader)) return WTheme.FT_CHARLIE_LEAD;
        if (squad.charlieMembers.contains(member)) return WTheme.FT_CHARLIE;
        return PWPTheme.Text.BODY;
    }

    private static ResourceLocation kitIcon(String kit) {
        String file = DeployData.kitIconFileName(kit);
        ResourceLocation rl = ResourceLocation.tryBuild("pwpwarfare", "textures/gui/kits/" + file + ".png");
        if (rl == null) return null;
        boolean ok = ICON_EXISTS.computeIfAbsent(file, f -> Minecraft.getInstance()
                .getResourceManager()
                .getResource(rl)
                .isPresent());
        return ok ? rl : null;
    }

    /** Клик: вступить/покинуть, раскрыть, замок (лидер), контекстное меню участника — как раньше. */
    public static boolean click(
            Rect area, int topInset, double mx, double my, Set<Integer> expanded, PWPContextMenu menu) {
        return click(area, topInset, mx, my, expanded, menu, 0);
    }

    /** {@code screenH > 0} — высокие строки экрана K (та же раскладка, что у рисования). */
    public static boolean click(
            Rect area, int topInset, double mx, double my, Set<Integer> expanded, PWPContextMenu menu, int screenH) {
        var mc = Minecraft.getInstance();
        cancelDrag();
        if (mc.player == null || !area.contains(mx, my)) return false;
        String me = mc.player.getScoreboardName();
        List<Row> rows = layout(area, topInset, expanded, mc.font, screenH);
        for (Row row : rows) {
            if (!row.rect().contains(mx, my)) continue;
            if (screenH > 0 && (row.rect().y() < area.y() || row.rect().bottom() > area.bottom())) continue;
            WarfareWorldData.Squad sq = row.squad();
            if (row.member() != null) {
                if (sq.members.contains(me) && !row.member().equals(me)) {
                    if (screenH > 0) {
                        // экран K: меню — при отпускании без сдвига, со сдвигом — перетаскивание в зоны (Squad)
                        if (!SquadColumn.memberActions(column(sq), me, row.member(), false)
                                .isEmpty()) {
                            Drag d = new Drag();
                            d.squad = sq;
                            d.target = row.member();
                            d.sx = mx;
                            d.sy = my;
                            d.zones = SquadColumn.memberActions(column(sq), me, row.member(), true);
                            d.area = area;
                            drag = d;
                        }
                    } else openMemberMenu(menu, sq, me, row.member(), mx, my);
                }
                return true;
            }
            if (row.act() != Act.NONE && row.action().contains(mx, my)) {
                if (row.act() == Act.LEAVE) PacketHandler.INSTANCE.sendToServer(new SquadPackets.Leave());
                else if (row.act() == Act.JOIN) PacketHandler.INSTANCE.sendToServer(new SquadPackets.Join(sq.id));
            } else if (row.lock().w() > 0 && row.lock().contains(mx, my) && sq.leader.equals(me)) {
                PacketHandler.INSTANCE.sendToServer(new SquadPackets.ToggleLock());
            } else if (row.lock().w() > 0 && row.lock().contains(mx, my) && sq.members.contains(me)) {
                // замок своего отряда у не-лидера: причина, а не молчаливое раскрытие строки
                com.pwp.coreclient.ui.UIToast.show(
                        "pwp_ui_game.squad.deny.lock_leader_only",
                        Component.translatable("pwp_ui_game.squad.deny.lock_leader_only"),
                        com.pwp.coreclient.ui.UIToast.Kind.ERROR,
                        com.pwp.coreclient.ui.UIToast.DEFAULT_MS);
            } else if (!expanded.remove(sq.id)) {
                // клик по строке/стрелке раскрывает (раньше — только стрелка)
                expanded.add(sq.id);
            }
            return true;
        }
        return clickUnassigned(
                unassignedLayout(area, squadsBottom(rows, area, topInset), mc.font, screenH), area, mx, my);
    }

    /** Состав отряда для правил колонки (pwp-logic). */
    private static SquadColumn.Squad column(WarfareWorldData.Squad sq) {
        return new SquadColumn.Squad(
                sq.leader, sq.members, sq.bravoLeader, sq.bravoMembers, sq.charlieLeader, sq.charlieMembers);
    }

    private static void openMemberMenu(
            PWPContextMenu menu, WarfareWorldData.Squad sq, String me, String target, double mx, double my) {
        // список — общий с зонами перетаскивания ({@link SquadColumn#memberActions}); «ничего не делающих» пунктов нет
        List<String> keys = SquadColumn.memberActions(column(sq), me, target, false);
        if (keys.isEmpty()) return;
        List<String> labels = keys.stream()
                .map(k ->
                        Component.translatable("gui.pwpwarfare.squad.menu." + k).getString())
                .toList();
        menu.show((int) mx, (int) my, labels, i -> {
            if (i >= 0 && i < keys.size()) memberAction(keys.get(i), sq, target, menu, mx, my);
        });
    }

    /** Действие над бойцом — те же SquadPackets, что и раньше; права и причину отказа даёт сервер. */
    private static void memberAction(
            String key, WarfareWorldData.Squad sq, String target, PWPContextMenu menu, double mx, double my) {
        switch (key) {
            case "promote" -> PacketHandler.INSTANCE.sendToServer(new SquadPackets.Promote(target));
            case "set_bravo", "pass_bravo" -> PacketHandler.INSTANCE.sendToServer(
                    new SquadPackets.SetFireteamLeader(SquadPackets.Fireteam.BRAVO, target));
            case "set_charlie", "pass_charlie" -> PacketHandler.INSTANCE.sendToServer(
                    new SquadPackets.SetFireteamLeader(SquadPackets.Fireteam.CHARLIE, target));
            case "add_bravo" -> PacketHandler.INSTANCE.sendToServer(
                    new SquadPackets.AddToFireteam(SquadPackets.Fireteam.BRAVO, target));
            case "add_charlie" -> PacketHandler.INSTANCE.sendToServer(
                    new SquadPackets.AddToFireteam(SquadPackets.Fireteam.CHARLIE, target));
            case "remove_ft" -> PacketHandler.INSTANCE.sendToServer(new SquadPackets.RemoveFromFireteam(target));
                // опасное — вторым шагом в том же месте (свод UI_DESIGN_SYSTEM: подтверждение опасного действия)
            case "kick" -> confirm(
                    menu,
                    mx,
                    my,
                    Component.translatable("pwp_ui_game.squad.confirm.kick", target),
                    () -> PacketHandler.INSTANCE.sendToServer(new SquadPackets.Kick(sq.id, target)));
            case "disband" -> confirm(
                    menu,
                    mx,
                    my,
                    Component.translatable("pwp_ui_game.squad.confirm.disband"),
                    () -> PacketHandler.INSTANCE.sendToServer(new SquadPackets.Disband(sq.id)));
            default -> {}
        }
    }

    // ================================================================ ПКМ по строке отряда (Q7)

    /**
     * ПКМ в колонке: по строке отряда — меню отряда ({@link SquadColumn#rowMenu}: замок, позвать, распустить, покинуть
     * / вступить), по бойцу — то же меню бойца, что и ЛКМ. {@code true} — клик принят.
     */
    public static boolean rightClick(
            Rect area, int topInset, double mx, double my, Set<Integer> expanded, PWPContextMenu menu, int screenH) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || !area.contains(mx, my)) return false;
        cancelDrag();
        String me = mc.player.getScoreboardName();
        boolean inSquad = false;
        List<Row> rows = layout(area, topInset, expanded, mc.font, screenH);
        for (Row row : rows)
            inSquad |= row.member() == null && row.squad().members.contains(me);
        for (Row row : rows) {
            if (!row.rect().contains(mx, my)) continue;
            if (screenH > 0 && (row.rect().y() < area.y() || row.rect().bottom() > area.bottom())) continue;
            WarfareWorldData.Squad sq = row.squad();
            if (row.member() != null) {
                openMemberMenu(menu, sq, me, row.member(), mx, my);
                return true;
            }
            boolean mine = sq.members.contains(me);
            List<String> keys = SquadColumn.rowMenu(
                    mine, sq.leader.equals(me), sq.isLocked, inSquad, sq.members.size(), MAX_MEMBERS);
            if (keys.isEmpty()) return true;
            List<String> labels = keys.stream()
                    .map(k ->
                            Component.translatable("pwp_ui_game.squad.row." + k).getString())
                    .toList();
            menu.show((int) mx, (int) my, labels, i -> {
                if (i < 0 || i >= keys.size()) return;
                switch (keys.get(i)) {
                    case "lock", "unlock" -> PacketHandler.INSTANCE.sendToServer(new SquadPackets.ToggleLock());
                    case "invite" -> unassignedOpen = true;
                    case "disband" -> confirm(
                            menu,
                            mx,
                            my,
                            Component.translatable("pwp_ui_game.squad.confirm.disband"),
                            () -> PacketHandler.INSTANCE.sendToServer(new SquadPackets.Disband(sq.id)));
                    case "leave" -> PacketHandler.INSTANCE.sendToServer(new SquadPackets.Leave());
                    case "join" -> PacketHandler.INSTANCE.sendToServer(new SquadPackets.Join(sq.id));
                    default -> {}
                }
            });
            return true;
        }
        return false;
    }

    // ================================================================ перетаскивание бойца в зоны (Q8)

    /** Нажатие на бойца (экран K): клик — меню бойца при отпускании, сдвиг — перетаскивание в зоны. */
    private static final class Drag {
        WarfareWorldData.Squad squad;
        String target;
        double sx, sy;
        boolean moving;
        List<String> zones = List.of();
        Rect area = Rect.of(0, 0, 0, 0);
    }

    private static Drag drag;

    /** Перетаскивание идёт (бойца несут мышью) — экран не двигает карту/портрет. */
    public static boolean dragging() {
        return drag != null && drag.moving;
    }

    public static void cancelDrag() {
        drag = null;
    }

    /** Ход мыши с нажатой ЛКМ: сдвиг больше {@link SquadColumn#DRAG_SLOP} — перетаскивание (если есть зоны). */
    public static boolean drag(double mx, double my) {
        if (drag == null) return false;
        if (!drag.moving && !drag.zones.isEmpty() && SquadColumn.dragStarted(drag.sx, drag.sy, mx, my))
            drag.moving = true;
        return drag.moving;
    }

    /**
     * Отпустили ЛКМ: несли — действие зоны под курсором (мимо — ничего, как у Squad; «исключить» — с подтверждением);
     * не несли — меню бойца, как раньше по клику. {@code true} — отпускание принято.
     */
    public static boolean release(double mx, double my, PWPContextMenu menu) {
        Drag d = drag;
        drag = null;
        var mc = Minecraft.getInstance();
        if (d == null || mc.player == null) return false;
        String me = mc.player.getScoreboardName();
        // состав мог смениться, пока держали: правила — по свежему отряду
        WarfareWorldData.Squad sq = ClientData.mySquad(me);
        if (sq == null || sq.id != d.squad.id || !sq.members.contains(d.target)) return true;
        if (!d.moving) {
            openMemberMenu(menu, sq, me, d.target, d.sx, d.sy);
            return true;
        }
        int n = d.zones.size();
        int top = d.area.y() + hintH(mc.font);
        int bh = SquadColumn.bandH(d.area.bottom() - top, n, mc.font.lineHeight + 6, 3 * mc.font.lineHeight);
        int i = SquadColumn.zoneAt(top, d.area.bottom(), bh, n, my);
        if (i < 0 || !SquadColumn.memberActions(column(sq), me, d.target, true).contains(d.zones.get(i))) return true;
        memberAction(d.zones.get(i), sq, d.target, menu, mx, my);
        return true;
    }

    private static int hintH(Font font) {
        return font.lineHeight + 4;
    }

    /**
     * Зоны поверх колонки, пока несут бойца (Squad A_2149: полосы «Повысить до лидера», «В звено …», красная —
     * «Исключить»), и ник у курсора. Рисовать после списка, вне ножниц. Кнопку отпустили вне экрана — сброс.
     */
    public static void renderDrag(GuiGraphics g, Rect area, int mx, int my) {
        Drag d = drag;
        if (d == null) return;
        var mc = Minecraft.getInstance();
        if (org.lwjgl.glfw.GLFW.glfwGetMouseButton(mc.getWindow().getWindow(), 0) != org.lwjgl.glfw.GLFW.GLFW_PRESS) {
            drag = null;
            return;
        }
        d.area = area;
        if (!d.moving) return;
        Font font = mc.font;
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        UIDraw.rect(g, area, 0xC0101010);
        Rect hint = Rect.of(area.x(), area.y(), area.w(), hintH(font));
        com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.text(
                g,
                font,
                Component.translatable("pwp_ui_game.squad.drag.hint"),
                hint,
                Align.CENTER,
                PWPTheme.Text.MUTED,
                false,
                1F);
        int n = d.zones.size();
        int top = hint.bottom();
        int bh = SquadColumn.bandH(area.bottom() - top, n, font.lineHeight + 6, 3 * font.lineHeight);
        int over = SquadColumn.zoneAt(top, area.bottom(), bh, n, my);
        for (int i = 0; i < n; i++) {
            Rect band = Rect.of(area.x(), top + i * bh, area.w(), bh - 1);
            if (band.bottom() > area.bottom()) break;
            boolean kick = SquadColumn.KICK.equals(d.zones.get(i));
            int base = kick ? WTheme.STATUS_BAD : zoneColor(d.zones.get(i));
            UIDraw.rect(g, band, Colors.withAlpha(base, i == over ? 0xB0 : 0x50));
            UIDraw.outline(g, band, Colors.withAlpha(base, 0xC0));
            com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.text(
                    g,
                    font,
                    com.pwp.coreclient.ui.UIType.caps(
                            Component.translatable("gui.pwpwarfare.squad.menu." + d.zones.get(i))),
                    band,
                    Align.CENTER,
                    i == over ? PWPTheme.Text.HEADING : PWPTheme.Text.BODY,
                    false,
                    1F);
        }
        // ник летит за курсором
        Component name = Component.literal(d.target);
        int w = font.width(name) + 2 * Spacing.XS;
        Rect chip = Rect.of(mx + 8, my - font.lineHeight / 2 - 2, w, font.lineHeight + 4);
        UIDraw.rect(g, chip, 0xE0202020);
        UIDraw.outline(g, chip, PWPTheme.Colors.ACCENT);
        UIDraw.text(g, font, name, chip.x() + Spacing.XS, chip.y() + 3, PWPTheme.Colors.TEXT_ACCENT, false);
        g.pose().popPose();
    }

    /** Цвет полосы — цвет звена, в которое ведёт действие (лидерство — зелёный отряда). */
    private static int zoneColor(String key) {
        return switch (key) {
            case "set_bravo", "add_bravo", "pass_bravo" -> WTheme.FT_BRAVO;
            case "set_charlie", "add_charlie", "pass_charlie" -> WTheme.FT_CHARLIE;
            case "remove_ft" -> PWPTheme.Text.MUTED;
            default -> WTheme.STATUS_OK;
        };
    }

    // ================================================================ «Без отряда» и «Позвать» (Q6, Q11)

    /** Список «Без отряда» раскрыт (Squad: свёрнут по умолчанию; «Позвать» в меню отряда его раскрывает). */
    private static boolean unassignedOpen;

    /** Строка списка «Без отряда»: {@code name == null} — заголовок; {@code invite} — кнопка «Позвать» (или пусто). */
    private record URow(String name, Rect rect, Rect invite) {}

    private static List<URow> unassignedLayout(Rect area, int startY, Font font, int screenH) {
        List<URow> out = new ArrayList<>();
        var mc = Minecraft.getInstance();
        if (screenH <= 0 || mc.player == null) return out;
        String me = mc.player.getScoreboardName();
        String team = SquadUIHelper.getPlayerTeam();
        List<String> allies = new ArrayList<>();
        for (var p : ClientData.mapPlayers.values())
            if (p != null && p.team != null && p.team.equalsIgnoreCase(team)) allies.add(p.name);
        List<List<String>> squads = new ArrayList<>();
        WarfareWorldData.Squad mine = null;
        for (WarfareWorldData.Squad s : ClientData.clientSquads) {
            squads.add(s.members);
            if (s.members.contains(me)) mine = s;
        }
        List<String> names = SquadColumn.unassigned(allies, squads);
        if (names.isEmpty()) return out;
        boolean leader = mine != null && mine.leader.equals(me);
        int mh = com.pwp.coreclient.ui.layout.DeployLayout.memberRowH(screenH, font.lineHeight);
        int rh = Math.min(mh, font.lineHeight + 8);
        int y = startY + Spacing.XS;
        out.add(new URow(null, Rect.of(area.x(), y, area.w(), rh), null));
        y += rh + 1;
        if (!unassignedOpen) return out;
        Component label = Component.translatable("gui.pwpwarfare.squad.invite.button");
        for (String n : names) {
            Rect r = Rect.of(area.x() + Spacing.XS, y, area.w() - Spacing.XS, rh);
            Rect inv = null;
            if (SquadColumn.canInvite(leader, me, n)) {
                int bw = Math.min(font.width(label) + 2 * Spacing.XS, r.w() / 2);
                inv = Rect.of(r.right() - bw - Spacing.XXS, r.y() + 1, bw, r.h() - 2);
            }
            out.add(new URow(n, r, inv));
            y += rh + 1;
        }
        return out;
    }

    private static int squadsBottom(List<Row> rows, Rect area, int topInset) {
        return rows.isEmpty()
                ? area.y() + topInset
                : rows.get(rows.size() - 1).rect().bottom() + Spacing.XXS;
    }

    private static void renderUnassigned(GuiGraphics g, Font font, Rect area, List<URow> rows, int mx, int my) {
        String me = Minecraft.getInstance().player != null
                ? Minecraft.getInstance().player.getScoreboardName()
                : "";
        int count = Math.max(0, rows.size() - 1);
        for (URow u : rows) {
            Rect r = u.rect();
            if (r.y() < area.y() || r.bottom() > area.bottom()) continue;
            if (u.name() == null) {
                float h = HOVER.get("unassigned", r.contains(mx, my));
                WDraw.tile(g, r, h, 0F, 1F, 1F);
                int is = com.pwp.coreclient.ui.layout.DeployLayout.ROW_ICON;
                WDraw.icon(
                        g,
                        unassignedOpen ? WarfareIcon.MINUS : WarfareIcon.PLUS,
                        r.x() + Spacing.XS,
                        r.centerY() - is / 2,
                        is,
                        PWPTheme.Text.MUTED);
                int shown = unassignedOpen ? count : unassignedCount();
                com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.fit(
                        g,
                        font,
                        com.pwp.coreclient.ui.UIType.caps(
                                Component.translatable("pwp_ui_game.squad.unassigned", shown)),
                        r.x() + Spacing.XS + is + Spacing.XS,
                        r.centerY() - font.lineHeight / 2 + 1,
                        r.w() - 2 * Spacing.XS - is,
                        PWPTheme.Text.MUTED,
                        false);
                continue;
            }
            int right = r.right() - Spacing.XXS;
            if (u.invite() != null) {
                Rect b = u.invite();
                boolean over = b.contains(mx, my) && area.contains(mx, my);
                UIDraw.rect(g, b, Colors.withAlpha(WTheme.STATUS_OK, WTheme.PILL_ALPHA + (over ? 0x30 : 0)));
                UIDraw.outline(g, b, Colors.withAlpha(WTheme.STATUS_OK, 0x80));
                com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.text(
                        g,
                        font,
                        Component.translatable("gui.pwpwarfare.squad.invite.button"),
                        b,
                        Align.CENTER,
                        WTheme.STATUS_OK,
                        false,
                        1F);
                right = b.x() - Spacing.XS;
            }
            int color = u.name().equals(me) ? PWPTheme.Colors.TEXT_ACCENT : PWPTheme.Text.BODY;
            com.pigeostudios.pwp.warfare.client.gui.deploy.DeployText.fit(
                    g,
                    font,
                    Component.literal(u.name()),
                    r.x() + Spacing.XS,
                    r.centerY() - font.lineHeight / 2 + 1,
                    right - r.x() - Spacing.XS,
                    color,
                    false);
        }
    }

    /** Число игроков без отряда (для свёрнутого заголовка). */
    private static int unassignedCount() {
        String team = SquadUIHelper.getPlayerTeam();
        List<String> allies = new ArrayList<>();
        for (var p : ClientData.mapPlayers.values())
            if (p != null && p.team != null && p.team.equalsIgnoreCase(team)) allies.add(p.name);
        List<List<String>> squads = new ArrayList<>();
        for (WarfareWorldData.Squad s : ClientData.clientSquads) squads.add(s.members);
        return SquadColumn.unassigned(allies, squads).size();
    }

    /** Клик в списке «Без отряда»: заголовок — свернуть/раскрыть, «Позвать» — приглашение (право — на сервере). */
    private static boolean clickUnassigned(List<URow> rows, Rect area, double mx, double my) {
        for (URow u : rows) {
            if (!u.rect().contains(mx, my)
                    || u.rect().y() < area.y()
                    || u.rect().bottom() > area.bottom()) continue;
            if (u.name() == null) {
                unassignedOpen = !unassignedOpen;
            } else if (u.invite() != null && u.invite().contains(mx, my)) {
                PacketHandler.INSTANCE.sendToServer(
                        new com.pigeostudios.pwp.warfare.squad.SquadInviteService.Invite(u.name()));
            }
            return true;
        }
        return false;
    }

    /**
     * Локальное подтверждение без нового пакета: то же меню в том же месте с двумя пунктами «… — точно» / «Отмена».
     * Меню прячется после колбэка ({@code PWPContextMenu.mouseClicked}), поэтому второе открытие — следующей задачей
     * клиентского потока. Общее для колонки отрядов и строки командира.
     */
    public static void confirm(PWPContextMenu menu, double mx, double my, Component question, Runnable action) {
        List<String> labels = List.of(
                question.getString(),
                Component.translatable("pwp_ui_game.squad.confirm.cancel").getString());
        Minecraft.getInstance()
                .tell(() -> menu.show((int) mx, (int) my, labels, i -> {
                    if (i == 0) action.run();
                }));
    }
}
