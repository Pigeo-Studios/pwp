package com.pwp.api.bot;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * Болванчики — тестовые игроки лобби и матч-серверов. Для игры они настоящие игроки (слоты, очередь, голосования,
 * переброс, команды, отряды, киты, захват, тикеты, табло).
 *
 * <p>Два правила для кода:
 *
 * <ul>
 *   <li>то, что касается людей (core-service, баны, AFK, воронка, наказания, роли, сторож пустого матча), обязано
 *       пропускать болванчиков — {@link #isBot};
 *   <li>всё, что считает занятые места (онлайн для лобби, резервные слоты, сидинг), спрашивает {@link #occupiesSlot} /
 *       {@link #slotCount}: болванчики занимают слоты, пока это не выключено во вкладке «Боты».
 * </ul>
 */
public final class Bots {
    /** Болванчика из лобби отправили на матч {@code serverId} — переносит сервис болванчиков. */
    public record Transfer(UUID bot, int serverId) {}

    private static final Set<UUID> IDS = ConcurrentHashMap.newKeySet();
    private static final List<Transfer> TRANSFERS = new ArrayList<>();
    /** Идёт появление/удаление бота: сообщения «зашёл/вышел» в чат не нужны. Только главный поток. */
    private static boolean quiet;

    private static volatile boolean occupySlots = true;
    /** Тест: болванчики вступают в пати (вкладка «Боты», выключено по умолчанию). */
    private static volatile boolean partyBots;

    private Bots() {}

    public static boolean isBot(Player player) {
        return player instanceof ServerPlayer p
                && p.connection != null
                && p.connection.connection instanceof BotConnection;
    }

    /** Что сервер последним сказал болванчику (причина отказа) — и забыть; null — ничего. */
    public static Component takeReply(ServerPlayer bot) {
        return bot.connection.connection instanceof BotConnection c ? c.takeReply() : null;
    }

    /** По uuid — там, где игрока под рукой нет. */
    public static boolean isBot(UUID id) {
        return IDS.contains(id);
    }

    public static void register(UUID id) {
        IDS.add(id);
    }

    public static void setOccupySlots(boolean occupy) {
        occupySlots = occupy;
    }

    public static void setPartyBots(boolean on) {
        partyBots = on;
    }

    /** Тестовый флаг «болванчики в пати»: без него пати, кланы и составы болванчиков не знают. */
    public static boolean partyBots() {
        return partyBots;
    }

    /** Может ли игрок быть в пати: человек — всегда, болванчик — только при тестовом флаге. */
    public static boolean partyAllowed(Player player) {
        return partyBots || !isBot(player);
    }

    public static boolean occupiesSlot(Player player) {
        return occupySlots || !isBot(player);
    }

    /** Сколько мест занято: с него считают очередь, «полный сервер» и сидинг. */
    public static int slotCount(MinecraftServer server) {
        return occupySlots ? server.getPlayerCount() : realCount(server);
    }

    /** Живых игроков на сервере (без болванчиков). */
    public static int realCount(MinecraftServer server) {
        int n = 0;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!isBot(p)) n++;
        }
        return n;
    }

    /** Только главный поток: заявку разберёт тик сервиса — уходить посреди обхода списка игроков нельзя. */
    public static void requestTransfer(ServerPlayer bot, int serverId) {
        TRANSFERS.add(new Transfer(bot.getUUID(), serverId));
    }

    public static List<Transfer> takeTransfers() {
        List<Transfer> out = List.copyOf(TRANSFERS);
        TRANSFERS.clear();
        return out;
    }

    public static boolean quiet() {
        return quiet;
    }

    /** Выполнить без сообщений «зашёл/вышел». */
    public static void quietly(Runnable action) {
        boolean before = quiet;
        quiet = true;
        try {
            action.run();
        } finally {
            quiet = before;
        }
    }
}
