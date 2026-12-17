package com.pwp.core.db;

import com.pwp.api.social.ClanJoinPolicy;
import com.pwp.api.social.ClanJoinPolicy.Policy;
import com.pwp.api.social.ClanEmblem;
import com.pwp.api.social.ClanLevels;
import com.pwp.api.social.TagStyle;
import com.pwp.api.social.ClanPermissions;
import com.pwp.api.social.ClanRules;
import com.pwp.api.social.ClanRules.Action;
import com.pwp.api.social.ClanRules.Role;
import com.pwp.api.social.SocialConfig;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Кланы в БД core ({@code docs/SOCIAL_PLAN.md} §2). Правила — {@link ClanRules} (pwp-logic, общие с модом); здесь —
 * только запись. Изменения — {@code synchronized} (один процесс core: две заявки в полный клан не пройдут обе).
 * Методы-действия возвращают код отказа ({@code pwp_core.clan.deny.<код>} в моде) или null.
 */
public final class ClanRepository {
    private ClanRepository() {}

    public record Clan(
            long id,
            String tag,
            String name,
            String description,
            String leader,
            boolean recruiting,
            long createdAt,
            long renamedAt,
            String pendingTag,
            String pendingName,
            long pendingAt,
            long xp,
            int elo,
            int tagColor,
            String motd,
            String motdBy,
            long motdAt,
            int joinPolicy,
            int minJoinLevel,
            boolean frozen,
            String frozenReason,
            long leaderWarnedAt,
            String tagStyle,
            String emblem,
            int rosterPrivacy) {
        public int level() {
            return ClanLevels.level(xp);
        }

        /** Набор: {@code join_policy} или по старому флагу {@code recruiting}. */
        public Policy policy() {
            return ClanJoinPolicy.of(joinPolicy, recruiting);
        }
    }

    private static SocialConfig cfg() {
        return SocialConfigStore.get();
    }

    /** Мест в клане по уровню и настройкам. */
    static int slots(Clan clan) {
        return ClanLevels.slots(clan == null ? 1 : clan.level(), cfg());
    }

    public record Member(String uuid, String name, Role role, long joinedAt) {}

    public record Request(
            long id, long clanId, String tag, String clanName, String uuid, String name, String kind, String byName,
            long createdAt, String message) {}

    /**
     * Сообщение чата клана; {@code source} — пусто (игра) или {@code ds} (из Discord); {@code uuid} — автора (пусто у
     * событий и строк из Discord) — аватарка и профиль по клику в игре.
     */
    public record Chat(long id, long clanId, String uuid, String name, String text, long createdAt, String source) {}

    public static final String INVITE = "invite";
    public static final String APPLY = "apply";

    // ───────────────────────────── чтение ─────────────────────────────

    static Clan clan(ResultSet rs) throws SQLException {
        return new Clan(
                rs.getLong("id"),
                rs.getString("tag"),
                rs.getString("name"),
                rs.getString("description"),
                rs.getString("leader_uuid"),
                rs.getInt("recruiting") != 0,
                rs.getLong("created_at"),
                rs.getLong("renamed_at"),
                rs.getString("pending_tag"),
                rs.getString("pending_name"),
                rs.getLong("pending_at"),
                rs.getLong("xp"),
                rs.getInt("elo"),
                rs.getInt("tag_color"),
                rs.getString("motd"),
                rs.getString("motd_by"),
                rs.getLong("motd_at"),
                rs.getInt("join_policy"),
                rs.getInt("min_join_level"),
                rs.getInt("frozen") != 0,
                rs.getString("frozen_reason"),
                rs.getLong("leader_warned_at"),
                str(rs, "tag_style"),
                str(rs, "emblem"),
                num(rs, "roster_privacy"));
    }

    /** Числовая колонка или 0 (старая БД до миграции приватности клана). */
    private static int num(ResultSet rs, String col) {
        try {
            return rs.getInt(col);
        } catch (SQLException e) {
            return 0;
        }
    }

    /** Строковая колонка или пусто (старая БД до миграции вида клана). */
    private static String str(ResultSet rs, String col) {
        try {
            String v = rs.getString(col);
            return v == null ? "" : v;
        } catch (SQLException e) {
            return "";
        }
    }

    /** Вид тега, который показывать (уровень мог упасть — {@link TagStyle#shown}). */
    static TagStyle shownStyle(Clan clan) {
        return TagStyle.shown(clan.tagStyle(), clan.tagColor(), clan.level(), cfg(), false, false, true);
    }

    /** Герб, который показывать. */
    static ClanEmblem shownEmblem(Clan clan) {
        return ClanEmblem.shown(clan.emblem(), clan.level(), cfg());
    }

    /** Клан заморожен модерацией: нельзя приглашать, принимать, писать в чат, вызывать, заявляться в турнир. */
    static boolean frozen(Connection c, long clanId) throws SQLException {
        return clanId != 0 && count(c, "SELECT COUNT(*) FROM clans WHERE id = ? AND frozen = 1", clanId) > 0;
    }

