package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.pwp.api.cosmetics.CosmeticRules;
import com.pwp.api.progress.FounderAward;
import com.pwp.core.model.CosmeticItem;
import com.pwp.core.model.SkinDefinition;
import com.pwp.core.progress.CosmeticAwards;
import com.pwp.core.progress.CosmeticAwards.ArsenalItem;
import io.javalin.http.BadRequestResponse;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Этап 8 без БД: разбор админ-формы, цель выдачи, сборка сетки Арсенала. */
class CosmeticAdminControllerTest {

    @Test
    void parseItemNormalizesCase() {
        CosmeticRules.Item it = CosmeticAdminController.parseItem(JsonParser.parseString(
                        "{\"skinId\":\"ak74_tiger\",\"name\":\" Тигр \",\"slotType\":\"weapon\",\"rarity\":\"rare\","
                                + "\"weaponTag\":\"cib:ak74\",\"modelPath\":\"display:pwp:ak74_tiger\",\"priceCoins\":2000}")
                .getAsJsonObject());
        assertEquals("WEAPON", it.slot());
        assertEquals("RARE", it.rarity());
        assertEquals("Тигр", it.name());
        assertNull(CosmeticRules.validate(it));
        assertThrows(BadRequestResponse.class, () -> CosmeticAdminController.parseItem(
                JsonParser.parseString("{\"priceCoins\":\"много\"}").getAsJsonObject()));
        assertThrows(BadRequestResponse.class, () -> CosmeticAdminController.body("x".repeat(9000)));
    }

    @Test
    void uuidTargetsAreDashed() throws Exception {
        assertEquals(
                "0f8fad5b-d9cb-469f-a165-70867728950e",
                CosmeticAdminController.resolve("0F8FAD5BD9CB469FA16570867728950E"));
        assertNull(CosmeticAdminController.resolve("<script>"));
    }

    private static SkinDefinition def(String id, String slot, String rarity, int price) {
        SkinDefinition d = new SkinDefinition();
        d.skinId = id;
        d.name = id.toUpperCase();
        d.slotType = slot;
        d.rarity = rarity;
        d.weaponTag = slot.equals("WEAPON") ? "cib:ak74" : "any";
        d.modelPath = slot.equals("WEAPON") ? "display:pwp:ak74_tiger" : "";
        d.price = price;
        return d;
    }

    private static CosmeticItem mine(String id, String slot, boolean equipped) {
        CosmeticItem c = new CosmeticItem();
        c.skinId = id;
        c.slotType = slot;
        c.rarity = "COMMON";
        c.equipped = equipped;
        return c;
    }

    @Test
    void arsenalListsEarnedCatalogAndOwnedInOrder() {
        List<ArsenalItem> items = CosmeticAwards.arsenal(
                List.of(
                        def("ak74_tiger", "WEAPON", "RARE", 2000),
                        def("knife_gold", "KNIFE", "RARE", 0), // старый скин-предмет — не показываем
                        def("title_level_5", "TITLE", "COMMON", 0), // каталог не перебивает заработанное
                        def("event_star", "PATCH", "EPIC", 0)),
                Map.of("ak74_tiger", 2000, "title_level_5", 500),
                List.of(mine(FounderAward.ITEM_ID, "TITLE", true), mine("ak74_tiger", "WEAPON", false)));
        assertEquals(FounderAward.ITEM_ID, items.get(0).skinId, "надетое — первым");
        assertTrue(items.get(0).equipped);
        assertEquals("founder", items.get(0).how);
        assertEquals("ak74_tiger", items.get(1).skinId, "своё — вторым");
        assertEquals("price", items.get(1).how);
        assertEquals(2000, items.get(1).price);
        assertTrue(items.stream().noneMatch(i -> i.skinId.equals("knife_gold")));
        ArsenalItem lvl = items.stream().filter(i -> i.skinId.equals("title_level_5")).findFirst().orElseThrow();
        assertEquals("level", lvl.how);
        assertEquals(5, lvl.howN);
        assertEquals(0, lvl.price, "заработанное не продаётся");
        assertFalse(lvl.owned);
        ArsenalItem ev = items.stream().filter(i -> i.skinId.equals("event_star")).findFirst().orElseThrow();
        assertEquals("special", ev.how);
        assertEquals(CosmeticRules.EARNED.size() + 1 + 2, items.size());
    }

    private static CosmeticItem copy(String id, String grade, int serial, boolean equipped) {
        CosmeticItem c = mine(id, "KNIFE", equipped);
        c.rarity = grade;
        c.itemUuid = "item-" + serial;
        c.serial = serial;
        c.wear = 123;
        c.pattern = 7;
        return c;
    }

    @Test
    void caseKnivesShowCopiesWithSerialsAndGrade() {
        List<ArsenalItem> items = CosmeticAwards.arsenal(
                List.of(def("bayonet_lava", "KNIFE", "COVERT", 0), def("claw_gold", "KNIFE", "EXTRAORDINARY", 0)),
                Map.of(),
                List.of(copy("bayonet_lava", "COVERT", 9, false), copy("bayonet_lava", "COVERT", 3, true)));
        ArsenalItem lava = items.stream().filter(i -> i.skinId.equals("bayonet_lava")).findFirst().orElseThrow();
        assertEquals("COVERT", lava.grade);
        assertEquals(2, lava.count);
        assertEquals(3, lava.instances.get(0).serial(), "по номеру");
        assertTrue(lava.instances.get(0).equipped());
        assertTrue(lava.equipped);
        assertTrue(items.stream().noneMatch(i -> i.skinId.equals("claw_gold")), "чужой нож кейса — не в Арсенале");
    }
}
