package com.pwp.lobby.match;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.core.CoreApi;
import com.pwp.api.core.MatchPolicy;
import com.pwp.api.lobby.LobbyCycle;
import com.pwp.api.lobby.MatchHandoff;
import com.pwp.api.lobby.MatchQueueRules;
import com.pwp.api.lobby.MatchStopTiming;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.PlayerFeedback;
import com.pwp.api.util.ServerThread;
import com.pwp.coreclient.network.ConnectToServerPacket;
import com.pwp.coreclient.network.LobbyStatePacket;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreserver.TransferHosts;
import com.pwp.lobby.LobbyMod;
import com.pwp.lobby.ServerConfig;
import com.pwp.lobby.ServerManager;
import com.pwp.lobby.maps.MapConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Матчи лобби. Этап 5 — цикл подготовки ({@link LobbyCycle}): карта выбрана → сервер поднимается сразу
 * (предпрогрев, флаг {@code prewarm} в {@code config/pwp-server.json}) → голосования за режим/фракции идут
 * параллельно → настройки доставляются файлом ({@link MatchHandoff}) → матч-сервер применил их и
 * пререндерил карту → игроки перебрасываются. Без предпрогрева сервер запускается после голосований уже с
 * настройками (прежний порядок), но готовность и сбои идут тем же циклом. Сбой — один повтор, затем понятная
 * ошибка в лобби (чат + LobbyStatePacket) и авто-голосование после паузы.
 */
public class MatchAllocator {

    private static final Logger log = LoggerFactory.getLogger(MatchAllocator.class);

    private static final Map<Integer, MatchInfo> activeMatches = new ConcurrentHashMap<>();
    private static final Set<String> lobbyPlayers = ConcurrentHashMap.newKeySet();
    private static int minPlayersToStart = 2;

    public static void configure(int minPlayers) {
        minPlayersToStart = minPlayers;
    }

    public static void playerJoined(String uuid) {
        lobbyPlayers.add(uuid);
    }

    public static void playerLeft(String uuid) {
        lobbyPlayers.remove(uuid);
        QUEUES.values().forEach(q -> q.leave(uuid));
    }

    // ====== Очередь в полный матч и резервные слоты (этап 10b) ======

    /**
     * Очередь на матч (serverId → очередь). Ступени — {@link com.pwp.api.lobby.JoinQueue#rank}: персонал (резервные
     * слоты), за ним «Поддержка PWP» (только общие места, {@code docs/SUPPORT.md}), остальные.
     */
    private static final Map<Integer, com.pwp.api.lobby.JoinQueue> QUEUES = new ConcurrentHashMap<>();

    private static final long QUEUE_MAX_WAIT_MS = 15 * 60_000L;
    /** Онлайн матча старше — не знаем реальной заполненности (core молчит): пускаем без очереди. */
    private static final long ONLINE_STALE_MS = 60_000L;

    /**
     * Кого уже отправили в матч и до какого времени (мс): повторное «Войти» того же игрока не занимает второе место
     * (раньше каждый пакет делал {@code playerCount++} — один игрок «заполнял» матч до heartbeat; проверка безопасности
     * 13.12). Ключ — «serverId|uuid».
     */
    private static final Map<String, Long> SENT = new ConcurrentHashMap<>();

    private static final long SENT_TTL_MS = 30_000L;

    /** Занять место до heartbeat — один раз на игрока за {@link #SENT_TTL_MS}. */
    private static void countOnce(MatchInfo mi, ServerPlayer p) {
        long now = GameClock.realMillis();
        if (SENT.size() > 1024) SENT.values().removeIf(until -> until < now);
        Long until = SENT.get(mi.serverId + "|" + p.getStringUUID());
        if (until != null && until >= now) return;
        SENT.put(mi.serverId + "|" + p.getStringUUID(), now + SENT_TTL_MS);
        mi.playerCount++;
    }

    private static int queueTicks;

    static int reservedSlots() {
        return com.pwp.api.ServerRole.settings().community().reservedSlots();
    }

    private static boolean staff(ServerPlayer p) {
        return com.pwp.api.security.PwpPermissions.has(p, com.pwp.api.security.AccessLevel.MODERATOR);
    }

    /** Свободные общие слоты матча; Integer.MAX_VALUE — лимит неизвестен (нет maxPlayers или онлайн устарел). */
    private static int publicFree(MatchInfo mi) {
        if (mi.maxPlayers <= 0 || GameClock.realMillis() - mi.onlineUpdatedAt > ONLINE_STALE_MS) {
            return Integer.MAX_VALUE;
        }
        return Math.max(0, mi.maxPlayers - mi.playerCount);
    }

    private static int reservedFree(MatchInfo mi) {
        if (publicFree(mi) == Integer.MAX_VALUE) return Integer.MAX_VALUE;
        return Math.max(0, reservedSlots() - Math.max(0, mi.playerCount - mi.maxPlayers));
    }

