package com.pigeostudios.pwp.warfare.hud;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class MagazineRowTest {
    @Test
    void fullKit() {
        MagazineRow.View v = MagazineRow.of(30, 30, 180, 8);
        assertEquals(1F, v.loaded());
        assertEquals(6, v.full());
        assertEquals(0F, v.partial());
        assertEquals(0, v.more());
    }

    @Test
    void partialLastAndLoaded() {
        MagazineRow.View v = MagazineRow.of(15, 30, 75, 8);
        assertEquals(0.5F, v.loaded());
        assertEquals(2, v.full());
        assertEquals(0.5F, v.partial());
        assertEquals(3, v.spareIcons());
    }

    @Test
    void overflowGoesToNumber() {
        MagazineRow.View v = MagazineRow.of(100, 100, 1050, 4);
        assertEquals(4, v.full());
        assertEquals(0F, v.partial());
        assertEquals(7, v.more()); // 10 полных + 1 неполный − 4 показанных
    }

    @Test
    void garbageInput() {
        MagazineRow.View v = MagazineRow.of(40, 0, -5, 0);
        assertEquals(1F, v.loaded());
        assertEquals(0, v.spareIcons());
    }
}
