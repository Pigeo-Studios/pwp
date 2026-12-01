package com.pigeostudios.pwp.warfare.match;

/**
 * Перетаскивание раненого (фича 6, docs/AAS_FEATURES.md), как в Squad: Shift + ПКМ по лежачему союзнику без аптечки в
 * руке; тащишь, пока держишь Shift, идти можно только назад. Резкий разворот, отрыв или любое «не то состояние» —
 * отпустил. Числа — стартовые, проверяются в игре.
 */
public final class DragRules {
    private DragRules() {}

    /** Начать можно с такого расстояния до раненого (блоки). */
    public static final double START_DISTANCE = 3.0;
    /** Раненый держится на таком расстоянии перед тащащим. */
    public static final double HOLD_DISTANCE = 1.3;
    /** Отрыв дальше — отпустил (застрял за препятствием). */
    public static final double MAX_DISTANCE = 4.0;
    /** Поворот больше за тик — резкий разворот, отпустил. */
    public static final float MAX_TURN_PER_TICK = 18F;
    /** Поворот от начала больше — отпустил (развернулся спиной к раненому). */
    public static final float MAX_TURN_TOTAL = 110F;
    /**
     * Живой раненый идёт за тащащим сам, на своём клиенте ({@link #followStep}): телепорт сервера каждый тик ставит
     * клиенту позицию без интерполяции, и у раненого картинка дёргалась (проверено в игре 01.12). Сервер поправляет
     * телепортом, только если раненый отстал от точки дальше (лаг, чужой клиент) — {@link #needsCorrection}.
     */
    public static final double CORRECT_DISTANCE = 2.0;
    /** Отстал по высоте больше — тоже поправить. */
    public static final double CORRECT_HEIGHT = 1.5;
    /** Шаг клиента раненого к точке за тик — не больше (скачок пинга не швыряет раненого). */
    public static final double MAX_FOLLOW_STEP = 0.45;

    /** Почему нельзя начать (ключ причины — {@code pwpwarfare.drag.deny.<код>}). */
    public enum Deny {
        NOT_ALLY,
        NOT_DOWNED,
        SELF_DOWNED,
        IN_VEHICLE,
        TOO_FAR,
        TAKEN,
        PAUSED;

        public String key() {
            return "pwpwarfare.drag.deny." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** null — можно тащить. */
    public static Deny canStart(
            boolean ally,
            boolean targetDowned,
            boolean draggerDowned,
            boolean draggerInVehicle,
            double distance,
            boolean targetAlreadyDragged,
            boolean paused) {
        if (paused) return Deny.PAUSED;
        if (!ally) return Deny.NOT_ALLY;
        if (!targetDowned) return Deny.NOT_DOWNED;
        if (draggerDowned) return Deny.SELF_DOWNED;
        if (draggerInVehicle) return Deny.IN_VEHICLE;
        if (distance > START_DISTANCE) return Deny.TOO_FAR;
        if (targetAlreadyDragged) return Deny.TAKEN;
        return null;
    }

    /** Итог тика перетаскивания. */
    public enum Step {
        KEEP,
        /** Отпустил Shift — бросил. */
        RELEASED,
        /** Резкий разворот. */
        TURNED,
        /** Раненый отстал дальше {@link #MAX_DISTANCE}. */
        TOO_FAR,
        /** Нок/смерть тащащего, подъём/смерть раненого, техника, выход, пауза. */
        BROKEN
    }

    public static Step step(
            boolean stateOk, boolean shiftHeld, float yawPrev, float yawNow, float yawStart, double dist) {
        if (!stateOk) return Step.BROKEN;
        if (!shiftHeld) return Step.RELEASED;
        if (Math.abs(wrap(yawNow - yawPrev)) > MAX_TURN_PER_TICK) return Step.TURNED;
        if (Math.abs(wrap(yawNow - yawStart)) > MAX_TURN_TOTAL) return Step.TURNED;
        if (dist > MAX_DISTANCE) return Step.TOO_FAR;
        return Step.KEEP;
    }

    /** Угол в −180…180. */
    public static float wrap(float deg) {
        float d = deg % 360F;
        if (d >= 180F) d -= 360F;
        if (d < -180F) d += 360F;
        return d;
    }

    /**
     * Точка раненого: {@link #HOLD_DISTANCE} перед тащащим по его взгляду (рыскание Minecraft: вперёд = (−sin, cos)).
     *
     * @return {x, z}
     */
    public static double[] holdPoint(double x, double z, float yawDeg) {
        double r = Math.toRadians(yawDeg);
        return new double[] {x - Math.sin(r) * HOLD_DISTANCE, z + Math.cos(r) * HOLD_DISTANCE};
    }

    /** Сервер: раненый-игрок дальше от точки удержания, чем его клиент мог бы отстать сам, — поставить телепортом. */
    public static boolean needsCorrection(double dx, double dy, double dz) {
        return dx * dx + dz * dz > CORRECT_DISTANCE * CORRECT_DISTANCE || Math.abs(dy) > CORRECT_HEIGHT;
    }

    /**
     * Клиент раненого: сдвиг за тик к точке удержания (не больше {@link #MAX_FOLLOW_STEP}).
     *
     * @return {dx, dz}
     */
    public static double[] followStep(double x, double z, double holdX, double holdZ) {
        double dx = holdX - x, dz = holdZ - z;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len > MAX_FOLLOW_STEP) {
            dx *= MAX_FOLLOW_STEP / len;
            dz *= MAX_FOLLOW_STEP / len;
        }
        return new double[] {dx, dz};
    }

    /** Ввод движения тащащего: вперёд нельзя (только назад), вбок нельзя. {@code forward} — −1…1. */
    public static float clampForward(float forward) {
        return Math.min(0F, forward);
    }
}
