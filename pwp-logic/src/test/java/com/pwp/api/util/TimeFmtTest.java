package com.pwp.api.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class TimeFmtTest {
    @Test
    void mssBasic() {
        assertEquals("0:00", TimeFmt.mss(0));
        assertEquals("0:09", TimeFmt.mss(9));
        assertEquals("1:15", TimeFmt.mss(75));
        assertEquals("60:00", TimeFmt.mss(3600));
        assertEquals("62:05", TimeFmt.mss(3725));
    }

    @Test
    void negativeIsZero() {
        assertEquals("0:00", TimeFmt.mss(-5));
        assertEquals("00:00", TimeFmt.mmss(-1));
    }

    @Test
    void mmssPadsMinutes() {
        assertEquals("00:00", TimeFmt.mmss(0));
        assertEquals("01:15", TimeFmt.mmss(75));
        assertEquals("62:05", TimeFmt.mmss(3725));
    }
}
