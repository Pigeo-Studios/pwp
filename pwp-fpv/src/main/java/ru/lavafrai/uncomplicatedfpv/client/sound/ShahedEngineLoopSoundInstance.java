package ru.lavafrai.uncomplicatedfpv.client.sound;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance.Attenuation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;

@OnlyIn(Dist.CLIENT)
public final class ShahedEngineLoopSoundInstance extends AbstractTickableSoundInstance {
    @NotNull
    public static final ShahedEngineLoopSoundInstance.Companion Companion =
            new ShahedEngineLoopSoundInstance.Companion();

    private long lastUpdateTick;
    private boolean dying;
    private int fadeTicks;
    private float targetVolume;
    private float targetPitch;
    private static final int MAX_FADE_TICKS = 60;
    private static final long TIMEOUT_TICKS = 20L;
    private static final float VOLUME_SCALE = 4.0F;
    private static final double MIN_ATTEN_DISTANCE = 75.0;
    private static final double MAX_ATTEN_DISTANCE = 350.0;
    private static final double ATTEN_RANGE = 275.0;

    public ShahedEngineLoopSoundInstance(@NotNull SoundEvent sound) {
        super(sound, SoundSource.HOSTILE, RandomSource.create());
        this.lastUpdateTick = -1L;
        this.targetPitch = 1.0F;
        this.looping = true;
        this.delay = 0;
        this.relative = false;
        this.attenuation = Attenuation.NONE;
        this.volume = 0.0F;
        this.pitch = 1.0F;
    }

    public final void update(
            double x,
            double y,
            double z,
            float engineMix,
            float diveFactor,
            float climbFactor,
            float speedFactor,
            float turnFactor,
            long gameTick) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.lastUpdateTick = gameTick;
        this.dying = false;
        float mix = Mth.clamp(engineMix, 0.0F, 1.0F);
        float flightVolumeMult = 1.0F + diveFactor * 0.9F + speedFactor * 0.35F + turnFactor * 0.25F;
        float flightPitchOffset = diveFactor * 0.8F - climbFactor * 0.2F + turnFactor * 0.4F;
        float baseVol = 1.5F + 2.5F * mix;
        float basePitch = 0.7F + 0.25F * mix;
        this.targetVolume = Mth.clamp(baseVol * flightVolumeMult, 0.0F, 8.0F);
        this.targetPitch =
                Mth.clamp(basePitch + flightPitchOffset + Mth.clamp(speedFactor * 0.3F, 0.0F, 0.5F), 0.2F, 2.0F);
    }

    public final void requestFadeOut() {
        this.dying = true;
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
        if (mc.level != null && !mc.isPaused()) {
            ClientLevel var10000 = mc.level;
            long now = var10000.getGameTime();
            if (this.lastUpdateTick >= 0L && now - this.lastUpdateTick > 20L) {
                this.dying = true;
            }

            if (this.dying) {
                if (this.fadeTicks <= 0) {
                    this.stop();
                    return;
                }

                int distanceFactor = this.fadeTicks;
                this.fadeTicks = distanceFactor + -1;
            } else if (this.fadeTicks < 60) {
                int var10 = this.fadeTicks++;
            }

            float var12;
            if (mc.cameraEntity != null) {
                Entity it = mc.cameraEntity;
                double distance = Math.sqrt(it.distanceToSqr(new Vec3(this.x, this.y, this.z)));
                var12 = distance <= 75.0
                        ? 1.0F
                        : (distance >= 350.0 ? 0.0F : (float) (75.0 / distance * (1.0 - (distance - 75.0) / 275.0)));
            } else {
                var12 = 1.0F;
            }

            float distanceFactor = var12;
            // PWP: громкость звука зажимается движком в 0..1, а здесь шкала до 8 — вблизи (до ~75 блоков) всегда был
            // потолок, рывок в пике не слышен. Шкала /4: крейсер вблизи = 1, пике и скорость слышны издалека.
            float desiredVolume = Mth.clamp(
                    this.targetVolume / VOLUME_SCALE * ((float) this.fadeTicks / 60) * distanceFactor, 0.0F, 1.0F);
            this.volume = Mth.lerp(0.25F, this.volume, desiredVolume);
            this.pitch = Mth.lerp(0.25F, this.pitch, this.targetPitch);
            if (this.volume <= 5.0E-4F && this.dying) {
                this.stop();
            }
        } else {
            this.stop();
        }
    }

    public static final class Companion {
        private Companion() {}
    }
}
