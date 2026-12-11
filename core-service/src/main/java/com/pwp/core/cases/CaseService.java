package com.pwp.core.cases;

import com.pwp.api.cosmetics.CaseGrade;
import com.pwp.api.cosmetics.CaseOdds;
import com.pwp.api.cosmetics.ItemTraits;
import com.pwp.core.db.DatabaseManager;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.model.CaseDefinition;
import com.pwp.core.model.CaseLootEntry;
import com.pwp.core.model.SkinDefinition;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.DoubleSupplier;
import java.util.regex.Pattern;

/**
 * Открытие кейса и распыление — только здесь, на сервере core. Клиент (через игровой сервер) присылает лишь «открыть
 * кейс X» и номер запроса; выпадение считает {@link CaseOdds} от {@link SecureRandom}.
 *
 * <p>Открытие — одна транзакция: условное списание ({@code coins >= цена}) → выбор → номер экземпляра
 * ({@code skin_serials}, блокировка строки) → экземпляр в {@code player_cosmetics} → запись {@code case_openings}
 * ({@code request_id} UNIQUE) → журнал. Любая ошибка — откат целиком: Coins не пропадают, двойного дропа нет.
 * Повтор того же {@code requestId} (двойной клик, ретрай HTTP) возвращает уже выпавшее, без второго списания.
 */
public final class CaseService {
    private static final Pattern UUID_RE =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final Pattern ID_RE = Pattern.compile("[a-z0-9_]{3,64}");
    private static final SecureRandom RNG = new SecureRandom();

    public static final String SOURCE = "CASE";

    static final String SQL_SPEND = "UPDATE player_currency SET coins = coins - ?, total_spent = total_spent + ? "
            + "WHERE uuid = ? AND coins >= ?";
    static final String SQL_SERIAL = "INSERT INTO skin_serials (skin_id, next_serial) VALUES (?, LAST_INSERT_ID(1)) "
            + "ON DUPLICATE KEY UPDATE next_serial = LAST_INSERT_ID(next_serial + 1)";
    static final String SQL_GRANT = "INSERT INTO player_cosmetics (item_uuid, player_uuid, skin_id, slot_type, rarity, "
            + "source, serial, wear, pattern, origin_case) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
    static final String SQL_OPENING = "INSERT INTO case_openings (request_id, uuid, case_id, price, skin_id, grade, "
            + "item_uuid, roll) VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
    static final String SQL_SALVAGE_LOCK = "SELECT skin_id, rarity, deletable, salvaged_at, origin_case FROM player_cosmetics "
            + "WHERE item_uuid = ? AND player_uuid = ? FOR UPDATE";
    static final String SQL_SALVAGE_MARK =
            "UPDATE player_cosmetics SET salvaged_at = NOW() WHERE item_uuid = ? AND salvaged_at IS NULL";
    static final String SQL_REFUND_COINS = "INSERT INTO player_currency (uuid, coins) VALUES (?, ?) "
            + "ON DUPLICATE KEY UPDATE coins = coins + VALUES(coins)";

    private CaseService() {}

    /** Отказ с ключом lang (игровой сервер покажет причину игроку). */
    public static final class Refusal extends Exception {
        public final String key;

        public Refusal(String key) {
            super(key, null, false, false);
            this.key = key;
        }
    }

    /** Итог открытия: что выпало (для ленты) и баланс. {@code repeat} — повтор запроса, ничего не списано. */
    public record Opened(
            String requestId,
            String caseId,
            String skinId,
            String name,
            String slotType,
            String grade,
            String modelPath,
            String itemUuid,
            int serial,
            int wear,
            int pattern,
            long balance,
            boolean repeat) {}

    /** Итог распыления. */
    public record Salvaged(String itemUuid, String skinId, String grade, int coins, long balance) {}

