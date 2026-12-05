package com.pigeostudios.pwp.warfare.vehicles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class VehicleCategoryTest {
    @Test
    void iconsBySideAndCategory() {
        assertEquals("tank_g", VehicleCategory.icon("tank", true));
        assertEquals("ifv_r", VehicleCategory.icon("IFV", false));
        assertEquals("motorbike_g", VehicleCategory.icon("MOTORCYCLE", true));
        assertNull(VehicleCategory.icon("", true));
    }

    @Test
    void legacyTypesGetCategoryIcons() {
        assertEquals("logistic_g", VehicleCategory.icon(VehicleCategory.ofLegacyType("Supply Truck"), true));
        assertEquals("tank_r", VehicleCategory.icon(VehicleCategory.ofLegacyType("TANK"), false));
        assertEquals("attack_helo_g", VehicleCategory.icon(VehicleCategory.ofLegacyType("CAS Helicopter"), true));
        assertEquals("light_veh_g", VehicleCategory.icon(VehicleCategory.ofLegacyType("DEFAULT"), true));
        // своя поставленная мина — значок мины, не лёгкой машины
        assertEquals("mine_g", VehicleCategory.icon(VehicleCategory.ofLegacyType("Mine"), true));
        assertEquals("mine_r", VehicleCategory.icon(VehicleCategory.ofLegacyType("Mine"), false));
    }
}
