package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TeamVisibilityTest {

    @Test
    void viewerKeyFromScoreboardTeam() {
        assertEquals("BLUE", TeamVisibility.viewerKey("Blue", false));
        assertEquals("RED", TeamVisibility.viewerKey("red", false));
        assertEquals(TeamVisibility.NONE, TeamVisibility.viewerKey(null, false));
        assertEquals(TeamVisibility.NONE, TeamVisibility.viewerKey("Spectators", false));
        assertEquals(TeamVisibility.ALL, TeamVisibility.viewerKey("Blue", true));
        assertEquals(TeamVisibility.ALL, TeamVisibility.viewerKey(null, true));
    }

    @Test
    void enemyStuffIsHidden() {
        assertTrue(TeamVisibility.visible("BLUE", "BLUE"));
        assertTrue(TeamVisibility.visible("blue", "BLUE"));
        assertFalse(TeamVisibility.visible("RED", "BLUE"));
        assertFalse(TeamVisibility.visible("BLUE", "RED"));
        assertFalse(TeamVisibility.visible("BLUE", TeamVisibility.NONE));
    }

    @Test
    void neutralAndObserverSeeAll() {
        assertTrue(TeamVisibility.visible("NEUTRAL", "BLUE"));
        assertTrue(TeamVisibility.visible(null, "RED"));
        assertTrue(TeamVisibility.visible("", TeamVisibility.NONE));
        assertTrue(TeamVisibility.visible("RED", TeamVisibility.ALL));
        assertTrue(TeamVisibility.visible("BLUE", TeamVisibility.ALL));
    }

    @Test
    void enemyHealthIsAlwaysFull() {
        assertEquals(7F, TeamVisibility.health("BLUE", 7F, 20F, "BLUE"));
        assertEquals(20F, TeamVisibility.health("BLUE", 7F, 20F, "RED"));
        assertEquals(20F, TeamVisibility.health("BLUE", 7F, 20F, TeamVisibility.NONE));
        assertEquals(7F, TeamVisibility.health("BLUE", 7F, 20F, TeamVisibility.ALL));
        assertEquals(7F, TeamVisibility.health(null, 7F, 20F, "RED"));
        // смерть видна всем — иначе клиент не проиграет падение
        assertEquals(0F, TeamVisibility.health("BLUE", 0F, 20F, "RED"));
    }

    @Test
    void enemyTicketsNeverReachThePlayer() {
        assertEquals(412, TeamVisibility.tickets("BLUE", 412, "BLUE"));
        assertEquals(TeamVisibility.HIDDEN_TICKETS, TeamVisibility.tickets("RED", 388, "BLUE"));
        assertEquals(TeamVisibility.HIDDEN_TICKETS, TeamVisibility.tickets("BLUE", 412, TeamVisibility.NONE));
        assertEquals(388, TeamVisibility.tickets("RED", 388, TeamVisibility.ALL));
        assertEquals("—", TeamVisibility.ticketsText(TeamVisibility.HIDDEN_TICKETS));
        assertEquals("0", TeamVisibility.ticketsText(0));
        assertEquals("∞", TeamVisibility.ticketsText(com.pwp.api.match.GameModes.UNLIMITED_TICKETS));
        assertEquals("9998", TeamVisibility.ticketsText(9998));
    }

    @Test
    void enemyTeamStateIsBlank() {
        // ралли, убыль, командир и голосование за него: своим и наблюдателю — как есть, врагу — «у команды этого нет»
        assertEquals(true, TeamVisibility.teamValue("BLUE", true, false, "BLUE"));
        assertEquals(false, TeamVisibility.teamValue("RED", true, false, "BLUE"));
        assertEquals(3, TeamVisibility.teamValue("RED", 3, -1, "RED"));
        assertEquals(-1, TeamVisibility.teamValue("RED", 3, -1, "BLUE"));
        assertEquals(-1, TeamVisibility.teamValue("BLUE", 3, -1, TeamVisibility.NONE));
        assertEquals("Ivan", TeamVisibility.teamValue("BLUE", "Ivan", "", TeamVisibility.ALL));
        assertEquals("", TeamVisibility.teamValue("BLUE", "Ivan", "", "RED"));
        // ник без команды (нейтральный) виден всем — как и прежде в списке китов
        assertEquals("medic", TeamVisibility.teamValue(null, "medic", null, "RED"));
    }

    @Test
    void onlyStaffObserversSeeEverything() {
        // модератор в спектаторе — всё; наказанный тимкиллер в спектаторе — только своя команда
        assertEquals(TeamVisibility.ALL, TeamVisibility.viewerKey("Blue", true, true));
        assertEquals("BLUE", TeamVisibility.viewerKey("Blue", true, false));
        assertFalse(TeamVisibility.visible("RED", TeamVisibility.viewerKey("Blue", true, false)));
        assertEquals("RED", TeamVisibility.viewerKey("Red", false, true));
        assertEquals(TeamVisibility.NONE, TeamVisibility.viewerKey(null, true, false));
    }
}
