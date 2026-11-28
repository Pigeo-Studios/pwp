package com.pigeostudios.pwp.warfare.kit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class KitAltSlotsTest {
    @Test
    void categories() {
        assertEquals("PRIMARY", KitAltSlots.category(41));
        assertEquals("PRIMARY", KitAltSlots.category(44));
        assertEquals("SECONDARY", KitAltSlots.category(46));
        assertEquals("SPECIAL", KitAltSlots.category(47));
        assertEquals("THROWABLE", KitAltSlots.category(48));
        assertNull(KitAltSlots.category(5));
        assertEquals(0, KitAltSlots.baseSlot("PRIMARY"));
        assertEquals(3, KitAltSlots.baseSlot("SPECIAL"));
    }

    @Test
    void markersFollowSlotsAndKeepSkins() {
        Map<Integer, List<String>> skins = new HashMap<>();
        skins.put(41, List.of("__ALT__SPECIAL", "skin_a")); // старая ручная метка заменяется
        skins.put(5, List.of("__ALT__PRIMARY")); // рюкзак — метку снимаем
        skins.put(47, List.of("__ALT__SPECIAL")); // слот пуст — метка уходит
        skins.put(0, List.of("skin_main")); // базовые слоты не трогаем
        Set<Integer> occupied = Set.of(41, 42, 45);
        KitAltSlots.applyMarkers(skins, occupied::contains);
        assertEquals(List.of("__ALT__PRIMARY", "skin_a"), skins.get(41));
        assertEquals(List.of("__ALT__PRIMARY"), skins.get(42));
        assertEquals(List.of("__ALT__SECONDARY"), skins.get(45));
        assertFalse(skins.containsKey(5));
        assertFalse(skins.containsKey(47));
        assertEquals(List.of("skin_main"), skins.get(0));
    }

    @Test
    void issues() {
        Map<Integer, String> items = new HashMap<>();
        Map<Integer, String> guns = new HashMap<>();
        items.put(0, "tacz:modern_kinetic_gun");
        guns.put(0, "tacz:m4a1");
        items.put(41, "tacz:modern_kinetic_gun");
        guns.put(41, "tacz:m4a1"); // тот же ствол с прицелом — норма
        items.put(42, "tacz:modern_kinetic_gun");
        guns.put(42, "tacz:ak47"); // другой ствол
        items.put(45, "tacz:modern_kinetic_gun"); // вторички в слоте 1 нет
        var out = KitAltSlots.issues(items::get, guns::get);
        assertEquals(List.of(new KitAltSlots.Issue(42, "other_gun"), new KitAltSlots.Issue(45, "no_base")), out);
    }

    @Test
    void existingKitsUnchanged() {
        // киты из content/: варианты ствола в 41–42 с меткой PRIMARY — после сохранения то же самое
        Map<Integer, List<String>> skins = new HashMap<>();
        skins.put(41, List.of("__ALT__PRIMARY"));
        skins.put(42, List.of("__ALT__PRIMARY"));
        Map<Integer, List<String>> before = new HashMap<>(skins);
        KitAltSlots.applyMarkers(skins, s -> s == 41 || s == 42);
        assertEquals(before, skins);
    }
}
