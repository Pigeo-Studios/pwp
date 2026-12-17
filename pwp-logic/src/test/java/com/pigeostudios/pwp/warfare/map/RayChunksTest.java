package com.pigeostudios.pwp.warfare.map;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RayChunksTest {
    @Test
    void allLoadedGivesWholeRay() {
        assertEquals(1.0, RayChunks.loadedFraction(0.5, 0.5, 300, 120, (x, z) -> true), 1e-9);
    }

    @Test
    void startUnloadedGivesZero() {
        assertEquals(0.0, RayChunks.loadedFraction(0.5, 0.5, 300, 0.5, (x, z) -> false), 1e-9);
    }

    @Test
    void stopsAtFirstUnloadedChunkAlongX() {
        // загружены чанки x = 0..2 (блоки 0..47): луч из 8 на 308 входит в чанк 3 на x = 48
        double t = RayChunks.loadedFraction(8, 8, 308, 8, (x, z) -> z == 0 && x >= 0 && x <= 2);
        assertEquals((48 - 8) / 300.0, t, 1e-9);
    }

    @Test
    void negativeDirectionAndDiagonal() {
        Set<Long> loaded = new HashSet<>();
        for (int x = -3; x <= 0; x++) for (int z = -3; z <= 0; z++) loaded.add(((long) x << 32) ^ (z & 0xffffffffL));
        RayChunks.Loaded test = (x, z) -> loaded.contains(((long) x << 32) ^ (z & 0xffffffffL));
        // из (-1,-1) в (-201,-201): выход из загруженного квадрата при x = z = -48
        double t = RayChunks.loadedFraction(-1, -1, -201, -201, test);
        assertEquals(47 / 200.0, t, 1e-9);
    }

    @Test
    void verticalRayStaysInOneChunk() {
        assertEquals(1.0, RayChunks.loadedFraction(5, 5, 5, 5, (x, z) -> x == 0 && z == 0), 1e-9);
    }
}
