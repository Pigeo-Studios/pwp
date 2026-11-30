package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

class TeamPlayTest {
    private static final long S = TeamPlay.SECOND;

    @Test
    void fobBuiltOncePerPlaceAndPlayer() {
        var once = new TeamPlay.Once();
        String place = TeamPlay.placeKey(10, 64, -5);
        assertTrue(once.first(place + "|a"));
        assertFalse(once.first(place + "|a"));
        assertTrue(once.first(place + "|b"));
        assertTrue(once.first(TeamPlay.placeKey(11, 64, -5) + "|a"));
    }

    @Test
    void rallyNotMoreThanOnceInTwoMinutes() {
        var cd = new TeamPlay.Cooldown(TeamPlay.RALLY_COOLDOWN);
        assertTrue(cd.take("sl", 0));
        assertFalse(cd.take("sl", 119 * S));
        assertTrue(cd.take("sl", 120 * S));
        assertTrue(cd.take("other", 1));
    }

    @Test
    void spawnOnNotOwnAndThrottled() {
        var sp = new TeamPlay.Spawns();
        assertFalse(sp.credit("owner", "owner", 0));
        assertTrue(sp.credit("owner", "ally", 0));
        assertFalse(sp.credit("owner", "ally", 29 * S));
        assertTrue(sp.credit("owner", "ally2", 29 * S));
        assertTrue(sp.credit("owner", "ally", 30 * S));
        assertFalse(sp.credit("", "ally", 0));
    }

    @Test
    void structureKillOnlyRecentEnemy() {
        var at = new TeamPlay.Attackers();
        at.hit("fob", "enemy", "RED", 0);
        assertEquals("enemy", at.killer("fob", "BLUE", 59 * S));
        assertNull(at.killer("fob", "BLUE", 59 * S)); // снято
        at.hit("fob", "enemy", "RED", 0);
        assertNull(at.killer("fob", "BLUE", 61 * S)); // давно
        at.hit("fob", "mate", "BLUE", 0);
        assertNull(at.killer("fob", "BLUE", 1)); // свой
        assertNull(at.killer("none", "BLUE", 1));
    }

    @Test
    void defendEveryThirtyActiveSeconds() {
        var d = new TeamPlay.DefendClock();
        int credits = 0;
        for (int t = 0; t < 61; t++) {
            // крутит головой — активен
            if (d.tick("p", t, true, 0, 0, t % 2 == 0 ? 0F : 10F, 0F)) credits++;
        }
        assertEquals(2, credits);
        // не под угрозой — не идёт
        var d2 = new TeamPlay.DefendClock();
        for (int t = 0; t < 100; t++) assertFalse(d2.tick("p", t, false, t, 0, 0F, 0F));
    }

    @Test
    void defendStopsWhenIdle() {
        var d = new TeamPlay.DefendClock();
        int credits = 0;
        d.tick("p", 0, true, 5, 5, 0F, 0F); // первый тик — движение от нуля
        for (int t = 1; t < 200; t++) if (d.tick("p", t, true, 5, 5, 0F, 0F)) credits++;
        // активен до 45 с: одно очко за первые 30 с, дальше простой
        assertEquals(1, credits);
    }

    @Test
    void transportFarAndThrottled() {
        var r = new TeamPlay.Rides();
        r.board("pax", 0, 0);
        assertFalse(r.exit("pax", "drv", true, 100, 0, 0)); // близко
        r.board("pax", 0, 0);
        assertTrue(r.exit("pax", "drv", true, 150, 0, 0));
        r.board("pax", 0, 0);
        assertFalse(r.exit("pax", "drv", true, 300, 0, 299 * S)); // кулдаун 5 мин на пассажира
        r.board("pax", 0, 0);
        assertTrue(r.exit("pax", "drv", true, 300, 0, 300 * S));
        r.board("pax", 0, 0);
        assertFalse(r.exit("pax", "pax", true, 900, 0, 9999 * S)); // сам себе водитель
        r.board("pax2", 0, 0);
        assertFalse(r.exit("pax2", "drv", false, 900, 0, 0)); // враг за рулём
        assertFalse(r.exit("nobody", "drv", true, 900, 0, 0));
    }

    @Test
    void vehicleAssistWindowAndExclusions() {
        var v = new TeamPlay.VehicleHits();
        v.hit("tank", "a", "RED", 0);
        v.hit("tank", "b", "RED", 5 * S);
        v.hit("tank", "killer", "RED", 6 * S);
        v.hit("tank", "own", "BLUE", 6 * S);
        v.hit("tank", "old", "RED", -40 * S);
        assertEquals(Set.of("a", "b"), v.assistants("tank", "BLUE", "killer", 25 * S));
        assertTrue(v.assistants("tank", "BLUE", "killer", 25 * S).isEmpty()); // снято
    }

    @Test
    void newCategoriesScore() {
        assertEquals(20, ScoreRules.points(ScoreRules.Category.FOB_BUILT, 1));
        assertEquals(5, ScoreRules.points(ScoreRules.Category.RALLY_PLACED, 1));
        assertEquals(4, ScoreRules.points(ScoreRules.Category.SPAWN_ON, 2));
        assertEquals(30, ScoreRules.points(ScoreRules.Category.FOB_KILL, 1));
        assertEquals(10, ScoreRules.points(ScoreRules.Category.RALLY_KILL, 1));
        assertEquals(15, ScoreRules.points(ScoreRules.Category.DEFEND, 3));
        assertEquals(3, ScoreRules.points(ScoreRules.Category.TRANSPORT, 1));
        assertEquals(12, ScoreRules.points(ScoreRules.Category.VEHICLE_ASSIST, 1));
        var team = new ScoreRules.TeamCounts(1, 1, 2, 1, 1, 3, 1, 1);
        var c = new ScoreRules.Counters(0, 0, 0, 0, 0, 0, 0, 0, 0, team);
        assertEquals(20 + 5 + 4 + 30 + 10 + 15 + 3 + 12, ScoreRules.score(c));
    }
}
