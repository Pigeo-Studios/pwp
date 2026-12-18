package com.pigeostudios.pwp.warfare.match;

/**
 * Замок отряда, как в Squad: закрыть отряд можно, только когда в нём не меньше {@link #MIN_MEMBERS} бойцов, иначе
 * двое запирались «на себя» и место для новичков пропадало. Исключение — отряды экипажей (лидер в роли «только
 * лидер», но не {@link KitLimits#OFFICER}: командир экипажа или пилотов) — им малый закрытый состав нужен.
 * Отряд, упавший ниже порога, открывается сам.
 */
public final class SquadLock {
    private SquadLock() {}

    /** Минимум бойцов в отряде для замка. */
    public static final int MIN_MEMBERS = 3;

    /** Ключ lang отказа «мало бойцов для замка» (аргумент — {@link #MIN_MEMBERS}). */
    public static final String DENY_TOO_SMALL = "pwpwarfare.msg.squad.lock_too_small";

    /**
     * Отряд экипажа: роль лидера — «только лидер» и не «Офицер» (командир экипажа / пилотов).
     *
     * @param leaderKit роль лидера (ожидающая или текущая), null — неизвестна
     * @param leaderOnly роль помечена «только лидер»
     */
    public static boolean crew(String leaderKit, boolean leaderOnly) {
        return leaderOnly && leaderKit != null && !leaderKit.isEmpty() && !KitLimits.OFFICER.equals(leaderKit);
    }

    /** Можно закрыть: хватает бойцов или это отряд экипажа. */
    public static boolean canLock(int members, boolean crew) {
        return crew || members >= MIN_MEMBERS;
    }

    /** null — закрыть можно, иначе ключ причины отказа. Открыть можно всегда. */
    public static String lockDenyReason(boolean currentlyLocked, int members, boolean crew) {
        if (currentlyLocked) return null;
        return canLock(members, crew) ? null : DENY_TOO_SMALL;
    }

    /** Закрытый отряд стал слишком мал — открыть сам. */
    public static boolean autoUnlock(boolean locked, int members, boolean crew) {
        return locked && !canLock(members, crew);
    }
}
