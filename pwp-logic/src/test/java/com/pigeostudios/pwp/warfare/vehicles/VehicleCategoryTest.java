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
}
