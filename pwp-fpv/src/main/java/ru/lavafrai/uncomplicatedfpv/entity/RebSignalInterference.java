package ru.lavafrai.uncomplicatedfpv.entity;

import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.compat.WarbornCompat;
import ru.lavafrai.uncomplicatedfpv.config.ServerConfig;

public final class RebSignalInterference {
    @NotNull
    public static final RebSignalInterference INSTANCE = new RebSignalInterference();

    private static final double FALLOFF_WIDTH_RATIO = 0.8;
    private static final double MAX_FALLOFF_WIDTH_BLOCKS = 20.0;

    @NotNull
    private static final String WARBORN_RENEWED_MOD_ID = "warbornrenewed";

    @NotNull
    private static final String CURIOS_MOD_ID = "curios";

    @NotNull
    private static final String CURIOS_BACK_SLOT = "back";

    @NotNull
    private static final String WARBORN_REB_BACKPACK_PREFIX = "reb-backpack-";

    @NotNull
    private static final String WARBORN_REB_ENABLED_TAG = "reb_enabled";

    private RebSignalInterference() {}

    /**
     * Помехи РЭБ в точке дрона: сильнейшая глушилка (поле — куб с плавным спадом по краю) и рюкзаки РЭБ игроков.
     * Глушилки берутся из {@link RebRegistry}, а не перебором всех сущностей мира.
     */
    @NotNull
    public final RebInterferenceSample evaluate(@NotNull Entity entity) {
        double largeRadius = largeHalfSize();
        double miniRadius = miniHalfSize();
        double backpackRadius = backpackHalfSize();
        double largeMaxLossDb = ServerConfig.doubleOr(ServerConfig.REB_SIGNAL_LOSS_DB, 60.0);
        double miniMaxLossDb = ServerConfig.doubleOr(ServerConfig.REB_MINI_SIGNAL_LOSS_DB, 70.0);
        double backpackMaxLossDb = ServerConfig.doubleOr(ServerConfig.REB_BACKPACK_SIGNAL_LOSS_DB, 120.0);
        double strongestFactor = 0.0;
        double strongestLossDb = 0.0;

        for (BaseRebEntity<?> reb : RebRegistry.in(entity.level())) {
            if (reb.isRemoved() || !reb.isEnabled()) continue;
            double radius;
            double maxLoss;
            if (reb instanceof RebEntity) {
                radius = largeRadius;
                maxLoss = largeMaxLossDb;
            } else if (reb instanceof RebMiniEntity) {
                radius = miniRadius;
                maxLoss = miniMaxLossDb;
            } else {
                continue;
            }
            double distance = cubeDistance(entity, reb);
            if (distance > maxInfluenceDistance(radius)) continue;
            double factor = factorAtDistance(distance, radius);
            strongestFactor = Math.max(strongestFactor, factor);
            strongestLossDb = Math.max(strongestLossDb, lossDb(factor, maxLoss));
        }

        for (Player player : activeWarbornBackpackPlayersNear(entity, backpackRadius)) {
            double factor = factorAtDistance(cubeDistance(entity, player), backpackRadius);
            strongestFactor = Math.max(strongestFactor, factor);
            strongestLossDb = Math.max(strongestLossDb, lossDb(factor, backpackMaxLossDb));
        }

        return new RebInterferenceSample(Math.min(1.0, strongestFactor), strongestLossDb);
    }

    public final double factorAtDistance(double distance, double radius) {
        if (radius <= 0.0) {
            return 0.0;
        } else if (distance <= radius) {
            return 1.0;
        } else {
            double normalizedFalloff = Mth.clamp((distance - radius) / this.falloffWidth(radius), 0.0, 1.0);
            double smooth = normalizedFalloff * normalizedFalloff * (3.0 - 2.0 * normalizedFalloff);
            return 1.0 - smooth;
        }
    }

    public final double lossDb(double factor, double maxLossDb) {
        return Mth.clamp(factor, 0.0, 1.0) * Math.max(maxLossDb, 0.0);
    }

    public final double largeHalfSize() {
        if (ServerConfig.REB_CUBE_SIZE != null) {
            Double var10000 = ServerConfig.REB_CUBE_SIZE.get();
            if (var10000 != null) {
                return Math.max(var10000 * 0.5, 0.5);
            }
        }

        return Math.max(50.0 * 0.5, 0.5);
    }

    public final double miniHalfSize() {
        if (ServerConfig.REB_MINI_CUBE_SIZE != null) {
            Double var10000 = ServerConfig.REB_MINI_CUBE_SIZE.get();
            if (var10000 != null) {
                return Math.max(var10000 * 0.5, 0.5);
            }
        }

        return Math.max(20.0 * 0.5, 0.5);
    }

    public final double backpackHalfSize() {
        if (ServerConfig.REB_BACKPACK_CUBE_SIZE != null) {
            Double var10000 = ServerConfig.REB_BACKPACK_CUBE_SIZE.get();
            if (var10000 != null) {
                return Math.max(var10000 * 0.5, 0.5);
            }
        }

        return Math.max(15.0 * 0.5, 0.5);
    }

    public final double maxInfluenceDistance(double radius) {
        return radius <= 0.0 ? 0.0 : radius + this.falloffWidth(radius);
    }

    private final double falloffWidth(double radius) {
        return Math.max(Math.min(radius * 0.8, 20.0), 1.0);
    }

    public final double cubeDistance(double ax, double ay, double az, double bx, double by, double bz) {
        return Math.max(Math.max(Math.abs(ax - bx), Math.abs(ay - by)), Math.abs(az - bz));
    }

    private final double cubeDistance(Entity entity, Entity candidate) {
        return this.cubeDistance(
                entity.getX(), entity.getY(), entity.getZ(), candidate.getX(), candidate.getY(), candidate.getZ());
    }

    private final List<Player> activeWarbornBackpackPlayersNear(Entity entity, double backpackRadius) {
        if (backpackRadius <= 0.0 || !WarbornCompat.isLoaded()) return List.of();
        return entity.level()
                .getEntitiesOfClass(
                        Player.class,
                        entity.getBoundingBox().inflate(maxInfluenceDistance(backpackRadius)),
                        player -> !player.isSpectator() && WarbornCompat.hasActiveRebBackpack(player));
    }

    public final boolean hasActiveWarbornRebBackpack(@NotNull Player player) {
        return WarbornCompat.hasActiveRebBackpack(player);
    }
}
