package com.pwp.api.match.layer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LayerSkyTest {

    @Test
    void fixedTimeStandsStill() {
        assertEquals(LayerTime.NIGHT.ticks, LayerSky.dayTime(LayerTime.NIGHT, false, 72_000));
        assertEquals(LayerTime.DAY.ticks, LayerSky.dayTime(LayerTime.DAY, false, 0));
    }

    @Test
    void slowCycleTurnsDuskIntoNightWithinAnHour() {
        long hour = 20L * 60 * 60;
        long t = LayerSky.dayTime(LayerTime.DUSK, true, hour);
        assertEquals(LayerTime.DUSK.ticks + hour / LayerSky.SLOW_CYCLE_DIVISOR, t);
        assertTrue(t > 13_000 && t < 18_000, "через час заката — ночь: " + t);
    }

    @Test
    void nightIsFullMoon() {
        assertEquals(0, LayerTime.NIGHT.ticks / LayerSky.DAY_TICKS % 8);
        assertTrue(LayerTime.NIGHT.dark());
        assertFalse(LayerTime.DUSK.dark());
    }

    @Test
    void fogFromWeatherOrExplicitWithinBounds() {
        assertEquals(0, LayerSky.fogDistance(LayerWeather.CLEAR, 0));
        assertEquals(0, LayerSky.fogDistance(LayerWeather.RAIN, 0));
        assertEquals(LayerSky.FOG_DEFAULT, LayerSky.fogDistance(LayerWeather.FOG, 0));
        assertEquals(LayerSky.STORM_FOG, LayerSky.fogDistance(LayerWeather.STORM, 0));
        assertEquals(70, LayerSky.fogDistance(LayerWeather.CLEAR, 70));
        assertEquals(Layer.MIN_FOG, LayerSky.fogDistance(LayerWeather.FOG, 1));
        assertEquals(Layer.MAX_FOG, LayerSky.fogDistance(LayerWeather.FOG, 9999));
    }

    @Test
    void fogPlanesNeverFartherThanVanilla() {
        assertEquals(96f, LayerSky.farPlane(192f, 96));
        assertEquals(64f, LayerSky.farPlane(64f, 96)); // малая дальность прорисовки — её туман ближе
        assertEquals(192f, LayerSky.farPlane(192f, 0));
        float far = LayerSky.farPlane(192f, 100);
        assertEquals(far * LayerSky.FOG_NEAR_FRACTION, LayerSky.nearPlane(180f, far, 100), 1e-4);
        assertEquals(180f, LayerSky.nearPlane(180f, 192f, 0));
    }

    @Test
    void nightCapsBrightness() {
        assertEquals(0.5, LayerSky.gamma(1.0, LayerTime.NIGHT));
        assertEquals(0.2, LayerSky.gamma(0.2, LayerTime.NIGHT));
        assertEquals(1.0, LayerSky.gamma(1.0, LayerTime.DUSK));
    }

    @Test
    void nvgOnlyAtNightAndByRule() {
        assertTrue(LayerSky.nvgAllowed(LayerTime.NIGHT, Layer.Nvg.ALL, false));
        assertTrue(LayerSky.nvgAllowed(LayerTime.NIGHT, Layer.Nvg.LEADERS, true));
        assertFalse(LayerSky.nvgAllowed(LayerTime.NIGHT, Layer.Nvg.LEADERS, false));
        assertFalse(LayerSky.nvgAllowed(LayerTime.NIGHT, Layer.Nvg.NONE, true));
        assertFalse(LayerSky.nvgAllowed(LayerTime.DUSK, Layer.Nvg.ALL, true));
    }

    @Test
    void settingsFileRoundTripAndPlayedHistory(@TempDir Path dir) throws Exception {
        List<String> log = new ArrayList<>();
        LayerSettings s = LayerSettings.load(dir, true, log::add);
        assertEquals(LayerSettings.DEFAULT, s);
        assertTrue(Files.isRegularFile(dir.resolve(LayerSettings.FILE_NAME)));
        s = s.withNext("A_AAS")
                .withPool(List.of("a_aas", " b_raas ", "a_aas"))
                .played("x")
                .played("a_aas");
        assertEquals("", s.next()); // сыгранный «следующий» снят
        assertEquals(List.of("a_aas", "b_raas"), s.pool());
        assertEquals(List.of("a_aas", "x"), s.history());
        assertTrue(LayerSettings.save(dir, s, log::add));
        assertEquals(s, LayerSettings.load(dir, false, log::add));
        assertTrue(log.isEmpty(), log.toString());
    }

    @Test
    void settingsAcceptPanelCommaStrings() {
        var o = com.google.gson.JsonParser.parseString("{\"pool\":\"a_aas, b_raas\",\"options\":9,\"vote\":\"yes\"}")
                .getAsJsonObject();
        List<String> w = new ArrayList<>();
        LayerSettings s = LayerSettings.fromJson(o, w);
        assertEquals(List.of("a_aas", "b_raas"), s.pool());
        assertEquals(LayerPool.MAX_OPTIONS, s.options());
        assertTrue(s.vote());
        assertEquals(1, w.size(), w.toString());
    }
}
