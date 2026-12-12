package com.pwp.core.db;

import com.pwp.api.social.ClanAdminRules;
import com.pwp.api.social.ClanAdminRules.Level;
import com.pwp.api.social.ClanAdminRules.Op;
import com.pwp.api.social.ClanPermissions;
import com.pwp.api.social.ClanRules;
import com.pwp.api.social.ClanRules.Role;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Модерация кланов сервером ({@code docs/CLAN_ROLES_PLAN.md} §3): поиск, карточка и действия над любым кланом. Право —
 * {@link ClanAdminRules} по уровню модератора; причина пишется в журнал клана ({@code detail}), ник модератора — только
 * в лог core и аудит игры (игроки видят «модераторы»). Глава и заместители узнают о решении письмом
 * ({@code player_inbox}, вид {@code clan}). Данные не удаляются: роспуск и заморозка — флаги.
 */
public final class ClanAdminRepository {
    private static final Logger LOG = LoggerFactory.getLogger(ClanAdminRepository.class);
    /** Кто в журнале клана: игрокам — «модераторы» (текст события сам это говорит). */
    static final String ACTOR = "moderation";

    private ClanAdminRepository() {}

    /**
     * Действие модерации: {@code target} — uuid бойца (для restore — uuid нового главы), {@code role} — новая роль
     * ({@code set_role}), {@code minutes} — мут (0 — снять), {@code tag}/{@code name} — принудительное имя,
     * {@code on} — заморозить/разморозить и принять/отклонить переименование.
     */
    public record Request(
            Op op, String target, String role, int minutes, String tag, String name, boolean on, String reason) {}

