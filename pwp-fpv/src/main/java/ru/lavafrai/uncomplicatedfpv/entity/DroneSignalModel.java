package ru.lavafrai.uncomplicatedfpv.entity;

import it.unimi.dsi.fastutil.objects.Reference2DoubleOpenHashMap;
import java.util.function.DoubleUnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.lavafrai.uncomplicatedfpv.config.ServerConfig;

/**
 * Качество связи оператор → дрон: затухание в свободном пространстве + потери в блоках на лучах зоны Френеля
 * ({@link SignalPropagationEngine}) + помехи РЭБ.
 *
 * <p>PWP: чтение блоков идёт напрямую из секций уже загруженного чанка (без поиска чанка по карте на каждый блок,
 * пустые секции пропускаются целиком), потери считаются один раз на {@link BlockState}, а не по имени блока на
 * каждом шаге луча. Незагруженный чанк сигнал не глушит — как в оригинале.</p>
 */
public final class DroneSignalModel {
    @NotNull
    public static final DroneSignalModel INSTANCE = new DroneSignalModel();

    /** Потери по состоянию блока. Сервер и клиент считают в разных потоках — у каждого своя таблица. */
    private static final ThreadLocal<Reference2DoubleOpenHashMap<BlockState>> STATE_LOSS =
            ThreadLocal.withInitial(() -> {
                Reference2DoubleOpenHashMap<BlockState> map = new Reference2DoubleOpenHashMap<>();
                map.defaultReturnValue(Double.NaN);
                return map;
            });

    private DroneSignalModel() {}

    @NotNull
    public DroneSignalSample evaluate(@NotNull Level level, @NotNull AddonDroneEntity drone, @Nullable Vec3 origin) {
        if (origin == null) return DroneSignalSample.Companion.getFull();
        Double max = DroneSignalRules.INSTANCE.maxDistance(drone);
        if (max == null || max <= 0.0) return DroneSignalSample.Companion.getFull();
        return evaluate(level, drone, origin, max, DoubleUnaryOperator.identity());
    }

    /**
     * Связь из точки {@code origin} с дальностью {@code linkRange} (там связь в поле рвётся); {@code rebLoss} —
     * поправка потерь от РЭБ (PWP: ретранслятор гасит РЭБ у мачты, {@link DroneRelayLink}).
     */
    @NotNull
    public DroneSignalSample evaluate(
            @NotNull Level level,
            @NotNull AddonDroneEntity drone,
            @NotNull Vec3 origin,
            double linkRange,
            @NotNull DoubleUnaryOperator rebLoss) {
        double maxDistance = DroneSignalRules.INSTANCE.modelDistance(linkRange);

        SignalPropagationConfig config = new SignalPropagationConfig(
                maxDistance,
                ServerConfig.boolOr(ServerConfig.SIGNAL_OBSTRUCTIONS_ENABLED, true),
                ServerConfig.doubleOr(ServerConfig.SIGNAL_OBSTRUCTION_LOSS_MULTIPLIER, 1.0),
                ServerConfig.doubleOr(ServerConfig.SIGNAL_LINK_MARGIN_DB, 4.0),
                ServerConfig.doubleOr(ServerConfig.SIGNAL_FADE_RANGE_DB, 20.0),
                ServerConfig.doubleOr(ServerConfig.SIGNAL_FREQUENCY_MHZ, 2400.0),
                ServerConfig.intOr(ServerConfig.SIGNAL_BASE_RAY_COUNT, 5),
                ServerConfig.intOr(ServerConfig.SIGNAL_MAX_RAY_SEGMENTS, 13),
                ServerConfig.boolOr(ServerConfig.SIGNAL_DIFFRACTION_ENABLED, true),
                ServerConfig.doubleOr(ServerConfig.SIGNAL_DIFFRACTION_PENALTY_DB, 8.0),
                ServerConfig.doubleOr(ServerConfig.SIGNAL_DIFFRACTION_OFFSET_BLOCKS, 8.0),
                2048,
                12.0);
        SignalPropagationResult result = SignalPropagationEngine.INSTANCE.evaluate(
                new LevelSampler(level), point(origin), point(drone.position()), config);
        RebInterferenceSample rebRaw = RebSignalInterference.INSTANCE.evaluate(drone);
        RebInterferenceSample reb =
                new RebInterferenceSample(rebRaw.getFactor(), rebLoss.applyAsDouble(rebRaw.getLossDb()));
        double totalLossDb = result.getTotalLossDb() + reb.getLossDb();
        return new DroneSignalSample(
                signalQuality(totalLossDb, result.getMaxLossDb()),
                result.getDistanceBlocks(),
                distanceFromLossDb(totalLossDb),
                result.getDistanceLossDb(),
                result.getObstructionLossDb() + reb.getLossDb(),
                totalLossDb,
                result.getMaxLossDb(),
                result.getDirectLossDb(),
                result.getDiffractedLossDb(),
                result.getRaySegments(),
                result.getVisitedBlocks(),
                reb.getFactor(),
                reb.getLossDb());
    }

