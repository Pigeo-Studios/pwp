package com.pwp.cosmetics.gui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.cosmetics.CaseGrade;
import com.pwp.api.cosmetics.CaseOdds;
import com.pwp.api.cosmetics.ItemTraits;
import com.pwp.api.cosmetics.KnifeSkin;
import com.pwp.api.time.GameClock;
import com.pwp.coreclient.cosmetics.CaseReel;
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
import com.pwp.coreclient.ui.UIBackdrop;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UIScrollArea;
import com.pwp.coreclient.ui.UIToast;
import com.pwp.coreclient.ui.UITooltip;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Grid;
import com.pwp.coreclient.ui.layout.Rect;
import com.pwp.cosmetics.CaseData;
import com.pwp.cosmetics.CosmeticsMod;
import com.pwp.cosmetics.SkinCatalog;
import com.pwp.cosmetics.client.CosmeticClientState;
import com.pwp.cosmetics.network.PacketCosmeticEquip;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * «Кейсы» (карточка «Меню PWP» → Профиль): что внутри кейса и с какими шансами, «Открыть · N», лента как в CS и
 * карточка выпавшего с «Надеть». Проценты приходят с сервера и считаются той же формулой ({@code CaseOdds}), по которой
 * core выбирает выпадение; клиент ничего не решает — шлёт только «открыть кейс X» ({@link CaseData.Open}). Лента —
 * картинка вокруг уже выпавшего ({@link CaseReel}).
 */
@OnlyIn(Dist.CLIENT)
public class CaseScreen extends Screen {
    private static final Logger LOG = LoggerFactory.getLogger(CaseScreen.class);

    /** Откуда данные: игра (тип {@code cases}, пакеты) или фикстура галереи (без сети). */
    public interface Source {
        void request();

        /** Пришедший ответ {@code cases} или null. */
        JsonObject poll();

        /** Открыть кейс; {@code done(ok, ключ ошибки)} — по {@code actionResult}, выпавшее — {@link #pollOpened}. */
        void open(String caseId, BiConsumer<Boolean, String> done);

        /** Пришедшее «что выпало» ({@code caseOpened}) или null. */
        JsonObject pollOpened();

        void equip(String skinId);
    }

    public static final Source NETWORK = new Source() {
        private volatile JsonObject last;
        private volatile JsonObject opened;
        private boolean listening;

        @Override
        public void request() {
            if (!listening) {
                listening = true;
                ClientDataResponses.listen((type, json) -> {
                    if (!CaseData.TYPE.equals(type) && !CaseData.OPENED.equals(type)) return;
                    JsonObject o;
                    try {
                        o = JsonParser.parseString(json).getAsJsonObject();
                    } catch (RuntimeException e) {
                        LOG.warn("Кейсы: не разобран ответ сервера {}", type, e);
                        o = new JsonObject();
                    }
                    if (CaseData.TYPE.equals(type)) last = o;
                    else opened = o;
                });
            }
            PacketHandler.INSTANCE.sendToServer(new DataRequest(CaseData.TYPE, ""));
        }

        @Override
        public JsonObject poll() {
            JsonObject o = last;
            last = null;
            return o;
        }

        @Override
        public void open(String caseId, BiConsumer<Boolean, String> done) {
            // свой слот по ключу действия: другой экран не перезапишет слушателя, пока кейс открывается
            ClientResponseCache.onAction(CaseData.ACTION_OPEN, json -> {
                ClientResponseCache.onAction(CaseData.ACTION_OPEN, null);
                boolean ok = json.has("success") && json.get("success").getAsBoolean();
                String err = json.has("error") && json.get("error").isJsonPrimitive()
                        ? json.get("error").getAsString()
                        : "";
                Minecraft.getInstance().execute(() -> done.accept(ok, err));
            });
            PacketHandler.INSTANCE.sendToServer(new CaseData.Open(caseId));
        }

        @Override
        public JsonObject pollOpened() {
            JsonObject o = opened;
            opened = null;
            return o;
        }

        @Override
        public void equip(String skinId) {
            CosmeticsMod.NETWORK.sendToServer(new PacketCosmeticEquip(KnifeSkin.SLOT, "ALL", skinId));
        }
    };

    /** Предмет кейса на экране. */
    record Loot(String skinId, String name, CaseGrade grade, String modelPath, double chance, ItemStack icon) {
        CaseOdds.Entry entry() {
            return new CaseOdds.Entry(skinId, grade, 100);
        }
    }

