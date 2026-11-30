package ru.lavafrai.uncomplicatedfpv.entity;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public final class DroneSignalSample {
    @NotNull
    public static final DroneSignalSample.Companion Companion = new DroneSignalSample.Companion();

    private final double quality;
    private final double distanceBlocks;
    private final double effectiveDistanceBlocks;
    private final double distanceLossDb;
    private final double obstructionLossDb;
    private final double totalLossDb;
    private final double maxLossDb;
    private final double directLossDb;

    @Nullable
    private final Double diffractedLossDb;

    private final int raySegments;
    private final int visitedBlocks;
    private final double rebFactor;
    private final double rebLossDb;

    @NotNull
    private static final DroneSignalSample full =
            new DroneSignalSample(1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, null, 0, 0, 0.0, 0.0);

    public DroneSignalSample(
            double quality,
            double distanceBlocks,
            double effectiveDistanceBlocks,
            double distanceLossDb,
            double obstructionLossDb,
            double totalLossDb,
            double maxLossDb,
            double directLossDb,
            @Nullable Double diffractedLossDb,
            int raySegments,
            int visitedBlocks,
            double rebFactor,
            double rebLossDb) {
        this.quality = quality;
        this.distanceBlocks = distanceBlocks;
        this.effectiveDistanceBlocks = effectiveDistanceBlocks;
        this.distanceLossDb = distanceLossDb;
        this.obstructionLossDb = obstructionLossDb;
        this.totalLossDb = totalLossDb;
        this.maxLossDb = maxLossDb;
        this.directLossDb = directLossDb;
        this.diffractedLossDb = diffractedLossDb;
        this.raySegments = raySegments;
        this.visitedBlocks = visitedBlocks;
        this.rebFactor = rebFactor;
        this.rebLossDb = rebLossDb;
    }

    public final double getQuality() {
        return this.quality;
    }

    public final double getDistanceBlocks() {
        return this.distanceBlocks;
    }

    public final double getEffectiveDistanceBlocks() {
        return this.effectiveDistanceBlocks;
    }

    public final double getDistanceLossDb() {
        return this.distanceLossDb;
    }

    public final double getObstructionLossDb() {
        return this.obstructionLossDb;
    }

    public final double getTotalLossDb() {
        return this.totalLossDb;
    }

    public final double getMaxLossDb() {
        return this.maxLossDb;
    }

    public final double getDirectLossDb() {
        return this.directLossDb;
    }

    @Nullable
    public final Double getDiffractedLossDb() {
        return this.diffractedLossDb;
    }

    public final int getRaySegments() {
        return this.raySegments;
    }

    public final int getVisitedBlocks() {
        return this.visitedBlocks;
    }

    public final double getRebFactor() {
        return this.rebFactor;
    }

    public final double getRebLossDb() {
        return this.rebLossDb;
    }

    public final double component1() {
        return this.quality;
    }

    public final double component2() {
        return this.distanceBlocks;
    }

    public final double component3() {
        return this.effectiveDistanceBlocks;
    }

    public final double component4() {
        return this.distanceLossDb;
    }

    public final double component5() {
        return this.obstructionLossDb;
    }

    public final double component6() {
        return this.totalLossDb;
    }

    public final double component7() {
        return this.maxLossDb;
    }

    public final double component8() {
        return this.directLossDb;
    }

    @Nullable
    public final Double component9() {
        return this.diffractedLossDb;
    }

    public final int component10() {
        return this.raySegments;
    }

    public final int component11() {
        return this.visitedBlocks;
    }

    public final double component12() {
        return this.rebFactor;
    }

    public final double component13() {
        return this.rebLossDb;
    }

    @NotNull
    public final DroneSignalSample copy(
            double quality,
            double distanceBlocks,
            double effectiveDistanceBlocks,
            double distanceLossDb,
            double obstructionLossDb,
            double totalLossDb,
            double maxLossDb,
            double directLossDb,
            @Nullable Double diffractedLossDb,
            int raySegments,
            int visitedBlocks,
            double rebFactor,
            double rebLossDb) {
        return new DroneSignalSample(
                quality,
                distanceBlocks,
                effectiveDistanceBlocks,
                distanceLossDb,
                obstructionLossDb,
                totalLossDb,
                maxLossDb,
                directLossDb,
                diffractedLossDb,
                raySegments,
                visitedBlocks,
                rebFactor,
                rebLossDb);
    }

    @NotNull
    @Override
    public String toString() {
        return "DroneSignalSample(quality="
                + this.quality
                + ", distanceBlocks="
                + this.distanceBlocks
                + ", effectiveDistanceBlocks="
                + this.effectiveDistanceBlocks
                + ", distanceLossDb="
                + this.distanceLossDb
                + ", obstructionLossDb="
                + this.obstructionLossDb
                + ", totalLossDb="
                + this.totalLossDb
                + ", maxLossDb="
                + this.maxLossDb
                + ", directLossDb="
                + this.directLossDb
                + ", diffractedLossDb="
                + this.diffractedLossDb
                + ", raySegments="
                + this.raySegments
                + ", visitedBlocks="
                + this.visitedBlocks
                + ", rebFactor="
                + this.rebFactor
                + ", rebLossDb="
                + this.rebLossDb
                + ")";
    }

    @Override
    public int hashCode() {
        int result = Double.hashCode(this.quality);
        result = result * 31 + Double.hashCode(this.distanceBlocks);
        result = result * 31 + Double.hashCode(this.effectiveDistanceBlocks);
        result = result * 31 + Double.hashCode(this.distanceLossDb);
        result = result * 31 + Double.hashCode(this.obstructionLossDb);
        result = result * 31 + Double.hashCode(this.totalLossDb);
        result = result * 31 + Double.hashCode(this.maxLossDb);
        result = result * 31 + Double.hashCode(this.directLossDb);
        result = result * 31 + (this.diffractedLossDb == null ? 0 : this.diffractedLossDb.hashCode());
        result = result * 31 + Integer.hashCode(this.raySegments);
        result = result * 31 + Integer.hashCode(this.visitedBlocks);
        result = result * 31 + Double.hashCode(this.rebFactor);
        return result * 31 + Double.hashCode(this.rebLossDb);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        } else if (!(other instanceof DroneSignalSample var2)) {
            return false;
        } else if (Double.compare(this.quality, var2.quality) != 0) {
            return false;
        } else if (Double.compare(this.distanceBlocks, var2.distanceBlocks) != 0) {
            return false;
        } else if (Double.compare(this.effectiveDistanceBlocks, var2.effectiveDistanceBlocks) != 0) {
            return false;
        } else if (Double.compare(this.distanceLossDb, var2.distanceLossDb) != 0) {
            return false;
        } else if (Double.compare(this.obstructionLossDb, var2.obstructionLossDb) != 0) {
            return false;
        } else if (Double.compare(this.totalLossDb, var2.totalLossDb) != 0) {
            return false;
        } else if (Double.compare(this.maxLossDb, var2.maxLossDb) != 0) {
            return false;
        } else if (Double.compare(this.directLossDb, var2.directLossDb) != 0) {
            return false;
        } else if (!Objects.equals(this.diffractedLossDb, var2.diffractedLossDb)) {
            return false;
        } else if (this.raySegments != var2.raySegments) {
            return false;
        } else if (this.visitedBlocks != var2.visitedBlocks) {
            return false;
        } else {
            return Double.compare(this.rebFactor, var2.rebFactor) != 0
                    ? false
                    : Double.compare(this.rebLossDb, var2.rebLossDb) == 0;
        }
    }

    public static final class Companion {
        private Companion() {}

        @NotNull
        public final DroneSignalSample getFull() {
            return DroneSignalSample.full;
        }
    }
}
