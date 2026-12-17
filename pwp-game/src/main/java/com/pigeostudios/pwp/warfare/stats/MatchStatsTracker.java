package com.pigeostudios.pwp.warfare.stats;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.match.HealCredit;
import com.pigeostudios.pwp.warfare.match.ScoreRules;
import com.pigeostudios.pwp.warfare.match.ScoreRules.Category;
import com.pigeostudios.pwp.warfare.match.TeamPlay;
import com.pigeostudios.pwp.warfare.match.XpRules;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.core.CoreApi;
import com.pwp.api.time.GameClock;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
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
    /** В матче участвовали болванчики: без записи их статистики в core не пишется ничего. */
    private boolean testMatch;
    /** Пишется ли тестовый матч (с болванчиками) целиком — настройка вкладки «Боты», снята на момент итогов. */
    private boolean saveBots;
    /** uuid болванчиков этого матча: в сохранение и награды не идут. */
    private final java.util.Set<String> botIds = new java.util.HashSet<>();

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
        this.testMatch = false;
        this.botIds.clear();
        resetTeamPlay();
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

        if (com.pwp.api.bot.Bots.isBot(player)) {
            testMatch = true;
            botIds.add(uuid);
        }

        return players.computeIfAbsent(uuid, k -> {
            PlayerMatchStats s = new PlayerMatchStats(uuid, nickname, team);
            s.role = WarfareData.of(player).getString(WarfareKeys.CURRENT_KIT);
            s.squadId = WarfareData.of(player).getInt(WarfareKeys.SQUAD_ID);
            s.wasSquadLeader = WarfareData.of(player).getBoolean(WarfareKeys.IS_SQUAD_LEADER);
            return s;
        });
    }

    /** Болванчика убрали: из табло и итогов тоже. */
    public void forget(String uuid) {
        // статистика болванчиков пишется — его вклад остаётся в матче, как у вышедшего человека
        if (!com.pigeostudios.pwp.warfare.bots.BotService.settings().saveStats()) players.remove(uuid);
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
        // помощь в уничтожении: били эту машину за 30 с до гибели (не добивший, не своя команда)
        long now = GameClock.serverTicks(destroyer.server);
        for (String helper : vehicleHits.assistants(vehicle.getStringUUID(), vTeam, destroyer.getStringUUID(), now)) {
            credit(destroyer.server, helper, Category.VEHICLE_ASSIST, h -> h.vehicleAssists++);
        }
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

    // ====== командная игра (фича 1 AAS): когда засчитывать — TeamPlay, очки — ScoreRules ======

    private TeamPlay.Once fobOnce = new TeamPlay.Once();
    private TeamPlay.Cooldown rallyCd = new TeamPlay.Cooldown(TeamPlay.RALLY_COOLDOWN);
    private TeamPlay.Spawns spawns = new TeamPlay.Spawns();
    private TeamPlay.Attackers attackers = new TeamPlay.Attackers();
    private TeamPlay.DefendClock defend = new TeamPlay.DefendClock();
    private TeamPlay.Rides rides = new TeamPlay.Rides();
    private TeamPlay.VehicleHits vehicleHits = new TeamPlay.VehicleHits();
    /** Здоровье отмеченных машин на прошлом опросе — урон видно по его падению ({@link #pollVehicleDamage}). */
    private final Map<UUID, Float> vehicleHealth = new HashMap<>();

    private void resetTeamPlay() {
        fobOnce = new TeamPlay.Once();
        rallyCd = new TeamPlay.Cooldown(TeamPlay.RALLY_COOLDOWN);
        spawns = new TeamPlay.Spawns();
        attackers = new TeamPlay.Attackers();
        defend = new TeamPlay.DefendClock();
        rides = new TeamPlay.Rides();
        vehicleHits = new TeamPlay.VehicleHits();
        vehicleHealth.clear();
    }

    /** Счётчик игрока по uuid (+1) и плашка «+XP», если он в сети; вышедшему — без плашки. */
    private void credit(
            MinecraftServer server, String uuid, Category c, java.util.function.Consumer<PlayerMatchStats> inc) {
        if (!active || uuid == null || uuid.isEmpty()) return;
        ServerPlayer p = null;
        try {
            p = server == null ? null : server.getPlayerList().getPlayer(UUID.fromString(uuid));
        } catch (IllegalArgumentException e) {
            log.warn("Командная игра: некорректный uuid {}", uuid);
            return;
        }
        PlayerMatchStats s = p != null ? getOrCreate(p) : players.get(uuid);
        if (s == null) return;
        inc.accept(s);
        award(p, s, c);
    }

    /** Свой ФОБ достроен: строителю (и поставившему радио) — раз на место и игрока. */
    public void recordFobBuilt(MinecraftServer server, String uuid, String place) {
        if (!active || !fobOnce.first(place + "|" + uuid)) return;
        credit(server, uuid, Category.FOB_BUILT, s -> s.fobsBuilt++);
    }

    /** Поставил ралли — не чаще раза в 2 минуты. */
    public void recordRallyPlaced(ServerPlayer p) {
        if (!active || p == null || !rallyCd.take(p.getStringUUID(), GameClock.serverTicks(p.server))) return;
        credit(p.server, p.getStringUUID(), Category.RALLY_PLACED, s -> s.ralliesPlaced++);
    }

    /** Союзник появился на ФОБе/ралли {@code ownerUuid}: владельцу очко (не за себя, раз в 30 с с игрока). */
    public void recordSpawnOn(ServerPlayer spawner, String ownerUuid) {
        if (!active || spawner == null) return;
        if (!spawns.credit(ownerUuid, spawner.getStringUUID(), GameClock.serverTicks(spawner.server))) return;
        credit(spawner.server, ownerUuid, Category.SPAWN_ON, s -> s.spawnsOn++);
    }

    /** Ключ постройки для учёта атакующих: измерение и блок. */
    public static String structureKey(Level level, BlockPos pos) {
        return level.dimension().location() + "|" + pos.asLong();
    }

    /** Кто-то бьёт ФОБ или ралли (взрыв, пуля, подкоп лопатой, руками) — запомнить последнего. */
    public void recordStructureHit(Level level, BlockPos pos, ServerPlayer attacker) {
        if (!active || attacker == null || attacker.getTeam() == null) return;
        attackers.hit(
                structureKey(level, pos),
                attacker.getStringUUID(),
                attacker.getTeam().getName(),
                GameClock.serverTicks(attacker.server));
    }

    /** ФОБ (или ралли) команды {@code ownerTeam} погиб не от своего разбора: последнему врагу — очки. */
    public void recordStructureKilled(Level level, BlockPos pos, String ownerTeam, boolean fob) {
        MinecraftServer server = level.getServer();
        if (!active || server == null) return;
        String killer = attackers.killer(structureKey(level, pos), ownerTeam, GameClock.serverTicks(server));
        if (killer == null) return;
        if (fob) credit(server, killer, Category.FOB_KILL, s -> s.fobKills++);
        else credit(server, killer, Category.RALLY_KILL, s -> s.rallyKills++);
    }

    /** Свою постройку разобрали свои — память об атакующих не нужна. */
    public void forgetStructure(Level level, BlockPos pos) {
        attackers.forget(structureKey(level, pos));
    }

    /** Сел в технику PWP: точка посадки пассажира. */
    public void recordBoard(ServerPlayer passenger) {
        if (!active || passenger == null) return;
        rides.board(passenger.getStringUUID(), passenger.getX(), passenger.getZ());
    }

    /** Вышел из техники: водителю очко за подвоз, если высадил далеко от посадки. */
    public void recordExit(ServerPlayer passenger, ServerPlayer driver) {
        if (!active || passenger == null) return;
        boolean sameTeam = driver != null
                && passenger.getTeam() != null
                && passenger.getTeam().isAlliedTo(driver.getTeam());
        String d = driver == null ? null : driver.getStringUUID();
        long now = GameClock.serverTicks(passenger.server);
        if (rides.exit(passenger.getStringUUID(), d, sameTeam, passenger.getX(), passenger.getZ(), now)) {
            credit(passenger.server, d, Category.TRANSPORT, s -> s.transports++);
        }
    }

    /**
     * Раз в 10 тиков: урон по отмеченной технике — по падению здоровья и последнему источнику урона машины
     * ({@code DamageOwner}); нужен для «помощи в уничтожении». Миксина в SBW нет.
     */
    void pollVehicleDamage(MinecraftServer server) {
        ServerLevel level = server.overworld();
        WarfareWorldData data = WarfareWorldData.get(level);
        long now = GameClock.serverTicks(server);
        java.util.Set<UUID> alive = new java.util.HashSet<>();
        for (WarfareWorldData.VehicleRecord r : data.vehicles.markedVehicles) {
            if ("Mine".equals(r.type)) continue;
            Entity v = level.getEntity(r.uuid);
            if (v == null || !v.isAlive()) continue;
            alive.add(r.uuid);
            float hp = vehicleHp(v);
            Float was = vehicleHealth.put(r.uuid, hp);
            if (was == null || hp >= was) continue;
            ServerPlayer culprit = lastCulprit(v, server);
            if (culprit != null && culprit.getTeam() != null) {
                vehicleHits.hit(
                        v.getStringUUID(),
                        culprit.getStringUUID(),
                        culprit.getTeam().getName(),
                        now);
            }
        }
        vehicleHealth.keySet().retainAll(alive);
    }

    private static float vehicleHp(Entity v) {
        if (v instanceof com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity sbw) return sbw.getHealth();
        return Float.MAX_VALUE;
    }

    /** getLastDamageSource по классу машины — поиск метода раз на класс, не на каждый опрос (null — метода нет). */
    private static final ClassValue<java.lang.reflect.Method> LAST_DAMAGE_SOURCE = new ClassValue<>() {
        @Override
        protected java.lang.reflect.Method computeValue(Class<?> type) {
            try {
                return type.getMethod("getLastDamageSource");
            } catch (NoSuchMethodException e) {
                return null;
            }
        }
    };

    private static ServerPlayer lastCulprit(Entity v, MinecraftServer server) {
        try {
            java.lang.reflect.Method getter = LAST_DAMAGE_SOURCE.get(v.getClass());
            // как раньше getMethod: нет метода — то же исключение в тот же журнал
            if (getter == null) {
                throw new NoSuchMethodException(v.getClass().getName() + ".getLastDamageSource()");
            }
            Object src = getter.invoke(v);
            if (src instanceof net.minecraft.world.damagesource.DamageSource ds) {
                return com.pigeostudios.pwp.warfare.util.DamageOwner.of(ds, server);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            com.pwp.api.util.LogOnce.warn(log, "MatchStatsTracker:lastCulprit", "Источник урона машины: исключение", e);
        }
        return null;
    }

    /**
     * Раз в секунду: защита своей точки под угрозой (на точке своей команды есть живой враг) — каждые 30 с без
     * простоя дают очко ({@link TeamPlay.DefendClock}).
     */
    private void defendTick(MinecraftServer server, long nowSec) {
        ServerLevel level = server.overworld();
        WarfareWorldData data = WarfareWorldData.get(level);
        if (!data.match.isGameStarted || data.match.isPaused) return;
        for (WarfareWorldData.CapturePoint point : data.match.capturePoints) {
            String owner = point.owner;
            if (owner == null || owner.equals("NEUTRAL")) continue;
            List<ServerPlayer> in = new ArrayList<>();
            boolean enemy = false;
            for (ServerPlayer p : level.getEntitiesOfClass(ServerPlayer.class, point.area)) {
                if (!p.isAlive() || p.isSpectator() || p.getTeam() == null || !point.isInside(p.position())) continue;
                if (WarfareData.of(p).getBoolean(WarfareKeys.IS_DOWNED)) continue;
                if (p.getTeam().getName().equalsIgnoreCase(owner)) in.add(p);
                else enemy = true;
            }
            for (ServerPlayer p : in) {
                if (defend.tick(p.getStringUUID(), nowSec, enemy, p.getX(), p.getZ(), p.getYRot(), p.getXRot())) {
                    credit(server, p.getStringUUID(), Category.DEFEND, s -> s.defends++);
                }
            }
        }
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
        if (t % 10 == 0) pollVehicleDamage(server);
        if (t % 20 == 0) defendTick(server, t / 20);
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
    public static final int END_SCREEN_SECONDS = com.pwp.api.lobby.MatchStopTiming.END_SCREEN_SECONDS;

    /** Итоги матча уже подведены в этом процессе (матч = сервер): страховка {@link MatchStatsEvents} не подхватывает бой. */
    private static volatile boolean finalizedOnce;

    public static boolean finalizedOnce() {
        return finalizedOnce;
    }

    public void finalizeMatch(String winner, int blueScore, int redScore) {
        if (!active) return;
        saveBots = com.pigeostudios.pwp.warfare.bots.BotService.settings().saveStats();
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
            if (!saveBots && botIds.contains(ps.uuid)) continue;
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
            // праздничные события: болванчикам валюты и наград нет (core HolidayService.applyMatch)
            p.addProperty("bot", botIds.contains(ps.uuid));
            // командная игра, серия, лидерство (03.12): core пишет в match_players — начисления по записи матча
            // (задания, праздничная валюта) читают их оттуда; старый core лишние поля пропускает
            addTeamPlay(p, ps);
            p.addProperty("bestKillStreak", ps.bestKillStreak);
            p.addProperty("ledSquad", ps.ledSquad);
            // ранги ролей (фича 9 AAS): секунды живым на ролях, ключ без фракции; ботам рангов нет
            if (!botIds.contains(ps.uuid)) {
                JsonObject rs = new JsonObject();
                java.util.Map<String, Long> merged = new java.util.LinkedHashMap<>();
                ps.roleTime.all().forEach((kit, secs) -> {
                    String role = com.pwp.api.progress.RoleRank.roleKey(kit);
                    if (!role.isEmpty()) merged.merge(role, secs, Long::sum);
                });
                merged.forEach(rs::addProperty);
                p.add("roleSeconds", rs);
            }
            playersArr.add(p);
        }
        match.add("players", playersArr);

        // Сохранение результатов — в фоне: десятки HTTP-запросов не должны блокировать тик.
        // Экземпляр трекера после reset() больше не меняется, поэтому читать players из потока безопасно.
        final String winnerTeam = winner;
        // итоги на экран (вклад по категориям, лучшие по ролям, отсчёт) — снимок на главном потоке, отправка из
        // фонового потока через server.execute: экран итогов открывается раньше (пакет победы — следом за этим)
        final Map<String, String> summaries = MatchSummary.build(this.players.values(), winner, END_SCREEN_SECONDS);
        // бонус «вместе» (друг, клан или пати в отряде) — по кэшам связей онлайна, на главном потоке
        final Map<String, Integer> together = TogetherBonus.compute(this.players.values(), botIds);
        Thread saver = new Thread(
                () -> {
                    MatchSummary.send(summaries);
                    persistResults(match, winnerTeam, durationSec, together);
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
    private void persistResults(JsonObject match, String winner, int durationSec, Map<String, Integer> together) {
        // матч с болванчиками — как без core: награды на экран, ничего не сохраняется
        boolean core = CoreApi.isConfigured() && (!testMatch || saveBots);
        Map<String, long[]> rewards = new HashMap<>();
        // Coins всех игроков запрашиваем разом и ждём с общим сроком: по одному подряд зависший core держал
        // экран наград до 5 с на каждого игрока
        Map<String, java.util.concurrent.CompletableFuture<JsonObject>> coinCalls = new HashMap<>();
        if (core) {
            for (PlayerMatchStats ps : this.players.values()) {
                if (!saveBots && botIds.contains(ps.uuid)) continue;
                coinCalls.put(ps.uuid, coinsCall(ps, winner, durationSec));
            }
        }
        long coinDeadline = com.pwp.api.time.GameClock.realMillis() + 8_000;
        for (PlayerMatchStats ps : this.players.values()) {
            if (!saveBots && botIds.contains(ps.uuid)) continue;
            boolean isWin = ps.team.equals(winner);
            int score = ps.score();
            long base = XpRules.matchXp(score, durationSec / 60, isWin);
            long xp = com.pwp.api.social.FriendRules.withBonus(base, together.getOrDefault(ps.uuid, 0));
            if (xp > base) sendTogether(ps.uuid, (int) (xp - base));
            long coins = core ? coinsFromCore(coinCalls.get(ps.uuid), coinDeadline) : -1;
            if (coins < 0) coins = XpRules.fallbackCoins(score, isWin);
            rewards.put(ps.uuid, new long[] {xp, coins});
            sendRewards(ps.uuid, xp, coins, ps.assists);
        }
        if (!core) {
            log.info(
                    testMatch
                            ? "Тестовый матч (были болванчики) — матч и статистика не сохраняются (награды показаны)"
                            : "Core API не настроен — матч и статистика не сохраняются (награды показаны)");
            for (var reward : rewards.entrySet()) MatchSummary.sendOffline(reward.getKey(), reward.getValue()[0]);
            return;
        }
        log.info("Saving match result to Core API...");
        // болванчики должны быть в БД игроков раньше матча с их участием
        for (PlayerMatchStats ps : this.players.values()) {
            if (botIds.contains(ps.uuid)) CoreApi.await(CoreApi.registerPlayer(ps.uuid, ps.nickname));
        }
        // ключ повтора на этот матч: core не ответил — повторяем, и повтор не задвоит запись и награды (Idempotency)
        String run = "m-" + java.util.UUID.randomUUID();
        CoreApi.Retry retry = new CoreApi.Retry(20_000); // меньше экрана итогов (MatchStopTiming.END_SCREEN_SECONDS)
        JsonObject response = retry.await(() -> CoreApi.saveMatch(match, run + ":match"));
        if (CoreApi.isSuccess(response)) log.info("Match saved successfully");
        else if (response != null) log.warn("Core rejected match result: {}", response);
        else log.warn("Could not save match result (Core API may be down)");
        // задания недели и «Основатель» начисляет core при записи матча (этап 6): ответ — по игрокам
        JsonObject questsByPlayer = MatchSummary.questsByPlayer(response);
        JsonObject eventByPlayer = MatchSummary.eventByPlayer(response);
        // разминка и стрельбище в статистику игрока не идут (XP, Coins и задания — идут)
        boolean countStats =
                com.pwp.api.progress.StatModes.counts(match.get("mode").getAsString());

        for (PlayerMatchStats ps : this.players.values()) {
            try {
                boolean isWin = ps.team.equals(winner);
                long xp = rewards.get(ps.uuid)[0];
                long coins = rewards.get(ps.uuid)[1];
                JsonObject xpResp = xp > 0
                        ? retry.await(() -> CoreApi.addXp(ps.uuid, xp, "MATCH", run + ":" + ps.uuid + ":xp"))
                        : null;
                if (coins > 0) {
                    retry.await(
                            () -> CoreApi.addCurrency(ps.uuid, coins, "MATCH_REWARD", run + ":" + ps.uuid + ":coins"));
                }
                // уровень «было → стало» и задания — на экран итогов (этап 5–6)
                MatchSummary.sendProgress(ps.uuid, xp, xpResp, questsByPlayer, eventByPlayer);
                CoreApi.await(CoreApi.checkRank(ps.uuid));
                log.info("{} earned {} XP and {} Coins", ps.nickname, xp, coins);
                if (!countStats) continue;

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
                addTeamPlay(statsDelta, ps);
                JsonObject saveResult =
                        retry.await(() -> CoreApi.saveStats(ps.uuid, statsDelta, run + ":" + ps.uuid + ":stats"));
                if (CoreApi.isSuccess(saveResult)) {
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
            } catch (Exception e) {
                log.error("Failed to save match data for {}: {}", ps.nickname, e.getMessage(), e);
            }
        }
    }

    /**
     * Счётчики командной игры игрока ({@link PlayerMatchStats}: стройка, ФОБы, ралли, спавны на своём, разрушенное
     * вражеское, защита, подвоз, помощь по технике) — одинаковые ключи в записи матча и в накопительной статистике core
     * (поля {@code MatchPlayer}/{@code PlayerStats}).
     */
    static void addTeamPlay(JsonObject o, PlayerMatchStats ps) {
        o.addProperty("buildTicks", ps.buildTicks);
        o.addProperty("fobsBuilt", ps.fobsBuilt);
        o.addProperty("ralliesPlaced", ps.ralliesPlaced);
        o.addProperty("spawnsOn", ps.spawnsOn);
        o.addProperty("fobKills", ps.fobKills);
        o.addProperty("rallyKills", ps.rallyKills);
        o.addProperty("defends", ps.defends);
        o.addProperty("transports", ps.transports);
        o.addProperty("vehicleAssists", ps.vehicleAssists);
    }

    /** Запрос Coins за матч по reward_config core. */
    private static java.util.concurrent.CompletableFuture<JsonObject> coinsCall(
            PlayerMatchStats ps, String winner, int durationSec) {
        return CoreApi.calculateRewards(
                ps.uuid,
                ps.team,
                winner,
                ps.kills,
                ps.assists,
                ps.vehicleKills,
                ps.captures,
                ps.revives,
                0,
                durationSec / 60);
    }

    /** Coins из ответа core к сроку {@code deadline}; -1 — нет ответа. Только фоновый поток. */
    private static long coinsFromCore(java.util.concurrent.CompletableFuture<JsonObject> call, long deadline) {
        if (call == null) return -1;
        try {
            long left = Math.max(1, deadline - com.pwp.api.time.GameClock.realMillis());
            JsonObject r = call.get(left, java.util.concurrent.TimeUnit.MILLISECONDS);
            if (r != null && r.has("data"))
                return Math.max(0, r.getAsJsonObject("data").get("coins").getAsLong());
        } catch (java.util.concurrent.TimeoutException e) {
            log.warn("Coins: core-service не ответил к сроку, считаем локально");
            return -1;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return -1;
        } catch (java.util.concurrent.ExecutionException | RuntimeException e) {
            log.warn("Coins: core ответил не так ({}), считаем локально", e.toString());
            return -1;
        }
        log.warn("Coins рассчитаны локально (core-service не ответил)");
        return -1;
    }

    /**
     * Возврат всех в лобби и остановка сервера через {@code delaySeconds} — один механизм на все пути
     * ({@link com.pigeostudios.pwp.warfare.server.MatchShutdown}: тики главного потока, перенос, через 2 с halt).
     * Раньше здесь был свой поток {@code PWPMatchShutdown}, и после победы шли два таймера.
     */
    public static void scheduleServerShutdown(int delaySeconds) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            log.error("scheduleServerShutdown: no server!");
            return;
        }
        if (com.pigeostudios.pwp.warfare.server.MatchShutdown.returningToLobby()) {
            log.info("scheduleServerShutdown: возврат в лобби уже запланирован");
            return;
        }
        log.info("scheduleServerShutdown: возврат в лобби через {} с", delaySeconds);
        com.pigeostudios.pwp.warfare.server.MatchShutdown.schedule(server, delaySeconds * 20);
    }

    public long getStartedAt() {
        return startedAt;
    }

    public Map<String, PlayerMatchStats> getAllPlayers() {
        return players;
    }

    /** Награды игроку на экран победы (вызывается из фонового потока расчёта). */
    /** Плашка «+N XP · вместе» — бонус за отряд с другом, кланом или пати. */
    private static void sendTogether(String uuid, int xp) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        server.execute(() -> {
            try {
                ServerPlayer p = server.getPlayerList().getPlayer(java.util.UUID.fromString(uuid));
                if (p != null)
                    com.pigeostudios.pwp.warfare.network.PacketHandler.INSTANCE.send(
                            PacketDistributor.PLAYER.with(() -> p),
                            new RewardPackets.XpGain(xp, "pwpwarfare.xp.reason.together"));
            } catch (IllegalArgumentException e) {
                log.warn("Бонус «вместе»: некорректный uuid {}", uuid);
            }
        });
    }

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
