package com.pwp.cosmetics.gui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.cosmetics.CosmeticRules;
import com.pwp.api.util.LogOnce;
import com.pwp.coreclient.cosmetics.CatalogQuery;
import com.pwp.coreclient.cosmetics.Showcase;
import com.pwp.coreclient.gui.screens.PWPChrome;
import com.pwp.coreclient.gui.screens.PWPRotatingBackground;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.network.ClientResponseCache;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.ClientDataResponses;
import com.pwp.coreclient.network.data.DataRequest;
import com.pwp.coreclient.network.data.ShopData;
import com.pwp.coreclient.ui.UIBackdrop;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UIScrollArea;
import com.pwp.coreclient.ui.UISegmented;
import com.pwp.coreclient.ui.UITextField;
import com.pwp.coreclient.ui.UIToast;
import com.pwp.coreclient.ui.UITooltip;
import com.pwp.coreclient.ui.UIWidget;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Grid;
import com.pwp.coreclient.ui.layout.NameBadgeFit;
import com.pwp.coreclient.ui.layout.Rect;
import com.pwp.cosmetics.CosmeticsMod;
import com.pwp.cosmetics.client.CosmeticBadges;
import com.pwp.cosmetics.client.CosmeticClientState;
import com.pwp.cosmetics.network.PacketCosmeticEquip;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * «Арсенал» — одна витрина косметики (этап 8 беты, «Меню PWP» → Профиль): скины стволов, титулы, нашивки и покупка за
 * Coins. Бывший отдельный «Магазин» — вкладка «Купить» здесь же (карточка «Магазин» открывает её, {@link #shop}).
 *
 * <p>Слева — плитки с крупным превью (ствол — модель TaCZ в этом скине, титул — текстом цвета редкости, нашивка —
 * значком), названием в 2–3 строки, полосой редкости и бейджем состояния (надето / получено / цена / замок с
 * прогрессом); порядок — {@link Showcase#order}. Сверху — вкладки с числом предметов и баланс Coins. Справа — панель
 * выбранного: превью, название, чипы редкости и слота, «как получить» с прогрессом, «так вас видят другие»
 * ({@link CosmeticBadges#draw} + {@link NameBadgeFit}) и одна главная кнопка по {@link Showcase.State}.
 *
 * <p>Данные — тип {@code arsenal} ({@code ArsenalData}), «Надеть» — {@link PacketCosmeticEquip} (владение проверяет
 * сервер), «Купить» — {@link ShopData.Buy} (баланс и цена — core). Скин меняет только вид: предмет кита и GunId не
 * трогаются никогда. Данные идут через {@link Source}: в игре — {@link #NETWORK}, в тест-стенде UI — фикстура.
 */
@OnlyIn(Dist.CLIENT)
public class SkinInventoryScreen extends Screen {
    private static final Logger LOG = LoggerFactory.getLogger(SkinInventoryScreen.class);

    /** Источник данных и действий экрана. */
    public interface Source {
        /** Запросить сетку (ответ — {@link #poll}). */
        void request();

        /** Пришедший ответ {@code arsenal} (забирает его) или null. */
        JsonObject poll();

        /** Надеть ({@code skinId}) или снять (пустой) предмет слота; у ствола {@code role} = GunId. */
        void equip(String slot, String role, String skinId);

        /** Купить за Coins; {@code done(ok, ключ ошибки)}. */
        void buy(String skinId, BiConsumer<Boolean, String> done);

        /** Распылить свой экземпляр предмета кейса в Coins; {@code done(ok, ключ ошибки)}. */
        void salvage(String itemUuid, BiConsumer<Boolean, String> done);

        /** Ник для строки «как увидят другие». */
        String myName();
    }

    /** Игра: тип данных {@code arsenal}, пакет экипировки, покупка магазина. */
    public static final Source NETWORK = new Source() {
        private volatile JsonObject last;
        private boolean listening;

        @Override
        public void request() {
            if (!listening) {
                listening = true;
                ClientDataResponses.listen((type, json) -> {
                    if (!com.pwp.cosmetics.ArsenalData.TYPE.equals(type)) return;
                    try {
                        last = JsonParser.parseString(json).getAsJsonObject();
                    } catch (RuntimeException e) {
                        LOG.warn("Арсенал: не разобран ответ сервера", e);
                        last = new JsonObject();
                    }
                });
            }
            PacketHandler.INSTANCE.sendToServer(new DataRequest(com.pwp.cosmetics.ArsenalData.TYPE, ""));
        }

        @Override
        public JsonObject poll() {
            JsonObject o = last;
            last = null;
            return o;
        }

        @Override
        public void equip(String slot, String role, String skinId) {
            CosmeticsMod.NETWORK.sendToServer(new PacketCosmeticEquip(slot, role, skinId));
        }

        @Override
        public void buy(String skinId, BiConsumer<Boolean, String> done) {
            ClientResponseCache.actionResultListener = json -> {
                if (json == null
                        || !json.has("action")
                        || !ShopData.ACTION_BUY.equals(json.get("action").getAsString())) return;
                ClientResponseCache.actionResultListener = null;
                boolean ok = json.has("success") && json.get("success").getAsBoolean();
                String err = json.has("error") ? json.get("error").getAsString() : "";
                Minecraft.getInstance().execute(() -> done.accept(ok, err));
            };
            PacketHandler.INSTANCE.sendToServer(new ShopData.Buy(skinId));
        }

        @Override
        public void salvage(String itemUuid, BiConsumer<Boolean, String> done) {
            ClientResponseCache.actionResultListener = json -> {
                if (json == null
                        || !json.has("action")
                        || !com.pwp.cosmetics.CaseData.ACTION_SALVAGE.equals(
                                json.get("action").getAsString())) return;
                ClientResponseCache.actionResultListener = null;
                boolean ok = json.has("success") && json.get("success").getAsBoolean();
                String err = json.has("error") ? json.get("error").getAsString() : "";
                Minecraft.getInstance().execute(() -> done.accept(ok, err));
            };
            PacketHandler.INSTANCE.sendToServer(new com.pwp.cosmetics.CaseData.Salvage(itemUuid));
        }

        @Override
        public String myName() {
            var p = Minecraft.getInstance().player;
            return p == null ? "Player" : p.getGameProfile().getName();
        }
    };

    /**
     * Что показывает экран: «Арсенал» — то, что держишь в руках (стволы, ножи), «Мой вид» — то, что видят у ника
     * (титул, нашивка; ранги ролей). Раньше всё было одной сеткой вперемешку.
     */
    public enum Mode {
        GEAR(
                "pwp_cosmetics.arsenal.title",
                "pwp_cosmetics.arsenal.gear_footer",
                Filter.ALL,
                Filter.SHOP,
                Filter.WEAPON,
                Filter.FINISH,
                Filter.KNIFE),
        LOOKS(
                "pwp_cosmetics.looks.title",
                "pwp_cosmetics.arsenal.visibility",
                Filter.ALL,
                Filter.SHOP,
                Filter.TITLE,
                Filter.PATCH);

        final String titleKey;
        final String footerKey;
        final List<Filter> filters;

        Mode(String titleKey, String footerKey, Filter... filters) {
            this.titleKey = titleKey;
            this.footerKey = footerKey;
            this.filters = List.of(filters);
        }

        /** Слот предмета относится к этому экрану. */
        boolean holds(String slot) {
            for (Filter f : filters) if (f.name().equals(slot)) return true;
            return false;
        }

        static Mode of(Filter f) {
            return f == Filter.TITLE || f == Filter.PATCH ? LOOKS : GEAR;
        }
    }

    /** Вкладки витрины. {@code SHOP} — «Купить»: продаётся за Coins и ещё не куплено (бывший «Магазин»). */
    public enum Filter {
        ALL,
        SHOP,
        WEAPON,
        FINISH,
        KNIFE,
        TITLE,
        PATCH;

        boolean accepts(Item it) {
            return switch (this) {
                case ALL -> true;
                case SHOP -> it.buyable();
                default -> it.slot().equals(name());
            };
        }
    }

    /** Предмет витрины (из ответа core). */
    public record Item(
            String id,
            String name,
            String slot,
            String rarity,
            String gunId,
            String display,
            String patch,
            int price,
            boolean owned,
            boolean equipped,
            String how,
            int howN,
            ItemStack icon,
            int count,
            String traits,
            String salvageUuid,
            int salvageCoins,
            long cur,
            String theme,
            boolean hidden) {
        boolean buyable() {
            return !owned && price > 0;
        }

        /** Скрытая награда, которой ещё нет: имя и условие не показываем — «???» и подсказка. */
        public boolean secret() {
            return hidden && !owned;
        }
    }

    /** Плитка не уже этого (2–3 строки названия по-русски без переносов посреди слова). */
    private static final int CARD_MIN_W = 76;

    private static final int CARD_MAX_COLS = 8;
    private static final int CARD_NAME_MAX_LINES = 3;
    private static final int PREVIEW_MIN = 32;
    private static final int PREVIEW_MAX = 88;

    private final Screen parent;
    private final Source source;
    private final UILayer layer = new UILayer();
    private final UIScrollArea grid = new UIScrollArea();
    private Filter filter;
    /** Поиск и фильтры витрины живут до закрытия игры (свои у «Арсенала» и «Моего вида»). */
    private static final Map<Mode, CatalogQuery.Query> QUERIES = new java.util.EnumMap<>(Mode.class);

    private static final Map<Mode, CatalogQuery.Sort> SORTS = new java.util.EnumMap<>(Mode.class);
    private final UITextField search =
            new UITextField(Component.translatable("pwp_cosmetics.query.search"), 32).responder(this::onSearch);
    private Rect resetR = Rect.of(0, 0, 0, 0);
    private List<Item> all = new ArrayList<>();
    private String selected = "";
    private boolean waiting;
    private boolean ok = true;
    private long coins = -1;
    private int level = 1, revives, supplies, squadWins;
    /** Ранги ролей (фича 9 AAS): роль → секунды из ответа {@code arsenal}. */
    private final Map<String, Long> roleTime = new LinkedHashMap<>();

    private Rect headerR = Rect.of(0, 0, 0, 0);
    private Rect gridR = headerR;
    private Rect panelR = headerR;
    private Rect buttonR = headerR;
    /** Кнопка «Распылить» над главной (пусто — нет). */
    private Rect salvageR = headerR;
    /** Экземпляр, для которого «Распылить» нажато один раз (второе нажатие — подтверждение). */
    private String salvageArmed = "";

    private Rect pillR = headerR;
    /** Верх панели (превью, название, чипы) — тосты его обходят; считается при отрисовке панели. */
    private Rect panelHeadR = headerR;

    public SkinInventoryScreen() {
        this(null, NETWORK, Mode.GEAR, Filter.ALL);
    }

    /** Из «Меню PWP»: Esc возвращает в меню. */
    public SkinInventoryScreen(Screen parent) {
        this(parent, NETWORK, Mode.GEAR, Filter.ALL);
    }

    private final Mode mode;

    private SkinInventoryScreen(Screen parent, Source source, Mode mode, Filter filter) {
        super(Component.translatable(mode.titleKey));
        this.parent = parent;
        this.source = source;
        this.mode = mode;
        this.filter = mode.filters.contains(filter) ? filter : Filter.ALL;
    }

    /** Карточка «Магазин»: Арсенал на вкладке «Купить». */
    public static SkinInventoryScreen shop(Screen parent) {
        return new SkinInventoryScreen(parent, NETWORK, Mode.GEAR, Filter.SHOP);
    }

    /** «Мой вид»: титул, нашивка, ранги ролей (профиль лобби, карточка «Меню PWP»). */
    public static SkinInventoryScreen looks(Screen parent) {
        return new SkinInventoryScreen(parent, NETWORK, Mode.LOOKS, Filter.ALL);
    }

    /** Тест-стенд UI: данные из фикстуры, ничего не уходит в сеть. */
    public static SkinInventoryScreen preview(Source fixture) {
        return preview(fixture, Filter.ALL);
    }

    public static SkinInventoryScreen preview(Source fixture, Filter filter) {
        return new SkinInventoryScreen(null, fixture, Mode.of(filter), filter);
    }

    public static SkinInventoryScreen previewLooks(Source fixture) {
        return new SkinInventoryScreen(null, fixture, Mode.LOOKS, Filter.ALL);
    }

    @Override
    protected void init() {
        CosmeticClientState.setListener(this::onEquipResult);
        if (all.isEmpty() && !waiting) refresh();
        relayout();
    }

    private void refresh() {
        waiting = true;
        source.request();
    }

    // ================================================================ раскладка

    private void relayout() {
        layer.clear();
        grid.clear();
        Font font = PWPTheme.Fonts.display();
        Fit.Density d = PWPChrome.density(width, height);
        int m = PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(d) + (d == Fit.Density.COMPACT ? Spacing.XS : Spacing.SM);
        int chipH = d.pick(Spacing.LOBBY_TAB_H, Spacing.LOBBY_TAB_H, Spacing.LOBBY_TAB_H_LARGE);
        Rect area = Rect.of(m, top, width - 2 * m, height - top - PWPChrome.footerHeight(d) - Spacing.SM);

        // справа в шапке: баланс Coins (заметно) и переход: в «Арсенале» — «Мой вид», в «Моём виде» — «Ранги ролей»
        int pillW = Spacing.ICON_SIZE + Spacing.XS + font.width(coinsLabel()) + 2 * Spacing.SM;
        String linkKey = mode == Mode.LOOKS ? "pwp_cosmetics.ranks.open" : "pwp_cosmetics.looks.open";
        UIButton ranks = new UIButton(Component.translatable(linkKey), () -> Minecraft.getInstance()
                        .setScreen(
                                mode == Mode.LOOKS
                                        ? new RoleRanksScreen(this, roleTime)
                                        : new SkinInventoryScreen(this, source, Mode.LOOKS, Filter.ALL)))
                .style(UIButton.Style.DARK)
                .icon(mode == Mode.LOOKS ? UIIcon.STAR : UIIcon.PROFILE);
        shortCoins = false;
        if (pillW + Spacing.SM + ranks.preferredWidth() > area.w() / 2) {
            // узко: у баланса остаётся монета и число (без «Coins:»), подпись кнопки-перехода — целиком
            shortCoins = true;
            pillW = Spacing.ICON_SIZE + Spacing.XS + font.width(coinsLabel()) + 2 * Spacing.SM;
            ranks.tooltip(UITooltip.Content.of(Component.translatable(linkKey)));
        }
        int ranksW = ranks.preferredWidth();
        Rect ranksR = Rect.of(area.right() - ranksW, area.y(), ranksW, chipH);
        ranks.setBounds(ranksR);
        layer.add(ranks);
        pillR = Rect.of(ranksR.x() - Spacing.SM - pillW, area.y(), pillW, chipH);

        // вкладки-чипы с числом предметов: ширина по подписи, не влезли — второй ряд (ничего не режется)
        int chipsW = Math.max(0, pillR.x() - Spacing.SM - area.x());
        int cx = 0;
        int row = 0;
        for (Filter f : mode.filters) {
            Component label = filterLabel(f);
            int w = Math.min(chipsW, font.width(label) + 2 * Spacing.SM + Spacing.XS);
            if (cx > 0 && cx + w > chipsW) {
                row++;
                cx = 0;
            }
            Filter target = f;
            UIButton chip = new UIButton(label, () -> setFilter(target))
                    .style(UIButton.Style.DARK)
                    .selected(f == filter);
            chip.setBounds(Rect.of(area.x() + cx, area.y() + row * (chipH + Spacing.XS), w, chipH));
            layer.add(chip);
            cx += w + Spacing.XS;
        }
        int headerH = (row + 1) * chipH + row * Spacing.XS;
        headerH += layoutQueryRow(font, Rect.of(area.x(), area.y() + headerH + Spacing.XS, area.w(), chipH));
        headerR = Rect.of(area.x(), area.y(), area.w(), headerH);

        Rect body = area.below(headerH, Spacing.SM);
        int panelW = body.w() < 360 ? body.w() * 45 / 100 : Math.max(160, Math.min(240, body.w() * 36 / 100));
        Rect[] split = Flow.row(body, Spacing.SM, Flow.Justify.START, Flow.flex(1), panelW);
        gridR = split[0];
        panelR = split[1];
        grid.setBounds(gridR);
        layer.add(grid);
        layoutCards(font);

        Item sel = selection();
        int btnH = d == Fit.Density.COMPACT ? Spacing.BUTTON_SMALL_HEIGHT : Spacing.BUTTON_HEIGHT;
        Rect in = panelR.inset(Spacing.SM);
        buttonR = Rect.of(in.x(), in.bottom() - btnH, in.w(), btnH);
        if (sel != null) {
            // ★ справа от главной кнопки: отметить предмет (фильтр «★» в ряду поиска)
            boolean star = CosmeticPrefs.favorite(sel.id());
            UIButton favBtn = new UIButton(Component.literal(star ? "★" : "☆"), () -> {
                        CosmeticPrefs.toggle(sel.id());
                        relayout();
                    })
                    .style(UIButton.Style.DARK)
                    .selected(star);
            favBtn.tooltip(UITooltip.Content.of(
                    Component.translatable(star ? "pwp_cosmetics.query.unstar" : "pwp_cosmetics.query.star")));
            layer.add(favBtn).setBounds(Rect.of(in.right() - btnH, buttonR.y(), btnH, btnH));
            buttonR = Rect.of(in.x(), buttonR.y(), in.w() - btnH - Spacing.XS, btnH);
            layer.add(actionButton(sel, font)).setBounds(buttonR);
        }
        // пусто из-за фильтров — кнопка «Сбросить фильтры» под надписью
        resetR = Rect.of(0, 0, 0, 0);
        if (!all.isEmpty() && query().active() && shown().isEmpty()) {
            UIButton reset = new UIButton(Component.translatable("pwp_cosmetics.query.reset"), () -> {
                        search.value("");
                        setQuery(CatalogQuery.Query.NONE);
                    })
                    .style(UIButton.Style.ACCENT);
            int rw = Math.min(gridR.w() - 2 * Spacing.SM, reset.preferredWidth());
            resetR = Rect.of(gridR.centerX() - rw / 2, gridR.centerY() + 3 * font.lineHeight, rw, btnH);
            layer.add(reset).setBounds(resetR);
        }
        salvageR = Rect.of(0, 0, 0, 0);
        if (sel != null && !sel.salvageUuid().isEmpty()) {
            salvageR = Rect.of(in.x(), buttonR.y() - Spacing.XS - btnH, in.w(), btnH);
            boolean confirm = sel.salvageUuid().equals(salvageArmed);
            UIButton b = new UIButton(
                            Component.translatable(
                                    confirm ? "pwp_cosmetics.salvage.confirm" : "pwp_cosmetics.salvage.button",
                                    fmt(sel.salvageCoins())),
                            () -> salvage(sel))
                    .style(confirm ? UIButton.Style.ACCENT : UIButton.Style.DARK)
                    .icon(UIIcon.COIN);
            b.tooltip(UITooltip.Content.of(Component.translatable("pwp_cosmetics.salvage.hint")));
            layer.add(b).setBounds(salvageR);
        }
    }

    /**
     * Ряд под вкладками: поиск, «Все | Есть | Почти | Нет», тема (у заработанного), сортировка, ★. Не влезло в ширину —
     * переносится на следующую строку. Возвращает занятую высоту вместе с отступом сверху.
     */
    private int layoutQueryRow(Font font, Rect row) {
        CatalogQuery.Query q = query();
        List<UIWidget> ws = new ArrayList<>();
        List<Integer> widths = new ArrayList<>();
        if (!search.value().equals(q.search())) search.value(q.search());
        ws.add(search);
        widths.add(Math.min(150, Math.max(90, row.w() / 5)));

        List<Component> haveLabels = new ArrayList<>();
        for (CatalogQuery.Have h : CatalogQuery.Have.values())
            haveLabels.add(Component.translatable("pwp_cosmetics.query.have." + h.name()));
        UISegmented have = new UISegmented(
                haveLabels,
                () -> query().have().ordinal(),
                i -> setQuery(new CatalogQuery.Query(
                        query().search(), CatalogQuery.Have.values()[i], query().theme(), query().favoritesOnly())));
        ws.add(have);
        widths.add(have.preferredWidth());

        List<String> themes = new ArrayList<>();
        for (Item it : all) if (!it.theme().isEmpty() && !themes.contains(it.theme())) themes.add(it.theme());
        if (!themes.isEmpty()) {
            Component label = q.theme().isEmpty()
                    ? Component.translatable("pwp_cosmetics.query.theme")
                    : Component.translatable("pwp_cosmetics.theme." + q.theme());
            UIButton[] holder = new UIButton[1];
            UIButton theme = new UIButton(label, () -> openThemeMenu(holder[0], themes))
                    .style(UIButton.Style.DARK)
                    .selected(!q.theme().isEmpty());
            holder[0] = theme;
            ws.add(theme);
            widths.add(theme.preferredWidth());
        }

        UIButton[] sortHolder = new UIButton[1];
        UIButton sortBtn = new UIButton(
                        Component.translatable("pwp_cosmetics.query.sort." + sort().name()),
                        () -> openSortMenu(sortHolder[0]))
                .style(UIButton.Style.DARK)
                .selected(sort() != CatalogQuery.Sort.RECOMMENDED);
        sortBtn.tooltip(UITooltip.Content.of(Component.translatable("pwp_cosmetics.query.sort")));
        sortHolder[0] = sortBtn;
        ws.add(sortBtn);
        widths.add(sortBtn.preferredWidth());

        UIButton fav = new UIButton(
                        Component.literal("★"),
                        () -> setQuery(new CatalogQuery.Query(
                                query().search(), query().have(), query().theme(), !query().favoritesOnly())))
                .style(UIButton.Style.DARK)
                .selected(q.favoritesOnly());
        fav.tooltip(UITooltip.Content.of(Component.translatable("pwp_cosmetics.query.favorites")));
        ws.add(fav);
        widths.add(row.h());

        int x = 0;
        int line = 0;
        for (int i = 0; i < ws.size(); i++) {
            int w = Math.min(row.w(), widths.get(i));
            if (x > 0 && x + w > row.w()) {
                line++;
                x = 0;
            }
            ws.get(i).setBounds(Rect.of(row.x() + x, row.y() + line * (row.h() + Spacing.XS), w, row.h()));
            layer.add(ws.get(i));
            x += w + Spacing.XS;
        }
        return Spacing.XS + (line + 1) * row.h() + line * Spacing.XS;
    }

    private void openThemeMenu(UIButton at, List<String> themes) {
        List<com.pwp.coreclient.ui.UIAction> acts = new ArrayList<>();
        acts.add(com.pwp.coreclient.ui.UIAction.of(
                Component.translatable("pwp_cosmetics.query.theme_all"), () -> setTheme("")));
        for (String t : themes) {
            acts.add(com.pwp.coreclient.ui.UIAction.of(
                    Component.translatable("pwp_cosmetics.theme." + t), () -> setTheme(t)));
        }
        Rect b = at.bounds();
        layer.contextMenu().openAt(b.x(), b.bottom(), width, height, acts);
    }

    private void setTheme(String theme) {
        setQuery(new CatalogQuery.Query(query().search(), query().have(), theme, query().favoritesOnly()));
    }

    private void openSortMenu(UIButton at) {
        List<com.pwp.coreclient.ui.UIAction> acts = new ArrayList<>();
        for (CatalogQuery.Sort so : CatalogQuery.Sort.values()) {
            acts.add(com.pwp.coreclient.ui.UIAction.of(
                    Component.translatable("pwp_cosmetics.query.sort." + so.name()), () -> {
                        SORTS.put(mode, so);
                        relayout();
                    }));
        }
        Rect b = at.bounds();
        layer.contextMenu().openAt(b.x(), b.bottom(), width, height, acts);
    }

    /** Плитки витрины в прокрутке: колонки по ширине, высота — под самое длинное название (до 3 строк). */
    private void layoutCards(Font font) {
        List<Item> shown = shown();
        int gap = Spacing.XS;
        int contentW = gridR.w();
        int[] geo = cardGeometry(font, shown, contentW, gap);
        int needW = grid.contentWidth(Grid.height(shown.size(), geo[0], geo[2], gap));
        if (needW != contentW) {
            contentW = needW;
            geo = cardGeometry(font, shown, contentW, gap);
        }
        Rect[] cells = Grid.cells(Rect.of(0, 0, contentW, 0), shown.size(), geo[0], geo[2], gap);
        for (int i = 0; i < shown.size(); i++) {
            Item it = shown.get(i);
            Card c = new Card(it, it.id().equals(selected), geo[1], geo[3], state(it), cardHow(it), () -> {
                selected = it.id();
                salvageArmed = "";
                relayout();
            });
            c.tooltip(new UITooltip.Content(name(it), List.of(stateLine(it))));
            grid.place(c, cells[i]);
        }
    }

    /** {колонки, строк названия, высота плитки, высота превью}. */
    private static int[] cardGeometry(Font font, List<Item> shown, int contentW, int gap) {
        int cols = Grid.columnsFor(contentW, CARD_MIN_W, gap, CARD_MAX_COLS);
        int cellW = Math.max(1, (contentW - (cols - 1) * gap) / cols);
        int textW = cellW - 2 * Spacing.XS;
        int lines = 1;
        for (Item it : shown) {
            lines = Math.max(
                    lines,
                    Math.min(
                            CARD_NAME_MAX_LINES,
                            font.split(name(it), Math.max(1, textW)).size()));
        }
        int preview = Math.max(PREVIEW_MIN, Math.min(48, cellW / 2));
        int h = Spacing.ACCENT_BAR
                + Spacing.XS
                + preview
                + Spacing.XS
                + UIDraw.linesHeight(font, lines)
                + Spacing.XS
                + font.lineHeight
                + 2
                + Spacing.XS;
        return new int[] {cols, lines, h, preview};
    }

    private void setFilter(Filter f) {
        if (f == filter) return;
        filter = f;
        List<Item> s = shown();
        if (s.stream().noneMatch(it -> it.id().equals(selected)))
            selected = s.isEmpty() ? selected : s.get(0).id();
        relayout();
    }

    private Component filterLabel(Filter f) {
        int count = 0;
        for (Item it : all) if (f.accepts(it)) count++;
        int color = (count == 0 ? Styles.Control.TEXT_DISABLED : PWPTheme.Text.CAPTION) & 0xFFFFFF;
        return Component.translatable("pwp_cosmetics.filter." + f.name())
                .append(Component.literal("  " + count).withStyle(s -> s.withColor(color)));
    }

    /** Узкая шапка: баланс без слова «Coins:» (монета рядом и так говорит, что это). */
    private boolean shortCoins;

    private Component coinsLabel() {
        Component n = Component.literal(coins < 0 ? "—" : fmt(coins))
                .withStyle(s -> s.withColor(PWPTheme.Text.ACCENT & 0xFFFFFF));
        return shortCoins ? n : Component.translatable("pwp_cosmetics.arsenal.coins", n);
    }

    /** Одна главная кнопка по состоянию выбранного предмета. */
    private UIButton actionButton(Item it, Font font) {
        return switch (state(it)) {
            case EQUIPPED -> new UIButton(Component.translatable("pwp_cosmetics.arsenal.unequip"), () -> toggle(it))
                    .style(UIButton.Style.DARK)
                    .icon(UIIcon.CLOSE);
            case OWNED -> new UIButton(Component.translatable("pwp_cosmetics.arsenal.equip"), () -> toggle(it))
                    .style(UIButton.Style.ACCENT)
                    .icon(UIIcon.CHECK);
                // на кнопке уже значок монеты: «Купить · 1 200» (полное «за … Coins» на GUI 3 резалось троеточием)
            case AFFORDABLE -> new UIButton(
                            Component.translatable("pwp_cosmetics.arsenal.buy_short", fmt(it.price())), () -> buy(it))
                    .style(UIButton.Style.ACCENT)
                    .icon(UIIcon.COIN);
            case EXPENSIVE -> disabled(
                    new UIButton(
                                    Component.translatable(
                                            "pwp_cosmetics.arsenal.need", fmt(Showcase.need(it.price(), coins))),
                                    () -> {})
                            .style(UIButton.Style.DARK)
                            .icon(UIIcon.COIN),
                    Component.translatable("pwp_core.shop.donate_hint"));
            case LOCKED -> {
                Component label = Component.translatable("pwp_cosmetics.arsenal.how_button", shortHow(it));
                // длинное «как получить» в узкой панели — короткая подпись, полный текст над кнопкой и в подсказке
                if (font.width(label) + 2 * Spacing.SM + 2 > buttonR.w()) {
                    label = Component.translatable("pwp_cosmetics.arsenal.locked");
                }
                yield disabled(new UIButton(label, () -> {}).style(UIButton.Style.GHOST), how(it));
            }
        };
    }

    private static UIButton disabled(UIButton b, Component why) {
        b.setEnabled(false);
        b.tooltip(UITooltip.Content.of(why));
        return b;
    }

    // ================================================================ данные

    private Showcase.State state(Item it) {
        return Showcase.state(it.owned(), it.equipped(), it.price(), coins);
    }

    /** Текущее значение дорожки «как получить» (-1 — дорожки нет). */
    private long progressValue(Item it) {
        if (it.cur() >= 0) return it.cur(); // core прислал значение дорожки
        return switch (it.how()) {
            case "level" -> level;
            case "medic" -> revives;
            case "logistics" -> supplies;
            case "leader" -> squadWins;
            default -> -1;
        };
    }

    private double progressShare(Item it) {
        long cur = progressValue(it);
        return cur < 0 ? 0D : Showcase.progress(cur, it.howN());
    }

    private CatalogQuery.Query query() {
        return QUERIES.getOrDefault(mode, CatalogQuery.Query.NONE);
    }

    private CatalogQuery.Sort sort() {
        return SORTS.getOrDefault(mode, CatalogQuery.Sort.RECOMMENDED);
    }

    private void setQuery(CatalogQuery.Query q) {
        QUERIES.put(mode, q);
        List<Item> s = shown();
        if (s.stream().noneMatch(it -> it.id().equals(selected)) && !s.isEmpty())
            selected = s.get(0).id();
        relayout();
    }

    private void onSearch(String text) {
        CatalogQuery.Query q = query();
        if (CatalogQuery.norm(text).equals(CatalogQuery.norm(q.search()))) return;
        setQuery(new CatalogQuery.Query(text, q.have(), q.theme(), q.favoritesOnly()));
    }

    /** Предмет глазами фильтра: текст поиска — имя и «как получить» (у скрытого — только подсказка). */
    private CatalogQuery.Entry entry(Item it) {
        boolean track = !it.owned() && progressValue(it) >= 0 && it.howN() > 0;
        return new CatalogQuery.Entry(
                name(it).getString() + " " + how(it).getString(),
                it.theme(),
                rarityRank(it.rarity()),
                it.owned(),
                track ? progressShare(it) : -1D,
                CosmeticPrefs.favorite(it.id()));
    }

    private static int rarityRank(String rarity) {
        com.pwp.api.cosmetics.CaseGrade grade = com.pwp.api.cosmetics.CaseGrade.of(rarity);
        if (grade != null) return 10 + grade.ordinal();
        return CosmeticRules.Rarity.of(rarity).ordinal();
    }

    /** Предметы вкладки, прошедшие поиск и фильтры, в выбранном порядке. */
    private List<Item> shown() {
        List<Item> out = new ArrayList<>();
        CatalogQuery.Query q = query();
        for (Item it : all) if (filter.accepts(it) && CatalogQuery.matches(entry(it), q)) out.add(it);
        out.sort(CatalogQuery.order(sort(), this::entry, Showcase.order(this::state, this::progressShare)));
        return out;
    }

    private Item selection() {
        for (Item it : all) if (it.id().equals(selected)) return it;
        return null;
    }

    private Item equippedOf(String slot) {
        for (Item it : all) if (it.equipped() && it.slot().equals(slot)) return it;
        return null;
    }

    @Override
    public void tick() {
        super.tick();
        UITextField.tickFocused();
        JsonObject o = source.poll();
        if (o != null) {
            waiting = false;
            apply(o);
            relayout();
        }
    }

    private void apply(JsonObject o) {
        ok = o.has("ok") && o.get("ok").getAsBoolean();
        coins = num(o, "coins", -1);
        level = (int) num(o, "level", 1);
        revives = (int) num(o, "revives", 0);
        supplies = (int) num(o, "supplies", 0);
        squadWins = (int) num(o, "squadWins", 0);
        roleTime.clear();
        if (o.has("roleTime") && o.get("roleTime").isJsonObject()) {
            for (var e : o.getAsJsonObject("roleTime").entrySet()) {
                if (e.getValue().isJsonPrimitive())
                    roleTime.put(e.getKey(), e.getValue().getAsLong());
            }
        }
        all = new ArrayList<>();
        for (Item it : parse(o)) {
            if (!mode.holds(it.slot())) continue;
            // отделка, которой больше нет в списке GunFinish (старый каталог) — не показываем
            if (com.pwp.api.cosmetics.GunFinish.SLOT.equals(it.slot())
                    && com.pwp.api.cosmetics.GunFinish.parse(it.slot(), it.display()) == null) continue;
            all.add(it);
        }
        if (selection() == null) {
            List<Item> s = shown();
            selected = s.isEmpty()
                    ? (all.isEmpty() ? "" : all.get(0).id())
                    : s.get(0).id();
        }
    }

    public static List<Item> parse(JsonObject o) {
        List<Item> out = new ArrayList<>();
        if (!o.has("items") || !o.get("items").isJsonArray()) return out;
        for (JsonElement e : o.getAsJsonArray("items")) {
            if (!e.isJsonObject()) continue;
            JsonObject j = e.getAsJsonObject();
            String id = str(j, "skinId");
            String slot = str(j, "slotType");
            String model = str(j, "modelPath");
            String gun = str(j, "weaponTag");
            com.pwp.api.cosmetics.WeaponSkin w = com.pwp.api.cosmetics.WeaponSkin.parse(id, slot, gun, model);
            com.pwp.api.cosmetics.KnifeSkin k = com.pwp.api.cosmetics.KnifeSkin.parse(id, slot, gun, model);
            // предмет кейса: редкость — ступень кейса (цвет и подпись), первый экземпляр — номер и износ
            String grade = str(j, "grade");
            String traits = "";
            String salvageUuid = "";
            if (j.has("instances")
                    && j.get("instances").isJsonArray()
                    && !j.getAsJsonArray("instances").isEmpty()) {
                var inst = j.getAsJsonArray("instances");
                JsonObject in0 = inst.get(0).getAsJsonObject();
                String serial = com.pwp.api.cosmetics.ItemTraits.serialText((int) num(in0, "serial", 0));
                traits = (serial.isEmpty() ? "" : serial + " · ")
                        + com.pwp.api.cosmetics.ItemTraits.wearText((int) num(in0, "wear", 0));
                // распыляем повтор: последний не надетый экземпляр; единственный — его же (core снимет с руки)
                for (JsonElement ie : inst) {
                    JsonObject in = ie.getAsJsonObject();
                    if (!(in.has("equipped") && in.get("equipped").getAsBoolean())) salvageUuid = str(in, "itemUuid");
                }
                if (salvageUuid.isEmpty()) salvageUuid = str(in0, "itemUuid");
            }
            com.pwp.api.cosmetics.CaseGrade cg = com.pwp.api.cosmetics.CaseGrade.of(grade);
            ItemStack icon = w != null
                    ? gunIcon(w)
                    : k != null ? com.pwp.cosmetics.SkinCatalog.knifeStack(k.displayId()) : ItemStack.EMPTY;
            out.add(new Item(
                    id,
                    com.pwp.cosmetics.client.CosmeticBadges.catalogName(str(j, "names"), str(j, "name")),
                    slot,
                    grade.isEmpty() ? str(j, "rarity") : grade,
                    w == null ? "" : w.gunId(),
                    w != null ? w.displayId() : com.pwp.api.cosmetics.GunFinish.SLOT.equals(slot) ? model : "",
                    CosmeticRules.PATCH.equals(slot) ? CosmeticRules.patchIcon(id, model) : "",
                    (int) num(j, "price", 0),
                    j.has("owned") && j.get("owned").getAsBoolean(),
                    j.has("equipped") && j.get("equipped").getAsBoolean(),
                    str(j, "how"),
                    (int) num(j, "howN", 0),
                    icon,
                    (int) num(j, "count", 0),
                    traits,
                    cg == null ? "" : salvageUuid,
                    cg == null ? 0 : cg.salvage,
                    num(j, "cur", -1),
                    str(j, "theme"),
                    j.has("hidden") && j.get("hidden").getAsBoolean()));
        }
        return out;
    }

    /**
     * Ствол TaCZ с GunId и display скина — его рисует сам TaCZ (плитка и крупное превью). Ствола нет в индексе
     * клиента (ганпак не загружен, главное меню до входа на сервер, опечатка в GunId) — пусто: рисуется значок слота,
     * а не пурпурно-чёрная «missing texture», которую TaCZ даёт для неизвестного ствола.
     */
    private static ItemStack gunIcon(com.pwp.api.cosmetics.WeaponSkin w) {
        var item = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(
                ResourceLocation.tryParse("tacz:modern_kinetic_gun"));
        if (item == null || item == net.minecraft.world.item.Items.AIR) return ItemStack.EMPTY;
        if (!TaczGuns.known(w.gunId())) return ItemStack.EMPTY;
        ItemStack st = new ItemStack(item);
        st.getOrCreateTag().putString("GunId", w.gunId());
        st.getOrCreateTag().putString(com.pwp.api.cosmetics.WeaponSkin.DISPLAY_TAG, w.displayId());
        return st;
    }

    /** Есть ли ствол в клиентском индексе TaCZ ({@code TimelessAPI.getClientGunIndex}; TaCZ необязателен — рефлексия). */
    private static final class TaczGuns {
        private static java.lang.reflect.Method index;
        private static boolean resolved;

        static boolean known(String gunId) {
            if (!resolved) {
                resolved = true;
                try {
                    index = Class.forName("com.tacz.guns.api.TimelessAPI")
                            .getMethod("getClientGunIndex", ResourceLocation.class);
                } catch (ReflectiveOperationException | LinkageError e) {
                    LOG.warn("Арсенал: нет TimelessAPI.getClientGunIndex — стволы рисуются без проверки индекса", e);
                }
            }
            if (index == null) return true;
            ResourceLocation rl = ResourceLocation.tryParse(gunId == null ? "" : gunId);
            if (rl == null) return false;
            try {
                return index.invoke(null, rl) instanceof Optional<?> o && o.isPresent();
            } catch (ReflectiveOperationException | RuntimeException e) {
                LogOnce.warn(LOG, "arsenal.gunIndex", "Арсенал: индекс стволов TaCZ не прочитан", e);
                return false;
            }
        }
    }

    /** Имя для экрана: тексты заработанных — из lang, остальное — из каталога. */
    public static Component name(Item it) {
        if (it.secret()) return Component.translatable("pwp_cosmetics.hidden.name");
        String fb = it.name().isEmpty() ? it.id() : it.name();
        if (CosmeticRules.TITLE.equals(it.slot())) return CosmeticBadges.title(it.id(), fb);
        if (CosmeticRules.PATCH.equals(it.slot()))
            return Component.translatableWithFallback("pwp_cosmetics.patch." + it.id(), fb);
        if (com.pwp.api.cosmetics.KnifeSkin.SLOT.equals(it.slot()))
            return Component.translatableWithFallback("pwp.melee." + it.id(), fb);
        com.pwp.api.cosmetics.GunFinish gf = com.pwp.api.cosmetics.GunFinish.parse(it.slot(), it.display());
        if (gf != null) return Component.translatableWithFallback(gf.langKey(), fb);
        return Component.literal(fb);
    }

    /** «Как получить» полностью (панель, подсказка). */
    public static Component how(Item it) {
        if (com.pwp.api.cosmetics.KnifeSkin.SLOT.equals(it.slot())
                || com.pwp.api.cosmetics.GunFinish.SLOT.equals(it.slot()))
            return Component.translatable("pwp_cosmetics.how.case");
        if (it.secret())
            return Component.translatable(
                    "pwp_cosmetics.hidden.how", Component.translatable("pwp_cosmetics.hint." + it.id()));
        if ("feat".equals(it.how())) return Component.translatable("pwp_cosmetics.feat." + it.id());
        // дорожка заработанного (CosmeticRules.Track.id) или цена: текст с порогом
        String key = "pwp_cosmetics.how." + it.how();
        if (!it.how().isEmpty() && net.minecraft.client.resources.language.I18n.exists(key))
            return Component.translatable(key, fmt(it.howN()));
        return Component.translatable("pwp_cosmetics.how.special");
    }

    /** «Как получить» коротко — для главной кнопки («Как получить: уровень 10»); короткого текста нет — полный. */
    private static Component shortHow(Item it) {
        if (it.secret()) return Component.translatable("pwp_cosmetics.card.hidden");
        String key = "pwp_cosmetics.short." + it.how();
        if (!it.how().isEmpty() && net.minecraft.client.resources.language.I18n.exists(key))
            return Component.translatable(key, fmt(it.howN()));
        return how(it);
    }

    /** Коротко для плитки закрытого предмета: «Ур. 10», «42%» по дорожке, «Подвиг», «Секрет», «Задание», «Бета». */
    private Component cardHow(Item it) {
        if (it.secret()) return Component.translatable("pwp_cosmetics.card.hidden");
        if ("level".equals(it.how())) return Component.translatable("pwp_cosmetics.card.level", fmt(it.howN()));
        if (progressValue(it) >= 0 && it.howN() > 0)
            return Component.literal(Showcase.percent(progressValue(it), it.howN()) + "%");
        return switch (it.how()) {
            case "feat" -> Component.translatable("pwp_cosmetics.card.feat");
            case "quest" -> Component.translatable("pwp_cosmetics.card.quest");
            case "founder" -> Component.translatable("pwp_cosmetics.card.founder");
            default -> Component.translatable("pwp_cosmetics.card.special");
        };
    }

    /** Строка состояния для подсказки плитки. */
    private Component stateLine(Item it) {
        return switch (state(it)) {
            case EQUIPPED -> Component.translatable("pwp_cosmetics.equipped");
            case OWNED -> Component.translatable("pwp_cosmetics.state.owned");
            case AFFORDABLE -> Component.translatable("pwp_cosmetics.arsenal.buy", fmt(it.price()));
            case EXPENSIVE -> Component.translatable(
                    "pwp_cosmetics.arsenal.need", fmt(Showcase.need(it.price(), coins)));
            case LOCKED -> how(it);
        };
    }

    private Component progress(Item it) {
        if (it.owned() || it.secret() || it.howN() <= 0) return null;
        long cur = progressValue(it);
        if (cur < 0) return null;
        return Component.translatable("pwp_cosmetics.how.progress", fmt(Math.min(cur, it.howN())), fmt(it.howN()))
                .append(Component.literal(" · "))
                .append(Component.translatable("pwp_cosmetics.how.left", fmt(CatalogQuery.left(cur, it.howN()))));
    }

    /** Число с пробелами между тысячами («10 000»), как в остальных экранах PWP. */
    public static String fmt(long n) {
        return String.format(Locale.ROOT, "%,d", n).replace(',', ' ');
    }

    // ================================================================ действия

    private void toggle(Item it) {
        String role = CosmeticRules.WEAPON.equals(it.slot()) && it.equipped() ? it.gunId() : "ALL";
        UIToast.show(
                Component.translatable(
                        it.equipped() ? "pwp_cosmetics.status.unequipping" : "pwp_cosmetics.status.equipping"),
                UIToast.Kind.INFO);
        source.equip(it.slot(), role, it.equipped() ? "" : it.id());
    }

    /** «Распылить»: первое нажатие взводит, второе — шлёт (необратимо, поэтому подтверждение). */
    private void salvage(Item it) {
        if (!it.salvageUuid().equals(salvageArmed)) {
            salvageArmed = it.salvageUuid();
            relayout();
            return;
        }
        salvageArmed = "";
        source.salvage(it.salvageUuid(), (success, err) -> {
            if (success) {
                UIToast.show(
                        Component.translatable("pwp_cosmetics.salvage.done", name(it), fmt(it.salvageCoins())),
                        UIToast.Kind.SUCCESS);
                refresh();
            } else {
                UIToast.show(
                        Component.translatable(
                                err == null || err.isEmpty() ? "pwp_cosmetics.salvage.error.unknown" : err),
                        UIToast.Kind.ERROR);
                relayout();
            }
        });
    }

    private void buy(Item it) {
        UIToast.show(Component.translatable("pwp_core.shop.buying", name(it)), UIToast.Kind.INFO);
        source.buy(it.id(), (success, err) -> {
            if (success) {
                UIToast.show(Component.translatable("pwp_cosmetics.arsenal.bought", name(it)), UIToast.Kind.SUCCESS);
                selected = it.id(); // купленное остаётся в панели — сразу «Надеть»
                refresh();
            } else {
                UIToast.show(
                        Component.translatable(err == null || err.isEmpty() ? "pwp_core.shop.error.unknown" : err),
                        UIToast.Kind.ERROR);
            }
        });
    }

    private void onEquipResult(CosmeticClientState.Result result) {
        if (result.success()) {
            UIToast.show(Component.translatable("pwp_cosmetics.status.done"), UIToast.Kind.SUCCESS);
            refresh();
        } else {
            UIToast.show(Component.translatable(result.message()), UIToast.Kind.ERROR);
        }
    }

    public static int rarityColor(String rarity) {
        com.pwp.api.cosmetics.CaseGrade grade = com.pwp.api.cosmetics.CaseGrade.of(rarity);
        if (grade != null) return grade.color;
        return switch (rarity == null ? "" : rarity) {
            case "UNCOMMON", "RARE" -> Colors.RARITY_RARE;
            case "EPIC" -> Colors.RARITY_EPIC;
            case "LEGENDARY" -> Colors.RARITY_LEGENDARY;
            case "MYTHIC" -> Colors.RARITY_MYTHIC;
            default -> Colors.RARITY_COMMON;
        };
    }

    /** Цвет текста редкости на тёмном фоне (цвета редкости темы — для полос, текстом они тусклые). */
    public static int rarityText(String rarity) {
        int c = rarityColor(rarity);
        return c == Colors.RARITY_COMMON ? PWPTheme.Text.HEADING : Colors.lerp(c, 0xFFFFFFFF, 0.3F);
    }

    // ================================================================ рисование

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        if (Minecraft.getInstance().level != null) UIBackdrop.overlay(g, width, height, UIBackdrop.Shade.NONE);
        else PWPRotatingBackground.render(g, 0, 0, width, height);
        Font font = PWPTheme.Fonts.display();
        Fit.Density d = PWPChrome.density(width, height);
        PWPChrome.topBar(g, font, width, d, 1F, this.title);
        renderCoins(g, font);
        UIDraw.glass(g, panelR, 1F, false);
        renderPanel(g, font);
        layer.render(g, mx, my, pt, width, height);
        if (waiting && all.isEmpty()) {
            UIDraw.emptyState(g, font, gridR, UIIcon.INFO, Component.translatable("pwp_core.ui.loading"), null, 1F);
        } else if (!ok && all.isEmpty()) {
            UIDraw.emptyState(
                    g,
                    font,
                    gridR,
                    UIIcon.WARNING,
                    Component.translatable("pwp_cosmetics.arsenal.unavailable"),
                    null,
                    1F);
        } else if (shown().isEmpty() && query().active()) {
            UIDraw.emptyState(
                    g,
                    font,
                    gridR.withHeight(Math.max(1, resetR.y() - gridR.y())),
                    UIIcon.INFO,
                    Component.translatable("pwp_cosmetics.query.nothing"),
                    null,
                    1F);
        } else if (shown().isEmpty()) {
            boolean shop = filter == Filter.SHOP;
            UIDraw.emptyState(
                    g,
                    font,
                    gridR,
                    shop ? UIIcon.COIN : UIIcon.PROFILE,
                    Component.translatable(shop ? "pwp_core.shop.empty" : "pwp_cosmetics.arsenal.empty"),
                    Component.translatable(shop ? "pwp_core.shop.donate_hint" : "pwp_cosmetics.arsenal.empty_hint"),
                    1F);
        }
        PWPChrome.footer(
                g,
                font,
                width,
                height,
                d,
                Component.translatable(
                        mode.footerKey,
                        com.pwp.coreclient.ui.KeyNames.of(Minecraft.getInstance().options.keyPlayerList)),
                null);
        // тосты справа сверху не закрывают шапку (вкладки, баланс, «Ранги ролей»), верх панели и главную кнопку
        UIToast.avoid(headerR.outset(Spacing.XXS));
        UIToast.avoid(panelHeadR);
        UIToast.avoid(buttonR.outset(Spacing.XXS));
    }

    /** Баланс Coins плашкой в шапке: монета + число акцентом. */
    private void renderCoins(GuiGraphics g, Font font) {
        if (pillR.w() <= 0) return;
        UIDraw.rect(g, pillR, Styles.Control.BG);
        UIDraw.outline(g, pillR, Colors.withAlpha(Colors.ACCENT, 0x99));
        int is = Spacing.ICON_SIZE;
        UIDraw.icon(g, UIIcon.COIN, pillR.x() + Spacing.SM, pillR.centerY() - is / 2, is, PWPTheme.Text.ACCENT);
        int tx = pillR.x() + Spacing.SM + is + Spacing.XS;
        Component t = UIDraw.ellipsize(font, coinsLabel(), pillR.right() - Spacing.SM - tx);
        UIDraw.text(g, font, t, tx, pillR.y() + (pillR.h() - font.lineHeight) / 2 + 1, PWPTheme.Text.HEADING, true);
    }

    /** Чип-тег: текст и цвета. */
    private record Chip(Component text, int color, int bg, int border) {}

    private List<Chip> chips(Item it) {
        int rc = rarityColor(it.rarity());
        List<Chip> out = new ArrayList<>();
        com.pwp.api.cosmetics.CaseGrade grade = com.pwp.api.cosmetics.CaseGrade.of(it.rarity());
        out.add(new Chip(
                grade != null
                        ? Component.translatable(grade.langKey())
                        : Component.translatableWithFallback("pwp_cosmetics.rarity." + it.rarity(), it.rarity()),
                rarityText(it.rarity()),
                Colors.withAlpha(rc, 0x44),
                Colors.withAlpha(rc, 0xCC)));
        out.add(new Chip(
                Component.translatableWithFallback("pwp_cosmetics.slot." + it.slot(), it.slot()),
                PWPTheme.Text.MUTED,
                Styles.Control.BG,
                Styles.Control.BORDER));
        if (!it.traits().isEmpty()) {
            out.add(new Chip(
                    Component.literal(it.traits()), PWPTheme.Text.BODY, Styles.Control.BG, Styles.Control.BORDER));
        }
        if (it.count() > 1) {
            out.add(new Chip(
                    Component.literal("×" + it.count()),
                    PWPTheme.Text.ACCENT,
                    Styles.Control.BG,
                    Styles.Control.BORDER));
        }
        switch (state(it)) {
            case EQUIPPED -> out.add(new Chip(
                    Component.literal("✔ ").append(Component.translatable("pwp_cosmetics.equipped")),
                    PWPTheme.Text.HEADING,
                    Colors.withAlpha(Colors.SUCCESS, 0xAA),
                    Colors.SUCCESS));
            case OWNED -> out.add(new Chip(
                    Component.translatable("pwp_cosmetics.state.owned"),
                    PWPTheme.Text.BODY,
                    Styles.Control.BG,
                    Styles.Control.BORDER));
            case AFFORDABLE, EXPENSIVE -> out.add(new Chip(
                    Component.translatable("pwp_cosmetics.state.for_sale"),
                    PWPTheme.Text.ACCENT,
                    Colors.withAlpha(Colors.ACCENT, 0x2A),
                    Colors.withAlpha(Colors.ACCENT, 0x99)));
            case LOCKED -> out.add(new Chip(
                    Component.translatable("pwp_cosmetics.state.locked"),
                    PWPTheme.Text.CAPTION,
                    Styles.Control.BG,
                    Styles.Control.BORDER));
        }
        return out;
    }

    /** Чипы с переносом по ширине (рисует, если {@code g != null}); высота занятого. */
    private static int flowChips(GuiGraphics g, Font font, List<Chip> chips, int x, int y, int maxW) {
        int h = font.lineHeight + 3;
        int cx = 0;
        int rows = 1;
        for (Chip c : chips) {
            Component t = UIDraw.ellipsize(font, c.text(), Math.max(0, maxW - 2 * Spacing.XS));
            int w = font.width(t) + 2 * Spacing.XS;
            if (cx > 0 && cx + w > maxW) {
                rows++;
                cx = 0;
            }
            if (g != null) {
                Rect r = Rect.of(x + cx, y + (rows - 1) * (h + Spacing.XXS), w, h);
                UIDraw.rect(g, r, c.bg());
                UIDraw.outline(g, r, c.border());
                UIDraw.text(g, font, t, r.x() + Spacing.XS, r.y() + 2, c.color(), false);
            }
            cx += w + Spacing.XXS;
        }
        return rows * h + (rows - 1) * Spacing.XXS;
    }

    private void renderPanel(GuiGraphics g, Font font) {
        Rect in = panelR.inset(Spacing.SM);
        Item it = selection();
        panelHeadR = Rect.of(0, 0, 0, 0);
        if (it == null) {
            if (!all.isEmpty()) {
                UIDraw.emptyState(
                        g, font, in, UIIcon.INFO, Component.translatable("pwp_cosmetics.arsenal.pick"), null, 1F);
            }
            return;
        }
        int lh = font.lineHeight;
        Showcase.State st = state(it);
        int bottom = (salvageR.h() > 0 ? salvageR.y() : buttonR.y()) - Spacing.SM;
        // над кнопкой: откуда брать Coins (когда не хватает)
        List<FormattedCharSequence> note = st == Showcase.State.EXPENSIVE
                ? UIDraw.wrap(font, Component.translatable("pwp_core.shop.donate_hint"), in.w(), 3)
                : List.of();
        int noteH = UIDraw.linesHeight(font, note.size());
        if (noteH > 0) bottom -= noteH + Spacing.XS;

        // размеры текстовых блоков — превью получает остаток
        List<FormattedCharSequence> nameLines = UIDraw.wrap(font, name(it), in.w(), 3);
        List<Chip> chips = chips(it);
        int chipsH = flowChips(null, font, chips, in.x(), 0, in.w());
        List<FormattedCharSequence> howLines = UIDraw.wrap(font, how(it), in.w(), 4);
        Component prog = progress(it);
        int howH = UIDraw.linesHeight(font, howLines.size()) + (prog != null ? Spacing.XXS + lh + Spacing.XXS + 3 : 0);
        boolean knife = com.pwp.api.cosmetics.KnifeSkin.SLOT.equals(it.slot());
        boolean finish = com.pwp.api.cosmetics.GunFinish.SLOT.equals(it.slot());
        boolean seenAs = !CosmeticRules.WEAPON.equals(it.slot()) && !knife && !finish;
        List<FormattedCharSequence> hint = seenAs
                ? List.of()
                : UIDraw.wrap(
                        font,
                        Component.translatable(
                                knife
                                        ? "pwp_cosmetics.hint.knife"
                                        : finish ? "pwp_cosmetics.hint.finish" : "pwp_cosmetics.hint.weapon"),
                        in.w(),
                        3);
        SeenRow seen = seenAs ? seenRow(font, it, in.w()) : null;
        int extraH = seenAs ? lh + Spacing.XXS + seen.h() : UIDraw.linesHeight(font, hint.size());
        int textH = UIDraw.linesHeight(font, nameLines.size()) + Spacing.XS + chipsH + Spacing.SM + howH;
        int avail = bottom - in.y();
        int prev = Math.min(PREVIEW_MAX, avail - textH - Spacing.SM - (extraH > 0 ? Spacing.SM + extraH : 0));
        if (prev < PREVIEW_MIN && extraH > 0) {
            extraH = 0; // мало места (GUI 4): «как видят другие» уступает превью
            prev = Math.min(PREVIEW_MAX, avail - textH - Spacing.SM);
        }
        if (prev < PREVIEW_MIN) prev = 0;

        g.enableScissor(panelR.x(), in.y(), panelR.right(), bottom + 1);
        int y = in.y();
        if (prev > 0) {
            renderBigPreview(g, font, it, Rect.of(in.x(), y, in.w(), prev));
            y += prev + Spacing.SM;
        }
        UIDraw.lines(g, font, nameLines, Rect.of(in.x(), y, in.w(), 3 * (lh + 2)), false, PWPTheme.Text.HEADING, true);
        y += UIDraw.linesHeight(font, nameLines.size()) + Spacing.XS;
        flowChips(g, font, chips, in.x(), y, in.w());
        y += chipsH;
        panelHeadR = Rect.of(panelR.x(), panelR.y(), panelR.w(), Math.max(0, y - panelR.y()));
        y += Spacing.SM;
        UIDraw.lines(
                g,
                font,
                howLines,
                Rect.of(in.x(), y, in.w(), UIDraw.linesHeight(font, howLines.size())),
                false,
                PWPTheme.Text.BODY,
                false);
        y += UIDraw.linesHeight(font, howLines.size());
        if (prog != null) {
            y += Spacing.XXS;
            UIDraw.text(g, font, UIDraw.ellipsize(font, prog, in.w()), in.x(), y, PWPTheme.Text.ACCENT, false);
            y += lh + Spacing.XXS;
            Rect bar = Rect.of(in.x(), y, in.w(), 3);
            UIDraw.rect(g, bar, Styles.Loader.TRACK);
            int fill = (int) Math.round(in.w() * progressShare(it));
            if (fill > 0) UIDraw.rect(g, bar.withWidth(fill), Colors.ACCENT);
            y += 3;
        }
        if (extraH > 0) {
            y += Spacing.SM;
            if (seenAs) {
                renderSeenAs(g, font, in, y, seen);
            } else {
                UIDraw.lines(
                        g,
                        font,
                        hint,
                        Rect.of(in.x(), y, in.w(), UIDraw.linesHeight(font, hint.size())),
                        false,
                        PWPTheme.Text.CAPTION,
                        false);
            }
        }
        g.disableScissor();
        if (noteH > 0) {
            UIDraw.lines(
                    g,
                    font,
                    note,
                    Rect.of(in.x(), buttonR.y() - Spacing.SM - noteH, in.w(), noteH),
                    false,
                    PWPTheme.Text.CAPTION,
                    false);
        }
    }

    /** Строка «как видят другие»: ник целиком, значки рядом или второй строкой ({@link NameBadgeFit}). */
    private record SeenRow(
            Component nick, String titleId, String titleName, String patch, NameBadgeFit.Fit fit, int h) {}

    private SeenRow seenRow(Font font, Item it, int w) {
        // выбранное + надетое во втором слоте: так строка выглядит в табло после «Надеть»
        Item title = CosmeticRules.TITLE.equals(it.slot()) && !it.secret() ? it : equippedOf(CosmeticRules.TITLE);
        Item patch = CosmeticRules.PATCH.equals(it.slot()) && !it.secret() ? it : equippedOf(CosmeticRules.PATCH);
        String tId = title == null ? "" : title.id();
        String tName = title == null ? "" : title.name();
        String pIcon = patch == null ? "" : patch.patch();
        Component nick = Component.literal(source.myName());
        int room = w - 2 * Spacing.XS;
        int lh = font.lineHeight;
        // превью место имеет: титул целиком, при нехватке места — второй строкой, без «…» в первой
        int badgeW = CosmeticBadges.width(font, tId, tName, pIcon);
        NameBadgeFit.Fit fit = NameBadgeFit.fit(room, font.width(nick), badgeW, badgeW, Spacing.XS);
        int h = (fit.secondLine() ? 2 * lh + Spacing.XXS : lh) + 4;
        return new SeenRow(nick, tId, tName, pIcon, fit, h);
    }

    private static void renderSeenAs(GuiGraphics g, Font font, Rect in, int y, SeenRow s) {
        int lh = font.lineHeight;
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, Component.translatable("pwp_cosmetics.arsenal.seen_as"), in.w()),
                in.x(),
                y,
                PWPTheme.Text.CAPTION,
                false);
        y += lh + Spacing.XXS;
        Rect row = Rect.of(in.x(), y, in.w(), s.h());
        UIDraw.rect(g, row, Styles.Input.BG);
        UIDraw.outline(g, row, Styles.Input.BORDER);
        int x = row.x() + Spacing.XS;
        int ty = row.y() + 2;
        Component nick = UIDraw.ellipsize(font, s.nick(), s.fit().nameMax());
        UIDraw.text(g, font, nick, x, ty, PWPTheme.Colors.TEXT_ACCENT, false);
        if (s.fit().badgeMax() <= 0) return;
        int bx = s.fit().secondLine() ? x : x + font.width(nick) + Spacing.XS;
        int by = s.fit().secondLine() ? ty + lh + Spacing.XXS : ty;
        CosmeticBadges.draw(
                g,
                font,
                bx,
                by,
                s.titleId(),
                s.titleName(),
                s.patch(),
                s.fit().badgeMax(),
                CosmeticBadges.defaultColor());
    }

    /** Крупное превью панели: подложка цвета редкости, ствол / нашивка / титул. */
    private static void renderBigPreview(GuiGraphics g, Font font, Item it, Rect box) {
        int rc = rarityColor(it.rarity());
        UIDraw.gradientV(g, box, Colors.withAlpha(rc, 0x40), Colors.withAlpha(rc, 0x0C));
        UIDraw.outline(g, box, Colors.withAlpha(rc, 0x99));
        drawPreview(g, font, it, box.inset(Spacing.XS), true, false, 1F);
    }

    /**
     * Превью предмета в {@code box}: ствол — модель TaCZ (целый масштаб), нашивка — PNG кратно 16 px, титул — текстом
     * цвета редкости (крупно, если влезает). Нет модели/значка — значок слота цвета редкости (никогда не «missing
     * texture»). {@code dim} — закрытый предмет (приглушённо).
     */
    public static void drawPreview(GuiGraphics g, Font font, Item it, Rect box, boolean big, boolean dim, float o) {
        if (box.w() <= 0 || box.h() <= 0) return;
        int rc = rarityText(it.rarity());
        int tint = UIDraw.fade(dim ? Colors.lerp(rc, 0xFF000000, 0.45F) : rc, o);
        if (CosmeticRules.TITLE.equals(it.slot())) {
            Component t = name(it);
            int tw = font.width(t);
            if (big && tw * 2 <= box.w() && box.h() >= 2 * font.lineHeight + 4) {
                UIDraw.textScaled(g, font, t, box.centerX() - tw, box.centerY() - font.lineHeight + 1, 2, tint, true);
            } else {
                List<FormattedCharSequence> lines =
                        UIDraw.wrap(font, t, box.w(), Math.max(1, box.h() / (font.lineHeight + 2)));
                int h = UIDraw.linesHeight(font, lines.size());
                UIDraw.lines(g, font, lines, Rect.of(box.x(), box.centerY() - h / 2, box.w(), h), true, tint, true);
            }
            return;
        }
        int side = Math.min(box.w(), box.h());
        if (dim) g.setColor(0.5F, 0.5F, 0.5F, o);
        try {
            com.pwp.api.cosmetics.GunFinish gf = com.pwp.api.cosmetics.GunFinish.parse(it.slot(), it.display());
            if (gf != null) {
                ItemStack gun = big ? com.pwp.cosmetics.SkinCatalog.finishGunStack(gf) : ItemStack.EMPTY;
                if (gun.isEmpty()) {
                    com.pwp.cosmetics.client.FinishSwatch.draw(g, box, gf, o);
                    return;
                }
                int s = Math.max(1, Math.min(5, side / 16));
                g.pose().pushPose();
                g.pose().translate(box.centerX() - 8F * s, box.centerY() - 8F * s, 0);
                g.pose().scale(s, s, 1F);
                g.renderItem(gun, 0, 0);
                g.pose().popPose();
                return;
            }
            if (!it.icon().isEmpty()) {
                int s = Math.max(1, Math.min(big ? 5 : 3, side / 16));
                g.pose().pushPose();
                g.pose().translate(box.centerX() - 8F * s, box.centerY() - 8F * s, 0);
                g.pose().scale(s, s, 1F);
                g.renderItem(it.icon(), 0, 0);
                g.pose().popPose();
                return;
            }
            if (CosmeticRules.PATCH.equals(it.slot()) && !it.patch().isEmpty() && !it.secret()) {
                int s = 16 * Math.max(1, Math.min(big ? 4 : 2, side / 16));
                CosmeticBadges.patch(g, it.patch(), box.centerX() - s / 2, box.centerY() - s / 2, s);
                return;
            }
        } finally {
            if (dim) g.setColor(1F, 1F, 1F, 1F);
        }
        // запасной значок слота (ствол без индекса TaCZ, нашивка без PNG)
        UIIcon icon = CosmeticRules.WEAPON.equals(it.slot()) || com.pwp.api.cosmetics.KnifeSkin.SLOT.equals(it.slot())
                ? UIIcon.DIRECT_COMBAT
                : UIIcon.SHIELD;
        int s = 16 * Math.max(1, Math.min(big ? 3 : 2, side / 16));
        UIDraw.icon(g, icon, box.centerX() - s / 2, box.centerY() - s / 2, s, tint);
    }

    /** Замочек 7×8 px (в атласе иконок замка нет). */
    public static void lock(GuiGraphics g, int x, int y, int color) {
        UIDraw.rect(g, Rect.of(x + 2, y, 3, 1), color);
        UIDraw.rect(g, Rect.of(x + 1, y + 1, 1, 3), color);
        UIDraw.rect(g, Rect.of(x + 5, y + 1, 1, 3), color);
        UIDraw.rect(g, Rect.of(x, y + 3, 7, 5), color);
    }

    // ================================================================ ввод

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (layer.mouseClicked(mx, my, button)) return true;
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // Esc — до делегирования в поле: сначала снимает фокус с поиска, потом закрывает экран
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            if (layer.keyPressed(keyCode, scanCode, modifiers)) return true;
            if (UITextField.hasFocus()) {
                UITextField.clearFocus();
                return true;
            }
            onClose();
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
    public void removed() {
        super.removed();
        UITextField.clearFocus();
        CosmeticClientState.setListener(null);
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    private static long num(JsonObject o, String k, long def) {
        try {
            return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsLong() : def;
        } catch (NumberFormatException e) {
            LOG.warn("Арсенал: поле {} не число", k, e);
            return def;
        }
    }

    /**
     * Плитка витрины: полоса редкости сверху, превью, название (перенос, без «…» до 3 строк), внизу бейдж состояния —
     * «✔ Надето», «Получено», монета + цена (красная, если не хватает), замок + прогресс/«как получить».
     */
    private static final class Card extends UIButton {
        private final Item item;
        private final int nameLines;
        private final int previewH;
        private final Showcase.State st;
        private final Component lockedText;

        Card(
                Item item,
                boolean sel,
                int nameLines,
                int previewH,
                Showcase.State st,
                Component lockedText,
                Runnable onPress) {
            super(Component.empty(), onPress);
            this.item = item;
            this.nameLines = nameLines;
            this.previewH = previewH;
            this.st = st;
            this.lockedText = lockedText;
            style(Style.DARK);
            selected(sel);
        }

        @Override
        protected void renderContent(GuiGraphics g, int textColor) {
            Rect r = bounds();
            Font font = font();
            float o = opacity;
            boolean dim = st == Showcase.State.LOCKED;
            int rarity = rarityColor(item.rarity());
            UIDraw.rect(
                    g,
                    Rect.of(r.x() + 1, r.y() + 1, r.w() - 2, Spacing.ACCENT_BAR),
                    UIDraw.fade(dim ? Colors.withAlpha(rarity, 0x77) : rarity, o));
            int y = r.y() + Spacing.ACCENT_BAR + Spacing.XS + contentShift;
            Rect pv = Rect.of(r.x() + Spacing.XS, y, r.w() - 2 * Spacing.XS, previewH);
            UIDraw.rect(g, pv, UIDraw.fade(Colors.withAlpha(rarity, dim ? 0x14 : 0x26), o));
            drawPreview(g, font, item, pv, false, dim, o);
            if (st == Showcase.State.EQUIPPED) {
                // галочка «надето» поверх модели (renderItem рисует на z ~150)
                g.pose().pushPose();
                g.pose().translate(0, 0, 200);
                Rect b = Rect.of(pv.right() - 10, pv.y() + 1, 9, 9);
                UIDraw.rect(g, b, UIDraw.fade(Colors.SUCCESS, o));
                UIDraw.text(
                        g,
                        font,
                        Component.literal("✔"),
                        b.x() + 1,
                        b.y() + 1,
                        UIDraw.fade(PWPTheme.Text.HEADING, o),
                        false);
                g.pose().popPose();
            }
            y += previewH + Spacing.XS;
            List<FormattedCharSequence> lines = UIDraw.wrap(font, name(item), r.w() - 2 * Spacing.XS, nameLines);
            UIDraw.lines(
                    g,
                    font,
                    lines,
                    Rect.of(r.x() + Spacing.XS, y, r.w() - 2 * Spacing.XS, UIDraw.linesHeight(font, nameLines)),
                    true,
                    UIDraw.fade(dim ? PWPTheme.Text.MUTED : PWPTheme.Text.HEADING, o),
                    !dim);
            int bh = font.lineHeight + 1;
            renderBadge(
                    g, font, Rect.of(r.x() + Spacing.XS, r.bottom() - Spacing.XS - bh, r.w() - 2 * Spacing.XS, bh), o);
        }

        /** Нижняя строка плитки — состояние. */
        private void renderBadge(GuiGraphics g, Font font, Rect row, float o) {
            int ty = row.y() + 1;
            switch (st) {
                case EQUIPPED -> {
                    Component t = UIDraw.ellipsize(
                            font,
                            Component.literal("✔ ").append(Component.translatable("pwp_cosmetics.equipped")),
                            row.w() - 2 * Spacing.XS);
                    int w = font.width(t) + 2 * Spacing.XS;
                    Rect chip = Rect.of(row.centerX() - w / 2, row.y() - 1, w, row.h() + 1);
                    UIDraw.rect(g, chip, UIDraw.fade(Colors.withAlpha(Colors.SUCCESS, 0xCC), o));
                    UIDraw.text(g, font, t, chip.x() + Spacing.XS, ty, UIDraw.fade(PWPTheme.Text.HEADING, o), false);
                }
                case OWNED -> centered(
                        g,
                        font,
                        Component.translatable("pwp_cosmetics.state.owned"),
                        row,
                        0,
                        PWPTheme.Text.MUTED,
                        o,
                        null);
                case AFFORDABLE, EXPENSIVE -> centered(
                        g,
                        font,
                        Component.literal(fmt(item.price())),
                        row,
                        font.lineHeight + 1,
                        st == Showcase.State.AFFORDABLE ? PWPTheme.Text.ACCENT : PWPTheme.Text.DANGER,
                        o,
                        (x, y) -> UIDraw.icon(
                                g, UIIcon.COIN, x, y - 1, font.lineHeight, UIDraw.fade(PWPTheme.Text.ACCENT, o)));
                case LOCKED -> centered(
                        g,
                        font,
                        lockedText,
                        row,
                        7 + Spacing.XXS,
                        PWPTheme.Text.CAPTION,
                        o,
                        (x, y) -> lock(g, x, y, UIDraw.fade(PWPTheme.Text.CAPTION, o)));
            }
        }

        /** Текст по центру строки, с значком слева шириной {@code iconW} (рисует {@code icon} в (x, y) значка). */
        private static void centered(
                GuiGraphics g,
                Font font,
                Component text,
                Rect row,
                int iconW,
                int color,
                float o,
                java.util.function.BiConsumer<Integer, Integer> icon) {
            int gap = iconW > 0 ? Spacing.XXS : 0;
            Component t = UIDraw.ellipsize(font, text, Math.max(0, row.w() - iconW - gap));
            int w = iconW + gap + font.width(t);
            int x = row.centerX() - w / 2;
            int ty = row.y() + 1;
            if (icon != null) icon.accept(x, ty);
            UIDraw.text(g, font, t, x + iconW + gap, ty, UIDraw.fade(color, o), false);
        }
    }
}
