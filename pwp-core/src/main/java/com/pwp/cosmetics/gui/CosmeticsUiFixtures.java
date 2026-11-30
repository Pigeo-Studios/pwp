package com.pwp.cosmetics.gui;

import com.google.gson.JsonArray;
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
        UiGallery.register("cosmetics.admin", CosmeticAdminScreen::preview);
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
            public String myName() {
                return "Player_One";
            }
        };
    }
}
