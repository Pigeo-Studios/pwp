package com.pwp.cosmetics.gui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.time.GameClock;
import com.pwp.coreclient.gui.screens.PWPChrome;
import com.pwp.coreclient.gui.screens.PWPPauseScreen;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.network.ClientResponseCache;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.ClientDataResponses;
import com.pwp.coreclient.network.data.DataRequest;
import com.pwp.coreclient.progress.InfoBlock;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UINav;
import com.pwp.coreclient.ui.UIScrollArea;
import com.pwp.coreclient.ui.UIToast;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import com.pwp.cosmetics.EventData;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Карточка «Праздник» в «Меню PWP» ({@code docs/HOLIDAY_EVENTS_PLAN.md} §4.3): валюта события и дневной потолок,
 * магазин дня (4 предложения, как в Valorant: свои у каждого, меняются в полночь МСК), «Ночной рынок» в фазе «после»,
 * дорожка за заработанное и задания события. Данные — тип {@link EventData#TYPE}; покупка — {@link EventData.Buy} (цену
 * и наличие проверяет core). Тест-стенд: {@code /pwpui open core.event}.
 */
@OnlyIn(Dist.CLIENT)
public class EventScreen extends Screen {
    private static final Logger LOG = LoggerFactory.getLogger(EventScreen.class);

    /** Последний ответ сервера ({@code {ok, data}}) и его номер — экран перекладывает блоки по смене номера. */
    static volatile JsonObject last;

    static volatile int version;
    private static boolean listening;

    private final Screen parent;
    private final boolean preview;
    private final UILayer layer = new UILayer();
    private final List<InfoBlock> blocks = new ArrayList<>();
    private UIScrollArea area;
    private Rect panel = Rect.of(0, 0, 0, 0);
    private Rect offersRow = Rect.of(0, 0, 0, 0);
    private int laidOutFor = -1;
    private boolean buying;

    public EventScreen(Screen parent) {
        this(parent, false);
    }

    private EventScreen(Screen parent, boolean preview) {
        super(Component.translatable("pwp_core.hub.event.title"));
        this.parent = parent;
        this.preview = preview;
    }

    /** Превью без сети: «Зимний фронт», день 5, два предложения куплено. */
    public static EventScreen preview() {
        JsonObject d = new JsonObject();
        JsonObject ev = new JsonObject();
        JsonObject title = new JsonObject();
        title.addProperty("ru", "Зимний фронт");
        title.addProperty("uk", "Зимовий фронт");
        title.addProperty("en", "Winter Front");
        ev.add("title", title);
        JsonObject cur = new JsonObject();
        JsonObject cname = new JsonObject();
        cname.addProperty("ru", "Снежинки");
        cname.addProperty("uk", "Сніжинки");
        cname.addProperty("en", "Snowflakes");
        cur.add("name", cname);
        ev.add("currency", cur);
        d.add("event", ev);
        d.addProperty("phase", "live");
        d.addProperty("balance", 145);
        d.addProperty("earned", 215);
        d.addProperty("dayEarned", 40);
        d.addProperty("dayCap", 75);
        d.addProperty("nextDayAt", GameClock.realMillis() + 5 * 3_600_000L);
        JsonArray offers = new JsonArray();
        offers.add(item("patch_ny_tree", "Нашивка «Ёлка»", 50, true, 0));
        offers.add(item("finish_ny_frost", "Отделка «Иней»", 120, false, 0));
        offers.add(item("title_ny_ded_moroz", "Дед Мороз", 150, false, 0));
        offers.add(item("finish_ny_garland", "★ Отделка «Гирлянда»", 180, false, 0));
        d.add("offers", offers);
        d.add("market", new JsonArray());
        JsonArray track = new JsonArray();
        int[] th = {40, 100, 180, 280, 400};
        for (int t : th) {
            JsonObject o = new JsonObject();
            o.addProperty("threshold", t);
            o.addProperty("reached", 215 >= t);
            o.addProperty("tokens", t == 100 ? 20 : 0);
            if (t != 100) o.add("item", item("x", t == 400 ? "Зимний фронт 26/27" : "Нашивка", 0, 215 >= t, 0));
            track.add(o);
        }
        d.add("track", track);
        JsonArray quests = new JsonArray();
        JsonObject q = new JsonObject();
        q.addProperty("kind", "revives");
        q.addProperty("target", 15);
        q.addProperty("progress", 9);
        q.addProperty("done", false);
        q.addProperty("rewardTokens", 40);
        quests.add(q);
        d.add("quests", quests);
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.add("data", d);
        last = o;
        version++;
        return new EventScreen(null, true);
    }