    /** Подключить сразу или поставить в очередь (с сообщением о позиции). Лидер пати ведёт всю пати. */
    private static void connectOrQueue(ServerPlayer player, MatchInfo mi) {
        com.pwp.api.lobby.JoinQueue q = QUEUES.computeIfAbsent(mi.serverId, k -> new com.pwp.api.lobby.JoinQueue());
        int partyId = com.pwp.lobby.party.PartyService.partyIdFor(player);
        if (partyId >= 0) {
            String partyKey = com.pwp.lobby.party.PartyService.queueKey(partyId);
            // участник пати, которая уже ждёт: он учтён в её записи — вторая запись заняла бы лишнее место
            if (MatchQueueRules.joinCoveredByParty(
                    q.contains(partyKey),
                    com.pwp.lobby.party.PartyService.leads(player),
                    q.contains(player.getStringUUID()))) {
                PlayerFeedback.info(player, "pwp_lobby.msg.queue_party_waiting", q.position(partyKey), q.size());
                return;
            }
        }
        List<ServerPlayer> group = com.pwp.lobby.party.PartyService.groupFor(player);
        if (group.size() > 1) {
            connectGroupOrQueue(group, q, mi, com.pwp.lobby.party.PartyService.partyIdFor(player));
            return;
        }
        boolean prio = staff(player);
        int rank = com.pwp.api.lobby.JoinQueue.rank(prio, com.pwp.api.security.Supporters.active(player));
        boolean free = prio ? publicFree(mi) > 0 || reservedFree(mi) > 0 : publicFree(mi) > 0;
        // перед ним никого (или он уже первый) — пускаем
        boolean first = q.size() == 0 || q.position(player.getStringUUID()) == 1;
        if (free && first) {
            q.leave(player.getStringUUID());
            countOnce(mi, player); // до следующего heartbeat — чтобы не пустить лишних
            connectPlayerToMatch(player, mi, TransferHosts.resolveTransferHost(player));
            return;
        }
        int pos = q.join(player.getStringUUID(), rank, GameClock.realMillis());
        player.sendSystemMessage(
                Component.translatable("pwp_lobby.msg.queue_joined", pos, mi.playerCount, mi.maxPlayers)
                        .withStyle(ChatFormatting.YELLOW)
                        .append(" ")
                        .append(leaveButton()),
                false);
    }

    /** Кнопка «[Выйти из очереди]» в строке чата: клик шлёт {@code /pwp queue leave} (новый пакет не нужен). */
    private static Component leaveButton() {
        return Component.translatable("pwp_lobby.msg.queue_leave_button").withStyle(s -> s.withColor(ChatFormatting.RED)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/pwp queue leave"))
                .withHoverEvent(new HoverEvent(
                        HoverEvent.Action.SHOW_TEXT, Component.translatable("pwp_lobby.msg.queue_leave_hover"))));
    }

    /**
     * «Выйти из очереди» ({@code /pwp queue leave}, кнопка в строке очереди): своя запись — сразу; запись пати — только
     * лидер, участникам в лобби — плашка. Не в очереди — отказ с причиной.
     */
    public static void leaveQueue(ServerPlayer player) {
        String me = player.getStringUUID();
        int partyId = com.pwp.lobby.party.PartyService.partyIdFor(player);
        String partyKey = partyId >= 0 ? com.pwp.lobby.party.PartyService.queueKey(partyId) : null;
        boolean solo = false;
        boolean party = false;
        for (com.pwp.api.lobby.JoinQueue q : QUEUES.values()) {
            solo |= q.contains(me);
            if (partyKey != null) party |= q.contains(partyKey);
        }
        switch (MatchQueueRules.leave(solo, party, com.pwp.lobby.party.PartyService.leads(player))) {
            case SOLO -> {
                QUEUES.values().forEach(q -> q.leave(me));
                PlayerFeedback.info(player, "pwp_lobby.msg.queue_left");
            }
            case PARTY -> {
                QUEUES.values().forEach(q -> q.leave(partyKey));
                MinecraftServer server = player.getServer();
                String name = player.getGameProfile().getName();
                for (String member : com.pwp.lobby.party.PartyService.lobbyMembers(partyId)) {
                    if (server == null) break;
                    ServerPlayer m = server.getPlayerList().getPlayer(UUID.fromString(member));
                    if (m != null) PlayerFeedback.info(m, "pwp_lobby.msg.queue_left_party", name);
                }
            }
            case NOT_LEADER -> PlayerFeedback.deny(player, "pwp_lobby.msg.queue_not_leader");
            case NOT_QUEUED -> PlayerFeedback.deny(player, "pwp_lobby.msg.queue_not_queued");
        }
    }

    /**
     * Снести очередь матча с причиной: каждому ожидающему — плашка и строка в чат (раньше очередь снималась молча
     * или одной общей строкой). Очереди нет — ничего.
     */
    private static void dropQueue(int serverId, MatchQueueRules.Drop why, String matchName) {
        com.pwp.api.lobby.JoinQueue q = QUEUES.remove(serverId);
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (q == null || server == null) return;
        for (String id : q.ids()) tellQueued(server, id, why, matchName);
    }

    /**
     * Пати целиком ({@code docs/SOCIAL_PLAN.md} §1.4): свободно на всех и очередь пуста — идут все; иначе пати
     * встаёт одной записью и ждёт, пока освободится столько мест, сколько её участников в лобби.
     */
    private static void connectGroupOrQueue(
            List<ServerPlayer> group, com.pwp.api.lobby.JoinQueue q, MatchInfo mi, int partyId) {
        String key = com.pwp.lobby.party.PartyService.queueKey(partyId);
        int n = group.size();
        boolean first = q.size() == 0 || q.position(key) == 1;
        if (first && publicFree(mi) >= n) {
            q.leave(key);
            for (ServerPlayer p : group) {
                q.leave(p.getStringUUID());
                countOnce(mi, p);
                connectPlayerToMatch(p, mi, TransferHosts.resolveTransferHost(p));
            }
            return;
        }
        for (ServerPlayer p : group) q.leave(p.getStringUUID());
        int pos = q.join(key, false, GameClock.realMillis(), n);
        for (ServerPlayer p : group) {
            p.sendSystemMessage(
                    Component.translatable("pwp_core.party.queue_joined", pos, n, mi.playerCount, mi.maxPlayers)
                            .withStyle(ChatFormatting.YELLOW)
                            .append(" ")
                            .append(leaveButton()),
                    false);
        }
    }

