package com.pwp.api.moderation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.moderation.PunishTemplates.Kind;
import com.pwp.api.moderation.PunishTemplates.Past;
import com.pwp.api.security.StaffPerm;
import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;

class PunishTemplatesTest {
    private static final long DAY = 24L * 3600_000L;
    private static final long NOW = 1_000L * DAY;

    @Test
    void ladderGrowsWithRepeats() {
        assertEquals(
                Kind.WARN, PunishTemplates.suggest("insult", List.of(), NOW).kind());
        List<Past> two = List.of(
                new Past("insult", "WARN", NOW - DAY, NOW + 80 * DAY), new Past("insult", "MUTE", NOW - 2 * DAY, 0));
        PunishTemplates.Step s = PunishTemplates.suggest("insult", two, NOW);
        assertEquals(Kind.MUTE, s.kind());
        assertEquals(24 * 60, s.minutes());
        // после последней ступени — последняя
        List<Past> many = java.util.Collections.nCopies(9, new Past("insult", "MUTE", NOW - DAY, 0));
        assertEquals(Kind.BAN, PunishTemplates.suggest("insult", many, NOW).kind());
    }

    @Test
    void expiredWarnsOldRecordsAndOtherCategoriesDoNotCount() {
        List<Past> h = List.of(
                new Past("insult", "WARN", NOW - 95 * DAY, 0), // вне окна
                new Past("insult", "WARN", NOW - 10 * DAY, NOW - DAY), // предупреждение истекло
                new Past("spam", "MUTE", NOW - DAY, 0), // другая категория
                new Past("insult", "UNMUTE", NOW - DAY, 0)); // снятие
        assertEquals(0, PunishTemplates.priorCount("insult", h, NOW));
    }

    @Test
    void stepsMapToPermissions() {
        assertEquals(StaffPerm.CHAT_MUTE_SHORT, new PunishTemplates.Step(Kind.MUTE, 30).perm());
        assertEquals(StaffPerm.CHAT_MUTE, new PunishTemplates.Step(Kind.MUTE, 1440).perm());
        assertEquals(StaffPerm.PUNISH_BAN_TEMP, new PunishTemplates.Step(Kind.BAN, 3 * 1440).perm());
        assertEquals(StaffPerm.PUNISH_BAN_PERM, new PunishTemplates.Step(Kind.BAN, 0).perm());
        assertEquals("3d", new PunishTemplates.Step(Kind.BAN, 3 * 1440).banDuration());
        assertEquals("perm", new PunishTemplates.Step(Kind.BAN, 0).banDuration());
        assertEquals("2h", new PunishTemplates.Step(Kind.BAN, 120).banDuration());
    }

    @Test
    void templatesWellFormed() {
        var ids = new HashSet<String>();
        for (PunishTemplates.Template t : PunishTemplates.ALL) {
            assertTrue(ids.add(t.id()));
            assertTrue(t.id().matches("[a-z_]+"));
            assertNotNull(PunishTemplates.next(t, 0));
        }
        assertNull(PunishTemplates.suggest("nope", List.of(), NOW));
        // читы — сразу бан навсегда, помощнику недоступно
        assertEquals(
                StaffPerm.PUNISH_BAN_PERM,
                PunishTemplates.suggest("cheat", List.of(), NOW).perm());
    }
}
