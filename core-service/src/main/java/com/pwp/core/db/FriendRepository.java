package com.pwp.core.db;

import com.pwp.api.social.FriendRules;
import com.pwp.api.social.SocialConfig;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Друзья в БД core ({@code docs/SOCIAL_PLAN.md} §6.2): дружба (одна строка на пару), заявки, блок-лист, личные
 * сообщения, «Недавние» (соигроки последних матчей). Правила — {@link FriendRules}; изменения — {@code synchronized}.
 * Действия возвращают код отказа ({@code pwp_core.friend.deny.<код>} в моде) или null.
 */
public final class FriendRepository {
    private FriendRepository() {}

    public record Friend(String uuid, String name, long since) {}

    public record Req(long id, String from, String fromName, String to, String toName, long createdAt) {}

    /** ЛС; {@code source} — откуда: пусто — игра, {@code site}, {@code launcher} (волна 3Б). */
    public record Dm(long id, String from, String fromName, String to, String text, long createdAt, String source) {}

    private static SocialConfig cfg() {
        return SocialConfigStore.get();
    }

    private static String n(String uuid) {
        return FriendRules.norm(uuid);
    }

    // ───────────────────────────── чтение ─────────────────────────────

    static boolean areFriends(Connection c, String a, String b) throws SQLException {
        String[] p = FriendRules.pair(a, b);
        return ClanRepository.count(c, "SELECT COUNT(*) FROM friend_pairs WHERE uuid_a = ? AND uuid_b = ?", p[0], p[1]) > 0;
    }

    /** Кто-то из двоих заблокировал другого. */
    static boolean blockedEither(Connection c, String a, String b) throws SQLException {
        return ClanRepository.count(
                        c,
                        "SELECT COUNT(*) FROM player_blocks WHERE (uuid = ? AND blocked_uuid = ?) OR (uuid = ? AND blocked_uuid = ?)",
                        n(a),
                        n(b),
                        n(b),
                        n(a))
                > 0;
    }

