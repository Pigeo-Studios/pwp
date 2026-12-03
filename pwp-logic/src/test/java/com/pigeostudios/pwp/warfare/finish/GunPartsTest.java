package com.pigeostudios.pwp.warfare.finish;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pigeostudios.pwp.warfare.finish.GunParts.Cube;
import com.pigeostudios.pwp.warfare.finish.GunParts.Material;
import com.pigeostudios.pwp.warfare.finish.GunParts.Role;
import com.pwp.api.cosmetics.GunFinish;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GunPartsTest {
    @Test
    void rolesFromRealBoneNames() {
        // имена из моделей CIBR и tacz_default_gun
        assertEquals(Role.SKIP, GunParts.role("lefthand_pos"));
        assertEquals(Role.SKIP, GunParts.role("bullet_in_mag"));
        assertEquals(Role.SKIP, GunParts.role("762x4"));
        assertEquals(Role.SKIP, GunParts.role("sight_illuminated"));
        assertEquals(Role.SKIP, GunParts.role("rear_sight_illuminated"));
        assertEquals(Role.ACTION, GunParts.role("mag_release"), "защёлка — механика, не магазин");
        assertEquals(Role.ACTION, GunParts.role("magrelease"));
        assertEquals(Role.ACTION, GunParts.role("charging_handle"));
        assertEquals(Role.ACTION, GunParts.role("trigger_guard"));
        assertEquals(Role.ACTION, GunParts.role("bolt_rotate"));
        assertEquals(Role.ACTION, GunParts.role("pins"));
        assertEquals(Role.MAG, GunParts.role("mag_standard"));
        assertEquals(Role.MAG, GunParts.role("magazineshort"));
        assertEquals(Role.BARREL, GunParts.role("muzzle_default"));
        assertEquals(Role.BARREL, GunParts.role("barrel9"));
        assertEquals(Role.SIGHT, GunParts.role("mount"));
        assertEquals(Role.SIGHT, GunParts.role("carry_handle"), "ручка-прицел — не рукоять");
        assertEquals(Role.STOCK, GunParts.role("ar_stock_adapter"));
        assertEquals(Role.FORE, GunParts.role("handguard_tactical"));
        assertEquals(Role.GRIP, GunParts.role("Handle2"));
        assertEquals(Role.GRIP, GunParts.role("foregrip"));
        assertEquals(Role.METAL, GunParts.role("steel"));
        assertNull(GunParts.role("slide_base"), "кожух пистолета красят, как корпус");
        assertEquals(Role.ACTION, GunParts.role("slide_release"));
        // контейнеры и безымянные — без роли
        for (String n : List.of(
                "Gunbody",
                "main_body",
                "body",
                "upper",
                "lower",
                "GunFront",
                "bone7",
                "octagon3",
                "group25",
                "root",
                "rail2",
                "righthand_and_gun",
                "akm_default")) assertNull(GunParts.role(n), n);
        assertEquals(Role.SKIP, GunParts.role("righthand"), "точка руки");
        assertEquals(Role.SKIP, GunParts.role("lefthand2"));
        assertNull(GunParts.role(""));
        assertNull(GunParts.role((String) null));
    }

    @Test
    void roleWalksUpToNamedAncestor() {
        assertEquals(Role.BARREL, GunParts.role(List.of("octagon3", "group2", "barrel", "body")));
        assertNull(GunParts.role(List.of("bone12", "Gunbody", "root")));
    }

    @Test
    void woodColours() {
        // орех тёмный, орех, бук, красное дерево, почти чёрное дерево
        for (int c : new int[] {0xFF3C2618, 0xFF5A3723, 0xFFBE8C5A, 0xFF6E2D1E, 0xFF1C120C, 0xFF8A4A2E, 0xFF5A2A20})
            assertTrue(GunParts.woodPixel(c), Integer.toHexString(c));
        // средние цвета деревянных деталей паков: kar98, АК, приклад type56, СВД, ППШ
        for (int c : new int[] {0xFF422824, 0xFF4C302C, 0xFF48312E, 0xFF853F22, 0xFF7D4940})
            assertTrue(GunParts.woodPixel(c), "дерево пака " + Integer.toHexString(c));
        // тан-пластик паков: FN Evolys, SCAR-L
        for (int c : new int[] {0xFF856352, 0xFF7A5949, 0xFF85684F, 0xFF6C5241})
            assertFalse(GunParts.woodPixel(c), "тан-пластик " + Integer.toHexString(c));
        // койот/FDE, песок, латунь, олива, красная деталь, воронёный металл, чёрное, белое, прозрачное
        for (int c : new int[] {
            0xFF967850,
            0xFF785F41,
            0xFFC2A878,
            0xFFB48C3C,
            0xFF5E6A3E,
            0xFFC82828,
            0xFF303234,
            0xFF101010,
            0xFFF0F0F0,
            0x008A4A2E
        }) assertFalse(GunParts.woodPixel(c), Integer.toHexString(c));
    }

    @Test
    void longThinIsBarrelShape() {
        assertTrue(GunParts.longThin(1, 1, 30), "ствол");
        assertTrue(GunParts.longThin(0.6, 1.2, 28), "грань восьмигранного ствола");
        assertTrue(GunParts.longThin(1.5, 1.5, 15), "газовая трубка");
        assertFalse(GunParts.longThin(0.5, 2, 12), "планка цевья");
        assertFalse(GunParts.longThin(3, 1, 20), "планка Пикатинни");
        assertFalse(GunParts.longThin(4, 5, 12), "приклад");
    }

    private static Cube cube(double x0, double z0, double x1, double z1, int wood, int px) {
        return new Cube(x0, 0, z0, x1, 1, z1, wood, px);
    }

    @Test
    void decideByRoleColourAndShape() {
        Cube woody = cube(0, 0, 4, 6, 9, 10), grey = cube(0, 0, 4, 6, 0, 10), rod = cube(0, 0, 1, 30, 0, 10);
        assertEquals(Material.SKIP, GunParts.decide(Role.SKIP, woody));
        assertEquals(Material.METAL, GunParts.decide(Role.BARREL, woody));
        assertEquals(Material.METAL, GunParts.decide(Role.ACTION, grey));
        assertEquals(Material.MAG, GunParts.decide(Role.MAG, woody), "бакелитовый магазин — магазин");
        assertEquals(Material.SIGHT, GunParts.decide(Role.SIGHT, grey));
        assertEquals(Material.WOOD, GunParts.decide(Role.STOCK, woody));
        assertEquals(Material.PAINT, GunParts.decide(Role.STOCK, grey), "пластиковый приклад");
        assertEquals(Material.WOOD, GunParts.decide(null, woody), "ложе kar98 в Gunbody");
        assertEquals(Material.METAL, GunParts.decide(null, rod), "ствол в контейнере");
        assertEquals(Material.PAINT, GunParts.decide(null, grey), "ствольная коробка");
        assertEquals(Material.PAINT, GunParts.decide(Role.FORE, rod), "цевьё по имени — не металл по форме");
    }

    @Test
    void ambiguousCubesFollowNeighbours() {
        // приклад: три уверенно деревянных кубика и пограничный между ними
        List<Cube> cubes = List.of(
                cube(0, 0, 2, 2, 10, 10),
                cube(2, 0, 4, 2, 9, 10),
                cube(4, 0, 6, 2, 4, 10), // 40 % — без соседей был бы PAINT
                cube(6, 0, 8, 2, 10, 10),
                cube(20, 20, 22, 22, 6, 10)); // 60 %, но соседей нет — остаётся как решил цвет
        Material[] mats = new Material[cubes.size()];
        boolean[] amb = new boolean[cubes.size()];
        for (int i = 0; i < cubes.size(); i++) {
            mats[i] = GunParts.decide(Role.STOCK, cubes.get(i));
            amb[i] = GunParts.ambiguous(Role.STOCK, cubes.get(i));
        }
        assertEquals(Material.PAINT, mats[2]);
        assertTrue(amb[2] && amb[4] && !amb[0]);
        GunParts.smooth(cubes, mats, amb);
        assertEquals(Material.WOOD, mats[2], "пограничный кубик приклада — дерево, как соседи");
        assertEquals(Material.WOOD, mats[4]);
        assertFalse(GunParts.ambiguous(Role.BARREL, cubes.get(2)), "у металла по имени цвет не спорный");
    }

    @Test
    void whatEachFinishPaints() {
        GunFinish plain = GunFinish.WOODLAND, full = GunFinish.GILDED;
        assertTrue(GunParts.paints(plain, Material.PAINT) && GunParts.paints(plain, Material.MAG));
        assertFalse(GunParts.paints(plain, Material.WOOD) || GunParts.paints(plain, Material.METAL));
        assertFalse(GunParts.paints(plain, Material.SIGHT));
        assertTrue(GunParts.paints(full, Material.WOOD) && GunParts.paints(full, Material.METAL));
        for (GunFinish f : GunFinish.values()) assertFalse(GunParts.paints(f, Material.SKIP), f.id());
        assertFalse(GunParts.paints(null, Material.PAINT));
    }

    @Test
    void lodCubeTakesMaterialFromFullModel() {
        // полная модель: магазин, ствол, служебная точка руки поверх магазина
        List<double[]> ref = List.of(
                new double[] {0, -10, 0, 2, 0, 4}, new double[] {0, 2, -30, 1, 3, 0}, new double[] {0, -10, 0, 2, 0, 4
                });
        List<Material> mats = List.of(Material.MAG, Material.METAL, Material.SKIP);
        // кубик LOD — магазин одним бруском, чуть шире
        assertEquals(Material.MAG, GunParts.vote(new double[] {-0.5, -9, 0, 2.5, -1, 4}, ref, mats));
        assertEquals(Material.METAL, GunParts.vote(new double[] {0, 2, -28, 1, 3, -2}, ref, mats));
        assertNull(GunParts.vote(new double[] {50, 50, 50, 51, 51, 51}, ref, mats), "нет пересечений");
        // плоский кубик (толщина 0) всё равно пересекается
        assertEquals(Material.MAG, GunParts.vote(new double[] {1, -5, 2, 1, -4, 3}, ref, mats));
    }

    @Test
    void lodVoteUsesSurfaceAndCountsNestedVariantsOnce() {
        // кожух пистолета: полые пластины-корпус вокруг ствола; LOD — сплошной брусок
        List<double[]> slide = List.of(
                new double[] {0, 0, 0, 4, 0.5, 20},
                new double[] {0, 3.5, 0, 4, 4, 20},
                new double[] {0, 0, 0, 0.5, 4, 20},
                new double[] {3.5, 0, 0, 4, 4, 20},
                new double[] {0, 0, 0, 4, 4, 0.5},
                new double[] {0, 0, 19.5, 4, 4, 20},
                new double[] {1, 1, 0, 3, 3, 20});
        List<Material> slideMats = List.of(
                Material.PAINT,
                Material.PAINT,
                Material.PAINT,
                Material.PAINT,
                Material.PAINT,
                Material.PAINT,
                Material.METAL);
        assertEquals(Material.PAINT, GunParts.vote(new double[] {0, 0, 0, 4, 4, 20}, slide, slideMats));
        // крышка коробки над четырьмя вложенными вариантами магазина: магазины чуть заходят в коробку
        List<double[]> recv = List.of(
                new double[] {0, 0, 0, 4, 4, 20},
                new double[] {1, -10, 8, 3, 1, 12},
                new double[] {1, -12, 8, 3, 1, 12},
                new double[] {1, -14, 8, 3, 1, 12},
                new double[] {1, -16, 8, 3, 1, 12});
        List<Material> recvMats = List.of(Material.PAINT, Material.MAG, Material.MAG, Material.MAG, Material.MAG);
        assertEquals(Material.PAINT, GunParts.vote(new double[] {0, 0, 0, 4, 4, 20}, recv, recvMats));
    }

    @Test
    void hiddenVariantsSkippedInLodVote() {
        assertTrue(GunParts.hiddenVariant(List.of("extd_mag2", "mag_extended_2", "magazine", "root")));
        assertTrue(GunParts.hiddenVariant(List.of("additional_magazine", "AKM")));
        assertFalse(GunParts.hiddenVariant(List.of("6l23", "mag_standard", "magazine", "root")));
        assertFalse(GunParts.hiddenVariant(List.of("cover", "upper2")));
    }

    @Test
    void colourWoodReplacedPerGun() {
        Map<String, Material> evolys = GunParts.parseOverrides("{\"tacz:fn_evolys\": {\"*wood\": \"paint\"}}")
                .get("tacz:fn_evolys");
        assertEquals(Material.PAINT, GunParts.finalMaterial(Material.WOOD, null, null, evolys), "тан по цвету");
        assertEquals(Material.PAINT, GunParts.finalMaterial(Material.WOOD, null, Role.STOCK, evolys));
        assertEquals(Material.WOOD, GunParts.finalMaterial(Material.WOOD, null, Role.WOOD, evolys), "кость wood");
        assertEquals(Material.METAL, GunParts.finalMaterial(Material.METAL, null, null, evolys));
        assertEquals(Material.WOOD, GunParts.finalMaterial(Material.PAINT, Material.WOOD, null, evolys), "правка");
        assertEquals(Material.WOOD, GunParts.finalMaterial(Material.WOOD, null, null, null));
    }

    @Test
    void overridesParseAndInherit() {
        Map<String, Map<String, Material>> o = GunParts.parseOverrides(
                "{\"_comment\": \"x\", \"tacz:Kar98\": {\"Gunbody\": \"paint\", \"bone12\": \"WOOD\", \"bad\": \"plasma\"},"
                        + " \"cib:svd\": \"oops\"}");
        assertEquals(1, o.size());
        Map<String, Material> kar = o.get("tacz:kar98");
        assertEquals(2, kar.size(), "битое значение пропущено");
        assertEquals(Material.WOOD, GunParts.override(kar, List.of("bone12", "Gunbody")), "своя правка у потомка");
        assertEquals(Material.PAINT, GunParts.override(kar, List.of("bone3", "GUNBODY")), "наследуется от предка");
        assertNull(GunParts.override(kar, List.of("bolt")));
        assertNull(GunParts.override(null, List.of("bolt")));
        assertTrue(GunParts.parseOverrides("").isEmpty());
        assertTrue(GunParts.parseOverrides("[1,2]").isEmpty());
        assertEquals(Material.SIGHT, Material.of(" sight "));
    }
}
