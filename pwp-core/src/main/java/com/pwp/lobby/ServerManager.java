package com.pwp.lobby;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.pwp.api.config.MatchConfig;
import com.pwp.api.lobby.MatchHandoff;
import com.pwp.api.lobby.MatchNumbers;
import com.pwp.api.time.GameClock;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ServerManager {
    /** {@code -Dforge.readTimeout} матч-серверов: сколько сервер ждёт клиента при входе (ваниль/Forge — 30 с). */
    private static final int READ_TIMEOUT_SEC = 120;

    private static final Logger log = LoggerFactory.getLogger(ServerManager.class);

    // Шаблон и порты матчей — из config/pwp-server.json (matchServers.template/basePort; раньше зашиты здесь)
    /** Загрузка Forge матча — от запуска процесса (не от постановки в очередь: копия шаблона и уборка не в счёт). */
    private static final long SERVER_START_TIMEOUT_MS = 300_000;
    /** Подготовка папки (очередь, уборка прошлого матча, копия шаблона и мира) до запуска процесса. */
    private static final long SERVER_PREPARE_TIMEOUT_MS = 900_000;

    private static final Map<Integer, ServerInstance> servers = new ConcurrentHashMap<>();
    /** Номер занят, пока жив процесс матча: наименьший свободный держит порты в открытом диапазоне. */
    private static final MatchNumbers numbers = new MatchNumbers();

    private static final ExecutorService backgroundExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "match-server-worker");
        t.setDaemon(true);
        return t;
    });

    /**
     * Уборка снятых матчей (архив крэшей, удаление папки ~1,5 ГБ) — свой поток: копия следующего матча не ждёт её.
     * Номер снятого матча освобождается только в конце уборки, поэтому папку с тем же номером никто не копирует,
     * пока её удаляют.
     */
    private static final ExecutorService cleanupExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "match-server-cleanup");
        t.setDaemon(true);
        return t;
    });

    /**
     * Снятие дерева процессов матча (ждёт до ~12 с) — не на главном потоке лобби и не в очереди копирования:
     * зависший матч иначе подвешивал лобби на каждый тик.
     */
    private static final ExecutorService reaper = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "match-server-reaper");
        t.setDaemon(true);
        return t;
    });

    private static class ServerInstance {
        final int serverId;
        final int port;
        final Path directory;
        final long createdAt;
        volatile Process process;
        /** Когда запущен процесс (0 — ещё готовится папка). */
        volatile long launchedAt;
        /** Снятие дерева уже поручено {@link #reaper}: не повторять каждый тик. */
        volatile boolean killRequested;
        /** Процессы дерева матча, пережившие {@link #killTree}: пока живы, номер не освобождается. */
        final Queue<ProcessHandle> survivors = new ConcurrentLinkedQueue<>();

        volatile boolean booted;
        volatile boolean failed;
        volatile String error;
        volatile String phase; // "template","map","config","booting", or null when done
        volatile long phaseStartedAt;
        volatile long logDoneAt; // when "Done" was found in log file (0 = not yet)
        /** Снят ({@link #stopServer}) — фоновая подготовка не должна запускать процесс. */
        volatile boolean stopped;
        /** Подготовка папки: уборка (свой поток) ждёт её конца — иначе удаляла бы папку посреди копии. */
        volatile Future<?> prepTask;
        /** Папка готова (шаблон, мир, сброс файлов канала): до этого настройки лобби ждут в {@link #pendingSettings}. */
        boolean prepared; // под synchronized(this)

        MatchHandoff.Settings pendingSettings; // под synchronized(this)

        ServerInstance(int serverId, int port, Path directory) {
            this.serverId = serverId;
            this.port = port;
            this.directory = directory;
            this.createdAt = GameClock.realMillis();
        }
    }

    public static class StartResult {
        public int serverId;
        public int port;
        public String error;
    }

    public static StartResult startMatchServer(String mapName, int maxPlayers, String mapWorldPath) {
        return startMatchServer(mapName, maxPlayers, mapWorldPath, null, false);
    }

    /**
     * Копия шаблона + мира и запуск процесса (в фоне). {@code awaitSettings} — предпрогрев (этап 5): пишется
     * {@link MatchHandoff#AWAIT_FLAG}, матч-сервер не начинает фазу ожидания до файла настроек лобби.
     */
    public static StartResult startMatchServer(
            String mapName,
            int maxPlayers,
            String mapWorldPath,
            Consumer<Path> configCustomizer,
            boolean awaitSettings) {
        StartResult result = new StartResult();

        Path templatePath = Paths.get(com.pwp.api.ServerRole.settings().matchTemplate())
                .toAbsolutePath()
                .normalize();
        if (!Files.exists(templatePath)) {
            result.error = "Template not found: " + templatePath;
            return result;
        }

        int serverId = numbers.acquire();
        int port = MatchNumbers.gamePort(com.pwp.api.ServerRole.settings().basePort(), serverId);
        String dirName = MatchNumbers.folder(serverId);
        Path serverDir = Paths.get(dirName).toAbsolutePath();

        result.serverId = serverId;
        result.port = port;

        // Register placeholder immediately so tick() doesn't clean it up
        ServerInstance instance = new ServerInstance(serverId, port, serverDir);
        servers.put(serverId, instance);

        instance.prepTask = backgroundExecutor.submit(() -> {
            try {
                // Зомби прошлого запуска мог остаться висеть на порту (окно "PWP Match N") —
                // освобождаем порт до старта, иначе сервер упадёт с "port in use"
                killPort(port);

                if (Files.exists(serverDir)) deleteDirectory(serverDir);

                instance.phase = "template";
                instance.phaseStartedAt = GameClock.realMillis();
                log.info("Copying template to {}...", dirName);
                robocopy(templatePath, serverDir);

                if (mapWorldPath != null && !mapWorldPath.isEmpty()) {
                    Path mapWorldDir = Paths.get(mapWorldPath);
                    if (Files.isDirectory(mapWorldDir)) {
                        instance.phase = "map";
                        instance.phaseStartedAt = GameClock.realMillis();
                        log.info("Copying map world '{}'...", mapName);
                        Path matchWorldDir = serverDir.resolve(mapName);
                        Files.createDirectories(matchWorldDir);
                        robocopy(mapWorldDir, matchWorldDir);
                    }
                }

                instance.phase = "config";
                instance.phaseStartedAt = GameClock.realMillis();

                dropOversizedWorldIcon(serverDir.resolve(mapName));

                // файлы канала лобби↔матч из шаблона/прошлого запуска не должны «дожить» до этого матча
                Files.deleteIfExists(serverDir.resolve(MatchHandoff.SETTINGS_FILE));
                Files.deleteIfExists(serverDir.resolve(MatchHandoff.STATUS_FILE));
                Files.deleteIfExists(serverDir.resolve(MatchHandoff.AWAIT_FLAG));
                Files.deleteIfExists(serverDir.resolve(MatchHandoff.PARTIES_FILE));
                Files.deleteIfExists(serverDir.resolve(MatchHandoff.ONLINE_FILE));
                Files.deleteIfExists(serverDir.resolve(MatchHandoff.ROSTER_FILE));
                // папка с этим номером уже служила матчу: если удалилась не вся, старые «Done» в логе и сигнал
                // остановки не должны достаться новому
                Files.deleteIfExists(serverDir.resolve("stop.signal"));
                Files.deleteIfExists(serverDir.resolve("logs/latest.log"));
                if (awaitSettings) Files.writeString(serverDir.resolve(MatchHandoff.AWAIT_FLAG), "prewarm");
                // настройки, пришедшие во время копирования (голосование кончилось раньше), — только теперь:
                // записанные раньше стирались строкой выше, и предпрогретый матч падал по apply_timeout
                MatchHandoff.Settings pending;
                synchronized (instance) {
                    instance.prepared = true;
                    pending = instance.pendingSettings;
                    instance.pendingSettings = null;
                }
                if (pending != null && !writeSettingsFile(serverDir, serverId, pending)) {
                    throw new IOException("cannot write lobby settings");
                }

                // Apply custom config overrides (factions, mode, etc.)
                if (configCustomizer != null) {
                    try {
                        configCustomizer.accept(serverDir);
                    } catch (Exception e) {
                        log.error("Config customization failed for match {}: {}", serverId, e.getMessage());
                    }
                }

                // Read match_config.json for server and SBW settings
                Path matchConfigPath = serverDir.resolve("match_config.json");
                MatchConfig matchConfig = null;
                if (Files.exists(matchConfigPath)) {
                    try {
                        // Единый POJO match_config.json (pwp-api). Отсутствующая секция = null, как раньше:
                        // тогда view-distance и superbwarfare-server.toml не пишутся (дефолты сервера/мода)
                        var raw = new Gson().fromJson(Files.readString(matchConfigPath), JsonObject.class);
                        matchConfig = new Gson().fromJson(raw, MatchConfig.class);
                        if (!raw.has("server")) matchConfig.server = null;
                        if (!raw.has("superbwarfare")) matchConfig.superbwarfare = null;
                    } catch (Exception e) {
                        log.warn("Failed to parse match_config.json: {}", e.getMessage());
                    }
                }

                String voidGen =
                        "{\"layers\":[{\"block\":\"minecraft:air\",\"height\":1}],\"biomes\":\"minecraft:the_void\",\"structures\":{\"structures\":{}}}";
                StringBuilder props = new StringBuilder();
                props.append("server-port=").append(port).append("\n");
                props.append("level-name=").append(mapName).append("\n");
                // резервные слоты (этап 10b): сверх публичного лимита — для модераторов и выше;
                // сколько из них публичных, решают очередь лобби и ReservedSlots матч-сервера
                props.append("max-players=")
                        .append(maxPlayers
                                + com.pwp.api.ServerRole.settings().community().reservedSlots())
                        .append("\n");
                props.append("online-mode=true\n");
                // RCON матчам не нужен (останавливает их лобби через stop.signal); порт по умолчанию 25575 лежит
                // внутри открытого диапазона портов матчей
                props.append("enable-rcon=false\n");
                props.append("level-type=minecraft:superflat\n");
                props.append("generator-settings=").append(voidGen).append("\n");
                props.append("generate-structures=false\n");
                props.append("spawn-animals=false\n");
                props.append("spawn-monsters=false\n");
                props.append("spawn-npcs=false\n");
                props.append("difficulty=peaceful\n");
                props.append("gamemode=adventure\n");
                props.append("allow-flight=true\n");
                // мир матча — одноразовая копия карты: синхронная запись регионов (fsync на каждый чанк)
                // ему не нужна, а автосохранение с ней подвешивает тик
                props.append("sync-chunk-writes=false\n");
                if (matchConfig != null && matchConfig.server != null) {
                    props.append("view-distance=")
                            .append(matchConfig.server.viewDistance)
                            .append("\n");
                    props.append("simulation-distance=")
                            .append(matchConfig.server.simulationDistance)
                            .append("\n");
                    props.append("entity-broadcast-range-percentage=")
                            .append(matchConfig.server.entityBroadcastRange)
                            .append("\n");
                }
                Files.writeString(serverDir.resolve("server.properties"), props.toString());

                // Generate superbwarfare-server.toml from match_config.json
                if (matchConfig != null && matchConfig.superbwarfare != null) {
                    writeSBWServerConfig(serverDir, mapName, matchConfig.superbwarfare);
                }

                // Unique voice chat port for each match server (avoid collision with main server)
                Path vcConfig = serverDir.resolve("config/voicechat/voicechat-server.properties");
                if (Files.exists(vcConfig)) {
                    String vcContent = Files.readString(vcConfig);
                    vcContent = vcContent.replaceAll("(?m)^port=\\d+", "port=" + MatchNumbers.voicePort(serverId));
                    // Группы SVC в матче — голос мимо отряда и команды (в т. ч. с противником): в матче только
                    // близость и рации PWP, как в Squad. Пати в лобби работает своим каналом, не группами.
                    vcContent = vcContent.replaceAll("(?m)^enable_groups=\\w+", "enable_groups=false");
                    Files.writeString(vcConfig, vcContent);
                }

                instance.phase = "booting";
                instance.phaseStartedAt = GameClock.realMillis();
                String title = "PWP Match " + serverId;
                String dir = serverDir.toAbsolutePath().toString();
                File sDir = serverDir.toFile();

                ProcessBuilder pb;
                boolean headless = com.pwp.api.lobby.MatchLaunch.headless(
                        System.getenv(com.pwp.api.lobby.MatchLaunch.HEADLESS_ENV));
                if (WINDOWS && headless) {
                    // лобби подняла панель PWP: без окна консоли, вывод — в logs/console.log (панель его показывает)
                    pb = new ProcessBuilder(com.pwp.api.lobby.MatchLaunch.windowsHeadless());
                    Files.createDirectories(serverDir.resolve("logs"));
                    pb.redirectErrorStream(true);
                    pb.redirectOutput(ProcessBuilder.Redirect.appendTo(
                            serverDir.resolve("logs/console.log").toFile()));
                } else if (WINDOWS) {
                    // .\run.bat — явным путём: при NoDefaultCurrentDirectoryInExePath голое run.bat не находится
                    pb = new ProcessBuilder(com.pwp.api.lobby.MatchLaunch.windows(title, dir));
                } else {
                    // Linux (VPS): run.sh Forge-установщика; консоль — в logs/console.log, лог игры пишет сам сервер
                    pb = new ProcessBuilder(com.pwp.api.lobby.MatchLaunch.linux());
                    Files.createDirectories(serverDir.resolve("logs"));
                    pb.redirectErrorStream(true);
                    pb.redirectOutput(ProcessBuilder.Redirect.appendTo(
                            serverDir.resolve("logs/console.log").toFile()));
                }
                pb.directory(sDir);
                pb.environment().put("JAVA_HOME", System.getProperty("java.home"));
                // таймаут входа на матч: Forge-рукопожатие с полной сборкой дольше ванильных 30 с (клиент — миксин)
                String jdkOpts = pb.environment().getOrDefault("JDK_JAVA_OPTIONS", "");
                if (!jdkOpts.contains("forge.readTimeout")) {
                    pb.environment()
                            .put("JDK_JAVA_OPTIONS", (jdkOpts + " -Dforge.readTimeout=" + READ_TIMEOUT_SEC).trim());
                }
                // запас китов/техники фракций — общая папка лобби: папка матча удаляется после матча вместе с ним
                pb.environment().putIfAbsent(com.pwp.api.lobby.MatchLaunch.FACTION_CACHE_ENV, factionCacheDir());

                if (instance.stopped) {
                    log.info("Match server {} cancelled before launch", serverId);
                    deleteDirectory(serverDir);
                    return;
                }
                instance.process = pb.start();
                instance.launchedAt = GameClock.realMillis();
                if (instance.stopped) {
                    // снят ровно во время запуска: stopServer процесса ещё не видел. Номер уже мог освободиться —
                    // новый матч с ним ждёт в этой же очереди и начнётся после снятия процесса
                    killTree(instance.process);
                    return;
                }
                log.info("Match server {} started on port {} (map: {})", serverId, port, mapName);
            } catch (Exception e) {
                log.error("Failed to start match server {}: {}", serverId, e.getMessage());
                instance.failed = true;
                instance.error = e.getMessage();
                instance.phase = null;
                try {
                    if (Files.exists(serverDir)) deleteDirectory(serverDir);
                } catch (IOException ignored) {
                    log.warn("ServerManager.startMatchServer: исключение", ignored);
                }
            }
        });

        return result;
    }

    /** Called from main tick — updates booted status, cleans dead servers, broadcasts progress */
    public static void tick() {
        long now = GameClock.realMillis();
        for (ServerInstance si : servers.values()) {
            boolean timedOut = !si.booted
                    && (si.launchedAt > 0
                            ? now - si.launchedAt > SERVER_START_TIMEOUT_MS
                            : now - si.createdAt > SERVER_PREPARE_TIMEOUT_MS);
            if (si.failed || timedOut) {
                if (!si.failed) {
                    log.warn(
                            "Server {} timed out ({}): {}ms",
                            si.serverId,
                            si.launchedAt > 0 ? "boot" : "prepare",
                            si.launchedAt > 0 ? now - si.launchedAt : now - si.createdAt);
                    si.failed = true;
                    si.error = "start timeout";
                }
                if (si.process != null && si.process.isAlive() && !si.killRequested) {
                    si.killRequested = true;
                    Process proc = si.process;
                    reaper.submit(() -> si.survivors.addAll(killTree(proc)));
                }
                continue;
            }
            if (si.process == null) continue; // still starting (copying template/map)
            if (!si.process.isAlive() && !si.failed) {
                int exitCode = -1;
                try {
                    exitCode = si.process.exitValue();
                } catch (Exception ignored) {
                    log.warn("ServerManager.tick: исключение", ignored);
                }
                // exit 0 после загрузки — штатная остановка (stop, конец матча), не падение: без хвоста лога
                if (exitCode == 0 && si.booted) {
                    log.info("Server {} stopped normally (exitCode=0)", si.serverId);
                    si.failed = true;
                    si.error = "stopped";
                    continue;
                }
                log.warn("Server {} process died prematurely (exitCode={})", si.serverId, exitCode);
                // Хвост лога матча для разбора — в очереди уборки, не на главном потоке (раньше latest.log читался
                // целиком прямо в тике). Очередь одна с удалением папки (cleanUp), поэтому лог читается до удаления.
                Path logFile = si.directory.resolve("logs/latest.log");
                int serverId = si.serverId;
                cleanupExecutor.submit(() -> logTail(serverId, logFile));
                si.failed = true;
                si.error = "process died (exit=" + exitCode + ")";
            }
        }

        // Загрузка: строка "Done" в logs/latest.log (раз в секунду — раньше файл читался целиком КАЖДЫЙ тик,
        // а порт проверялся блокирующим connect на главном потоке со стектрейсом в лог на каждый тик)
        if (now - lastBootCheckMs < 1000) return;
        lastBootCheckMs = now;
        for (ServerInstance si : servers.values()) {
            if (!"booting".equals(si.phase) || si.booted || si.failed) continue;
            Path logFile = si.directory.resolve("logs/latest.log");
            if (si.logDoneAt == 0 && Files.exists(logFile)) {
                try (BufferedReader br =
                        Files.newBufferedReader(logFile, java.nio.charset.StandardCharsets.ISO_8859_1)) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (line.contains("Done") && line.contains("For help")) {
                            si.logDoneAt = now;
                            log.info("Server {} detected 'Done' in log", si.serverId);
                            break;
                        }
                    }
                } catch (IOException e) {
                    com.pwp.api.util.LogOnce.warn(log, "match-log-" + si.serverId, "Cannot read " + logFile, e);
                }
            }
            if (si.logDoneAt != 0 && now - si.logDoneAt >= 2000) {
                si.booted = true;
                si.phase = null;
                log.info("Server {} fully booted", si.serverId);
            }
        }
    }

    private static long lastBootCheckMs;

    /** Стадия подготовки процесса: template/map/config/booting; null — загружен или нет такого. */
    public static String getStage(int serverId) {
        ServerInstance si = servers.get(serverId);
        return si != null ? si.phase : null;
    }

    /** Текст ошибки процесса (таймаут/падение) или null. */
    public static String getError(int serverId) {
        ServerInstance si = servers.get(serverId);
        return si != null ? si.error : null;
    }

    /** Отчёт матч-сервера ({@link MatchHandoff#STATUS_FILE}); null — ещё нет/читается в момент записи. */
    public static MatchHandoff.Status readStatus(int serverId) {
        ServerInstance si = servers.get(serverId);
        // пока шаблон копируется, в папке может лежать статус ПРОШЛОГО матча (лобби убили, папка осталась):
        // читать только после запуска процесса и только файл, записанный после создания этого матча
        if (si == null || si.process == null) return null;
        Path f = si.directory.resolve(MatchHandoff.STATUS_FILE);
        if (!Files.isRegularFile(f)) return null;
        try {
            if (Files.getLastModifiedTime(f).toMillis() < si.createdAt) return null;
            return MatchHandoff.Status.fromJson(
                    com.google.gson.JsonParser.parseString(Files.readString(f)).getAsJsonObject());
        } catch (IOException | RuntimeException e) {
            return null; // файл переписывается атомарно, но на Windows move может совпасть с чтением
        }
    }

    /** Записать настройки лобби в папку матча (атомарно). false — не удалось. */
    public static boolean writeSettings(int serverId, MatchHandoff.Settings settings) {
        ServerInstance si = servers.get(serverId);
        if (si == null) return false;
        synchronized (si) {
            // папка ещё копируется: файл стёрла бы подготовка — запишет она сама, когда закончит
            if (!si.prepared) {
                si.pendingSettings = settings;
                return true;
            }
        }
        return writeSettingsFile(si.directory, serverId, settings);
    }

    private static boolean writeSettingsFile(Path dir, int serverId, MatchHandoff.Settings settings) {
        try {
            Path tmp = dir.resolve(MatchHandoff.SETTINGS_FILE + ".tmp");
            Files.writeString(tmp, settings.toJson().toString());
            Files.move(tmp, dir.resolve(MatchHandoff.SETTINGS_FILE), StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            log.error("Cannot write lobby settings for match {}", serverId, e);
            return false;
        }
    }

    /** Записать файл в папку матча атомарно (tmp → move). false — нет папки или ошибка. */
    public static boolean writeHandoffFile(int serverId, String name, String content) {
        Path dir = getServerDirectory(serverId);
        if (dir == null || !Files.isDirectory(dir)) return false;
        try {
            Path tmp = dir.resolve(name + ".tmp");
            Files.writeString(tmp, content);
            Files.move(tmp, dir.resolve(name), StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            log.warn("Cannot write {} for match {}", name, serverId, e);
            return false;
        }
    }

    /**
     * Убить процесс со всем деревом. Матч запущен через {@code cmd} → {@code run.bat} → {@code java} (Linux —
     * {@code bash} → {@code java}): голый {@code destroy()} гасил только обёртку, а java матча жила дальше —
     * держала порт, папку и гигабайты памяти, и следующие матчи не стартовали (robocopy failed: 9).
     *
     * @return процессы дерева, которые всё ещё живы (обычно пусто)
     */
    static List<ProcessHandle> killTree(Process process) {
        // потомков собрать ДО убийства обёртки: без родителя их по дереву уже не найти
        List<ProcessHandle> tree = new ArrayList<>(process.descendants().toList());
        tree.add(process.toHandle());
        for (ProcessHandle h : tree) h.destroy();
        long deadline = GameClock.realMillis() + 10_000;
        for (ProcessHandle h : tree) {
            long left = deadline - GameClock.realMillis();
            if (left <= 0) break;
            try {
                h.onExit().get(left, TimeUnit.MILLISECONDS);
            } catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException e) {
                log.warn("Process {} did not exit in time", h.pid());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        List<ProcessHandle> forced =
                tree.stream().filter(ProcessHandle::isAlive).toList();
        forced.forEach(ProcessHandle::destroyForcibly);
        for (ProcessHandle h : forced) {
            try {
                h.onExit().get(2, TimeUnit.SECONDS); // принудительное снятие тоже не мгновенно
            } catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException e) {
                log.warn("Process {} survived forced kill", h.pid());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return forced.stream().filter(ProcessHandle::isAlive).toList();
    }

    public static void stopServer(int serverId) {
        ServerInstance si = servers.remove(serverId);
        if (si == null) return;
        si.stopped = true;
        Process proc = si.process;
        if (proc == null || !proc.isAlive()) {
            // папка матча — копия шаблона и мира (сотни мегабайт): удаление на главном потоке подвешивало лобби
            // на ~6 с в конце каждого матча. Уборка — свой поток, копия следующего матча её не ждёт
            cleanupExecutor.submit(() -> cleanUp(si));
            return;
        }
        // снятие дерева ждёт до ~12 с — в фоне; уборка папки встаёт в очередь, когда процессы сняты
        si.killRequested = true;
        reaper.submit(() -> {
            try {
                si.survivors.addAll(killTree(proc));
            } finally {
                cleanupExecutor.submit(() -> cleanUp(si));
            }
        });
    }

    /** Байт с конца latest.log, которых хватает на {@link #TAIL_LINES} строк (с запасом на стектрейсы). */
    private static final int TAIL_BYTES = 64 * 1024;

    private static final int TAIL_LINES = 30;

    /** Последние строки лога упавшего матча — в лог лобби (MATCH_LOG). Читает только хвост файла. */
    private static void logTail(int serverId, Path logFile) {
        if (!Files.exists(logFile)) {
            log.warn("MATCH_LOG[{}]: logs/latest.log not found", serverId);
            return;
        }
        try (RandomAccessFile raf = new RandomAccessFile(logFile.toFile(), "r")) {
            long len = raf.length();
            long from = Math.max(0, len - TAIL_BYTES);
            byte[] buf = new byte[(int) (len - from)];
            raf.seek(from);
            raf.readFully(buf);
            // кодировка — как у прежнего FileReader (по умолчанию платформы)
            String[] lines = new String(buf, java.nio.charset.Charset.defaultCharset()).split("\\r?\\n", -1);
            // начали не с начала файла — первая строка обрезана; хвостовой перевод строки даёт пустой элемент
            int first = from > 0 ? 1 : 0;
            int end = lines.length;
            if (end > first && lines[end - 1].isEmpty()) end--;
            for (int i = Math.max(first, end - TAIL_LINES); i < end; i++) {
                log.warn("MATCH_LOG[{}]: {}", serverId, lines[i]);
            }
        } catch (IOException e) {
            log.warn("MATCH_LOG[{}]: не прочитан {}", serverId, logFile, e);
        }
    }

    private static void cleanUp(ServerInstance si) {
        Future<?> prep = si.prepTask;
        if (prep != null) {
            try {
                prep.get(15, TimeUnit.MINUTES);
            } catch (ExecutionException | CancellationException e) {
                log.debug("Match {} preparation ended with error before cleanup", si.serverId, e);
            } catch (TimeoutException e) {
                log.warn("Match {}: preparation still running after 15 min, cleaning up anyway", si.serverId);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        try {
            archiveCrashReports(si);
            deleteDirectory(si.directory);
            log.info("Cleaned up {}", si.directory.getFileName());
        } catch (IOException | RuntimeException e) {
            log.warn("Cannot clean up {}", si.directory, e);
        }
        releaseNumber(si);
    }

    /**
     * Номер (папка и порты) снова свободен — только когда от матча не осталось процессов. Папку к этому моменту уже
     * удалили (или не смогли — тогда подготовка нового матча с этим номером откажет, а не смешает старое с новым).
     */
    private static void releaseNumber(ServerInstance si) {
        List<ProcessHandle> alive =
                si.survivors.stream().filter(ProcessHandle::isAlive).toList();
        if (alive.isEmpty()) {
            numbers.release(si.serverId);
            return;
        }
        log.warn("Match {}: {} process(es) still alive, number stays busy until they exit", si.serverId, alive.size());
        CompletableFuture.allOf(alive.stream().map(ProcessHandle::onExit).toArray(CompletableFuture[]::new))
                .thenRun(() -> numbers.release(si.serverId));
    }

    /**
     * Краш-отчёты матча переживают очистку его папки: {@code crash-reports/match_NN-<время>/} лобби (отчёты +
     * latest.log/debug.log). Раньше отчёт watchdog удалялся вместе с match_NN, и причину зависания было не найти.
     */
    private static void archiveCrashReports(ServerInstance si) {
        Path reports = si.directory.resolve("crash-reports");
        if (!Files.isDirectory(reports)) return;
        try (var list = Files.list(reports)) {
            List<Path> files =
                    list.filter(p -> p.toFile().lastModified() >= si.createdAt).toList();
            if (files.isEmpty()) return;
            String stamp = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date(GameClock.realMillis()));
            Path dest = Paths.get(
                    "crash-reports",
                    MatchNumbers.archiveName(
                            si.directory.getFileName().toString(),
                            stamp,
                            n -> Files.exists(Paths.get("crash-reports", n))));
            Files.createDirectories(dest);
            for (Path f : files) {
                Files.copy(f, dest.resolve(f.getFileName()), StandardCopyOption.REPLACE_EXISTING);
                logCrashSummary(si.serverId, f);
            }
            for (String name : new String[] {"latest.log", "debug.log"}) {
                Path log = si.directory.resolve("logs").resolve(name);
                if (Files.isRegularFile(log)) Files.copy(log, dest.resolve(name), StandardCopyOption.REPLACE_EXISTING);
            }
            log.warn("Match {} crash reports saved to {}", si.serverId, dest.toAbsolutePath());
        } catch (IOException | UncheckedIOException e) {
            log.warn("Cannot archive crash reports of match {}", si.serverId, e);
        }
    }

    /** Описание и стек главного потока из краш-отчёта — сразу в лог лобби (до 40 строк). */
    private static void logCrashSummary(int serverId, Path report) {
        try {
            List<String> lines = Files.readAllLines(report, java.nio.charset.StandardCharsets.ISO_8859_1);
            int printed = 0;
            boolean inStack = false;
            for (String line : lines) {
                if (line.startsWith("Description:")) log.warn("CRASH[{}]: {}", serverId, line);
                if (line.startsWith("Thread: Server thread") || line.startsWith("java.") && printed == 0)
                    inStack = true;
                if (inStack) {
                    log.warn("CRASH[{}]: {}", serverId, line);
                    if (++printed >= 40 || line.isBlank()) inStack = false;
                    if (printed >= 40) break;
                }
            }
        } catch (IOException e) {
            log.warn("Cannot read crash report {}", report, e);
        }
    }

    public static ServerInstance getServer(int serverId) {
        return servers.get(serverId);
    }

    public static boolean isAlive(int serverId) {
        ServerInstance si = servers.get(serverId);
        if (si == null || si.failed) return false;
        if (si.process != null && !si.process.isAlive()) return false;
        return true;
    }

    /**
     * Процесс матча загрузился и сам вышел с кодом 0 (опустел и остановился, {@code stop}) — не падение: лобби
     * пишет «матч завершён», а не «ошибка сервера».
     */
    public static boolean stoppedNormally(int serverId) {
        ServerInstance si = servers.get(serverId);
        if (si == null || !si.booted) return false;
        if ("stopped".equals(si.error)) return true;
        Process p = si.process;
        if (p == null || p.isAlive()) return false;
        try {
            return p.exitValue() == 0;
        } catch (IllegalThreadStateException e) {
            log.warn("ServerManager.stoppedNormally: процесс {} ещё жив", serverId, e);
            return false;
        }
    }

    public static boolean isBooted(int serverId) {
        ServerInstance si = servers.get(serverId);
        return si != null && si.booted;
    }

    public static int getPort(int serverId) {
        ServerInstance si = servers.get(serverId);
        return si != null ? si.port : -1;
    }

    public static Path getServerDirectory(int serverId) {
        ServerInstance si = servers.get(serverId);
        return si != null ? si.directory : null;
    }

    // --- private helpers ---

    /**
     * Абсолютная папка запаса данных фракций для матчей — {@code config/pwp-cache} лобби: переживает матчи (их папки
     * удаляются) и общая для всех; создаёт её матч при первой записи.
     */
    private static String factionCacheDir() {
        return net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR
                .get()
                .resolve("pwp-cache")
                .toAbsolutePath()
                .normalize()
                .toString();
    }

    private static void writeSBWServerConfig(Path serverDir, String levelName, MatchConfig.Superbwarfare cfg)
            throws IOException {
        Path scDir = serverDir.resolve(levelName).resolve("serverconfig");
        Files.createDirectories(scDir);
        String toml = "[vehicle]\n\tvehicle_info_display_distance = " + cfg.vehicleInfoDisplayDistance
                + "\n\tvehicle_chunk_loading = " + cfg.vehicleChunkLoading
                + "\n\n[projectile]\n\tprojectile_chunk_loading = " + cfg.projectileChunkLoading + "\n";
        Files.writeString(scDir.resolve("superbwarfare-server.toml"), toml);
        log.info("Generated superbwarfare-server.toml for {}", levelName);
    }

    /** Windows — robocopy/cmd; иначе (Linux VPS) — run.sh, копирование средствами Java, fuser. */
    static final boolean WINDOWS =
            System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows");

    /** Каталоги шаблона, которые в матч не копируются: бэкапы jar от {@code pwp-server.ps1} (сотни МБ на матч). */
    static boolean skipOnCopy(String dirName) {
        return dirName.startsWith("mods_backup_");
    }

    /**
     * Убить процесс, слушающий порт (зомби матч-сервер от прошлого запуска). Сам лобби не трогает: на стенде без
     * {@code configure.sh} RCON лобби (25575) совпадает с портом матча №10, и {@code fuser -k}/{@code taskkill}
     * убивали лобби.
     */
    private static void killPort(int port) {
        long self = ProcessHandle.current().pid();
        for (long pid : listeningPids(port)) {
            if (pid == self || pid <= 0) {
                if (pid == self) log.warn("Port {} is held by the lobby itself — not killing", port);
                continue;
            }
            ProcessHandle.of(pid).ifPresent(h -> {
                log.info(
                        "Port {}: killing leftover process {} ({})",
                        port,
                        pid,
                        h.info().command().orElse("?"));
                h.destroyForcibly();
            });
        }
    }

    /** PID процессов, слушающих TCP-порт: Windows — {@code netstat -ano}, Linux — {@code fuser}. */
    static List<Long> listeningPids(int port) {
        ProcessBuilder pb = WINDOWS
                ? new ProcessBuilder("netstat", "-ano", "-p", "TCP")
                : new ProcessBuilder("sh", "-c", "fuser -n tcp " + port + " 2>/dev/null || true");
        pb.redirectErrorStream(true);
        List<Long> out = new ArrayList<>();
        Process p = null;
        try {
            p = pb.start();
            String text;
            try (var in = p.getInputStream()) {
                text = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
            if (!p.waitFor(30, TimeUnit.SECONDS)) p.destroyForcibly();
            out.addAll(WINDOWS ? netstatPids(text, port) : fuserPids(text));
        } catch (IOException e) {
            log.warn("Cannot list processes on port {}: {}", port, e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (p != null) p.destroyForcibly();
        }
        return out;
    }

    /** Строки {@code TCP  0.0.0.0:25566  0.0.0.0:0  LISTENING  1234} — PID слушающих ровно этот порт. */
    static List<Long> netstatPids(String text, int port) {
        List<Long> out = new ArrayList<>();
        for (String line : text.split("\\R")) {
            String[] f = line.trim().split("\\s+");
            if (f.length < 5 || !"LISTENING".equalsIgnoreCase(f[3])) continue;
            if (!f[1].endsWith(":" + port)) continue;
            try {
                long pid = Long.parseLong(f[4]);
                if (!out.contains(pid)) out.add(pid);
            } catch (NumberFormatException e) {
                log.debug("netstat: unexpected PID '{}'", f[4]);
            }
        }
        return out;
    }

    /** Вывод {@code fuser -n tcp 25566}: PID через пробел (имя порта fuser пишет в stderr, его тут нет). */
    static List<Long> fuserPids(String text) {
        List<Long> out = new ArrayList<>();
        for (String tok : text.trim().split("[^0-9]+")) {
            if (tok.isEmpty()) continue;
            try {
                out.add(Long.parseLong(tok));
            } catch (NumberFormatException e) {
                log.debug("fuser: unexpected token '{}'", tok);
            }
        }
        return out;
    }

    private static void robocopy(Path source, Path target) throws IOException {
        Files.createDirectories(target);
        if (!WINDOWS) {
            copyTree(source, target);
            return;
        }
        String src = source.toAbsolutePath() + "\\";
        String dst = target.toAbsolutePath() + "\\";
        ProcessBuilder pb = new ProcessBuilder(
                "cmd.exe",
                "/c",
                "robocopy",
                src,
                dst,
                "/E",
                "/XD",
                "mods_backup_*",
                "/MT:2",
                "/NFL",
                "/NDL",
                "/NJH",
                "/NJS",
                "/R:0",
                "/W:0");
        // вывод (с /NFL /NDL — почти пустой) — в никуда: чтение до EOF раньше waitFor вешало единственный поток
        // подготовки на зависшем robocopy, и таймаут 5 мин не срабатывал
        pb.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD);
        Process p = pb.start();
        try {
            if (!p.waitFor(5, TimeUnit.MINUTES)) {
                p.destroyForcibly();
                throw new IOException("robocopy timed out");
            }
            if (p.exitValue() > 7) throw new IOException("robocopy failed: " + p.exitValue());
        } catch (InterruptedException e) {
            p.destroyForcibly();
            throw new IOException("robocopy interrupted", e);
        }
    }

    /**
     * Удалить папку целиком. Windows держит файлы чужими хэндлами (антивирус, только что умерший java) — три попытки с
     * паузой; осталось хоть что-то — исключение: иначе новый матч с этим номером копировался поверх мира и
     * {@code playerdata} прошлого.
     */
    private static void deleteDirectory(Path dir) throws IOException {
        for (int attempt = 1; attempt <= 3 && Files.exists(dir); attempt++) {
            try (var walk = Files.walk(dir)) {
                walk.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
            } catch (IOException | java.io.UncheckedIOException e) {
                log.debug("Delete pass {} of {}: {}", attempt, dir, e.getMessage());
            }
            if (!Files.exists(dir)) return;
            try {
                Thread.sleep(500L * attempt);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (Files.exists(dir)) throw new IOException("Cannot fully delete " + dir + " (files are held)");
    }

    /**
     * Иконка мира карты (icon.png) — снимок редактора 2532×2016: ванильный сервер принимает только 64×64 и пишет в лог
     * «Couldn't load server icon» со стеком. Такую иконку из копии мира матча убираем (в списке серверов — без иконки).
     */
    static void dropOversizedWorldIcon(Path worldDir) {
        Path icon = worldDir.resolve("icon.png");
        if (!Files.isRegularFile(icon)) return;
        try (var in = Files.newInputStream(icon)) {
            byte[] h = in.readNBytes(24);
            int w = h.length < 24 ? -1 : java.nio.ByteBuffer.wrap(h, 16, 8).getInt();
            int ht = h.length < 24 ? -1 : java.nio.ByteBuffer.wrap(h, 20, 4).getInt();
            if (w == 64 && ht == 64) return;
        } catch (java.io.IOException e) {
            log.warn("Иконка мира {} не читается: {}", icon, e.getMessage());
        }
        try {
            Files.deleteIfExists(icon);
        } catch (java.io.IOException e) {
            log.warn("Иконку мира {} не удалось убрать: {}", icon, e.getMessage());
        }
    }

    /** Копия дерева без robocopy (Linux): существующие файлы перезаписываются, бэкапы шаблона пропускаются. */
    static void copyTree(Path source, Path target) throws IOException {
        Files.walkFileTree(source, new java.nio.file.SimpleFileVisitor<>() {
            @Override
            public java.nio.file.FileVisitResult preVisitDirectory(
                    Path d, java.nio.file.attribute.BasicFileAttributes a) throws IOException {
                if (!d.equals(source) && skipOnCopy(d.getFileName().toString()))
                    return java.nio.file.FileVisitResult.SKIP_SUBTREE;
                Files.createDirectories(target.resolve(source.relativize(d).toString()));
                return java.nio.file.FileVisitResult.CONTINUE;
            }

            @Override
            public java.nio.file.FileVisitResult visitFile(Path f, java.nio.file.attribute.BasicFileAttributes a)
                    throws IOException {
                Files.copy(
                        f,
                        target.resolve(source.relativize(f).toString()),
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.COPY_ATTRIBUTES);
                return java.nio.file.FileVisitResult.CONTINUE;
            }
        });
    }
}
