package com.pigeostudios.pwp.warfare.vehicles;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Потолок полевого ремонта: лёгкая — до конца, бронетехника — до доли, дальше только станция. */
class FieldRepairTest {

    @Test
    void lightVehiclesRepairFully() {
        assertEquals(1F, FieldRepair.cap("MRAP"));
        assertEquals(1F, FieldRepair.cap("transport"));
        assertEquals(1F, FieldRepair.cap("SUPPLY"));
        assertEquals(1F, FieldRepair.cap(""));
        assertEquals(1F, FieldRepair.cap(null));
        assertEquals(5F, FieldRepair.allowed("MRAP", 90, 100, 5));
        assertEquals(2F, FieldRepair.allowed("MRAP", 98, 100, 5));
    }

    @Test
    void armorStopsAtCap() {
        assertEquals(80, FieldRepair.capPercent("APC"));
        assertEquals(60, FieldRepair.capPercent("TANK"));
        assertEquals(10F, FieldRepair.allowed("TANK", 50, 100, 10));
        assertEquals(5F, FieldRepair.allowed("TANK", 55, 100, 10), 1e-4);
        assertEquals(0F, FieldRepair.allowed("TANK", 60, 100, 10));
        assertEquals(0F, FieldRepair.allowed("IFV", 85, 100, 10)); // выше потолка — ключ не трогает
    }

    @Test
    void cappedOnlyForArmorAtCeiling() {
        assertTrue(FieldRepair.capped("TANK", 60, 100));
        assertFalse(FieldRepair.capped("TANK", 40, 100));
        assertFalse(FieldRepair.capped("MRAP", 100, 100)); // целая лёгкая — не «на станцию»
    }

    @Test
    void junkInput() {
        assertEquals(0F, FieldRepair.allowed("TANK", 10, 0, 10));
        assertEquals(0F, FieldRepair.allowed("TANK", 10, 100, -1));
    }
}
