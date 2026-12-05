package com.pwp.cosmetics;

import com.google.gson.JsonObject;
import com.pwp.api.core.CoreApi;
import com.pwp.api.net.Net;
import com.pwp.api.net.Validate;
import com.pwp.api.util.RequestGuard;
import com.pwp.api.util.ServerThread;
import com.pwp.coreclient.network.data.AdminAction;
import com.pwp.coreclient.network.data.DataRequests;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

/**
 * Праздничное событие игрока ({@code docs/HOLIDAY_EVENTS_PLAN.md} §4.3): тип данных {@link #TYPE} — валюта, магазин дня
 * (4 предложения, как в Valorant), «Ночной рынок», дорожка и задания события из core. Покупка — {@link Buy}: от клиента
 * только id вещи, цену, «есть ли в сегодняшних предложениях» и списание проверяет core. Ответ — {@code AdminAction}
 * {@link #ACTION_BUY} с ключом lang причины.
 */
public final class EventData {
    public static final String TYPE = "eventShop";
    public static final String ACTION_BUY = "event.buy";
    /** Причины отказа core → ключ {@code pwp_cosmetics.event.buy.<код>}. */
    static final Set<String> BUY_ERRORS =
            Set.of("no_event", "owned", "not_for_sale", "not_today", "closed", "no_money", "failed");

    private static final RequestGuard GUARD = new RequestGuard(1000);

    private EventData() {}

    public static void registerData() {
        DataRequests.register(TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                return CoreApi.isConfigured() ? CoreApi.getEventState(p.getStringUUID()) : DataRequests.empty();
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                JsonObject o = new JsonObject();
                JsonObject d = CoreApi.isSuccess(r) ? CoreApi.dataObject(r) : null;
                o.addProperty("ok", d != null);
                if (d != null) o.add("data", d);
                return o.toString();
            }
        });
    }

    /** Ключ lang причины отказа покупки. */
    static String buyError(JsonObject data, JsonObject resp) {
        if (resp == null) return AdminAction.ERR_CORE_DOWN;
        String code = data == null ? "" : DataRequests.str(data, "error", "");
        return "pwp_cosmetics.event.buy." + (BUY_ERRORS.contains(code) ? code : "failed");
    }

    /** «Купить вещь события»: от клиента только id вещи. */
    public record Buy(String skinId) implements Net.C2S {
        public static void encode(Buy m, FriendlyByteBuf b) {
            b.writeUtf(m.skinId, 64);
        }

        public static Buy decode(FriendlyByteBuf b) {
            return new Buy(b.readUtf(64));
        }

        @Override
        public String validate() {
            return Validate.id("skinId", skinId, 64);
        }

        @Override
        public void handle(ServerPlayer sender) {
            String uuid = sender.getStringUUID();
            boolean started = ServerThread.guardedForPlayer(
                    GUARD, ACTION_BUY, sender, () -> CoreApi.buyEventItem(uuid, skinId), (online, resp) -> {
                        JsonObject data = CoreApi.isSuccess(resp) ? CoreApi.dataObject(resp) : null;
                        boolean ok =
                                data != null && data.has("ok") && data.get("ok").getAsBoolean();
                        AdminAction.reply(online, ACTION_BUY, ok, ok ? "" : buyError(data, resp));
                        if (ok) {
                            CosmeticService.loadForPlayer(online); // купленное сразу можно надеть
                            DataRequests.refresh(online, ArsenalData.TYPE);
                        }
                        DataRequests.refresh(online, TYPE);
                    });
            if (!started) AdminAction.reply(sender, ACTION_BUY, false, AdminAction.ERR_BUSY);
        }
    }
}
