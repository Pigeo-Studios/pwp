package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.*;

import com.pigeostudios.pwp.warfare.match.SupportRequests.Kind;
import com.pigeostudios.pwp.warfare.match.SupportRequests.Outcome;
import org.junit.jupiter.api.Test;

/** Запросы поддержки: виды, сохранение старых миров, перерывы отряда, тосты. */
class SupportRequestsTest {
    @Test
    void repeatWaitFromSubmission() {
        assertEquals(0, SupportRequests.repeatWaitSeconds(0)); // прежнего запроса нет
        assertEquals(30, SupportRequests.repeatWaitSeconds(SupportRequests.LIFE_TICKS));
        assertEquals(20, SupportRequests.repeatWaitSeconds(SupportRequests.LIFE_TICKS - 200));
        assertEquals(0, SupportRequests.repeatWaitSeconds(SupportRequests.LIFE_TICKS - SupportRequests.REPEAT_TICKS));
    }

    @Test
    void sixtySecondsToAnswer() {
        assertEquals(1200, SupportRequests.LIFE_TICKS);
    }

    @Test
    void kindsMapMenuMarkerAndAbility() {
        assertEquals(Kind.ARTILLERY, SupportRequests.ofMenu("art_request"));
        assertEquals(Kind.CAS, SupportRequests.ofMenu("cas_request"));
        assertNull(SupportRequests.ofMenu("mortar"));
        // тип метки арты — прежний (сохранения и клиенты)
        assertEquals(Kind.ARTILLERY, SupportRequests.ofMarker("Artillery Request"));
        assertEquals(Kind.UAV, SupportRequests.ofMarker("UAV Request"));
        assertNull(SupportRequests.ofMarker("Enemy"));
        assertEquals(CommanderRules.Ability.SUPPLY, Kind.SUPPLY.ability);
        assertEquals("artillery_request_marker", Kind.ARTILLERY.iconFile());
        assertEquals("supply_request_marker", Kind.SUPPLY.iconFile());
        assertEquals("cas_request_marker", Kind.CAS.iconFile());
    }

    @Test
    void oldSavesStayArtilleryAndShortened() {
        assertEquals(Kind.ARTILLERY, SupportRequests.ofSaved(""));
        assertEquals(Kind.ARTILLERY, SupportRequests.ofSaved(null));
        assertEquals(Kind.ARTILLERY, SupportRequests.ofSaved("junk"));
        assertEquals(Kind.UAV, SupportRequests.ofSaved("UAV"));
        assertEquals(SupportRequests.LIFE_TICKS, SupportRequests.savedTimer(20 * 600));
        assertEquals(100, SupportRequests.savedTimer(100));
        assertEquals(0, SupportRequests.savedTimer(-5));
    }

    @Test
    void cooldownAfterEnd() {
        long until = SupportRequests.cooldownUntil(1000);
        assertEquals(30, SupportRequests.cooldownSeconds(1000, until));
        assertEquals(1, SupportRequests.cooldownSeconds(until - 1, until));
        assertEquals(0, SupportRequests.cooldownSeconds(until, until));
        assertEquals(0, SupportRequests.cooldownSeconds(5, 0));
    }

    @Test
    void toastKeys() {
        assertEquals(
                "pwpwarfare.support.toast.accepted.artillery",
                SupportRequests.toastKey(Outcome.ACCEPTED, Kind.ARTILLERY));
        assertEquals("pwpwarfare.support.toast.expired.uav", SupportRequests.toastKey(Outcome.EXPIRED, Kind.UAV));
        assertEquals("pwpwarfare.support.kind.cas", Kind.CAS.langKey());
    }
}
