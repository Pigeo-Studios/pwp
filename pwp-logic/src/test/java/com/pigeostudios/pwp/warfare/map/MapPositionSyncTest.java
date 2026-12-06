package com.pigeostudios.pwp.warfare.map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pigeostudios.pwp.warfare.map.MapPositionBook.Change;
import com.pigeostudios.pwp.warfare.map.MapPositionBook.Pos;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

class MapPositionSyncTest {
    private static Pos pos(double x, double z, float yaw) {
        return new Pos(MapSync.unit(x), MapSync.unit(z), MapSync.yawByte(yaw), 0);
    }

    @Test
    void quantizationRoundTrips() {
        assertEquals(1234.25, MapSync.block(MapSync.unit(1234.25)));
        assertEquals(-87.5, MapSync.block(MapSync.unit(-87.5)));
        assertEquals(0, MapSync.yawByte(360f));
        assertEquals(0, MapSync.yawByte(-720f));
        assertEquals(64, MapSync.yawByte(90f));
        assertEquals(192, MapSync.yawByte(-90f));
        assertEquals(90f, MapSync.yawDeg(64));
        assertEquals(0, MapSync.yawByte(Float.NaN));
        assertEquals(2, MapSync.yawDelta(255, 1));
        assertEquals(128, MapSync.yawDelta(0, 128));
        assertEquals(20f, MapSync.shortestTurn(350f, 10f), 1e-4);
        assertEquals(-20f, MapSync.shortestTurn(10f, 350f), 1e-4);
    }

    @Test
    void newEntriesAbsoluteThenOnlyMovers() {
        MapPositionBook server = new MapPositionBook();
        Map<Integer, Pos> now = new LinkedHashMap<>();
        now.put(1, pos(100, 200, 0));
        now.put(2, pos(-50, 10, 90));
        List<Change> first = server.diff(now);
        assertEquals(2, first.size());
        assertTrue(first.get(0).absolute());

        // стоящий и сдвиг меньше порога — тишина
        now.put(1, pos(100.25, 200, 2));
        assertTrue(server.diff(now).isEmpty());

        // идущий — разность от последней отправленной
        now.put(2, pos(-49, 10, 90));
        List<Change> second = server.diff(now);
        assertEquals(1, second.size());
        Change c = second.get(0);
        assertEquals(2, c.id());
        assertFalse(c.absolute());
        assertEquals(MapSync.unit(1), c.x());
        assertEquals(0, c.z());
    }

    @Test
    void slowCreepAccumulatesAgainstLastSent() {
        MapPositionBook server = new MapPositionBook();
        Map<Integer, Pos> now = new LinkedHashMap<>();
        now.put(1, pos(0, 0, 0));
        server.diff(now);
        now.put(1, pos(0.25, 0, 0));
        assertTrue(server.diff(now).isEmpty());
        now.put(1, pos(0.5, 0, 0));
        assertEquals(1, server.diff(now).size(), "ползком набрал полблока от отправленного");
    }

    @Test
    void flagsAndTurnsAreSent() {
        MapPositionBook server = new MapPositionBook();
        Map<Integer, Pos> now = new LinkedHashMap<>();
        now.put(1, pos(0, 0, 0));
        server.diff(now);
        now.put(1, new Pos(0, 0, 0, MapSync.FLAG_DOWNED));
        assertEquals(1, server.diff(now).size());
        now.put(1, new Pos(0, 0, MapSync.yawByte(10f), MapSync.FLAG_DOWNED));
        assertEquals(1, server.diff(now).size());
    }

    @Test
    void goneEntryComesBackAbsolute() {
        MapPositionBook server = new MapPositionBook();
        Map<Integer, Pos> now = new LinkedHashMap<>();
        now.put(1, pos(0, 0, 0));
        server.diff(now);
        now.clear();
        assertTrue(server.diff(now).isEmpty());
        assertTrue(server.snapshot().isEmpty());
        now.put(1, pos(5, 5, 0));
        assertTrue(server.diff(now).get(0).absolute());
    }

