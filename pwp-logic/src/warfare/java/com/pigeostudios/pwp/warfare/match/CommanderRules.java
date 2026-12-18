package com.pigeostudios.pwp.warfare.match;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Способности командира (этап 15 ROADMAP), как в Squad: у команды на каждую — свой кулдаун, вызывает только
 * лидер командного отряда. Время — серверные тики вызывающего ({@code GameClock.serverTicks}).
 *
 * <ul>
 *   <li>{@link Ability#UAV} — разведка с воздуха: враги в радиусе видны на карте команды {@code durationTicks};
 *   <li>{@link Ability#SUPPLY} — сброс ящика снабжения в точку;
 *   <li>{@link Ability#CAS} — авиаудар: серия мощных разрывов вдоль точки после подлёта;
 *   <li>{@link Ability#ARTILLERY} — артналёт по точке (снаряды по кругу, {@code ArtilleryTicker}); запрос лидера
 *       отряда («Запрос арты» на карте) командир подтверждает этой же способностью — один кулдаун.
 * </ul>
 */
public final class CommanderRules {
    public enum Ability {
        UAV(20 * 180, 20 * 30, 120),
        SUPPLY(20 * 240, 0, 0),
        CAS(20 * 420, 20 * 15, 25),
        ARTILLERY(20 * 600, 0, 0);

        /** Кулдаун на команду, тиков. */
        public final int cooldownTicks;
        /** UAV — длительность разведки; CAS — подлёт до первого разрыва. */
        public final int durationTicks;
        /** UAV — радиус разведки; CAS — полудлина линии удара (блоки). */
        public final int radius;

        Ability(int cooldownTicks, int durationTicks, int radius) {
            this.cooldownTicks = cooldownTicks;
            this.durationTicks = durationTicks;
            this.radius = radius;
        }

        public static Ability parse(String s) {
            if (s == null) return null;
            try {
                return valueOf(s.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    /** Кулдауны команд: «команда|способность» → тик, когда снова можно. */
    public static final class Cooldowns {
        private final Map<String, Long> until = new HashMap<>();

        /** Тиков до готовности (0 — готова). */
        public long remaining(String team, Ability a, long now) {
            Long u = until.get(team + "|" + a);
            return u == null ? 0 : Math.max(0, u - now);
        }

        /** Использовать: true — запущено (кулдаун взведён), false — ещё на кулдауне. */
        public boolean tryUse(String team, Ability a, long now) {
            if (remaining(team, a, now) > 0) return false;
            until.put(team + "|" + a, now + a.cooldownTicks);
            return true;
        }

        /** Взвести без использования — стартовая задержка способности на GO. */
        public void arm(String team, Ability a, long now, int ticks) {
            if (ticks > 0) until.put(team + "|" + a, now + ticks);
        }

        public void reset() {
            until.clear();
        }
    }

    /** Через сколько после начала боя доступен первый артналёт, тиков (в малых режимах короче). */
    public static final int ARTILLERY_START_TICKS = 20 * 600;

    public static final int ARTILLERY_START_SMALL_TICKS = 20 * 180;

    /** Стартовая задержка артиллерии: «Разминка» и «Стрельбище» — без неё. */
    public static int artilleryStartTicks(String modeId) {
        if (com.pwp.api.match.GameModes.isWarmup(modeId) || com.pwp.api.match.GameModes.isTraining(modeId)) return 0;
        return com.pwp.api.match.GameModes.isSmall(modeId) ? ARTILLERY_START_SMALL_TICKS : ARTILLERY_START_TICKS;
    }

    private CommanderRules() {}

    /** Точка в радиусе разведки UAV. */
    public static boolean revealed(double px, double pz, double cx, double cz, int radius) {
        double dx = px - cx;
        double dz = pz - cz;
        return dx * dx + dz * dz <= (double) radius * radius;
    }

    /** Дрон разведки: обычная высота над землёй в центре, запас над самой высокой преградой на круге и потолок. */
    public static final int UAV_UP = 38, UAV_CLEARANCE = 10, UAV_CEILING = 256;

    /**
     * Высота полёта дрона разведки: над ровным местом — {@link #UAV_UP} над центром, а если на круге есть здание или
     * гора выше — поднимается над ними, но не выше {@link #UAV_CEILING}. Аргументы — первая свободная высота столбца.
     */
    public static int uavAltitude(int centerGround, int highestOnPath) {
        return Math.min(Math.max(centerGround + UAV_UP, highestOnPath + UAV_CLEARANCE), UAV_CEILING);
    }

    /** Радиус (блоки) у своего достроенного ХАБа, где командир может применять способности, как в Squad (~30 м). */
    public static final int HAB_RADIUS = 30;

    /**
     * Откуда командир может вызывать поддержку (как в Squad: у своего достроенного ХАБа; в PWP — ещё в своём
     * мейне). {@code nearestHabDistSq} — квадрат расстояния до ближайшего своего достроенного ХАБа
     * ({@code Double.POSITIVE_INFINITY} — нет ни одного). Возвращает ключ lang отказа или null.
     */
    public static String callDenyReason(boolean inOwnMain, double nearestHabDistSq) {
        if (inOwnMain) return null;
        if (nearestHabDistSq <= (double) HAB_RADIUS * HAB_RADIUS) return null;
        return "pwpwarfare.cmd.error.no_hab";
    }

    /**
     * Куда можно применить способность (мейны защищены, как в Squad): артналёт и авиаудар — ни в какой мейн, сброс —
     * не во вражеский; разведка — куда угодно. Возвращает ключ lang отказа или null.
     */
    public static String targetDenyReason(Ability a, boolean targetInOwnMain, boolean targetInEnemyMain) {
        return switch (a) {
            case ARTILLERY, CAS -> targetInOwnMain || targetInEnemyMain ? "pwpwarfare.cmd.error.main_target" : null;
            case SUPPLY -> targetInEnemyMain ? "pwpwarfare.cmd.error.main_target" : null;
            case UAV -> null;
        };
    }

    /** Ближе этого (блоки) к центру удара направление не задано — берётся от командира к цели. */
    public static final double CAS_AIM_MIN = 3.0;

    /** Азимут из (fx,fz) в (tx,tz): 0 — на север (−Z), по часовой; совпадение точек — 0. */
    public static double bearing(double fx, double fz, double tx, double tz) {
        double dx = tx - fx;
        double dz = tz - fz;
        if (dx == 0 && dz == 0) return 0;
        double deg = Math.toDegrees(Math.atan2(dx, -dz));
        return deg < 0 ? deg + 360 : deg;
    }

    /**
     * Направление захода авиаудара, как в Squad — выбирает командир на карте. {@code requested} — азимут из
     * пакета (NaN — не задан): тогда самолёт летит от командира (px,pz) к цели (cx,cz).
     */
    public static double casHeading(float requested, double px, double pz, double cx, double cz) {
        if (Float.isFinite(requested)) {
            double h = requested % 360;
            return h < 0 ? h + 360 : h;
        }
        return bearing(px, pz, cx, cz);
    }

    /**
     * Точки авиаудара:{@code count} разрывов вдоль линии длиной {@code 2·radius} через центр по направлению
     * {@code yawDeg} (0 — на север, по часовой). Возвращает пары (x, z).
     */
    public static double[][] casLine(double cx, double cz, double yawDeg, int radius, int count) {
        double[][] out = new double[count][2];
        double rad = Math.toRadians(yawDeg);
        double dx = Math.sin(rad);
        double dz = -Math.cos(rad);
        for (int i = 0; i < count; i++) {
            double t = count == 1 ? 0 : -radius + 2.0 * radius * i / (count - 1);
            out[i][0] = cx + dx * t;
            out[i][1] = cz + dz * t;
        }
        return out;
    }

    /** Радиус поражения одной ракеты авиаудара для предупреждения «в зоне N своих», блоков. Выбрано. */
    public static final double CAS_DANGER_RADIUS = 10.0;

    /** Точка ({@code px}, {@code pz}) не дальше {@code radius} от какого-либо разрыва {@code points} (пары x, z). */
    public static boolean nearAny(double[][] points, double radius, double px, double pz) {
        if (points == null) return false;
        double r2 = radius * radius;
        for (double[] p : points) {
            double dx = px - p[0], dz = pz - p[1];
            if (dx * dx + dz * dz <= r2) return true;
        }
        return false;
    }
}