    /** Позиция записи (игрок или {@code party:<id>}) в очереди любого матча; 0 — не в очереди. */
    public static int queuePositionOf(String key) {
        for (com.pwp.api.lobby.JoinQueue q : QUEUES.values()) {
            int pos = q.position(key);
            if (pos > 0) return pos;
        }
        return 0;
    }

    /** «По одному»: запись пати распадается на одиночные (места сохраняются). false — пати не в очереди. */
    public static boolean splitQueued(String groupKey, List<String> ids) {
        for (com.pwp.api.lobby.JoinQueue q : QUEUES.values()) {
            if (q.split(groupKey, ids)) return true;
        }
        return false;
    }

    /**
     * Сообщение записи очереди: ключ пати ({@code party:<id>}) — её участникам в лобби, иначе UUID игрока. Ключ пати
     * через {@code UUID.fromString} ронял тик лобби.
     */
    private static void tellQueued(MinecraftServer server, String id, MatchQueueRules.Drop why, String matchName) {
        String key = why.key();
        Object arg = matchName == null ? "" : matchName;
        int pid = com.pwp.lobby.party.PartyService.partyIdOf(id);
        List<String> who = pid >= 0 ? com.pwp.lobby.party.PartyService.lobbyMembers(pid) : List.of(id);
        for (String member : who) {
            UUID uuid;
            try {
                uuid = UUID.fromString(member);
            } catch (IllegalArgumentException ex) {
                log.warn("Очередь в матч: битый ключ {}", member, ex);
                continue;
            }
            ServerPlayer p = server.getPlayerList().getPlayer(uuid);
            if (p == null) continue;
            // плашка — чтобы заметили сразу, строка в чате — чтобы причину можно было перечитать
            PlayerFeedback.info(p, key, arg);
            p.sendSystemMessage(Component.translatable(key, arg).withStyle(ChatFormatting.YELLOW), false);
        }
    }

