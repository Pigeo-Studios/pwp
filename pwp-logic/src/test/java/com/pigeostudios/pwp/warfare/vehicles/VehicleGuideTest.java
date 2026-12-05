package com.pigeostudios.pwp.warfare.vehicles;

import static org.junit.jupiter.api.Assertions.*;

import com.pigeostudios.pwp.warfare.vehicles.VehicleGuide.Context;
import com.pigeostudios.pwp.warfare.vehicles.VehicleGuide.Crew;
import com.pigeostudios.pwp.warfare.vehicles.VehicleGuide.KeyRef;
import com.pigeostudios.pwp.warfare.vehicles.VehicleGuide.Kind;
import com.pigeostudios.pwp.warfare.vehicles.VehicleGuide.Line;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Гайд по технике: вид по категории, кто водит, строки карточки и показ первых N раз. */
class VehicleGuideTest {

    @Test
    void kindByCategory() {
        assertEquals(Kind.SUPPLY, VehicleGuide.kindOf("SUPPLY"));
        assertEquals(Kind.TANK, VehicleGuide.kindOf("tank"));
        assertEquals(Kind.JET, VehicleGuide.kindOf("CAS_FIGHTER"));
        assertEquals(Kind.LIGHT, VehicleGuide.kindOf("MRAP"));
        assertEquals(Kind.LIGHT, VehicleGuide.kindOf("MOTORCYCLE"));
        assertEquals(Kind.LIGHT, VehicleGuide.kindOf(null));
        // у каждой категории пула свой вид
        for (String c : new String[] {
            "TRANSPORT", "SUPPLY", "MRAP", "APC", "IFV", "TANK", "AA", "HELI_TRANSPORT", "HELI_ATTACK", "CAS_FIGHTER"
        }) assertNotNull(VehicleGuide.kindOf(c));
    }

    @Test
    void crewFollowsCrewRules() {
        // источник правды — тип маркера, как при посадке
        assertEquals(Crew.CREWMAN, VehicleGuide.crewOf(Kind.TANK, "TANK"));
        assertEquals(Crew.PILOT, VehicleGuide.crewOf(Kind.HELI_TRANSPORT, "HELICOPTER"));
        assertEquals(Crew.ANY, VehicleGuide.crewOf(Kind.TRANSPORT, "Infantry Vehicle"));
        // без маркера — по виду
        assertEquals(Crew.CREWMAN, VehicleGuide.crewOf(Kind.IFV, ""));
        assertEquals(Crew.PILOT, VehicleGuide.crewOf(Kind.JET, null));
        assertEquals(Crew.ANY, VehicleGuide.crewOf(Kind.SUPPLY, null));
    }

    @Test
    void fullCardForDriver() {
        List<Line> lines = VehicleGuide.full(new Context("TANK", "TANK", 0, true, false));
        assertEquals("gui.pwpwarfare.vguide.what.tank", lines.get(0).key());
        assertEquals("gui.pwpwarfare.vguide.crew.crewman", lines.get(1).key());
        assertEquals("gui.pwpwarfare.vguide.seat.driver", lines.get(2).key());
        assertEquals(List.of(KeyRef.ENGINE, KeyRef.VEHICLE_MENU), lines.get(2).keys());
        assertEquals("gui.pwpwarfare.vguide.repair.ground", lines.get(3).key());
        assertEquals("gui.pwpwarfare.vguide.damage", lines.get(4).key());
        assertEquals(5, lines.size());
        assertTrue(lines.stream().noneMatch(Line::warn));
    }

    @Test
    void wrongKitIsRedWithWayOut() {
        List<Line> lines = VehicleGuide.full(new Context("APC", "APC", 0, false, false));
        Line crew = lines.get(1);
        assertEquals("gui.pwpwarfare.vguide.crew.crewman.missing", crew.key());
        assertTrue(crew.warn());
        assertEquals(List.of(KeyRef.VEHICLE_MENU), crew.keys());
        // свёрнутая карточка тоже напоминает
        List<Line> compact = VehicleGuide.compact(new Context("APC", "APC", 0, false, false));
        assertTrue(compact.stream().anyMatch(Line::warn));
    }

