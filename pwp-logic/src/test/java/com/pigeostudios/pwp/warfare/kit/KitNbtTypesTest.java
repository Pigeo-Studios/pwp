package com.pigeostudios.pwp.warfare.kit;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.pigeostudios.pwp.warfare.kit.KitNbtTypes.Kind;
import org.junit.jupiter.api.Test;

class KitNbtTypesTest {
    @Test
    void ammoInMagazineIsInt() {
        // 9 патронов байтом TaCZ не видит — пустой магазин у всего оружия кита
        assertEquals(Kind.INT, KitNbtTypes.of("GunCurrentAmmoCount"));
        assertEquals(Kind.INT, KitNbtTypes.of("AmmoCount"));
    }

    @Test
    void bulletInBarrelStaysByte() {
        // «1» в стволе TaCZ читает только байтом: в int его ломать нельзя
        assertEquals(Kind.BYTE, KitNbtTypes.of("HasBulletInBarrel"));
        assertEquals(Kind.BYTE, KitNbtTypes.of("AttachmentLock"));
    }

    @Test
    void heatIsFloat() {
        assertEquals(Kind.FLOAT, KitNbtTypes.of("HeatAmount"));
    }

    @Test
    void unknownKeysKeepNarrowing() {
        assertEquals(Kind.AUTO, KitNbtTypes.of("Damage"));
        assertEquals(Kind.AUTO, KitNbtTypes.of(null));
    }
}