    /** Кланы по тегу или имени, с распущенными (их видно для восстановления). */
    public static List<Map<String, Object>> search(String query) throws SQLException {
        String q = query == null ? "" : query.trim();
        if (q.length() > 24) q = q.substring(0, 24);
        String like = "%" + q.replace("%", "").replace("_", "") + "%";
        List<Map<String, Object>> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT id, tag, name, disbanded, frozen, (SELECT COUNT(*) FROM clan_members m WHERE m.clan_id = clans.id) AS n "
                                + "FROM clans WHERE tag LIKE ? OR name LIKE ? ORDER BY disbanded, id DESC LIMIT 50")) {
            ps.setString(1, like);
            ps.setString(2, like);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", rs.getLong("id"));
                    m.put("tag", rs.getString("tag"));
                    m.put("name", rs.getString("name"));
                    m.put("disbanded", rs.getInt("disbanded") != 0);
                    m.put("frozen", rs.getInt("frozen") != 0);
                    m.put("members", rs.getInt("n"));
                    out.add(m);
                }
            }
        }
        return out;
    }

    /** Клан по id, в том числе распущенный; null — нет такого. */
    static ClanRepository.Clan anyClan(Connection c, long id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM clans WHERE id = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? ClanRepository.clan(rs) : null;
            }
        }
    }

    static boolean disbanded(Connection c, long id) throws SQLException {
        return ClanRepository.count(c, "SELECT COUNT(*) FROM clans WHERE id = ? AND disbanded = 1", id) > 0;
    }

    /** Карточка клана для модератора: состав с ролями и мутами, тексты, заморозка, журнал целиком. null — нет. */
    public static Map<String, Object> card(long id, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            ClanRepository.Clan clan = anyClan(c, id);
            if (clan == null) return null;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", clan.id());
            m.put("tag", clan.tag());
            m.put("name", clan.name());
            m.put("description", clan.description());
            m.put("motd", clan.motd());
            m.put("motdBy", clan.motdBy());
            m.put("tagColor", clan.tagColor());
            m.put("level", clan.level());
            m.put("policy", clan.policy().ordinal());
            m.put("frozen", clan.frozen());
            m.put("frozenReason", clan.frozenReason() == null ? "" : clan.frozenReason());
            m.put("disbanded", disbanded(c, id));
            m.put("pendingTag", clan.pendingTag());
            m.put("pendingName", clan.pendingName());
            Map<String, Long> mutes = ClanRepository.mutes(c, id, now);
            List<Map<String, Object>> members = new ArrayList<>();
            for (ClanRepository.Member mem : ClanRepository.members(c, id)) {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("uuid", mem.uuid());
                x.put("name", mem.name());
                x.put("role", mem.role().name());
                x.put("joinedAt", mem.joinedAt());
                x.put("mutedUntil", mutes.getOrDefault(mem.uuid(), 0L));
                members.add(x);
            }
            m.put("members", members);
            m.put("journal", ClanRepository.feed(c, id, ClanRules.JOURNAL_MAX));
            return m;
        }
    }

    /** Выполнить действие; null — готово, иначе код отказа ({@code pwp_core.clan.deny.<код>}). */
    public static synchronized String apply(Level level, long clanId, Request r, String by, long now)
            throws SQLException {
        if (r.op() == null) return "bad_target";
        String reason = ClanAdminRules.clipReason(r.reason());
        if (r.op() == Op.DECIDE_RENAME) {
            String d = ClanAdminRules.deny(level, r.op(), null, reason);
            return d != null ? d : ClanRepository.decideRename(clanId, r.on(), ACTOR, now);
        }
        try (Connection c = DatabaseManager.getConnection()) {
            ClanRepository.Clan clan = anyClan(c, clanId);
            if (clan == null) return "no_clan";
            boolean gone = disbanded(c, clanId);
            if (gone != (r.op() == Op.RESTORE)) return gone ? "no_clan" : "bad_target";
            String target = r.target() == null ? "" : r.target();
            Role targetRole = target.isEmpty() || r.op() == Op.RESTORE ? null : ClanRepository.roleOf(c, target, clanId);
            String deny = ClanAdminRules.deny(level, r.op(), targetRole, reason);
            if (deny != null) return deny;
            String tn = target.isEmpty() ? "" : ClanRepository.nick(c, target);
            String tag = clan.tag();
            switch (r.op()) {
                case VIEW -> {
                    return null;
                }
                case RESET_TEXT -> {
                    ClanRepository.update(
                            c,
                            "UPDATE clans SET description = '', motd = '', motd_by = '', motd_at = 0 WHERE id = ?",
                            clanId);
                    ClanRepository.history(c, clanId, "admin_reset_text", ACTOR, "", reason, now);
                    tellHeads(c, clanId, "reset_text", tag, reason, now);
                }
                case RESET_COLOR -> {
                    ClanRepository.update(c, "UPDATE clans SET tag_color = 0, tag_style = '', emblem = '' WHERE id = ?", clanId);
                    ClanRepository.history(c, clanId, "admin_reset_color", ACTOR, "", reason, now);
                    tellHeads(c, clanId, "reset_color", tag, reason, now);
                }
                case KICK -> {
                    ClanRepository.update(c, "DELETE FROM clan_members WHERE uuid = ? AND clan_id = ?", target, clanId);
                    ClanRepository.update(c, "DELETE FROM clan_mutes WHERE uuid = ? AND clan_id = ?", target, clanId);
                    ClanRepository.history(c, clanId, "admin_kick", ACTOR, tn, reason, now);
                    ClanSuccessionJob.inbox(c, target, "kicked", tag, "", reason, now);
                }
                case MUTE -> {
                    if (r.minutes() <= 0) {
                        ClanRepository.update(
                                c, "DELETE FROM clan_mutes WHERE clan_id = ? AND uuid = ?", clanId, target);
                        ClanRepository.history(c, clanId, "admin_unmute", ACTOR, tn, reason, now);
                    } else {
                        if (!ClanRules.muteMinutesValid(r.minutes())) return "bad_target";
                        ClanRepository.update(
                                c,
                                "REPLACE INTO clan_mutes (clan_id, uuid, until_at, by_name, created_at) VALUES (?, ?, ?, ?, ?)",
                                clanId,
                                target,
                                now + r.minutes() * 60_000L,
                                ACTOR,
                                now);
                        ClanRepository.history(
                                c, clanId, "admin_mute", ACTOR, tn, String.valueOf(r.minutes()), now);
                    }
                }
                case FREEZE -> {
                    ClanRepository.update(
                            c,
                            "UPDATE clans SET frozen = ?, frozen_reason = ?, frozen_at = ? WHERE id = ?",
                            r.on() ? 1 : 0,
                            r.on() ? reason : "",
                            r.on() ? now : 0,
                            clanId);
                    ClanRepository.history(
                            c, clanId, r.on() ? "admin_freeze" : "admin_unfreeze", ACTOR, "", reason, now);
                    tellHeads(c, clanId, r.on() ? "frozen" : "unfrozen", tag, reason, now);
                }
                case FORCE_RENAME -> {
                    String newTag = ClanRules.normalizeTag(r.tag());
                    if (newTag == null) return "bad_tag";
                    String newName = ClanRules.normalizeName(r.name());
                    if (newName == null) return "bad_name";
                    if (ClanRepository.tagTaken(c, newTag, clanId)) return "tag_taken";
                    ClanRepository.update(
                            c,
                            "UPDATE clans SET tag = ?, tag_key = ?, name = ?, renamed_at = ?, pending_tag = '', "
                                    + "pending_name = '', pending_at = 0 WHERE id = ?",
                            newTag,
                            ClanRules.tagKey(newTag),
                            newName,
                            now,
                            clanId);
                    ClanRepository.history(c, clanId, "admin_rename", ACTOR, newTag, reason, now);
                    tellHeads(c, clanId, "renamed", newTag, reason, now);
                }
                case SET_ROLE -> {
                    Role wanted = Role.of(r.role());
                    String d = ClanAdminRules.roleDeny(targetRole, wanted);
                    if (d != null) return d;
                    ClanRepository.update(
                            c, "UPDATE clan_members SET role = ? WHERE uuid = ? AND clan_id = ?", wanted.name(), target,
                            clanId);
                    ClanRepository.history(c, clanId, "admin_role", ACTOR, tn, wanted.name(), now);
                    ClanSuccessionJob.inbox(c, target, "role", tag, "", reason, now);
                }
                case SET_LEADER -> {
                    String old = clan.leader();
                    ClanPermissions.Capacity cap = ClanRepository.capacity(c, clan);
                    if (targetRole == Role.DEPUTY) {
                        cap = new ClanPermissions.Capacity(
                                cap.officers(), cap.officersMax(), cap.deputies() - 1, cap.deputiesMax());
                    }
                    Role former = ClanPermissions.formerLeaderRole(cap);
                    if (old != null && !old.isEmpty())
                        ClanRepository.update(
                                c, "UPDATE clan_members SET role = ? WHERE uuid = ? AND clan_id = ?", former.name(),
                                old, clanId);
                    ClanRepository.update(
                            c, "UPDATE clan_members SET role = 'LEADER' WHERE uuid = ? AND clan_id = ?", target, clanId);
                    ClanRepository.update(
                            c, "UPDATE clans SET leader_uuid = ?, leader_warned_at = 0 WHERE id = ?", target, clanId);
                    ClanRepository.history(c, clanId, "admin_set_leader", ACTOR, tn, reason, now);
                    ClanSuccessionJob.inbox(c, target, "leader_set", tag, "", reason, now);
                    if (old != null && !old.isEmpty())
                        ClanSuccessionJob.inbox(c, old, "role", tag, "", reason, now);
                }
                case DISBAND -> {
                    for (ClanRepository.Member m : ClanRepository.members(c, clanId))
                        ClanSuccessionJob.inbox(c, m.uuid(), "disbanded", tag, "", reason, now);
                    ClanRepository.history(c, clanId, "admin_disband", ACTOR, "", reason, now);
                    ClanRepository.disband(c, clanId, null, now);
                }
                case RESTORE -> {
                    if (target.isEmpty()) return "no_player";
                    if (ClanRepository.clanOf(c, target) != 0) return "target_in_clan";
                    if (ClanRepository.tagTaken(c, tag, clanId)) return "tag_taken";
                    ClanRepository.update(
                            c,
                            "UPDATE clans SET disbanded = 0, tag_key = ?, leader_uuid = ?, frozen = 0, frozen_reason = '', "
                                    + "leader_warned_at = 0 WHERE id = ?",
                            ClanRules.tagKey(tag),
                            target,
                            clanId);
                    ClanRepository.update(
                            c,
                            "INSERT INTO clan_members (uuid, clan_id, role, joined_at) VALUES (?, ?, 'LEADER', ?)",
                            target,
                            clanId,
                            now);
                    ClanRepository.history(c, clanId, "admin_restore", ACTOR, ClanRepository.nick(c, target), reason, now);
                    ClanSuccessionJob.inbox(c, target, "restored", tag, "", reason, now);
                }
                default -> {
                    return "bad_target";
                }
            }
            LOG.info("Модерация клана [{}]: {} {} {} — {}", tag, by, r.op().id(), tn, reason);
            return null;
        }
    }

    /** Письмо главе и заместителям. */
    private static void tellHeads(Connection c, long clanId, String verdict, String tag, String reason, long now)
            throws SQLException {
        for (ClanRepository.Member m : ClanRepository.members(c, clanId)) {
            if (m.role() == Role.LEADER || m.role() == Role.DEPUTY)
                ClanSuccessionJob.inbox(c, m.uuid(), verdict, tag, "", reason, now);
        }
    }

    /** Уровень по роли сессии веб-модерации ({@code players.role}): owner → OWNER, admin → ADMIN. */
    public static Level levelOfRole(String role) {
        if (role == null) return null;
        return switch (role.toLowerCase(java.util.Locale.ROOT)) {
            case "owner" -> Level.OWNER;
            case "admin" -> Level.ADMIN;
            case "moderator", "support" -> Level.MODERATOR;
            default -> null;
        };
    }

    /** Уровень, присланный игровым сервером (он сам проверил права игрока); чужое — MODERATOR. */
    public static Level levelOf(String raw) {
        if (raw == null) return Level.MODERATOR;
        for (Level l : Level.values()) if (l.name().equalsIgnoreCase(raw)) return l;
        return Level.MODERATOR;
    }
}
