package com.pwp.cosmetics.gui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.coreclient.gui.devtest.UiGallery;
import java.util.function.BiConsumer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/** Фикстуры pwp-cosmetics для тест-стенда UI ({@code /pwpui}): Арсенал и админ-экран без сети. */
@OnlyIn(Dist.CLIENT)
public final class CosmeticsUiFixtures {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(CosmeticsUiFixtures.class);

    private CosmeticsUiFixtures() {}

    public static void register() {
        if (!UiGallery.enabled()) return;
        UiGallery.register("cosmetics.skins", () -> SkinInventoryScreen.preview(source(1500)));
        UiGallery.register("cosmetics.skins.poor", () -> SkinInventoryScreen.preview(source(100)));
        UiGallery.register("cosmetics.looks", () -> SkinInventoryScreen.previewLooks(source(1500)));
        UiGallery.register("cosmetics.admin", CosmeticAdminScreen::preview);
        UiGallery.register("cosmetics.cases", () -> CaseScreen.preview(cases(1500)));
        UiGallery.register("cosmetics.cases.poor", () -> CaseScreen.preview(cases(100)));
        UiGallery.register("cosmetics.cases.reel", () -> CaseScreen.previewOpening(cases(1500), 0.72));
        UiGallery.register("cosmetics.cases.result", () -> CaseScreen.previewOpening(cases(1500), 1.0));
        UiGallery.register("cosmetics.cases.admin", () -> CaseAdminScreen.preview(adminCases()));
        UiGallery.register(
                "cosmetics.skins.knives",
                () -> SkinInventoryScreen.preview(source(1500), SkinInventoryScreen.Filter.KNIFE));
        // макеты «Моего вида» (docs/ui-mocks/looks.md): три варианта на оценку владельцу
        UiGallery.register("cosmetics.mock.looks.a", com.pwp.cosmetics.gui.mock.LooksMockA::new);
        UiGallery.register("cosmetics.mock.looks.b", com.pwp.cosmetics.gui.mock.LooksMockB::new);
        UiGallery.register("cosmetics.mock.looks.c", com.pwp.cosmetics.gui.mock.LooksMockC::new);
    }

    /** Ответ {@code arsenal} фикстуры целиком — из него макеты «Моего вида» ({@code gui/mock}) берут титулы и нашивки. */
    public static JsonObject looksData() {
        SkinInventoryScreen.Source s = source(1500);
        s.request();
        return s.poll();
    }

