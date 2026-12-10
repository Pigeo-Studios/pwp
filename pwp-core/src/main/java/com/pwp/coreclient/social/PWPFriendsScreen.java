package com.pwp.coreclient.social;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.FriendData;
import com.pwp.coreclient.network.data.PartyData;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIChat;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UIScrollList;
import com.pwp.coreclient.ui.UITabs;
import com.pwp.coreclient.ui.UITextField;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * «Друзья» ({@code docs/SOCIAL_PLAN.md} §6.2): вкладки «Друзья» (список со статусом слева, переписка и действия
 * выбранного справа: позвать в пати, «к другу» в матч, удалить, заблокировать), «Заявки», «Недавние» (с кем были в
 * матчах — добавить в один щелчок) и «Блок». Добавить по нику — строка сверху. Правила и права проверяет сервер/core —
 * кнопки лишь гаснут. Превью: {@code /pwpui open core.friends}.
 */
@OnlyIn(Dist.CLIENT)
public class PWPFriendsScreen extends SocialScreen {
    private static final Logger LOG = LoggerFactory.getLogger(PWPFriendsScreen.class);
    private static final int ROW_H = 16;
    private static final int CHAT_POLL_TICKS = 60;
    private static final int STATE_POLL_TICKS = 200;
    private static final long CONFIRM_MS = 3000;

    private enum Tab {
        FRIENDS,
        REQUESTS,
        RECENT,
        BLOCKED
    }

    /** Строка «Заявки»: входящая или исходящая. */
    private record Req(ClientFriends.Person who, boolean incoming) {}

    private final UITextField nick = new UITextField(Component.translatable("pwp_core.friend.nick_hint"), 16);
    private final UITextField blockNick = new UITextField(Component.translatable("pwp_core.friend.nick_hint"), 16);
    private final UITextField dmField = new UITextField(Component.translatable("pwp_core.friend.dm_hint"), 200);
    private final UIChat chatView = new UIChat();

    private Tab tab = Tab.FRIENDS;
    private String selected = "";
    private String selectedReq = "";
    private String selectedRecent = "";
    private String selectedBlocked = "";
    private int chatTicks;
    private int stateTicks;
    private String confirmKey = "";
    private long confirmUntil;

    private ClientFriends.State previewState;
    private ClientFriends.Chat previewChat;

    private Rect captionRect = Rect.of(0, 0, 0, 0);
    private Component caption = Component.empty();
    private Rect headRect = Rect.of(0, 0, 0, 0);
    private ClientFriends.Friend head;

    public PWPFriendsScreen(Screen parent) {
        this(parent, false);
    }

    private PWPFriendsScreen(Screen parent, boolean preview) {
        super(Component.translatable("pwp_core.friend.title"), parent, preview);
        nick.onEnter(this::addTyped);
        dmField.onEnter(this::sendDm);
        blockNick.onEnter(this::blockTyped);
    }

    /** Раздел «Друзья» с открытой перепиской с {@code uuid} (кнопка «Написать» в «Сообществе»). */
    public static PWPFriendsScreen chatWith(Screen root, String uuid) {
        PWPFriendsScreen s = new PWPFriendsScreen(root);
        s.selected = uuid == null ? "" : uuid;
        s.inHub(SocialHub.Section.FRIENDS);
        return s;
    }

    public static PWPFriendsScreen preview(boolean longNames, String tab) {
        PWPFriendsScreen s = new PWPFriendsScreen(null, true);
        s.previewState = ClientFriends.fixture(longNames);
        s.previewChat = ClientFriends.fixtureChat();
        s.selected = s.previewChat.other();
        if (tab != null) s.tab = Tab.valueOf(tab);
        return s;
    }

    private ClientFriends.State st() {
        return previewState != null ? previewState : ClientFriends.state();
    }

    private ClientFriends.Chat chat() {
        return previewChat != null ? previewChat : ClientFriends.chat();
    }

    @Override
    protected int dataVersion() {
        return previewState != null ? 0 : ClientFriends.version();
    }

    @Override
    public void added() {
        super.added();
        if (!preview) ClientFriends.request();
    }

    @Override
    protected void onTick() {
        if (++stateTicks >= STATE_POLL_TICKS) {
            stateTicks = 0;
            ClientFriends.request();
        }
        if (tab == Tab.FRIENDS && !selected.isEmpty() && ++chatTicks >= CHAT_POLL_TICKS) {
            chatTicks = 0;
            ClientFriends.requestChat(selected);
        }
    }

