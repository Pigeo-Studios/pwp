package com.pigeostudios.sbwchunkload.api;

import com.pigeostudios.sbwchunkload.classifier.ProjectileClassifier;
import com.pigeostudios.sbwchunkload.classifier.ProjectileProfile;
import com.pigeostudios.sbwchunkload.config.ChunkLoadingConfig;
import com.pigeostudios.sbwchunkload.corridor.ChunkCorridor;
import com.pigeostudios.sbwchunkload.corridor.ChunkRasterizer;
import com.pigeostudios.sbwchunkload.scheduler.TimingWheel;
import com.pigeostudios.sbwchunkload.state.ProjectileState;
import com.pigeostudios.sbwchunkload.ticket.ChunkTicketManager;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Публичный API трекинга снарядов. Единственные обязанности:
 * register / unregister / update. Никаких тикетов, никаких instanceof,
 * никакой логики чанков — всё делегируется подсистемам.
 *
 * API для сторонних модов: любой мод может зарегистрировать свои снаряды
 * без миксинов — register(entity) с автоклассификацией или
 * register(entity, profile) с явным профилем.
 *
 * Поток: регистрация приходит из Forge EntityJoinLevelEvent (server thread);
 * API публичный — внутренние мапы конкурентные.
 */
@Mod.EventBusSubscriber(modid = "sbwchunkload", bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ProjectileTracker {

    private static final Logger LOGGER = LogManager.getLogger("sbwchunkload");

    /** UUID -> state. Numeric entity IDs are only unique inside one level. */
    private static final ConcurrentMap<UUID, ProjectileState> TRACKED = new ConcurrentHashMap<>();

    /** Расписание обновлений: 1 бакет в тик, снаряды сами говорят «через N тиков». */
    private static final TimingWheel WHEEL = new TimingWheel();

    private static int cleanupCounter = 0;

    /**
     * True once everything was released after the master switch went off.
     * 2.4.0 called releaseAll() on EVERY tick while disabled (a snapshot of
     * every ticket cache per dimension, 20 times a second); now it runs once.
     */
    private static boolean releasedWhileDisabled = false;

    private static final AtomicLong UPDATES_PROCESSED = new AtomicLong();
    private static final AtomicLong UPDATES_SKIPPED = new AtomicLong();
    private static final AtomicLong REMOVALS = new AtomicLong();
    private static final AtomicLong LIMIT_SKIPS = new AtomicLong();
    private static final AtomicLong DROPPED_BORDER = new AtomicLong();
    private static final AtomicLong DROPPED_DISTANCE = new AtomicLong();
    private static final AtomicLong DROPPED_AGE = new AtomicLong();
    private static final AtomicLong DROPPED_STATIONARY = new AtomicLong();
    private static final AtomicLong REGISTRATIONS = new AtomicLong();

    /** Last tracked projectile, shown by /sbwcl status ("did it ever see one?"). */
    private static volatile String lastProjectileName;

    private static volatile int lastProjectileTick = Integer.MIN_VALUE / 2;

    /** Причины снятия снаряда с трекинга (для debug). */
    private enum DropCause {
        NONE,
        REMOVED,
        DISABLED,
        BORDER,
        DISTANCE,
        AGE,
        STATIONARY
    }

    private ProjectileTracker() {}

    // ===== Публичный API =====

    /** Регистрирует снаряд с автоматической классификацией профиля. */
    public static void register(Entity entity) {
        if (entity == null) return;
        ProjectileClassifier.Kind kind = ProjectileClassifier.kindOf(entity);
        // Vanilla arrows, snowballs and other unrelated projectiles are not tracked.
        if (kind == ProjectileClassifier.Kind.UNSUPPORTED) return;
        if (!ProjectileClassifier.isEnabled(kind)) return;
        register(entity, ProjectileClassifier.profile(entity, kind));
    }

    /**
     * Регистрирует снаряд с явным профилем (для сторонних модов, чьи
     * сущности не наследуют известные базовые классы).
     */
    public static void register(Entity entity, ProjectileProfile profile) {
        if (!ChunkLoadingConfig.ENABLED.get()) return;
        if (entity == null || profile == null) return;
        if (!(entity.level() instanceof ServerLevel serverLevel)) return;
        if (profile == ProjectileProfile.STATIC) return;
        MinecraftServer server = serverLevel.getServer();
        // Тикеты ванили (DistanceManager) не потокобезопасны: вызов публичного
        // API с чужого потока переносится на серверный поток.
        if (!server.isSameThread()) {
            server.execute(() -> register(entity, profile));
            return;
        }
        int tick = server.getTickCount();
        ProjectileState existing = TRACKED.get(entity.getUUID());
        if (existing != null) {
            Entity old = existing.entityRef().get();
            // Смена измерения: ваниль добавляет копию с тем же UUID в новый мир
            // ДО удаления старой. Раньше копия молча не трекалась (UUID занят), а
            // уход старой снимал трек — снаряд за порталом летел без чанков.
            if (old == entity || (old != null && !old.isRemoved() && old.level() == entity.level())) return;
            drop(existing, tick, DropCause.REMOVED);
        }

        // Защита от спама: лимит одновременно трекаемых снарядов.
        if (TRACKED.size() >= ChunkLoadingConfig.MAX_TRACKED_PROJECTILES.get()) {
            LIMIT_SKIPS.incrementAndGet();
            return;
        }

        ProjectileState state = new ProjectileState(entity, serverLevel, profile, tick);
        if (TRACKED.putIfAbsent(entity.getUUID(), state) != null) return;
        REGISTRATIONS.incrementAndGet();
        lastProjectileName = simpleName(entity);
        lastProjectileTick = tick;
        // Немедленный первый коридор: пуля может умереть раньше первого
        // расписания, а ракете прогревать путь вперёд выгодно уже со спавна.
        update(state, serverLevel, tick, true);
        scheduleNext(state, profile, tick);
    }

    /**
     * Снимает снаряд с трекинга (вызывается и при смерти сущности). Снимается
     * только состояние ЭТОЙ сущности: у копии после смены измерения тот же UUID.
     */
    public static void unregister(Entity entity) {
        if (entity == null || TRACKED.isEmpty()) return;
        ProjectileState state = TRACKED.get(entity.getUUID());
        if (state == null) return;
        Entity owner = state.entityRef().get();
        if (owner != null && owner != entity) return;
        MinecraftServer server = state.level().getServer();
        if (!server.isSameThread()) {
            server.execute(() -> unregister(entity));
            return;
        }
        if (TRACKED.remove(state.entityUuid(), state)) {
            releaseCorridor(state, server.getTickCount());
            REMOVALS.incrementAndGet();
        }
    }

    // ===== Цикл =====

    /**
     * Единственная точка входа для снарядов, добавленных в мир. Forge
     * вызывает это событие на сервере для любого addFreshEntity, включая
     * SBW, TaCZ, PointBlank и их аддоны. Клиентская сторона игнорируется.
     */
    // LOWEST: отменённый чужим слушателем вход сюда не доходит (Forge не
    // доставляет отменённые события), иначе трек держал бы чанки «призрака».
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        Level level = event.getLevel();
        if (!(level instanceof ServerLevel)) return;
        Entity entity = event.getEntity();
        if (entity.level() != level) return;
        if (!ProjectileClassifier.isPotentialProjectile(entity)) return;
        register(entity);
    }

    /**
     * Releases the corridor as soon as an entity leaves the level (death,
     * dimension change, chunk unload) instead of waiting for the next update.
     */
    @SubscribeEvent
    public static void onEntityLeaveLevel(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel)) return;
        unregister(event.getEntity());
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;

        int tick = event.getServer().getTickCount();
        if (++cleanupCounter >= 100) {
            cleanupCounter = 0;
            for (ServerLevel level : event.getServer().getAllLevels()) {
                ChunkTicketManager.of(level).cleanup(tick);
            }
        }

        if (tick % 200 == 0 && ChunkLoadingConfig.DEBUG.get()) {
            LOGGER.info(
                    "[sbwchunkload] tracked={} scheduled={} processed={} skipped={} removals={} "
                            + "limitSkips={} dropped(border/distance/age/stationary)={}/{}/{}/{}",
                    TRACKED.size(),
                    WHEEL.scheduledCount(),
                    UPDATES_PROCESSED.get(),
                    UPDATES_SKIPPED.get(),
                    REMOVALS.get(),
                    LIMIT_SKIPS.get(),
                    DROPPED_BORDER.get(),
                    DROPPED_DISTANCE.get(),
                    DROPPED_AGE.get(),
                    DROPPED_STATIONARY.get());
        }

        if (!ChunkLoadingConfig.ENABLED.get()) {
            if (!releasedWhileDisabled) {
                releaseAll(event.getServer());
                releasedWhileDisabled = true;
            }
            return;
        }
        releasedWhileDisabled = false;

        // Обрабатываем ровно один бакет: только те снаряды, которым пора.
        var bucket = WHEEL.bucketFor(tick);
        ProjectileState state;
        while ((state = bucket.poll()) != null) {
            // Состояние уже снято (перерегистрация/мусорный дубль) — пропуск.
            if (TRACKED.get(state.entityUuid()) != state) continue;

            Entity entity = state.entityRef().get();
            // !isAddedToWorld — вход отменён слушателем, который сработал после
            // нашего (тот же приоритет): сущности нет в мире, а скорость у неё
            // «вечная» — стационарный детект её не снял бы до maxTrackAge.
            if (entity == null || entity.isRemoved() || !entity.isAddedToWorld() || entity.level().isClientSide) {
                drop(state, tick, DropCause.REMOVED);
                continue;
            }
            // Per-integration toggles also stop already-running projectiles.
            if (!ProjectileClassifier.isEnabled(entity)) {
                drop(state, tick, DropCause.DISABLED);
                continue;
            }
            if (entity.level() instanceof ServerLevel serverLevel) {
                DropCause cause = checkLimits(state, entity, serverLevel, tick);
                if (cause != DropCause.NONE) {
                    drop(state, tick, cause);
                    continue;
                }
                update(state, serverLevel, tick, false);
            }
            scheduleNext(state, state.profile(), tick);
        }
    }

    /**
     * Сервер остановлен: статика не должна держать миры и сущности прошлой
     * сессии (одиночная игра поднимает сервер заново в том же JVM). Тикеты не
     * снимаем — их менеджер чанков уже закрыт.
     */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        TRACKED.clear();
        WHEEL.clear();
        releasedWhileDisabled = false;
        cleanupCounter = 0;
    }

    /**
     * Emergency release used by the command layer when the master switch is
     * turned off: drops tracking AND removes every vanilla ticket this mod
     * placed in every loaded dimension, so chunks really unload even if a
     * tracking entry was lost. Server thread only.
     */
    public static void releaseAll(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            ChunkTicketManager.of(level).releaseAllTickets(level);
        }
        TRACKED.clear();
        WHEEL.clear();
    }

    // ===== Внутренняя логика =====

    /**
     * Проверяет лимиты трекинга. Стационарный детект мутирует state
     * (счётчик подряд идущих нулевых скоростей), остальные — read-only.
     */
    private static DropCause checkLimits(ProjectileState state, Entity entity, ServerLevel level, int tick) {
        Vec3 pos = entity.position();

        // World border: снаряд за границей мира — трек не нужен (чанки за
        // границей всё равно не грузятся, снаряд там замирает как раньше).
        if (!level.getWorldBorder().isWithinBounds(pos.x, pos.z)) {
            return DropCause.BORDER;
        }

        // Лимит дальности от точки спавна (по XZ).
        double dx = pos.x - state.spawnPos().x;
        double dz = pos.z - state.spawnPos().z;
        double maxDist = ChunkLoadingConfig.MAX_TRACK_DISTANCE_BLOCKS.get(); // int -> double
        if (dx * dx + dz * dz > maxDist * maxDist) {
            return DropCause.DISTANCE;
        }

        // Лимит времени жизни трека.
        if (tick - state.spawnTick() > ChunkLoadingConfig.MAX_TRACK_AGE_TICKS.get()) {
            return DropCause.AGE;
        }

        // Stationary detection prevents landed grenades and stuck rockets
        // from keeping a chunk ticket alive indefinitely.
        if (entity.getDeltaMovement().lengthSqr() < 0.0001) {
            int stationary = state.stationaryTicks() + 1;
            state.setStationaryTicks(stationary);
            if (stationary >= ChunkLoadingConfig.STATIONARY_THRESHOLD.get()) {
                return DropCause.STATIONARY;
            }
        } else {
            state.setStationaryTicks(0);
        }
        return DropCause.NONE;
    }

    /** Снимает снаряд: тикеты коридора отпускаются, state удаляется. */
    private static void drop(ProjectileState state, int tick, DropCause cause) {
        releaseCorridor(state, tick);
        TRACKED.remove(state.entityUuid(), state);
        REMOVALS.incrementAndGet();
        switch (cause) {
            case BORDER -> DROPPED_BORDER.incrementAndGet();
            case DISTANCE -> DROPPED_DISTANCE.incrementAndGet();
            case AGE -> DROPPED_AGE.incrementAndGet();
            case STATIONARY -> DROPPED_STATIONARY.incrementAndGet();
            default -> {}
        }
    }

    private static void update(ProjectileState state, ServerLevel level, int tick, boolean force) {
        Entity entity = state.entityRef().get();
        if (entity == null) return;

        long currentChunk = entity.chunkPosition().toLong();
        Vec3 velocity = entity.getDeltaMovement();
        Vec3 position = entity.position();
        double speed = velocity.length();

        ChunkTicketManager ticketManager = state.ticketManager();

        // Smart-update: пересчёт коридора только если что-то реально
        // изменилось. Иначе — простое продление существующих тикетов.
        boolean needsRecalc = force
                || currentChunk != state.lastChunk()
                || !ChunkCorridor.contains(state.corridor(), currentChunk) // снаряд вылетел из коридора
                || speedChanged(speed, state.lastVelocity().length())
                || directionChanged(state.lastVelocity(), velocity);

        if (!needsRecalc) {
            // Ничего не изменилось: продлить тикеты текущего коридора
            // (дедуп продлений внутри TicketManager, refCount не трогаем).
            state.setHeld(ticketManager.applyCorridor(level, state.held(), state.corridor(), tick));
            UPDATES_SKIPPED.incrementAndGet();
            state.updateSnapshot(currentChunk, velocity);
            return;
        }
        UPDATES_PROCESSED.incrementAndGet();

        long[] newCorridor = buildCorridor(state, position, velocity, speed, tick);
        state.setHeld(ticketManager.applyCorridor(level, state.held(), newCorridor, tick));
        state.setCorridor(newCorridor);
        state.updateSnapshot(currentChunk, velocity);
    }

    /** Коридор от текущей позиции до упреждённой точки. */
    private static long[] buildCorridor(ProjectileState state, Vec3 position, Vec3 velocity, double speed, int tick) {
        Vec3 target;
        if (speed < 0.01) {
            // Не движется (бомба в первые тики) — держим текущий чанк.
            target = position;
        } else {
            int lookahead = lookahead(state.profile(), speed);
            target = position.add(velocity.scale(lookahead / speed)); // == normalize().scale(), one Vec3 less
        }
        return ChunkRasterizer.buildCorridor(position, target, ChunkLoadingConfig.CORRIDOR_WIDTH.get());
    }

    /**
     * Упреждение по профилю: с adaptiveLookahead — скорость x интервал x
     * predictionMultiplier, зажатое в [minimumLookahead, maximumLookahead];
     * без него — база LOOKAHEAD_BLOCKS (не выше профильного максимума).
     */
    private static int lookahead(ProjectileProfile profile, double speed) {
        int max = profile.maximumLookahead();
        if (!ChunkLoadingConfig.ADAPTIVE_LOOKAHEAD.get()) {
            return Math.min(ChunkLoadingConfig.LOOKAHEAD_BLOCKS.get(), max);
        }
        int adaptive =
                (int) Math.ceil(speed * profile.refreshInterval() * ChunkLoadingConfig.PREDICTION_MULTIPLIER.get());
        return Math.max(profile.minimumLookahead(), Math.min(adaptive, max));
    }

    private static boolean speedChanged(double newSpeed, double oldSpeed) {
        return Math.abs(newSpeed - oldSpeed) / Math.max(0.1, oldSpeed) > 0.10;
    }

    private static boolean directionChanged(Vec3 oldVelocity, Vec3 newVelocity) {
        double oldSqr = oldVelocity.lengthSqr();
        double newSqr = newVelocity.lengthSqr();
        if (oldSqr < 0.0001 || newSqr < 0.0001) {
            return oldSqr != newSqr;
        }
        // cos = a.b / (|a||b|) without allocating two normalized vectors.
        double cos = oldVelocity.dot(newVelocity) / Math.sqrt(oldSqr * newSqr);
        // Угол > 20 градусов (cos < cos(20°) ~ 0.94)
        return cos < 0.94;
    }

    private static void releaseCorridor(ProjectileState state, int tick) {
        long[] held = state.held();
        if (held.length == 0) return;
        state.setHeld(new long[0]);
        state.ticketManager().releaseAll(state.level(), held, tick);
    }

    private static void scheduleNext(ProjectileState state, ProjectileProfile profile, int tick) {
        WHEEL.schedule(state, profile.refreshInterval(), tick);
    }

    // ===== Статистика для debug =====

    /** Copy of the currently tracked projectile states (tester tools, server thread). */
    public static List<ProjectileState> trackedSnapshot() {
        return new ArrayList<>(TRACKED.values());
    }

    /** Resets every counter shown by /sbwcl stats (tracking itself is untouched). */
    public static void resetStats() {
        UPDATES_PROCESSED.set(0);
        UPDATES_SKIPPED.set(0);
        REMOVALS.set(0);
        LIMIT_SKIPS.set(0);
        DROPPED_BORDER.set(0);
        DROPPED_DISTANCE.set(0);
        DROPPED_AGE.set(0);
        DROPPED_STATIONARY.set(0);
        REGISTRATIONS.set(0);
    }

    public static int trackedCount() {
        return TRACKED.size();
    }

    public static int scheduledCount() {
        return WHEEL.scheduledCount();
    }

    public static long updatesProcessed() {
        return UPDATES_PROCESSED.get();
    }

    public static long updatesSkipped() {
        return UPDATES_SKIPPED.get();
    }

    public static long removals() {
        return REMOVALS.get();
    }

    public static long limitSkips() {
        return LIMIT_SKIPS.get();
    }

    public static long droppedBorder() {
        return DROPPED_BORDER.get();
    }

    public static long droppedDistance() {
        return DROPPED_DISTANCE.get();
    }

    public static long droppedAge() {
        return DROPPED_AGE.get();
    }

    public static long droppedStationary() {
        return DROPPED_STATIONARY.get();
    }

    /** Total number of projectiles accepted for tracking since server start. */
    public static long totalRegistered() {
        return REGISTRATIONS.get();
    }

    /** Simple class name of the last tracked projectile, or {@code null}. */
    public static String lastProjectileName() {
        return lastProjectileName;
    }

    /** Server tick of the last tracked projectile (may be far in the past). */
    public static int lastProjectileTick() {
        return lastProjectileTick;
    }

    private static String simpleName(Entity entity) {
        String name = entity.getClass().getSimpleName();
        if (name == null || name.isEmpty()) {
            name = entity.getType().toString();
        }
        return name;
    }
}
