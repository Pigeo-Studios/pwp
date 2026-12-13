package com.pwp.coreclient.social;

import com.google.gson.JsonObject;
import com.pwp.api.social.ClanLevels;
import com.pwp.api.social.ClanPermissions;
import com.pwp.api.social.ClanRules;
import com.pwp.api.social.SocialMenu;
import com.pwp.api.social.SocialMenu.Presence;
import com.pwp.api.social.SocialRoster;
import com.pwp.coreclient.gui.screens.PWPCommunityScreen;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.ClanData;
import com.pwp.coreclient.network.data.FriendData;
import com.pwp.coreclient.network.data.PartyData;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UIPlayerRow;
import com.pwp.coreclient.ui.UISound;
import com.pwp.coreclient.ui.UIStatus;
import com.pwp.coreclient.ui.UITooltip;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
 * «Сообщество / Главная» — вариант B ({@code docs/ui-mocks/community.md}): все люди одним списком по группам
 * ({@link SocialRoster}), справа карточка выбранного с действиями {@link SocialMenu}, приглашения — полосой сверху.
 * Слева колонка разделов ({@link SocialHub}); остальные разделы — прежние экраны друзей, пати, клана, турниров.
 *
 * <p>Экран только показывает и шлёт намерение: каждое действие сервер проверяет сам.
 */
@OnlyIn(Dist.CLIENT)
public class SocialHubScreen extends SocialScreen {
    private static final Logger LOG = LoggerFactory.getLogger(SocialHubScreen.class);
    private static final int FRIENDS_POLL_TICKS = 100;
    private static final int CLAN_POLL_TICKS = 200;
    private static final long CONFIRM_MS = 3000;
    private static final int STRIP_H = 20;
    private static final int ROW_H = UIPlayerRow.HEIGHT;
    private static final int GROUP_H = 13;

    /** Группа карточки: связь (без заголовка), пати, друзья, клан; «прочее» — ссылками внизу. */
    private enum Block {
        CONTACT,
        PARTY,
        FRIENDS,
        CLAN,
        LINKS
    }

    private ClientParty.State previewParty;
    private ClientFriends.State previewFriends;
    private ClientClan.State previewClan;

    private String selected = "";
    private int scroll;
    private int friendTicks;
    private int clanTicks;
    private int localVersion;
    private String confirmKey = "";
    private long confirmUntil;

    private List<SocialRoster.Row> rows = List.of();
    private Rect strip = Rect.of(0, 0, 0, 0);
    private Rect listRect = Rect.of(0, 0, 0, 0);
    private Rect cardRect = Rect.of(0, 0, 0, 0);
    private int cardButtonsTop;
    private Component stripText;
    private int stripButtonsW;
    private final List<Object[]> headers = new ArrayList<>();
    private final List<Object[]> hits = new ArrayList<>();
    /** Режим «профиль игрока» (волна 3): слева профиль, справа та же карточка действий; пусто — «Главная». */
    private String profileUuid = "";

    private String profileName = "";
    private JsonObject previewProfileJson;

    public SocialHubScreen(Screen parent) {
        this(parent, false);
    }

    private SocialHubScreen(Screen parent, boolean preview) {
        super(Component.translatable("pwp_core.social.title"), parent, preview);
        inHub(SocialHub.Section.HOME);
    }

    /**
     * Профиль любого игрока (из «Сообщества», клика по нику в чате): публичный профиль слева ({@link ClientProfiles}),
     * справа — те же действия {@link SocialMenu}, что на «Главной».
     */
    public static SocialHubScreen profile(Screen parent, String uuid, String name) {
        SocialHubScreen s = new SocialHubScreen(parent, false);
        s.profileUuid = uuid;
        s.profileName = name == null ? "" : name;
        s.selected = uuid;
        return s;
    }

    /** Превью профиля (галерея {@code core.profile}, «не снято»). */
    public static SocialHubScreen previewProfile(boolean longNames) {
        SocialHubScreen s = preview(false, longNames);
        String uuid = "00000000-0000-0000-0000-000000000009";
        s.profileUuid = uuid;
        s.profileName = longNames ? "Very_Long_Nick_16" : "Kilo";
        s.selected = uuid;
        s.previewProfileJson = ClientProfiles.fixture(uuid, s.profileName);
        return s;
    }

    private boolean profileMode() {
        return !profileUuid.isEmpty();
    }

    private JsonObject profileJson() {
        return previewProfileJson != null ? previewProfileJson : ClientProfiles.get(profileUuid);
    }

