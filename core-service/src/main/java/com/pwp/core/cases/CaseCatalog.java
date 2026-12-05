package com.pwp.core.cases;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.cosmetics.CaseGrade;
import com.pwp.api.cosmetics.CaseOdds;
import com.pwp.api.cosmetics.GunFinish;
import com.pwp.core.model.CaseDefinition;
import com.pwp.core.model.CaseLootEntry;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Встроенный каталог кейсов: {@code catalog/knife_cases.json} — ножевой кейс из пака ножей CS2 (скин = display ножа),
 * оружейный — из {@link GunFinish}. При старте core добавляет недостающее ({@code INSERT IGNORE}) — правки админа не
 * перетирает, на чистой БД кейсы появляются без SQL руками.
 */
public final class CaseCatalog {
    private static final Logger LOG = LoggerFactory.getLogger(CaseCatalog.class);
    static final String RESOURCE = "/catalog/knife_cases.json";
    static final String KNIFE_SLOT = "KNIFE";
    static final String MELEE_PREFIX = "melee:";

    private CaseCatalog() {}

    /** Записать встроенный каталог в БД (то, чего ещё нет). Ошибки не роняют старт core. */
    public static void seed(Connection c) {
        JsonObject root = load();
        if (root == null) return;
        int items = 0;
        try {
            for (JsonElement ce : root.getAsJsonArray("cases")) {
                JsonObject cs = ce.getAsJsonObject();
                String caseId = cs.get("caseId").getAsString();
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT IGNORE INTO case_definitions (case_id, name, description, price_coins, enabled) "
                                + "VALUES (?, ?, ?, ?, TRUE)")) {
                    ps.setString(1, caseId);
                    ps.setString(2, clip(cs.get("name").getAsString(), 64));
                    ps.setString(3, cs.has("description") ? cs.get("description").getAsString() : "");
                    ps.setInt(4, cs.get("price").getAsInt());
                    ps.executeUpdate();
                }
                String base = cs.get("base").getAsString();
                JsonArray arr = cs.getAsJsonArray("items");
                for (JsonElement ie : arr) {
                    JsonObject it = ie.getAsJsonObject();
                    String skinId = it.get("skinId").getAsString();
                    try (PreparedStatement ps = c.prepareStatement(
                            "INSERT IGNORE INTO skin_definitions (skin_id, name, description, slot_type, weapon_tag, "
                                    + "rarity, model_path, price, enabled) VALUES (?, ?, '', ?, ?, ?, ?, 0, TRUE)")) {
                        ps.setString(1, skinId);
                        ps.setString(2, clip(it.get("name").getAsString(), 64));
                        ps.setString(3, KNIFE_SLOT);
                        ps.setString(4, base);
                        ps.setString(5, it.get("grade").getAsString());
                        ps.setString(6, MELEE_PREFIX + it.get("display").getAsString());
                        ps.executeUpdate();
                    }
                    try (PreparedStatement ps = c.prepareStatement(
                            "INSERT IGNORE INTO case_loot (case_id, skin_id, weight) VALUES (?, ?, ?)")) {
                        ps.setString(1, caseId);
                        ps.setString(2, skinId);
                        ps.setInt(3, it.has("weight") ? it.get("weight").getAsInt() : 100);
                        ps.executeUpdate();
                    }
                    items++;
                }
            }
            items += seedWeaponCase(c);
            // первый вариант ножевого кейса (свои воксельные ножи, 30.11) заменён ножами CS2 — старый скрываем, не удаляя
            try (PreparedStatement ps =
                    c.prepareStatement("UPDATE case_definitions SET enabled = FALSE WHERE case_id = ?")) {
                ps.setString(1, LEGACY_KNIFE_CASE);
                ps.executeUpdate();
                ps.setString(1, LEGACY_WEAPON_CASE);
                ps.executeUpdate();
            }
            LOG.info("Каталог кейсов: проверено {} предметов", items);
        } catch (Exception e) {
            LOG.warn("Каталог кейсов не записан: {}", e.getMessage(), e);
        }
    }

    /** Встроенный оружейный кейс: только отделки стволов ({@link GunFinish}) по ступеням, ★ — анимированные. */
    static final String WEAPON_CASE = "weapon_case_finish";
    static final String LEGACY_WEAPON_CASE = "weapon_case_1";
    static final String LEGACY_KNIFE_CASE = "knife_case_1";

    static int seedWeaponCase(Connection c) throws java.sql.SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT IGNORE INTO case_definitions (case_id, name, description, price_coins, enabled) "
                        + "VALUES (?, ?, ?, ?, TRUE)")) {
            ps.setString(1, WEAPON_CASE);
            ps.setString(2, "Оружейный кейс «Отделки»");
            ps.setString(3, "Одна отделка — на все твои стволы. ★ — анимированные, реже любого ножа. Шансы — на экране кейса.");
            ps.setInt(4, 400);
            ps.executeUpdate();
        }
        int n = 0;
        for (GunFinish f : GunFinish.values()) {
            if (f.event()) continue; // праздничные — не из кейса (HolidayDefaults)
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT IGNORE INTO skin_definitions (skin_id, name, description, slot_type, weapon_tag, rarity, "
                            + "model_path, price, enabled) VALUES (?, ?, '', ?, 'any', ?, ?, 0, TRUE)")) {
                ps.setString(1, f.skinId());
                ps.setString(2, (f.animated ? "★ " : "") + "Отделка «" + f.nameRu + "»");
                ps.setString(3, GunFinish.SLOT);
                ps.setString(4, f.grade.name());
                ps.setString(5, f.modelPath());
                ps.executeUpdate();
            }
            loot(c, WEAPON_CASE, f.skinId());
            n++;
        }
        return n;
    }

    private static void loot(Connection c, String caseId, String skinId) throws java.sql.SQLException {
        try (PreparedStatement ps =
                c.prepareStatement("INSERT IGNORE INTO case_loot (case_id, skin_id, weight) VALUES (?, ?, 100)")) {
            ps.setString(1, caseId);
            ps.setString(2, skinId);
            ps.executeUpdate();
        }
    }

    static JsonObject load() {
        try (InputStream in = CaseCatalog.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                LOG.warn("Нет {} в ресурсах core — кейсов по умолчанию не будет", RESOURCE);
                return null;
            }
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception e) {
            LOG.warn("Битый {}: {}", RESOURCE, e.getMessage(), e);
            return null;
        }
    }

    /** Содержимое кейса для {@link CaseOdds}: ступень — из {@code skin_definitions.rarity}; предмет без ступени не выпадает. */
    public static List<CaseOdds.Entry> entries(CaseDefinition cd) {
        List<CaseOdds.Entry> out = new ArrayList<>();
        if (cd == null || cd.loot == null) return out;
        for (CaseLootEntry e : cd.loot) {
            if (e == null || e.skin == null || !e.skin.enabled) continue;
            out.add(new CaseOdds.Entry(e.skinId, CaseGrade.of(e.skin.rarity), e.weight));
        }
        return out;
    }

    private static String clip(String s, int max) {
        return s == null ? "" : s.length() <= max ? s : s.substring(0, max);
    }
}
