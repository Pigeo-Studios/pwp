package com.pwp.cosmetics.gui.mock;

import com.google.gson.JsonObject;
import com.pwp.api.cosmetics.CosmeticRules;
import com.pwp.coreclient.cosmetics.CatalogQuery;
import com.pwp.coreclient.cosmetics.Showcase;
import com.pwp.coreclient.gui.devtest.UiGallery;
import com.pwp.cosmetics.gui.CosmeticsUiFixtures;
import com.pwp.cosmetics.gui.SkinInventoryScreen;
import com.pwp.cosmetics.gui.SkinInventoryScreen.Item;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Данные макетов «Мой вид» ({@code docs/ui-mocks/looks.md}): титулы и нашивки из фикстуры
 * {@link CosmeticsUiFixtures#looksData()}, надетое, выбор, поиск и фильтры — всё в памяти, сети нет.
 */
@OnlyIn(Dist.CLIENT)
final class LooksMockData {
    static final String TITLE = CosmeticRules.TITLE;
    static final String PATCH = CosmeticRules.PATCH;
    /** Тема предметов без дорожки (покупка, события, задания). */
    static final String OTHER = "other";

    /** Группа темы: показанные предметы (после фильтров) и счётчик полноты по всей теме. */
    record Group(String theme, List<Item> items, int owned, int total, boolean secret) {}

    /** Строка табло: титул, нашивка и режим (0 — надетое, 1 — примерка своего, 2 — примерка закрытого). */
    record Look(String titleId, String titleName, String patch, int mode) {}

    final List<Item> all = new ArrayList<>();
    final String nick;
    private final int level;
    private final int revives;
    private final int supplies;
    private final int squadWins;

    String equippedTitle = "";
    String equippedPatch = "";
    String slot = TITLE;
    String selected = "";
    String search = "";
    CatalogQuery.Have have = CatalogQuery.Have.ALL;
    /** Тема (вариант B; пусто — все). */
    String theme = "";

    boolean favOnly;
    /** ★ — только в памяти макета (живой экран пишет {@code CosmeticPrefs}). */
    final Set<String> fav = new HashSet<>();

    private LooksMockData(JsonObject o) {
        level = (int) num(o, "level", 1);
        revives = (int) num(o, "revives", 0);
        supplies = (int) num(o, "supplies", 0);
        squadWins = (int) num(o, "squadWins", 0);
        if (o != null) {
            for (Item it : SkinInventoryScreen.parse(o)) {
                if (!TITLE.equals(it.slot()) && !PATCH.equals(it.slot())) continue;
                all.add(it);
                if (it.equipped() && TITLE.equals(it.slot())) equippedTitle = it.id();
                if (it.equipped() && PATCH.equals(it.slot())) equippedPatch = it.id();
            }
        }
        nick = UiGallery.longStrings() ? "Aleksandr_Kovaly" : "Player_One";
        selectDefault();
    }

    static LooksMockData load() {
        return new LooksMockData(CosmeticsUiFixtures.looksData());
    }

    private static long num(JsonObject o, String k, long def) {
        if (o == null || !o.has(k) || !o.get(k).isJsonPrimitive()) return def;
        return o.getAsJsonPrimitive(k).isNumber() ? o.get(k).getAsLong() : def;
    }

    // ---------------------------------------------------------------- предметы

    List<Item> items(String s) {
        List<Item> out = new ArrayList<>();
        for (Item it : all) if (it.slot().equals(s)) out.add(it);
        return out;
    }

    int ownedCount(String s) {
        int n = 0;
        for (Item it : all) if (it.slot().equals(s) && it.owned()) n++;
        return n;
    }

    boolean equipped(Item it) {
        return it.id().equals(TITLE.equals(it.slot()) ? equippedTitle : equippedPatch);
    }

    Item equippedOf(String s) {
        String id = TITLE.equals(s) ? equippedTitle : equippedPatch;
        for (Item it : all) if (it.id().equals(id)) return it;
        return null;
    }

    /** Тема предмета: из ответа core, иначе — из правил заработанного; без дорожки — «Прочее». */
    static String themeOf(Item it) {
        if (!it.theme().isEmpty()) return it.theme();
        for (CosmeticRules.Earned e : CosmeticRules.EARNED) {
            if (e.skinId().equals(it.id())) return e.track().theme.id;
        }
        return OTHER;
    }

    /** Текущее значение дорожки (-1 — дорожки нет): core присылает {@code cur}, старые предметы — по уровню и т. п. */
    long cur(Item it) {
        if (it.cur() >= 0) return it.cur();
        return switch (it.how()) {
            case "level" -> level;
            case "medic" -> revives;
            case "logistics" -> supplies;
            case "leader" -> squadWins;
            default -> -1;
        };
    }

    /** Закрыто и есть дорожка с числом — рисуем полосу и «412/600». */
    boolean track(Item it) {
        return !it.owned() && !it.secret() && it.howN() > 0 && cur(it) >= 0;
    }

    double share(Item it) {
        return track(it) ? Showcase.progress(cur(it), it.howN()) : 0D;
    }

    private CatalogQuery.Entry entry(Item it) {
        return new CatalogQuery.Entry(
                SkinInventoryScreen.name(it).getString()
                        + " "
                        + SkinInventoryScreen.how(it).getString(),
                themeOf(it),
                CosmeticRules.Rarity.of(it.rarity()).ordinal(),
                it.owned(),
                track(it) ? share(it) : -1D,
                fav.contains(it.id()));
    }

    CatalogQuery.Query query() {
        return new CatalogQuery.Query(search, have, "", favOnly);
    }

    /** Своё первым: надетое, полученное, ближе к получению, без дорожки, секретное. */
    private Comparator<Item> order() {
        return Comparator.<Item>comparingInt(it -> {
                    if (equipped(it)) return 0;
                    if (it.owned()) return 1;
                    if (track(it)) return 2;
                    return it.secret() ? 4 : 3;
                })
                .thenComparingDouble(it -> -share(it));
    }

    /** Темы слота в порядке {@link CosmeticRules.Theme}, «Прочее» — последней. */
    List<String> themes(String s) {
        Set<String> have = new HashSet<>();
        for (Item it : all) if (it.slot().equals(s)) have.add(themeOf(it));
        List<String> out = new ArrayList<>();
        for (CosmeticRules.Theme t : CosmeticRules.Theme.values()) if (have.contains(t.id)) out.add(t.id);
        for (Item it : all) {
            String t = themeOf(it);
            if (it.slot().equals(s) && have.contains(t) && !out.contains(t) && !OTHER.equals(t)) out.add(t);
        }
        if (have.contains(OTHER)) out.add(OTHER);
        return out;
    }

    /** {получено, всего, есть ли секретное} по теме (без фильтров — счётчик честный). */
    int[] themeCount(String s, String t) {
        int owned = 0;
        int total = 0;
        int secret = 0;
        for (Item it : all) {
            if (!it.slot().equals(s) || !themeOf(it).equals(t)) continue;
            total++;
            if (it.owned()) owned++;
            if (it.secret()) secret = 1;
        }
        return new int[] {owned, total, secret};
    }

    /** Группы слота по темам (только непустые после фильтров); {@code onlyTheme} — одна тема. */
    List<Group> groups(String s, String onlyTheme) {
        List<Group> out = new ArrayList<>();
        CatalogQuery.Query q = query();
        for (String t : themes(s)) {
            if (!onlyTheme.isEmpty() && !onlyTheme.equals(t)) continue;
            List<Item> shown = new ArrayList<>();
            for (Item it : all) {
                if (it.slot().equals(s) && themeOf(it).equals(t) && CatalogQuery.matches(entry(it), q)) shown.add(it);
            }
            if (shown.isEmpty()) continue;
            shown.sort(order());
            int[] c = themeCount(s, t);
            out.add(new Group(t, shown, c[0], c[1], c[2] > 0));
        }
        return out;
    }

    // ---------------------------------------------------------------- выбор и действия

    Item selection() {
        for (Item it : all) if (it.id().equals(selected) && it.slot().equals(slot)) return it;
        return null;
    }

    void selectDefault() {
        Item eq = equippedOf(slot);
        if (eq != null) {
            selected = eq.id();
            return;
        }
        List<Group> gs = groups(slot, theme);
        selected = gs.isEmpty() ? "" : gs.get(0).items().get(0).id();
    }

    void setSlot(String s) {
        if (s.equals(slot)) return;
        slot = s;
        if (!themes(s).contains(theme)) theme = "";
        selectDefault();
    }

    /** «Надеть»/«Снять» — сразу, без подтверждения (в макете — только в памяти). */
    void toggle(Item it) {
        if (!it.owned()) return;
        boolean on = equipped(it);
        if (TITLE.equals(it.slot())) equippedTitle = on ? "" : it.id();
        else equippedPatch = on ? "" : it.id();
    }

    /** Как выглядит строка табло: надетое, а выбранный не надетый предмет — «примеркой» на его месте. */
    Look look() {
        Item t = equippedOf(TITLE);
        Item p = equippedOf(PATCH);
        int mode = 0;
        Item sel = selection();
        if (sel != null && !sel.secret() && !equipped(sel)) {
            if (TITLE.equals(sel.slot())) t = sel;
            else p = sel;
            mode = sel.owned() ? 1 : 2;
        }
        return new Look(t == null ? "" : t.id(), t == null ? "" : t.name(), p == null ? "" : p.patch(), mode);
    }

    // ---------------------------------------------------------------- подписи

    /** Значок темы — нашивка её первой ступени (те же картинки, что у нашивок; новых ассетов нет). */
    static String themeIcon(String t) {
        return switch (t) {
            case "progress" -> "star";
            case "medic" -> "medic_1";
            case "logistics" -> "logi_1";
            case "leader" -> "lead_1";
            case "combat" -> "marks_1";
            case "armor" -> "at_1";
            case "teamplay" -> "capture_1";
            case "service" -> "days_1";
            case "rare" -> "dove";
            case "tournament" -> "flag";
            case "support" -> "shield";
            case OTHER -> "beta";
            default -> "";
        };
    }

    static Component themeName(String t) {
        if (OTHER.equals(t)) return LooksMockUi.t("theme_other", "Особые");
        return Component.translatableWithFallback("pwp_cosmetics.theme." + t, t);
    }

    static Component rarityWord(Item it) {
        return Component.translatableWithFallback("pwp_cosmetics.rarity." + it.rarity(), it.rarity());
    }

    /** Подпись вкладки: «Титулы  12/61». */
    Component tabLabel(String s) {
        return Component.translatable("pwp_cosmetics.filter." + s)
                .append(Component.literal("  " + ownedCount(s) + "/" + items(s).size()));
    }
}
