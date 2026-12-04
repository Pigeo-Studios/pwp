package com.pigeostudios.pwp.warfare.vehicles;

import static org.junit.jupiter.api.Assertions.*;

import com.pigeostudios.pwp.warfare.vehicles.DivisionPlan.Pick;
import com.pigeostudios.pwp.warfare.vehicles.DivisionPlan.Slot;
import com.pigeostudios.pwp.warfare.vehicles.VehicleActions.Action;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** «Стрельбище»: вся техника пула на площадках и быстрый ремонт/возврат в меню J. */
class TrainingVehiclesTest {

    private static Map<String, String> pool() {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("tank_b", "TANK");
        p.put("tank_a", "TANK");
        p.put("supply", "SUPPLY");
        p.put("uaz", "TRANSPORT");
        p.put("btr", "APC");
        p.put("mi8", "HELI_TRANSPORT");
        p.put("ka52", "HELI_ATTACK");
        return p;
    }

    @Test
    void everythingListsWholePoolInCategoryOrder() {
        Division d = DivisionPlan.everything("russia", pool(), 10);
        List<String> names = new ArrayList<>();
        for (Division.Entry e : d.vehicles()) {
            names.add(e.vehicleName());
            assertEquals(1, e.count());
            assertEquals(10, e.respawnSeconds());
        }
        assertEquals(List.of("supply", "uaz", "btr", "tank_a", "tank_b", "mi8", "ka52"), names);
    }

    @Test
    void genericPadsGetEveryVehicle() {
        List<Slot> slots = new ArrayList<>();
        for (int i = 0; i < 6; i++) slots.add(new Slot("GROUND", null));
        for (int i = 0; i < 3; i++) slots.add(new Slot("AIR", null));
        List<Pick> picks = DivisionPlan.assign(slots, pool(), DivisionPlan.everything("russia", pool(), 10));
        Set<String> ground = new HashSet<>();
        for (int i = 0; i < 6; i++)
            if (picks.get(i).vehicleName() != null) ground.add(picks.get(i).vehicleName());
        assertEquals(Set.of("supply", "uaz", "btr", "tank_a", "tank_b"), ground);
        Set<String> air = new HashSet<>();
        for (int i = 6; i < 9; i++)
            if (picks.get(i).vehicleName() != null) air.add(picks.get(i).vehicleName());
        assertEquals(Set.of("mi8", "ka52"), air);
    }

    @Test
    void rangeMenuOnlyInTrainingForOwnTeam() {
        assertEquals(List.of(Action.RANGE_REPAIR, Action.RANGE_RESET), VehicleActions.training(true, true, true));
        assertEquals(List.of(Action.RANGE_REPAIR), VehicleActions.training(true, true, false));
        assertTrue(VehicleActions.training(false, true, true).isEmpty());
        assertTrue(VehicleActions.training(true, false, true).isEmpty());
        // id влезает в пакет действия (writeUtf 16)
        for (Action a : Action.values()) assertTrue(a.id().length() <= 16, a.id());
    }
}
