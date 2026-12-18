package com.pwp.api.admin;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

/** «Что персонал уже сделал с игроком на этом сервере» — фильтр журнала по цели. */
class AuditTrailAboutTest {

    @Test
    void picksOkEntriesWhoseFirstWordIsTheTarget() {
        AuditTrail t = new AuditTrail(10);
        t.add(1, "Mod", "MODERATOR", "staff.warn", "Griefer_1 template=teamkill reason=тк", AuditTrail.Result.OK, "");
        t.add(2, "Mod", "MODERATOR", "mod.teleport", "griefer_1", AuditTrail.Result.OK, "");
        t.add(3, "Helper", "HELPER", "staff.kick", "Griefer_1", AuditTrail.Result.DENIED, "punish.kick");
        t.add(4, "Mod", "MODERATOR", "staff.warn", "Griefer_10 reason=x", AuditTrail.Result.OK, "");
        t.add(5, "Mod", "MODERATOR", "staff.note", "Kate reason=Griefer_1 врёт", AuditTrail.Result.OK, "");
        List<AuditTrail.Entry> r = AuditTrail.about(t.recent(10), "Griefer_1", 5);
        assertEquals(2, r.size());
        // новые первыми, как у recent
        assertEquals("mod.teleport", r.get(0).action());
        assertEquals("staff.warn", r.get(1).action());
    }

    @Test
    void respectsLimitAndEmptyInput() {
        AuditTrail t = new AuditTrail(10);
        for (int i = 0; i < 5; i++) t.add(i, "Mod", "MODERATOR", "staff.warn", "Bob", AuditTrail.Result.OK, "");
        assertEquals(3, AuditTrail.about(t.recent(10), "bob", 3).size());
        assertTrue(AuditTrail.about(t.recent(10), "", 3).isEmpty());
        assertTrue(AuditTrail.about(null, "Bob", 3).isEmpty());
        assertTrue(AuditTrail.about(t.recent(10), "Bob", 0).isEmpty());
    }
}