    private void send(Object packet, String what) {
        if (preview) {
            LOG.info("[PWPUI] friends: {} (preview — без пакета)", what);
            return;
        }
        PacketHandler.INSTANCE.sendToServer(packet);
    }

    @Override
    protected void build(Rect r) {
        ClientFriends.State s = st();
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        captionRect = Rect.of(0, 0, 0, 0);
        headRect = Rect.of(0, 0, 0, 0);
        head = null;
        if (!s.loaded() && !preview) {
            captionRect = r;
            caption = Component.translatable(s.error() ? "pwp_core.friend.offline" : "pwp_core.friend.loading");
            return;
        }
        List<Tab> tabs = List.of(Tab.values());
        List<Component> labels = new ArrayList<>();
        for (Tab t : tabs) labels.add(tabLabel(t, s));
        UITabs tabsW = new UITabs(r.x(), r.y(), r.w(), labels, i -> {
            tab = tabs.get(i);
            chatTicks = CHAT_POLL_TICKS;
            rebuildWidgets();
        });
        tabsW.select(tabs.indexOf(tab), false);
        layer.add(tabsW);
        int th = Spacing.BUTTON_TAB_HEIGHT + Spacing.SM;
        Rect content = Rect.of(r.x(), r.y() + th, r.w(), r.h() - th);
        switch (tab) {
            case FRIENDS -> buildFriends(content, s, bh);
            case REQUESTS -> buildRequests(content, s, bh);
            case RECENT -> buildRecent(content, s, bh);
            case BLOCKED -> buildBlocked(content, s, bh);
        }
    }

    private Component tabLabel(Tab t, ClientFriends.State s) {
        return switch (t) {
            case FRIENDS -> Component.translatable(
                    "pwp_core.friend.tab.friends_n",
                    s.onlineCount(),
                    s.friends().size());
            case REQUESTS -> s.incoming().isEmpty()
                    ? Component.translatable("pwp_core.friend.tab.requests")
                    : Component.translatable(
                            "pwp_core.friend.tab.requests_n", s.incoming().size());
            case RECENT -> Component.translatable("pwp_core.friend.tab.recent");
            case BLOCKED -> Component.translatable("pwp_core.friend.tab.blocked");
        };
    }

    // ───────────────────────────── друзья ─────────────────────────────

