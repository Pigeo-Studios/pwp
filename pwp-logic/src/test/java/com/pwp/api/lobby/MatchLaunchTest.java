package com.pwp.api.lobby;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;
import org.junit.jupiter.api.Test;

class MatchLaunchTest {
    @Test
    void windowsRunsScriptByExplicitPath() {
        List<String> cmd = MatchLaunch.windows("PWP Match 1", "C:\\srv\\match 1");
        // NoDefaultCurrentDirectoryInExePath: голое «run.bat» cmd в текущей папке не ищет
        assertFalse(cmd.contains("run.bat"));
        assertEquals(".\\run.bat", cmd.get(cmd.size() - 2));
        assertEquals("nogui", cmd.get(cmd.size() - 1));
        // папка — через /D (путь с пробелом — отдельный аргумент, кавычки ставит ProcessBuilder)
        assertEquals("C:\\srv\\match 1", cmd.get(cmd.indexOf("/D") + 1));
        assertEquals("PWP Match 1", cmd.get(3));
    }

    @Test
    void linuxUnchanged() {
        assertEquals(List.of("bash", "run.sh", "nogui"), MatchLaunch.linux());
    }
}
