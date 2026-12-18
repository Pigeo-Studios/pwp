package com.pwp.coreclient.admin;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.pwp.api.moderation.PunishTemplates;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.ModerationAction;
import com.pwp.coreclient.network.data.StaffData;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIModal;
import com.pwp.coreclient.ui.UIScrollList;
import com.pwp.coreclient.ui.UISegmented;
import com.pwp.coreclient.ui.UITextField;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Вкладка F6 «Персонал» (docs/STAFF_PLAN.md §8, вариант B «очередь + карточка»): сверху — поиск игрока (в сети или
 * любой аккаунт core) и разделы по праву: «Игрок», «Смена», «Журнал», «Права». «Игрок»: слева — кто в сети, справа —
 * карточка (роль, бан, в сети ли, история наказаний, заметки, подсказка ступени шаблона) и кнопки действий реестра
 * {@code StaffActions}, разложенные по группам; кнопка открывает форму из описаний полей, опасное — с
 * подтверждением. Что показывать, решает сервер (тип {@code staffActions}), и он же проверяет право при выполнении.
 */
@OnlyIn(Dist.CLIENT)
public class StaffTab implements AdminTab {
    private static final Logger LOG = LoggerFactory.getLogger(StaffTab.class);
    private static final int POLL_TICKS = 60;
    private static final int ROW_H = 18;
    private static final int HISTORY_MAX = 8;
    private static final int NOTES_MAX = 5;

    enum Section {
        PLAYER("pwp_core.staff.section.player"),
        SHIFT("pwp_core.staff.section.shift"),
        LOG("pwp_core.staff.section.log"),
        PERMS("pwp_core.staff.section.perms");

        final String key;

        Section(String key) {
            this.key = key;
        }
    }

    /** Поле формы действия (как прислал сервер). */
    record FieldSpec(String name, String type, long min, long max, boolean optional, List<String> options) {}

    /** Действие из реестра: id, группа права, опасное, нужен ли игрок в сети, поля. */
    record ActionSpec(
            String id, String group, boolean dangerous, boolean online, boolean player, List<FieldSpec> fields) {}

    private final List<ActionSpec> actions = new ArrayList<>();
    private final Set<String> perms = new HashSet<>();
    private final Map<String, String> table = new LinkedHashMap<>();
    private final List<String> online = new ArrayList<>();
    private String role = "PLAYER";
    private Section section = Section.PLAYER;

    private JsonObject card;
    private String selected = "";
    private boolean cardLoading;
    private JsonObject summary;
    private JsonArray audit;
    private JsonArray catalog;

    /** Открытая форма действия и значения её полей. */
    private ActionSpec form;

    private final Map<String, String> values = new LinkedHashMap<>();
    private final Map<String, UITextField> inputs = new LinkedHashMap<>();

    private final UITextField search = new UITextField(Component.translatable("pwp_core.staff.search"), 16);
    private UIScrollList<String> list;
    private AdminBackend backend;
    private Host host;
    private int ticks;

    /** Только галерея: открыть форму этого действия в превью (снимок формы). */
    public static String previewForm;

    public StaffTab() {
        this(null);
    }

    /** Превью ({@code /pwpui}): фикстура вместо сервера. */
    public StaffTab(JsonObject fixture) {
        search.onEnter(this::find);
        if (fixture != null) {
            acceptActions(fixture.getAsJsonObject("actions"));
            card = fixture.getAsJsonObject("card");
            selected = str(card, "name");
            for (JsonElement e : fixture.getAsJsonArray("online")) online.add(e.getAsString());
            summary = fixture.getAsJsonObject("summary");
            audit = fixture.getAsJsonArray("audit");
            if (previewForm != null) {
                Map<String, String> pre = new LinkedHashMap<>();
                pre.put("target", selected);
                openForm(action(previewForm), pre);
                previewForm = null;
            }
        }
    }

    // ---------------------------------------------------------------- данные

    @Override
    public boolean wide() {
        return true;
    }

    @Override
    public void onShown() {
        ticks = POLL_TICKS;
        if (backend != null && !backend.preview()) backend.request(StaffData.ACTIONS, "");
    }

    @Override
    public void tick() {
        if (backend == null || backend.preview()) return;
        if (++ticks >= POLL_TICKS) {
            ticks = 0;
            backend.request(ModerationAction.PLAYERS_TYPE, "");
            // роль сменили, пока вкладка открыта (список действий пришёл до смены) — перезапросить
            if (!role.isEmpty() && !role.equalsIgnoreCase(AdminPanel.level().name()))
                backend.request(StaffData.ACTIONS, "");
        }
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (!(Character.isLetterOrDigit(c) || c == '_')) return false;
        search.focus();
        return UITextField.charTypedFocused(c, modifiers);
    }

    private void find() {
        String name = search.value().trim();
        if (name.isEmpty()) return;
        open(name);
    }

    private void open(String name) {
        selected = name;
        form = null;
        section = Section.PLAYER;
        cardLoading = true;
        card = null;
        if (backend != null && !backend.preview()) {
            JsonObject q = new JsonObject();
            q.addProperty("name", name);
            backend.request(StaffData.CARD, q.toString());
        }
        relayout();
    }