    /** Превью галереи: {@code empty} — никого, {@code longNames} — длинные ники. */
    public static SocialHubScreen preview(boolean empty, boolean longNames) {
        SocialHubScreen s = new SocialHubScreen(null, true);
        if (empty) {
            s.previewParty = new ClientParty.State(true, null, false, 9, 0, List.of(), null, 0, 0, List.of(), true);
            s.previewFriends = new ClientFriends.State(
                    true, false, List.of(), List.of(), List.of(), List.of(), List.of(), 100, true, true);
            s.previewClan = ClientClan.fixtureNoClan();
        } else {
            s.previewParty = ClientParty.fixtureLeader(longNames);
            s.previewFriends = ClientFriends.fixture(longNames);
            s.previewClan = ClientClan.fixtureLeader(longNames);
            s.selected = "00000000-0000-0000-0000-000000000002";
            // теги статуса (волна 3Б, M): выбранный друг в бою и в пати, другой — «Ищу пати»
            ClientStatus.fixture("00000000-0000-0000-0000-000000000002", false, 3, 9, "aas");
            ClientStatus.fixture("00000000-0000-0000-0000-000000000003", true, 0, 0, "");
        }
        return s;
    }

    private ClientParty.State party() {
        return previewParty != null ? previewParty : ClientParty.state();
    }

    private ClientFriends.State friends() {
        return previewFriends != null ? previewFriends : ClientFriends.state();
    }

    private ClientClan.State clanState() {
        return previewClan != null ? previewClan : ClientClan.state();
    }

    private ClientClan.Clan clan() {
        return clanState().clan();
    }

    @Override
    protected int dataVersion() {
        if (preview) return localVersion;
        return localVersion
                + 31 * ClientParty.version()
                + 961 * ClientFriends.version()
                + 29791 * ClientClan.version()
                + 923521 * ClientProfiles.version();
    }

    @Override
    public void added() {
        super.added();
        if (preview) return;
        ClientParty.request();
        ClientFriends.request();
        ClientClan.request();
        if (profileMode()) ClientProfiles.request(profileUuid);
    }

    @Override
    protected void onTick() {
        if (++friendTicks >= FRIENDS_POLL_TICKS) {
            friendTicks = 0;
            ClientFriends.request();
            ClientParty.request();
        }
        if (++clanTicks >= CLAN_POLL_TICKS) {
            clanTicks = 0;
            ClientClan.request();
        }
    }

    private void send(Object packet, String what) {
        if (preview) {
            LOG.info("[PWPUI] social: {} (preview — без пакета)", what);
            return;
        }
        PacketHandler.INSTANCE.sendToServer(packet);
        // ответ сервера подтянется со следующим опросом — через секунду, не через пять
        friendTicks = FRIENDS_POLL_TICKS - 20;
        clanTicks = CLAN_POLL_TICKS - 20;
    }

    private String myUuid() {
        var p = Minecraft.getInstance().player;
        return p == null || preview ? ClientClan.FIXTURE_ME : p.getStringUUID();
    }

    // ───────────────────────────── данные ─────────────────────────────

    private List<SocialRoster.Row> buildRows() {
        String me = myUuid();
        SocialRoster.Builder b = new SocialRoster.Builder().me(me);
        ClientParty.State ps = party();
        if (ps.inParty()) {
            for (ClientParty.Member m : ps.members())
                b.party(m.me() ? me : m.id(), m.name(), presence(m.presence()), m.leader());
        }
        ClientClan.Clan c = clan();
        long now = System.currentTimeMillis();
        if (c != null) {
            for (ClientClan.Member m : c.members())
                b.clan(
                        m.uuid(),
                        m.name(),
                        m.roleEnum(),
                        m.recruit(),
                        m.muted(now),
                        m.known() ? presence(m.status()) : null,
                        m.map());
        }
        ClientFriends.State fs = friends();
        for (ClientFriends.Friend f : fs.friends())
            b.friend(f.uuid(), f.name(), presence(f.status()), f.map(), f.lastJoin());
        for (ClientFriends.Person p : fs.recent()) b.recent(p.uuid(), p.name());
        // профиль незнакомца (клик по нику в чате): в «Недавних», чтобы у карточки были те же действия
        if (profileMode()) b.recent(profileUuid, profileName);
        for (ClientFriends.Person p : fs.outgoing()) b.requestSent(p.uuid());
        for (ClientFriends.Person p : fs.blocked()) b.blocked(p.uuid());
        return b.build();
    }

    private static Presence presence(String s) {
        if (s == null) return Presence.OFFLINE;
        return switch (s.toUpperCase(Locale.ROOT)) {
            case "LOBBY" -> Presence.LOBBY;
            case "MATCH" -> Presence.MATCH;
            case "LAUNCHER" -> Presence.LAUNCHER; // волна 3Б: в сети вне игры (WhereNow)
            case "SITE" -> Presence.SITE;
            default -> Presence.OFFLINE;
        };
    }

    private SocialRoster.Row selectedRow() {
        for (SocialRoster.Row r : rows) if (r.person().uuid().equalsIgnoreCase(selected)) return r;
        return null;
    }

    private SocialMenu.Viewer viewer() {
        ClientParty.State ps = party();
        ClientClan.Clan c = clan();
        return new SocialMenu.Viewer(
                ps.inParty(),
                ps.leader(),
                ps.inParty() && ps.members().size() >= ps.max(),
                c == null ? null : c.roleEnum(),
                c != null && c.memberCount() >= c.maxMembers(),
                friends().dm());
    }

