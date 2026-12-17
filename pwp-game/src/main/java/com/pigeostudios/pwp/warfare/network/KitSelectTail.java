package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.staging.StagingService;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.bot.Bots;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.BurstLimiter;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Тяжёлая часть выбора кита ({@link PacketSelectKit}): выдача кита живому в мейне на стейджинге, рассылка синхронизации
 * всем и строка игроку. Сам выбор (кит и раскладка слотов) пакет сохраняет всегда — последний выигрывает; ограничена
 * только эта часть: пачка {@link #BURST}, дальше раз в {@link #REFILL_MS} мс на игрока. Придержанная часть не теряется:
 * игрок помечается и получает её на ближайшем тике, когда ведро позволит, — уже по последнему выбору.
 *
 * <p>Раньше антиспам отбрасывал весь пакет: игрок быстро менял слоты, жал «Возродиться» и появлялся со старой
 * раскладкой. Болванчики не ограничиваются — их выбор строит сам сервер.
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare", bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class KitSelectTail {
    /** Пачка без ожидания: вариант → «взять роль» → возрождение идут подряд. */
    static final int BURST = 6;
    /** Дальше — одна рассылка за столько мс. */
    static final long REFILL_MS = 500L;

    private static final BurstLimiter LIMIT = new BurstLimiter(BURST, REFILL_MS, GameClock::realMillis);
    /** Ждут отложенной рассылки (главный поток). */
    private static final Set<UUID> PENDING = new LinkedHashSet<>();

    private KitSelectTail() {}

    /** После сохранённого выбора {@code kitName}: выполнить сейчас или отложить до ближайшего свободного тика. */
    static void run(ServerPlayer player, String kitName) {
        if (Bots.isBot(player) || LIMIT.tryAcquire(player.getStringUUID())) {
            PENDING.remove(player.getUUID());
            perform(player, kitName);
        } else {
            PENDING.add(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || PENDING.isEmpty()) return;
        MinecraftServer server = event.getServer();
        for (UUID id : List.copyOf(PENDING)) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null || p.hasDisconnected()) {
                PENDING.remove(id);
                continue;
            }
            if (!LIMIT.tryAcquire(p.getStringUUID())) continue;
            PENDING.remove(id);
            // последний сохранённый выбор (возрождение могло его уже забрать — тогда только синхронизация)
            perform(p, WarfareData.of(p).getString(WarfareKeys.PENDING_KIT));
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        PENDING.clear();
    }

    private static void perform(ServerPlayer player, String kitName) {
        WarfareWorldData data = WarfareWorldData.get(player.serverLevel());
        // Стейджинг (решение 1): живой в своём мейне получает кит сразу, стрельба в мейне и так закрыта
        if (!kitName.isEmpty() && StagingService.issueOnSelect(player, data)) {
            player.displayClientMessage(
                    Component.translatable("pwpwarfare.message.kit_issued", KitAccess.displayName(kitName))
                            .withStyle(ChatFormatting.GREEN),
                    true);
            return;
        }
        PacketHandler.sendToAllClients(player.serverLevel(), data);
        if (kitName.isEmpty()) return;
        boolean isReserved = !data.match.isGameStarted;
        String key = isReserved ? "pwpwarfare.message.kit_reserved" : "pwpwarfare.message.kit_selected";
        player.sendSystemMessage(
                Component.translatable(key, KitAccess.displayName(kitName)).withStyle(ChatFormatting.YELLOW));
    }
}
