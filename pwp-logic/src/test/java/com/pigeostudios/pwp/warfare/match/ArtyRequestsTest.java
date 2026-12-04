package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ArtyRequestsTest {
    @Test
    void repeatIsThrottled() {
        assertEquals(0, ArtyRequests.repeatWaitSeconds(0)); // прежнего запроса нет
        assertEquals(30, ArtyRequests.repeatWaitSeconds(ArtyRequests.LIFE_TICKS));
        assertEquals(20, ArtyRequests.repeatWaitSeconds(ArtyRequests.LIFE_TICKS - 200));
        assertEquals(0, ArtyRequests.repeatWaitSeconds(ArtyRequests.LIFE_TICKS - ArtyRequests.REPEAT_TICKS));
    }
}