    public static boolean blockedEither(String a, String b) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            return blockedEither(c, a, b);
        }
    }

    static int friendCount(Connection c, String uuid) throws SQLException {
        return ClanRepository.count(
                c, "SELECT COUNT(*) FROM friend_pairs WHERE uuid_a = ? OR uuid_b = ?", n(uuid), n(uuid));
    }

    static List<Friend> friends(Connection c, String uuid) throws SQLException {
        List<Friend> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT IF(f.uuid_a = ?, f.uuid_b, f.uuid_a) AS other, f.since, COALESCE(p.nickname, '?') AS nick "
                        + "FROM friend_pairs f LEFT JOIN players p ON p.uuid = IF(f.uuid_a = ?, f.uuid_b, f.uuid_a) "
                        + "WHERE f.uuid_a = ? OR f.uuid_b = ? ORDER BY nick")) {
            String u = n(uuid);
            ClanRepository.bind(ps, new Object[] {u, u, u, u});
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(new Friend(rs.getString(1), rs.getString(3), rs.getLong(2)));
            }
        }
        return out;
    }

    /** uuid друзей игрока (для фильтров ленты и бонуса «вместе»). */
    public static Set<String> friendIds(String uuid) throws SQLException {
        Set<String> out = new LinkedHashSet<>();
        try (Connection c = DatabaseManager.getConnection()) {
            for (Friend f : friends(c, uuid)) out.add(f.uuid());
        }
        return out;
    }

    /** Друзья многих игроков сразу: uuid → uuid друзей (для серверов: бонус «вместе», фильтр ленты). */
    public static Map<String, Set<String>> friendIds(Collection<String> uuids) throws SQLException {
        Map<String, Set<String>> out = new LinkedHashMap<>();
        if (uuids.isEmpty()) return out;
        Set<String> want = new LinkedHashSet<>();
        for (String u : uuids) want.add(n(u));
        String marks = ClanRepository.marks(want.size());
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT uuid_a, uuid_b FROM friend_pairs WHERE uuid_a IN ("
                        + marks + ") OR uuid_b IN (" + marks + ")")) {
            int i = 1;
            for (String u : want) ps.setString(i++, u);
            for (String u : want) ps.setString(i++, u);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String a = rs.getString(1), b = rs.getString(2);
                    if (want.contains(a)) out.computeIfAbsent(a, k -> new LinkedHashSet<>()).add(b);
                    if (want.contains(b)) out.computeIfAbsent(b, k -> new LinkedHashSet<>()).add(a);
                }
            }
        }
        return out;
    }

    /** Кого игрок заблокировал (uuid). */
    public static Set<String> blockedBy(String uuid) throws SQLException {
        Set<String> out = new LinkedHashSet<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT blocked_uuid FROM player_blocks WHERE uuid = ?")) {
            ps.setString(1, n(uuid));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(rs.getString(1));
            }
        }
        return out;
    }

    private static List<Req> requests(Connection c, String where, Object... args) throws SQLException {
        List<Req> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT r.id, r.from_uuid, COALESCE(a.nickname, '?'), r.to_uuid, COALESCE(b.nickname, '?'), r.created_at "
                        + "FROM friend_requests r LEFT JOIN players a ON a.uuid = r.from_uuid "
                        + "LEFT JOIN players b ON b.uuid = r.to_uuid WHERE r.created_at > ? AND "
                        + where + " ORDER BY r.id DESC LIMIT 100")) {
            Object[] all = new Object[args.length + 1];
            all[0] = System.currentTimeMillis() - cfg().friendRequestTtlMs();
            System.arraycopy(args, 0, all, 1, args.length);
            ClanRepository.bind(ps, all);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new Req(
                            rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                            rs.getLong(6)));
                }
            }
        }
        return out;
    }

    // ───────────────────────────── заявки ─────────────────────────────

    /** Итог заявки: отказ, стали ли друзьями сразу (встречная), кому сообщить. */
    public record Requested(String deny, boolean accepted, String target, String targetName) {}

    /** Заявка по uuid цели. Встречная заявка цели — сразу дружба. */
    public static synchronized Requested request(String from, String to, boolean targetIsBot, long now)
            throws SQLException {
        String f = n(from), t = n(to);
        try (Connection c = DatabaseManager.getConnection()) {
            String tn = ClanRepository.nick(c, t);
            if ("?".equals(tn)) return new Requested("not_found", false, t, tn);
            purge(c, now);
            if (!areFriends(c, f, t) && !blockedEither(c, f, t) && !requests(c, "r.from_uuid = ? AND r.to_uuid = ?", t, f).isEmpty()) {
                String deny = FriendRules.acceptDeny(false, friendCount(c, f), friendCount(c, t), cfg());
                if (deny != null) return new Requested(deny, false, t, tn);
                makeFriends(c, f, t, now);
                return new Requested(null, true, t, tn);
            }
            String deny = FriendRules.requestDeny(
                    f,
                    t,
                    targetIsBot,
                    areFriends(c, f, t),
                    blockedEither(c, f, t),
                    friendCount(c, f),
                    friendCount(c, t),
                    requests(c, "r.from_uuid = ?", f).size(),
                    !requests(c, "r.from_uuid = ? AND r.to_uuid = ?", f, t).isEmpty(),
                    cfg());
            // приватность цели (Privacy.FRIEND_REQUESTS): встречная заявка выше — её цель уже сама позвала
            if (deny == null) deny = PrivacyRepository.deny(f, t, com.pwp.api.social.Privacy.Field.FRIEND_REQUESTS);
            if (deny != null) return new Requested(deny, false, t, tn);
            ClanRepository.update(c, "DELETE FROM friend_requests WHERE from_uuid = ? AND to_uuid = ?", f, t);
            ClanRepository.update(
                    c, "INSERT INTO friend_requests (from_uuid, to_uuid, created_at) VALUES (?, ?, ?)", f, t, now);
            return new Requested(null, false, t, tn);
        }
    }

    /** Ответ на входящую заявку от {@code from}: принять или отклонить. */
    public static synchronized String answer(String uuid, String from, boolean accept, long now) throws SQLException {
        String me = n(uuid), f = n(from);
        try (Connection c = DatabaseManager.getConnection()) {
            if (requests(c, "r.from_uuid = ? AND r.to_uuid = ?", f, me).isEmpty()) return "expired";
            if (accept) {
                String deny = FriendRules.acceptDeny(blockedEither(c, me, f), friendCount(c, me), friendCount(c, f), cfg());
                if (deny != null) return deny;
                makeFriends(c, me, f, now);
            } else {
                ClanRepository.update(c, "DELETE FROM friend_requests WHERE from_uuid = ? AND to_uuid = ?", f, me);
            }
            return null;
        }
    }

    /** Отозвать свою заявку. */
    public static synchronized String cancel(String uuid, String to) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            int n = ClanRepository.update(c, "DELETE FROM friend_requests WHERE from_uuid = ? AND to_uuid = ?", n(uuid), n(to));
            return n > 0 ? null : "expired";
        }
    }

    private static void makeFriends(Connection c, String a, String b, long now) throws SQLException {
        String[] p = FriendRules.pair(a, b);
        ClanRepository.update(c, "INSERT IGNORE INTO friend_pairs (uuid_a, uuid_b, since) VALUES (?, ?, ?)", p[0], p[1], now);
        ClanRepository.update(
                c,
                "DELETE FROM friend_requests WHERE (from_uuid = ? AND to_uuid = ?) OR (from_uuid = ? AND to_uuid = ?)",
                a,
                b,
                b,
                a);
    }

    private static void purge(Connection c, long now) throws SQLException {
        ClanRepository.update(c, "DELETE FROM friend_requests WHERE created_at <= ?", now - cfg().friendRequestTtlMs());
    }

    /** Удалить из друзей. */
    public static synchronized String remove(String uuid, String friend) throws SQLException {
        String[] p = FriendRules.pair(uuid, friend);
        try (Connection c = DatabaseManager.getConnection()) {
            int n = ClanRepository.update(c, "DELETE FROM friend_pairs WHERE uuid_a = ? AND uuid_b = ?", p[0], p[1]);
            return n > 0 ? null : "not_friends";
        }
    }

    /** Заблокировать: снимает дружбу и заявки в обе стороны. */
    public static synchronized String block(String uuid, String target, long now) throws SQLException {
        String me = n(uuid), t = n(target);
        try (Connection c = DatabaseManager.getConnection()) {
            if ("?".equals(ClanRepository.nick(c, t))) return "not_found";
            int count = ClanRepository.count(c, "SELECT COUNT(*) FROM player_blocks WHERE uuid = ?", me);
            String deny = FriendRules.blockDeny(me, t, count);
            if (deny != null) return deny;
            String[] p = FriendRules.pair(me, t);
            ClanRepository.update(c, "DELETE FROM friend_pairs WHERE uuid_a = ? AND uuid_b = ?", p[0], p[1]);
            ClanRepository.update(
                    c,
                    "DELETE FROM friend_requests WHERE (from_uuid = ? AND to_uuid = ?) OR (from_uuid = ? AND to_uuid = ?)",
                    me,
                    t,
                    t,
                    me);
            ClanRepository.update(
                    c, "INSERT IGNORE INTO player_blocks (uuid, blocked_uuid, created_at) VALUES (?, ?, ?)", me, t, now);
            return null;
        }
    }

    public static synchronized String unblock(String uuid, String target) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            int n = ClanRepository.update(c, "DELETE FROM player_blocks WHERE uuid = ? AND blocked_uuid = ?", n(uuid), n(target));
            return n > 0 ? null : "not_blocked";
        }
    }

    // ───────────────────────────── ЛС ─────────────────────────────

    /** Итог ЛС: отказ или id сообщения. */
    public record Sent(String deny, long id) {}

    /** ЛС другу (текст уже прошёл фильтр чата на сервере игрока). */
    public static Sent dm(String from, String fromName, String to, String text, long now) throws SQLException {
        return dm(from, fromName, to, text, "", now);
    }

    /** То же с источником ({@code site}/{@code launcher} — текст уже прошёл {@code OffGameChat}). */
    public static synchronized Sent dm(String from, String fromName, String to, String text, String source, long now)
            throws SQLException {
        String f = n(from), t = n(to);
        String clean = text == null ? "" : text.replaceAll("\\p{Cntrl}", " ").trim();
        try (Connection c = DatabaseManager.getConnection()) {
            String deny = FriendRules.dmDeny(areFriends(c, f, t), blockedEither(c, f, t), clean, cfg());
            // приватность получателя (Privacy.MESSAGES): «никто» — ЛС закрыты и друзьям
            if (deny == null && PrivacyRepository.deny(f, t, com.pwp.api.social.Privacy.Field.MESSAGES) != null)
                deny = "dm_privacy";
            if (deny != null) return new Sent(deny, 0);
            long id;
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO direct_messages (from_uuid, to_uuid, from_name, text, created_at, source) VALUES (?, ?, ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                ClanRepository.bind(ps, new Object[] {
                    f, t, ClanRepository.clip(fromName, 16), clean, now, source == null ? "" : source
                });
                ps.executeUpdate();
                try (ResultSet rs = ps.getGeneratedKeys()) {
                    rs.next();
                    id = rs.getLong(1);
                }
            }
            trimPair(c, f, t);
            return new Sent(null, id);
        }
    }

    /** Хранить последние {@link FriendRules#DM_KEEP} сообщений пары. */
    private static void trimPair(Connection c, String a, String b) throws SQLException {
        long cut = 0;
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT id FROM direct_messages WHERE (from_uuid = ? AND to_uuid = ?) OR (from_uuid = ? AND to_uuid = ?) "
                        + "ORDER BY id DESC LIMIT 1 OFFSET " + FriendRules.DM_KEEP)) {
            ClanRepository.bind(ps, new Object[] {a, b, b, a});
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) cut = rs.getLong(1);
            }
        }
        if (cut > 0) {
            ClanRepository.update(
                    c,
                    "DELETE FROM direct_messages WHERE id <= ? AND ((from_uuid = ? AND to_uuid = ?) OR "
                            + "(from_uuid = ? AND to_uuid = ?))",
                    cut,
                    a,
                    b,
                    b,
                    a);
        }
    }

    /** Переписка двоих (старые первыми). */
    public static List<Dm> history(String a, String b, int limit) throws SQLException {
        List<Dm> out = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "SELECT * FROM direct_messages WHERE (from_uuid = ? AND to_uuid = ?) OR (from_uuid = ? AND to_uuid = ?) "
                                + "ORDER BY id DESC LIMIT ?")) {
            ClanRepository.bind(ps, new Object[] {n(a), n(b), n(b), n(a), Math.max(1, Math.min(limit, FriendRules.DM_KEEP))});
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(dm(rs));
            }
        }
        java.util.Collections.reverse(out);
        return out;
    }

    /** Новые ЛС адресатам после id (опрос серверов). */
    public static List<Dm> dmFeed(Collection<String> to, long after) throws SQLException {
        List<Dm> out = new ArrayList<>();
        if (to.isEmpty()) return out;
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT * FROM direct_messages WHERE id > ? AND to_uuid IN ("
                        + ClanRepository.marks(to.size()) + ") ORDER BY id LIMIT 200")) {
            ps.setLong(1, after);
            int i = 2;
            for (String u : to) ps.setString(i++, n(u));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(dm(rs));
            }
        }
        return out;
    }

    public static long lastDmId() throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT COALESCE(MAX(id), 0) FROM direct_messages");
                ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        }
    }

    private static Dm dm(ResultSet rs) throws SQLException {
        return new Dm(
                rs.getLong("id"),
                rs.getString("from_uuid"),
                rs.getString("from_name"),
                rs.getString("to_uuid"),
                rs.getString("text"),
                rs.getLong("created_at"),
                rs.getString("source") == null ? "" : rs.getString("source"));
    }

    // ───────────────────────────── сводка ─────────────────────────────

    /**
     * Всё для экрана «Друзья»: друзья (со статусом из {@code Presence} — заполняет вызывающий), заявки входящие и
     * исходящие, блок-лист, «Недавние».
     */
    public static Map<String, Object> me(String uuid) throws SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        String me = n(uuid);
        try (Connection c = DatabaseManager.getConnection()) {
            List<Map<String, Object>> fl = new ArrayList<>();
            for (Friend f : friends(c, me)) {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("uuid", f.uuid());
                x.put("name", f.name());
                x.put("since", f.since());
                x.put("lastJoin", lastJoin(c, f.uuid()));
                fl.add(x);
            }
            m.put("friends", fl);
            m.put("incoming", reqJson(requests(c, "r.to_uuid = ?", me), true));
            m.put("outgoing", reqJson(requests(c, "r.from_uuid = ?", me), false));
            List<Map<String, Object>> bl = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT b.blocked_uuid, COALESCE(p.nickname, '?') FROM player_blocks b LEFT JOIN players p "
                            + "ON p.uuid = b.blocked_uuid WHERE b.uuid = ? ORDER BY b.created_at DESC LIMIT 200")) {
                ps.setString(1, me);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) bl.add(Map.of("uuid", rs.getString(1), "name", rs.getString(2)));
                }
            }
            m.put("blocked", bl);
            m.put("recent", recent(c, me));
        }
        return m;
    }

    private static long lastJoin(Connection c, String uuid) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT last_join FROM players WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next() || rs.getTimestamp(1) == null) return 0;
                return rs.getTimestamp(1).getTime();
            }
        }
    }

    private static List<Map<String, Object>> reqJson(List<Req> reqs, boolean incoming) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Req r : reqs) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("uuid", incoming ? r.from() : r.to());
            x.put("name", incoming ? r.fromName() : r.toName());
            x.put("at", r.createdAt());
            out.add(x);
        }
        return out;
    }

    /** Соигроки последних {@link FriendRules#RECENT_MATCHES} матчей (без себя, друзей и болванчиков). */
    static List<Map<String, Object>> recent(Connection c, String me) throws SQLException {
        List<Long> matches = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT DISTINCT match_id FROM match_players WHERE uuid = ? ORDER BY match_id DESC LIMIT "
                        + FriendRules.RECENT_MATCHES)) {
            ps.setString(1, me);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) matches.add(rs.getLong(1));
            }
        }
        List<Map<String, Object>> out = new ArrayList<>();
        if (matches.isEmpty()) return out;
        Set<String> friends = new LinkedHashSet<>();
        for (Friend f : friends(c, me)) friends.add(f.uuid());
        String myTeamSql = "(SELECT team FROM match_players x WHERE x.match_id = mp.match_id AND x.uuid = ? LIMIT 1)";
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT mp.uuid, COALESCE(p.nickname, '?') AS nick, MAX(mp.match_id) AS last, "
                        + "MAX(mp.team = " + myTeamSql + ") AS ally FROM match_players mp "
                        + "LEFT JOIN players p ON p.uuid = mp.uuid WHERE mp.match_id IN ("
                        + ClanRepository.marks(matches.size()) + ") AND mp.uuid <> ? "
                        + "GROUP BY mp.uuid, nick ORDER BY ally DESC, last DESC LIMIT " + (FriendRules.RECENT_MAX * 2))) {
            int i = 1;
            ps.setString(i++, me);
            for (Long id : matches) ps.setLong(i++, id);
            ps.setString(i, me);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next() && out.size() < FriendRules.RECENT_MAX) {
                    String u = rs.getString(1), nick = rs.getString(2);
                    if (friends.contains(u) || nick.startsWith("BOT_") || "?".equals(nick)) continue;
                    Map<String, Object> x = new LinkedHashMap<>();
                    x.put("uuid", u);
                    x.put("name", nick);
                    x.put("ally", rs.getInt(4) > 0);
                    out.add(x);
                }
            }
        }
        return out;
    }
}
