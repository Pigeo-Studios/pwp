package com.pigeostudios.pwp.warfare.map;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * План прогрузки карты: все чанки играбельной зоны, от центра наружу (сначала то, что игроки видят чаще). Чанки,
 * которые мир ещё не генерировал, на тактической карте — пустые дыры: рендер тайлов их не создаёт, поэтому зону
 * один раз прогружают целиком ({@code MapPregen}), и дальше карта у всех игроков берётся из кэша тайлов.
 */
public final class PregenPlan {
    private PregenPlan() {}

    /** Защита от гигантской зоны: 256×256 чанков = 4096×4096 блоков. */
    public static final int MAX_CHUNKS = 256 * 256;

    /**
     * Чанки зоны [minX..maxX]×[minZ..maxZ] (блоки) по удалению от центра; пусто — зона больше {@link #MAX_CHUNKS}.
     *
     * @return пары {cx, cz}
     */
    public static List<int[]> chunks(
            double minX, double minZ, double maxX, double maxZ, double centerX, double centerZ) {
        int c0x = Math.floorDiv((int) Math.floor(minX), 16), c0z = Math.floorDiv((int) Math.floor(minZ), 16);
        int c1x = Math.floorDiv((int) Math.floor(Math.nextDown(maxX)), 16);
        int c1z = Math.floorDiv((int) Math.floor(Math.nextDown(maxZ)), 16);
        long count = (long) (c1x - c0x + 1) * (c1z - c0z + 1);
        List<int[]> out = new ArrayList<>();
        if (count <= 0 || count > MAX_CHUNKS) return out;
        for (int x = c0x; x <= c1x; x++) for (int z = c0z; z <= c1z; z++) out.add(new int[] {x, z});
        double ccx = centerX / 16.0, ccz = centerZ / 16.0;
        out.sort(Comparator.comparingDouble(c -> {
            double dx = c[0] + 0.5 - ccx, dz = c[1] + 0.5 - ccz;
            return dx * dx + dz * dz;
        }));
        return out;
    }

    /** Подпись зоны (для флага «уже прогружено»). */
    public static String signature(double minX, double minZ, double maxX, double maxZ) {
        return (long) minX + "," + (long) minZ + "," + (long) maxX + "," + (long) maxZ;
    }

    /** Процент готовности (0..100). */
    public static int percent(int done, int total) {
        if (total <= 0) return 100;
        return (int) Math.min(100, (long) done * 100 / total);
    }
}
