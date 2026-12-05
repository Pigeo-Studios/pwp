package com.pwp.api.match.layer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class NightLightsTest {
    private static Layer layer(LayerTime time, boolean cycle) {
        return new Layer("t", "m", "aas", null, List.of(), time, cycle, LayerWeather.CLEAR, 0, null, 0, 0, 0, null);
    }

    /** Ночь и закат, переходящий в ночь, — с фонарями; день, рассвет и застывший закат — без. */
    @Test
    void lightsOnlyWhenDark() {
        assertTrue(layer(LayerTime.NIGHT, false).flashlights());
        assertTrue(layer(LayerTime.DUSK, true).flashlights());
        assertFalse(layer(LayerTime.DUSK, false).flashlights());
        assertFalse(layer(LayerTime.DAY, true).flashlights());
        assertFalse(layer(LayerTime.DAWN, false).flashlights());
    }

    /** Винтовке — PEQ-15, пистолету (принимает только Nightstick) — Nightstick, стволу без слота — ничего. */
    @Test
    void picksFirstAllowed() {
        assertEquals(Optional.of("tacz:laser_peq15"), NightLights.pick(false, id -> true));
        Set<String> pistol = Set.of("tacz:laser_nightstick");
        assertEquals(Optional.of("tacz:laser_nightstick"), NightLights.pick(false, pistol::contains));
        assertEquals(Optional.empty(), NightLights.pick(false, id -> false));
    }

    /** Насадку кита в слоте LASER не заменяем. */
    @Test
    void keepsKitLaser() {
        assertEquals(Optional.empty(), NightLights.pick(true, id -> true));
    }
}