    private ClanPermissions.Capacity capacity() {
        ClientClan.Clan c = clan();
        return c == null ? new ClanPermissions.Capacity(0, 0, 0, 0) : c.capacity();
    }

    // ───────────────────────────── раскладка ─────────────────────────────

    @Override
    protected void build(Rect content) {
        rows = buildRows();
        if (profileMode()) selected = profileUuid;
        if (selectedRow() == null) {
            selected = "";
            for (SocialRoster.Row r : rows) {
                if (!r.person().me()) {
                    selected = r.person().uuid();
                    break;
                }
            }
        }
        boolean hasStrip = !profileMode() && buildStrip(content);
        int top = hasStrip ? strip.bottom() + Spacing.SM : content.y();
        int lw = content.w() * 11 / 20;
        listRect = Rect.of(content.x(), top, lw - Spacing.SM / 2, content.bottom() - top);
        cardRect = Rect.of(
                listRect.right() + Spacing.SM, top, content.right() - listRect.right() - Spacing.SM, listRect.h());
        clampScroll();
        headers.clear();
        if (rows.isEmpty()) buildEmptyCard(cardRect.inset(Spacing.SM));
        else buildCard(cardRect.inset(Spacing.SM));
    }

    /** Полоса «ждут ответа»: пати важнее клана, клан — заявки в друзья. */
    private boolean buildStrip(Rect content) {
        stripText = null;
        strip = Rect.of(content.x(), content.y(), content.w(), 0);
        ClientParty.State ps = party();
        List<ClientClan.Request> clanInv = clanState().invites();
        List<ClientFriends.Person> incoming = friends().incoming();
        int total = (ps.hasInvite() ? 1 : 0) + clanInv.size() + incoming.size();
        if (total == 0) return false;
        Runnable accept;
        Runnable decline;
        if (ps.hasInvite()) {
            stripText =
                    Component.translatable("pwp_core.social.invite.party", ps.inviteFrom(), ps.inviteSize(), ps.max());
            accept = () -> send(new PartyData.Answer(true), "party accept");
            decline = () -> send(new PartyData.Answer(false), "party decline");
        } else if (!clanInv.isEmpty()) {
            ClientClan.Request r = clanInv.get(0);
            stripText = Component.translatable("pwp_core.social.invite.clan", r.clanTag(), r.clanName());
            accept = () -> send(new ClanData.Answer(r.id(), true), "clan accept " + r.clanTag());
            decline = () -> send(new ClanData.Answer(r.id(), false), "clan decline " + r.clanTag());
        } else {
            ClientFriends.Person p = incoming.get(0);
            stripText = Component.translatable("pwp_core.social.invite.friend", p.name());
            accept = () -> send(new FriendData.Answer(p.uuid(), true), "friend accept " + p.name());
            decline = () -> send(new FriendData.Answer(p.uuid(), false), "friend decline " + p.name());
        }
        if (total > 1)
            stripText = stripText.copy().append(Component.translatable("pwp_core.social.invite.more", total - 1));
        strip = Rect.of(content.x(), content.y(), content.w(), STRIP_H);
        Font f = PWPTheme.Fonts.display();
        Component no = Component.translatable("pwp_core.party.decline");
        Component yes = Component.translatable("pwp_core.party.accept");
        int wNo = f.width(no) + 2 * Spacing.SM;
        int wYes = f.width(yes) + 2 * Spacing.SM + 12;
        int bh = strip.h() - 4;
        stripButtonsW = wNo + wYes + 6;
        add(
                new UIButton(no, decline).style(UIButton.Style.GHOST),
                Rect.of(strip.right() - 2 - wNo, strip.y() + 2, wNo, bh));
        add(
                new UIButton(yes, accept).style(UIButton.Style.ACCENT).icon(UIIcon.CHECK),
                Rect.of(strip.right() - 4 - wNo - wYes, strip.y() + 2, wYes, bh));
        return true;
    }

    private int cardHeaderHeight(Font f, SocialRoster.Person p, int w) {
        return (f.width(p.name()) * 2 <= w ? 18 : f.lineHeight) + 2 * (f.lineHeight + 3);
    }

