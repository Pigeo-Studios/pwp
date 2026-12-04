package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.coreclient.ui.layout.LayoutAudit.Code;
import com.pwp.coreclient.ui.layout.LayoutAudit.Entry;
import com.pwp.coreclient.ui.layout.LayoutAudit.Kind;
import com.pwp.coreclient.ui.layout.LayoutAudit.Violation;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Плохие макеты должны падать, хорошие — проходить (UI_DESIGN_SYSTEM, раздел 25–26). */
class LayoutAuditTest {
    private static final int W = 960, H = 540, M = 14;

    private static List<Violation> check(Entry... e) {
        return LayoutAudit.check(List.of(e), W, H, M);
    }

    private static boolean has(List<Violation> v, Code c) {
        return v.stream().anyMatch(x -> x.code() == c);
    }

    // ---------------------------------------------------------------- хорошие макеты

    @Test
    void goodColumnWithRowsAndButton() {
        Entry column = Entry.of(Kind.CONTAINER, Rect.of(20, 80, 240, 400), 0);
        Entry row1 = Entry.of(Kind.ROW, Rect.of(28, 108, 224, 26), 0);
        Entry row2 = Entry.of(Kind.ROW, Rect.of(28, 136, 224, 26), 0);
        Entry name1 = Entry.text(Rect.of(56, 117, 80, 9), 0, "Альфа");
        Entry name2 = Entry.text(Rect.of(56, 145, 80, 9), 0, "Браво");
        Entry button = Entry.of(Kind.BUTTON, Rect.of(810, 500, 130, 20), 0);
        Entry label = Entry.text(Rect.of(840, 506, 70, 9), 0, "ВЫБРАТЬ").meaning(true);
        List<Violation> v = check(column, row1, row2, name1, name2, button, label);
        assertTrue(v.isEmpty(), () -> v.toString());
    }

    @Test
    void touchingEdgesIsNotOverlap() {
        // допуск 0 px: соседние строки встык (y 108..134 и 134..160) не пересекаются
        Entry a = Entry.of(Kind.ROW, Rect.of(28, 108, 224, 26), 0);
        Entry b = Entry.of(Kind.ROW, Rect.of(28, 134, 224, 26), 0);
        assertTrue(check(a, b).isEmpty());
    }

    @Test
    void popupAwayFromActionIsFine() {
        Entry button = Entry.of(Kind.BUTTON, Rect.of(810, 500, 130, 20), 0);
        Entry toast = Entry.of(Kind.CONTAINER, Rect.of(720, 36, 220, 22), 3);
        assertTrue(check(button, toast).isEmpty());
    }

    // ---------------------------------------------------------------- плохие макеты

    @Test
    void textOnText() {
        // «…и ещё 5» обычным текстом поверх «Player5» (снимок табло s0)
        Entry a = Entry.text(Rect.of(30, 300, 60, 9), 0, "Player5");
        Entry b = Entry.text(Rect.of(30, 305, 50, 9), 0, "Enemy7");
        List<Violation> v = check(a, b);
        assertTrue(has(v, Code.OVERLAP));
        assertEquals(LayoutAudit.Severity.P1, v.get(0).severity());
    }

    @Test
    void moreCounterOnRowIsNoReserve() {
        Entry row = Entry.text(Rect.of(30, 300, 60, 9), 0, "Player5");
        Entry more = new Entry(Kind.MORE, Rect.of(30, 305, 50, 9), 0, "…и ещё 5", 1F, false, false, false, false, null);
        List<Violation> v = check(row, more);
        assertTrue(has(v, Code.NO_RESERVE));
        assertFalse(has(v, Code.OVERLAP));
    }

    @Test
    void textSticksOutOfButton() {
        Entry button = Entry.of(Kind.BUTTON, Rect.of(400, 300, 60, 14), 0);
        Entry label = Entry.text(Rect.of(404, 302, 90, 9), 0, "ВЗЯТЬ СНАРЯЖЕНИЕ");
        assertTrue(has(check(button, label), Code.CLIP_TEXT));
    }

    @Test
    void iconOnTextInsideCard() {
        Entry card = Entry.of(Kind.CONTAINER, Rect.of(100, 100, 200, 60), 0);
        Entry text = Entry.text(Rect.of(110, 110, 100, 9), 0, "Стрелок");
        Entry icon = Entry.of(Kind.ICON, Rect.of(200, 105, 16, 16), 0);
        assertTrue(has(check(card, text, icon), Code.OVERLAP));
    }

    @Test
    void outOfWindowAndMargin() {
        assertTrue(has(check(Entry.text(Rect.of(950, 10, 30, 9), 0, "x")), Code.OUT_OF_BOUNDS));
        // кнопка в поле экрана (x < 14)
        assertTrue(has(check(Entry.of(Kind.BUTTON, Rect.of(4, 500, 100, 20), 0)), Code.OUT_OF_BOUNDS));
        // HUD (поле 0) — можно у края
        assertTrue(LayoutAudit.check(List.of(Entry.of(Kind.BUTTON, Rect.of(4, 500, 100, 20), 0)), W, H, 0)
                .isEmpty());
    }

