package com.pigeostudios.pwp.warfare.hud;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class MagazineRowTest {
    @Test
    void fullKit() {
        MagazineRow.View v = MagazineRow.of(30, 30, new int[] {30, 30, 30, 30, 30, 30}, 8);
        assertEquals(1F, v.loaded());
        assertEquals(6, v.spareIcons());
        assertEquals(0, v.more());
    }

    @Test
    void partialSparesKeepTheirFill() {
        MagazineRow.View v = MagazineRow.of(15, 30, new int[] {30, 15, 6}, 8);
        assertEquals(0.5F, v.loaded());
        assertArrayEquals(new float[] {1F, 0.5F, 0.2F}, v.spares());
    }

    @Test
    void overflowGoesToNumber() {
        MagazineRow.View v = MagazineRow.of(100, 100, new int[] {100, 100, 100, 100, 100, 50}, 4);
        assertEquals(4, v.spareIcons());
        assertEquals(2, v.more());
    }

    @Test
    void garbageInput() {
        MagazineRow.View v = MagazineRow.of(40, 0, null, 0);
        assertEquals(1F, v.loaded());
        assertEquals(0, v.spareIcons());
        assertEquals(0, v.more());
    }
}
