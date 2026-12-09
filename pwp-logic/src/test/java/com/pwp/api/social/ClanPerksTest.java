package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.*;

import com.pwp.api.social.ClanPerks.Perk;
import org.junit.jupiter.api.Test;

class ClanPerksTest {
    private static final SocialConfig ON = SocialConfig.defaults();
    private static final SocialConfig OFF = SocialConfig.defaults().with(SocialConfig.CLAN_LEVELS, 0);

    @Test
    void colorPerksMatchClanLevels() {
        // открытия цветов здесь только для показа — они обязаны совпадать с тем, что считает ClanLevels
        for (int lvl = 1; lvl <= ClanLevels.MAX_LEVEL; lvl++) {
            int colors = ClanLevels.colorsUnlocked(lvl, ON);
            assertEquals(colors >= 5, ClanPerks.has(Perk.COLORS_5, lvl, ON), "ур. " + lvl);
            assertEquals(colors >= 9, ClanPerks.has(Perk.COLORS_9, lvl, ON), "ур. " + lvl);
            assertEquals(colors >= 10, ClanPerks.has(Perk.GOLD, lvl, ON), "ур. " + lvl);
        }
    }

    @Test
    void everyPerkIsWithinScaleAndEveryLevelAfterFirstOpensSomething() {
        for (Perk p : Perk.values()) assertTrue(p.level() >= 1 && p.level() <= ClanLevels.MAX_LEVEL, p.name());
        // «зачем расти»: у каждого уровня есть видимая награда (план §4.3)
        for (int lvl = 1; lvl <= ClanLevels.MAX_LEVEL; lvl++)
            assertFalse(ClanPerks.at(lvl).isEmpty(), "ур. " + lvl);
    }

    @Test
    void unlockedGrowsWithLevel() {
        int prev = -1;
        for (int lvl = 1; lvl <= ClanLevels.MAX_LEVEL; lvl++) {
            int n = ClanPerks.unlocked(lvl, ON).size();
            assertTrue(n > prev, "ур. " + lvl);
            prev = n;
        }
        assertEquals(
                Perk.values().length,
                ClanPerks.unlocked(ClanLevels.MAX_LEVEL, ON).size());
        assertTrue(ClanPerks.has(Perk.TAG, 0, ON), "уровень ниже 1 считается первым");
        assertFalse(ClanPerks.has(null, 10, ON));
    }

    @Test
    void levelsOffOpensEverything() {
        assertEquals(Perk.values().length, ClanPerks.unlocked(1, OFF).size());
        assertEquals(-1, ClanPerks.nextUnlockLevel(1, OFF));
    }

    @Test
    void nextUnlockLevel() {
        assertEquals(2, ClanPerks.nextUnlockLevel(1, ON));
        assertEquals(10, ClanPerks.nextUnlockLevel(9, ON));
        assertEquals(-1, ClanPerks.nextUnlockLevel(10, ON));
    }

    @Test
    void matchesToRoundsUp() {
        assertEquals(0, ClanPerks.matchesTo(300, 2, 10));
        assertEquals(30, ClanPerks.matchesTo(0, 2, 10)); // 300 / 10
        assertEquals(34, ClanPerks.matchesTo(0, 2, 9)); // 33,3 → честные 34, не 33
        assertEquals(1, ClanPerks.matchesTo(299, 2, 30));
        assertEquals(-1, ClanPerks.matchesTo(0, 2, 0));
        assertEquals(-1, ClanPerks.matchesTo(0, 11, 10));
        assertEquals(-1, ClanPerks.matchesTo(0, 0, 10));
    }

    @Test
    void langKeys() {
        assertEquals("pwp_core.clan.perk.card_frame", Perk.CARD_FRAME.langKey());
    }
}
