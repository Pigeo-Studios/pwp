package com.pwp.coreclient.cosmetics;

import com.pwp.api.cosmetics.CaseOdds;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Лента открытия кейса (как в CS) — только картинка: результат уже пришёл с сервера, лента строится вокруг него.
 * Плитки слева направо, выпавший предмет — на {@link #WIN_INDEX}, остальные — по тем же шансам ({@link CaseOdds}),
 * что на экране кейса, из зерна (одно и то же зерно → одна и та же лента, удобно для снимков галереи).
 *
 * <p>Движение — замедление «ease-out» за {@link #DURATION_MS}: быстро в начале, медленно у конца. Остановка — не ровно
 * в центре плитки, а со сдвигом из зерна (как в CS, «чуть не дотянуло»). Звук «тик» — при каждом переходе через
 * границу плитки ({@link #tileAt}).
 */
public final class CaseReel {
    public static final int LENGTH = 50;
    public static final int WIN_INDEX = 42;
    public static final long DURATION_MS = 6_500;

    private CaseReel() {}

    /** Плитки ленты: {@code winner} на {@link #WIN_INDEX}, остальные — по шансам из зерна. */
    public static List<CaseOdds.Entry> build(List<CaseOdds.Entry> entries, CaseOdds.Entry winner, long seed) {
        Random rnd = new Random(seed);
        List<CaseOdds.Entry> out = new ArrayList<>(LENGTH);
        for (int i = 0; i < LENGTH; i++) {
            if (i == WIN_INDEX) {
                out.add(winner);
                continue;
            }
            CaseOdds.Entry e = CaseOdds.pick(entries, rnd.nextDouble());
            out.add(e != null ? e : winner);
        }
        return out;
    }

    /** Доля пройденного пути за время {@code t ∈ [0,1]}: ease-out (четвёртой степени), 0 → 0, 1 → 1. */
    public static double progress(double t) {
        double x = Math.min(1, Math.max(0, t));
        double inv = 1 - x;
        return 1 - inv * inv * inv * inv;
    }

    /** Сдвиг остановки внутри выпавшей плитки, доля ширины ∈ [-0.4, 0.4] — из зерна. */
    public static double landJitter(long seed) {
        return (new Random(seed ^ 0x5DEECE66DL).nextDouble() - 0.5) * 0.8;
    }

    /**
     * Смещение ленты (в плитках) от начала: центр окна на плитке с индексом {@code offset}. Итог при {@code t = 1} —
     * {@link #WIN_INDEX} + jitter.
     */
    public static double offset(double t, long seed) {
        return progress(t) * (WIN_INDEX + landJitter(seed));
    }

    /** Индекс плитки под стрелкой при смещении {@code offset} (центр плитки i — на i). */
    public static int tileAt(double offset) {
        return (int) Math.floor(offset + 0.5);
    }
}
