package ru.lavafrai.uncomplicatedfpv.entity;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public final class SignalPropagationConfig {
    private final double maxDistanceBlocks;
    private final boolean obstructionsEnabled;
    private final double obstructionLossMultiplier;
    private final double linkMarginDb;
    private final double fadeRangeDb;
    private final double frequencyMhz;
    private final int baseRayCount;
    private final int maxRaySegments;
    private final boolean diffractionEnabled;
    private final double diffractionPenaltyDb;
    private final double diffractionOffsetBlocks;
    private final int maxBlocksPerSegment;
    private final double earlyExitMarginDb;

    public SignalPropagationConfig(
            double maxDistanceBlocks,
            boolean obstructionsEnabled,
            double obstructionLossMultiplier,
            double linkMarginDb,
            double fadeRangeDb,
            double frequencyMhz,
            int baseRayCount,
            int maxRaySegments,
            boolean diffractionEnabled,
            double diffractionPenaltyDb,
            double diffractionOffsetBlocks,
            int maxBlocksPerSegment,
            double earlyExitMarginDb) {
        this.maxDistanceBlocks = maxDistanceBlocks;
        this.obstructionsEnabled = obstructionsEnabled;
        this.obstructionLossMultiplier = obstructionLossMultiplier;
        this.linkMarginDb = linkMarginDb;
        this.fadeRangeDb = fadeRangeDb;
        this.frequencyMhz = frequencyMhz;
        this.baseRayCount = baseRayCount;
        this.maxRaySegments = maxRaySegments;
        this.diffractionEnabled = diffractionEnabled;
        this.diffractionPenaltyDb = diffractionPenaltyDb;
        this.diffractionOffsetBlocks = diffractionOffsetBlocks;
        this.maxBlocksPerSegment = maxBlocksPerSegment;
        this.earlyExitMarginDb = earlyExitMarginDb;
    }

    public final double getMaxDistanceBlocks() {
        return this.maxDistanceBlocks;
    }

    public final boolean getObstructionsEnabled() {
        return this.obstructionsEnabled;
    }

    public final double getObstructionLossMultiplier() {
        return this.obstructionLossMultiplier;
    }

    public final double getLinkMarginDb() {
        return this.linkMarginDb;
    }

    public final double getFadeRangeDb() {
        return this.fadeRangeDb;
    }

    public final double getFrequencyMhz() {
        return this.frequencyMhz;
    }

    public final int getBaseRayCount() {
        return this.baseRayCount;
    }

    public final int getMaxRaySegments() {
        return this.maxRaySegments;
    }

    public final boolean getDiffractionEnabled() {
        return this.diffractionEnabled;
    }

    public final double getDiffractionPenaltyDb() {
        return this.diffractionPenaltyDb;
    }

    public final double getDiffractionOffsetBlocks() {
        return this.diffractionOffsetBlocks;
    }

    public final int getMaxBlocksPerSegment() {
        return this.maxBlocksPerSegment;
    }

    public final double getEarlyExitMarginDb() {
        return this.earlyExitMarginDb;
    }

    public final double component1() {
        return this.maxDistanceBlocks;
    }

    public final boolean component2() {
        return this.obstructionsEnabled;
    }

    public final double component3() {
        return this.obstructionLossMultiplier;
    }

    public final double component4() {
        return this.linkMarginDb;
    }

    public final double component5() {
        return this.fadeRangeDb;
    }

    public final double component6() {
        return this.frequencyMhz;
    }

    public final int component7() {
        return this.baseRayCount;
    }

    public final int component8() {
        return this.maxRaySegments;
    }

    public final boolean component9() {
        return this.diffractionEnabled;
    }

    public final double component10() {
        return this.diffractionPenaltyDb;
    }

    public final double component11() {
        return this.diffractionOffsetBlocks;
    }

    public final int component12() {
        return this.maxBlocksPerSegment;
    }

    public final double component13() {
        return this.earlyExitMarginDb;
    }

    @NotNull
    public final SignalPropagationConfig copy(
            double maxDistanceBlocks,
            boolean obstructionsEnabled,
            double obstructionLossMultiplier,
            double linkMarginDb,
            double fadeRangeDb,
            double frequencyMhz,
            int baseRayCount,
            int maxRaySegments,
            boolean diffractionEnabled,
            double diffractionPenaltyDb,
            double diffractionOffsetBlocks,
            int maxBlocksPerSegment,
            double earlyExitMarginDb) {
        return new SignalPropagationConfig(
                maxDistanceBlocks,
                obstructionsEnabled,
                obstructionLossMultiplier,
                linkMarginDb,
                fadeRangeDb,
                frequencyMhz,
                baseRayCount,
                maxRaySegments,
                diffractionEnabled,
                diffractionPenaltyDb,
                diffractionOffsetBlocks,
                maxBlocksPerSegment,
                earlyExitMarginDb);
    }

    @NotNull
    @Override
    public String toString() {
        return "SignalPropagationConfig(maxDistanceBlocks="
                + this.maxDistanceBlocks
                + ", obstructionsEnabled="
                + this.obstructionsEnabled
                + ", obstructionLossMultiplier="
                + this.obstructionLossMultiplier
                + ", linkMarginDb="
                + this.linkMarginDb
                + ", fadeRangeDb="
                + this.fadeRangeDb
                + ", frequencyMhz="
                + this.frequencyMhz
                + ", baseRayCount="
                + this.baseRayCount
                + ", maxRaySegments="
                + this.maxRaySegments
                + ", diffractionEnabled="
                + this.diffractionEnabled
                + ", diffractionPenaltyDb="
                + this.diffractionPenaltyDb
                + ", diffractionOffsetBlocks="
                + this.diffractionOffsetBlocks
                + ", maxBlocksPerSegment="
                + this.maxBlocksPerSegment
                + ", earlyExitMarginDb="
                + this.earlyExitMarginDb
                + ")";
    }

    @Override
    public int hashCode() {
        int result = Double.hashCode(this.maxDistanceBlocks);
        result = result * 31 + Boolean.hashCode(this.obstructionsEnabled);
        result = result * 31 + Double.hashCode(this.obstructionLossMultiplier);
        result = result * 31 + Double.hashCode(this.linkMarginDb);
        result = result * 31 + Double.hashCode(this.fadeRangeDb);
        result = result * 31 + Double.hashCode(this.frequencyMhz);
        result = result * 31 + Integer.hashCode(this.baseRayCount);
        result = result * 31 + Integer.hashCode(this.maxRaySegments);
        result = result * 31 + Boolean.hashCode(this.diffractionEnabled);
        result = result * 31 + Double.hashCode(this.diffractionPenaltyDb);
        result = result * 31 + Double.hashCode(this.diffractionOffsetBlocks);
        result = result * 31 + Integer.hashCode(this.maxBlocksPerSegment);
        return result * 31 + Double.hashCode(this.earlyExitMarginDb);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        } else if (!(other instanceof SignalPropagationConfig var2)) {
            return false;
        } else if (Double.compare(this.maxDistanceBlocks, var2.maxDistanceBlocks) != 0) {
            return false;
        } else if (this.obstructionsEnabled != var2.obstructionsEnabled) {
            return false;
        } else if (Double.compare(this.obstructionLossMultiplier, var2.obstructionLossMultiplier) != 0) {
            return false;
        } else if (Double.compare(this.linkMarginDb, var2.linkMarginDb) != 0) {
            return false;
        } else if (Double.compare(this.fadeRangeDb, var2.fadeRangeDb) != 0) {
            return false;
        } else if (Double.compare(this.frequencyMhz, var2.frequencyMhz) != 0) {
            return false;
        } else if (this.baseRayCount != var2.baseRayCount) {
            return false;
        } else if (this.maxRaySegments != var2.maxRaySegments) {
            return false;
        } else if (this.diffractionEnabled != var2.diffractionEnabled) {
            return false;
        } else if (Double.compare(this.diffractionPenaltyDb, var2.diffractionPenaltyDb) != 0) {
            return false;
        } else if (Double.compare(this.diffractionOffsetBlocks, var2.diffractionOffsetBlocks) != 0) {
            return false;
        } else {
            return this.maxBlocksPerSegment != var2.maxBlocksPerSegment
                    ? false
                    : Double.compare(this.earlyExitMarginDb, var2.earlyExitMarginDb) == 0;
        }
    }
}
