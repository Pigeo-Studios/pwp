package com.pwp.api.security;

import java.util.Locale;

/**
 * Старшинство цели наказания вне сети: исполнитель должен быть старше цели ({@link AccessLevel#outranks}), иначе
 * модератор банил и мутил бы офлайн-админа и владельца. Уровень офлайн-цели — max(op сервера по профилю, роль из
 * базы core). Сомнение — отказ (fail-closed): core не ответил или роль в базе незнакомая.
 */
public final class TargetRankRules {
    private TargetRankRules() {}

    /** Итог проверки. */
    public enum Verdict {
        /** Можно. */
        ALLOW,
        /** Цель не младше исполнителя (или её роль незнакома). */
        RANK,
        /** Роль цели не узнать: core недоступен. */
        UNKNOWN
    }

    /**
     * Роль из базы строкой: null или пусто — роли нет (обычный игрок); знакомая — её уровень; незнакомая — null
     * (вызывающий отказывает: {@link AccessLevel#fromRole} свёл бы её к игроку).
     */
    public static AccessLevel knownRole(String role) {
        if (role == null || role.isBlank()) return AccessLevel.PLAYER;
        return switch (role.trim().toLowerCase(Locale.ROOT)) {
            case "user", "player" -> AccessLevel.PLAYER;
            case "helper", "support", "moderator", "admin", "owner" -> AccessLevel.fromRole(role);
            default -> null;
        };
    }

    /**
     * Офлайн-цель.
     *
     * @param actor уровень исполнителя
     * @param targetOp op цели на этом сервере (0–4, по списку op)
     * @param coreAnswered core ответил (успехом или «нет такого игрока»)
     * @param inDatabase у цели есть запись в базе core (иначе роли в базе нет)
     * @param role роль из карточки core (при {@code inDatabase})
     */
    public static Verdict offline(
            AccessLevel actor, int targetOp, boolean coreAnswered, boolean inDatabase, String role) {
        if (actor == AccessLevel.OWNER) return Verdict.ALLOW;
        if (!actor.outranks(AccessLevel.fromOp(targetOp))) return Verdict.RANK;
        if (!coreAnswered) return Verdict.UNKNOWN;
        AccessLevel db = inDatabase ? knownRole(role) : AccessLevel.PLAYER;
        if (db == null) return Verdict.RANK;
        return actor.outranks(AccessLevel.combine(targetOp, db)) ? Verdict.ALLOW : Verdict.RANK;
    }
}
