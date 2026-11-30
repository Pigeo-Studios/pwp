package com.pwp.cosmetics;

import com.google.gson.JsonObject;
import com.pwp.api.core.CoreApi;
import com.pwp.coreclient.network.data.DataRequests;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerPlayer;

/**
 * Тип данных {@code arsenal} (этап 8 беты): сетка «Арсенала» игрока из core ({@code /api/v1/cosmetics/arsenal}) —
 * предметы с «как получить», своё и надетое, Coins, уровень и счётчики мастерства для строки прогресса. uuid —
 * всегда отправителя (чужой Арсенал не запросить). Действия — прежние: «Надеть» ({@code PacketCosmeticEquip}),
 * «Купить» ({@code ShopData.Buy}, баланс проверяет core).
 */
public final class ArsenalData {
    public static final String TYPE = "arsenal";

    private ArsenalData() {}

    public static void registerData() {
        DataRequests.register(TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                return CoreApi.getArsenal(p.getStringUUID());
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                return build(r).toString();
            }
        });
    }

    /** {@code {ok, items, coins, level, revives, supplies, squadWins}}; core не ответил — {@code {ok: false}}. */
    static JsonObject build(JsonObject r) {
        JsonObject data = CoreApi.isSuccess(r) ? CoreApi.dataObject(r) : null;
        JsonObject out = data == null ? new JsonObject() : data.deepCopy();
        out.addProperty("ok", data != null);
        return out;
    }
}
