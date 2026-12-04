package com.pwp.coreclient.social;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.ClanData;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIChat;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UIScrollList;
import com.pwp.coreclient.ui.UITabs;
import com.pwp.coreclient.ui.UITextField;
import com.pwp.coreclient.ui.UIToggle;
import com.pwp.coreclient.ui.UITooltip;
import com.pwp.coreclient.ui.UIWidget;
import com.pwp.coreclient.ui.layout.Flow;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * «Клан» ({@code docs/SOCIAL_PLAN.md} §2.7). В клане: шапка с крупным тегом, вкладки «Состав», «Чат», «Заявки»
 * (офицеры), «Настройки» (глава), «Кланы» (рейтинг сезона). Без клана: приглашения плашкой, «Кланы» (поиск, заявка) и
 * «Создать». Права проверяет core — кнопки лишь гаснут по роли. Превью: {@code /pwpui open core.clan}.
 */
@OnlyIn(Dist.CLIENT)
public class PWPClanScreen extends SocialScreen {
    private static final Logger LOG = LoggerFactory.getLogger(PWPClanScreen.class);
    private static final int ROW_H = 16;
    private static final int CHAT_POLL_TICKS = 60;
    private static final long CONFIRM_MS = 3000;

    private enum Tab {
        MEMBERS,
        CHAT,
        PROGRESS,
        CHALLENGES,
        REQUESTS,
        SETTINGS,
        CLANS,
        CREATE
    }

    private final UITextField nick = new UITextField(Component.translatable("pwp_core.clan.nick_hint"), 16);
    private final UITextField chatField = new UITextField(Component.translatable("pwp_core.clan.chat_hint"), 200);
    private final UITextField search = new UITextField(Component.translatable("pwp_core.clan.search_hint"), 24);
    private final UITextField tagField = new UITextField(Component.translatable("pwp_core.clan.tag_hint"), 5);
    private final UITextField nameField = new UITextField(Component.translatable("pwp_core.clan.name_hint"), 24);
    private final UITextField descField = new UITextField(Component.translatable("pwp_core.clan.desc_hint"), 200);
    private final UITextField rivalField = new UITextField(Component.translatable("pwp_core.clan.rival_hint"), 5);
    private int challengeSize = 5;
    private long selectedChallenge;
    /** «Прогресс»: полоса уровня, строка открытого, задания (рисуются в renderUnder). */
    private Rect levelRect = Rect.of(0, 0, 0, 0);

    private Rect questsRect = Rect.of(0, 0, 0, 0);
    private Rect colorsRect = Rect.of(0, 0, 0, 0);
    private final UIChat chatView = new UIChat();

    private Tab tab;
    private String selectedMember;
    private long selectedRequest;
    private String selectedClan;
    private boolean recruitingDraft;
    private boolean draftLoaded;
    private long confirmUntil;
    private int ticks;
    private boolean listRequested;

    private ClientClan.State previewState;
    private List<ClientClan.ClanRow> previewList;

    private Rect headRect = Rect.of(0, 0, 0, 0);
    private Rect inviteRect = Rect.of(0, 0, 0, 0);
    private Rect inviteText = Rect.of(0, 0, 0, 0);
    private Rect captionRect = Rect.of(0, 0, 0, 0);
    private Component caption = Component.empty();
    private Rect caption2Rect = Rect.of(0, 0, 0, 0);
    private Component caption2 = Component.empty();

    public PWPClanScreen(Screen parent) {
        this(parent, false);
    }

    private PWPClanScreen(Screen parent, boolean preview) {
        super(Component.translatable("pwp_core.clan.title"), parent, preview);
        nick.onEnter(this::inviteTyped);
        chatField.onEnter(this::sendChat);
        search.onEnter(this::doSearch);
    }

    public static PWPClanScreen preview(boolean inClan, boolean longNames, String tab) {
        PWPClanScreen s = new PWPClanScreen(null, true);
        s.previewState = inClan ? ClientClan.fixtureLeader(longNames) : ClientClan.fixtureNoClan();
        s.previewList = ClientClan.fixtureList();
        if (tab != null) s.tab = Tab.valueOf(tab);
        return s;
    }

    private ClientClan.State st() {
        return previewState != null ? previewState : ClientClan.state();
    }

    private List<ClientClan.ClanRow> rows() {
        return previewList != null ? previewList : ClientClan.list();
    }

    @Override
    protected int dataVersion() {
        return previewState != null ? 0 : ClientClan.version();
    }

    @Override
    public void added() {
        super.added();
        if (!preview) ClientClan.request();
    }

    @Override
    protected void onTick() {
        if (tab == Tab.CHAT && ++ticks >= CHAT_POLL_TICKS) {
            ticks = 0;
            ClientClan.request();
        }
        if (tab == Tab.CLANS && !listRequested) {
            listRequested = true;
            ClientClan.requestList(search.value().trim());
        }
    }

    private void send(Object packet, String what) {
        if (preview) {
            LOG.info("[PWPUI] clan: {} (preview — без пакета)", what);
            return;
        }
        PacketHandler.INSTANCE.sendToServer(packet);
    }

    private List<Tab> tabs(ClientClan.State s) {
        List<Tab> out = new ArrayList<>();
        if (s.clan() != null) {
            out.add(Tab.MEMBERS);
            out.add(Tab.CHAT);
            out.add(Tab.PROGRESS);
            out.add(Tab.CHALLENGES);
            if (s.clan().officer()) out.add(Tab.REQUESTS);
            if (s.clan().leader()) out.add(Tab.SETTINGS);
            out.add(Tab.CLANS);
        } else {
            out.add(Tab.CLANS);
            out.add(Tab.CREATE);
        }
        return out;
    }

    private Component tabLabel(Tab t, ClientClan.State s) {
        if (t == Tab.REQUESTS && s.clan() != null && !s.clan().requests().isEmpty())
            return Component.translatable(
                    "pwp_core.clan.tab.requests_n", s.clan().requests().size());
        return Component.translatable("pwp_core.clan.tab." + t.name().toLowerCase(java.util.Locale.ROOT));
    }