    /** Ножевой кейс как его отдаёт сервер (тип {@code cases}): проценты — по {@code CaseOdds}. */
    private static CaseScreen.Source cases(long coins) {
        JsonObject data = new JsonObject();
        JsonArray list = new JsonArray();
        String[][] loot = {
            {"knife_css", "Классический нож", "CONSUMER"},
            {"knife_push", "Тычковый нож", "CONSUMER"},
            {"knife_tactical", "Тактический нож", "CONSUMER"},
            {"knife_bayonet", "Штык-нож", "INDUSTRIAL"},
            {"knife_stiletto", "Стилет", "INDUSTRIAL"},
            {"knife_skeleton", "Скелетный нож", "INDUSTRIAL"},
            {"knife_m9", "Штык-нож M9", "MILSPEC"},
            {"knife_talon", "Коготь", "MILSPEC"},
            {"knife_butterfly", "Нож-бабочка", "MILSPEC"},
            {"knife_karambit", "Керамбит", "RESTRICTED"},
            {"knife_bayoauto", "Штык-нож | Автотроник", "RESTRICTED"},
            {"knife_m9auto", "M9 | Автотроник", "CLASSIFIED"},
            {"knife_busnowfall", "Бабочка | Снегопад", "CLASSIFIED"},
            {"knife_buglamour", "Бабочка | Гламур", "CLASSIFIED"},
            {"knife_karobsidian", "Керамбит | Обсидиан", "COVERT"},
            {"knife_m9amethyst", "M9 | Аметист", "COVERT"},
            {"knife_buemerald", "Бабочка | Изумруд", "COVERT"},
            {"knife_m9sapphire", "★ M9 | Сапфир", "EXTRAORDINARY"},
            {"knife_m9emerald", "★ M9 | Изумруд", "EXTRAORDINARY"},
        };
        java.util.List<com.pwp.api.cosmetics.CaseOdds.Entry> entries = new java.util.ArrayList<>();
        for (String[] l : loot)
            entries.add(new com.pwp.api.cosmetics.CaseOdds.Entry(l[0], com.pwp.api.cosmetics.CaseGrade.of(l[2]), 100));
        JsonArray items = new JsonArray();
        for (com.pwp.api.cosmetics.CaseOdds.Chance ch : com.pwp.api.cosmetics.CaseOdds.chances(entries)) {
            JsonObject it = new JsonObject();
            String id = ch.entry().skinId();
            String name = "";
            for (String[] l : loot) if (l[0].equals(id)) name = l[1];
            it.addProperty("skinId", id);
            it.addProperty("name", name);
            it.addProperty("slotType", "KNIFE");
            it.addProperty("grade", ch.entry().grade().name());
            it.addProperty("modelPath", "melee:cs2_wt:" + id.substring("knife_".length()));
            it.addProperty("chance", ch.p());
            items.add(it);
        }
        JsonObject c = new JsonObject();
        c.addProperty("caseId", "knife_case_cs");
        c.addProperty(
                "name",
                UiGallery.longStrings()
                        ? "Ножевой кейс «Первая партия» — коллекционное издание"
                        : "Ножевой кейс «Первая партия»");
        c.addProperty("description", "Ножи и их окраски: от классического до ★ M9 «Сапфир». Шансы — на экране кейса.");
        c.addProperty("price", 400);
        c.add("items", items);
        if (!UiGallery.emptyData()) list.add(c);
        data.add("cases", list);
        data.addProperty("ok", true);
        data.addProperty("coins", coins);
        JsonObject opened = new JsonObject();
        opened.addProperty("skinId", "knife_m9sapphire");
        opened.addProperty("name", "★ M9 | Сапфир");
        opened.addProperty("grade", "EXTRAORDINARY");
        opened.addProperty("modelPath", "melee:cs2_wt:m9sapphire");
        opened.addProperty("serial", 1);
        opened.addProperty("wear", 42);
        opened.addProperty("pattern", 777);
        opened.addProperty("balance", coins - 400);
        return new CaseScreen.Source() {
            private boolean pending;
            private boolean openedPending;

            @Override
            public void request() {
                pending = true;
            }

            @Override
            public JsonObject poll() {
                if (!pending) return null;
                pending = false;
                return data;
            }

            @Override
            public void open(String caseId, BiConsumer<Boolean, String> done) {
                LOG.info("[PWPUI] preview: открытие кейса {} не отправлено", caseId);
                openedPending = true;
            }

            @Override
            public JsonObject pollOpened() {
                if (!openedPending) return null;
                openedPending = false;
                return opened;
            }

            @Override
            public void equip(String skinId) {
                LOG.info("[PWPUI] preview: нож {} не надет (галерея)", skinId);
            }
        };
    }

    /** Ответ {@code adminCases}: кейс фикстуры (с весами) + каталог, где пара предметов ещё не в кейсе. */
    private static JsonObject adminCases() {
        CaseScreen.Source src = cases(1500);
        src.request();
        JsonObject data = src.poll();
        JsonObject out = new JsonObject();
        out.addProperty("ok", true);
        JsonArray list = data.getAsJsonArray("cases").deepCopy();
        JsonArray catalog = new JsonArray();
        for (JsonElement ce : list) {
            JsonObject c = ce.getAsJsonObject();
            c.addProperty("enabled", true);
            for (JsonElement ie : c.getAsJsonArray("items")) {
                JsonObject it = ie.getAsJsonObject();
                it.addProperty("weight", 100);
                JsonObject cand = new JsonObject();
                cand.addProperty("skinId", it.get("skinId").getAsString() + "_v2");
                cand.addProperty("name", it.get("name").getAsString() + " II");
                cand.addProperty("slotType", "KNIFE");
                cand.addProperty("grade", it.get("grade").getAsString());
                if (catalog.size() < 4) catalog.add(cand);
            }
        }
        out.add("cases", list);
        out.add("catalog", catalog);
        return out;
    }

