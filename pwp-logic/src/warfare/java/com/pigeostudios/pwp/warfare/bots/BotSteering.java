package com.pigeostudios.pwp.warfare.bots;

/**
 * Ходьба болванчика «по прямой»: куда повернуться и идти ли. Поиска пути нет — застрявший сначала обходит боком, потом
 * переставляется вперёд ({@link Stuck}). Состояние — на одного бота.
 */
public final class BotSteering {
    private BotSteering() {}

    /**
     * Поворот (градусы Minecraft: 0 — +Z, 90 — −X) и идти ли вперёд.
     *
     * @param arrive ближе этого (по горизонтали) — пришёл, стоим
     */
    public static Move toward(double x, double z, double targetX, double targetZ, double arrive) {
        double dx = targetX - x;
        double dz = targetZ - z;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        return new Move(yaw, dx * dx + dz * dz > arrive * arrive);
    }

    public record Move(float yaw, boolean walk) {}

    /** Что делать застрявшему. */
    public enum Unstick {
        NONE,
        /** Свернуть в сторону на этом шаге. */
        SIDESTEP,
        /** Переставить на несколько блоков к цели. */
        NUDGE
    }

    /** Замечает, что бот «идёт», но не двигается. Вызывать раз в шаг мышления (~0,5 с), пока он идёт. */
    public static final class Stuck {
        /** За шаг ходьбы бот проходит ~2 блока; меньше этого — упёрся. */
        private static final double MOVED_SQ = 0.5 * 0.5;

        private static final int SIDESTEP_AFTER = 2;
        private static final int NUDGE_AFTER = 8;

        private double lastX;
        private double lastZ;
        private boolean has;
        private int still;

        public Unstick step(double x, double z) {
            if (has) {
                double dx = x - lastX;
                double dz = z - lastZ;
                still = dx * dx + dz * dz < MOVED_SQ ? still + 1 : 0;
            }
            has = true;
            lastX = x;
            lastZ = z;
            if (still >= NUDGE_AFTER) {
                still = 0;
                return Unstick.NUDGE;
            }
            return still >= SIDESTEP_AFTER ? Unstick.SIDESTEP : Unstick.NONE;
        }

        /** Бот остановился или сменил цель — прежние замеры не в счёт. */
        public void reset() {
            has = false;
            still = 0;
        }
    }
}