    @Override
    public void onData(String type, String json) {
        try {
            JsonElement el = JsonParser.parseString(json);
            switch (type) {
                case StaffData.ACTIONS -> {
                    acceptActions(el.getAsJsonObject());
                    relayout();
                }
                case StaffData.CARD -> {
                    JsonObject o = el.getAsJsonObject();
                    if (o.has("name") && !str(o, "name").equalsIgnoreCase(selected)) return;
                    card = o;
                    cardLoading = false;
                    relayout();
                }
                case StaffData.SUMMARY -> {
                    JsonObject o = el.getAsJsonObject();
                    summary = o.has("data") && o.get("data").isJsonObject() ? o.getAsJsonObject("data") : o;
                    relayout();
                }
                case StaffData.AUDIT -> {
                    JsonObject o = el.getAsJsonObject();
                    audit = o.has("data") && o.get("data").isJsonArray() ? o.getAsJsonArray("data") : new JsonArray();
                    relayout();
                }
                case StaffData.CATALOG -> {
                    JsonObject o = el.getAsJsonObject();
                    JsonObject d = o.has("data") && o.get("data").isJsonObject() ? o.getAsJsonObject("data") : o;
                    catalog = d.has("items") && d.get("items").isJsonArray() ? d.getAsJsonArray("items") : null;
                    // высота подсказки считается при раскладке — пересчитать под пришедший каталог
                    if (form != null) relayout();
                }
                case ModerationAction.PLAYERS_TYPE -> {
                    online.clear();
                    JsonObject o = el.getAsJsonObject();
                    if (o.has("players") && o.get("players").isJsonArray()) {
                        for (JsonElement e : o.getAsJsonArray("players")) {
                            online.add(str(e.getAsJsonObject(), "name"));
                        }
                    }
                    online.sort(String.CASE_INSENSITIVE_ORDER);
                    if (list != null) list.setItems(new ArrayList<>(online));
                }
                case com.pwp.coreclient.network.data.DataRequests.ACTION_RESULT -> {
                    JsonObject o = el.getAsJsonObject();
                    if (str(o, "action").startsWith(StaffData.ACTION_PREFIX)
                            && o.has("success")
                            && o.get("success").getAsBoolean()) {
                        form = null;
                        relayout();
                    }
                }
                default -> {}
            }
        } catch (JsonParseException | IllegalStateException | ClassCastException e) {
            LOG.warn("Персонал: битый ответ {}", type, e);
        }
    }

    private void acceptActions(JsonObject o) {
        if (o == null) return;
        role = str(o, "role");
        perms.clear();
        if (o.has("perms")) for (JsonElement e : o.getAsJsonArray("perms")) perms.add(e.getAsString());
        table.clear();
        if (o.has("table") && o.get("table").isJsonObject()) {
            for (var en : o.getAsJsonObject("table").entrySet()) {
                table.put(en.getKey(), en.getValue().getAsString());
            }
        }
        actions.clear();
        if (o.has("actions")) {
            for (JsonElement e : o.getAsJsonArray("actions")) {
                JsonObject a = e.getAsJsonObject();
                List<FieldSpec> fs = new ArrayList<>();
                for (JsonElement fe : a.getAsJsonArray("fields")) {
                    JsonObject f = fe.getAsJsonObject();
                    List<String> opts = new ArrayList<>();
                    if (f.has("options")) for (JsonElement oe : f.getAsJsonArray("options")) opts.add(oe.getAsString());
                    fs.add(new FieldSpec(
                            str(f, "name"),
                            str(f, "type"),
                            f.get("min").getAsLong(),
                            f.get("max").getAsLong(),
                            f.get("optional").getAsBoolean(),
                            opts));
                }
                actions.add(new ActionSpec(
                        str(a, "id"),
                        str(a, "group"),
                        a.get("dangerous").getAsBoolean(),
                        a.get("online").getAsBoolean(),
                        a.get("player").getAsBoolean(),
                        fs));
            }
        }
    }

    private void relayout() {
        if (host != null) host.relayout();
    }

    private List<Section> sections() {
        List<Section> out = new ArrayList<>(List.of(Section.PLAYER, Section.SHIFT));
        if (perms.contains("staff.audit")) out.add(Section.LOG);
        if (perms.contains("staff.perms")) out.add(Section.PERMS);
        return out;
    }

    // ---------------------------------------------------------------- раскладка

    @Override
    public void init(Host host, Rect area) {
        this.host = host;
        backend = host.backend();
        int leftW = Math.max(100, Math.min(190, area.w() * 32 / 100));
        Rect[] rows = Flow.column(area, Spacing.XS, Flow.Justify.START, Spacing.BUTTON_SMALL_HEIGHT, Flow.flex(1));
        Rect[] top = Flow.row(rows[0], Spacing.SM, Flow.Justify.START, leftW, Flow.flex(1));
        search.setBounds(top[0]);
        host.add(search);
        List<Section> secs = sections();
        if (!secs.contains(section)) section = Section.PLAYER;
        List<Component> labels = new ArrayList<>();
        for (Section s : secs) labels.add(Component.translatable(s.key));
        UISegmented seg = new UISegmented(labels, () -> secs.indexOf(section), i -> select(secs.get(i)));
        seg.setBounds(top[1]);
        host.add(seg);

        Rect body = rows[1];
        switch (section) {
            case PLAYER -> {
                Rect[] cols = Flow.row(body, Spacing.SM, Flow.Justify.START, leftW, Flow.flex(1));
                initOnline(host, cols[0]);
                host.add(form != null ? formView(cols[1]) : cardView(cols[1]));
            }
            case SHIFT -> host.add(shiftView(body));
            case LOG -> host.add(logView(body));
            case PERMS -> host.add(permsView(body));
        }
    }

