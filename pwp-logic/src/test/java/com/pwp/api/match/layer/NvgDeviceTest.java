package com.pwp.api.match.layer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

class NvgDeviceTest {

    /** Все ПНВ-шлемы WRB-Armor 0.4.1 ({@code NvgHelmets.IDS}) получают свой прибор, а не монокуляр. */
    @Test
    void everyWrbNvgHelmetHasItsDevice() {
        Set<String> ids = Set.of(
                "warbornrenewed:gpngv-nato-wood",
                "warbornrenewed:gpngv-nato-desert",
                "warbornrenewed:ratnik-10t-wood",
                "warbornrenewed:ratnik-10t-desert",
                "warbornrenewed:6b47-fc-b2200-sso",
                "warbornrenewed:opscore-fc-b2200-voevoda");
        for (String id : ids) assertTrue(NvgDevice.forHelmet(id) != NvgDevice.MONO, id);
        assertEquals(NvgDevice.GPNVG, NvgDevice.forHelmet("warbornrenewed:gpngv-nato-wood"));
        assertEquals(NvgDevice.PNV10T, NvgDevice.forHelmet("warbornrenewed:ratnik-10t-desert"));
        assertEquals(NvgDevice.FCB2200, NvgDevice.forHelmet("warbornrenewed:6b47-fc-b2200-sso"));
    }

    @Test
    void noHelmetIsMonocular() {
        assertEquals(NvgDevice.MONO, NvgDevice.forHelmet(null));
        assertEquals(NvgDevice.MONO, NvgDevice.forHelmet(""));
        assertEquals(NvgDevice.MONO, NvgDevice.forHelmet("minecraft:iron_helmet"));
    }

    /** Лучший прибор видит дальше, шумит меньше и чётче; число труб — 1/2/4. */
    @Test
    void devicesAreOrderedByQuality() {
        assertTrue(NvgDevice.GPNVG.range > NvgDevice.FCB2200.range);
        assertTrue(NvgDevice.FCB2200.range > NvgDevice.PNV10T.range);
        assertTrue(NvgDevice.GPNVG.noise < NvgDevice.PNV10T.noise);
        assertTrue(NvgDevice.GPNVG.soft < NvgDevice.FCB2200.soft);
        assertTrue(NvgDevice.FCB2200.soft < NvgDevice.PNV10T.soft);
        assertEquals(1, NvgDevice.MONO.tubes);
        assertEquals(2, NvgDevice.PNV10T.tubes);
        assertEquals(4, NvgDevice.GPNVG.tubes);
    }

    @Test
    void rainShortensRange() {
        assertEquals(NvgDevice.MONO.range, NvgDevice.MONO.range(LayerWeather.CLEAR));
        assertEquals(NvgDevice.MONO.range * 2F / 3F, NvgDevice.MONO.range(LayerWeather.RAIN), 1e-4);
    }

    /** Шторка: опускается за FLIP_MS, трубка разгорается позже; поднятые — уезжают и гаснут. */
    @Test
    void flipAndWarmUp() {
        assertEquals(0F, NvgDevice.slide(true, 0), 1e-6);
        assertEquals(1F, NvgDevice.slide(true, NvgDevice.FLIP_MS), 1e-6);
        assertEquals(0F, NvgDevice.power(true, 0), 1e-6);
        assertTrue(NvgDevice.power(true, NvgDevice.FLIP_MS) < 1F);
        assertEquals(1F, NvgDevice.power(true, NvgDevice.FLIP_MS + NvgDevice.WARM_MS), 1e-6);
        assertEquals(1F, NvgDevice.slide(false, 0), 1e-6);
        assertEquals(0F, NvgDevice.slide(false, NvgDevice.RAISE_MS), 1e-6);
        assertTrue(NvgDevice.visible(false, NvgDevice.RAISE_MS - 1));
        assertFalse(NvgDevice.visible(false, NvgDevice.RAISE_MS));
    }
}
