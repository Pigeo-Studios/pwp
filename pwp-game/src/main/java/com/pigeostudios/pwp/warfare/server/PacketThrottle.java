package com.pigeostudios.pwp.warfare.server;

import com.pwp.api.bot.Bots;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.BurstLimiter;
import com.pwp.api.util.PlayerFeedback;
import com.pwp.api.util.RateLimiter;
import net.minecraft.server.level.ServerPlayer;

/**
 * Антиспам C→S пакета одного типа (один экземпляр — один тип): короткая пачка проходит ({@link BurstLimiter}),
 * поток — отказ с причиной {@link #DENY_KEY}. Сам отказ игроку — не чаще раза в секунду (иначе спам пакетами
 * превращался бы в спам ответами). Болванчики сервера не ограничиваются — их пакеты строит сам сервер.
 */
public final class PacketThrottle {
    public static final String DENY_KEY = "pwpwarfare.msg.too_fast";

    private final BurstLimiter limiter;
    private final RateLimiter denyMsg = new RateLimiter(1000, GameClock::realMillis);

    /** {@code burst} пакетов подряд, дальше — один за {@code refillMs}. */
    public PacketThrottle(int burst, long refillMs) {
        this.limiter = new BurstLimiter(burst, refillMs, GameClock::realMillis);
    }

    /** true — пакет можно обрабатывать; false — уже отказано (игроку ушла причина, если давно не уходила). */
    public boolean allow(ServerPlayer p) {
        if (p == null) return false;
        if (Bots.isBot(p)) return true;
        String key = p.getStringUUID();
        if (limiter.tryAcquire(key)) return true;
        if (denyMsg.tryAcquire(key)) PlayerFeedback.deny(p, DENY_KEY);
        return false;
    }
}