    public double distanceLossDb(double distanceBlocks) {
        return SignalPropagationEngine.INSTANCE.distanceLossDb(distanceBlocks);
    }

    public double distanceFromLossDb(double lossDb) {
        return SignalPropagationEngine.INSTANCE.distanceFromLossDb(lossDb);
    }

    private static double signalQuality(double totalLossDb, double maxLossDb) {
        double linkBudgetDb = maxLossDb + ServerConfig.doubleOr(ServerConfig.SIGNAL_LINK_MARGIN_DB, 4.0);
        double fade = Math.max(ServerConfig.doubleOr(ServerConfig.SIGNAL_FADE_RANGE_DB, 20.0), 1.0);
        return Math.max(0.0, Math.min(1.0, (linkBudgetDb - totalLossDb) / fade));
    }

    private static SignalPoint point(Vec3 v) {
        return new SignalPoint(v.x, v.y, v.z);
    }

    /** Потери на блок (дБ) для состояния; считается один раз на состояние. */
    static double stateLossDb(BlockState state) {
        if (state.isAir()) return 0.0;
        Reference2DoubleOpenHashMap<BlockState> cache = STATE_LOSS.get();
        double cached = cache.getDouble(state);
        if (!Double.isNaN(cached)) return cached;
        double loss;
        if (!state.getFluidState().isEmpty()) {
            loss = 0.1;
        } else if (state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)
                .isEmpty()) {
            loss = 0.0;
        } else {
            loss = baseBlockLossDb(state);
        }
        cache.put(state, loss);
        return loss;
    }

    private static double baseBlockLossDb(BlockState state) {
        ResourceLocation key = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        if (key == null) return 1.0;
        String path = key.getPath();
        if (isRadioTransparentVegetation(path)) return 0.0;
        if (path.contains("glass")) return 0.15;
        if (path.contains("wool") || path.contains("carpet")) return 0.25;
        if (path.contains("planks") || path.contains("log") || path.contains("wood")) return 0.6;
        if (path.contains("dirt") || path.contains("grass") || path.contains("mud")) return 0.9;
        if (path.contains("sand") || path.contains("gravel")) return 1.0;
        if (path.contains("stone") || path.contains("brick") || path.contains("slate") || path.contains("concrete")) {
            return 1.2;
        }
        if (path.contains("iron")
                || path.contains("steel")
                || path.contains("copper")
                || path.contains("gold")
                || path.contains("netherite")) {
            return 5.0;
        }
        return 1.0;
    }

    private static boolean isRadioTransparentVegetation(String path) {
        if (path.equals("grass_block")) return false;
        return path.contains("grass")
                || path.contains("fern")
                || path.contains("flower")
                || path.contains("leaves")
                || path.contains("vine")
                || path.contains("sapling")
                || path.contains("bush")
                || path.contains("crop")
                || path.contains("wheat")
                || path.contains("carrot")
                || path.contains("potato")
                || path.contains("beetroot")
                || path.contains("kelp")
                || path.contains("seagrass")
                || path.contains("sugar_cane")
                || path.contains("bamboo")
                || path.equals("moss_carpet");
    }

    /**
     * Чтение блоков для лучей. Луч идёт по соседним блокам, поэтому последний чанк кэшируется: поиск в карте чанков
     * — один раз на 16 блоков пути, а не на каждый блок. Чанк берётся только уже загруженный ({@code getChunkNow}).
     */
    private static final class LevelSampler implements SignalBlockLossSampler {
        private final Level level;
        private final int minSection;
        private final int maxSection;
        private int chunkX = Integer.MIN_VALUE;
        private int chunkZ = Integer.MIN_VALUE;

        @Nullable
        private LevelChunk chunk;

        LevelSampler(Level level) {
            this.level = level;
            this.minSection = level.getMinSection();
            this.maxSection = level.getMaxSection();
        }

        @Nullable
        private LevelChunk chunkAt(int x, int z) {
            int cx = x >> 4;
            int cz = z >> 4;
            if (cx != chunkX || cz != chunkZ) {
                chunkX = cx;
                chunkZ = cz;
                chunk = level.getChunkSource().getChunkNow(cx, cz);
            }
            return chunk;
        }

        @Override
        public boolean isAvailable(int x, int y, int z) {
            int sy = y >> 4;
            return sy >= minSection && sy < maxSection && chunkAt(x, z) != null;
        }

        @Override
        public double lossDbPerBlock(int x, int y, int z) {
            LevelChunk c = chunkAt(x, z);
            if (c == null) return 0.0;
            int index = (y >> 4) - minSection;
            LevelChunkSection[] sections = c.getSections();
            if (index < 0 || index >= sections.length) return 0.0;
            LevelChunkSection section = sections[index];
            if (section.hasOnlyAir()) return 0.0;
            return stateLossDb(section.getBlockState(x & 15, y & 15, z & 15));
        }
    }
}
