package com.pwp.coreserver.social;

import com.google.gson.JsonObject;
import com.pwp.api.core.CoreApi;
import com.pwp.coreclient.network.data.DataRequests;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerPlayer;

/**
 * Профиль любого игрока в игре (волна 3): тип {@value #TYPE} с {@code uuid}. Core отдаёт только публичный вид
 * ({@code PlayerController.publicView} — как сайту) и клан; ни роли, ни отряда, ни стороны в матче здесь нет, так что
 * врагу текущего матча уходит не больше публичного профиля. «Где сейчас» клиент берёт из друзей и клана (те же правила).
 */
public final class PlayerProfiles {
    private PlayerProfiles() {}

    public static final String TYPE = "playerProfile";

    public static final DataRequests.Handler HANDLER = new DataRequests.Handler() {
        @Override
        public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
            String uuid = uuid(q);
            return uuid == null
                    ? CompletableFuture.completedFuture(null)
                    : CoreApi.playerPublic(uuid, p.getUUID().toString());
        }

        @Override
        public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
            String uuid = uuid(q);
            JsonObject out = new JsonObject();
            out.addProperty("uuid", uuid == null ? "" : uuid);
            JsonObject d = r != null && CoreApi.isSuccess(r) ? CoreApi.dataObject(r) : null;
            if (d == null || !d.has("profile")) out.addProperty("error", true);
            else {
                out.add("profile", d.get("profile"));
                if (d.has("clan")) out.add("clan", d.get("clan"));
            }
            return out.toString();
        }
    };

    static String uuid(JsonObject q) {
        String s = DataRequests.str(q, "uuid", "");
        if (s.length() != 36) return null;
        try {
            return UUID.fromString(s).toString();
        } catch (IllegalArgumentException e) {
            return null; // заведомо битый ввод: профиля нет
        }
    }
}
