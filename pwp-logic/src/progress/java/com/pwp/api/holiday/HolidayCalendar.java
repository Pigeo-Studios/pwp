package com.pwp.api.holiday;

import java.time.LocalDate;
import java.time.Month;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Календарь праздничных событий PWP ({@code docs/HOLIDAY_EVENTS_PLAN.md} §3): виды событий, даты обеих Пасх и окна по
 * умолчанию для года. Время — МСК, как у заданий недели. Окна по умолчанию — заготовка для пульта: core создаёт из них
 * выключенную запись, владелец правит даты и включает. Государственных и военных праздников здесь нет намеренно.
 */
public final class HolidayCalendar {
    public static final ZoneId ZONE = ZoneId.of("Europe/Moscow");

    private HolidayCalendar() {}

    /** Вид события: шаблон настроек и ключ lang {@code pwp_core.holiday.<id>}. */
    public enum Kind {
        NEWYEAR,
        VALENTINE,
        APRIL,
        EASTER,
        MCDAY,
        SUMMER,
        HALLOWEEN,
        BIRTHDAY;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static Kind byId(String id) {
            if (id == null) return null;
            for (Kind k : values()) if (k.id().equalsIgnoreCase(id.trim())) return k;
            return null;
        }
    }

    /** Окно «идёт»: с {@code start} по {@code end} включительно (дни МСК). */
    public record Span(LocalDate start, LocalDate end) {
        public Span {
            if (end.isBefore(start)) throw new IllegalArgumentException("end < start");
        }
    }

    /** Окна события: анонс, одно или два окна «идёт» (Пасха), «после» до {@code afterglowUntil} включительно. */
    public record Window(Kind kind, String eventId, LocalDate teaser, List<Span> live, LocalDate afterglowUntil) {
        public Window {
            live = List.copyOf(live);
            if (live.isEmpty()) throw new IllegalArgumentException("no live span");
        }

        public LocalDate start() {
            return live.get(0).start();
        }

        public LocalDate end() {
            return live.get(live.size() - 1).end();
        }
    }

    /** Западная (григорианская) Пасха — алгоритм Гаусса/Анонимный григорианский. */
    public static LocalDate westernEaster(int year) {
        int a = year % 19, b = year / 100, c = year % 100;
        int d = b / 4, e = b % 4, f = (b + 8) / 25, g = (b - f + 1) / 3;
        int h = (19 * a + b - d - g + 15) % 30;
        int i = c / 4, k = c % 4;
        int l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 22 * l) / 451;
        int month = (h + l - 7 * m + 114) / 31;
        int day = (h + l - 7 * m + 114) % 31 + 1;
        return LocalDate.of(year, month, day);
    }

    /** Православная Пасха (юлианская пасхалия по Миусу) в григорианском календаре. */
    public static LocalDate orthodoxEaster(int year) {
        int a = year % 4, b = year % 7, c = year % 19;
        int d = (19 * c + 15) % 30;
        int e = (2 * a + 4 * b - d + 34) % 7;
        int month = (d + e + 114) / 31;
        int day = (d + e + 114) % 31 + 1;
        // разница юлианского и григорианского календарей: 13 дней в 1900–2099
        int shift = year / 100 - year / 400 - 2;
        return LocalDate.of(year, month, day).plusDays(shift);
    }

    /**
     * Окна по умолчанию для события вида {@code kind}, которое начинается в году {@code year} (Новый год {@code year}
     * — с 19.12.{@code year} по 14.01 следующего). id — {@code <вид>_<год>}.
     */
    public static Window defaults(Kind kind, int year) {
        String id = kind.id() + "_" + year;
        return switch (kind) {
            case NEWYEAR -> new Window(
                    kind, id, d(year, 12, 12), List.of(span(d(year, 12, 19), d(year + 1, 1, 14))), d(year + 1, 1, 21));
            case VALENTINE -> new Window(
                    kind, id, d(year, 2, 8), List.of(span(d(year, 2, 12), d(year, 2, 15))), d(year, 2, 18));
            case APRIL -> new Window(
                    kind, id, d(year, 4, 1), List.of(span(d(year, 4, 1), d(year, 4, 4))), d(year, 4, 6));
            case EASTER -> easter(id, year);
            case MCDAY -> new Window(
                    kind, id, d(year, 5, 15), List.of(span(d(year, 5, 15), d(year, 5, 17))), d(year, 5, 17));
            case SUMMER -> new Window(
                    kind, id, d(year, 6, 25), List.of(span(d(year, 7, 2), d(year, 8, 15))), d(year, 8, 22));
            case HALLOWEEN -> new Window(
                    kind, id, d(year, 10, 15), List.of(span(d(year, 10, 22), d(year, 11, 1))), d(year, 11, 7));
            case BIRTHDAY -> new Window(
                    kind, id, d(year, 9, 13), List.of(span(d(year, 9, 17), d(year, 9, 21))), d(year, 9, 24));
        };
    }

    /**
     * Пасха — одно событие в два окна (решение владельца 03.12.2026: аудитория — Европа и СНГ): пт–пн вокруг западной
     * и вокруг православной. Совпали или окна сошлись (≤ 3 дней между ними) — одно окно на обе. «После» — до
     * понедельника + 3 дня, но не позже 07.05 (9 мая в окно не попадает).
     */
    static Window easter(String id, int year) {
        LocalDate w = westernEaster(year), o = orthodoxEaster(year);
        Span sw = span(w.minusDays(2), w.plusDays(1)), so = span(o.minusDays(2), o.plusDays(1));
        List<Span> live = new ArrayList<>(2);
        if (!so.start().isAfter(sw.end().plusDays(3))) live.add(span(sw.start(), so.end()));
        else {
            live.add(sw);
            live.add(so);
        }
        LocalDate after = live.get(live.size() - 1).end().plusDays(3);
        LocalDate cap = LocalDate.of(year, Month.MAY, 7);
        if (after.isAfter(cap) && !live.get(live.size() - 1).end().isAfter(cap)) after = cap;
        return new Window(Kind.EASTER, id, sw.start().minusDays(5), live, after);
    }

    private static LocalDate d(int y, int m, int day) {
        return LocalDate.of(y, m, day);
    }

    private static Span span(LocalDate a, LocalDate b) {
        return new Span(a, b);
    }
}
