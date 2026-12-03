package com.pwp.api.holiday;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

/**
 * Перемирие ({@code docs/HOLIDAY_EVENTS_PLAN.md} §5.1): в заданный момент все матчи встают на паузу
 * ({@code MatchPauseGuard}: позиции держатся, огонь и урон закрыты), над мейнами и точками салют, в сети — титул года.
 * Решение владельца 03.12.2026: по умолчанию одно — в полночь по Киеву, остальное настраивается в событии (время,
 * длительность, награда, ещё моменты).
 */
public final class TruceSchedule {
    public static final ZoneId KYIV = ZoneId.of("Europe/Kyiv");
    /** Пауза начинается чуть раньше полуночи, чтобы полночь пришлась на тишину. */
    public static final int LEAD_SECONDS = 30;

    public static final int DEFAULT_SECONDS = 180;
    /** Предупреждение в чат до начала. */
    public static final int WARN_SECONDS = 60;

    private TruceSchedule() {}

    /** Момент перемирия: id, начало (epoch ms), длительность, награда (вещь, может быть пустой). */
    public record Moment(String id, long startMs, int seconds, String rewardSkinId) {
        public long endMs() {
            return startMs + Math.max(1, seconds) * 1000L;
        }

        public boolean activeAt(long now) {
            return now >= startMs && now < endMs();
        }
    }

    /** Момент по умолчанию: полночь 1 января {@code year} по Киеву, за {@link #LEAD_SECONDS} до неё, 3 мин. */
    public static Moment kyivNewYear(int year, String rewardSkinId) {
        long midnight = LocalDate.of(year, 1, 1).atStartOfDay(KYIV).toInstant().toEpochMilli();
        return new Moment("truce", midnight - LEAD_SECONDS * 1000L, DEFAULT_SECONDS, rewardSkinId);
    }

    /** Идущий сейчас момент или {@code null}. */
    public static Moment active(List<Moment> moments, long now) {
        if (moments == null) return null;
        for (Moment m : moments) if (m != null && m.activeAt(now)) return m;
        return null;
    }

    /** Момент, который начнётся в ближайшие {@code withinSec} секунд, или {@code null}. */
    public static Moment upcoming(List<Moment> moments, long now, int withinSec) {
        if (moments == null) return null;
        for (Moment m : moments) {
            if (m != null && m.startMs() > now && m.startMs() - now <= withinSec * 1000L) return m;
        }
        return null;
    }
}
