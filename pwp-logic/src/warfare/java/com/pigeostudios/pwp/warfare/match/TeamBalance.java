package com.pigeostudios.pwp.warfare.match;

/**
 * Баланс команд при входе и смене команды (чистая логика, без Forge). Счётчики — игроки ДРУГИХ
 * команд без самого игрока.
 */
public final class TeamBalance {
    /** Команда считается переполненной, если в ней уже на столько больше игроков, чем в другой. */
    public static final int MAX_DIFF = 2;

    /** После смены команды в идущем бою — столько секунд нельзя сменить её снова (как в Squad: без «прыжков»). */
    public static final int SWITCH_COOLDOWN_SECONDS = 300;

    /**
     * Секунд до следующей смены команды, 0..{@link #SWITCH_COOLDOWN_SECONDS}; {@code lastSwitchMs <= 0} — не менял.
     * Больше полного кулдауна не бывает, даже если настенные часы сервера ушли назад (метка смены «в будущем»).
     */
    public static int switchSecondsLeft(long lastSwitchMs, long nowMs) {
        if (lastSwitchMs <= 0) return 0;
        long left = lastSwitchMs + SWITCH_COOLDOWN_SECONDS * 1000L - nowMs;
        return left <= 0 ? 0 : (int) Math.min(SWITCH_COOLDOWN_SECONDS, (left + 999) / 1000);
    }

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
        /** В идущем бою уже меняли команду меньше {@link #SWITCH_COOLDOWN_SECONDS} назад. */
        COOLDOWN,
        /** Переход сломает баланс: переходить можно только в команду, где игроков меньше, чем в своей. */
        UNBALANCED,
        /** Вход без команды: выбранная уже больше другой на {@link #MAX_DIFF}. */
        FULL
    }

    /**
     * Можно ли игроку с командой {@code current} (пусто — без команды) встать в {@code target} (уже
     * нормализованный {@link #resolve}). Счётчики — без самого игрока. Как в Squad: без команды — в любой момент,
     * если не переполнено; сменить — до и после старта боя, но только в меньшую команду; в идущем бою после
     * смены — кулдаун {@link #SWITCH_COOLDOWN_SECONDS} ({@code cooldownLeft} — секунд до конца, 0 — нет).
     */
    public static Verdict check(
            String current, String target, boolean gameStarted, int blueOthers, int redOthers, int cooldownLeft) {
        if (target == null) return Verdict.BAD;
        boolean hasTeam = BLUE.equalsIgnoreCase(current) || RED.equalsIgnoreCase(current);
        if (target.equalsIgnoreCase(current)) return Verdict.SAME;
        if (!hasTeam) return canJoin(target, blueOthers, redOthers) ? Verdict.OK : Verdict.FULL;
        if (!canSwitch(target, blueOthers, redOthers)) return Verdict.UNBALANCED;
        if (gameStarted && cooldownLeft > 0) return Verdict.COOLDOWN;
        return Verdict.OK;
    }

    /** Смена в идущем бою запускает кулдаун (первый выбор и ожидание не ограничены). */
    public static boolean startsCooldown(String current, boolean gameStarted) {
        boolean hasTeam = BLUE.equalsIgnoreCase(current) || RED.equalsIgnoreCase(current);
        return gameStarted && hasTeam;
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
