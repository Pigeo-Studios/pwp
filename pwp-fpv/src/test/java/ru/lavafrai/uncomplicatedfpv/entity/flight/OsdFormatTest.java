package ru.lavafrai.uncomplicatedfpv.entity.flight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class OsdFormatTest {
    @Test
    void rssiAndLinkQualityFollowSignal() {
        assertEquals(-50, OsdFormat.rssiDbm(1.0));
        assertEquals(-105, OsdFormat.rssiDbm(0.0));
        assertEquals(100, OsdFormat.linkQuality(1.0));
        assertEquals(100, OsdFormat.linkQuality(0.6));
        assertEquals(50, OsdFormat.linkQuality(0.3));
        assertEquals(0, OsdFormat.linkQuality(0.0));
    }

    @Test
    void homeArrowRelativeToNose() {
        // Дрон смотрит на юг (+Z, yaw 0): оператор позади (на севере) — стрелка вниз
        assertEquals("↓", OsdFormat.homeArrow(0.0, 0.0, -10.0));
        assertEquals("↑", OsdFormat.homeArrow(0.0, 0.0, 10.0));
        // yaw 0, оператор на −X (запад) — для смотрящего на юг это справа
        assertEquals("→", OsdFormat.homeArrow(0.0, -10.0, 0.0));
        assertEquals("←", OsdFormat.homeArrow(0.0, 10.0, 0.0));
        // Дрон смотрит на запад (yaw 90), оператор на западе — прямо
        assertEquals("↑", OsdFormat.homeArrow(90.0, -10.0, 0.0));
        assertEquals("↗", OsdFormat.homeArrow(0.0, -10.0, 10.0));
    }

    @Test
    void timerAndHeading() {
        assertEquals("00:00", OsdFormat.timer(0));
        assertEquals("01:05", OsdFormat.timer(65 * 20));
        assertEquals("75:00", OsdFormat.timer(75L * 60 * 20));
        assertEquals(0, OsdFormat.heading(180.0)); // смотрит на север
        assertEquals(180, OsdFormat.heading(0.0));
        assertEquals(270, OsdFormat.heading(90.0));
        assertEquals("NE", OsdFormat.compassLabel(45));
        assertEquals("N", OsdFormat.compassLabel(360));
        assertNull(OsdFormat.compassLabel(30));
    }
}