    private static JsonObject knife(String id, String name, String grade, int count, boolean equipped) {
        JsonObject o = item(
                id,
                name,
                "KNIFE",
                "COMMON",
                "cs2_wt:bayonet",
                "melee:cs2_wt:" + id.substring(6),
                0,
                true,
                equipped,
                "special",
                0);
        o.addProperty("grade", grade);
        o.addProperty("count", count);
        JsonArray inst = new JsonArray();
        for (int i = 0; i < count; i++) {
            JsonObject in = new JsonObject();
            in.addProperty("itemUuid", "00000000-0000-0000-0000-00000000000" + i);
            in.addProperty("serial", 3 + i * 7);
            in.addProperty("wear", 120 + i * 90);
            in.addProperty("pattern", 100 + i);
            in.addProperty("kills", 12 * i);
            in.addProperty("nametag", "");
            in.addProperty("equipped", equipped && i == 0);
            inst.add(in);
        }
        o.add("instances", inst);
        return o;
    }

    /** «Магазин» — тот же Арсенал на вкладке «Купить» (галерея {@code core.shop}). */
    public static net.minecraft.client.gui.screens.Screen shop() {
        return SkinInventoryScreen.preview(source(1500), SkinInventoryScreen.Filter.SHOP);
    }

    private static JsonObject item(
            String id,
            String name,
            String slot,
            String rarity,
            String gun,
            String model,
            int price,
            boolean owned,
            boolean equipped,
            String how,
            int howN) {
        JsonObject o = new JsonObject();
        o.addProperty("skinId", id);
        o.addProperty(
                "name", UiGallery.longStrings() ? name + " — коллекционное издание сезона «Северный фронт»" : name);
        o.addProperty("slotType", slot);
        o.addProperty("rarity", rarity);
        o.addProperty("weaponTag", gun);
        o.addProperty("modelPath", model);
        o.addProperty("price", price);
        o.addProperty("owned", owned);
        o.addProperty("equipped", equipped);
        o.addProperty("how", how);
        o.addProperty("howN", howN);
        return o;
    }

