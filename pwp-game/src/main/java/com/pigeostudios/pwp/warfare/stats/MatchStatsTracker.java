package com.pigeostudios.pwp.warfare.stats;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.match.HealCredit;
import com.pigeostudios.pwp.warfare.match.ScoreRules;
import com.pigeostudios.pwp.warfare.match.ScoreRules.Category;
import com.pigeostudios.pwp.warfare.match.XpRules;
import com.pwp.api.core.CoreApi;
import com.pwp.api.time.GameClock;
import com.pwp.coreclient.network.ConnectToServerPacket;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreserver.TransferHosts;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class MatchStatsTracker {

    private static final Logger log = LoggerFactory.getLogger(MatchStatsTracker.class);
    private static final Gson GSON = new Gson();

    private static MatchStatsTracker instance;

    private final Map<String, PlayerMatchStats> players = new HashMap<>();
    private final Map<Integer, String> killFeed = new HashMap<>();

    private String mapName;
    private String mode;
    private long startedAt;
    private boolean active;

    private MatchStatsTracker() {}

    public static MatchStatsTracker get() {
        if (instance == null) instance = new MatchStatsTracker();
        return instance;
    }

    public static void reset() {
        instance = new MatchStatsTracker();
    }

    public void startMatch(String mapName, String mode) {
        this.mapName = mapName;
        this.mode = mode;
        this.startedAt = GameClock.realMillis();
        this.active = true;
        AssistTracker.clear();
        BuildCredit.clear();
        this.players.clear();
        this.killFeed.clear();
        this.destroyedVehicles.clear();
        log.info("Match stats tracking started: {} ({})", mapName, mode);
    }

    public void endMatch() {
        this.active = false;
    }

    public boolean isActive() {
        return active;
    }

    public PlayerMatchStats getOrCreate(ServerPlayer player) {
        String uuid = player.getStringUUID();
        String nickname = player.getScoreboardName();
        String team = player.getTeam() != null ? player.getTeam().getName().toUpperCase() : "NONE";

        return players.computeIfAbsent(uuid, k -> {
            PlayerMatchStats s = new PlayerMatchStats(uuid, nickname, team);
            s.role = WarfareData.of(player).getString(WarfareKeys.CURRENT_KIT);
            s.squadId = WarfareData.of(player).getInt(WarfareKeys.SQUAD_ID);
            s.wasSquadLeader = WarfareData.of(player).getBoolean(WarfareKeys.IS_SQUAD_LEADER);
            return s;
        });
    }

    public void recordKill(ServerPlayer killer, ServerPlayer victim, String weapon, double distance) {
        if (!active) return;
        PlayerMatchStats k = getOrCreate(killer);
        PlayerMatchStats v = getOrCreate(victim);

        k.recordKill();
        v.recordDeath();
        award(killer, k, Category.KILL);
        for (java.util.UUID helper : AssistTracker.takeAssists(victim, killer.getUUID())) {
            PlayerMatchStats h = players.get(helper.toString());
            if (h != null) {
                h.assists++;
                award(killer.server.getPlayerList().getPlayer(helper), h, Category.ASSIST);
            }
        }

        if (distance > k.longestKill) k.longestKill = distance;

        log.debug(
                "KILL: {} → {} ({}, {:.1f}m)",
                killer.getScoreboardName(),
                victim.getScoreboardName(),
                weapon,
                distance);
    }

    /**
     * Тимкилл: убийце — {@link ScoreRules#TEAMKILL} через счётчик (убийства врагов не трогаем), жертве — только смерть
     * (очков жертва не теряет, этап 10 ROADMAP).
     */
    public void recordTeamKill(ServerPlayer killer, ServerPlayer victim) {
        if (!active) return;
        PlayerMatchStats k = getOrCreate(killer);
        PlayerMatchStats v = getOrCreate(victim);

        v.recordDeath();
        k.recordTeamKillStat();

        log.warn("TEAMKILL: {} → {}", killer.getScoreboardName(), victim.getScoreboardName());
    }

    /** Смерть без убийцы-игрока (падение, техника без водителя, кровотечение без врага рядом). */
    public void recordDeathOnly(ServerPlayer victim) {
        if (!active) return;
        getOrCreate(victim).recordDeath();
    }

    public void recordCapture(ServerPlayer player) {
        if (!active) return;
        PlayerMatchStats s = getOrCreate(player);
        s.recordCapture();
        award(player, s, Category.CAPTURE);
    }

    /** Подъём союзника из нока (канал медика или бинт). */
    public void recordRevive(ServerPlayer medic) {
        if (!active) return;
        PlayerMatchStats s = getOrCreate(medic);
        s.recordRevive();
        award(medic, s, Category.REVIVE);
    }

    /** Враг убит техникой (водитель): убийство для очков, отдельный счётчик «убито техникой» для профиля. */
    public void recordVehicleKill(ServerPlayer killer, ServerPlayer victim) {
        if (!active) return;
        PlayerMatchStats s = getOrCreate(killer);
        s.recordVehicleKill();
        getOrCreate(victim).recordDeath();
        award(killer, s, Category.KILL);
    }

    public void recordDamage(ServerPlayer dealer, double damage) {
        if (!active) return;
        getOrCreate(dealer).recordDamage(damage);
    }

    /**
     * Лечение бинтом/аптечкой: в зачёт только раненый союзник и реально восстановленное HP ({@link HealCredit}).
     * Плашка «+XP · Лечение» — одна раз в {@link XpRules#HEAL_TOAST_TICKS} ({@link #tick}).
     */
    public void recordHealing(ServerPlayer healer, Player target, double before, double after) {
        if (!active || healer == null || target == null) return;
        boolean ally = healer.getTeam() != null && healer.getTeam().isAlliedTo(target.getTeam());
        double hp = HealCredit.credited(healer == target, ally, before, after);
        if (hp <= 0) return;
        PlayerMatchStats s = getOrCreate(healer);
        s.healingDone += hp;
        s.healPending = true;
    }

    /** Уничтоженные машины этого матча: три пути уничтожения (обломок, смерть, уход из мира) не дублируют зачёт. */
    private final java.util.Set<UUID> destroyedVehicles = new java.util.HashSet<>();

    /** Уничтожил вражескую машину (свою — не в зачёт); одна машина засчитывается один раз. */
    public void recordVehicleDestroyed(ServerPlayer destroyer, Entity vehicle) {
        if (!active) return;
        String vTeam = WarfareData.of(vehicle).getString(WarfareKeys.VEHICLE_TEAM);
        String pTeam = destroyer.getTeam() != null ? destroyer.getTeam().getName() : "";
        if (vTeam.isEmpty() || vTeam.equalsIgnoreCase(pTeam)) return;
        if (!destroyedVehicles.add(vehicle.getUUID())) return;
        String vType = WarfareData.of(vehicle).getString(WarfareKeys.VEHICLE_TYPE);
        boolean isAir = vType.equalsIgnoreCase("HELICOPTER")
                || vType.toUpperCase().contains("CAS")
                || vType.equalsIgnoreCase("Supply Helicopter");
        PlayerMatchStats s = getOrCreate(destroyer);
        s.recordVehicleDestroyed(isAir);
        award(destroyer, s, Category.VEHICLE);
        log.info("{} destroyed {} ({})", destroyer.getScoreboardName(), vType, isAir ? "AIR" : "GROUND");
    }

    /** Засчитанный подвоз в свой ФОБ (грузовик — {@code SupplyCredit}, ящик командира — целиком). */
    public void recordSuppliesDelivered(ServerPlayer deliverer, int amount) {
        if (!active || amount <= 0) return;
        PlayerMatchStats s = getOrCreate(deliverer);
        s.suppliesDelivered += amount;
        award(deliverer, s, Category.SUPPLY);
    }

    /**
     * Работа лопатой засчитана (постройку достроили, {@code ticks} > 0) или снята (свою разобрали, {@code ticks} < 0).
     * Игрок не в сети — счётчик меняется без плашки.
     */
    public void recordBuildWork(MinecraftServer server, String uuid, int ticks) {
        if (!active || ticks == 0) return;
        ServerPlayer p;
        try {
            p = server == null ? null : server.getPlayerList().getPlayer(UUID.fromString(uuid));
        } catch (IllegalArgumentException e) {
            log.warn("Стройка: некорректный uuid {}", uuid);
            return;
        }
        PlayerMatchStats s = p != null ? getOrCreate(p) : players.get(uuid);
        if (s == null) return;
        s.buildTicks = Math.max(0, s.buildTicks + ticks);
        if (ticks > 0) award(p, s, Category.BUILD);
    }

    // ====== «+XP» и сэмплер ролей ======

    /** Прирост очков категории → плашка «+N XP · причина» игроку (если он в сети). */
    private static void award(ServerPlayer p, PlayerMatchStats s, Category c) {
        int pts = s.feed.take(c, s.counters().get(c));
        if (pts <= 0 || p == null) return;
        com.pigeostudios.pwp.warfare.network.PacketHandler.INSTANCE.send(
                PacketDistributor.PLAYER.with(() -> p),
                new RewardPackets.XpGain((int) XpRules.eventXp(pts), c.reasonKey()));
    }

    /**
     * Раз в тик сервера ({@link MatchStatsEvents}): раз в секунду — секунда текущей роли каждому живому игроку команды
     * (роль в итогах — где играл дольше) и актуальная команда (смена команды в бою); раз в
     * {@link XpRules#HEAL_TOAST_TICKS} — накопленное лечение одной плашкой.
     */
    public void tick(MinecraftServer server) {
        if (!active) return;
        long t = GameClock.serverTicks(server);
        if (t % 20 == 0) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (p.isSpectator() || !p.isAlive() || p.getTeam() == null) continue;
                String team = p.getTeam().getName().toUpperCase(java.util.Locale.ROOT);
                if (!team.equals("BLUE") && !team.equals("RED")) continue;
                PlayerMatchStats s = getOrCreate(p);
                s.team = team;
                WarfareData wd = WarfareData.of(p);
                s.roleTime.add(wd.getString(WarfareKeys.CURRENT_KIT), 1);
                // отряд в конце матча и отряд, которым командовал, — для «лучших по ролям» на итогах
                int squad = wd.getInt(WarfareKeys.SQUAD_ID);
                s.squadId = squad;
                if (squad > 0 && wd.getBoolean(WarfareKeys.IS_SQUAD_LEADER)) {
                    s.wasSquadLeader = true;
                    s.ledSquad = squad;
                }
            }
        }
        if (t % XpRules.HEAL_TOAST_TICKS == 0) {
            for (PlayerMatchStats s : players.values()) {
                if (!s.healPending) continue;
                s.healPending = false;
                ServerPlayer p = null;
                try {
                    p = server.getPlayerList().getPlayer(UUID.fromString(s.uuid));
                } catch (IllegalArgumentException e) {
                    log.warn("Лечение: некорректный uuid {}", s.uuid);
                }
                award(p, s, Category.HEAL);
            }
        }
    }

    // Survival time tracking
    private final Map<UUID, Long> spawnTimes = new HashMap<>();

    public void recordSpawn(ServerPlayer player) {
        if (!active) return;
        spawnTimes.put(player.getUUID(), GameClock.realMillis());
    }

    public void recordDeath(ServerPlayer player) {
        if (!active) return;
        Long spawnTime = spawnTimes.remove(player.getUUID());
        if (spawnTime != null) {
            long survived = GameClock.realMillis() - spawnTime;
            getOrCreate(player).survivalTime += survived;
        }
    }

    // ====== ФИНАЛИЗАЦИЯ МАТЧА ======

    /**
     * Итоги матча на экране до возврата всех в лобби. Один срок на оба пути: победа ({@code executeVictory} →
     * {@code MatchShutdown.schedule}) и остановка лобби/сторожем ({@link #scheduleServerShutdown}). Раньше победа
     * выключала через 15 с, а второй поток ждал 180 с впустую.
     */
    public static final int END_SCREEN_SECONDS = 30;

    /** Итоги матча уже подведены в этом процессе (матч = сервер): страховка {@link MatchStatsEvents} не подхватывает бой. */
    private static volatile boolean finalizedOnce;

    public static boolean finalizedOnce() {
        return finalizedOnce;
    }

    public void finalizeMatch(String winner, int blueScore, int redScore) {
        if (!active) return;
        active = false;
        finalizedOnce = true;

        long endedAt = GameClock.realMillis();
        int durationSec = (int) ((endedAt - startedAt) / 1000);

        JsonObject match = new JsonObject();
        match.addProperty("mapName", mapName != null ? mapName : "unknown");
        match.addProperty("mode", mode != null ? mode : "AAS");
        match.addProperty("teamBlueScore", blueScore);
        match.addProperty("teamRedScore", redScore);
        match.addProperty("winner", winner);
        match.addProperty("durationSeconds", durationSec);

        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        match.addProperty(
                "startedAt",
                java.time.LocalDateTime.now().minusSeconds(durationSec).format(fmt));
        match.addProperty("endedAt", java.time.LocalDateTime.now().format(fmt));

        JsonArray playersArr = new JsonArray();
        for (PlayerMatchStats ps : this.players.values()) {
            JsonObject p = new JsonObject();
            p.addProperty("uuid", ps.uuid);
            p.addProperty("team", ps.team);
            p.addProperty("kills", ps.kills);
            p.addProperty("deaths", ps.deaths);
            p.addProperty("assists", ps.assists);
            p.addProperty("score", ps.score());
            p.addProperty("vehicleKills", ps.vehicleKills);
            p.addProperty("captures", ps.captures);
            p.addProperty("revives", ps.revives);
            p.addProperty("damageDealt", ps.damageDealt);
            p.addProperty("healingDone", ps.healingDone);
            p.addProperty("suppliesDelivered", ps.suppliesDelivered);
            p.addProperty("longestKill", ps.longestKill);
            p.addProperty("role", ps.finalRole());
            p.addProperty("squadId", ps.squadId);
            p.addProperty("wasSquadLeader", ps.wasSquadLeader);
            p.addProperty("vehiclesDestroyed", ps.vehiclesDestroyed);
            p.addProperty("airVehiclesDestroyed", ps.airVehiclesDestroyed);
            p.addProperty("teamKills", ps.teamKills);
            p.addProperty("survivalTime", ps.survivalTime);
            // задание недели «логистика» (этап 6): очки подвоза и стройки по ScoreRules — считает сервер матча
            p.addProperty("logisticsPoints", ps.logisticsPoints());
            playersArr.add(p);
        }
        match.add("players", playersArr);

        // Сохранение результатов — в фоне: десятки HTTP-запросов не должны блокировать тик.
        // Экземпляр трекера после reset() больше не меняется, поэтому читать players из потока безопасно.
        final String winnerTeam = winner;
        // итоги на экран (вклад по категориям, лучшие по ролям, отсчёт) — снимок на главном потоке, отправка из
        // фонового потока через server.execute: экран итогов открывается раньше (пакет победы — следом за этим)
        final Map<String, String> summaries = MatchSummary.build(this.players.values(), winner, END_SCREEN_SECONDS);
        Thread saver = new Thread(
                () -> {
                    MatchSummary.send(summaries);
                    persistResults(match, winnerTeam, durationSec);
                },
                "PWPMatchStatsSave");
        saver.setDaemon(true);
        saver.start();

        scheduleServerShutdown(END_SCREEN_SECONDS);
        reset();
    }

    /**
     * Награды на экран победы, затем матч и статистика игроков в core-service. Только фоновый поток.
     *
     * <p>Награды — первыми и без ожидания сохранений: XP считается здесь же ({@link XpRules}), Coins — один запрос core
     * на игрока (нет ответа или core не настроен — {@link XpRules#fallbackCoins}). Раньше пакет наград уходил только
     * после сохранения матча и пяти запросов на каждого предыдущего игрока, а без ключа core — не уходил вовсе: экран
     * победы так и показывал «…». Сохранение — у каждого игрока своё (сбой одного не обрывает остальных).
     */
    private void persistResults(JsonObject match, String winner, int durationSec) {
        boolean core = CoreApi.isConfigured();
        Map<String, long[]> rewards = new HashMap<>();
        for (PlayerMatchStats ps : this.players.values()) {
            boolean isWin = ps.team.equals(winner);
            int score = ps.score();
            long xp = XpRules.matchXp(score, durationSec / 60, isWin);
            long coins = core ? coinsFromCore(ps, winner, durationSec) : -1;
            if (coins < 0) coins = XpRules.fallbackCoins(score, isWin);
            rewards.put(ps.uuid, new long[] {xp, coins});
            sendRewards(ps.uuid, xp, coins, ps.assists);
        }
        if (!core) {
            log.info("Core API не настроен — матч и статистика не сохраняются (награды показаны)");
            for (PlayerMatchStats ps : this.players.values())
                MatchSummary.sendOffline(ps.uuid, rewards.get(ps.uuid)[0]);
            return;
        }
        log.info("Saving match result to Core API...");
        JsonObject response = CoreApi.await(CoreApi.saveMatch(match));
        if (response != null) log.info("Match saved successfully");
        else log.warn("Could not save match result (Core API may be down)");
        // задания недели и «Основатель» начисляет core при записи матча (этап 6): ответ — по игрокам
        JsonObject questsByPlayer = MatchSummary.questsByPlayer(response);

        for (PlayerMatchStats ps : this.players.values()) {
            try {
                boolean isWin = ps.team.equals(winner);
                long xp = rewards.get(ps.uuid)[0];
                long coins = rewards.get(ps.uuid)[1];
                JsonObject xpResp = xp > 0 ? CoreApi.await(CoreApi.addXp(ps.uuid, xp, "MATCH")) : null;
                if (coins > 0) CoreApi.await(CoreApi.addCurrency(ps.uuid, coins, "MATCH_REWARD"));
                // уровень «было → стало» и задания — на экран итогов (этап 5–6)
                MatchSummary.sendProgress(ps.uuid, xp, xpResp, questsByPlayer);
                CoreApi.await(CoreApi.checkRank(ps.uuid));

                JsonObject statsDelta = new JsonObject();
                statsDelta.addProperty("kills", ps.kills);
                statsDelta.addProperty("deaths", ps.deaths);
                statsDelta.addProperty("assists", ps.assists);
                statsDelta.addProperty("wins", isWin ? 1 : 0);
                statsDelta.addProperty("losses", isWin ? 0 : 1);
                statsDelta.addProperty("playtimeSeconds", durationSec);
                statsDelta.addProperty("revives", ps.revives);
                statsDelta.addProperty("vehicleKills", ps.vehicleKills);
                statsDelta.addProperty("captures", ps.captures);
                statsDelta.addProperty("damageDealt", ps.damageDealt);
                statsDelta.addProperty("healingDone", ps.healingDone);
                statsDelta.addProperty("suppliesDelivered", ps.suppliesDelivered);
                statsDelta.addProperty("longestKill", ps.longestKill);
                statsDelta.addProperty("bestKillStreak", ps.bestKillStreak);
                statsDelta.addProperty("matchesPlayed", 1);
                statsDelta.addProperty("survivalTime", ps.survivalTime);
                statsDelta.addProperty("vehiclesDestroyed", ps.vehiclesDestroyed);
                statsDelta.addProperty("airVehiclesDestroyed", ps.airVehiclesDestroyed);
                statsDelta.addProperty("teamKills", ps.teamKills);
                JsonObject saveResult = CoreApi.await(CoreApi.saveStats(ps.uuid, statsDelta));
                if (saveResult != null) {
                    log.info(
                            "Stats saved for {}: {}k/{}d/{}a/{}v/{}vd/{}pt",
                            ps.nickname,
                            ps.kills,
                            ps.deaths,
                            ps.assists,
                            ps.vehicleKills,
                            ps.vehiclesDestroyed,
                            durationSec);
                } else {
                    log.warn("Статистика {} не сохранена (core не ответил)", ps.nickname);
                }
                log.info("{} earned {} XP and {} Coins", ps.nickname, xp, coins);
            } catch (Exception e) {
                log.error("Failed to save match data for {}: {}", ps.nickname, e.getMessage(), e);
            }
        }
    }

    /** Coins за матч по reward_config core; -1 — core не ответил. */
    private static long coinsFromCore(PlayerMatchStats ps, String winner, int durationSec) {
        try {
            JsonObject r = CoreApi.await(CoreApi.calculateRewards(
                    ps.uuid,
                    ps.team,
                    winner,
                    ps.kills,
                    ps.assists,
                    ps.vehicleKills,
                    ps.captures,
                    ps.revives,
                    0,
                    durationSec / 60));
            if (r != null && r.has("data"))
                return Math.max(0, r.getAsJsonObject("data").get("coins").getAsLong());
        } catch (RuntimeException e) {
            log.warn("Coins для {}: core ответил не так ({}), считаем локально", ps.nickname, e.toString());
            return -1;
        }
        log.warn("Coins для {} рассчитаны локально (core-service не ответил)", ps.nickname);
        return -1;
    }

    public static void scheduleServerShutdown(int delaySeconds) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            log.error("scheduleServerShutdown: no server!");
            return;
        }
        if (com.pigeostudios.pwp.warfare.server.MatchShutdown.returningToLobby()) {
            log.info("scheduleServerShutdown: возврат в лобби уже запланирован (победа) — второй таймер не нужен");
            return;
        }
        log.info("scheduleServerShutdown: scheduling in {}s", delaySeconds);
        new Thread(
                        () -> {
                            try {
                                log.info("Shutdown thread sleeping {}s...", delaySeconds);
                                Thread.sleep((long) delaySeconds * 1000L);
                                log.info("Shutdown delay complete, transferring players...");
                                server.execute(() -> {
                                    try {
                                        for (ServerPlayer player :
                                                server.getPlayerList().getPlayers()) {
                                            // Локальные игроки получают LAN-адрес лобби, внешние — домен
                                            String host = TransferHosts.resolveTransferHost(player);
                                            player.sendSystemMessage(
                                                    Component.translatable("pwpwarfare.match.return_to_lobby")
                                                            .withStyle(net.minecraft.ChatFormatting.YELLOW),
                                                    false);
                                            PacketHandler.INSTANCE.send(
                                                    PacketDistributor.PLAYER.with(() -> player),
                                                    new ConnectToServerPacket(host, WarfareConfig.LOBBY_PORT.get()));
                                        }
                                    } catch (Exception ex) {
                                        log.warn("Transfer failed, halting anyway: {}", ex.getMessage());
                                    }
                                });
                                // 2 с клиентам на переход — ждём ЗДЕСЬ, в фоновом потоке. Раньше
                                // Thread.sleep(2000) стоял внутри server.execute и вешал главный поток.
                                Thread.sleep(2000);
                                server.execute(() -> {
                                    try {
                                        server.halt(false);
                                    } catch (Exception ex) {
                                        log.error("Failed to halt server: {}", ex.getMessage());
                                    }
                                });
                            } catch (InterruptedException e) {
                                log.warn("Shutdown delay interrupted, halting immediately");
                                Thread.currentThread().interrupt();
                                try {
                                    server.halt(false);
                                } catch (Exception ignored) {
                                    log.warn("MatchStatsTracker.scheduleServerShutdown: исключение", ignored);
                                }
                            }
                        },
                        "PWPMatchShutdown")
                .start();
    }

    public long getStartedAt() {
        return startedAt;
    }

    public Map<String, PlayerMatchStats> getAllPlayers() {
        return players;
    }

    /** Награды игроку на экран победы (вызывается из фонового потока расчёта). */
    private static void sendRewards(String uuid, long xp, long coins, int assists) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        server.execute(() -> {
            try {
                ServerPlayer p = server.getPlayerList().getPlayer(java.util.UUID.fromString(uuid));
                if (p != null) {
                    // канал pwpwarfare (здешний импорт PacketHandler — канал core-client для переброса)
                    com.pigeostudios.pwp.warfare.network.PacketHandler.INSTANCE.send(
                            PacketDistributor.PLAYER.with(() -> p), new RewardPackets.MatchRewards(xp, coins, assists));
                }
            } catch (IllegalArgumentException e) {
                log.warn("Награды: некорректный uuid {}", uuid);
            }
        });
    }
}
