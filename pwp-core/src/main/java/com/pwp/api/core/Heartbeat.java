package com.pwp.api.core;

import com.google.gson.JsonObject;

/**
 * Тело heartbeat'а сервера для core-service. Поля матча необязательны:
 * лобби без активного матча шлёт только server/online.
 */
public final class Heartbeat {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(Heartbeat.class);
    private final String server;
    private final int online;
    private int port;
    private JsonObject match;
    private JsonObject prep;
    private JsonObject perf;
    private JsonObject seeding;
    private com.google.gson.JsonArray players;
    private com.google.gson.JsonArray playerNames;

    public Heartbeat(String server, int online) {
        this.server = server;
        this.online = online;
    }

    /**
     * Производительность сервера для дашборда core ({@code /admin/dashboard}): средний MSPT
     * ({@code MinecraftServer.getAverageTickTime()}), TPS из него, heap JVM, CPU процесса (% всей машины) и аптайм
     * JVM. По ним core строит «Состояние серверов» сайта ({@code /api/v1/public/health}).
     */
    public Heartbeat perf(double avgTickMs) {
        JsonObject p = new JsonObject();
        double mspt = Double.isFinite(avgTickMs) && avgTickMs > 0 ? avgTickMs : 0;
        p.addProperty("mspt", Math.round(mspt * 10.0) / 10.0);
        p.addProperty("tps", mspt <= 0 ? 0 : Math.round(Math.min(20.0, 1000.0 / mspt) * 10.0) / 10.0);
        Runtime rt = Runtime.getRuntime();
        p.addProperty("heapUsedMb", (rt.totalMemory() - rt.freeMemory()) >> 20);
        p.addProperty("heapMaxMb", rt.maxMemory() >> 20);
        double cpu = processCpu();
        if (cpu >= 0) p.addProperty("cpu", Math.round(cpu * 10.0) / 10.0);
        p.addProperty(
                "uptimeSec",
                java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime() / 1000);
        this.perf = p;
        return this;
    }

    /** Последний замер CPU процесса (фоновый поток раз в 5 с); -1 — ещё нет или JVM не отдаёт. */
    private static volatile double lastCpu = -1;

    private static volatile boolean cpuSamplerStarted;

    /**
     * CPU процесса для heartbeat — из кэша. Сам замер ({@code getProcessCpuLoad}) на Windows занимает десятки мс:
     * на главном потоке матча раз в 10 с давал просадку тика ~38 мс (замер spark, аудит 12.2026).
     */
    static double processCpu() {
        if (!cpuSamplerStarted) startCpuSampler();
        return lastCpu;
    }

