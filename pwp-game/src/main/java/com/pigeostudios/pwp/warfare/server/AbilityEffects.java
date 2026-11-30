package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.match.UavPath;
import com.pwp.api.util.LogOnce;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Звук и вид способностей командира (как в Squad их слышно и видно обеим сторонам): над районом разведки кружит
 * «Шахед-136» из uncomplicated-fpv с гулом мотора — враг слышит и может его сбить (тогда разведка заканчивается);
 * авиаудар — рёв штурмовика на заходе; сброс снабжения — вертолёт над точкой; артиллерия — свист снаряда перед
 * разрывом. Остальные звуки — из SBW; без этих модов способности работают молча.
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class AbilityEffects {
    private static final Logger LOG = LoggerFactory.getLogger(AbilityEffects.class);

    /** Шахед не запускаем ({@code launch}): запущенный сам летит к цели и взрывается. Крутим его по маршруту сами. */
    private static final ResourceLocation DRONE = new ResourceLocation("uncomplicatedfpv", "shahed136");

    private static final ResourceLocation DRONE_SOUND = new ResourceLocation("uncomplicatedfpv", "shahed136_engine");
    private static final ResourceLocation JET_SOUND = new ResourceLocation("superbwarfare", "a_10a_engine");
    private static final ResourceLocation HELI_SOUND = new ResourceLocation("superbwarfare", "ah_6_engine");
    private static final ResourceLocation SHELL_SOUND = new ResourceLocation("superbwarfare", "shell_fly");

    /** Запись мотора длится ~62 с: повтор чуть раньше конца, чаще нельзя — копии накладываются. */
    private static final int DRONE_SOUND_EVERY = 20 * 60;

    /** Слышимость: громкость ×16 блоков. */
    private static final float DRONE_VOLUME = 8F, JET_VOLUME = 12F, HELI_VOLUME = 7F, SHELL_VOLUME = 4F;

    /** Дрон разведки: сущность, маршрут, до какого тика и что сделать, если сбили. */
    private static final class Uav {
        final Entity e;
        final UavPath path;
        final long until;
        final Runnable onShotDown;
        int t;

        Uav(Entity e, UavPath path, long until, Runnable onShotDown) {
            this.e = e;
            this.path = path;
            this.until = until;
            this.onShotDown = onShotDown;
        }
    }

    private static final List<Uav> UAVS = new ArrayList<>();

    private AbilityEffects() {}

    /** Дрон разведки над (x, z) до {@code untilTick}; сбили — {@code onShotDown} (снять разведку). */
    public static void uav(ServerLevel level, double x, double z, long nowTick, long untilTick, Runnable onShotDown) {
        // поверхность сканируется один раз при вылете, в полёте — только готовые точки
        UavPath path = UavPath.scan(
                x,
                z,
                level.random.nextDouble() * 2 * Math.PI,
                level.random.nextDouble() * 2 * Math.PI,
                (bx, bz) -> level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz));
        EntityType<?> type =
                ForgeRegistries.ENTITY_TYPES.containsKey(DRONE) ? ForgeRegistries.ENTITY_TYPES.getValue(DRONE) : null;
        Entity e = null;
        if (type != null && level.isLoaded(BlockPos.containing(x, 0, z))) {
            try {
                e = type.create(level);
                if (e != null) {
                    e.setNoGravity(true);
                    place(e, path, 0);
                    // над мейном врага зона стёрла бы его — и разведка считалась бы сбитой
                    WarfareData.of(e).putBoolean(WarfareKeys.MAIN_ZONE_EXEMPT, true);
                    level.addFreshEntity(e);
                    engine(level, e);
                }
            } catch (RuntimeException ex) {
                LogOnce.warn(LOG, "uav-drone", "Дрон разведки (Шахед) не создан", ex);
                e = null;
            }
        }
        UAVS.add(new Uav(e, path, untilTick - nowTick, onShotDown));
    }

    /** Поставить дрон в точку маршрута: нос по курсу, скорость — шаг до следующей (клиент ведёт по ней модель). */
    private static void place(Entity e, UavPath path, int t) {
        e.setDeltaMovement(path.x(t + 1) - path.x(t), path.y(t + 1) - path.y(t), path.z(t + 1) - path.z(t));
        e.setPos(path.x(t), path.y(t), path.z(t));
        e.setYRot(path.yaw(t));
        e.setXRot(path.pitch(t));
        e.hurtMarked = true;
    }

    /** Рёв штурмовика над точкой захода (высоко, слышно далеко). */
    public static void jet(ServerLevel level, double x, double y, double z) {
        play(level, JET_SOUND, x, y + 50, z, JET_VOLUME);
    }

    /** Вертолёт снабжения над точкой сброса. */
    public static void heli(ServerLevel level, double x, double y, double z) {
        play(level, HELI_SOUND, x, y + 30, z, HELI_VOLUME);
    }

    /** Свист снаряда над целью перед разрывом. */
    public static void shell(ServerLevel level, double x, double y, double z) {
        play(level, SHELL_SOUND, x, y + 15, z, SHELL_VOLUME);
    }

    /** Мотор привязан к самому дрону: летит вместе с ним и замолкает, когда тот сбит или убран. */
    private static void engine(ServerLevel level, Entity drone) {
        SoundEvent s = ForgeRegistries.SOUND_EVENTS.getValue(DRONE_SOUND);
        if (s == null) return;
        level.playSound(null, drone, s, SoundSource.HOSTILE, DRONE_VOLUME, 1F);
    }

    private static void play(ServerLevel level, ResourceLocation id, double x, double y, double z, float volume) {
        SoundEvent s = ForgeRegistries.SOUND_EVENTS.getValue(id);
        if (s == null) return;
        level.playSound(null, x, y, z, s, SoundSource.HOSTILE, volume, 1F);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || UAVS.isEmpty()) return;
        UAVS.removeIf(u -> {
            u.t++;
            boolean over = u.t >= u.until;
            if (u.e != null) {
                if (!u.e.isAlive() && !over) {
                    u.onShotDown.run(); // сбили — разведка заканчивается раньше
                    return true;
                }
                if (over) {
                    u.e.discard();
                    return true;
                }
                place(u.e, u.path, u.t);
                if (u.t % DRONE_SOUND_EVERY == 0 && u.e.level() instanceof ServerLevel sl) engine(sl, u.e);
            }
            return over;
        });
    }

    @SubscribeEvent
    public static void onStopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        UAVS.clear();
    }
}
