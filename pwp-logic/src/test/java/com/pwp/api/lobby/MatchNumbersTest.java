package com.pwp.api.lobby;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class MatchNumbersTest {
    private static final int BASE = 25566;

    @Test
    void twelveMatchesInARowStayOnTheFirstPorts() {
        MatchNumbers numbers = new MatchNumbers();
        for (int i = 0; i < 12; i++) {
            int n = numbers.acquire();
            assertEquals(1, n);
            assertEquals(25566, MatchNumbers.gamePort(BASE, n));
            assertEquals(24455, MatchNumbers.voicePort(n));
            numbers.release(n);
        }
    }

    @Test
    void twelveOverlappingMatchesNeverGoAboveTheNumberOfSimultaneousOnes() {
        // следующий матч поднимается (предпрогрев), пока прошлые ещё идут: одновременно — до {@code simultaneous}
        for (int simultaneous = 1; simultaneous <= 3; simultaneous++) {
            MatchNumbers numbers = new MatchNumbers();
            List<Integer> running = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                if (running.size() == simultaneous) numbers.release(running.remove(0));
                int n = numbers.acquire();
                assertFalse(running.contains(n), "номер живого матча выдан повторно: " + n);
                running.add(n);
                assertTrue(MatchNumbers.gamePort(BASE, n) <= 25565 + simultaneous, "порт игры вне диапазона");
                assertTrue(MatchNumbers.voicePort(n) <= 24454 + simultaneous, "порт голоса вне диапазона");
            }
        }
    }

    @Test
    void takesTheSmallestFreeNumber() {
        MatchNumbers numbers = new MatchNumbers();
        assertEquals(1, numbers.acquire());
        assertEquals(2, numbers.acquire());
        assertEquals(3, numbers.acquire());
        numbers.release(2);
        assertFalse(numbers.isTaken(2));
        assertEquals(2, numbers.acquire());
        assertEquals(4, numbers.acquire());
        numbers.release(1);
        numbers.release(3);
        assertEquals(1, numbers.acquire());
        assertEquals(3, numbers.acquire());
    }

    @Test
    void releasingTwiceOrAForeignNumberDoesNotShiftAnything() {
        MatchNumbers numbers = new MatchNumbers();
        numbers.acquire();
        numbers.acquire();
        numbers.release(1);
        numbers.release(1);
        numbers.release(7);
        assertEquals(1, numbers.acquire());
        assertEquals(3, numbers.acquire());
    }

    @Test
    void simultaneousLaunchesGetDifferentNumbers() throws Exception {
        MatchNumbers numbers = new MatchNumbers();
        int threads = 8;
        int each = 50;
        Set<Integer> seen = ConcurrentHashMap.newKeySet();
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> tasks = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                tasks.add(pool.submit(() -> {
                    go.await();
                    for (int i = 0; i < each; i++) {
                        int n = numbers.acquire();
                        assertTrue(seen.add(n), "один номер двум запускам: " + n);
                    }
                    return null;
                }));
            }
            go.countDown();
            for (Future<?> f : tasks) f.get();
        } finally {
            pool.shutdownNow();
        }
        assertEquals(threads * each, seen.size());
        for (int n = 1; n <= threads * each; n++) assertTrue(seen.contains(n));
    }

    @Test
    void folderName() {
        assertEquals("match_01", MatchNumbers.folder(1));
        assertEquals("match_12", MatchNumbers.folder(12));
        assertEquals("match_100", MatchNumbers.folder(100));
    }

    @Test
    void crashArchiveOfTheSameFolderAndSecondIsNotOverwritten() {
        Set<String> existing = new java.util.HashSet<>();
        String first = MatchNumbers.archiveName("match_01", "20261205-120000", existing::contains);
        assertEquals("match_01-20261205-120000", first);
        existing.add(first);
        String second = MatchNumbers.archiveName("match_01", "20261205-120000", existing::contains);
        assertEquals("match_01-20261205-120000-2", second);
        existing.add(second);
        assertEquals(
                "match_01-20261205-120000-3",
                MatchNumbers.archiveName("match_01", "20261205-120000", existing::contains));
    }
}
