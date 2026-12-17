package com.pigeostudios.pwp.warfare.match;

/**
 * Часы матча без пауз: тикают вместе с сервером, но стоят, пока матч на паузе (админ или перемирие). По ним
 * считаются ожидания, которые пауза должна заморозить, — таймер возрождения. В памяти: пауза не переживает
 * рестарт процесса, как и метки смерти.
 */
public final class PauseClock {
    private long pausedTicks;
    private long lastServerTick = Long.MIN_VALUE;

    /** Отметить серверный тик; пока {@code paused}, часы не идут. Повтор того же тика игнорируется. */
    public void tick(long serverTick, boolean paused) {
        if (serverTick == lastServerTick) return;
        if (paused && lastServerTick != Long.MIN_VALUE) pausedTicks += Math.max(0, serverTick - lastServerTick);
        lastServerTick = serverTick;
    }

    /** Время матча без пауз для данного серверного тика. */
    public long now(long serverTick) {
        return serverTick - pausedTicks;
    }

    /** Сколько всего простояли на паузе (в единицах, которыми отмечали тики). */
    public long pausedTotal() {
        return pausedTicks;
    }
}
