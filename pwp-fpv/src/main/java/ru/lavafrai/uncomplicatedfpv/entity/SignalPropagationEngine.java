package ru.lavafrai.uncomplicatedfpv.entity;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public final class SignalPropagationEngine {
    @NotNull
    public static final SignalPropagationEngine INSTANCE = new SignalPropagationEngine();

    private static final double REFERENCE_DISTANCE_BLOCKS = 1.0;
    private static final double LIGHT_SPEED_METERS_PER_SECOND = 2.99792458E8;
    private static final double MAX_COMBINING_GAIN_DB = 1.0;
    private static final double DIFFRACTED_POWER_WEIGHT = 0.35;

    @NotNull
    private static final SignalPropagationEngine.Vector3 WORLD_UP = new SignalPropagationEngine.Vector3(0.0, 1.0, 0.0);

    private SignalPropagationEngine() {}

    @NotNull
    public final SignalPropagationResult evaluate(
            @NotNull SignalBlockLossSampler sampler,
            @NotNull SignalPoint start,
            @NotNull SignalPoint end,
            @NotNull SignalPropagationConfig config) {
        double directDistance = this.distanceTo(start, end);
        double distanceLossDb = this.distanceLossDb(directDistance);
        double maxLossDb = this.distanceLossDb(config.getMaxDistanceBlocks());
        double linkBudgetDb = maxLossDb + config.getLinkMarginDb();
        double fadeRangeDb = Math.max(config.getFadeRangeDb(), 1.0);
        if (!(directDistance <= 0.0) && !(config.getMaxDistanceBlocks() <= 0.0) && config.getObstructionsEnabled()) {
            SignalPropagationEngine.RayBasis basis = SignalPropagationEngine.RayBasis.Companion.forLine(start, end);
            double fresnelRadius = this.fresnelRadiusBlocks(directDistance, config.getFrequencyMhz());
            double earlyExitLossDb = linkBudgetDb + fadeRangeDb + config.getEarlyExitMarginDb();
            SignalPoint[] centralQuality = new SignalPoint[] {start, end};
            SignalPropagationEngine.PathTrace centralTrace =
                    this.tracePath(sampler, List.of(centralQuality), 0.0, 1.0, config, earlyExitLossDb);
            double centralQualityx = this.qualityFromLoss(centralTrace.getLossDb(), linkBudgetDb, fadeRangeDb);
            int directRayCount = this.chooseDirectRayCount(
                    centralQualityx,
                    centralTrace.getObstructionLossDb(),
                    config.getBaseRayCount(),
                    config.getMaxRaySegments());
            SignalPropagationEngine.PathTrace[] remainingSegments =
                    new SignalPropagationEngine.PathTrace[] {centralTrace};
            List directPaths = new ArrayList<>(List.of(remainingSegments));

            for (SignalPropagationEngine.RayOffset offset :
                    dropFirst(this.directOffsets(basis, fresnelRadius, directRayCount))) {
                Collection directPower = directPaths;
                SignalPoint[] var28 =
                        new SignalPoint[] {this.offset(start, offset.getVector()), this.offset(end, offset.getVector())
                        };
                directPower.add(
                        this.tracePath(sampler, List.of(var28), 0.0, offset.getWeight(), config, earlyExitLossDb));
            }

            int var10000 = Math.max(config.getMaxRaySegments(), 1);
            Iterable var59 = directPaths;
            int var52 = var10000;
            int var61 = 0;

            for (Object detourPower : var59) {
                SignalPropagationEngine.PathTrace it = (SignalPropagationEngine.PathTrace) detourPower;
                int var54 = it.getSegments();
                var61 += var54;
            }

            int remainingSegmentsx = Math.max(var52 - var61, 0);
            List detourPaths = config.getDiffractionEnabled()
                            && remainingSegmentsx >= 2
                            && this.shouldTryDiffraction(centralQualityx, centralTrace.getObstructionLossDb())
                    ? this.detourPaths(
                            sampler, start, end, basis, fresnelRadius, remainingSegmentsx / 2, config, earlyExitLossDb)
                    : List.of();
            double directPower = this.weightedAveragePower(directPaths);
            double detourPower = this.weightedAveragePower(detourPaths);
            double combinedPower = directPower + detourPower * 0.35;
            double rawCombinedLossDb = this.powerToLossDb(combinedPower);
            Iterator quality = concat(directPaths, detourPaths).iterator();
            Double var94;
            if (!quality.hasNext()) {
                var94 = null;
            } else {
                SignalPropagationEngine.PathTrace it = (SignalPropagationEngine.PathTrace) quality.next();
                double var42 = it.getLossDb();

                while (quality.hasNext()) {
                    SignalPropagationEngine.PathTrace itx = (SignalPropagationEngine.PathTrace) quality.next();
                    double var46 = itx.getLossDb();
                    var42 = Math.min(var42, var46);
                }

                var94 = var42;
            }

            double bestCandidateLossDb = var94 != null ? var94 : distanceLossDb;
            double totalLossDb = Math.max(rawCombinedLossDb, bestCandidateLossDb - 1.0);
            double qualityx = this.qualityFromLoss(totalLossDb, linkBudgetDb, fadeRangeDb);
            double directLossDb = this.powerToLossDb(directPower);
            Double diffractedLossDb = !detourPaths.isEmpty() ? this.powerToLossDb(detourPower) : null;
            Iterable var69 = directPaths;
            int var72 = 0;

            for (Object var48 : var69) {
                SignalPropagationEngine.PathTrace it = (SignalPropagationEngine.PathTrace) var48;
                int var53 = it.getVisitedBlocks();
                var72 += var53;
            }

            var69 = detourPaths;
            var72 = 0;

            for (Object var79 : var69) {
                SignalPropagationEngine.PathTrace var82 = (SignalPropagationEngine.PathTrace) var79;
                int var92 = var82.getVisitedBlocks();
                var72 += var92;
            }

            int visitedBlocks = var72 + var72;
            Iterable var74 = directPaths;
            int var77 = 0;

            for (Object var83 : var74) {
                SignalPropagationEngine.PathTrace var86 = (SignalPropagationEngine.PathTrace) var83;
                int var91 = var86.getSegments();
                var77 += var91;
            }

            Iterable var75 = detourPaths;
            var77 = 0;

            for (Object var84 : var75) {
                SignalPropagationEngine.PathTrace var87 = (SignalPropagationEngine.PathTrace) var84;
                int var93 = var87.getSegments();
                var77 += var93;
            }

            int raySegments = var77 + var77;
            return new SignalPropagationResult(
                    qualityx,
                    directDistance,
                    this.distanceFromLossDb(totalLossDb),
                    distanceLossDb,
                    Math.max(totalLossDb - distanceLossDb, 0.0),
                    totalLossDb,
                    maxLossDb,
                    directLossDb,
                    diffractedLossDb,
                    raySegments,
                    visitedBlocks);
        } else {
            double quality = this.qualityFromLoss(distanceLossDb, linkBudgetDb, fadeRangeDb);
            return new SignalPropagationResult(
                    quality,
                    directDistance,
                    this.distanceFromLossDb(distanceLossDb),
                    distanceLossDb,
                    0.0,
                    distanceLossDb,
                    maxLossDb,
                    distanceLossDb,
                    null,
                    0,
                    0);
        }
    }

    public final double distanceLossDb(double distanceBlocks) {
        double normalized = Math.max(distanceBlocks, 1.0) / 1.0;
        return 20.0 * Math.log10(normalized);
    }

    public final double distanceFromLossDb(double lossDb) {
        return 1.0 * Math.pow(10.0, lossDb / 20.0);
    }

    private final int chooseDirectRayCount(
            double centralQuality, double centralObstructionLossDb, int baseRayCount, int maxRaySegments) {
        int adaptiveCount =
                centralObstructionLossDb <= 0.0 && centralQuality >= 0.75 ? 3 : (centralQuality >= 0.45 ? 5 : 9);
        return Mth.clamp(Math.max(baseRayCount, adaptiveCount), 1, Math.max(maxRaySegments, 1));
    }

    private final boolean shouldTryDiffraction(double centralQuality, double centralObstructionLossDb) {
        return centralObstructionLossDb > 0.0 && centralQuality < 0.95;
    }

    private final List<SignalPropagationEngine.PathTrace> detourPaths(
            SignalBlockLossSampler sampler,
            SignalPoint start,
            SignalPoint end,
            SignalPropagationEngine.RayBasis basis,
            double fresnelRadius,
            int maxPaths,
            SignalPropagationConfig config,
            double earlyExitLossDb) {
        if (maxPaths <= 0) {
            return List.of();
        } else {
            SignalPoint midpoint = this.midpoint(start, end);
            double offsetDistance = Math.max(config.getDiffractionOffsetBlocks(), fresnelRadius * 1.75);
            SignalPropagationEngine.Vector3[] $this$map$iv = new SignalPropagationEngine.Vector3[] {
                WORLD_UP,
                basis.getU(),
                basis.getU().negate(),
                basis.getV(),
                basis.getV().negate(),
                WORLD_UP.add(basis.getU()).normalizeOrNull(),
                WORLD_UP.add(basis.getU().negate()).normalizeOrNull()
            };
            List directions = java.util.Arrays.stream($this$map$iv)
                    .filter(java.util.Objects::nonNull)
                    .toList();
            Iterable $this$map$ivx = take(directions, maxPaths);
            var destination$iv$iv = new ArrayList(10);
            for (Object item$iv$iv : $this$map$ivx) {
                SignalPropagationEngine.Vector3 direction = (SignalPropagationEngine.Vector3) item$iv$iv;
                SignalPoint waypoint = INSTANCE.offset(midpoint, direction.scale(offsetDistance));
                SignalPropagationEngine var10000 = INSTANCE;
                SignalPoint[] var25 = new SignalPoint[] {start, waypoint, end};
                destination$iv$iv.add(var10000.tracePath(
                        sampler, List.of(var25), config.getDiffractionPenaltyDb(), 0.35, config, earlyExitLossDb));
            }

            return (List<SignalPropagationEngine.PathTrace>) destination$iv$iv;
        }
    }

    private final List<SignalPropagationEngine.RayOffset> directOffsets(
            SignalPropagationEngine.RayBasis basis, double fresnelRadius, int count) {
        double radius = Math.max(0.35, fresnelRadius * 0.55);
        double diagonalRadius = radius * 0.75;
        SignalPropagationEngine.RayOffset[] var10 = new SignalPropagationEngine.RayOffset[] {
            new SignalPropagationEngine.RayOffset(SignalPropagationEngine.Vector3.Companion.getZERO(), 1.0),
            new SignalPropagationEngine.RayOffset(basis.getU().scale(radius), 0.62),
            new SignalPropagationEngine.RayOffset(basis.getU().scale(-radius), 0.62),
            new SignalPropagationEngine.RayOffset(basis.getV().scale(radius), 0.62),
            new SignalPropagationEngine.RayOffset(basis.getV().scale(-radius), 0.62),
            new SignalPropagationEngine.RayOffset(
                    basis.getU().add(basis.getV()).normalize().scale(diagonalRadius), 0.38),
            new SignalPropagationEngine.RayOffset(
                    basis.getU().add(basis.getV().negate()).normalize().scale(diagonalRadius), 0.38),
            new SignalPropagationEngine.RayOffset(
                    basis.getU().negate().add(basis.getV()).normalize().scale(diagonalRadius), 0.38),
            new SignalPropagationEngine.RayOffset(
                    basis.getU().negate().add(basis.getV().negate()).normalize().scale(diagonalRadius), 0.38)
        };
        List candidates = List.of(var10);
        return take(candidates, Math.max(count, 1));
    }

    private final SignalPropagationEngine.PathTrace tracePath(
            SignalBlockLossSampler sampler,
            List<SignalPoint> points,
            double addedLossDb,
            double weight,
            SignalPropagationConfig config,
            double earlyExitLossDb) {
        double pathLength = 0.0;
        double obstructionLossDb = 0.0;
        int visitedBlocks = 0;
        int segments = Math.max(points.size() - 1, 0);

        for (int index = 0; index < segments; index++) {
            SignalPropagationEngine.SegmentTrace segment = this.traceSegment(
                    sampler,
                    (SignalPoint) points.get(index),
                    (SignalPoint) points.get(index + 1),
                    config,
                    earlyExitLossDb);
            pathLength += segment.getLengthBlocks();
            obstructionLossDb += segment.getObstructionLossDb();
            visitedBlocks += segment.getVisitedBlocks();
        }

        double lossDb = this.distanceLossDb(pathLength) + obstructionLossDb + addedLossDb;
        return new SignalPropagationEngine.PathTrace(
                lossDb, obstructionLossDb + addedLossDb, weight, segments, visitedBlocks);
    }

    private final SignalPropagationEngine.SegmentTrace traceSegment(
            SignalBlockLossSampler sampler,
            SignalPoint start,
            SignalPoint end,
            SignalPropagationConfig config,
            double earlyExitLossDb) {
        SignalPropagationEngine.Vector3 delta = this.minus(end, start);
        double rayLength = delta.length();
        if (rayLength <= 0.0) {
            return new SignalPropagationEngine.SegmentTrace(0.0, 0.0, 0);
        } else {
            int blockX = (int) Math.floor(start.getX());
            int blockY = (int) Math.floor(start.getY());
            int blockZ = (int) Math.floor(start.getZ());
            int endBlockX = (int) Math.floor(end.getX());
            int endBlockY = (int) Math.floor(end.getY());
            int endBlockZ = (int) Math.floor(end.getZ());
            int stepX = this.sign(delta.getX());
            int stepY = this.sign(delta.getY());
            int stepZ = this.sign(delta.getZ());
            double tMaxX = this.firstBoundaryT(start.getX(), delta.getX(), blockX, stepX);
            double tMaxY = this.firstBoundaryT(start.getY(), delta.getY(), blockY, stepY);
            double tMaxZ = this.firstBoundaryT(start.getZ(), delta.getZ(), blockZ, stepZ);
            double tDeltaX = this.axisDeltaT(delta.getX());
            double tDeltaY = this.axisDeltaT(delta.getY());
            double tDeltaZ = this.axisDeltaT(delta.getZ());
            double t = 0.0;
            int visitedBlocks = 0;
            double obstructionLossDb = 0.0;
            int maxBlocks = Math.max(config.getMaxBlocksPerSegment(), 1);
            double multiplier = Math.max(config.getObstructionLossMultiplier(), 0.0);

            while (t < 1.0 && visitedBlocks < maxBlocks) {
                boolean isEndBlock = blockX == endBlockX && blockY == endBlockY && blockZ == endBlockZ;
                double nextT = isEndBlock ? 1.0 : Math.min(Math.min(tMaxX, tMaxY), Math.min(tMaxZ, 1.0));
                double segmentLength = Math.max(nextT - t, 0.0) * rayLength;
                if (segmentLength > 0.0 && sampler.isAvailable(blockX, blockY, blockZ)) {
                    obstructionLossDb += sampler.lossDbPerBlock(blockX, blockY, blockZ) * segmentLength * multiplier;
                }

                visitedBlocks++;
                if (obstructionLossDb > earlyExitLossDb || nextT >= 1.0 || isEndBlock) {
                    break;
                }

                t = nextT;
                if (tMaxX == nextT) {
                    blockX += stepX;
                    tMaxX += tDeltaX;
                }

                if (tMaxY == nextT) {
                    blockY += stepY;
                    tMaxY += tDeltaY;
                }

                if (tMaxZ == nextT) {
                    blockZ += stepZ;
                    tMaxZ += tDeltaZ;
                }
            }

            return new SignalPropagationEngine.SegmentTrace(obstructionLossDb, rayLength, visitedBlocks);
        }
    }

    private final double fresnelRadiusBlocks(double distanceBlocks, double frequencyMhz) {
        double frequencyHz = Math.max(frequencyMhz, 1.0) * 1000000.0;
        double wavelengthMeters = 2.99792458E8 / frequencyHz;
        return Math.sqrt(wavelengthMeters * Math.max(distanceBlocks, 0.0) / 4.0);
    }

    private final double qualityFromLoss(double totalLossDb, double linkBudgetDb, double fadeRangeDb) {
        return Mth.clamp((linkBudgetDb - totalLossDb) / fadeRangeDb, 0.0, 1.0);
    }

    private final double weightedAveragePower(List<SignalPropagationEngine.PathTrace> paths) {
        if (paths.isEmpty()) {
            return 0.0;
        } else {
            Iterable var4 = paths;
            double var5 = 0.0;

            for (Object var8 : var4) {
                SignalPropagationEngine.PathTrace it = (SignalPropagationEngine.PathTrace) var8;
                double var13 = it.getWeight();
                var5 += var13;
            }

            double totalWeight = Math.max(var5, 1.0E-4);
            var4 = paths;
            var5 = 0.0;

            for (Object var18 : var4) {
                SignalPropagationEngine.PathTrace var19 = (SignalPropagationEngine.PathTrace) var18;
                double var21 = var19.getWeight() * INSTANCE.lossToPower(var19.getLossDb());
                var5 += var21;
            }

            return var5 / totalWeight;
        }
    }

    private final double lossToPower(double lossDb) {
        return Math.pow(10.0, -lossDb / 10.0);
    }

    private final double powerToLossDb(double power) {
        return power <= 0.0 ? Double.POSITIVE_INFINITY : -10.0 * Math.log10(power);
    }

    private final int sign(double value) {
        return value > 0.0 ? 1 : (value < 0.0 ? -1 : 0);
    }

    private final double firstBoundaryT(double startAxis, double deltaAxis, int blockAxis, int step) {
        if (step == 0) {
            return Double.POSITIVE_INFINITY;
        } else {
            double boundary = step > 0 ? blockAxis + 1.0 : blockAxis;
            return Math.max((boundary - startAxis) / deltaAxis, 0.0);
        }
    }

    private final double axisDeltaT(double deltaAxis) {
        return deltaAxis == 0.0 ? Double.POSITIVE_INFINITY : 1.0 / Math.abs(deltaAxis);
    }

    private final SignalPropagationEngine.Vector3 minus(SignalPoint $this$minus, SignalPoint other) {
        return new SignalPropagationEngine.Vector3(
                $this$minus.getX() - other.getX(),
                $this$minus.getY() - other.getY(),
                $this$minus.getZ() - other.getZ());
    }

    private final double distanceTo(SignalPoint $this$distanceTo, SignalPoint other) {
        return this.minus($this$distanceTo, other).length();
    }

    private final SignalPoint midpoint(SignalPoint $this$midpoint, SignalPoint other) {
        return new SignalPoint(
                ($this$midpoint.getX() + other.getX()) * 0.5,
                ($this$midpoint.getY() + other.getY()) * 0.5,
                ($this$midpoint.getZ() + other.getZ()) * 0.5);
    }

    private final SignalPoint offset(SignalPoint $this$offset, SignalPropagationEngine.Vector3 vector) {
        return new SignalPoint(
                $this$offset.getX() + vector.getX(),
                $this$offset.getY() + vector.getY(),
                $this$offset.getZ() + vector.getZ());
    }

    private static <T> List<T> take(List<T> list, int n) {
        return list.subList(0, Math.max(0, Math.min(n, list.size())));
    }

    private static <T> List<T> dropFirst(List<T> list) {
        return list.isEmpty() ? list : list.subList(1, list.size());
    }

    private static <T> List<T> concat(List<? extends T> a, List<? extends T> b) {
        List<T> out = new ArrayList<>(a.size() + b.size());
        out.addAll(a);
        out.addAll(b);
        return out;
    }

    private static final class PathTrace {
        private final double lossDb;
        private final double obstructionLossDb;
        private final double weight;
        private final int segments;
        private final int visitedBlocks;

        public PathTrace(double lossDb, double obstructionLossDb, double weight, int segments, int visitedBlocks) {
            this.lossDb = lossDb;
            this.obstructionLossDb = obstructionLossDb;
            this.weight = weight;
            this.segments = segments;
            this.visitedBlocks = visitedBlocks;
        }

        public final double getLossDb() {
            return this.lossDb;
        }

        public final double getObstructionLossDb() {
            return this.obstructionLossDb;
        }

        public final double getWeight() {
            return this.weight;
        }

        public final int getSegments() {
            return this.segments;
        }

        public final int getVisitedBlocks() {
            return this.visitedBlocks;
        }

        public final double component1() {
            return this.lossDb;
        }

        public final double component2() {
            return this.obstructionLossDb;
        }

        public final double component3() {
            return this.weight;
        }

        public final int component4() {
            return this.segments;
        }

        public final int component5() {
            return this.visitedBlocks;
        }

        @NotNull
        public final SignalPropagationEngine.PathTrace copy(
                double lossDb, double obstructionLossDb, double weight, int segments, int visitedBlocks) {
            return new SignalPropagationEngine.PathTrace(lossDb, obstructionLossDb, weight, segments, visitedBlocks);
        }

        @NotNull
        @Override
        public String toString() {
            return "PathTrace(lossDb="
                    + this.lossDb
                    + ", obstructionLossDb="
                    + this.obstructionLossDb
                    + ", weight="
                    + this.weight
                    + ", segments="
                    + this.segments
                    + ", visitedBlocks="
                    + this.visitedBlocks
                    + ")";
        }

        @Override
        public int hashCode() {
            int result = Double.hashCode(this.lossDb);
            result = result * 31 + Double.hashCode(this.obstructionLossDb);
            result = result * 31 + Double.hashCode(this.weight);
            result = result * 31 + Integer.hashCode(this.segments);
            return result * 31 + Integer.hashCode(this.visitedBlocks);
        }

        @Override
        public boolean equals(@Nullable Object other) {
            if (this == other) {
                return true;
            } else if (!(other instanceof SignalPropagationEngine.PathTrace var2)) {
                return false;
            } else if (Double.compare(this.lossDb, var2.lossDb) != 0) {
                return false;
            } else if (Double.compare(this.obstructionLossDb, var2.obstructionLossDb) != 0) {
                return false;
            } else if (Double.compare(this.weight, var2.weight) != 0) {
                return false;
            } else {
                return this.segments != var2.segments ? false : this.visitedBlocks == var2.visitedBlocks;
            }
        }
    }

    private static final class RayBasis {
        @NotNull
        public static final SignalPropagationEngine.RayBasis.Companion Companion =
                new SignalPropagationEngine.RayBasis.Companion();

        @NotNull
        private final SignalPropagationEngine.Vector3 u;

        @NotNull
        private final SignalPropagationEngine.Vector3 v;

        public RayBasis(@NotNull SignalPropagationEngine.Vector3 u, @NotNull SignalPropagationEngine.Vector3 v) {
            super();
            this.u = u;
            this.v = v;
        }

        @NotNull
        public final SignalPropagationEngine.Vector3 getU() {
            return this.u;
        }

        @NotNull
        public final SignalPropagationEngine.Vector3 getV() {
            return this.v;
        }

        @NotNull
        public final SignalPropagationEngine.Vector3 component1() {
            return this.u;
        }

        @NotNull
        public final SignalPropagationEngine.Vector3 component2() {
            return this.v;
        }

        @NotNull
        public final SignalPropagationEngine.RayBasis copy(
                @NotNull SignalPropagationEngine.Vector3 u, @NotNull SignalPropagationEngine.Vector3 v) {
            return new SignalPropagationEngine.RayBasis(u, v);
        }

        @NotNull
        @Override
        public String toString() {
            return "RayBasis(u=" + this.u + ", v=" + this.v + ")";
        }

        @Override
        public int hashCode() {
            int result = this.u.hashCode();
            return result * 31 + this.v.hashCode();
        }

        @Override
        public boolean equals(@Nullable Object other) {
            if (this == other) {
                return true;
            } else if (!(other instanceof SignalPropagationEngine.RayBasis var2)) {
                return false;
            } else {
                return !Objects.equals(this.u, var2.u) ? false : Objects.equals(this.v, var2.v);
            }
        }

        public static final class Companion {
            private Companion() {}

            @NotNull
            public final SignalPropagationEngine.RayBasis forLine(
                    @NotNull SignalPoint start, @NotNull SignalPoint end) {
                SignalPropagationEngine.Vector3 var10000 =
                        SignalPropagationEngine.INSTANCE.minus(end, start).normalizeOrNull();
                if (var10000 == null) {
                    var10000 = new SignalPropagationEngine.Vector3(1.0, 0.0, 0.0);
                }

                SignalPropagationEngine.Vector3 direction = var10000;
                var10000 = direction.cross(SignalPropagationEngine.WORLD_UP).normalizeOrNull();
                if (var10000 == null) {
                    var10000 = direction
                            .cross(new SignalPropagationEngine.Vector3(1.0, 0.0, 0.0))
                            .normalizeOrNull();
                    if (var10000 == null) {
                        var10000 = new SignalPropagationEngine.Vector3(0.0, 0.0, 1.0);
                    }
                }

                SignalPropagationEngine.Vector3 primary = var10000;
                var10000 = direction.cross(primary).normalizeOrNull();
                if (var10000 == null) {
                    var10000 = SignalPropagationEngine.WORLD_UP;
                }

                SignalPropagationEngine.Vector3 secondary = var10000;
                return new SignalPropagationEngine.RayBasis(primary, secondary);
            }
        }
    }

    private static final class RayOffset {
        @NotNull
        private final SignalPropagationEngine.Vector3 vector;

        private final double weight;

        public RayOffset(@NotNull SignalPropagationEngine.Vector3 vector, double weight) {
            super();
            this.vector = vector;
            this.weight = weight;
        }

        @NotNull
        public final SignalPropagationEngine.Vector3 getVector() {
            return this.vector;
        }

        public final double getWeight() {
            return this.weight;
        }

        @NotNull
        public final SignalPropagationEngine.Vector3 component1() {
            return this.vector;
        }

        public final double component2() {
            return this.weight;
        }

        @NotNull
        public final SignalPropagationEngine.RayOffset copy(
                @NotNull SignalPropagationEngine.Vector3 vector, double weight) {
            return new SignalPropagationEngine.RayOffset(vector, weight);
        }

        @NotNull
        @Override
        public String toString() {
            return "RayOffset(vector=" + this.vector + ", weight=" + this.weight + ")";
        }

        @Override
        public int hashCode() {
            int result = this.vector.hashCode();
            return result * 31 + Double.hashCode(this.weight);
        }

        @Override
        public boolean equals(@Nullable Object other) {
            if (this == other) {
                return true;
            } else if (!(other instanceof SignalPropagationEngine.RayOffset var2)) {
                return false;
            } else {
                return !Objects.equals(this.vector, var2.vector)
                        ? false
                        : Double.compare(this.weight, var2.weight) == 0;
            }
        }
    }

    private static final class SegmentTrace {
        private final double obstructionLossDb;
        private final double lengthBlocks;
        private final int visitedBlocks;

        public SegmentTrace(double obstructionLossDb, double lengthBlocks, int visitedBlocks) {
            this.obstructionLossDb = obstructionLossDb;
            this.lengthBlocks = lengthBlocks;
            this.visitedBlocks = visitedBlocks;
        }

        public final double getObstructionLossDb() {
            return this.obstructionLossDb;
        }

        public final double getLengthBlocks() {
            return this.lengthBlocks;
        }

        public final int getVisitedBlocks() {
            return this.visitedBlocks;
        }

        public final double component1() {
            return this.obstructionLossDb;
        }

        public final double component2() {
            return this.lengthBlocks;
        }

        public final int component3() {
            return this.visitedBlocks;
        }

        @NotNull
        public final SignalPropagationEngine.SegmentTrace copy(
                double obstructionLossDb, double lengthBlocks, int visitedBlocks) {
            return new SignalPropagationEngine.SegmentTrace(obstructionLossDb, lengthBlocks, visitedBlocks);
        }

        @NotNull
        @Override
        public String toString() {
            return "SegmentTrace(obstructionLossDb="
                    + this.obstructionLossDb
                    + ", lengthBlocks="
                    + this.lengthBlocks
                    + ", visitedBlocks="
                    + this.visitedBlocks
                    + ")";
        }

        @Override
        public int hashCode() {
            int result = Double.hashCode(this.obstructionLossDb);
            result = result * 31 + Double.hashCode(this.lengthBlocks);
            return result * 31 + Integer.hashCode(this.visitedBlocks);
        }

        @Override
        public boolean equals(@Nullable Object other) {
            if (this == other) {
                return true;
            } else if (!(other instanceof SignalPropagationEngine.SegmentTrace var2)) {
                return false;
            } else if (Double.compare(this.obstructionLossDb, var2.obstructionLossDb) != 0) {
                return false;
            } else {
                return Double.compare(this.lengthBlocks, var2.lengthBlocks) != 0
                        ? false
                        : this.visitedBlocks == var2.visitedBlocks;
            }
        }
    }

    private static final class Vector3 {
        @NotNull
        public static final SignalPropagationEngine.Vector3.Companion Companion =
                new SignalPropagationEngine.Vector3.Companion();

        private final double x;
        private final double y;
        private final double z;

        @NotNull
        private static final SignalPropagationEngine.Vector3 ZERO = new SignalPropagationEngine.Vector3(0.0, 0.0, 0.0);

        public Vector3(double x, double y, double z) {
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

        public final double length() {
            return Math.sqrt(this.x * this.x + this.y * this.y + this.z * this.z);
        }

        @NotNull
        public final SignalPropagationEngine.Vector3 add(@NotNull SignalPropagationEngine.Vector3 other) {
            return new SignalPropagationEngine.Vector3(this.x + other.x, this.y + other.y, this.z + other.z);
        }

        @NotNull
        public final SignalPropagationEngine.Vector3 scale(double value) {
            return new SignalPropagationEngine.Vector3(this.x * value, this.y * value, this.z * value);
        }

        @NotNull
        public final SignalPropagationEngine.Vector3 negate() {
            return new SignalPropagationEngine.Vector3(-this.x, -this.y, -this.z);
        }

        @NotNull
        public final SignalPropagationEngine.Vector3 normalize() {
            SignalPropagationEngine.Vector3 var10000 = this.normalizeOrNull();
            if (var10000 == null) {
                var10000 = ZERO;
            }

            return var10000;
        }

        @Nullable
        public final SignalPropagationEngine.Vector3 normalizeOrNull() {
            double length = this.length();
            return length <= 0.0 ? null : this.scale(1.0 / length);
        }

        @NotNull
        public final SignalPropagationEngine.Vector3 cross(@NotNull SignalPropagationEngine.Vector3 other) {
            return new SignalPropagationEngine.Vector3(
                    this.y * other.z - this.z * other.y,
                    this.z * other.x - this.x * other.z,
                    this.x * other.y - this.y * other.x);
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
        public final SignalPropagationEngine.Vector3 copy(double x, double y, double z) {
            return new SignalPropagationEngine.Vector3(x, y, z);
        }

        @NotNull
        @Override
        public String toString() {
            return "Vector3(x=" + this.x + ", y=" + this.y + ", z=" + this.z + ")";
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
            } else if (!(other instanceof SignalPropagationEngine.Vector3 var2)) {
                return false;
            } else if (Double.compare(this.x, var2.x) != 0) {
                return false;
            } else {
                return Double.compare(this.y, var2.y) != 0 ? false : Double.compare(this.z, var2.z) == 0;
            }
        }

        public static final class Companion {
            private Companion() {}

            @NotNull
            public final SignalPropagationEngine.Vector3 getZERO() {
                return SignalPropagationEngine.Vector3.ZERO;
            }
        }
    }
}
