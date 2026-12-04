package com.pwp.coreclient.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class KeyLabelsTest {
    @Test
    void lettersDigitsAndPunctuationAreLatin() {
        assertEquals("J", KeyLabels.latin(74));
        assertEquals("A", KeyLabels.latin(65));
        assertEquals("Z", KeyLabels.latin(90));
        assertEquals("5", KeyLabels.latin(53));
        assertEquals("[", KeyLabels.latin(91));
        assertEquals("`", KeyLabels.latin(96));
    }

    @Test
    void nonPrintableKeysFallBackToMinecraftName() {
        assertNull(KeyLabels.latin(258)); // Tab
        assertNull(KeyLabels.latin(342)); // Left Alt
        assertNull(KeyLabels.latin(290)); // F1
        assertNull(KeyLabels.latin(-1));
    }

    @Test
    void keypadDigitsAreMarked() {
        assertEquals("Num0", KeyLabels.latin(320)); // KP_0
        assertEquals("Num9", KeyLabels.latin(329)); // KP_9
        assertNull(KeyLabels.latin(330)); // KP_DECIMAL
    }

    @Test
    void mouseButtons() {
        assertEquals("right", KeyLabels.mouse(1));
        assertNull(KeyLabels.mouse(4));
    }
}
