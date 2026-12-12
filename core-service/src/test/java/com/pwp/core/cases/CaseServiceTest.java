package com.pwp.core.cases;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.cosmetics.CaseGrade;
import com.pwp.api.cosmetics.CaseOdds;
import com.pwp.core.model.CaseDefinition;
import com.pwp.core.model.CaseLootEntry;
import com.pwp.core.model.SkinDefinition;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CaseServiceTest {
    static final String ME = "11111111-2222-3333-4444-555555555555";
    static final String REQ = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";

    static CaseDefinition knifeCase(boolean enabled, int price) {
        CaseDefinition cd = new CaseDefinition();
        cd.caseId = "knife_case_1";
        cd.name = "Ножевой";
        cd.enabled = enabled;
        cd.priceCoins = price;
        cd.loot = new ArrayList<>();
        int n = 0;
        for (CaseGrade g : CaseGrade.values()) cd.loot.add(entry("k" + (n++), g.name(), true));
        return cd;
    }

    static CaseLootEntry entry(String id, String rarity, boolean enabled) {
        CaseLootEntry e = new CaseLootEntry();
        e.skinId = id;
        e.weight = 100;
        SkinDefinition sd = new SkinDefinition();
        sd.skinId = id;
        sd.name = id;
        sd.slotType = "KNIFE";
        sd.rarity = rarity;
        sd.modelPath = "melee:pwp:" + id;
        sd.enabled = enabled;
        e.skin = sd;
        return e;
    }

    @Test
    void refusesBeforeSpending() {
        assertEquals("pwp_cosmetics.case.error.not_found", CaseService.refusal(null, List.of()));
        CaseDefinition off = knifeCase(false, 400);
        assertEquals("pwp_cosmetics.case.error.disabled", CaseService.refusal(off, CaseCatalog.entries(off)));
        CaseDefinition free = knifeCase(true, 0);
        assertEquals("pwp_cosmetics.case.error.price", CaseService.refusal(free, CaseCatalog.entries(free)));
        CaseDefinition ok = knifeCase(true, 400);
        assertNull(CaseService.refusal(ok, CaseCatalog.entries(ok)));
        // старая редкость (не ступень кейса) — кейс битый, не открывается
        ok.loot.add(entry("old", "RARE", true));
        assertEquals("pwp_cosmetics.case.error.grade", CaseService.refusal(ok, CaseCatalog.entries(ok)));
    }

    @Test
    void disabledSkinDoesNotDrop() {
        CaseDefinition cd = knifeCase(true, 400);
        cd.loot.get(0).skin.enabled = false;
        assertEquals(CaseGrade.values().length - 1, CaseCatalog.entries(cd).size());
    }

    @Test
    void validatesInput() {
        assertNull(CaseService.badInput(ME, "knife_case_1", REQ));
        assertEquals("bad uuid", CaseService.badInput("x", "knife_case_1", REQ));
        assertEquals("bad caseId", CaseService.badInput(ME, "../etc", REQ));
        assertEquals("bad requestId", CaseService.badInput(ME, "knife_case_1", ""));
        assertEquals("bad requestId", CaseService.badInput(ME, "knife_case_1", "12345"));
    }

    @Test
    void sqlSpendsConditionallyAndLocksSerial() {
        // списание — одним условным UPDATE: баланс не уйдёт в минус даже при гонке
        assertTrue(CaseService.SQL_SPEND.contains("WHERE uuid = ? AND coins >= ?"));
        // номер — атомарно через блокировку строки skin_serials (LAST_INSERT_ID в той же транзакции)
        assertTrue(CaseService.SQL_SERIAL.contains("ON DUPLICATE KEY UPDATE next_serial = LAST_INSERT_ID(next_serial + 1)"));
        assertTrue(CaseService.SQL_SALVAGE_LOCK.endsWith("FOR UPDATE"));
        assertTrue(
                CaseService.SQL_SALVAGE_LOCK.contains("origin_case"),
                "распыляется только выпавшее из кейса — выданное админом Coins не даёт");
        assertTrue(CaseService.SQL_SALVAGE_MARK.contains("salvaged_at IS NULL"), "второе распыление ничего не даёт");
        assertFalse(CaseService.SQL_REFUND_COINS.contains("total_earned"), "распыление — не заработок за матч");
    }

    @Test
    void viewShowsPercentsSortedRareFirst() {
        Map<String, Object> v = CaseService.view(knifeCase(true, 400));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) v.get("items");
        assertEquals("EXTRAORDINARY", items.get(0).get("grade"));
        assertEquals(0.0025, (double) items.get(0).get("chance"), 1e-9);
        assertEquals("CONSUMER", items.get(items.size() - 1).get("grade"));
        double sum = 0;
        for (Map<String, Object> it : items) sum += (double) it.get("chance");
        assertEquals(1.0, sum, 1e-9);
        assertEquals(true, v.get("valid"));
    }

    @Test
    void weaponCaseFromFinishesIsValidAndASink() {
        List<CaseOdds.Entry> e = new ArrayList<>();
        int stars = 0;
        for (com.pwp.api.cosmetics.GunFinish f : com.pwp.api.cosmetics.GunFinish.values()) {
            if (f.event()) continue; // праздничные — не из кейса
            assertTrue(("★ Отделка «" + f.nameRu + "»").length() <= 64);
            e.add(new CaseOdds.Entry(f.skinId(), f.grade, 100));
            if (f.grade == CaseGrade.EXTRAORDINARY) stars++;
        }
        assertNull(CaseOdds.validate(e));
        // каждая анимированная — реже любого ножа ножевого кейса (там ★ делят 0,25 % на двоих)
        double perStar = CaseOdds.gradeChance(e, CaseGrade.EXTRAORDINARY) / stars;
        assertTrue(perStar < 0.0025 / 2, "отделка ★ реже ножа ★");
        assertTrue(CaseOdds.expectedSalvage(e) <= 400 * 0.25);
    }

    @Test
    void builtInKnifeCaseUsesCs2KnivesWithAllGrades() throws Exception {
        JsonObject root = CaseCatalog.load();
        assertNotNull(root, "catalog/knife_cases.json в ресурсах core");
        for (JsonElement ce : root.getAsJsonArray("cases")) {
            JsonObject cs = ce.getAsJsonObject();
            assertTrue(cs.get("price").getAsInt() > 0);
            assertTrue(cs.get("base").getAsString().startsWith("cs2_wt:"));
            List<CaseOdds.Entry> entries = new ArrayList<>();
            Set<CaseGrade> grades = new HashSet<>();
            for (JsonElement ie : cs.getAsJsonArray("items")) {
                JsonObject it = ie.getAsJsonObject();
                CaseGrade g = CaseGrade.of(it.get("grade").getAsString());
                assertNotNull(g, it.toString());
                grades.add(g);
                entries.add(new CaseOdds.Entry(it.get("skinId").getAsString(), g, it.get("weight").getAsInt()));
                assertTrue(it.get("display").getAsString().startsWith("cs2_wt:"), "вид — из пака ножей CS2");
                assertTrue(it.get("name").getAsString().length() <= 64);
            }
            assertNull(CaseOdds.validate(entries));
            assertEquals(CaseGrade.values().length, grades.size(), "в кейсе есть все ступени — шансы как в таблице");
            assertTrue(CaseOdds.expectedSalvage(entries) <= cs.get("price").getAsInt() * 0.25);
        }
    }
}
