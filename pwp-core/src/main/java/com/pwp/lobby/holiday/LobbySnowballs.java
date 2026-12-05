package com.pwp.lobby.holiday;

import com.pwp.api.bot.Bots;
import com.pwp.api.time.GameClock;
import com.pwp.coreserver.holiday.SeasonState;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Снежки в лобби на праздник (флаг события {@code lobbySnowballs}, {@code docs/HOLIDAY_EVENTS_PLAN.md} §5.1): раз в
 * {@link #REFILL_TICKS} у кого меньше {@link #MIN_STACK} снежков — пополняет до {@link #STACK}; попадание по игроку
 * засчитывается бросившему (счёт за день МСК в памяти лобби), бросивший видит «попадание, за сегодня N». Урона снежок
 * не наносит (ваниль), в матч не переносится — только лобби.
 */
public final class LobbySnowballs {
    static final int REFILL_TICKS = 200;
    static final int STACK = 16;
    static final int MIN_STACK = 4;

    private final Map<UUID, Integer> hits = new HashMap<>();
    private LocalDate day;

    @SubscribeEvent
    public void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !SeasonState.flag("lobbySnowballs")) return;
        MinecraftServer server = event.getServer();
        if (GameClock.serverTicks(server) % REFILL_TICKS != 0) return;
        for (ServerPlayer p : new ArrayList<>(server.getPlayerList().getPlayers())) {
            if (Bots.isBot(p) || p.isSpectator()) continue;
            int have = p.getInventory().countItem(Items.SNOWBALL);
            if (have < MIN_STACK) p.getInventory().add(new ItemStack(Items.SNOWBALL, STACK - have));
        }
    }

    @SubscribeEvent
    public void onImpact(ProjectileImpactEvent event) {
        if (!(event.getProjectile() instanceof Snowball ball) || ball.level().isClientSide()) return;
        if (!(event.getRayTraceResult() instanceof EntityHitResult hit)) return;
        if (!(hit.getEntity() instanceof ServerPlayer target) || !(ball.getOwner() instanceof ServerPlayer thrower))
            return;
        if (target == thrower || !SeasonState.flag("lobbySnowballs")) return;
        LocalDate today = Instant.ofEpochMilli(GameClock.realMillis())
                .atZone(com.pwp.api.holiday.HolidayCalendar.ZONE)
                .toLocalDate();
        if (!today.equals(day)) {
            day = today;
            hits.clear();
        }
        int n = hits.merge(thrower.getUUID(), 1, Integer::sum);
        thrower.displayClientMessage(Component.translatable("pwp_core.snowball.hit", n), true);
    }
}