    private void select(Section s) {
        if (s == section) return;
        section = s;
        form = null;
        if (backend != null && !backend.preview()) {
            switch (s) {
                case SHIFT -> backend.request(StaffData.SUMMARY, "");
                case LOG -> backend.request(StaffData.AUDIT, "");
                case PERMS -> backend.request(StaffData.ACTIONS, "");
                default -> {}
            }
        }
        relayout();
    }

    private void initOnline(Host host, Rect r) {
        list = new UIScrollList<>(r.x(), r.y(), r.w(), r.h(), ROW_H, this::onlineRow);
        list.onSelect(this::open);
        list.setItems(new ArrayList<>(online));
        int idx = online.indexOf(selected);
        if (idx >= 0) list.select(idx);
        host.add(list);
    }

    private void onlineRow(GuiGraphics g, String name, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (sel || hover) g.fill(x, y, x + w, y + h - 1, sel ? Styles.Control.BG_SELECTED : Styles.Control.BG_HOVER);
        g.fill(x, y, x + 2, y + h - 1, Colors.SUCCESS);
        g.drawString(font, name, x + 6, y + (h - font.lineHeight) / 2 + 1, Colors.TEXT_PRIMARY, false);
    }

    // ---------------------------------------------------------------- карточка

    private com.pwp.coreclient.ui.UIScrollArea cardView(Rect r) {
        AdminForm f = new AdminForm();
        if (selected.isEmpty()) {
            f.paragraph(() -> Component.translatable("pwp_core.staff.card.empty"), () -> PWPTheme.Text.MUTED);
            appendGlobalActions(f);
            return f.build(r);
        }
        if (cardLoading || card == null) {
            f.section(Component.literal(selected));
            f.paragraph(() -> Component.translatable("pwp_core.staff.card.loading"), () -> PWPTheme.Text.MUTED);
            return f.build(r);
        }
        if (card.has("error")) {
            f.section(Component.literal(selected));
            f.paragraph(() -> Component.translatable(str(card, "error")), () -> PWPTheme.Text.DANGER);
            appendGlobalActions(f);
            return f.build(r);
        }
        JsonObject c = card.has("card") ? card.getAsJsonObject("card") : new JsonObject();
        boolean here = card.has("here") && card.get("here").getAsBoolean();
        f.section(Component.literal(str(card, "name")));
        f.value(
                Component.translatable("pwp_core.staff.card.role"),
                () -> Component.translatable("pwp_core.staff.role." + roleOf(str(c, "role"))));
        f.value(
                Component.translatable("pwp_core.staff.card.status"),
                () -> Component.translatable(
                        here
                                ? "pwp_core.staff.card.here"
                                : bool(c, "in_game") ? "pwp_core.staff.card.in_game" : "pwp_core.staff.card.offline"));
        if (bool(c, "is_banned")) {
            f.text(
                    () -> Component.translatable(
                            "pwp_core.staff.card.banned", str(c, "ban_reason"), dash(str(c, "banned_until"))),
                    () -> PWPTheme.Text.DANGER);
        }
        if (card.has("coreDown")) {
            f.text(() -> Component.translatable("pwp_core.admin.error.core_down"), () -> PWPTheme.Text.DANGER);
        }
        JsonArray pun = card.has("punishments") ? card.getAsJsonArray("punishments") : new JsonArray();
        appendSuggestions(f, pun);
        f.section(Component.translatable("pwp_core.staff.card.history", pun.size()));
        if (pun.isEmpty()) {
            f.text(() -> Component.translatable("pwp_core.admin.mod.history.clean"), () -> PWPTheme.Text.MUTED);
        }
        for (int i = 0; i < Math.min(HISTORY_MAX, pun.size()); i++) {
            JsonObject p = pun.get(i).getAsJsonObject();
            String t = str(p, "type").toLowerCase(Locale.ROOT);
            Component line = Component.translatable(
                    "pwp_core.staff.card.history_line",
                    date(p.has("createdAt") ? p.get("createdAt").getAsLong() : 0),
                    Component.translatableWithFallback("pwp_core.admin.mod.history.type." + t, t),
                    str(p, "category").isEmpty()
                            ? Component.literal("")
                            : Component.translatableWithFallback(
                                    "pwp_core.staff.tpl." + str(p, "category"), str(p, "category")),
                    str(p, "reason"));
            f.text(() -> line, () -> PWPTheme.Text.BODY);
        }
        appendLocal(f);
        JsonArray notes = card.has("notes") ? card.getAsJsonArray("notes") : new JsonArray();
        f.section(Component.translatable("pwp_core.staff.card.notes", notes.size()));
        for (int i = 0; i < Math.min(NOTES_MAX, notes.size()); i++) {
            JsonObject n = notes.get(i).getAsJsonObject();
            Component line = Component.translatable(
                    "pwp_core.staff.card.note_line",
                    date(n.has("createdAt") ? n.get("createdAt").getAsLong() : 0),
                    str(n, "author"),
                    str(n, "text"));
            f.paragraph(() -> line, () -> PWPTheme.Text.BODY);
        }
        appendLinked(f, c);
        appendActions(f, true, here);
        return f.build(r);
    }

