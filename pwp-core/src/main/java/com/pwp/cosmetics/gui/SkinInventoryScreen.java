package com.pwp.cosmetics.gui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.cosmetics.CosmeticRules;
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
import com.pwp.coreclient.ui.UITabs;
import com.pwp.coreclient.ui.UIToast;
import com.pwp.coreclient.ui.UITooltip;
import com.pwp.coreclient.ui.layout.Align;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Grid;
import com.pwp.coreclient.ui.layout.Rect;
import com.pwp.cosmetics.CosmeticsMod;
import com.pwp.cosmetics.client.CosmeticBadges;
import com.pwp.cosmetics.client.CosmeticClientState;
import com.pwp.cosmetics.network.PacketCosmeticEquip;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * «Арсенал» (этап 8 беты, «Меню PWP» → Профиль): своя и доступная косметика — скины стволов, титулы, нашивки.
 * Слева сетка с фильтром, справа крупный предпросмотр выбранного (ствол — сама модель TaCZ с display скина; титул и
 * нашивка — строка табло «как увидят другие»), строка «как получить» с прогрессом и одна кнопка: «Надеть»/«Снять»,
 * «Купить за Coins» или «Ещё не получено». Данные — тип {@code arsenal} ({@code ArsenalData}), «Надеть» — прежний
 * {@link PacketCosmeticEquip} (владение проверяет сервер), «Купить» — {@link ShopData.Buy} (баланс — core).
 * Скин меняет только вид: предмет кита и GunId не трогаются никогда.
 *
 * <p>Данные идут через {@link Source}: в игре — {@link #NETWORK}, в тест-стенде UI — фикстура ({@link #preview}).
 */
@OnlyIn(Dist.CLIENT)
public class SkinInventoryScreen extends Screen {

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
        public String myName() {
            var p = Minecraft.getInstance().player;
            return p == null ? "Player" : p.getGameProfile().getName();
        }
    };

    private static final String[] FILTERS = {"ALL", CosmeticRules.WEAPON, CosmeticRules.TITLE, CosmeticRules.PATCH};

    /** Предмет сетки (из ответа core). */
    record Item(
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
            ItemStack icon) {}

    private final Source source;
    private final UILayer layer = new UILayer();
    private final UIScrollArea grid = new UIScrollArea();
    private int filter;
    private List<Item> all = new ArrayList<>();
    private String selected = "";
    private boolean waiting;
    private boolean ok = true;
    private long coins = -1;
    private int level = 1, revives, supplies, squadWins;
    /** Ранги ролей (фича 9 AAS): роль → секунды из ответа {@code arsenal}. */
    private final java.util.Map<String, Long> roleTime = new java.util.LinkedHashMap<>();

    private Rect gridR = Rect.of(0, 0, 0, 0);
    private Rect panelR = gridR;
    private Rect infoR = gridR;
    private Rect buttonR = gridR;

    public SkinInventoryScreen() {
        this(NETWORK);
    }

    private SkinInventoryScreen(Source source) {
        super(Component.translatable("pwp_cosmetics.arsenal.title"));
        this.source = source;
    }

    /** Тест-стенд UI: данные из фикстуры, ничего не уходит в сеть. */
    public static SkinInventoryScreen preview(Source fixture) {
        return new SkinInventoryScreen(fixture);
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

    private void relayout() {
        layer.clear();
        grid.clear();
        Fit.Density d = PWPChrome.density(width, height);
        int m = PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(d) + (d == Fit.Density.COMPACT ? Spacing.XS : Spacing.SM);
        int tabH = d.pick(Spacing.LOBBY_TAB_H, Spacing.LOBBY_TAB_H, Spacing.LOBBY_TAB_H_LARGE);
        Rect area = Rect.of(m, top, width - 2 * m, height - top - PWPChrome.footerHeight(d) - Spacing.SM);
        Rect[] col = Flow.column(area, 0, Flow.Justify.START, tabH, Spacing.SM, Flow.flex(1));
        List<Component> labels = new ArrayList<>();
        for (String f : FILTERS) labels.add(Component.translatable("pwp_cosmetics.filter." + f));
        UITabs tabs = new UITabs(0, 0, 0, labels, i -> {
            filter = i;
            relayout();
        });
        int tabsW = Math.min(col[0].w() * 3 / 5, tabs.preferredWidth());
        tabs.setBounds(col[0].align(tabsW, tabH, Align.START, Align.STRETCH));
        tabs.select(filter, false);
        layer.add(tabs);
        // «Ранги ролей» (фича 9 AAS) — справа в строке вкладок, текст счётчика — левее
        UIButton ranks = new UIButton(
                        Component.translatable("pwp_cosmetics.ranks.open"),
                        () -> net.minecraft.client.Minecraft.getInstance()
                                .setScreen(new RoleRanksScreen(this, roleTime)))
                .style(UIButton.Style.DARK);
        int rankW = Math.min(ranks.preferredWidth(), Math.max(0, col[0].w() - tabsW - 2 * Spacing.SM) / 2);
        int infoW = col[0].w() - tabsW - Spacing.SM;
        if (rankW >= Spacing.XXL) {
            ranks.setBounds(Rect.of(col[0].right() - rankW, col[0].y(), rankW, tabH));
            layer.add(ranks);
            infoW -= rankW + Spacing.SM;
        }
        infoR = Rect.of(col[0].x() + tabsW + Spacing.SM, col[0].y(), Math.max(0, infoW), tabH);

        int panelW = Math.max(120, Math.min(240, area.w() * 2 / 5));
        Rect[] split = Flow.row(col[2], Spacing.SM, Flow.Justify.START, Flow.flex(1), panelW);
        gridR = split[0];
        panelR = split[1];
        grid.setBounds(gridR);
        layer.add(grid);

        List<Item> shown = filtered();
        int tile = Spacing.SKIN_TILE;
        int gap = Spacing.XS;
        int cols = Grid.columnsFor(gridR.w(), tile, gap, Spacing.SKIN_MAX_COLS);
        int gridW = cols * tile + (cols - 1) * gap;
        int contentW = grid.contentWidth(Grid.height(shown.size(), cols, tile, gap));
        Rect[] cells = Grid.cells(
                Rect.of(Math.max(0, (contentW - gridW) / 2), 0, Math.min(gridW, contentW), 0),
                shown.size(),
                cols,
                tile,
                gap);
        for (int i = 0; i < shown.size(); i++) {
            Item it = shown.get(i);
            Tile t = new Tile(it, it.id().equals(selected), () -> {
                selected = it.id();
                relayout();
            });
            t.tooltip(UITooltip.Content.of(name(it)));
            grid.place(t, cells[i]);
        }

        Item sel = selection();
        int btnH = Spacing.BUTTON_SMALL_HEIGHT;
        Rect in = panelR.inset(Spacing.SM);
        buttonR = Rect.of(in.x(), in.bottom() - btnH, in.w(), btnH);
        if (sel != null) layer.add(actionButton(sel)).setBounds(buttonR);
    }

    /** Одна кнопка действия для выбранного: снять / надеть / купить / ещё не получено. */
    private UIButton actionButton(Item it) {
        if (it.owned()) {
            return new UIButton(
                            Component.translatable(
                                    it.equipped() ? "pwp_cosmetics.arsenal.unequip" : "pwp_cosmetics.arsenal.equip"),
                            () -> toggle(it))
                    .style(it.equipped() ? UIButton.Style.DARK : UIButton.Style.ACCENT)
                    .icon(UIIcon.CHECK);
        }
        if (it.price() > 0) {
            UIButton b = new UIButton(Component.translatable("pwp_cosmetics.arsenal.buy", it.price()), () -> buy(it))
                    .style(UIButton.Style.ACCENT)
                    .icon(UIIcon.PLAY);
            boolean enough = coins < 0 || coins >= it.price();
            b.setEnabled(enough);
            if (!enough) {
                b.tooltip(UITooltip.Content.of(Component.translatable("pwp_cosmetics.arsenal.no_coins", it.price())));
            }
            return b;
        }
        UIButton b = new UIButton(Component.translatable("pwp_cosmetics.arsenal.locked"), () -> {})
                .style(UIButton.Style.GHOST);
        b.setEnabled(false);
        return b;
    }

    private List<Item> filtered() {
        List<Item> out = new ArrayList<>();
        for (Item it : all) if (filter == 0 || it.slot().equals(FILTERS[filter])) out.add(it);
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
        all = parse(o);
        if (selection() == null) {
            List<Item> f = filtered();
            selected = f.isEmpty() ? "" : f.get(0).id();
        }
    }

    static List<Item> parse(JsonObject o) {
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
            out.add(new Item(
                    id,
                    str(j, "name"),
                    slot,
                    str(j, "rarity"),
                    w == null ? "" : w.gunId(),
                    w == null ? "" : w.displayId(),
                    CosmeticRules.PATCH.equals(slot) ? CosmeticRules.patchIcon(id, model) : "",
                    (int) num(j, "price", 0),
                    j.has("owned") && j.get("owned").getAsBoolean(),
                    j.has("equipped") && j.get("equipped").getAsBoolean(),
                    str(j, "how"),
                    (int) num(j, "howN", 0),
                    w == null ? ItemStack.EMPTY : gunIcon(w)));
        }
        return out;
    }

    /** Ствол TaCZ с GunId и display скина — его рисует сам TaCZ (иконка плитки и крупный предпросмотр). */
    private static ItemStack gunIcon(com.pwp.api.cosmetics.WeaponSkin w) {
        var item = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(
                net.minecraft.resources.ResourceLocation.tryParse("tacz:modern_kinetic_gun"));
        if (item == null || item == net.minecraft.world.item.Items.AIR) return ItemStack.EMPTY;
        ItemStack st = new ItemStack(item);
        st.getOrCreateTag().putString("GunId", w.gunId());
        st.getOrCreateTag().putString(com.pwp.api.cosmetics.WeaponSkin.DISPLAY_TAG, w.displayId());
        return st;
    }

    /** Имя для экрана: тексты заработанных — из lang, остальное — из каталога. */
    static Component name(Item it) {
        String fb = it.name().isEmpty() ? it.id() : it.name();
        if (CosmeticRules.TITLE.equals(it.slot())) return CosmeticBadges.title(it.id(), fb);
        if (CosmeticRules.PATCH.equals(it.slot()))
            return Component.translatableWithFallback("pwp_cosmetics.patch." + it.id(), fb);
        return Component.literal(fb);
    }

    /** «Как получить» и прогресс по дорожке (null — прогресса нет). */
    private Component how(Item it) {
        String n = String.format(java.util.Locale.ROOT, "%,d", it.howN()).replace(',', ' ');
        return switch (it.how()) {
            case "level", "medic", "logistics", "leader", "price" -> Component.translatable(
                    "pwp_cosmetics.how." + it.how(), n);
            case "founder", "quest" -> Component.translatable("pwp_cosmetics.how." + it.how());
            default -> Component.translatable("pwp_cosmetics.how.special");
        };
    }

    private Component progress(Item it) {
        if (it.owned()) return null;
        int cur =
                switch (it.how()) {
                    case "level" -> level;
                    case "medic" -> revives;
                    case "logistics" -> supplies;
                    case "leader" -> squadWins;
                    default -> -1;
                };
        if (cur < 0) return null;
        return Component.translatable(
                "pwp_cosmetics.how.progress",
                String.format(java.util.Locale.ROOT, "%,d", Math.min(cur, it.howN()))
                        .replace(',', ' '),
                String.format(java.util.Locale.ROOT, "%,d", it.howN()).replace(',', ' '));
    }

    private void toggle(Item it) {
        String role = CosmeticRules.WEAPON.equals(it.slot()) && it.equipped() ? it.gunId() : "ALL";
        UIToast.show(
                Component.translatable(
                        it.equipped() ? "pwp_cosmetics.status.unequipping" : "pwp_cosmetics.status.equipping"),
                UIToast.Kind.INFO);
        source.equip(it.slot(), role, it.equipped() ? "" : it.id());
    }

    private void buy(Item it) {
        source.buy(it.id(), (success, err) -> {
            if (success) {
                UIToast.show(Component.translatable("pwp_cosmetics.arsenal.bought", name(it)), UIToast.Kind.SUCCESS);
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

    static int rarityColor(String rarity) {
        return switch (rarity == null ? "" : rarity) {
            case "UNCOMMON", "RARE" -> Colors.RARITY_RARE;
            case "EPIC" -> Colors.RARITY_EPIC;
            case "LEGENDARY" -> Colors.RARITY_LEGENDARY;
            case "MYTHIC" -> Colors.RARITY_MYTHIC;
            default -> Colors.RARITY_COMMON;
        };
    }

    // ================================================================ рисование

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        if (Minecraft.getInstance().level != null) UIBackdrop.overlay(g, width, height, UIBackdrop.Shade.NONE);
        else PWPRotatingBackground.render(g, 0, 0, width, height);
        Font font = PWPTheme.Fonts.display();
        Fit.Density d = PWPChrome.density(width, height);
        PWPChrome.topBar(g, font, width, d, 1F, this.title);
        renderInfo(g, font);
        UIDraw.glass(g, panelR, 1F, false);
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
        } else if (filtered().isEmpty()) {
            UIDraw.emptyState(
                    g,
                    font,
                    gridR,
                    UIIcon.PROFILE,
                    Component.translatable("gui.pwp_cosmetics.skin_inventory.empty"),
                    Component.translatable("pwp_cosmetics.empty_hint"),
                    1F);
        }
        renderPanel(g, font);
        PWPChrome.footer(g, font, width, height, d, Component.translatable("pwp_cosmetics.arsenal.visibility"), null);
    }

    private void renderInfo(GuiGraphics g, Font font) {
        int owned = 0;
        for (Item it : all) if (it.owned()) owned++;
        Component info = coins < 0
                ? Component.translatable("pwp_cosmetics.arsenal.count", owned, all.size())
                : Component.translatable("pwp_cosmetics.arsenal.coins", coins)
                        .append("  ·  ")
                        .append(Component.translatable("pwp_cosmetics.arsenal.count", owned, all.size()));
        Component shown = UIDraw.ellipsize(font, info, infoR.w());
        UIDraw.text(
                g,
                font,
                shown,
                infoR.right() - font.width(shown),
                infoR.y() + (infoR.h() - font.lineHeight) / 2 + 1,
                PWPTheme.Text.MUTED,
                false);
    }

    private void renderPanel(GuiGraphics g, Font font) {
        Rect in = panelR.inset(Spacing.SM);
        Item it = selection();
        if (it == null) {
            UIDraw.emptyState(g, font, in, UIIcon.INFO, Component.translatable("pwp_cosmetics.arsenal.pick"), null, 1F);
            return;
        }
        int lh = font.lineHeight;
        int y = in.y();
        UIDraw.text(g, font, UIDraw.ellipsize(font, name(it), in.w()), in.x(), y, PWPTheme.Text.HEADING, true);
        y += lh + Spacing.XXS;
        Component cap = Component.translatable("pwp_cosmetics.rarity." + it.rarity())
                .append("  ·  ")
                .append(Component.translatable("pwp_cosmetics.slot." + it.slot()));
        UIDraw.text(g, font, UIDraw.ellipsize(font, cap, in.w()), in.x(), y, rarityColor(it.rarity()), false);
        y += lh + Spacing.XS;

        // снизу вверх: кнопка, прогресс, «как получить»
        int bottom = buttonR.y() - Spacing.XS;
        Component prog = progress(it);
        if (prog != null) {
            bottom -= lh;
            UIDraw.text(g, font, UIDraw.ellipsize(font, prog, in.w()), in.x(), bottom, PWPTheme.Text.ACCENT, false);
            bottom -= Spacing.XXS;
        }
        List<FormattedCharSequence> howLines = UIDraw.wrap(font, how(it), in.w(), 3);
        bottom -= howLines.size() * lh;
        for (int i = 0; i < howLines.size(); i++) {
            g.drawString(font, howLines.get(i), in.x(), bottom + i * lh, PWPTheme.Text.BODY, false);
        }
        Rect box = Rect.of(in.x(), y, in.w(), Math.max(0, bottom - Spacing.XS - y));
        if (box.h() >= lh) renderPreview(g, font, it, box);
    }

    /** Крупный предпросмотр: ствол — модель в этом скине; титул/нашивка — как в табло у других. */
    private void renderPreview(GuiGraphics g, Font font, Item it, Rect box) {
        UIDraw.rect(g, box, Styles.Input.BG);
        UIDraw.outline(g, box, Styles.Input.BORDER);
        if (CosmeticRules.WEAPON.equals(it.slot())) {
            if (it.icon().isEmpty()) return;
            int s = Math.max(1, Math.min(4, Math.min(box.w(), box.h()) / Spacing.ICON_SIZE));
            g.pose().pushPose();
            g.pose().translate(box.centerX() - 8F * s, box.y() + box.h() / 2F - 8F * s, 0);
            g.pose().scale(s, s, 1F);
            g.renderItem(it.icon(), 0, 0);
            g.pose().popPose();
            return;
        }
        int lh = font.lineHeight;
        int y = box.y() + Spacing.XS;
        if (CosmeticRules.PATCH.equals(it.slot()) && box.h() >= 2 * Spacing.ICON_SIZE + 3 * lh) {
            int s = 2 * Spacing.ICON_SIZE;
            CosmeticBadges.patch(g, it.patch(), box.centerX() - s / 2, y, s);
            y += s + Spacing.XS;
        }
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(
                        font, Component.translatable("pwp_cosmetics.arsenal.seen_as"), box.w() - 2 * Spacing.XS),
                box.x() + Spacing.XS,
                y,
                PWPTheme.Text.CAPTION,
                false);
        y += lh + Spacing.XXS;
        // строка табло: ник, нашивка, титул (выбранное + надетое во втором слоте)
        Item title = CosmeticRules.TITLE.equals(it.slot()) ? it : equippedOf(CosmeticRules.TITLE);
        Item patch = CosmeticRules.PATCH.equals(it.slot()) ? it : equippedOf(CosmeticRules.PATCH);
        Rect row = Rect.of(box.x() + Spacing.XS, y - 1, box.w() - 2 * Spacing.XS, lh + 2);
        if (row.bottom() > box.bottom()) return;
        UIDraw.rect(g, row, Styles.Control.BG_DISABLED);
        Component nick = UIDraw.ellipsize(font, Component.literal(source.myName()), row.w() / 2);
        UIDraw.text(g, font, nick, row.x() + Spacing.XXS, y, PWPTheme.Colors.TEXT_ACCENT, false);
        int bx = row.x() + Spacing.XXS + font.width(nick) + Spacing.XS;
        CosmeticBadges.draw(
                g,
                font,
                bx,
                y,
                title == null ? "" : title.id(),
                title == null ? "" : title.name(),
                patch == null ? "" : patch.patch(),
                row.right() - bx,
                PWPTheme.Text.MUTED);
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
    public void removed() {
        super.removed();
        CosmeticClientState.setListener(null);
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
            return def;
        }
    }

    /** Плитка: иконка (ствол / нашивка / значок титула), полоса редкости, галочка «надето», серость «не получено». */
    private static final class Tile extends UIButton {
        private final Item item;

        Tile(Item item, boolean sel, Runnable onPress) {
            super(Component.empty(), onPress);
            this.item = item;
            style(Style.DARK);
            selected(sel);
        }

        @Override
        protected void renderContent(GuiGraphics g, int textColor) {
            Rect r = bounds();
            boolean access = item.owned();
            int rarity = rarityColor(item.rarity());
            UIDraw.rect(
                    g,
                    r.inset(Spacing.HAIRLINE).bottomStrip(Spacing.ACCENT_BAR),
                    UIDraw.fade(access ? rarity : Styles.Control.BORDER_DISABLED, opacity));
            int ix = r.x() + (r.w() - Spacing.ICON_SIZE) / 2;
            int iy = r.y() + (r.h() - Spacing.ICON_SIZE) / 2 + contentShift - 1;
            if (!access) g.setColor(0.55F, 0.55F, 0.55F, 1F);
            if (!item.icon().isEmpty()) {
                g.renderItem(item.icon(), ix, iy);
            } else if (!item.patch().isEmpty()) {
                CosmeticBadges.patch(g, item.patch(), ix, iy, Spacing.ICON_SIZE);
            } else {
                UIDraw.icon(g, UIIcon.PROFILE, ix, iy, Spacing.ICON_SIZE, UIDraw.fade(rarity, opacity));
            }
            if (!access) g.setColor(1F, 1F, 1F, 1F);
            if (item.equipped()) {
                // галочка «надето» поверх иконки предмета (renderItem рисует на z ~150)
                g.pose().pushPose();
                g.pose().translate(0, 0, 200);
                UIDraw.rect(g, Rect.of(r.right() - 9, r.y() + 1, 8, 8), UIDraw.fade(Colors.SUCCESS, opacity));
                UIDraw.text(
                        g,
                        font(),
                        Component.literal("✔"),
                        r.right() - 8,
                        r.y() + 1,
                        UIDraw.fade(PWPTheme.Text.HEADING, opacity),
                        false);
                g.pose().popPose();
            }
        }
    }
}