    /** Раз в секунду: пустить из очередей, сколько есть мест; раз в 10 с — напомнить позицию. */
    private static void tickQueues() {
        if (++queueTicks % 20 != 0) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        boolean remind = queueTicks % 200 == 0;
        for (Map.Entry<Integer, com.pwp.api.lobby.JoinQueue> e : QUEUES.entrySet()) {
            MatchInfo mi = activeMatches.get(e.getKey());
            com.pwp.api.lobby.JoinQueue q = e.getValue();
            MatchQueueRules.Drop drop = MatchQueueRules.onTick(
                    mi != null,
                    mi != null && mi.phase == MatchPhase.PLAYING,
                    mi != null && mi.phase == MatchPhase.ENDING);
            if (drop != null) {
                // матч закончился или пропал — ожидающим сказать причину, а не снести очередь молча
                dropQueue(e.getKey(), drop, mi == null ? null : mi.displayName);
                continue;
            }
            for (String gone : q.expire(GameClock.realMillis(), QUEUE_MAX_WAIT_MS)) {
                tellQueued(server, gone, MatchQueueRules.Drop.EXPIRED, mi.displayName);
            }
            // размер записи пати = её участники в лобби сейчас (кто-то ушёл/пришёл); никого — запись снимается
            for (String id : q.ids()) {
                int pid = com.pwp.lobby.party.PartyService.partyIdOf(id);
                if (pid < 0) continue;
                int n = com.pwp.lobby.party.PartyService.lobbyMembers(pid).size();
                if (n == 0) q.leave(id);
                else if (n != q.sizeOf(id)) q.join(id, false, GameClock.realMillis(), n);
            }
            int pub = Math.min(publicFree(mi), 64);
            int res = Math.min(reservedFree(mi), 64);
            for (String id : q.admit(pub, res)) {
                int pid = com.pwp.lobby.party.PartyService.partyIdOf(id);
                if (pid >= 0) {
                    for (String member : com.pwp.lobby.party.PartyService.lobbyMembers(pid)) {
                        ServerPlayer p = server.getPlayerList().getPlayer(UUID.fromString(member));
                        if (p == null) continue;
                        countOnce(mi, p);
                        p.sendSystemMessage(
                                Component.translatable("pwp_lobby.msg.queue_admitted")
                                        .withStyle(ChatFormatting.GREEN),
                                false);
                        connectPlayerToMatch(p, mi, TransferHosts.resolveTransferHost(p));
                    }
                    continue;
                }
                ServerPlayer p = server.getPlayerList().getPlayer(UUID.fromString(id));
                if (p == null) continue;
                countOnce(mi, p);
                p.sendSystemMessage(
                        Component.translatable("pwp_lobby.msg.queue_admitted").withStyle(ChatFormatting.GREEN), false);
                connectPlayerToMatch(p, mi, TransferHosts.resolveTransferHost(p));
            }
            if (remind) {
                for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                    int pos = q.position(p.getStringUUID());
                    if (pos == 0) {
                        int pid = com.pwp.lobby.party.PartyService.partyIdFor(p);
                        if (pid >= 0) pos = q.position(com.pwp.lobby.party.PartyService.queueKey(pid));
                    }
                    if (pos > 0) {
                        p.displayClientMessage(
                                Component.translatable("pwp_lobby.msg.queue_position", pos, q.size())
                                        .withStyle(ChatFormatting.YELLOW),
                                true);
                    }
                }
            }
        }
    }

    /** Матч запущен/идёт/останавливается (предпрогрев PREPARING сюда НЕ входит — голосования продолжаются). */
    public static boolean hasActiveMatch() {
        return activeMatches.values().stream()
                .filter(m -> !m.tournament) // турнирный матч не держит обычный цикл
                .anyMatch(m -> m.phase == MatchPhase.STARTING
                        || m.phase == MatchPhase.PLAYING
                        || m.phase == MatchPhase.ENDING);
    }

    public static MatchInfo getActiveMatch() {
        return activeMatches.values().stream()
                .filter(m -> !m.tournament)
                .filter(m -> m.phase == MatchPhase.STARTING || m.phase == MatchPhase.PLAYING)
                .findFirst()
                .orElse(null);
    }

    // ====== Цикл подготовки (этап 5) ======

    /** Ключи ошибок/статусов — lang core-client {@code pwp_core.lobby.prep.*}. */
    public static final String K = "pwp_core.lobby.prep.";

    private static final LobbyCycle cycle = new LobbyCycle(LobbyCycle.Config.DEFAULT);
    /** Оценка «копия + запуск до загрузки мира» для процента (тест-стенд 17.11.2026: старт → Done ≈ 50 с). */
    private static final long BOOT_ESTIMATE_MS = 90_000;

    private static final long SHOW_RESULT_MS = 30_000;

    private static MatchInfo cycleMatch;
    private static MapConfig cycleMap;
    private static MatchHandoff.Settings cycleSettings;
    private static LobbyCycle.Observed lastObserved;
    private static long lastCycleStepMs;
    private static long resultUntil;
    private static int resultState;
    private static String resultError;

    /** Состояние подготовки для LobbyStatePacket: state — {@code LobbyStatePacket.PREP_*}. */
    public record PrepView(int state, int percent, String errorKey) {}

    public static PrepView prepView() {
        long now = GameClock.realMillis();
        if (cycleMatch != null) {
            int pct = LobbyCycle.percent(now - cycle.launchedAt(), BOOT_ESTIMATE_MS, lastObserved);
            int st =
                    switch (cycle.phase()) {
                        case PREPARING -> LobbyStatePacket.PREP_PREPARING;
                        case WAITING_VOTES -> LobbyStatePacket.PREP_WAITING_VOTES;
                        case FINISHING -> LobbyStatePacket.PREP_FINISHING;
                        default -> LobbyStatePacket.PREP_NONE;
                    };
            if (st != LobbyStatePacket.PREP_NONE) return new PrepView(st, pct, null);
        }
        if (now < resultUntil) return new PrepView(resultState, 100, resultError);
        return new PrepView(LobbyStatePacket.PREP_NONE, 0, null);
    }

    /** Идёт подготовка сервера текущего цикла (до переброса). */
    public static boolean isCycleBusy() {
        return cycleMatch != null;
    }

    /** Общие проверки перед запуском процесса; null — можно. */
    private static String launchBlocker() {
        if (lobbyPlayers.size() < minPlayersToStart) return K + "error.not_enough_players";
        if (activeMatches.size() >= ServerConfig.getMaxMatches()) return K + "error.max_matches";
        if (!MatchPolicy.canStartNewMatch()) return K + "error.policy";
        return null;
    }

    /**
     * Предпрогрев: карта выбрана — сервер поднимается, пока идут голосования за режим/фракции. null — запущен
     * (или уже готовится), иначе ключ ошибки (уже разослан в чат).
     */
    public static synchronized String prepare(MapConfig map) {
        if (cycleMatch != null) return null;
        String err = launchBlocker();
        if (err != null) {
            broadcastKey(err, ChatFormatting.RED);
            return err;
        }
        err = launch(map, null, false);
        if (err != null) return err;
        broadcastKey(K + "started", ChatFormatting.GRAY);
        return null;
    }

    /** Запуск процесса для цикла; settings == null — предпрогрев (настройки придут файлом). */
    private static String launch(MapConfig map, MatchHandoff.Settings settings, boolean retry) {
        ServerManager.StartResult sr = ServerManager.startMatchServer(
                map.name,
                map.maxPlayers,
                map.worldPath,
                settings == null ? null : dir -> writeSettingsBeforeBoot(dir, map, settings),
                settings == null);
        if (sr.error != null) {
            log.error("Failed to start match server: {}", sr.error);
            broadcastKey(K + "error.start", ChatFormatting.RED);
            return K + "error.start";
        }
        MatchInfo mi = new MatchInfo();
        mi.serverId = sr.serverId;
        mi.mapName = map.name;
        mi.displayName = map.displayName;
        mi.modeDisplayName = map.modeDisplayName;
        mi.port = sr.port;
        mi.maxPlayers = map.maxPlayers;
        mi.playerCount = lobbyPlayers.size();
        mi.blueFaction = map.teams.BLUE.faction;
        mi.redFaction = map.teams.RED.faction;
        mi.blueTickets = map.teams.BLUE.tickets;
        mi.redTickets = map.teams.RED.tickets;
        mi.worldPath = map.worldPath;
        mi.mode = map.mode;
        mi.startedAt = GameClock.realMillis();
        mi.phase = MatchPhase.PREPARING;
        cycleMatch = mi;
        cycleMap = map;
        lastObserved = null;
        QUEUES.remove(mi.serverId); // номер переиспользуется — очередь прошлого матча к этому не относится
        activeMatches.put(mi.serverId, mi);
        long now = GameClock.realMillis();
        cycle.launched(now, retry);
        if (settings != null) {
            cycleSettings = settings;
            applySettingsToInfo(mi, settings);
            cycle.settingsDelivered(now);
        }
        log.info(
                "Match {}: {} on port {} ({})",
                mi.serverId,
                map.displayName,
                sr.port,
                settings == null ? "prewarm" : "with settings");
        LobbyMod.broadcastLobbyState();
        return null;
    }

    /** Запуск с известными настройками: файл для матч-сервера + (для старых jar матча) правка map_config. */
    public static void writeSettingsBeforeBoot(Path matchDir, MapConfig map, MatchHandoff.Settings s) {
        try {
            Files.writeString(
                    matchDir.resolve(MatchHandoff.SETTINGS_FILE), s.toJson().toString());
            Path configPath = matchDir.resolve("map_config.json");
            if (!Files.exists(configPath)) configPath = Path.of(matchDir.toString(), map.name, "map_config.json");
            if (Files.exists(configPath)) {
                JsonObject root =
                        JsonParser.parseString(Files.readString(configPath)).getAsJsonObject();
                s.applyTo(root);
                Files.writeString(
                        configPath,
                        new GsonBuilder().setPrettyPrinting().create().toJson(root));
            }
        } catch (IOException | RuntimeException e) {
            log.error("Failed to write lobby settings into {}", matchDir, e);
        }
    }

    private static void applySettingsToInfo(MatchInfo mi, MatchHandoff.Settings s) {
        mi.blueFaction = s.blueFaction();
        mi.redFaction = s.redFaction();
        mi.blueTickets = s.blueTickets();
        mi.redTickets = s.redTickets();
        mi.mode = s.mode();
        mi.modeDisplayName = com.pwp.api.match.GameModes.orAas(s.mode()).displayName();
        if (s.layer() != null) {
            mi.layerId = s.layer().id();
            mi.layerTime = s.layer().time().id();
            mi.layerWeather = s.layer().weather().id();
        }
        // «Плацдарм» — не больше 20 игроков: очередь и резерв лобби считают от этого лимита
        mi.maxPlayers = com.pwp.api.match.GameModes.playerCap(s.mode(), mi.maxPlayers);
        mi.phase = MatchPhase.STARTING;
    }

    /**
     * Голосования закончились: доставить настройки на уже поднимающийся сервер (или запустить его сейчас, если
     * предпрогрева не было). null — принято, иначе ключ ошибки (разослан в чат; команда показывает его же).
     */
    public static synchronized String startMatch(
            MapConfig map,
            String blueFaction,
            String redFaction,
            String mode,
            int blueTickets,
            int redTickets,
            boolean invasionDefenderIsRed,
            int patternIndex) {
        return startMatch(
                map, blueFaction, redFaction, mode, blueTickets, redTickets, invasionDefenderIsRed, patternIndex, null);
    }

    /** То же со слоем (время, погода, ПНВ) — {@link MatchHandoff.Settings#layer}. */
    public static synchronized String startMatch(
            MapConfig map,
            String blueFaction,
            String redFaction,
            String mode,
            int blueTickets,
            int redTickets,
            boolean invasionDefenderIsRed,
            int patternIndex,
            com.pwp.api.match.layer.Layer layer) {
        MatchHandoff.Settings s = new MatchHandoff.Settings(
                blueFaction, redFaction, mode, blueTickets, redTickets, invasionDefenderIsRed, patternIndex, layer);
        if (lobbyPlayers.size() < minPlayersToStart) {
            log.info("Not enough players: {}/{}", lobbyPlayers.size(), minPlayersToStart);
            if (cycleMatch != null) abortCycle(K + "error.not_enough_players");
            else broadcastKey(K + "error.not_enough_players", ChatFormatting.RED);
            return K + "error.not_enough_players";
        }
        if (cycleMatch != null && cycleMap != null && cycleMap.name.equals(map.name) && !cycle.delivered()) {
            cycleSettings = s;
            applySettingsToInfo(cycleMatch, s);
            LobbyMod.broadcastLobbyState();
            return null; // доставка — на ближайшем шаге цикла (DELIVER_SETTINGS)
        }
        if (cycleMatch != null) abortCycle(null); // предпрогрев другой карты (форс-старт) — заменяем
        String err = launchBlocker();
        if (err != null) {
            broadcastKey(err, ChatFormatting.RED);
            return err;
        }
        LobbyMod.broadcastPwp(ChatFormatting.WHITE, "pwp_lobby.msg.match_launching", map.displayName);
        return launch(map, s, false);
    }

    /** Голосование остановлено до доставки настроек — подготовленный сервер не нужен. */
    public static synchronized void cancelPreparing() {
        if (cycleMatch == null || cycle.delivered()) return;
        log.info("Prewarmed match {} cancelled (vote stopped)", cycleMatch.serverId);
        abortCycle(null);
    }

    /** Сбой без повтора (или отмена при errorKey == null): сервер снять, причину показать. */
    private static void abortCycle(String errorKey) {
        if (cycleMatch != null) {
            int id = cycleMatch.serverId;
            activeMatches.remove(id);
            ServerManager.stopServer(id);
        }
        cycleMatch = null;
        cycleMap = null;
        cycleSettings = null;
        lastObserved = null;
        cycle.reset();
        if (errorKey != null) {
            resultState = LobbyStatePacket.PREP_FAILED;
            resultError = errorKey;
            resultUntil = GameClock.realMillis() + SHOW_RESULT_MS;
            broadcast(Component.translatable(K + "failed", Component.translatable(errorKey))
                    .withStyle(ChatFormatting.RED));
            LobbyMod.onCycleAborted();
        }
        LobbyMod.broadcastLobbyState();
    }

    /** Шаг цикла раз в секунду (главный поток; статус-файл < 1 КБ). */
    private static void stepCycle() {
        long now = GameClock.realMillis();
        if (cycleMatch == null || now - lastCycleStepMs < 1000) return;
        lastCycleStepMs = now;
        MatchInfo mi = cycleMatch;
        MatchHandoff.Status st = ServerManager.readStatus(mi.serverId);
        boolean booted = ServerManager.isBooted(mi.serverId);
        // старый jar матча без статус-файла: «Done» в логе = загружен, настройки (шли до запуска) применены
        // переброс — только когда сервер реально принимает игроков («Done» в логе = порт слушает)
        boolean applied = booted && (st != null ? st.settingsApplied() : cycle.delivered());
        String srvErr = st != null && st.stage() == MatchHandoff.Stage.ERROR ? st.error() : null;
        lastObserved = new LobbyCycle.Observed(
                ServerManager.isAlive(mi.serverId),
                st != null || booted,
                applied,
                st != null ? st.prerenderDone() : 0,
                st != null ? st.prerenderTotal() : 0,
                srvErr);
        switch (cycle.step(now, lastObserved, cycleSettings != null)) {
            case DELIVER_SETTINGS -> {
                if (ServerManager.writeSettings(mi.serverId, cycleSettings)) {
                    cycle.settingsDelivered(now);
                    log.info("Lobby settings delivered to match {}", mi.serverId);
                } else {
                    abortCycle(K + "error.server");
                }
            }
            case TRANSFER -> {
                cycleMatch = null;
                cycleMap = null;
                cycleSettings = null;
                cycle.reset();
                mi.phase = MatchPhase.PLAYING;
                mi.startedAt = GameClock.realMillis();
                resultState = LobbyStatePacket.PREP_TRANSFERRING;
                resultError = null;
                resultUntil = now + 10_000;
                broadcastKey(K + "ready", ChatFormatting.GREEN);
                log.info("Match {} ready on port {}, transferring players", mi.serverId, mi.port);
                transferPlayers(mi);
                LobbyMod.broadcastLobbyState();
            }
            case RETRY -> {
                String code = cycle.error();
                log.warn("Match {} failed ({}, {}) — retrying", mi.serverId, code, ServerManager.getError(mi.serverId));
                broadcast(Component.translatable(K + "retry", Component.translatable(K + "error." + code))
                        .withStyle(ChatFormatting.YELLOW));
                activeMatches.remove(mi.serverId);
                ServerManager.stopServer(mi.serverId);
                MatchHandoff.Settings s = cycle.delivered() ? cycleSettings : null;
                String err = launch(cycleMap, s, true);
                if (err != null) abortCycle(err);
            }
            case ABORT -> {
                String code = cycle.error();
                log.error(
                        "Match {} failed ({}, {}) — giving up", mi.serverId, code, ServerManager.getError(mi.serverId));
                abortCycle(K + "error." + code);
            }
            case NONE -> {}
        }
    }

    private static void broadcastKey(String key, ChatFormatting color) {
        broadcast(Component.translatable(key).withStyle(color));
    }

    private static void broadcast(Component c) {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server != null)
            server.getPlayerList().getPlayers().forEach(p -> {
                if (LobbyMod.hearsCycle(p)) p.sendSystemMessage(c, false);
            });
    }

    // ====== Подключение к матчу ======

    public static void joinActiveMatch(ServerPlayer player) {
        MatchInfo mi = getActiveMatch();
        if (mi == null || mi.phase != MatchPhase.PLAYING) {
            com.pwp.api.util.PlayerFeedback.deny(player, "pwp_lobby.msg.no_match_to_join");
            return;
        }
        connectOrQueue(player, mi);
    }

    public static void joinMatchById(int serverId, ServerPlayer player) {
        MatchInfo mi = activeMatches.get(serverId);
        if (mi != null && mi.tournament) {
            // турнирный матч — только составы пары (и судьи), без очереди
            com.pwp.lobby.tournament.TournamentLauncher.join(player, serverId);
            return;
        }
        if (mi == null || mi.phase != MatchPhase.PLAYING) {
            com.pwp.api.util.PlayerFeedback.deny(player, "pwp_lobby.msg.match_unavailable");
            return;
        }
        connectOrQueue(player, mi);
    }

    /** Турнирный матч поднят лобби вне цикла голосований ({@code TournamentLauncher}): учитывать как активный. */
    public static void addExternal(MatchInfo mi) {
        QUEUES.remove(mi.serverId);
        activeMatches.put(mi.serverId, mi);
        LobbyMod.broadcastLobbyState();
    }

    /** Перенести игрока на матч сразу (без очереди): турнирные составы. */
    public static void connectTo(ServerPlayer player, MatchInfo mi) {
        connectPlayerToMatch(player, mi, TransferHosts.resolveTransferHost(player));
    }

    /** Свободен ли ещё один сервер под матч (лимит лобби и политика). */
    public static boolean canLaunchExtra() {
        return activeMatches.size() < ServerConfig.getMaxMatches() && MatchPolicy.canStartNewMatch();
    }

    private static void connectPlayerToMatch(ServerPlayer player, MatchInfo mi, String host) {
        // болванчику подключаться нечем: его перенесёт на матч-сервер сервис болванчиков
        if (com.pwp.api.bot.Bots.isBot(player)) {
            com.pwp.api.bot.Bots.requestTransfer(player, mi.serverId);
            return;
        }
        // адрес хоста в чат не пишем (светит LAN-адрес) — только карта
        player.sendSystemMessage(
                Component.translatable("pwp_core.lobby.transfer", mi.displayName != null ? mi.displayName : mi.mapName)
                        .withStyle(ChatFormatting.YELLOW),
                false);
        PacketHandler.INSTANCE.send(
                PacketDistributor.PLAYER.with(() -> player), new ConnectToServerPacket(host, mi.port));
    }

    public static void tick() {
        ServerManager.tick();
        stepCycle();
        tickQueues();
        if (++statusPollTicks >= 200) {
            statusPollTicks = 0;
            updateMatchOnlineFromCore();
        }

        for (MatchInfo mi : activeMatches.values()) {
            if (mi == cycleMatch) continue; // подготовку ведёт stepCycle
            if (mi.phase == MatchPhase.ENDING) {
                if (!ServerManager.isAlive(mi.serverId)) {
                    log.info("Match {} stopped gracefully", mi.serverId);
                    matchEnded(mi.serverId);
                } else if (GameClock.realMillis() - mi.stopRequestedAt > STOP_TIMEOUT_MS) {
                    log.warn("Match {} stop timed out, force killing", mi.serverId);
                    matchEnded(mi.serverId);
                }
                continue;
            }

            if (!ServerManager.isAlive(mi.serverId)) {
                // exit 0 после загрузки — матч-сервер остановился штатно (последний игрок вышел), не «ошибка»
                boolean normal = ServerManager.stoppedNormally(mi.serverId);
                if (normal) {
                    log.info("Match {} server stopped normally (exitCode=0), cleaning up", mi.serverId);
                    LobbyMod.broadcastPwp(ChatFormatting.GRAY, "pwp_lobby.msg.match_ended_empty", mi.displayName);
                } else {
                    log.warn("Match {} server is dead, cleaning up", mi.serverId);
                    LobbyMod.broadcastPwp(ChatFormatting.RED, "pwp_lobby.msg.match_crashed", mi.displayName);
                }
                dropQueue(mi.serverId, MatchQueueRules.serverDied(normal), mi.displayName);
                matchEnded(mi.serverId);
            }
        }
    }

    private static void transferPlayers(MatchInfo mi) {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;

        // Локальные игроки получают LAN-адрес сервера (NAT-loopback роутера
        // теряет обратные пакеты после первого соединения), внешние — домен
        List<ServerPlayer> go = new ArrayList<>();
        int stayed = 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!lobbyPlayers.contains(player.getStringUUID())) continue;
            // на стрельбище и не голосовал — стреляет дальше; вход — «Играть» в меню лобби (LobbyQuiet)
            if (!com.pwp.api.lobby.LobbyQuiet.autoTransfer(
                    com.pwp.api.lobby.LobbyPresence.atRange(player), LobbyMod.votedThisCycle(player.getUUID()))) {
                stayed++;
                continue;
            }
            go.add(player);
        }
        int queued = queueOverflow(mi, go);
        for (ServerPlayer player : go) connectPlayerToMatch(player, mi, TransferHosts.resolveTransferHost(player));
        log.info(
                "Transferring {} players to match {} on port {} ({} stay at the range, {} queued over the limit)",
                go.size(),
                mi.mapName,
                mi.port,
                stayed,
                queued);
    }

    /**
     * В лобби больше желающих, чем мест матча (сбор во время голосований, «Плацдарм» до 20): лишних — в очередь матча,
     * а не на матч-сервер, который откажет «сервер полон». Кого пустить — те же ступени, что у очереди
     * ({@link com.pwp.api.lobby.JoinQueue#admit}: персонал в резерв, затем по порядку). Мест хватает — ничего не
     * меняется. Убирает из {@code go} поставленных в очередь; возвращает их число.
     */
    private static int queueOverflow(MatchInfo mi, List<ServerPlayer> go) {
        if (mi.maxPlayers <= 0 || go.size() <= mi.maxPlayers) return 0;
        com.pwp.api.lobby.JoinQueue order = new com.pwp.api.lobby.JoinQueue();
        Map<String, Integer> ranks = new HashMap<>();
        for (int i = 0; i < go.size(); i++) {
            ServerPlayer p = go.get(i);
            int rank = com.pwp.api.lobby.JoinQueue.rank(staff(p), com.pwp.api.security.Supporters.active(p));
            ranks.put(p.getStringUUID(), rank);
            order.join(p.getStringUUID(), rank, i);
        }
        Set<String> admitted = new HashSet<>(order.admit(mi.maxPlayers, reservedSlots()));
        long now = GameClock.realMillis();
        // до heartbeat матча считаем занятыми места пущенных — иначе очередь пустила бы всех через секунду
        mi.playerCount = admitted.size();
        mi.onlineUpdatedAt = now;
        com.pwp.api.lobby.JoinQueue q = QUEUES.computeIfAbsent(mi.serverId, k -> new com.pwp.api.lobby.JoinQueue());
        int queued = 0;
        for (Iterator<ServerPlayer> it = go.iterator(); it.hasNext(); ) {
            ServerPlayer p = it.next();
            if (admitted.contains(p.getStringUUID())) continue;
            it.remove();
            queued++;
            int pos = q.join(p.getStringUUID(), ranks.get(p.getStringUUID()), now);
            p.sendSystemMessage(
                    Component.translatable("pwp_lobby.msg.queue_joined", pos, mi.playerCount, mi.maxPlayers)
                            .withStyle(ChatFormatting.YELLOW)
                            .append(" ")
                            .append(leaveButton()),
                    false);
        }
        return queued;
    }

    private static final long STOP_TIMEOUT_MS = MatchStopTiming.lobbyKillAfterMs();

    private static int statusPollTicks = 0;

    /**
     * Живой онлайн и тикеты матчей из heartbeat'ов матч-серверов.
     * Матч-сервер шлёт heartbeat с портом — сверяем по порту.
     */
    private static void updateMatchOnlineFromCore() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        // Запрос — в фоне, применение к activeMatches — на главном потоке
        ServerThread.thenOnServer(CoreApi.fetchServersStatus(), server, MatchAllocator::applyServersStatus);
    }

    private static void applyServersStatus(JsonObject resp) {
        try {
            if (resp == null || !resp.has("success") || !resp.get("success").getAsBoolean()) return;
            JsonObject data = resp.getAsJsonObject("data");
            if (data == null || !data.has("servers")) return;
            JsonArray servers = data.getAsJsonArray("servers");
            for (com.google.gson.JsonElement el : servers) {
                JsonObject s = el.getAsJsonObject();
                if (!s.has("port") || s.get("port").getAsInt() <= 0) continue;
                if (!s.has("match")) continue;
                int port = s.get("port").getAsInt();
                int online = s.get("online").getAsInt();
                for (MatchInfo mi : activeMatches.values()) {
                    if (mi.port != port || mi == cycleMatch) continue;
                    mi.playerCount = online;
                    mi.onlineUpdatedAt = GameClock.realMillis();
                    JsonObject m = s.getAsJsonObject("match");
                    if (m.has("blueScore")) mi.blueTickets = m.get("blueScore").getAsInt();
                    if (m.has("redScore")) mi.redTickets = m.get("redScore").getAsInt();
                }
            }
        } catch (RuntimeException e) {
            log.warn("Некорректный ответ /network/status", e);
        }
    }

    public static void requestMatchStop(int serverId) {
        MatchInfo mi = activeMatches.get(serverId);
        if (mi == null) return;
        if (mi == cycleMatch) {
            // остановка ещё не начавшегося матча = отмена подготовки
            abortCycle(null);
            return;
        }
        mi.phase = MatchPhase.ENDING;
        mi.stopRequestedAt = GameClock.realMillis();
        // остановленный матч больше не пускает: ожидающим — причина сразу, не через секунду общей строкой
        dropQueue(serverId, MatchQueueRules.Drop.STOPPING, mi.displayName);
        Path dir = ServerManager.getServerDirectory(serverId);
        if (dir != null) {
            try {
                Files.writeString(dir.resolve("stop.signal"), "{\"requestedAt\":" + GameClock.realMillis() + "}");
                log.info("Stop signal sent to match {} ({})", serverId, mi.mapName);
            } catch (Exception e) {
                log.error("Failed to write stop signal for match {}: {}", serverId, e.getMessage());
            }
        }
        // «Остановка матча …» не пишем: следом придёт «Матч … завершён»
        LobbyMod.broadcastLobbyState();
    }

    public static void matchEnded(int serverId) {
        MatchInfo mi = activeMatches.remove(serverId);
        if (mi != null && mi.tournament) com.pwp.lobby.tournament.TournamentLauncher.onMatchEnded(serverId);
        if (mi != null) {
            dropQueue(serverId, MatchQueueRules.Drop.ENDED, mi.displayName);
            ServerManager.stopServer(serverId);
            LobbyMod.broadcastPwp(ChatFormatting.WHITE, "pwp_lobby.msg.match_ended", mi.displayName);
            log.info("Match ended: {} on port {}", mi.mapName, mi.port);
        }
        LobbyMod.broadcastLobbyState();
        LobbyMod.maybeAutoStartVote();
    }

    public static Map<Integer, MatchInfo> getActiveMatches() {
        return activeMatches;
    }

    public static int getLobbyPlayerCount() {
        return lobbyPlayers.size();
    }

    public static int getMinPlayers() {
        return minPlayersToStart;
    }

    public enum MatchPhase {
        /** Предпрогрев: сервер поднимается, голосования за режим/фракции ещё идут (не «активный матч»). */
        PREPARING,
        STARTING,
        PLAYING,
        ENDING
    }

    public static class MatchInfo {
        public int serverId;
        public String mapName;
        public String displayName;
        public String modeDisplayName;
        public String mode = "aas";
        /** Слой матча (id, время, погода) — heartbeat и карточка «Бой идёт»; null — без слоя. */
        public String layerId;

        public String layerTime;
        public String layerWeather;
        public int port;
        public int playerCount;
        public int maxPlayers;
        /** Когда онлайн последний раз пришёл из heartbeat (0 — ещё не приходил): для очереди (этап 10b). */
        public long onlineUpdatedAt;

        public String blueFaction;
        public String redFaction;
        public int blueTickets;
        public int redTickets;
        public String worldPath;
        public long startedAt;
        public long stopRequestedAt;
        public MatchPhase phase = MatchPhase.STARTING;
        /** Турнирный матч ({@code TournamentLauncher}): только составы пары, обычные игроки не попадают. */
        public boolean tournament;

        public int getElapsedSeconds() {
            if (startedAt == 0) return 0;
            return (int) ((GameClock.realMillis() - startedAt) / 1000);
        }
    }
}
