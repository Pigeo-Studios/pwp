package com.pigeostudios.pwp.warfare.util;

import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;

/**
 * «Игрок в ноке» на обеих сторонах: на сервере — данные игрока, на клиенте — список нокнутых из пакета
 * ({@code ClientData.DOWNED_PLAYERS}). Данные игроков клиенту не приходят: раньше общий код (бинт, аптечка) на клиенте
 * всегда видел «не в ноке» и вёл себя иначе, чем сервер.
 */
public final class Downed {
    private Downed() {}

    public static boolean is(Entity e) {
        if (e == null) return false;
        if (e.level().isClientSide) {
            Boolean r = DistExecutor.unsafeCallWhenOn(
                    Dist.CLIENT,
                    () -> () -> com.pigeostudios.pwp.warfare.client.ClientData.DOWNED_PLAYERS.contains(e.getId()));
            return r != null && r;
        }
        return WarfareData.of(e).getBoolean(WarfareKeys.IS_DOWNED);
    }
}
