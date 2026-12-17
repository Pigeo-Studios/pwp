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

    /**
     * Windows без окна консоли: {@code cmd /c <WINDOWS_SCRIPT> nogui}. Лобби так запускает матчи, когда его подняла панель
     * PWP (переменная окружения {@link #HEADLESS_ENV} = 1): вывод матча — в {@code logs/console.log}, панель
     * показывает его у себя, а окна консолей не плодятся.
     */
    public static List<String> windowsHeadless() {
        return List.of("cmd.exe", "/c", WINDOWS_SCRIPT, "nogui");
    }

    /** Переменная окружения лобби: 1 — матчи на Windows без окон консоли ({@link #windowsHeadless()}). */
    public static final String HEADLESS_ENV = "PWP_HEADLESS_MATCHES";

    /**
     * Переменная окружения матча: абсолютная папка запаса данных фракций ({@code FactionDataLoader}), общая для всех
     * матчей лобби. Папка матча — одноразовая копия шаблона и удаляется после матча, поэтому запас в ней не дожил бы
     * до следующего; лобби ставит переменную при запуске (свою {@code config/pwp-cache}). Нет переменной (матч поднят
     * не лобби) — запас в {@code config/pwp-cache} самого сервера.
     */
    public static final String FACTION_CACHE_ENV = "PWP_FACTION_CACHE_DIR";

    /** Значение {@link #HEADLESS_ENV} включает режим без окон. */
    public static boolean headless(String envValue) {
        return "1".equals(envValue == null ? null : envValue.trim());
    }

    /** Linux: {@code bash run.sh nogui} (рабочая папка — папка матча). */
    public static List<String> linux() {
        return List.of("bash", "run.sh", "nogui");
    }
}
