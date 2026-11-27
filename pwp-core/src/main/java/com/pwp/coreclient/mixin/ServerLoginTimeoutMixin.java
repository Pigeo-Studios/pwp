package com.pwp.coreclient.mixin;

import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Серверный лимит входа: ваниль отключает игрока «Took too long to log in», если фаза логина длится дольше 600 тиков
 * (30 с). В неё входит Forge-рукопожатие (реестры, конфиги, каналы ~60 модов) — на холодном матч-сервере или слабом
 * ПК оно дольше (плейтест 27.11.2026). Пара к {@link ConnectionTimeoutMixin} (клиент) и {@code -Dforge.readTimeout}.
 */
@Mixin(ServerLoginPacketListenerImpl.class)
public abstract class ServerLoginTimeoutMixin {
    /** Тиков на вход (120 с при 20 TPS). */
    private static final int PWP_LOGIN_TICKS = 2400;

    @ModifyConstant(method = "tick", constant = @Constant(intValue = 600))
    private int pwp$loginTicks(int vanilla) {
        return PWP_LOGIN_TICKS;
    }
}
