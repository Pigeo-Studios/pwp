package com.pigeostudios.pwp.warfare.vehicles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.match.KitLimits;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class DivisionRoleLimitTest {
    private static Division division(String extra) {
        List<String> warnings = new ArrayList<>();
        Division d = Division.fromJson(
                JsonParser.parseString("{\"divisionId\":\"light\",\"vehicles\":[]" + extra + "}")
                        .getAsJsonObject(),
                warnings);
        assertTrue(warnings.isEmpty(), warnings.toString());
        return d;
    }

    @Test
    void overridesOnlyWhatIsGiven() {
        Division d = division(",\"roleLimits\":[{\"role\":\"HAT\",\"perTeam\":1}]");
        KitLimits.Rule hat = d.rule("HAT", KitLimits.SQUAD_RULES.get("HAT"));
        assertEquals(1, hat.perTeam());
        assertEquals(1, hat.perSquad());
        assertEquals(6, hat.minSquad());
        assertEquals(KitLimits.SQUAD_RULES.get("LAT"), d.rule("LAT", KitLimits.SQUAD_RULES.get("LAT")));
    }

    @Test
    void jsonRoundTripKeepsLimitsAndKits() {
        Division d = division(",\"roleLimits\":[{\"role\":\"LAT\",\"perSquad\":2,\"minSquad\":4}],"
                + "\"kits\":[{\"kitName\":\"Rifleman\"}]");
        Division back = Division.fromJson(d.toJson(), new ArrayList<>());
        assertEquals(d, back);
        assertEquals("[{\"kitName\":\"Rifleman\"}]", back.kitsJson());
    }

    @Test
    void disabledStandardKitStaysDisabled() {
        assertEquals(0, KitLimits.ruleOf("HAT", 0, 1, 6, false).perTeam());
        assertEquals(2, KitLimits.ruleOf("HAT", -1, 1, 6, false).perTeam());
    }
}
