package com.pigeostudios.sbwchunkload.corridor;

/**
 * Коридор снаряда — отсортированный массив ключей ChunkPos без дублей (его
 * строит {@link ChunkRasterizer}). Слияние старого и нового коридора делает
 * {@code ChunkTicketManager.applyCorridor} за один проход.
 */
public final class ChunkCorridor {

    private ChunkCorridor() {}

    /** Binary search in a sorted corridor. */
    public static boolean contains(long[] corridor, long chunkKey) {
        return java.util.Arrays.binarySearch(corridor, chunkKey) >= 0;
    }
}
