package com.pigeostudios.pwp.warfare.vehicles;

import static org.junit.jupiter.api.Assertions.*;

import com.pigeostudios.pwp.warfare.vehicles.Division.Entry;
import com.pigeostudios.pwp.warfare.vehicles.Division.MapSize;
import com.pigeostudios.pwp.warfare.vehicles.DivisionPlan.Pick;
import com.pigeostudios.pwp.warfare.vehicles.DivisionPlan.Slot;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Универсальные площадки карты GROUND/AIR: сколько и чего выставить — решает дивизия. */
class GenericPadsTest {
    private static final Map<String, String> POOL = new LinkedHashMap<>();

    static {
        POOL.put("logi", "SUPPLY");
        POOL.put("truck", "TRANSPORT");
        POOL.put("mrap", "MRAP");
        POOL.put("apc", "APC");
        POOL.put("tank", "TANK");
        POOL.put("uh60", "HELI_TRANSPORT");
        POOL.put("ah64", "HELI_ATTACK");
    }

    private static Division div(Entry... e) {
        return new Division("usa", "d", "D", Set.of(), Set.of(MapSize.LARGE), List.of(e));
    }

    private static List<Slot> pads(int ground, int air) {
        List<Slot> s = new ArrayList<>();
        for (int i = 0; i < ground; i++) s.add(new Slot(VehicleCategory.GROUND, null));
        for (int i = 0; i < air; i++) s.add(new Slot(VehicleCategory.AIR, null));
        return s;
    }

    private static List<String> names(List<Pick> p) {
        List<String> out = new ArrayList<>();
        for (Pick x : p) out.add(x.vehicleName());
        return out;
    }

    @Test
    void roundRobinByDivisionOrder() {
        Division d = div(
                new Entry("SUPPLY", "logi", 2, 0),
                new Entry("TRANSPORT", "truck", 2, 0),
                new Entry("APC", "apc", 1, 0),
                new Entry("TANK", "tank", 1, 0),
                new Entry("HELI_TRANSPORT", "uh60", 1, 0));
        List<String> p = names(DivisionPlan.assign(pads(4, 2), POOL, d));
        // 4 наземные: по кругу снабжение, транспорт, БТР, танк; авиация — только на AIR, лишняя AIR пуста
        assertEquals(List.of("logi", "truck", "apc", "tank"), p.subList(0, 4));
        assertEquals("uh60", p.get(4));
        assertNull(p.get(5));
    }

    @Test
    void morePadsThanDivisionLeavesRestEmpty() {
        Division d = div(new Entry("SUPPLY", "logi", 2, 0), new Entry("MRAP", "mrap", 1, 0));
        List<String> p = names(DivisionPlan.assign(pads(6, 0), POOL, d));
        assertEquals(3, p.stream().filter(n -> n != null).count(), "дивизия решает количество");
        assertEquals(2, Collections.frequency(p, "logi"));
    }

    @Test
    void ownRoleSlotsFirstThenGeneric() {
        List<Slot> map = new ArrayList<>(List.of(new Slot("TANK", null)));
        map.addAll(pads(2, 0));
        Division d = div(new Entry("TANK", "tank", 2, 0), new Entry("MRAP", "mrap", 1, 0));
        List<String> p = names(DivisionPlan.assign(map, POOL, d));
        assertEquals("tank", p.get(0), "слот своей роли — первым");
        assertEquals(List.of("tank", "mrap"), p.subList(1, 3), "второй танк и MRAP — на универсальные");
    }

    @Test
    void withoutDivisionOnePerRole() {
        List<String> p = names(DivisionPlan.assign(pads(3, 1), POOL, null));
        assertEquals(List.of("apc", "logi", "mrap"), p.subList(0, 3)); // по алфавиту имён пула, по роли
        assertTrue(p.get(3).equals("ah64") || p.get(3).equals("uh60"));
    }

    @Test
    void problemsCountGenericPads() {
        Division d = div(new Entry("SUPPLY", "logi", 2, 0), new Entry("TANK", "tank", 2, 0));
        assertTrue(DivisionPlan.problems(pads(4, 0), POOL, d).isEmpty());
        assertEquals(List.of("slots:GROUND:4>3"), DivisionPlan.problems(pads(3, 0), POOL, d));
        Division air = div(new Entry("HELI_ATTACK", "ah64", 1, 0));
        assertEquals(List.of("slots:HELI_ATTACK:1>0"), DivisionPlan.problems(pads(3, 0), POOL, air));
    }

    @Test
    void padSizesAndKinds() {
        assertEquals(VehicleCategory.PadSize.L, VehicleCategory.padSize(VehicleCategory.GROUND, null));
        assertEquals(VehicleCategory.PadSize.HELI, VehicleCategory.padSize("air", null));
        assertTrue(VehicleCategory.fitsGeneric("GROUND", "TANK"));
        assertFalse(VehicleCategory.fitsGeneric("GROUND", "HELI_ATTACK"));
        assertTrue(VehicleCategory.fitsGeneric("AIR", "CAS_FIGHTER"));
    }
}
