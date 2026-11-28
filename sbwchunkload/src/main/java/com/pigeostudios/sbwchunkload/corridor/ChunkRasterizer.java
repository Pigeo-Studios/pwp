package com.pigeostudios.sbwchunkload.corridor;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Arrays;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/**
 * Rasterises a projectile trajectory into chunk keys. Pure math: no ticket or
 * tracking logic. The ticket holds a whole Y column, so only the XZ plane is
 * relevant.
 *
 * <p>Uses an Amanatides-Woo style DDA traversal instead of sampling by a fixed
 * step. Every chunk the segment actually crosses is visited exactly once, even
 * for fast bullets that cross several chunk borders in one tick and even for
 * negative coordinates.</p>
 *
 * <p>2.4.1: chunks are collected in a primitive fastutil set (no {@code Long}
 * boxing) and returned sorted, which lets {@link ChunkCorridor} diff two
 * corridors with a single merge pass.</p>
 */
public final class ChunkRasterizer {

    private static final double CHUNK_SIZE = 16.0;

    private ChunkRasterizer() {}

    /**
     * Corridor from {@code from} to {@code to} (inclusive) with optional width.
     *
     * @param width corridor width in chunks (1 = line, 2 = + one neighbour layer)
     */
    public static long[] buildCorridor(Vec3 from, Vec3 to, int width) {
        int startX = chunkCoordinate(from.x);
        int startZ = chunkCoordinate(from.z);
        int endX = chunkCoordinate(to.x);
        int endZ = chunkCoordinate(to.z);

        LongOpenHashSet chunks = new LongOpenHashSet(16);
        addWithWidth(chunks, startX, startZ, width);
        if (startX == endX && startZ == endZ) {
            return toArray(chunks);
        }

        double dx = to.x - from.x;
        double dz = to.z - from.z;

        int stepX = dx > 0 ? 1 : (dx < 0 ? -1 : 0);
        int stepZ = dz > 0 ? 1 : (dz < 0 ? -1 : 0);

        double tDeltaX = stepX == 0 ? Double.POSITIVE_INFINITY : CHUNK_SIZE / Math.abs(dx);
        double tDeltaZ = stepZ == 0 ? Double.POSITIVE_INFINITY : CHUNK_SIZE / Math.abs(dz);

        double tMaxX = stepX == 0
                ? Double.POSITIVE_INFINITY
                : ((stepX > 0 ? (startX + 1) * CHUNK_SIZE : startX * CHUNK_SIZE) - from.x) / dx;
        double tMaxZ = stepZ == 0
                ? Double.POSITIVE_INFINITY
                : ((stepZ > 0 ? (startZ + 1) * CHUNK_SIZE : startZ * CHUNK_SIZE) - from.z) / dz;

        // A straight segment can cross at most |dx|+|dz| borders. The extra
        // margin covers a corner step and floating-point edge cases; the guard
        // also makes the loop unconditionally safe for malformed coordinates.
        int guard = Math.abs(endX - startX) + Math.abs(endZ - startZ) + 8;

        int chunkX = startX;
        int chunkZ = startZ;
        while ((chunkX != endX || chunkZ != endZ) && guard-- > 0) {
            if (tMaxX < tMaxZ) {
                chunkX += stepX;
                tMaxX += tDeltaX;
            } else if (tMaxZ < tMaxX) {
                chunkZ += stepZ;
                tMaxZ += tDeltaZ;
            } else {
                // Exact corner: the segment touches two neighbouring chunks.
                // Add both before stepping diagonally (supercover behaviour).
                if (stepX != 0) addWithWidth(chunks, chunkX + stepX, chunkZ, width);
                if (stepZ != 0) addWithWidth(chunks, chunkX, chunkZ + stepZ, width);
                chunkX += stepX;
                chunkZ += stepZ;
                tMaxX += tDeltaX;
                tMaxZ += tDeltaZ;
            }
            addWithWidth(chunks, chunkX, chunkZ, width);
        }

        // Defensive final chunk: should already be present via the loop.
        addWithWidth(chunks, endX, endZ, width);
        return toArray(chunks);
    }

    private static int chunkCoordinate(double coordinate) {
        if (!Double.isFinite(coordinate)) return 0;
        return (int) Math.floor(coordinate / CHUNK_SIZE);
    }

    private static void addWithWidth(LongOpenHashSet chunks, int chunkX, int chunkZ, int width) {
        int radius = Math.max(1, width) - 1;
        if (radius == 0) {
            chunks.add(ChunkPos.asLong(chunkX, chunkZ));
            return;
        }
        for (int ox = -radius; ox <= radius; ox++) {
            for (int oz = -radius; oz <= radius; oz++) {
                chunks.add(ChunkPos.asLong(chunkX + ox, chunkZ + oz));
            }
        }
    }

    /** Sorted, duplicate-free array (required by ChunkCorridor.diff). */
    private static long[] toArray(LongOpenHashSet chunks) {
        long[] result = chunks.toLongArray();
        Arrays.sort(result);
        return result;
    }
}
