package com.pigeostudios.pwp.warfare.map;

/**
 * Луч на сервере без прогрузки чанков: какую долю отрезка можно пройти, не заходя в незагруженный чанк. Серверный
 * {@code level.clip} на дальнюю точку синхронно грузит (и генерирует) каждый чанк по пути — пинг «на 300 блоков» за
 * дальностью прорисовки останавливал бы тик. Обход клеток чанков по лучу (2D DDA по XZ, клетка 16×16).
 */
public final class RayChunks {
    private RayChunks() {}

    /** Загружен ли чанк (координаты чанка). */
    @FunctionalInterface
    public interface Loaded {
        boolean test(int chunkX, int chunkZ);
    }

    /**
     * Доля {@code t ∈ [0, 1]} отрезка (x0,z0)→(x1,z1), которая лежит в загруженных чанках подряд от начала: 1 — весь
     * отрезок, 0 — уже начальный чанк не загружен, иначе — точка входа в первый незагруженный чанк.
     */
    public static double loadedFraction(double x0, double z0, double x1, double z1, Loaded loaded) {
        int cx = Math.floorDiv((int) Math.floor(x0), 16);
        int cz = Math.floorDiv((int) Math.floor(z0), 16);
        if (!loaded.test(cx, cz)) return 0;
        int ex = Math.floorDiv((int) Math.floor(x1), 16);
        int ez = Math.floorDiv((int) Math.floor(z1), 16);
        double dx = x1 - x0, dz = z1 - z0;
        int stepX = dx > 0 ? 1 : dx < 0 ? -1 : 0;
        int stepZ = dz > 0 ? 1 : dz < 0 ? -1 : 0;
        double tMaxX = stepX == 0 ? Double.POSITIVE_INFINITY : ((stepX > 0 ? (cx + 1) * 16.0 : cx * 16.0) - x0) / dx;
        double tMaxZ = stepZ == 0 ? Double.POSITIVE_INFINITY : ((stepZ > 0 ? (cz + 1) * 16.0 : cz * 16.0) - z0) / dz;
        double tDeltaX = stepX == 0 ? Double.POSITIVE_INFINITY : 16.0 / Math.abs(dx);
        double tDeltaZ = stepZ == 0 ? Double.POSITIVE_INFINITY : 16.0 / Math.abs(dz);
        // клеток на пути не больше суммы шагов по осям (+запас): защита от бесконечного цикла на краевых числах
        int guard = Math.abs(ex - cx) + Math.abs(ez - cz) + 2;
        while ((cx != ex || cz != ez) && guard-- > 0) {
            double t;
            if (tMaxX < tMaxZ) {
                t = tMaxX;
                cx += stepX;
                tMaxX += tDeltaX;
            } else {
                t = tMaxZ;
                cz += stepZ;
                tMaxZ += tDeltaZ;
            }
            if (t > 1) break;
            if (!loaded.test(cx, cz)) return Math.max(0, t);
        }
        return 1;
    }
}
