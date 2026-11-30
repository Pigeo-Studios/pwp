package ru.lavafrai.uncomplicatedfpv.client.overlay;

import com.atsuishio.superbwarfare.entity.vehicle.DroneEntity;
import com.atsuishio.superbwarfare.init.ModItems;
import com.atsuishio.superbwarfare.tools.EntityFindUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.lavafrai.uncomplicatedfpv.config.ServerConfig;
import ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity;
import ru.lavafrai.uncomplicatedfpv.entity.DroneSignalRules;
import ru.lavafrai.uncomplicatedfpv.entity.FpvDroneEntity;
import ru.lavafrai.uncomplicatedfpv.entity.MavicDroneNoDropEntity;
import ru.lavafrai.uncomplicatedfpv.entity.MavicDroneWithDropEntity;

/**
 * Что OSD знает про дрон, которым управляет игрок.
 *
 * <p>PWP: {@link Companion#current} зовут каждый кадр из нескольких мест (по разу на каждый слой HUD Forge), поэтому
 * найденный дрон кэшируется по UUID из монитора — поиск сущности по UUID только при смене дрона. Качество сигнала
 * сервер пересчитывает раз в несколько тиков; OSD показывает его плавно ({@link #getSignalQuality}), без ступенек.</p>
 */
public final class DroneOverlayContext {
    @NotNull
    public static final DroneOverlayContext.Companion Companion = new DroneOverlayContext.Companion();

    /** Скорость, с которой показ сигнала догоняет сервер (1/с). */
    private static final double DISPLAY_SIGNAL_RATE = 8.0;

    @NotNull
    private final LocalPlayer player;

    @NotNull
    private final AddonDroneEntity drone;

    private double displayedQuality = Double.NaN;
    private long lastQualityNanos;

    private DroneOverlayContext(@NotNull LocalPlayer player, @NotNull AddonDroneEntity drone) {
        this.player = player;
        this.drone = drone;
    }

    @NotNull
    public LocalPlayer getPlayer() {
        return player;
    }

    @NotNull
    public AddonDroneEntity getDrone() {
        return drone;
    }

    public double getDistanceFromOperator() {
        Vec3 operator = drone.getOperatorPosition();
        if (operator == null) operator = player.getEyePosition();
        return Math.sqrt(drone.position().distanceToSqr(operator));
    }

    /** Сигнал для показа: плавно догоняет серверный, обрыв — сразу. */
    public double getSignalQuality() {
        double target = drone.isSignalLost() ? 0.0 : drone.getSignalQuality();
        long now = System.nanoTime();
        if (Double.isNaN(displayedQuality) || target <= 0.0) {
            displayedQuality = target;
        } else {
            double dt = Math.min((now - lastQualityNanos) / 1.0E9, 0.25);
            double alpha = 1.0 - Math.exp(-DISPLAY_SIGNAL_RATE * dt);
            displayedQuality += (target - displayedQuality) * alpha;
        }
        lastQualityNanos = now;
        return displayedQuality;
    }

    public boolean getSignalLost() {
        return drone.isSignalLost();
    }

    public float getNoiseIntensity() {
        if (drone instanceof FpvDroneEntity) return fpvNoiseIntensity(getSignalQuality());
        if (drone instanceof MavicDroneWithDropEntity || drone instanceof MavicDroneNoDropEntity) {
            return mavicNoiseIntensity(getSignalQuality());
        }
        return 0.0F;
    }

    public float getSignalBlackoutIntensity() {
        if (drone instanceof FpvDroneEntity && !ServerConfig.boolOr(ServerConfig.FPV_ENABLE_NOISE_EFFECT, true)) {
            return 0.0F;
        }
        if (!(drone instanceof FpvDroneEntity
                || drone instanceof MavicDroneWithDropEntity
                || drone instanceof MavicDroneNoDropEntity)) {
            return 0.0F;
        }
        double percent =
                Mth.clamp(ServerConfig.doubleOr(ServerConfig.NOISE_BLACKOUT_DISTANCE_PERCENT, 15.0), 0.0, 25.0);
        if (percent <= 0.0) return 0.0F;
        double startQuality = DroneSignalRules.INSTANCE.qualityAtFraction(1.0 - percent / 100.0);
        double raw = between(getSignalQuality(), startQuality, 0.0);
        return (float) (raw * raw);
    }

    private static float fpvNoiseIntensity(double quality) {
        if (!ServerConfig.boolOr(ServerConfig.FPV_ENABLE_NOISE_EFFECT, true)) return 0.0F;
        double start = ServerConfig.doubleOr(ServerConfig.FPV_NOISE_START_FRACTION, 0.10);
        double full = ServerConfig.doubleOr(ServerConfig.FPV_NOISE_FULL_FRACTION, 0.85);
        if (full <= start) return 0.0F;
        double raw = between(
                quality,
                DroneSignalRules.INSTANCE.qualityAtFraction(start),
                DroneSignalRules.INSTANCE.qualityAtFraction(full));
        double multiplier = ServerConfig.doubleOr(ServerConfig.FPV_NOISE_INTENSITY_MULTIPLIER, 1.0);
        return (float) Mth.clamp(raw * multiplier, 0.0, 1.0);
    }

    private static float mavicNoiseIntensity(double quality) {
        double start = ServerConfig.doubleOr(ServerConfig.MAVIC_SIGNAL_LOSS_FRACTION, 0.75);
        if (start >= 1.0) return 0.0F;
        return (float) between(quality, DroneSignalRules.INSTANCE.qualityAtFraction(start), 0.0);
    }

    /** 0 при качестве {@code startQuality} и выше, 1 при {@code endQuality} и ниже. */
    private static double between(double quality, double startQuality, double endQuality) {
        double span = Math.max(startQuality - endQuality, 1.0E-4);
        return Mth.clamp((startQuality - quality) / span, 0.0, 1.0);
    }

    public static final class Companion {
        @Nullable
        private String cachedDroneId;

        @Nullable
        private DroneOverlayContext cached;

        private Companion() {}

        /** Дрон, которым сейчас управляет игрок (монитор в руке, включён), или {@code null}. */
        @Nullable
        public DroneOverlayContext current(@NotNull Minecraft mc) {
            LocalPlayer player = mc.player;
            if (player == null) return drop();
            ItemStack stack = player.getMainHandItem();
            if (!stack.is(ModItems.MONITOR.get())) return drop();
            CompoundTag tag = stack.getTag();
            if (tag == null || !tag.getBoolean("Using") || !tag.getBoolean("Linked")) return drop();
            String droneId = tag.getString("LinkedDrone");
            DroneOverlayContext context = cached;
            if (context != null
                    && droneId.equals(cachedDroneId)
                    && context.player == player
                    && !context.drone.isRemoved()
                    && context.drone.level() == player.level()) {
                return context;
            }
            DroneEntity found = EntityFindUtil.findDrone(player.level(), droneId);
            if (!(found instanceof AddonDroneEntity drone)) return drop();
            cachedDroneId = droneId;
            cached = new DroneOverlayContext(player, drone);
            return cached;
        }

        @Nullable
        public DroneOverlayContext current() {
            return current(Minecraft.getInstance());
        }

        @Nullable
        private DroneOverlayContext drop() {
            cached = null;
            cachedDroneId = null;
            return null;
        }
    }
}
