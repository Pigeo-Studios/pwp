package com.pwp.coreclient.ui;

import java.util.Objects;

/**
 * Задержка подсказки при наведении: подсказка к объекту {@code key} появляется, когда курсор продержался на нём
 * {@code delayMs}, и за {@link #FADE_MS} проявляется. Сменился объект — отсчёт заново; ушёл с объектов
 * ({@code key == null}) — подсказки нет. Одна логика на все тултипы с задержкой (роль, точка спавна, значок шапки):
 * так задержка везде одинаковая (настройка «Задержка подсказок»).
 */
public final class HoverDelay {
    /** Проявление после задержки, мс. */
    public static final long FADE_MS = 120L;

    private Object key;
    private long since;

    /**
     * Отметить, что курсор сейчас над {@code key} (null — ни над чем).
     *
     * @return прозрачность подсказки 0..1 (0 — ещё не показывать)
     */
    public float update(Object key, long nowMs, long delayMs) {
        if (key == null) {
            this.key = null;
            return 0F;
        }
        if (!Objects.equals(key, this.key)) {
            this.key = key;
            since = nowMs;
        }
        long shown = nowMs - since - Math.max(0, delayMs);
        if (shown < 0) return 0F;
        return shown >= FADE_MS ? 1F : shown / (float) FADE_MS;
    }

    /** Объект, над которым сейчас курсор (null — ни над чем). */
    public Object key() {
        return key;
    }
}