    /**
     * «На этом сервере»: что персонал уже сделал с игроком в этом матче/лобби (журнал сервера в памяти, право
     * staff.audit — без него сервер блок не присылает). Двое модераторов не накажут дважды за одно и то же.
     */
    private void appendLocal(AdminForm f) {
        if (!card.has("local") || !card.get("local").isJsonArray()) return;
        JsonArray local = card.getAsJsonArray("local");
        f.section(Component.translatable("pwp_core.staff.card.local", local.size()));
        if (local.isEmpty()) {
            f.text(() -> Component.translatable("pwp_core.staff.card.local_none"), () -> PWPTheme.Text.MUTED);
            return;
        }
        for (JsonElement e : local) {
            JsonObject o = e.getAsJsonObject();
            String action = str(o, "action");
            // действие реестра — его подписью, прочее (пакеты панели, команды) — как в журнале
            Component what = action.startsWith("staff.")
                    ? Component.translatableWithFallback(
                            "pwp_core.staff.action." + action.substring("staff.".length()), action)
                    : Component.literal(action);
            String details = str(o, "details");
            int sp = details.indexOf(' ');
            Component line = Component.translatable(
                    "pwp_core.staff.card.local_line",
                    date(o.has("at") ? o.get("at").getAsLong() : 0),
                    str(o, "actor"),
                    what,
                    sp < 0 ? "" : details.substring(sp + 1));
            f.paragraph(() -> line, () -> PWPTheme.Text.BODY);
        }
    }

    /**
     * «Связанные аккаунты» (мультиаккаунт, право anticheat.view — сервер убирает блок без права): ник, бан, как и когда
     * связаны. Исключение «один компьютер на двоих» — действие «multi_exempt» ниже.
     */
    private void appendLinked(AdminForm f, JsonObject c) {
        if (!c.has("linked_accounts") || !c.get("linked_accounts").isJsonArray()) return;
        JsonArray links = c.getAsJsonArray("linked_accounts");
        int accounts = 0;
        for (JsonElement e : links) if ("account".equals(str(e.getAsJsonObject(), "kind"))) accounts++;
        f.section(Component.translatable("pwp_core.staff.card.linked", accounts));
        if (links.isEmpty()) {
            f.text(() -> Component.translatable("pwp_core.staff.card.linked_none"), () -> PWPTheme.Text.MUTED);
            return;
        }
        for (JsonElement e : links) {
            JsonObject a = e.getAsJsonObject();
            if ("exemption".equals(str(a, "kind"))) {
                Component line = Component.translatable(
                        "pwp_core.staff.card.linked_exemption",
                        str(a, "reason"),
                        str(a, "by"),
                        date(a.has("at") ? a.get("at").getAsLong() : 0));
                f.text(() -> line, () -> PWPTheme.Text.MUTED);
                continue;
            }
            List<String> how = new ArrayList<>();
            if (a.has("links") && a.get("links").isJsonArray()) {
                for (JsonElement le : a.getAsJsonArray("links")) {
                    JsonObject l = le.getAsJsonObject();
                    how.add(Component.translatable(
                                    "pwp_core.staff.card.linked_via",
                                    Component.translatable("pwp_core.staff.card.linked_how." + str(l, "how")),
                                    Component.translatable("pwp_core.staff.card.linked_src." + str(l, "source")),
                                    date(l.has("at") ? l.get("at").getAsLong() : 0))
                            .getString());
                }
            }
            boolean banned = bool(a, "banned");
            Component line = Component.translatable(
                    banned ? "pwp_core.staff.card.linked_line_banned" : "pwp_core.staff.card.linked_line",
                    str(a, "nickname").isEmpty() ? str(a, "uuid") : str(a, "nickname"),
                    String.join("; ", how));
            f.paragraph(() -> line, () -> banned ? PWPTheme.Text.DANGER : PWPTheme.Text.BODY);
        }
    }

    /** Подсказка ступеней: по шаблонам, по которым у игрока уже есть дела (и «оскорбления»/«тимкилл» всегда). */
    private void appendSuggestions(AdminForm f, JsonArray pun) {
        List<PunishTemplates.Past> past = new ArrayList<>();
        Set<String> cats = new java.util.LinkedHashSet<>();
        for (JsonElement e : pun) {
            JsonObject p = e.getAsJsonObject();
            String cat = str(p, "category");
            past.add(new PunishTemplates.Past(
                    cat,
                    str(p, "type"),
                    p.has("createdAt") ? p.get("createdAt").getAsLong() : 0,
                    p.has("expiresAt") ? p.get("expiresAt").getAsLong() : 0));
            if (PunishTemplates.byId(cat) != null) cats.add(cat);
        }
        if (cats.isEmpty()) return;
        long now = System.currentTimeMillis();
        f.section(Component.translatable("pwp_core.staff.card.next"));
        for (String cat : cats) {
            PunishTemplates.Step s = PunishTemplates.suggest(cat, past, now);
            if (s == null) continue;
            String actionId = s.kind().name().toLowerCase(Locale.ROOT);
            ActionSpec a = action(actionId);
            Component text = Component.translatable(
                    "pwp_core.staff.card.next_line", Component.translatable("pwp_core.staff.tpl." + cat), stepText(s));
            UIButton go = new UIButton(Component.translatable("pwp_core.staff.card.apply"), () -> {
                Map<String, String> pre = new LinkedHashMap<>();
                pre.put("template", cat);
                pre.put(
                        "reason",
                        Component.translatable("pwp_core.staff.tpl." + cat + ".reason")
                                .getString());
                // мут — срок как у бана (волна 3: мут в базе core, BanDuration)
                if (s.kind() == PunishTemplates.Kind.MUTE) pre.put("duration", s.banDuration());
                if (s.kind() == PunishTemplates.Kind.BAN) pre.put("duration", s.banDuration());
                openForm(a, pre);
            });
            go.style(UIButton.Style.ACCENT);
            go.setEnabled(a != null);
            f.control(text, go);
        }
    }

