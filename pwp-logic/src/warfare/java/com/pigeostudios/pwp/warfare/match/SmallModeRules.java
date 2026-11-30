package com.pigeostudios.pwp.warfare.match;

import com.pwp.api.match.GameModes;

/**
 * Правила малых режимов без техники и логистики («Микро», «Стычка», «Разминка» — {@link GameModes#isSmall}).
 * В Squad ФОБ ставят у логистики, а в этих режимах грузовиков нет: без поправок ФОБ поставить нельзя совсем,
 * а дистанции большой карты (150 блоков от точек для ралли) не помещаются на участок с точками в 250 блоках.
 * Отступления от Squad ради малого онлайна — ROADMAP «Решения» (30.11.2026).
 */
public final class SmallModeRules {
    /** Ожидание старта в малых режимах не дольше, секунд (малый онлайн не ждёт 5 минут). */
    public static final int SMALL_WAITING_SECONDS = 90;
    /** Ралли не ближе к точке захвата, блоков (на большой карте — {@code minRallyPointDistance}, 150). */
    public static final int SMALL_RALLY_POINT_DISTANCE = 50;
    /** ФОБы одной команды не ближе друг к другу, блоков (на большой карте — {@code minHubDistance}, 150). */
    public static final int SMALL_HUB_DISTANCE = 100;
    /** Запас нового ФОБа без логистики — один грузовик (стройка и патроны), раз уж привезти некому. */
    public static final int NO_LOGISTICS_FOB_SUPPLY = 500;

    private SmallModeRules() {}

    /** Ожидание старта матча: в малом режиме — не дольше {@link #SMALL_WAITING_SECONDS}. */
    public static int waitingSeconds(String modeId, int configured) {
        int c = Math.max(0, configured);
        return GameModes.isSmall(modeId) ? Math.min(c, SMALL_WAITING_SECONDS) : c;
    }

    /** Нужен ли свой грузовик рядом для радио ФОБа: только если правило включено и в режиме есть техника. */
    public static boolean fobNeedsLogistics(String modeId, boolean configured) {
        return configured && !GameModes.isSmall(modeId);
    }

    /** Стартовый запас нового ФОБа (каждого пула): без логистики — {@link #NO_LOGISTICS_FOB_SUPPLY}, иначе 0. */
    public static int fobStartSupply(String modeId) {
        return GameModes.isSmall(modeId) ? NO_LOGISTICS_FOB_SUPPLY : 0;
    }

    /** Минимум от ралли до точки захвата. */
    public static int minRallyPointDistance(String modeId, int configured) {
        return GameModes.isSmall(modeId) ? Math.min(configured, SMALL_RALLY_POINT_DISTANCE) : configured;
    }

    /** Минимум между ФОБами одной команды. */
    public static int minHubDistance(String modeId, int configured) {
        return GameModes.isSmall(modeId) ? Math.min(configured, SMALL_HUB_DISTANCE) : configured;
    }
}
