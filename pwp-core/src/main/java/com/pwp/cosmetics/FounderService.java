package com.pwp.cosmetics;

import com.pwp.api.bot.Bots;
import com.pwp.api.cosmetics.FounderFx;
import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.time.GameClock;
import com.pwp.cosmetics.network.FounderFxPacket;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

/**
 * Визуалы основателя («демон»): у владельца сервера (OWNER) в креативе, кроме матч-серверов, — крылья, нимб, печать под ногами и
 * частицы (рисует клиент, {@code FounderFxClient}), а ник в списке игроков (тильда) горит переливом адского огня.
 * Кто горит — правило {@link FounderFx#active}; сервер раз в полсекунды пересчитывает и, если список изменился,
 * рассылает его всем ({@link FounderFxPacket}). Вышел из креатива — визуалы гаснут, играет как все.
 *
 * <p>Перелив в списке игроков — имя в списке игроков ({@link PlayerEvent.TabListNameFormat}), перерисовываемое раз в 3 тика.
 * Табло матча (своё, по тильде) рисует перелив само по флагу {@code founder} в {@code ScoreboardData}.
 */
@Mod.EventBusSubscriber(modid = com.pwp.api.PwpCoreMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class FounderService {
    private static final int CHECK_TICKS = 10;
    private static final int TAB_TICKS = 3;

    /** Метка перед ником в списке игроков. */
    private static final String MARK = "♛ ";

    private static final Set<UUID> ACTIVE = ConcurrentHashMap.newKeySet();

    private FounderService() {}

    /** Горят ли визуалы у игрока (для табло матча и т.п.). */
    public static boolean active(UUID player) {
        return ACTIVE.contains(player);
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        MinecraftServer server = e.getServer();
        long t = GameClock.serverTicks(server);
        if (t % CHECK_TICKS == 0) recompute(server);
        if (t % TAB_TICKS == 0 && !ACTIVE.isEmpty()) {
            for (ServerPlayer p : List.copyOf(server.getPlayerList().getPlayers())) {
                if (ACTIVE.contains(p.getUUID())) p.refreshTabListName();
            }
        }
    }

    private static void recompute(MinecraftServer server) {
        Set<UUID> now = new LinkedHashSet<>();
        // на матче визуалов нет: владелец в креативе там — наблюдатель, а список (UUID всем) и перелив ника в списке
        // игроков сообщали бы обеим командам, что за боем смотрят (как SupportFxService — эффекты только в лобби)
        boolean match = com.pwp.api.ServerRole.isMatchServer();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!match && FounderFx.active(PwpPermissions.has(p, AccessLevel.OWNER), p.isCreative(), Bots.isBot(p)))
                now.add(p.getUUID());
        }
        if (now.equals(ACTIVE)) return;
        Set<UUID> gone = new LinkedHashSet<>(ACTIVE);
        gone.removeAll(now);
        ACTIVE.clear();
        ACTIVE.addAll(now);
        // погасший — вернуть обычное имя в списке игроков
        for (UUID id : gone) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null) p.refreshTabListName();
        }
        com.pwp.coreclient.network.PacketHandler.INSTANCE.send(PacketDistributor.ALL.noArg(), packet());
    }

    private static FounderFxPacket packet() {
        return new FounderFxPacket(new ArrayList<>(ACTIVE));
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || Bots.isBot(p)) return;
        com.pwp.coreclient.network.PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> p), packet());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        // список разошлёт следующий пересчёт (вышедшего в нём уже не будет)
        ACTIVE.remove(e.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent e) {
        ACTIVE.clear();
    }

    @SubscribeEvent
    public static void onTabName(PlayerEvent.TabListNameFormat e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !ACTIVE.contains(p.getUUID())) return;
        e.setDisplayName(name(p.getGameProfile().getName(), GameClock.serverTicks(p.server) * 50L));
    }

    /** «♛ Ник»: каждый символ — свой цвет перелива ({@link FounderFx#shimmer}). */
    static MutableComponent name(String nick, long timeMs) {
        MutableComponent out = Component.literal(MARK)
                .withStyle(Style.EMPTY
                        .withColor(TextColor.fromRgb(FounderFx.shimmer(0, timeMs)))
                        .withBold(true));
        for (int i = 0; i < nick.length(); i++) {
            out.append(Component.literal(String.valueOf(nick.charAt(i)))
                    .withStyle(Style.EMPTY.withColor(TextColor.fromRgb(FounderFx.shimmer(i + 2, timeMs)))));
        }
        return out.withStyle(ChatFormatting.BOLD);
    }
}
