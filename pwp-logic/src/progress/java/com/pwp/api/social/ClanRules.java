package com.pwp.api.social;

import java.util.Locale;

/**
 * Правила кланов ({@code docs/SOCIAL_PLAN.md} §2): тег и имя, роли и права, лимиты, кулдауны, очки сезона. Одни для
 * core (проверка и запись) и мода (кнопки по роли, подсказки): пакет компилируется в pwp-core и core-service
 * ({@code src/progress/java}).
 *
 * <p>Отказ — код (ключ lang мода — {@code pwp_core.clan.deny.<код>}, core отдаёт его в {@code error}).
 */
public final class ClanRules {
    public static final int TAG_MIN = 2;
    public static final int TAG_MAX = 5;
    public static final int NAME_MIN = 3;
    public static final int NAME_MAX = 24;
    public static final int DESC_MAX = 200;
    public static final int CHAT_MAX = 200;
    /** Сколько последних сообщений клана хранит core. */
    public static final int CHAT_KEEP = 100;

    public static final int MAX_MEMBERS = 50;
    public static final int MAX_OFFICERS = 5;
    /** Заявок у игрока одновременно. */
    public static final int MAX_APPLICATIONS = 5;
    /** Уровень, с которого можно создать клан (не однодневки). */
    public static final int MIN_LEVEL_CREATE = 3;

    public static final long DAY_MS = 24L * 60 * 60 * 1000;
    /** Приглашение и заявка живут 7 дней. */
    public static final long REQUEST_TTL_MS = 7 * DAY_MS;
    /** После выхода/исключения — сутки без вступления в другой клан и без создания своего. */
    public static final long SWITCH_COOLDOWN_MS = DAY_MS;
    /** Переименование — не чаще раза в 30 дней. */
    public static final long RENAME_COOLDOWN_MS = 30 * DAY_MS;
    /** Сезон рейтинга — последние 30 дней. */
    public static final int SEASON_DAYS = 30;

    private ClanRules() {}

    /** Роль в клане (по старшинству). */
    public enum Role {
        MEMBER,
        OFFICER,
        LEADER;

        public static Role of(String s) {
            if (s == null) return MEMBER;
            return switch (s.trim().toUpperCase(Locale.ROOT)) {
                case "LEADER" -> LEADER;
                case "OFFICER" -> OFFICER;
                default -> MEMBER;
            };
        }

        public boolean atLeast(Role r) {
            return ordinal() >= r.ordinal();
        }
    }

    /** Действие над кланом/бойцом. */
    public enum Action {
        /** Пригласить игрока или принять его заявку. */
        INVITE,
        KICK,
        /** Боец → офицер. */
        PROMOTE,
        /** Офицер → боец. */
        DEMOTE,
        /** Передать главу. */
        TRANSFER,
        /** Описание и «набор открыт». */
        EDIT,
        RENAME,
        DISBAND,
        LEAVE
    }

    // ───────────────────────────── тег и имя ─────────────────────────────

    private static boolean tagChar(char c) {
        return (c >= 'A' && c <= 'Z')
                || (c >= '0' && c <= '9')
                || (c >= 'А' && c <= 'Я')
                || c == 'Ё'
                || c == 'І'
                || c == 'Ї'
                || c == 'Є'
                || c == 'Ґ';
    }

    /** Тег в верхнем регистре; не те знаки или длина — null. */
    public static String normalizeTag(String raw) {
        if (raw == null) return null;
        String t = raw.trim().toUpperCase(Locale.ROOT);
        if (t.length() < TAG_MIN || t.length() > TAG_MAX) return null;
        for (char c : t.toCharArray()) if (!tagChar(c)) return null;
        return t;
    }

    /**
     * «Скелет» тега для уникальности: похожие кириллические буквы и цифры сводятся к латинским ({@code РWР} =
     * {@code PWP}, {@code 0} = {@code O}). Нельзя завести двойника чужого тега.
     */
    public static String tagKey(String tag) {
        if (tag == null) return "";
        StringBuilder b = new StringBuilder();
        for (char c : tag.toUpperCase(Locale.ROOT).toCharArray()) {
            b.append(
                    switch (c) {
                        case 'А' -> 'A';
                        case 'В' -> 'B';
                        case 'Е', 'Ё', 'Є' -> 'E';
                        case 'К' -> 'K';
                        case 'М' -> 'M';
                        case 'Н' -> 'H';
                        case 'О', '0' -> 'O';
                        case 'Р' -> 'P';
                        case 'С' -> 'C';
                        case 'Т' -> 'T';
                        case 'У' -> 'Y';
                        case 'Х' -> 'X';
                        case 'І', 'Ї', '1' -> 'I';
                        case 'З', '3' -> '3';
                        case 'Б' -> '6';
                        default -> c;
                    });
        }
        return b.toString();
    }

    /** Имя: обрезка пробелов, двойные пробелы → один; не те знаки или длина — null. */
    public static String normalizeName(String raw) {
        if (raw == null) return null;
        String t = raw.trim().replaceAll(" {2,}", " ");
        if (t.length() < NAME_MIN || t.length() > NAME_MAX) return null;
        for (char c : t.toCharArray()) {
            if (!(Character.isLetterOrDigit(c) || c == ' ' || c == '-' || c == '_')) return null;
        }
        return t;
    }

