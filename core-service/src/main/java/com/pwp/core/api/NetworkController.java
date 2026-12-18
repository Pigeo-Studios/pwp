package com.pwp.core.api;

import com.pwp.core.CoreApplication;
import com.pwp.core.db.MatchRepository;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.PlayerProfile;
import io.javalin.Javalin;

import java.lang.management.ManagementFactory;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class NetworkController {
   private static final org.slf4j.Logger PWP_LOG = org.slf4j.LoggerFactory.getLogger(NetworkController.class);

    private static final ConcurrentHashMap<String, ServerHeartbeat> heartbeats = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Long> botHeartbeats = new ConcurrentHashMap<>();
    /**
     * Сколько помнить замолчавший сервер или бота. Ключ — имя из тела запроса, и раньше записи не удалялись никогда:
     * карта росла на каждое новое имя (переименования, временные матч-серверы, мусор в запросе). Час — как
     * {@code ServerHealth} помнит сервер в «Состоянии серверов» ({@code FORGET_MS = WINDOW_MS}): {@link #publicRole}
     * отвечает для него столько же, сколько раньше; все прочие чтения и так отсекают молчащих дольше 2 мин.
     */
    private static final long FORGET_MS = com.pwp.core.metrics.ServerHealth.WINDOW_MS;
    private static int recordOnline = 0;
    @SuppressWarnings("unused")
    private static String recordOnlineDate = "";

    public static int recordOnline() { return recordOnline; }

    public NetworkController(Javalin app) {

        app.post("/api/v1/network/heartbeat", ctx -> {
            HeartbeatReq req = ctx.bodyAsClass(HeartbeatReq.class);
            if (req.server == null) {
                ctx.json(ApiResponse.error("server name required"));
                return;
            }
            com.pwp.core.metrics.Metrics.recordServer(
                    req.server, req.online, req.mspt, req.tps, req.heapUsedMb, req.heapMaxMb);
            long nowMs = System.currentTimeMillis();
            // забыть давно замолчавшие серверы — иначе карта копит имена за весь аптайм
            heartbeats.values().removeIf(h -> nowMs - h.lastSeen > FORGET_MS);
            com.pwp.core.metrics.ServerHealth.INSTANCE.record(req.server, new com.pwp.core.metrics.ServerHealth.Sample(
                    nowMs, req.online, req.tps, req.mspt, req.heapUsedMb, req.heapMaxMb,
                    req.cpu == null ? -1 : req.cpu), req.uptimeSec);
            com.pwp.core.metrics.HostLoad.sample(nowMs);
            // «где друг» (docs/SOCIAL_PLAN.md §6.2): uuid онлайна сервера; старые серверы списка не шлют
            com.pwp.core.social.Presence.heartbeat(req.server, req.mapName, req.mode, req.players, req.playerNames, nowMs);
            heartbeats.put(req.server, new ServerHeartbeat(req.server, req.online, req.ip, req.port,
                    req.mapName, req.mode, req.blueFaction, req.redFaction,
                    req.blueScore, req.redScore, req.phase, req.maxPlayers,
                    req.matchStartedAt, req.matchPlayers,
                    req.prepStage, req.prepSettingsApplied, req.prepDone, req.prepTotal,
                    System.currentTimeMillis(), req.minPlayers, req.seedingBelow, req.warmupBelow,
                    req.layer, req.layerTime, req.layerWeather));
            int total = currentTotalOnline();
            if (total > recordOnline) {
                recordOnline = total;
                recordOnlineDate = new java.text.SimpleDateFormat("yyyy-MM-dd").format(new java.util.Date());
            }
            ctx.json(ApiResponse.ok(Map.of("total_online", total)));
        });

        app.post("/api/v1/network/bot-heartbeat", ctx -> {
            BotHeartbeatReq req = ctx.bodyAsClass(BotHeartbeatReq.class);
            if (req.name == null || req.name.isEmpty()) {
                ctx.json(ApiResponse.error("bot name required"));
                return;
            }
            long nowMs = System.currentTimeMillis();
            // забыть давно замолчавших ботов — иначе карта копит имена из запросов за весь аптайм
            botHeartbeats.values().removeIf(at -> nowMs - at > FORGET_MS);
            botHeartbeats.put(req.name, nowMs);
            ctx.json(ApiResponse.ok(Map.of("status", "ok")));
        });

        app.get("/api/v1/network/status", ctx -> {
            long uptimeMs = ManagementFactory.getRuntimeMXBean().getUptime();
            String uptime = formatUptime(uptimeMs);
            int totalOnline = currentTotalOnline();

            long now = System.currentTimeMillis();
            long heartbeatTimeout = 120_000;

            Map<String, Object> bots = new LinkedHashMap<>();
            for (Map.Entry<String, Long> e : botHeartbeats.entrySet()) {
                long age = now - e.getValue();
                if (age < heartbeatTimeout) {
                    bots.put(e.getKey(), formatUptime(age));
                }
            }

            List<Map<String, Object>> serverList = new ArrayList<>();
            for (ServerHeartbeat h : heartbeats.values()) {
                if (now - h.lastSeen < heartbeatTimeout) {
                    Map<String, Object> srv = new LinkedHashMap<>();
                    srv.put("name", h.server);
                    srv.put("online", h.online);
                    srv.put("ip", h.ip != null ? h.ip : "");
                    srv.put("port", h.port > 0 ? h.port : 0);
                    if (h.mapName != null) {
                        Map<String, Object> match = new LinkedHashMap<>();
                        match.put("active", true);
                        match.put("map", h.mapName);
                        match.put("mode", h.mode);
                        match.put("blue", h.blueFaction);
                        match.put("red", h.redFaction);
                        match.put("blueScore", h.blueScore);
                        match.put("redScore", h.redScore);
                        match.put("phase", h.phase);
                        match.put("players", h.matchPlayers);
                        match.put("maxPlayers", h.maxPlayers);
                        match.put("duration", h.matchStartedAt > 0 ? formatUptime(now - h.matchStartedAt) : "");
                        if (h.layer != null) {
                            match.put("layer", h.layer);
                            match.put("layerTime", h.layerTime);
                            match.put("layerWeather", h.layerWeather);
                        }
                        srv.put("match", match);
                    }
                    // этап 5: подготовка матч-сервера (предпрогрев) — только в памяти, без таблицы
                    if (h.prepStage != null && !h.prepStage.isEmpty()) {
                        Map<String, Object> prep = new HashMap<>();
                        prep.put("stage", h.prepStage);
                        prep.put("settingsApplied", h.prepSettingsApplied);
                        prep.put("done", h.prepDone);
                        prep.put("total", h.prepTotal);
                        srv.put("prep", prep);
                    }
                    serverList.add(srv);
                }
            }

            Map<String, Object> lastMatch = null;
            try {
                com.pwp.core.model.MatchResult last = MatchRepository.getLastMatch();
                if (last != null) {
                    lastMatch = new LinkedHashMap<>();
                    lastMatch.put("map", last.mapName);
                    lastMatch.put("mode", last.mode);
                    lastMatch.put("blueScore", last.teamBlueScore);
                    lastMatch.put("redScore", last.teamRedScore);
                    lastMatch.put("winner", last.winner);
                    lastMatch.put("duration", last.durationSeconds);
                    lastMatch.put("endedAt", last.endedAt);
                }
            } catch (SQLException ignored) { PWP_LOG.warn("NetworkController.NetworkController: исключение", ignored); }

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("servers", serverList);
            data.put("online", totalOnline);
            data.put("uptime", uptime);
            data.put("version", CoreApplication.projectVersion);
            data.put("bots", bots);
            if (lastMatch != null) data.put("lastMatch", lastMatch);
            ctx.json(ApiResponse.ok(data));
        });

        app.get("/api/v1/network/statistics", ctx -> {
            int accounts = PlayerRepository.countAccounts();
            int todayPlayers = 0;
            long playtimeHours = 0;
            long totalKills = 0;
            long totalVehiclesDestroyed = 0;
            long totalCaptures = 0;
            try {
                todayPlayers = PlayerRepository.getTodayPlayerCount();
                playtimeHours = PlayerRepository.getTotalPlaytimeHours();
                totalKills = PlayerRepository.getTotalKills();
                totalVehiclesDestroyed = PlayerRepository.getTotalVehiclesDestroyed();
                totalCaptures = PlayerRepository.getTotalCaptures();
            } catch (SQLException e) {
                ctx.json(ApiResponse.error("db error"));
                return;
            }
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("accounts", accounts);
            data.put("todayPlayers", todayPlayers);
            data.put("recordOnline", recordOnline);
            data.put("playtimeHours", playtimeHours);
            data.put("totalKills", totalKills);
            data.put("totalVehiclesDestroyed", totalVehiclesDestroyed);
            data.put("totalCaptures", totalCaptures);
            ctx.json(ApiResponse.ok(data));
        });

        app.get("/api/v1/network/top", ctx -> {
            try {
                List<PlayerProfile> list = PlayerRepository.getLeaderboard("kd", 3, 0);
                List<Map<String, Object>> top = new ArrayList<>();
                String[] medals = {"\uD83E\uDD47", "\uD83E\uDD48", "\uD83E\uDD49"};
                for (int i = 0; i < list.size(); i++) {
                    PlayerProfile pp = list.get(i);
                    Map<String, Object> entry = new LinkedHashMap<>();
                    entry.put("rank", i + 1);
                    entry.put("medal", i < medals.length ? medals[i] : "");
                    entry.put("nickname", pp.player.nickname);
                    entry.put("kdr", pp.stats.getKd());
                    entry.put("kills", pp.stats.kills);
                    entry.put("deaths", pp.stats.deaths);
                    entry.put("playtimeHours", pp.stats.playtimeSeconds / 3600);
                    entry.put("damage", (int) pp.stats.damageDealt);
                    top.add(entry);
                }
                ctx.json(ApiResponse.ok(top));
            } catch (SQLException e) {
                ctx.json(ApiResponse.error("db error"));
            }
        });

        app.get("/api/v1/network/release", ctx -> {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("version", CoreApplication.projectVersion);
            data.put("commit", CoreApplication.projectCommit);
            data.put("date", CoreApplication.projectDate);
            data.put("changelog", CoreApplication.projectChangelog);
            ctx.json(ApiResponse.ok(data));
        });

        app.get("/api/v1/admin/audit", ctx -> {
            int limit = parseInt(ctx.queryParam("limit"), 50);
            int after = parseInt(ctx.queryParam("after"), 0);
            String action = ctx.queryParam("action");
            try {
                var logs = PlayerRepository.getLogs(Math.min(limit, 100), after);
                ctx.json(ApiResponse.ok(logs));
            } catch (SQLException e) {
                ctx.json(ApiResponse.error("db error"));
            }
        });
    }

    /**
     * Для сайта (этап 10d): живые серверы без IP/портов и служебных полей — имя, онлайн, карта, режим,
     * фракции, тикеты, фаза. Лобби — первым и без данных матча, запасные серверы скрыты ({@link PublicServerView}).
     * Читает {@code PublicController}.
     */
    static List<Map<String, Object>> publicServers() {
        long now = System.currentTimeMillis();
        List<Map<String, Object>> out = new ArrayList<>();
        for (ServerHeartbeat h : heartbeats.values()) {
            if (now - h.lastSeen >= 120_000) continue;
            boolean lobby = PublicServerView.isLobby(h.seedingBelow);
            if (!lobby && PublicServerView.isReserve(h.prepStage, h.prepSettingsApplied)) continue;
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("name", h.server);
            s.put("online", h.online);
            s.put("maxPlayers", h.maxPlayers);
            if (lobby) {
                out.add(0, s);
                continue;
            }
            if (h.mapName != null && !h.mapName.isEmpty()) {
                s.put("map", h.mapName);
                s.put("mode", h.mode);
                s.put("blueFaction", h.blueFaction);
                s.put("redFaction", h.redFaction);
                s.put("blueTickets", h.blueScore);
                s.put("redTickets", h.redScore);
                s.put("phase", h.phase);
                s.put("matchStartedAt", h.matchStartedAt);
                // слой боя: время суток и погода (сайт/лаунчер — «ночной бой»); у старых матчей полей нет
                if (h.layer != null && !h.layer.isEmpty()) {
                    s.put("layerTime", h.layerTime);
                    s.put("layerWeather", h.layerWeather);
                }
            }
            out.add(s);
        }
        return out;
    }

    /**
     * Роль сервера для «Состояния серверов» сайта: {@code lobby}, {@code reserve} (прогрет, ждёт настроек лобби —
     * {@link PublicServerView#isReserve}) или {@code match}; null — heartbeat'а нет.
     */
    static String publicRole(String server) {
        ServerHeartbeat h = server == null ? null : heartbeats.get(server);
        if (h == null) return null;
        if (PublicServerView.isLobby(h.seedingBelow)) return "lobby";
        return PublicServerView.isReserve(h.prepStage, h.prepSettingsApplied) ? "reserve" : "match";
    }

    static int publicTotalOnline() {
        return currentTotalOnline();
    }

    /**
     * «До боя не хватает N» (этап 9): онлайн сети, пороги лобби из его heartbeat, идущий матч. Без uuid, IP и
     * портов. Лобби молчит дольше 2 мин — {@code available = false} (порогов не знаем). Читает
     * {@code PublicController} ({@code GET /api/v1/public/seeding}).
     */
    public static Map<String, Object> publicSeeding() {
        long now = System.currentTimeMillis();
        int lobbyOnline = 0;
        int inMatch = 0;
        ServerHeartbeat lobby = null;
        Map<String, Object> match = null;
        for (ServerHeartbeat h : heartbeats.values()) {
            if (now - h.lastSeen >= 120_000) continue;
            if (PublicServerView.isLobby(h.seedingBelow)) {
                lobby = h;
                lobbyOnline += h.online;
                continue;
            }
            inMatch += h.online;
            if (PublicServerView.isReserve(h.prepStage, h.prepSettingsApplied)) continue;
            if (match == null && h.mapName != null && !h.mapName.isEmpty()) {
                match = new LinkedHashMap<>();
                match.put("map", h.mapName);
                match.put("mode", h.mode);
                match.put("phase", h.phase);
                match.put("players", h.online);
            }
        }
        return SeedingView.build(
                lobby != null,
                lobbyOnline,
                inMatch,
                lobby == null ? 0 : nz(lobby.minPlayers),
                lobby == null ? 0 : nz(lobby.seedingBelow),
                lobby == null ? 0 : nz(lobby.warmupBelow),
                match);
    }

    private static int nz(Integer v) {
        return v == null ? 0 : v;
    }

    private static int currentTotalOnline() {
        return heartbeats.values().stream()
            .filter(h -> System.currentTimeMillis() - h.lastSeen < 120_000)
            .mapToInt(h -> h.online)
            .sum();
    }

    private static String formatUptime(long ms) {
        long seconds = ms / 1000;
        long minutes = seconds / 60;
        long hours = minutes / 60;
        long days = hours / 24;
        if (days > 0) return days + "д " + (hours % 24) + "ч";
        if (hours > 0) return (hours % 24) + "ч " + (minutes % 60) + "м";
        if (minutes > 0) return minutes + "м";
        return seconds + "с";
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s); } catch (Exception e) { return def; }
    }

    public static class HeartbeatReq {
        public String server;
        public int online;
        public String ip;
        public int port;
        public String mapName;
        public String mode;
        public String blueFaction;
        public String redFaction;
        public int blueScore;
        public int redScore;
        public String phase;
        public int maxPlayers;
        public long matchStartedAt;
        public int matchPlayers;
        public String prepStage;
        public boolean prepSettingsApplied;
        public int prepDone;
        public int prepTotal;
        // производительность сервера (с 18.11.2026; старые серверы шлют 0)
        public double mspt;
        public double tps;
        public long heapUsedMb;
        public long heapMaxMb;
        // CPU процесса сервера, % от всей машины, и аптайм его JVM (с 30.11.2026; у старых — null/0)
        public Double cpu;
        public long uptimeSec;
        // пороги сбора игроков (этап 9; шлёт только лобби, у матчей и старых серверов — null)
        public Integer minPlayers;
        public Integer seedingBelow;
        public Integer warmupBelow;
        // слой боя (с 04.12.2026; шлёт только матч, у старых — null): id, время суток, погода
        public String layer;
        public String layerTime;
        public String layerWeather;
        // онлайн поимённо — для статуса друзей (с 04.12.2026; у старых серверов — null), только люди
        public java.util.List<String> players;
        public java.util.List<String> playerNames;
    }

    public static class BotHeartbeatReq {
        public String name;
    }

    private static class ServerHeartbeat {
        final String server;
        final int online;
        final String ip;
        final int port;
        final String mapName;
        final String mode;
        final String blueFaction;
        final String redFaction;
        final int blueScore;
        final int redScore;
        final String phase;
        final int maxPlayers;
        final long matchStartedAt;
        final int matchPlayers;
        final String prepStage;
        final boolean prepSettingsApplied;
        final int prepDone;
        final int prepTotal;
        final long lastSeen;
        final Integer minPlayers;
        final Integer seedingBelow;
        final Integer warmupBelow;
        final String layer;
        final String layerTime;
        final String layerWeather;
        ServerHeartbeat(String server, int online, String ip, int port,
                        String mapName, String mode, String blueFaction, String redFaction,
                        int blueScore, int redScore, String phase, int maxPlayers,
                        long matchStartedAt, int matchPlayers,
                        String prepStage, boolean prepSettingsApplied, int prepDone, int prepTotal,
                        long lastSeen, Integer minPlayers, Integer seedingBelow, Integer warmupBelow,
                        String layer, String layerTime, String layerWeather) {
            this.layer = layer;
            this.layerTime = layerTime;
            this.layerWeather = layerWeather;
            this.minPlayers = minPlayers;
            this.seedingBelow = seedingBelow;
            this.warmupBelow = warmupBelow;
            this.server = server; this.online = online; this.ip = ip; this.port = port;
            this.mapName = mapName; this.mode = mode; this.blueFaction = blueFaction; this.redFaction = redFaction;
            this.blueScore = blueScore; this.redScore = redScore; this.phase = phase; this.maxPlayers = maxPlayers;
            this.matchStartedAt = matchStartedAt;
            this.matchPlayers = matchPlayers;
            this.prepStage = prepStage;
            this.prepSettingsApplied = prepSettingsApplied;
            this.prepDone = prepDone;
            this.prepTotal = prepTotal;
            this.lastSeen = lastSeen;
        }
    }
}