    /** Кейс на экране. */
    record CaseView(String id, String name, String description, int price, List<Loot> loot) {}

    /** Что выпало. */
    /** {@code itemUuid} — выпавший экземпляр: «Надеть» надевает его, а не старый того же скина. */
    record Drop(Loot loot, int serial, int wear, int pattern, long balance, String itemUuid) {}

    private enum Phase {
        BROWSE,
        WAITING,
        REEL,
        RESULT
    }

    /**
     * Сколько ждать «что выпало» после «Открыть». Сервер повторяет запрос к core до 12 с (CaseData.Open, тот же
     * requestId) — ждём дольше, иначе бросили бы экран, когда кейс ещё открывается.
     */
    static final long OPEN_TIMEOUT_MS = 20_000L;

    private final Screen parent;
    private final Source source;
    private final UILayer layer = new UILayer();
    private final UIScrollArea grid = new UIScrollArea();
    private List<CaseView> cases = new ArrayList<>();
    private int current;
    private long coins = -1;
    private boolean ok = true;
    private boolean loading;
    private Phase phase = Phase.BROWSE;
    private Drop drop;
    private List<CaseOdds.Entry> reel = List.of();
    private long reelSeed;
    private long reelStart;
    private int lastTick = -1;
    /** Когда нажали «Открыть» (для таймаута WAITING). */
    private long waitingSince;
    /** Ожидание сорвалось по таймауту: опоздавший итог всё равно показать (Coins уже списаны). */
    private boolean timedOut;

    private Rect gridR = Rect.of(0, 0, 0, 0);
    private Rect panelR = gridR;
    private Rect pillR = gridR;
    private Rect stageR = gridR;

    public CaseScreen(Screen parent) {
        this(parent, NETWORK);
    }

    private CaseScreen(Screen parent, Source source) {
        super(Component.translatable("pwp_cosmetics.case.title"));
        this.parent = parent;
        this.source = source;
    }

    /** Галерея UI: данные из фикстуры, сеть не трогается. */
    public static CaseScreen preview(Source fixture) {
        return new CaseScreen(null, fixture);
    }

    /**
     * Галерея: сразу «открыть» и заморозить ленту на доле {@code t} ({@code 1} — карточка итога), чтобы кадры
     * снимков были одинаковыми.
     */
    public static CaseScreen previewOpening(Source fixture, double t) {
        CaseScreen s = new CaseScreen(null, fixture);
        s.autoOpen = true;
        s.freezeT = t;
        return s;
    }

    /** Галерея: сразу открыть кейс. */
    private boolean autoOpen;
    /** Галерея: лента стоит на этой доле пути (null — живое время). */
    private Double freezeT;

    private void skipReel() {
        reelStart = GameClock.realMillis() - CaseReel.DURATION_MS;
        if (freezeT != null) freezeT = 1D;
    }

    private double reelT() {
        if (freezeT != null) return freezeT;
        return Math.min(1, (GameClock.realMillis() - reelStart) / (double) CaseReel.DURATION_MS);
    }

    @Override
    protected void init() {
        CosmeticClientState.setListener(r -> UIToast.show(
                Component.translatable(r.success() ? "pwp_cosmetics.status.done" : r.message()),
                r.success() ? UIToast.Kind.SUCCESS : UIToast.Kind.ERROR));
        if (cases.isEmpty() && !loading) {
            loading = true;
            source.request();
        }
        relayout();
    }

