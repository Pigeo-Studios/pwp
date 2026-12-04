package com.pwp.api.cosmetics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

class KnifeSkinTest {
    static final Predicate<String> BASES = KnifeSkin::isCs2Knife;

    @Test
    void parse() {
        assertEquals(
                new KnifeSkin("knife_karobsidian", "cs2_wt:bayonet", "cs2_wt:karobsidian"),
                KnifeSkin.parse("knife_karobsidian", "KNIFE", "cs2_wt:bayonet", "melee:cs2_wt:karobsidian"));
        assertNull(KnifeSkin.parse("x", "WEAPON", "cs2_wt:bayonet", "melee:pwp:x"), "не слот ножа");
        assertNull(KnifeSkin.parse("x", "KNIFE", "cs2_wt:bayonet", "display:pwp:x"));
        assertNull(KnifeSkin.parse("x", "KNIFE", "", "melee:pwp:x"), "нет базы");
        assertNull(KnifeSkin.parse("x", "KNIFE", "cs2_wt:bayonet", "melee:"));
        assertEquals("melee:pwp:x", KnifeSkin.modelPath("pwp:x"));
    }

    @Test
    void decideTouchesOnlyDisplay() {
        // кит-нож + надет скин → поставить вид (id ножа не меняется — урон тот же)
        assertEquals(KnifeSkin.Action.SET, KnifeSkin.decide("cs2_wt:karobsidian", "cs2_wt:bayonet", "", false, BASES));
        assertEquals(KnifeSkin.Action.SET, KnifeSkin.decide("cs2_wt:m9sapphire", "cs2_wt:talon", "", false, BASES));
        // уже стоит
        assertEquals(
                KnifeSkin.Action.NONE,
                KnifeSkin.decide("cs2_wt:karobsidian", "cs2_wt:bayonet", "cs2_wt:karobsidian", true, BASES));
        // сменил скин
        assertEquals(
                KnifeSkin.Action.SET,
                KnifeSkin.decide("cs2_wt:m9sapphire", "cs2_wt:bayonet", "cs2_wt:karobsidian", true, BASES));
        // снял — убрать свой вид
        assertEquals(
                KnifeSkin.Action.CLEAR, KnifeSkin.decide(null, "cs2_wt:bayonet", "cs2_wt:karobsidian", true, BASES));
        // чужой предмет LR Tactical (бита) не трогаем, свой старый вид с него снимаем
        assertEquals(
                KnifeSkin.Action.NONE,
                KnifeSkin.decide("cs2_wt:karobsidian", "lrtactical:baseball_bat", "", false, BASES));
        assertEquals(
                KnifeSkin.Action.CLEAR,
                KnifeSkin.decide("cs2_wt:karobsidian", "lrtactical:baseball_bat", "pwp:x", true, BASES));
        // чужой (не наш) display без скина не трогаем
        assertEquals(KnifeSkin.Action.NONE, KnifeSkin.decide(null, "cs2_wt:bayonet", "other:look", false, BASES));
        assertEquals(KnifeSkin.Action.NONE, KnifeSkin.decide("pwp:x", "", "", false, BASES));
    }
}
