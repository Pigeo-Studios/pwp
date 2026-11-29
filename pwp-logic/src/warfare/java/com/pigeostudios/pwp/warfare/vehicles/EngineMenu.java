package com.pigeostudios.pwp.warfare.vehicles;

/**
 * Раздел «Двигатель» в радиалке техники J (как в Squad): у водителя он есть всегда — запустить (удержание ЛКМ на
 * пункте, кольцо прогресса), идёт запуск, заглушить; недоступно — с причиной. Состояние мотора — FCP (0 — заглушен,
 * 1 — запускается, 2 — работает; -1 — у машины нет мотора FCP, она заводится сама). Решает сервер и для показа, и
 * при выполнении.
 */
public final class EngineMenu {
    public enum Item {
        /** Игрок не в машине — раздела нет. */
        NONE,
        /** Мотор заглушен: удерживать пункт, чтобы запустить. */
        START,
        /** Идёт запуск (FCP STARTING или наш запуск за игрока). */
        STARTING,
        /** Мотор работает: пункт «Заглушить». */
        STOP,
        /** Мотор без ручного запуска (не FCP) — пункт выключен с причиной. */
        AUTO,
        /** В машине, но не водитель — пункт выключен с причиной. */
        NOT_DRIVER;

        public String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public static final int FCP_NONE = -1;
    public static final int FCP_OFF = 0;
    public static final int FCP_STARTING = 1;
    public static final int FCP_RUNNING = 2;

    /** Время запуска, если FCP его не назвал (тики; ~3 с, как у FCP по умолчанию). */
    public static final int DEFAULT_START_TICKS = 60;

    private EngineMenu() {}

    /**
     * @param inVehicle игрок сидит в этой машине
     * @param driver игрок — водитель (первое место)
     * @param fcpState состояние мотора FCP или {@link #FCP_NONE}
     * @param holding сервер сейчас держит запуск за этого игрока
     */
    public static Item of(boolean inVehicle, boolean driver, int fcpState, boolean holding) {
        if (!inVehicle) return Item.NONE;
        if (!driver) return Item.NOT_DRIVER;
        if (fcpState < 0) return Item.AUTO;
        if (fcpState == FCP_RUNNING) return Item.STOP;
        if (fcpState == FCP_STARTING || holding) return Item.STARTING;
        return Item.START;
    }

    /** Начать удержание запуска можно, пока мотор заглушен или уже запускается (повторное нажатие). */
    public static boolean canStart(Item item) {
        return item == Item.START || item == Item.STARTING;
    }

    public static boolean canStop(Item item) {
        return item == Item.STOP;
    }

    /** Время запуска этой машины: от FCP или по умолчанию. */
    public static int startTicks(int fcpTicks) {
        return fcpTicks > 0 ? fcpTicks : DEFAULT_START_TICKS;
    }

    /**
     * Доля запуска для кольца: по прошедшим тикам удержания, но не 1, пока FCP не сказал «работает» (реальный запуск
     * может идти дольше таймера).
     */
    public static float progress(int fcpState, long heldTicks, int startTicks) {
        if (fcpState == FCP_RUNNING) return 1F;
        if (heldTicks <= 0) return 0F;
        float p = heldTicks / (float) Math.max(1, startTicks);
        return Math.min(0.97F, p);
    }
}
