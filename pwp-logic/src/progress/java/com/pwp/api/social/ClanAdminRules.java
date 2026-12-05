package com.pwp.api.social;

import com.pwp.api.social.ClanRules.Role;

/**
 * Что модерация сервера может с любым кланом ({@code docs/CLAN_ROLES_PLAN.md} §3): модератор гасит проблему быстро и
 * обратимо (тексты, цвет, исключение не главы, мут, заморозка, переименования по заявке), админ меняет власть и
 * распускает, владелец ещё и восстанавливает. Уровень — свой {@link Level} (этот пакет компилирует и core, где нет
 * {@code AccessLevel}); мод сводит {@code AccessLevel} к нему.
 */
public final class ClanAdminRules {
    /** Минимальная длина причины. */
    public static final int REASON_MIN = 3;
    /** Причина хранится в журнале клана обрезанной до этого. */
    public static final int REASON_MAX = 64;

    private ClanAdminRules() {}

    /** Уровень модерации (как {@code AccessLevel} от MODERATOR). */
    public enum Level {
        MODERATOR,
        ADMIN,
        OWNER;

        public boolean atLeast(Level l) {
            return ordinal() >= l.ordinal();
        }
    }

    /** Действие модерации над кланом. */
    public enum Op {
        VIEW,
        RESET_TEXT,
        RESET_COLOR,
        DECIDE_RENAME,
        KICK,
        MUTE,
        FREEZE,
        FORCE_RENAME,
        SET_ROLE,
        SET_LEADER,
        DISBAND,
        RESTORE;

        /** Код для аудита и API: {@code reset_text} и т. п. */
        public String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }

        public static Op of(String id) {
            if (id == null) return null;
            for (Op o : values()) if (o.id().equals(id)) return o;
            return null;
        }
    }

    /** Нужный уровень. */
    public static Level required(Op op) {
        return switch (op) {
            case VIEW, RESET_TEXT, RESET_COLOR, DECIDE_RENAME, KICK, MUTE, FREEZE -> Level.MODERATOR;
            case FORCE_RENAME, SET_ROLE, SET_LEADER, DISBAND -> Level.ADMIN;
            case RESTORE -> Level.OWNER;
        };
    }

    /** Нужна ли причина (чтение и решение по заявке — нет). */
    public static boolean needsReason(Op op) {
        return switch (op) {
            case VIEW, DECIDE_RENAME -> false;
            default -> true;
        };
    }

    /**
     * Код отказа или null: {@code no_permission} (уровня мало), {@code reason_required}, {@code target_leader}
     * (главу исключают, только назначив другого), {@code bad_target}.
     *
     * @param level уровень модератора (null — не модератор)
     * @param target роль цели в клане для действий над бойцом (null — над кланом)
     */
    public static String deny(Level level, Op op, Role target, String reason) {
        if (level == null || !level.atLeast(required(op))) return "no_permission";
        if (needsReason(op) && (reason == null || reason.trim().length() < REASON_MIN)) return "reason_required";
        return switch (op) {
            case KICK -> target == null ? "bad_target" : target == Role.LEADER ? "target_leader" : null;
            case MUTE, SET_ROLE -> target == null ? "bad_target" : null;
            case SET_LEADER -> target == null || target == Role.LEADER ? "bad_target" : null;
            default -> null;
        };
    }

    /** Новая роль, назначаемая модерацией: только ступени ниже главы (главу — через {@link Op#SET_LEADER}). */
    public static String roleDeny(Role current, Role wanted) {
        if (current == null || wanted == null) return "bad_target";
        if (current == Role.LEADER || wanted == Role.LEADER) return "target_leader";
        return current == wanted ? "bad_target" : null;
    }

    /** Причина для журнала: одной строкой, до {@link #REASON_MAX}. */
    public static String clipReason(String reason) {
        if (reason == null) return "";
        String t = reason.replace('\n', ' ').replace('\r', ' ').trim();
        return t.length() > REASON_MAX ? t.substring(0, REASON_MAX) : t;
    }
}
