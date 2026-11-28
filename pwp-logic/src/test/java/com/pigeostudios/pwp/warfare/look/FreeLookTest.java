package com.pigeostudios.pwp.warfare.look;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FreeLookTest {

    @Test
    void yawClampedAndPitchKeepsCameraInRange() {
        var o = FreeLook.turn(FreeLook.Offset.ZERO, 200F, 0F, 0F);
        assertEquals(FreeLook.MAX_YAW, o.yaw());
        o = FreeLook.turn(FreeLook.Offset.ZERO, -500F, 0F, 0F);
        assertEquals(-FreeLook.MAX_YAW, o.yaw());
        // ствол смотрит вниз на 60°, камеру можно опустить ещё только на 30°
        o = FreeLook.turn(FreeLook.Offset.ZERO, 0F, 80F, 60F);
        assertEquals(30F, o.pitch());
        o = FreeLook.turn(FreeLook.Offset.ZERO, 0F, -200F, 60F);
        assertEquals(-150F, o.pitch());
    }

    @Test
    void releaseReturnsToZero() {
        var o = new FreeLook.Offset(90F, -20F);
        var half = FreeLook.release(o, 1F);
        assertTrue(Math.abs(half.yaw()) < 90F && Math.abs(half.yaw()) > 0F);
        var done = FreeLook.release(o, 40F);
        assertSame(FreeLook.Offset.ZERO, done);
        assertEquals(o, FreeLook.release(o, 0F));
    }
}
