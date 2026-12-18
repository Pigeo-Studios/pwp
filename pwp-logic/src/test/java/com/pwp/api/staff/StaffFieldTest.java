package com.pwp.api.staff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class StaffFieldTest {
    @Test
    void lineIsShortTextNotGreedy() {
        StaffField f = StaffField.line("name_ru", 8, false);
        assertNull(f.check("Ветеран"));
        assertEquals("text", f.check("Очень длинное имя"));
        assertEquals("text", f.check("\u00A7cКрасный"));
        assertFalse(f.greedy());
    }

    @Test
    void checksByType() {
        assertNull(StaffField.player("target").check("Steve_1"));
        assertEquals("name", StaffField.player("target").check("bad name"));
        assertEquals("empty", StaffField.player("target").check(""));
        assertNull(StaffField.text("reason", true).check(""));
        assertNull(StaffField.text("reason", false).check("оскорбления  в чате"));
        assertEquals("text", StaffField.text("reason", false).check("цвет \u00A7cкрасный"));
        assertNull(StaffField.number("minutes", 1, 30).check("30"));
        assertEquals("range", StaffField.number("minutes", 1, 30).check("31"));
        assertEquals("range", StaffField.number("minutes", 1, 30).check("abc"));
        assertNull(StaffField.duration("duration").check("7d"));
        assertNull(StaffField.duration("duration").check("perm"));
        assertEquals("duration", StaffField.duration("duration").check("forever"));
        assertNull(StaffField.choice("kind", List.of("coins", "xp")).check("xp"));
        assertEquals("option", StaffField.choice("kind", List.of("coins", "xp")).check("gold"));
        assertNull(StaffField.template("template").check(""));
        assertNull(StaffField.catalog("item", false).check("title_level_5"));
        assertEquals("id", StaffField.catalog("item", false).check("Title Bad"));
    }

    @Test
    void flagIsOptionalAndSkippableInCommand() {
        StaffField f = StaffField.flag("force");
        assertNull(f.check(""));
        assertNull(f.check("yes"));
        assertEquals("option", f.check("maybe"));
        assertTrue(f.skips("Нужен"));
        assertFalse(f.skips("yes"));
        assertTrue(StaffField.on("yes"));
        assertFalse(StaffField.on("no"));
        assertFalse(StaffField.on(null));
        // обязательный выбор не пропускается: ошибка поля, а не тихий сдвиг
        assertFalse(StaffField.choice("kind", List.of("xp")).skips("gold"));
    }

    @Test
    void onlyTextIsGreedy() {
        assertTrue(StaffField.text("reason", true).greedy());
        assertFalse(StaffField.player("target").greedy());
        assertEquals(
                "pwp_core.staff.opt.kind.xp",
                StaffField.choice("kind", List.of("xp")).optionKey("xp"));
    }
}
