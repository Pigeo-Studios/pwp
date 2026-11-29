package com.pigeostudios.pwp.warfare.vehicles;

/**
 * Таймер площадки техники (этап 16b, как в Squad): машина появляется через {@code initial} секунд после начала
 * матча, после потери — через {@code respawn}. Если в момент выезда площадка занята (другая машина, игроки),
 * машина ждёт и площадка показывает «занято», а не спавнит машину в машину. Время — тики мира ({@code GameClock.worldTicks}).
 */
public final class PadTimer {
    public enum Action {
        /** Ничего не делать. */
        NONE,
        /** Выставить машину сейчас; вызывающий затем зовёт {@link #spawned}. */
        SPAWN,
        /** Время вышло, но площадка занята — ждём. */
        BLOCKED
    }

    private static final int TPS = 20;

    private long targetTick;
    private boolean hasSpawnedOnce;
    private boolean blocked;

    /**
     * Шаг таймера.
     *
     * @param active фаза матча, в которой техника стоит (ожидание, отсчёт, бой)
     * @param vehicleAlive машина этой площадки цела
     * @param occupied на площадке есть техника или игроки (или её чанк не загружен)
     */
    public Action step(
            long now, boolean active, boolean vehicleAlive, boolean occupied, int initialSec, int respawnSec) {
        blocked = false;
        if (!active) {
            reset();
            return Action.NONE;
        }
        if (vehicleAlive) {
            targetTick = 0L;
            return Action.NONE;
        }
        if (targetTick == 0L) {
            int sec = hasSpawnedOnce ? respawnSec : initialSec;
            targetTick = now + (long) Math.max(0, sec) * TPS;
        }
        if (now < targetTick) return Action.NONE;
        if (occupied) {
            blocked = true;
            return Action.BLOCKED;
        }
        return Action.SPAWN;
    }

    /** Машина выставлена: следующий таймер — по {@code respawn}, когда её потеряют. */
    public void spawned() {
        hasSpawnedOnce = true;
        targetTick = 0L;
    }

    /** Админ «пересоздать сразу»: таймер выезда — уже сейчас (площадка занята — ждём, как обычно). */
    public void forceNow(long now) {
        targetTick = Math.max(1L, now);
        hasSpawnedOnce = true;
    }

    public void reset() {
        targetTick = 0L;
        hasSpawnedOnce = false;
        blocked = false;
    }

    /** Тик выезда; 0 — машина цела или фаза не идёт. */
    public long targetTick() {
        return targetTick;
    }

    public boolean hasSpawnedOnce() {
        return hasSpawnedOnce;
    }

    /** Последний шаг упёрся в занятую площадку. */
    public boolean blocked() {
        return blocked;
    }

    /** Секунд до выезда (вверх), 0 — пора или таймер не идёт. */
    public static long secondsLeft(long targetTick, long now) {
        if (targetTick <= 0L || now >= targetTick) return 0L;
        return (targetTick - now + TPS - 1) / TPS;
    }

    /** «1:05» / «45 с»-формат без единиц: {@code m:ss} от минуты, иначе просто секунды. */
    public static String format(long seconds) {
        if (seconds >= 60) return (seconds / 60) + ":" + String.format("%02d", seconds % 60);
        return Long.toString(seconds);
    }
}