    private CaseView currentCase() {
        return cases.isEmpty() ? null : cases.get(Math.min(current, cases.size() - 1));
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
        int btnH = d == Fit.Density.COMPACT ? Spacing.BUTTON_SMALL_HEIGHT : Spacing.BUTTON_HEIGHT;

        int pillW = Spacing.ICON_SIZE + Spacing.XS + font.width(coinsLabel()) + 2 * Spacing.SM;
        pillR = Rect.of(area.right() - pillW, area.y(), pillW, chipH);
        // кейсы — вкладками слева в шапке
        int cx = area.x();
        for (int i = 0; i < cases.size(); i++) {
            int idx = i;
            Component label = Component.literal(cases.get(i).name());
            int w = Math.min(pillR.x() - Spacing.SM - cx, font.width(label) + 2 * Spacing.SM);
            if (w <= 0) break;
            UIButton tab = new UIButton(label, () -> {
                        current = idx;
                        relayout();
                    })
                    .style(UIButton.Style.DARK)
                    .selected(i == current);
            tab.setBounds(Rect.of(cx, area.y(), w, chipH));
            layer.add(tab);
            cx += w + Spacing.XS;
        }
        Rect body = area.below(chipH, Spacing.SM);

        if (phase == Phase.REEL || phase == Phase.RESULT) {
            stageR = body;
            if (phase == Phase.RESULT && drop != null) layoutResult(body, btnH);
            return;
        }
        int panelW = body.w() < 360 ? body.w() * 45 / 100 : Math.max(170, Math.min(250, body.w() * 36 / 100));
        Rect[] split = Flow.row(body, Spacing.SM, Flow.Justify.START, Flow.flex(1), panelW);
        gridR = split[0];
        panelR = split[1];
        grid.setBounds(gridR);
        layer.add(grid);
        layoutLoot(font);

        CaseView cv = currentCase();
        if (cv == null) return;
        Rect in = panelR.inset(Spacing.SM);
        Rect btn = Rect.of(in.x(), in.bottom() - btnH, in.w(), btnH);
        UIButton open;
        if (phase == Phase.WAITING) {
            open = new UIButton(Component.translatable("pwp_cosmetics.case.opening"), () -> {})
                    .style(UIButton.Style.DARK);
            open.setEnabled(false);
        } else if (coins >= 0 && coins < cv.price()) {
            open = new UIButton(
                            Component.translatable(
                                    "pwp_cosmetics.arsenal.need", SkinInventoryScreen.fmt(cv.price() - coins)),
                            () -> {})
                    .style(UIButton.Style.DARK)
                    .icon(UIIcon.COIN);
            open.setEnabled(false);
            open.tooltip(UITooltip.Content.of(Component.translatable("pwp_cosmetics.case.earn_hint")));
        } else {
            open = new UIButton(
                            Component.translatable("pwp_cosmetics.case.open", SkinInventoryScreen.fmt(cv.price())),
                            () -> open(cv))
                    .style(UIButton.Style.ACCENT)
                    .icon(UIIcon.COIN);
        }
        open.setBounds(btn);
        layer.add(open);
    }

    private void layoutLoot(Font font) {
        CaseView cv = currentCase();
        if (cv == null) return;
        List<Loot> loot = cv.loot();
        int gap = Spacing.XS;
        int contentW = grid.contentWidth(Integer.MAX_VALUE / 4);
        int cols = Grid.columnsFor(contentW, 74, gap, 8);
        int cellW = Math.max(1, (contentW - (cols - 1) * gap) / cols);
        int prev = Math.max(28, Math.min(44, cellW / 2));
        int h = Spacing.ACCENT_BAR
                + Spacing.XS
                + prev
                + Spacing.XS
                + 2 * (font.lineHeight + 2)
                + font.lineHeight
                + Spacing.XS;
        int needW = grid.contentWidth(Grid.height(loot.size(), cols, h, gap));
        Rect[] cells = Grid.cells(Rect.of(0, 0, needW, 0), loot.size(), cols, h, gap);
        for (int i = 0; i < loot.size(); i++) {
            Loot l = loot.get(i);
            Tile t = new Tile(l, prev);
            t.tooltip(new UITooltip.Content(
                    name(l), List.of(Component.translatable(l.grade().langKey()), chanceText(l.chance()))));
            grid.place(t, cells[i]);
        }
    }

    private void layoutResult(Rect body, int btnH) {
        int w = Math.min(body.w(), 320);
        int bw = (w - 2 * Spacing.SM) / 3;
        int y = body.bottom() - btnH;
        int x = body.centerX() - w / 2;
        UIButton equip = new UIButton(Component.translatable("pwp_cosmetics.case.equip"), () -> {
                    source.equip(
                            drop.itemUuid().isEmpty()
                                    ? drop.loot().skinId()
                                    : drop.loot().skinId() + "|" + drop.itemUuid());
                    UIToast.show(Component.translatable("pwp_cosmetics.status.equipping"), UIToast.Kind.INFO);
                })
                .style(UIButton.Style.ACCENT)
                .icon(UIIcon.CHECK);
        equip.setBounds(Rect.of(x, y, bw, btnH));
        layer.add(equip);
        CaseView cv = currentCase();
        UIButton again = new UIButton(
                        Component.translatable(
                                "pwp_cosmetics.case.again", SkinInventoryScreen.fmt(cv == null ? 0 : cv.price())),
                        () -> {
                            if (cv != null) open(cv);
                        })
                .style(UIButton.Style.DARK)
                .icon(UIIcon.COIN);
        if (cv == null || (coins >= 0 && coins < cv.price())) again.setEnabled(false);
        again.setBounds(Rect.of(x + bw + Spacing.SM, y, bw, btnH));
        layer.add(again);
        UIButton back = new UIButton(Component.translatable("pwp_cosmetics.case.back"), () -> {
                    phase = Phase.BROWSE;
                    relayout();
                })
                .style(UIButton.Style.GHOST);
        back.setBounds(Rect.of(x + 2 * (bw + Spacing.SM), y, bw, btnH));
        layer.add(back);
    }

