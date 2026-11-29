package com.pigeostudios.pwp.warfare.server;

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
 * дрон SBW с гулом мотора — враг слышит и может его сбить (тогда разведка заканчивается); авиаудар — рёв штурмовика
 * на заходе; сброс снабжения — вертолёт над точкой; артиллерия — свист снаряда перед разрывом. Звуки и дрон — из SBW,
 * без него способности работают молча, как раньше.
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class AbilityEffects {
    private static final Logger LOG = LoggerFactory.getLogger(AbilityEffects.class);

    private static final ResourceLocation DRONE = new ResourceLocation("superbwarfare", "drone");
    private static final ResourceLocation DRONE_SOUND = new ResourceLocation("superbwarfare", "drone_engine");
    private static final ResourceLocation JET_SOUND = new ResourceLocation("superbwarfare", "a_10a_engine");
    private static final ResourceLocation HELI_SOUND = new ResourceLocation("superbwarfare", "ah_6_engine");
    private static final ResourceLocation SHELL_SOUND = new ResourceLocation("superbwarfare", "shell_fly");

    /** Высота круга дрона над землёй, радиус круга, период облёта (тиков). */
    private static final double DRONE_UP = 38, DRONE_CIRCLE = 22;

    private static final int DRONE_LAP = 400;
    /** Гул дрона повторяется чаще длины звука — без пауз «жужит-затих» (было раз в 2 с). */
    private static final int DRONE_SOUND_EVERY = 12;

    /** Слышимость: громкость ×16 блоков. */
    private static final float DRONE_VOLUME = 5F, JET_VOLUME = 12F, HELI_VOLUME = 7F, SHELL_VOLUME = 4F;

    /** Дрон разведки: сущность, центр круга, до какого тика, команда и разведка, которую он держит. */
    private static final class Uav {
        final Entity e;
        final double cx, cy, cz;
        final long until;
        final Runnable onShotDown;
        int t;

        Uav(Entity e, double cx, double cy, double cz, long until, Runnable onShotDown) {
            this.e = e;
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
            this.until = until;
            this.onShotDown = onShotDown;
        }
    }

    private static final List<Uav> UAVS = new ArrayList<>();

    private AbilityEffects() {}

    /** Дрон разведки над (x, z) до {@code untilTick}; сбили — {@code onShotDown} (снять разведку). */
    public static void uav(ServerLevel level, double x, double z, long nowTick, long untilTick, Runnable onShotDown) {
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
        double cy = ground + DRONE_UP;
        EntityType<?> type =
                ForgeRegistries.ENTITY_TYPES.containsKey(DRONE) ? ForgeRegistries.ENTITY_TYPES.getValue(DRONE) : null;
        Entity e = null;
        if (type != null && level.isLoaded(BlockPos.containing(x, 0, z))) {
            try {
                e = type.create(level);
                if (e != null) {
                    e.setNoGravity(true);
                    e.setPos(x + DRONE_CIRCLE, cy, z);
                    level.addFreshEntity(e);
                }
            } catch (RuntimeException ex) {
                LogOnce.warn(LOG, "uav-drone", "Дрон разведки SBW не создан", ex);
                e = null;
            }
        }
        UAVS.add(new Uav(e, x, cy, z, untilTick - nowTick, onShotDown));
        play(level, DRONE_SOUND, x, cy, z, DRONE_VOLUME);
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
                double a = 2 * Math.PI * (u.t % DRONE_LAP) / DRONE_LAP;
                double nx = u.cx + Math.cos(a) * DRONE_CIRCLE, nz = u.cz + Math.sin(a) * DRONE_CIRCLE;
                u.e.setDeltaMovement(nx - u.e.getX(), 0, nz - u.e.getZ());
                u.e.setPos(nx, u.cy, nz);
                u.e.setYRot((float) Math.toDegrees(a) + 180F);
                u.e.hurtMarked = true;
                if (u.t % DRONE_SOUND_EVERY == 0 && u.e.level() instanceof ServerLevel sl)
                    play(sl, DRONE_SOUND, nx, u.cy, nz, DRONE_VOLUME);
            }
            return over;
        });
    }

    @SubscribeEvent
    public static void onStopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        UAVS.clear();
    }
}