    private void buildFriends(Rect r, ClientFriends.State s, int bh) {
        int bw = Math.max(60, Math.min(Spacing.BUTTON_WIDTH, r.w() / 4));
        Rect[] top = Flow.row(Rect.of(r.x(), r.y(), r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), bw);
        add(nick, top[0]);
        add(
                new UIButton(Component.translatable("pwp_core.friend.add"), this::addTyped)
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.PROFILE),
                top[1]);
        Rect body = Rect.of(r.x(), top[0].bottom() + Spacing.SM, r.w(), r.bottom() - top[0].bottom() - Spacing.SM);
        int listW = Math.max(110, Math.min(body.w() * 2 / 5, 200));
        Rect listR = Rect.of(body.x(), body.y(), listW, body.h());
        Rect side = Rect.of(listR.right() + Spacing.SM, body.y(), body.w() - listW - Spacing.SM, body.h());
        UIScrollList<ClientFriends.Friend> list =
                new UIScrollList<>(listR.x(), listR.y(), listR.w(), listR.h(), ROW_H, this::friendRow);
        list.setItems(s.friends());
        ClientFriends.Friend sel = null;
        for (int i = 0; i < s.friends().size(); i++) {
            if (s.friends().get(i).uuid().equals(selected)) {
                list.select(i);
                sel = s.friends().get(i);
            }
        }
        list.onSelect(f -> {
            if (!f.uuid().equals(selected)) {
                selected = f.uuid();
                if (!preview) ClientFriends.requestChat(selected);
                chatTicks = 0;
            }
            rebuildWidgets();
        });
        layer.add(list);
        if (s.friends().isEmpty()) {
            captionRect = side;
            caption = Component.translatable("pwp_core.friend.empty");
            return;
        }
        if (sel == null) {
            captionRect = side;
            caption = Component.translatable("pwp_core.friend.pick");
            return;
        }
        buildFriendPane(side, s, sel, bh);
    }

    private void buildFriendPane(Rect r, ClientFriends.State s, ClientFriends.Friend f, int bh) {
        Font font = Minecraft.getInstance().font;
        int headH = font.lineHeight * 2 + Spacing.XS;
        headRect = Rect.of(r.x(), r.y(), r.w(), headH);
        head = f;
        Rect[] v = Flow.column(
                Rect.of(r.x(), r.y() + headH + Spacing.XS, r.w(), r.h() - headH - Spacing.XS),
                Spacing.XS,
                Flow.Justify.START,
                Flow.flex(1),
                bh,
                bh);
        // переписка: только если ЛС включены админом
        List<UIChat.Bubble> bubbles = new ArrayList<>();
        ClientFriends.Chat c = chat();
        if (c.other().equals(f.uuid())) {
            for (ClientFriends.Message m : c.messages()) {
                boolean mine = !m.from().equals(f.uuid());
                bubbles.add(new UIChat.Bubble(Component.literal(m.fromName()), Component.literal(m.text()), mine));
            }
        }
        if (!s.dm()) bubbles.add(UIChat.Bubble.note(Component.translatable("pwp_core.friend.dm_off")));
        else if (bubbles.isEmpty()) bubbles.add(UIChat.Bubble.note(Component.translatable("pwp_core.friend.dm_empty")));
        add(chatView.thread("dm:" + f.uuid(), bubbles), v[0]);
        net.minecraft.client.gui.Font bf = PWPTheme.Fonts.display();
        // «Отправить» целиком: ширина по подписи, а не четверть ряда (в колонке «Сообщества» ряд уже)
        int sendNeed = bf.width(Component.translatable("pwp_core.friend.send")) + Spacing.ICON_SIZE + 3 * Spacing.SM;
        int sw = Math.max(50, Math.min(Math.max(sendNeed, Spacing.BUTTON_WIDTH / 2), r.w() / 3));
        Rect[] in = Flow.row(v[1], Spacing.XS, Flow.Justify.START, Flow.flex(1), sw);
        add(dmField, in[0]);
        UIButton sendB = add(
                new UIButton(Component.translatable("pwp_core.friend.send"), this::sendDm)
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHAT),
                in[1]);
        sendB.setEnabled(s.dm());
        // ширины по подписям (длинное «Удалить» шире короткого «Блок»); не влезают с значками — без значков
        String[] rowKeys = {
            "pwp_core.friend.party", "pwp_core.friend.join", "pwp_core.friend.remove", "pwp_core.friend.block"
        };
        int[] need = new int[4];
        int needSum = 0;
        for (int i = 0; i < 4; i++) {
            need[i] = bf.width(Component.translatable(rowKeys[i])) + 2 * Spacing.SM;
            needSum += need[i] + Spacing.ICON_SIZE + Spacing.XS;
        }
        boolean rowIcons = needSum + 3 * Spacing.XS <= v[2].w();
        Rect[] a = Flow.row(
                v[2],
                Spacing.XS,
                Flow.Justify.START,
                Flow.flex(need[0]),
                Flow.flex(need[1]),
                Flow.flex(need[2]),
                Flow.flex(need[3]));
        UIButton party = add(
                new UIButton(
                                Component.translatable("pwp_core.friend.party"),
                                () -> send(new PartyData.Invite(f.name()), "party " + f.name()))
                        .style(UIButton.Style.DARK)
                        .icon(rowIcons ? UIIcon.PROFILE : null),
                a[0]);
        // в пати зовут только в лобби — и только того, кто сейчас тоже в лобби
        party.setEnabled(s.canJoin() && "LOBBY".equals(f.status()));
        UIButton join = add(
                new UIButton(
                                Component.translatable("pwp_core.friend.join"),
                                () -> send(new FriendData.JoinFriend(f.uuid()), "join " + f.name()))
                        .style(UIButton.Style.ACCENT)
                        .icon(rowIcons ? UIIcon.PLAY : null),
                a[1]);
        join.setEnabled(s.canJoin() && f.inMatch());
        boolean confirmRemove = confirming("remove" + f.uuid());
        add(
                new UIButton(
                                Component.translatable(
                                        confirmRemove ? "pwp_core.friend.confirm" : "pwp_core.friend.remove"),
                                () -> confirm(
                                        "remove" + f.uuid(),
                                        () -> send(new FriendData.Touch(f.uuid(), "remove"), "remove " + f.name())))
                        .style(UIButton.Style.DARK)
                        .icon(rowIcons ? UIIcon.CLOSE : null),
                a[2]);
        boolean confirmBlock = confirming("block" + f.uuid());
        add(
                new UIButton(
                                Component.translatable(
                                        confirmBlock ? "pwp_core.friend.confirm" : "pwp_core.friend.block"),
                                () -> confirm(
                                        "block" + f.uuid(),
                                        () -> send(new FriendData.Block(f.uuid()), "block " + f.name())))
                        .style(UIButton.Style.DANGER),
                a[3]);
    }

    private void friendRow(
            GuiGraphics g, ClientFriends.Friend f, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (sel || hover) g.fill(x, y, x + w, y + h, sel ? Styles.Control.BG_SELECTED : Styles.Control.BG_HOVER);
        int dy = y + (h - 4) / 2;
        g.fill(x + 4, dy, x + 8, dy + 4, statusColor(f.status()));
        int cy = y + (h - font.lineHeight) / 2 + 1;
        Component right = Component.translatable(
                "pwp_core.friend.status_short." + f.status().toLowerCase(Locale.ROOT));
        int rw = font.width(right);
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, Component.literal(f.name()), w - 14 - rw - Spacing.SM),
                x + 12,
                cy,
                f.online() ? PWPTheme.Text.BODY : PWPTheme.Text.MUTED,
                false);
        UIDraw.text(g, font, right, x + w - rw - 4, cy, PWPTheme.Text.MUTED, false);
    }

    private static int statusColor(String status) {
        return switch (status) {
            case "MATCH" -> Colors.ACCENT;
            case "LOBBY" -> Colors.SUCCESS_LIGHT;
            default -> 0xFF5A5F66;
        };
    }

    private void addTyped() {
        String n = nick.value().trim();
        if (n.isEmpty()) {
            nick.focus();
            return;
        }
        send(new FriendData.Request(n), "request " + n);
        nick.value("");
    }

    private void sendDm() {
        String t = dmField.value().trim();
        if (t.isEmpty() || selected.isEmpty()) return;
        ClientFriends.Friend f = null;
        for (ClientFriends.Friend x : st().friends()) if (x.uuid().equals(selected)) f = x;
        if (f == null) return;
        send(new FriendData.Dm(f.uuid(), f.name(), t), "dm " + f.name());
        dmField.value("");
        chatTicks = CHAT_POLL_TICKS - 20; // своё сообщение подтянется через секунду
    }

    // ───────────────────────────── заявки ─────────────────────────────

    private void buildRequests(Rect r, ClientFriends.State s, int bh) {
        List<Req> rows = new ArrayList<>();
        for (ClientFriends.Person p : s.incoming()) rows.add(new Req(p, true));
        for (ClientFriends.Person p : s.outgoing()) rows.add(new Req(p, false));
        Rect listR = Rect.of(r.x(), r.y(), r.w(), Math.max(ROW_H, r.h() - bh - Spacing.XS));
        UIScrollList<Req> list = new UIScrollList<>(listR.x(), listR.y(), listR.w(), listR.h(), ROW_H, this::reqRow);
        list.setItems(rows);
        Req sel = null;
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).who().uuid().equals(selectedReq)) {
                list.select(i);
                sel = rows.get(i);
            }
        }
        list.onSelect(q -> {
            selectedReq = q.who().uuid();
            rebuildWidgets();
        });
        layer.add(list);
        if (rows.isEmpty()) {
            captionRect = listR;
            caption = Component.translatable("pwp_core.friend.requests_empty");
        }
        Req target = sel;
        Rect[] a = Flow.row(
                Rect.of(r.x(), listR.bottom() + Spacing.XS, r.w(), bh),
                Spacing.XS,
                Flow.Justify.START,
                Flow.flex(1),
                Flow.flex(1));
        UIButton accept = add(
                new UIButton(Component.translatable("pwp_core.friend.accept"), () -> {
                            if (target != null)
                                send(
                                        new FriendData.Answer(target.who().uuid(), true),
                                        "accept " + target.who().name());
                        })
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK),
                a[0]);
        accept.setEnabled(target != null && target.incoming());
        UIButton no = add(
                new UIButton(
                                Component.translatable(
                                        target != null && !target.incoming()
                                                ? "pwp_core.friend.withdraw"
                                                : "pwp_core.friend.decline"),
                                () -> {
                                    if (target == null) return;
                                    if (target.incoming())
                                        send(new FriendData.Answer(target.who().uuid(), false), "decline");
                                    else send(new FriendData.Touch(target.who().uuid(), "cancel"), "cancel");
                                })
                        .style(UIButton.Style.DARK)
                        .icon(UIIcon.CLOSE),
                a[1]);
        no.setEnabled(target != null);
    }

    private void reqRow(GuiGraphics g, Req q, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (sel || hover) g.fill(x, y, x + w, y + h, sel ? Styles.Control.BG_SELECTED : Styles.Control.BG_HOVER);
        int cy = y + (h - font.lineHeight) / 2 + 1;
        Component kind = Component.translatable(q.incoming() ? "pwp_core.friend.req.in" : "pwp_core.friend.req.out");
        int kw = font.width(kind);
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, Component.literal(q.who().name()), w - kw - Spacing.SM - 8),
                x + 4,
                cy,
                PWPTheme.Text.BODY,
                false);
        UIDraw.text(g, font, kind, x + w - kw - 4, cy, q.incoming() ? Colors.ACCENT : PWPTheme.Text.MUTED, false);
    }

    // ───────────────────────────── недавние ─────────────────────────────

    private void buildRecent(Rect r, ClientFriends.State s, int bh) {
        Rect listR = Rect.of(r.x(), r.y(), r.w(), Math.max(ROW_H, r.h() - bh - Spacing.XS));
        UIScrollList<ClientFriends.Person> list = new UIScrollList<>(
                listR.x(),
                listR.y(),
                listR.w(),
                listR.h(),
                ROW_H,
                (g, p, x, y, w, h, hov, sel) -> personRow(
                        g,
                        p,
                        x,
                        y,
                        w,
                        h,
                        hov,
                        sel,
                        s.isFriend(p.uuid())
                                ? Component.translatable("pwp_core.friend.recent.friend")
                                : Component.translatable(
                                        p.ally() ? "pwp_core.friend.recent.ally" : "pwp_core.friend.recent.enemy")));
        list.setItems(s.recent());
        ClientFriends.Person sel = null;
        for (int i = 0; i < s.recent().size(); i++) {
            if (s.recent().get(i).uuid().equals(selectedRecent)) {
                list.select(i);
                sel = s.recent().get(i);
            }
        }
        list.onSelect(p -> {
            selectedRecent = p.uuid();
            rebuildWidgets();
        });
        layer.add(list);
        if (s.recent().isEmpty()) {
            captionRect = listR;
            caption = Component.translatable("pwp_core.friend.recent_empty");
        }
        ClientFriends.Person target = sel;
        Rect[] a = Flow.row(
                Rect.of(r.x(), listR.bottom() + Spacing.XS, r.w(), bh),
                Spacing.XS,
                Flow.Justify.START,
                Flow.flex(1),
                Flow.flex(1));
        UIButton addB = add(
                new UIButton(Component.translatable("pwp_core.friend.add"), () -> {
                            if (target != null) send(new FriendData.Request(target.name()), "request " + target.name());
                        })
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.PROFILE),
                a[0]);
        addB.setEnabled(target != null && !s.isFriend(target.uuid()));
        UIButton block = add(
                new UIButton(Component.translatable("pwp_core.friend.block"), () -> {
                            if (target != null) send(new FriendData.Block(target.uuid()), "block " + target.name());
                        })
                        .style(UIButton.Style.DANGER),
                a[1]);
        block.setEnabled(target != null);
    }

    private void personRow(
            GuiGraphics g,
            ClientFriends.Person p,
            int x,
            int y,
            int w,
            int h,
            boolean hover,
            boolean sel,
            Component right) {
        Font font = Minecraft.getInstance().font;
        if (sel || hover) g.fill(x, y, x + w, y + h, sel ? Styles.Control.BG_SELECTED : Styles.Control.BG_HOVER);
        int cy = y + (h - font.lineHeight) / 2 + 1;
        int rw = right == null ? 0 : font.width(right);
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, Component.literal(p.name()), w - rw - Spacing.SM - 8),
                x + 4,
                cy,
                PWPTheme.Text.BODY,
                false);
        if (right != null) UIDraw.text(g, font, right, x + w - rw - 4, cy, PWPTheme.Text.MUTED, false);
    }

    // ───────────────────────────── блок ─────────────────────────────

    private void buildBlocked(Rect r, ClientFriends.State s, int bh) {
        int bw = Math.max(60, Math.min(Spacing.BUTTON_WIDTH, r.w() / 4));
        Rect[] top = Flow.row(Rect.of(r.x(), r.y(), r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), bw);
        add(blockNick, top[0]);
        add(
                new UIButton(Component.translatable("pwp_core.friend.block"), this::blockTyped)
                        .style(UIButton.Style.DANGER),
                top[1]);
        int y = top[0].bottom() + Spacing.SM;
        Rect listR = Rect.of(r.x(), y, r.w(), Math.max(ROW_H, r.bottom() - y - bh - Spacing.XS));
        UIScrollList<ClientFriends.Person> list = new UIScrollList<>(
                listR.x(),
                listR.y(),
                listR.w(),
                listR.h(),
                ROW_H,
                (g, p, x, yy, w, h, hov, sel) -> personRow(g, p, x, yy, w, h, hov, sel, null));
        list.setItems(s.blocked());
        ClientFriends.Person sel = null;
        for (int i = 0; i < s.blocked().size(); i++) {
            if (s.blocked().get(i).uuid().equals(selectedBlocked)) {
                list.select(i);
                sel = s.blocked().get(i);
            }
        }
        list.onSelect(p -> {
            selectedBlocked = p.uuid();
            rebuildWidgets();
        });
        layer.add(list);
        if (s.blocked().isEmpty()) {
            captionRect = listR;
            caption = Component.translatable("pwp_core.friend.blocked_empty");
        }
        ClientFriends.Person target = sel;
        UIButton unblock = add(
                new UIButton(Component.translatable("pwp_core.friend.unblock"), () -> {
                            if (target != null)
                                send(new FriendData.Touch(target.uuid(), "unblock"), "unblock " + target.name());
                        })
                        .style(UIButton.Style.DARK)
                        .icon(UIIcon.CHECK),
                Rect.of(r.right() - bw, listR.bottom() + Spacing.XS, bw, bh));
        unblock.setEnabled(target != null);
    }

    private void blockTyped() {
        String n = blockNick.value().trim();
        if (n.isEmpty()) {
            blockNick.focus();
            return;
        }
        send(new FriendData.Block(n), "block " + n);
        blockNick.value("");
    }

    // ───────────────────────────── подтверждение ─────────────────────────────

    private boolean confirming(String key) {
        return confirmUntil > net.minecraft.Util.getMillis() && confirmKey.equals(key);
    }

    /** Опасное действие — второй щелчок в течение 3 с. */
    private void confirm(String key, Runnable run) {
        long now = net.minecraft.Util.getMillis();
        if (key.equals(confirmKey) && now < confirmUntil) {
            confirmUntil = 0;
            confirmKey = "";
            run.run();
        } else {
            confirmKey = key;
            confirmUntil = now + CONFIRM_MS;
            status(Component.translatable("pwp_core.friend.confirm_hint"), false);
        }
        rebuildWidgets();
    }

    // ───────────────────────────── рисунок ─────────────────────────────

    @Override
    protected void renderUnder(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Font font = Minecraft.getInstance().font;
        if (head != null && headRect.w() > 0) {
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, Component.literal(head.name()), headRect.w()),
                    headRect.x(),
                    headRect.y(),
                    PWPTheme.Text.HEADING,
                    false);
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, statusLine(head), headRect.w()),
                    headRect.x(),
                    headRect.y() + font.lineHeight + 2,
                    statusColor(head.status()) | 0xFF000000,
                    false);
        }
        if (captionRect.w() > 0) caption(g, font, caption, captionRect, PWPTheme.Text.MUTED);
    }

    /** «В бою: Фаллуджа · Наступление» / «В лобби» / «Не в сети». */
    private static Component statusLine(ClientFriends.Friend f) {
        if (f.inMatch()) {
            String mapKey = "gui.pwpwarfare.map.name." + f.map();
            Component map = I18n.exists(mapKey) ? Component.translatable(mapKey) : Component.literal(f.map());
            String modeKey = "pwp_core.mode." + f.mode();
            Component mode = I18n.exists(modeKey) ? Component.translatable(modeKey) : Component.literal(f.mode());
            return Component.translatable("pwp_core.friend.status.match", map, mode);
        }
        return Component.translatable("pwp_core.friend.status." + f.status().toLowerCase(Locale.ROOT));
    }

    public static void open() {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(new PWPFriendsScreen(mc.screen));
    }
}
