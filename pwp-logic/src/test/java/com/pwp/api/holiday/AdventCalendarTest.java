package com.pwp.api.holiday;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class AdventCalendarTest {
    static final AdventCalendar.Config C = new AdventCalendar.Config(LocalDate.of(2026, 12, 20), 12, 0, 0);

    @Test
    void oneCellPerDayAfterLongMatch() {
        LocalDate d1 = LocalDate.of(2026, 12, 20);
        assertEquals(-1, AdventCalendar.open(C, AdventCalendar.State.EMPTY, d1.minusDays(1), "aas", 1800));
        assertEquals(-1, AdventCalendar.open(C, AdventCalendar.State.EMPTY, d1, "aas", 599));
        assertEquals(-1, AdventCalendar.open(C, AdventCalendar.State.EMPTY, d1, "training", 1800));
        assertEquals(0, AdventCalendar.open(C, AdventCalendar.State.EMPTY, d1, "aas", 600));
        AdventCalendar.State s = AdventCalendar.after(AdventCalendar.State.EMPTY, d1);
        // ячейка завтрашнего дня сегодня не открывается
        assertEquals(-1, AdventCalendar.open(C, s, d1, "aas", 1800));
        assertEquals(1, AdventCalendar.open(C, s, d1.plusDays(1), "aas", 1800));
    }

    @Test
    void missedCellsCatchUpTwoPerDay() {
        LocalDate d5 = LocalDate.of(2026, 12, 24);
        AdventCalendar.State s = AdventCalendar.State.EMPTY;
        int opened = 0;
        for (int i = 0; i < 5; i++) {
            int cell = AdventCalendar.open(C, s, d5, "raas", 1200);
            if (cell < 0) break;
            assertEquals(opened, cell);
            s = AdventCalendar.after(s, d5);
            opened++;
        }
        assertEquals(2, opened);
        assertEquals(2, AdventCalendar.open(C, s, d5.plusDays(1), "aas", 1200));
    }

    @Test
    void neverPastLastCell() {
        LocalDate late = LocalDate.of(2027, 1, 10);
        assertEquals(12, AdventCalendar.available(C, late));
        AdventCalendar.State full = new AdventCalendar.State(12, null, 0);
        assertEquals(-1, AdventCalendar.open(C, full, late, "aas", 1800));
    }
}
