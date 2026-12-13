package com.pwp.api.net;

import com.pwp.api.util.RateLimiter;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Общий ограничитель пакетов мода от игрока — правило {@link PacketBudget} (проверка безопасности 13.12): сверх бюджета
 * пакет молча отбрасывается, флудера отключают. Пакеты сети v2 проверяет {@code Net.handleC2S}, старые C→S
 * {@code registerMessage} — обёртка {@link #guard}. Дорогие типы (рассылают состояние многим) отмечает
 * {@link #markCostly} при регистрации канала.
 */
public final class PacketFloodGuard {
    private static final Logger LOG = LoggerFactory.getLogger(PacketFloodGuard.class);
    private static final PacketBudget BUDGET = new PacketBudget(java.util.Set.of());
    private static final RateLimiter DROP_LOG = new RateLimiter(30_000);

    private PacketFloodGuard() {}

    /** Отметить дорогие типы; у класса-контейнера ({@code SquadPackets}) — все вложенные пакеты. */
    public static void markCostly(Class<?>... types) {
        for (Class<?> t : types) {
            BUDGET.markCostly(t.getName());
            for (Class<?> nested : t.getDeclaredClasses()) BUDGET.markCostly(nested.getName());
        }
    }

    /** true — пакет обрабатывать; false — отброшен (и, если флуд, игрок уже отключается). Любой поток. */
    public static boolean allow(ServerPlayer sender, Class<?> type) {
        if (sender == null || com.pwp.api.bot.Bots.isBot(sender)) return true;
        PacketBudget.Verdict v = BUDGET.check(sender.getStringUUID(), type.getName(), System.currentTimeMillis());
        if (v == PacketBudget.Verdict.OK) return true;
        String name = sender.getGameProfile().getName();
        if (v == PacketBudget.Verdict.KICK) {
            LOG.warn("Флуд пакетами от {} ({}): отключён", name, type.getSimpleName());
            BUDGET.forget(sender.getStringUUID());
            sender.server.execute(() -> {
                if (!sender.hasDisconnected()) {
                    sender.connection.disconnect(Component.translatableWithFallback(
                            "pwp_core.flood.kick", "Слишком много пакетов — переподключитесь"));
                }
            });
        } else if (DROP_LOG.tryAcquire(sender.getStringUUID())) {
            LOG.warn(
                    "Пакеты {} от {} сверх бюджета — отбрасываются (повторы подавлены 30 с)",
                    type.getSimpleName(),
                    name);
        }
        return false;
    }

    /** Обёртка обработчика старого C→S {@code registerMessage}: сверх бюджета — пакет помечен и не обработан. */
    public static <M> BiConsumer<M, Supplier<NetworkEvent.Context>> guard(
            BiConsumer<M, Supplier<NetworkEvent.Context>> handler) {
        return (msg, ctx) -> {
            if (!allow(ctx.get().getSender(), msg.getClass())) {
                ctx.get().setPacketHandled(true);
                return;
            }
            handler.accept(msg, ctx);
        };
    }

    /** Игрок вышел. */
    public static void forget(ServerPlayer p) {
        BUDGET.forget(p.getStringUUID());
    }
}
