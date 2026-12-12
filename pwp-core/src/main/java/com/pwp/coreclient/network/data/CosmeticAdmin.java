package com.pwp.coreclient.network.data;

import com.google.gson.JsonObject;
import com.pwp.api.core.CoreApi;
import com.pwp.api.cosmetics.CosmeticRules;
import com.pwp.api.net.Net;
import com.pwp.api.net.Validate;
import com.pwp.api.security.StaffPerm;
import java.util.concurrent.CompletableFuture;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

/**
 * Админ-экран «Косметика» (этап 8 беты, «Меню PWP» → Админ): завести предмет каталога с ценой в Coins и выдать
 * его игроку или всем участникам беты. Права ADMIN+ и аудит — {@link AdminAction#run}; правила формы —
 * {@link CosmeticRules#validate} (сервер проверяет сам, до HTTP), запись — {@code /api/v1/admin/cosmetics/*}.
 * Ответ — {@code actionResult} с ключом lang ошибки.
 */
public final class CosmeticAdmin {
    public static final String SAVE = "cosmetics.save";
    public static final String GRANT = "cosmetics.grant";

    private CosmeticAdmin() {}

    /** Завести/изменить предмет: ствол (display своего ганпака), титул или нашивка; цена 0 — не продаётся. */
    public record SaveItem(
            String skinId, String name, String slot, String rarity, String weaponTag, String modelPath, int price)
            implements Net.C2S {
        public static void encode(SaveItem m, FriendlyByteBuf b) {
            b.writeUtf(m.skinId, 64);
            b.writeUtf(m.name, 64);
            b.writeUtf(m.slot, 16);
            b.writeUtf(m.rarity, 16);
            b.writeUtf(m.weaponTag, 128);
            b.writeUtf(m.modelPath, 160);
            b.writeVarInt(m.price);
        }

        public static SaveItem decode(FriendlyByteBuf b) {
            return new SaveItem(
                    b.readUtf(64),
                    b.readUtf(64),
                    b.readUtf(16),
                    b.readUtf(16),
                    b.readUtf(128),
                    b.readUtf(160),
                    b.readVarInt());
        }

        CosmeticRules.Item item() {
            return new CosmeticRules.Item(skinId, name, slot, rarity, weaponTag, modelPath, price);
        }

        @Override
        public String validate() {
            return Validate.first(
                    Validate.text("name", name, 64),
                    Validate.optionalText("weaponTag", weaponTag, 128),
                    Validate.optionalText("modelPath", modelPath, 160));
        }

        @Override
        public void handle(ServerPlayer sender) {
            String err = CosmeticRules.validate(item());
            String details = skinId + " " + slot + " " + rarity + " " + price;
            if (err != null) {
                // форма неверна — тоже через run (аудит + права), но без HTTP
                AdminAction.run(
                        sender,
                        SAVE,
                        details,
                        StaffPerm.CATALOG_EDIT,
                        () -> CompletableFuture.completedFuture(error(err)));
                return;
            }
            JsonObject body = new JsonObject();
            body.addProperty("skinId", skinId);
            body.addProperty("name", name.trim());
            body.addProperty("slotType", slot);
            body.addProperty("rarity", rarity);
            body.addProperty("weaponTag", weaponTag);
            body.addProperty("modelPath", modelPath.trim());
            body.addProperty("priceCoins", price);
            AdminAction.run(sender, SAVE, details, StaffPerm.CATALOG_EDIT, () -> CoreApi.adminSaveCosmetic(body)
                    .whenComplete((r, e) -> com.pwp.cosmetics.SkinCatalog.invalidate()));
        }
    }

    /** Выдать предмет: игроку ({@code target} — ник или uuid) или всем участникам беты ({@code beta}). */
    public record Grant(String skinId, String target, boolean beta) implements Net.C2S {
        public static void encode(Grant m, FriendlyByteBuf b) {
            b.writeUtf(m.skinId, 64);
            b.writeUtf(m.target, 40);
            b.writeBoolean(m.beta);
        }

        public static Grant decode(FriendlyByteBuf b) {
            return new Grant(b.readUtf(64), b.readUtf(40), b.readBoolean());
        }

        @Override
        public String validate() {
            return Validate.id("skinId", skinId, 64);
        }

        @Override
        public void handle(ServerPlayer sender) {
            String details = skinId + " -> " + (beta ? "BETA" : target);
            if (!CosmeticRules.validSkinId(skinId)) {
                AdminAction.run(
                        sender,
                        GRANT,
                        details,
                        StaffPerm.GRANT_COSMETIC,
                        () -> CompletableFuture.completedFuture(error("pwp_cosmetics.admin.error.skin")));
                return;
            }
            if (beta) {
                AdminAction.run(sender, GRANT, details, StaffPerm.GRANT_COSMETIC, () -> CoreApi.adminGrantBeta(skinId));
                return;
            }
            if (CosmeticRules.target(target) == CosmeticRules.TargetKind.BAD) {
                AdminAction.run(
                        sender,
                        GRANT,
                        details,
                        StaffPerm.GRANT_COSMETIC,
                        () -> CompletableFuture.completedFuture(error("pwp_cosmetics.admin.error.target")));
                return;
            }
            // онлайн-игрок по нику — его uuid с сервера (ник в core мог устареть)
            ServerPlayer online = sender.server.getPlayerList().getPlayerByName(target.trim());
            String to = online != null ? online.getStringUUID() : target.trim();
            AdminAction.run(sender, GRANT, details, StaffPerm.GRANT_COSMETIC, () -> CoreApi.adminGrantCosmetic(
                            skinId, to, CosmeticRules.SOURCE_ADMIN)
                    .whenComplete((r, e) -> {
                        // выданное — сразу в Арсенал и в «как видят другие», если игрок здесь
                        if (online != null && CoreApi.isSuccess(r)) {
                            online.server.execute(() -> {
                                if (!online.hasDisconnected()) com.pwp.cosmetics.CosmeticService.loadForPlayer(online);
                            });
                        }
                    }));
        }
    }

    private static JsonObject error(String key) {
        JsonObject o = new JsonObject();
        o.addProperty("success", false);
        o.addProperty("error", key);
        return o;
    }
}
