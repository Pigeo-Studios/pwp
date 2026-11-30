package ru.lavafrai.uncomplicatedfpv.entity;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public final class SignalPoint {
    private final double x;
    private final double y;
    private final double z;

    public SignalPoint(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public final double getX() {
        return this.x;
    }

    public final double getY() {
        return this.y;
    }

    public final double getZ() {
        return this.z;
    }

    public final double component1() {
        return this.x;
    }

    public final double component2() {
        return this.y;
    }

    public final double component3() {
        return this.z;
    }

    @NotNull
    public final SignalPoint copy(double x, double y, double z) {
        return new SignalPoint(x, y, z);
    }

    @NotNull
    @Override
    public String toString() {
        return "SignalPoint(x=" + this.x + ", y=" + this.y + ", z=" + this.z + ")";
    }

    @Override
    public int hashCode() {
        int result = Double.hashCode(this.x);
        result = result * 31 + Double.hashCode(this.y);
        return result * 31 + Double.hashCode(this.z);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        } else if (!(other instanceof SignalPoint var2)) {
            return false;
        } else if (Double.compare(this.x, var2.x) != 0) {
            return false;
        } else {
            return Double.compare(this.y, var2.y) != 0 ? false : Double.compare(this.z, var2.z) == 0;
        }
    }
}
