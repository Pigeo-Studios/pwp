package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.social.WhereNow.Status;
import com.pwp.api.social.WhereNow.Viewer;
import org.junit.jupiter.api.Test;

/** Волна 3Б, L: где человек — игра важнее приложения, чужим — только «в сети», бой врагу не раскрывается. */
class WhereNowTest {
    @Test
    void gameBeatsApp() {
        assertEquals(Status.MATCH, WhereNow.of(false, "LAUNCHER"));
        assertEquals(Status.LOBBY, WhereNow.of(true, "SITE"));
        assertEquals(Status.LAUNCHER, WhereNow.of(null, "launcher"));
        assertEquals(Status.SITE, WhereNow.of(null, "SITE"));
        assertEquals(Status.OFFLINE, WhereNow.of(null, null));
    }

    @Test
    void othersSeeOnlyOnlineOrOffline() {
        for (Status s : Status.values()) {
            Status shown = WhereNow.shown(s, Viewer.OTHER);
            assertTrue(shown == Status.ONLINE || shown == Status.OFFLINE, s.name());
            assertEquals(s != Status.OFFLINE, WhereNow.online(shown));
            assertFalse(WhereNow.showsMatchDetails(s, Viewer.OTHER));
        }
        assertEquals(Status.MATCH, WhereNow.shown(Status.MATCH, Viewer.CLOSE));
        assertTrue(WhereNow.showsMatchDetails(Status.MATCH, Viewer.CLOSE));
        assertFalse(WhereNow.showsMatchDetails(Status.LOBBY, Viewer.CLOSE));
    }

    @Test
    void dotAndParse() {
        assertEquals("BUSY", WhereNow.dot(Status.MATCH));
        assertEquals("ONLINE", WhereNow.dot(Status.SITE));
        assertEquals("OFFLINE", WhereNow.dot(Status.OFFLINE));
        assertEquals(Status.OFFLINE, WhereNow.parse("bogus"));
        assertEquals(Status.LAUNCHER, WhereNow.parse("launcher"));
        assertTrue(WhereNow.free(Status.LAUNCHER));
        assertFalse(WhereNow.free(Status.MATCH));
    }
}