    private static JsonObject item(String id, String name, int price, boolean owned, int discount) {
        JsonObject o = new JsonObject();
        o.addProperty("skinId", id);
        o.addProperty("name", name);
        o.addProperty("owned", owned);
        if (price > 0) o.addProperty("price", price);
        if (discount > 0) o.addProperty("discount", discount);
        return o;
    }

    /** Как часто карточка «Праздник» в «Меню PWP» переспрашивает, идёт ли событие, мс. */
    private static final long HUB_REFRESH_MS = 60_000L;

    private static long hubAskedAt;

    /**
     * Видна ли карточка «Праздник» в «Меню PWP»: только пока идёт событие (в любой фазе — и «Ночной рынок» после).
     * Ответа ещё нет или он старше {@link #HUB_REFRESH_MS} — спрашивает сервер (не чаще раза в минуту); карточка
     * появится при следующей раскладке меню (смена раздела, повторное открытие). Core недоступен — не видна.
     */
    public static boolean hubVisible() {
        long now = GameClock.realMillis();
        if (now - hubAskedAt >= HUB_REFRESH_MS) {
            hubAskedAt = now;
            request();
        }
        return event() != null;
    }

    static void request() {
        if (Minecraft.getInstance().getConnection() == null) return;
        if (!listening) {
            listening = true;
            ClientDataResponses.listen((type, json) -> {
                if (!EventData.TYPE.equals(type)) return;
                try {
                    last = JsonParser.parseString(json).getAsJsonObject();
                } catch (RuntimeException e) {
                    LOG.warn("Праздник: ответ сервера не разобран", e);
                    last = new JsonObject();
                }
                version++;
            });
        }
        PacketHandler.INSTANCE.sendToServer(new DataRequest(EventData.TYPE, ""));
    }