    private static Component stepText(PunishTemplates.Step s) {
        String k = s.kind().name().toLowerCase(Locale.ROOT);
        return switch (s.kind()) {
            case MUTE -> Component.translatable("pwp_core.staff.step.mute", minutesText(s.minutes()));
            case BAN -> s.minutes() <= 0
                    ? Component.translatable("pwp_core.staff.step.ban_perm")
                    : Component.translatable("pwp_core.staff.step.ban", minutesText(s.minutes()));
            default -> Component.translatable("pwp_core.staff.step." + k);
        };
    }

    /** Срок поля DURATION («30m», «1d», «perm») — словами на языке клиента. */
    static Component durationText(String d) {
        if (d.equalsIgnoreCase("perm")) return Component.translatable("pwp_core.staff.unit.perm");
        if (d.length() < 2) return Component.literal(d);
        int n = com.pwp.api.util.Parse.intOr(d.substring(0, d.length() - 1), -1);
        if (n < 0) return Component.literal(d);
        return switch (Character.toLowerCase(d.charAt(d.length() - 1))) {
            case 'm' -> minutesText(n);
            case 'h' -> minutesText(n * 60);
            case 'd' -> minutesText(n * 1440);
            default -> Component.literal(d);
        };
    }

    private static Component minutesText(int m) {
        if (m % 1440 == 0) return Component.translatable("pwp_core.staff.unit.days", m / 1440);
        if (m % 60 == 0) return Component.translatable("pwp_core.staff.unit.hours", m / 60);
        return Component.translatable("pwp_core.staff.unit.minutes", m);
    }

    /** Действия без цели (объявление, право роли) — под пустой карточкой. */
    private void appendGlobalActions(AdminForm f) {
        appendActions(f, false, false);
    }

    /** Кнопки действий по группам права; «в сети» — только у игрока на этом сервере. */
    private void appendActions(AdminForm f, boolean player, boolean here) {
        Map<String, List<ActionSpec>> byGroup = new LinkedHashMap<>();
        for (ActionSpec a : actions) {
            if (a.player() != player) continue;
            if (a.id().equals("perm_set")) continue;
            byGroup.computeIfAbsent(a.group(), g -> new ArrayList<>()).add(a);
        }
        for (var en : byGroup.entrySet()) {
            f.section(
                    Component.translatable("pwp_core.staff.group." + en.getKey().toLowerCase(Locale.ROOT)));
            List<UIButton> row = new ArrayList<>();
            for (ActionSpec a : en.getValue()) {
                UIButton b = new UIButton(Component.translatable("pwp_core.staff.action." + a.id()), () -> {
                    Map<String, String> pre = new LinkedHashMap<>();
                    if (player) pre.put("target", str(card, "name"));
                    openForm(a, pre);
                });
                b.style(a.dangerous() ? UIButton.Style.DANGER : UIButton.Style.DARK);
                b.setEnabled(!a.online() || here);
                row.add(b);
                if (row.size() == 3) {
                    f.buttons(row.toArray(UIButton[]::new));
                    row.clear();
                }
            }
            if (!row.isEmpty()) f.buttons(row.toArray(UIButton[]::new));
        }
    }

    private ActionSpec action(String id) {
        for (ActionSpec a : actions) if (a.id().equals(id)) return a;
        return null;
    }

    // ---------------------------------------------------------------- форма действия

    private void openForm(ActionSpec a, Map<String, String> pre) {
        if (a == null) return;
        form = a;
        values.clear();
        inputs.clear();
        for (FieldSpec fs : a.fields()) {
            String v = pre.getOrDefault(fs.name(), "");
            // выбор — первым вариантом; у необязательного выбора (флажок «нет/да») тоже, иначе кнопка без подписи
            if (v.isEmpty()
                    && !fs.options().isEmpty()
                    && (!fs.optional() || fs.type().equals("CHOICE")))
                v = fs.options().get(0);
            values.put(fs.name(), v);
        }
        values.putAll(pre);
        if (backend != null
                && !backend.preview()
                && catalog == null
                && a.fields().stream().anyMatch(fs -> fs.type().equals("CATALOG"))) {
            backend.request(StaffData.CATALOG, "");
        }
        relayout();
    }