    /** Описание: до {@link #DESC_MAX}, переводы строк → пробел; null → пусто. */
    public static String normalizeDesc(String raw) {
        if (raw == null) return "";
        String t = raw.replace('\n', ' ').replace('\r', ' ').trim();
        return t.length() > DESC_MAX ? t.substring(0, DESC_MAX) : t;
    }

    // ───────────────────────────── права ─────────────────────────────

    /**
     * Можно ли {@code actor} сделать {@code action} над {@code target} (null — действие над кланом). Код отказа или
     * null.
     */
    public static String deny(Action action, Role actor, Role target) {
        if (actor == null) return "not_member";
        return switch (action) {
            case INVITE -> actor.atLeast(Role.OFFICER) ? null : "no_rights";
            case KICK -> {
                if (target == null) yield "not_member";
                if (target == Role.LEADER) yield "kick_leader";
                if (actor == Role.LEADER) yield null;
                yield actor == Role.OFFICER && target == Role.MEMBER ? null : "no_rights";
            }
            case PROMOTE -> {
                if (actor != Role.LEADER) yield "no_rights";
                yield target == Role.MEMBER ? null : "bad_target";
            }
            case DEMOTE -> {
                if (actor != Role.LEADER) yield "no_rights";
                yield target == Role.OFFICER ? null : "bad_target";
            }
            case TRANSFER -> {
                if (actor != Role.LEADER) yield "no_rights";
                yield target == null || target == Role.LEADER ? "bad_target" : null;
            }
            case EDIT, RENAME, DISBAND -> actor == Role.LEADER ? null : "no_rights";
            case LEAVE -> actor == Role.LEADER ? "leader_leave" : null;
        };
    }

    /** Мс до конца кулдауна смены клана (0 — можно). */
    public static long switchCooldownLeft(long lastLeftAt, long now) {
        return cooldownLeft(lastLeftAt, now, SWITCH_COOLDOWN_MS);
    }

    /** Мс до следующего переименования (0 — можно). */
    public static long renameCooldownLeft(long renamedAt, long now) {
        return cooldownLeft(renamedAt, now, RENAME_COOLDOWN_MS);
    }

    /** Мс до конца кулдауна длиной {@code cooldownMs} от метки {@code at} (0 — можно; метки нет — 0). */
    public static long cooldownLeft(long at, long now, long cooldownMs) {
        if (at <= 0 || cooldownMs <= 0) return 0;
        long left = at + cooldownMs - now;
        return left <= 0 ? 0 : Math.min(left, cooldownMs);
    }

    /**
     * Можно ли создать клан: уровень, уже в клане, кулдаун; код отказа или null (тег/имя проверяются отдельно).
     */
    public static String createDeny(int level, boolean inClan, long cooldownLeft) {
        return createDeny(level, inClan, cooldownLeft, MIN_LEVEL_CREATE);
    }

    /** То же с порогом уровня из настроек ({@link SocialConfig#CLAN_MIN_LEVEL}). */
    public static String createDeny(int level, boolean inClan, long cooldownLeft, int minLevel) {
        if (inClan) return "already_in_clan";
        if (cooldownLeft > 0) return "cooldown";
        if (level < minLevel) return "low_level";
        return null;
    }

    /** Можно ли вступить (по приглашению или заявке): уже в клане, кулдаун, клан полон. */
    public static String joinDeny(boolean inClan, long cooldownLeft, int members) {
        return joinDeny(inClan, cooldownLeft, members, MAX_MEMBERS);
    }

    /** То же с местами клана ({@link ClanLevels#slots}). */
    public static String joinDeny(boolean inClan, long cooldownLeft, int members, int slots) {
        if (inClan) return "already_in_clan";
        if (cooldownLeft > 0) return "cooldown";
        if (members >= slots) return "full";
        return null;
    }

    // ───────────────────────────── очки сезона ─────────────────────────────

    /**
     * Очки клану за матч: только если ≥ 2 бойца клана играли в одной команде; победа — 3, поражение — 1 за каждого (до
     * 9, как отряд). Разминка/стрельбище — 0 (решает вызывающий через {@code StatModes}).
     */
    public static int matchPoints(int membersTogether, boolean won) {
        return matchPoints(membersTogether, won, 3, 1);
    }

    /** То же с очками из настроек ({@link SocialConfig#CLAN_WIN_POINTS}, {@link SocialConfig#CLAN_LOSS_POINTS}). */
    public static int matchPoints(int membersTogether, boolean won, int winPoints, int lossPoints) {
        if (membersTogether < 2) return 0;
        return Math.min(membersTogether, 9) * (won ? winPoints : lossPoints);
    }

    /** Очки за место в турнире: 1 — 100, 2 — 60, 3–4 — 30, остальные участники — 10. */
    public static int tournamentPoints(int place) {
        if (place == 1) return 100;
        if (place == 2) return 60;
        if (place == 3 || place == 4) return 30;
        return 10;
    }
}
