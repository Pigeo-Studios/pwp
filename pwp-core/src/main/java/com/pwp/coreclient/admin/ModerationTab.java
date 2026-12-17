package com.pwp.coreclient.admin;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.ModerationInput;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.ModerationAction;
import com.pwp.coreclient.network.data.ReportData;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UIModal;
import com.pwp.coreclient.ui.UIScrollArea;
import com.pwp.coreclient.ui.UIScrollList;
import com.pwp.coreclient.ui.UITextField;
import com.pwp.coreclient.ui.UIToast;
import com.pwp.coreclient.ui.UITooltip;
import com.pwp.coreclient.ui.UIWidget;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Вкладка «Игроки» (MODERATOR+). Слева — список с поиском по нику и фильтром по команде (цвет команды, отряд, роль,
 * пинг; вышедшие за последние 15 минут — серым внизу), справа — карточка выбранного (команда, отряд, роль, права,
 * история наказаний) и действия по группам: «Перемещение», «Команда», «Наказания» (причина — поле ввода с шаблонами,
 * длительность — чипсы), «Прочее» (кнопки модов, {@link #addAction}: warfare — сброс кита, лидер, отряд, техника).
 * Кнопка мода видна, только если сервер объявил действие ({@code actions} в {@code adminPlayers}) и уровень достаточен.
 * Кик, бан и опасные кнопки модов — с подтверждением. Права, ник и онлайн проверяет сервер.
 *
 * <p>«Вышел недавно» помнит сам клиент по разнице опросов (сервер шлёт только онлайн): пока панель закрыта, выходы не
 * видны, поэтому после перерыва в опросе база пересобирается без отметок.
 */
@OnlyIn(Dist.CLIENT)
public class ModerationTab implements AdminTab {
    private static final Logger LOG = LoggerFactory.getLogger(ModerationTab.class);
    private static final int POLL_TICKS = 40;
    private static final int ROW_H = 22;
    private static final int CHIP_H = 14;
    /** Сколько помнить вышедшего игрока. */
    private static final long GONE_MS = 15 * 60_000L;
    /** Перерыв в опросе, после которого разница списков уже не значит «вышел только что». */
    private static final long POLL_GAP_MS = 10_000L;

    private static final String[] REASONS = {"rules", "grief", "teamkill", "toxic", "spam", "cheat"};
    private static final String[] BAN = {"30m", "1h", "6h", "1d", "7d", "30d", "perm"};
    private static final String[] MUTE = {"5m", "15m", "30m", "1h", "1d"};
    private static final int[] MUTE_MINUTES = {5, 15, 30, 60, 1440};

    /**
     * Кнопка мода: {@code send} получает ник цели и шлёт свой пакет. {@code perm} — право, которое проверяет сервер
     * (видимость по нему, как у вкладок F6); {@code null} — по уровню {@code min}.
     */
    public record ExtraAction(
            String id,
            String labelKey,
            UIIcon icon,
            boolean confirm,
            AccessLevel min,
            com.pwp.api.security.StaffPerm perm,
            Consumer<String> send) {
        public ExtraAction(
                String id, String labelKey, UIIcon icon, boolean confirm, AccessLevel min, Consumer<String> send) {
            this(id, labelKey, icon, confirm, min, null, send);
        }

        boolean visible(AccessLevel level) {
            return perm != null ? AdminPanel.can(perm) : level.atLeast(min);
        }
    }

    private static final List<ExtraAction> EXTRA = new CopyOnWriteArrayList<>();

    /** Регистрация кнопки мода (клиент, при старте). {@code id} совпадает с объявленным сервером. */
    public static void addAction(ExtraAction a) {
        EXTRA.removeIf(e -> e.id().equals(a.id()));
        EXTRA.add(a);
    }

    /** Игрок списка; {@code leftAt > 0} — уже не в сети (мс, когда пропал из опроса). */
    private record Entry(
            String name,
            String team,
            String level,
            String squad,
            String kit,
            boolean leader,
            int ping,
            boolean spec,
            long leftAt) {
        boolean online() {
            return leftAt <= 0;
        }

        Entry left(long at) {
            return new Entry(name, team, level, squad, kit, leader, ping, false, at);
        }
    }

    private enum TeamFilter {
        ALL,
        BLUE,
        RED
    }

    // вышедшие недавно — на всю сессию клиента (панель пересоздаётся при каждом открытии)
    private static final Map<String, Entry> GONE = new LinkedHashMap<>();
    private static List<Entry> lastPoll;
    private static long lastPollAt;

    /** Выход с сервера: память о вышедших другого сервера не нужна. */
    public static void forget() {
        GONE.clear();
        lastPoll = null;
        lastPollAt = 0L;
    }

    private final List<Entry> players = new ArrayList<>();
    private final Map<String, Entry> gone;
    private final Set<String> actions = new HashSet<>();
    private final AccessLevel level;
    private String selected = "";
    private TeamFilter filter = TeamFilter.ALL;
    private int ban = 3;
    private int mute = 1;
    private int ticks;
    private AdminBackend backend;
    private Host host;

    /** История наказаний выбранного игрока (этап 10a): для кого запрошена и итоговая строка. */
    private String historyFor = "";

    private Component history = Component.empty();
    private boolean historyBad;

    private final UITextField search = new UITextField(Component.translatable("pwp_core.admin.mod.search"), 16);
    private final UITextField reason =
            new UITextField(Component.translatable("pwp_core.admin.mod.reason_hint"), ModerationInput.TEXT_MAX);
    private UIScrollList<Entry> list;
    private Rect listArea = Rect.of(0, 0, 0, 0);
    private Rect detailArea = Rect.of(0, 0, 0, 0);
    /** Состояние кнопок, зависящее от данных (онлайн, команда, длительность), — каждый кадр. */
    private final List<Runnable> live = new ArrayList<>();

    public static JsonObject fixture(boolean empty) {
        JsonObject o = new JsonObject();
        JsonArray arr = new JsonArray();
        JsonArray left = new JsonArray();
        if (!empty) {
            String[][] rows = {
                {"Steve", "Blue", "PLAYER", "Alpha", "Rifleman", "0", "42"},
                {"Alex_Sniper_Long", "Red", "PLAYER", "Bravo", "Squad Leader", "1", "180"},
                {"ModerMax", "", "MODERATOR", "", "", "0", "7"},
                {"Kate", "Blue", "PLAYER", "Alpha", "Medic", "0", "65"},
                {"Griefer_1", "Blue", "PLAYER", "", "Rifleman", "0", "95"},
                {"TankCommander", "Red", "PLAYER", "Armor", "Crewman", "1", "120"},
                {"xX_Pigeon_Xx", "Red", "PLAYER", "Bravo", "Machine Gunner", "0", "260"},
                {"Ivan", "Blue", "ADMIN", "Charlie", "Squad Leader", "1", "31"},
                {"Olena", "Red", "PLAYER", "Delta", "Marksman", "0", "88"},
                {"Sapper_Bob", "Blue", "PLAYER", "Charlie", "Combat Engineer", "0", "140"},
                {"Mike", "Red", "PLAYER", "", "", "0", "54"},
                {"Newbie2026", "", "PLAYER", "", "", "0", "310"}
            };
            for (String[] r : rows) arr.add(row(r));
            // только превью: «вышли недавно» сервер не шлёт — их помнит клиент
            for (String[] r : new String[][] {
                {"ToxicGuy_Leaver", "Red", "PLAYER", "Delta", "Rifleman", "0", "70", "3"},
                {"Wanderer", "Blue", "PLAYER", "", "", "0", "40", "11"}
            }) {
                JsonObject e = row(r);
                e.addProperty("leftMinutes", Integer.parseInt(r[7]));
                left.add(e);
            }
        }
        o.add("players", arr);
        o.add("left", left);
        JsonArray acts = new JsonArray();
        EXTRA.forEach(a -> acts.add(a.id()));
        o.add("actions", acts);
        return o;
    }

    private static JsonObject row(String[] r) {
        JsonObject e = new JsonObject();
        e.addProperty("name", r[0]);
        e.addProperty("team", r[1]);
        e.addProperty("level", r[2]);
        e.addProperty("squad", r[3]);
        e.addProperty("kit", r[4]);
        e.addProperty("leader", r[5].equals("1"));
        e.addProperty("ping", Integer.parseInt(r[6]));
        return e;
    }

    public ModerationTab() {
        this(AdminPanel.level(), null);
    }

    /**
     * @param level уровень модератора (какие кнопки модов показывать; сервер всё равно проверит)
     * @param preset фикстура превью или null — данные с сервера
     */
    public ModerationTab(AccessLevel level, JsonObject preset) {
        this.level = level == null ? AccessLevel.PLAYER : level;
        this.gone = preset == null ? GONE : new LinkedHashMap<>();
        search.responder(q -> onSearch());
        search.onEnter(() -> {
            List<Entry> v = view();
            if (!v.isEmpty()) select(v.get(0).name());
        });
        if (preset != null) {
            accept(preset, false);
            if (preset.has("left") && preset.get("left").isJsonArray()) {
                long now = System.currentTimeMillis();
                for (JsonElement el : preset.getAsJsonArray("left")) {
                    JsonObject p = el.getAsJsonObject();
                    long ago = p.has("leftMinutes") ? p.get("leftMinutes").getAsLong() * 60_000L : 0L;
                    Entry e = entry(p).left(now - ago);
                    gone.put(e.name(), e);
                }
            }
            // превью: карточка сразу заполнена
            List<Entry> v = view();
            if (!v.isEmpty()) selected = v.get(0).name();
            historyFor = selected;
            history = Component.translatable("pwp_core.admin.mod.history.clean");
        }
    }

    @Override
    public boolean wide() {
        return true;
    }

    @Override
    public void onShown() {
        ticks = POLL_TICKS;
    }

    @Override
    public void tick() {
        if (backend == null) return;
        if (!selected.equals(historyFor)) {
            historyFor = selected;
            historyBad = false;
            history = selected.isEmpty()
                    ? Component.empty()
                    : Component.translatable(
                            // превью: запроса нет — показать, как выглядит «чистая» история
                            backend.preview()
                                    ? "pwp_core.admin.mod.history.clean"
                                    : "pwp_core.admin.mod.history.loading");
            if (!selected.isEmpty() && !backend.preview()) {
                JsonObject q = new JsonObject();
                q.addProperty("name", selected);
                backend.request(ReportData.HISTORY_TYPE, q.toString());
            }
        }
        if (backend.preview()) return;
        if (++ticks >= POLL_TICKS) {
            ticks = 0;
            backend.request(ModerationAction.PLAYERS_TYPE, "");
        }
    }

    /** Набор ника без клика по полю: первая буква/цифра уходит в поиск и ставит в него фокус. */
    @Override
    public boolean charTyped(char c, int modifiers) {
        if (!(Character.isLetterOrDigit(c) || c == '_')) return false;
        search.focus();
        return UITextField.charTypedFocused(c, modifiers);
    }

    /** Строка истории: «Наказаний: 3 (варн ×2, кик ×1) · последнее: бан 2 д назад — причина». */
    static Component historyLine(JsonObject o) {
        if (o.has("error")) return Component.translatable("pwp_core.admin.mod.history.unavailable");
        if (!hasHistory(o)) return Component.translatable("pwp_core.admin.mod.history.clean");
        JsonArray items = o.getAsJsonArray("items");
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (JsonElement el : items) {
            String t = str(el.getAsJsonObject(), "type").toLowerCase(Locale.ROOT);
            counts.merge(t, 1, Integer::sum);
        }
        StringBuilder parts = new StringBuilder();
        counts.forEach((t, n) -> {
            if (parts.length() > 0) parts.append(", ");
            parts.append(Component.translatableWithFallback("pwp_core.admin.mod.history.type." + t, t)
                            .getString())
                    .append(" ×")
                    .append(n);
        });
        JsonObject last = items.get(0).getAsJsonObject();
        long at = last.has("createdAt") ? last.get("createdAt").getAsLong() : 0;
        long days = at <= 0 ? 0 : Math.max(0, (System.currentTimeMillis() - at) / 86_400_000L);
        return Component.translatable(
                "pwp_core.admin.mod.history.summary",
                items.size(),
                parts.toString(),
                // нет ключа для нового типа наказания — сам тип, а не сырой ключ lang
                Component.translatableWithFallback(
                        "pwp_core.admin.mod.history.type." + str(last, "type").toLowerCase(Locale.ROOT),
                        str(last, "type").toLowerCase(Locale.ROOT)),
                days,
                str(last, "reason"));
    }

    private static boolean hasHistory(JsonObject o) {
        return !o.has("error")
                && o.has("items")
                && o.get("items").isJsonArray()
                && !o.getAsJsonArray("items").isEmpty();
    }

    @Override
    public void onData(String type, String json) {
        if (ReportData.HISTORY_TYPE.equals(type)) {
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                if (str(o, "name").equals(historyFor)) {
                    history = historyLine(o);
                    historyBad = hasHistory(o);
                }
            } catch (JsonParseException | IllegalStateException e) {
                LOG.warn("ModerationTab: битая история", e);
            }
            return;
        }
        if (!ModerationAction.PLAYERS_TYPE.equals(type)) return;
        try {
            Set<String> before = new HashSet<>(actions);
            accept(JsonParser.parseString(json).getAsJsonObject(), true);
            // набор кнопок модов зависит от сервера — пересобрать, если он поменялся
            if (host != null && !before.equals(actions)) host.relayout();
            else refreshList();
        } catch (JsonParseException | IllegalStateException e) {
            LOG.warn("ModerationTab: битый ответ", e);
        }
    }

    private void accept(JsonObject o, boolean poll) {
        players.clear();
        if (o.has("players") && o.get("players").isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray("players")) players.add(entry(e.getAsJsonObject()));
        }
        actions.clear();
        if (o.has("actions") && o.get("actions").isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray("actions")) actions.add(e.getAsString());
        }
        if (poll) trackLeavers();
    }

    /** Кто был в прошлом опросе и пропал — «вышел»; вернувшиеся и старые отметки снимаются. */
    private void trackLeavers() {
        long now = System.currentTimeMillis();
        Set<String> online = new HashSet<>();
        for (Entry e : players) online.add(e.name());
        if (lastPoll != null && now - lastPollAt < POLL_GAP_MS) {
            for (Entry e : lastPoll) if (!online.contains(e.name())) gone.put(e.name(), e.left(now));
        }
        online.forEach(gone::remove);
        gone.values().removeIf(e -> now - e.leftAt() > GONE_MS);
        lastPoll = List.copyOf(players);
        lastPollAt = now;
    }

    private static Entry entry(JsonObject p) {
        return new Entry(
                str(p, "name"),
                str(p, "team"),
                str(p, "level"),
                str(p, "squad"),
                str(p, "kit"),
                p.has("leader") && p.get("leader").getAsBoolean(),
                p.has("ping") ? p.get("ping").getAsInt() : -1,
                p.has("spectating") && p.get("spectating").getAsBoolean(),
                0L);
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    // ---------------------------------------------------------------- список

    /** 0 — синие, 1 — красные, 2 — без команды (наблюдатели, лобби). */
    private static int teamOrder(String team) {
        String t = team.toLowerCase(Locale.ROOT);
        return t.equals("blue") ? 0 : t.equals("red") ? 1 : 2;
    }

    private static final Comparator<Entry> BY_TEAM = Comparator.comparingInt((Entry e) -> teamOrder(e.team()))
            .thenComparing(e -> e.name().toLowerCase(Locale.ROOT));

    /** Что показывает список: онлайн по командам и нику, ниже — вышедшие (свежие сверху); фильтр и поиск. */
    private List<Entry> view() {
        String q = search.value().trim().toLowerCase(Locale.ROOT);
        List<Entry> on = new ArrayList<>();
        for (Entry e : players) if (matches(e, q)) on.add(e);
        on.sort(BY_TEAM);
        List<Entry> off = new ArrayList<>();
        for (Entry e : gone.values()) if (matches(e, q)) off.add(e);
        off.sort(Comparator.comparingLong(Entry::leftAt).reversed());
        on.addAll(off);
        return on;
    }

    private boolean matches(Entry e, String q) {
        if (!q.isEmpty() && !e.name().toLowerCase(Locale.ROOT).contains(q)) return false;
        return switch (filter) {
            case ALL -> true;
            case BLUE -> teamOrder(e.team()) == 0;
            case RED -> teamOrder(e.team()) == 1;
        };
    }

    private int count(TeamFilter f) {
        int n = 0;
        for (Entry e : players) {
            if (f == TeamFilter.ALL || teamOrder(e.team()) == (f == TeamFilter.BLUE ? 0 : 1)) n++;
        }
        return n;
    }

    private Entry current() {
        if (selected.isEmpty()) return null;
        for (Entry e : players) if (e.name().equals(selected)) return e;
        return gone.get(selected);
    }

    private void select(String name) {
        if (name.equals(selected)) return;
        selected = name;
        if (host != null) host.relayout();
    }

    private void onSearch() {
        refreshList();
        // единственное совпадение — сразу в карточку (действия всё равно по клику)
        List<Entry> v = view();
        if (v.size() == 1 && !search.value().isBlank()) select(v.get(0).name());
    }

    private void refreshList() {
        if (list == null) return;
        List<Entry> v = view();
        list.setItems(v);
        int idx = -1;
        for (int i = 0; i < v.size(); i++) if (v.get(i).name().equals(selected)) idx = i;
        list.select(idx);
    }

    // ---------------------------------------------------------------- раскладка

    @Override
    public void init(Host host, Rect area) {
        this.host = host;
        backend = host.backend();
        live.clear();
        // узкое окно — список уже, но ник ещё читается
        int leftW = Math.max(100, Math.min(210, area.w() * 36 / 100));
        Rect[] cols = Flow.row(area, Spacing.SM, Flow.Justify.START, leftW, Flow.flex(1));
        initList(host, cols[0]);
        initDetails(host, cols[1]);
    }

    private void initList(Host host, Rect r) {
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        Rect[] v = Flow.column(r, Spacing.XS, Flow.Justify.START, bh, CHIP_H + 2, Flow.flex(1));
        search.setBounds(v[0]);
        search.tooltip(UITooltip.Content.of(Component.translatable("pwp_core.admin.mod.search.tip")));
        host.add(search);
        Rect[] f = Flow.row(v[1], Spacing.XXS, Flow.Justify.START, Flow.flex(4), Flow.flex(3), Flow.flex(3));
        teamChip(host, TeamFilter.ALL, 0, f[0]);
        teamChip(host, TeamFilter.BLUE, Colors.TEAM_BLUE, f[1]);
        teamChip(host, TeamFilter.RED, Colors.TEAM_RED, f[2]);
        listArea = v[2];
        if (list == null || list.width() != v[2].w() || list.x() != v[2].x() || list.height() != v[2].h()) {
            list = new UIScrollList<>(v[2].x(), v[2].y(), v[2].w(), v[2].h(), ROW_H, this::row);
            list.onSelect(e -> select(e.name()));
        }
        refreshList();
        host.add(list);
    }

    private void teamChip(Host host, TeamFilter f, int color, Rect r) {
        TeamChip b = new TeamChip(
                f == TeamFilter.ALL ? Component.translatable("pwp_core.admin.mod.filter.all") : null,
                color,
                () -> count(f),
                () -> {
                    if (filter == f) return;
                    filter = f;
                    refreshList();
                });
        b.tooltip(UITooltip.Content.of(
                Component.translatable("pwp_core.admin.mod.filter." + f.name().toLowerCase(Locale.ROOT) + ".tip")));
        b.setBounds(r);
        live.add(() -> b.selected(filter == f).style(filter == f ? UIButton.Style.PRIMARY : UIButton.Style.DARK));
        host.add(b);
    }

    private void row(GuiGraphics g, Entry e, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (sel || hover) g.fill(x, y, x + w, y + h - 1, sel ? Styles.Control.BG_SELECTED : Styles.Control.BG_HOVER);
        g.fill(x, y, x + 2, y + h - 1, e.online() ? teamColor(e.team()) : Colors.TEXT_DIM);
        int right = x + w - 4;
        if (e.online() && e.ping() >= 0) {
            Component ping = Component.translatable("pwp_core.admin.mod.ping", e.ping());
            right -= font.width(ping);
            UIDraw.text(g, font, ping, right, y + 3, pingColor(e.ping()), false);
            right -= Spacing.XS;
        }
        int nameColor = e.online() ? PWPTheme.Text.BODY : PWPTheme.Text.MUTED;
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, Component.literal(e.name()), right - x - 6),
                x + 6,
                y + 3,
                nameColor,
                false);
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, subLine(e), w - 10),
                x + 6,
                y + 3 + font.lineHeight + 1,
                e.online() ? PWPTheme.Text.MUTED : Colors.TEXT_DIM,
                false);
    }

    /** Вторая строка в списке: права · отряд(★) · роль, у вышедшего — «вышел · 5 мин». */
    private static Component subLine(Entry e) {
        if (!e.online()) return Component.translatable("pwp_core.admin.mod.left", TicketJson.ago(e.leftAt()));
        MutableComponent out = Component.empty();
        Component lvl = levelName(e.level());
        if (lvl != null) out.append(lvl.copy().withStyle(s -> s.withColor(TextColor.fromRgb(PWPTheme.Text.ACCENT))));
        if (e.spec()) sep(out).append(Component.translatable("pwp_core.admin.mod.spectating"));
        if (!e.squad().isEmpty()) {
            sep(out).append(Component.literal(e.squad() + (e.leader() ? " ★" : "")));
        }
        if (!e.kit().isEmpty()) sep(out).append(kitName(e.kit()));
        if (out.getSiblings().isEmpty()) out.append(Component.translatable("pwp_core.admin.mod.no_squad"));
        return out;
    }

    private static MutableComponent sep(MutableComponent c) {
        if (!c.getSiblings().isEmpty()) c.append(" · ");
        return c;
    }

    private void initDetails(Host host, Rect r) {
        detailArea = r;
        Entry e = current();
        if (e == null) return; // пустое состояние рисует render()
        UIScrollArea area = new UIScrollArea();
        area.setBounds(r);
        List<Placed> placed = new ArrayList<>();
        int liveFrom = live.size();
        int h = layout(r.w(), placed);
        if (h > r.h()) {
            // не влезло — второй проход уже со скроллбаром (кнопки первого прохода выбрасываются)
            placed.clear();
            live.subList(liveFrom, live.size()).clear();
            layout(area.contentWidth(h), placed);
        }
        for (Placed p : placed) area.place(p.w(), p.r());
        host.add(area);
    }

    private record Placed(UIWidget w, Rect r) {}

    /** Раскладка карточки и действий в ширину {@code w}; возвращает высоту контента. */
    private int layout(int w, List<Placed> out) {
        Font font = Minecraft.getInstance().font;
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        int cols = w >= 220 ? 2 : 1;
        int y = 0;

        int cardH = Spacing.XS * 2 + font.lineHeight * 4 + PWPTheme.Text.LINE_GAP * 3;
        out.add(new Placed(new Paint(this::drawCard), Rect.of(0, y, w, cardH)));
        y += cardH + Spacing.SM;

        // «Перемещение» и «Команда»: рядом, если влезают, иначе друг под другом
        UIButton tp =
                action("teleport", UIButton.Style.DARK, UIIcon.PLAY, false, false, ModerationAction.Teleport::new);
        UIButton watch =
                action("spectate", UIButton.Style.DARK, UIIcon.INFO, false, false, ModerationAction.Spectate::new);
        live.add(() -> watch.label(Component.translatable(
                meSpectating() ? "pwp_core.admin.mod.spectate_back" : "pwp_core.admin.mod.spectate")));
        enableIf(watch, () -> meSpectating() || online());
        UIButton blue = action(
                "team_blue",
                UIButton.Style.DARK,
                UIIcon.PROFILE,
                false,
                false,
                n -> new ModerationAction.TeamJoin(n, "BLUE"));
        UIButton red = action(
                "team_red",
                UIButton.Style.DARK,
                UIIcon.PROFILE,
                false,
                false,
                n -> new ModerationAction.TeamJoin(n, "RED"));
        enableIf(blue, () -> online() && teamOrder(team()) != 0);
        enableIf(red, () -> online() && teamOrder(team()) != 1);
        int titleH = font.lineHeight + Spacing.XS;
        if (w >= 300) {
            int half = (w - Spacing.SM) / 2;
            title(out, "move", 0, y, half);
            title(out, "team", half + Spacing.SM, y, half);
            y += titleH;
            grid(out, List.of(tp, watch), 2, 0, y, half);
            grid(out, List.of(blue, red), 2, half + Spacing.SM, y, half);
            y += bh + Spacing.SM;
        } else {
            title(out, "move", 0, y, w);
            y = grid(out, List.of(tp, watch), cols, 0, y + titleH, w) + Spacing.SM;
            title(out, "team", 0, y, w);
            y = grid(out, List.of(blue, red), cols, 0, y + titleH, w) + Spacing.SM;
        }

        // «Наказания»: причина (поле + шаблоны), предупреждение, мут, кик и бан
        title(out, "punish", 0, y, w);
        y += titleH;
        out.add(new Placed(reason, Rect.of(0, y, w, bh)));
        y += bh + Spacing.XXS;
        List<UIButton> chips = new ArrayList<>();
        for (String id : REASONS) {
            Component full = Component.translatable("pwp_core.admin.mod.reason." + id);
            UIButton c = chip(Component.translatable("pwp_core.admin.mod.reason_chip." + id), () -> {
                reason.value(full.getString());
                reason.focus();
            });
            c.tooltip(UITooltip.Content.of(full));
            live.add(() -> chipState(c, reason.value().trim().equals(full.getString())));
            chips.add(c);
        }
        y = chips(out, null, chips, 0, y, w) + Spacing.XS;
        UIButton warn = action(
                "warn", UIButton.Style.DARK, UIIcon.WARNING, false, true, n -> new ModerationAction.Warn(n, why()));
        UIButton clearTk = action(
                "clear_tk", UIButton.Style.DARK, UIIcon.CHECK, false, false, ModerationAction.ClearTeamkill::new);
        y = grid(out, List.of(warn, clearTk), cols, 0, y, w) + Spacing.XS;

        List<UIButton> muteChips = new ArrayList<>();
        for (int i = 0; i < MUTE.length; i++) {
            int idx = i;
            UIButton c = chip(duration(MUTE[i]), () -> mute = idx);
            live.add(() -> chipState(c, mute == idx));
            muteChips.add(c);
        }
        y = chips(out, Component.translatable("pwp_core.admin.mod.mute_for"), muteChips, 0, y, w) + Spacing.XXS;
        UIButton voice = action(
                "mute",
                UIButton.Style.DARK,
                UIIcon.CLOSE,
                false,
                false,
                n -> new ModerationAction.VoiceMute(n, MUTE_MINUTES[mute], why()));
        UIButton chat = action(
                "chat_mute",
                UIButton.Style.DARK,
                UIIcon.CLOSE,
                false,
                false,
                n -> new ModerationAction.ChatMute(n, MUTE_MINUTES[mute], why()));
        live.add(() -> voice.label(withDuration("mute", duration(MUTE[mute]))));
        live.add(() -> chat.label(withDuration("chat_mute", duration(MUTE[mute]))));
        y = grid(out, List.of(voice, chat), cols, 0, y, w) + Spacing.XS;

        List<UIButton> banChips = new ArrayList<>();
        for (int i = 0; i < BAN.length; i++) {
            int idx = i;
            UIButton c = chip(duration(BAN[i]), () -> ban = idx);
            live.add(() -> chipState(c, ban == idx));
            banChips.add(c);
        }
        y = chips(out, Component.translatable("pwp_core.admin.mod.ban_for"), banChips, 0, y, w) + Spacing.XXS;
        UIButton kick = action(
                "kick", UIButton.Style.DANGER, UIIcon.QUIT, true, true, n -> new ModerationAction.Kick(n, why()));
        UIButton banBtn = action(
                "ban",
                UIButton.Style.DANGER,
                UIIcon.CLOSE,
                true,
                true,
                n -> new ModerationAction.Ban(n, BAN[ban], why()));
        live.add(() -> banBtn.label(withDuration("ban", duration(BAN[ban]))));
        y = grid(out, List.of(kick, banBtn), cols, 0, y, w) + Spacing.SM;

        // «Прочее»: карточка игрока в веб-модерации (античит, кадры, баны, HWID) + кнопки модов,
        // объявленные сервером и доступные по уровню
        List<UIButton> extra = new ArrayList<>();
        extra.add(webButton());
        for (ExtraAction a : EXTRA) {
            if (!actions.contains(a.id()) || !a.visible(level)) continue;
            extra.add(extraButton(a));
        }
        if (!extra.isEmpty()) {
            title(out, "other", 0, y, w);
            y = grid(out, extra, cols, 0, y + titleH, w) + Spacing.SM;
        }

        Component hint = Component.translatable("pwp_core.admin.mod.hint");
        List<net.minecraft.util.FormattedCharSequence> lines = UIDraw.wrap(font, hint, w - Spacing.XS, 3);
        int hintH = UIDraw.linesHeight(font, lines.size());
        out.add(new Placed(
                new Paint((g, b) -> UIDraw.lines(g, font, lines, b, false, PWPTheme.Text.MUTED, false)),
                Rect.of(0, y, w, hintH)));
        return y + hintH;
    }

    private void title(List<Placed> out, String id, int x, int y, int w) {
        Component t = Component.translatable("pwp_core.admin.mod.group." + id);
        Font font = Minecraft.getInstance().font;
        out.add(new Placed(
                new Paint((g, b) -> UIDraw.sectionTitle(g, font, b, t, PWPTheme.Text.HEADING, 1F)),
                Rect.of(x, y, w, font.lineHeight)));
    }

    /** Кнопки сеткой в {@code cols} столбцов; возвращает низ последнего ряда. */
    private static int grid(List<Placed> out, List<UIButton> buttons, int cols, int x, int y, int w) {
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        int cw = (w - (cols - 1) * Spacing.XS) / cols;
        int bottom = y;
        for (int i = 0; i < buttons.size(); i++) {
            int cx = x + (i % cols) * (cw + Spacing.XS);
            int cy = y + (i / cols) * (bh + Spacing.XXS);
            UIButton b = buttons.get(i);
            b.tooltip(UITooltip.Content.of(b.label()));
            out.add(new Placed(b, Rect.of(cx, cy, cw, bh)));
            bottom = cy + bh;
        }
        return bottom;
    }

    /** Чипсы с переносом по ширине; {@code label} — подпись перед ними. Возвращает низ. */
    private static int chips(List<Placed> out, Component label, List<UIButton> chips, int x, int y, int w) {
        Font font = Minecraft.getInstance().font;
        int cx = x;
        if (label != null) {
            int lw = font.width(label) + Spacing.XS;
            out.add(new Placed(
                    new Paint((g, b) -> UIDraw.text(
                            g,
                            font,
                            label,
                            b.x(),
                            b.y() + (b.h() - font.lineHeight) / 2 + 1,
                            PWPTheme.Text.MUTED,
                            false)),
                    Rect.of(cx, y, lw, CHIP_H)));
            cx += lw;
        }
        int cy = y;
        for (UIButton c : chips) {
            int cw = Math.min(w, font.width(c.label()) + 2 * Spacing.SM);
            if (cx > x && cx + cw > x + w) {
                cx = x;
                cy += CHIP_H + Spacing.XXS;
            }
            out.add(new Placed(c, Rect.of(cx, cy, cw, CHIP_H)));
            cx += cw + Spacing.XXS;
        }
        return cy + CHIP_H;
    }

    private static UIButton chip(Component label, Runnable onPress) {
        return new UIButton(label, onPress).style(UIButton.Style.DARK);
    }

    private static void chipState(UIButton c, boolean on) {
        c.selected(on).style(on ? UIButton.Style.PRIMARY : UIButton.Style.DARK);
    }

    private void enableIf(UIButton b, BooleanSupplier on) {
        live.add(() -> b.setEnabled(on.getAsBoolean()));
    }

    // ---------------------------------------------------------------- действия

    /**
     * Кнопка над выбранным игроком (только онлайн). {@code confirm} — модальное окно с ником и причиной; {@code
     * needReason} — без причины не отправляется (фокус в поле и подсказка).
     */
    private UIButton action(
            String id,
            UIButton.Style style,
            UIIcon icon,
            boolean confirm,
            boolean needReason,
            Function<String, Object> packet) {
        Component label = Component.translatable("pwp_core.admin.mod." + id);
        // подпись живая (длительность мута/бана) — окно подтверждения берёт текущую
        UIButton[] self = new UIButton[1];
        self[0] = new UIButton(label, () -> {
                    Entry e = current();
                    if (e == null) return;
                    // «вернуться из наблюдения» — ник любой
                    if (!e.online() && !(id.equals("spectate") && meSpectating())) return;
                    if (needReason && why().isEmpty()) {
                        reason.focus();
                        UIToast.show(
                                "admin_need_reason",
                                Component.translatable("pwp_core.admin.mod.need_reason"),
                                UIToast.Kind.INFO,
                                3000L);
                        return;
                    }
                    Runnable go = () -> backend.perform(
                            "mod." + id, () -> PacketHandler.INSTANCE.sendToServer(packet.apply(e.name())));
                    if (!confirm) {
                        go.run();
                        return;
                    }
                    Component now = self[0].label();
                    host.showModal(new UIModal(
                                    now,
                                    Component.translatable(
                                            "pwp_core.admin.mod.confirm",
                                            now,
                                            e.name(),
                                            why().isEmpty() ? Component.literal("—") : Component.literal(why())))
                            .button(Component.translatable("pwp_core.ui.cancel"), UIButton.Style.DARK, null)
                            .button(now, UIButton.Style.DANGER, go));
                })
                .style(style)
                .icon(icon);
        if (!id.equals("spectate")) enableIf(self[0], this::online);
        return self[0];
    }

    private UIButton extraButton(ExtraAction a) {
        Component label = Component.translatable(a.labelKey());
        UIButton b = new UIButton(label, () -> {
                    Entry e = current();
                    if (e == null || !e.online()) return;
                    Runnable go = () -> backend.perform(a.id(), () -> a.send().accept(e.name()));
                    if (!a.confirm()) {
                        go.run();
                        return;
                    }
                    host.showModal(new UIModal(
                                    label, Component.translatable("pwp_core.admin.mod.confirm_simple", label, e.name()))
                            .button(Component.translatable("pwp_core.ui.cancel"), UIButton.Style.DARK, null)
                            .button(label, UIButton.Style.DANGER, go));
                })
                .style(a.confirm() ? UIButton.Style.DANGER : UIButton.Style.DARK)
                .icon(a.icon());
        enableIf(b, this::online);
        return b;
    }

    /** Открывает карточку игрока в веб-модерации core (ник ищется там же, вход — ключом модератора). */
    private UIButton webButton() {
        return new UIButton(Component.translatable("pwp_core.admin.mod.web"), () -> {
                    Entry e = current();
                    if (e != null)
                        net.minecraft.Util.getPlatform()
                                .openUri(ModerationSite.playerUrl(
                                        com.pwp.coreclient.gui.screens.PWPMainMenuScreen.serverHost(), e.name()));
                })
                .style(UIButton.Style.DARK)
                .icon(UIIcon.INFO);
    }

    private boolean online() {
        Entry e = current();
        return e != null && e.online();
    }

    private String team() {
        Entry e = current();
        return e == null ? "" : e.team();
    }

    /** Модератор сейчас в режиме наблюдения (кнопка «Наблюдать» станет «Вернуться»). */
    private boolean meSpectating() {
        var p = Minecraft.getInstance().player;
        if (p == null) return false;
        String me = p.getGameProfile().getName();
        for (Entry e : players) if (e.name().equals(me)) return e.spec();
        return false;
    }

    private String why() {
        return reason.value().trim();
    }

    private static Component duration(String id) {
        return Component.translatable("pwp_core.admin.mod.dur." + id);
    }

    private static Component withDuration(String id, Component dur) {
        return Component.translatable(
                "pwp_core.admin.mod.with_duration", Component.translatable("pwp_core.admin.mod." + id), dur);
    }

    // ---------------------------------------------------------------- карточка

    private void drawCard(GuiGraphics g, Rect b) {
        Entry e = current();
        if (e == null) return;
        Font font = Minecraft.getInstance().font;
        UIDraw.rect(g, b, Styles.Control.BG);
        UIDraw.outline(g, b, Styles.Control.BORDER);
        g.fill(b.x(), b.y(), b.x() + 3, b.bottom(), e.online() ? teamColor(e.team()) : Colors.TEXT_DIM);
        int x = b.x() + 3 + Spacing.SM;
        int w = b.right() - Spacing.SM - x;
        int lh = font.lineHeight + PWPTheme.Text.LINE_GAP;
        int y = b.y() + Spacing.XS + 1;

        // ник + права справа
        Component lvl = levelName(e.level());
        int lvlW = lvl == null ? 0 : font.width(lvl) + Spacing.SM;
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, Component.literal(e.name()), w - lvlW),
                x,
                y,
                PWPTheme.Text.HEADING,
                true);
        if (lvl != null)
            UIDraw.text(g, font, lvl, b.right() - Spacing.SM - font.width(lvl), y, PWPTheme.Text.ACCENT, false);
        y += lh;

        if (!e.online()) {
            Component off = Component.translatable("pwp_core.admin.mod.offline", TicketJson.ago(e.leftAt()));
            UIDraw.lines(
                    g,
                    font,
                    UIDraw.wrap(font, off, w, 2),
                    Rect.of(x, y, w, lh * 2),
                    false,
                    PWPTheme.Text.DANGER,
                    false);
            y += lh * 2;
        } else {
            // команда цветом · отряд · роль · пинг
            MutableComponent meta = Component.empty();
            if (!e.team().isEmpty()) {
                meta.append(Component.translatableWithFallback(
                                "pwp_core.admin.team." + e.team().toLowerCase(Locale.ROOT), e.team())
                        .withStyle(s -> s.withColor(TextColor.fromRgb(teamText(e.team())))));
            } else {
                meta.append(Component.translatable("pwp_core.admin.mod.no_team"));
            }
            meta.append(" · ")
                    .append(
                            e.squad().isEmpty()
                                    ? Component.translatable("pwp_core.admin.mod.no_squad")
                                    : Component.translatable(
                                            e.leader() ? "pwp_core.admin.mod.squad_leader" : "pwp_core.admin.mod.squad",
                                            e.squad()));
            UIDraw.text(g, font, UIDraw.ellipsize(font, meta, w), x, y, PWPTheme.Text.BODY, false);
            y += lh;
            MutableComponent role = Component.empty()
                    .append(e.kit().isEmpty() ? Component.translatable("pwp_core.admin.mod.no_kit") : kitName(e.kit()));
            if (e.ping() >= 0) role.append(" · ").append(Component.translatable("pwp_core.admin.mod.ping", e.ping()));
            if (e.spec()) role.append(" · ").append(Component.translatable("pwp_core.admin.mod.spectating"));
            UIDraw.text(g, font, UIDraw.ellipsize(font, role, w), x, y, PWPTheme.Text.MUTED, false);
            y += lh;
        }
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, history, w),
                x,
                y,
                historyBad ? PWPTheme.Text.ACCENT : PWPTheme.Text.MUTED,
                false);
    }

    @Override
    public void render(GuiGraphics g, Font font, Rect area, int mouseX, int mouseY, float partialTick) {
        for (Runnable r : live) r.run();
        Font mc = Minecraft.getInstance().font;
        if (list != null && view().isEmpty()) {
            boolean searching = !search.value().isBlank() || filter != TeamFilter.ALL;
            UIDraw.emptyState(
                    g,
                    mc,
                    listArea,
                    null,
                    Component.translatable(
                            searching ? "pwp_core.admin.mod.not_found" : "pwp_core.admin.mod.no_players"),
                    searching ? Component.translatable("pwp_core.admin.mod.not_found.hint") : null,
                    1F);
        }
        if (current() == null) {
            UIDraw.emptyState(
                    g,
                    mc,
                    detailArea,
                    UIIcon.PROFILE,
                    Component.translatable("pwp_core.admin.mod.pick"),
                    Component.translatable("pwp_core.admin.mod.pick.hint"),
                    1F);
        }
    }

    // ---------------------------------------------------------------- оформление

    private static int teamColor(String team) {
        return switch (teamOrder(team)) {
            case 0 -> Colors.TEAM_BLUE;
            case 1 -> Colors.TEAM_RED;
            default -> Colors.BORDER_LIGHT;
        };
    }

    /** Цвет команды для текста: светлее полосы, чтобы читался на тёмном. */
    private static int teamText(String team) {
        return Colors.lerp(teamColor(team), 0xFFFFFFFF, 0.4F);
    }

    private static int pingColor(int ping) {
        return ping < 100 ? Colors.SUCCESS_LIGHT : ping < 200 ? PWPTheme.Text.ACCENT : PWPTheme.Text.DANGER;
    }

    /** Права игрока, если выше игрока: «модератор» / «админ» / «владелец»; иначе null. */
    private static Component levelName(String level) {
        AccessLevel l = AccessLevel.parse(level);
        if (!l.atLeast(AccessLevel.MODERATOR)) return null;
        return Component.translatable("pwp_core.admin.mod.level." + l.name().toLowerCase(Locale.ROOT));
    }

    /** Имя кита на языке клиента ({@code gui.pwpwarfare.kit.<id>}, как в меню деплоя); нет ключа — как есть. */
    private static Component kitName(String kit) {
        String id = kit.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._/-]", "_");
        id = id.replaceAll("_+", "_").replaceAll("^_|_$", "");
        return Component.translatableWithFallback("gui.pwpwarfare.kit." + id, kit);
    }

    /** Нерабочий для мыши виджет: рисует в своих текущих bounds. */
    private static final class Paint extends UIWidget {
        private final BiConsumer<GuiGraphics, Rect> draw;

        Paint(BiConsumer<GuiGraphics, Rect> draw) {
            super(0, 0, 0, 0);
            this.draw = draw;
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            draw.accept(g, bounds());
        }
    }

    /** Фильтр команды: цветной квадрат + число игроков онлайн («Все 12»). */
    private static final class TeamChip extends UIButton {
        private final Component word;
        private final int color;
        private final IntSupplier count;

        TeamChip(Component word, int color, IntSupplier count, Runnable onPress) {
            super(Component.empty(), onPress);
            this.word = word;
            this.color = color;
            this.count = count;
        }

        @Override
        protected void renderContent(GuiGraphics g, int textColor) {
            Font font = font();
            Component text = word == null
                    ? Component.literal(String.valueOf(count.getAsInt()))
                    : Component.empty().append(word).append(" " + count.getAsInt());
            int sq = color == 0 ? 0 : 6 + Spacing.XXS;
            Component shown = UIDraw.ellipsize(font, text, width - sq - 2 * Spacing.XXS);
            int cw = sq + font.width(shown);
            int sx = x + (width - cw) / 2;
            int cy = y + (height - font.lineHeight) / 2 + 1 + contentShift;
            if (color != 0) g.fill(sx, cy, sx + 6, cy + 6, color);
            UIDraw.text(g, font, shown, sx + sq, cy, textColor, false);
        }
    }
}