    @Override
    protected void build(Rect r) {
        ClientClan.State s = st();
        Font font = Minecraft.getInstance().font;
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        captionRect = Rect.of(0, 0, 0, 0);
        caption2Rect = Rect.of(0, 0, 0, 0);
        inviteRect = Rect.of(0, 0, 0, 0);
        headRect = Rect.of(0, 0, 0, 0);
        levelRect = Rect.of(0, 0, 0, 0);
        questsRect = Rect.of(0, 0, 0, 0);
        colorsRect = Rect.of(0, 0, 0, 0);
        if (!s.loaded() && !preview) {
            captionRect = r;
            caption = Component.translatable(s.error() ? "pwp_core.clan.offline" : "pwp_core.clan.loading");
            return;
        }
        List<Tab> tabs = tabs(s);
        if (tab == null || !tabs.contains(tab)) tab = tabs.get(0);
        Rect body = r;
        if (s.clan() != null) {
            headRect = Rect.of(r.x(), r.y(), r.w(), font.lineHeight * 2 + Spacing.SM);
            body = Rect.of(r.x(), headRect.bottom() + Spacing.XS, r.w(), r.h() - headRect.h() - Spacing.XS);
            if (!draftLoaded) {
                recruitingDraft = s.clan().recruiting();
                descField.value(s.clan().description());
                draftLoaded = true;
            }
        } else if (!s.invites().isEmpty()) {
            Rect[] v = Flow.column(r, Spacing.SM, Flow.Justify.START, bh + 2 * Spacing.XS, Flow.flex(1));
            buildInvite(v[0], s.invites());
            body = v[1];
        }
        List<Component> labels = new ArrayList<>();
        for (Tab t : tabs) labels.add(tabLabel(t, s));
        UITabs tabsW = new UITabs(body.x(), body.y(), body.w(), labels, i -> {
            tab = tabs.get(i);
            ticks = CHAT_POLL_TICKS;
            listRequested = false;
            rebuildWidgets();
        });
        tabsW.select(tabs.indexOf(tab), false);
        layer.add(tabsW);
        int th = Spacing.BUTTON_TAB_HEIGHT + Spacing.SM;
        Rect content = Rect.of(body.x(), body.y() + th, body.w(), body.h() - th);
        switch (tab) {
            case MEMBERS -> buildMembers(content, s.clan(), bh);
            case CHAT -> buildChat(content, s, bh);
            case PROGRESS -> buildProgress(content, s.clan(), bh);
            case CHALLENGES -> buildChallenges(content, s.clan(), bh);
            case REQUESTS -> buildRequests(content, s.clan(), bh);
            case SETTINGS -> buildSettings(content, s.clan(), font, bh);
            case CLANS -> buildClans(content, s, bh);
            case CREATE -> buildCreate(content, s, font, bh);
        }
    }

    // ───────────────────────────── приглашения (без клана) ─────────────────────────────