    private void buildCard(Rect r) {
        SocialRoster.Row row = selectedRow();
        if (row == null) return;
        SocialRoster.Person p = row.person();
        Font f = PWPTheme.Fonts.display();
        int y = r.y() + cardHeaderHeight(f, p, r.w()) + Spacing.SM;
        cardButtonsTop = y;
        if (p.me()) return; // себе — только подпись

        List<SocialMenu.Entry> menu = new ArrayList<>();
        for (SocialMenu.Entry e : SocialMenu.menuFor(viewer(), p.target(), capacity())) {
            if (e.item() != SocialMenu.Item.PROFILE || !profileMode()) menu.add(e); // в профиле — уже он
        }
        SocialMenu.Item primary = primaryOf(menu, row.group());
        Map<Block, List<SocialMenu.Entry>> blocks = new EnumMap<>(Block.class);
        SocialMenu.Entry primaryEntry = null;
        for (SocialMenu.Entry e : menu) {
            if (primaryEntry == null && e.item() == primary && e.enabled()) {
                primaryEntry = e;
                continue;
            }
            blocks.computeIfAbsent(blockOf(e.item()), k -> new ArrayList<>()).add(e);
        }
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        int linksTop = r.bottom() - bh;
        if (primaryEntry != null) {
            entryButton(primaryEntry, p, Rect.of(r.x(), y, r.w(), bh + 2), true);
            y += bh + 2 + Spacing.XS;
        }
        for (Block b : new Block[] {Block.CONTACT, Block.PARTY, Block.FRIENDS, Block.CLAN}) {
            List<SocialMenu.Entry> es = blocks.get(b);
            if (es == null || es.isEmpty()) continue;
            // два в ряд — только если каждая подпись целиком влезает в половину (без «Закрыть чат кла…»)
            int half = (r.w() - Spacing.XS) / 2;
            int cols = 2;
            for (SocialMenu.Entry e : es) {
                int need = f.width(label(e, p))
                        + (iconOf(e) != null ? Spacing.ICON_SIZE + Spacing.XS : 0)
                        + 2 * Spacing.SM;
                if (need > half) cols = 1;
            }
            if (b != Block.CONTACT) {
                if (y + GROUP_H + bh > linksTop - Spacing.XS) break;
                headers.add(new Object[] {
                    Component.translatable("pwp_core.social.block." + b.name().toLowerCase(Locale.ROOT)),
                    r.x(),
                    y + 2,
                    r.w()
                });
                y += GROUP_H;
            }
            for (int i = 0; i < es.size(); i += cols) {
                if (y + bh > linksTop - Spacing.XS) break;
                int n = Math.min(cols, es.size() - i);
                int[] flex = new int[cols];
                for (int k = 0; k < cols; k++) flex[k] = Flow.flex(1);
                Rect[] cells = Flow.row(Rect.of(r.x(), y, r.w(), bh), Spacing.XS, Flow.Justify.START, flex);
                for (int k = 0; k < n; k++) entryButton(es.get(i + k), p, cells[k], false);
                y += bh + 2;
            }
            y += Spacing.XS;
        }
        List<SocialMenu.Entry> links = blocks.get(Block.LINKS);
        if (links != null && !links.isEmpty()) {
            Font font = PWPTheme.Fonts.display();
            int x = r.x();
            for (SocialMenu.Entry e : links) {
                Component label = label(e, p);
                int w = font.width(label) + 2 * Spacing.SM;
                UIButton btn = add(
                        new UIButton(label, () -> run(e, p)).style(UIButton.Style.GHOST), Rect.of(x, linksTop, w, bh));
                btn.setEnabled(e.enabled());
                x += w + Spacing.XS;
            }
        }
    }

