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
import com.pwp.coreclient.ui.UISegmented;
import com.pwp.coreclient.ui.UITabs;
import com.pwp.coreclient.ui.UITextField;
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
 * «Клан» ({@code docs/SOCIAL_PLAN.md} §2.7, роли — {@code docs/CLAN_ROLES_PLAN.md}). В клане: шапка с крупным тегом,
 * плашка объявления (или заморозки/мута), вкладки «Состав», «Чат», «Прогресс», «Вызовы», «Заявки» и «Журнал»
 * (офицер+), «Настройки» (офицер+: объявление; заместитель+: описание, набор, цвет; глава: имя, роспуск), «Кланы».
 * Без клана: приглашения плашкой, «Зачем клан» (справка {@link SocialHelp}), «Кланы» (поиск, заявка с «о себе») и
 * «Создать»; в клане справка — кнопка «Справка» в шапке (вкладок и так до восьми). Что можно с бойцом — только
 * {@code ClanPermissions.menuFor} (та же таблица, что в core); недоступное — серым с причиной в подсказке. Права
 * проверяет core. Превью: {@code /pwpui open core.clan}.
 */
@OnlyIn(Dist.CLIENT)
public class PWPClanScreen extends SocialScreen {
    private static final Logger LOG = LoggerFactory.getLogger(PWPClanScreen.class);
    private static final int ROW_H = 16;
    private static final int CHAT_POLL_TICKS = 60;
    private static final long CONFIRM_MS = 3000;

    private enum Tab {
        ABOUT,
        MEMBERS,
        CHAT,
        PROGRESS,
        CHALLENGES,
        REQUESTS,
        JOURNAL,
        SETTINGS,
        LOOK,
        CLANS,
        CREATE
    }

    /**
     * Разделы страницы клана (верхняя полоса). Прежние вкладки {@link Tab} — подразделы внутри раздела
     * ({@code UISegmented}, 2–5 вариантов), а не вторая полоса вкладок.
     */
    private enum Section {
        OVERVIEW,
        MEMBERS,
        CHAT,
        COMPETE,
        MANAGE,
        ABOUT,
        FIND,
        CREATE
    }

    /** «В сети N: ники» для баннера; null — статусов нет (старый core). */
    private static Component onlineLine(ClientClan.Clan c) {
        boolean known = false;
        int n = 0;
        StringBuilder names = new StringBuilder();
        for (ClientClan.Member m : c.members()) {
            if (!m.known()) continue;
            known = true;
            if ("OFFLINE".equals(m.status())) continue;
            if (n++ > 0) names.append(", ");
            names.append(m.name());
        }
        if (!known) return null;
        return n == 0
                ? Component.translatable("pwp_core.clan.online_none")
                : Component.translatable("pwp_core.clan.online_line", n, names.toString());
    }

    private static Section sectionOf(Tab t, boolean inClan) {
        return switch (t) {
            case PROGRESS -> Section.OVERVIEW;
            case MEMBERS -> Section.MEMBERS;
            case CHAT -> Section.CHAT;
            case CHALLENGES -> Section.COMPETE;
            case REQUESTS, SETTINGS, LOOK, JOURNAL -> Section.MANAGE;
            case ABOUT -> Section.ABOUT;
            case CLANS -> inClan ? Section.COMPETE : Section.FIND;
            case CREATE -> Section.CREATE;
        };
    }

    private final UITextField nick = new UITextField(Component.translatable("pwp_core.clan.nick_hint"), 16);
    private final UITextField chatField = new UITextField(Component.translatable("pwp_core.clan.chat_hint"), 200);
    private final UITextField search = new UITextField(Component.translatable("pwp_core.clan.search_hint"), 24);
    private final UITextField tagField = new UITextField(Component.translatable("pwp_core.clan.tag_hint"), 5);
    private final UITextField nameField = new UITextField(Component.translatable("pwp_core.clan.name_hint"), 24);
    private final UITextField descField = new UITextField(Component.translatable("pwp_core.clan.desc_hint"), 200);
    private final UITextField rivalField = new UITextField(Component.translatable("pwp_core.clan.rival_hint"), 5);
    private final UITextField motdField = new UITextField(
            Component.translatable("pwp_core.clan.set.motd_hint"), com.pwp.api.social.ClanRules.MOTD_MAX);
    private final UITextField noteField = new UITextField(
            Component.translatable("pwp_core.clan.apply_note_hint"), com.pwp.api.social.ClanRules.JOIN_MESSAGE_MAX);
    private com.pwp.api.social.ClanJoinPolicy.Policy policyDraft = com.pwp.api.social.ClanJoinPolicy.Policy.REQUEST;
    private int minLevelDraft = 1;
    /** Выбор срока мута для выбранного бойца (ряд кнопок вместо меню). */
    private boolean mutePicking;

    private boolean journalRequested;
    private List<ClientClan.JournalLine> previewJournal;
    /** Плашка под шапкой: объявление, заморозка или мой мут. */
    private Rect bannerRect = Rect.of(0, 0, 0, 0);

    private Component banner = Component.empty();
    private boolean bannerAlarm;
    private Rect policyLabelRect = Rect.of(0, 0, 0, 0);
    private int challengeSize = 5;
    private long selectedChallenge;
    /** «Прогресс»: полоса уровня, строка открытого, задания (рисуются в renderUnder). */
    private Rect levelRect = Rect.of(0, 0, 0, 0);

    private Rect questsRect = Rect.of(0, 0, 0, 0);
    /** Высота строки варианта контракта (с кнопкой «Взять» — выше). */
    private int contractRowH = ROW_H;

    private Rect colorsRect = Rect.of(0, 0, 0, 0);
    private final UIChat chatView = new UIChat();

    private Tab tab;
    private String selectedMember;
    private long selectedRequest;
    private String selectedClan;
    private boolean draftLoaded;
    private long confirmUntil;
    private int ticks;
    private boolean listRequested;
    /** «Найти клан»: показывать только кланы с открытым набором. */
    private boolean onlyRecruiting;

    private ClientClan.State previewState;
    private List<ClientClan.ClanRow> previewList;

    private Rect headRect = Rect.of(0, 0, 0, 0);
    /** Правый край текста шапки (левее кнопки «Справка»). */
    private int headTextRight;

    private Rect inviteRect = Rect.of(0, 0, 0, 0);
    private Rect inviteText = Rect.of(0, 0, 0, 0);
    private Rect captionRect = Rect.of(0, 0, 0, 0);
    private Component caption = Component.empty();
    private Rect caption2Rect = Rect.of(0, 0, 0, 0);
    private Component caption2 = Component.empty();
    /** Справка: без клана — вкладка «Зачем клан», в клане — кнопка «Справка» в шапке (вкладок и так до восьми). */
    private Rect helpRect = Rect.of(0, 0, 0, 0);