    private static synchronized void startCpuSampler() {
        if (cpuSamplerStarted) return;
        cpuSamplerStarted = true;
        Thread t = new Thread(
                () -> {
                    while (true) {
                        lastCpu = sampleProcessCpu();
                        try {
                            Thread.sleep(5_000);
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                },
                "pwp-heartbeat-cpu");
        t.setDaemon(true);
        t.start();
    }

    /** CPU процесса, % всей машины; -1 — JVM не отдаёт (модуль jdk.management недоступен). */
    static double sampleProcessCpu() {
        try {
            if (java.lang.management.ManagementFactory.getOperatingSystemMXBean()
                    instanceof com.sun.management.OperatingSystemMXBean os) {
                double v = os.getProcessCpuLoad();
                return v >= 0 ? v * 100.0 : -1;
            }
        } catch (RuntimeException | LinkageError e) {
            com.pwp.api.util.LogOnce.warn(LOG, "heartbeat.cpu", "CPU процесса недоступен", e);
        }
        return -1;
    }

    /** Порт матч-сервера — лобби сверяет по нему матч. */
    public Heartbeat port(int port) {
        this.port = port;
        return this;
    }

    public Heartbeat match(
            String mapName,
            String mode,
            String blueFaction,
            String redFaction,
            int blueScore,
            int redScore,
            String phase,
            int maxPlayers,
            long matchStartedAt,
            int matchPlayers) {
        JsonObject m = new JsonObject();
        m.addProperty("mapName", mapName);
        m.addProperty("mode", nz(mode));
        m.addProperty("blueFaction", nz(blueFaction));
        m.addProperty("redFaction", nz(redFaction));
        m.addProperty("blueScore", blueScore);
        m.addProperty("redScore", redScore);
        m.addProperty("phase", nz(phase));
        m.addProperty("maxPlayers", maxPlayers);
        m.addProperty("matchStartedAt", matchStartedAt);
        m.addProperty("matchPlayers", matchPlayers);
        this.match = mapName != null ? m : null;
        return this;
    }

    /**
     * Слой боя ({@code docs/LAYERS_PLAN.md}): id, время суток и погода — для сайта и лаунчера («ночной бой»). Только
     * после {@link #match}: без матча слоя нет. Пустой id — не слать.
     */
    public Heartbeat layer(String id, String time, String weather) {
        if (match == null || id == null || id.isEmpty()) return this;
        match.addProperty("layer", id);
        match.addProperty("layerTime", nz(time));
        match.addProperty("layerWeather", nz(weather));
        return this;
    }

    /**
     * Подготовка матч-сервера (этап 5): стадия {@code MatchHandoff.Stage}, применены ли настройки лобби,
     * пререндер карты. Дублирует файл {@code match_status.json} для core-service/внешних панелей.
     */
    public Heartbeat prep(String stage, boolean settingsApplied, int prerenderDone, int prerenderTotal) {
        JsonObject p = new JsonObject();
        p.addProperty("prepStage", nz(stage));
        p.addProperty("prepSettingsApplied", settingsApplied);
        p.addProperty("prepDone", prerenderDone);
        p.addProperty("prepTotal", prerenderTotal);
        this.prep = p;
        return this;
    }

    /**
     * Пороги сбора игроков лобби (этап 9): {@code minPlayers} автостарта голосования, {@code seedingBelow}
     * сидинга, {@code warmupBelow} разминки. Их читает {@code GET /api/v1/public/seeding} core — «до боя не хватает
     * N» на сайте и призыв бота. Шлёт только лобби.
     */
    public Heartbeat seeding(int minPlayers, int seedingBelow, int warmupBelow) {
        JsonObject p = new JsonObject();
        p.addProperty("minPlayers", minPlayers);
        p.addProperty("seedingBelow", seedingBelow);
        p.addProperty("warmupBelow", warmupBelow);
        this.seeding = p;
        return this;
    }

    /**
     * Кто на сервере (uuid и ники, без болванчиков) — для «где друг» и тостов «друг в сети» в core
     * ({@code Presence}, docs/SOCIAL_PLAN.md §6.2).
     */
    public Heartbeat players(java.util.List<String> uuids, java.util.List<String> names) {
        com.google.gson.JsonArray u = new com.google.gson.JsonArray();
        com.google.gson.JsonArray n = new com.google.gson.JsonArray();
        for (int i = 0; i < uuids.size() && i < 500; i++) {
            u.add(uuids.get(i));
            n.add(i < names.size() ? names.get(i) : "");
        }
        this.players = u;
        this.playerNames = n;
        return this;
    }

    /** Онлайн живых людей сервера (болванчики — не люди). */
    public Heartbeat players(net.minecraft.server.MinecraftServer server) {
        java.util.List<String> u = new java.util.ArrayList<>();
        java.util.List<String> n = new java.util.ArrayList<>();
        for (net.minecraft.server.level.ServerPlayer p :
                java.util.List.copyOf(server.getPlayerList().getPlayers())) {
            if (com.pwp.api.bot.Bots.isBot(p)) continue;
            u.add(p.getStringUUID());
            n.add(p.getGameProfile().getName());
        }
        return players(u, n);
    }

    JsonObject toJson() {
        JsonObject body = CoreApi.map("server", server, "online", online);
        if (port > 0) body.addProperty("port", port);
        // Формат core-service плоский: поля матча лежат на верхнем уровне тела
        if (match != null) {
            for (String key : match.keySet()) body.add(key, match.get(key));
        }
        if (prep != null) {
            for (String key : prep.keySet()) body.add(key, prep.get(key));
        }
        if (perf != null) {
            for (String key : perf.keySet()) body.add(key, perf.get(key));
        }
        if (seeding != null) {
            for (String key : seeding.keySet()) body.add(key, seeding.get(key));
        }
        if (players != null) {
            body.add("players", players);
            body.add("playerNames", playerNames);
        }
        return body;
    }

    private static String nz(String s) {
        return s != null ? s : "";
    }
}