    @Test
    void clientMirrorMatchesServerOnRandomWalk() {
        Random rnd = new Random(7);
        MapPositionBook server = new MapPositionBook();
        MapPositionBook client = new MapPositionBook();
        MapPositionBook late = new MapPositionBook();
        double[] xs = new double[30], zs = new double[30];
        float[] yaws = new float[30];
        for (int tick = 0; tick < 500; tick++) {
            Map<Integer, Pos> now = new LinkedHashMap<>();
            for (int i = 0; i < xs.length; i++) {
                if (rnd.nextInt(3) > 0) {
                    xs[i] += rnd.nextGaussian() * 1.2;
                    zs[i] += rnd.nextGaussian() * 1.2;
                    yaws[i] += (float) rnd.nextGaussian() * 30f;
                }
                // кто-то ушёл с карты и вернулся
                if ((tick + i) % 97 == 0) continue;
                now.put(i + 1, new Pos(MapSync.unit(xs[i]), MapSync.unit(zs[i]), MapSync.yawByte(yaws[i]), i % 2));
            }
            List<Change> changes = server.diff(now);
            for (Change c : changes) client.apply(c);
            // ушедших разность не убирает (это делает снимок ростера), поэтому сверяем по тем, кто есть
            assertEquals(server.view(), known(client, now), "тик " + tick);
            // поздний зритель: в тик входа — снимок вместо разности, дальше — та же разность, что у всех
            if (tick == 250) late.applySnapshot(server.snapshot());
            else if (tick > 250) for (Change c : changes) late.apply(c);
            if (tick >= 250) assertEquals(server.view(), known(late, now), "поздний, тик " + tick);
        }
    }

    private static Map<Integer, Pos> known(MapPositionBook book, Map<Integer, Pos> now) {
        Map<Integer, Pos> out = new LinkedHashMap<>();
        for (Integer id : now.keySet()) if (book.get(id) != null) out.put(id, book.get(id));
        return out;
    }

    @Test
    void deltaForUnknownEntryIsSkipped() {
        MapPositionBook client = new MapPositionBook();
        assertNull(client.apply(new Change(5, false, 4, 4, 0, 0)));
        assertNull(client.get(5));
    }

    @Test
    void rosterVersionGrowsOnlyOnChange() {
        MapPositionBook book = new MapPositionBook();
        record R(int id, String name) {}
        assertTrue(book.offerRoster(List.of(new R(1, "a"))));
        int v = book.rosterVersion();
        assertFalse(book.offerRoster(List.of(new R(1, "a"))));
        assertEquals(v, book.rosterVersion());
        assertTrue(book.offerRoster(List.of(new R(1, "a"), new R(2, "b"))));
        assertEquals(v + 1, book.rosterVersion());
    }

    @Test
    void trackGlidesWithoutJumps() {
        MapTrack t = new MapTrack();
        long ms = 1_000_000L;
        t.target(0, 0, 0f, 0);
        assertEquals(0, t.x(0));
        // первая точка — на месте, вторая — проезд
        t.target(10, 0, 90f, 1000 * ms);
        assertEquals(0, t.x(1000 * ms), 1e-9);
        double half = t.x(1000 * ms + MapSync.LERP_NANOS / 2);
        assertEquals(5, half, 1e-6);
        assertEquals(10, t.x(1000 * ms + MapSync.LERP_NANOS * 2), 1e-9);
        assertEquals(90f, t.yaw(1000 * ms + MapSync.LERP_NANOS), 1e-4);
    }

    @Test
    void retargetMidwayStartsFromDrawnPoint() {
        MapTrack t = new MapTrack();
        long ms = 1_000_000L;
        t.target(0, 0, 0f, 0);
        t.target(10, 0, 0f, 0);
        long mid = MapSync.LERP_NANOS / 2;
        double drawn = t.x(mid);
        t.target(20, 0, 0f, mid);
        assertEquals(drawn, t.x(mid), 1e-9, "новая точка не дёргает нарисованную метку");
        assertTrue(t.x(mid + ms) > drawn);
    }

    @Test
    void teleportSnapsAndYawTakesShortArc() {
        MapTrack t = new MapTrack();
        t.target(0, 0, 350f, 0);
        t.target(500, 0, 350f, 1);
        assertEquals(500, t.x(1), 1e-9, "респавн — сразу на месте");
        t.target(500, 0, 10f, 2);
        float midYaw = t.yaw(2 + MapSync.LERP_NANOS / 2);
        assertEquals(360f, midYaw, 1e-3, "350° → 10° через 0°, а не через 180°");
    }
}
