package com.pigeostudios.pwp.warfare.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RoleSourceTest {

    @Test
    void vehiclesOfferCrewRolesArmorAll() {
        assertEquals(RoleSource.Kind.ARMOR, RoleSource.ofVehicle("ifv"));
        assertEquals(RoleSource.Kind.ARMOR, RoleSource.ofVehicle("HELI_TRANSPORT"));
        assertEquals(RoleSource.Kind.VEHICLE, RoleSource.ofVehicle("TANK"));
        assertEquals(RoleSource.Kind.VEHICLE, RoleSource.ofVehicle(null));
        assertTrue(RoleSource.allows(RoleSource.Kind.VEHICLE, "Mechanic"));
        assertTrue(RoleSource.allows(RoleSource.Kind.VEHICLE, "Pilot (CAS)"));
        assertTrue(RoleSource.allows(RoleSource.Kind.VEHICLE, "Mechanic Officer"));
        assertFalse(RoleSource.allows(RoleSource.Kind.VEHICLE, "Rifleman"));
        assertTrue(RoleSource.allows(RoleSource.Kind.ARMOR, "Rifleman"));
        assertTrue(RoleSource.allows(RoleSource.Kind.FOB, "HAT"));
    }

    @Test
    void onlySupplySourcesCharge() {
        assertTrue(RoleSource.paid(RoleSource.Kind.FOB));
        assertTrue(RoleSource.paid(RoleSource.Kind.AMMO_CRATE));
        assertFalse(RoleSource.paid(RoleSource.Kind.MAIN));
        assertFalse(RoleSource.paid(RoleSource.Kind.ARMOR));
    }
}