    /** Вступил ли игрок меньше суток назад ({@link ClanRules#isRecruit}). */
    static boolean recruit(Connection c, String uuid, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT joined_at FROM clan_members WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && ClanRules.isRecruit(rs.getLong(1), now);
            }
        }
    }

    /** Мут в чате клана до (мс) или 0. */
    static long mutedUntil(Connection c, long clanId, String uuid, long now) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement("SELECT until_at FROM clan_mutes WHERE clan_id = ? AND uuid = ? AND until_at > ?")) {
            bind(ps, new Object[] {clanId, uuid, now});
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    /** Занятость ступеней клана для {@link ClanPermissions#capacityDeny}. */
    static ClanPermissions.Capacity capacity(Connection c, Clan clan) throws SQLException {
        int officers = count(c, "SELECT COUNT(*) FROM clan_members WHERE clan_id = ? AND role = 'OFFICER'", clan.id());
        int deputies = count(c, "SELECT COUNT(*) FROM clan_members WHERE clan_id = ? AND role = 'DEPUTY'", clan.id());
        return new ClanPermissions.Capacity(
                officers,
                ClanLevels.officers(clan.level(), cfg()),
                deputies,
                ClanLevels.deputies(clan.level(), cfg()));
    }

    static Clan clanById(Connection c, long id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM clans WHERE id = ? AND disbanded = 0")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? clan(rs) : null;
            }
        }
    }

    static Clan clanByTag(Connection c, String rawTag) throws SQLException {
        String tag = ClanRules.normalizeTag(rawTag);
        if (tag == null) return null;
        try (PreparedStatement ps = c.prepareStatement("SELECT * FROM clans WHERE tag_key = ? AND disbanded = 0")) {
            ps.setString(1, ClanRules.tagKey(tag));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? clan(rs) : null;
            }
        }
    }

    public static Clan byTag(String tag) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            return clanByTag(c, tag);
        }
    }

    public static Clan byId(long id) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            return clanById(c, id);
        }
    }

    /** id клана игрока или 0. */
    static long clanOf(Connection c, String uuid) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT clan_id FROM clan_members WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    public static long clanOf(String uuid) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            return clanOf(c, uuid);
        }
    }

    static Role roleOf(Connection c, String uuid, long clanId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT role FROM clan_members WHERE uuid = ? AND clan_id = ?")) {
            ps.setString(1, uuid);
            ps.setLong(2, clanId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Role.of(rs.getString(1)) : null;
            }
        }
    }

    static List<Member> members(Connection c, long clanId) throws SQLException {
        List<Member> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT m.uuid, m.role, m.joined_at, COALESCE(p.nickname, '?') AS nick FROM clan_members m "
                        + "LEFT JOIN players p ON p.uuid = m.uuid WHERE m.clan_id = ? ORDER BY m.joined_at")) {
            ps.setLong(1, clanId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new Member(
                            rs.getString("uuid"), rs.getString("nick"), Role.of(rs.getString("role")),
                            rs.getLong("joined_at")));
                }
            }
        }
        // глава, офицеры, бойцы; внутри — по времени вступления
        out.sort((a, b) -> b.role().ordinal() - a.role().ordinal());
        return out;
    }

    public static List<Member> members(long clanId) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            return members(c, clanId);
        }
    }

    static int memberCount(Connection c, long clanId) throws SQLException {
        return count(c, "SELECT COUNT(*) FROM clan_members WHERE clan_id = ?", clanId);
    }

    static long cooldownLeft(Connection c, String uuid, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT left_at FROM clan_cooldowns WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? ClanRules.cooldownLeft(rs.getLong(1), now, cfg().clanSwitchCooldownMs()) : 0;
            }
        }
    }

    private static Request request(ResultSet rs) throws SQLException {
        return new Request(
                rs.getLong("id"),
                rs.getLong("clan_id"),
                rs.getString("tag"),
                rs.getString("cname"),
                rs.getString("uuid"),
                rs.getString("nick"),
                rs.getString("kind"),
                rs.getString("by_nick"),
                rs.getLong("created_at"),
                rs.getString("message"));
    }

    private static final String REQ_SELECT = "SELECT r.*, c.tag, c.name AS cname, COALESCE(p.nickname, '?') AS nick, "
            + "COALESCE(b.nickname, '?') AS by_nick FROM clan_requests r JOIN clans c ON c.id = r.clan_id "
            + "LEFT JOIN players p ON p.uuid = r.uuid LEFT JOIN players b ON b.uuid = r.by_uuid "
            + "WHERE c.disbanded = 0 AND r.created_at > ? ";

    static List<Request> requestsOfPlayer(Connection c, String uuid, long now) throws SQLException {
        return requests(c, REQ_SELECT + "AND r.uuid = ? ORDER BY r.id DESC LIMIT 50", now - ClanRules.REQUEST_TTL_MS, uuid);
    }

    static List<Request> requestsOfClan(Connection c, long clanId, long now) throws SQLException {
        return requests(
                c, REQ_SELECT + "AND r.clan_id = ? ORDER BY r.id DESC LIMIT 100", now - ClanRules.REQUEST_TTL_MS, clanId);
    }

    static Request requestById(Connection c, long id, long now) throws SQLException {
        List<Request> l = requests(c, REQ_SELECT + "AND r.id = ?", now - ClanRules.REQUEST_TTL_MS, id);
        return l.isEmpty() ? null : l.get(0);
    }

    private static List<Request> requests(Connection c, String sql, Object... args) throws SQLException {
        List<Request> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, args);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(request(rs));
            }
        }
        return out;
    }

    /** Очки клана за сезон ({@link SocialConfig#CLAN_SEASON_DAYS}). */
    static int seasonPoints(Connection c, long clanId, long now) throws SQLException {
        return count(
                c,
                "SELECT COALESCE(SUM(points), 0) FROM clan_points WHERE clan_id = ? AND created_at > ?",
                clanId,
                now - cfg().clanSeasonMs());
    }

    // ───────────────────────────── действия ─────────────────────────────

    /** Итог создания: отказ или id клана. */
    public record Created(String deny, long id) {}

    public static synchronized Created create(String uuid, String rawTag, String rawName, int level, long now)
            throws SQLException {
        String tag = ClanRules.normalizeTag(rawTag);
        if (tag == null) return new Created("bad_tag", 0);
        String name = ClanRules.normalizeName(rawName);
        if (name == null) return new Created("bad_name", 0);
        try (Connection c = DatabaseManager.getConnection()) {
            ClanRules.CreateNeeds needs = createNeeds(c, uuid, level);
            String deny = ClanRules.createDeny(clanOf(c, uuid) != 0, cooldownLeft(c, uuid, now), needs);
            if (deny != null) return new Created(deny, 0);
            if (tagTaken(c, tag, 0)) return new Created("tag_taken", 0);
            // Coins и клан — одной транзакцией: не списать без клана и не создать бесплатно при гонке трат
            c.setAutoCommit(false);
            try {
                if (needs.price() > 0
                        && update(
                                        c,
                                        "UPDATE player_currency SET coins = coins - ?, total_spent = total_spent + ?"
                                                + " WHERE uuid = ? AND coins >= ?",
                                        needs.price(),
                                        needs.price(),
                                        uuid,
                                        needs.price())
                                == 0) {
                    c.rollback();
                    return new Created("no_coins", 0);
                }
                long id;
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO clans (tag, tag_key, name, leader_uuid, created_at) VALUES (?, ?, ?, ?, ?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    bind(ps, new Object[] {tag, ClanRules.tagKey(tag), name, uuid, now});
                    ps.executeUpdate();
                    try (ResultSet rs = ps.getGeneratedKeys()) {
                        rs.next();
                        id = rs.getLong(1);
                    }
                }
                update(c, "INSERT INTO clan_members (uuid, clan_id, role, joined_at) VALUES (?, ?, 'LEADER', ?)", uuid, id, now);
                update(c, "DELETE FROM clan_requests WHERE uuid = ?", uuid);
                history(c, id, "create", nick(c, uuid), "", now);
                c.commit();
                return new Created(null, id);
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /**
     * Что нужно для своего клана и что есть у игрока (клан надо заслужить, {@link ClanRules#MIN_LEVEL_CREATE}): уровень,
     * разные дни с сыгранными матчами ({@code match_players} × дата конца {@code match_history}), Coins на счету.
     */
    static ClanRules.CreateNeeds createNeeds(Connection c, String uuid, int level) throws SQLException {
        return new ClanRules.CreateNeeds(
                level,
                cfg().get(SocialConfig.CLAN_MIN_LEVEL),
                playDays(c, uuid),
                cfg().get(SocialConfig.CLAN_MIN_PLAY_DAYS),
                coins(c, uuid),
                cfg().get(SocialConfig.CLAN_CREATE_PRICE));
    }

    /** Разных дней, в которые игрок доиграл хотя бы один матч (записанный в {@code match_players}). */
    static int playDays(Connection c, String uuid) throws SQLException {
        return count(
                c,
                "SELECT COUNT(DISTINCT DATE(mh.ended_at)) FROM match_players mp JOIN match_history mh ON mh."
                        + MatchHistorySchema.id()
                        + " = mp.match_id WHERE mp.uuid = ?",
                uuid);
    }

    static long coins(Connection c, String uuid) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT coins FROM player_currency WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    /** Тег занят действующим кланом или ждёт модерации у другого клана (по «скелету» {@link ClanRules#tagKey}). */
    static boolean tagTaken(Connection c, String tag, long exceptClan) throws SQLException {
        String key = ClanRules.tagKey(tag);
        if (count(c, "SELECT COUNT(*) FROM clans WHERE tag_key = ? AND id <> ?", key, exceptClan) > 0) return true;
        // ожидающие переименования: скелет считаем в Java (колонки скелета у pending нет)
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT pending_tag FROM clans WHERE disbanded = 0 AND pending_tag <> '' AND id <> ?")) {
            ps.setLong(1, exceptClan);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) if (ClanRules.tagKey(rs.getString(1)).equals(key)) return true;
            }
        }
        return false;
    }

    /** Пригласить игрока (офицер+). Встречная заявка игрока — сразу вступление. */
    public static synchronized String invite(String actor, String target, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            long clanId = clanOf(c, actor);
            String deny = ClanRules.deny(Action.INVITE, clanId == 0 ? null : roleOf(c, actor, clanId), null);
            if (deny != null) return deny;
            if (frozen(c, clanId)) return "clan_frozen";
            if (actor.equalsIgnoreCase(target)) return "self";
            if (clanOf(c, target) != 0) return "target_in_clan";
            if (memberCount(c, clanId) >= slots(clanById(c, clanId))) return "full";
            Request existing = existing(c, clanId, target, now);
            if (existing != null) {
                if (APPLY.equals(existing.kind())) return join(c, clanId, target, now, nick(c, actor));
                return "already_sent";
            }
            putRequest(c, clanId, target, INVITE, actor, "", now);
            return null;
        }
    }

    /** Заявка в клан по тегу (без текста и уровня — старый мод). */
    public static synchronized String apply(String uuid, String rawTag, long now) throws SQLException {
        return apply(uuid, rawTag, "", Integer.MAX_VALUE, now).deny();
    }

    /** Итог заявки: отказ или null; {@code joined} — открытый набор принял сразу. */
    public record Applied(String deny, boolean joined) {}

    /**
     * Заявка в клан по тегу с «о себе» ({@link ClanRules#JOIN_MESSAGE_MAX}). Встречное приглашение — сразу вступление;
     * открытый набор ({@link Policy#OPEN}) — тоже сразу, если уровень игрока не ниже порога клана.
     */
    public static synchronized Applied apply(String uuid, String rawTag, String message, int level, long now)
            throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            Clan clan = clanByTag(c, rawTag);
            if (clan == null) return new Applied("no_clan", false);
            String d = applyInner(c, clan, uuid, message, level, now);
            return d == null && clanOf(c, uuid) == clan.id() ? new Applied(null, true) : new Applied(d, false);
        }
    }

    private static String applyInner(Connection c, Clan clan, String uuid, String message, int level, long now)
            throws SQLException {
            String deny = ClanRules.joinDeny(
                    clanOf(c, uuid) != 0, cooldownLeft(c, uuid, now), memberCount(c, clan.id()), slots(clan));
            if (deny != null) return deny;
            Request existing = existing(c, clan.id(), uuid, now);
            if (existing != null) {
                if (INVITE.equals(existing.kind())) return join(c, clan.id(), uuid, now, existing.byName());
                return "already_sent";
            }
            if (clan.frozen()) return "clan_frozen";
            Policy policy = clan.policy();
            boolean open = policy == Policy.OPEN;
            String pd = ClanJoinPolicy.joinDeny(policy, open, level, clan.minJoinLevel(), false);
            if (pd != null) return pd;
            if (open) return join(c, clan.id(), uuid, now, nick(c, uuid));
            int mine = count(
                    c,
                    "SELECT COUNT(*) FROM clan_requests WHERE uuid = ? AND kind = 'apply' AND created_at > ?",
                    uuid,
                    now - ClanRules.REQUEST_TTL_MS);
            if (mine >= ClanRules.MAX_APPLICATIONS) return "too_many_applications";
            putRequest(c, clan.id(), uuid, APPLY, uuid, ClanRules.normalizeJoinMessage(message), now);
            return null;
    }

    /** Итог ответа: отказ, принят ли игрок в клан, кому сообщить. */
    public record Answered(String deny, boolean joined, Request request) {}

    /**
     * Ответ на приглашение или заявку. Приглашение: адресат принимает/отклоняет, офицер может отозвать. Заявка: офицер
     * принимает/отклоняет, автор может отозвать.
     */
    public static synchronized Answered answer(String uuid, long requestId, boolean accept, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            Request r = requestById(c, requestId, now);
            if (r == null) return new Answered("expired", false, null);
            boolean self = r.uuid().equalsIgnoreCase(uuid);
            boolean officer = !self
                    && clanOf(c, uuid) == r.clanId()
                    && ClanRules.deny(Action.INVITE, roleOf(c, uuid, r.clanId()), null) == null;
            boolean mayAccept = INVITE.equals(r.kind()) ? self : officer;
            if (!self && !officer) return new Answered("no_rights", false, r);
            if (accept) {
                if (!mayAccept) return new Answered("no_rights", false, r);
                String who = INVITE.equals(r.kind()) ? r.byName() : nick(c, uuid);
                String deny = join(c, r.clanId(), r.uuid(), now, who);
                return new Answered(deny, deny == null, r);
            }
            update(c, "DELETE FROM clan_requests WHERE id = ?", r.id());
            return new Answered(null, false, r);
        }
    }

    private static Request existing(Connection c, long clanId, String uuid, long now) throws SQLException {
        List<Request> l = requests(
                c, REQ_SELECT + "AND r.clan_id = ? AND r.uuid = ?", now - ClanRules.REQUEST_TTL_MS, clanId, uuid);
        return l.isEmpty() ? null : l.get(0);
    }

    private static void putRequest(
            Connection c, long clanId, String uuid, String kind, String by, String message, long now)
            throws SQLException {
        // просроченная запись той же пары мешает UNIQUE — заменяем
        update(c, "DELETE FROM clan_requests WHERE clan_id = ? AND uuid = ?", clanId, uuid);
        update(
                c,
                "INSERT INTO clan_requests (clan_id, uuid, kind, by_uuid, created_at, message) VALUES (?, ?, ?, ?, ?, ?)",
                clanId,
                uuid,
                kind,
                by,
                now,
                message == null ? "" : message);
        update(c, "DELETE FROM clan_requests WHERE created_at < ?", now - ClanRules.REQUEST_TTL_MS);
    }

    private static String join(Connection c, long clanId, String uuid, long now, String by) throws SQLException {
        String deny = ClanRules.joinDeny(
                clanOf(c, uuid) != 0, cooldownLeft(c, uuid, now), memberCount(c, clanId), slots(clanById(c, clanId)));
        if (deny != null) return deny;
        if (frozen(c, clanId)) return "clan_frozen";
        update(c, "INSERT INTO clan_members (uuid, clan_id, role, joined_at) VALUES (?, ?, 'MEMBER', ?)", uuid, clanId, now);
        update(c, "DELETE FROM clan_requests WHERE uuid = ?", uuid);
        history(c, clanId, "join", by == null ? "" : by, nick(c, uuid), now);
        return null;
    }

    /** Исключить, повысить, понизить, передать главу (мут — {@link #member(String, String, Action, int, long)}). */
    public static synchronized String member(String actor, String target, Action action, long now) throws SQLException {
        return member(actor, target, action, 0, now);
    }

    /**
     * Действие над бойцом по {@link ClanPermissions}: исключить, повысить/понизить на ступень, передать главу, мут на
     * {@code minutes} ({@link ClanRules#muteMinutesValid}) или снять мут.
     */
    public static synchronized String member(String actor, String target, Action action, int minutes, long now)
            throws SQLException {
        if (action != Action.KICK
                && action != Action.PROMOTE
                && action != Action.DEMOTE
                && action != Action.TRANSFER
                && action != Action.MUTE
                && action != Action.UNMUTE) return "bad_target";
        try (Connection c = DatabaseManager.getConnection()) {
            long clanId = clanOf(c, actor);
            if (clanId == 0) return "not_member";
            Role a = roleOf(c, actor, clanId);
            Role t = actor.equalsIgnoreCase(target) ? null : roleOf(c, target, clanId);
            String deny = ClanRules.deny(action, a, t);
            if (deny != null) return deny;
            Clan clan = clanById(c, clanId);
            String an = nick(c, actor);
            String tn = nick(c, target);
            switch (action) {
                case KICK -> {
                    update(c, "DELETE FROM clan_members WHERE uuid = ?", target);
                    update(c, "DELETE FROM clan_mutes WHERE uuid = ?", target);
                    setCooldown(c, target, now);
                    history(c, clanId, "kick", an, tn, now);
                }
                case PROMOTE -> {
                    String d = ClanPermissions.promoteDeny(a, t, recruit(c, target, now));
                    Role to = ClanPermissions.promotesTo(t);
                    if (d == null) d = ClanPermissions.capacityDeny(to, capacity(c, clan));
                    if (d != null) return d;
                    update(c, "UPDATE clan_members SET role = ? WHERE uuid = ?", to.name(), target);
                    history(c, clanId, to == Role.DEPUTY ? "promote_deputy" : "promote", an, tn, now);
                }
                case DEMOTE -> {
                    Role to = ClanPermissions.demotesTo(t);
                    update(c, "UPDATE clan_members SET role = ? WHERE uuid = ?", to.name(), target);
                    history(c, clanId, t == Role.DEPUTY ? "demote_officer" : "demote", an, tn, now);
                }
                case MUTE -> {
                    if (!ClanRules.muteMinutesValid(minutes)) return "bad_target";
                    update(
                            c,
                            "REPLACE INTO clan_mutes (clan_id, uuid, until_at, by_name, created_at) VALUES (?, ?, ?, ?, ?)",
                            clanId,
                            target,
                            now + minutes * 60_000L,
                            clip(an, 32),
                            now);
                    history(c, clanId, "mute", an, tn, String.valueOf(minutes), now);
                }
                case UNMUTE -> {
                    update(c, "DELETE FROM clan_mutes WHERE clan_id = ? AND uuid = ?", clanId, target);
                    history(c, clanId, "unmute", an, tn, now);
                }
                default -> {
                    String d = ClanPermissions.transferDeny(a, t, recruit(c, target, now));
                    if (d != null) return d;
                    ClanPermissions.Capacity cap = capacity(c, clan);
                    // цель-заместитель освобождает своё место: бывший глава может занять его
                    if (t == Role.DEPUTY) {
                        cap = new ClanPermissions.Capacity(
                                cap.officers(), cap.officersMax(), cap.deputies() - 1, cap.deputiesMax());
                    }
                    Role former = ClanPermissions.formerLeaderRole(cap);
                    update(c, "UPDATE clan_members SET role = ? WHERE uuid = ?", former.name(), actor);
                    update(c, "UPDATE clan_members SET role = 'LEADER' WHERE uuid = ?", target);
                    update(c, "UPDATE clans SET leader_uuid = ?, leader_warned_at = 0 WHERE id = ?", target, clanId);
                    history(c, clanId, "transfer", an, tn, now);
                }
            }
            return null;
        }
    }

    /** Выйти. Глава выйти не может, пока в клане есть другие (сначала передать главу); один — клан распускается. */
    public static synchronized String leave(String uuid, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            long clanId = clanOf(c, uuid);
            if (clanId == 0) return "not_member";
            Role r = roleOf(c, uuid, clanId);
            if (r == Role.LEADER) {
                if (memberCount(c, clanId) > 1) return "leader_leave";
                disband(c, clanId, uuid, now);
                return null;
            }
            update(c, "DELETE FROM clan_members WHERE uuid = ?", uuid);
            update(c, "DELETE FROM clan_mutes WHERE uuid = ?", uuid);
            setCooldown(c, uuid, now);
            history(c, clanId, "leave", nick(c, uuid), "", now);
            return null;
        }
    }

    /** Распустить (глава). Возвращает отказ или null; бойцы кулдауна не получают — их не спрашивали. */
    public static synchronized String disband(String uuid, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            long clanId = clanOf(c, uuid);
            String deny = ClanRules.deny(Action.DISBAND, clanId == 0 ? null : roleOf(c, uuid, clanId), null);
            if (deny != null) return deny;
            disband(c, clanId, uuid, now);
            return null;
        }
    }

    /** Распустить по решению админа (веб-модерация, F6). */
    public static synchronized boolean adminDisband(long clanId, String by, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            if (clanById(c, clanId) == null) return false;
            history(c, clanId, "admin_disband", by, "", now);
            disband(c, clanId, null, now);
            return true;
        }
    }

    static void disband(Connection c, long clanId, String leader, long now) throws SQLException {
        update(c, "UPDATE clans SET disbanded = 1, tag_key = NULL, pending_tag = '', pending_name = '' WHERE id = ?", clanId);
        update(c, "DELETE FROM clan_members WHERE clan_id = ?", clanId);
        update(c, "DELETE FROM clan_requests WHERE clan_id = ?", clanId);
        if (leader != null) {
            setCooldown(c, leader, now);
            history(c, clanId, "disband", nick(c, leader), "", now);
        }
    }

    /** Описание и «набор открыт» (старый мод): флаг сводится к политике «по заявке»/«закрыт». */
    public static synchronized String edit(String uuid, String description, Boolean recruiting) throws SQLException {
        Integer policy = recruiting == null ? null : (recruiting ? Policy.REQUEST : Policy.CLOSED).ordinal();
        return settings(uuid, description, policy, null, System.currentTimeMillis());
    }

    /**
     * Настройки клана (заместитель+): описание, политика набора ({@link Policy#ordinal}), порог уровня. null — поле не
     * менять. Флаг {@code recruiting} пишется вместе с политикой (старый код и сайт).
     */
    public static synchronized String settings(
            String uuid, String description, Integer policy, Integer minLevel, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            long clanId = clanOf(c, uuid);
            Role role = clanId == 0 ? null : roleOf(c, uuid, clanId);
            String deny = ClanRules.deny(Action.EDIT, role, null);
            if (deny == null && (policy != null || minLevel != null)) deny = ClanRules.deny(Action.SET_POLICY, role, null);
            if (deny != null) return deny;
            Policy p = policy == null ? null : Policy.byId(policy);
            if (policy != null && p == null) return "bad_target";
            if (description != null)
                update(c, "UPDATE clans SET description = ? WHERE id = ?", ClanRules.normalizeDesc(description), clanId);
            if (p != null) {
                update(
                        c,
                        "UPDATE clans SET join_policy = ?, recruiting = ? WHERE id = ?",
                        p.ordinal(),
                        ClanJoinPolicy.recruiting(p) ? 1 : 0,
                        clanId);
            }
            if (minLevel != null)
                update(c, "UPDATE clans SET min_join_level = ? WHERE id = ?", ClanJoinPolicy.clampMinLevel(minLevel), clanId);
            if (p != null || minLevel != null) {
                Clan clan = clanById(c, clanId);
                history(c, clanId, "settings", nick(c, uuid), "", clan.policy().name().toLowerCase(java.util.Locale.ROOT)
                        + " " + clan.minJoinLevel(), now);
            }
            return null;
        }
    }

    /**
     * Приватность состава клана ({@code Privacy.clanRoster}): право — как у набора ({@code SET_POLICY}). Отказ — код
     * ({@code bad_target} — нет такого ответа), иначе null. В журнал — событие {@code privacy} (ALL/CIRCLE).
     */
    public static synchronized String setRosterPrivacy(String uuid, String value, long now) throws SQLException {
        com.pwp.api.social.Privacy.Audience a = com.pwp.api.social.Privacy.audience(value);
        if (a == null || !com.pwp.api.social.Privacy.CLAN_ROSTER_OPTIONS.contains(a)) return "bad_target";
        try (Connection c = DatabaseManager.getConnection()) {
            long clanId = clanOf(c, uuid);
            Role role = clanId == 0 ? null : roleOf(c, uuid, clanId);
            String deny = ClanRules.deny(Action.SET_POLICY, role, null);
            if (deny != null) return deny;
            update(c, "UPDATE clans SET roster_privacy = ? WHERE id = ?", com.pwp.api.social.Privacy.clanRosterCode(a), clanId);
            history(c, clanId, "privacy", nick(c, uuid), "", a.name(), now);
            return null;
        }
    }

    /** Объявление клана (офицер+): пусто — снять. Строка в чат клана и в журнал. */
    public static synchronized String setMotd(String uuid, String text, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            long clanId = clanOf(c, uuid);
            String deny = ClanRules.deny(Action.SET_MOTD, clanId == 0 ? null : roleOf(c, uuid, clanId), null);
            if (deny != null) return deny;
            String motd = ClanRules.normalizeMotd(text);
            String by = nick(c, uuid);
            update(c, "UPDATE clans SET motd = ?, motd_by = ?, motd_at = ? WHERE id = ?", motd, clip(by, 32), now, clanId);
            if (!motd.isEmpty()) history(c, clanId, "motd", by, "", motd, now);
            return null;
        }
    }

    /** Переименование (глава) — уходит на модерацию; не чаще раза в 30 дней. */
    public static synchronized String rename(String uuid, String rawTag, String rawName, long now) throws SQLException {
        String tag = ClanRules.normalizeTag(rawTag);
        if (tag == null) return "bad_tag";
        String name = ClanRules.normalizeName(rawName);
        if (name == null) return "bad_name";
        try (Connection c = DatabaseManager.getConnection()) {
            long clanId = clanOf(c, uuid);
            String deny = ClanRules.deny(Action.RENAME, clanId == 0 ? null : roleOf(c, uuid, clanId), null);
            if (deny != null) return deny;
            Clan clan = clanById(c, clanId);
            if (ClanRules.cooldownLeft(clan.renamedAt(), now, cfg().clanRenameCooldownMs()) > 0) return "rename_cooldown";
            if (tag.equals(clan.tag()) && name.equals(clan.name())) return "same_name";
            if (!ClanRules.tagKey(tag).equals(ClanRules.tagKey(clan.tag())) && tagTaken(c, tag, clanId)) return "tag_taken";
            update(c, "UPDATE clans SET pending_tag = ?, pending_name = ?, pending_at = ? WHERE id = ?", tag, name, now, clanId);
            return null;
        }
    }

    /** Переименования на модерации. */
    public static List<Clan> pendingRenames() throws SQLException {
        List<Clan> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT * FROM clans WHERE disbanded = 0 AND pending_tag <> '' ORDER BY pending_at LIMIT 100");
                ResultSet rs = ps.executeQuery()) {
            while (rs.next()) out.add(clan(rs));
        }
        return out;
    }

    /** Решение модератора: принять (тег и имя меняются, кулдаун 30 дней) или отклонить. Возвращает отказ или null. */
    public static synchronized String decideRename(long clanId, boolean approve, String by, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            Clan clan = clanById(c, clanId);
            if (clan == null || clan.pendingTag().isEmpty()) return "no_rename";
            if (approve) {
                if (!ClanRules.tagKey(clan.pendingTag()).equals(ClanRules.tagKey(clan.tag()))
                        && count(c, "SELECT COUNT(*) FROM clans WHERE tag_key = ? AND id <> ?",
                                        ClanRules.tagKey(clan.pendingTag()), clanId) > 0) return "tag_taken";
                update(
                        c,
                        "UPDATE clans SET tag = ?, tag_key = ?, name = ?, renamed_at = ?, pending_tag = '', "
                                + "pending_name = '', pending_at = 0 WHERE id = ?",
                        clan.pendingTag(),
                        ClanRules.tagKey(clan.pendingTag()),
                        clan.pendingName(),
                        now,
                        clanId);
                history(c, clanId, "rename", by, clan.pendingTag(), now);
            } else {
                update(c, "UPDATE clans SET pending_tag = '', pending_name = '', pending_at = 0 WHERE id = ?", clanId);
                history(c, clanId, "rename_denied", by, clan.pendingTag(), now);
            }
            return null;
        }
    }

    /** uuid главы клана (кому сообщить о решении модератора) или null. */
    public static String leaderOf(long clanId) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            Clan clan = clanById(c, clanId);
            return clan == null ? null : clan.leader();
        }
    }

    // ───────────────────────────── чат ─────────────────────────────

    /** Сообщение в чат клана (текст уже прошёл {@code ChatGuard} на сервере игрока). Итог — отказ или id. */
    public record Posted(String deny, long id, long clanId) {}

    public static synchronized Posted chat(String uuid, String name, String text, long now) throws SQLException {
        return chat(uuid, name, text, "", now);
    }

    /** То же с источником ({@code ds} — сообщение из канала Discord клана). Чат клана выключен — {@code chat_off}. */
    public static synchronized Posted chat(String uuid, String name, String text, String source, long now)
            throws SQLException {
        if (!cfg().on(SocialConfig.CLAN_CHAT)) return new Posted("chat_off", 0, 0);
        String t = text == null ? "" : text.replaceAll("\\p{Cntrl}", " ").trim();
        if (t.isEmpty()) return new Posted("empty", 0, 0);
        if (t.length() > ClanRules.CHAT_MAX) t = t.substring(0, ClanRules.CHAT_MAX);
        try (Connection c = DatabaseManager.getConnection()) {
            long clanId = clanOf(c, uuid);
            if (clanId == 0) return new Posted("not_member", 0, 0);
            if (frozen(c, clanId)) return new Posted("clan_frozen", 0, 0);
            if (mutedUntil(c, clanId, uuid, now) > 0) return new Posted("muted", 0, 0);
            long id;
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO clan_chat (clan_id, uuid, name, text, created_at, source) VALUES (?, ?, ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                bind(ps, new Object[] {clanId, uuid, clip(name, 16), t, now, source == null ? "" : source});
                ps.executeUpdate();
                try (ResultSet rs = ps.getGeneratedKeys()) {
                    rs.next();
                    id = rs.getLong(1);
                }
            }
            // хранится последние CHAT_KEEP сообщений клана
            long cut = 0;
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT id FROM clan_chat WHERE clan_id = ? ORDER BY id DESC LIMIT 1 OFFSET " + ClanRules.CHAT_KEEP)) {
                ps.setLong(1, clanId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) cut = rs.getLong(1);
                }
            }
            if (cut > 0) update(c, "DELETE FROM clan_chat WHERE clan_id = ? AND id <= ?", clanId, cut);
            return new Posted(null, id, clanId);
        }
    }

    /** Последние сообщения клана (старые первыми). */
    public static List<Chat> chatHistory(long clanId, int limit) throws SQLException {
        List<Chat> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT * FROM clan_chat WHERE clan_id = ? ORDER BY id DESC LIMIT ?")) {
            ps.setLong(1, clanId);
            ps.setInt(2, Math.max(1, Math.min(limit, ClanRules.CHAT_KEEP)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(chat(rs));
            }
        }
        Collections.reverse(out);
        return out;
    }

    /** Новые сообщения кланов после id (опрос серверов, раз в 3 с). */
    public static List<Chat> chatFeed(Collection<Long> clans, long after) throws SQLException {
        List<Chat> out = new ArrayList<>();
        if (clans.isEmpty()) return out;
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT * FROM clan_chat WHERE id > ? AND clan_id IN ("
                        + marks(clans.size()) + ") ORDER BY id LIMIT 200")) {
            ps.setLong(1, after);
            int i = 2;
            for (Long id : clans) ps.setLong(i++, id);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(chat(rs));
            }
        }
        return out;
    }

    public static long lastChatId() throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            try (PreparedStatement ps = c.prepareStatement("SELECT COALESCE(MAX(id), 0) FROM clan_chat");
                    ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    private static Chat chat(ResultSet rs) throws SQLException {
        return new Chat(
                rs.getLong("id"), rs.getLong("clan_id"), rs.getString("uuid"), rs.getString("name"), rs.getString("text"),
                rs.getLong("created_at"), rs.getString("source"));
    }

    // ───────────────────────────── сводки ─────────────────────────────

    /** Всё о клане и игроке для экрана «Клан». */
    public static Map<String, Object> me(String uuid, long now) throws SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        try (Connection c = DatabaseManager.getConnection()) {
            long clanId = clanOf(c, uuid);
            m.put("cooldownMs", cooldownLeft(c, uuid, now));
            XpRepository.XpData xp = null;
            try {
                xp = XpRepository.get(uuid);
            } catch (Exception e) {
                // уровень лишь для подсказки «с какого уровня»: без него — 1
                xp = null;
            }
            int level = xp == null ? 1 : xp.level;
            m.put("level", level);
            m.put("minLevel", cfg().get(SocialConfig.CLAN_MIN_LEVEL));
            if (clanId == 0) {
                // без клана — список «заслужить клан» для экрана: дни с матчами и Coins
                ClanRules.CreateNeeds n = createNeeds(c, uuid, level);
                m.put("playDays", n.playDays());
                m.put("minPlayDays", n.minPlayDays());
                m.put("coins", n.coins());
                m.put("price", n.price());
            }
            List<Map<String, Object>> mine = new ArrayList<>();
            for (Request r : requestsOfPlayer(c, uuid, now)) mine.add(requestJson(r));
            m.put("requests", mine);
            if (clanId == 0) return m;
            Clan clan = clanById(c, clanId);
            Role role = roleOf(c, uuid, clanId);
            Map<String, Object> cj = clanJson(c, clan, now);
            cj.put("role", role.name());
            cj.put("motd", clan.motd());
            cj.put("motdBy", clan.motdBy());
            cj.put("motdAt", clan.motdAt());
            cj.put("policy", clan.policy().ordinal());
            cj.put("minJoinLevel", ClanJoinPolicy.clampMinLevel(clan.minJoinLevel()));
            cj.put("frozenReason", clan.frozen() ? clan.frozenReason() : "");
            cj.put("mutedUntil", mutedUntil(c, clanId, uuid, now));
            boolean seesMutes = ClanRules.deny(Action.MUTE, role, Role.MEMBER) == null;
            Map<String, Long> mutes = seesMutes ? mutes(c, clanId, now) : Map.of();
            List<Map<String, Object>> members = new ArrayList<>();
            for (Member mem : members(c, clanId)) {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("uuid", mem.uuid());
                x.put("name", mem.name());
                x.put("role", mem.role().name());
                x.put("joinedAt", mem.joinedAt());
                x.put("recruit", ClanRules.isRecruit(mem.joinedAt(), now));
                if (seesMutes) x.put("mutedUntil", mutes.getOrDefault(mem.uuid(), 0L));
                members.add(x);
            }
            cj.put("members", members);
            ClanPermissions.Capacity cap = capacity(c, clan);
            cj.put("officers", cap.officers());
            cj.put("deputies", cap.deputies());
            cj.put("maxDeputies", cap.deputiesMax());
            if (role.atLeast(Role.OFFICER)) {
                List<Map<String, Object>> reqs = new ArrayList<>();
                for (Request r : requestsOfClan(c, clanId, now)) reqs.add(requestJson(r));
                cj.put("requests", reqs);
            }
            cj.put("renameCooldownMs", ClanRules.cooldownLeft(clan.renamedAt(), now, cfg().clanRenameCooldownMs()));
            cj.put("maxOfficers", ClanLevels.officers(clan.level(), cfg()));
            cj.put("colorsUnlocked", ClanLevels.colorsUnlocked(clan.level(), cfg()));
            cj.put("contract", ClanProgress.contractJson(c, clan, now));
            cj.put("feed", feed(c, clanId, 20));
            cj.put("discord", ClanDiscord.linked(c, clanId));
            cj.put("challenges", ClanChallenges.forClan(c, clanId, now));
            m.put("clan", cj);
        }
        return m;
    }

    private static Map<String, Object> clanJson(Connection c, Clan clan, long now) throws SQLException {
        Map<String, Object> cj = new LinkedHashMap<>();
        cj.put("id", clan.id());
        cj.put("tag", clan.tag());
        cj.put("name", clan.name());
        cj.put("description", clan.description());
        cj.put("recruiting", clan.recruiting());
        cj.put("createdAt", clan.createdAt());
        int points = seasonPoints(c, clan.id(), now);
        int active = ClanProgress.activeCount(c, clan.id(), now);
        cj.put("points", points);
        cj.put("memberCount", memberCount(c, clan.id()));
        // лига и рейтинг — по активным бойцам (docs/QUESTS_CLANS_SEASONS_PLAN.md §7.2)
        cj.put("active", active);
        cj.put("league", com.pwp.api.social.ClanActivity.league(active).id());
        cj.put("rating", com.pwp.api.social.ClanActivity.rating(points, active));
        cj.put("maxMembers", slots(clan));
        SocialConfig cfg = cfg();
        int level = clan.level();
        cj.put("levels", cfg.on(SocialConfig.CLAN_LEVELS));
        cj.put("xp", clan.xp());
        cj.put("level", level);
        cj.put("levelStart", ClanLevels.levelStart(level));
        cj.put("nextLevelAt", ClanLevels.nextLevelAt(level));
        cj.put("elo", clan.elo());
        cj.put("stars", ClanLevels.stars(prestigeXp(c, clan.id())));
        cj.put("tagColor", clan.tagColor());
        cj.put("tagStyle", shownStyle(clan).encode());
        cj.put("emblem", shownEmblem(clan).encode());
        cj.put("frozen", clan.frozen());
        // приватность клана (Privacy.clanRoster): состав и события всем (ALL) или только бойцам (CIRCLE)
        cj.put("rosterPrivacy", com.pwp.api.social.Privacy.clanRoster(clan.rosterPrivacy()).name());
        if (!clan.pendingTag().isEmpty()) {
            cj.put("pendingTag", clan.pendingTag());
            cj.put("pendingName", clan.pendingName());
        }
        return cj;
    }

    private static Map<String, Object> requestJson(Request r) {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("id", r.id());
        x.put("kind", r.kind());
        x.put("clanTag", r.tag());
        x.put("clanName", r.clanName());
        x.put("uuid", r.uuid());
        x.put("name", r.name());
        x.put("by", r.byName());
        x.put("createdAt", r.createdAt());
        x.put("message", r.message() == null ? "" : r.message());
        return x;
    }

    /** Теги кланов игроков (для Tab, чата, лобби). */
    public static Map<String, String> tags(Collection<String> uuids) throws SQLException {
        Map<String, String> out = new LinkedHashMap<>();
        if (uuids.isEmpty()) return out;
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT m.uuid, c.tag FROM clan_members m JOIN clans c "
                        + "ON c.id = m.clan_id WHERE c.disbanded = 0 AND m.uuid IN (" + marks(uuids.size()) + ")")) {
            int i = 1;
            for (String u : uuids) ps.setString(i++, u);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.put(rs.getString(1), rs.getString(2));
            }
        }
        return out;
    }

    /** Список/рейтинг кланов: тег, имя, бойцы, очки сезона, набор. Поиск — по тегу или имени. Без uuid. */
    public static List<Map<String, Object>> list(String query, int limit, long now) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        String q = query == null ? "" : query.trim();
        String sql = "SELECT c.*, "
                + "(SELECT COUNT(*) FROM clan_members m WHERE m.clan_id = c.id) AS members, "
                + "COALESCE((SELECT SUM(p.points) FROM clan_points p WHERE p.clan_id = c.id AND p.created_at > ?), 0) AS pts "
                + "FROM clans c WHERE c.disbanded = 0 "
                + (q.isEmpty() ? "" : "AND (c.tag LIKE ? OR c.name LIKE ?) ")
                + "ORDER BY pts DESC, members DESC, c.id";
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(sql)) {
            int i = 1;
            ps.setLong(i++, now - cfg().clanSeasonMs());
            if (!q.isEmpty()) {
                String like = "%" + q.replace("%", "").replace("_", "") + "%";
                ps.setString(i++, like);
                ps.setString(i, like);
            }
            Map<Long, Integer> activeOf = ClanProgress.activeByClan(c, now, 0);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> x = new LinkedHashMap<>();
                    int pts = rs.getInt("pts");
                    int active = activeOf.getOrDefault(rs.getLong("id"), 0);
                    x.put("tag", rs.getString("tag"));
                    x.put("name", rs.getString("name"));
                    x.put("members", rs.getInt("members"));
                    x.put("points", pts);
                    // рейтинг — очки сезона на активного бойца, лига — по числу активных (ClanActivity)
                    x.put("active", active);
                    x.put("league", com.pwp.api.social.ClanActivity.league(active).id());
                    x.put("rating", com.pwp.api.social.ClanActivity.rating(pts, active));
                    x.put("stars", ClanLevels.stars(rs.getLong("prestige_xp")));
                    x.put("recruiting", rs.getInt("recruiting") != 0);
                    x.put("createdAt", rs.getLong("created_at"));
                    x.put("level", ClanLevels.level(rs.getLong("xp")));
                    x.put("elo", rs.getInt("elo"));
                    x.put("tagColor", rs.getInt("tag_color"));
                    // вид как на странице клана: сайт рисует герб и тег в рейтинге
                    Clan clan = clan(rs);
                    x.put("maxMembers", slots(clan));
                    x.put("tagStyle", shownStyle(clan).encode());
                    x.put("emblem", shownEmblem(clan).encode());
                    out.add(x);
                }
            }
        }
        out.sort(java.util.Comparator.comparingInt((Map<String, Object> x) -> (Integer) x.get("rating"))
                .reversed()
                .thenComparing(java.util.Comparator.comparingInt((Map<String, Object> x) -> (Integer) x.get("points"))
                        .reversed()));
        List<Map<String, Object>> top = new ArrayList<>(out.subList(0, Math.min(out.size(), Math.max(1, Math.min(limit, 200)))));
        for (int p = 0; p < top.size(); p++) top.get(p).put("place", p + 1);
        return top;
    }

    /** Опыт престижа клана ({@link ClanLevels#stars}). */
    static long prestigeXp(Connection c, long clanId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT prestige_xp FROM clans WHERE id = ?")) {
            ps.setLong(1, clanId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    /** Публичная страница клана: состав (ники и роли), очки, журнал. Без uuid. */
    public static Map<String, Object> publicPage(String tag, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            Clan clan = clanByTag(c, tag);
            if (clan == null) return null;
            Map<String, Object> m = clanJson(c, clan, now);
            m.remove("id");
            List<Map<String, Object>> roster = new ArrayList<>();
            for (Member mem : members(c, clan.id())) {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("name", mem.name());
                x.put("role", mem.role().name());
                x.put("joinedAt", mem.joinedAt());
                roster.add(x);
            }
            m.put("roster", roster);
            List<Map<String, Object>> hist = feed(c, clan.id(), 30);
            for (Map<String, Object> x : hist) x.remove("id");
            m.put("history", hist);
            m.put("matchPoints", count(c, "SELECT COALESCE(SUM(points), 0) FROM clan_points WHERE clan_id = ? AND reason = 'match'", clan.id()));
            m.put("tournamentPoints", count(c, "SELECT COALESCE(SUM(points), 0) FROM clan_points WHERE clan_id = ? AND reason = 'tournament'", clan.id()));
            m.put("internalId", clan.id());
            return m;
        }
    }

    // ───────────────────────────── очки ─────────────────────────────

    /**
     * Очки кланам за матч: бойцы клана (≥ 2) в одной команде — {@link ClanRules#matchPoints}. Повторная запись того же
     * матча не удваивает (UNIQUE clan+reason+ref).
     *
     * @param teams uuid → команда (BLUE/RED) сыгравших людей
     */
    public static void addMatchPoints(Map<String, String> teams, String winner, long matchId, long now) throws SQLException {
        if (teams.isEmpty()) return;
        Map<String, Long> clanOf = new LinkedHashMap<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT uuid, clan_id FROM clan_members WHERE uuid IN (" + marks(teams.size()) + ")")) {
            int i = 1;
            for (String u : teams.keySet()) ps.setString(i++, u);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) clanOf.put(rs.getString(1), rs.getLong(2));
            }
            // клан → команда → сколько бойцов
            Map<Long, Map<String, Integer>> together = new LinkedHashMap<>();
            for (Map.Entry<String, Long> e : clanOf.entrySet()) {
                String team = teams.get(e.getKey());
                together.computeIfAbsent(e.getValue(), k -> new LinkedHashMap<>()).merge(team, 1, Integer::sum);
            }
            for (Map.Entry<Long, Map<String, Integer>> e : together.entrySet()) {
                int best = 0;
                for (Map.Entry<String, Integer> t : e.getValue().entrySet()) {
                    best = Math.max(
                            best,
                            ClanRules.matchPoints(
                                    t.getValue(),
                                    t.getKey().equalsIgnoreCase(winner),
                                    cfg().get(SocialConfig.CLAN_WIN_POINTS),
                                    cfg().get(SocialConfig.CLAN_LOSS_POINTS)));
                }
                if (best <= 0) continue;
                update(
                        c,
                        "INSERT IGNORE INTO clan_points (clan_id, points, reason, ref, created_at) VALUES (?, ?, 'match', ?, ?)",
                        e.getKey(),
                        best,
                        String.valueOf(matchId),
                        now);
            }
        }
    }

    /** Очки клану за турнир (место {@link ClanRules#tournamentPoints}); повтор той же пары клан+турнир — no-op. */
    public static void addTournamentPoints(long clanId, long tournamentId, int place, long now) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            update(
                    c,
                    "INSERT IGNORE INTO clan_points (clan_id, points, reason, ref, created_at) VALUES (?, ?, 'tournament', ?, ?)",
                    clanId,
                    ClanRules.tournamentPoints(place),
                    "t" + tournamentId,
                    now);
            history(c, clanId, "tournament", "", "#" + place, String.valueOf(place), now);
            ClanProgress.addXp(c, clanId, ClanRules.tournamentPoints(place) * ClanLevels.TOURNAMENT_XP_PER_POINT, now);
        }
    }

    // ───────────────────────────── служебное ─────────────────────────────

    private static void setCooldown(Connection c, String uuid, long now) throws SQLException {
        update(c, "REPLACE INTO clan_cooldowns (uuid, left_at) VALUES (?, ?)", uuid, now);
    }

    static void history(Connection c, long clanId, String kind, String actor, String target, long now)
            throws SQLException {
        history(c, clanId, kind, actor, target, "", now);
    }

    /** Запись журнала клана; {@code detail} — число/доп. сведения события (уровень, вид задания, счёт). */
    static void history(Connection c, long clanId, String kind, String actor, String target, String detail, long now)
            throws SQLException {
        update(
                c,
                "INSERT INTO clan_history (clan_id, kind, actor, target, detail, created_at) VALUES (?, ?, ?, ?, ?, ?)",
                clanId,
                kind,
                clip(actor, 32),
                clip(target, 32),
                clip(detail, 64),
                now);
        if (SYSTEM_LINES.contains(kind) && cfg().on(SocialConfig.CLAN_CHAT)) {
            // заметные события — ещё и строкой в чат клана: её покажут все серверы (мод — pwp_core.clan.feed.<kind>; текст «вид|кто|кого|число»)
            update(
                    c,
                    "INSERT INTO clan_chat (clan_id, uuid, name, text, created_at, source) VALUES (?, '', '', ?, ?, 'sys')",
                    clanId,
                    clip(kind + "|" + nz(actor) + "|" + nz(target) + "|" + nz(detail), ClanRules.CHAT_MAX),
                    now);
        }
    }

    /** События журнала, которые идут и в чат клана системной строкой ({@code source = sys}). */
    static final Set<String> SYSTEM_LINES = Set.of(
            "join", "leave", "kick", "promote", "promote_deputy", "transfer", "leader_auto_transfer", "motd",
            "level_up", "quest_done", "contract_chosen", "contract_tier", "prestige_star", "challenge_sent", "challenge_got", "challenge_accepted", "challenge_declined",
            "challenge_won", "challenge_lost", "discord_linked", "tournament", "admin_kick", "admin_role",
            "admin_set_leader", "admin_freeze", "admin_unfreeze", "admin_rename");

    /** События, которые не уходят в канал Discord клана: модерация и внутренние дела офицеров. */
    public static boolean discordHidden(String kind) {
        return kind == null
                || kind.startsWith("admin_")
                || kind.equals("mute")
                || kind.equals("unmute")
                || kind.equals("settings")
                || kind.equals("privacy");
    }

    /** Действующие муты клана: uuid → до (мс). */
    static Map<String, Long> mutes(Connection c, long clanId, long now) throws SQLException {
        Map<String, Long> out = new LinkedHashMap<>();
        try (PreparedStatement ps =
                c.prepareStatement("SELECT uuid, until_at FROM clan_mutes WHERE clan_id = ? AND until_at > ?")) {
            bind(ps, new Object[] {clanId, now});
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.put(rs.getString(1), rs.getLong(2));
            }
        }
        return out;
    }

    /**
     * Журнал клана для офицеров ({@link Action#VIEW_JOURNAL}): до {@link ClanRules#JOURNAL_MAX} записей. Отказ —
     * {@code error} в ответе.
     */
    public static Map<String, Object> journal(String uuid) throws SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        try (Connection c = DatabaseManager.getConnection()) {
            long clanId = clanOf(c, uuid);
            String deny = ClanRules.deny(Action.VIEW_JOURNAL, clanId == 0 ? null : roleOf(c, uuid, clanId), null);
            if (deny != null) {
                m.put("error", deny);
                return m;
            }
            m.put("entries", feed(c, clanId, ClanRules.JOURNAL_MAX));
        }
        return m;
    }

    private static String nz(String s) {
        return s == null ? "" : s.replace("|", "/");
    }

    /** Лента клана: последние события (новые первыми). Без uuid. */
    static List<Map<String, Object>> feed(Connection c, long clanId, int limit) throws SQLException {
        List<Map<String, Object>> hist = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT id, kind, actor, target, detail, created_at FROM clan_history WHERE clan_id = ? "
                        + "ORDER BY id DESC LIMIT ?")) {
            ps.setLong(1, clanId);
            ps.setInt(2, Math.max(1, Math.min(limit, 100)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> x = new LinkedHashMap<>();
                    x.put("id", rs.getLong(1));
                    x.put("kind", rs.getString(2));
                    x.put("actor", rs.getString(3));
                    x.put("target", rs.getString(4));
                    x.put("detail", rs.getString(5));
                    x.put("at", rs.getLong(6));
                    hist.add(x);
                }
            }
        }
        return hist;
    }

    /** События журнала всех кланов после id — для ленты Discord (бот). */
    public static List<Map<String, Object>> historyFeed(long after, int limit) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT h.id, h.clan_id, c.tag, h.kind, h.actor, h.target, h.detail, h.created_at "
                                + "FROM clan_history h JOIN clans c ON c.id = h.clan_id WHERE h.id > ? "
                                + "ORDER BY h.id LIMIT ?")) {
            ps.setLong(1, after);
            ps.setInt(2, Math.max(1, Math.min(limit, 200)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> x = new LinkedHashMap<>();
                    x.put("id", rs.getLong(1));
                    x.put("clanId", rs.getLong(2));
                    x.put("tag", rs.getString(3));
                    x.put("kind", rs.getString(4));
                    x.put("actor", rs.getString(5));
                    x.put("target", rs.getString(6));
                    x.put("detail", rs.getString(7));
                    x.put("at", rs.getLong(8));
                    out.add(x);
                }
            }
        }
        return out;
    }

    public static long lastHistoryId() throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT COALESCE(MAX(id), 0) FROM clan_history");
                ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        }
    }

    /** Цвет тега (заместитель+): номер палитры {@link ClanLevels#TAG_COLORS}, открытый уровнем клана. */
    public static synchronized String setColor(String uuid, int color) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            long clanId = clanOf(c, uuid);
            String deny = ClanRules.deny(Action.SET_COLOR, clanId == 0 ? null : roleOf(c, uuid, clanId), null);
            if (deny != null) return deny;
            Clan clan = clanById(c, clanId);
            if (!ClanLevels.colorAllowed(color, clan.level(), cfg())) return "color_locked";
            update(c, "UPDATE clans SET tag_color = ? WHERE id = ?", color, clanId);
            return null;
        }
    }

    /**
     * Вид тега (заместитель+, то же право, что цвет): строка {@link TagStyle#encode}, проверка открытий — {@link
     * TagStyle#deny}. Первый цвет пишется и в {@code tag_color} — его читают места, где тег одним цветом.
     */
    public static synchronized String setStyle(String uuid, String raw) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            long clanId = clanOf(c, uuid);
            String deny = ClanRules.deny(Action.SET_COLOR, clanId == 0 ? null : roleOf(c, uuid, clanId), null);
            if (deny != null) return deny;
            Clan clan = clanById(c, clanId);
            TagStyle st = TagStyle.parse(raw, -1);
            if (raw == null || !st.encode().equalsIgnoreCase(raw.trim())) return "style_bad";
            String no = TagStyle.deny(st, clan.level(), cfg(), false, false, true);
            if (no != null) return no;
            update(c, "UPDATE clans SET tag_style = ?, tag_color = ? WHERE id = ?", st.encode(), st.legacyColor(), clanId);
            return null;
        }
    }

    /** Герб клана (заместитель+): строка {@link ClanEmblem#encode}, проверка — {@link ClanEmblem#deny}. */
    public static synchronized String setEmblem(String uuid, String raw) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            long clanId = clanOf(c, uuid);
            String deny = ClanRules.deny(Action.SET_COLOR, clanId == 0 ? null : roleOf(c, uuid, clanId), null);
            if (deny != null) return deny;
            Clan clan = clanById(c, clanId);
            ClanEmblem e = ClanEmblem.parse(raw);
            if (raw == null || !e.encode().equals(raw.trim().toLowerCase(java.util.Locale.ROOT))) return "emblem_bad";
            String no = ClanEmblem.deny(e, clan.level(), cfg());
            if (no != null) return no;
            update(c, "UPDATE clans SET emblem = ? WHERE id = ?", e.encode(), clanId);
            return null;
        }
    }

    /** Тег и цвет тега игроков: uuid → {t, c, s}. */
    public static Map<String, Map<String, Object>> tagInfo(Collection<String> uuids) throws SQLException {
        Map<String, Map<String, Object>> out = new LinkedHashMap<>();
        if (uuids.isEmpty()) return out;
        boolean levels = cfg().on(SocialConfig.CLAN_LEVELS);
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT m.uuid, c.tag, c.tag_color, c.xp, c.tag_style FROM clan_members m "
                        + "JOIN clans c ON c.id = m.clan_id WHERE c.disbanded = 0 AND m.uuid IN (" + marks(uuids.size()) + ")")) {
            int i = 1;
            for (String u : uuids) ps.setString(i++, u);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> x = new LinkedHashMap<>();
                    x.put("t", rs.getString(2));
                    int color = rs.getInt(3);
                    // уровень мог упасть ниже цвета (выключили уровни/поменяли пороги) — показываем только открытый
                    if (levels && !ClanLevels.colorAllowed(color, ClanLevels.level(rs.getLong(4)), cfg())) color = 0;
                    x.put("c", color);
                    // вид тега (градиент, рамка): застывший кадр в Tab и чате рисует мод
                    x.put("s", TagStyle.shown(rs.getString(5), color, ClanLevels.level(rs.getLong(4)), cfg(), false, false, true)
                            .encode());
                    out.put(rs.getString(1), x);
                }
            }
        }
        return out;
    }

    static String nick(Connection c, String uuid) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT nickname FROM players WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : "?";
            }
        }
    }

    static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) : s;
    }

    static String marks(int n) {
        return String.join(",", Collections.nCopies(n, "?"));
    }

    static int count(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, args);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    static int update(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, args);
            return ps.executeUpdate();
        }
    }

    static void bind(PreparedStatement ps, Object[] args) throws SQLException {
        for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
    }
}