    // ================================================================ действия

    private void open(CaseView cv) {
        if (phase == Phase.WAITING || phase == Phase.REEL) return;
        phase = Phase.WAITING;
        waitingSince = GameClock.realMillis();
        timedOut = false;
        relayout();
        source.open(cv.id(), (success, err) -> {
            if (!success) {
                phase = Phase.BROWSE;
                UIToast.show(
                        Component.translatable(err == null || err.isEmpty() ? "pwp_cosmetics.case.error.unknown" : err),
                        UIToast.Kind.ERROR);
                relayout();
            }
        });
    }

    private void startReel(JsonObject o) {
        CaseView cv = currentCase();
        if (cv == null) return;
        String skinId = str(o, "skinId");
        Loot won = null;
        for (Loot l : cv.loot()) if (l.skinId().equals(skinId)) won = l;
        if (won == null) { // каталог экрана устарел — рисуем по ответу
            CaseGrade g = CaseGrade.of(str(o, "grade"));
            won = new Loot(
                    skinId,
                    str(o, "name"),
                    g == null ? CaseGrade.CONSUMER : g,
                    str(o, "modelPath"),
                    0,
                    icon(str(o, "modelPath")));
        }
        drop = new Drop(
                won,
                (int) num(o, "serial", 0),
                (int) num(o, "wear", 0),
                (int) num(o, "pattern", 0),
                num(o, "balance", -1),
                str(o, "itemUuid"));
        if (drop.balance() >= 0) coins = drop.balance();
        List<CaseOdds.Entry> entries = new ArrayList<>();
        for (Loot l : cv.loot()) entries.add(l.entry());
        reelSeed = GameClock.realMillis() ^ skinId.hashCode();
        reel = CaseReel.build(entries, won.entry(), reelSeed);
        reelStart = GameClock.realMillis();
        lastTick = -1;
        phase = Phase.REEL;
        relayout();
    }

