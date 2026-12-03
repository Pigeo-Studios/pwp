package com.pwp.api.holiday;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

/**
 * Фаза праздничного события в момент времени ({@code docs/HOLIDAY_EVENTS_PLAN.md} §3): анонс (отсчёт, валюты нет) →
 * идёт (валюта, магазин дня, задания) → перерыв (между окнами Пасхи: валюта и коллекция держатся, магазин закрыт) →
 * после («Ночной рынок», валюта не начисляется) → выключено (остаток меняется на Coins). Рубильник {@code enabled}
 * сильнее дат: выключил — события нет сразу.
 */
public enum SeasonPhase {
    OFF,
    TEASER,
    LIVE,
    BREAK,
    AFTERGLOW;

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Начисляется ли валюта и идут ли задания. */
    public boolean earning() {
        return this == LIVE;
    }

    /** Открыт ли магазин дня. */
    public boolean shopOpen() {
        return this == LIVE;
    }

    /** Открыт ли «Ночной рынок». */
    public boolean marketOpen() {
        return this == AFTERGLOW;
    }

    /** Событие видно игрокам (лаунчер, сайт, лобби). */
    public boolean visible() {
        return this != OFF;
    }

    /** Фаза на момент {@code epochMs}; даты окон — дни МСК включительно. */
    public static SeasonPhase at(boolean enabled, HolidayCalendar.Window w, long epochMs) {
        if (!enabled || w == null) return OFF;
        LocalDate day =
                Instant.ofEpochMilli(epochMs).atZone(HolidayCalendar.ZONE).toLocalDate();
        return at(w.teaser(), w.live(), w.afterglowUntil(), day);
    }

    static SeasonPhase at(LocalDate teaser, List<HolidayCalendar.Span> live, LocalDate afterglowUntil, LocalDate day) {
        LocalDate start = live.get(0).start(), end = live.get(live.size() - 1).end();
        if (day.isBefore(start)) return teaser != null && !day.isBefore(teaser) ? TEASER : OFF;
        if (!day.isAfter(end)) {
            for (HolidayCalendar.Span s : live) if (!day.isBefore(s.start()) && !day.isAfter(s.end())) return LIVE;
            return BREAK;
        }
        return afterglowUntil != null && !day.isAfter(afterglowUntil) ? AFTERGLOW : OFF;
    }

    /** Событие кончилось совсем (после «после») — пора менять остаток валюты на Coins. */
    public static boolean finished(HolidayCalendar.Window w, long epochMs) {
        LocalDate day =
                Instant.ofEpochMilli(epochMs).atZone(HolidayCalendar.ZONE).toLocalDate();
        LocalDate last =
                w.afterglowUntil() != null && w.afterglowUntil().isAfter(w.end()) ? w.afterglowUntil() : w.end();
        return day.isAfter(last);
    }

    /** Номер дня события от первого дня «идёт» (0 — первый день); до начала — отрицательный. */
    public static int dayIndex(HolidayCalendar.Window w, long epochMs) {
        LocalDate day =
                Instant.ofEpochMilli(epochMs).atZone(HolidayCalendar.ZONE).toLocalDate();
        return (int) java.time.temporal.ChronoUnit.DAYS.between(w.start(), day);
    }
}
