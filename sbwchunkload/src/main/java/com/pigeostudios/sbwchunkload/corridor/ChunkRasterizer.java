package com.pigeostudios.sbwchunkload.corridor;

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
 * <p>2.4.2: chunks are collected in a plain {@code long[]} sized up front
 * (a straight segment visits a known number of chunks), then sorted and
 * de-duplicated in place — no hash set per call on the per-tick bullet path.
 * The result is sorted, which lets {@link com.pigeostudios.sbwchunkload.ticket.ChunkTicketManager#applyCorridor}
 * merge two corridors in a single pass.</p>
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

        int radius = Math.max(1, width) - 1;
        if (startX == endX && startZ == endZ) {
            Buffer single = new Buffer((2 * radius + 1) * (2 * radius + 1));
            single.addWithWidth(startX, startZ, radius);
            return single.sortedUnique();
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
        // Line cells: start + one per step + two per exact corner + final, each
        // expanded to a (2r+1)^2 square. The buffer still grows if it must.
        int side = 2 * radius + 1;
        Buffer chunks = new Buffer((guard + 4) * side * side);
        chunks.addWithWidth(startX, startZ, radius);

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
                if (stepX != 0) chunks.addWithWidth(chunkX + stepX, chunkZ, radius);
                if (stepZ != 0) chunks.addWithWidth(chunkX, chunkZ + stepZ, radius);
                chunkX += stepX;
                chunkZ += stepZ;
                tMaxX += tDeltaX;
                tMaxZ += tDeltaZ;
            }
            chunks.addWithWidth(chunkX, chunkZ, radius);
        }

        // Defensive final chunk: should already be present via the loop.
        chunks.addWithWidth(endX, endZ, radius);
        return chunks.sortedUnique();
    }

    private static int chunkCoordinate(double coordinate) {
        if (!Double.isFinite(coordinate)) return 0;
        return (int) Math.floor(coordinate / CHUNK_SIZE);
    }

    /** Growable primitive buffer of chunk keys; duplicates are removed at the end. */
    private static final class Buffer {
        private long[] keys;
        private int size;

        Buffer(int capacity) {
            keys = new long[Math.max(4, capacity)];
        }

        void addWithWidth(int chunkX, int chunkZ, int radius) {
            if (radius == 0) {
                add(ChunkPos.asLong(chunkX, chunkZ));
                return;
            }
            for (int ox = -radius; ox <= radius; ox++) {
                for (int oz = -radius; oz <= radius; oz++) {
                    add(ChunkPos.asLong(chunkX + ox, chunkZ + oz));
                }
            }
        }

        private void add(long key) {
            if (size == keys.length) keys = Arrays.copyOf(keys, size * 2);
            keys[size++] = key;
        }

        /** Sorted, duplicate-free array (required by the merge in applyCorridor). */
        long[] sortedUnique() {
            Arrays.sort(keys, 0, size);
            int n = 0;
            for (int i = 0; i < size; i++) {
                if (n == 0 || keys[i] != keys[n - 1]) keys[n++] = keys[i];
            }
            return n == keys.length ? keys : Arrays.copyOf(keys, n);
        }
    }
}
