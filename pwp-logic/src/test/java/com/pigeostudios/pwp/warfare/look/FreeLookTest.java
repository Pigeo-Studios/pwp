package com.pigeostudios.pwp.warfare.look;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FreeLookTest {

    @Test
    void releaseReturnsToZero() {
        var o = new FreeLook.Offset(90F, -20F);
        var half = FreeLook.release(o, 1F);
        assertTrue(Math.abs(half.yaw()) < 90F && Math.abs(half.yaw()) > 0F);
        var done = FreeLook.release(o, 40F);
        assertSame(FreeLook.Offset.ZERO, done);
        assertEquals(o, FreeLook.release(o, 0F));
    }

    @Test
    void absoluteViewDoesNotFollowBody() {
        // тело «догоняет» камеру (бег) — без движения мыши камера стоит на месте, а не уезжает
        var v = new FreeLook.View(10F, 0F);
        for (int i = 0; i < 100; i++) v = FreeLook.turn(v, 0F, 0F, v.yaw());
        assertEquals(10F, v.yaw(), 1e-4);
    }

    @Test
    void absoluteViewClampedAroundBodyAcrossWrap() {
        // мышь двигается малыми шагами: упор в +MAX_YAW от тела и через переход 180/-180
        var v = new FreeLook.View(170F, 0F);
        for (int i = 0; i < 40; i++) v = FreeLook.turn(v, 10F, 0F, 170F);
        assertEquals(170F + FreeLook.MAX_YAW, v.yaw(), 1e-3);
        v = FreeLook.turn(new FreeLook.View(-170F, 0F), 0F, 0F, 170F);
        assertEquals(190F, v.yaw(), 1e-3);
        assertEquals(20F, FreeLook.offsetOf(v, 170F, 0F).yaw(), 1e-3);
        assertEquals(90F, FreeLook.turn(v, 0F, 500F, 170F).pitch());
    }
}
