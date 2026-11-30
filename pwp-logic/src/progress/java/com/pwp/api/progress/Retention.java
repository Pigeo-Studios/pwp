package com.pwp.api.progress;

import java.time.LocalDate;
import java.util.Map;
import java.util.Set;

/**
 * Удержание D1/D7 (этап 7): доля игроков, сыгравших матч ровно в день N после дня первого захода (дни — по
 * Москве). В когорту дня N входят только игроки, у которых день N уже ПРОШЁЛ целиком (иначе свежие игроки
 * занижали бы долю), и чей первый заход — в окне {@code [from, to]}.
 */
public final class Retention {
    private Retention() {}

    /** Итог: {@code cohort} — сколько игроков могли вернуться, {@code returned} — сколько сыграли в день N. */
    public record Result(int day, int cohort, int returned) {
        /** Доля 0..1 (когорта пустая — 0). */
        public double rate() {
            return cohort == 0 ? 0 : (double) returned / cohort;
        }
    }

    /**
     * @param firstDay день первого захода игрока
     * @param playDays дни, в которые игрок сыграл матч
     * @param today сегодня (не закончился — в когорту дня N не идёт тот, у кого день N = сегодня)
     */
    public static Result compute(
            int n,
            Map<String, LocalDate> firstDay,
            Map<String, Set<LocalDate>> playDays,
            LocalDate from,
            LocalDate to,
            LocalDate today) {
        int cohort = 0, returned = 0;
        for (Map.Entry<String, LocalDate> e : firstDay.entrySet()) {
            LocalDate f = e.getValue();
            if (f == null || f.isBefore(from) || f.isAfter(to)) continue;
            LocalDate target = f.plusDays(n);
            if (!target.isBefore(today)) continue;
            cohort++;
            Set<LocalDate> days = playDays.get(e.getKey());
            if (days != null && days.contains(target)) returned++;
        }
        return new Result(n, cohort, returned);
    }
}
