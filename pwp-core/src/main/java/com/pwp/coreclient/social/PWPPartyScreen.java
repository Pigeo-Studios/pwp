package com.pwp.coreclient.social;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.PartyData;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UIScrollList;
import com.pwp.coreclient.ui.UITextField;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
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
 * «Пати» ({@code docs/SOCIAL_PLAN.md} §1.8): слева — моя пати (крупный код, состав со статусом, лидерские действия),
 * справа — позвать (онлайн лобби, ник, вход по коду друга). Приглашение — плашкой сверху. Состояние — {@link
 * ClientParty}, действия — пакеты {@link PartyData}. Тест-стенд: {@code /pwpui open core.party} (без пакетов).
 */
@OnlyIn(Dist.CLIENT)
public class PWPPartyScreen extends SocialScreen {
    private static final Logger LOG = LoggerFactory.getLogger(PWPPartyScreen.class);
    private static final int ROW_H = 16;
    private static final int POLL_TICKS = 100;
    /** Окно подтверждения опасного действия (исключить, распустить) — как в {@code PWPClanScreen}. */
    private static final long CONFIRM_MS = 3000;

    private final UITextField nick = new UITextField(Component.translatable("pwp_core.party.nick_hint"), 16);
    private final UITextField code = new UITextField(Component.translatable("pwp_core.party.code_hint"), 9);
    private String selectedMember;
    private String selectedOnline;
    private ClientParty.State previewState;
    private Rect codeRect = Rect.of(0, 0, 0, 0);
    private Rect leftHead = Rect.of(0, 0, 0, 0);
    private Rect rightHead = Rect.of(0, 0, 0, 0);
    private Rect emptyRect = Rect.of(0, 0, 0, 0);
    private int ticks;
    private String confirmKey = "";
    private long confirmUntil;

    public PWPPartyScreen(Screen parent) {
        this(parent, false);
    }

    private PWPPartyScreen(Screen parent, boolean preview) {
        super(Component.translatable("pwp_core.party.title"), parent, preview);
        nick.onEnter(this::inviteTyped);
        code.onEnter(this::joinTyped);
    }

    /** Превью: {@code leader} — лидер пати из 4; иначе — приглашение без пати. */
    public static PWPPartyScreen preview(boolean leader, boolean longNames) {
        PWPPartyScreen s = new PWPPartyScreen(null, true);
        s.previewState = leader ? ClientParty.fixtureLeader(longNames) : ClientParty.fixtureInvite();
        return s;
    }

    private ClientParty.State st() {
        return previewState != null ? previewState : ClientParty.state();
    }

    @Override
    protected int dataVersion() {
        return previewState != null ? 0 : ClientParty.version();
    }

    @Override
    public void added() {
        super.added();
        if (!preview) ClientParty.request();
    }

    /** Опасное действие — второй щелчок в течение 3 с (кнопка показывает «Ещё раз»), как в {@code PWPClanScreen}. */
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

    private boolean confirming(String key) {
        return key.equals(confirmKey) && net.minecraft.Util.getMillis() < confirmUntil;
    }

    @Override
    public void tick() {
        // окно подтверждения истекло — кнопка снова с обычной подписью
        if (!confirmKey.isEmpty() && net.minecraft.Util.getMillis() >= confirmUntil) {
            confirmKey = "";
            // поле ввода с фокусом не сбивать пересборкой — подпись вернётся при следующей
            if (!UITextField.hasFocus()) rebuildWidgets();
        }
        super.tick();
    }

    @Override
    protected void onTick() {
        // сервер сам шлёт изменения; редкий опрос — подстраховка (онлайн лобби, секунды приглашения)
        if (++ticks >= POLL_TICKS) {
            ticks = 0;
            ClientParty.request();
        }
    }

    private void send(Object packet, String what) {
        if (preview) {
            LOG.info("[PWPUI] party: {} (preview — без пакета)", what);
            return;
        }
        PacketHandler.INSTANCE.sendToServer(packet);
    }

