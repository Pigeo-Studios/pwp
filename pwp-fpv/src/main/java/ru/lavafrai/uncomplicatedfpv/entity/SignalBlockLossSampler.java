package ru.lavafrai.uncomplicatedfpv.entity;

import org.jetbrains.annotations.NotNull;

public interface SignalBlockLossSampler {
    double lossDbPerBlock(int var1, int var2, int var3);

    default boolean isAvailable(int x, int y, int z) {
        return true;
    }

    public static final class DefaultImpls {
        @Deprecated
        public static boolean isAvailable(@NotNull SignalBlockLossSampler $this, int x, int y, int z) {
            return $this.isAvailable(x, y, z);
        }
    }
}
