package com.pwp.core.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.pwp.api.social.ClanAdminRules.Level;
import org.junit.jupiter.api.Test;

/** Уровень модерации кланов: веб — по роли сессии, игровой сервер — поле {@code level} (чужое — минимальный). */
class ClanAdminRepositoryTest {
    @Test
    void webSessionLevelFromRole() {
        assertEquals(Level.OWNER, ClanAdminRepository.levelOfRole("owner"));
        assertEquals(Level.ADMIN, ClanAdminRepository.levelOfRole("ADMIN"));
        assertEquals(Level.MODERATOR, ClanAdminRepository.levelOfRole("moderator"));
        assertNull(ClanAdminRepository.levelOfRole("player"));
        assertNull(ClanAdminRepository.levelOfRole(null));
    }

    @Test
    void serverLevelFallsBackToModerator() {
        assertEquals(Level.ADMIN, ClanAdminRepository.levelOf("admin"));
        assertEquals(Level.OWNER, ClanAdminRepository.levelOf("OWNER"));
        assertEquals(Level.MODERATOR, ClanAdminRepository.levelOf("root"));
        assertEquals(Level.MODERATOR, ClanAdminRepository.levelOf(null));
    }

    @Test
    void journalHidesModeratorNick() {
        assertEquals("moderation", ClanAdminRepository.ACTOR);
        // модерация в Discord клана не уходит
        assertEquals(true, ClanRepository.discordHidden("admin_mute"));
    }
}
