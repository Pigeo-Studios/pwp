package ru.lavafrai.uncomplicatedfpv.entity;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public final class RebInterferenceSample {
    private final double factor;
    private final double lossDb;

    public RebInterferenceSample(double factor, double lossDb) {
        this.factor = factor;
        this.lossDb = lossDb;
    }

    public final double getFactor() {
        return this.factor;
    }

    public final double getLossDb() {
        return this.lossDb;
    }

    public final double component1() {
        return this.factor;
    }

    public final double component2() {
        return this.lossDb;
    }

    @NotNull
    public final RebInterferenceSample copy(double factor, double lossDb) {
        return new RebInterferenceSample(factor, lossDb);
    }

    @NotNull
    @Override
    public String toString() {
        return "RebInterferenceSample(factor=" + this.factor + ", lossDb=" + this.lossDb + ")";
    }

    @Override
    public int hashCode() {
        int result = Double.hashCode(this.factor);
        return result * 31 + Double.hashCode(this.lossDb);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        } else if (!(other instanceof RebInterferenceSample var2)) {
            return false;
        } else {
            return Double.compare(this.factor, var2.factor) != 0
                    ? false
                    : Double.compare(this.lossDb, var2.lossDb) == 0;
        }
    }
}
