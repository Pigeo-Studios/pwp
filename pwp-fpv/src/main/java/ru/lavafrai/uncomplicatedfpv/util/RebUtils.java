package ru.lavafrai.uncomplicatedfpv.util;

import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.entity.RebSignalInterference;

/** Публичные проверки зоны РЭБ (API для других модов). */
public final class RebUtils {
    @NotNull
    public static final RebUtils INSTANCE = new RebUtils();

    private RebUtils() {}

    /** Сила помех в точке сущности, 0..1. */
    public static double getRebFactor(@NotNull Entity entity) {
        return RebSignalInterference.INSTANCE.evaluate(entity).getFactor();
    }

    public static boolean isInRebZone(@NotNull Entity entity) {
        return getRebFactor(entity) > 0.0;
    }

    public static boolean isFullyJammed(@NotNull Entity entity) {
        return getRebFactor(entity) >= 0.9;
    }
}
