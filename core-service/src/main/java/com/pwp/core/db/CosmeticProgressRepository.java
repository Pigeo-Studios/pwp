package com.pwp.core.db;

import com.pwp.api.cosmetics.CosmeticRules;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Косметика этапа 8 беты в БД: счётчики мастерства ({@code player_mastery}), выдача «один раз» в
 * {@code player_cosmetics}, участники беты (у кого есть «Основатель»), каталог от админа ({@code skin_definitions} +
 * цена в {@code shop_items}). Правила — {@link CosmeticRules}.
 */
public final class CosmeticProgressRepository {
    private CosmeticProgressRepository() {}

    public static CosmeticRules.Mastery mastery(String uuid) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT revives, supplies, squad_wins FROM player_mastery WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return new CosmeticRules.Mastery(rs.getInt(1), rs.getInt(2), rs.getInt(3));
            }
        }
        return CosmeticRules.Mastery.ZERO;
    }

    /** Разных дней, в которые у игрока записан матч (дорожка «Стаж»). */
    public static int playDays(String uuid) throws SQLException {
        String sql = "SELECT COUNT(DISTINCT DATE(mh.ended_at)) FROM match_players mp JOIN match_history mh ON mh."
                + MatchHistorySchema.id() + " = mp.match_id WHERE mp.uuid = ?";
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    /** Прибавить вклад матча (атомарно, без чтения). */
    public static void addMastery(String uuid, CosmeticRules.MatchLine l, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO player_mastery (uuid, revives, supplies, squad_wins, updated_at) VALUES (?, ?, ?, ?, ?) "
                                + "ON DUPLICATE KEY UPDATE revives = revives + VALUES(revives), "
                                + "supplies = supplies + VALUES(supplies), squad_wins = squad_wins + VALUES(squad_wins), "
                                + "updated_at = VALUES(updated_at)")) {
            ps.setString(1, uuid);
            ps.setInt(2, l.revives());
            ps.setInt(3, l.supplies());
            ps.setInt(4, l.squadWin() ? 1 : 0);
            ps.setLong(5, now);
            ps.executeUpdate();
        }
    }

    /** skinId всего, что есть у игрока. */
    public static Set<String> ownedIds(String uuid) throws SQLException {
        Set<String> out = new HashSet<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT skin_id FROM player_cosmetics WHERE player_uuid = ? AND salvaged_at IS NULL")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(rs.getString(1));
            }
        }
        return out;
    }

    /**
     * Выдать, если ещё нет (одна запись на skinId). {@code locked} — не передаётся и не удаляется (заработанное, бета).
     * true — выдано сейчас.
     */
    public static boolean grantOnce(String uuid, String skinId, String slot, String rarity, String source, boolean locked)
            throws SQLException {
        PlayerRepository.ensurePlayerExists(uuid);
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO player_cosmetics (item_uuid, player_uuid, skin_id, slot_type, rarity, source, "
                                + "tradeable, deletable) SELECT ?, ?, ?, ?, ?, ?, ?, ? FROM DUAL WHERE NOT EXISTS "
                                + "(SELECT 1 FROM player_cosmetics WHERE player_uuid = ? AND skin_id = ?)")) {
            ps.setString(1, UUID.randomUUID().toString());
            ps.setString(2, uuid);
            ps.setString(3, skinId);
            ps.setString(4, slot);
            ps.setString(5, rarity);
            ps.setString(6, source);
            ps.setBoolean(7, !locked);
            ps.setBoolean(8, !locked);
            ps.setString(9, uuid);
            ps.setString(10, skinId);
            return ps.executeUpdate() > 0;
        }
    }

    /** Участники беты — у кого есть «Основатель» (запись этапа 6, {@code FounderAward}). */
    public static List<String> betaParticipants() throws SQLException {
        List<String> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT DISTINCT player_uuid FROM player_cosmetics WHERE skin_id = ?")) {
            ps.setString(1, com.pwp.api.progress.FounderAward.ITEM_ID);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(rs.getString(1));
            }
        }
        return out;
    }

    /** Цены в Coins включённых товаров магазина: skinId → цена. */
    public static Map<String, Integer> prices() throws SQLException {
        Map<String, Integer> out = new HashMap<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT skin_id, price_coins FROM shop_items WHERE enabled = TRUE AND price_coins > 0")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.put(rs.getString(1), rs.getInt(2));
            }
        }
        return out;
    }

    /** Надетое игроком: slot_type → skin_id (роль ALL; скины стволов — по роли = GunId, их тут нет). */
    public static Map<String, String> equippedAll(String uuid) throws SQLException {
        Map<String, String> out = new HashMap<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT e.slot_type, c.skin_id FROM player_equipment e "
                                + "JOIN player_cosmetics c ON c.item_uuid = e.item_uuid WHERE e.uuid = ? AND e.role = 'ALL'")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.put(rs.getString(1), rs.getString(2));
            }
        }
        return out;
    }

    /**
     * Сохранить предмет каталога одной транзакцией: определение ({@code skin_definitions}, с ценой) и товар магазина
     * ({@code shop_items}; цена 0 — товар выключен, «не продаётся»). Реальных денег нет: {@code price_real} = NULL.
     */
    public static void saveItem(CosmeticRules.Item it, String description) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO skin_definitions (skin_id, name, description, slot_type, weapon_tag, rarity, "
                                + "model_path, price, enabled) VALUES (?, ?, ?, ?, ?, ?, ?, ?, TRUE) "
                                + "ON DUPLICATE KEY UPDATE name = VALUES(name), description = VALUES(description), "
                                + "slot_type = VALUES(slot_type), weapon_tag = VALUES(weapon_tag), rarity = VALUES(rarity), "
                                + "model_path = VALUES(model_path), price = VALUES(price), enabled = TRUE")) {
                    ps.setString(1, it.skinId());
                    ps.setString(2, it.name().trim());
                    ps.setString(3, description);
                    ps.setString(4, it.slot());
                    ps.setString(5, it.weaponTag() == null || it.weaponTag().isBlank() ? "any" : it.weaponTag());
                    ps.setString(6, CosmeticRules.Rarity.of(it.rarity()).name());
                    ps.setString(7, it.modelPath() == null ? "" : it.modelPath().trim());
                    ps.setInt(8, it.priceCoins());
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO shop_items (skin_id, name, description, slot_type, rarity, price_coins, price_real, "
                                + "model_path, enabled) VALUES (?, ?, ?, ?, ?, ?, NULL, ?, ?) "
                                + "ON DUPLICATE KEY UPDATE name = VALUES(name), description = VALUES(description), "
                                + "slot_type = VALUES(slot_type), rarity = VALUES(rarity), price_coins = VALUES(price_coins), "
                                + "price_real = NULL, model_path = VALUES(model_path), enabled = VALUES(enabled)")) {
                    ps.setString(1, it.skinId());
                    ps.setString(2, it.name().trim());
                    ps.setString(3, description);
                    ps.setString(4, it.slot());
                    ps.setString(5, CosmeticRules.Rarity.of(it.rarity()).name());
                    ps.setInt(6, it.priceCoins());
                    ps.setString(7, it.modelPath() == null ? "" : it.modelPath().trim());
                    ps.setBoolean(8, it.priceCoins() > 0);
                    ps.executeUpdate();
                }
                c.commit();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(auto);
            }
        }
    }
}
