package com.pigeostudios.pwp.warfare.vehicles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DivisionIconTest {
    private static Division div(String id, Division.Entry... e) {
        return new Division("ukraine", id, id, Set.of(), Set.of(), List.of(e));
    }

    private static Division.Entry v(String role, int n) {
        return new Division.Entry(role, role.toLowerCase(), n, 0);
    }

    @Test
    void idWins() {
        assertEquals(DivisionIcon.ARMORED, DivisionIcon.of(div("armored")));
        assertEquals(DivisionIcon.MECHANIZED, DivisionIcon.of(div("mechanized", v("TANK", 3))));
        assertEquals(DivisionIcon.MOTORIZED, DivisionIcon.of(div("light")));
        assertEquals(DivisionIcon.COMBINED, DivisionIcon.of(div("combined")));
        assertEquals(DivisionIcon.AIR, DivisionIcon.of(div("air_assault")));
        assertEquals(DivisionIcon.LOGISTICS, DivisionIcon.of(div("logistics")));
    }

    @Test
    void vehiclesWhenIdSaysNothing() {
        assertEquals(DivisionIcon.ARMORED, DivisionIcon.of(div("d1", v("TANK", 2), v("IFV", 2))));
        assertEquals(DivisionIcon.AIR, DivisionIcon.of(div("d2", v("HELI_TRANSPORT", 2), v("HELI_ATTACK", 1))));
        assertEquals(DivisionIcon.COMBINED, DivisionIcon.of(div("d3", v("TANK", 1), v("APC", 1), v("HELI_ATTACK", 1))));
        assertEquals(DivisionIcon.MECHANIZED, DivisionIcon.of(div("d4", v("IFV", 1), v("APC", 1))));
        assertEquals(DivisionIcon.LOGISTICS, DivisionIcon.of(div("d5", v("SUPPLY", 4), v("TRANSPORT", 1))));
        assertEquals(DivisionIcon.MOTORIZED, DivisionIcon.of(div("d6", v("MRAP", 3), v("SUPPLY", 2))));
        assertEquals(DivisionIcon.INFANTRY, DivisionIcon.of(div("d7")));
        assertEquals(DivisionIcon.INFANTRY, DivisionIcon.of(null));
    }

    @Test
    void everyKeyHasPng() {
        Path dir = Path.of(
                "..", "pwp-game", "src", "main", "resources", "assets", "pwpwarfare", "textures", "gui", "divisions");
        for (String k : DivisionIcon.KEYS) {
            assertTrue(Files.isRegularFile(dir.resolve(k + ".png")), "нет значка дивизии " + k);
        }
    }
}
