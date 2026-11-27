package com.pwp.coreclient.mixin;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Таймаут чтения клиента при входе на сервер: ваниль — 30 с ({@code ReadTimeoutHandler(30)} в {@code Connection$1}).
 * Forge-рукопожатие с полной сборкой модов на свежем матч-сервере идёт дольше — игрок вылетал при переходе из лобби
 * в матч («Превышено время ожидания», плейтест 27.11.2026). Сервер — флаг {@code -Dforge.readTimeout}
 * ({@code ServerManager}).
 */
@OnlyIn(Dist.CLIENT)
@Mixin(targets = "net.minecraft.network.Connection$1")
public abstract class ConnectionTimeoutMixin {
    /** Секунд без пакетов до разрыва (в бою keep-alive каждые 15 с — на обрыв связи не влияет). */
    private static final int PWP_READ_TIMEOUT_SEC = 120;

    @ModifyConstant(method = "initChannel", constant = @Constant(intValue = 30), remap = false)
    private int pwp$readTimeout(int vanilla) {
        return PWP_READ_TIMEOUT_SEC;
    }
}
