package ru.lavafrai.uncomplicatedfpv.client.sound;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance.Attenuation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.compat.SbwVehicleCompat;
import ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity;
import ru.lavafrai.uncomplicatedfpv.registry.ModSounds;

@OnlyIn(Dist.CLIENT)
public final class AddonDroneExteriorSoundInstance extends AbstractTickableSoundInstance {
    @NotNull
    public static final AddonDroneExteriorSoundInstance.Companion Companion =
            new AddonDroneExteriorSoundInstance.Companion();

    @NotNull
    private final AddonDroneEntity drone;

    private boolean shouldFadeOut;
    private int fadeTicks;
    private long lastUpdateTick;
    private float targetVolume;
    private float targetPitch;
    private static final int MAX_FADE_TICKS = 12;
    private static final long TIMEOUT_TICKS = 10L;
    private static final double MIN_ATTEN_DISTANCE = 3.0;
    private static final double MAX_ATTEN_DISTANCE = 48.0;
    private static final double ATTEN_RANGE = 45.0;
    private static final double NEAR_DISTANCE = 4.0;
    private static final double AUDIBLE_DISTANCE = 112.0;

    public AddonDroneExteriorSoundInstance(@NotNull AddonDroneEntity drone) {
        super(ModSounds.FPV_DRONE_ENGINE.get(), SoundSource.PLAYERS, RandomSource.create());
        this.drone = drone;
        this.lastUpdateTick = -1L;
        this.targetPitch = 1.0F;
        this.looping = true;
        this.delay = 0;
        this.relative = false;
        this.attenuation = Attenuation.NONE;
        this.volume = 0.0F;
        this.pitch = 1.0F;
    }

    public final void update(long gameTick) {
        this.x = this.drone.getX();
        this.y = this.drone.getY();
        this.z = this.drone.getZ();
        this.lastUpdateTick = gameTick;
        this.shouldFadeOut = false;
        float power = Math.abs(SbwVehicleCompat.getPower(this.drone));
        float speed = (float) this.drone.getDeltaMovement().length();
        float flightMix = Mth.clamp(Math.max(power, speed * 0.8F), 0.0F, 1.0F);
        this.targetVolume = Mth.clamp(0.08F + flightMix * 0.75F, 0.0F, 0.85F);
        this.targetPitch = Mth.clamp(0.85F + flightMix * 0.45F, 0.75F, 1.45F);
    }

    public final void requestFadeOut() {
        this.shouldFadeOut = true;
    }

    public final void forceStop() {
        this.stop();
    }

    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public void tick() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level != null && !mc.isPaused() && !this.drone.isRemoved() && this.drone.isAlive()) {
            long now = level.getGameTime();
            if (this.lastUpdateTick >= 0L && now - this.lastUpdateTick > 10L) {
                this.shouldFadeOut = true;
            }

            if (this.shouldFadeOut) {
                if (this.fadeTicks <= 0) {
                    this.stop();
                    return;
                }

                int distanceFactor = this.fadeTicks;
                this.fadeTicks = distanceFactor + -1;
            } else if (this.fadeTicks < 12) {
                int var11 = this.fadeTicks++;
            }

            float var10000;
            if (mc.cameraEntity != null) {
                Entity it = mc.cameraEntity;
                double distance = Math.sqrt(it.distanceToSqr(new Vec3(this.x, this.y, this.z)));
                var10000 = distanceFactor(distance);
            } else {
                var10000 = 1.0F;
            }

            float distanceFactor = var10000;
            float desiredVolume = this.targetVolume * ((float) this.fadeTicks / 12) * distanceFactor;
            this.volume = Mth.lerp(0.25F, this.volume, desiredVolume);
            this.pitch = Mth.lerp(0.25F, this.pitch, this.targetPitch * doppler(mc));
            if (this.shouldFadeOut && this.volume <= 5.0E-4F) {
                this.stop();
            }
        } else {
            this.stop();
        }
    }

    /**
     * PWP: громкость по расстоянию. Было линейно до нуля к 48 блокам — дрон подкрадывался беззвучно. Теперь как
     * у настоящего квадрокоптера: громко рядом, дальше быстро тише, но тонкий писк слышен ещё за ~100 блоков
     * (успеть услышать FPV до того, как он прилетит).
     */
    static float distanceFactor(double distance) {
        if (distance <= NEAR_DISTANCE) return 1.0F;
        if (distance >= AUDIBLE_DISTANCE) return 0.0F;
        double near = 1.0 / (1.0 + Math.pow((distance - NEAR_DISTANCE) / 18.0, 1.6));
        double edge = 1.0 - Math.pow(distance / AUDIBLE_DISTANCE, 4.0);
        return (float) Mth.clamp(near * edge, 0.0, 1.0);
    }

    /**
     * PWP: эффект Доплера — пролетающий мимо дрон звучит выше на подлёте и ниже, удаляясь. Радиальная скорость
     * дрона относительно камеры, звук 343 м/с; 1 блок/тик = 20 м/с.
     */
    private float doppler(Minecraft mc) {
        Entity camera = mc.cameraEntity;
        if (camera == null) return 1.0F;
        Vec3 rel = new Vec3(this.x, this.y, this.z).subtract(camera.getEyePosition());
        double dist = rel.length();
        if (dist < 1.0) return 1.0F;
        Vec3 relVel = this.drone.getDeltaMovement().subtract(camera.getDeltaMovement());
        double away = relVel.dot(rel) / dist * 20.0;
        return (float) Mth.clamp(343.0 / (343.0 + away), 0.8, 1.25);
    }

    public static final class Companion {
        private Companion() {}
    }
}
