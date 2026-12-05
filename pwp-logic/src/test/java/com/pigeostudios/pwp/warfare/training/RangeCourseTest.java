package com.pigeostudios.pwp.warfare.training;

import static org.junit.jupiter.api.Assertions.*;

import com.pigeostudios.pwp.warfare.training.RangeCourse.Event;
import com.pigeostudios.pwp.warfare.training.RangeCourse.Gate;
import com.pigeostudios.pwp.warfare.training.RangeCourse.Run;
import com.pigeostudios.pwp.warfare.training.RangeCourse.Step;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Трасса «Стрельбища»: старт на выезде из первых ворот, отсечки по порядку, финиш, сброс. */
class RangeCourseTest {
    private static final RangeCourse LINE =
            new RangeCourse(List.of(new Gate(0, 0, 5), new Gate(50, 0, 5), new Gate(100, 0, 5)));

    @Test
    void fullRun() {
        Run run = new Run();
        assertEquals(Event.NONE, LINE.update(run, -20, 0, 0, true).event());
        assertEquals(Event.ARMED, LINE.update(run, 0, 0, 10, true).event());
        // стоит в старте — таймер не идёт
        assertEquals(Event.NONE, LINE.update(run, 1, 0, 100, true).event());
        assertFalse(run.timing());
        Step started = LINE.update(run, 10, 0, 200, true);
        assertEquals(Event.STARTED, started.event());
        assertEquals(1, started.gate());
        Step gate = LINE.update(run, 50, 2, 300, true);
        assertEquals(Event.GATE, gate.event());
        assertEquals(1, gate.gate());
        assertEquals(100, gate.elapsed());
        Step fin = LINE.update(run, 99, 0, 440, true);
        assertEquals(Event.FINISHED, fin.event());
        assertEquals(240, fin.elapsed());
        assertFalse(run.active());
    }

    @Test
    void gatesOnlyInOrder() {
        Run run = new Run();
        LINE.update(run, 0, 0, 0, true);
        LINE.update(run, 10, 0, 1, true);
        // срезал сразу к финишу — не засчитано
        assertEquals(Event.NONE, LINE.update(run, 100, 0, 50, true).event());
        assertEquals(1, run.next());
    }

    @Test
    void backToStartRestartsTimer() {
        Run run = new Run();
        LINE.update(run, 0, 0, 0, true);
        LINE.update(run, 10, 0, 5, true);
        assertTrue(run.timing());
        assertEquals(Event.ARMED, LINE.update(run, 0, 0, 30, true).event());
        assertFalse(run.timing());
        assertEquals(Event.STARTED, LINE.update(run, 10, 0, 40, true).event());
        assertEquals(10, LINE.update(run, 50, 0, 50, true).elapsed());
    }

    @Test
    void leavingDriverSeatOrTimeoutAborts() {
        Run run = new Run();
        LINE.update(run, 0, 0, 0, true);
        LINE.update(run, 10, 0, 1, true);
        assertEquals(Event.ABORTED, LINE.update(run, 10, 0, 2, false).event());
        assertFalse(run.active());
        // не на трассе — выход из машины ничего не шлёт
        assertEquals(Event.NONE, LINE.update(run, 10, 0, 3, false).event());

        LINE.update(run, 0, 0, 10, true);
        LINE.update(run, 10, 0, 11, true);
        assertEquals(
                Event.ABORTED,
                LINE.update(run, 20, 0, 12 + RangeCourse.TIMEOUT_TICKS, true).event());
    }

    @Test
    void ringStartsAndFinishesInSameGate() {
        RangeCourse ring = RangeCourse.ring(0, 0, 80, 6, 8, 0);
        assertTrue(ring.valid());
        assertEquals(7, ring.gates().size());
        assertEquals(ring.gates().get(0), ring.gates().get(6));
        Run run = new Run();
        Gate s = ring.gates().get(0);
        ring.update(run, s.x(), s.z(), 0, true);
        ring.update(run, s.x() - 30, s.z(), 1, true);
        long t = 2;
        Step last = null;
        for (int i = 1; i < ring.gates().size(); i++) {
            Gate g = ring.gates().get(i);
            last = ring.update(run, g.x(), g.z(), t += 100, true);
        }
        assertEquals(Event.FINISHED, last.event());
    }

    @Test
    void radiusClampedAndValidity() {
        assertEquals(RangeCourse.MIN_RADIUS, new Gate(0, 0, 1).r());
        assertEquals(RangeCourse.MAX_RADIUS, new Gate(0, 0, 99).r());
        assertFalse(new RangeCourse(List.of(new Gate(0, 0, 5))).valid());
        assertEquals(
                Event.NONE,
                new RangeCourse(List.of()).update(new Run(), 0, 0, 0, true).event());
    }

    @Test
    void bestAndFormat() {
        assertTrue(RangeCourse.isBest(0, 100));
        assertTrue(RangeCourse.isBest(200, 100));
        assertFalse(RangeCourse.isBest(100, 150));
        assertFalse(RangeCourse.isBest(100, 0));
        assertEquals("0:00.0", RangeCourse.format(0));
        assertEquals("1:23.4", RangeCourse.format(20 * 83 + 8));
        assertEquals("0:05.5", RangeCourse.format(111));
    }
}
