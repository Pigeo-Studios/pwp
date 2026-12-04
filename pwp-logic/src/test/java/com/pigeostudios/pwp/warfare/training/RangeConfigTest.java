package com.pigeostudios.pwp.warfare.training;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/** Раскладка «Стрельбища» из map_config и автодополнение. */
class RangeConfigTest {

    @Test
    void autoWhenNoBlock() {
        RangeConfig.Team t = RangeConfig.forTeam(null, "BLUE", 0, 0, 600, 0);
        assertTrue(t.course().valid());
        // кольцо вокруг спавна, старт с тыла (от врага — на запад)
        RangeCourse.Gate start = t.course().gates().get(0);
        assertEquals(-RangeConfig.AUTO_RING_RADIUS, start.x(), 1e-6);
        assertEquals(0, start.z(), 1e-6);
        // линия огня — к врагу, вне мейна; мишени дальше по той же оси
        assertEquals(RangeConfig.AUTO_FIRE_LINE, t.fireX(), 1e-6);
        assertEquals(
                RangeConfig.AUTO_FIRE_LINE + RangeTargets.DEFAULT_RANGES[0],
                t.targets().get(0).x(),
                1e-6);
    }

    @Test
    void parsesTeamBlockCaseInsensitive() {
        JsonObject range = JsonParser.parseString(
                        """
                {"blue": {
                  "course": [{"x": 0, "z": 0, "r": 6}, {"x": 40, "z": 0}, {"x": 80, "z": 0, "r": 100}],
                  "targets": [{"kind": "hull", "x": 200, "z": 5, "vehicle": "TANK", "yaw": 90},
                              {"kind": "moving", "x": 150, "z": -30, "x2": 150, "z2": 30, "speed": 6},
                              {"kind": "hull"}],
                  "fireX": 10, "fireZ": 0
                }}""")
                .getAsJsonObject();
        RangeConfig.Team t = RangeConfig.forTeam(range, "BLUE", 0, 0, 600, 0);
        assertEquals(3, t.course().gates().size());
        assertEquals(RangeConfig.AUTO_GATE_RADIUS, t.course().gates().get(1).r(), 1e-6);
        assertEquals(RangeCourse.MAX_RADIUS, t.course().gates().get(2).r(), 1e-6);
        assertEquals(2, t.targets().size(), "мишень без координат пропущена");
        assertEquals(RangeTargets.Kind.HULL, t.targets().get(0).kind());
        assertEquals("TANK", t.targets().get(0).vehicle());
        assertEquals(90F, t.targets().get(0).yaw());
        assertEquals(RangeTargets.Kind.MOVING, t.targets().get(1).kind());
        assertEquals(60, t.targets().get(1).length(), 1e-6);
        assertEquals(10, t.fireX(), 1e-6);
    }

    @Test
    void brokenCourseFallsBackToRing() {
        JsonObject range = JsonParser.parseString("{\"RED\": {\"course\": [{\"x\": 1, \"z\": 2}]}}")
                .getAsJsonObject();
        RangeConfig.Team t = RangeConfig.forTeam(range, "RED", 0, 0, -600, 0);
        assertEquals(RangeConfig.AUTO_RING_GATES + 1, t.course().gates().size());
        assertFalse(t.targets().isEmpty());
    }
}