    private void buildInvite(Rect r, List<ClientClan.Request> invites) {
        ClientClan.Request first = invites.get(0);
        int bw = Math.min(Spacing.BUTTON_WIDTH, r.w() / 4);
        Rect[] row = Flow.row(r.inset(Spacing.XS), Spacing.XS, Flow.Justify.START, Flow.flex(1), bw, bw);
        add(
                new UIButton(
                                Component.translatable("pwp_core.clan.accept"),
                                () -> send(new ClanData.Answer(first.id(), true), "accept " + first.clanTag()))
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK),
                row[1]);
        add(
                new UIButton(
                                Component.translatable("pwp_core.clan.decline"),
                                () -> send(new ClanData.Answer(first.id(), false), "decline " + first.clanTag()))
                        .style(UIButton.Style.DARK)
                        .icon(UIIcon.CLOSE),
                row[2]);
        inviteRect = r;
        inviteText = row[0];
    }

    // ───────────────────────────── состав ─────────────────────────────

    private void buildMembers(Rect r, ClientClan.Clan c, int bh) {
        int rows = c.officer() ? 3 : 2;
        Rect listR = Rect.of(r.x(), r.y(), r.w(), Math.max(ROW_H, r.h() - rows * (bh + Spacing.XS)));
        UIScrollList<ClientClan.Member> list =
                new UIScrollList<>(listR.x(), listR.y(), listR.w(), listR.h(), ROW_H, this::memberRow);
        list.setItems(c.members());
        for (int i = 0; i < c.members().size(); i++) {
            if (c.members().get(i).uuid().equals(selectedMember)) list.select(i);
        }
        list.onSelect(m -> {
            selectedMember = m.uuid();
            rebuildWidgets();
        });
        layer.add(list);
        ClientClan.Member sel = null;
        for (ClientClan.Member m : c.members()) if (m.uuid().equals(selectedMember)) sel = m;
        String selRole = sel == null ? "" : sel.role();
        boolean meSel = sel != null && sel.name().equals(myName());
        int y = listR.bottom() + Spacing.XS;
        Rect[] a = Flow.row(
                Rect.of(r.x(), y, r.w(), bh),
                Spacing.XS,
                Flow.Justify.START,
                Flow.flex(1),
                Flow.flex(1),
                Flow.flex(1),
                Flow.flex(1));
        ClientClan.Member target = sel;
        memberButton(a[0], "promote", UIIcon.STAR, c.leader() && "MEMBER".equals(selRole), target);
        memberButton(a[1], "demote", UIIcon.BACK, c.leader() && "OFFICER".equals(selRole), target);
        memberButton(
                a[2],
                "kick",
                UIIcon.CLOSE,
                !meSel && ("MEMBER".equals(selRole) && c.officer() || "OFFICER".equals(selRole) && c.leader()),
                target);
        memberButton(a[3], "transfer", UIIcon.SHIELD, c.leader() && sel != null && !meSel, target);
        y += bh + Spacing.XS;
        if (c.officer()) {
            int bw = Math.max(60, Math.min(Spacing.BUTTON_WIDTH, r.w() / 4));
            Rect[] n = Flow.row(Rect.of(r.x(), y, r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), bw);
            add(nick, n[0]);
            add(
                    new UIButton(Component.translatable("pwp_core.clan.invite"), this::inviteTyped)
                            .style(UIButton.Style.ACCENT)
                            .icon(UIIcon.PROFILE),
                    n[1]);
            y += bh + Spacing.XS;
        }
        int lw = Math.min(Spacing.BUTTON_WIDTH, r.w() / 3);
        Rect[] b = Flow.row(Rect.of(r.x(), y, r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), lw);
        caption2Rect = b[0];
        caption2 = Component.translatable("pwp_core.clan.members_count", c.memberCount(), c.maxMembers());
        boolean confirming = confirmUntil > net.minecraft.Util.getMillis() && confirmKey.equals("leave");
        add(
                new UIButton(
                                Component.translatable(confirming ? "pwp_core.clan.confirm" : "pwp_core.clan.leave"),
                                () -> confirm("leave", () -> send(new ClanData.Leave(), "leave")))
                        .style(UIButton.Style.DANGER)
                        .icon(UIIcon.BACK),
                b[1]);
    }

    private void memberButton(Rect r, String action, UIIcon icon, boolean enabled, ClientClan.Member target) {
        UIButton b = add(
                new UIButton(Component.translatable("pwp_core.clan.member." + action), () -> {
                            if (target == null) return;
                            if (action.equals("transfer") || action.equals("kick")) {
                                confirm(
                                        action + target.uuid(),
                                        () -> send(
                                                new ClanData.Member(target.uuid(), action),
                                                action + " " + target.name()));
                            } else {
                                send(new ClanData.Member(target.uuid(), action), action + " " + target.name());
                            }
                        })
                        .style(action.equals("kick") ? UIButton.Style.DANGER : UIButton.Style.DARK)
                        .icon(icon),
                r);
        b.setEnabled(enabled);
    }

    private String confirmKey = "";

    /** Опасное действие — второй щелчок в течение 3 с (кнопка показывает «Ещё раз»). */
    private void confirm(String key, Runnable run) {
        long now = net.minecraft.Util.getMillis();
        if (key.equals(confirmKey) && now < confirmUntil) {
            confirmUntil = 0;
            confirmKey = "";
            run.run();
        } else {
            confirmKey = key;
            confirmUntil = now + CONFIRM_MS;
            status(Component.translatable("pwp_core.clan.confirm_hint"), false);
        }
        rebuildWidgets();
    }

    private static String myName() {
        var p = Minecraft.getInstance().player;
        return p == null ? "PIGEO" : p.getGameProfile().getName();
    }

    private static int roleColor(String role) {
        if ("LEADER".equals(role)) return Colors.ACCENT;
        if ("OFFICER".equals(role)) return Colors.SUCCESS_LIGHT;
        return PWPTheme.Text.MUTED;
    }

    private void memberRow(GuiGraphics g, ClientClan.Member m, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (sel || hover) g.fill(x, y, x + w, y + h, sel ? Styles.Control.BG_SELECTED : Styles.Control.BG_HOVER);
        int cy = y + (h - font.lineHeight) / 2 + 1;
        Component role = Component.translatable("pwp_core.clan.role." + m.role().toLowerCase(java.util.Locale.ROOT));
        int rw = font.width(role);
        int tx = x + 4;
        if ("LEADER".equals(m.role())) {
            UIDraw.icon(g, UIIcon.STAR, tx, y + (h - 8) / 2, 8, Colors.ACCENT);
        } else if ("OFFICER".equals(m.role())) {
            UIDraw.icon(g, UIIcon.SHIELD, tx, y + (h - 8) / 2, 8, Colors.SUCCESS_LIGHT);
        }
        tx += 10;
        int color = m.name().equals(myName()) ? PWPTheme.Text.ACCENT : PWPTheme.Text.BODY;
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, Component.literal(m.name()), w - (tx - x) - rw - Spacing.SM),
                tx,
                cy,
                color,
                false);
        UIDraw.text(g, font, role, x + w - rw - 4, cy, roleColor(m.role()), false);
    }

    private void inviteTyped() {
        String n = nick.value().trim();
        if (n.isEmpty()) {
            nick.focus();
            return;
        }
        send(new ClanData.Invite(n), "invite " + n);
        nick.value("");
    }

    // ───────────────────────────── чат ─────────────────────────────

    private void buildChat(Rect r, ClientClan.State s, int bh) {
        int bw = Math.max(60, Math.min(Spacing.BUTTON_WIDTH, r.w() / 4));
        Rect[] v = Flow.column(r, Spacing.XS, Flow.Justify.START, Flow.flex(1), bh);
        List<UIChat.Bubble> bubbles = new ArrayList<>();
        String me = myName();
        for (ClientClan.Chat c : s.chat()) {
            if ("sys".equals(c.source())) {
                // событие клана (вступил, новый уровень, вызов…) — заметкой посреди чата
                bubbles.add(UIChat.Bubble.note(com.pwp.api.social.ClanFeedText.ofLine(c.text())));
                continue;
            }
            Component who = "ds".equals(c.source())
                    ? Component.translatable("pwp_core.clan.from_discord", c.name())
                    : Component.literal(c.name());
            bubbles.add(new UIChat.Bubble(
                    who, Component.literal(c.text()), c.name().equals(me) && !"ds".equals(c.source())));
        }
        if (bubbles.isEmpty()) bubbles.add(UIChat.Bubble.note(Component.translatable("pwp_core.clan.chat_empty")));
        add(chatView.thread("clan", bubbles), v[0]);
        Rect[] row = Flow.row(v[1], Spacing.XS, Flow.Justify.START, Flow.flex(1), bw);
        add(chatField, row[0]);
        add(
                new UIButton(Component.translatable("pwp_core.clan.send"), this::sendChat)
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHAT),
                row[1]);
    }

    private void sendChat() {
        String t = chatField.value().trim();
        if (t.isEmpty()) return;
        send(new ClanData.Chat(t), "chat " + t);
        chatField.value("");
        ticks = CHAT_POLL_TICKS - 20; // свой текст подтянется через секунду
    }

    // ───────────────────────────── прогресс (Соц-2) ─────────────────────────────

    private void buildProgress(Rect r, ClientClan.Clan c, int bh) {
        Font font = Minecraft.getInstance().font;
        ClientClan.Progress pr = c.progress();
        int lh = font.lineHeight + Spacing.XS;
        levelRect = Rect.of(r.x(), r.y(), r.w(), lh * 2 + 6);
        int y = levelRect.bottom() + Spacing.SM;
        int qh = pr.questsOn() ? lh * (1 + Math.max(1, pr.quests().size())) : lh;
        questsRect = Rect.of(r.x(), y, r.w(), qh);
        y = questsRect.bottom() + Spacing.SM;
        Rect feedR = Rect.of(r.x(), y + lh, r.w(), Math.max(ROW_H, r.bottom() - y - lh));
        caption2Rect = Rect.of(r.x(), y, r.w(), lh);
        caption2 = Component.translatable(
                "pwp_core.clan.feed_head",
                Component.translatable(pr.discord() ? "pwp_core.clan.discord_on" : "pwp_core.clan.discord_off"));
        UIScrollList<ClientClan.FeedLine> list =
                new UIScrollList<>(feedR.x(), feedR.y(), feedR.w(), feedR.h(), ROW_H, this::feedRow);
        list.setItems(pr.feed());
        layer.add(list);
        if (pr.feed().isEmpty()) {
            captionRect = feedR;
            caption = Component.translatable("pwp_core.clan.feed_empty");
        }
    }

    private void feedRow(GuiGraphics g, ClientClan.FeedLine f, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        int cy = y + (h - font.lineHeight) / 2 + 1;
        Component t = com.pwp.api.social.ClanFeedText.of(f.kind(), f.actor(), f.target(), f.detail());
        UIDraw.text(g, font, UIDraw.ellipsize(font, t, w - 8), x + 4, cy, PWPTheme.Text.BODY, false);
    }

    private void drawProgress(GuiGraphics g, Font font, ClientClan.Clan c) {
        ClientClan.Progress pr = c.progress();
        Rect r = levelRect;
        // одна запоминающаяся деталь вкладки: крупная цифра уровня цветом тега
        String lvl = String.valueOf(pr.level());
        int rgb = com.pwp.api.social.ClanLevels.rgb(pr.tagColor()) | 0xFF000000;
        g.pose().pushPose();
        g.pose().translate(r.x(), r.y(), 0);
        g.pose().scale(2F, 2F, 1F);
        g.drawString(font, lvl, 0, 0, rgb, true);
        g.pose().popPose();
        int tx = r.x() + font.width(lvl) * 2 + Spacing.MD;
        int room = r.right() - tx;
        Component head = pr.nextLevelAt() > 0
                ? Component.translatable("pwp_core.clan.level_line", pr.level(), pr.xp(), pr.nextLevelAt())
                : Component.translatable("pwp_core.clan.level_max", pr.level(), pr.xp());
        UIDraw.text(g, font, UIDraw.ellipsize(font, head, room), tx, r.y(), PWPTheme.Text.HEADING, false);
        int by = r.y() + font.lineHeight + 3;
        g.fill(tx, by, tx + room, by + 4, 0x66000000);
        g.fill(tx, by, tx + Math.round(room * pr.toNext()), by + 4, rgb);
        Component perks = Component.translatable(
                "pwp_core.clan.perks", c.maxMembers(), pr.maxOfficers(), pr.colorsUnlocked(), pr.elo());
        UIDraw.text(g, font, UIDraw.ellipsize(font, perks, room), tx, by + 7, PWPTheme.Text.MUTED, false);
        Rect q = questsRect;
        int lh = font.lineHeight + Spacing.XS;
        if (!pr.questsOn()) {
            UIDraw.text(
                    g,
                    font,
                    Component.translatable("pwp_core.clan.quests_off"),
                    q.x(),
                    q.y(),
                    PWPTheme.Text.MUTED,
                    false);
            return;
        }
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, Component.translatable("pwp_core.clan.quests_head", pr.questXp()), q.w()),
                q.x(),
                q.y(),
                PWPTheme.Text.HEADING,
                false);
        int y = q.y() + lh;
        int barW = Math.min(90, q.w() / 4);
        for (ClientClan.Quest x : pr.quests()) {
            Component name = Component.translatable("pwp_core.clan.quest." + x.id());
            Component count = Component.literal(Math.min(x.progress(), x.target()) + "/" + x.target());
            int cw = font.width(count);
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, name, q.w() - barW - cw - 3 * Spacing.SM),
                    q.x(),
                    y,
                    x.done() ? Colors.SUCCESS_LIGHT : PWPTheme.Text.BODY,
                    false);
            int bx = q.right() - barW - cw - Spacing.SM;
            g.fill(bx, y + 3, bx + barW, y + 6, 0x66000000);
            g.fill(
                    bx,
                    y + 3,
                    bx + Math.round(barW * Math.min(1F, x.progress() / (float) x.target())),
                    y + 6,
                    x.done() ? Colors.SUCCESS_LIGHT : Colors.ACCENT);
            UIDraw.text(g, font, count, q.right() - cw, y, PWPTheme.Text.MUTED, false);
            y += lh;
        }
    }

    // ───────────────────────────── вызовы (Соц-2) ─────────────────────────────

    private static final int[] CHALLENGE_SIZES = {5, 9, 18, 25, 50};

    private void buildChallenges(Rect r, ClientClan.Clan c, int bh) {
        ClientClan.Progress pr = c.progress();
        int y = r.y();
        if (c.officer()) {
            int bw = Math.max(60, Math.min(Spacing.BUTTON_WIDTH, r.w() / 4));
            Rect[] top = Flow.row(Rect.of(r.x(), y, r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), 50, bw);
            add(rivalField, top[0]);
            add(
                    new UIButton(Component.translatable("pwp_core.clan.size", challengeSize, challengeSize), () -> {
                                int i = 0;
                                while (i < CHALLENGE_SIZES.length && CHALLENGE_SIZES[i] != challengeSize) i++;
                                challengeSize = CHALLENGE_SIZES[(i + 1) % CHALLENGE_SIZES.length];
                                rebuildWidgets();
                            })
                            .style(UIButton.Style.DARK),
                    top[1]);
            add(
                    new UIButton(Component.translatable("pwp_core.clan.challenge"), () -> {
                                String t = rivalField.value().trim();
                                if (t.isEmpty()) {
                                    rivalField.focus();
                                    return;
                                }
                                send(new ClanData.Challenge(t, challengeSize), "challenge " + t);
                                rivalField.value("");
                            })
                            .style(UIButton.Style.ACCENT)
                            .icon(UIIcon.STAR),
                    top[2]);
            y += bh + Spacing.XS;
        }
        Font font = Minecraft.getInstance().font;
        int hintH = font.lineHeight * 2 + Spacing.XS;
        Rect listR = Rect.of(r.x(), y, r.w(), Math.max(ROW_H, r.bottom() - y - hintH - bh - 2 * Spacing.XS));
        UIScrollList<ClientClan.ChallengeRow> list =
                new UIScrollList<>(listR.x(), listR.y(), listR.w(), listR.h(), ROW_H, this::challengeRow);
        list.setItems(pr.challenges());
        ClientClan.ChallengeRow sel = null;
        for (int i = 0; i < pr.challenges().size(); i++) {
            if (pr.challenges().get(i).id() == selectedChallenge) {
                list.select(i);
                sel = pr.challenges().get(i);
            }
        }
        list.onSelect(x -> {
            selectedChallenge = x.id();
            rebuildWidgets();
        });
        layer.add(list);
        if (pr.challenges().isEmpty()) {
            captionRect = listR;
            caption = Component.translatable(
                    c.officer() ? "pwp_core.clan.challenges_empty_officer" : "pwp_core.clan.challenges_empty");
        }
        caption2Rect = Rect.of(r.x(), listR.bottom() + Spacing.XS, r.w(), hintH);
        caption2 = Component.translatable(
                "pwp_core.clan.challenge_hint",
                com.pwp.api.social.ClanLevels.CHALLENGE_WIN_XP,
                com.pwp.api.social.ClanLevels.CHALLENGE_LOSS_XP);
        ClientClan.ChallengeRow t = sel;
        Rect[] a = Flow.row(
                Rect.of(r.x(), r.bottom() - bh, r.w(), bh),
                Spacing.XS,
                Flow.Justify.START,
                Flow.flex(1),
                Flow.flex(1),
                Flow.flex(1));
        boolean pending = t != null && "PENDING".equals(t.state());
        UIButton accept = add(
                new UIButton(Component.translatable("pwp_core.clan.accept"), () -> {
                            if (t != null)
                                send(new ClanData.ChallengeAnswer(t.id(), true), "accept challenge " + t.other());
                        })
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK),
                a[0]);
        accept.setEnabled(c.officer() && pending && t.incoming());
        UIButton no = add(
                new UIButton(
                                Component.translatable(
                                        t != null && !t.incoming()
                                                ? "pwp_core.clan.withdraw"
                                                : "pwp_core.clan.decline"),
                                () -> {
                                    if (t != null)
                                        send(new ClanData.ChallengeAnswer(t.id(), false), "decline challenge");
                                })
                        .style(UIButton.Style.DARK)
                        .icon(UIIcon.CLOSE),
                a[1]);
        no.setEnabled(c.officer() && pending);
        UIButton play = add(
                new UIButton(Component.translatable("pwp_core.clan.challenge_play"), () -> {
                            if (t != null) send(new ClanData.ChallengeStart(t.id()), "start challenge " + t.other());
                        })
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.PLAY),
                a[2]);
        play.setEnabled(c.officer() && t != null && "ACCEPTED".equals(t.state()));
    }

    private void challengeRow(
            GuiGraphics g, ClientClan.ChallengeRow x, int px, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (sel || hover) g.fill(px, y, px + w, y + h, sel ? Styles.Control.BG_SELECTED : Styles.Control.BG_HOVER);
        int cy = y + (h - font.lineHeight) / 2 + 1;
        Component left = Component.translatable(
                x.incoming() ? "pwp_core.clan.challenge_in" : "pwp_core.clan.challenge_out",
                x.other(),
                x.teamSize(),
                x.otherElo());
        Component right = Component.translatable(
                "pwp_core.clan.challenge_state." + x.state().toLowerCase(java.util.Locale.ROOT));
        int rw = font.width(right);
        UIDraw.text(
                g, font, UIDraw.ellipsize(font, left, w - rw - Spacing.SM - 8), px + 4, cy, PWPTheme.Text.BODY, false);
        int color = "ACCEPTED".equals(x.state()) || "PENDING".equals(x.state()) && x.incoming()
                ? Colors.ACCENT
                : PWPTheme.Text.MUTED;
        UIDraw.text(g, font, right, px + w - rw - 4, cy, color, false);
    }

    // ───────────────────────────── заявки клана ─────────────────────────────

    private void buildRequests(Rect r, ClientClan.Clan c, int bh) {
        Rect listR = Rect.of(r.x(), r.y(), r.w(), Math.max(ROW_H, r.h() - bh - Spacing.XS));
        UIScrollList<ClientClan.Request> list =
                new UIScrollList<>(listR.x(), listR.y(), listR.w(), listR.h(), ROW_H, this::requestRow);
        list.setItems(c.requests());
        ClientClan.Request sel = null;
        for (int i = 0; i < c.requests().size(); i++) {
            if (c.requests().get(i).id() == selectedRequest) {
                list.select(i);
                sel = c.requests().get(i);
            }
        }
        list.onSelect(q -> {
            selectedRequest = q.id();
            rebuildWidgets();
        });
        layer.add(list);
        if (c.requests().isEmpty()) {
            captionRect = listR;
            caption = Component.translatable("pwp_core.clan.requests_empty");
        }
        ClientClan.Request target = sel;
        Rect[] a = Flow.row(
                Rect.of(r.x(), listR.bottom() + Spacing.XS, r.w(), bh),
                Spacing.XS,
                Flow.Justify.START,
                Flow.flex(1),
                Flow.flex(1));
        UIButton accept = add(
                new UIButton(Component.translatable("pwp_core.clan.accept"), () -> {
                            if (target != null) send(new ClanData.Answer(target.id(), true), "accept " + target.name());
                        })
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK),
                a[0]);
        accept.setEnabled(target != null && !target.invite());
        UIButton decline = add(
                new UIButton(
                                Component.translatable(
                                        target != null && target.invite()
                                                ? "pwp_core.clan.withdraw"
                                                : "pwp_core.clan.decline"),
                                () -> {
                                    if (target != null)
                                        send(new ClanData.Answer(target.id(), false), "decline " + target.name());
                                })
                        .style(UIButton.Style.DARK)
                        .icon(UIIcon.CLOSE),
                a[1]);
        decline.setEnabled(target != null);
    }

    private void requestRow(
            GuiGraphics g, ClientClan.Request q, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (sel || hover) g.fill(x, y, x + w, y + h, sel ? Styles.Control.BG_SELECTED : Styles.Control.BG_HOVER);
        int cy = y + (h - font.lineHeight) / 2 + 1;
        Component kind = q.invite()
                ? Component.translatable("pwp_core.clan.req.invite", q.by())
                : Component.translatable("pwp_core.clan.req.apply");
        int kw = font.width(kind);
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, Component.literal(q.name()), w - kw - Spacing.SM - 8),
                x + 4,
                cy,
                PWPTheme.Text.BODY,
                false);
        UIDraw.text(g, font, kind, x + w - kw - 4, cy, q.invite() ? PWPTheme.Text.MUTED : Colors.ACCENT, false);
    }

    // ───────────────────────────── настройки (глава) ─────────────────────────────

    private void buildSettings(Rect r, ClientClan.Clan c, Font font, int bh) {
        int lh = font.lineHeight + Spacing.XS;
        int bw = Math.max(70, Math.min(Spacing.BUTTON_WIDTH, r.w() / 3));
        int y = r.y();
        captionRect = Rect.of(r.x(), y, r.w(), lh);
        caption = Component.translatable("pwp_core.clan.desc_head");
        y += lh;
        add(descField, Rect.of(r.x(), y, r.w(), bh));
        y += bh + Spacing.XS;
        Rect[] rec = Flow.row(Rect.of(r.x(), y, r.w(), bh), Spacing.XS, Flow.Justify.START, 26, Flow.flex(1), bw);
        add(new UIToggle(() -> recruitingDraft, () -> recruitingDraft = !recruitingDraft), rec[0]);
        recruitRect = rec[1];
        add(
                new UIButton(
                                Component.translatable("pwp_core.clan.save"),
                                () -> send(new ClanData.Edit(descField.value(), recruitingDraft), "edit"))
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK),
                rec[2]);
        y += bh + Spacing.MD;
        caption2Rect = Rect.of(r.x(), y, r.w(), lh * 2);
        long days = (c.renameCooldownMs() + 86_399_999L) / 86_400_000L;
        caption2 = !c.pendingTag().isEmpty()
                ? Component.translatable("pwp_core.clan.rename_pending", c.pendingTag(), c.pendingName())
                : days > 0
                        ? Component.translatable("pwp_core.clan.rename_cooldown", days)
                        : Component.translatable("pwp_core.clan.rename_head");
        y += lh * 2;
        Rect[] rn =
                Flow.row(Rect.of(r.x(), y, r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), Flow.flex(2), bw);
        if (tagField.value().isEmpty()) tagField.value(c.tag());
        if (nameField.value().isEmpty()) nameField.value(c.name());
        add(tagField, rn[0]);
        add(nameField, rn[1]);
        UIButton rename = add(
                new UIButton(
                                Component.translatable("pwp_core.clan.rename"),
                                () -> send(
                                        new ClanData.Rename(
                                                tagField.value().trim(),
                                                nameField.value().trim()),
                                        "rename"))
                        .style(UIButton.Style.DARK)
                        .icon(UIIcon.SETTINGS),
                rn[2]);
        rename.setEnabled(c.pendingTag().isEmpty() && days <= 0);
        y += bh + Spacing.MD;
        buildColors(Rect.of(r.x(), y, r.w(), bh), c);
        boolean confirming = confirmUntil > net.minecraft.Util.getMillis() && confirmKey.equals("disband");
        Rect dr = Rect.of(r.right() - bw, r.bottom() - bh, bw, bh);
        add(
                new UIButton(
                                Component.translatable(confirming ? "pwp_core.clan.confirm" : "pwp_core.clan.disband"),
                                () -> confirm("disband", () -> send(new ClanData.Disband(), "disband")))
                        .style(UIButton.Style.DANGER),
                dr);
    }

    private Rect recruitRect = Rect.of(0, 0, 0, 0);

    /** Цвет тега: 10 образцов, закрытые уровнем — тусклые (номер — {@code ClanLevels.TAG_COLORS}). */
    private void buildColors(Rect r, ClientClan.Clan c) {
        ClientClan.Progress pr = c.progress();
        Font font = Minecraft.getInstance().font;
        int n = com.pwp.api.social.ClanLevels.TAG_COLORS.length;
        int labelW = Math.min(r.w() / 3, font.width(Component.translatable("pwp_core.clan.tag_color")) + Spacing.SM);
        colorsRect = Rect.of(r.x(), r.y(), labelW, r.h());
        int cell = Math.max(10, Math.min(r.h(), (r.w() - labelW) / n - 2));
        int x = r.x() + labelW;
        for (int i = 0; i < n; i++) {
            final int idx = i;
            boolean open = i < pr.colorsUnlocked();
            UIWidget sw = new UIWidget(x, r.y(), cell, r.h()) {
                @Override
                public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
                    int rgb = com.pwp.api.social.ClanLevels.rgb(idx) | 0xFF000000;
                    int pad = 2;
                    if (idx == pr.tagColor()) g.fill(x, y, x + width, y + height, 0xFFFFFFFF);
                    g.fill(
                            x + pad,
                            y + pad,
                            x + width - pad,
                            y + height - pad,
                            open ? rgb : (rgb & 0x00FFFFFF) | 0x40000000);
                    if (open && isMouseOver(mouseX, mouseY))
                        g.fill(x + pad, y + pad, x + width - pad, y + height - pad, 0x30FFFFFF);
                }

                @Override
                public boolean mouseClicked(double mx, double my, int button) {
                    if (!open || button != 0 || !isMouseOver(mx, my) || idx == pr.tagColor()) return false;
                    send(new ClanData.Color(idx), "color " + idx);
                    return true;
                }
            };
            sw.tooltip(UITooltip.Content.of(
                    open
                            ? Component.translatable("pwp_core.clan.color_pick")
                            : Component.translatable("pwp_core.clan.color_locked", lockLevel(idx))));
            layer.add(sw);
            x += cell + 2;
        }
    }

    private static int lockLevel(int idx) {
        if (idx >= 9) return com.pwp.api.social.ClanLevels.GOLD_LEVEL;
        if (idx >= 5) return com.pwp.api.social.ClanLevels.COLORS_8_LEVEL;
        return com.pwp.api.social.ClanLevels.COLORS_4_LEVEL;
    }

    // ───────────────────────────── рейтинг и поиск ─────────────────────────────

    private void buildClans(Rect r, ClientClan.State s, int bh) {
        int bw = Math.max(60, Math.min(Spacing.BUTTON_WIDTH, r.w() / 4));
        boolean canApply = s.clan() == null;
        Rect[] top = Flow.row(Rect.of(r.x(), r.y(), r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), bw);
        add(search, top[0]);
        add(
                new UIButton(Component.translatable("pwp_core.clan.find"), this::doSearch)
                        .style(UIButton.Style.DARK)
                        .icon(UIIcon.INFO),
                top[1]);
        int bottom = canApply ? bh + Spacing.XS : 0;
        Rect listR = Rect.of(r.x(), top[0].bottom() + Spacing.XS, r.w(), r.h() - bh - Spacing.XS - bottom);
        UIScrollList<ClientClan.ClanRow> list =
                new UIScrollList<>(listR.x(), listR.y(), listR.w(), listR.h(), ROW_H, this::clanRow);
        list.setItems(rows());
        ClientClan.ClanRow sel = null;
        for (int i = 0; i < rows().size(); i++) {
            if (rows().get(i).tag().equals(selectedClan)) {
                list.select(i);
                sel = rows().get(i);
            }
        }
        list.onSelect(c -> {
            selectedClan = c.tag();
            rebuildWidgets();
        });
        layer.add(list);
        if (rows().isEmpty()) {
            captionRect = listR;
            caption = Component.translatable("pwp_core.clan.list_empty");
        }
        if (canApply) {
            ClientClan.ClanRow target = sel;
            Rect[] b = Flow.row(
                    Rect.of(r.x(), listR.bottom() + Spacing.XS, r.w(), bh),
                    Spacing.XS,
                    Flow.Justify.START,
                    Flow.flex(1),
                    Spacing.BUTTON_WIDTH);
            caption2Rect = b[0];
            caption2 = s.cooldownMs() > 0
                    ? Component.translatable("pwp_core.clan.cooldown", (s.cooldownMs() + 3_599_999L) / 3_600_000L)
                    : Component.translatable("pwp_core.clan.apply_hint");
            UIButton apply = add(
                    new UIButton(Component.translatable("pwp_core.clan.apply"), () -> {
                                if (target != null) send(new ClanData.Apply(target.tag()), "apply " + target.tag());
                            })
                            .style(UIButton.Style.ACCENT)
                            .icon(UIIcon.PLAY),
                    b[1]);
            apply.setEnabled(target != null && target.recruiting());
        }
    }

    private void doSearch() {
        listRequested = true;
        if (!preview) ClientClan.requestList(search.value().trim());
    }

    private void clanRow(GuiGraphics g, ClientClan.ClanRow c, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (sel || hover) g.fill(x, y, x + w, y + h, sel ? Styles.Control.BG_SELECTED : Styles.Control.BG_HOVER);
        int cy = y + (h - font.lineHeight) / 2 + 1;
        String place = c.place() + ".";
        UIDraw.text(g, font, Component.literal(place), x + 4, cy, PWPTheme.Text.MUTED, false);
        int tx = x + 4 + font.width("000.");
        Component tag = Component.literal("[" + c.tag() + "]");
        UIDraw.text(g, font, tag, tx, cy, Colors.ACCENT, false);
        tx += font.width("[WWWWW] ");
        Component right = Component.translatable("pwp_core.clan.row_stats", c.members(), c.points());
        int rw = font.width(right);
        int dot = c.recruiting() ? 6 : 0;
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, Component.literal(c.name()), x + w - tx - rw - dot - Spacing.SM - 4),
                tx,
                cy,
                PWPTheme.Text.BODY,
                false);
        UIDraw.text(g, font, right, x + w - rw - 4 - dot, cy, PWPTheme.Text.MUTED, false);
        if (c.recruiting()) {
            int dy = y + (h - 4) / 2;
            g.fill(x + w - 7, dy, x + w - 3, dy + 4, Colors.SUCCESS_LIGHT);
        }
    }

    // ───────────────────────────── создать ─────────────────────────────

    private void buildCreate(Rect r, ClientClan.State s, Font font, int bh) {
        int bw = Math.max(70, Math.min(Spacing.BUTTON_WIDTH, r.w() / 3));
        int textH = Math.max(font.lineHeight * 4, r.h() - 2 * (bh + Spacing.XS));
        captionRect = Rect.of(r.x(), r.y(), r.w(), textH);
        boolean lowLevel = s.level() < s.minLevel();
        caption = s.cooldownMs() > 0
                ? Component.translatable("pwp_core.clan.cooldown", (s.cooldownMs() + 3_599_999L) / 3_600_000L)
                : lowLevel
                        ? Component.translatable("pwp_core.clan.create_low", s.minLevel(), s.level())
                        : Component.translatable("pwp_core.clan.create_hint");
        int y = r.y() + textH + Spacing.XS;
        Rect[] f = Flow.row(Rect.of(r.x(), y, r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), Flow.flex(3));
        add(tagField, f[0]);
        add(nameField, f[1]);
        y += bh + Spacing.XS;
        UIButton create = add(
                new UIButton(
                                Component.translatable("pwp_core.clan.create"),
                                () -> send(
                                        new ClanData.Create(
                                                tagField.value().trim(),
                                                nameField.value().trim()),
                                        "create " + tagField.value()))
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.SHIELD),
                Rect.of(r.right() - bw, y, bw, bh));
        create.setEnabled(!lowLevel && s.cooldownMs() <= 0);
    }

    // ───────────────────────────── рисунок ─────────────────────────────

    @Override
    protected void renderUnder(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        ClientClan.State s = st();
        Font font = Minecraft.getInstance().font;
        if (s.clan() != null && headRect.w() > 0) {
            ClientClan.Clan c = s.clan();
            // одна запоминающаяся деталь: крупный тег клана, как он стоит у ника в Tab
            String tag = "[" + c.tag() + "]";
            g.pose().pushPose();
            g.pose().translate(headRect.x(), headRect.y(), 0);
            g.pose().scale(2F, 2F, 1F);
            g.drawString(
                    font,
                    tag,
                    0,
                    0,
                    com.pwp.api.social.ClanLevels.rgb(c.progress().tagColor()) | 0xFF000000,
                    true);
            g.pose().popPose();
            int tx = headRect.x() + font.width(tag) * 2 + Spacing.MD;
            int room = headRect.right() - tx;
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, Component.literal(c.name()), room),
                    tx,
                    headRect.y(),
                    PWPTheme.Text.HEADING,
                    false);
            Component sub = Component.translatable(
                    "pwp_core.clan.head_sub_lvl",
                    c.progress().level(),
                    Component.translatable("pwp_core.clan.role." + c.role().toLowerCase(java.util.Locale.ROOT)),
                    c.memberCount(),
                    c.maxMembers(),
                    c.points());
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, sub, room),
                    tx,
                    headRect.y() + font.lineHeight + 2,
                    PWPTheme.Text.MUTED,
                    false);
        }
        if (inviteRect.w() > 0) {
            List<ClientClan.Request> inv = s.invites();
            UIDraw.box(
                    g,
                    inviteRect.x(),
                    inviteRect.y(),
                    inviteRect.w(),
                    inviteRect.h(),
                    0,
                    Colors.ACCENT_GLOW,
                    Colors.ACCENT_DIM);
            ClientClan.Request first = inv.get(0);
            Component t = Component.translatable(
                    inv.size() > 1 ? "pwp_core.clan.invite_line_more" : "pwp_core.clan.invite_line",
                    first.clanTag(),
                    first.clanName(),
                    first.by(),
                    inv.size() - 1);
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, t, inviteText.w() - Spacing.XS),
                    inviteText.x() + Spacing.XS,
                    inviteText.y() + (inviteText.h() - font.lineHeight) / 2 + 1,
                    PWPTheme.Text.HEADING,
                    false);
        }
        if (levelRect.w() > 0 && s.clan() != null && tab == Tab.PROGRESS) drawProgress(g, font, s.clan());
        if (colorsRect.w() > 0 && tab == Tab.SETTINGS) {
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, Component.translatable("pwp_core.clan.tag_color"), colorsRect.w()),
                    colorsRect.x(),
                    colorsRect.y() + (colorsRect.h() - font.lineHeight) / 2 + 1,
                    PWPTheme.Text.BODY,
                    false);
        }
        if (recruitRect.w() > 0 && tab == Tab.SETTINGS) {
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, Component.translatable("pwp_core.clan.recruiting"), recruitRect.w()),
                    recruitRect.x(),
                    recruitRect.y() + (recruitRect.h() - font.lineHeight) / 2 + 1,
                    PWPTheme.Text.BODY,
                    false);
        }
        if (captionRect.w() > 0) caption(g, font, caption, captionRect, PWPTheme.Text.MUTED);
        if (caption2Rect.w() > 0) {
            Rect c2 = caption2Rect.h() > font.lineHeight * 2
                    ? caption2Rect
                    : Rect.of(
                            caption2Rect.x(),
                            caption2Rect.y() + (caption2Rect.h() - font.lineHeight) / 2 + 1,
                            caption2Rect.w(),
                            caption2Rect.h());
            caption(g, font, caption2, c2, PWPTheme.Text.MUTED);
        }
    }

    @Override
    protected void init() {
        recruitRect = Rect.of(0, 0, 0, 0);
        super.init();
    }

    public static void open() {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(new PWPClanScreen(mc.screen));
    }
}
