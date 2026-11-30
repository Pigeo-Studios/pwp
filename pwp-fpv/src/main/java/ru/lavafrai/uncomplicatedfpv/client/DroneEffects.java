package ru.lavafrai.uncomplicatedfpv.client;

import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.event.TickEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.lavafrai.uncomplicatedfpv.compat.SbwVehicleCompat;
import ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity;
import ru.lavafrai.uncomplicatedfpv.entity.flight.BatteryModel;

/**
 * PWP: эффекты дронов для всех, кто рядом. Поток от винтов поднимает пыль/траву/брызги с поверхности под дроном
 * (сильнее у земли и на газу), посадка — облачко и звук шага по блоку. Только клиент, только в 64 блоках от камеры;
 * при «Частицы: минимум» — выключено.
 */
@OnlyIn(Dist.CLIENT)
public final class DroneEffects {
    private static final double RANGE_SQR = 64.0 * 64.0;
    private static final double WASH_HEIGHT = 5.0;
    private static final WeakHashMap<AddonDroneEntity, Boolean> WAS_AIRBORNE = new WeakHashMap<>();

    private DroneEffects() {}

    public static void onClientTick(@NotNull TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.isPaused()) return;
        if (mc.options.particles().get() == ParticleStatus.MINIMAL) return;
        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
        boolean decreased = mc.options.particles().get() == ParticleStatus.DECREASED;
        for (Entity entity : level.entitiesForRendering()) {
            if (!(entity instanceof AddonDroneEntity drone) || drone.isRemoved()) continue;
            if (drone.distanceToSqr(camera) > RANGE_SQR) continue;
            boolean airborne = !drone.onGround();
            Boolean was = WAS_AIRBORNE.put(drone, airborne);
            Surface surface = surfaceBelow(level, drone);
            if (Boolean.TRUE.equals(was) && !airborne && surface != null) landing(level, drone, surface);
            if (airborne && surface != null) propWash(level, drone, surface, decreased);
        }
    }

    /** Поверхность под дроном в пределах {@link #WASH_HEIGHT}: блок и высота его верха. */
    private record Surface(BlockState state, double top, boolean fluid) {}

    @Nullable
    private static Surface surfaceBelow(ClientLevel level, AddonDroneEntity drone) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int top = (int) Math.floor(drone.getY());
        for (int y = top; y >= top - (int) WASH_HEIGHT - 1; y--) {
            pos.set(drone.getBlockX(), y, drone.getBlockZ());
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) continue;
            boolean fluid = !state.getFluidState().isEmpty();
            return new Surface(state, y + (fluid ? 0.9 : 1.0), fluid);
        }
        return null;
    }

    private static void propWash(ClientLevel level, AddonDroneEntity drone, Surface surface, boolean decreased) {
        double height = drone.getY() - surface.top;
        if (height < 0.0 || height > WASH_HEIGHT) return;
        double throttle = BatteryModel.throttle(SbwVehicleCompat.getPower(drone));
        double strength = (1.0 - height / WASH_HEIGHT) * (0.35 + 0.65 * throttle);
        RandomSource random = level.random;
        int count = (int) (strength * (decreased ? 2.0 : 5.0) + random.nextDouble());
        ParticleOptions particle = particleFor(surface);
        if (particle == null) return;
        for (int i = 0; i < count; i++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double r = 0.3 + random.nextDouble() * 1.6;
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);
            double speed = 0.06 + 0.14 * strength;
            level.addParticle(
                    particle,
                    drone.getX() + dx * r,
                    surface.top + 0.05,
                    drone.getZ() + dz * r,
                    dx * speed,
                    0.02 + random.nextDouble() * 0.06,
                    dz * speed);
        }
    }

    private static void landing(ClientLevel level, AddonDroneEntity drone, Surface surface) {
        if (drone.getY() - surface.top > 0.6) return;
        ParticleOptions particle = particleFor(surface);
        RandomSource random = level.random;
        if (particle != null) {
            for (int i = 0; i < 12; i++) {
                double angle = i / 12.0 * Math.PI * 2.0;
                level.addParticle(
                        particle,
                        drone.getX() + Math.cos(angle) * 0.4,
                        surface.top + 0.05,
                        drone.getZ() + Math.sin(angle) * 0.4,
                        Math.cos(angle) * 0.12,
                        0.04 + random.nextDouble() * 0.04,
                        Math.sin(angle) * 0.12);
            }
        }
        SoundType sound = surface.state.getSoundType();
        level.playLocalSound(
                drone.getX(),
                surface.top,
                drone.getZ(),
                sound.getStepSound(),
                SoundSource.NEUTRAL,
                sound.getVolume() * 0.6F,
                sound.getPitch() * 0.85F,
                false);
    }

    @Nullable
    private static ParticleOptions particleFor(Surface surface) {
        if (surface.fluid) return ParticleTypes.SPLASH;
        if (surface.state.getRenderShape() == RenderShape.INVISIBLE) return null;
        return new BlockParticleOption(ParticleTypes.BLOCK, surface.state);
    }
}
