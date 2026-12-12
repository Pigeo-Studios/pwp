package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import org.junit.jupiter.api.Test;

class ClanEmblemTest {
    private static final SocialConfig ON = SocialConfig.defaults();
    private static final SocialConfig OFF = SocialConfig.defaults().with(SocialConfig.CLAN_LEVELS, 0);

    @Test
    void partsAreUniqueAndIdsAreSafeForStorage() {
        assertEquals(ClanEmblem.SHAPES.size(), new HashSet<>(ClanEmblem.SHAPES).size());
        assertEquals(ClanEmblem.SYMBOLS.size(), new HashSet<>(ClanEmblem.SYMBOLS).size());
        for (String id : ClanEmblem.SHAPES) assertTrue(id.matches("[a-z_]+"), id);
        for (String id : ClanEmblem.SYMBOLS) assertTrue(id.matches("[a-z_]+"), id);
        assertTrue(ClanEmblem.SYMBOLS.size() > ClanEmblem.BASE_SYMBOLS);
    }

    @Test
    void roundTripAndJunk() {
        ClanEmblem e = new ClanEmblem("hex", "wolf", 3, 5);
        assertEquals(e, ClanEmblem.parse(e.encode()));
        assertEquals(e, ClanEmblem.parse(" HEX:WOLF:3:5 "));
        assertEquals(ClanEmblem.DEFAULT, ClanEmblem.parse(null));
        assertEquals(ClanEmblem.DEFAULT, ClanEmblem.parse(""));
        assertEquals(ClanEmblem.DEFAULT, ClanEmblem.parse("hex:wolf:3"));
        assertEquals(ClanEmblem.DEFAULT, ClanEmblem.parse("hex:dragon:3:5"));
        assertEquals(ClanEmblem.DEFAULT, ClanEmblem.parse("hex:wolf:99:5"));
        assertEquals(ClanEmblem.DEFAULT, ClanEmblem.parse("hex:wolf:x:5"));
        assertEquals(ClanEmblem.DEFAULT, ClanEmblem.parse("hex:wolf:0:-1"));
    }

    @Test
    void symbolLevelAgreesWithSymbolsUnlocked() {
        for (int i = 0; i < ClanEmblem.SYMBOLS.size(); i++) {
            String s = ClanEmblem.SYMBOLS.get(i);
            int lvl = ClanEmblem.symbolLevel(s);
            assertTrue(lvl >= 1 && lvl <= ClanLevels.MAX_LEVEL, s);
            assertTrue(i < ClanEmblem.symbolsUnlocked(lvl, ON), s + " открыт на своём уровне " + lvl);
            if (lvl > 1) assertFalse(i < ClanEmblem.symbolsUnlocked(lvl - 1, ON), s + " закрыт уровнем ниже");
        }
        assertEquals(-1, ClanEmblem.symbolLevel("dragon"));
        assertEquals(ClanEmblem.BASE_SYMBOLS, ClanEmblem.symbolsUnlocked(1, ON));
        assertEquals(ClanEmblem.SYMBOLS.size(), ClanEmblem.symbolsUnlocked(ClanPerks.Perk.ALL_SYMBOLS.level(), ON));
        assertEquals(ClanEmblem.SYMBOLS.size(), ClanEmblem.symbolsUnlocked(1, OFF));
    }

    @Test
    void denyCodes() {
        assertNull(ClanEmblem.deny(ClanEmblem.DEFAULT, 1, ON));
        assertEquals("emblem_bad", ClanEmblem.deny(null, 10, ON));
        assertEquals("emblem_bad", ClanEmblem.deny(new ClanEmblem("hex", "dragon", 0, 0), 10, ON));
        assertEquals("emblem_symbol_locked", ClanEmblem.deny(new ClanEmblem("hex", "sun", 0, 0), 1, ON));
        assertEquals("emblem_color_locked", ClanEmblem.deny(new ClanEmblem("hex", "star", 0, 9), 9, ON));
        assertNull(ClanEmblem.deny(new ClanEmblem("hex", "sun", 0, 9), 10, ON));
        assertNull(ClanEmblem.deny(new ClanEmblem("hex", "sun", 0, 9), 1, OFF));
    }

    @Test
    void everyForegroundReadsOnEveryBackground() {
        for (int bg : ClanEmblem.BACKGROUNDS) {
            for (int fg : ClanLevels.TAG_COLORS) {
                double c = TagStyle.contrast(fg, bg);
                assertTrue(c >= 3.0, Integer.toHexString(fg) + " на " + Integer.toHexString(bg) + ": " + c);
            }
        }
    }

    @Test
    void shownFallsBackToDefault() {
        String wolf = new ClanEmblem("round", "wolf", 1, 0).encode();
        assertEquals("wolf", ClanEmblem.shown(wolf, 10, SocialConfig.defaults()).symbol());
        // символ уровней: на первом уровне — герб по умолчанию
        assertEquals(ClanEmblem.DEFAULT, ClanEmblem.shown(wolf, 1, SocialConfig.defaults()));
        assertEquals(ClanEmblem.DEFAULT, ClanEmblem.shown("мусор", 10, SocialConfig.defaults()));
    }
}
