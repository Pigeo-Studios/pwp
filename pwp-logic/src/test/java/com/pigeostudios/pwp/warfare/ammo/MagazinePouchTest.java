package com.pigeostudios.pwp.warfare.ammo;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class MagazinePouchTest {
    @Test
    void freshKitBecomesFullMags() {
        assertArrayEquals(new int[] {30, 30, 30, 30, 30, 30}, MagazinePouch.reconcile(null, 180, 30));
        assertArrayEquals(new int[] {30, 30, 10}, MagazinePouch.reconcile(new int[0], 70, 30));
    }

    @Test
    void tacticalReloadKeepsPartialMag() {
        // 12 в стволе, 3 полных в подсумке: вставили полный, вынутый с 12 — в подсумок
        MagazinePouch.Swap s = MagazinePouch.reload(new int[] {30, 30, 30}, 90, 30, 12);
        assertEquals(30, s.insert());
        assertArrayEquals(new int[] {30, 30, 12}, s.pouch());
        // россыпь после перезарядки: 90 − 30 + 12 = сумма подсумка
        assertEquals(90 - 30 + 12, Arrays.stream(s.pouch()).sum());
    }

    @Test
    void reloadPicksFullestAndDropsEmpty() {
        MagazinePouch.Swap s = MagazinePouch.reload(new int[] {12, 25, 7}, 44, 30, 0);
        assertEquals(25, s.insert());
        assertArrayEquals(new int[] {12, 7}, s.pouch());
    }

    @Test
    void noSpareMags() {
        assertNull(MagazinePouch.reload(new int[] {30}, 0, 30, 5));
    }

    @Test
    void resupplyTopsUpPartialsFirst() {
        // пополнение +40: доливаем 12 → 30 (18), 7 → 29 (22) … остаток новым магазином
        assertArrayEquals(new int[] {30, 30, 30}, MagazinePouch.reconcile(new int[] {12, 7}, 90, 30));
        assertArrayEquals(new int[] {30, 30, 30, 1}, MagazinePouch.reconcile(new int[] {12, 7}, 91, 30));
    }

    @Test
    void shortageTakenFromEmptiest() {
        assertArrayEquals(new int[] {30, 10}, MagazinePouch.reconcile(new int[] {30, 12, 5}, 40, 30));
        assertArrayEquals(new int[0], MagazinePouch.reconcile(new int[] {30, 12}, 0, 30));
    }

    @Test
    void smallerMagClamps() {
        // сняли расширенный магазин: 45 → 30, лишние 15 доливают неполный
        assertArrayEquals(new int[] {30, 30, 30}, MagazinePouch.reconcile(new int[] {45, 30, 15}, 90, 30));
    }
}
