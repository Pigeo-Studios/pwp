package ru.lavafrai.uncomplicatedfpv.util;

import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.jetbrains.annotations.NotNull;

/** Принудительная прогрузка чанков со счётчиком ссылок (Шахед держит чанки по пути полёта). */
public final class ChunkLoadManager {
    private static final Map<ServerLevel, Object2IntOpenHashMap<ChunkPos>> REF_COUNTS = new WeakHashMap<>();

    private ChunkLoadManager() {}

    public static void forceChunk(@NotNull ServerLevel level, @NotNull ChunkPos pos) {
        Object2IntOpenHashMap<ChunkPos> counts = REF_COUNTS.computeIfAbsent(level, l -> new Object2IntOpenHashMap<>());
        int count = counts.getInt(pos);
        counts.put(pos, count + 1);
        if (count == 0) level.setChunkForced(pos.x, pos.z, true);
    }

    public static void releaseChunk(@NotNull ServerLevel level, @NotNull ChunkPos pos) {
        Object2IntOpenHashMap<ChunkPos> counts = REF_COUNTS.get(level);
        if (counts == null || !counts.containsKey(pos)) return;
        int count = counts.getInt(pos) - 1;
        if (count <= 0) {
            counts.removeInt(pos);
            level.setChunkForced(pos.x, pos.z, false);
        } else {
            counts.put(pos, count);
        }
    }
}