    /** Свой звук ({@code tools/generate_case_sounds.py}, {@code assets/pwp_cosmetics/sounds.json}). */
    private static void play(String event, float pitch, float volume) {
        var ev = net.minecraft.sounds.SoundEvent.createVariableRangeEvent(
                new net.minecraft.resources.ResourceLocation("pwp_cosmetics", event));
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(ev, pitch, volume));
    }

    private void finishReel() {
        phase = Phase.RESULT;
        CaseGrade g = drop.loot().grade();
        String snd = g.star() ? "case.gold" : g.announced() ? "case.rare" : "case.land";
        play(snd, 1F, 0.8F);
        relayout();
    }

    @Override
    public void tick() {
        super.tick();
        JsonObject o = source.poll();
        if (o != null) {
            loading = false;
            apply(o);
            relayout();
        }
        JsonObject opened = source.pollOpened();
        if (opened != null && (phase == Phase.WAITING || (timedOut && phase == Phase.BROWSE))) {
            timedOut = false;
            startReel(opened);
        } else if (phase == Phase.WAITING && GameClock.realMillis() - waitingSince > OPEN_TIMEOUT_MS) {
            // «что выпало» не пришло: не висим на «Открываем…» — назад к кейсам, баланс — заново
            phase = Phase.BROWSE;
            timedOut = true;
            UIToast.show(Component.translatable("pwp_cosmetics.case.error.timeout"), UIToast.Kind.ERROR);
            loading = true;
            source.request();
            relayout();
        }
        if (phase == Phase.REEL) {
            double t = reelT();
            int tile = CaseReel.tileAt(CaseReel.offset(t, reelSeed));
            if (tile != lastTick) {
                lastTick = tile;
                float pitch = 0.8F + 0.6F * (float) Math.min(1, t);
                play("case.tick", pitch, 0.5F);
            }
            if (t >= 1) finishReel();
        }
    }

    private void apply(JsonObject o) {
        ok = o.has("ok") && o.get("ok").getAsBoolean();
        coins = num(o, "coins", -1);
        cases = parse(o);
        if (current >= cases.size()) current = 0;
        if (autoOpen && phase == Phase.BROWSE && currentCase() != null) {
            autoOpen = false;
            open(currentCase());
        }
    }

    static List<CaseView> parse(JsonObject o) {
        List<CaseView> out = new ArrayList<>();
        if (!o.has("cases") || !o.get("cases").isJsonArray()) return out;
        for (JsonElement e : o.getAsJsonArray("cases")) {
            if (!e.isJsonObject()) continue;
            JsonObject c = e.getAsJsonObject();
            List<Loot> loot = new ArrayList<>();
            if (c.has("items") && c.get("items").isJsonArray()) {
                for (JsonElement ie : c.getAsJsonArray("items")) {
                    if (!ie.isJsonObject()) continue;
                    JsonObject it = ie.getAsJsonObject();
                    CaseGrade g = CaseGrade.of(str(it, "grade"));
                    if (g == null) continue;
                    String mp = str(it, "modelPath");
                    double chance = it.has("chance") ? it.get("chance").getAsDouble() : 0;
                    loot.add(new Loot(str(it, "skinId"), str(it, "name"), g, mp, chance, icon(mp)));
                }
            }
            // редкое — первым (как в CS: нож сверху)
            loot.sort((a, b) -> Integer.compare(b.grade().ordinal(), a.grade().ordinal()));
            out.add(new CaseView(
                    str(c, "caseId"), str(c, "name"), str(c, "description"), (int) num(c, "price", 0), loot));
        }
        return out;
    }

    static ItemStack icon(String modelPath) {
        return modelPath != null && modelPath.startsWith(KnifeSkin.MELEE_PREFIX)
                ? SkinCatalog.knifeStack(modelPath.substring(KnifeSkin.MELEE_PREFIX.length()))
                : ItemStack.EMPTY;
    }

    static Component name(Loot l) {
        com.pwp.api.cosmetics.GunFinish gf = com.pwp.api.cosmetics.GunFinish.of(l.modelPath());
        if (gf != null)
            return Component.translatableWithFallback(gf.langKey(), l.name().isEmpty() ? l.skinId() : l.name());
        return Component.translatableWithFallback(
                "pwp.melee." + l.skinId(), l.name().isEmpty() ? l.skinId() : l.name());
    }

    /** «50 %», «6.5 %», «0.25 %», «0.083 %» — без лишних нулей, но редкое не превращается в «0 %». */
    static Component chanceText(double p) {
        double v = p * 100;
        String s;
        if (v >= 10) s = String.format(Locale.ROOT, "%.0f", v);
        else if (v >= 1) s = trim(String.format(Locale.ROOT, "%.1f", v));
        else if (v >= 0.1) s = trim(String.format(Locale.ROOT, "%.2f", v));
        else s = trim(String.format(Locale.ROOT, "%.3f", v));
        return Component.literal(s + " %");
    }

    private static String trim(String s) {
        if (!s.contains(".")) return s;
        s = s.replaceAll("0+$", "");
        return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
    }

    private Component coinsLabel() {
        Component n = Component.literal(coins < 0 ? "—" : SkinInventoryScreen.fmt(coins))
                .withStyle(s -> s.withColor(PWPTheme.Text.ACCENT & 0xFFFFFF));
        return Component.translatable("pwp_cosmetics.arsenal.coins", n);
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
        CaseView cv = currentCase();
        if (phase == Phase.REEL) {
            renderReel(g, font, stageR);
        } else if (phase == Phase.RESULT && drop != null) {
            renderResult(g, font, stageR);
        } else {
            UIDraw.glass(g, panelR, 1F, false);
            if (cv != null) renderPanel(g, font, cv);
        }
        layer.render(g, mx, my, pt, width, height);
        if (phase == Phase.BROWSE || phase == Phase.WAITING) {
            if (loading && cases.isEmpty()) {
                UIDraw.emptyState(g, font, gridR, UIIcon.INFO, Component.translatable("pwp_core.ui.loading"), null, 1F);
            } else if (!ok && cases.isEmpty()) {
                UIDraw.emptyState(
                        g,
                        font,
                        gridR,
                        UIIcon.WARNING,
                        Component.translatable("pwp_cosmetics.case.unavailable"),
                        null,
                        1F);
            } else if (cases.isEmpty()) {
                UIDraw.emptyState(
                        g, font, gridR, UIIcon.INFO, Component.translatable("pwp_cosmetics.case.empty"), null, 1F);
            }
        }
        Component foot =
                Component.translatable(phase == Phase.REEL ? "pwp_cosmetics.case.skip" : "pwp_cosmetics.case.honest");
        PWPChrome.footer(g, font, width, height, d, foot, null);
    }

    private void renderCoins(GuiGraphics g, Font font) {
        if (pillR.w() <= 0) return;
        UIDraw.rect(g, pillR, Styles.Control.BG);
        UIDraw.outline(g, pillR, Colors.withAlpha(Colors.ACCENT, 0x99));
        int is = Spacing.ICON_SIZE;
        UIDraw.icon(g, UIIcon.COIN, pillR.x() + Spacing.SM, pillR.centerY() - is / 2, is, PWPTheme.Text.ACCENT);
        int tx = pillR.x() + Spacing.SM + is + Spacing.XS;
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, coinsLabel(), pillR.right() - Spacing.SM - tx),
                tx,
                pillR.y() + (pillR.h() - font.lineHeight) / 2 + 1,
                PWPTheme.Text.HEADING,
                true);
    }

    /**
     * Панель кейса: название, шансы ВСЕХ ступеней (главное — помещаются всегда), описание и подсказка про распыление —
     * сколько влезет (GUI 3–4: описание сокращается или уходит).
     */
    private void renderPanel(GuiGraphics g, Font font, CaseView cv) {
        Rect in = panelR.inset(Spacing.SM);
        int lh = font.lineHeight;
        int bottom = in.bottom() - (Spacing.BUTTON_HEIGHT + Spacing.SM);
        Map<CaseGrade, Double> byGrade = new EnumMap<>(CaseGrade.class);
        for (Loot l : cv.loot()) byGrade.merge(l.grade(), l.chance(), Double::sum);
        int rowH = lh + 1;
        int oddsH = lh + Spacing.XXS + byGrade.size() * rowH;
        int room = bottom - in.y() - oddsH;
        int y = in.y();
        List<FormattedCharSequence> nameLines =
                UIDraw.wrap(font, Component.literal(cv.name()), in.w(), room >= 3 * (lh + 2) ? 2 : 1);
        UIDraw.lines(g, font, nameLines, Rect.of(in.x(), y, in.w(), 2 * (lh + 2)), false, PWPTheme.Text.HEADING, true);
        y += UIDraw.linesHeight(font, nameLines.size()) + Spacing.XS;
        int descLines = Math.max(0, Math.min(3, (bottom - y - oddsH - Spacing.SM) / (lh + 2)));
        if (descLines > 0) {
            List<FormattedCharSequence> desc =
                    UIDraw.wrap(font, Component.literal(cv.description()), in.w(), descLines);
            UIDraw.lines(
                    g,
                    font,
                    desc,
                    Rect.of(in.x(), y, in.w(), UIDraw.linesHeight(font, desc.size())),
                    false,
                    PWPTheme.Text.BODY,
                    false);
            y += UIDraw.linesHeight(font, desc.size()) + Spacing.SM;
        }
        UIDraw.text(
                g, font, Component.translatable("pwp_cosmetics.case.odds"), in.x(), y, PWPTheme.Text.CAPTION, false);
        y += lh + Spacing.XXS;
        for (int i = CaseGrade.values().length - 1; i >= 0; i--) {
            CaseGrade gr = CaseGrade.values()[i];
            Double p = byGrade.get(gr);
            if (p == null) continue;
            UIDraw.rect(g, Rect.of(in.x(), y + 1, 3, lh - 2), gr.color);
            Component pct = chanceText(p);
            int pw = font.width(pct);
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, Component.translatable(gr.langKey()), in.w() - pw - 10),
                    in.x() + 6,
                    y,
                    Colors.lerp(gr.color, 0xFFFFFFFF, 0.25F),
                    false);
            UIDraw.text(g, font, pct, in.right() - pw, y, PWPTheme.Text.HEADING, false);
            y += rowH;
        }
        y += Spacing.XS;
        if (y + 2 * lh < bottom) {
            List<FormattedCharSequence> hint = UIDraw.wrap(
                    font,
                    Component.translatable("pwp_cosmetics.case.salvage_hint"),
                    in.w(),
                    Math.max(1, (bottom - y) / (lh + 2)));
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

    /** Лента: плитки слева направо, стрелка по центру, замедление к выпавшему. */
    private void renderReel(GuiGraphics g, Font font, Rect box) {
        int tile = Math.max(48, Math.min(84, box.w() / 7));
        int h = tile + font.lineHeight + 3 * Spacing.XS;
        Rect strip = Rect.of(box.x(), box.centerY() - h / 2, box.w(), h);
        UIDraw.glass(g, strip, 1F, true);
        double off = CaseReel.offset(reelT(), reelSeed);
        int step = tile + Spacing.XS;
        g.enableScissor(strip.x(), strip.y(), strip.right(), strip.bottom());
        for (int i = 0; i < reel.size(); i++) {
            double x = strip.centerX() + (i - off) * step - tile / 2.0;
            if (x + tile < strip.x() || x > strip.right()) continue;
            CaseOdds.Entry e = reel.get(i);
            Rect r = Rect.of((int) Math.round(x), strip.y() + Spacing.XS, tile, tile + font.lineHeight + Spacing.XS);
            UIDraw.gradientV(g, r, Colors.withAlpha(e.grade().color, 0x55), Colors.withAlpha(e.grade().color, 0x12));
            UIDraw.rect(g, Rect.of(r.x(), r.bottom() - 2, r.w(), 2), e.grade().color);
            ItemStack ic = reelIcon(e);
            com.pwp.api.cosmetics.GunFinish gf = e.skinId().startsWith("finish_")
                    ? com.pwp.api.cosmetics.GunFinish.of(e.skinId().substring(7))
                    : null;
            if (gf != null) com.pwp.cosmetics.client.FinishSwatch.draw(g, Rect.of(r.x(), r.y(), r.w(), tile), gf, 1F);
            else if (!ic.isEmpty()) drawItem(g, ic, Rect.of(r.x(), r.y(), r.w(), tile), 3);
        }
        g.disableScissor();
        // стрелка
        int cx = strip.centerX();
        UIDraw.rect(g, Rect.of(cx - 1, strip.y() - 4, 2, strip.h() + 8), PWPTheme.Text.ACCENT);
    }

    private final Map<String, ItemStack> iconCache = new HashMap<>();

    private ItemStack reelIcon(CaseOdds.Entry e) {
        return iconCache.computeIfAbsent(e.skinId(), id -> {
            CaseView cv = currentCase();
            if (cv != null) for (Loot l : cv.loot()) if (l.skinId().equals(id)) return l.icon();
            return drop != null && drop.loot().skinId().equals(id) ? drop.loot().icon() : ItemStack.EMPTY;
        });
    }

    private void renderResult(GuiGraphics g, Font font, Rect box) {
        Loot l = drop.loot();
        int lh = font.lineHeight;
        int w = Math.min(box.w(), 320);
        Rect card = Rect.of(box.centerX() - w / 2, box.y(), w, box.h() - Spacing.BUTTON_HEIGHT - Spacing.SM);
        UIDraw.gradientV(g, card, Colors.withAlpha(l.grade().color, 0x66), Colors.withAlpha(l.grade().color, 0x10));
        UIDraw.outline(g, card, l.grade().color);
        Rect in = card.inset(Spacing.SM);
        int textH = 4 * (lh + 2) + Spacing.SM;
        int prev = Math.max(32, in.h() - textH);
        com.pwp.api.cosmetics.GunFinish gf = com.pwp.api.cosmetics.GunFinish.of(l.modelPath());
        ItemStack gun = gf == null ? ItemStack.EMPTY : SkinCatalog.finishGunStack(gf);
        if (!gun.isEmpty()) {
            gun.getOrCreateTag().putInt(com.pwp.api.cosmetics.GunFinish.WEAR_TAG, drop.wear());
            drawItem(g, gun, Rect.of(in.x(), in.y(), in.w(), prev), 6);
        } else if (gf != null)
            com.pwp.cosmetics.client.FinishSwatch.draw(g, Rect.of(in.x(), in.y(), in.w(), prev), gf, 1F);
        else if (!l.icon().isEmpty()) drawItem(g, l.icon(), Rect.of(in.x(), in.y(), in.w(), prev), 6);
        int y = in.y() + prev + Spacing.XS;
        Component title = name(l);
        int tw = font.width(title);
        UIDraw.text(g, font, title, in.centerX() - tw / 2, y, Colors.lerp(l.grade().color, 0xFFFFFFFF, 0.35F), true);
        y += lh + 3;
        Component gr = Component.translatable(l.grade().langKey());
        UIDraw.text(g, font, gr, in.centerX() - font.width(gr) / 2, y, PWPTheme.Text.BODY, false);
        y += lh + 3;
        String serial = ItemTraits.serialText(drop.serial());
        Component traits = Component.translatable(
                "pwp_cosmetics.case.traits",
                serial,
                ItemTraits.wearText(drop.wear()),
                Component.translatable(ItemTraits.wear(drop.wear()).langKey()));
        UIDraw.text(g, font, traits, in.centerX() - font.width(traits) / 2, y, PWPTheme.Text.CAPTION, false);
    }

    /** Предмет в квадрат {@code box}: целый масштаб до {@code maxScale}, по центру. */
    static void drawItem(GuiGraphics g, ItemStack st, Rect box, int maxScale) {
        int side = Math.min(box.w(), box.h());
        int s = Math.max(1, Math.min(maxScale, side / 16));
        g.pose().pushPose();
        g.pose().translate(box.centerX() - 8F * s, box.centerY() - 8F * s, 0);
        g.pose().scale(s, s, 1F);
        g.renderItem(st, 0, 0);
        g.pose().popPose();
    }

    // ================================================================ ввод

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (phase == Phase.REEL) { // клик — пропустить ленту
            skipReel();
            return true;
        }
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
    public boolean keyPressed(int key, int scan, int mods) {
        if (phase == Phase.REEL && key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            skipReel(); // Esc на ленте — сразу к итогу, не закрыть экран
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void removed() {
        super.removed();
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
            LOG.warn("Кейсы: поле {} не число", k, e);
            return def;
        }
    }

    /** Плитка предмета кейса: полоса ступени, нож, название, шанс. */
    private static final class Tile extends UIButton {
        private final Loot loot;
        private final int previewH;

        Tile(Loot loot, int previewH) {
            super(Component.empty(), () -> {});
            this.loot = loot;
            this.previewH = previewH;
            style(Style.DARK);
        }

        @Override
        protected void renderContent(GuiGraphics g, int textColor) {
            Rect r = bounds();
            Font font = font();
            float o = opacity;
            int c = loot.grade().color;
            UIDraw.rect(g, Rect.of(r.x() + 1, r.y() + 1, r.w() - 2, Spacing.ACCENT_BAR), UIDraw.fade(c, o));
            int y = r.y() + Spacing.ACCENT_BAR + Spacing.XS + contentShift;
            Rect pv = Rect.of(r.x() + Spacing.XS, y, r.w() - 2 * Spacing.XS, previewH);
            UIDraw.gradientV(
                    g, pv, UIDraw.fade(Colors.withAlpha(c, 0x40), o), UIDraw.fade(Colors.withAlpha(c, 0x0C), o));
            com.pwp.api.cosmetics.GunFinish gf = com.pwp.api.cosmetics.GunFinish.of(loot.modelPath());
            if (gf != null) com.pwp.cosmetics.client.FinishSwatch.draw(g, pv, gf, o);
            else if (!loot.icon().isEmpty()) drawItem(g, loot.icon(), pv, 3);
            else UIDraw.icon(g, UIIcon.DIRECT_COMBAT, pv.centerX() - 8, pv.centerY() - 8, 16, UIDraw.fade(c, o));
            y += previewH + Spacing.XS;
            List<FormattedCharSequence> lines = UIDraw.wrap(font, name(loot), r.w() - 2 * Spacing.XS, 2);
            UIDraw.lines(
                    g,
                    font,
                    lines,
                    Rect.of(r.x() + Spacing.XS, y, r.w() - 2 * Spacing.XS, UIDraw.linesHeight(font, 2)),
                    true,
                    UIDraw.fade(PWPTheme.Text.HEADING, o),
                    true);
            Component pct = chanceText(loot.chance());
            int ty = r.bottom() - Spacing.XS - font.lineHeight;
            UIDraw.text(
                    g,
                    font,
                    pct,
                    r.centerX() - font.width(pct) / 2,
                    ty,
                    UIDraw.fade(Colors.lerp(c, 0xFFFFFFFF, 0.3F), o),
                    false);
        }
    }
}
