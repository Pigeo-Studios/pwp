package com.pwp.api.cosmetics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class ItemTraitsTest {
    @Test
    void wearBuckets() {
        assertEquals(ItemTraits.Wear.PRISTINE, ItemTraits.wear(0));
        assertEquals(ItemTraits.Wear.PRISTINE, ItemTraits.wear(69));
        assertEquals(ItemTraits.Wear.LIGHT, ItemTraits.wear(70));
        assertEquals(ItemTraits.Wear.FIELD, ItemTraits.wear(379));
        assertEquals(ItemTraits.Wear.WORN, ItemTraits.wear(449));
        assertEquals(ItemTraits.Wear.BATTLE, ItemTraits.wear(450));
        assertEquals(ItemTraits.Wear.BATTLE, ItemTraits.wear(5000));
        assertEquals(ItemTraits.Wear.PRISTINE, ItemTraits.wear(-3));
        assertEquals("pwp_cosmetics.wear.field", ItemTraits.Wear.FIELD.langKey());
    }

    @Test
    void rollsStayInRange() {
        assertEquals(0, ItemTraits.rollWear(0));
        assertEquals(999, ItemTraits.rollWear(1.0));
        assertEquals(999, ItemTraits.rollPattern(0.99999));
        assertEquals(500, ItemTraits.rollPattern(0.5));
        assertEquals(0, ItemTraits.rollPattern(-1));
    }

    @Test
    void labels() {
        assertEquals("0.007", ItemTraits.wearText(7));
        assertEquals("0.999", ItemTraits.wearText(1200));
        assertEquals("#12", ItemTraits.serialText(12));
        assertEquals("", ItemTraits.serialText(null));
        assertEquals("", ItemTraits.serialText(0));
    }

    @Test
    void nametagCleaning() {
        assertEquals("Бабушкин нож", ItemTraits.cleanNametag("  Бабушкин   нож "));
        assertEquals("", ItemTraits.cleanNametag("   "), "пусто = снять");
        assertEquals("Ok-1_2.'!?", ItemTraits.cleanNametag("Ok-1_2.'!?"));
        assertNull(ItemTraits.cleanNametag("§cКрасный"), "§-коды");
        assertNull(ItemTraits.cleanNametag("a\u0000b"));
        assertNull(ItemTraits.cleanNametag("x".repeat(25)));
        assertNull(ItemTraits.cleanNametag(null));
    }
}
