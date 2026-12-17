package com.pwp.cosmetics.support;

import com.pwp.api.ServerRole;
import com.pwp.api.bot.Bots;
import com.pwp.api.cosmetics.SupportPerks;
import com.pwp.api.security.Supporters;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.PlayerFeedback;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

/**
 * Эффекты «Поддержки PWP» в лобби ({@code docs/SUPPORT.md}, правила — {@link SupportPerks}): раз в полсекунды
 * сервер лобби смотрит ступени игроков ({@link Supporters}), рассылает список, если он изменился
 * ({@link SupportFxPacket}; частицы и крылья рисует клиент — по сети летит только список), и включает полёт
 * «Ветерану» и выше. Ступень истекла — полёт снимается (в выживании/приключении), игрок мягко опускается. На матче
 * служба молчит: эффекты и полёт — только в лобби.
 */
@Mod.EventBusSubscriber(modid = com.pwp.api.PwpCoreMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SupportFxService {
    private static final int CHECK_TICKS = 10;

    private static final Map<UUID, Integer> TIERS = new ConcurrentHashMap<>();
    /** Кому полёт включила служба (чужой полёт — креатив, наблюдение — не трогаем). */
    private static final Set<UUID> FLIGHT = ConcurrentHashMap.newKeySet();

    private SupportFxService() {}

    /** Эффекты и полёт работают только на лобби. */
    static boolean enabled() {
        return !ServerRole.isMatchServer();
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !enabled()) return;
        MinecraftServer server = e.getServer();
        if (GameClock.serverTicks(server) % CHECK_TICKS != 0) return;
        Map<UUID, Integer> now = new LinkedHashMap<>();
        for (ServerPlayer p : List.copyOf(server.getPlayerList().getPlayers())) {
            if (Bots.isBot(p)) continue;
            int tier = Supporters.perkTier(p);
            if (tier > 0) now.put(p.getUUID(), tier);
            flight(p, tier);
        }
        if (now.equals(TIERS)) return;
        TIERS.clear();
        TIERS.putAll(now);
        com.pwp.coreclient.network.PacketHandler.INSTANCE.send(PacketDistributor.ALL.noArg(), packet());
    }

    /** Полёт по ступени: включить «Ветерану» и выше в выживании/приключении; ступень ушла — снять свой. */
    static void flight(ServerPlayer p, int tier) {
        GameType mode = p.gameMode.getGameModeForPlayer();
        boolean ours = mode == GameType.SURVIVAL || mode == GameType.ADVENTURE;
        boolean want = ours && SupportPerks.flight(tier);
        UUID id = p.getUUID();
        if (want && !p.getAbilities().mayfly) {
            p.getAbilities().mayfly = true;
            p.onUpdateAbilities();
            if (FLIGHT.add(id)) PlayerFeedback.info(p, "pwp_core.support.flight_on");
        } else if (!want && FLIGHT.remove(id) && ours) {
            p.getAbilities().mayfly = false;
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            p.resetFallDistance(); // снятый в воздухе полёт не должен убивать
            if (!p.onGround()) {
                p.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                        net.minecraft.world.effect.MobEffects.SLOW_FALLING, 100, 0, false, false));
            }
        }
    }

    private static SupportFxPacket packet() {
        return new SupportFxPacket(new LinkedHashMap<>(TIERS));
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || Bots.isBot(p)) return;
        com.pwp.coreclient.network.PacketHandler.INSTANCE.send(
                PacketDistributor.PLAYER.with(() -> p), enabled() ? packet() : new SupportFxPacket(Map.of()));
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        // список разошлёт следующий пересчёт (вышедшего в нём уже не будет)
        TIERS.remove(e.getEntity().getUUID());
        FLIGHT.remove(e.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent e) {
        TIERS.clear();
        FLIGHT.clear();
    }
}
