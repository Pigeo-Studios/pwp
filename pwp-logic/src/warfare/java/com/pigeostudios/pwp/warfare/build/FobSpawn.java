package com.pigeostudios.pwp.warfare.build;

import java.util.Arrays;

/**
 * Спавн на ФОБе как в Squad: рация сама спавна не даёт — лидер строит у ФОБа спавн-бункер ({@link Structure#HAB}, один
 * на ФОБ), бойцы появляются у бункера. Бункер выключается, когда рядом враги (перевес по шкале Squad: от 2 бойцов в 20
 * блоках до 8 в 80, {@link #habOverrun}) или рация повреждена/горит ({@link FobRadio#spawnAllowed}).
 *
 * <p>Где бункер не нужен ({@link #needsHab}): малые режимы, «Стрельбище» и команды без логистики — там ФОБ и так
 * ставится без грузовика и сразу с запасом ({@code SmallModeRules.fobStartSupply}), а 500 стройки на бункер съели бы
 * весь запас. Там спавн — у рации, как раньше, и враги считаются прежним правилом ({@link #radioOverrun}: не меньше
 * {@code hubBlockEnemyCount} в кубе {@code hubBlockRadius}).
 */
public final class FobSpawn {
    private FobSpawn() {}

    /** Радиус поиска точки появления вокруг бункера, блоков. */
    public static final int HAB_SPAWN_RADIUS = 6;

    /** Ближе этого к бункеру не появляются (ядро бункера и мешки вокруг), блоков по каждой оси. */
    public static final int HAB_SPAWN_MIN_OFFSET = 2;

    /** Шкала перевеса Squad: первая ступень — {@value #MIN_ENEMIES} врага в {@value #MIN_RADIUS} блоках. */
    public static final int MIN_ENEMIES = 2;

    public static final int MIN_RADIUS = 20;
    /** Последняя ступень — {@value #MAX_ENEMIES} врагов в {@value #MAX_RADIUS} блоках. */
    public static final int MAX_ENEMIES = 8;

    public static final int MAX_RADIUS = 80;

    /**
     * Клетки, которые бункер занимает (смещения x, y, z от ядра): мешки вокруг 3×3 и крыша до полутора блоков — место
     * должно быть свободно и на клиенте (макет красный), и на сервере. От поворота не зависит.
     */
    public static java.util.List<int[]> habFootprint() {
        java.util.List<int[]> out = new java.util.ArrayList<>();
        for (int y = 0; y <= 1; y++)
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) out.add(new int[] {x, y, z});
        return out;
    }

    /** Почему на ФОБе нельзя появиться; {@link #code} — номер в пакете синхронизации (не менять). */
    public enum Reason {
        /** Бункера у ФОБа нет — лидеру поставить. */
        NO_HAB(1, "pwpwarfare.msg.spawn.fob_no_hab"),
        /** Бункер не достроен или разобран/разбит ниже полной стадии. */
        HAB_DOWN(2, "pwpwarfare.msg.spawn.fob_hab_down"),
        /** Рация горит. */
        RADIO_BURNING(3, "pwpwarfare.msg.spawn.fob_burning"),
        /** Рация ниже 75 % или недостроена. */
        RADIO_DAMAGED(4, "pwpwarfare.msg.spawn.fob_damaged"),
        /** Рядом враги (у бункера — шкала Squad, без бункера — прежнее правило рации). */
        ENEMIES(5, "pwpwarfare.msg.spawn.fob_threat");

        public final int code;
        public final String langKey;

        Reason(int code, String langKey) {
            this.code = code;
            this.langKey = langKey;
        }

        /** Причина по номеру из пакета; 0 и незнакомый — null (спавн можно). */
        public static Reason byCode(int code) {
            for (Reason r : values()) if (r.code == code) return r;
            return null;
        }
    }

    /** Номер причины для пакета: 0 — можно. */
    public static int code(Reason r) {
        return r == null ? 0 : r.code;
    }

    /**
     * Нужен ли ФОБу спавн-бункер: в большом режиме с логистикой — да (как в Squad); в малом режиме, на «Стрельбище» и у
     * команды без машины снабжения — нет, спавн у рации.
     */
    public static boolean needsHab(boolean smallMode, boolean training, boolean teamHasLogistics) {
        return !smallMode && !training && teamHasLogistics;
    }

    /**
     * Сколько врагов выключает бункер на расстоянии {@code radius}: линейно от {@value #MIN_ENEMIES} в {@value
     * #MIN_RADIUS} до {@value #MAX_ENEMIES} в {@value #MAX_RADIUS} (по одному врагу на 10 блоков).
     */
    public static double enemiesNeeded(double radius) {
        if (radius <= MIN_RADIUS) return MIN_ENEMIES;
        if (radius >= MAX_RADIUS) return MAX_ENEMIES;
        return MIN_ENEMIES + (radius - MIN_RADIUS) * (MAX_ENEMIES - MIN_ENEMIES) / (MAX_RADIUS - MIN_RADIUS);
    }

    /**
     * Перевес врагов у бункера по шкале Squad: найдётся ли радиус {@code r} из 20…80, в котором врагов не меньше
     * {@link #enemiesNeeded}(r). Хватает проверить k-го ближайшего врага: k врагов набираются в радиусе его дистанции.
     *
     * @param distances расстояния до живых врагов (порядок любой; null и NaN пропускаются)
     */
    public static boolean habOverrun(double[] distances) {
        if (distances == null || distances.length < MIN_ENEMIES) return false;
        double[] d =
                Arrays.stream(distances).filter(v -> !Double.isNaN(v)).sorted().toArray();
        for (int k = MIN_ENEMIES; k <= d.length; k++) {
            double dist = d[k - 1];
            if (dist > MAX_RADIUS) break;
            // k врагов в радиусе dist: хватает, если k не меньше нужного для этого радиуса (минимум — 20 блоков)
            if (k >= enemiesNeeded(Math.max(dist, MIN_RADIUS)) - 1e-9) return true;
        }
        return false;
    }

    /** Прежнее правило ФОБа без бункера: врагов в кубе {@code hubBlockRadius} не меньше {@code required}. */
    public static boolean radioOverrun(int enemies, int required) {
        return enemies >= Math.max(1, required);
    }

    /** Состояние ФОБа для решения о спавне. */
    public record State(
            boolean radioSpawnAllowed,
            boolean radioBurning,
            boolean needsHab,
            boolean habPresent,
            boolean habOperational,
            boolean enemiesOverrun) {}

    /** Почему на ФОБе нельзя появиться (null — можно). Порядок: рация → бункер → враги. */
    public static Reason denyReason(State s) {
        if (s.radioBurning()) return Reason.RADIO_BURNING;
        if (!s.radioSpawnAllowed()) return Reason.RADIO_DAMAGED;
        if (s.needsHab()) {
            if (!s.habPresent()) return Reason.NO_HAB;
            if (!s.habOperational()) return Reason.HAB_DOWN;
        }
        if (s.enemiesOverrun()) return Reason.ENEMIES;
        return null;
    }
}
