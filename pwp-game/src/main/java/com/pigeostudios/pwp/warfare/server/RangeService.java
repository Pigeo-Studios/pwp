package com.pigeostudios.pwp.warfare.server;

import com.google.gson.JsonObject;
import com.pigeostudios.pwp.warfare.WarfareMod;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.events.VehicleLossEvents;
import com.pigeostudios.pwp.warfare.layout.LayoutDerive;
import com.pigeostudios.pwp.warfare.layout.MapLayout;
import com.pigeostudios.pwp.warfare.layout.MapLayoutCodec;
import com.pigeostudios.pwp.warfare.layout.ModeLayout;
import com.pigeostudios.pwp.warfare.layout.Team;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.training.HitStreak;
import com.pigeostudios.pwp.warfare.training.LobbyRange;
import com.pigeostudios.pwp.warfare.training.RangeConfig;
import com.pigeostudios.pwp.warfare.training.RangeCourse;
import com.pigeostudios.pwp.warfare.training.RangeTargets;
import com.pigeostudios.pwp.warfare.util.DamageOwner;
import com.pigeostudios.pwp.warfare.util.Teams;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.match.GameModes;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.PlayerFeedback;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * «Стрельбище» (docs/VEHICLE_GUIDE.md): трасса вождения и мишени для наводчика. Раскладка — блок
 * {@code modes.training.range} в map_config ({@link RangeConfig}), без него — кольцо вокруг спавна и ряд мишеней к
 * врагу. Правила заезда — {@link RangeCourse}, движение мишеней — {@link RangeTargets}; здесь — тик, мир и пакеты.
 *
 * <p>Ничего не пишет ни в статистику, ни в core: время заезда уходит водителю ({@link RangePackets.Run}), лучшее
 * хранит клиент. Мишени — сущности без команды и без записи техники ({@code markedVehicles}): потеря тикетов, карта,
 * брошенная техника их не видят.
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class RangeService {
    private static final Logger LOG = LoggerFactory.getLogger(RangeService.class);
    /** Мишени ростовые — SBW. */
    static final String MOVING_TARGET_ID = "superbwarfare:target";
    /** Ключ мишеней стрельбища лобби (команд там нет). */
    static final String LOBBY = "LOBBY";
    /** Трасса проверяется раз в столько тиков. */
    private static final int COURSE_PERIOD = 2;
    /** Прочность корпусов-мишеней — раз в столько тиков (попадание → строка стрелку). */
    private static final int HULL_POLL = 5;
    /** Мишень пропала при загруженном чанке — ждать столько тиков, прежде чем ставить новую (сущности грузятся позже). */
    private static final long MISSING_GRACE = 60;

    private static final Map<String, RangeConfig.Team> TEAMS = new HashMap<>();
    private static final Map<UUID, RangeCourse.Run> RUNS = new HashMap<>();
    /** Кто в своей машине: 2 — за рулём (трасса + рубеж), 1 — в экипаже (только рубеж); нет записи — пешком. */
    private static final Map<UUID, Integer> CREW = new HashMap<>();

    private static final List<Target> TARGETS = new ArrayList<>();
    private static final Set<UUID> LIVE = new HashSet<>();
    /** Стрелок → серия попаданий: одна плашка на очередь, а не на каждую пулю ({@link HitStreak}). */
    private static final Map<UUID, HitStreak> STREAKS = new HashMap<>();

    private static boolean loaded;

    private RangeService() {}

    /** Мишень и её сущность. */
    static final class Target {
        final String team;
        final RangeTargets.Spec spec;
        UUID entity;
        long missingSince = -1;
        long respawnAt;
        float lastHp = -1;
        /** Сколько раз мишень ставилась: в лобби каждая новая — другая машина того же вида (другой фракции). */
        int spawns;

        Target(String team, RangeTargets.Spec spec) {
            this.team = team;
            this.spec = spec;
        }
    }

    // ================================================================ тик

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        MinecraftServer server = e.getServer();
        ServerLevel level = server.overworld();
        WarfareWorldData data = WarfareWorldData.get(level);
        boolean training = GameModes.isTraining(data.match.gameMode);
        // лобби (LobbyRangeService): пехотные мишени, корпуса и трасса танкодрома — без команд
        LobbyRange lobby = training ? null : LobbyRangeService.plan();
        if (!training && lobby == null) {
            if (loaded) reset(level);
            return;
        }
        if (data.match.isPaused) return;
        if (!loaded) {
            if (training) load(level, data);
            else loadLobby(level);
        }
        long now = GameClock.serverTicks(server);
        if (now % COURSE_PERIOD == 0) courses(level, data, now, training);
        targets(level, data, now);
        streaks(server, now);
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent e) {
        TEAMS.clear();
        RUNS.clear();
        CREW.clear();
        TARGETS.clear();
        LIVE.clear();
        STREAKS.clear();
        loaded = false;
    }

    /** Раскладка из map_config: свой блок {@code modes.training.range} или кольцо и ряд мишеней. */
    static void load(ServerLevel level, WarfareWorldData data) {
        loaded = true;
        JsonObject range = null;
        Map<Team, MapLayout.TeamSpawn> spawns = Map.of();
        Path path = WarfareMod.resolveMapConfigPath();
        if (path != null) {
            try {
                JsonObject root = new com.google.gson.Gson().fromJson(Files.readString(path), JsonObject.class);
                root.addProperty("mode", GameModes.TRAINING.id());
                JsonObject section = ModeLayout.section(root);
                if (section != null
                        && section.has("range")
                        && section.get("range").isJsonObject()) range = section.getAsJsonObject("range");
                spawns = LayoutDerive.resolve(
                                MapLayoutCodec.read(ModeLayout.apply(root)).layout())
                        .layout()
                        .spawns();
            } catch (Exception ex) {
                LOG.warn("Стрельбище: map_config не прочитан — трасса и мишени по умолчанию у спавна", ex);
            }
        }
        MapLayout.TeamSpawn blue = spawns.get(Team.BLUE);
        MapLayout.TeamSpawn red = spawns.get(Team.RED);
        if (blue == null || red == null) {
            LOG.warn("Стрельбище: у карты нет спавнов команд — трассы и мишеней не будет");
            return;
        }
        TEAMS.put("BLUE", RangeConfig.forTeam(range, "BLUE", blue.x(), blue.z(), red.x(), red.z()));
        TEAMS.put("RED", RangeConfig.forTeam(range, "RED", red.x(), red.z(), blue.x(), blue.z()));
        removeStale(level);
        for (var t : TEAMS.entrySet()) {
            for (RangeTargets.Spec s : t.getValue().targets()) TARGETS.add(new Target(t.getKey(), s));
        }
        LOG.info(
                "Стрельбище: трасса BLUE {} ворот, RED {} ворот, мишеней {} ({})",
                TEAMS.get("BLUE").course().gates().size(),
                TEAMS.get("RED").course().gates().size(),
                TARGETS.size(),
                range == null ? "по умолчанию" : "из map_config");
    }

    /** Лобби: пехотные стойки и движущиеся мишени, корпуса и трасса танкодрома ({@link LobbyRange}). */
    static void loadLobby(ServerLevel level) {
        loaded = true;
        removeStale(level);
        List<RangeTargets.Spec> hulls = LobbyRange.hullTargets(LobbyRangeService.layout());
        double[] fire = LobbyRange.tankFire();
        TEAMS.put(LOBBY, new RangeConfig.Team(LobbyRange.course(), hulls, fire[0], fire[1]));
        for (RangeTargets.Spec s : LobbyRange.infantryTargets()) TARGETS.add(new Target(LOBBY, s));
        for (RangeTargets.Spec s : hulls) TARGETS.add(new Target(LOBBY, s));
        LOG.info(
                "Стрельбище лобби: мишеней {}, ворот трассы {}, раскладка танкодрома {}",
                TARGETS.size(),
                LobbyRange.course().gates().size(),
                LobbyRangeService.layout());
    }

    /**
     * Лобби: мишени танкодрома — по раскладке {@code layout} (карточка «Стрельбище»). Прежние корпуса и машины в
     * воздухе убираются, новые встают в тот же тик; пехотные мишени и трасса не трогаются. Стрельбище ещё не
     * поднято — раскладку возьмёт {@link #loadLobby}.
     */
    static void setLobbyLayout(ServerLevel level, LobbyRange.Layout layout) {
        if (!loaded || !TEAMS.containsKey(LOBBY)) return;
        for (var it = TARGETS.iterator(); it.hasNext(); ) {
            Target t = it.next();
            if (!LOBBY.equals(t.team) || t.spec.kind() == RangeTargets.Kind.MOVING) continue;
            Entity en = t.entity == null ? null : level.getEntity(t.entity);
            if (en != null) removeTarget(en);
            it.remove();
        }
        List<RangeTargets.Spec> hulls = LobbyRange.hullTargets(layout);
        RangeConfig.Team old = TEAMS.get(LOBBY);
        TEAMS.put(LOBBY, new RangeConfig.Team(old.course(), hulls, old.fireX(), old.fireZ()));
        for (RangeTargets.Spec s : hulls) TARGETS.add(new Target(LOBBY, s));
    }

    /** Сохранённые прошлым запуском мишени — убрать: их заменят новые. */
    private static void removeStale(ServerLevel level) {
        List<Entity> stale = new ArrayList<>();
        for (Entity en : level.getAllEntities()) {
            if (WarfareData.of(en).getBoolean(WarfareKeys.RANGE_TARGET)) stale.add(en);
        }
        stale.forEach(RangeService::removeTarget);
    }

    /** Режим сменился — мишени убрать, заезды забыть. */
    static void reset(ServerLevel level) {
        for (Target t : TARGETS) {
            Entity en = t.entity == null ? null : level.getEntity(t.entity);
            if (en != null) removeTarget(en);
        }
        onStopped(null);
    }

    // ================================================================ трасса

    private static void courses(ServerLevel level, WarfareWorldData data, long now, boolean training) {
        for (ServerPlayer p : level.players()) {
            RangeConfig.Team cfg = TEAMS.get(training ? Teams.of(p) : LOBBY);
            if (cfg == null) continue;
            Entity root = p.getVehicle() == null ? null : p.getVehicle().getRootVehicle();
            // своя машина: в матче — машина PWP, в лобби — машина танкодрома
            boolean crew = root != null
                    && (training
                            ? WarfareData.of(root).contains(WarfareKeys.VEHICLE_TEAM)
                            : LobbyRangeService.isVehicle(root));
            boolean driving = crew && root.getFirstPassenger() == p;
            UUID id = p.getUUID();
            RangeCourse.Run run = RUNS.computeIfAbsent(id, k -> new RangeCourse.Run());
            // водителю — трасса и рубеж, экипажу — только рубеж (куда ехать стрелять), пешему — ничего
            int state = driving ? 2 : crew ? 1 : 0;
            Integer was = state == 0 ? CREW.remove(id) : CREW.put(id, state);
            if (was == null ? state != 0 : was != state) {
                if (state == 0) sendCourse(p, new RangeCourse(List.of()), "", Float.NaN, Float.NaN);
                else
                    sendCourse(
                            p,
                            driving ? cfg.course() : new RangeCourse(List.of()),
                            category(p, root),
                            (float) cfg.fireX(),
                            (float) cfg.fireZ());
            }
            RangeCourse.Step step = cfg.course().update(run, p.getX(), p.getZ(), now, driving);
            if (step.event() == RangeCourse.Event.NONE) continue;
            int next = Math.min(run.next(), cfg.course().gates().size() - 1);
            RangeCourse.Gate g = cfg.course().gates().get(Math.max(0, next));
            PacketHandler.INSTANCE.send(
                    net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> p),
                    new RangePackets.Run(
                            (byte) step.event().ordinal(),
                            (byte) step.gate(),
                            (byte) cfg.course().gates().size(),
                            (int) Math.min(Integer.MAX_VALUE, step.elapsed()),
                            (float) g.x(),
                            (float) g.z(),
                            (float) g.r(),
                            driving ? category(p, root) : ""));
        }
    }

    private static String category(ServerPlayer p, Entity vehicle) {
        if (vehicle == null) return "";
        if (LobbyRangeService.isVehicle(vehicle)) return LobbyRangeService.kind(vehicle);
        return VehicleActionService.category(p, vehicle);
    }

    private static void sendCourse(ServerPlayer p, RangeCourse course, String category, float fireX, float fireZ) {
        int n = course.gates().size();
        float[] xs = new float[n];
        float[] zs = new float[n];
        float[] rs = new float[n];
        for (int i = 0; i < n; i++) {
            RangeCourse.Gate g = course.gates().get(i);
            xs[i] = (float) g.x();
            zs[i] = (float) g.z();
            rs[i] = (float) g.r();
        }
        PacketHandler.INSTANCE.send(
                net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> p),
                new RangePackets.Course(xs, zs, rs, category == null ? "" : category, fireX, fireZ));
    }

    // ================================================================ мишени

    private static void targets(ServerLevel level, WarfareWorldData data, long now) {
        LIVE.clear();
        for (Target t : TARGETS) {
            Entity en = t.entity == null ? null : level.getEntity(t.entity);
            if (en != null) LIVE.add(en.getUUID());
            double[] at = RangeTargets.positionAt(t.spec, now);
            BlockPos pos = BlockPos.containing(at[0], 0, at[1]);
            if (en == null || en.isRemoved()) {
                // чанк не загружен — сущность просто не видна, ставить новую нельзя (будут две)
                if (!level.hasChunkAt(pos)) {
                    t.missingSince = -1;
                    continue;
                }
                if (t.missingSince < 0) t.missingSince = now;
                if (t.entity != null && now - t.missingSince < MISSING_GRACE) continue;
                if (now < t.respawnAt) continue;
                Entity spawned = spawn(level, data, t, at);
                t.entity = spawned == null ? null : spawned.getUUID();
                t.missingSince = -1;
                t.lastHp = -1;
                // не создаётся (нет машины в пуле) — не пытаться каждый тик
                if (spawned == null) t.respawnAt = now + RangeTargets.RESPAWN_TICKS;
                else LIVE.add(spawned.getUUID());
                continue;
            }
            t.missingSince = -1;
            if (t.spec.kind() == RangeTargets.Kind.MOVING) {
                moveTarget(level, en, t.spec, at, now);
                continue;
            }
            if (t.spec.kind() == RangeTargets.Kind.AIR) holdInAir(level, en, t.spec, at, now);
            if (now % HULL_POLL == 0) pollHull(level, en, t, now);
        }
    }

    private static Entity spawn(ServerLevel level, WarfareWorldData data, Target t, double[] at) {
        String id;
        String skin = "";
        if (t.spec.kind() == RangeTargets.Kind.MOVING) {
            id = MOVING_TARGET_ID;
        } else {
            // лобби — машины всех фракций (LobbyRangeService), каждая новая — другая; матч — пул врага
            var veh = LOBBY.equals(t.team)
                    ? LobbyRangeService.hullFor(t.spec.vehicle(), t.spawns++)
                    : pickHull(
                            "BLUE".equals(t.team)
                                    ? data.vehicles.redFactionVehicles
                                    : data.vehicles.blueFactionVehicles,
                            t.spec.vehicle(),
                            0);
            if (veh == null) return null;
            id = veh.vehicleId;
            skin = veh.skin == null ? "" : veh.skin;
        }
        ResourceLocation rl = ResourceLocation.tryParse(id == null ? "" : id.trim());
        EntityType<?> type = rl == null ? null : ForgeRegistries.ENTITY_TYPES.getValue(rl);
        Entity en = type == null ? null : type.create(level);
        if (en == null) {
            LOG.warn("Стрельбище: мишень «{}» не создаётся", id);
            return null;
        }
        int y = surface(level, at[0], at[1]);
        double lift =
                switch (t.spec.kind()) {
                    case HULL -> 0.5;
                    case AIR -> t.spec.height();
                    case MOVING -> 0.0;
                };
        float yaw = facing(t.spec, at, GameClock.serverTicks(level.getServer()));
        en.moveTo(at[0], y + lift, at[1], yaw, 0F);
        en.setYHeadRot(yaw);
        // в воздухе держит holdInAir; сбитая — падает (setNoGravity(false) там же)
        if (t.spec.kind() == RangeTargets.Kind.AIR) en.setNoGravity(true);
        WarfareData d = WarfareData.of(en);
        d.putBoolean(WarfareKeys.RANGE_TARGET, true);
        d.putBoolean(WarfareKeys.MAIN_ZONE_EXEMPT, true);
        if (!skin.isBlank()) VehicleSpawning.applySkin(en, skin);
        LIVE.add(en.getUUID());
        level.addFreshEntity(en);
        return en;
    }

    /**
     * Машина пула нужной категории: из подходящих — {@code variant}-я по кругу (по имени). Пусто — любая наземная;
     * нет нужной наземной — любая наземная пула. Авиация ({@code HELI_*}, {@code CAS_*}) — только авиация того же
     * вида, иначе любая воздушная; нет ни одной — null (наземная в воздухе не висит).
     */
    static com.pigeostudios.pwp.warfare.data.FactionVehicleData pickHull(
            Map<String, com.pigeostudios.pwp.warfare.data.FactionVehicleData> pool, String category, int variant) {
        boolean air = com.pigeostudios.pwp.warfare.vehicles.VehicleCategory.isAir(category);
        List<com.pigeostudios.pwp.warfare.data.FactionVehicleData> exact = new ArrayList<>();
        List<com.pigeostudios.pwp.warfare.data.FactionVehicleData> any = new ArrayList<>();
        for (var name : new java.util.TreeSet<>(pool.keySet())) {
            var v = pool.get(name);
            String c = v.category == null ? "" : v.category.toUpperCase(Locale.ROOT);
            if (c.equals("SUPPLY") || com.pigeostudios.pwp.warfare.vehicles.VehicleCategory.isAir(c) != air) continue;
            if (!category.isBlank() && c.equalsIgnoreCase(category)) exact.add(v);
            any.add(v);
        }
        List<com.pigeostudios.pwp.warfare.data.FactionVehicleData> from = exact.isEmpty() ? any : exact;
        if (from.isEmpty()) return null;
        return from.get(Math.floorMod(variant, from.size()));
    }

    /** Куда смотрит мишень в {@code now}: задан yaw — туда, иначе по ходу. */
    private static float facing(RangeTargets.Spec s, double[] at, long now) {
        double[] next = RangeTargets.positionAt(s, now + 1);
        return s.facing(next[0] - at[0], next[1] - at[1]);
    }

    /**
     * Машина в воздухе: каждый тик — на своё место пути на высоте {@link RangeTargets.Spec#height()} (без пилота она
     * падает, винты не держат). Подбитую не держим — пусть падает, её уберёт {@link #pollHull}.
     */
    private static void holdInAir(ServerLevel level, Entity en, RangeTargets.Spec s, double[] at, long now) {
        if (VehicleLossEvents.isWreck(en)) {
            en.setNoGravity(false);
            return;
        }
        float yaw = facing(s, at, now);
        en.setNoGravity(true);
        en.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        en.moveTo(at[0], surface(level, at[0], at[1]) + s.height(), at[1], yaw, 0F);
        en.setYHeadRot(yaw);
        en.fallDistance = 0;
    }

    private static void moveTarget(ServerLevel level, Entity en, RangeTargets.Spec s, double[] at, long now) {
        float yaw = facing(s, at, now);
        en.moveTo(at[0], surface(level, at[0], at[1]), at[1], yaw, 0F);
        en.setYHeadRot(yaw);
    }

    private static void pollHull(ServerLevel level, Entity en, Target t, long now) {
        if (VehicleLossEvents.isWreck(en)) {
            if (t.respawnAt == 0) {
                t.respawnAt = now + RangeTargets.RESPAWN_TICKS;
                ServerPlayer shooter = lastShooter(level, en);
                if (shooter != null) {
                    PlayerFeedback.info(
                            shooter,
                            "pwpwarfare.range.destroyed",
                            distance(shooter, en),
                            RangeTargets.RESPAWN_TICKS / 20);
                    // хвост серии попаданий не перебивает «Цель уничтожена»
                    HitStreak s = STREAKS.get(shooter.getUUID());
                    if (s != null) s.shown(now);
                }
            }
            if (now >= t.respawnAt) {
                removeTarget(en);
                t.entity = null;
            }
            return;
        }
        float hp = health(en);
        if (t.lastHp >= 0 && hp < t.lastHp - 0.5F) {
            ServerPlayer shooter = lastShooter(level, en);
            if (shooter != null) streakHit(shooter, en, Math.round(t.lastHp - hp), now);
        }
        t.lastHp = hp;
        t.respawnAt = 0;
    }

    private static int distance(ServerPlayer shooter, Entity target) {
        return RangeTargets.roundedDistance(shooter.position().distanceTo(target.position()));
    }

    private static float health(Entity en) {
        if (en instanceof com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity v) return v.getHealth();
        return 0F;
    }

    private static ServerPlayer lastShooter(ServerLevel level, Entity en) {
        try {
            Object src = en.getClass().getMethod("getLastDamageSource").invoke(en);
            if (src instanceof net.minecraft.world.damagesource.DamageSource ds)
                return DamageOwner.of(ds, level.getServer());
        } catch (ReflectiveOperationException | RuntimeException ex) {
            com.pwp.api.util.LogOnce.warn(LOG, "RangeService:shooter", "Стрельбище: кто попал — исключение", ex);
        }
        return null;
    }

    private static int surface(ServerLevel level, double x, double z) {
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z));
    }

    private static void removeTarget(Entity en) {
        en.ejectPassengers();
        VehicleActionService.removeQuietly(en);
    }

    // ================================================================ события

    /** Ростовая мишень: попадание — строка стрелку с дальностью (звук попадания SBW играет сам). */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onHurt(LivingHurtEvent e) {
        if (e.getEntity().level().isClientSide()) return;
        if (!WarfareData.of(e.getEntity()).getBoolean(WarfareKeys.RANGE_TARGET)) return;
        ServerPlayer shooter = DamageOwner.of(e.getSource(), e.getEntity().getServer());
        if (shooter != null) streakHit(shooter, e.getEntity(), 0, GameClock.serverTicks(shooter.getServer()));
    }

    // ================================================================ плашки попаданий

    private static void streakHit(ServerPlayer shooter, Entity target, int damage, long now) {
        HitStreak s = STREAKS.computeIfAbsent(shooter.getUUID(), k -> new HitStreak());
        s.hit(now, distance(shooter, target), damage);
        if (s.due(now)) show(shooter, s, now);
    }

    /** Хвост очереди (попадание под паузой плашки) — показать, когда пауза прошла; кончившиеся серии — забыть. */
    private static void streaks(MinecraftServer server, long now) {
        if (STREAKS.isEmpty()) return;
        for (var it = STREAKS.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            HitStreak s = e.getValue();
            if (s.due(now)) {
                ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
                if (p != null) show(p, s, now);
                else s.shown(now);
            }
            if (s.idle(now)) it.remove();
        }
    }

    private static void show(ServerPlayer p, HitStreak s, long now) {
        s.shown(now);
        if (s.hits() <= 1) {
            if (s.damage() > 0) PlayerFeedback.info(p, "pwpwarfare.range.hit_hull", s.distance(), s.damage());
            else PlayerFeedback.info(p, "pwpwarfare.range.hit", s.distance());
        } else if (s.damage() > 0) {
            PlayerFeedback.info(p, "pwpwarfare.range.hits_hull", s.hits(), s.distance(), s.damage());
        } else {
            PlayerFeedback.info(p, "pwpwarfare.range.hits", s.hits(), s.distance());
        }
    }

    /** В мишень не садятся (это корпус для стрельбы, а не машина). */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMount(EntityMountEvent e) {
        if (!e.isMounting() || e.getLevel().isClientSide()) return;
        if (!WarfareData.of(e.getEntityBeingMounted()).getBoolean(WarfareKeys.RANGE_TARGET)) return;
        e.setCanceled(true);
        if (e.getEntityMounting() instanceof ServerPlayer p) PlayerFeedback.deny(p, "pwpwarfare.range.no_mount");
    }

    /** Сохранённая мишень, которой уже нет в списке (перезапуск, замена), — не пускать в мир: иначе две. */
    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent e) {
        if (e.getLevel().isClientSide() || !loaded) return;
        Entity en = e.getEntity();
        if (!WarfareData.of(en).getBoolean(WarfareKeys.RANGE_TARGET)) return;
        if (!LIVE.contains(en.getUUID()) && !isTracked(en.getUUID())) e.setCanceled(true);
    }

    private static boolean isTracked(UUID id) {
        for (Target t : TARGETS) if (id.equals(t.entity)) return true;
        return false;
    }
}
