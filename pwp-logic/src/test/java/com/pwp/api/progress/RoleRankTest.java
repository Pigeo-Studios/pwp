package com.pwp.api.progress;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class RoleRankTest {
    private static long minutes(long m) {
        return m * 60;
    }

    @Test
    void costsAndTotal() {
        assertEquals(3, RoleRank.cost(1));
        assertEquals(3, RoleRank.cost(4));
        assertEquals(6, RoleRank.cost(5));
        assertEquals(6, RoleRank.cost(10));
        assertEquals(8, RoleRank.cost(11));
        assertEquals(10, RoleRank.cost(16));
        assertEquals(12, RoleRank.cost(19));
        assertEquals(0, RoleRank.cost(20));
        assertEquals(140, RoleRank.pointsTo(20));
        // ~23 часа на роль
        assertEquals(1400, 140 * RoleRank.SECONDS_PER_POINT / 60);
    }

    @Test
    void levelsByTime() {
        assertEquals(1, RoleRank.level(0));
        assertEquals(1, RoleRank.level(minutes(29)));
        assertEquals(2, RoleRank.level(minutes(30))); // 3 очка
        assertEquals(5, RoleRank.level(minutes(120))); // 12 очков
        assertEquals(6, RoleRank.level(minutes(180))); // 18
        assertEquals(18, RoleRank.level(minutes(1279)));
        assertEquals(19, RoleRank.level(minutes(1280))); // 128 очков
        assertEquals(20, RoleRank.level(minutes(1400)));
        assertEquals(20, RoleRank.level(minutes(99_999)));
        assertEquals(0F, RoleRank.progress(minutes(30)), 1e-6);
        assertEquals(1F / 3F, RoleRank.progress(minutes(40)), 1e-6);
        assertEquals(1F, RoleRank.progress(minutes(1400)), 1e-6);
        assertEquals(1, RoleRank.level(-5));
    }

    @Test
    void roleKeyWithoutFaction() {
        assertEquals("rifleman", RoleRank.roleKey("Rifleman"));
        assertEquals("drone_operator", RoleRank.roleKey("Drone Operator"));
        assertEquals("anti_air", RoleRank.roleKey("Anti_air"));
        assertEquals("", RoleRank.roleKey("Unassigned"));
        assertEquals("", RoleRank.roleKey(" "));
        assertEquals("", RoleRank.roleKey(null));
    }

    @Test
    void everyRankHasPng() {
        Path dir = Path.of("..", "pwp-core", "src", "main", "resources", "assets", "pwp_cosmetics", "textures", "rank");
        for (int l = 1; l <= RoleRank.MAX_LEVEL; l++) {
            assertTrue(Files.isRegularFile(dir.resolve("rank_" + l + ".png")), "нет значка ранга " + l);
        }
    }
}
