package com.pwp.core.db;

import com.pwp.api.social.FriendRules;
import com.pwp.api.social.Privacy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Приватность в БД core: настройки игрока ({@code player_privacy}, правило — {@link Privacy}) и кем приходится один
 * игрок другому (друг, соклановец, друг друга). Все проверки «можно ли» — {@link #deny}/{@link #allows}: заявки в
 * друзья, ЛС, приглашения в пати и клан, профиль и «в сети». Настройки кэшируются в памяти (core один; запись
 * обновляет кэш).
 */
public final class PrivacyRepository {
    private static final Logger LOG = LoggerFactory.getLogger(PrivacyRepository.class);
    /** Сколько игроков держать в кэше настроек; остальных читаем из БД заново. */
    private static final int CACHE_MAX = 10_000;

    /**
     * Кэш настроек — LRU (тот же приём, что {@code MultiAccounts.JOIN_SEEN}): раньше был ConcurrentHashMap без
     * вытеснения и рос на каждого уникального игрока (и на каждый uuid из запроса) за весь аптайм core. Порядок
     * доступа меняет карту и на get, поэтому вся карта под synchronizedMap; операции те же, что были (get/put/clear).
     */
    private static final Map<String, Privacy.Settings> CACHE =
            Collections.synchronizedMap(new LinkedHashMap<>(256, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Privacy.Settings> e) {
                    return size() > CACHE_MAX;
                }
            });

    private PrivacyRepository() {}

    /** Шов для тестов без БД: настройки и связь задаются руками. */
    public interface Source {
        Privacy.Settings settings(String uuid) throws Exception;

        Privacy.Relation relation(String viewer, String owner) throws Exception;
    }

    public static final Source DB = new Source() {
        @Override
        public Privacy.Settings settings(String uuid) throws SQLException {
            return load(uuid);
        }

        @Override
        public Privacy.Relation relation(String viewer, String owner) throws SQLException {
            return dbRelation(viewer, owner);
        }
    };

    public static volatile Source source = DB;

    /** Настройки игрока; ошибка БД — по умолчанию (в лог). */
    public static Privacy.Settings get(String uuid) {
        String u = FriendRules.norm(uuid);
        if (u.isEmpty()) return Privacy.DEFAULT;
        if (source != DB) {
            try {
                return source.settings(u);
            } catch (Exception e) {
                LOG.warn("Приватность {} не прочитана", u, e);
                return Privacy.DEFAULT;
            }
        }
        Privacy.Settings s = CACHE.get(u);
        if (s != null) return s;
        try {
            s = load(u);
            CACHE.put(u, s);
            return s;
        } catch (Exception e) {
            LOG.warn("Приватность {} не прочитана", u, e);
            return Privacy.DEFAULT;
        }
    }

    private static Privacy.Settings load(String uuid) throws SQLException {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement("SELECT settings FROM player_privacy WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Privacy.parse(rs.getString(1)) : Privacy.DEFAULT;
            }
        }
    }

    /** Записать одно поле. Отказ — код ({@code bad_target} — нет такого поля или ответа), иначе null. */
    public static synchronized String set(String uuid, String key, String value, long now) throws SQLException {
        String u = FriendRules.norm(uuid);
        Privacy.Field f = Privacy.Field.byKey(key);
        Privacy.Settings next = f == null ? null : load(u).with(f, Privacy.audience(value));
        if (next == null) return "bad_target";
        try (Connection c = DatabaseManager.getConnection()) {
            ClanRepository.update(
                    c,
                    "INSERT INTO player_privacy (uuid, settings, updated_at) VALUES (?, ?, ?) "
                            + "ON DUPLICATE KEY UPDATE settings = VALUES(settings), updated_at = VALUES(updated_at)",
                    u,
                    next.encode(),
                    now);
        }
        CACHE.put(u, next);
        return null;
    }

    /** Кем {@code viewer} приходится {@code owner}; пустой смотрящий (без входа) — чужой. */
    public static Privacy.Relation relation(String viewer, String owner) {
        String v = FriendRules.norm(viewer), o = FriendRules.norm(owner);
        if (v.isEmpty()) return Privacy.Relation.STRANGER;
        if (v.equals(o)) return Privacy.Relation.SELF;
        try {
            return source.relation(v, o);
        } catch (Exception e) {
            LOG.warn("Связь {} → {} не прочитана", v, o, e);
            return Privacy.Relation.STRANGER;
        }
    }

    private static Privacy.Relation dbRelation(String v, String o) throws SQLException {
        try (Connection c = DatabaseManager.getConnection()) {
            boolean friend = FriendRepository.areFriends(c, v, o);
            boolean clan = !friend
                    && ClanRepository.count(
                                    c,
                                    "SELECT COUNT(*) FROM clan_members a JOIN clan_members b ON a.clan_id = b.clan_id "
                                            + "WHERE LOWER(a.uuid) = ? AND LOWER(b.uuid) = ?",
                                    v,
                                    o)
                            > 0;
            boolean fof = !friend && !clan && friendOfFriend(c, v, o);
            return Privacy.relation(false, friend, clan, fof);
        }
    }

    /** Есть общий друг. */
    private static boolean friendOfFriend(Connection c, String v, String o) throws SQLException {
        return ClanRepository.count(
                        c,
                        "SELECT COUNT(*) FROM "
                                + "(SELECT IF(uuid_a = ?, uuid_b, uuid_a) AS x FROM friend_pairs WHERE uuid_a = ? OR uuid_b = ?) mv "
                                + "JOIN (SELECT IF(uuid_a = ?, uuid_b, uuid_a) AS x FROM friend_pairs WHERE uuid_a = ? OR uuid_b = ?) mo "
                                + "ON mv.x = mo.x",
                        v,
                        v,
                        v,
                        o,
                        o,
                        o)
                > 0;
    }

    /** Разрешено ли {@code viewer} поле {@code f} владельца {@code owner}. */
    public static boolean allows(String viewer, String owner, Privacy.Field f) {
        Privacy.Settings s = get(owner);
        // «все» разрешает без запроса связи — частый случай не трогает БД
        if (s.get(f) == Privacy.Audience.ALL) return true;
        return Privacy.allows(s, f, relation(viewer, owner));
    }

    /** Отказ действия {@code actor} над {@code target} ({@link Privacy#DENY}) или null. */
    public static String deny(String actor, String target, Privacy.Field f) {
        return allows(actor, target, f) ? null : Privacy.DENY;
    }

    /** Только для тестов. */
    static void clearCache() {
        CACHE.clear();
    }
}
