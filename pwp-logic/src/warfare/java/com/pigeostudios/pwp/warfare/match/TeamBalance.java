package com.pigeostudios.pwp.warfare.match;

/**
 * Баланс команд при входе и смене команды (чистая логика, без Forge). Счётчики — игроки ДРУГИХ
 * команд без самого игрока.
 */
public final class TeamBalance {
    /** Команда считается переполненной, если в ней уже на столько больше игроков, чем в другой. */
    public static final int MAX_DIFF = 2;

    public static final String BLUE = "Blue";
    public static final String RED = "Red";

    private TeamBalance() {}

    /** Меньшая команда; поровну — синяя (детерминированно, тестируемо). */
    public static String smaller(int blueOthers, int redOthers) {
        return redOthers < blueOthers ? RED : BLUE;
    }

    /** Можно ли вступить в {@code target} («Blue»/«Red», регистр не важен). */
    public static boolean canJoin(String target, int blueOthers, int redOthers) {
        boolean blue = BLUE.equalsIgnoreCase(target);
        int t = blue ? blueOthers : redOthers;
        int o = blue ? redOthers : blueOthers;
        return t < o + MAX_DIFF;
    }

    /**
     * Нормализация запроса клиента: «BLUE»/«RED» → имя команды, «AUTO» → меньшая, иначе null
     * (неизвестный ввод отклоняется).
     */
    public static String resolve(String requested, int blueOthers, int redOthers) {
        if (requested == null) return null;
        if (BLUE.equalsIgnoreCase(requested)) return BLUE;
        if (RED.equalsIgnoreCase(requested)) return RED;
        if ("AUTO".equalsIgnoreCase(requested)) return smaller(blueOthers, redOthers);
        return null;
    }

    /** Итог выбора команды (ключ ответа — {@code pwpwarfare.team.result.<name в нижнем регистре>}). */
    public enum Verdict {
        OK,
        /** Неизвестный запрос. */
        BAD,
        /** Уже в этой команде. */
        SAME,
        /** Бой идёт — команду не меняют (как в Squad после старта; без команды выбрать можно). */
        STARTED,
        /** Переход сломает баланс: переходить можно только в команду, где игроков меньше, чем в своей. */
        UNBALANCED,
        /** Вход без команды: выбранная уже больше другой на {@link #MAX_DIFF}. */
        FULL
    }

    /**
     * Можно ли игроку с командой {@code current} (пусто — без команды) встать в {@code target} (уже
     * нормализованный {@link #resolve}). Счётчики — без самого игрока.
     */
    public static Verdict check(String current, String target, boolean gameStarted, int blueOthers, int redOthers) {
        if (target == null) return Verdict.BAD;
        boolean hasTeam = BLUE.equalsIgnoreCase(current) || RED.equalsIgnoreCase(current);
        if (target.equalsIgnoreCase(current)) return Verdict.SAME;
        if (!hasTeam) return canJoin(target, blueOthers, redOthers) ? Verdict.OK : Verdict.FULL;
        if (gameStarted) return Verdict.STARTED;
        return canSwitch(target, blueOthers, redOthers) ? Verdict.OK : Verdict.UNBALANCED;
    }

    /**
     * Переход из другой команды в {@code target}: только если в {@code target} игроков меньше, чем в своей
     * (вместе с собой), — после перехода разница не больше 1.
     */
    public static boolean canSwitch(String target, int blueOthers, int redOthers) {
        boolean blue = BLUE.equalsIgnoreCase(target);
        int t = blue ? blueOthers : redOthers;
        int own = blue ? redOthers : blueOthers;
        return t <= own;
    }
}
