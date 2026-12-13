package com.pwp.api.net;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Бюджет пакетов мода от одного игрока (проверка безопасности 13.12): «вёдра с токенами» на тип пакета и на все
 * пакеты игрока. Сверх бюджета пакет отбрасывается молча; кто за окно {@link #KICK_WINDOW_MS} набрал
 * {@link #KICK_DROPS} отброшенных — флудит, его отключают.
 *
 * <p>Числа — от честного клиента: чаще всего он шлёт пакет раз в тик (стрельба из техники, лопата) — 20 в секунду, с
 * запасом на пачку после фриза. «Дорогие» типы (рассылают состояние всей команде или всем: отряды, голосования,
 * метки, вход в матч) — {@link #COSTLY_PER_SECOND} в секунду.
 *
 * <p>Чистая логика без Forge, потокобезопасна (старые обработчики зовут её из сетевого потока).
 */
public final class PacketBudget {
    public enum Verdict {
        OK,
        DROP,
        KICK
    }

    public static final double TYPE_PER_SECOND = 30, TYPE_BURST = 60;
    public static final double TOTAL_PER_SECOND = 120, TOTAL_BURST = 240;
    public static final double COSTLY_PER_SECOND = 4, COSTLY_BURST = 10;
    public static final int KICK_DROPS = 600;
    public static final long KICK_WINDOW_MS = 10_000;

    private static final class Bucket {
        double tokens;
        long at;

        Bucket(double tokens, long at) {
            this.tokens = tokens;
            this.at = at;
        }

        boolean take(double perSecond, double burst, long now) {
            if (now > at) {
                tokens = Math.min(burst, tokens + (now - at) * perSecond / 1000.0);
                at = now;
            }
            if (tokens < 1) return false;
            tokens -= 1;
            return true;
        }
    }

    private static final class Player {
        final Bucket total;
        final Map<String, Bucket> types = new HashMap<>();
        long windowStart;
        int drops;

        Player(long now) {
            total = new Bucket(TOTAL_BURST, now);
            windowStart = now;
        }
    }

    private final Map<String, Player> players = new HashMap<>();
    private final Set<String> costly = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** {@code costly} — имена типов (как их передаёт вызывающий), что рассылают состояние многим. */
    public PacketBudget(Set<String> costly) {
        this.costly.addAll(costly);
    }

    /** Отметить дорогой тип (при регистрации канала). */
    public void markCostly(String type) {
        costly.add(type);
    }

    /** Учесть пакет {@code type} игрока {@code player} в момент {@code nowMs}. */
    public synchronized Verdict check(String player, String type, long nowMs) {
        Player p = players.computeIfAbsent(player, k -> new Player(nowMs));
        boolean expensive = costly.contains(type);
        Bucket t = p.types.computeIfAbsent(type, k -> new Bucket(expensive ? COSTLY_BURST : TYPE_BURST, nowMs));
        boolean ok =
                expensive ? t.take(COSTLY_PER_SECOND, COSTLY_BURST, nowMs) : t.take(TYPE_PER_SECOND, TYPE_BURST, nowMs);
        // пакет, отброшенный по типу, не тратит общий бюджет — иначе спам одного типа глушил бы остальные
        if (ok) ok = p.total.take(TOTAL_PER_SECOND, TOTAL_BURST, nowMs);
        if (ok) return Verdict.OK;
        if (nowMs - p.windowStart > KICK_WINDOW_MS) {
            p.windowStart = nowMs;
            p.drops = 0;
        }
        return ++p.drops >= KICK_DROPS ? Verdict.KICK : Verdict.DROP;
    }

    /** Игрок вышел — забыть его вёдра. */
    public synchronized void forget(String player) {
        players.remove(player);
    }

    synchronized int tracked() {
        return players.size();
    }
}
