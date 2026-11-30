package com.pigeostudios.pwp.warfare.match;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Время на ролях за матч (этап 10 ROADMAP): в статистику матча уходит роль, на которой игрок провёл больше всего
 * времени живым, а не первая выбранная. Сервер раз в секунду прибавляет секунду текущей роли каждого живого игрока
 * команды — смена роли ({@code RoleChangeService}), деплой, смерть и выход учитываются сами.
 */
public final class RoleTime {
    private final Map<String, Long> seconds = new LinkedHashMap<>();

    /** Прибавить {@code secs} роли; пустая роль (ещё не выбрана) не считается. */
    public void add(String role, long secs) {
        if (role == null || role.isEmpty() || secs <= 0) return;
        seconds.merge(role, secs, Long::sum);
    }

    /** Все роли матча с секундами (порядок набора) — в запись матча для рангов ролей. */
    public Map<String, Long> all() {
        return java.util.Collections.unmodifiableMap(seconds);
    }

    public long secondsOn(String role) {
        return seconds.getOrDefault(role, 0L);
    }

    /** Роль с наибольшим временем; при равенстве — та, что набрана раньше; нет данных — {@code fallback}. */
    public String longest(String fallback) {
        String best = null;
        long bestS = 0;
        for (Map.Entry<String, Long> e : seconds.entrySet()) {
            if (e.getValue() > bestS) {
                best = e.getKey();
                bestS = e.getValue();
            }
        }
        return best != null ? best : fallback;
    }
}
