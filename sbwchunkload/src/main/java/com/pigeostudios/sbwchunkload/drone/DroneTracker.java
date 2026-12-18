package com.pigeostudios.sbwchunkload.drone;

import com.atsuishio.superbwarfare.entity.vehicle.DroneEntity;
import com.pigeostudios.sbwchunkload.config.ChunkLoadingConfig;
import com.pigeostudios.sbwchunkload.corridor.ChunkRasterizer;
import com.pigeostudios.sbwchunkload.ticket.ChunkTicketManager;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Трекер дронов PWP поверх 2.4.x. Отдельный путь от снарядов: дроны — медленные
 * сущности, но без чанк-тикетов связь (uncomplicated-fpv FPV/Mavic, дроны PWP и
 * любые наследники SBW {@link DroneEntity}) «молча умирает» на границе прогруза —
 * дрон замирает в непрогруженном чанке, управление пропадает.
 *
 * <p>Тот же {@link ChunkTicketManager} (уровень min(3, simulationDistance), свой
 * TicketType, refcount, world border, проверка isPositionEntityTicking) через
 * {@link ChunkTicketManager#applyCorridor}: дрон держит ровно те чанки, на которые
 * взял ссылку, и отпускает только их. Здесь только правила «когда и куда»:</p>
 * <ul>
 *   <li>Регистрация — Forge {@link EntityJoinLevelEvent} (без миксина), снятие —
 *       {@link EntityLeaveLevelEvent}; страховочный скан уровня раз в секунду
 *       подхватывает дрон, взлетевший после снятия по grace.</li>
 *   <li>Трек, пока дрон в воздухе или под управлением: лежащая «тушка» не держит
 *       чанки дольше {@link #GROUND_GRACE_UPDATES} обновлений (анти-абьюз).</li>
 *   <li>Упреждение по скорости; у зависшего дрона — по направлению взгляда.</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = "sbwchunkload", bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class DroneTracker {

    /** Интервал страховочного скана уровней (поиск дронов), в тиках. За 1 с дрон
     *  пролетает не больше ~40 блоков — в пределах прогруза игрока. */
    private static final int SCAN_INTERVAL_TICKS = 20;

    /** Grace для дрона на земле без управления: столько обновлений (по
     *  drone.interval тиков) трек держится — канальный деплой PWP (дрон стоит
     *  на земле до взлёта) не рвёт трек, а лежащая «тушка» не держит чанки. */
    private static final int GROUND_GRACE_UPDATES = 10;

    /** Grace для дрона в воздухе, чей оператор вышел или мёртв: дольше, чем pwp-fpv ждёт до обрыва связи
     *  (100 тиков), чтобы дрон успел упасть в прогруженных чанках; потом тикеты отпускаются. */
    private static final int ORPHAN_GRACE_UPDATES = 30;

    private static final long[] EMPTY = new long[0];

    /** Все живые дроны серверных миров (независимо от трека): ведётся Join/Leave, чтобы
     *  страховочный скан не обходил все сущности уровня. */
    private static final Set<Entity> ALL_DRONES = ConcurrentHashMap.newKeySet();

    /** entityId -> состояние дрона. */
    private static final ConcurrentMap<Integer, DroneTrackState> TRACKED = new ConcurrentHashMap<>();

    private static final Logger LOGGER = LogManager.getLogger("sbwchunkload");

    private DroneTracker() {}

    private static boolean enabled() {
        return ChunkLoadingConfig.ENABLED.get() && ChunkLoadingConfig.TRACK_DRONES.get();
    }

    /** Мгновенная регистрация дрона при появлении в мире (Forge-событие, не миксин). */
    // последним: вход, отменённый чужим слушателем, не регистрируем (иначе дрон навсегда в ALL_DRONES)
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (event.isCanceled()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Entity entity = event.getEntity();
        if (!(entity instanceof DroneEntity) || entity.level() != level) return;
        ALL_DRONES.add(entity);
        register(entity, level);
    }

    /** Дрон ушёл из мира (уничтожен, выгружен, сменил измерение) — тикеты отпускаются сразу. */
    @SubscribeEvent
    public static void onEntityLeaveLevel(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel)) return;
        Entity entity = event.getEntity();
        if (!(entity instanceof DroneEntity)) return;
        ALL_DRONES.remove(entity);
        DroneTrackState state = TRACKED.remove(entity.getId());
        if (state != null) {
            release(state, entity.getServer() != null ? entity.getServer().getTickCount() : 0);
        }
    }

    /** Публично для сторонних модов: дрон, появившийся в обход событий. */
    public static void register(Entity entity, ServerLevel level) {
        if (entity == null || !enabled()) return;
        if (TRACKED.containsKey(entity.getId())) return;
        if (TRACKED.size() >= ChunkLoadingConfig.MAX_TRACKED_DRONES.get()) return;
        TRACKED.put(entity.getId(), new DroneTrackState(entity, level));
        if (ChunkLoadingConfig.DEBUG.get()) {
            LOGGER.info(
                    "[sbwchunkload] drone #{} tracked at {} {} {}",
                    entity.getId(),
                    (int) entity.getX(),
                    (int) entity.getY(),
                    (int) entity.getZ());
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        int tick = event.getServer().getTickCount();
        if (!enabled()) {
            if (!TRACKED.isEmpty()) {
                TRACKED.values().forEach(state -> release(state, tick));
                TRACKED.clear();
            }
            return;
        }
        if (tick % SCAN_INTERVAL_TICKS == 0) discover();
        if (tick % ChunkLoadingConfig.DRONE_INTERVAL.get() != 0) return;

        TRACKED.entrySet().removeIf(entry -> {
            DroneTrackState state = entry.getValue();
            ServerLevel level = state.level();
            Entity entity = level.getEntity(state.entityId());
            if (!(entity instanceof DroneEntity) || entity.isRemoved()) {
                release(state, tick);
                return true;
            }
            // Контролируемый дрон трекается всегда; бесхозный на земле или брошенный оператором — только grace.
            // UUID оператора разбирается один раз за обновление (раньше — дважды: isControlled + isOrphan).
            UUID controller = controllerId(entity);
            boolean controlled = isOperatorOnline(entity, controller);
            boolean orphan = controller != null && !controlled;
            boolean onGround = entity.onGround();
            if (!controlled && (onGround || orphan)) {
                int grace = onGround ? GROUND_GRACE_UPDATES : ORPHAN_GRACE_UPDATES;
                if (state.groundTicks() >= grace) {
                    release(state, tick);
                    return true;
                }
                state.incrementGroundTicks();
            } else {
                state.resetGroundTicks();
            }
            update(state, entity, tick);
            return false;
        });
    }

    /** Страховочный скан: дроны в воздухе, ещё не в треке (например, взлёт после grace). Идёт по набору
     *  дронов из Join/Leave, а не по всем сущностям уровня. */
    private static void discover() {
        int limit = ChunkLoadingConfig.MAX_TRACKED_DRONES.get();
        if (TRACKED.size() >= limit) return;
        for (Entity entity : ALL_DRONES) {
            if (TRACKED.size() >= limit) return;
            // !isAddedToWorld — вход отменён слушателем после нашего: в мир дрон не попал,
            // Leave для него не придёт — иначе висел бы тут вечно (и каждую секунду в треке).
            if (entity.isRemoved() || !entity.isAddedToWorld()) {
                ALL_DRONES.remove(entity);
                continue;
            }
            if (TRACKED.containsKey(entity.getId()) || !(entity.level() instanceof ServerLevel level)) continue;
            UUID controller = controllerId(entity);
            boolean controlled = isOperatorOnline(entity, controller);
            boolean orphan = controller != null && !controlled;
            if ((!entity.onGround() || controlled) && !orphan) {
                register(entity, level);
            }
        }
    }

    private static void update(DroneTrackState state, Entity entity, int tick) {
        Vec3 position = entity.position();
        Vec3 direction = entity.getDeltaMovement();
        double speed = direction.length();
        direction = speed < 0.05 ? entity.getForward() : direction.normalize();
        // Адаптивное упреждение: дрон летит до 2 блоков/тик, за интервал
        // drone.interval пролетает до 20 блоков — фиксированных 16 не хватает.
        int interval = ChunkLoadingConfig.DRONE_INTERVAL.get();
        int lookahead = Math.max(ChunkLoadingConfig.DRONE_LOOKAHEAD.get(), (int) Math.ceil(speed * interval * 1.5));
        Vec3 target = position.add(direction.scale(lookahead));

        long[] corridor = ChunkRasterizer.buildCorridor(position, target, 1);
        state.setHeld(state.ticketManager().applyCorridor(state.level(), state.held(), corridor, tick));
    }

    /** Дрон под управлением: CONTROLLER — игрок, и он в сети и жив (вышедший/мёртвый оператор чанки не держит). */
    private static boolean isOperatorOnline(Entity entity, UUID controller) {
        if (controller == null || entity.getServer() == null) return false;
        ServerPlayer operator = entity.getServer().getPlayerList().getPlayer(controller);
        return operator != null && operator.isAlive();
    }

    /** UUID игрока из {@link DroneEntity#CONTROLLER}; {@code null} — «none»/«undefined»/пусто. */
    private static UUID controllerId(Entity entity) {
        if (!(entity instanceof DroneEntity de)) return null;
        String c = de.getEntityData().get(DroneEntity.CONTROLLER);
        if (c == null || c.length() != 36) return null;
        try {
            return UUID.fromString(c);
        } catch (IllegalArgumentException e) {
            LOGGER.debug("[sbwchunkload] drone #{}: controller is not a UUID: {}", entity.getId(), c);
            return null;
        }
    }

    private static void release(DroneTrackState state, int tick) {
        long[] held = state.held();
        if (held.length > 0) {
            state.ticketManager().releaseAll(state.level(), held, tick);
        }
        state.setHeld(EMPTY);
    }

    /** Сервер остановлен: не держать сущности и миры прошлой сессии (одиночная игра — тот же JVM). */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        TRACKED.clear();
        ALL_DRONES.clear();
    }

    // ===== Статистика =====

    public static int trackedCount() {
        return TRACKED.size();
    }

    /** Чанки, которые сейчас держат дроны (для отладки). */
    public static long[] heldChunks(Level level) {
        return TRACKED.values().stream()
                .filter(s -> s.level() == level)
                .flatMapToLong(s -> Arrays.stream(s.held()))
                .distinct()
                .toArray();
    }
}
