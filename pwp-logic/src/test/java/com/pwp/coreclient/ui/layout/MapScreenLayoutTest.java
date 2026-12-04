package com.pwp.coreclient.ui.layout;

import static com.pwp.coreclient.ui.layout.ScreenSizes.CH;
import static com.pwp.coreclient.ui.layout.ScreenSizes.LH;
import static com.pwp.coreclient.ui.layout.ScreenSizes.disjoint;
import static com.pwp.coreclient.ui.layout.ScreenSizes.inside;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Карта M и быстрая карта по Squad: ничего не налезает и не режется на окнах 854×480…3840×2160 при GUI 2/3/4. */
class MapScreenLayoutTest {

    /** Самые длинные строки ru/uk/en (свод, раздел 24) в ширинах шрифта Minecraft (≈6 px на знак). */
    static final int POSITION = 16 * CH + 8; // «Позиція: AA99-9»

    static final int TICKETS = 16 + 2 + 9 + 2 + 4 * CH + 8; // флаг, билет, «9999»
    static final int CLOCK = 9 + 2 + 8 * CH + 8; // часы, «88:88:88»
    static final int GRID_TOP = 2 + LH + 2;
    static final int GRID_LEFT = 2 + 2 * CH + 8;
    static final int MAP_ONLY = 28 * CH; // имя карты до 28 знаков
    static final int SCALE = 6 * CH + 4 + 110; // «2.5 км» + линия
    static final int SUPPORT = 9 + 4 + 11 * CH + 8; // «★ ПІДТРИМКА»
    static final int SUPPORT_LIST = 9 + 4 + 24 * CH + 8 + 5 * CH + 8; // значок, название, «88:88»
    static final int ADMIN = 40 * CH + 12;

    static MapScreenLayout.OverlayNeeds overlayNeeds(int mapNameW, int supportRows) {
        return new MapScreenLayout.OverlayNeeds(
                GRID_TOP, GRID_LEFT, mapNameW, SCALE, SUPPORT, supportRows, SUPPORT_LIST, ADMIN, 2);
    }

    static MapScreenLayout.Full full(ScreenSizes.Size s, boolean create, int mapNameW) {
        return MapScreenLayout.full(
                s.w(),
                s.h(),
                LH,
                new MapScreenLayout.Needs(
                        20, 8, create, POSITION, POSITION, TICKETS, CLOCK, 2, overlayNeeds(mapNameW, 4)));
    }

    @Test
    void fullScreenFitsEverySize() {
        for (ScreenSizes.Size s : ScreenSizes.all()) {
            for (boolean create : new boolean[] {false, true}) {
                var l = full(s, create, MAP_ONLY);
                String n = s.name() + (create ? " create" : "");
                Rect field = ScreenSizes.field(s);
                inside(n + " отряды", l.squads(), field);
                inside(n + " карта", l.map(), field);
                inside(n + " строка", l.info().row(), field);
                disjoint(n + " колонки", List.of(l.squads(), l.map(), l.info().row()));
                inside(n + " список", l.squadList(), l.squadBody());
                inside(n + " создать", l.createRow(), l.squadBody());
                disjoint(n + " низ колонки", List.of(l.squadList(), l.createRow()));
                assertEquals(create, l.createRow().h() > 0, n + ": строка «создать»");

                // строка над картой: позиция целиком, тикеты всегда, значки — все два
                var info = l.info();
                assertEquals(POSITION, info.position().w(), n + ": позиция режется");
                assertEquals(TICKETS, info.tickets().w(), n + ": тикеты не влезли");
                assertEquals(2, info.icons().length, n + ": значки");
                List<Rect> row = new ArrayList<>(List.of(info.position(), info.cursor(), info.tickets(), info.clock()));
                row.addAll(List.of(info.icons()));
                for (Rect r : row) inside(n + " в строке", r, info.row());
                disjoint(n + " строка", row);

                // плашки карты: внутри карты вне подписей сетки и не друг на друге
                var o = l.overlay();
                List<Rect> plates =
                        List.of(o.support(), o.supportList(), o.scale(), o.mapName(), o.hint(), o.adminTp());
                for (Rect r : plates) {
                    inside(n + " плашка", r, l.map());
                    inside(n + " вне сетки", r, o.free());
                }
                disjoint(n + " плашки", plates);
                assertEquals(MAP_ONLY, o.mapName().w(), n + ": имя карты режется");
                assertTrue(o.scale().w() >= 6 * CH + 4 + 24, n + ": шкала короче одного отрезка");
                assertTrue(o.hint().w() >= 120, n + ": подсказка узкая");
                assertTrue(o.adminTp().h() > 0, n + ": нет места телепорту");
                assertEquals(4, o.supportRows(), n + ": список ударов не влез");
                for (int i = 0; i < o.supportRows(); i++)
                    inside(n + " строка удара", o.supportRow(i, LH), o.supportList());
            }
        }
    }

