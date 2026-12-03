package com.pwp.core.anticheat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class AnticheatPolicyTest {

    /** Клиент не назначает себе серьёзность выше потолка — кик решает только правило из БД. */
    @Test
    void clientSeverityIsCapped() {
        assertEquals(AnticheatPolicy.MAX_CLIENT_SEVERITY, AnticheatPolicy.effectiveSeverity(null, 1000));
        assertEquals(0, AnticheatPolicy.effectiveSeverity(null, -5));
        assertEquals(5, AnticheatPolicy.effectiveSeverity(null, 5));
        // правило БД побеждает заявку клиента в обе стороны
        assertEquals(120, AnticheatPolicy.effectiveSeverity(120, 1));
        assertEquals(3, AnticheatPolicy.effectiveSeverity(3, 9));
    }

    /** По умолчанию (порог 100) без правила кика нет никогда. */
    @Test
    void noKickWithoutRuleAtDefaultThreshold() {
        int sev = AnticheatPolicy.effectiveSeverity(null, Integer.MAX_VALUE);
        assertFalse(AnticheatPolicy.shouldKick(sev, 100));
        assertTrue(AnticheatPolicy.shouldKick(AnticheatPolicy.effectiveSeverity(100, 0), 100));
    }

    @Test
    void shotIdsMatchAgentFormat() {
        String a = AnticheatPolicy.newShotId();
        String b = AnticheatPolicy.newShotId();
        assertTrue(AnticheatPolicy.validShotId(a), a);
        assertNotEquals(a, b);
        assertTrue(a.matches("[A-Za-z0-9-]{1,40}"));
        assertFalse(AnticheatPolicy.validShotId(null));
        assertFalse(AnticheatPolicy.validShotId(""));
        assertFalse(AnticheatPolicy.validShotId("../x"));
        assertFalse(AnticheatPolicy.validShotId("a\"b"));
        assertFalse(AnticheatPolicy.validShotId("x".repeat(41)));
    }

    @Test
    void ruleRequesterFitsColumn() {
        assertEquals("rule:cheat.dll", AnticheatPolicy.ruleRequester("cheat.dll"));
        assertTrue(AnticheatPolicy.ruleRequester("x".repeat(500)).length() <= 64);
        assertEquals("rule:", AnticheatPolicy.ruleRequester(null));
    }

    @Test
    void donateTiers() {
        assertNull(AnticheatPolicy.donateTierForDb("NONE"));
        assertNull(AnticheatPolicy.donateTierForDb(null));
        assertEquals("GOLD", AnticheatPolicy.donateTierForDb(" gold "));
        assertThrows(IllegalArgumentException.class, () -> AnticheatPolicy.donateTierForDb("DIAMOND"));
    }

    @Test
    void emptyFilterHidesOnlyHeartbeats() {
        var f = AnticheatPolicy.detectionFilter(null, " ", null, "", null, null, true);
        assertEquals(" WHERE d.type <> 'agent-alive'", f.where());
        assertTrue(f.params().isEmpty());
        assertEquals("", AnticheatPolicy.detectionFilter(null, null, null, null, null, null, false).where());
    }

    @Test
    void filterParamsInOrder() {
        var f = AnticheatPolicy.detectionFilter("inject", "Pig_%", 8, "agent", "open", 24, true);
        assertEquals(" WHERE d.type <> 'agent-alive' AND d.type = ? AND (d.player_uuid = ? OR p.nickname LIKE ? ESCAPE '!')"
                + " AND d.severity >= ? AND d.source = ? AND d.verdict IS NULL"
                + " AND d.created_at > DATE_SUB(CURRENT_TIMESTAMP, INTERVAL ? HOUR)", f.where());
        assertEquals(List.of("inject", "Pig_%", "%Pig!_!%%", 8, "agent", 24), f.params());
        // плейсхолдеров столько же, сколько параметров
        assertEquals(f.params().size(), f.where().chars().filter(c -> c == '?').count());
    }

    @Test
    void verdictFilter() {
        var fp = AnticheatPolicy.detectionFilter(null, null, null, null, "false-positive", null, false);
        assertEquals(" WHERE d.verdict = ?", fp.where());
        assertEquals(List.of("false-positive"), fp.params());
        // неизвестный вердикт — без условия (а не SQL-инъекция)
        assertEquals("", AnticheatPolicy.detectionFilter(null, null, null, null, "x' OR 1=1", null, false).where());
    }
}
