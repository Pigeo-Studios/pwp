package com.pwp.api.util;

/**
 * Единый формат времени для интерфейса: «m:ss» и «mm:ss». Отрицательные значения считаются нулём; минуты не
 * переходят в часы (3600 с = «60:00») — формат с часами остаётся там, где он нужен.
 */
public final class TimeFmt {
    private TimeFmt() {}

    /** «m:ss»: 0 → «0:00», 75 → «1:15», 3725 → «62:05». */
    public static String mss(long seconds) {
        long s = Math.max(0L, seconds);
        return (s / 60) + ":" + two(s % 60);
    }

    /** «mm:ss»: 0 → «00:00», 75 → «01:15», 3725 → «62:05». */
    public static String mmss(long seconds) {
        long s = Math.max(0L, seconds);
        return two(s / 60) + ":" + two(s % 60);
    }

    private static String two(long n) {
        return n < 10 ? "0" + n : Long.toString(n);
    }
}