    @Test
    void gunnerAndPassengerSeats() {
        assertEquals(
                "gui.pwpwarfare.vguide.seat.gunner",
                VehicleGuide.compact(new Context("IFV", "", 1, true, false))
                        .get(0)
                        .key());
        assertEquals(
                "gui.pwpwarfare.vguide.seat.passenger",
                VehicleGuide.compact(new Context("TRANSPORT", "", 2, true, false))
                        .get(0)
                        .key());
        assertEquals(
                "gui.pwpwarfare.vguide.seat.pilot",
                VehicleGuide.compact(new Context("HELI_ATTACK", "", 0, true, false))
                        .get(0)
                        .key());
        // пассажиру не тот кит не мешает — красной строки нет
        assertTrue(VehicleGuide.compact(new Context("TANK", "TANK", 1, false, false)).stream()
                .noneMatch(Line::warn));
    }

    @Test
    void repairByKindAndRangeLine() {
        assertEquals(
                "gui.pwpwarfare.vguide.repair.supply",
                VehicleGuide.reference("SUPPLY", "").get(2).key());
        assertEquals(
                "gui.pwpwarfare.vguide.repair.air",
                VehicleGuide.reference("HELI_TRANSPORT", "").get(2).key());
        List<Line> range = VehicleGuide.full(new Context("MRAP", "", 0, true, true));
        assertEquals("gui.pwpwarfare.vguide.range", range.get(range.size() - 1).key());
        // справочник — без места игрока
        assertEquals(3, VehicleGuide.reference("TANK", "TANK").size());
        assertTrue(VehicleGuide.full(new Context("TANK", "", -1, true, false)).stream()
                .noneMatch(l -> l.key().contains(".seat.")));
    }

    @Test
    void firstShowsFullThenCompact() {
        assertTrue(VehicleGuide.showFull(0));
        assertTrue(VehicleGuide.showFull(VehicleGuide.FULL_SHOWS - 1));
        assertFalse(VehicleGuide.showFull(VehicleGuide.FULL_SHOWS));
        assertTrue(VehicleGuide.seconds(true) > VehicleGuide.seconds(false));
    }

    @Test
    void raceClassSeparatesTracksAndWheels() {
        assertEquals("tracked", Kind.TANK.raceClass());
        assertEquals("wheeled", Kind.LIGHT.raceClass());
        assertEquals("wheeled", Kind.APC.raceClass());
        assertEquals("air", Kind.HELI_ATTACK.raceClass());
    }

    @Test
    void longCardIsPagedAndWarningStaysOnEveryPage() {
        List<Line> lines = VehicleGuide.full(new Context("TANK", "tank", 0, false, true));
        assertTrue(lines.stream().anyMatch(Line::warn), "есть красная строка «нужна роль»");
        int pages = VehicleGuide.pages(lines);
        assertTrue(pages >= 2, "полная карточка не влезает в одну страницу");
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int p = 0; p < pages; p++) {
            List<Line> page = VehicleGuide.page(lines, p * VehicleGuide.PAGE_SECONDS * 20L);
            assertTrue(page.size() <= VehicleGuide.PER_PAGE, "страница " + p + ": " + page.size());
            assertTrue(page.get(0).warn(), "красная строка на каждой странице");
            page.forEach(l -> seen.add(l.key()));
        }
        java.util.Set<String> all = new java.util.HashSet<>();
        lines.forEach(l -> all.add(l.key()));
        assertEquals(all, seen, "за полный круг видны все строки");
        assertEquals(VehicleGuide.page(lines, 0), VehicleGuide.page(lines, pages * VehicleGuide.PAGE_SECONDS * 20L));
        assertTrue(VehicleGuide.seconds(true, lines) >= pages * VehicleGuide.PAGE_SECONDS);
    }

    @Test
    void shortCardIsOnePage() {
        List<Line> lines = VehicleGuide.compact(new Context("MRAP", "", 1, true, false));
        assertEquals(1, VehicleGuide.pages(lines));
        assertEquals(lines, VehicleGuide.page(lines, 12345));
        assertEquals(VehicleGuide.COMPACT_SECONDS, VehicleGuide.seconds(false, lines));
    }
}
