package com.pigeostudios.pwp.warfare.match;

import java.util.Locale;

/**
 * Время боя «как в Squad» — от GO, одно для всех (табло, шапка деплоя, карта, верх HUD). Раньше клиент ставил метку
 * сам при первом {@code isGameStarted}: зашёл посреди боя — время шло с момента входа; из начатого матча через лобби в
 * другой — оставалась старая метка.
 *
 * <p>Сервер помнит тик GO по {@code GameClock.serverTicks} ({@link #goTick}) и шлёт в {@code PacketSyncGameData}
 * прошедшие тики ({@link #elapsedTicks}); клиент переводит их в метку старта ({@link #startMillis}) и между синками
 * досчитывает сам. Небольшую разницу (задержка пакета, ≤ {@link #SNAP_MS}) клиент не догоняет назад — время на экране
 * не дёргается; большую — принимает от сервера. Сброс — бой не идёт или выход с сервера.
 */
public final class MatchClock {
    private MatchClock() {}

    /** Миллисекунд в тике сервера. */
    public static final long MS_PER_TICK = 50L;

    /** Расхождение с сервером меньше этого — оставляем своё (время на экране не идёт назад). */
    public static final long SNAP_MS = 2000L;

    /** Больше этого не показываем («99:59:59» — ширина табло зарезервирована под «00:00:00»). */
    public static final long MAX_SECONDS = 99L * 3600 + 59 * 60 + 59;

    // ============================================================ сервер

    /**
     * Тик GO на сервере: бой не идёт — {@code -1}; только начался (прежнего нет) — текущий тик; идёт — прежний.
     * Сервер перезапущен посреди боя — отсчёт с первого тика после запуска (тики сервера с рестартом обнуляются).
     */
    public static long goTick(boolean started, long prevGoTick, long nowTick) {
        if (!started) return -1L;
        return prevGoTick >= 0 ? prevGoTick : nowTick;
    }

    /** Прошло тиков боя: {@code -1} — боя нет. */
    public static long elapsedTicks(boolean started, long goTick, long nowTick) {
        if (!started || goTick < 0) return -1L;
        return Math.max(0L, nowTick - goTick);
    }

    // ============================================================ клиент

    /**
     * Новая метка старта боя на клиенте (мс, {@code 0} — боя нет).
     *
     * @param started бой идёт (из синка)
     * @param elapsedTicks прошло тиков по серверу; {@code -1} — сервер старый и время не шлёт
     * @param nowMillis настенное время клиента
     * @param currentStart прежняя метка (0 — нет)
     */
    public static long startMillis(boolean started, long elapsedTicks, long nowMillis, long currentStart) {
        if (!started) return 0L;
        if (elapsedTicks < 0) return currentStart > 0 ? currentStart : nowMillis; // старый сервер — прежнее поведение
        long server = nowMillis - elapsedTicks * MS_PER_TICK;
        if (currentStart > 0 && Math.abs(currentStart - server) < SNAP_MS) {
            // метка не сдвигается вперёд: показанное время не уменьшается из-за задержки пакета
            return Math.min(currentStart, server);
        }
        return server;
    }

    /** Секунд боя по метке старта; нет метки — 0 («00:00:00» до старта). */
    public static long elapsedSeconds(long startMillis, long nowMillis) {
        if (startMillis <= 0) return 0L;
        return Math.min(MAX_SECONDS, Math.max(0L, (nowMillis - startMillis) / 1000L));
    }

    /** «чч:мм:сс», как у Squad (F_0655: «00:29:37»). */
    public static String format(long seconds) {
        long s = Math.max(0L, Math.min(MAX_SECONDS, seconds));
        return String.format(Locale.ROOT, "%02d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
    }
}