    /** Почему кейс нельзя открыть (без БД, проверяется до списания); null — можно. */
    public static String refusal(CaseDefinition cd, List<CaseOdds.Entry> entries) {
        if (cd == null) return "pwp_cosmetics.case.error.not_found";
        if (!cd.enabled) return "pwp_cosmetics.case.error.disabled";
        if (cd.priceCoins <= 0) return "pwp_cosmetics.case.error.price";
        String bad = CaseOdds.validate(entries);
        if (bad != null) return bad;
        return null;
    }

    /** Проверка входа: uuid игрока, id кейса, номер запроса (UUID). */
    public static String badInput(String uuid, String caseId, String requestId) {
        if (uuid == null || !UUID_RE.matcher(uuid).matches()) return "bad uuid";
        if (caseId == null || !ID_RE.matcher(caseId).matches()) return "bad caseId";
        if (requestId == null || !UUID_RE.matcher(requestId).matches()) return "bad requestId";
        return null;
    }

    public static Opened open(String uuid, String caseId, String requestId) throws SQLException, Refusal {
        return open(uuid, caseId, requestId, RNG::nextDouble);
    }

    static Opened open(String uuid, String caseId, String requestId, DoubleSupplier rng) throws SQLException, Refusal {
        PlayerRepository.ensurePlayerExists(uuid);
        try (Connection c = DatabaseManager.getConnection()) {
            Opened prev = findOpening(c, uuid, requestId);
            if (prev != null) return prev;
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                CaseDefinition cd = loadCase(c, caseId);
                List<CaseOdds.Entry> entries = CaseCatalog.entries(cd);
                String why = refusal(cd, entries);
                if (why != null) throw new Refusal(why);
                int price = cd.priceCoins;
                try (PreparedStatement ps = c.prepareStatement(SQL_SPEND)) {
                    ps.setInt(1, price);
                    ps.setInt(2, price);
                    ps.setString(3, uuid);
                    ps.setInt(4, price);
                    if (ps.executeUpdate() != 1) throw new Refusal("pwp_cosmetics.case.error.coins");
                }
                double roll = rng.getAsDouble();
                CaseOdds.Entry won = CaseOdds.pick(entries, roll);
                if (won == null) throw new Refusal("pwp_cosmetics.case.error.empty");
                SkinDefinition skin = skinOf(cd, won.skinId());
                int serial = nextSerial(c, won.skinId());
                int wear = ItemTraits.rollWear(rng.getAsDouble());
                int pattern = ItemTraits.rollPattern(rng.getAsDouble());
                String itemUuid = UUID.randomUUID().toString();
                try (PreparedStatement ps = c.prepareStatement(SQL_GRANT)) {
                    ps.setString(1, itemUuid);
                    ps.setString(2, uuid);
                    ps.setString(3, won.skinId());
                    ps.setString(4, skin.slotType);
                    ps.setString(5, won.grade().name());
                    ps.setString(6, SOURCE);
                    ps.setInt(7, serial);
                    ps.setInt(8, wear);
                    ps.setInt(9, pattern);
                    ps.setString(10, caseId);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement(SQL_OPENING)) {
                    ps.setString(1, requestId);
                    ps.setString(2, uuid);
                    ps.setString(3, caseId);
                    ps.setInt(4, price);
                    ps.setString(5, won.skinId());
                    ps.setString(6, won.grade().name());
                    ps.setString(7, itemUuid);
                    ps.setDouble(8, roll);
                    ps.executeUpdate();
                }
                log(c, uuid, "CASE_OPEN", -price, "{\"case_id\":\"" + caseId + "\",\"skin_id\":\"" + won.skinId()
                        + "\",\"grade\":\"" + won.grade().name() + "\",\"serial\":" + serial + "}");
                long balance = balance(c, uuid);
                c.commit();
                return new Opened(requestId, caseId, won.skinId(), skin.name, skin.slotType, won.grade().name(),
                        skin.modelPath == null ? "" : skin.modelPath, itemUuid, serial, wear, pattern, balance, false);
            } catch (SQLIntegrityConstraintViolationException dup) {
                // параллельный запрос с тем же requestId успел первым: наш откат, отдаём его результат
                c.rollback();
                Opened won = findOpening(c, uuid, requestId);
                if (won != null) return won;
                throw dup;
            } catch (Refusal | SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
        }
    }

