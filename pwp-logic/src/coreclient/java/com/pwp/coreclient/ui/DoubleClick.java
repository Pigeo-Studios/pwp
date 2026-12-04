package com.pwp.coreclient.ui;

import java.util.Objects;

/**
 * Двойной клик по одному и тому же объекту (точка спавна на карте или в списке — «возродиться», как в Squad). Второй
 * клик засчитывается, если он по тому же id и пришёл не позже {@link #WINDOW_MS} после первого; после срабатывания
 * счёт начинается заново (третий клик — снова «первый»). Время — настенное, миллисекунды (часы передаёт вызывающий).
 */
public final class DoubleClick {
    /** Окно двойного клика — как системное по умолчанию в Windows (500 мс), чуть строже. */
    public static final long WINDOW_MS = 400L;

    private String lastId;
    private long lastAt = Long.MIN_VALUE;

    /**
     * Отметить клик по {@code id}.
     *
     * @return true — это второй клик по тому же id в окне (двойной)
     */
    public boolean click(String id, long nowMs) {
        boolean dbl = id != null
                && Objects.equals(id, lastId)
                && lastAt != Long.MIN_VALUE
                && nowMs - lastAt >= 0
                && nowMs - lastAt <= WINDOW_MS;
        if (dbl) {
            reset();
        } else {
            lastId = id;
            lastAt = nowMs;
        }
        return dbl;
    }

    /** Забыть первый клик (клик в пустое место, закрытие экрана). */
    public void reset() {
        lastId = null;
        lastAt = Long.MIN_VALUE;
    }
}
