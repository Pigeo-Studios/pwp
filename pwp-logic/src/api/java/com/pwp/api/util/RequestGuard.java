package com.pwp.api.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Антиспам клиентских запросов, которые вызывают core-service.
 *
 * <p>Ключ — (игрок, тип запроса). Запрос разрешён, если по этому ключу нет незавершённого
 * запроса и с момента прошлого старта прошёл кулдаун. Чистая логика без Forge — покрыта тестами.
 * Потокобезопасен: release вызывается из потока HTTP-клиента.
 */
public final class RequestGuard {
    /** При превышении (много разных ключей у игроков) карта меток чистится от отработавших. */
    static final int MAX_KEYS = 4096;

    /**
     * Все созданные стражи — чтобы выход игрока чистил их одной регистрацией ({@link #sweepAll}). Слабые ссылки:
     * стражи — static final в классах пакетов, а временные (тесты) не держим.
     */
    private static final Set<RequestGuard> ALL = Collections.newSetFromMap(new WeakHashMap<>());

    private final long cooldownMs;
    private final LongSupplier clockMs;
    private final Map<Key, Long> lastStart = new ConcurrentHashMap<>();
    private final Map<Key, Boolean> inFlight = new ConcurrentHashMap<>();

    public RequestGuard(long cooldownMs) {
        this(cooldownMs, System::currentTimeMillis);
    }

    public RequestGuard(long cooldownMs, LongSupplier clockMs) {
        this.cooldownMs = cooldownMs;
        this.clockMs = clockMs;
        synchronized (ALL) {
            ALL.add(this);
        }
    }

    /** Пытается занять слот; true — запрос можно запускать (тогда обязателен {@link #release}). */
    public boolean tryAcquire(UUID player, String type) {
        Key key = new Key(player, type);
        long now = clockMs.getAsLong();
        synchronized (this) {
            if (inFlight.containsKey(key)) return false;
            Long last = lastStart.get(key);
            if (last != null && now - last < cooldownMs) return false;
            if (lastStart.size() >= MAX_KEYS) sweep(now);
            inFlight.put(key, Boolean.TRUE);
            lastStart.put(key, now);
            return true;
        }
    }

    /** Освобождает слот после завершения запроса. */
    public void release(UUID player, String type) {
        inFlight.remove(new Key(player, type));
    }

    /** Забыть игрока целиком (выход с сервера) — чтобы карты не росли. */
    public void forget(UUID player) {
        lastStart.keySet().removeIf(k -> k.player.equals(player));
        inFlight.keySet().removeIf(k -> k.player.equals(player));
    }

    /**
     * Убрать метки, чей кулдаун уже прошёл и запрос не идёт: ответ от этого не меняется (такой ключ и так свободен), а
     * карта не растёт. Метка с идущим кулдауном остаётся — перезаход его не обходит.
     */
    public void sweep() {
        long now = clockMs.getAsLong();
        synchronized (this) {
            sweep(now);
        }
    }

    private void sweep(long now) {
        lastStart.entrySet().removeIf(e -> now - e.getValue() >= cooldownMs && !inFlight.containsKey(e.getKey()));
    }

    /** {@link #sweep} у всех стражей (выход игрока с сервера). */
    public static void sweepAll() {
        List<RequestGuard> all;
        synchronized (ALL) {
            all = new ArrayList<>(ALL);
        }
        for (RequestGuard g : all) g.sweep();
    }

    /** Сколько ключей помнит страж (тесты). */
    int size() {
        return lastStart.size();
    }

    private record Key(UUID player, String type) {}
}
