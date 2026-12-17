package com.pigeostudios.pwp.limit;

import com.pigeostudios.pwp.limit.network.LimitsConfigPacket;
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
 * кулдаун от модифицированного клиента гасит бег и даёт короткое замедление (как {@code StaminaServer}).
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class ServerEvents {
    private ServerEvents() {}

    /** Тик сервера ({@link GameClock#serverTicks}), до которого прыжок с бега запрещён; метка перезаписывается. */
    private static final Map<UUID, Long> SPRINT_JUMP_UNTIL = new HashMap<>();
    /** Запас на сетевую задержку: клиент считает кулдаун в миллисекундах, сервер — по приходу пакетов движения. */
    private static final long SLACK_TICKS = 4;

    private static final int SLOW_TICKS = 40;

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) LimitsConfigPacket.sendTo(player);
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        SPRINT_JUMP_UNTIL.remove(event.getEntity().getUUID());
    }

    /** Прыжок игрока на сервере (пакет движения: был на земле, оторвался вверх). */
    @SubscribeEvent
    public static void onLivingJump(LivingEvent.LivingJumpEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        if (!ModConfig.ENABLE_JUMP_COOLDOWN.get() || p.isCreative() || p.isSpectator() || !p.isSprinting()) return;
        long now = GameClock.serverTicks(p.server);
        Long until = SPRINT_JUMP_UNTIL.get(p.getUUID());
        if (until != null && now < until - SLACK_TICKS) {
            // прыжок с бега в кулдаун: буста бега не даём — бег выключен, короткое замедление; метку не продлеваем
            p.setSprinting(false);
            p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, SLOW_TICKS, 1, false, false, true));
            return;
        }
        long cooldown = Math.round(ModConfig.JUMP_COOLDOWN_SECONDS.get() * 20.0);
        SPRINT_JUMP_UNTIL.put(p.getUUID(), now + cooldown);
    }
}