    @Test
    void toastCoversButton() {
        Entry button = Entry.of(Kind.BUTTON, Rect.of(700, 40, 130, 20), 0);
        Entry toast = Entry.of(Kind.CONTAINER, Rect.of(720, 36, 220, 22), 3);
        Entry toastText = Entry.text(Rect.of(740, 42, 150, 9), 3, "Скин сохранён");
        List<Violation> v = check(button, toast, toastText);
        assertTrue(has(v, Code.COVERED_ACTION));
        assertEquals(1, v.stream().filter(x -> x.code() == Code.COVERED_ACTION).count(), "одно на кнопку");
    }

    @Test
    void tinyEllipsisBrokenWord() {
        Entry tiny = Entry.text(Rect.of(100, 100, 40, 6), 0, "12 м").scale(0.6667F);
        Entry cost =
                Entry.text(Rect.of(100, 200, 40, 9), 0, "50 ма…").meaning(true).ellipsized(true);
        Entry nick = Entry.text(Rect.of(100, 300, 40, 9), 0, "VeryLongNi…").ellipsized(true);
        Entry broken = Entry.text(Rect.of(100, 400, 40, 18), 0, "Колючк а").brokenWord(true);
        List<Violation> v = check(tiny, cost, nick, broken);
        assertTrue(has(v, Code.TINY_TEXT));
        assertTrue(has(v, Code.CLIP_WORD));
        assertEquals(
                1, v.stream().filter(x -> x.code() == Code.ELLIPSIS_MEANING).count(), "ник — не смысл");
        assertTrue(LayoutAudit.failing(v));
    }

    @Test
    void wordBrokenDetection() {
        assertTrue(LayoutAudit.wordBroken("Колючая проволока", List.of("Колючк", "а проволока")));
        assertFalse(LayoutAudit.wordBroken("Колючая проволока", List.of("Колючая", "проволока")));
        assertFalse(LayoutAudit.wordBroken("Колючая проволока", List.of("Колючая проволока")));
        // последняя строка обрезана «…» — это не разрыв переносом
        assertFalse(LayoutAudit.wordBroken("Очень длинная подпись кнопки", List.of("Очень длинная", "подпи…")));
    }

    @Test
    void jumpWhenTimerPushesNeighbour() {
        Entry t0 = Entry.text(Rect.of(100, 10, 24, 9), 0, "9:59").key("timer");
        Entry n0 = Entry.text(Rect.of(130, 10, 30, 9), 0, "538").key("tickets");
        Entry t1 = Entry.text(Rect.of(100, 10, 30, 9), 0, "10:00").key("timer");
        Entry n1 = Entry.text(Rect.of(136, 10, 30, 9), 0, "538").key("tickets");
        List<Violation> v = LayoutAudit.jumps(List.of(t0, n0), List.of(t1, n1));
        assertTrue(has(v, Code.JUMP));
        assertEquals(LayoutAudit.Severity.P3, v.get(0).severity());
        assertFalse(LayoutAudit.failing(v), "P3 не валит экран");
        // резерв под «00:00» — соседи стоят
        Entry r0 = Entry.text(Rect.of(100, 10, 30, 9), 0, "9:59").key("timer");
        assertTrue(LayoutAudit.jumps(List.of(r0, n1), List.of(t1, n1)).isEmpty());
    }

    @Test
    void compassNumbersAreNotTinyText() {
        Entry deg = Entry.text(Rect.of(300, 10, 12, 6), 0, "345").scale(0.6667F);
        Entry thirty = Entry.text(Rect.of(330, 10, 8, 6), 0, "30").scale(0.6667F);
        assertFalse(has(check(deg, thirty), Code.TINY_TEXT));
        // слово и число с единицами — по-прежнему мелкий текст
        assertTrue(has(check(Entry.text(Rect.of(300, 10, 20, 6), 0, "СВ").scale(0.6667F)), Code.TINY_TEXT));
        assertTrue(has(check(Entry.text(Rect.of(300, 10, 20, 6), 0, "42 м").scale(0.6667F)), Code.TINY_TEXT));
        assertTrue(has(check(Entry.text(Rect.of(300, 10, 30, 6), 0, "1250").scale(0.6667F)), Code.TINY_TEXT));
    }

    @Test
    void hudMarginIsEight() {
        Entry plateOk = Entry.of(Kind.CONTAINER, Rect.of(8, 400, 100, 20), 0);
        Entry plateBad = Entry.of(Kind.CONTAINER, Rect.of(4, 300, 100, 20), 0);
        List<Violation> v = LayoutAudit.check(List.of(plateOk, plateBad), W, H, LayoutAudit.HUD_MARGIN);
        assertEquals(
                1, v.stream().filter(x -> x.code() == Code.OUT_OF_BOUNDS).count(), "у края 4 — нарушение, 8 — нет");
        // у экранов — поле 14: та же плашка в 8 px уже нарушение
        assertTrue(has(check(plateOk), Code.OUT_OF_BOUNDS));
    }

    @Test
    void countsBySeverity() {
        List<Violation> v = check(
                Entry.text(Rect.of(30, 300, 60, 9), 0, "a"),
                Entry.text(Rect.of(30, 305, 50, 9), 0, "b"),
                Entry.text(Rect.of(500, 100, 40, 6), 0, "c").scale(0.5F));
        assertEquals(1, LayoutAudit.count(v).get(LayoutAudit.Severity.P1));
        assertEquals(1, LayoutAudit.count(v).get(LayoutAudit.Severity.P2));
    }
}
