package com.pwp.api.match.layer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class NightShelfTest {
    private static Layer layer(String id, LayerTime time, boolean cycle, LayerWeather weather) {
        return new Layer(id, "m", "aas", null, List.of(), time, cycle, weather, 0, null, 0, 0, 0, null);
    }

    @Test
    void nightLayersLeaveWeatherStays() {
        List<Layer> all = List.of(
                layer("day", LayerTime.DAY, false, LayerWeather.CLEAR),
                layer("storm", LayerTime.DAY, false, LayerWeather.STORM),
                layer("dusk_rain", LayerTime.DUSK, false, LayerWeather.RAIN),
                layer("dawn_fog", LayerTime.DAWN, false, LayerWeather.FOG),
                layer("night", LayerTime.NIGHT, false, LayerWeather.CLEAR),
                layer("night_fog", LayerTime.NIGHT, false, LayerWeather.FOG));
        List<String> left =
                NightShelf.playable(all, true).stream().map(Layer::id).toList();
        assertEquals(List.of("day", "storm", "dusk_rain", "dawn_fog"), left);
        assertEquals(all, NightShelf.playable(all, false));
    }

    @Test
    void slowCycleStopsAtDusk() {
        long hour = 72_000; // час сервера: закат без полки уже стал ночью
        long dusk = NightShelf.dayTime(LayerTime.DUSK, true, hour, true);
        assertEquals(LayerTime.DUSK.ticks, dusk % LayerSky.DAY_TICKS);
        assertTrue(NightShelf.dayTime(LayerTime.DUSK, true, hour, false) % LayerSky.DAY_TICKS > LayerTime.DUSK.ticks);
        // рассвет идёт в день как раньше
        long dawn = NightShelf.dayTime(LayerTime.DAWN, true, hour, true);
        assertEquals(LayerSky.dayTime(LayerTime.DAWN, true, hour), dawn);
        // время, что стоит, не трогаем
        assertEquals(LayerTime.DAY.ticks, NightShelf.dayTime(LayerTime.DAY, false, hour, true));
    }

    @Test
    void noFlashlightsWhileShelved() {
        Layer duskCycle = layer("dusk", LayerTime.DUSK, true, LayerWeather.CLEAR);
        assertTrue(NightShelf.flashlights(duskCycle, false));
        assertFalse(NightShelf.flashlights(duskCycle, true));
    }
}
