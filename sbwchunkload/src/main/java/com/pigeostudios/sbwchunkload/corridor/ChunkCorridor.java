package com.pigeostudios.sbwchunkload.corridor;

/**
 * Логика коридора снаряда: старый список чанков -> новый список чанков.
 * Считает, что ушло, что добавилось и что осталось. Чистая математика над
 * long[]-ключами ChunkPos — приложение тикетов делает ChunkTicketManager
 * через Tracker.
 *
 * <p>2.4.1: оба коридора приходят из {@link ChunkRasterizer} уже
 * отсортированными и без дублей, поэтому diff — один линейный проход
 * слиянием без HashSet и без боксинга {@code Long}.</p>
 */
public final class ChunkCorridor {

    private static final long[] EMPTY = new long[0];

    private ChunkCorridor() {}

    /**
     * Сравнивает старый и новый коридоры. Оба массива должны быть
     * отсортированы по возрастанию и не содержать дублей.
     */
    public static ChunkCorridorDiff diff(long[] oldCorridor, long[] newCorridor) {
        if (oldCorridor.length == 0) {
            return new ChunkCorridorDiff(newCorridor, EMPTY, EMPTY);
        }
        if (newCorridor.length == 0) {
            return new ChunkCorridorDiff(EMPTY, EMPTY, oldCorridor);
        }

        long[] added = new long[newCorridor.length];
        long[] retained = new long[Math.min(oldCorridor.length, newCorridor.length)];
        long[] removed = new long[oldCorridor.length];
        int a = 0, r = 0, d = 0;

        int i = 0, j = 0;
        while (i < oldCorridor.length && j < newCorridor.length) {
            long o = oldCorridor[i];
            long n = newCorridor[j];
            if (o == n) {
                retained[r++] = o;
                i++;
                j++;
            } else if (o < n) {
                removed[d++] = o;
                i++;
            } else {
                added[a++] = n;
                j++;
            }
        }
        while (i < oldCorridor.length) removed[d++] = oldCorridor[i++];
        while (j < newCorridor.length) added[a++] = newCorridor[j++];

        return new ChunkCorridorDiff(trim(added, a), trim(retained, r), trim(removed, d));
    }

    /** Binary search in a sorted corridor. */
    public static boolean contains(long[] corridor, long chunkKey) {
        return java.util.Arrays.binarySearch(corridor, chunkKey) >= 0;
    }

    private static long[] trim(long[] array, int length) {
        if (length == 0) return EMPTY;
        return length == array.length ? array : java.util.Arrays.copyOf(array, length);
    }
}
