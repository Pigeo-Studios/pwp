package com.pwp.api.lobby;

import java.util.List;

/**
 * Команда запуска матч-сервера лобби ({@code ServerManager}): Windows — {@code cmd start} с окном консоли и
 * {@code /D <папка матча>}, Linux (VPS) — {@code bash run.sh}.
 *
 * <p>Скрипт на Windows — явным относительным путём {@code .\run.bat}: при {@code NoDefaultCurrentDirectoryInExePath}
 * в окружении {@code cmd} не ищет голое {@code run.bat} в текущей папке, и матч «падал» за 0,3 с с exit 0
 * (финальная проверка 30.11). Явный путь эта переменная не трогает; абсолютный путь с пробелами ломал бы кавычки
 * {@code cmd /c}, поэтому — относительный от {@code /D}.
 */
public final class MatchLaunch {
    /** Скрипт Forge-сервера на Windows — явным путём от рабочей папки. */
    public static final String WINDOWS_SCRIPT = ".\\run.bat";

    private MatchLaunch() {}

    /** Windows: {@code cmd /c start "<title>" /D <dir> /WAIT cmd /c .\run.bat nogui}. */
    public static List<String> windows(String title, String dir) {
        return List.of("cmd.exe", "/c", "start", title, "/D", dir, "/WAIT", "cmd", "/c", WINDOWS_SCRIPT, "nogui");
    }

    /** Linux: {@code bash run.sh nogui} (рабочая папка — папка матча). */
    public static List<String> linux() {
        return List.of("bash", "run.sh", "nogui");
    }
}
