package com.pwp.core.auth;

import com.pwp.api.security.AccountTrust;
import com.pwp.core.db.DatabaseManager;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Разовая награда за подтверждение аккаунта в Telegram ({@link AccountTrust#LINK_REWARD_COINS} Coins). Отметка —
 * строка {@code operation_logs} с типом {@link #OP} навсегда: отвязка персоналом и новая привязка второй раз не
 * начисляют. Проверка отметки, начисление и отметка — одна транзакция под блокировкой строки игрока. Вызывается из
 * каждого места, где пишется {@code telegram_id} (тест {@code SessionCloseTest#everyTelegramLinkRewardsOnce}).
 */
public final class TrustReward {
    private TrustReward() {}

    private static final Logger LOG = LoggerFactory.getLogger(TrustReward.class);

    public static final String OP = "VERIFIED_REWARD";

    /** true — начислено сейчас; false — уже было или база недоступна (вход не ломаем, причина в журнале). */
    public static boolean grant(String uuid) {
        long coins = AccountTrust.LINK_REWARD_COINS;
        if (uuid == null || uuid.isEmpty() || coins <= 0) return false;
        try (Connection c = DatabaseManager.getConnection()) {
            c.setAutoCommit(false);
            try {
                try (PreparedStatement ps = c.prepareStatement("SELECT uuid FROM players WHERE uuid = ? FOR UPDATE")) {
                    ps.setString(1, uuid);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            c.rollback();
                            return false;
                        }
                    }
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT 1 FROM operation_logs WHERE uuid = ? AND operation_type = ? LIMIT 1")) {
                    ps.setString(1, uuid);
                    ps.setString(2, OP);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            c.rollback();
                            return false;
                        }
                    }
                }
                try (PreparedStatement ps = c.prepareStatement("INSERT IGNORE INTO player_currency (uuid) VALUES (?)")) {
                    ps.setString(1, uuid);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE player_currency SET coins = coins + ?, total_earned = total_earned + ? WHERE uuid = ?")) {
                    ps.setLong(1, coins);
                    ps.setLong(2, coins);
                    ps.setString(3, uuid);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO operation_logs (uuid, operation_type, amount, details) VALUES (?, ?, ?, ?)")) {
                    ps.setString(1, uuid);
                    ps.setString(2, OP);
                    ps.setLong(3, coins);
                    ps.setString(4, "{\"reason\":\"telegram_verified\"}");
                    ps.executeUpdate();
                }
                c.commit();
                return true;
            } catch (SQLException e) {
                c.rollback();
                throw e;
            }
        } catch (Exception e) {
            LOG.warn("Награда за подтверждение аккаунта не начислена ({}): {}", uuid, e.toString());
            return false;
        }
    }
}
