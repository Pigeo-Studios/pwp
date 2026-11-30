package com.pigeostudios.pwp.warfare.match;

/**
 * Голосование «готовы» в ожидании старта (стейджинг): досрочный старт, если команды готовы. Раньше пустая команда
 * считалась «готовой» — один игрок выбирал команду, жал «готов», и бой начинался против никого, а на экране выбора
 * команды пустая команда горела «ГОТОВЫ». Теперь пустая команда не готова; досрочный старт с одной командой — только
 * в режимах без счёта («Разминка», «Стрельбище»: там и один игрок тренируется). По таймеру старт идёт как раньше.
 */
public final class ReadyRules {
    private ReadyRules() {}

    /** Команда готова: в ней есть игроки и доля «за» не меньше {@code requiredPercent}. */
    public static boolean teamReady(int size, int yes, int requiredPercent) {
        if (size <= 0) return false;
        return Math.max(0, yes) * 100L >= (long) Math.max(0, requiredPercent) * size;
    }

    /**
     * Досрочный старт до конца таймера ожидания.
     *
     * @param soloAllowed режим без счёта — хватит одной (непустой и готовой) команды
     */
    public static boolean earlyStart(
            int blueSize, int blueYes, int redSize, int redYes, int requiredPercent, boolean soloAllowed) {
        boolean blue = teamReady(blueSize, blueYes, requiredPercent);
        boolean red = teamReady(redSize, redYes, requiredPercent);
        if (blueSize > 0 && redSize > 0) return blue && red;
        return soloAllowed && (blue || red);
    }
}
