package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pigeostudios.pwp.warfare.match.KitLimits.Input;
import com.pigeostudios.pwp.warfare.match.KitLimits.Rule;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Лимиты ролей по Squad ({@link KitLimits#SQUAD_RULES}) и их копия в шаблонах content/roles. */
class KitSquadRulesTest {
    private static final Path ROLES = Path.of("..", "content", "roles");

    private static String field(String toml, String key) {
        Matcher m = Pattern.compile("(?m)^" + key + "\\s*=\\s*(.+)$").matcher(toml);
        return m.find() ? m.group(1).trim() : null;
    }

    /** Отказ роли по таблице: другие игроки уже заняли {@code team}/{@code squad} мест, отряд из {@code size}. */
    private static KitLimits.Reason reason(String kit, int team, int squad, int size, boolean leader) {
        Rule r = KitLimits.ruleOf(kit, 99, 99, 0, false);
        return KitLimits.reasonOf(new Input(
                kit, r.perTeam(), r.perSquad(), r.minSquad(), "SUPPORT", r.leaderOnly(), leader, team, squad, size, 0));
    }

    @Test
    void templatesRepeatTable() throws IOException {
        if (!Files.isDirectory(ROLES)) return; // тест вне репозитория
        Set<String> seen = new HashSet<>();
        try (Stream<Path> files = Files.list(ROLES)) {
            for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".toml"))::iterator) {
                String t = Files.readString(p, StandardCharsets.UTF_8);
                String name = field(t, "kitName").replace("\"", "");
                Rule r = KitLimits.SQUAD_RULES.get(name);
                assertNotNull(r, p + ": роли «" + name + "» нет в KitLimits.SQUAD_RULES");
                String where = p.getFileName() + " (" + name + ")";
                assertEquals(r.perTeam(), Integer.parseInt(field(t, "maxPerTeam")), where + " maxPerTeam");
                assertEquals(r.perSquad(), Integer.parseInt(field(t, "maxPerSquad")), where + " maxPerSquad");
                assertEquals(r.minSquad(), Integer.parseInt(field(t, "minSquadPlayers")), where + " minSquadPlayers");
                assertEquals(r.leaderOnly(), Boolean.parseBoolean(field(t, "leaderOnly")), where + " leaderOnly");
                seen.add(name);
            }
        }
        assertEquals(KitLimits.SQUAD_RULES.keySet(), seen, "у каждой роли таблицы есть шаблон");
    }

    @Test
    void squadSizeGates() {
        // Squad: LMG/гренадёр/сапёр — от 4 бойцов, HAT/марксман/снайпер — от 6
        for (String kit : new String[] {"LMG", "Grenadier", "Sapper"}) {
            assertEquals("need_squad", reason(kit, 0, 0, 3, false).code(), kit);
            assertNull(reason(kit, 0, 0, 4, false), kit);
        }
        // LAT — от 2 (отступление от Squad ради малого онлайна: отряд из 2–3 должен уметь бить технику)
        assertEquals("need_squad", reason("LAT", 0, 0, 1, false).code());
        assertNull(reason("LAT", 0, 0, 2, false));
        assertNull(reason("LAT", 0, 0, 3, false));
        for (String kit : new String[] {"HAT", "Marksman", "Sniper"}) {
            assertEquals("need_squad", reason(kit, 0, 0, 5, false).code(), kit);
            assertNull(reason(kit, 0, 0, 6, false), kit);
        }
        assertNull(reason("Rifleman", 0, 0, 1, false));
        assertNull(reason("Medic", 0, 1, 1, false));
    }

    @Test
    void perSquadAndTeam() {
        assertEquals("squad_full", reason("Medic", 2, 2, 9, false).code()); // 2 медика на отряд
        assertEquals("squad_full", reason("HAT", 1, 1, 9, false).code());
        assertEquals("team_full", reason("HAT", 2, 0, 9, false).code()); // 2 HAT на команду
        assertEquals("team_full", reason("Sniper", 1, 0, 9, false).code()); // 1 снайпер на команду
        assertEquals("leader_only", reason("Officer", 0, 0, 9, false).code());
        assertNull(reason("Officer", 0, 0, 9, true));
    }

    @Test
    void customKitKeepsOwnFields() {
        Rule r = KitLimits.ruleOf("Breacher", 3, 2, 5, true);
        assertEquals(new Rule(3, 2, 5, true), r);
        assertTrue(KitLimits.ruleOf("HAT", 99, 99, 0, false).minSquad() == 6, "таблица сильнее полей кита");
    }
}