    private List<SocialHelp.Item> help = List.of();
    private int helpScroll;
    private boolean helpOpen;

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
        s.previewJournal = ClientClan.fixtureJournal();
        if (tab != null) s.tab = Tab.valueOf(tab);
        return s;
    }

    /** Превью открытой «Справки» в клане. */
    public static PWPClanScreen previewHelp() {
        PWPClanScreen s = preview(true, false, null);
        s.helpOpen = true;
        return s;
    }

    /** Превью другой роли (меню бойца урезано, «Настройки» — по роли) или замороженного клана. */
    public static PWPClanScreen previewAs(String role, boolean frozen, String tab) {
        PWPClanScreen s = preview(true, false, tab);
        s.previewState = ClientClan.fixtureAs(role, frozen);
        return s;
    }

    private List<ClientClan.JournalLine> journal() {
        return previewJournal != null ? previewJournal : ClientClan.journal();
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
        if (tab == Tab.JOURNAL && !journalRequested) {
            journalRequested = true;
            if (!preview) ClientClan.requestJournal();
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
            out.add(Tab.PROGRESS);
            out.add(Tab.MEMBERS);
            out.add(Tab.CHAT);
            out.add(Tab.CHALLENGES);
            out.add(Tab.CLANS);
            if (s.clan().officer()) out.add(Tab.REQUESTS);
            if (s.clan().can(com.pwp.api.social.ClanRules.Action.SET_MOTD)) out.add(Tab.SETTINGS);
            if (s.clan().can(com.pwp.api.social.ClanRules.Action.SET_COLOR)) out.add(Tab.LOOK);
            if (s.clan().can(com.pwp.api.social.ClanRules.Action.VIEW_JOURNAL)) out.add(Tab.JOURNAL);
        } else {
            out.add(Tab.ABOUT);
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

    private Component sectionLabel(Section sec, ClientClan.State s) {
        if (sec == Section.MANAGE && s.clan() != null && !s.clan().requests().isEmpty())
            return Component.translatable(
                    "pwp_core.clan.section.manage_n", s.clan().requests().size());
        return Component.translatable("pwp_core.clan.section." + sec.name().toLowerCase(java.util.Locale.ROOT));
    }

    private void resetTabState() {
        helpOpen = false;
        helpScroll = 0;
        ticks = CHAT_POLL_TICKS;
        listRequested = false;
        journalRequested = false;
        mutePicking = false;
        styleDraft = null;
        emblemDraft = null;
    }

    @Override
    protected void build(Rect r) {
        ClientClan.State s = st();
        Font font = Minecraft.getInstance().font;
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        captionRect = Rect.of(0, 0, 0, 0);
        helpRect = Rect.of(0, 0, 0, 0);
        caption2Rect = Rect.of(0, 0, 0, 0);
        inviteRect = Rect.of(0, 0, 0, 0);
        headRect = Rect.of(0, 0, 0, 0);
        bannerRect = Rect.of(0, 0, 0, 0);
        policyLabelRect = Rect.of(0, 0, 0, 0);
        levelRect = Rect.of(0, 0, 0, 0);
        questsRect = Rect.of(0, 0, 0, 0);
        colorsRect = Rect.of(0, 0, 0, 0);
        lookPreview = Rect.of(0, 0, 0, 0);
        lookLabels.clear();
        if (!s.loaded() && !preview) {
            captionRect = r;
            caption = Component.translatable(s.error() ? "pwp_core.clan.offline" : "pwp_core.clan.loading");
            return;
        }
        List<Tab> tabs = tabs(s);
        if (tab == null || !tabs.contains(tab)) tab = tabs.get(0);
        Rect body = r;
        if (s.clan() != null) {
            // низкая панель (GUI 3–4): баннер в две строки, иначе содержимому раздела не хватает высоты
            int headH = (font.lineHeight + 2) * (r.h() < 200 ? 2 : 3) + 2 * Spacing.XS;
            int helpW = Math.max(60, Math.min(Spacing.BUTTON_WIDTH, r.w() / 5));
            add(
                    new UIButton(Component.translatable("pwp_core.clan.help.button"), () -> {
                                helpOpen = !helpOpen;
                                helpScroll = 0;
                                rebuildWidgets();
                            })
                            .style(helpOpen ? UIButton.Style.ACCENT : UIButton.Style.DARK)
                            .icon(UIIcon.INFO),
                    Rect.of(r.right() - helpW - Spacing.XS, r.y() + Spacing.XS, helpW, bh));
            headRect = Rect.of(r.x(), r.y(), r.w(), headH);
            headTextRight = r.right() - helpW - 2 * Spacing.XS;
            body = Rect.of(r.x(), r.y() + headH + Spacing.XS, r.w(), r.h() - headH - Spacing.XS);
            if (!draftLoaded) {
                descField.value(s.clan().description());
                motdField.value(s.clan().manage().motd());
                policyDraft = s.clan().manage().policy();
                minLevelDraft = Math.max(1, s.clan().manage().minJoinLevel());
                draftLoaded = true;
            }
            // объявление клана — часть «Обзора»; заморозка и мой мут видны в любом разделе
            if (buildBanner(s.clan()) && (bannerAlarm || tab == Tab.PROGRESS)) {
                bannerRect = Rect.of(body.x(), body.y(), body.w(), font.lineHeight + 2 * Spacing.XS);
                body = Rect.of(
                        body.x(), bannerRect.bottom() + Spacing.XS, body.w(), body.h() - bannerRect.h() - Spacing.XS);
            }
        } else if (!s.invites().isEmpty()) {
            Rect[] v = Flow.column(r, Spacing.SM, Flow.Justify.START, bh + 2 * Spacing.XS, Flow.flex(1));
            buildInvite(v[0], s.invites());
            body = v[1];
        }
        boolean inClan = s.clan() != null;
        List<Section> secs = new ArrayList<>();
        for (Tab t : tabs) if (!secs.contains(sectionOf(t, inClan))) secs.add(sectionOf(t, inClan));
        Section cur = sectionOf(tab, inClan);
        List<Component> labels = new ArrayList<>();
        // вкладки равной ширины: «Управление (2)» рядом с колонкой разделов резалось — тогда короче, «Заявки: 2»
        int tabText = body.w() / Math.max(1, secs.size()) - 2 * Spacing.XS;
        for (Section sec : secs) {
            Component label = sectionLabel(sec, s);
            if (sec == Section.MANAGE && font.width(label) > tabText && s.clan() != null)
                label = Component.translatable(
                        "pwp_core.clan.section.manage_short",
                        s.clan().requests().size());
            labels.add(label);
        }
        UITabs tabsW = new UITabs(body.x(), body.y(), body.w(), labels, i -> {
            Section pick = secs.get(i);
            for (Tab t : tabs) {
                if (sectionOf(t, inClan) == pick) {
                    tab = t;
                    break;
                }
            }
            resetTabState();
            rebuildWidgets();
        });
        tabsW.select(secs.indexOf(cur), false);
        layer.add(tabsW);
        int th = Spacing.BUTTON_TAB_HEIGHT + Spacing.SM;
        Rect content = Rect.of(body.x(), body.y() + th, body.w(), body.h() - th);
        List<Tab> subs = new ArrayList<>();
        for (Tab t : tabs) if (sectionOf(t, inClan) == cur) subs.add(t);
        if (subs.size() > 1 && !helpOpen) {
            List<Component> subLabels = new ArrayList<>();
            for (Tab t : subs) subLabels.add(tabLabel(t, s));
            UISegmented seg = new UISegmented(subLabels, () -> subs.indexOf(tab), i -> {
                tab = subs.get(i);
                resetTabState();
                rebuildWidgets();
            });
            add(seg, Rect.of(content.x(), content.y(), Math.min(content.w(), seg.preferredWidth()), bh));
            content = Rect.of(content.x(), content.y() + bh + Spacing.SM, content.w(), content.h() - bh - Spacing.SM);
        }
        if (helpOpen && s.clan() != null) {
            helpRect = content;
            help = memberHelp(s.clan());
            return;
        }
        switch (tab) {
            case ABOUT -> buildAbout(content, bh);
            case MEMBERS -> buildMembers(content, s.clan(), bh);
            case CHAT -> buildChat(content, s, bh);
            case PROGRESS -> buildProgress(content, s.clan(), bh);
            case CHALLENGES -> buildChallenges(content, s.clan(), bh);
            case REQUESTS -> buildRequests(content, s.clan(), bh);
            case JOURNAL -> buildJournal(content);
            case SETTINGS -> buildSettings(content, s.clan(), font, bh);
            case LOOK -> buildLook(content, s.clan(), bh);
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

    /** Плашка: заморозка модерацией (красная), мой мут, иначе объявление клана. false — плашки нет. */
    private boolean buildBanner(ClientClan.Clan c) {
        ClientClan.Manage m = c.manage();
        long now = System.currentTimeMillis();
        bannerAlarm = true;
        if (m.frozen()) {
            banner = Component.translatable("pwp_core.clan.frozen_banner", m.frozenReason());
            return true;
        }
        if (m.mutedUntil() > now) {
            banner = Component.translatable("pwp_core.clan.muted_banner", (m.mutedUntil() - now + 59_999L) / 60_000L);
            return true;
        }
        bannerAlarm = false;
        if (m.motd().isBlank()) return false;
        banner = Component.translatable("pwp_core.clan.chat.motd", c.tag(), m.motd(), m.motdBy());
        return true;
    }

    private void buildMembers(Rect r, ClientClan.Clan c, int bh) {
        boolean inviter = c.can(com.pwp.api.social.ClanRules.Action.INVITE);
        boolean actions = c.officer();
        // низкое широкое окно: приглашение, счётчик и «Выйти» — одним рядом, список получает строку
        boolean merge = inviter && r.h() < 150 && r.w() >= 400;
        int rows = 1 + (inviter && !merge ? 1 : 0) + (actions ? 1 : 0);
        Rect listR = Rect.of(r.x(), r.y(), r.w(), Math.max(ROW_H, r.h() - rows * (bh + Spacing.XS)));
        UIScrollList<ClientClan.Member> list =
                new UIScrollList<>(listR.x(), listR.y(), listR.w(), listR.h(), ROW_H, this::memberRow);
        list.setItems(c.members());
        for (int i = 0; i < c.members().size(); i++) {
            if (c.members().get(i).uuid().equals(selectedMember)) list.select(i);
        }
        list.onSelect(m -> {
            selectedMember = m.uuid();
            mutePicking = false;
            rebuildWidgets();
        });
        layer.add(list);
        ClientClan.Member sel = null;
        for (ClientClan.Member m : c.members()) if (m.uuid().equals(selectedMember)) sel = m;
        int y = listR.bottom() + Spacing.XS;
        if (actions) {
            buildMemberActions(Rect.of(r.x(), y, r.w(), bh), c, sel);
            y += bh + Spacing.XS;
        }
        Rect last = Rect.of(r.x(), y, r.w(), bh);
        if (inviter) {
            int bw = Math.max(60, Math.min(Spacing.BUTTON_WIDTH, r.w() / 4));
            Rect inv = last;
            if (merge) {
                int iw = r.w() / 2 - Spacing.SM;
                inv = Rect.of(r.x(), y, iw, bh);
                last = Rect.of(r.x() + iw + Spacing.SM, y, r.w() - iw - Spacing.SM, bh);
                bw = Math.max(60, Math.min(bw, iw / 3));
            }
            Rect[] n = Flow.row(inv, Spacing.XS, Flow.Justify.START, Flow.flex(1), bw);
            add(nick, n[0]);
            add(
                    new UIButton(Component.translatable("pwp_core.clan.invite"), this::inviteTyped)
                            .style(UIButton.Style.ACCENT)
                            .icon(UIIcon.PROFILE),
                    n[1]);
            if (!merge) {
                y += bh + Spacing.XS;
                last = Rect.of(r.x(), y, r.w(), bh);
            }
        }
        int lw = Math.min(Spacing.BUTTON_WIDTH, last.w() / 3 + (merge ? last.w() / 6 : 0));
        Rect[] b = Flow.row(last, Spacing.XS, Flow.Justify.START, Flow.flex(1), lw);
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

    /**
     * Ряд действий над выбранным бойцом — пункты {@code ClanPermissions.menuFor}: недоступные серым, причина — в
     * подсказке. «Закрыть чат» сначала спрашивает срок (ряд кнопок из {@code ClanRules.muteMinutes()}).
     */
    private void buildMemberActions(Rect r, ClientClan.Clan c, ClientClan.Member sel) {
        if (sel != null && mutePicking) {
            int[] mins = com.pwp.api.social.ClanRules.muteMinutes();
            Rect[] a = Flow.row(r, Spacing.XS, Flow.Justify.START, flex(mins.length + 1));
            for (int i = 0; i < mins.length; i++) {
                int m = mins[i];
                add(
                        new UIButton(Component.translatable("pwp_core.clan.member.mute_for", m), () -> {
                                    mutePicking = false;
                                    send(new ClanData.Mute(sel.uuid(), m), "mute " + sel.name() + " " + m);
                                })
                                .style(UIButton.Style.DARK)
                                .icon(UIIcon.CHAT),
                        a[i]);
            }
            add(
                    new UIButton(Component.translatable("pwp_core.clan.cancel"), () -> {
                                mutePicking = false;
                                rebuildWidgets();
                            })
                            .style(UIButton.Style.DARK)
                            .icon(UIIcon.CLOSE),
                    a[mins.length]);
            return;
        }
        List<com.pwp.api.social.ClanPermissions.MenuItem> items =
                sel == null ? List.of() : c.menuFor(sel, myUuid(), System.currentTimeMillis());
        if (items.isEmpty()) {
            // никого не выбрали (или себя) — подсказка вместо пустых кнопок
            captionRect = r;
            caption = Component.translatable(sel == null ? "pwp_core.clan.member.pick" : "pwp_core.clan.member.self");
            return;
        }
        Rect[] a = Flow.row(r, Spacing.XS, Flow.Justify.START, flex(items.size()));
        for (int i = 0; i < items.size(); i++) memberButton(a[i], items.get(i), sel);
    }

    private static int[] flex(int n) {
        int[] out = new int[n];
        for (int i = 0; i < n; i++) out[i] = Flow.flex(1);
        return out;
    }

    /** Подпись пункта меню бойца: повышение/понижение — с учётом новой роли. */
    static String menuKey(com.pwp.api.social.ClanPermissions.MenuItem it) {
        com.pwp.api.social.ClanRules.Role to = it.newRole();
        return switch (it.action()) {
            case PROMOTE -> to == com.pwp.api.social.ClanRules.Role.DEPUTY ? "promote_deputy" : "promote";
            case DEMOTE -> to == com.pwp.api.social.ClanRules.Role.OFFICER ? "demote_officer" : "demote";
            case MUTE -> "mute";
            case UNMUTE -> "unmute";
            case KICK -> "kick";
            default -> "transfer";
        };
    }

    private void memberButton(Rect r, com.pwp.api.social.ClanPermissions.MenuItem it, ClientClan.Member target) {
        String key = menuKey(it);
        String wire = it.action().name().toLowerCase(java.util.Locale.ROOT);
        UIIcon icon =
                switch (it.action()) {
                    case PROMOTE -> UIIcon.STAR;
                    case DEMOTE -> UIIcon.BACK;
                    case MUTE, UNMUTE -> UIIcon.CHAT;
                    case KICK -> UIIcon.CLOSE;
                    default -> UIIcon.SHIELD;
                };
        UIButton b = add(
                new UIButton(Component.translatable("pwp_core.clan.member." + key), () -> {
                            switch (it.action()) {
                                case MUTE -> {
                                    mutePicking = true;
                                    rebuildWidgets();
                                }
                                case KICK, TRANSFER -> confirm(
                                        key + target.uuid(),
                                        () -> send(
                                                new ClanData.Member(target.uuid(), wire), key + " " + target.name()));
                                default -> send(new ClanData.Member(target.uuid(), wire), key + " " + target.name());
                            }
                        })
                        .style(
                                it.action() == com.pwp.api.social.ClanRules.Action.KICK
                                        ? UIButton.Style.DANGER
                                        : UIButton.Style.DARK)
                        .icon(icon),
                r);
        b.setEnabled(it.enabled());
        if (!it.enabled() && it.reasonCode() != null)
            b.tooltip(UITooltip.Content.of(Component.translatable("pwp_core.clan.deny." + it.reasonCode())));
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

    private static String myUuid() {
        var p = Minecraft.getInstance().player;
        return p == null ? ClientClan.FIXTURE_ME : p.getStringUUID();
    }

    private static String myName() {
        var p = Minecraft.getInstance().player;
        return p == null ? "PIGEO" : p.getGameProfile().getName();
    }

    private static int roleColor(String role) {
        if ("LEADER".equals(role) || "DEPUTY".equals(role)) return Colors.ACCENT;
        if ("OFFICER".equals(role)) return Colors.SUCCESS_LIGHT;
        return PWPTheme.Text.MUTED;
    }

    private void memberRow(GuiGraphics g, ClientClan.Member m, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (sel || hover) g.fill(x, y, x + w, y + h, sel ? Styles.Control.BG_SELECTED : Styles.Control.BG_HOVER);
        int cy = y + (h - font.lineHeight) / 2 + 1;
        Component role = Component.translatable("pwp_core.clan.role." + m.role().toLowerCase(java.util.Locale.ROOT));
        if (m.recruit())
            role = Component.translatable("pwp_core.clan.role.recruit")
                    .append(" · ")
                    .append(role);
        boolean muted = m.muted(System.currentTimeMillis());
        int rw = font.width(role) + (muted ? 12 : 0);
        int tx = x + 4;
        if ("LEADER".equals(m.role())) {
            UIDraw.icon(g, UIIcon.STAR, tx, y + (h - 8) / 2, 8, Colors.ACCENT);
        } else if ("DEPUTY".equals(m.role())) {
            UIDraw.icon(g, UIIcon.SHIELD, tx, y + (h - 8) / 2, 8, Colors.ACCENT);
        } else if ("OFFICER".equals(m.role())) {
            UIDraw.icon(g, UIIcon.SHIELD, tx, y + (h - 8) / 2, 8, Colors.SUCCESS_LIGHT);
        }
        // закрытый чат клана — красный значок перед ролью
        if (muted) UIDraw.icon(g, UIIcon.CHAT, x + w - rw - 4, y + (h - 8) / 2, 8, Colors.DANGER);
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
        UIDraw.text(g, font, role, x + w - font.width(role) - 4, cy, roleColor(m.role()), false);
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
        ClientClan.Contract ct = pr.contract();
        int lh = font.lineHeight + Spacing.XS;
        levelRect = Rect.of(r.x(), r.y(), r.w(), lh * 3 + 6);
        int y = levelRect.bottom() + Spacing.SM;
        // контракт недели: шапка, три варианта, подсказка; офицеру до выбора — «Взять» у каждого варианта
        boolean pick = ct.enabled() && ct.chosen().isEmpty() && c.officer();
        contractRowH = pick ? Math.max(lh, bh + 2) : lh + 4;
        int qh = ct.enabled() ? lh + ct.options().size() * contractRowH + lh : lh;
        questsRect = Rect.of(r.x(), y, r.w(), qh);
        if (pick) {
            int bw = Math.max(50, Math.min(Spacing.BUTTON_WIDTH * 2 / 3, r.w() / 6));
            int ry = y + lh;
            for (ClientClan.ContractOption o : ct.options()) {
                String kind = o.id();
                add(
                        new UIButton(
                                        Component.translatable("pwp_core.clan.contract.choose"),
                                        () -> send(
                                                new com.pwp.coreclient.network.data.ClanData.Contract(kind),
                                                "contract " + kind))
                                .style(UIButton.Style.ACCENT),
                        Rect.of(r.right() - bw, ry + (contractRowH - bh) / 2, bw, bh));
                ry += contractRowH;
            }
        }
        y = questsRect.bottom() + Spacing.SM;
        // низкое окно: ленте нет места — не рисуем её за панелью (события клана видны в «Чате»)
        if (r.bottom() - y - lh < ROW_H) return;
        Rect feedR = Rect.of(r.x(), y + lh, r.w(), r.bottom() - y - lh);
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
        // лига и рейтинг — по активным бойцам; звёзды престижа — после последнего уровня
        Component league = Component.translatable(
                "pwp_core.clan.league_line",
                Component.translatable("pwp_core.clan.league." + pr.league()),
                pr.rating(),
                pr.active());
        if (pr.stars() > 0)
            league = Component.translatable("pwp_core.clan.stars", "★".repeat(pr.stars()))
                    .append(" · ")
                    .append(league);
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, league, room),
                tx,
                by + 7 + font.lineHeight + 2,
                pr.stars() > 0 ? Colors.ACCENT : PWPTheme.Text.MUTED,
                false);
        drawContract(g, font, c, pr.contract());
    }

    /** Цвет ступени контракта: бронза, серебро, золото. */
    private static final int[] TIER_RGB = {0, Colors.TIER_BRONZE, Colors.TIER_SILVER, Colors.TIER_GOLD};

    private void drawContract(GuiGraphics g, Font font, ClientClan.Clan c, ClientClan.Contract ct) {
        Rect q = questsRect;
        int lh = font.lineHeight + Spacing.XS;
        if (!ct.enabled()) {
            UIDraw.text(
                    g,
                    font,
                    Component.translatable("pwp_core.clan.contract.off"),
                    q.x(),
                    q.y(),
                    PWPTheme.Text.MUTED,
                    false);
            return;
        }
        List<Integer> rw = ct.rewards();
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(
                        font,
                        Component.translatable("pwp_core.clan.contract.head", rw.get(0), rw.get(1), rw.get(2)),
                        q.w()),
                q.x(),
                q.y(),
                PWPTheme.Text.HEADING,
                false);
        boolean pick = ct.chosen().isEmpty() && c.officer();
        int btnRoom = pick ? Math.max(50, Math.min(Spacing.BUTTON_WIDTH * 2 / 3, q.w() / 6)) + Spacing.SM : 0;
        int y = q.y() + lh;
        int barW = Math.min(90, q.w() / 5);
        for (ClientClan.ContractOption o : ct.options()) {
            boolean chosen = o.id().equals(ct.chosen());
            boolean dim = !ct.chosen().isEmpty() && !chosen;
            int ty = y + (contractRowH - font.lineHeight) / 2 + 1;
            int tier = o.tier();
            // три метки ступеней: залитая — взята
            int dx = q.x();
            for (int t = 1; t <= 3; t++) {
                int col = tier >= t ? TIER_RGB[t] : 0x55FFFFFF;
                g.fill(dx, ty + 1, dx + 5, ty + 6, dim ? 0x33FFFFFF : col);
                dx += 7;
            }
            Component name = Component.translatable("pwp_core.clan.contract." + o.id());
            if (chosen) name = Component.translatable("pwp_core.clan.contract.mark", name);
            Component count = Component.literal(
                            Math.min(o.progress(), o.nextTarget()) + "/" + o.nextTarget() + (tier > 0 ? " · " : ""))
                    .append(
                            tier > 0
                                    ? Component.translatable("pwp_core.clan.contract.tier." + tier)
                                    : Component.empty());
            int cw = font.width(count);
            int right = q.right() - btnRoom;
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, name, right - dx - barW - cw - 3 * Spacing.SM),
                    dx + 2,
                    ty,
                    dim ? PWPTheme.Text.MUTED : chosen ? PWPTheme.Text.HEADING : PWPTheme.Text.BODY,
                    false);
            int bx = right - barW - cw - Spacing.SM;
            float part = Math.min(1F, o.progress() / (float) Math.max(1, o.nextTarget()));
            g.fill(bx, ty + 3, bx + barW, ty + 6, 0x66000000);
            if (!dim) g.fill(bx, ty + 3, bx + Math.round(barW * part), ty + 6, tier >= 3 ? TIER_RGB[3] : Colors.ACCENT);
            UIDraw.text(g, font, count, right - cw, ty, PWPTheme.Text.MUTED, false);
            y += contractRowH;
        }
        Component hint;
        if (!ct.chosen().isEmpty())
            hint = ct.chosenBy().isEmpty()
                    ? Component.translatable("pwp_core.clan.contract.chosen_auto")
                    : Component.translatable("pwp_core.clan.contract.chosen_by", ct.chosenBy());
        else
            hint = Component.translatable(
                    c.officer() ? "pwp_core.clan.contract.pick_hint" : "pwp_core.clan.contract.wait_hint");
        hint = Component.translatable("pwp_core.clan.contract.active", ct.active())
                .append(" · ")
                .append(hint);
        UIDraw.text(g, font, UIDraw.ellipsize(font, hint, q.w()), q.x(), y + 2, PWPTheme.Text.MUTED, false);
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
        // «о себе» из заявки — серым после ника
        Component who = q.message().isBlank()
                ? Component.literal(q.name())
                : Component.literal(q.name())
                        .append(Component.literal(" — " + q.message())
                                .withStyle(st -> st.withColor(PWPTheme.Text.MUTED & 0xFFFFFF)));
        UIDraw.text(
                g, font, UIDraw.ellipsize(font, who, w - kw - Spacing.SM - 8), x + 4, cy, PWPTheme.Text.BODY, false);
        UIDraw.text(g, font, kind, x + w - kw - 4, cy, q.invite() ? PWPTheme.Text.MUTED : Colors.ACCENT, false);
    }

    // ───────────────────────────── журнал (офицер+) ─────────────────────────────

    private void buildJournal(Rect r) {
        List<ClientClan.JournalLine> j = journal();
        UIScrollList<ClientClan.JournalLine> list =
                new UIScrollList<>(r.x(), r.y(), r.w(), r.h(), ROW_H, this::journalRow);
        list.setItems(j);
        layer.add(list);
        if (j.isEmpty()) {
            captionRect = r;
            caption = Component.translatable("pwp_core.clan.journal_empty");
        }
    }

    private static final java.time.format.DateTimeFormatter WHEN =
            java.time.format.DateTimeFormatter.ofPattern("dd.MM HH:mm");

    private void journalRow(
            GuiGraphics g, ClientClan.JournalLine f, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (hover) g.fill(x, y, x + w, y + h, Styles.Control.BG_HOVER);
        int cy = y + (h - font.lineHeight) / 2 + 1;
        Component when = Component.literal(
                f.at() > 0
                        ? WHEN.format(java.time.Instant.ofEpochMilli(f.at()).atZone(java.time.ZoneId.systemDefault()))
                        : "");
        int ww = font.width(when);
        // модерация — красным: офицеру сразу видно, что вмешались модераторы
        boolean admin = f.kind().startsWith("admin_");
        Component t = com.pwp.api.social.ClanFeedText.of(f.kind(), f.actor(), f.target(), f.detail());
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, t, w - ww - Spacing.SM - 8),
                x + 4,
                cy,
                admin ? Colors.DANGER : PWPTheme.Text.BODY,
                false);
        UIDraw.text(g, font, when, x + w - ww - 4, cy, PWPTheme.Text.MUTED, false);
    }

    // ───────────────────────────── настройки (офицер+, по ролям) ─────────────────────────────

    private void buildSettings(Rect whole, ClientClan.Clan c, Font font, int bh) {
        // низкое широкое окно (GUI 3–4): объявление и набор — слева, имя, цвет и роспуск — справа
        boolean two = whole.h() < 150 && whole.w() >= 400 && c.deputy();
        int half = (whole.w() - Spacing.MD) / 2;
        Rect r = two ? Rect.of(whole.x(), whole.y(), half, whole.h()) : whole;
        int lh = font.lineHeight + Spacing.XS;
        int bw = Math.max(70, Math.min(Spacing.BUTTON_WIDTH, r.w() / 3));
        int y = r.y();
        // в колонках каждая строка на счету: группы ближе, подпись объявления не рисуем (в поле есть подсказка)
        int group = two ? Spacing.XS : Spacing.MD;
        // объявление — офицер+
        if (!two) {
            captionRect = Rect.of(r.x(), y, r.w(), lh);
            caption = Component.translatable("pwp_core.clan.set.motd");
            y += lh;
        }
        Rect[] mo = Flow.row(Rect.of(r.x(), y, r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), bw);
        add(motdField, mo[0]);
        add(
                new UIButton(
                                Component.translatable("pwp_core.clan.save"),
                                () -> send(new ClanData.Motd(motdField.value().trim()), "motd"))
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.NEWS),
                mo[1]);
        y += bh + group;
        if (!c.deputy()) return;
        // описание и набор — заместитель+
        add(descField, Rect.of(r.x(), y, r.w(), bh));
        y += bh + Spacing.XS;
        boolean closed = policyDraft == com.pwp.api.social.ClanJoinPolicy.Policy.CLOSED;
        Rect[] pol;
        if (two) {
            // в колонке ряд на пять частей резал подписи: набор и «Сохранить» — первым рядом, уровень — вторым
            Rect[] p1 = Flow.row(Rect.of(r.x(), y, r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), bw);
            y += bh + Spacing.XS;
            Rect[] p2 = Flow.row(
                    Rect.of(r.x(), y, r.w(), bh), Spacing.XS, Flow.Justify.START, 2 * bh, Flow.flex(1), 2 * bh);
            pol = new Rect[] {p1[0], p2[0], p2[1], p2[2], p1[1]};
        } else {
            pol = Flow.row(
                    Rect.of(r.x(), y, r.w(), bh),
                    Spacing.XS,
                    Flow.Justify.START,
                    Flow.flex(3),
                    2 * bh,
                    Flow.flex(2),
                    2 * bh,
                    bw);
        }
        add(
                new UIButton(Component.translatable(policyDraft.labelKey()), () -> {
                            var all = com.pwp.api.social.ClanJoinPolicy.Policy.values();
                            policyDraft = all[(policyDraft.ordinal() + 1) % all.length];
                            rebuildWidgets();
                        })
                        .style(UIButton.Style.DARK)
                        .icon(UIIcon.PROFILE)
                        .tooltip(UITooltip.Content.of(Component.translatable("pwp_core.clan.set.policy"))),
                pol[0]);
        UIButton minus = add(
                new UIButton(Component.literal("-"), () -> {
                            minLevelDraft = Math.max(1, minLevelDraft - 1);
                            rebuildWidgets();
                        })
                        .style(UIButton.Style.DARK),
                pol[1]);
        minus.setEnabled(!closed && minLevelDraft > 1);
        policyLabelRect = pol[2];
        UIButton plus = add(
                new UIButton(Component.literal("+"), () -> {
                            minLevelDraft =
                                    Math.min(com.pwp.api.social.ClanRules.MIN_JOIN_LEVEL_MAX, minLevelDraft + 1);
                            rebuildWidgets();
                        })
                        .style(UIButton.Style.DARK),
                pol[3]);
        plus.setEnabled(!closed && minLevelDraft < com.pwp.api.social.ClanRules.MIN_JOIN_LEVEL_MAX);
        add(
                new UIButton(Component.translatable("pwp_core.clan.save"), () -> {
                            boolean rec = com.pwp.api.social.ClanJoinPolicy.recruiting(policyDraft);
                            send(new ClanData.Edit(descField.value(), rec), "edit");
                            send(new ClanData.Settings(policyDraft.ordinal(), minLevelDraft), "settings");
                        })
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK),
                pol[4]);
        y += bh + group;
        if (two) {
            r = Rect.of(whole.right() - half, whole.y(), half, whole.h());
            y = r.y();
        }
        if (c.leader()) {
            // имя — глава (уходит на модерацию)
            long days = (c.renameCooldownMs() + 86_399_999L) / 86_400_000L;
            caption2Rect = Rect.of(r.x(), y, r.w(), lh);
            caption2 = !c.pendingTag().isEmpty()
                    ? Component.translatable("pwp_core.clan.rename_pending", c.pendingTag(), c.pendingName())
                    : days > 0
                            ? Component.translatable("pwp_core.clan.rename_cooldown", days)
                            : Component.translatable("pwp_core.clan.rename_head");
            y += lh;
            Rect[] rn;
            if (two) {
                // в колонке: поля — рядом, кнопка — своим рядом во всю ширину подписи
                Rect[] f2 = Flow.row(
                        Rect.of(r.x(), y, r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), Flow.flex(2));
                y += bh + Spacing.XS;
                rn = new Rect[] {f2[0], f2[1], Rect.of(r.x(), y, r.w(), bh)};
            } else {
                rn = Flow.row(
                        Rect.of(r.x(), y, r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), Flow.flex(2), bw);
            }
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
            y += bh + group;
        }
        // цвет — заместитель+; роспуск — глава, справа в том же ряду
        int dbw = bw; // «Распустить клан» длиннее кнопки — UIButton переносит подпись на две строки
        int dw = c.leader() ? dbw + Spacing.SM : 0;
        // цвет и весь вид тега, герб — подраздел «Вид» (там же предпросмотр и замки по уровню)
        if (c.can(com.pwp.api.social.ClanRules.Action.SET_COLOR))
            add(
                    new UIButton(Component.translatable("pwp_core.clan.look.open"), () -> goTab(Tab.LOOK))
                            .style(UIButton.Style.DARK)
                            .icon(UIIcon.STAR),
                    Rect.of(r.x(), y, Math.min(r.w() - dw, Spacing.BUTTON_WIDTH * 3 / 2), bh));
        if (!c.leader()) return;
        boolean confirming = confirmUntil > net.minecraft.Util.getMillis() && confirmKey.equals("disband");
        add(
                new UIButton(
                                Component.translatable(confirming ? "pwp_core.clan.confirm" : "pwp_core.clan.disband"),
                                () -> confirm("disband", () -> send(new ClanData.Disband(), "disband")))
                        .style(UIButton.Style.DANGER),
                Rect.of(r.right() - dbw, y, dbw, bh));
    }

    // ───────────────────────────── вид клана: тег и герб (docs/CLAN_PARTY_STYLE_PLAN.md §4)
    // ─────────────────────────────

    private record Label(Rect r, Component text) {}

    private Rect lookPreview = Rect.of(0, 0, 0, 0);
    private final List<Label> lookLabels = new ArrayList<>();
    /** Подраздел «Вид»: false — тег, true — герб. */
    private boolean lookEmblem;

    private com.pwp.api.social.TagStyle styleDraft;
    private com.pwp.api.social.ClanEmblem emblemDraft;

    /** Эффекты, которые клан выбирает сам (награды сезона и турнира ставит core). */
    private static final com.pwp.api.social.TagStyle.Effect[] LOOK_EFFECTS = {
        com.pwp.api.social.TagStyle.Effect.SOLID,
        com.pwp.api.social.TagStyle.Effect.GRADIENT,
        com.pwp.api.social.TagStyle.Effect.PULSE,
        com.pwp.api.social.TagStyle.Effect.SHIMMER
    };

    /** Уровень, с которого открыто (0 — уже открыто: уровни выключены или достигнут). */
    private static int needLevel(ClientClan.Progress pr, com.pwp.api.social.ClanPerks.Perk perk) {
        if (perk == null || !pr.levels() || pr.level() >= perk.level()) return 0;
        return perk.level();
    }

    private static int colorNeed(ClientClan.Progress pr, int idx) {
        return idx < pr.colorsUnlocked() ? 0 : lockLevel(idx);
    }

    private static int symbolNeed(ClientClan.Progress pr, String symbol) {
        int lvl = com.pwp.api.social.ClanEmblem.symbolLevel(symbol);
        return !pr.levels() || pr.level() >= lvl ? 0 : lvl;
    }

    private void buildLook(Rect r, ClientClan.Clan c, int bh) {
        ClientClan.Progress pr = c.progress();
        if (styleDraft == null) styleDraft = pr.style();
        if (emblemDraft == null) emblemDraft = pr.emblemParts();
        Font font = Minecraft.getInstance().font;
        // слева — предпросмотр (герб, живой тег) и «Сохранить», справа — выбор
        int pw = Math.max(70, Math.min(120, r.w() / 3));
        Rect left = Rect.of(r.x(), r.y(), pw, r.h());
        Rect right = Rect.of(r.x() + pw + Spacing.SM, r.y(), r.w() - pw - Spacing.SM, r.h());
        lookPreview = Rect.of(left.x(), left.y(), left.w(), left.h() - bh - Spacing.XS);
        boolean changed = !styleDraft.equals(pr.style()) || !emblemDraft.equals(pr.emblemParts());
        UIButton save = add(
                new UIButton(Component.translatable("pwp_core.clan.look.save"), () -> {
                            if (!styleDraft.equals(c.progress().style()))
                                send(new ClanData.Style(styleDraft.encode()), "style " + styleDraft.encode());
                            if (!emblemDraft.equals(c.progress().emblemParts()))
                                send(new ClanData.Emblem(emblemDraft.encode()), "emblem " + emblemDraft.encode());
                        })
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK),
                Rect.of(left.x(), left.bottom() - bh, left.w(), bh));
        save.setEnabled(changed);
        UISegmented seg = new UISegmented(
                List.of(
                        Component.translatable("pwp_core.clan.look.tag"),
                        Component.translatable("pwp_core.clan.look.emblem")),
                () -> lookEmblem ? 1 : 0,
                i -> {
                    lookEmblem = i == 1;
                    rebuildWidgets();
                });
        add(seg, Rect.of(right.x(), right.y(), Math.min(right.w(), seg.preferredWidth()), bh));
        int labelW = 0;
        String[] keys = lookEmblem
                ? new String[] {"shape", "symbol", "bg", "fg"}
                : new String[] {"effect", "color1", "color2", "frame"};
        for (String k : keys) labelW = Math.max(labelW, font.width(Component.translatable("pwp_core.clan.look." + k)));
        labelW = Math.min(right.w() / 3, labelW + Spacing.SM);
        int x0 = right.x() + labelW;
        int w = right.right() - x0;
        int rowH = Math.max(12, Math.min(bh, 16));
        int y = right.y() + bh + Spacing.SM;
        if (!lookEmblem) {
            row(right.x(), y, labelW, rowH, "effect");
            int ew = (w - 3 * 2) / LOOK_EFFECTS.length;
            for (int i = 0; i < LOOK_EFFECTS.length; i++) {
                com.pwp.api.social.TagStyle.Effect e = LOOK_EFFECTS[i];
                int need = needLevel(pr, e.perk());
                UIButton b = add(
                        new UIButton(
                                        Component.translatable("pwp_core.clan.look.effect."
                                                + e.name().toLowerCase(java.util.Locale.ROOT)),
                                        () -> {
                                            styleDraft = new com.pwp.api.social.TagStyle(
                                                    e, styleDraft.c1(), styleDraft.c2(), styleDraft.frame());
                                            rebuildWidgets();
                                        })
                                .style(styleDraft.effect() == e ? UIButton.Style.ACCENT : UIButton.Style.DARK),
                        Rect.of(x0 + i * (ew + 2), y, ew, rowH));
                b.setEnabled(need == 0);
                if (need > 0)
                    b.tooltip(UITooltip.Content.of(Component.translatable("pwp_core.clan.look.locked", need)));
            }
            y += rowH + Spacing.XS;
            row(right.x(), y, labelW, rowH, "color1");
            swatches(
                    x0,
                    y,
                    w,
                    rowH,
                    com.pwp.api.social.ClanLevels.TAG_COLORS.length,
                    i -> com.pwp.api.social.ClanLevels.rgb(i),
                    i -> styleDraft.c1() == i,
                    i -> colorNeed(pr, i),
                    i -> styleDraft = new com.pwp.api.social.TagStyle(
                            styleDraft.effect(), i, styleDraft.c2(), styleDraft.frame()));
            y += rowH + Spacing.XS;
            if (styleDraft.usesSecondColor()) {
                row(right.x(), y, labelW, rowH, "color2");
                swatches(
                        x0,
                        y,
                        w,
                        rowH,
                        com.pwp.api.social.ClanLevels.TAG_COLORS.length,
                        i -> com.pwp.api.social.ClanLevels.rgb(i),
                        i -> styleDraft.c2() == i,
                        i -> colorNeed(pr, i),
                        i -> styleDraft = new com.pwp.api.social.TagStyle(
                                styleDraft.effect(), styleDraft.c1(), i, styleDraft.frame()));
                y += rowH + Spacing.XS;
            }
            row(right.x(), y, labelW, rowH, "frame");
            com.pwp.api.social.TagStyle.Frame[] frames = com.pwp.api.social.TagStyle.Frame.values();
            int fw = Math.max(rowH, (w - (frames.length - 1) * 2) / frames.length);
            for (int i = 0; i < frames.length; i++) {
                com.pwp.api.social.TagStyle.Frame f = frames[i];
                int need = needLevel(pr, f.perk());
                UIButton b = add(
                        new UIButton(Component.literal(f.open + " " + f.close), () -> {
                                    styleDraft = new com.pwp.api.social.TagStyle(
                                            styleDraft.effect(), styleDraft.c1(), styleDraft.c2(), f);
                                    rebuildWidgets();
                                })
                                .style(styleDraft.frame() == f ? UIButton.Style.ACCENT : UIButton.Style.DARK),
                        Rect.of(x0 + i * (fw + 2), y, fw, rowH));
                b.setEnabled(need == 0);
                if (need > 0)
                    b.tooltip(UITooltip.Content.of(Component.translatable("pwp_core.clan.look.locked", need)));
            }
            return;
        }
        // герб: форма, символ (сетка), фон, цвет символа
        List<String> shapes = com.pwp.api.social.ClanEmblem.SHAPES;
        row(right.x(), y, labelW, rowH, "shape");
        int cs = Math.max(10, Math.min(rowH + 2, (w - (shapes.size() - 1) * 2) / shapes.size()));
        for (int i = 0; i < shapes.size(); i++) {
            String sh = shapes.get(i);
            cell(
                    Rect.of(x0 + i * (cs + 2), y, cs, cs),
                    0,
                    () -> emblemDraft.shape().equals(sh),
                    (g, rr) -> com.pwp.cosmetics.client.CosmeticBadges.drawEmblem(
                            g,
                            new com.pwp.api.social.ClanEmblem(
                                    sh, emblemDraft.symbol(), emblemDraft.bg(), emblemDraft.fg()),
                            rr.x() + 1,
                            rr.y() + 1,
                            rr.w() - 2,
                            1F),
                    () -> emblemDraft = new com.pwp.api.social.ClanEmblem(
                            sh, emblemDraft.symbol(), emblemDraft.bg(), emblemDraft.fg()));
        }
        y += cs + Spacing.XS;
        List<String> syms = com.pwp.api.social.ClanEmblem.SYMBOLS;
        row(right.x(), y, labelW, rowH, "symbol");
        int ss = Math.max(10, Math.min(16, rowH));
        int perRow = Math.max(1, (w + 2) / (ss + 2));
        for (int i = 0; i < syms.size(); i++) {
            String sy = syms.get(i);
            int need = symbolNeed(pr, sy);
            int cx = x0 + (i % perRow) * (ss + 2);
            int cy = y + (i / perRow) * (ss + 2);
            cell(
                    Rect.of(cx, cy, ss, ss),
                    need,
                    () -> emblemDraft.symbol().equals(sy),
                    (g, rr) -> com.pwp.cosmetics.client.CosmeticBadges.drawEmblem(
                            g,
                            new com.pwp.api.social.ClanEmblem("square", sy, emblemDraft.bg(), emblemDraft.fg()),
                            rr.x() + 1,
                            rr.y() + 1,
                            rr.w() - 2,
                            need == 0 ? 1F : 0.3F),
                    () -> emblemDraft = new com.pwp.api.social.ClanEmblem(
                            emblemDraft.shape(), sy, emblemDraft.bg(), emblemDraft.fg()));
        }
        y += ((syms.size() + perRow - 1) / perRow) * (ss + 2) + Spacing.XS - 2;
        row(right.x(), y, labelW, rowH, "bg");
        swatches(
                x0,
                y,
                w,
                rowH,
                com.pwp.api.social.ClanEmblem.BACKGROUNDS.length,
                i -> com.pwp.api.social.ClanEmblem.BACKGROUNDS[i],
                i -> emblemDraft.bg() == i,
                i -> 0,
                i -> emblemDraft = new com.pwp.api.social.ClanEmblem(
                        emblemDraft.shape(), emblemDraft.symbol(), i, emblemDraft.fg()));
        y += rowH + Spacing.XS;
        row(right.x(), y, labelW, rowH, "fg");
        swatches(
                x0,
                y,
                w,
                rowH,
                com.pwp.api.social.ClanLevels.TAG_COLORS.length,
                i -> com.pwp.api.social.ClanLevels.rgb(i),
                i -> emblemDraft.fg() == i,
                i -> colorNeed(pr, i),
                i -> emblemDraft = new com.pwp.api.social.ClanEmblem(
                        emblemDraft.shape(), emblemDraft.symbol(), emblemDraft.bg(), i));
    }

    private void row(int x, int y, int w, int h, String key) {
        lookLabels.add(new Label(Rect.of(x, y, w, h), Component.translatable("pwp_core.clan.look." + key)));
    }

    private interface CellPaint {
        void paint(GuiGraphics g, Rect r);
    }

    /** Кликабельная ячейка выбора: рамка выбранной, затемнение закрытой (подсказка — с какого уровня). */
    private void cell(Rect r, int need, java.util.function.BooleanSupplier selected, CellPaint paint, Runnable pick) {
        UIWidget w = new UIWidget(r.x(), r.y(), r.w(), r.h()) {
            @Override
            public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
                Rect b = bounds();
                if (selected.getAsBoolean()) g.fill(b.x(), b.y(), b.right(), b.bottom(), 0xFFFFFFFF);
                else if (need == 0 && isMouseOver(mouseX, mouseY))
                    g.fill(b.x(), b.y(), b.right(), b.bottom(), 0x50FFFFFF);
                paint.paint(g, b);
            }

            @Override
            public boolean mouseClicked(double mx, double my, int button) {
                if (need > 0 || button != 0 || !isMouseOver(mx, my) || selected.getAsBoolean()) return false;
                com.pwp.coreclient.ui.UISound.click();
                pick.run();
                rebuildWidgets();
                return true;
            }
        };
        if (need > 0) w.tooltip(UITooltip.Content.of(Component.translatable("pwp_core.clan.look.locked", need)));
        layer.add(w);
    }

    /** Ряд образцов цвета; ячейка не уже 8, ряд не шире {@code w}. */
    private void swatches(
            int x,
            int y,
            int w,
            int h,
            int n,
            java.util.function.IntUnaryOperator rgb,
            java.util.function.IntPredicate selected,
            java.util.function.IntUnaryOperator need,
            java.util.function.IntConsumer pick) {
        int cw = Math.max(8, Math.min(h + 4, (w - (n - 1) * 2) / n));
        for (int i = 0; i < n; i++) {
            final int idx = i;
            int nd = need.applyAsInt(i);
            cell(
                    Rect.of(x + i * (cw + 2), y, cw, h),
                    nd,
                    () -> selected.test(idx),
                    (g, r) -> {
                        int c = rgb.applyAsInt(idx) & 0xFFFFFF;
                        g.fill(
                                r.x() + 2,
                                r.y() + 2,
                                r.right() - 2,
                                r.bottom() - 2,
                                (nd == 0 ? 0xFF000000 : 0x40000000) | c);
                    },
                    () -> pick.accept(idx));
        }
    }

    private void drawLook(GuiGraphics g, Font font, ClientClan.Clan c) {
        for (Label l : lookLabels)
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, l.text(), l.r().w() - 2),
                    l.r().x(),
                    l.r().y() + (l.r().h() - font.lineHeight) / 2 + 1,
                    PWPTheme.Text.MUTED,
                    false);
        Rect p = lookPreview;
        if (p.w() <= 0 || styleDraft == null || emblemDraft == null) return;
        UIDraw.box(g, p.x(), p.y(), p.w(), p.h(), 2, Colors.SURFACE_DIM, Colors.BORDER);
        int tagW1 = com.pwp.cosmetics.client.CosmeticBadges.tagWidth(font, styleDraft, c.tag());
        int scale = tagW1 * 2 <= p.w() - 2 * Spacing.SM ? 2 : 1;
        int es = Math.max(16, Math.min(p.w() - 2 * Spacing.SM, p.h() - font.lineHeight * scale - 3 * Spacing.SM));
        int total = es + Spacing.SM + font.lineHeight * scale;
        int ey = p.y() + Math.max(Spacing.SM, (p.h() - total) / 2);
        com.pwp.cosmetics.client.CosmeticBadges.drawEmblem(g, emblemDraft, p.x() + (p.w() - es) / 2, ey, es, 1F);
        com.pwp.cosmetics.client.CosmeticBadges.drawTag(
                g, font, styleDraft, c.tag(), p.x() + (p.w() - tagW1 * scale) / 2, ey + es + Spacing.SM, scale, false);
    }

    /** Цвет тега: 10 образцов, закрытые уровнем — тусклые (номер — {@code ClanLevels.TAG_COLORS}). */
    private void buildColors(Rect r, ClientClan.Clan c) {
        ClientClan.Progress pr = c.progress();
        Font font = Minecraft.getInstance().font;
        int n = com.pwp.api.social.ClanLevels.TAG_COLORS.length;
        int labelW =
                Math.min(r.w() * 2 / 5, font.width(Component.translatable("pwp_core.clan.tag_color")) + Spacing.SM);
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

    // ───────────────────────────── справка ─────────────────────────────

    /** «Зачем клан» (без клана): что даёт клан и как в него попасть, внизу — переход к поиску и созданию. */
    private void buildAbout(Rect r, int bh) {
        String k = "pwp_core.clan.about.";
        help = List.of(
                SocialHelp.Item.of(UIIcon.SHIELD, k + "tag"),
                SocialHelp.Item.of(UIIcon.CHAT, k + "chat"),
                SocialHelp.Item.of(UIIcon.PLAY, k + "together"),
                SocialHelp.Item.of(UIIcon.STAR, k + "grow"),
                SocialHelp.Item.of(UIIcon.PROFILE, k + "join"),
                SocialHelp.Item.of(UIIcon.CHECK, k + "create"));
        helpRect = Rect.of(r.x(), r.y(), r.w(), r.h() - bh - Spacing.XS);
        Rect[] row = Flow.row(
                Rect.of(r.x(), helpRect.bottom() + Spacing.XS, r.w(), bh),
                Spacing.XS,
                Flow.Justify.START,
                Flow.flex(1),
                Flow.flex(1));
        add(
                new UIButton(Component.translatable(k + "find"), () -> goTab(Tab.CLANS))
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.PROFILE),
                row[0]);
        add(
                new UIButton(Component.translatable("pwp_core.clan.create"), () -> goTab(Tab.CREATE))
                        .style(UIButton.Style.DARK)
                        .icon(UIIcon.SHIELD),
                row[1]);
    }

    private void goTab(Tab t) {
        tab = t;
        helpScroll = 0;
        listRequested = false;
        rebuildWidgets();
    }

    /** «Справка» в клане: что где в карточке и лестница ролей, со своей ролью. */
    private static List<SocialHelp.Item> memberHelp(ClientClan.Clan c) {
        String k = "pwp_core.clan.help.";
        Component role = Component.translatable("pwp_core.clan.role." + c.role().toLowerCase(java.util.Locale.ROOT));
        return List.of(
                SocialHelp.Item.of(UIIcon.PROFILE, k + "members"),
                SocialHelp.Item.of(UIIcon.CHAT, k + "chat"),
                SocialHelp.Item.of(UIIcon.STAR, k + "progress"),
                SocialHelp.Item.of(UIIcon.SHIELD, k + "challenges"),
                SocialHelp.Item.of(UIIcon.SETTINGS, k + "officers"),
                SocialHelp.Item.of(UIIcon.CHECK, k + "roles", role),
                SocialHelp.Item.of(UIIcon.PLAY, k + "together"));
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (helpRect.w() > 0 && helpRect.contains(mx, my)) {
            helpScroll = SocialHelp.scroll(helpScroll, delta, Minecraft.getInstance().font, help, helpRect);
            return true;
        }
        return super.mouseScrolled(mx, my, delta);
    }

    // ───────────────────────────── рейтинг и поиск ─────────────────────────────

    private void buildClans(Rect r, ClientClan.State s, int bh) {
        int bw = Math.max(60, Math.min(Spacing.BUTTON_WIDTH, r.w() / 4));
        boolean canApply = s.clan() == null;
        Rect[] top = Flow.row(
                Rect.of(r.x(), r.y(), r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), bw + bw / 2, bw);
        add(search, top[0]);
        // фильтр «набор открыт»: кланы, куда можно подать заявку прямо сейчас
        add(
                new UIButton(Component.translatable("pwp_core.clan.filter_open"), () -> {
                            onlyRecruiting = !onlyRecruiting;
                            rebuildWidgets();
                        })
                        .style(onlyRecruiting ? UIButton.Style.ACCENT : UIButton.Style.DARK)
                        .icon(onlyRecruiting ? UIIcon.CHECK : UIIcon.PROFILE),
                top[1]);
        List<ClientClan.ClanRow> shown = new ArrayList<>();
        for (ClientClan.ClanRow c : rows()) if (!onlyRecruiting || c.recruiting()) shown.add(c);
        add(
                new UIButton(Component.translatable("pwp_core.clan.find"), this::doSearch)
                        .style(UIButton.Style.DARK)
                        .icon(UIIcon.INFO),
                top[2]);
        int bottom = canApply ? bh + Spacing.XS : 0;
        Rect listR = Rect.of(r.x(), top[0].bottom() + Spacing.XS, r.w(), r.h() - bh - Spacing.XS - bottom);
        UIScrollList<ClientClan.ClanRow> list =
                new UIScrollList<>(listR.x(), listR.y(), listR.w(), listR.h(), ROW_H, this::clanRow);
        list.setItems(shown);
        ClientClan.ClanRow sel = null;
        for (int i = 0; i < shown.size(); i++) {
            if (shown.get(i).tag().equals(selectedClan)) {
                list.select(i);
                sel = shown.get(i);
            }
        }
        list.onSelect(c -> {
            selectedClan = c.tag();
            rebuildWidgets();
        });
        layer.add(list);
        if (shown.isEmpty()) {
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
            if (s.cooldownMs() > 0) {
                caption2Rect = b[0];
                caption2 = Component.translatable("pwp_core.clan.cooldown", (s.cooldownMs() + 3_599_999L) / 3_600_000L);
            } else {
                // «о себе» — необязательно; пустое поле показывает подсказку
                add(noteField, b[0]);
            }
            UIButton apply = add(
                    new UIButton(Component.translatable("pwp_core.clan.apply"), () -> {
                                if (target == null) return;
                                String note = noteField.value().trim();
                                send(new ClanData.ApplyNote(target.tag(), note), "apply " + target.tag() + " " + note);
                                noteField.value("");
                            })
                            .style(UIButton.Style.ACCENT)
                            .icon(UIIcon.PLAY),
                    b[1]);
            apply.setEnabled(target != null && target.recruiting() && s.cooldownMs() <= 0);
            apply.tooltip(UITooltip.Content.of(Component.translatable("pwp_core.clan.apply_hint")));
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
        int textH = Math.max(font.lineHeight * 6, r.h() - 2 * (bh + Spacing.XS));
        captionRect = Rect.of(r.x(), r.y(), r.w(), textH);
        com.pwp.api.social.ClanRules.CreateNeeds needs = s.needs();
        boolean ready = needs.ready();
        caption = s.cooldownMs() > 0
                ? Component.translatable("pwp_core.clan.cooldown", (s.cooldownMs() + 3_599_999L) / 3_600_000L)
                : ready ? Component.translatable("pwp_core.clan.create_hint") : earnCaption(needs);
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
        create.setEnabled(ready && s.cooldownMs() <= 0);
        if (needs.price() > 0)
            create.tooltip(UITooltip.Content.of(Component.translatable("pwp_core.clan.create_price", needs.price())));
    }

    /** Клан надо заслужить: что выполнено (зелёным) и чего не хватает (красным) — уровень, дни с матчами, Coins. */
    private static Component earnCaption(com.pwp.api.social.ClanRules.CreateNeeds n) {
        var out = Component.translatable("pwp_core.clan.earn_title");
        out.append("\n").append(need(n.levelOk(), "pwp_core.clan.earn_level", n.minLevel(), n.level()));
        if (n.minPlayDays() > 0)
            out.append("\n").append(need(n.daysOk(), "pwp_core.clan.earn_days", n.minPlayDays(), n.playDays()));
        if (n.price() > 0) out.append("\n").append(need(n.coinsOk(), "pwp_core.clan.earn_coins", n.price(), n.coins()));
        return out.append("\n").append(Component.translatable("pwp_core.clan.earn_why"));
    }

    private static Component need(boolean ok, String key, Object want, Object have) {
        return Component.translatable(
                        ok ? "pwp_core.clan.earn_ok" : "pwp_core.clan.earn_no", Component.translatable(key, want, have))
                .withStyle(st -> st.withColor(ok ? Colors.SUCCESS_LIGHT : PWPTheme.Text.DANGER));
    }

    // ───────────────────────────── рисунок ─────────────────────────────

    @Override
    protected void renderUnder(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        ClientClan.State s = st();
        Font font = Minecraft.getInstance().font;
        if (s.clan() != null && headRect.w() > 0) {
            ClientClan.Clan c = s.clan();
            // баннер клана (вариант C): подложка в цвете тега, крупный тег, как он стоит у ника в Tab,
            // название целиком (до двух строк) и строка «уровень · роль · состав · очки»
            int tc = com.pwp.api.social.ClanLevels.rgb(c.progress().tagColor()) & 0xFFFFFF;
            UIDraw.box(g, headRect.x(), headRect.y(), headRect.w(), headRect.h(), 0, 0x26000000 | tc, 0x80000000 | tc);
            g.fill(headRect.x(), headRect.y(), headRect.x() + 2, headRect.bottom(), 0xFF000000 | tc);
            int lh = font.lineHeight + 2;
            int px = headRect.x() + Spacing.SM;
            int py = headRect.y() + Spacing.XS;
            // вариант C: герб клана во всю высоту баннера, рядом — живой тег вида клана (эффект идёт во времени)
            int es = headRect.h() - 2 * Spacing.XS;
            com.pwp.cosmetics.client.CosmeticBadges.drawEmblem(g, c.progress().emblemParts(), px, py, es, 1F);
            px += es + Spacing.SM;
            com.pwp.api.social.TagStyle style = c.progress().style();
            int tagW = com.pwp.cosmetics.client.CosmeticBadges.drawTag(
                    g, font, style, c.tag(), px, headRect.y() + (headRect.h() - font.lineHeight * 2) / 2, 2, false);
            int tx = px + tagW + Spacing.MD;
            int room = Math.max(40, headTextRight - tx);
            Component sub = Component.translatable(
                    "pwp_core.clan.head_sub_lvl",
                    c.progress().level(),
                    Component.translatable("pwp_core.clan.role." + c.role().toLowerCase(java.util.Locale.ROOT)),
                    c.memberCount(),
                    c.maxMembers(),
                    c.points());
            List<net.minecraft.util.FormattedCharSequence> nameLines = font.split(Component.literal(c.name()), room);
            List<net.minecraft.util.FormattedCharSequence> subLines = font.split(sub, room);
            int maxLines = Math.max(2, (headRect.h() - 2 * Spacing.XS) / lh);
            int nameN = Math.min(maxLines - 1, nameLines.size());
            int subN = Math.min(maxLines - nameN, subLines.size());
            // «Обзор» в баннере: кто из клана сейчас в сети (статус — из core; старый core его не шлёт)
            Component online = maxLines - nameN - subN >= 1 ? onlineLine(c) : null;
            int ty = py + (headRect.h() - 2 * Spacing.XS - (nameN + subN + (online != null ? 1 : 0)) * lh) / 2 + 1;
            for (int i = 0; i < nameN; i++, ty += lh)
                g.drawString(font, nameLines.get(i), tx, ty, PWPTheme.Text.HEADING, false);
            for (int i = 0; i < subN; i++, ty += lh)
                g.drawString(font, subLines.get(i), tx, ty, PWPTheme.Text.MUTED, false);
            if (online != null)
                UIDraw.text(g, font, UIDraw.ellipsize(font, online, room), tx, ty, PWPTheme.Text.BODY, false);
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
        if (tab == Tab.LOOK && s.clan() != null) drawLook(g, font, s.clan());
        if (colorsRect.w() > 0 && tab == Tab.SETTINGS) {
            java.util.List<String> cl = com.pwp.coreclient.ui.layout.TextFit.wrap(
                    Component.translatable("pwp_core.clan.tag_color").getString(), colorsRect.w(), 2, font::width);
            int cy = colorsRect.y() + (colorsRect.h() - cl.size() * font.lineHeight) / 2 + 1;
            for (String line : cl) {
                g.drawString(font, line, colorsRect.x(), cy, PWPTheme.Text.BODY, false);
                cy += font.lineHeight;
            }
        }
        if (policyLabelRect.w() > 0 && tab == Tab.SETTINGS) {
            Component t = Component.translatable("pwp_core.clan.set.min_level", minLevelDraft);
            int tw = Math.min(font.width(t), policyLabelRect.w());
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, t, policyLabelRect.w()),
                    policyLabelRect.x() + (policyLabelRect.w() - tw) / 2,
                    policyLabelRect.y() + (policyLabelRect.h() - font.lineHeight) / 2 + 1,
                    policyDraft == com.pwp.api.social.ClanJoinPolicy.Policy.CLOSED
                            ? PWPTheme.Text.MUTED
                            : PWPTheme.Text.BODY,
                    false);
        }
        if (bannerRect.w() > 0) {
            UIDraw.box(
                    g,
                    bannerRect.x(),
                    bannerRect.y(),
                    bannerRect.w(),
                    bannerRect.h(),
                    0,
                    bannerAlarm ? Colors.DANGER_DIM : Colors.ACCENT_GLOW,
                    bannerAlarm ? Colors.DANGER : Colors.ACCENT_DIM);
            UIDraw.icon(
                    g,
                    bannerAlarm ? UIIcon.WARNING : UIIcon.NEWS,
                    bannerRect.x() + Spacing.XS,
                    bannerRect.y() + (bannerRect.h() - 8) / 2,
                    8,
                    bannerAlarm ? Colors.DANGER : Colors.ACCENT);
            int bx = bannerRect.x() + Spacing.XS + 12;
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, banner, bannerRect.right() - bx - Spacing.XS),
                    bx,
                    bannerRect.y() + (bannerRect.h() - font.lineHeight) / 2 + 1,
                    PWPTheme.Text.HEADING,
                    false);
        }
        if (captionRect.w() > 0) caption(g, font, caption, captionRect, PWPTheme.Text.MUTED);
        if (helpRect.w() > 0) SocialHelp.draw(g, font, helpRect, help, helpScroll);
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

    public static void open() {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(new PWPClanScreen(mc.screen));
    }
}
