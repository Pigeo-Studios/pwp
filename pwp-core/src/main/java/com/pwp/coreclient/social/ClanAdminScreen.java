package com.pwp.coreclient.social;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.pwp.api.security.AccessLevel;
import com.pwp.api.social.ClanAdminRules;
import com.pwp.api.social.ClanAdminRules.Op;
import com.pwp.api.social.ClanRules;
import com.pwp.coreclient.admin.AdminPanel;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.ClanAdmin;
import com.pwp.coreclient.network.data.ClientDataResponses;
import com.pwp.coreclient.network.data.DataRequest;
import com.pwp.coreclient.network.data.DataRequests;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UIScrollList;
import com.pwp.coreclient.ui.UITabs;
import com.pwp.coreclient.ui.UITextField;
import com.pwp.coreclient.ui.UITooltip;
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
 * «Кланы» для модерации ({@code docs/CLAN_ROLES_PLAN.md} §3): слева поиск по тегу/имени, справа карточка клана —
 * состав с ролями и мутами или журнал целиком, поле причины и действия. Уровень на кнопку — {@link
 * ClanAdminRules#required}: сверх уровня кнопка серая с подсказкой «нужен ADMIN». Причину и права проверяют сервер
 * ({@link ClanAdmin.Act} через {@code AdminAction}) и core. Превью: {@code /pwpui open core.clan_admin}.
 */
@OnlyIn(Dist.CLIENT)
public class ClanAdminScreen extends SocialScreen {
    private static final Logger LOG = LoggerFactory.getLogger(ClanAdminScreen.class);
    private static final int ROW_H = 16;
    private static final long CONFIRM_MS = 3000;
    /** Срок мута модерацией (час; снять — та же кнопка). */
    private static final int MUTE_MINUTES = 60;

    record Row(long id, String tag, String name, int members, boolean frozen, boolean disbanded) {}

    record Member(String uuid, String name, String role, long mutedUntil) {
        ClanRules.Role roleEnum() {
            return ClanRules.Role.of(role);
        }
    }

    record Card(
            long id,
            String tag,
            String name,
            String description,
            String motd,
            int level,
            boolean frozen,
            String frozenReason,
            boolean disbanded,
            String pendingTag,
            String pendingName,
            List<Member> members,
            List<ClientClan.JournalLine> journal) {}

    private static volatile List<Row> rows = List.of();
    private static volatile Card card;
    private static volatile int version;
    private static volatile Component lastResult = Component.empty();
    private static volatile boolean lastOk;
    private static boolean listening;

    private final UITextField search = new UITextField(Component.translatable("pwp_core.clan_admin.search_hint"), 24);
    private final UITextField reason =
            new UITextField(Component.translatable("pwp_core.clan_admin.reason_hint"), ClanAdminRules.REASON_MAX);
    private final UITextField tagField = new UITextField(Component.translatable("pwp_core.clan.tag_hint"), 5);
    private final UITextField nameField = new UITextField(Component.translatable("pwp_core.clan.name_hint"), 24);
    private final UITextField leaderField =
            new UITextField(Component.translatable("pwp_core.clan_admin.leader_hint"), 16);

    private long selectedClan;
    private String selectedMember = "";
    private boolean journalTab;
    private String confirmKey = "";
    private long confirmUntil;
    private int shownResult;
    private boolean searched;

    private List<Row> previewRows;
    private Card previewCard;
    private AccessLevel previewLevel;

    private Rect headRect = Rect.of(0, 0, 0, 0);
    private Rect captionRect = Rect.of(0, 0, 0, 0);
    private Component caption = Component.empty();

    public ClanAdminScreen(Screen parent) {
        this(parent, false);
    }

    private ClanAdminScreen(Screen parent, boolean preview) {
        super(Component.translatable("pwp_core.clan_admin.title"), parent, preview);
        search.onEnter(this::doSearch);
        listen();
    }

    /** Превью: модератор (ADMIN-кнопки серые) смотрит замороженный клан с заявкой на переименование. */
    public static ClanAdminScreen preview(boolean longNames) {
        ClanAdminScreen s = new ClanAdminScreen(null, true);
        s.previewRows = List.of(
                new Row(7, "ВДВ", longNames ? "Голубиные войска особого н" : "Голубиные войска", 6, true, false),
                new Row(9, "RU1", "Первый батальон", 41, false, false),
                new Row(3, "OLD", "Старый клан", 0, false, true));
        ClientClan.State st = ClientClan.fixtureLeader(longNames);
        List<Member> members = new ArrayList<>();
        for (ClientClan.Member m : st.clan().members())
            members.add(new Member(m.uuid(), m.name(), m.role(), m.mutedUntil()));
        s.previewCard = new Card(
                7,
                "ВДВ",
                st.clan().name(),
                st.clan().description(),
                st.clan().manage().motd(),
                3,
                true,
                "оскорбительное описание",
                false,
                "VDV",
                "Голубиные войска",
                members,
                ClientClan.fixtureJournal());
        s.selectedClan = 7;
        s.selectedMember = members.get(3).uuid();
        s.previewLevel = AccessLevel.MODERATOR;
        s.reason.value("оскорбления в описании");
        return s;
    }

    private static void listen() {
        if (listening) return;
        listening = true;
        ClientDataResponses.listen((type, json) -> {
            try {
                if (ClanAdmin.SEARCH.equals(type)) {
                    List<Row> r = parseRows(JsonParser.parseString(json).getAsJsonObject());
                    Minecraft.getInstance().execute(() -> {
                        rows = r;
                        version++;
                    });
                } else if (ClanAdmin.CARD.equals(type)) {
                    Card c = parseCard(JsonParser.parseString(json).getAsJsonObject());
                    Minecraft.getInstance().execute(() -> {
                        card = c;
                        version++;
                    });
                } else if (DataRequests.ACTION_RESULT.equals(type)) {
                    JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                    if (!str(o, "action").startsWith(ClanAdmin.ACTION_PREFIX)) return;
                    boolean ok = o.has("success") && o.get("success").getAsBoolean();
                    String err = str(o, "error");
                    Minecraft.getInstance().execute(() -> {
                        lastOk = ok;
                        lastResult = ok ? Component.translatable("pwp_core.clan_admin.done") : errorText(err);
                        version++;
                    });
                }
            } catch (JsonParseException | IllegalStateException | UnsupportedOperationException e) {
                LOG.warn("Модерация кланов: битый ответ {}", type, e);
            }
        });
    }

    /** Ошибка: код core ({@code reason_required}…) → {@code pwp_core.clan.deny.<код>}, ключ — как есть. */
    private static Component errorText(String err) {
        if (I18n.exists(err)) return Component.translatable(err);
        String key = "pwp_core.clan.deny." + err;
        return I18n.exists(key) ? Component.translatable(key) : Component.translatable("pwp_core.clan.deny.unknown");
    }

    private static List<Row> parseRows(JsonObject o) {
        List<Row> out = new ArrayList<>();
        for (JsonElement e : arr(o, "data")) {
            JsonObject x = e.getAsJsonObject();
            out.add(new Row(
                    lng(x, "id"),
                    str(x, "tag"),
                    str(x, "name"),
                    (int) lng(x, "members"),
                    bool(x, "frozen"),
                    bool(x, "disbanded")));
        }
        return out;
    }

    private static Card parseCard(JsonObject o) {
        if (o.has("error")) return null;
        List<Member> members = new ArrayList<>();
        for (JsonElement e : arr(o, "members")) {
            JsonObject x = e.getAsJsonObject();
            members.add(new Member(str(x, "uuid"), str(x, "name"), str(x, "role"), lng(x, "mutedUntil")));
        }
        List<ClientClan.JournalLine> journal = new ArrayList<>();
        for (JsonElement e : arr(o, "journal")) {
            JsonObject x = e.getAsJsonObject();
            journal.add(new ClientClan.JournalLine(
                    str(x, "kind"), str(x, "actor"), str(x, "target"), str(x, "detail"), lng(x, "at")));
        }
        return new Card(
                lng(o, "id"),
                str(o, "tag"),
                str(o, "name"),
                str(o, "description"),
                str(o, "motd"),
                (int) lng(o, "level"),
                bool(o, "frozen"),
                str(o, "frozenReason"),
                bool(o, "disbanded"),
                str(o, "pendingTag"),
                str(o, "pendingName"),
                members,
                journal);
    }

    private static JsonArray arr(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonArray() ? o.getAsJsonArray(k) : new JsonArray();
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    private static long lng(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsLong() : 0;
    }

    private static boolean bool(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() && e.getAsBoolean();
    }

    private List<Row> list() {
        return previewRows != null ? previewRows : rows;
    }

    private Card current() {
        Card c = previewCard != null ? previewCard : card;
        return c != null && c.id() == selectedClan ? c : null;
    }

    private ClanAdminRules.Level level() {
        return ClanAdmin.levelOf(previewLevel != null ? previewLevel : AdminPanel.level());
    }

    @Override
    protected int dataVersion() {
        return previewRows != null ? 0 : version;
    }

    @Override
    protected void onTick() {
        if (!searched) {
            searched = true;
            doSearch();
        }
    }

    private void doSearch() {
        if (preview || Minecraft.getInstance().getConnection() == null) return;
        JsonObject q = new JsonObject();
        q.addProperty("q", search.value().trim());
        PacketHandler.INSTANCE.sendToServer(new DataRequest(ClanAdmin.SEARCH, q.toString()));
    }

    private void requestCard(long id) {
        if (preview || Minecraft.getInstance().getConnection() == null) return;
        JsonObject q = new JsonObject();
        q.addProperty("id", id);
        PacketHandler.INSTANCE.sendToServer(new DataRequest(ClanAdmin.CARD, q.toString()));
    }

    @Override
    protected void build(Rect r) {
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        headRect = Rect.of(0, 0, 0, 0);
        captionRect = Rect.of(0, 0, 0, 0);
        if (previewRows == null
                && shownResult != version
                && !lastResult.getString().isEmpty()) {
            shownResult = version;
            status(lastResult, lastOk);
        }
        // карточке — больше места: в ней ряды по 4–5 кнопок действий (список кланов — только тег и имя)
        Rect[] cols = Flow.row(r, Spacing.SM, Flow.Justify.START, Flow.flex(2), Flow.flex(7));
        buildList(cols[0], bh);
        Card c = current();
        if (c == null) {
            captionRect = cols[1];
            caption = Component.translatable(selectedClan == 0 ? "pwp_core.clan_admin.pick" : "pwp_core.clan.loading");
            return;
        }
        buildCard(cols[1], c, bh);
    }

    private void buildList(Rect r, int bh) {
        Rect[] top = Flow.row(Rect.of(r.x(), r.y(), r.w(), bh), Spacing.XS, Flow.Justify.START, Flow.flex(1), bh);
        add(search, top[0]);
        add(
                        new UIButton(Component.empty(), this::doSearch)
                                .style(UIButton.Style.DARK)
                                .icon(UIIcon.INFO),
                        top[1])
                .tooltip(UITooltip.Content.of(Component.translatable("pwp_core.clan.find")));
        Rect listR = Rect.of(r.x(), top[0].bottom() + Spacing.XS, r.w(), r.h() - bh - Spacing.XS);
        UIScrollList<Row> l = new UIScrollList<>(listR.x(), listR.y(), listR.w(), listR.h(), ROW_H, this::row);
        l.setItems(list());
        for (int i = 0; i < list().size(); i++) if (list().get(i).id() == selectedClan) l.select(i);
        l.onSelect(x -> {
            selectedClan = x.id();
            selectedMember = "";
            requestCard(x.id());
            rebuildWidgets();
        });
        layer.add(l);
        if (list().isEmpty()) {
            captionRect = listR;
            caption = Component.translatable("pwp_core.clan.list_empty");
        }
    }

    private void buildCard(Rect r, Card c, int bh) {
        Font font = Minecraft.getInstance().font;
        headRect = Rect.of(r.x(), r.y(), r.w(), font.lineHeight * 2 + Spacing.XS);
        int y = headRect.bottom() + Spacing.XS;
        List<Component> labels = List.of(
                Component.translatable("pwp_core.clan.tab.members"),
                Component.translatable("pwp_core.clan.tab.journal"));
        UITabs tabs = new UITabs(r.x(), y, r.w(), labels, i -> {
            journalTab = i == 1;
            rebuildWidgets();
        });
        tabs.select(journalTab ? 1 : 0, false);
        layer.add(tabs);
        y += Spacing.BUTTON_TAB_HEIGHT + Spacing.XS;
        boolean admin = level() != null && level().atLeast(ClanAdminRules.Level.ADMIN);
        int rowsBelow = 3 + (c.disbanded() || admin || !c.pendingTag().isEmpty() ? 1 : 0);
        Rect listR = Rect.of(r.x(), y, r.w(), Math.max(ROW_H * 2, r.bottom() - y - rowsBelow * (bh + Spacing.XS)));
        if (journalTab) {
            UIScrollList<ClientClan.JournalLine> l =
                    new UIScrollList<>(listR.x(), listR.y(), listR.w(), listR.h(), ROW_H, this::journalRow);
            l.setItems(c.journal());
            layer.add(l);
        } else {
            UIScrollList<Member> l =
                    new UIScrollList<>(listR.x(), listR.y(), listR.w(), listR.h(), ROW_H, this::memberRow);
            l.setItems(c.members());
            for (int i = 0; i < c.members().size(); i++)
                if (c.members().get(i).uuid().equals(selectedMember)) l.select(i);
            l.onSelect(m -> {
                selectedMember = m.uuid();
                rebuildWidgets();
            });
            layer.add(l);
        }
        y = listR.bottom() + Spacing.XS;
        add(reason, Rect.of(r.x(), y, r.w(), bh));
        y += bh + Spacing.XS;
        Member sel = null;
        for (Member m : c.members()) if (m.uuid().equals(selectedMember)) sel = m;
        buildMemberRow(Rect.of(r.x(), y, r.w(), bh), c, sel);
        y += bh + Spacing.XS;
        buildClanRow(Rect.of(r.x(), y, r.w(), bh), c);
        y += bh + Spacing.XS;
        if (rowsBelow > 3) buildExtraRow(Rect.of(r.x(), y, r.w(), bh), c, admin);
    }

    /** Над выбранным бойцом: исключить, мут на час / снять, две другие роли, сделать главой. */
    private void buildMemberRow(Rect r, Card c, Member sel) {
        if (sel == null || c.disbanded()) {
            captionRect = r;
            caption = Component.translatable(c.disbanded() ? "pwp_core.clan_admin.gone" : "pwp_core.clan.member.pick");
            return;
        }
        ClanRules.Role role = sel.roleEnum();
        List<ClanRules.Role> others = new ArrayList<>();
        for (ClanRules.Role x :
                new ClanRules.Role[] {ClanRules.Role.MEMBER, ClanRules.Role.OFFICER, ClanRules.Role.DEPUTY})
            if (x != role) others.add(x);
        boolean muted = sel.mutedUntil() > System.currentTimeMillis();
        // ширина кнопки — по подписи (раньше поровну: «Исключ…», «Замест…», «Сдела…»)
        List<Component> labels = new ArrayList<>();
        labels.add(Component.translatable("pwp_core.clan_admin.kick"));
        labels.add(Component.translatable(muted ? "pwp_core.clan_admin.unmute" : "pwp_core.clan_admin.mute"));
        for (ClanRules.Role to : others) labels.add(Component.translatable(to.labelKey()));
        labels.add(Component.translatable("pwp_core.clan_admin.make_leader"));
        Rect[] a = Flow.row(r, Spacing.XS, Flow.Justify.START, weights(labels));
        String nick = sel.name();
        opButton(
                        a[0],
                        "kick",
                        UIIcon.CLOSE,
                        Op.KICK,
                        role,
                        true,
                        () -> act(c, Op.KICK, sel.uuid(), "", 0, "", "", false))
                .style(UIButton.Style.DANGER);
        opButton(
                a[1],
                muted ? "unmute" : "mute",
                UIIcon.CHAT,
                Op.MUTE,
                role,
                false,
                () -> act(c, Op.MUTE, sel.uuid(), "", muted ? 0 : MUTE_MINUTES, "", "", false));
        for (int i = 0; i < others.size(); i++) {
            ClanRules.Role to = others.get(i);
            UIButton b = add(
                    new UIButton(
                                    Component.translatable(to.labelKey()),
                                    () -> run(
                                            "role" + sel.uuid() + to,
                                            false,
                                            () -> act(c, Op.SET_ROLE, sel.uuid(), to.name(), 0, "", "", false)))
                            .style(UIButton.Style.DARK)
                            .icon(UIIcon.STAR),
                    a[2 + i]);
            gate(b, Op.SET_ROLE, role == ClanRules.Role.LEADER ? role : null, "pwp_core.clan_admin.role_tip", nick);
        }
        opButton(
                a[2 + others.size()],
                "make_leader",
                UIIcon.SHIELD,
                Op.SET_LEADER,
                role,
                true,
                () -> act(c, Op.SET_LEADER, sel.uuid(), "", 0, "", "", false));
    }

    /** Над кланом: сбросить тексты, цвет, заморозить/разморозить, распустить. */
    private void buildClanRow(Rect r, Card c) {
        if (c.disbanded()) {
            captionRect = r;
            caption = Component.translatable("pwp_core.clan_admin.restore_hint");
            return;
        }
        Rect[] a = Flow.row(
                r,
                Spacing.XS,
                Flow.Justify.START,
                weights(List.of(
                        Component.translatable("pwp_core.clan_admin.reset_text"),
                        Component.translatable("pwp_core.clan_admin.reset_color"),
                        Component.translatable(
                                c.frozen() ? "pwp_core.clan_admin.unfreeze" : "pwp_core.clan_admin.freeze"),
                        Component.translatable("pwp_core.clan_admin.disband"))));
        opButton(
                a[0],
                "reset_text",
                UIIcon.NEWS,
                Op.RESET_TEXT,
                null,
                false,
                () -> act(c, Op.RESET_TEXT, "", "", 0, "", "", false));
        opButton(
                a[1],
                "reset_color",
                UIIcon.SLIDERS,
                Op.RESET_COLOR,
                null,
                false,
                () -> act(c, Op.RESET_COLOR, "", "", 0, "", "", false));
        opButton(
                a[2],
                c.frozen() ? "unfreeze" : "freeze",
                UIIcon.WARNING,
                Op.FREEZE,
                null,
                false,
                () -> act(c, Op.FREEZE, "", "", 0, "", "", !c.frozen()));
        opButton(
                        a[3],
                        "disband",
                        UIIcon.CLOSE,
                        Op.DISBAND,
                        null,
                        true,
                        () -> act(c, Op.DISBAND, "", "", 0, "", "", false))
                .style(UIButton.Style.DANGER);
    }

    /** Переименование: решение по заявке (MODERATOR+) или сразу (ADMIN+); распущенный — восстановить (OWNER). */
    private void buildExtraRow(Rect r, Card c, boolean admin) {
        if (c.disbanded()) {
            int bw = Math.max(70, Math.min(Spacing.BUTTON_WIDTH, r.w() / 3));
            Rect[] a = Flow.row(r, Spacing.XS, Flow.Justify.START, Flow.flex(1), bw);
            add(leaderField, a[0]);
            opButton(
                    a[1],
                    "restore",
                    UIIcon.REPLAY,
                    Op.RESTORE,
                    null,
                    true,
                    () -> act(c, Op.RESTORE, "", "", 0, "", leaderField.value().trim(), false));
            return;
        }
        if (!c.pendingTag().isEmpty() && !admin) {
            Rect[] a = Flow.row(r, Spacing.XS, Flow.Justify.START, Flow.flex(1), Flow.flex(1));
            opButton(
                    a[0],
                    "accept_rename",
                    UIIcon.CHECK,
                    Op.DECIDE_RENAME,
                    null,
                    false,
                    () -> act(c, Op.DECIDE_RENAME, "", "", 0, "", "", true));
            opButton(
                    a[1],
                    "deny_rename",
                    UIIcon.CLOSE,
                    Op.DECIDE_RENAME,
                    null,
                    false,
                    () -> act(c, Op.DECIDE_RENAME, "", "", 0, "", "", false));
            return;
        }
        int bw = Math.max(70, Math.min(Spacing.BUTTON_WIDTH, r.w() / 4));
        Rect[] a = Flow.row(r, Spacing.XS, Flow.Justify.START, Flow.flex(1), Flow.flex(2), bw);
        if (tagField.value().isEmpty()) tagField.value(c.pendingTag().isEmpty() ? c.tag() : c.pendingTag());
        if (nameField.value().isEmpty()) nameField.value(c.pendingTag().isEmpty() ? c.name() : c.pendingName());
        add(tagField, a[0]);
        add(nameField, a[1]);
        opButton(
                a[2],
                "rename",
                UIIcon.SETTINGS,
                Op.FORCE_RENAME,
                null,
                false,
                () -> act(
                        c,
                        Op.FORCE_RENAME,
                        "",
                        "",
                        0,
                        tagField.value().trim(),
                        nameField.value().trim(),
                        false));
    }

    /** Вес гибкой ширины по подписи кнопки: подпись + поля (иконка уступает место тексту, см. UIButton). */
    private int[] weights(List<Component> labels) {
        int[] out = new int[labels.size()];
        for (int i = 0; i < out.length; i++) {
            // по самому длинному слову: двусловная подпись переносится на две строки (UIButton), слово — нет
            int longest = 0;
            for (String word : labels.get(i).getString().split(" +")) longest = Math.max(longest, font.width(word));
            out[i] = Flow.flex(longest + 2 * Spacing.MD);
        }
        return out;
    }

    /** Кнопка действия: подпись {@code pwp_core.clan_admin.<key>}, серая сверх уровня; опасное — двойным щелчком. */
    private UIButton opButton(
            Rect r, String key, UIIcon icon, Op op, ClanRules.Role target, boolean dangerous, Runnable run) {
        boolean confirming = dangerous
                && confirmKey.equals(key + selectedClan + selectedMember)
                && confirmUntil > net.minecraft.Util.getMillis();
        UIButton b = add(
                new UIButton(
                                Component.translatable(
                                        confirming ? "pwp_core.clan.confirm" : "pwp_core.clan_admin." + key),
                                () -> run(key + selectedClan + selectedMember, dangerous, run))
                        .style(UIButton.Style.DARK)
                        .icon(icon),
                r);
        gate(b, op, target, null, null);
        return b;
    }

    /** Серая кнопка с причиной: уровня мало («нужен ADMIN») или цель не та (главу — через «сделать главой»). */
    private void gate(UIButton b, Op op, ClanRules.Role target, String tipKey, String tipArg) {
        String d = ClanAdminRules.deny(
                level(), op, target == null && needsTarget(op) ? ClanRules.Role.MEMBER : target, "...");
        b.setEnabled(d == null);
        if (d == null) {
            if (tipKey != null) b.tooltip(UITooltip.Content.of(Component.translatable(tipKey, tipArg)));
            return;
        }
        Component why = d.equals("no_permission")
                ? Component.translatable(
                        "pwp_core.clan_admin.need_level",
                        ClanAdminRules.required(op).name().toUpperCase(Locale.ROOT))
                : Component.translatable("pwp_core.clan.deny." + d);
        b.tooltip(UITooltip.Content.of(why));
    }

    private static boolean needsTarget(Op op) {
        return op == Op.KICK || op == Op.MUTE || op == Op.SET_ROLE || op == Op.SET_LEADER;
    }

    private void run(String key, boolean dangerous, Runnable action) {
        long now = net.minecraft.Util.getMillis();
        if (dangerous && !(key.equals(confirmKey) && now < confirmUntil)) {
            confirmKey = key;
            confirmUntil = now + CONFIRM_MS;
            status(Component.translatable("pwp_core.clan.confirm_hint"), false);
            rebuildWidgets();
            return;
        }
        confirmKey = "";
        confirmUntil = 0;
        action.run();
        rebuildWidgets();
    }

    private void act(Card c, Op op, String target, String role, int minutes, String tag, String name, boolean on) {
        String why = reason.value().trim();
        // причина обязательна — подсказать сразу, сервер и core проверят ещё раз
        if (ClanAdminRules.needsReason(op) && why.length() < ClanAdminRules.REASON_MIN) {
            status(Component.translatable("pwp_core.clan.deny.reason_required"), false);
            reason.focus();
            return;
        }
        if (preview) {
            LOG.info("[PWPUI] clan_admin: {} {} {} (preview — без пакета)", op.id(), c.tag(), target);
            return;
        }
        PacketHandler.INSTANCE.sendToServer(
                new ClanAdmin.Act(c.id(), op.id(), target, role, minutes, tag, name, on, why));
    }

    private void row(GuiGraphics g, Row x, int px, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (sel || hover) g.fill(px, y, px + w, y + h, sel ? Styles.Control.BG_SELECTED : Styles.Control.BG_HOVER);
        int cy = y + (h - font.lineHeight) / 2 + 1;
        Component tag = Component.literal("[" + x.tag() + "]");
        int tw = font.width(tag) + Spacing.XS;
        int color = x.disbanded() ? PWPTheme.Text.MUTED : x.frozen() ? Colors.DANGER : Colors.ACCENT;
        UIDraw.text(g, font, tag, px + 4, cy, color, false);
        Component count = Component.literal(String.valueOf(x.members()));
        int cw = font.width(count);
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, Component.literal(x.name()), w - tw - cw - 12),
                px + 4 + tw,
                cy,
                x.disbanded() ? PWPTheme.Text.MUTED : PWPTheme.Text.BODY,
                false);
        UIDraw.text(g, font, count, px + w - cw - 4, cy, PWPTheme.Text.MUTED, false);
    }

    private void memberRow(GuiGraphics g, Member m, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (sel || hover) g.fill(x, y, x + w, y + h, sel ? Styles.Control.BG_SELECTED : Styles.Control.BG_HOVER);
        int cy = y + (h - font.lineHeight) / 2 + 1;
        Component role = Component.translatable("pwp_core.clan.role." + m.role().toLowerCase(Locale.ROOT));
        boolean muted = m.mutedUntil() > System.currentTimeMillis();
        int rw = font.width(role) + (muted ? 12 : 0);
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, Component.literal(m.name()), w - rw - 12),
                x + 4,
                cy,
                PWPTheme.Text.BODY,
                false);
        if (muted) UIDraw.icon(g, UIIcon.CHAT, x + w - rw - 4, y + (h - 8) / 2, 8, Colors.DANGER);
        boolean head = "LEADER".equals(m.role()) || "DEPUTY".equals(m.role());
        UIDraw.text(g, font, role, x + w - font.width(role) - 4, cy, head ? Colors.ACCENT : PWPTheme.Text.MUTED, false);
    }

    private void journalRow(
            GuiGraphics g, ClientClan.JournalLine f, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (hover) g.fill(x, y, x + w, y + h, Styles.Control.BG_HOVER);
        int cy = y + (h - font.lineHeight) / 2 + 1;
        Component t = com.pwp.api.social.ClanFeedText.of(f.kind(), f.actor(), f.target(), f.detail());
        // у событий модерации ника нет (он только в аудите), их видно красным
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, t, w - 8),
                x + 4,
                cy,
                f.kind().startsWith("admin_") ? Colors.DANGER : PWPTheme.Text.BODY,
                false);
    }

    @Override
    protected void renderUnder(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Font font = Minecraft.getInstance().font;
        Card c = current();
        if (c != null && headRect.w() > 0) {
            Component head = Component.literal("[" + c.tag() + "] ").append(Component.literal(c.name()));
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, head, headRect.w()),
                    headRect.x(),
                    headRect.y(),
                    PWPTheme.Text.HEADING,
                    false);
            Component sub;
            int color = PWPTheme.Text.MUTED;
            if (c.disbanded()) {
                sub = Component.translatable("pwp_core.clan_admin.status_disbanded");
            } else if (c.frozen()) {
                sub = Component.translatable("pwp_core.clan.frozen_banner", c.frozenReason());
                color = Colors.DANGER;
            } else if (!c.pendingTag().isEmpty()) {
                sub = Component.translatable("pwp_core.clan_admin.pending", c.pendingTag(), c.pendingName());
                color = Colors.ACCENT;
            } else {
                sub = Component.translatable(
                        "pwp_core.clan_admin.sub", c.level(), c.members().size(), c.motd());
            }
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, sub, headRect.w()),
                    headRect.x(),
                    headRect.y() + font.lineHeight + 2,
                    color,
                    false);
        }
        if (captionRect.w() > 0) caption(g, font, caption, captionRect, PWPTheme.Text.MUTED);
    }
}
