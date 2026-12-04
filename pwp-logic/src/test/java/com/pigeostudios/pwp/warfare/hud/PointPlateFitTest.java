package com.pigeostudios.pwp.warfare.hud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PointPlateFitTest {
    private static final int LEAD = 16, PAD = 4, BASE = 180;

    @Test
    void shortNameKeepsBaseWidth() {
        PointPlateFit.Fit f = PointPlateFit.fit(40, 60, LEAD, PAD, BASE, 300);
        assertEquals(BASE, f.width());
        assertFalse(f.nameOwnLine());
        assertTrue(f.nameWidth() >= 40);
    }

    @Test
    void longNameWidensInsteadOfEllipsis() {
        // «Центральная площадь» (≈114) + «ОСПАРИВАЕТСЯ» (≈72): 16+114+8+72+4 = 214 > 180 → плашка 214
        PointPlateFit.Fit f = PointPlateFit.fit(114, 72, LEAD, PAD, BASE, 300);
        assertEquals(214, f.width());
        assertFalse(f.nameOwnLine());
        assertEquals(114, f.nameWidth());
    }

    @Test
    void narrowStackPutsNameOnOwnLine() {
        PointPlateFit.Fit f = PointPlateFit.fit(114, 72, LEAD, PAD, BASE, 160);
        assertTrue(f.nameOwnLine());
        assertTrue(f.width() <= 160);
        assertEquals(f.width() - LEAD - PAD, f.nameWidth());
        assertTrue(f.nameWidth() >= 114);
    }

    @Test
    void veryLongNameWrapsInOwnLine() {
        PointPlateFit.Fit f = PointPlateFit.fit(400, 72, LEAD, PAD, BASE, 200);
        assertTrue(f.nameOwnLine());
        assertEquals(200, f.width());
        assertEquals(180, f.nameWidth()); // экран переносит имя по словам в эту ширину
    }
}