    @Override
    protected void build(Rect r) {
        ClientParty.State s = st();
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        Font font = Minecraft.getInstance().font;
        Rect content = r;
        if (s.hasInvite()) {
            Rect[] v = Flow.column(r, Spacing.SM, Flow.Justify.START, bh + 2 * Spacing.XS, Flow.flex(1));
            buildInvite(v[0], s);
            content = v[1];
        }
        if (!s.lobby() && !preview) {
            emptyRect = content;
            return;
        }
        Rect[] cols = Flow.row(content, Spacing.MD, Flow.Justify.START, Flow.flex(3), Flow.flex(2));
        buildMine(cols[0], s, font, bh);
        buildInviteColumn(cols[1], s, font, bh);
    }

    // ───────────────────────────── приглашение ─────────────────────────────

    private void buildInvite(Rect r, ClientParty.State s) {
        int bw = Math.min(Spacing.BUTTON_WIDTH, r.w() / 4);
        Rect[] row = Flow.row(r.inset(Spacing.XS), Spacing.XS, Flow.Justify.START, Flow.flex(1), bw, bw);
        add(
                new UIButton(Component.translatable("pwp_core.party.accept"), () -> {
                            send(new PartyData.Answer(true), "accept");
                        })
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK),
                row[1]);
        add(
                new UIButton(Component.translatable("pwp_core.party.decline"), () -> {
                            send(new PartyData.Answer(false), "decline");
                        })
                        .style(UIButton.Style.DARK)
                        .icon(UIIcon.CLOSE),
                row[2]);
        inviteRect = r;
        inviteText = row[0];
    }

    private Rect inviteRect = Rect.of(0, 0, 0, 0);
    private Rect inviteText = Rect.of(0, 0, 0, 0);

    // ───────────────────────────── моя пати ─────────────────────────────

    private void buildMine(Rect r, ClientParty.State s, Font font, int bh) {
        int headH = font.lineHeight * 2 + Spacing.SM;
        leftHead = Rect.of(r.x(), r.y(), r.w(), headH);
        if (!s.inParty()) {
            // пусто: призыв к действию — создать или войти по коду
            Rect[] v = Flow.column(
                    Rect.of(r.x(), r.y() + headH, r.w(), r.h() - headH),
                    Spacing.SM,
                    Flow.Justify.START,
                    Flow.flex(1),
                    Spacing.BUTTON_HEIGHT);
            emptyRect = v[0];
            add(
                    new UIButton(
                                    Component.translatable("pwp_core.party.create"),
                                    () -> send(new PartyData.Create(), "create"))
                            .style(UIButton.Style.ACCENT)
                            .icon(UIIcon.PLAY),
                    v[1]);
            codeRect = Rect.of(0, 0, 0, 0);
            return;
        }
        emptyRect = Rect.of(0, 0, 0, 0);
        // крупный код справа в шапке + «Новый код»
        int codeW = font.width("WWWWWW") * 2 + Spacing.SM;
        codeRect = Rect.of(r.right() - codeW, r.y(), codeW, font.lineHeight * 2);
        boolean leader = s.leader();
        int actions = leader ? 2 : 1;
        int listBottom = r.bottom() - actions * (bh + Spacing.XS) - (s.queue() > 0 ? bh + Spacing.XS : 0);
        Rect listR = Rect.of(r.x(), r.y() + headH, r.w(), Math.max(ROW_H, listBottom - r.y() - headH));
        UIScrollList<ClientParty.Member> list =
                new UIScrollList<>(listR.x(), listR.y(), listR.w(), listR.h(), ROW_H, this::memberRow);
        list.setItems(s.members());
        for (int i = 0; i < s.members().size(); i++) {
            if (s.members().get(i).id().equals(selectedMember)) list.select(i);
        }
        list.onSelect(m -> {
            selectedMember = m.id();
            rebuildWidgets();
        });
        layer.add(list);

        int y = listR.bottom() + Spacing.XS;
        if (s.queue() > 0) {
            Rect qr = Rect.of(r.x(), y, r.w(), bh);
            Rect[] q = Flow.row(qr, Spacing.XS, Flow.Justify.START, Flow.flex(1), Spacing.BUTTON_WIDTH);
            queueText = q[0];
            UIButton split = add(
                    new UIButton(
                                    Component.translatable("pwp_core.party.split"),
                                    () -> send(new PartyData.Split(), "split"))
                            .style(UIButton.Style.DARK),
                    q[1]);
            split.setEnabled(leader);
            y += bh + Spacing.XS;
        } else {
            queueText = Rect.of(0, 0, 0, 0);
        }
        ClientParty.Member sel = selected(s);
        boolean other = sel != null && !sel.me();
        if (leader) {
            Rect[] a = Flow.row(
                    Rect.of(r.x(), y, r.w(), bh),
                    Spacing.XS,
                    Flow.Justify.START,
                    Flow.flex(1),
                    Flow.flex(1),
                    Flow.flex(1));
            add(
                            new UIButton(Component.translatable("pwp_core.party.promote"), () -> {
                                        if (sel != null) send(new PartyData.Promote(sel.id()), "promote " + sel.name());
                                    })
                                    .style(UIButton.Style.DARK)
                                    .icon(UIIcon.STAR),
                            a[0])
                    .setEnabled(other);
            String kickKey = sel == null ? "kick" : "kick:" + sel.id();
            add(
                            new UIButton(
                                            Component.translatable(
                                                    confirming(kickKey)
                                                            ? "pwp_core.clan.confirm"
                                                            : "pwp_core.party.kick"),
                                            () -> {
                                                if (sel != null)
                                                    confirm(
                                                            kickKey,
                                                            () -> send(
                                                                    new PartyData.Kick(sel.id()),
                                                                    "kick " + sel.name()));
                                            })
                                    .style(UIButton.Style.DANGER)
                                    .icon(UIIcon.CLOSE),
                            a[1])
                    .setEnabled(other);
            add(
                    new UIButton(
                                    Component.translatable("pwp_core.party.new_code"),
                                    () -> send(new PartyData.NewCode(), "new code"))
                            .style(UIButton.Style.DARK)
                            .icon(UIIcon.REPLAY),
                    a[2]);
            y += bh + Spacing.XS;
        }
        Rect[] b = Flow.row(Rect.of(r.x(), y, r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), Flow.flex(1));
        add(
                new UIButton(Component.translatable("pwp_core.party.leave"), () -> send(new PartyData.Leave(), "leave"))
                        .style(UIButton.Style.DARK)
                        .icon(UIIcon.BACK),
                b[0]);
        if (leader) {
            add(
                    new UIButton(
                                    Component.translatable(
                                            confirming("disband") ? "pwp_core.clan.confirm" : "pwp_core.party.disband"),
                                    () -> confirm("disband", () -> send(new PartyData.Disband(), "disband")))
                            .style(UIButton.Style.DANGER),
                    b[1]);
        }
    }

    private Rect queueText = Rect.of(0, 0, 0, 0);

    private ClientParty.Member selected(ClientParty.State s) {
        for (ClientParty.Member m : s.members()) if (m.id().equals(selectedMember)) return m;
        return null;
    }

    private static int presenceColor(String p) {
        if ("LOBBY".equals(p)) return Colors.SUCCESS_LIGHT;
        if ("MATCH".equals(p)) return Colors.ACCENT;
        return Colors.TEXT_DIM;
    }

    private void memberRow(
            GuiGraphics g, ClientParty.Member m, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (sel || hover) g.fill(x, y, x + w, y + h, sel ? Styles.Control.BG_SELECTED : Styles.Control.BG_HOVER);
        int cy = y + (h - font.lineHeight) / 2 + 1;
        // точка присутствия
        int dot = 4;
        int dy = y + (h - dot) / 2;
        g.fill(x + 4, dy, x + 4 + dot, dy + dot, presenceColor(m.presence()));
        int tx = x + 4 + dot + Spacing.XS;
        Component where = ClientStatus.place(m.presence()); // те же слова статуса, что везде (волна 3Б, M)
        int whereW = font.width(where);
        int nameRoom = w - (tx - x) - whereW - Spacing.SM - (m.leader() ? 10 : 0);
        if (m.leader()) {
            UIDraw.icon(g, UIIcon.STAR, tx, y + (h - 8) / 2, 8, Colors.ACCENT);
            tx += 10;
        }
        int nameColor = m.me() ? PWPTheme.Text.ACCENT : PWPTheme.Text.BODY;
        UIDraw.text(g, font, UIDraw.ellipsize(font, Component.literal(m.name()), nameRoom), tx, cy, nameColor, false);
        UIDraw.text(g, font, where, x + w - whereW - 4, cy, presenceColor(m.presence()), false);
    }

    // ───────────────────────────── позвать ─────────────────────────────

    private void buildInviteColumn(Rect r, ClientParty.State s, Font font, int bh) {
        int headH = font.lineHeight + Spacing.XS;
        rightHead = Rect.of(r.x(), r.y(), r.w(), headH);
        boolean canInvite = !s.inParty() || s.leader();
        int bw = Math.max(50, Math.min(80, r.w() / 3));
        Rect[] v = Flow.column(
                Rect.of(r.x(), r.y() + headH, r.w(), r.h() - headH),
                Spacing.XS,
                Flow.Justify.START,
                Flow.flex(1),
                bh,
                bh,
                bh);
        UIScrollList<ClientParty.Online> list =
                new UIScrollList<>(v[0].x(), v[0].y(), v[0].w(), v[0].h(), ROW_H, this::onlineRow);
        list.setItems(s.online());
        for (int i = 0; i < s.online().size(); i++) {
            if (s.online().get(i).name().equals(selectedOnline)) list.select(i);
        }
        list.onSelect(o -> {
            selectedOnline = o.name();
            nick.value(o.name());
            rebuildWidgets();
        });
        layer.add(list);
        Rect[] n = Flow.row(v[1], Spacing.XS, Flow.Justify.START, Flow.flex(1), bw);
        add(nick, n[0]);
        add(
                        new UIButton(Component.translatable("pwp_core.party.invite"), this::inviteTyped)
                                .style(UIButton.Style.ACCENT)
                                .icon(UIIcon.PROFILE),
                        n[1])
                .setEnabled(canInvite);
        codeHint = v[2];
        Rect[] c = Flow.row(v[3], Spacing.XS, Flow.Justify.START, Flow.flex(1), bw);
        add(code, c[0]);
        add(
                new UIButton(Component.translatable("pwp_core.party.join"), this::joinTyped)
                        .style(UIButton.Style.PRIMARY)
                        .icon(UIIcon.PLAY),
                c[1]);
    }

    private Rect codeHint = Rect.of(0, 0, 0, 0);

    private void onlineRow(
            GuiGraphics g, ClientParty.Online o, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (sel || hover) g.fill(x, y, x + w, y + h, sel ? Styles.Control.BG_SELECTED : Styles.Control.BG_HOVER);
        int cy = y + (h - font.lineHeight) / 2 + 1;
        Component tag = o.inParty() ? Component.translatable("pwp_core.party.in_party") : Component.empty();
        int tagW = font.width(tag);
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, Component.literal(o.name()), w - 8 - tagW - Spacing.XS),
                x + 4,
                cy,
                PWPTheme.Text.BODY,
                false);
        if (tagW > 0) UIDraw.text(g, font, tag, x + w - tagW - 4, cy, PWPTheme.Text.MUTED, false);
    }

    private void inviteTyped() {
        String n = nick.value().trim();
        if (n.isEmpty()) {
            nick.focus();
            return;
        }
        send(new PartyData.Invite(n), "invite " + n);
        nick.value("");
        selectedOnline = null;
        status(Component.translatable("pwp_core.party.ok.invited", n), true);
    }

    private void joinTyped() {
        String c = code.value().trim();
        if (com.pwp.api.social.PartyBook.normalizeCode(c) == null) {
            status(Component.translatable("pwp_core.party.deny.bad_code"), false);
            code.focus();
            return;
        }
        send(new PartyData.JoinCode(c), "join " + c);
        code.value("");
    }

    // ───────────────────────────── рисунок ─────────────────────────────

    @Override
    protected void renderUnder(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        ClientParty.State s = st();
        Font font = Minecraft.getInstance().font;
        if (!s.lobby() && !preview) {
            UIDraw.emptyState(
                    g,
                    font,
                    emptyRect,
                    UIIcon.PROFILE,
                    Component.translatable("pwp_core.party.only_lobby"),
                    Component.translatable("pwp_core.party.only_lobby_how"),
                    1F);
            return;
        }
        if (s.hasInvite()) {
            UIDraw.box(
                    g,
                    inviteRect.x(),
                    inviteRect.y(),
                    inviteRect.w(),
                    inviteRect.h(),
                    0,
                    Colors.ACCENT_GLOW,
                    Colors.ACCENT_DIM);
            Component t = Component.translatable(
                    "pwp_core.party.invite_line",
                    s.inviteFrom(),
                    s.inviteSize(),
                    s.max(),
                    ClientParty.inviteSecondsLeft());
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, t, inviteText.w() - Spacing.XS),
                    inviteText.x() + Spacing.XS,
                    inviteText.y() + (inviteText.h() - font.lineHeight) / 2 + 1,
                    PWPTheme.Text.HEADING,
                    false);
        }
        // шапка «Моя пати N/9»
        Component head = s.inParty()
                ? Component.translatable("pwp_core.party.mine", s.members().size(), s.max())
                : Component.translatable("pwp_core.party.none");
        UIDraw.text(g, font, head, leftHead.x(), leftHead.y(), PWPTheme.Text.HEADING, false);
        if (s.inParty()) {
            UIDraw.text(
                    g,
                    font,
                    Component.translatable("pwp_core.party.code_label"),
                    leftHead.x(),
                    leftHead.y() + font.lineHeight + 2,
                    PWPTheme.Text.MUTED,
                    false);
            // одна запоминающаяся деталь: крупный код, его диктуют другу
            g.pose().pushPose();
            g.pose().translate(codeRect.x(), codeRect.y(), 0);
            g.pose().scale(2F, 2F, 1F);
            g.drawString(font, s.code(), 0, 0, Colors.ACCENT, true);
            g.pose().popPose();
        } else {
            caption(g, font, Component.translatable("pwp_core.party.empty_hint"), emptyRect, PWPTheme.Text.MUTED);
        }
        if (queueText.w() > 0) {
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, Component.translatable("pwp_core.party.queue", s.queue()), queueText.w()),
                    queueText.x(),
                    queueText.y() + (queueText.h() - font.lineHeight) / 2 + 1,
                    PWPTheme.Text.ACCENT,
                    false);
        }
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, Component.translatable("pwp_core.party.invite_head"), rightHead.w()),
                rightHead.x(),
                rightHead.y(),
                PWPTheme.Text.HEADING,
                false);
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, Component.translatable("pwp_core.party.code_join_head"), codeHint.w()),
                codeHint.x(),
                codeHint.y() + (codeHint.h() - font.lineHeight) / 2 + 1,
                PWPTheme.Text.MUTED,
                false);
        if (s.online().isEmpty()) {
            Rect listArea = Rect.of(rightHead.x(), rightHead.bottom() + Spacing.XS, rightHead.w(), 30);
            caption(g, font, Component.translatable("pwp_core.party.nobody_online"), listArea, PWPTheme.Text.MUTED);
        }
    }

    /** Для «Главной»: открыть экран поверх лобби. */
    public static void open() {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(new PWPPartyScreen(mc.screen));
    }
}
