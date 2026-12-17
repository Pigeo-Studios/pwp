package com.pwp.api.security;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Именованное право персонала: id (стабилен — по нему переопределения в core {@code staff_permissions} и права
 * маршрутов {@code /api/v1/admin/*}), группа для панели и минимальная роль по умолчанию. Одна таблица на игру,
 * сайт и core: новое право — строка здесь; кто его имеет на самом деле — {@link StaffPermTable#current()}.
 *
 * <p>Сроки — тоже права: короткий мут (≤ {@link #SHORT_MUTE_MINUTES} мин) у помощника, долгий — у модератора; бан
 * до {@link #TEMP_BAN_MAX_MINUTES} мин — модератор, дольше и навсегда — админ ({@link #forMute}, {@link #forBan}).
 * Права {@link #locked} (роли персонала, «навсегда» в настройки) переопределением не опускаются ниже владельца.
 */
public enum StaffPerm {
    // --- чат ---
    CHAT_MUTE_SHORT(Group.CHAT, "chat.mute.short", AccessLevel.HELPER),
    CHAT_MUTE(Group.CHAT, "chat.mute", AccessLevel.MODERATOR),
    CHAT_BROADCAST(Group.CHAT, "chat.broadcast", AccessLevel.MODERATOR),
    CHAT_STAFF(Group.CHAT, "chat.staff", AccessLevel.HELPER),

    // --- обращения ---
    TICKETS_VIEW(Group.TICKETS, "tickets.view", AccessLevel.HELPER),
    TICKETS_REPLY(Group.TICKETS, "tickets.reply", AccessLevel.HELPER),
    TICKETS_ESCALATE(Group.TICKETS, "tickets.escalate", AccessLevel.HELPER),
    TICKETS_RESOLVE(Group.TICKETS, "tickets.resolve", AccessLevel.MODERATOR),
    TICKETS_BUGS(Group.TICKETS, "tickets.bugs", AccessLevel.ADMIN),

    // --- игроки: карточка, заметки, предупреждения ---
    PLAYER_CARD(Group.PLAYERS, "player.card", AccessLevel.HELPER),
    PLAYER_NOTE(Group.PLAYERS, "player.note", AccessLevel.HELPER),
    PLAYER_WARN(Group.PLAYERS, "player.warn", AccessLevel.HELPER),
    PLAYER_PRIVATE(Group.PLAYERS, "player.private", AccessLevel.ADMIN),

    // --- наказания ---
    PUNISH_KICK(Group.PUNISH, "punish.kick", AccessLevel.MODERATOR),
    PUNISH_BAN_TEMP(Group.PUNISH, "punish.ban.temp", AccessLevel.MODERATOR),
    PUNISH_BAN_PERM(Group.PUNISH, "punish.ban.perm", AccessLevel.ADMIN),
    PUNISH_REVOKE(Group.PUNISH, "punish.revoke", AccessLevel.MODERATOR),
    PUNISH_HWID(Group.PUNISH, "punish.hwid", AccessLevel.ADMIN),
    VOICE_MUTE(Group.PUNISH, "voice.mute", AccessLevel.MODERATOR),
    OBSERVE(Group.PUNISH, "observe", AccessLevel.MODERATOR),
    ANTICHEAT_VIEW(Group.PUNISH, "anticheat.view", AccessLevel.MODERATOR),
    ANTICHEAT_MANAGE(Group.PUNISH, "anticheat.manage", AccessLevel.ADMIN),

    // --- матч ---
    MATCH_TEAM(Group.MATCH, "match.team", AccessLevel.MODERATOR),
    MATCH_CONTROL(Group.MATCH, "match.control", AccessLevel.ADMIN),
    LOBBY_CONTROL(Group.MATCH, "lobby.control", AccessLevel.ADMIN),
    LAYERS(Group.MATCH, "layers", AccessLevel.ADMIN),
    BOTS(Group.MATCH, "bots", AccessLevel.ADMIN),
    DIRECTOR(Group.MATCH, "director", AccessLevel.ADMIN),

    // --- техника ---
    VEHICLES(Group.VEHICLES, "vehicles", AccessLevel.ADMIN),

    // --- экономика и выдача ---
    GRANT_COSMETIC(Group.ECONOMY, "grant.cosmetic", AccessLevel.ADMIN),
    GRANT_CURRENCY(Group.ECONOMY, "grant.currency", AccessLevel.ADMIN),
    /** «Поддержка PWP»: статус «+N мес.» и цель сбора ({@code docs/SUPPORT.md}) — деньги, поэтому владелец. */
    GRANT_SUPPORT(Group.ECONOMY, "grant.support", AccessLevel.OWNER),
    CATALOG_EDIT(Group.ECONOMY, "catalog.edit", AccessLevel.ADMIN),

    // --- контент ---
    CONTENT_KITS(Group.CONTENT, "content.kits", AccessLevel.ADMIN),
    CONTENT_MAPS(Group.CONTENT, "content.maps", AccessLevel.ADMIN),
    NEWS(Group.CONTENT, "news", AccessLevel.ADMIN),
    EVENTS(Group.CONTENT, "events", AccessLevel.ADMIN),

    // --- сообщество ---
    CLANS_MODERATE(Group.COMMUNITY, "clans.moderate", AccessLevel.MODERATOR),
    TOURNAMENT_JUDGE(Group.COMMUNITY, "tournament.judge", AccessLevel.MODERATOR),
    TOURNAMENT_MANAGE(Group.COMMUNITY, "tournament.manage", AccessLevel.ADMIN),
    SOCIAL_CONFIG(Group.COMMUNITY, "social.config", AccessLevel.ADMIN),

    // --- сервер ---
    SERVER_SETTINGS(Group.SERVER, "server.settings", AccessLevel.ADMIN),
    SERVER_METRICS(Group.SERVER, "server.metrics", AccessLevel.ADMIN),
    SERVER_BACKUP(Group.SERVER, "server.backup", AccessLevel.ADMIN),
    SERVER_PERSIST(Group.SERVER, "server.persist", AccessLevel.OWNER, true),
    SERVER_ACCOUNTS(Group.SERVER, "server.accounts", AccessLevel.OWNER, true),

    // --- персонал ---
    STAFF_AUDIT(Group.STAFF, "staff.audit", AccessLevel.MODERATOR),
    /** Назначить или снять помощника и модератора. */
    STAFF_ROLES_JUNIOR(Group.STAFF, "staff.roles.junior", AccessLevel.ADMIN),
    STAFF_ROLES(Group.STAFF, "staff.roles", AccessLevel.OWNER, true),
    STAFF_PERMS(Group.STAFF, "staff.perms", AccessLevel.OWNER, true);

    /** Мут дольше — уже не «короткий» (нужен {@link #CHAT_MUTE}). */
    public static final int SHORT_MUTE_MINUTES = 30;

    /** Бан дольше недели или навсегда — {@link #PUNISH_BAN_PERM}. */
    public static final int TEMP_BAN_MAX_MINUTES = 7 * 24 * 60;

    /** Группа — раздел панели персонала (порядок констант = порядок разделов). */
    public enum Group {
        PLAYERS,
        TICKETS,
        CHAT,
        PUNISH,
        MATCH,
        VEHICLES,
        ECONOMY,
        CONTENT,
        COMMUNITY,
        SERVER,
        STAFF;

        /** Ключ подписи раздела: {@code pwp_core.staff.group.<имя>}. */
        public String langKey() {
            return "pwp_core.staff.group." + name().toLowerCase(Locale.ROOT);
        }
    }

    private static final Map<String, StaffPerm> BY_ID = new ConcurrentHashMap<>();

    static {
        for (StaffPerm p : values()) BY_ID.put(p.id, p);
    }

    public final Group group;
    public final String id;
    public final AccessLevel defaultRole;
    /** Не переопределяется ниже владельца (роли, опасное). */
    public final boolean locked;

    StaffPerm(Group group, String id, AccessLevel defaultRole) {
        this(group, id, defaultRole, false);
    }

    StaffPerm(Group group, String id, AccessLevel defaultRole, boolean locked) {
        this.group = group;
        this.id = id;
        this.defaultRole = defaultRole;
        this.locked = locked;
    }

    /** Право по id; неизвестное — null. */
    public static StaffPerm byId(String id) {
        return id == null ? null : BY_ID.get(id.trim().toLowerCase(Locale.ROOT));
    }

    /** Ключ подписи права: {@code pwp_core.staff.perm.<id>}. */
    public String langKey() {
        return "pwp_core.staff.perm." + id;
    }

    /** Право на мут чата на {@code minutes} минут. */
    public static StaffPerm forMute(int minutes) {
        return minutes > 0 && minutes <= SHORT_MUTE_MINUTES ? CHAT_MUTE_SHORT : CHAT_MUTE;
    }

    /** Право на бан длительностью {@code minutes} (≤ 0 — навсегда). */
    public static StaffPerm forBan(long minutes) {
        return minutes > 0 && minutes <= TEMP_BAN_MAX_MINUTES ? PUNISH_BAN_TEMP : PUNISH_BAN_PERM;
    }

    /**
     * Минуты из срока вида {@code 30m}, {@code 12h}, {@code 7d}; {@code perm}, пусто или мусор — 0 (навсегда:
     * требует старшего права — мусор не должен проскочить как «короткий»).
     */
    public static long durationMinutes(String duration) {
        if (duration == null) return 0;
        String d = duration.trim().toLowerCase(Locale.ROOT);
        if (d.length() < 2) return 0;
        long n;
        try {
            n = Long.parseLong(d.substring(0, d.length() - 1));
        } catch (NumberFormatException e) {
            return 0;
        }
        if (n <= 0) return 0;
        return switch (d.charAt(d.length() - 1)) {
            case 'm' -> n;
            case 'h' -> n * 60;
            case 'd' -> n * 24 * 60;
            default -> 0;
        };
    }
}
