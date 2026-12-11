package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.*;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Журнал персонала: одна строка на событие, разбор обратно без потерь. */
class StaffLogLineTest {

    @Test
    void formatOneLine() {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("team", "BLUE");
        f.put("player", "Nick");
        f.put("icon", "tank");
        f.put("x", "120");
        String line = StaffLogLine.format(0L, StaffLogLine.MARK_ADD, f);
        assertEquals("1970-01-01T00:00:00Z\tmark_add\tteam=BLUE\tplayer=Nick\ticon=tank\tx=120", line);
        assertFalse(line.contains("\n"));
    }

    @Test
    void roundTripWithNastyValues() {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("player", "a\tb\nc\\d=e");
        f.put("bad key!", "v");
        String line = StaffLogLine.format(1_700_000_000_000L, StaffLogLine.DEPLOY, f);
        assertEquals(1, line.lines().count());
        Map<String, String> back = StaffLogLine.parse(line);
        assertEquals("deploy", back.get("event"));
        assertEquals("a\tb\nc\\d=e", back.get("player"));
        assertEquals("v", back.get("badkey"));
        assertEquals("2023-11-14T22:13:20Z", back.get("time"));
    }

    @Test
    void junkParsesEmpty() {
        assertTrue(StaffLogLine.parse(null).isEmpty());
        assertTrue(StaffLogLine.parse("garbage").isEmpty());
        assertEquals("x", StaffLogLine.parse("t\tx\tnoequals").get("event"));
    }
}
