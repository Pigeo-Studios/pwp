package com.pigeostudios.pwp.warfare.vehicles;

/**
 * Какие чанки вокруг оператора клиент сохранил, пока смотрел камерой дрона (аддон sbw_mavic_extender переносит центр
 * прогруза клиента на дрон и обратно). Копит все центры, которые получал клиент за полёт.
 *
 * <p>Клиент держит чанки в кольцевом буфере с радиусом {@code max(2, viewDistance) + 3} вокруг центра. Чанк, не
 * выходивший за этот радиус ни от одного центра, не затёрт и получал все обновления блоков — слать его заново не
 * нужно. Остальные могли пропасть или устареть.</p>
 */
public final class DroneViewChunks {

    private int minX = Integer.MAX_VALUE;
    private int maxX = Integer.MIN_VALUE;
    private int minZ = Integer.MAX_VALUE;
    private int maxZ = Integer.MIN_VALUE;

    /** Клиенту отправлен новый центр прогруза. */
    public void center(int x, int z) {
        minX = Math.min(minX, x);
        maxX = Math.max(maxX, x);
        minZ = Math.min(minZ, z);
        maxZ = Math.max(maxZ, z);
    }

    /** Чанк всё это время оставался в буфере клиента. Без центров — неизвестно, значит {@code false}. */
    public boolean kept(int x, int z, int viewDistance) {
        if (minX > maxX) return false;
        int range = Math.max(2, viewDistance) + 3;
        return x >= maxX - range && x <= minX + range && z >= maxZ - range && z <= minZ + range;
    }

    /**
     * Чанк в зоне обзора самого оператора: сервер считает, что он у клиента есть, — выбрасывать его нельзя. Кольцо
     * {@code viewDistance + 1} — столько отслеживает ванильный {@code ChunkMap}.
     */
    public static boolean isOperatorChunk(int x, int z, int operatorX, int operatorZ, int viewDistance) {
        int radius = operatorRadius(viewDistance);
        return Math.abs(x - operatorX) <= radius && Math.abs(z - operatorZ) <= radius;
    }

    public static int operatorRadius(int viewDistance) {
        return viewDistance + 1;
    }
}