    private void buildEmptyCard(Rect r) {
        Font f = PWPTheme.Fonts.display();
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        ClientParty.State ps = party();
        boolean partyBtn = ps.lobby() && !ps.inParty();
        boolean clanBtn = clan() == null;
        int buttons = bh + 2 + Spacing.XS + (partyBtn ? 2 * (bh + 2) : 0) + (clanBtn ? bh + 2 : 0);
        int lines = f.split(Component.translatable("pwp_core.social.empty.text"), Math.max(10, r.w()))
                .size();
        int textBottom = r.y() + 22 + lines * (f.lineHeight + PWPTheme.Text.LINE_GAP) + Spacing.SM;
        // кнопки не вылезают за карточку: не помещаются под текстом — прижаты к низу, текст режется по строкам
        int y = Math.min(textBottom, r.bottom() - buttons);
        cardButtonsTop = y;
        add(
                new UIButton(
                                Component.translatable("pwp_core.social.empty.add_friend"),
                                () -> go(SocialHub.Section.FRIENDS))
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.PROFILE),
                Rect.of(r.x(), y, r.w(), bh + 2));
        y += bh + 2 + Spacing.XS;
        if (partyBtn) {
            add(
                    new UIButton(
                                    Component.translatable("pwp_core.social.empty.party"),
                                    () -> send(new PartyData.Create(), "party create"))
                            .style(UIButton.Style.DARK)
                            .icon(UIIcon.SUPPORT),
                    Rect.of(r.x(), y, r.w(), bh));
            y += bh + 2;
            // «Ищу пати» (волна 3Б, M): виден друзьям и всем, кто видит вас в сети; в пати снимается сам
            boolean lfg = ps.lfg();
            add(
                    new UIButton(
                                    Component.translatable(lfg ? "pwp_core.social.lfg.off" : "pwp_core.social.lfg.on"),
                                    () -> send(new PartyData.Lfg(!lfg), "party lfg " + !lfg))
                            .style(lfg ? UIButton.Style.ACCENT : UIButton.Style.DARK)
                            .icon(UIIcon.STAR),
                    Rect.of(r.x(), y, r.w(), bh));
            y += bh + 2;
        }
        if (clanBtn) {
            add(
                    new UIButton(Component.translatable("pwp_core.social.empty.clan"), () -> go(SocialHub.Section.CLAN))
                            .style(UIButton.Style.DARK)
                            .icon(UIIcon.SHIELD),
                    Rect.of(r.x(), y, r.w(), bh));
        }
    }

    private void go(SocialHub.Section s) {
        if (preview) return;
        Minecraft.getInstance().setScreen(SocialHub.screen(s, parent));
    }

    private static SocialMenu.Item primaryOf(List<SocialMenu.Entry> menu, SocialRoster.Group g) {
        SocialMenu.Section sec =
                switch (g) {
                    case PARTY -> SocialMenu.Section.PARTY;
                    case CLAN -> SocialMenu.Section.CLAN;
                    case FRIENDS -> SocialMenu.Section.FRIENDS;
                    case RECENT -> SocialMenu.Section.RECENT;
                };
        SocialMenu.Item it = SocialMenu.primary(menu, sec);
        if (it != null && it != SocialMenu.Item.PROFILE) return it;
        for (SocialMenu.Item want : new SocialMenu.Item[] {
            SocialMenu.Item.MESSAGE, SocialMenu.Item.JOIN_GAME, SocialMenu.Item.PARTY_INVITE, SocialMenu.Item.FRIEND_ADD
        }) {
            for (SocialMenu.Entry e : menu) if (e.item() == want && e.enabled()) return want;
        }
        return null;
    }

    private static Block blockOf(SocialMenu.Item i) {
        return switch (i) {
            case MESSAGE, PROFILE, JOIN_GAME -> Block.CONTACT;
            case PARTY_INVITE, PARTY_REQUEST, PARTY_PROMOTE, PARTY_KICK -> Block.PARTY;
            case FRIEND_ADD, FRIEND_REMOVE -> Block.FRIENDS;
            case CLAN_INVITE, CLAN_ACTION -> Block.CLAN;
            default -> Block.LINKS;
        };
    }

    private static UIIcon iconOf(SocialMenu.Entry e) {
        return switch (e.item()) {
            case MESSAGE -> UIIcon.CHAT;
            case JOIN_GAME -> UIIcon.PLAY;
            case PARTY_INVITE, PARTY_REQUEST -> UIIcon.SUPPORT;
            case PARTY_PROMOTE -> UIIcon.STAR;
            case PARTY_KICK, FRIEND_REMOVE -> UIIcon.CLOSE;
            case FRIEND_ADD -> UIIcon.PROFILE;
            case CLAN_INVITE -> UIIcon.SHIELD;
            case CLAN_ACTION -> switch (e.clan().action()) {
                case PROMOTE -> UIIcon.STAR;
                case DEMOTE -> UIIcon.BACK;
                case MUTE, UNMUTE -> UIIcon.CHAT;
                case KICK -> UIIcon.CLOSE;
                default -> UIIcon.SHIELD;
            };
            default -> null;
        };
    }

    private Component label(SocialMenu.Entry e, SocialRoster.Person p) {
        if (confirmArmed(confirmId(e, p))) return Component.translatable("pwp_core.social.confirm_again");
        if (e.item() == SocialMenu.Item.CLAN_ACTION)
            return Component.translatable("pwp_core.clan.member." + PWPClanScreen.menuKey(e.clan()));
        return Component.translatable("pwp_core.social.menu." + e.item().name().toLowerCase(Locale.ROOT));
    }

    private void entryButton(SocialMenu.Entry e, SocialRoster.Person p, Rect r, boolean primary) {
        UIButton b = new UIButton(label(e, p), () -> run(e, p));
        boolean danger = e.item() == SocialMenu.Item.PARTY_KICK
                || (e.item() == SocialMenu.Item.CLAN_ACTION && e.clan().action() == ClanRules.Action.KICK);
        b.style(primary ? UIButton.Style.ACCENT : danger ? UIButton.Style.DANGER : UIButton.Style.DARK);
        UIIcon icon = iconOf(e);
        if (icon != null) b.icon(icon);
        add(b, r);
        b.setEnabled(e.enabled());
        if (!e.enabled() && e.reason() != null) {
            String key = e.item() == SocialMenu.Item.CLAN_ACTION
                    ? "pwp_core.clan.deny." + e.reason()
                    : "pwp_core.social.menu.deny." + e.reason();
            b.tooltip(UITooltip.Content.of(Component.translatable(key)));
        }
    }

    // ───────────────────────────── действия ─────────────────────────────

    private static String confirmId(SocialMenu.Entry e, SocialRoster.Person p) {
        return e.item().name() + (e.clan() != null ? e.clan().action().name() : "") + ":" + p.uuid();
    }

    private boolean confirmArmed(String id) {
        return id.equals(confirmKey) && net.minecraft.Util.getMillis() < confirmUntil;
    }

    /** Опасное — вторым нажатием в течение 3 с (кнопка пишет «Ещё раз»). */
    private boolean confirmed(String id) {
        if (confirmArmed(id)) {
            confirmKey = "";
            confirmUntil = 0;
            return true;
        }
        confirmKey = id;
        confirmUntil = net.minecraft.Util.getMillis() + CONFIRM_MS;
        status(Component.translatable("pwp_core.social.confirm_hint"), false);
        localVersion++;
        rebuildWidgets();
        return false;
    }

    private void run(SocialMenu.Entry e, SocialRoster.Person p) {
        String id = p.uuid();
        String name = p.name();
        Minecraft mc = Minecraft.getInstance();
        switch (e.item()) {
            case PROFILE -> {
                if (preview) LOG.info("[PWPUI] social: profile {} (preview)", name);
                else mc.setScreen(profile(this, id, name));
            }
            case MESSAGE -> {
                if (!preview) mc.setScreen(PWPFriendsScreen.chatWith(parent, id));
            }
            case JOIN_GAME -> send(new FriendData.JoinFriend(id), "join " + name);
            case PARTY_INVITE -> send(new PartyData.Invite(name), "party invite " + name);
            case PARTY_PROMOTE -> send(new PartyData.Promote(id), "party promote " + name);
            case PARTY_KICK -> {
                if (confirmed(confirmId(e, p))) send(new PartyData.Kick(id), "party kick " + name);
            }
            case FRIEND_ADD -> send(new FriendData.Request(name), "friend request " + name);
            case FRIEND_REMOVE -> {
                if (confirmed(confirmId(e, p))) send(new FriendData.Touch(id, "remove"), "friend remove " + name);
            }
            case CLAN_INVITE -> send(new ClanData.Invite(name), "clan invite " + name);
            case CLAN_ACTION -> {
                ClanRules.Action a = e.clan().action();
                String wire = a.name().toLowerCase(Locale.ROOT);
                if (a == ClanRules.Action.MUTE) go(SocialHub.Section.CLAN); // срок мута выбирают в составе клана
                else if (a == ClanRules.Action.KICK || a == ClanRules.Action.TRANSFER) {
                    if (confirmed(confirmId(e, p))) send(new ClanData.Member(id, wire), "clan " + wire + " " + name);
                } else send(new ClanData.Member(id, wire), "clan " + wire + " " + name);
            }
            case REPORT -> {
                if (!preview) mc.setScreen(new PWPCommunityScreen(this));
            }
            case BLOCK -> {
                if (confirmed(confirmId(e, p))) send(new FriendData.Block(id), "block " + name);
            }
            case UNBLOCK -> send(new FriendData.Touch(id, "unblock"), "unblock " + name);
            default -> {}
        }
    }

    // ───────────────────────────── рисунок ─────────────────────────────

    private int contentHeight() {
        int h = 0;
        SocialRoster.Group last = null;
        for (SocialRoster.Row r : rows) {
            if (r.group() != last) {
                h += GROUP_H + (last == null ? 0 : 4);
                last = r.group();
            }
            h += ROW_H;
        }
        return h;
    }

    private void clampScroll() {
        int max = Math.max(0, contentHeight() - (listRect.h() - 2 * Spacing.SM));
        scroll = Math.max(0, Math.min(scroll, max));
    }

    @Override
    protected void renderUnder(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Font font = PWPTheme.Fonts.display();
        if (strip.h() > 0 && stripText != null) {
            UIDraw.box(g, strip.x(), strip.y(), strip.w(), strip.h(), 2, Colors.SURFACE_DIM, Colors.ACCENT);
            int textRoom = strip.w() - 2 * Spacing.SM - stripButtonsW;
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, stripText, Math.max(20, textRoom)),
                    strip.x() + Spacing.SM,
                    strip.y() + (strip.h() - font.lineHeight) / 2 + 1,
                    PWPTheme.Text.BODY,
                    false);
        }
        UIDraw.box(g, listRect.x(), listRect.y(), listRect.w(), listRect.h(), 2, 0x33000000, Colors.BORDER);
        UIDraw.box(g, cardRect.x(), cardRect.y(), cardRect.w(), cardRect.h(), 2, 0x33000000, Colors.BORDER);
        if (profileMode()) renderProfile(g, font);
        else renderList(g, font, mouseX, mouseY);
        if (rows.isEmpty()) renderEmpty(g, font);
        else renderCard(g, font);
        for (Object[] h : headers) {
            UIPlayerRow.group(g, font, (int) h[1], (int) h[2], (int) h[3], (Component) h[0], -1);
        }
    }

    private void renderList(GuiGraphics g, Font font, int mx, int my) {
        hits.clear();
        Rect in = listRect.inset(Spacing.SM);
        if (rows.isEmpty()) {
            boolean loading = !preview && !friends().loaded();
            caption(
                    g,
                    font,
                    Component.translatable(loading ? "pwp_core.social.loading" : "pwp_core.social.empty.list"),
                    in,
                    PWPTheme.Text.MUTED);
            return;
        }
        g.enableScissor(in.x(), in.y(), in.right(), in.bottom());
        int y = in.y() - scroll;
        SocialRoster.Group last = null;
        ClientClan.Clan c = clan();
        for (SocialRoster.Row r : rows) {
            if (r.group() != last) {
                if (last != null) y += 4;
                if (y + GROUP_H > in.y() && y < in.bottom())
                    UIPlayerRow.group(g, font, in.x(), y + 2, in.w(), groupTitle(r.group()), groupCount(r.group()));
                y += GROUP_H;
                last = r.group();
            }
            Rect rr = Rect.of(in.x(), y, in.w(), ROW_H);
            if (rr.bottom() > in.y() && rr.y() < in.bottom()) {
                SocialRoster.Person p = r.person();
                boolean hover = rr.contains(mx, my) && in.contains(mx, my);
                UIPlayerRow.draw(g, font, rr, rowData(r, c), p.uuid().equalsIgnoreCase(selected), hover);
                hits.add(new Object[] {rr, p.uuid()});
            }
            y += ROW_H;
        }
        g.disableScissor();
    }

    /** Профиль слева: аватарка, ник, тег и клан, «проверен», титул, уровень, главные цифры, ранги ролей. */
    private void renderProfile(GuiGraphics g, Font font) {
        hits.clear();
        Rect in = listRect.inset(Spacing.SM);
        JsonObject o = profileJson();
        if (o == null || o.has("error") || !o.has("profile")) {
            Component c =
                    Component.translatable(o == null ? "pwp_core.gui.loading_profile" : "pwp_core.profile.unavailable");
            caption(g, font, c, in, PWPTheme.Text.MUTED);
            return;
        }
        PlayerProfileView.render(g, font, in, o, kindOf(profileUuid), whereOf(profileUuid));
    }

    /** «Где сейчас» — как у друзей и клана (те же источники); не друг и не соклановец — неизвестно. */
    private UIStatus.Kind kindOf(String uuid) {
        SocialRoster.Row r = rowOf(uuid);
        return r == null || r.person().presence() == null ? null : kind(r.person());
    }

    private Component whereOf(String uuid) {
        SocialRoster.Row r = rowOf(uuid);
        return r == null || r.person().presence() == null ? null : whereLong(r.person());
    }

    private SocialRoster.Row rowOf(String uuid) {
        for (SocialRoster.Row r : rows) if (r.person().uuid().equalsIgnoreCase(uuid)) return r;
        return null;
    }

    private Component groupTitle(SocialRoster.Group g) {
        if (g == SocialRoster.Group.PARTY) {
            ClientParty.State ps = party();
            return Component.translatable(
                    "pwp_core.social.group.party", ps.members().size(), ps.max());
        }
        return Component.translatable("pwp_core.social.group." + g.name().toLowerCase(Locale.ROOT));
    }

    private int groupCount(SocialRoster.Group g) {
        return g == SocialRoster.Group.PARTY || g == SocialRoster.Group.RECENT ? -1 : SocialRoster.count(rows, g);
    }

    private UIPlayerRow.Data rowData(SocialRoster.Row r, ClientClan.Clan c) {
        SocialRoster.Person p = r.person();
        String tag = p.clanRole() != null && c != null ? c.tag() : null;
        int rgb = c == null ? 0xFFFFFF : ClanLevels.rgb(c.progress().tagColor());
        Component role = null;
        if (r.group() == SocialRoster.Group.PARTY && p.partyLeader())
            role = Component.translatable("pwp_core.social.role.party_leader");
        else if (p.clanRole() != null && p.clanRole() != ClanRules.Role.MEMBER)
            role = Component.translatable(
                    "pwp_core.clan.role." + p.clanRole().name().toLowerCase(Locale.ROOT));
        return new UIPlayerRow.Data(
                kind(p), tag, rgb, p.name(), role, whereShort(p), p.presence() == Presence.MATCH, avatarOf(p));
    }

    /**
     * Аватарка строки ({@code Avatar}: вне боя — нашивка или нейтральный): своя — из своего профиля, чужая — если
     * профиль уже открывали; списки друзей и клана нашивок не несут — нейтральный значок.
     */
    private com.pwp.api.social.Avatar avatarOf(SocialRoster.Person p) {
        JsonObject prof = null;
        if (p.me() && !preview) {
            var mine = com.pwp.coreclient.PlayerData.get(java.util.UUID.fromString(myUuid()));
            prof = mine == null ? null : mine.data;
        } else {
            JsonObject o = p.uuid().equalsIgnoreCase(profileUuid) ? profileJson() : ClientProfiles.get(p.uuid());
            if (o != null && o.has("profile") && o.get("profile").isJsonObject()) prof = o.getAsJsonObject("profile");
        }
        String patch = prof != null && prof.has("patch") && prof.get("patch").isJsonPrimitive()
                ? prof.get("patch").getAsString()
                : "";
        return com.pwp.api.social.Avatar.choose(patch, "", false, false);
    }

    private static UIStatus.Kind kind(SocialRoster.Person p) {
        if (p.presence() == null) return UIStatus.Kind.OFFLINE;
        // та же форма точки, что на сайте и в лаунчере (WhereNow.dot)
        return UIStatus.Kind.valueOf(com.pwp.api.social.WhereNow.dot(
                com.pwp.api.social.WhereNow.parse(p.presence().name())));
    }

    private static Component mapName(String map) {
        String key = "gui.pwpwarfare.map.name." + map;
        return I18n.exists(key) ? Component.translatable(key) : Component.literal(map);
    }

    /** «где» в строке — та же строка статуса, что на сайте и в лаунчере (место, «Ищу пати»); неизвестно — ничего. */
    private static Component whereShort(SocialRoster.Person p) {
        if (p.presence() == null) return null;
        return ClientStatus.line(p.uuid(), p.presence().name(), p.map(), false);
    }

    /** «где» в карточке полностью: «В бою · Фаллуджа · Наступление · В пати 2/5 · Ищу пати». */
    private static Component whereLong(SocialRoster.Person p) {
        if (p.presence() == null) return Component.translatable("pwp_core.social.status.unknown");
        return ClientStatus.line(p.uuid(), p.presence().name(), p.map(), true);
    }

    private void renderCard(GuiGraphics g, Font font) {
        SocialRoster.Row row = selectedRow();
        Rect r = cardRect.inset(Spacing.SM);
        if (row == null) {
            caption(g, font, Component.translatable("pwp_core.social.card.pick"), r, PWPTheme.Text.MUTED);
            return;
        }
        SocialRoster.Person p = row.person();
        int y = r.y();
        boolean big = font.width(p.name()) * 2 <= r.w();
        if (big) {
            g.pose().pushPose();
            g.pose().translate(r.x(), y, 0);
            g.pose().scale(2F, 2F, 1F);
            g.drawString(font, p.name(), 0, 0, PWPTheme.Text.HEADING, true);
            g.pose().popPose();
            y += 18;
        } else {
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, Component.literal(p.name()), r.w()),
                    r.x(),
                    y,
                    PWPTheme.Text.HEADING,
                    true);
            y += font.lineHeight;
        }
        y += 3;
        ClientClan.Clan c = clan();
        int x = r.x();
        if (p.clanRole() != null && c != null) {
            String tag = "[" + c.tag() + "]";
            g.drawString(font, tag, x, y, ClanLevels.rgb(c.progress().tagColor()) | 0xFF000000, true);
            x += font.width(tag) + 4;
            Component rest = Component.translatable(
                            "pwp_core.clan.role." + p.clanRole().name().toLowerCase(Locale.ROOT))
                    .append(" · ")
                    .append(c.name()); // роль первой: длинное имя клана режется, роль — нет
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, rest, Math.max(10, r.right() - x)),
                    x,
                    y,
                    PWPTheme.Text.CAPTION,
                    false);
        } else {
            String k = p.me()
                    ? "self"
                    : p.friend() ? "friend" : row.group() == SocialRoster.Group.RECENT ? "recent" : "player";
            UIDraw.text(
                    g,
                    font,
                    Component.translatable("pwp_core.social.card.kind." + k),
                    x,
                    y,
                    PWPTheme.Text.CAPTION,
                    false);
        }
        y += font.lineHeight + 3;
        UIStatus.dot(g, kind(p), r.x(), y + 1);
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, whereLong(p), r.w() - UIStatus.DOT - 4),
                r.x() + UIStatus.DOT + 4,
                y,
                p.presence() == Presence.MATCH ? Colors.ACCENT_SOFT : PWPTheme.Text.MUTED,
                false);
        if (p.me()) {
            Rect cap = Rect.of(r.x(), cardButtonsTop, r.w(), r.bottom() - cardButtonsTop);
            caption(g, font, Component.translatable("pwp_core.social.card.self"), cap, PWPTheme.Text.MUTED);
        }
    }

    private void renderEmpty(GuiGraphics g, Font font) {
        Rect r = cardRect.inset(Spacing.SM);
        g.pose().pushPose();
        g.pose().translate(r.x(), r.y(), 0);
        g.pose().scale(2F, 2F, 1F);
        g.drawString(font, Component.translatable("pwp_core.social.empty.title"), 0, 0, PWPTheme.Text.HEADING, true);
        g.pose().popPose();
        Rect text = Rect.of(r.x(), r.y() + 22, r.w(), cardButtonsTop - r.y() - 22 - Spacing.XS);
        caption(g, font, Component.translatable("pwp_core.social.empty.text"), text, PWPTheme.Text.CAPTION);
    }

    // ───────────────────────────── ввод ─────────────────────────────

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        if (button == 0 && listRect.inset(Spacing.SM).contains((int) mx, (int) my)) {
            for (Object[] h : hits) {
                if (((Rect) h[0]).contains((int) mx, (int) my)) {
                    String u = (String) h[1];
                    if (!u.equalsIgnoreCase(selected)) {
                        selected = u;
                        confirmKey = "";
                        UISound.click();
                        localVersion++;
                        rebuildWidgets();
                    }
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (listRect.contains((int) mx, (int) my)) {
            scroll -= (int) Math.round(delta * ROW_H * 2);
            clampScroll();
            return true;
        }
        return super.mouseScrolled(mx, my, delta);
    }
}