    private com.pwp.coreclient.ui.UIScrollArea formView(Rect r) {
        AdminForm f = new AdminForm();
        ActionSpec a = form;
        f.section(Component.translatable("pwp_core.staff.action." + a.id()));
        Component desc = Component.translatableWithFallback("pwp_core.staff.action." + a.id() + ".desc", "");
        if (!desc.getString().isEmpty()) f.paragraph(() -> desc, () -> PWPTheme.Text.MUTED);
        for (FieldSpec fs : a.fields()) {
            Component label = Component.translatable("pwp_core.staff.field." + fs.name())
                    .append(
                            fs.optional()
                                    ? Component.translatable("pwp_core.staff.field.optional")
                                    : Component.empty());
            switch (fs.type()) {
                case "PLAYER", "TEXT", "LINE", "NUMBER", "CATALOG" -> {
                    UITextField in = inputs.computeIfAbsent(fs.name(), n -> {
                        UITextField t = new UITextField(
                                Component.translatable("pwp_core.staff.field." + n),
                                fs.type().equals("TEXT") || fs.type().equals("LINE")
                                        ? (int) Math.max(16, fs.max())
                                        : 64);
                        t.value(values.getOrDefault(n, ""));
                        t.responder(v -> values.put(n, v));
                        return t;
                    });
                    f.control(label, in);
                    if (fs.type().equals("CATALOG")) {
                        f.paragraph(() -> catalogHint(values.getOrDefault(fs.name(), "")), () -> PWPTheme.Text.MUTED);
                    }
                }
                case "TEMPLATE" -> {
                    List<String> opts = new ArrayList<>();
                    opts.add("");
                    for (PunishTemplates.Template t : PunishTemplates.ALL) opts.add(t.id());
                    f.control(
                            label,
                            cycle(
                                    fs.name(),
                                    opts,
                                    id -> id.isEmpty()
                                            ? Component.translatable("pwp_core.staff.tpl.none")
                                            : Component.translatable("pwp_core.staff.tpl." + id)));
                }
                case "DURATION" -> f.control(label, cycle(fs.name(), fs.options(), StaffTab::durationText));
                default -> f.control(
                        label,
                        cycle(
                                fs.name(),
                                fs.options(),
                                o -> Component.translatableWithFallback(
                                        fs.name().equals("perm")
                                                ? "pwp_core.staff.perm." + o
                                                : "pwp_core.staff.opt." + fs.name() + "." + o,
                                        o)));
            }
        }
        UIButton run = new UIButton(Component.translatable("pwp_core.staff.form.run"), this::submit);
        run.style(a.dangerous() ? UIButton.Style.DANGER : UIButton.Style.PRIMARY);
        UIButton cancel = new UIButton(Component.translatable("pwp_core.staff.form.cancel"), () -> {
            form = null;
            relayout();
        });
        cancel.style(UIButton.Style.GHOST);
        f.gap();
        f.buttons(cancel, run);
        return f.build(r);
    }

    /** Кнопка-переключатель варианта (клик — следующий). */
    private UIButton cycle(String field, List<String> options, java.util.function.Function<String, Component> label) {
        String cur = values.getOrDefault(field, options.isEmpty() ? "" : options.get(0));
        UIButton b = new UIButton(label.apply(cur), () -> {
            int i = options.indexOf(values.getOrDefault(field, ""));
            values.put(field, options.isEmpty() ? "" : options.get((i + 1) % options.size()));
            relayout();
        });
        b.style(UIButton.Style.DARK);
        return b;
    }

    /** Что найдено в каталоге по набранному (имя на языке клиента, иначе id). */
    private Component catalogHint(String typed) {
        if (catalog == null) return Component.translatable("pwp_core.staff.catalog.loading");
        String q = typed.trim().toLowerCase(Locale.ROOT);
        String lang = Minecraft.getInstance().options.languageCode;
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (JsonElement e : catalog) {
            JsonObject it = e.getAsJsonObject();
            String id = str(it, "id");
            String name = com.pwp.api.cosmetics.CatalogNames.name(it, "name", lang);
            if (!q.isEmpty()
                    && !id.toLowerCase(Locale.ROOT).contains(q)
                    && !name.toLowerCase(Locale.ROOT).contains(q)) {
                continue;
            }
            if (n++ >= 4) break;
            if (sb.length() > 0) sb.append(" · ");
            sb.append(id).append(" — ").append(name);
        }
        return n == 0 ? Component.translatable("pwp_core.staff.catalog.none") : Component.literal(sb.toString());
    }

    private void submit() {
        ActionSpec a = form;
        if (a == null) return;
        JsonObject args = new JsonObject();
        for (FieldSpec fs : a.fields()) {
            String v = values.getOrDefault(fs.name(), "").trim();
            if (!v.isEmpty()) args.addProperty(fs.name(), v);
        }
        Runnable send = () -> backend.perform(
                StaffData.ACTION_PREFIX + a.id(),
                () -> PacketHandler.INSTANCE.sendToServer(new StaffData.Run(a.id(), args.toString())));
        if (!a.dangerous()) {
            send.run();
            return;
        }
        String target = values.getOrDefault("target", "");
        host.showModal(new UIModal(
                        Component.translatable("pwp_core.staff.confirm.title"),
                        Component.translatable(
                                "pwp_core.staff.confirm.text",
                                Component.translatable("pwp_core.staff.action." + a.id()),
                                target.isEmpty() ? "—" : target))
                .button(Component.translatable("pwp_core.staff.form.cancel"), UIButton.Style.GHOST, () -> {})
                .button(Component.translatable("pwp_core.staff.form.run"), UIButton.Style.DANGER, send));
    }

