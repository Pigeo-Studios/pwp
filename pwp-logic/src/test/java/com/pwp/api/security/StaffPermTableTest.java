package com.pwp.api.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class StaffPermTableTest {
    private final StaffPermTable def = StaffPermTable.defaults();

    @Test
    void idsAreUniqueAndResolvable() {
        Set<String> seen = new HashSet<>();
        for (StaffPerm p : StaffPerm.values()) {
            assertTrue(seen.add(p.id), "повтор id " + p.id);
            assertEquals(p, StaffPerm.byId(p.id));
            assertTrue(p.id.matches("[a-z.]+"), p.id);
        }
        assertNull(StaffPerm.byId("nope"));
    }

    @Test
    void rolesByDefault() {
        // помощник: обращения, короткий мут, предупреждение, карточка — но не кик и не долгий мут
        assertTrue(def.allows(AccessLevel.HELPER, StaffPerm.TICKETS_REPLY));
        assertTrue(def.allows(AccessLevel.HELPER, StaffPerm.CHAT_MUTE_SHORT));
        assertTrue(def.allows(AccessLevel.HELPER, StaffPerm.PLAYER_WARN));
        assertTrue(def.allows(AccessLevel.HELPER, StaffPerm.PLAYER_CARD));
        assertFalse(def.allows(AccessLevel.HELPER, StaffPerm.PUNISH_KICK));
        assertFalse(def.allows(AccessLevel.HELPER, StaffPerm.CHAT_MUTE));
        // модератор: кик, бан на срок, наблюдение; не навсегда и не экономика
        assertTrue(def.allows(AccessLevel.MODERATOR, StaffPerm.PUNISH_KICK));
        assertTrue(def.allows(AccessLevel.MODERATOR, StaffPerm.PUNISH_BAN_TEMP));
        assertTrue(def.allows(AccessLevel.MODERATOR, StaffPerm.OBSERVE));
        assertFalse(def.allows(AccessLevel.MODERATOR, StaffPerm.PUNISH_BAN_PERM));
        assertFalse(def.allows(AccessLevel.MODERATOR, StaffPerm.GRANT_COSMETIC));
        // админ: матч, экономика; не роли
        assertTrue(def.allows(AccessLevel.ADMIN, StaffPerm.MATCH_CONTROL));
        assertTrue(def.allows(AccessLevel.ADMIN, StaffPerm.GRANT_CURRENCY));
        assertFalse(def.allows(AccessLevel.ADMIN, StaffPerm.STAFF_ROLES));
        assertTrue(def.allows(AccessLevel.OWNER, StaffPerm.STAFF_ROLES));
        // игрок — ничего
        assertTrue(def.granted(AccessLevel.PLAYER).isEmpty());
    }

    @Test
    void seniorHasEverythingOfJunior() {
        AccessLevel[] all = AccessLevel.values();
        for (int i = 1; i < all.length; i++) {
            assertTrue(def.granted(all[i]).containsAll(def.granted(all[i - 1])), all[i].name());
        }
    }

    @Test
    void overridesApplyAndRejectGarbage() {
        StaffPermTable t = StaffPermTable.of(Map.of(
                "punish.kick", "HELPER",
                "staff.roles", "ADMIN", // закрытое — не опускается
                "chat.mute", "PLAYER", // до игрока — нельзя
                "nope", "HELPER",
                "observe", "GOD")); // мусор роли → PLAYER → отклонено
        assertTrue(t.allows(AccessLevel.HELPER, StaffPerm.PUNISH_KICK));
        assertTrue(t.isOverridden(StaffPerm.PUNISH_KICK));
        assertFalse(t.allows(AccessLevel.ADMIN, StaffPerm.STAFF_ROLES));
        assertEquals(AccessLevel.MODERATOR, t.minRole(StaffPerm.CHAT_MUTE));
        assertEquals(AccessLevel.MODERATOR, t.minRole(StaffPerm.OBSERVE));
        assertEquals(1, t.overrides().size());
        // можно и поднять закрытое? — оно уже у владельца; поднять обычное — да
        assertEquals(
                AccessLevel.OWNER, StaffPermTable.of(Map.of("news", "OWNER")).minRole(StaffPerm.NEWS));
    }

    @Test
    void durationsPickPermission() {
        assertEquals(StaffPerm.CHAT_MUTE_SHORT, StaffPerm.forMute(30));
        assertEquals(StaffPerm.CHAT_MUTE, StaffPerm.forMute(31));
        assertEquals(StaffPerm.CHAT_MUTE, StaffPerm.forMute(0));
        assertEquals(StaffPerm.PUNISH_BAN_TEMP, StaffPerm.forBan(StaffPerm.durationMinutes("7d")));
        assertEquals(StaffPerm.PUNISH_BAN_PERM, StaffPerm.forBan(StaffPerm.durationMinutes("8d")));
        assertEquals(StaffPerm.PUNISH_BAN_PERM, StaffPerm.forBan(StaffPerm.durationMinutes("perm")));
        assertEquals(StaffPerm.PUNISH_BAN_PERM, StaffPerm.forBan(StaffPerm.durationMinutes("x1d")));
        assertEquals(90, StaffPerm.durationMinutes("90m"));
        assertEquals(120, StaffPerm.durationMinutes("2h"));
    }
}
