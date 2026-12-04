package com.pigeostudios.pwp.warfare.match;

import static com.pigeostudios.pwp.warfare.match.CommanderOffice.Button.NONE;
import static com.pigeostudios.pwp.warfare.match.CommanderOffice.Button.RESIGN;
import static com.pigeostudios.pwp.warfare.match.CommanderOffice.Button.VOLUNTEER;
import static com.pigeostudios.pwp.warfare.match.CommanderOffice.Button.WITHDRAW;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class CommanderOfficeTest {
    @Test
    void buttonFollowsSquadFlow() {
        // командира нет, голосования нет: лидеру — «Стать командиром», бойцу — ничего
        assertEquals(VOLUNTEER, CommanderOffice.button(true, 3, -1, false, false));
        assertEquals(NONE, CommanderOffice.button(false, 3, -1, false, false));
        // выдвижение идёт: кандидату — «Снять кандидатуру», остальным — ничего
        assertEquals(WITHDRAW, CommanderOffice.button(true, 3, -1, true, true));
        assertEquals(NONE, CommanderOffice.button(true, 4, -1, true, false));
        // командир есть: его лидеру — «Сложить полномочия»
        assertEquals(RESIGN, CommanderOffice.button(true, 3, 3, false, false));
        assertEquals(NONE, CommanderOffice.button(false, 3, 3, false, false));
        assertEquals(NONE, CommanderOffice.button(true, 4, 3, false, false));
    }

    /** Значение ключа из lang-файла мода (без Gson: строка «"ключ": "значение"»). */
    private static String lang(String ns, String language, String key) throws java.io.IOException {
        java.nio.file.Path f = java.nio.file.Path.of(
                "..", "pwp-game", "src", "main", "resources", "assets", ns, "lang", language + ".json");
        String text = java.nio.file.Files.readString(f, java.nio.charset.StandardCharsets.UTF_8);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                        "\"" + java.util.regex.Pattern.quote(key) + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
                .matcher(text);
        if (!m.find()) throw new AssertionError(key + " нет в " + f);
        return m.group(1);
    }

    @Test
    void labelsFitCommanderRowInAllLanguages() throws java.io.IOException {
        for (String language : new String[] {"en_us", "ru_ru", "uk_ua"}) {
            for (String[] k : new String[][] {
                {"pwpwarfare", "gui.pwpwarfare.deploy.squad.apply_cmd"},
                {"pwp_ui_game", "pwp_ui_game.cmd.withdraw"},
                {"pwp_ui_game", "pwp_ui_game.cmd.resign"}
            }) {
                String v = lang(k[0], language, k[1]);
                org.junit.jupiter.api.Assertions.assertTrue(
                        v.length() <= CommanderOffice.MAX_BUTTON_CHARS, language + " " + k[1] + ": «" + v + "»");
            }
            String vote = lang("pwp_ui_game", language, "pwp_ui_game.deploy.commander.vote");
            int at = vote.indexOf("%s");
            org.junit.jupiter.api.Assertions.assertTrue(
                    at >= 0 && at <= CommanderOffice.MAX_VOTE_PREFIX_CHARS, language + " vote: «" + vote + "»");
        }
    }

    @Test
    void denials() {
        assertNull(CommanderOffice.resignDeny(true, 3, 3));
        assertEquals(CommanderOffice.DENY_NOT_COMMANDER, CommanderOffice.resignDeny(true, 4, 3));
        assertEquals(CommanderOffice.DENY_NOT_COMMANDER, CommanderOffice.resignDeny(false, 3, 3));
        assertEquals(CommanderOffice.DENY_NOT_COMMANDER, CommanderOffice.resignDeny(true, -1, -1));
        assertNull(CommanderOffice.withdrawDeny(true, true));
        assertEquals(CommanderOffice.DENY_NO_VOTE, CommanderOffice.withdrawDeny(false, true));
        assertEquals(CommanderOffice.DENY_NOT_CANDIDATE, CommanderOffice.withdrawDeny(true, false));
    }
}