    /** Распылить свой экземпляр предмета кейса: снять, пометить {@code salvaged_at}, вернуть Coins по ступени. */
    public static Salvaged salvage(String uuid, String itemUuid) throws SQLException, Refusal {
        if (uuid == null || !UUID_RE.matcher(uuid).matches() || itemUuid == null || !UUID_RE.matcher(itemUuid).matches())
            throw new Refusal("pwp_cosmetics.salvage.error.not_owned");
        try (Connection c = DatabaseManager.getConnection()) {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                String skinId;
                CaseGrade grade;
                try (PreparedStatement ps = c.prepareStatement(SQL_SALVAGE_LOCK)) {
                    ps.setString(1, itemUuid);
                    ps.setString(2, uuid);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new Refusal("pwp_cosmetics.salvage.error.not_owned");
                        if (rs.getTimestamp("salvaged_at") != null) throw new Refusal("pwp_cosmetics.salvage.error.done");
                        if (!rs.getBoolean("deletable")) throw new Refusal("pwp_cosmetics.salvage.error.locked");
                        skinId = rs.getString("skin_id");
                        grade = CaseGrade.of(rs.getString("rarity"));
                        // Coins возвращаются только за выпавшее из кейса: выданное админом, купленное и полученное на
                        // событии несёт ту же ступень, но за него не платили — иначе «выдал → распылил» печатает Coins
                        if (rs.getString("origin_case") == null) grade = null;
                    }
                }
                if (grade == null) throw new Refusal("pwp_cosmetics.salvage.error.not_case");
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM player_equipment WHERE item_uuid = ?")) {
                    ps.setString(1, itemUuid);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement(SQL_SALVAGE_MARK)) {
                    ps.setString(1, itemUuid);
                    if (ps.executeUpdate() != 1) throw new Refusal("pwp_cosmetics.salvage.error.done");
                }
                try (PreparedStatement ps = c.prepareStatement(SQL_REFUND_COINS)) {
                    ps.setString(1, uuid);
                    ps.setInt(2, grade.salvage);
                    ps.executeUpdate();
                }
                log(c, uuid, "ITEM_SALVAGE", grade.salvage,
                        "{\"item_uuid\":\"" + itemUuid + "\",\"skin_id\":\"" + skinId + "\",\"grade\":\"" + grade.name() + "\"}");
                long balance = balance(c, uuid);
                c.commit();
                return new Salvaged(itemUuid, skinId, grade.name(), grade.salvage, balance);
            } catch (Refusal | SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
        }
    }

    /** Кейс с содержимым (тем же соединением — внутри транзакции открытия). */
    static CaseDefinition loadCase(Connection c, String caseId) throws SQLException {
        CaseDefinition cd = null;
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM case_definitions WHERE case_id = ?")) {
            ps.setString(1, caseId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    cd = new CaseDefinition();
                    cd.caseId = rs.getString("case_id");
                    cd.name = rs.getString("name");
                    cd.description = rs.getString("description");
                    cd.priceCoins = rs.getInt("price_coins");
                    cd.iconPath = rs.getString("icon_path");
                    cd.enabled = rs.getBoolean("enabled");
                }
            }
        }
        if (cd == null) return null;
        cd.loot = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT cl.skin_id, cl.weight, sd.name, sd.slot_type, sd.weapon_tag, sd.rarity, sd.model_path, sd.enabled "
                        + "FROM case_loot cl JOIN skin_definitions sd ON cl.skin_id = sd.skin_id WHERE cl.case_id = ? "
                        + "ORDER BY cl.skin_id")) {
            ps.setString(1, caseId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    CaseLootEntry e = new CaseLootEntry();
                    e.caseId = caseId;
                    e.skinId = rs.getString("skin_id");
                    e.weight = rs.getInt("weight");
                    SkinDefinition sd = new SkinDefinition();
                    sd.skinId = e.skinId;
                    sd.name = rs.getString("name");
                    sd.slotType = rs.getString("slot_type");
                    sd.weaponTag = rs.getString("weapon_tag");
                    sd.rarity = rs.getString("rarity");
                    sd.modelPath = rs.getString("model_path");
                    sd.enabled = rs.getBoolean("enabled");
                    e.skin = sd;
                    cd.loot.add(e);
                }
            }
        }
        return cd;
    }

    private static SkinDefinition skinOf(CaseDefinition cd, String skinId) {
        for (CaseLootEntry e : cd.loot) if (e.skinId.equals(skinId)) return e.skin;
        throw new IllegalStateException("skin " + skinId + " not in case " + cd.caseId);
    }

    private static int nextSerial(Connection c, String skinId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(SQL_SERIAL)) {
            ps.setString(1, skinId);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT LAST_INSERT_ID()");
                ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    /** Прошлое открытие с этим номером запроса (того же игрока) или null. */
    static Opened findOpening(Connection c, String uuid, String requestId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT o.uuid, o.case_id, o.skin_id, o.grade, o.item_uuid, pc.serial, pc.wear, pc.pattern, "
                        + "sd.name, sd.slot_type, sd.model_path FROM case_openings o "
                        + "LEFT JOIN player_cosmetics pc ON pc.item_uuid = o.item_uuid "
                        + "LEFT JOIN skin_definitions sd ON sd.skin_id = o.skin_id WHERE o.request_id = ?")) {
            ps.setString(1, requestId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                if (!uuid.equals(rs.getString("uuid"))) return null; // чужой номер — как новый запрос не годится
                return new Opened(requestId, rs.getString("case_id"), rs.getString("skin_id"), str(rs, "name"),
                        str(rs, "slot_type"), rs.getString("grade"), str(rs, "model_path"), rs.getString("item_uuid"),
                        rs.getInt("serial"), rs.getInt("wear"), rs.getInt("pattern"), balance(c, uuid), true);
            }
        }
    }

    private static long balance(Connection c, String uuid) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT coins FROM player_currency WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    private static void log(Connection c, String uuid, String type, long amount, String details) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO operation_logs (uuid, operation_type, amount, details) VALUES (?, ?, ?, ?)")) {
            ps.setString(1, uuid);
            ps.setString(2, type);
            ps.setLong(3, amount);
            ps.setString(4, details);
            ps.executeUpdate();
        }
    }

    private static String str(ResultSet rs, String col) throws SQLException {
        String v = rs.getString(col);
        return v == null ? "" : v;
    }

    /** Предмет из админ-формы: скин из каталога, ступень, вес внутри ступени. */
    public record AdminItem(String skinId, String grade, int weight) {}

    /** Слоты, которые можно класть в кейс (то, что держат в руках). */
    static final java.util.Set<String> CASE_SLOTS = java.util.Set.of("KNIFE", "WEAPON", "FINISH");

    /**
     * Сохранить кейс из админ-формы одной транзакцией: кейс (upsert), содержимое (замена), ступени предметов в каталоге
     * ({@code skin_definitions.rarity}). Проверка — {@code CaseAdminRules} + все скины существуют и годятся для кейса.
     */
    public static void adminSave(String caseId, String name, String description, int price, boolean enabled,
            List<AdminItem> items) throws SQLException, Refusal {
        List<CaseOdds.Entry> entries = new ArrayList<>();
        for (AdminItem it : items) entries.add(new CaseOdds.Entry(it.skinId(), CaseGrade.of(it.grade()), it.weight()));
        String bad = com.pwp.api.cosmetics.CaseAdminRules.validate(caseId, name, price, entries);
        if (bad != null) throw new Refusal(bad);
        try (Connection c = DatabaseManager.getConnection()) {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                for (AdminItem it : items) {
                    try (PreparedStatement ps = c.prepareStatement(
                            "SELECT slot_type FROM skin_definitions WHERE skin_id = ? FOR UPDATE")) {
                        ps.setString(1, it.skinId());
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next() || !CASE_SLOTS.contains(rs.getString(1)))
                                throw new Refusal("pwp_cosmetics.case.error.item");
                        }
                    }
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO case_definitions (case_id, name, description, price_coins, enabled) VALUES (?, ?, ?, ?, ?) "
                                + "ON DUPLICATE KEY UPDATE name = VALUES(name), description = VALUES(description), "
                                + "price_coins = VALUES(price_coins), enabled = VALUES(enabled)")) {
                    ps.setString(1, caseId);
                    ps.setString(2, name.strip());
                    ps.setString(3, description == null ? "" : description.strip());
                    ps.setInt(4, price);
                    ps.setBoolean(5, enabled);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM case_loot WHERE case_id = ?")) {
                    ps.setString(1, caseId);
                    ps.executeUpdate();
                }
                try (PreparedStatement ins = c.prepareStatement(
                                "INSERT INTO case_loot (case_id, skin_id, weight) VALUES (?, ?, ?)");
                        PreparedStatement grade = c.prepareStatement(
                                "UPDATE skin_definitions SET rarity = ? WHERE skin_id = ?")) {
                    for (AdminItem it : items) {
                        ins.setString(1, caseId);
                        ins.setString(2, it.skinId());
                        ins.setInt(3, it.weight());
                        ins.addBatch();
                        grade.setString(1, CaseGrade.of(it.grade()).name());
                        grade.setString(2, it.skinId());
                        grade.addBatch();
                    }
                    ins.executeBatch();
                    grade.executeBatch();
                }
                c.commit();
            } catch (Refusal | SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
        }
    }

    /** Кандидаты для кейса в админ-форме: ножи и скины стволов каталога (с текущей ступенью, если есть). */
    public static List<Map<String, Object>> candidates() throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT skin_id, name, slot_type, rarity, model_path FROM skin_definitions "
                                + "WHERE enabled = TRUE AND slot_type IN ('KNIFE', 'WEAPON', 'FINISH') ORDER BY slot_type, skin_id");
                ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("skinId", rs.getString(1));
                o.put("name", str(rs, "name"));
                o.put("slotType", rs.getString(3));
                CaseGrade g = CaseGrade.of(rs.getString(4));
                o.put("grade", g == null ? "" : g.name());
                o.put("modelPath", str(rs, "model_path"));
                out.add(o);
            }
        }
        return out;
    }

    /** Кейс для экрана: предметы с процентами (та же формула, что у выпадения). */
    public static Map<String, Object> view(CaseDefinition cd) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("caseId", cd.caseId);
        o.put("name", cd.name);
        o.put("description", cd.description == null ? "" : cd.description);
        o.put("price", cd.priceCoins);
        o.put("enabled", cd.enabled);
        List<CaseOdds.Entry> entries = CaseCatalog.entries(cd);
        List<Map<String, Object>> items = new ArrayList<>();
        for (CaseOdds.Chance ch : CaseOdds.chances(entries)) {
            SkinDefinition sd = skinOf(cd, ch.entry().skinId());
            Map<String, Object> it = new LinkedHashMap<>();
            it.put("skinId", sd.skinId);
            it.put("name", sd.name);
            it.put("slotType", sd.slotType);
            it.put("grade", ch.entry().grade().name());
            it.put("modelPath", sd.modelPath == null ? "" : sd.modelPath);
            it.put("weight", ch.entry().weight());
            it.put("chance", ch.p());
            items.add(it);
        }
        items.sort((a, b) -> Integer.compare(
                CaseGrade.valueOf((String) b.get("grade")).ordinal(), CaseGrade.valueOf((String) a.get("grade")).ordinal()));
        o.put("items", items);
        o.put("expectedSalvage", CaseOdds.expectedSalvage(entries));
        o.put("valid", refusal(cd, entries) == null);
        return o;
    }
}