    @Override
    protected void init() {
        if (!preview) request();
        layer.clear();
        blocks.clear();
        Fit.Density d = PWPChrome.density(width, height);
        int m = d == Fit.Density.COMPACT ? Spacing.SM : PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(d);
        int footer = PWPChrome.footerHeight(d);
        int actionH = d == Fit.Density.COMPACT ? Spacing.BUTTON_SMALL_HEIGHT : Spacing.BUTTON_HEIGHT;
        int w = Math.min(width - 2 * m, Spacing.MENU_WIDTH_MAX * 2);
        Rect body = Rect.of((width - w) / 2, top + m / 2, w, height - top - footer - m);
        // предложения — в два ряда: четверть ширины резала название и цену «…» (стенд 05.12)
        Rect[] v = Flow.column(body, Spacing.SM, Flow.Justify.START, 2 * actionH + Spacing.SM, Flow.flex(1), actionH);
        offersRow = v[0];
        panel = v[1];
        area = layer.add(new UIScrollArea());
        area.setBounds(panel);
        blocks.add(new InfoBlock(this::headTitle, this::walletRows));
        blocks.add(new InfoBlock(() -> Component.translatable("pwp_cosmetics.event.track"), this::trackRows));
        blocks.add(new InfoBlock(this::adventTitle, this::adventRows));
        blocks.add(new InfoBlock(() -> Component.translatable("pwp_cosmetics.event.quests"), this::questRows));
        int bw = Math.min(Spacing.BUTTON_WIDTH, w / 3);
        Rect[] foot = Flow.row(v[2], Spacing.SM, Flow.Justify.START, Flow.flex(1), bw);
        layer.add(new UIButton(UINav.backLabel(parent), this::onClose)
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK))
                .setBounds(foot[1]);
        layoutAll();
    }

    /** Кнопки предложений (магазин дня или рынок) и блоки в прокрутке. */
    private void layoutAll() {
        laidOutFor = version;
        for (com.pwp.coreclient.ui.UIWidget w : new ArrayList<>(layer.widgets())) {
            if (w instanceof OfferButton) layer.remove(w);
        }
        List<JsonObject> offers = shownOffers();
        if (!offers.isEmpty()) {
            Rect[] cells = offerCells(offersRow, offers.size());
            for (int i = 0; i < offers.size(); i++) {
                JsonObject o = offers.get(i);
                String id = str(o, "skinId");
                boolean owned = bool(o, "owned");
                OfferButton b = new OfferButton(Component.literal(str(o, "name")), offerPrice(o), () -> buy(id));
                b.style(owned ? UIButton.Style.GHOST : UIButton.Style.PRIMARY).icon(owned ? UIIcon.CHECK : UIIcon.STAR);
                b.setEnabled(!owned && !buying && !preview);
                layer.add(b).setBounds(cells[i]);
            }
        }
        area.clear();
        int total = 0;
        for (InfoBlock b : blocks) total += b.measure(panel.w()) + Spacing.SM;
        int cw = area.contentWidth(total);
        int y = 0;
        for (InfoBlock b : blocks) {
            int h = b.measure(cw);
            area.place(b, Rect.of(0, y, cw, h));
            y += h + Spacing.SM;
        }
    }

    /** Ячейки предложений: два ряда, в верхнем — половина с округлением вверх (4 → 2×2, 6 → 3×2, 1–2 → один ряд). */
    static Rect[] offerCells(Rect area, int n) {
        Rect[] out = new Rect[n];
        if (n <= 0) return out;
        int top = n <= 2 ? n : (n + 1) / 2;
        Rect[] rows = Flow.column(area, Spacing.SM, Flow.Justify.START, Flow.flex(1), Flow.flex(1));
        int k = 0;
        for (int r = 0; r < 2 && k < n; r++) {
            int count = r == 0 ? top : n - top;
            if (count <= 0) break;
            int[] parts = new int[top]; // ширина ячейки одна во всех рядах
            java.util.Arrays.fill(parts, Flow.flex(1));
            Rect[] cells = Flow.row(rows[n <= 2 ? 0 : r], Spacing.SM, Flow.Justify.START, parts);
            for (int i = 0; i < count; i++) out[k++] = cells[i];
        }
        return out;
    }

    /**
     * Кнопка предложения — свой класс, чтобы перекладка находила и убирала только их. Цена справа рисуется всегда
     * целиком, «…» получает только название.
     */
    static final class OfferButton extends UIButton {
        private final Component price;

        OfferButton(Component name, Component price, Runnable onPress) {
            super(name, onPress);
            this.price = price;
        }

        @Override
        protected void renderContent(GuiGraphics g, int textColor) {
            var font = font();
            Rect inner = bounds().inset(Spacing.SM, 0, Spacing.SM, 0).translate(0, contentShift);
            int iconSize = Spacing.ICON_SIZE;
            boolean showIcon = icon != null && height >= iconSize + 2 * Spacing.XXS && inner.w() > iconSize * 3;
            int iconBlock = showIcon ? iconSize + Spacing.SM : 0;
            int priceW = font.width(price);
            int textY = inner.y() + (height - font.lineHeight) / 2 + 1;
            if (showIcon) {
                com.pwp.coreclient.ui.UIDraw.icon(
                        g, icon, inner.x(), inner.y() + (height - iconSize) / 2, iconSize, contentIconColor);
            }
            int nameW = Math.max(0, inner.w() - iconBlock - priceW - Spacing.SM);
            Component shown = com.pwp.coreclient.ui.UIDraw.ellipsize(font, label, nameW);
            com.pwp.coreclient.ui.UIDraw.text(g, font, shown, inner.x() + iconBlock, textY, textColor, true);
            com.pwp.coreclient.ui.UIDraw.text(g, font, price, inner.right() - priceW, textY, textColor, true);
        }
    }

    private void buy(String skinId) {
        if (buying || preview || skinId.isEmpty()) return;
        buying = true;
        ClientResponseCache.actionResultListener = json -> {
            if (json == null
                    || !json.has("action")
                    || !EventData.ACTION_BUY.equals(json.get("action").getAsString())) return;
            ClientResponseCache.actionResultListener = null;
            boolean ok = json.has("success") && json.get("success").getAsBoolean();
            String err = json.has("error") ? json.get("error").getAsString() : "";
            Minecraft.getInstance().execute(() -> {
                buying = false;
                if (ok) UIToast.showKey("pwp_cosmetics.event.buy.ok", UIToast.Kind.SUCCESS);
                else UIToast.showKey(err.isEmpty() ? "pwp_cosmetics.event.buy.failed" : err, UIToast.Kind.ERROR);
                laidOutFor = -1;
            });
        };
        PacketHandler.INSTANCE.sendToServer(new EventData.Buy(skinId));
        laidOutFor = -1;
    }

    // ===================================================== данные

    private static JsonObject data() {
        JsonObject o = last;
        return o != null && bool(o, "ok") && o.has("data") && o.get("data").isJsonObject()
                ? o.getAsJsonObject("data")
                : null;
    }

    private static JsonObject event() {
        JsonObject d = data();
        return d == null || !d.has("event") || !d.get("event").isJsonObject() ? null : d.getAsJsonObject("event");
    }

    private List<JsonObject> shownOffers() {
        JsonObject d = data();
        List<JsonObject> out = new ArrayList<>();
        if (d == null) return out;
        String key = "market".equals(str(d, "phase")) || "afterglow".equals(str(d, "phase")) ? "market" : "offers";
        if (d.has(key) && d.get(key).isJsonArray()) {
            for (JsonElement e : d.getAsJsonArray(key)) if (e.isJsonObject()) out.add(e.getAsJsonObject());
        }
        return out.size() > 6 ? out.subList(0, 6) : out;
    }

    /** Цена предложения справа на кнопке: «150», «90 (−40%)» или «есть». */
    private static Component offerPrice(JsonObject o) {
        if (bool(o, "owned")) return Component.translatable("pwp_cosmetics.event.offer_owned");
        int discount = o.has("discount") ? o.get("discount").getAsInt() : 0;
        long price = o.has("price") ? o.get("price").getAsLong() : 0;
        return discount > 0
                ? Component.translatable("pwp_cosmetics.event.offer_sale", price, discount)
                : Component.literal(String.valueOf(price));
    }

    /** Текст события на языке клиента ({@code {"ru","uk","en"}}), запасной — ru. */
    public static String text(JsonObject o, String key) {
        if (o == null || !o.has(key) || !o.get(key).isJsonObject()) return "";
        JsonObject t = o.getAsJsonObject(key);
        String lang = Minecraft.getInstance().options.languageCode.toLowerCase(Locale.ROOT);
        String code = lang.startsWith("uk") ? "uk" : lang.startsWith("en") ? "en" : "ru";
        if (t.has(code)) return t.get(code).getAsString();
        return t.has("ru") ? t.get("ru").getAsString() : "";
    }

    private Component headTitle() {
        String t = text(event(), "title");
        return t.isEmpty() ? Component.translatable("pwp_core.hub.event.title") : Component.literal(t);
    }

    private static String currency() {
        JsonObject ev = event();
        JsonObject cur =
                ev == null || !ev.has("currency") || !ev.get("currency").isJsonObject()
                        ? null
                        : ev.getAsJsonObject("currency");
        return text(cur, "name");
    }

    private List<InfoBlock.Row> stateRows() {
        JsonObject o = last;
        String key = o == null
                ? "pwp_cosmetics.event.loading"
                : !bool(o, "ok") ? "pwp_cosmetics.event.offline" : "pwp_cosmetics.event.none";
        return List.of(InfoBlock.Row.text(Component.translatable(key)));
    }

    private List<InfoBlock.Row> walletRows() {
        JsonObject d = data();
        if (d == null || event() == null) return stateRows();
        List<InfoBlock.Row> rows = new ArrayList<>();
        String greeting = text(event(), "greeting");
        if (!greeting.isEmpty()) rows.add(InfoBlock.Row.text(Component.literal(greeting)));
        String phase = str(d, "phase");
        rows.add(InfoBlock.Row.kv(
                Component.translatable("pwp_cosmetics.event.phase"),
                Component.translatable("pwp_cosmetics.event.phase." + (phase.isEmpty() ? "off" : phase))));
        rows.add(InfoBlock.Row.accent(
                Component.literal(currency()), Component.literal(String.valueOf(lng(d, "balance")))));
        long cap = lng(d, "dayCap");
        if (cap > 0) {
            long day = lng(d, "dayEarned");
            rows.add(InfoBlock.Row.bar(
                    Component.translatable("pwp_cosmetics.event.today"),
                    Component.literal(day + " / " + cap),
                    Math.min(1F, day / (float) cap),
                    0F,
                    PWPTheme.Colors.ACCENT));
        }
        if (d.has("nextDayAt")) {
            long left = Math.max(0, lng(d, "nextDayAt") - GameClock.realMillis()) / 60_000;
            rows.add(InfoBlock.Row.kv(
                    Component.translatable("pwp_cosmetics.event.next_offers"),
                    Component.translatable("pwp_cosmetics.event.hm", left / 60, left % 60)));
        }
        rows.add(InfoBlock.Row.text(Component.translatable("pwp_cosmetics.event.how_earn")));
        return rows;
    }

    private List<InfoBlock.Row> trackRows() {
        JsonObject d = data();
        if (d == null || !d.has("track")) return stateRows();
        List<InfoBlock.Row> rows = new ArrayList<>();
        long earned = lng(d, "earned");
        for (JsonElement e : d.getAsJsonArray("track")) {
            if (!e.isJsonObject()) continue;
            JsonObject t = e.getAsJsonObject();
            long th = lng(t, "threshold");
            boolean reached = bool(t, "reached");
            Component what;
            if (t.has("item") && t.get("item").isJsonObject())
                what = Component.literal(str(t.getAsJsonObject("item"), "name"));
            else what = Component.translatable("pwp_cosmetics.event.track_tokens", lng(t, "tokens"), currency());
            rows.add(InfoBlock.Row.bar(
                    what,
                    Component.literal(Math.min(earned, th) + " / " + th),
                    Math.min(1F, earned / (float) Math.max(1, th)),
                    0F,
                    reached ? PWPTheme.Colors.SUCCESS_LIGHT : PWPTheme.Colors.ACCENT));
        }
        if (rows.isEmpty()) rows.add(InfoBlock.Row.text(Component.translatable("pwp_cosmetics.event.none")));
        return rows;
    }

    private static JsonObject advent() {
        JsonObject d = data();
        return d == null || !d.has("advent") || !d.get("advent").isJsonObject() ? null : d.getAsJsonObject("advent");
    }

    private Component adventTitle() {
        String t = text(advent(), "title");
        return t.isEmpty() ? Component.translatable("pwp_cosmetics.event.advent") : Component.literal(t);
    }

    /** «12 дней фронта»: открыто N из 12, что в ячейках; нет календаря — строка «нет». */
    private List<InfoBlock.Row> adventRows() {
        JsonObject a = advent();
        if (data() == null) return stateRows();
        if (a == null) return List.of(InfoBlock.Row.text(Component.translatable("pwp_cosmetics.event.advent_none")));
        List<InfoBlock.Row> rows = new ArrayList<>();
        long opened = lng(a, "opened");
        JsonArray cells = a.has("cells") && a.get("cells").isJsonArray() ? a.getAsJsonArray("cells") : new JsonArray();
        int total = Math.max(1, cells.size());
        rows.add(InfoBlock.Row.bar(
                Component.translatable("pwp_cosmetics.event.advent_opened"),
                Component.literal(opened + " / " + cells.size()),
                Math.min(1F, opened / (float) total),
                0F,
                PWPTheme.Colors.ACCENT));
        rows.add(InfoBlock.Row.text(Component.translatable(
                "pwp_cosmetics.event.advent_hint",
                lng(a, "minMatchSeconds") / 60,
                lng(a, "todayLeft"),
                lng(a, "available"))));
        for (int i = 0; i < cells.size(); i++) {
            if (!cells.get(i).isJsonObject()) continue;
            JsonObject c = cells.get(i).getAsJsonObject();
            String what = c.has("item") && c.get("item").isJsonObject()
                    ? str(c.getAsJsonObject("item"), "name")
                    : "+" + lng(c, "tokens") + " " + currency();
            if (c.has("item") && lng(c, "tokens") > 0) what += " · +" + lng(c, "tokens") + " " + currency();
            Component label = Component.translatable("pwp_cosmetics.event.advent_cell", i + 1);
            rows.add(
                    i < opened
                            ? InfoBlock.Row.accent(label, Component.literal("✓ " + what))
                            : InfoBlock.Row.kv(label, Component.literal(what)));
        }
        return rows;
    }

    private List<InfoBlock.Row> questRows() {
        JsonObject d = data();
        if (d == null || !d.has("quests")) return stateRows();
        List<InfoBlock.Row> rows = new ArrayList<>();
        for (JsonElement e : d.getAsJsonArray("quests")) {
            if (!e.isJsonObject()) continue;
            JsonObject q = e.getAsJsonObject();
            long target = Math.max(1, lng(q, "target"));
            long pr = lng(q, "progress");
            Component label = Component.translatable("pwp_core.quest." + str(q, "kind"), target);
            String reward = q.has("item") && q.get("item").isJsonObject()
                    ? str(q.getAsJsonObject("item"), "name")
                    : lng(q, "rewardTokens") + " " + currency();
            rows.add(InfoBlock.Row.bar(
                    Component.translatable(
                            bool(q, "daily") ? "pwp_cosmetics.event.quest_daily" : "pwp_cosmetics.event.quest",
                            label,
                            reward),
                    Component.literal(pr + " / " + target),
                    Math.min(1F, pr / (float) target),
                    0F,
                    bool(q, "done") ? PWPTheme.Colors.SUCCESS_LIGHT : PWPTheme.Colors.ACCENT));
        }
        if (rows.isEmpty()) rows.add(InfoBlock.Row.text(Component.translatable("pwp_cosmetics.event.none")));
        return rows;
    }

    static String str(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    static boolean bool(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsBoolean();
    }

    static long lng(JsonObject o, String k) {
        try {
            return o != null && o.has(k) && o.get(k).isJsonPrimitive()
                    ? o.get(k).getAsLong()
                    : 0;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    // ===================================================== экран

    @Override
    public void tick() {
        if (laidOutFor != version && area != null) layoutAll();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        PWPPauseScreen.renderMenuBackground(g, width, height);
        Fit.Density d = PWPChrome.density(width, height);
        PWPChrome.topBar(g, PWPTheme.Fonts.display(), width, d, 1F, title);
        layer.render(g, mouseX, mouseY, partialTick, width, height);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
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
        if (ClientResponseCache.actionResultListener != null) ClientResponseCache.actionResultListener = null;
        Minecraft.getInstance().setScreen(parent);
    }
}