    // ---------------------------------------------------------------- смена, журнал, права

    private com.pwp.coreclient.ui.UIScrollArea shiftView(Rect r) {
        AdminForm f = new AdminForm();
        f.section(Component.translatable(
                "pwp_core.staff.shift.title", Component.translatable("pwp_core.staff.role." + roleOf(role))));
        JsonObject day = summary != null
                        && summary.has("last24h")
                        && summary.get("last24h").isJsonObject()
                ? summary.getAsJsonObject("last24h")
                : null;
        if (day == null) {
            f.paragraph(() -> Component.translatable("pwp_core.staff.card.loading"), () -> PWPTheme.Text.MUTED);
        } else if (day.size() == 0) {
            f.paragraph(() -> Component.translatable("pwp_core.staff.shift.none"), () -> PWPTheme.Text.MUTED);
        } else {
            for (var en : day.entrySet()) {
                String g = en.getKey();
                long n = en.getValue().getAsLong();
                f.value(
                        Component.translatableWithFallback("pwp_core.staff.shift.kind." + g, g),
                        () -> Component.literal(String.valueOf(n)));
            }
        }
        f.section(Component.translatable("pwp_core.staff.shift.perms", perms.size()));
        StringBuilder sb = new StringBuilder();
        for (String p : perms) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(Component.translatableWithFallback("pwp_core.staff.perm." + p, p)
                    .getString());
        }
        String all = sb.toString();
        f.paragraph(() -> Component.literal(all), () -> PWPTheme.Text.BODY);
        return f.build(r);
    }

    private com.pwp.coreclient.ui.UIScrollArea logView(Rect r) {
        AdminForm f = new AdminForm();
        f.section(Component.translatable("pwp_core.staff.log.title"));
        if (audit == null) {
            f.paragraph(() -> Component.translatable("pwp_core.staff.card.loading"), () -> PWPTheme.Text.MUTED);
            return f.build(r);
        }
        if (audit.isEmpty()) {
            f.paragraph(() -> Component.translatable("pwp_core.staff.log.empty"), () -> PWPTheme.Text.MUTED);
        }
        for (JsonElement e : audit) {
            JsonObject o = e.getAsJsonObject();
            String res = str(o, "result");
            Component line = Component.translatable(
                    "pwp_core.staff.log.line",
                    date(o.has("at") ? o.get("at").getAsLong() : 0),
                    str(o, "actorName").isEmpty() ? str(o, "actor") : str(o, "actorName"),
                    str(o, "action"),
                    str(o, "details"),
                    str(o, "server"));
            int color = res.equals("OK")
                    ? PWPTheme.Text.BODY
                    : res.equals("DENIED") ? PWPTheme.Text.DANGER : Colors.WARNING;
            f.paragraph(() -> line, () -> color);
        }
        return f.build(r);
    }

    private com.pwp.coreclient.ui.UIScrollArea permsView(Rect r) {
        AdminForm f = new AdminForm();
        f.section(Component.translatable("pwp_core.staff.perms.title"));
        f.paragraph(() -> Component.translatable("pwp_core.staff.perms.hint"), () -> PWPTheme.Text.MUTED);
        ActionSpec set = action("perm_set");
        String group = "";
        for (var en : table.entrySet()) {
            String p = en.getKey();
            String g = p.contains(".") ? p.substring(0, p.indexOf('.')) : p;
            if (!g.equals(group)) group = g;
            UIButton b = new UIButton(Component.translatable("pwp_core.staff.role." + roleOf(en.getValue())), () -> {
                Map<String, String> pre = new LinkedHashMap<>();
                pre.put("perm", p);
                pre.put("level", en.getValue());
                section = Section.PLAYER;
                openForm(set, pre);
            });
            b.style(UIButton.Style.DARK);
            b.setEnabled(set != null);
            f.control(Component.translatableWithFallback("pwp_core.staff.perm." + p, p), b);
        }
        return f.build(r);
    }

    @Override
    public void render(GuiGraphics g, Font font, Rect area, int mouseX, int mouseY, float partialTick) {}

    // ---------------------------------------------------------------- мелочи

    private static String roleOf(String raw) {
        String r = raw == null ? "" : raw.toLowerCase(Locale.ROOT);
        return switch (r) {
            case "owner", "admin", "moderator", "helper" -> r;
            case "support" -> "moderator";
            default -> "user";
        };
    }

    private static boolean bool(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsBoolean();
    }

    static String str(JsonObject o, String k) {
        return o != null && o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    private static String dash(String s) {
        return s == null || s.isEmpty() ? "—" : s;
    }

    private static String date(long ms) {
        if (ms <= 0) return "—";
        return new SimpleDateFormat("dd.MM HH:mm", Locale.ROOT).format(new Date(ms));
    }

    // ---------------------------------------------------------------- превью

    public static JsonObject fixture(boolean empty) {
        JsonObject o = new JsonObject();
        JsonObject act = new JsonObject();
        act.addProperty("role", "MODERATOR");
        JsonArray perms = new JsonArray();
        for (String p : new String[] {
            "chat.mute.short",
            "chat.mute",
            "chat.broadcast",
            "tickets.view",
            "player.card",
            "player.note",
            "player.warn",
            "punish.kick",
            "punish.ban.temp",
            "punish.revoke",
            "voice.mute",
            "observe",
            "staff.audit"
        }) perms.add(p);
        act.add("perms", perms);
        JsonArray as = new JsonArray();
        as.add(fxAction("warn", "PLAYERS", false, false, "target:PLAYER", "template:TEMPLATE", "reason:TEXT"));
        as.add(fxAction("note", "PLAYERS", false, false, "target:PLAYER", "text:TEXT"));
        as.add(fxAction("mute", "CHAT", false, false, "target:PLAYER", "duration:DURATION", "reason:TEXT"));
        as.add(fxAction("unmute", "CHAT", false, false, "target:PLAYER", "reason:TEXT"));
        as.add(fxAction("kick", "PUNISH", true, true, "target:PLAYER", "reason:TEXT"));
        as.add(fxAction("ban", "PUNISH", true, false, "target:PLAYER", "duration:DURATION", "reason:TEXT"));
        as.add(fxAction("unban", "PUNISH", false, false, "target:PLAYER", "reason:TEXT"));
        as.add(fxAction("voice_mute", "PUNISH", false, false, "target:PLAYER", "minutes:NUMBER", "reason:TEXT"));
        as.add(fxAction("teleport", "PUNISH", false, true, "target:PLAYER"));
        as.add(fxAction("spectate", "PUNISH", false, true, "target:PLAYER"));
        JsonObject bc = fxAction("broadcast", "CHAT", false, false, "text:TEXT");
        bc.addProperty("player", false);
        as.add(bc);
        act.add("actions", as);
        o.add("actions", act);

        JsonObject card = new JsonObject();
        card.addProperty("name", "Griefer_1");
        card.addProperty("uuid", "00000000-0000-0000-0000-000000000001");
        card.addProperty("here", true);
        JsonObject c = new JsonObject();
        c.addProperty("role", "user");
        c.addProperty("is_banned", false);
        card.add("card", c);
        JsonArray pun = new JsonArray();
        long now = System.currentTimeMillis();
        if (!empty) {
            pun.add(fxPun("MUTE", "spam", "Флуд в общем чате", now - 2 * 86_400_000L, 15));
            pun.add(fxPun("WARN", "spam", "Спам командами", now - 5 * 86_400_000L, 0));
            pun.add(fxPun("KICK", "teamkill", "Стрелял по своим на старте", now - 20 * 86_400_000L, 0));
        }
        card.add("punishments", pun);
        JsonArray notes = new JsonArray();
        if (!empty) {
            JsonObject n = new JsonObject();
            n.addProperty("author", "ModerMax");
            n.addProperty("text", "Обещал больше не флудить, проверить через неделю.");
            n.addProperty("createdAt", now - 86_400_000L);
            notes.add(n);
        }
        card.add("notes", notes);
        // «На этом сервере» — журнал сервера по цели (StaffData.CARD, staff.audit)
        JsonArray local = new JsonArray();
        if (!empty) {
            JsonObject l = new JsonObject();
            l.addProperty("at", now - 240_000L);
            l.addProperty("actor", "Kate_Mod");
            l.addProperty("action", "staff.warn");
            l.addProperty("details", "Griefer_1 template=teamkill reason=Тимкилл на мейне");
            local.add(l);
        }
        card.add("local", local);
        o.add("card", card);
        JsonArray on = new JsonArray();
        for (String n : new String[] {"Alex_Sniper_Long", "Griefer_1", "Ivan", "Kate", "ModerMax", "Steve"}) on.add(n);
        o.add("online", on);
        JsonObject sum = new JsonObject();
        JsonObject day = new JsonObject();
        day.addProperty("staff", 7);
        day.addProperty("report", 4);
        sum.add("last24h", day);
        o.add("summary", sum);
        o.add("audit", new JsonArray());
        return o;
    }

    private static JsonObject fxAction(String id, String group, boolean danger, boolean online, String... fields) {
        JsonObject a = new JsonObject();
        a.addProperty("id", id);
        a.addProperty("group", group);
        a.addProperty("dangerous", danger);
        a.addProperty("online", online);
        a.addProperty("player", true);
        JsonArray fs = new JsonArray();
        for (String f : fields) {
            String[] p = f.split(":");
            JsonObject fo = new JsonObject();
            fo.addProperty("name", p[0]);
            fo.addProperty("type", p[1]);
            fo.addProperty("min", 1);
            fo.addProperty("max", 256);
            fo.addProperty("optional", p[0].equals("template"));
            JsonArray opts = new JsonArray();
            if (p[1].equals("DURATION"))
                for (String d : new String[] {"30m", "1h", "12h", "1d", "3d", "7d"}) opts.add(d);
            fo.add("options", opts);
            fs.add(fo);
        }
        a.add("fields", fs);
        return a;
    }

    private static JsonObject fxPun(String type, String cat, String reason, long at, int minutes) {
        JsonObject p = new JsonObject();
        p.addProperty("type", type);
        p.addProperty("category", cat);
        p.addProperty("reason", reason);
        p.addProperty("createdAt", at);
        p.addProperty("minutes", minutes);
        return p;
    }
}