    private static SkinInventoryScreen.Source source(long coins) {
        JsonObject data = new JsonObject();
        JsonArray items = new JsonArray();
        if (!UiGallery.emptyData()) {
            items.add(item("title_founder", "", "TITLE", "LEGENDARY", "", "", 0, true, true, "founder", 0));
            items.add(item("patch_medic_1", "", "PATCH", "COMMON", "", "", 0, true, true, "medic", 25));
            // стволы — из ганпака TaCZ по умолчанию (раньше «cib:ak74» — такого GunId нет). В галерее без мира
            // индекс TaCZ пуст — плитка рисует значок слота, а не «missing texture»
            items.add(item(
                    "ak47_gold",
                    "AK-47 «Золото»",
                    "WEAPON",
                    "RARE",
                    "tacz:ak47",
                    "display:tacz:ak47_display",
                    2000,
                    true,
                    false,
                    "price",
                    2000));
            items.add(item(
                    "m4_tan",
                    "M4A1 «Пустыня»",
                    "WEAPON",
                    "EPIC",
                    "tacz:m4a1",
                    "display:tacz:m4a1_display",
                    5000,
                    false,
                    false,
                    "price",
                    5000));
            items.add(item(
                    "hk416d_urban",
                    "HK416D «Город»",
                    "WEAPON",
                    "RARE",
                    "tacz:hk416d",
                    "display:tacz:hk416d_display",
                    1200,
                    false,
                    false,
                    "price",
                    1200));
            items.add(item("title_level_5", "", "TITLE", "COMMON", "", "", 0, true, false, "level", 5));
            items.add(item("title_level_10", "", "TITLE", "COMMON", "", "", 0, false, false, "level", 10));
            items.add(item("title_medic", "", "TITLE", "EPIC", "", "", 0, false, false, "medic", 300));
            items.add(item("patch_logi_1", "", "PATCH", "COMMON", "", "", 0, false, false, "logistics", 10_000));
            items.add(item("patch_lead_2", "", "PATCH", "RARE", "", "", 0, false, false, "leader", 25));
            items.add(
                    item("patch_star", "Звезда", "PATCH", "COMMON", "", "patch:star", 500, false, false, "price", 500));
            items.add(item(
                    "event_flag", "Флаг сезона", "PATCH", "EPIC", "", "patch:flag", 0, false, false, "special", 0));
            items.add(item(
                    "quest_shield", "Щит недели", "PATCH", "RARE", "", "patch:shield", 0, false, false, "quest", 0));
            // заработанное по дорожкам: «сейчас N» присылает core — в фикстуре число от id (стабильное), часть получена
            java.util.Set<String> have = new java.util.HashSet<>();
            for (com.google.gson.JsonElement e : items)
                have.add(e.getAsJsonObject().get("skinId").getAsString());
            for (com.pwp.api.cosmetics.CosmeticRules.Earned e : com.pwp.api.cosmetics.CosmeticRules.EARNED) {
                if (!have.add(e.skinId())) continue;
                com.pwp.api.cosmetics.CosmeticRules.How h = com.pwp.api.cosmetics.CosmeticRules.howToGet(e.skinId(), 0);
                boolean counted = e.track().counted();
                long cur = counted ? Math.floorMod(e.skinId().hashCode(), 140) * (long) e.threshold() / 100 : -1;
                boolean owned = counted ? cur >= e.threshold() : e.skinId().equals("title_med_shift");
                JsonObject o = item(e.skinId(), "", e.slot(), e.rarity(), "", "", 0, owned, false, h.kind(), h.n());
                o.addProperty("cur", cur);
                o.addProperty("theme", e.track().theme.id);
                o.addProperty("hidden", e.hidden());
                items.add(o);
            }
            // ножи из кейса: ступень, повторы, номер и износ экземпляра
            items.add(knife("knife_karobsidian", "Керамбит | Обсидиан", "COVERT", 1, true));
            items.add(knife("knife_css", "Классический нож", "CONSUMER", 3, false));
            items.add(knife("knife_m9sapphire", "★ M9 | Сапфир", "EXTRAORDINARY", 1, false));
        }
        data.add("items", items);
        data.addProperty("ok", true);
        data.addProperty("coins", coins);
        data.addProperty("level", 7);
        data.addProperty("revives", 31);
        data.addProperty("supplies", 4200);
        data.addProperty("squadWins", 9);
        return new SkinInventoryScreen.Source() {
            private boolean pending;

            @Override
            public void request() {
                pending = true;
            }

            @Override
            public JsonObject poll() {
                if (!pending) return null;
                pending = false;
                return data;
            }

            @Override
            public void equip(String slot, String role, String skinId) {
                LOG.info("[PWPUI] preview: экипировка {} {} -> «{}» не отправлена", slot, role, skinId);
            }

            @Override
            public void buy(String skinId, BiConsumer<Boolean, String> done) {
                LOG.info("[PWPUI] preview: покупка {} не отправлена", skinId);
            }

            @Override
            public void salvage(String itemUuid, BiConsumer<Boolean, String> done) {
                LOG.info("[PWPUI] preview: распыление {} не отправлено", itemUuid);
            }

            @Override
            public String myName() {
                return "Player_One";
            }
        };
    }
}
