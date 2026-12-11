package com.pwp.coreclient.network.data;

import com.google.gson.JsonObject;
import com.pwp.api.core.CoreApi;
import com.pwp.api.net.Net;
import com.pwp.api.net.Validate;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.security.StaffPerm;
import com.pwp.api.social.SocialConfig;
import com.pwp.coreserver.social.SocialSettings;
import java.util.concurrent.CompletableFuture;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

/**
 * Настройки сообщества для админа («Меню PWP» → Админ → «Сообщество», {@code docs/SOCIAL_PLAN.md} §6.6): тип данных
 * {@link #TYPE} (поля с границами и текущими значениями, только ADMIN+) и {@link Set} — одно значение за раз. Границы
 * проверяет сервер ({@link SocialConfig#deny}) до HTTP и core ещё раз; права и аудит — {@link AdminAction#run}.
 */
public final class SocialAdmin {
    public static final String TYPE = "adminSocial";
    public static final String SET = "social.config";

    private SocialAdmin() {}

    public static void registerData() {
        DataRequests.register(TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                if (!PwpPermissions.has(p, StaffPerm.SOCIAL_CONFIG)) return CompletableFuture.completedFuture(null);
                return CoreApi.adminSocialConfig();
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                JsonObject data = CoreApi.isSuccess(r) ? CoreApi.dataObject(r) : null;
                JsonObject out = data == null ? new JsonObject() : data.deepCopy();
                out.addProperty("ok", data != null);
                return out.toString();
            }
        });
    }

    /** Одна настройка: ключ из {@link SocialConfig#FIELDS} и число (флаг — 0/1). */
    public record Set(String key, int value) implements Net.C2S {
        public static void encode(Set m, FriendlyByteBuf b) {
            b.writeUtf(m.key, 32);
            b.writeVarInt(m.value);
        }

        public static Set decode(FriendlyByteBuf b) {
            return new Set(b.readUtf(32), b.readVarInt());
        }

        @Override
        public String validate() {
            return Validate.first(
                    Validate.text("key", key, 32),
                    SocialConfig.field(key) == null ? "key: неизвестная настройка" : null);
        }

        @Override
        public void handle(ServerPlayer sender) {
            String details = key + "=" + value;
            String bad = SocialConfig.deny(key, value);
            if (bad != null) {
                AdminAction.run(
                        sender,
                        SET,
                        details,
                        StaffPerm.SOCIAL_CONFIG,
                        () -> CompletableFuture.completedFuture(error(bad)));
                return;
            }
            String by = sender.getGameProfile().getName();
            AdminAction.run(sender, SET, details, StaffPerm.SOCIAL_CONFIG, () -> CoreApi.adminSocialConfigSet(
                            key, value, by)
                    .whenComplete((r, e) -> sender.server.execute(() -> {
                        if (CoreApi.isSuccess(r)) SocialSettings.accept(CoreApi.dataObject(r));
                        ServerPlayer online = sender.server.getPlayerList().getPlayer(sender.getUUID());
                        if (online != null) DataRequests.refresh(online, TYPE);
                    })));
        }
    }

    private static JsonObject error(String code) {
        JsonObject o = new JsonObject();
        o.addProperty("success", false);
        o.addProperty("error", "pwp_core.social_cfg.error." + code);
        return o;
    }
}
