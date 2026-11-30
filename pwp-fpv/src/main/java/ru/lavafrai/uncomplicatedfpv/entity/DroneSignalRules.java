package ru.lavafrai.uncomplicatedfpv.entity;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.lavafrai.uncomplicatedfpv.api.DroneLinkPolicy;
import ru.lavafrai.uncomplicatedfpv.config.ServerConfig;

public final class DroneSignalRules {
    @NotNull
    public static final DroneSignalRules INSTANCE = new DroneSignalRules();

    private static final double SIGNAL_LOST_QUALITY_THRESHOLD = 1.0E-4;

    private DroneSignalRules() {}

    /** Дальность связи в открытом поле (блоки) с учётом политики карты; {@code null} — дрон без лимита связи. */
    @Nullable
    public final Double maxDistance(@NotNull AddonDroneEntity drone) {
        double base;
        if (drone instanceof FpvDroneEntity) {
            base = ServerConfig.doubleOr(ServerConfig.FPV_MAX_DISTANCE, 600.0);
        } else if (drone instanceof MavicDroneWithDropEntity || drone instanceof MavicDroneNoDropEntity) {
            base = ServerConfig.doubleOr(ServerConfig.MAVIC_MAX_DISTANCE, 450.0);
        } else {
            return null;
        }
        double multiplier =
                drone.level().isClientSide ? 1.0 : DroneLinkPolicy.get().rangeMultiplier(drone);
        return base * Math.max(0.1, multiplier);
    }

    /**
     * Качество сигнала на доле дальности {@code fraction} в открытом поле: 1 вблизи, 0 ровно на дальности связи.
     * Не зависит от самой дальности (затухание логарифмическое), поэтому клиенту для порогов шума дальность карты
     * знать не нужно.
     */
    public final double qualityAtFraction(double fraction) {
        double fade = Math.max(ServerConfig.doubleOr(ServerConfig.SIGNAL_FADE_RANGE_DB, 20.0), 1.0);
        double f = Math.max(fraction, 1.0E-3);
        return Mth.clamp(-20.0 * Math.log10(f) / fade, 0.0, 1.0);
    }

    /**
     * Дальность для модели затухания. В модели оригинала запас {@code link_margin_db} сдвигал обрыв за «максимальную
     * дальность» (250 → ~400 блоков в поле). PWP: дальность в конфиге — там, где связь в поле реально рвётся.
     */
    public final double modelDistance(double linkRange) {
        double margin = ServerConfig.doubleOr(ServerConfig.SIGNAL_LINK_MARGIN_DB, 4.0);
        return linkRange * Math.pow(10.0, -margin / 20.0);
    }

    @Nullable
    public final Double distanceFromOrigin(@NotNull AddonDroneEntity drone, @Nullable Vec3 origin) {
        Double var10000;
        if (origin != null) {
            var10000 = Math.sqrt(drone.position().distanceToSqr(origin));
        } else {
            var10000 = null;
        }

        return var10000;
    }

    public final int signalPercent(@NotNull AddonDroneEntity drone, @Nullable Vec3 origin) {
        return this.signalPercent(drone.getSignalQuality());
    }

    public final int signalPercent(double distance, double maxDistance) {
        return maxDistance <= 0.0 ? 100 : (int) Math.round(Mth.clamp(1.0 - distance / maxDistance, 0.0, 1.0) * 100.0);
    }

    public final int signalPercent(double quality) {
        return (int) Math.round(Mth.clamp(quality, 0.0, 1.0) * 100.0);
    }

    public final double signalLossRatio(double quality) {
        return Mth.clamp(1.0 - quality, 0.0, 1.0);
    }

    public final double smoothSignalQuality(double current, double target, double smoothing, boolean force) {
        double clampedTarget = Mth.clamp(target, 0.0, 1.0);
        double clampedSmoothing = Mth.clamp(smoothing, 0.0, 1.0);
        return !force && !(clampedTarget <= 1.0E-4) && !(clampedSmoothing >= 1.0)
                ? Mth.clamp(current, 0.0, 1.0) + (clampedTarget - Mth.clamp(current, 0.0, 1.0)) * clampedSmoothing
                : clampedTarget;
    }

    public final boolean isPastMaxDistance(@NotNull AddonDroneEntity drone, @Nullable Vec3 origin) {
        return origin == null ? false : drone.getSignalQuality() <= 0.0;
    }
}
