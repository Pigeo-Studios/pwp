package com.pigeostudios.pwp.movement;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SprintJumpGuardTest {
    private static final long CD = 1_000;

    @Test
    void honestJumpsWithJitterAreNeverPunished() {
        SprintJumpGuard g = new SprintJumpGuard();
        long t = 0;
        for (int i = 0; i < 50; i++) {
            // клиент прыгает ровно по кулдауну, пакет приходит на сервер с разбросом до 200 мс раньше
            long jitter = (i % 3 == 0) ? -200 : (i % 3 == 1 ? 150 : 0);
            assertFalse(g.onJump(t + jitter, CD), "прыжок " + i);
            t += CD;
        }
    }

    @Test
    void singleFalseJumpIsForgiven() {
        SprintJumpGuard g = new SprintJumpGuard();
        assertFalse(g.onJump(0, CD)); // подброс взрывом — сервер принял за прыжок
        assertFalse(g.onJump(300, CD), "одно нарушение прощается");
        assertFalse(g.onJump(1_300, CD), "следующий прыжок после кулдауна — чистый, счёт обнулён");
        assertFalse(g.onJump(1_600, CD), "снова одно нарушение — снова прощено");
    }

    @Test
    void repeatedFastJumpsArePunished() {
        SprintJumpGuard g = new SprintJumpGuard();
        assertFalse(g.onJump(0, CD));
        assertFalse(g.onJump(400, CD));
        assertTrue(g.onJump(800, CD), "второе нарушение подряд — наказание");
        assertTrue(g.onJump(1_000, CD), "наказанный прыжок метку не продлевает, но подряд — снова наказание");
        assertFalse(g.onJump(1_400, CD), "после кулдауна — чисто");
    }
}
