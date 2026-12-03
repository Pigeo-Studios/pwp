package com.pwp.api.holiday;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/**
 * «12 дней фронта» ({@code docs/HOLIDAY_EVENTS_PLAN.md} §5.1): ячейки с {@code start}, по одной в день. Матч от
 * {@link #DEFAULT_MIN_SECONDS} открывает следующую неоткрытую ячейку, если её день уже наступил; пропущенные
 * догоняются лишними матчами, но не больше {@link #DEFAULT_PER_DAY} ячеек в день. Ячейки открываются по порядку.
 * Стрельбище не считается. Хранит core ({@code player_event_advent}: открыто, день, открыто сегодня).
 */
public final class AdventCalendar {
    public static final int DEFAULT_MIN_SECONDS = 600;
    public static final int DEFAULT_PER_DAY = 2;

    private AdventCalendar() {}

    /** Настройки: первый день, число ячеек, длина матча, ячеек в день. */
    public record Config(LocalDate start, int cells, int minMatchSeconds, int perDay) {
        public Config normalized() {
            return new Config(
                    start,
                    Math.max(0, Math.min(31, cells)),
                    minMatchSeconds <= 0 ? DEFAULT_MIN_SECONDS : minMatchSeconds,
                    perDay <= 0 ? DEFAULT_PER_DAY : perDay);
        }
    }

    /** Состояние игрока: сколько открыто, за какой день счётчик «сегодня», сколько открыто в тот день. */
    public record State(int opened, LocalDate day, int openedThatDay) {
        public static final State EMPTY = new State(0, null, 0);

        public int openedOn(LocalDate d) {
            return d != null && d.equals(day) ? openedThatDay : 0;
        }
    }

    /** Сколько ячеек уже наступило к дню {@code today} (0 — календарь ещё не начался). */
    public static int available(Config c, LocalDate today) {
        if (c.start() == null || today == null || today.isBefore(c.start())) return 0;
        long days = ChronoUnit.DAYS.between(c.start(), today) + 1;
        return (int) Math.min(c.cells(), days);
    }

    /**
     * Какую ячейку открывает этот матч: индекс с 0 или -1 (матч короткий, стрельбище, всё открыто, дневной предел).
     */
    public static int open(Config raw, State s, LocalDate today, String mode, int matchSeconds) {
        Config c = raw.normalized();
        String m = mode == null ? "" : mode.trim().toLowerCase(Locale.ROOT);
        if (m.equals("training") || matchSeconds < c.minMatchSeconds()) return -1;
        State st = s == null ? State.EMPTY : s;
        if (st.opened() >= available(c, today)) return -1;
        if (st.openedOn(today) >= c.perDay()) return -1;
        return st.opened();
    }

    /** Состояние после открытия ячейки сегодня. */
    public static State after(State s, LocalDate today) {
        State st = s == null ? State.EMPTY : s;
        return new State(st.opened() + 1, today, st.openedOn(today) + 1);
    }
}
