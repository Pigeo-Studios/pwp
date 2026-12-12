package com.pwp.api.security;

import java.util.Locale;

/**
 * Роль персонала PWP. Итог = max(уровень по op, роль игрока в БД core-service {@code players.role}). Порядок
 * констант = порядок старшинства (сравнение по {@link #ordinal()}); имена уходят клиенту и в core строкой — не
 * переименовывать. Что именно может роль — не здесь, а в таблице именованных прав {@link StaffPerm}
 * ({@link StaffPermTable}: право → минимальная роль, переопределяется без пересборки). Общий код с core-service
 * ({@code pwp-logic/src/progress}).
 *
 * <ul>
 *   <li>{@link #PLAYER} — обычный игрок (роль {@code user}, op 0–1);
 *   <li>{@link #HELPER} — помощник: обращения, короткий мут, предупреждение, карточка игрока (роль {@code helper});
 *   <li>{@link #MODERATOR} — кик, бан на срок, наблюдение, разбор жалоб (роль {@code moderator}, прежняя
 *       {@code support});
 *   <li>{@link #ADMIN} — матч, лобби, слои, экономика, контент (роль {@code admin}, op 2–3);
 *   <li>{@link #OWNER} — роли персонала и опасное (роль {@code owner}, op 4).
 * </ul>
 */
public enum AccessLevel {
    PLAYER,
    HELPER,
    MODERATOR,
    ADMIN,
    OWNER;

    /** Уровень по op (permission level сервера 0–4). */
    public static AccessLevel fromOp(int opLevel) {
        if (opLevel >= 4) return OWNER;
        if (opLevel >= 2) return ADMIN;
        return PLAYER;
    }

    /** Роль из БД ({@code user/helper/moderator/support/admin/owner}, регистр не важен); неизвестная — PLAYER. */
    public static AccessLevel fromRole(String role) {
        if (role == null) return PLAYER;
        return switch (role.trim().toLowerCase(Locale.ROOT)) {
            case "owner" -> OWNER;
            case "admin" -> ADMIN;
            case "support", "moderator" -> MODERATOR;
            case "helper" -> HELPER;
            default -> PLAYER;
        };
    }

    /** Строка роли для БД core ({@code players.role}): обратная к {@link #fromRole}. */
    public String dbRole() {
        return switch (this) {
            case OWNER -> "owner";
            case ADMIN -> "admin";
            case MODERATOR -> "moderator";
            case HELPER -> "helper";
            case PLAYER -> "user";
        };
    }

    /** Имя уровня от сервера ({@link #name()}); битое — PLAYER (клиент ничего лишнего не покажет). */
    public static AccessLevel parse(String name) {
        if (name == null) return PLAYER;
        for (AccessLevel l : values()) if (l.name().equalsIgnoreCase(name.trim())) return l;
        return PLAYER;
    }

    public static AccessLevel max(AccessLevel a, AccessLevel b) {
        if (a == null) return b == null ? PLAYER : b;
        if (b == null) return a;
        return a.ordinal() >= b.ordinal() ? a : b;
    }

    /** Итоговый уровень: op и роль из БД (null — роль неизвестна, например core-service недоступен). */
    public static AccessLevel combine(int opLevel, AccessLevel dbRole) {
        return max(fromOp(opLevel), dbRole);
    }

    public boolean atLeast(AccessLevel required) {
        return required == null || ordinal() >= required.ordinal();
    }

    /** Персонал: помощник и выше. */
    public boolean isStaff() {
        return atLeast(HELPER);
    }

    /**
     * Можно ли наказать игрока роли {@code victim}: только младшего (модератор не кикает админа); владелец —
     * потолок, может и владельца.
     */
    public boolean outranks(AccessLevel victim) {
        if (victim == null) return true;
        return this == OWNER || ordinal() > victim.ordinal();
    }
}
