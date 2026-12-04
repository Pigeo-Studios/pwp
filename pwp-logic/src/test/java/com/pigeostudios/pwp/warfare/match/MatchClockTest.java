package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Время боя: тик GO на сервере, метка старта на клиенте, сброс и формат. */
class MatchClockTest {
    @Test
    void serverRemembersGoTickAndResets() {
        long go = MatchClock.goTick(true, -1, 1000);
        assertEquals(1000, go);
        assertEquals(1000, MatchClock.goTick(true, go, 5000)); // идёт — прежний
        assertEquals(-1, MatchClock.goTick(false, go, 6000)); // кончился — сброс
        assertEquals(7000, MatchClock.goTick(true, -1, 7000)); // следующий бой — с нуля
        assertEquals(4000, MatchClock.elapsedTicks(true, 1000, 5000));
        assertEquals(-1, MatchClock.elapsedTicks(false, 1000, 5000));
        assertEquals(-1, MatchClock.elapsedTicks(true, -1, 5000));
        assertEquals(0, MatchClock.elapsedTicks(true, 6000, 5000));
    }

    @Test
    void joinMidBattleShowsMatchTimeNotTimeSinceJoin() {
        // зашёл через 29:37 после GO: метки не было — время с сервера
        long now = 10_000_000L;
        long ticks = (29 * 60 + 37) * 20L;
        long start = MatchClock.startMillis(true, ticks, now, 0);
        assertEquals("00:29:37", MatchClock.format(MatchClock.elapsedSeconds(start, now)));
    }

    @Test
    void staleStampFromPreviousMatchIsReplaced() {
        // старая метка час назад, сервер говорит «бой идёт 10 с» — берём серверную
        long now = 50_000_000L;
        long start = MatchClock.startMillis(true, 200, now, now - 3_600_000L);
        assertEquals(10, MatchClock.elapsedSeconds(start, now));
    }

    @Test
    void smallLagNeverMovesTimeBackwards() {
        long now = 1_000_000L;
        long start = MatchClock.startMillis(true, 20 * 100, now, 0); // 100 с
        // следующий синк через 1 с, но пакет опоздал на 300 мс: сервер «моложе» локального счёта
        long later = now + 1000;
        long next = MatchClock.startMillis(true, 20 * 100 + 14, later, start);
        assertEquals(start, next);
        assertEquals(101, MatchClock.elapsedSeconds(next, later));
    }

    @Test
    void notStartedAndOldServer() {
        assertEquals(0, MatchClock.startMillis(false, 500, 1000, 900));
        assertEquals(0, MatchClock.elapsedSeconds(0, 1000));
        assertEquals("00:00:00", MatchClock.format(MatchClock.elapsedSeconds(0, 123456)));
        // старый сервер без времени: прежнее поведение — своя метка
        assertEquals(900, MatchClock.startMillis(true, -1, 1000, 900));
        assertEquals(1000, MatchClock.startMillis(true, -1, 1000, 0));
    }

    @Test
    void formatSquadStyleAndClamped() {
        assertEquals("00:00:00", MatchClock.format(0));
        assertEquals("01:02:03", MatchClock.format(3723));
        assertEquals("99:59:59", MatchClock.format(1_000_000));
        assertEquals("00:00:00", MatchClock.format(-5));
    }
}
