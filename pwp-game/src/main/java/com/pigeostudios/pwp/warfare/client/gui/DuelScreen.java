package com.pigeostudios.pwp.warfare.client.gui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.client.ClientDuel;
import com.pigeostudios.pwp.warfare.duel.DuelDesign;
import com.pigeostudios.pwp.warfare.duel.DuelRules;
import com.pigeostudios.pwp.warfare.network.KitAccess;
import com.pigeostudios.pwp.warfare.server.DuelPackets;
import com.pigeostudios.pwp.warfare.server.DuelService;
import com.pigeostudios.pwp.warfare.training.LobbyRange;
import com.pwp.coreclient.gui.screens.PWPChrome;
import com.pwp.coreclient.gui.screens.PWPPauseScreen;
import com.pwp.coreclient.gui.screens.tabs.LobbyText;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.network.data.ClientDataResponses;
import com.pwp.coreclient.network.data.DataRequest;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIChoice;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UIScrollArea;
import com.pwp.coreclient.ui.UISegmented;
import com.pwp.coreclient.ui.UITextField;
import com.pwp.coreclient.ui.UIToggle;
import com.pwp.coreclient.ui.UIWidget;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * «Дуэли» в «Меню PWP» (Esc в лобби): дуэли 1 на 1, как на UKN. Экран сам по состоянию игрока:
 *
 * <ul>
 *   <li><b>не в комнате</b> — «Создать дуэль», «Быстрый вход», приглашения («Принять / Отказать»), список комнат с превью
 *       арены, чья, какие киты, «Войти»; переключатель «Принимать приглашения»;
 *   <li><b>создаю / хозяин</b> — настройки комнаты слева (имя, арена с превью справа, «Другая планировка» для
 *       «Случайной», кит хозяина и кит соперника или одинаковые, серия, время раунда, «Открытая / По приглашению»),
 *       «Позвать игрока» — поиск по нику и игроки лобби с «Позвать» (хозяин в это время ждёт на арене),
 *       «Сохранить», «Закрыть комнату»;
 *   <li><b>соперник в чужой</b> — что за комната и «Выйти»; <b>в бою</b> — счёт и «Сдаться».
 * </ul>
 *
 * Данные — тип {@link DuelService#TYPE} (опрос раз в секунду), действия — {@link DuelPackets}. Тест-стенд: {@code /pwpui}
 * → {@code warfare.duels}.
 */
@OnlyIn(Dist.CLIENT)
public class DuelScreen extends Screen {
    private static final Logger LOG = LoggerFactory.getLogger(DuelScreen.class);
    private static final String K = "gui.pwpwarfare.duel.";
    private static final int ROW_H = 20;
    private static final int ROOM_H = 58;
    private static final int POLL_TICKS = 20;

    private static JsonObject data;
    private static int version;
    private static boolean listening;

    /** Черновик настроек комнаты (помнится между открытиями). */
    private static final Draft DRAFT = new Draft();

    private static final class Draft {
        String name = "";
        DuelDesign design = DuelDesign.WAREHOUSE;
        long seed = 1;
        String factionA = "", kitA = "", factionB = "", kitB = "";
        boolean same = true;
        int wins = DuelRules.DEFAULT_WINS;
        int roundSeconds = DuelRules.DEFAULT_ROUND_SECONDS;
        boolean open = true;
        /** Комната, из которой черновик загружен (хозяин); −1 — свой черновик. */
        int loadedRoom = -1;
    }

    private enum Mode {
        BROWSE,
        CREATE,
        HOST,
        GUEST,
        FIGHT
    }

    private final Screen parent;
    private final boolean preview;
    private final UILayer layer = new UILayer();
    private Mode mode;
    /** Хочет создать (кнопка «Создать дуэль»), пока своей комнаты нет. */
    private boolean creating;

    private int ticks;
    private int seenVersion = -1;
    private UIScrollArea list;
    private UITextField nameField;
    /** Поиск игрока у хозяина (помнится между перестройками экрана). */
    private static String search = "";
    /** Что сказать на месте пустого списка игроков (null — список не пуст). */
    private Component playersEmpty;

    private Rect leftRect = Rect.of(0, 0, 0, 0);
    private Rect rightRect = Rect.of(0, 0, 0, 0);
    private Rect previewRect = Rect.of(0, 0, 0, 0);
    private Rect statusRect = Rect.of(0, 0, 0, 0);
    private Rect headRect = Rect.of(0, 0, 0, 0);
    private final List<Label> labels = new ArrayList<>();
    private final List<UIWidget> kitBRow = new ArrayList<>();

    private record Label(Rect r, Component text) {}

    /** Подпись «Кит соперника» — прячется вместе с его переключателями при «Одинаковые киты». */
    private Label kitBLabel;

    public DuelScreen(Screen parent) {
        this(parent, false);
    }

    private DuelScreen(Screen parent, boolean preview) {
        super(Component.translatable("pwp_core.hub.duels.title"));
        this.parent = parent;
        this.preview = preview;
    }

    /** Ответы сервера — в кэш экрана (один раз за запуск клиента). */
    public static void listen() {
        if (listening) return;
        listening = true;
        ClientDataResponses.listen((type, json) -> {
            if (!DuelService.TYPE.equals(type)) return;
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                Minecraft.getInstance().execute(() -> {
                    data = o;
                    version++;
                });
            } catch (RuntimeException e) {
                LOG.warn("Дуэли: битый ответ", e);
            }
        });
    }

    /** Превью без сети: две комнаты (одна — бой), приглашение, игроки, фракции. */
    public static DuelScreen preview() {
        data = JsonParser.parseString("{\"active\":true,\"ready\":true,\"accepting\":true,\"slots\":16,\"fights\":1,"
                        + "\"quitBlock\":0,\"record\":[3,1,0],\"rooms\":["
                        + "{\"id\":1,\"name\":\"Склад 1×1\",\"design\":\"warehouse\",\"seed\":0,\"factionA\":\"russia\","
                        + "\"kitA\":\"Rifleman\",\"factionB\":\"russia\",\"kitB\":\"Rifleman\",\"wins\":2,"
                        + "\"roundSeconds\":120,\"open\":true,\"owner\":\"Pigeo\",\"guest\":\"\",\"fighting\":false,"
                        + "\"mine\":false,\"joined\":false},"
                        + "{\"id\":2,\"name\":\"\",\"design\":\"generated\",\"seed\":42,\"factionA\":\"usa\","
                        + "\"kitA\":\"Marksman\",\"factionB\":\"russia\",\"kitB\":\"Medic\",\"wins\":3,"
                        + "\"roundSeconds\":60,\"open\":false,\"owner\":\"Sasha\",\"guest\":\"Kirill\","
                        + "\"fighting\":true,\"mine\":false,\"joined\":false,\"scoreA\":1,\"scoreB\":2,\"round\":4}],"
                        + "\"incoming\":[{\"from\":\"Pigeo\",\"name\":\"Склад 1×1\",\"design\":\"warehouse\",\"seed\":0,"
                        + "\"factionA\":\"russia\",\"kitA\":\"Rifleman\",\"factionB\":\"russia\",\"kitB\":\"Rifleman\","
                        + "\"wins\":2,\"roundSeconds\":120,\"open\":true,\"seconds\":24}],"
                        + "\"players\":[{\"name\":\"Pigeo\",\"busy\":false,\"inDuel\":false,\"accepting\":true},"
                        + "{\"name\":\"Kirill\",\"busy\":true,\"inDuel\":true,\"accepting\":true}],"
                        + "\"factions\":[{\"id\":\"russia\",\"kits\":[{\"name\":\"Rifleman\"},{\"name\":\"Medic\"},"
                        + "{\"name\":\"Marksman\"}]},{\"id\":\"usa\",\"kits\":[{\"name\":\"Rifleman\"},"
                        + "{\"name\":\"Marksman\"}]}]}")
                .getAsJsonObject();
        version++;
        return new DuelScreen(null, true);
    }

    private void request() {
        if (preview) return;
        listen();
        com.pwp.coreclient.network.PacketHandler.INSTANCE.sendToServer(new DataRequest(DuelService.TYPE, "{}"));
    }

    // ================================================================ данные

    private static List<JsonObject> array(JsonObject o, String key) {
        List<JsonObject> out = new ArrayList<>();
        if (o == null || !o.has(key) || !o.get(key).isJsonArray()) return out;
        for (JsonElement e : o.getAsJsonArray(key)) if (e.isJsonObject()) out.add(e.getAsJsonObject());
        return out;
    }

    private static String str(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    private static int num(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsInt() : 0;
    }

    private static boolean flag(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsBoolean();
    }

    private static JsonObject myRoom() {
        for (JsonObject r : array(data, "rooms")) if (flag(r, "mine")) return r;
        return null;
    }

    private static JsonObject joinedRoom() {
        for (JsonObject r : array(data, "rooms")) if (flag(r, "joined")) return r;
        return null;
    }

    private Mode computeMode() {
        if (data != null && data.has("duel")) return Mode.FIGHT;
        if (myRoom() != null) return Mode.HOST;
        if (joinedRoom() != null) return Mode.GUEST;
        return creating ? Mode.CREATE : Mode.BROWSE;
    }

    private static List<String> factionIds() {
        List<String> out = new ArrayList<>();
        for (JsonObject f : array(data, "factions")) out.add(str(f, "id"));
        return out;
    }

    private static List<String> kitsOf(String faction) {
        List<String> out = new ArrayList<>();
        for (JsonObject f : array(data, "factions"))
            if (str(f, "id").equals(faction)) for (JsonObject k : array(f, "kits")) out.add(str(k, "name"));
        return out;
    }

    /** Черновик — из своей комнаты (раз на комнату), пустые киты — первая фракция и роль. */
    private static void syncDraft() {
        JsonObject mine = myRoom();
        if (mine != null && num(mine, "id") != DRAFT.loadedRoom) {
            DRAFT.loadedRoom = num(mine, "id");
            DRAFT.name = str(mine, "name");
            DRAFT.design = DuelDesign.byId(str(mine, "design"));
            DRAFT.seed = mine.has("seed") ? mine.get("seed").getAsLong() : 1;
            DRAFT.factionA = str(mine, "factionA");
            DRAFT.kitA = str(mine, "kitA");
            DRAFT.factionB = str(mine, "factionB");
            DRAFT.kitB = str(mine, "kitB");
            DRAFT.same = DRAFT.factionA.equals(DRAFT.factionB) && DRAFT.kitA.equals(DRAFT.kitB);
            DRAFT.wins = num(mine, "wins");
            DRAFT.roundSeconds = num(mine, "roundSeconds");
            DRAFT.open = flag(mine, "open");
        }
        if (mine == null) DRAFT.loadedRoom = -1;
        List<String> fs = factionIds();
        if (fs.isEmpty()) return;
        if (!fs.contains(DRAFT.factionA)) DRAFT.factionA = fs.get(0);
        if (!kitsOf(DRAFT.factionA).contains(DRAFT.kitA)) DRAFT.kitA = first(kitsOf(DRAFT.factionA));
        if (!fs.contains(DRAFT.factionB)) DRAFT.factionB = DRAFT.factionA;
        if (!kitsOf(DRAFT.factionB).contains(DRAFT.kitB)) DRAFT.kitB = first(kitsOf(DRAFT.factionB));
    }

    private static String first(List<String> l) {
        return l.isEmpty() ? "" : l.get(0);
    }

    // ================================================================ раскладка

    @Override
    protected void init() {
        UITextField.clearFocus();
        request();
        syncDraft();
        mode = computeMode();
        build();
    }

    private void build() {
        layer.clear();
        labels.clear();
        kitBRow.clear();
        kitBLabel = null;
        list = null;
        nameField = null;
        playersEmpty = null;
        seenVersion = version;
        Fit.Density d = PWPChrome.density(width, height);
        int m = d == Fit.Density.COMPACT ? Spacing.SM : PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(d);
        int footer = PWPChrome.footerHeight(d);
        int actionH = d == Fit.Density.COMPACT ? Spacing.BUTTON_SMALL_HEIGHT : Spacing.BUTTON_HEIGHT;
        int w = Math.min(width - 2 * m, Spacing.MENU_WIDTH_MAX * 2);
        Rect body = Rect.of((width - w) / 2, top + m / 2, w, height - top - footer - m);
        Rect[] v = Flow.column(body, Spacing.SM, Flow.Justify.START, font.lineHeight * 2 + 4, Flow.flex(1), actionH);
        headRect = v[0];
        Rect main = v[1];
        Rect foot = v[2];
        switch (mode) {
            case BROWSE -> buildBrowse(main, foot);
            case CREATE, HOST -> buildEditor(main, foot);
            case GUEST -> buildGuest(main, foot);
            case FIGHT -> buildFight(main, foot);
        }
        refresh();
    }

    /** Подвал: кнопки слева направо по заданным ширинам, справа — «Готово». */
    private Rect[] footer(Rect foot, int... widths) {
        List<Rect> out = new ArrayList<>();
        int x = foot.x();
        for (int wd : widths) {
            out.add(Rect.of(x, foot.y(), wd, foot.h()));
            x += wd + Spacing.SM;
        }
        int doneW = Math.min(Spacing.BUTTON_WIDTH, foot.w() / 4);
        out.add(Rect.of(x, foot.y(), Math.max(0, foot.right() - doneW - Spacing.SM - x), foot.h()));
        out.add(Rect.of(foot.right() - doneW, foot.y(), doneW, foot.h()));
        Rect[] cells = out.toArray(new Rect[0]);
        layer.add(new UIButton(Component.translatable("pwp_core.ui_settings.done"), this::onClose)
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK))
                .setBounds(cells[cells.length - 1]);
        statusRect = cells[cells.length - 2];
        return cells;
    }

    private int bw(Component c, int min) {
        return Math.max(min, font.width(c) + 30);
    }

    private void buildBrowse(Rect main, Rect foot) {
        Component create = Component.translatable(K + "create");
        Component quick = Component.translatable(K + "quick");
        Rect[] f = footer(foot, bw(create, Spacing.BUTTON_WIDTH), bw(quick, Spacing.BUTTON_WIDTH));
        layer.add(new UIButton(create, () -> {
                            creating = true;
                            rebuild();
                        })
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.PLAY))
                .setBounds(f[0]);
        layer.add(new UIButton(quick, () -> send(new DuelPackets.Join(-1))).icon(UIIcon.DIRECT_COMBAT))
                .setBounds(f[1]);
        // справа сверху — «Принимать приглашения»
        int tw = 34;
        Component acc = Component.translatable(K + "accepting");
        Rect toggleRow =
                Rect.of(main.right() - tw - font.width(acc) - Spacing.SM, main.y(), tw + font.width(acc) + 8, ROW_H);
        labels.add(new Label(Rect.of(toggleRow.x(), toggleRow.y(), font.width(acc), ROW_H), acc));
        layer.add(new UIToggle(
                        () -> flag(data, "accepting"), () -> send(new DuelPackets.Accepting(!flag(data, "accepting")))))
                .setBounds(Rect.of(toggleRow.right() - tw, toggleRow.y(), tw, ROW_H));
        labels.add(
                new Label(Rect.of(main.x(), main.y(), main.w() / 2, ROW_H), Component.translatable(K + "rooms_title")));
        list = layer.add(new UIScrollArea());
        list.setBounds(Rect.of(main.x(), main.y() + ROW_H + Spacing.XS, main.w(), main.h() - ROW_H - Spacing.XS));
    }

    private void buildEditor(Rect main, Rect foot) {
        boolean host = mode == Mode.HOST;
        Component save = Component.translatable(host ? K + "save" : K + "create_room");
        Component second = Component.translatable(host ? K + "close_room" : K + "cancel");
        Rect[] f = footer(foot, bw(second, Spacing.BUTTON_WIDTH), bw(save, Spacing.BUTTON_WIDTH));
        layer.add(new UIButton(
                                second,
                                host
                                        ? () -> send(new DuelPackets.CloseRoom())
                                        : () -> {
                                            creating = false;
                                            rebuild();
                                        })
                        .style(host ? UIButton.Style.DANGER : UIButton.Style.GHOST)
                        .icon(UIIcon.CLOSE))
                .setBounds(f[0]);
        layer.add(new UIButton(save, this::saveRoom)
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK))
                .setBounds(f[1]);
        int lw = Math.max(110, main.w() / 2);
        leftRect = Rect.of(main.x(), main.y(), lw, main.h());
        rightRect = Rect.of(
                leftRect.right() + Spacing.MD, main.y(), main.right() - leftRect.right() - Spacing.MD, main.h());
        int labW = 0;
        String[] rowKeys = {"name", "arena", "layout", "kit_a", "same", "kit_b", "wins", "round", "entry"};
        for (String k : rowKeys) labW = Math.max(labW, font.width(Component.translatable(K + "field." + k)));
        labW = Math.min(labW + Spacing.SM, lw / 3);
        int y = leftRect.y();
        int fx = leftRect.x() + labW;
        int fw = leftRect.right() - fx;
        int step = ROW_H + Spacing.XS;
        // имя
        row(y, labW, "name");
        nameField = layer.add(new UITextField(Component.translatable(K + "name_hint"), DuelRules.NAME_MAX));
        nameField.value(DRAFT.name).responder(s -> DRAFT.name = s);
        nameField.setBounds(Rect.of(fx, y, fw, ROW_H));
        y += step;
        // арена: дизайн по кругу (превью — справа)
        row(y, labW, "arena");
        layer.add(new UIChoice(() -> Component.translatable(K + "design." + DRAFT.design.id), dir -> {
                    DuelDesign[] all = DuelDesign.values();
                    DRAFT.design = all[Math.floorMod(DRAFT.design.ordinal() + dir, all.length)];
                }))
                .setBounds(Rect.of(fx, y, fw, ROW_H));
        y += step;
        row(y, labW, "layout");
        // «Случайная»: новое зерно — новая планировка (честность проверяет генератор, сервер строит по зерну)
        layer.add(new UIButton(Component.translatable(K + "reroll"), () -> {
                            DRAFT.design = DuelDesign.GENERATED;
                            DRAFT.seed = new java.util.Random().nextLong();
                        })
                        .style(UIButton.Style.DARK)
                        .icon(UIIcon.SETTINGS))
                .setBounds(Rect.of(fx, y, fw, ROW_H));
        y += step;
        // кит хозяина
        row(y, labW, "kit_a");
        kitChoices(fx, y, fw, true);
        y += step;
        row(y, labW, "same");
        layer.add(new UIToggle(() -> DRAFT.same, () -> {
                    DRAFT.same = !DRAFT.same;
                    kitBRow.forEach(wg -> wg.setVisible(!DRAFT.same));
                }))
                .setBounds(Rect.of(fx, y, 34, ROW_H));
        y += step;
        kitBLabel = new Label(Rect.of(leftRect.x(), y, labW, ROW_H), Component.translatable(K + "field.kit_b"));
        kitChoices(fx, y, fw, false);
        y += step;
        row(y, labW, "wins");
        layer.add(new UISegmented(
                        List.of(
                                Component.translatable(K + "wins", 1),
                                Component.translatable(K + "wins", 2),
                                Component.translatable(K + "wins", 3)),
                        () -> index(DuelRules.WINS, DRAFT.wins),
                        i -> DRAFT.wins = DuelRules.WINS[i]))
                .setBounds(Rect.of(fx, y, fw, ROW_H));
        y += step;
        row(y, labW, "round");
        List<Component> rs = new ArrayList<>();
        for (int s : DuelRules.ROUND_SECONDS) rs.add(Component.translatable(K + "minutes", s / 60));
        layer.add(new UISegmented(rs, () -> index(DuelRules.ROUND_SECONDS, DRAFT.roundSeconds), i -> {
                    DRAFT.roundSeconds = DuelRules.ROUND_SECONDS[i];
                }))
                .setBounds(Rect.of(fx, y, fw, ROW_H));
        y += step;
        row(y, labW, "entry");
        layer.add(new UISegmented(
                        List.of(Component.translatable(K + "open"), Component.translatable(K + "invite_only")),
                        () -> DRAFT.open ? 0 : 1,
                        i -> DRAFT.open = i == 0))
                .setBounds(Rect.of(fx, y, fw, ROW_H));
        kitBRow.forEach(wg -> wg.setVisible(!DRAFT.same));
        // справа: превью арены; у хозяина под ним — «Позвать игрока»: поиск по нику и игроки лобби
        int ph = host ? Math.min(rightRect.w(), rightRect.h() * 2 / 5) : Math.min(rightRect.w(), rightRect.h());
        previewRect = Rect.of(rightRect.x() + (rightRect.w() - ph) / 2, rightRect.y(), ph, ph);
        if (host) {
            int ty = previewRect.bottom() + Spacing.SM + font.lineHeight + Spacing.SM;
            labels.add(new Label(
                    Rect.of(rightRect.x(), ty, rightRect.w(), font.lineHeight + 2),
                    Component.translatable(K + "invite_title")));
            int sy = ty + font.lineHeight + 4;
            Component inv = Component.translatable(K + "invite");
            int ibw = Math.min(bw(inv, 70), rightRect.w() / 3);
            UITextField sf = layer.add(new UITextField(Component.translatable(K + "search_hint"), 16));
            sf.value(search)
                    .responder(v -> {
                        search = v;
                        refresh();
                    })
                    .onEnter(this::inviteSearched);
            sf.setBounds(Rect.of(rightRect.x(), sy, rightRect.w() - ibw - Spacing.XS, ROW_H));
            layer.add(new UIButton(inv, this::inviteSearched)
                            .style(UIButton.Style.ACCENT)
                            .icon(UIIcon.PLAY))
                    .setBounds(Rect.of(rightRect.right() - ibw, sy, ibw, ROW_H));
            int ly = sy + ROW_H + Spacing.XS;
            list = layer.add(new UIScrollArea());
            list.setBounds(Rect.of(rightRect.x(), ly, rightRect.w(), Math.max(0, rightRect.bottom() - ly)));
        }
    }

    /** Игроки лобби под поиском: ник содержит строку поиска (без регистра). */
    private static List<JsonObject> searchedPlayers() {
        String q = search.trim().toLowerCase(java.util.Locale.ROOT);
        List<JsonObject> out = new ArrayList<>();
        for (JsonObject p : array(data, "players"))
            if (q.isEmpty() || str(p, "name").toLowerCase(java.util.Locale.ROOT).contains(q)) out.add(p);
        return out;
    }

    /**
     * «Позвать» у поиска: ник совпал целиком — его; найден один — его; иначе — как введено (сервер скажет, если такого
     * нет).
     */
    private void inviteSearched() {
        String q = search.trim();
        if (q.isEmpty()) return;
        List<JsonObject> found = searchedPlayers();
        String target = q;
        for (JsonObject p : found) if (str(p, "name").equalsIgnoreCase(q)) target = str(p, "name");
        if (target.equals(q) && found.size() == 1) target = str(found.get(0), "name");
        send(new DuelPackets.Invite(target));
    }

    private void row(int y, int labW, String key) {
        labels.add(new Label(Rect.of(leftRect.x(), y, labW, ROW_H), Component.translatable(K + "field." + key)));
    }

    private static int index(int[] arr, int v) {
        for (int i = 0; i < arr.length; i++) if (arr[i] == v) return i;
        return 0;
    }

    /** Фракция и роль стороны — два переключателя по кругу. */
    private void kitChoices(int x, int y, int w, boolean a) {
        int half = (w - Spacing.XS) / 2;
        Supplier<String> faction = () -> a ? DRAFT.factionA : DRAFT.factionB;
        Supplier<String> kit = () -> a ? DRAFT.kitA : DRAFT.kitB;
        UIWidget f = layer.add(new UIChoice(() -> LobbyText.faction(faction.get()), dir -> {
                    List<String> fs = factionIds();
                    if (fs.isEmpty()) return;
                    String next = fs.get(Math.floorMod(fs.indexOf(faction.get()) + dir, fs.size()));
                    if (a) {
                        DRAFT.factionA = next;
                        DRAFT.kitA = first(kitsOf(next));
                    } else {
                        DRAFT.factionB = next;
                        DRAFT.kitB = first(kitsOf(next));
                    }
                }))
                .setBounds(Rect.of(x, y, half, ROW_H));
        UIWidget k = layer.add(new UIChoice(
                        () -> kit.get().isEmpty() ? Component.literal("—") : KitAccess.displayName(kit.get()), dir -> {
                            List<String> ks = kitsOf(faction.get());
                            if (ks.isEmpty()) return;
                            String next = ks.get(Math.floorMod(ks.indexOf(kit.get()) + dir, ks.size()));
                            if (a) DRAFT.kitA = next;
                            else DRAFT.kitB = next;
                        }))
                .setBounds(Rect.of(x + half + Spacing.XS, y, w - half - Spacing.XS, ROW_H));
        if (!a) {
            kitBRow.add(f);
            kitBRow.add(k);
        }
    }

    private void buildGuest(Rect main, Rect foot) {
        Component leave = Component.translatable(K + "leave");
        Rect[] f = footer(foot, bw(leave, Spacing.BUTTON_WIDTH));
        layer.add(new UIButton(leave, () -> send(new DuelPackets.Leave()))
                        .style(UIButton.Style.GHOST)
                        .icon(UIIcon.CLOSE))
                .setBounds(f[0]);
        previewRect = Rect.of(main.x(), main.y(), Math.min(main.h(), main.w() / 2), Math.min(main.h(), main.w() / 2));
    }

    private void buildFight(Rect main, Rect foot) {
        Component give = Component.translatable(K + "surrender");
        Rect[] f = footer(foot, bw(give, Spacing.BUTTON_WIDTH));
        layer.add(new UIButton(give, () -> send(new DuelPackets.Surrender()))
                        .style(UIButton.Style.DANGER)
                        .icon(UIIcon.CLOSE))
                .setBounds(f[0]);
        leftRect = main;
    }

    /** Списки по свежим данным: комнаты и приглашения (без комнаты) или игроки (хозяин). */
    private void refresh() {
        if (list == null) return;
        list.clear();
        int w = list.contentWidth(10_000);
        int y = 0;
        if (mode == Mode.BROWSE) {
            for (JsonObject inv : array(data, "incoming")) {
                list.place(new InviteRow(inv), Rect.of(0, y, w, ROOM_H));
                int bwid = 70;
                String from = str(inv, "from");
                list.place(
                        new UIButton(Component.translatable(K + "accept"), () -> answer(from, true))
                                .style(UIButton.Style.ACCENT),
                        Rect.of(w - 2 * bwid - Spacing.XS - Spacing.SM, y + (ROOM_H - ROW_H) / 2, bwid, ROW_H));
                list.place(
                        new UIButton(Component.translatable(K + "decline"), () -> answer(from, false))
                                .style(UIButton.Style.GHOST),
                        Rect.of(w - bwid - Spacing.SM, y + (ROOM_H - ROW_H) / 2, bwid, ROW_H));
                y += ROOM_H + Spacing.XS;
            }
            for (JsonObject r : array(data, "rooms")) {
                list.place(new RoomRow(r), Rect.of(0, y, w, ROOM_H));
                if (!flag(r, "fighting") && str(r, "guest").isEmpty() && flag(r, "open")) {
                    int id = num(r, "id");
                    list.place(
                            new UIButton(Component.translatable(K + "join"), () -> send(new DuelPackets.Join(id)))
                                    .style(UIButton.Style.ACCENT)
                                    .icon(UIIcon.PLAY),
                            Rect.of(w - 90 - Spacing.SM, y + (ROOM_H - ROW_H) / 2, 90, ROW_H));
                }
                y += ROOM_H + Spacing.XS;
            }
        } else if (mode == Mode.HOST) {
            List<JsonObject> shown = searchedPlayers();
            playersEmpty = !shown.isEmpty()
                    ? null
                    : array(data, "players").isEmpty()
                            ? Component.translatable(K + "players_empty")
                            : Component.translatable(K + "players_none");
            Component inv = Component.translatable(K + "invite");
            int ibw = Math.min(bw(inv, 70), w / 3);
            for (JsonObject p : shown) {
                String name = str(p, "name");
                list.place(new PlayerRow(p, ibw), Rect.of(0, y, w, ROW_H));
                if (!flag(p, "busy") && flag(p, "accepting"))
                    list.place(
                            new UIButton(inv, () -> send(new DuelPackets.Invite(name)))
                                    .style(UIButton.Style.DARK)
                                    .icon(UIIcon.PLAY),
                            Rect.of(w - ibw, y, ibw, ROW_H));
                y += ROW_H + 2;
            }
        }
    }

    private void rebuild() {
        UITextField.clearFocus();
        syncDraft();
        mode = computeMode();
        build();
    }

    // ================================================================ действия

    private void send(Object packet) {
        if (preview) return;
        com.pigeostudios.pwp.warfare.network.PacketHandler.INSTANCE.sendToServer(packet);
        ticks = POLL_TICKS - 4; // ответ сервера — скорее
    }

    private void answer(String from, boolean accept) {
        ClientDuel.Pending p = ClientDuel.pending();
        if (p != null && p.from().equals(from)) ClientDuel.clear();
        send(new DuelPackets.Answer(from, accept));
    }

    private void saveRoom() {
        syncDraft();
        String fB = DRAFT.same ? DRAFT.factionA : DRAFT.factionB;
        String kB = DRAFT.same ? DRAFT.kitA : DRAFT.kitB;
        send(new DuelPackets.Configure(
                DRAFT.name,
                (byte) DRAFT.design.ordinal(),
                DRAFT.seed,
                DRAFT.factionA,
                DRAFT.kitA,
                fB,
                kB,
                (byte) DRAFT.wins,
                (short) DRAFT.roundSeconds,
                DRAFT.open));
        // хозяин раньше не был — черновик станет его комнатой (не перезаписывать ответом сервера)
        if (mode == Mode.CREATE) DRAFT.loadedRoom = Integer.MIN_VALUE;
    }

    @Override
    public void tick() {
        UITextField.tickFocused();
        if (++ticks >= POLL_TICKS) {
            ticks = 0;
            request();
        }
        if (seenVersion != version) {
            seenVersion = version;
            // своя комната пришла впервые — черновик уже её; не затирать
            JsonObject mine = myRoom();
            if (mine != null && DRAFT.loadedRoom == Integer.MIN_VALUE) DRAFT.loadedRoom = num(mine, "id");
            Mode next = computeMode();
            if (next != mode) {
                if (next != Mode.CREATE) creating = false;
                rebuild();
            } else refresh();
        }
    }

    // ================================================================ отрисовка

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        PWPPauseScreen.renderMenuBackground(g, width, height);
        Fit.Density d = PWPChrome.density(width, height);
        Rect bar = PWPChrome.topBar(g, PWPTheme.Fonts.display(), width, d, 1F, null);
        PWPChrome.profileStrip(g, PWPTheme.Fonts.display(), bar, width, preview);
        drawHead(g);
        List<Label> shown = new ArrayList<>(labels);
        if (kitBLabel != null && !DRAFT.same) shown.add(kitBLabel);
        for (Label l : shown)
            g.drawString(
                    font,
                    UIDraw.ellipsize(font, l.text(), l.r().w() - 2),
                    l.r().x(),
                    l.r().y() + (l.r().h() - font.lineHeight) / 2 + 1,
                    PWPTheme.Colors.TEXT_SECONDARY);
        switch (mode) {
            case CREATE, HOST -> {
                drawPreview(g, previewRect, DRAFT.design, DRAFT.seed, true);
                if (mode == Mode.HOST) {
                    JsonObject mine = myRoom();
                    String guest = str(mine, "guest");
                    Component st = guest.isEmpty()
                            ? Component.translatable(K + "host_waiting")
                            : Component.translatable(K + "host_guest", guest);
                    g.drawString(
                            font,
                            UIDraw.ellipsize(font, st, rightRect.w()),
                            rightRect.x(),
                            previewRect.bottom() + Spacing.SM,
                            guest.isEmpty() ? PWPTheme.Colors.TEXT_ACCENT : PWPTheme.Colors.TEXT_PRIMARY);
                    if (playersEmpty != null && list != null) {
                        Rect lb = list.bounds();
                        g.drawString(
                                font,
                                UIDraw.ellipsize(font, playersEmpty, lb.w() - Spacing.SM),
                                lb.x() + Spacing.XS,
                                lb.y() + Spacing.XS,
                                PWPTheme.Colors.TEXT_SECONDARY);
                    }
                    if (DRAFT.design != DuelDesign.byId(str(mine, "design"))
                            || DRAFT.seed
                                    != (mine != null && mine.has("seed")
                                            ? mine.get("seed").getAsLong()
                                            : 0))
                        g.drawString(
                                font,
                                Component.translatable(K + "unsaved"),
                                previewRect.x() + 4,
                                previewRect.y() + 4,
                                PWPTheme.Colors.TEXT_ACCENT);
                }
            }
            case GUEST -> {
                JsonObject r = joinedRoom();
                if (r != null) {
                    drawPreview(
                            g,
                            previewRect,
                            DuelDesign.byId(str(r, "design")),
                            r.get("seed").getAsLong(),
                            true);
                    int x = previewRect.right() + Spacing.MD, y = previewRect.y();
                    g.drawString(font, roomName(r), x, y, PWPTheme.Colors.TEXT_PRIMARY);
                    g.drawString(font, kitsLine(r, true), x, y + font.lineHeight + 4, PWPTheme.Colors.TEXT_SECONDARY);
                    g.drawString(
                            font, settingsLine(r), x, y + 2 * (font.lineHeight + 4), PWPTheme.Colors.TEXT_SECONDARY);
                    g.drawString(
                            font,
                            Component.translatable(K + "guest_wait"),
                            x,
                            y + 3 * (font.lineHeight + 4),
                            PWPTheme.Colors.TEXT_ACCENT);
                }
            }
            case FIGHT -> drawFight(g);
            default -> {}
        }
        Component status = status();
        if (status != null)
            g.drawString(
                    font,
                    UIDraw.ellipsize(font, status, statusRect.w() - Spacing.XS),
                    statusRect.x() + Spacing.XS,
                    statusRect.y() + (statusRect.h() - font.lineHeight) / 2,
                    PWPTheme.Colors.TEXT_SECONDARY);
        layer.render(g, mouseX, mouseY, partialTick, width, height);
    }

    private void drawHead(GuiGraphics g) {
        Component title =
                switch (mode) {
                    case BROWSE -> Component.translatable(K + "head.browse");
                    case CREATE -> Component.translatable(K + "head.create");
                    case HOST -> Component.translatable(K + "head.host");
                    case GUEST -> Component.translatable(K + "head.guest");
                    case FIGHT -> Component.translatable(K + "head.fight");
                };
        Component sub = hint();
        g.drawString(font, title, headRect.x(), headRect.y(), PWPTheme.Colors.TEXT_PRIMARY);
        if (sub != null)
            g.drawString(
                    font,
                    UIDraw.ellipsize(font, sub, headRect.w()),
                    headRect.x(),
                    headRect.y() + font.lineHeight + 3,
                    PWPTheme.Colors.TEXT_SECONDARY);
    }

    private Component hint() {
        if (data == null) return Component.translatable("pwp_core.ui.loading");
        if (!flag(data, "active")) return Component.translatable(K + "lobby_only");
        if (!flag(data, "ready")) return Component.translatable("gui.pwpwarfare.lobby_range.loading");
        int block = num(data, "quitBlock");
        if (block > 0) return Component.translatable(K + "quit_block", block);
        return switch (mode) {
            case BROWSE -> array(data, "rooms").isEmpty()
                    ? Component.translatable(K + "hint.empty")
                    : Component.translatable(K + "hint.browse");
            case CREATE, HOST -> Component.translatable(K + "hint.editor");
            default -> null;
        };
    }

    /** Подвал: исходящее приглашение, реванш, счёт за лобби. */
    private Component status() {
        if (data == null) return null;
        JsonObject out = data.has("outgoing") ? data.getAsJsonObject("outgoing") : null;
        if (out != null) return Component.translatable(K + "status.outgoing", str(out, "to"), num(out, "seconds"));
        JsonObject last = data.has("last") ? data.getAsJsonObject("last") : null;
        if (last != null)
            return Component.translatable(K + "status.last." + str(last, "result"), str(last, "opponent"));
        JsonArray rec = data.has("record") ? data.getAsJsonArray("record") : null;
        if (rec != null && rec.size() == 3)
            return Component.translatable(
                    K + "status.record",
                    rec.get(0).getAsInt(),
                    rec.get(1).getAsInt(),
                    rec.get(2).getAsInt());
        return null;
    }

    private void drawFight(GuiGraphics g) {
        JsonObject d = data == null ? null : data.getAsJsonObject("duel");
        if (d == null) return;
        int cx = leftRect.x() + leftRect.w() / 2, cy = leftRect.y() + leftRect.h() / 3;
        Component score = Component.literal(num(d, "my") + " : " + num(d, "their"));
        g.pose().pushPose();
        g.pose().translate(cx, cy, 0);
        g.pose().scale(3F, 3F, 1F);
        g.drawString(font, score, -font.width(score) / 2, -font.lineHeight / 2, PWPTheme.Colors.TEXT_PRIMARY);
        g.pose().popPose();
        Component vs = Component.translatable(K + "fight_vs", str(d, "opponent"), num(d, "round"), num(d, "wins"));
        g.drawString(font, vs, cx - font.width(vs) / 2, cy + 22, PWPTheme.Colors.TEXT_SECONDARY);
    }

    private static Component roomName(JsonObject r) {
        String n = str(r, "name");
        return n.isEmpty() ? Component.translatable(K + "room_default", str(r, "owner")) : Component.literal(n);
    }

    /** «Стрелок против Снайпера» (или «Все — Медик»); {@code mineB} — я соперник (сторона B). */
    private static Component kitsLine(JsonObject r, boolean mineB) {
        String a = str(r, "kitA"), b = str(r, "kitB");
        if (a.equals(b) && str(r, "factionA").equals(str(r, "factionB")))
            return Component.translatable(
                    K + "kits_same", KitAccess.displayName(a), LobbyText.faction(str(r, "factionA")));
        return mineB
                ? Component.translatable(K + "kits_you", KitAccess.displayName(b), KitAccess.displayName(a))
                : Component.translatable(K + "kits_vs", KitAccess.displayName(a), KitAccess.displayName(b));
    }

    private static Component settingsLine(JsonObject r) {
        return Component.translatable(
                K + "settings_line",
                Component.translatable(K + "design." + DuelDesign.byId(str(r, "design")).id),
                num(r, "wins"),
                num(r, "roundSeconds") / 60,
                Component.translatable(flag(r, "open") ? K + "open" : K + "invite_only"));
    }

    // ================================================================ превью арены

    /** Арена сверху: пол, стены, укрытия (темнее — выше), места сторон точками. */
    static void drawPreview(GuiGraphics g, Rect r, DuelDesign design, long seed, boolean spawns) {
        if (r.w() <= 0 || r.h() <= 0) return;
        int h = LobbyRange.DUEL_HALF;
        int n = 2 * h + 3;
        int cell = Math.max(1, Math.min(r.w(), r.h()) / n);
        int size = cell * n;
        int x0 = r.x() + (r.w() - size) / 2, y0 = r.y() + (r.h() - size) / 2;
        DuelDesign t = design.theme(seed);
        UIDraw.rect(g, Rect.of(x0, y0, size, size), color(t.wall));
        UIDraw.rect(g, Rect.of(x0 + cell, y0 + cell, size - 2 * cell, size - 2 * cell), color(t.floor));
        int cover = color(t.cover);
        // север (+Z, соперник) — сверху
        for (int dx = -h; dx <= h; dx++)
            for (int dz = -h; dz <= h; dz++) {
                int ch = design.coverHeight(dx, dz, seed);
                if (ch == 0) continue;
                int c = shade(cover, 1F - 0.12F * (ch - 1));
                g.fill(
                        x0 + (dx + h + 1) * cell,
                        y0 + (h - dz + 1) * cell,
                        x0 + (dx + h + 2) * cell,
                        y0 + (h - dz + 2) * cell,
                        c);
            }
        if (spawns) {
            int s = Math.max(3, cell * 2);
            int mx = x0 + (h + 1) * cell + cell / 2;
            int ya = y0 + (h + LobbyRange.DUEL_SPAWN + 1) * cell + cell / 2;
            int yb = y0 + (h - LobbyRange.DUEL_SPAWN + 1) * cell + cell / 2;
            UIDraw.rect(g, Rect.of(mx - s / 2, ya - s / 2, s, s), PWPTheme.Colors.TEAM_BLUE);
            UIDraw.rect(g, Rect.of(mx - s / 2, yb - s / 2, s, s), PWPTheme.Colors.TEAM_RED);
        }
        UIDraw.outline(g, Rect.of(x0, y0, size, size), 0x66000000);
    }

    private static int shade(int argb, float k) {
        int r = (int) (((argb >> 16) & 0xFF) * k), gg = (int) (((argb >> 8) & 0xFF) * k), b = (int) ((argb & 0xFF) * k);
        return (argb & 0xFF000000) | (r << 16) | (gg << 8) | b;
    }

    /** Цвет материала арены на превью (близко к блоку в мире). */
    private static int color(LobbyRange.Material m) {
        return switch (m) {
            case ARENA_FLOOR -> 0xFFA0A0A0;
            case ARENA_FLOOR_MOSS -> 0xFF6E7F5A;
            case ARENA_FLOOR_DARK -> 0xFF35333A;
            case ARENA_FLOOR_SAND -> 0xFFD9CA9C;
            case ARENA_WALL -> 0xFF2B2B31;
            case ARENA_WALL_RUIN -> 0xFF5F5F5F;
            case ARENA_WALL_CONCRETE -> 0xFF6F7376;
            case ARENA_WALL_SAND -> 0xFFB39A62;
            case COVER -> 0xFF7A5A36;
            case COVER_STONE -> 0xFF8A8A8A;
            case COVER_CONCRETE -> 0xFFC2C2C2;
            case COVER_SAND -> 0xFFE6D5A2;
            case COVER_CONTAINER -> 0xFF3B7F88;
            default -> 0xFF808080;
        };
    }

    // ================================================================ строки списков

    /** Комната в списке: превью, имя и хозяин, киты, настройки, состояние. */
    private final class RoomRow extends UIWidget {
        private final JsonObject r;

        RoomRow(JsonObject r) {
            super(0, 0, 0, 0);
            this.r = r;
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float pt) {
            Rect b = bounds();
            UIDraw.glass(g, b, opacity(), isMouseOver(mx, my));
            Rect pv = Rect.of(b.x() + 3, b.y() + 3, b.h() - 6, b.h() - 6);
            drawPreview(
                    g,
                    pv,
                    DuelDesign.byId(str(r, "design")),
                    r.has("seed") ? r.get("seed").getAsLong() : 0,
                    false);
            int x = pv.right() + Spacing.SM;
            int tw = b.right() - 100 - x;
            int y = b.y() + 4;
            Component name = Component.empty()
                    .append(roomName(r))
                    .append(Component.literal("  "))
                    .append(Component.translatable(K + "owner", str(r, "owner"))
                            .withStyle(s -> s.withColor(PWPTheme.Colors.TEXT_SECONDARY)));
            g.drawString(font, UIDraw.ellipsize(font, name, tw), x, y, PWPTheme.Colors.TEXT_PRIMARY);
            g.drawString(
                    font,
                    UIDraw.ellipsize(font, kitsLine(r, false), tw),
                    x,
                    y + font.lineHeight + 3,
                    PWPTheme.Colors.TEXT_SECONDARY);
            g.drawString(
                    font,
                    UIDraw.ellipsize(font, settingsLine(r), tw),
                    x,
                    y + 2 * (font.lineHeight + 3),
                    PWPTheme.Colors.TEXT_SECONDARY);
            Component state;
            int c = PWPTheme.Colors.TEXT_SECONDARY;
            if (flag(r, "fighting")) {
                state = Component.translatable(K + "state.fight", str(r, "guest"), num(r, "scoreA"), num(r, "scoreB"));
                c = PWPTheme.Colors.TEXT_ACCENT;
            } else if (!str(r, "guest").isEmpty()) state = Component.translatable(K + "state.full");
            else if (!flag(r, "open")) state = Component.translatable(K + "state.private");
            else state = null;
            if (state != null) {
                Component s = UIDraw.ellipsize(font, state, 96);
                g.drawString(font, s, b.right() - font.width(s) - Spacing.SM, b.y() + (b.h() - font.lineHeight) / 2, c);
            }
        }
    }

    /** Приглашение: кто зовёт, комната, твоя роль против его, до скольких, сколько секунд. */
    private final class InviteRow extends UIWidget {
        private final JsonObject r;

        InviteRow(JsonObject r) {
            super(0, 0, 0, 0);
            this.r = r;
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float pt) {
            Rect b = bounds();
            UIDraw.glass(g, b, opacity(), true);
            UIDraw.accentBar(g, b.x(), b.y(), b.h(), Spacing.ACCENT_BAR, PWPTheme.Colors.ACCENT);
            Rect pv = Rect.of(b.x() + 5, b.y() + 3, b.h() - 6, b.h() - 6);
            drawPreview(
                    g,
                    pv,
                    DuelDesign.byId(str(r, "design")),
                    r.has("seed") ? r.get("seed").getAsLong() : 0,
                    false);
            int x = pv.right() + Spacing.SM, tw = b.right() - 170 - x, y = b.y() + 4;
            Component head = Component.translatable(K + "invite_from", str(r, "from"), num(r, "seconds"));
            g.drawString(font, UIDraw.ellipsize(font, head, tw), x, y, PWPTheme.Colors.TEXT_ACCENT);
            JsonObject named = r.deepCopy();
            named.addProperty("owner", str(r, "from"));
            g.drawString(
                    font,
                    UIDraw.ellipsize(font, roomName(named), tw),
                    x,
                    y + font.lineHeight + 3,
                    PWPTheme.Colors.TEXT_PRIMARY);
            g.drawString(
                    font,
                    UIDraw.ellipsize(font, kitsLine(r, true), tw),
                    x,
                    y + 2 * (font.lineHeight + 3),
                    PWPTheme.Colors.TEXT_SECONDARY);
        }
    }

    /** Игрок лобби: ник и почему нельзя позвать (справа, где у свободного кнопка шириной {@code buttonW}). */
    private final class PlayerRow extends UIWidget {
        private final JsonObject p;
        private final int buttonW;

        PlayerRow(JsonObject p, int buttonW) {
            super(0, 0, 0, 0);
            this.p = p;
            this.buttonW = buttonW;
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float pt) {
            Rect b = bounds();
            UIDraw.rect(g, b, PWPTheme.Colors.SURFACE);
            int y = b.y() + (b.h() - font.lineHeight) / 2 + 1;
            g.drawString(
                    font,
                    UIDraw.ellipsize(font, Component.literal(str(p, "name")), b.w() - buttonW - Spacing.SM * 2),
                    b.x() + Spacing.SM,
                    y,
                    PWPTheme.Colors.TEXT_PRIMARY);
            Component why = flag(p, "inDuel")
                    ? Component.translatable(K + "player.in_duel")
                    : flag(p, "busy")
                            ? Component.translatable(K + "player.busy")
                            : !flag(p, "accepting") ? Component.translatable(K + "player.closed") : null;
            if (why != null)
                g.drawString(font, why, b.right() - font.width(why) - Spacing.SM, y, PWPTheme.Colors.TEXT_SECONDARY);
        }
    }

    // ================================================================ ввод

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (UITextField.hasFocus()) UITextField.clearFocus();
            else onClose();
            return true;
        }
        if (UITextField.hasFocus() && UITextField.keyPressedFocused(keyCode, scanCode, modifiers)) return true;
        if (layer.keyPressed(keyCode, scanCode, modifiers)) return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        return UITextField.charTypedFocused(c, modifiers) || super.charTyped(c, modifiers);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        UITextField.clearFocus();
        if (layer.mouseClicked(mx, my, button)) return true;
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        layer.mouseReleased(mx, my, button);
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (layer.mouseScrolled(mx, my, delta)) return true;
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public boolean isPauseScreen() {
        return parent == null || parent.isPauseScreen();
    }

    @Override
    public void onClose() {
        UITextField.clearFocus();
        Minecraft.getInstance().setScreen(parent);
    }
}