    @Test
    void mapWiderThanHalfAndSquadsColumnAsSquad() {
        for (ScreenSizes.Size s : ScreenSizes.all()) {
            var l = full(s, false, MAP_ONLY);
            assertTrue(l.map().w() * 100 >= s.w() * 65, s.name() + ": карта уже 65 % экрана");
            assertTrue(l.squads().w() * 100 <= s.w() * 27, s.name() + ": колонка отрядов шире 27 %");
            assertTrue(l.squads().w() >= 96, s.name() + ": колонка отрядов уже 96");
            // Squad: колонка отрядов ≈ 25 % (замечание slot4: на снимке было ≈ 18 %)
            assertTrue(l.squads().w() * 100 >= s.w() * 23, s.name() + ": колонка отрядов уже 23 %");
        }
    }

    @Test
    void longMapAndModeNameIsNotCutButReported() {
        // «Карта · Режим» длиннее места: раскладка не режет, а отдаёт доступную ширину (вызывающий возьмёт одно имя)
        var s = ScreenSizes.all().get(0);
        var l = full(s, false, 10_000);
        assertEquals(l.overlay().free().w(), l.overlay().mapName().w());
    }

    @Test
    void infoRowDropsCursorThenClockButKeepsPosition() {
        Rect row = Rect.of(0, 0, POSITION + TICKETS + 2 * 14 + 2 + 3 * 4, 14);
        var r = MapScreenLayout.infoRow(row, 4, POSITION, POSITION, TICKETS, CLOCK, 2);
        assertEquals(POSITION, r.position().w());
        assertEquals(TICKETS, r.tickets().w());
        assertEquals(0, r.clock().w());
        assertEquals(0, r.cursor().w());
    }

    @Test
    void narrowMapPutsHintAboveScale() {
        Rect map = Rect.of(0, 0, 200, 300);
        var o = MapScreenLayout.overlay(map, LH, overlayNeeds(MAP_ONLY, 0));
        assertTrue(o.hint().h() > 0);
        assertFalse(o.hint().intersects(o.scale()));
        assertFalse(o.hint().intersects(o.mapName()));
        assertTrue(o.hint().bottom() <= o.scale().y());
    }

    @Test
    void windowFitsAndCloseInHeader() {
        for (ScreenSizes.Size s : ScreenSizes.all()) {
            var w = MapScreenLayout.window(s.w(), s.h(), LH, 20, 8);
            inside(s.name() + " окно", w.frame(), ScreenSizes.field(s));
            inside(s.name() + " закрыть", w.close(), w.frame());
            inside(s.name() + " содержимое", w.body(), w.frame());
            assertFalse(w.close().intersects(w.body()), s.name());
            assertTrue(w.close().bottom() <= w.frame().y() + 20, s.name() + ": крестик ниже шапки");
            assertTrue(w.captionRoom() >= 12 * CH, s.name() + ": заголовку окна мало места");
        }
    }

    @Test
    void quickMapKeepsPanelAndFillsIt() {
        for (ScreenSizes.Size s : ScreenSizes.all()) {
            for (float set : new float[] {0.6F, 1F}) {
                var q = MapScreenLayout.quick(
                        s.w(), s.h(), set, LH, POSITION, 6 * CH + 8, TICKETS, CLOCK, overlayNeeds(0, 0));
                String n = s.name() + " ×" + set;
                // панель — прежняя формула WarfareOverlay.sideMap*
                int side = (int) ((s.h() - 60) / 1.3F * set);
                assertEquals(
                        Rect.of(s.w() - (side + 30) - 10, (s.h() - (side + 40)) / 2, side + 30, side + 40), q.panel());
                inside(n + " карта", q.map(), q.panel());
                inside(n + " строка", q.info().row(), q.panel());
                assertFalse(q.info().row().intersects(q.map()), n);
                assertEquals(q.map().w(), q.map().h(), n + ": карта не квадрат");
                // карта занимает панель, а не половину её (было ≈ 23 × 41 % в панели 42 × 76 %)
                assertTrue(q.map().w() >= side + 10, n + ": карта не больше прежней (шапка 35 → строка 14)");
                assertTrue(q.info().tickets().w() > 0, n + ": тикеты");
                inside(n + " шкала", q.overlay().scale(), q.map());
            }
        }
    }
}
