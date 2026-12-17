package com.pigeostudios.pwp.limit;

import com.pigeostudios.pwp.limit.network.LimitsConfigPacket;
import com.pigeostudios.pwp.movement.SprintJumpGuard;
import com.pwp.api.time.GameClock;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * При входе игрок получает лимиты сервера (клиентский кэш). Кулдаун прыжка с бега держит и сервер: клиенту не
 * доверяем — честный клиент прыжок в кулдаун не пускает ({@code limit.client.ClientEvents}), а прыжок с бега в
 * кулдаун от модифицированного клиента гасит бег и даёт короткое замедление (как {@code StaminaServer}). Время —
 * настенное, как у клиента; одно нарушение прощается, наказание — со второго подряд ({@link SprintJumpGuard}).
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class ServerEvents {
    private ServerEvents() {}

    /** Кулдаун прыжка с бега по игрокам (метка в {@link GameClock#realMillis}, счёт нарушений подряд). */
    private static final Map<UUID, SprintJumpGuard> SPRINT_JUMP = new HashMap<>();

    private static final int SLOW_TICKS = 40;

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) LimitsConfigPacket.sendTo(player);
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        SPRINT_JUMP.remove(event.getEntity().getUUID());
    }

    /** Прыжок игрока на сервере (пакет движения: был на земле, оторвался вверх). */
    @SubscribeEvent
    public static void onLivingJump(LivingEvent.LivingJumpEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        if (!ModConfig.ENABLE_JUMP_COOLDOWN.get() || p.isCreative() || p.isSpectator() || !p.isSprinting()) return;
        // подброс отбрасыванием/взрывом сервер видит как прыжок (оторвался от земли вверх): только что ранен — не
        // прыжок игрока, ни метку, ни нарушение не считаем (у клиента такой «прыжок» метку тоже не ставит)
        if (p.hurtTime > 0) return;
        long cooldownMs = Math.round(ModConfig.JUMP_COOLDOWN_SECONDS.get() * 1000.0);
        SprintJumpGuard guard = SPRINT_JUMP.computeIfAbsent(p.getUUID(), id -> new SprintJumpGuard());
        if (guard.onJump(GameClock.realMillis(), cooldownMs)) {
            // прыжок с бега в кулдаун второй раз подряд: буста бега не даём — бег выключен, короткое замедление
            p.setSprinting(false);
            p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, SLOW_TICKS, 1, false, false, true));
        }
    }
}
