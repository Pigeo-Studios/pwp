package com.pigeostudios.pwp.warfare.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class StructureTest {
    @Test
    void wireIdsAreTheOldNetworkNumbersAndUnique() {
        Set<Integer> seen = new HashSet<>();
        for (Structure s : Structure.values()) assertTrue(seen.add(s.wireId), s.name());
        // прежние номера PacketBuildRequest — формат сети, менять нельзя
        assertEquals(Structure.WALL_1X1, Structure.byWireId(10));
        assertEquals(Structure.WIRE, Structure.byWireId(13));
        assertEquals(Structure.WALL_WIRE, Structure.byWireId(15));
        assertEquals(Structure.VEHICLE_STATION, Structure.byWireId(18));
        assertEquals(Structure.MORTAR, Structure.byWireId(22));
        assertEquals(Structure.REB_MINI, Structure.byWireId(25));
        assertNull(Structure.byWireId(14)); // ФОБ — отдельное действие рации
    }

    @Test
    void costsMatchPreviousServerCode() {
        assertEquals(5, Structure.WALL_1X1.cost);
        assertEquals(10, Structure.WALL_2X2.cost);
        assertEquals(15, Structure.WALL_3X3.cost);
        assertEquals(25, Structure.WIRE.cost);
        assertEquals(25, Structure.WALL_WIRE.cost);
        assertEquals(20, Structure.EMBRASURE.cost);
        assertEquals(50, Structure.BUNKER.cost);
        assertEquals(100, Structure.VEHICLE_STATION.cost);
        assertEquals(300, Structure.MORTAR.cost);
        assertEquals(200, Structure.TOW.cost);
        assertEquals(100, Structure.M2.cost);
        assertEquals(150, Structure.AGS.cost);
        assertEquals(Structure.M2, Structure.byWireId(20));
        assertEquals(Structure.AGS, Structure.byWireId(21));
        assertEquals(Structure.CONFIG_COST, Structure.REB.cost);
    }

    @Test
    void fcpEmplacementsHaveOwnWireIds() {
        assertEquals(Structure.FCP_AGS, Structure.byWireId(26));
        assertEquals(Structure.FCP_ATGM, Structure.byWireId(27));
        assertEquals(Structure.FCP_MG, Structure.byWireId(28));
        for (Structure s : new Structure[] {Structure.FCP_AGS, Structure.FCP_ATGM, Structure.FCP_MG}) {
            assertEquals(Structure.Category.EMPLACEMENT, s.category);
            assertEquals(Structure.CONFIG_COST, s.cost);
            assertTrue(s.perFob > 0, s.name());
        }
    }

    @Test
    void droneRelayIsOnePerFobEmplacement() {
        assertEquals(Structure.DRONE_RELAY, Structure.byWireId(29));
        assertEquals(Structure.Category.EMPLACEMENT, Structure.DRONE_RELAY.category);
        assertEquals(Structure.CONFIG_COST, Structure.DRONE_RELAY.cost);
        assertEquals(1, Structure.DRONE_RELAY.perFob);
    }

    @Test
    void everyCategoryHasItems() {
        for (Structure.Category c : Structure.Category.values())
            assertTrue(!Structure.of(c).isEmpty(), c.name());
    }

    @Test
    void rules() {
        var ok = new StructureRules.Facts(false, 0, false);
        assertNull(StructureRules.check(Structure.MORTAR, ok));
        assertEquals(
                StructureRules.ENEMY_MAIN,
                StructureRules.check(Structure.WALL_1X1, new StructureRules.Facts(true, 0, false)));
        assertEquals(
                StructureRules.FOB_LIMIT,
                StructureRules.check(Structure.MORTAR, new StructureRules.Facts(false, 2, false)));
        assertEquals(
                StructureRules.FOB_LIMIT,
                StructureRules.check(Structure.VEHICLE_STATION, new StructureRules.Facts(false, 1, false)));
        assertNull(StructureRules.check(Structure.WALL_1X1, new StructureRules.Facts(false, 99, false)));
        assertNull(StructureRules.check(Structure.MORTAR, new StructureRules.Facts(true, 5, true)));
        assertEquals(StructureRules.UNKNOWN, StructureRules.check(null, ok));
    }
}
