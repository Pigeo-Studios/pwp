package com.pwp.core.db;

import com.pwp.api.social.ClanRules;
import com.pwp.api.social.SocialConfig;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Канал Discord клана ({@code docs/SOCIAL_PLAN.md} §6.4): мост чата игра ⇄ Discord и лента клана. Связывает бот PWP по
 * команде главы в канале; core проверяет, что Discord автора привязан к игроку ({@code discord_links}) и тот — глава.
 * Один канал — один клан, у клана — один канал.
 */
public final class ClanDiscord {
    private ClanDiscord() {}

    /** uuid игрока по привязанному Discord или null. */
    static String uuidByDiscord(Connection c, String discordId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT uuid FROM discord_links WHERE discord_id = ?")) {
            ps.setString(1, discordId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    /** Связан ли клан с каналом (экрану — только да/нет, id канала наружу не уходит). */
    static boolean linked(Connection c, long clanId) throws SQLException {
        return ClanRepository.count(c, "SELECT COUNT(*) FROM clan_discord WHERE clan_id = ?", clanId) > 0;
    }

    /** Итог связывания: отказ или тег клана. */
    public record Linked(String deny, String tag) {}

    /** Связать канал (заместитель или глава клана — по своему привязанному Discord). Повтор — перепривязка канала. */
    public static synchronized Linked link(String discordId, String guildId, String channelId, long now)
            throws SQLException {
        if (!SocialConfigStore.get().on(SocialConfig.DISCORD_BRIDGE)) return new Linked("bridge_off", "");
        try (Connection c = DatabaseManager.getConnection()) {
            String uuid = uuidByDiscord(c, discordId);
            if (uuid == null) return new Linked("discord_not_linked", "");
            long clanId = ClanRepository.clanOf(c, uuid);
            if (clanId == 0) return new Linked("not_member", "");
            String deny = ClanRules.deny(ClanRules.Action.DISCORD, ClanRepository.roleOf(c, uuid, clanId), null);
            if (deny != null) return new Linked(deny, "");
            ClanRepository.update(c, "DELETE FROM clan_discord WHERE channel_id = ? OR clan_id = ?", channelId, clanId);
            ClanRepository.update(
                    c,
                    "INSERT INTO clan_discord (clan_id, guild_id, channel_id, linked_by, linked_at) VALUES (?, ?, ?, ?, ?)",
                    clanId,
                    guildId,
                    channelId,
                    uuid,
                    now);
            ClanRepository.history(c, clanId, "discord_linked", ClanRepository.nick(c, uuid), "", now);
            return new Linked(null, ClanProgress.tag(c, clanId));
        }
    }

    /** Отвязать канал: заместитель или глава клана этого канала (по Discord) или {@code admin = true} (бот проверил права сервера). */
    public static synchronized String unlink(String discordId, String channelId, boolean admin) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            long clanId = 0;
            try (PreparedStatement ps = c.prepareStatement("SELECT clan_id FROM clan_discord WHERE channel_id = ?")) {
                ps.setString(1, channelId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) clanId = rs.getLong(1);
                }
            }
            if (clanId == 0) return "not_linked";
            if (!admin) {
                String uuid = uuidByDiscord(c, discordId);
                if (uuid == null
                        || ClanRepository.clanOf(c, uuid) != clanId
                        || ClanRules.deny(ClanRules.Action.DISCORD, ClanRepository.roleOf(c, uuid, clanId), null) != null)
                    return "no_rights";
            }
            ClanRepository.update(c, "DELETE FROM clan_discord WHERE clan_id = ?", clanId);
            return null;
        }
    }

    /** Все связанные каналы: clanId, tag, channelId (только боту по ключу). */
    public static List<Map<String, Object>> channels() throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT d.clan_id, c.tag, d.channel_id FROM clan_discord d "
                        + "JOIN clans c ON c.id = d.clan_id WHERE c.disbanded = 0");
                ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("clanId", rs.getLong(1));
                x.put("tag", rs.getString(2));
                x.put("channelId", rs.getString(3));
                out.add(x);
            }
        }
        return out;
    }

    /**
     * Сообщение из канала Discord в чат клана: только боец этого клана с привязанным Discord. Словарь мата живёт в моде
     * — серверы прогоняют строки {@code source = ds} через фильтр чата при показе; core режет управляющие символы,
     * упоминания и длину. Итог — отказ или null.
     */
    public static String fromDiscord(String discordId, String channelId, String text, long now) throws SQLException {
        SocialConfig cfg = SocialConfigStore.get();
        if (!cfg.on(SocialConfig.DISCORD_BRIDGE) || !cfg.on(SocialConfig.DISCORD_TO_GAME)) return "bridge_off";
        String uuid;
        String name;
        try (Connection c = DatabaseManager.getConnection()) {
            long clanId = 0;
            try (PreparedStatement ps = c.prepareStatement("SELECT clan_id FROM clan_discord WHERE channel_id = ?")) {
                ps.setString(1, channelId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) clanId = rs.getLong(1);
                }
            }
            if (clanId == 0) return "not_linked";
            uuid = uuidByDiscord(c, discordId);
            if (uuid == null) return "discord_not_linked";
            if (ClanRepository.clanOf(c, uuid) != clanId) return "not_member";
            name = ClanRepository.nick(c, uuid);
        }
        String t = sanitize(text);
        if (t.isEmpty()) return "empty";
        // строка не из игры — правила core при входе (волна 3Б): очистка, мут из базы, частота, фильтр слов
        try {
            com.pwp.core.social.OffGameChat.Check check = com.pwp.core.social.OffGameChat.check(uuid, t, now);
            if (!check.ok()) return check.deny();
            t = check.text();
        } catch (SQLException e) {
            throw e;
        } catch (Exception e) {
            throw new SQLException(e);
        }
        ClanRepository.Posted p = ClanRepository.chat(uuid, name, t, "ds", now);
        return p.deny();
    }

    /** Убрать упоминания и управляющие символы; длина — {@link ClanRules#CHAT_MAX}. */
    static String sanitize(String text) {
        if (text == null) return "";
        String t = text.replaceAll("\\p{Cntrl}", " ")
                .replaceAll("<[@#&!:][^>]{0,64}>", "")
                .replace("@everyone", "everyone")
                .replace("@here", "here")
                .trim()
                .replaceAll(" {2,}", " ");
        return t.length() > ClanRules.CHAT_MAX ? t.substring(0, ClanRules.CHAT_MAX) : t;
    }
}
