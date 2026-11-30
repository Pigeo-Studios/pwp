package com.pwp.api.progress;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.match.Seeding;
import com.pwp.api.progress.SeedingGoal.Goal;
import com.pwp.api.progress.SeedingGoal.Kind;
import org.junit.jupiter.api.Test;

class SeedingGoalTest {
    private static final int W = Seeding.WARMUP_BELOW;

    @Test
    void goalLikeLobby() {
        assertEquals(new Goal(Kind.START, 1, 2), SeedingGoal.of(1, 2, 12, W));
        assertEquals(new Goal(Kind.MICRO, 3, 6), SeedingGoal.of(3, 2, 12, W));
        assertEquals(new Goal(Kind.FULL, 4, 12), SeedingGoal.of(8, 2, 12, W));
        assertEquals(Kind.NONE, SeedingGoal.of(12, 2, 12, W).kind());
        // сидинг выключен или неизвестен — после старта голосования ждать нечего
        assertEquals(Kind.NONE, SeedingGoal.of(3, 2, 0, W).kind());
        assertEquals(Kind.NONE, SeedingGoal.of(3, 2, -1, W).kind());
        // порог сидинга ниже разминки — «Микро» с него
        assertEquals(new Goal(Kind.MICRO, 1, 4), SeedingGoal.of(3, 2, 4, W));
        // отрицательный онлайн (битые данные) — как 0
        assertEquals(new Goal(Kind.START, 2, 2), SeedingGoal.of(-5, 2, 12, W));
    }

    @Test
    void battleTargetIsMicroWhenSeeding() {
        assertEquals(6, SeedingGoal.battleTarget(2, 20, W));
        assertEquals(4, SeedingGoal.battleTarget(2, 4, W));
        // без сидинга — старт голосования, но не меньше 2
        assertEquals(8, SeedingGoal.battleTarget(8, 0, W));
        assertEquals(2, SeedingGoal.battleTarget(0, 0, W));
    }

    @Test
    void halfwayCallsBetweenHalfAndTarget() {
        // «Микро» с 6: зовём при 3–5
        assertFalse(SeedingGoal.halfway(2, 6));
        assertTrue(SeedingGoal.halfway(3, 6));
        assertTrue(SeedingGoal.halfway(5, 6));
        assertFalse(SeedingGoal.halfway(6, 6));
        // нечётный порог — половина вверх
        assertEquals(4, SeedingGoal.half(7));
        assertFalse(SeedingGoal.halfway(3, 7));
        assertTrue(SeedingGoal.halfway(4, 7));
        // порог 2: половина = 2 = порог — призыв выключен (один игрок не повод звать)
        assertFalse(SeedingGoal.halfway(1, 2));
        assertFalse(SeedingGoal.halfway(2, 2));
        // порог 3: зовём при 2
        assertTrue(SeedingGoal.halfway(2, 3));
    }
}
