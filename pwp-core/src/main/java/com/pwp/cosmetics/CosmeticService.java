package com.pwp.cosmetics;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.core.CoreApi;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.util.RequestGuard;
import com.pwp.api.util.ServerThread;
import com.pwp.cosmetics.network.PacketCosmeticEquipResult;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Серверная логика косметики: экипировка/снятие по запросу игрока и загрузка экипировки при входе.
 *
 * <p>Правила: игрок экипирует только то, чем владеет (ищем предмет в его инвентаре
 * core-service; core-service дополнительно проверяет владение itemUuid). Ничего не выдаётся
 * по запросу клиента. Предмет скина собирает сервер ({@link SkinCatalog}).
 * Весь HTTP — асинхронно, изменение состояния (WeaponSkinService, CosmeticLooks) — на главном потоке.
 */
public final class CosmeticService {
    private static final Logger LOG = LoggerFactory.getLogger(CosmeticService.class);

    /** Антиспам экипировки: один запрос экип/снятие на игрока за раз, не чаще раза в 0.5 с. */
    private static final RequestGuard GUARD = new RequestGuard(500);

    private static final String GUARD_KEY = "equip";

    private CosmeticService() {}

    /**
     * Экипировать скин, которым игрок владеет. {@code key} — skinId или «skinId|itemUuid»: конкретный экземпляр
     * (только что выпавший из кейса, со своим номером и износом); без него — первый экземпляр skinId. Формат строки
     * совместим со старым клиентом (протокол не меняется).
     */
    public static void equip(ServerPlayer player, String key, String role) {
        int bar = key.indexOf('|');
        String skinId = bar < 0 ? key : key.substring(0, bar);
        String itemUuid = bar < 0 ? null : key.substring(bar + 1);
        String uuid = player.getStringUUID();
        boolean admin = PwpPermissions.isAdmin(player);
        if (!ServerThread.guardedForPlayer(
                GUARD,
                GUARD_KEY,
                player,
                () -> SkinCatalog.defs().thenCompose(defs -> {
                    SkinCatalog.Def def = defs.get(skinId);
                    com.pwp.api.cosmetics.WeaponSkin w = def == null ? null : def.weapon();
                    com.pwp.api.cosmetics.KnifeSkin k = def == null ? null : def.knife();
                    com.pwp.api.cosmetics.GunFinish f = def == null ? null : def.finish();
                    // скин ствола: один на оружие (role = GunId); всё остальное (нож, отделка, титул, нашивка) — одно
                    // на все роли. Роль из пакета не берём: строка клиента плодила бы записи экипировки и давала бы
                    // надеть два титула разом
                    String r = w != null ? w.gunId() : "ALL";
                    return equipFlow(uuid, skinId, itemUuid, r, admin).thenApply(res -> new Pair(res, w, k, f));
                }),
                (online, pr) -> {
                    Result result = pr.result();
                    if (result.success) {
                        if (pr.weapon() != null) {
                            WeaponSkinService.put(online.getUUID(), pr.weapon());
                            WeaponSkinService.apply(online);
                        } else if (pr.knife() != null) {
                            WeaponSkinService.putKnife(online.getUUID(), pr.knife());
                            WeaponSkinService.apply(online);
                        } else if (pr.finish() != null) {
                            // износ — у надетого экземпляра: берём из свежего профиля
                            loadForPlayer(online);
                        } else {
                            // этап 8: скин больше не подменяет предмет кита; титул/нашивка — «как видят другие»
                            refreshLook(online, result.profile);
                        }
                    }
                    reply(online, result);
                })) {
            reply(player, Result.fail(BUSY));
        }
    }

    /** Ключи lang: клиент показывает их через I18n (неизвестную строку старого сервера — как есть). */
    private static final String BUSY = "pwp_core.skin.equip.busy";

    private record Pair(
            Result result,
            com.pwp.api.cosmetics.WeaponSkin weapon,
            com.pwp.api.cosmetics.KnifeSkin knife,
            com.pwp.api.cosmetics.GunFinish finish) {}

    private static CompletableFuture<Result> equipFlow(
            String uuid, String skinId, String itemUuid, String role, boolean admin) {
        return CoreApi.loadPlayer(uuid).thenCompose(profile -> {
            JsonObject owned = findOwned(profile, skinId, itemUuid);
            if (owned == null && admin) {
                // Админ (op 2+) может надеть любой скин: выдаём ему предмет, право проверено сервером
                return CoreApi.grantItem(uuid, skinId, "admin")
                        .thenCompose(granted -> CoreApi.loadPlayer(uuid))
                        .thenCompose(fresh -> equipOwned(uuid, skinId, role, findOwned(fresh, skinId)));
            }
            return equipOwned(uuid, skinId, role, owned);
        });
    }

    private static CompletableFuture<Result> equipOwned(String uuid, String skinId, String role, JsonObject owned) {
        if (owned == null) {
            return CompletableFuture.completedFuture(Result.fail("pwp_core.skin.equip.not_owned"));
        }
        String slotType = owned.get("slotType").getAsString();
        String itemUuid = owned.get("itemUuid").getAsString();
        return CoreApi.equipItem(uuid, itemUuid, slotType, role).thenCompose(resp -> {
            if (!CoreApi.isSuccess(resp)) {
                return CompletableFuture.completedFuture(Result.fail("pwp_core.skin.equip.core_rejected"));
            }
            return SkinCatalog.modelPaths()
                    .thenCombine(
                            CoreApi.loadPlayer(uuid), (paths, fresh) -> Result.ok(slotType, paths.get(skinId), fresh));
        });
    }

    /** Снять скин со слота. */
    public static void unequip(ServerPlayer player, String slotType, String role) {
        String uuid = player.getStringUUID();
        boolean started = ServerThread.guardedForPlayer(
                GUARD,
                GUARD_KEY,
                player,
                () -> CoreApi.unequipItem(uuid, slotType, role)
                        .thenCompose(resp -> CoreApi.isSuccess(resp)
                                ? CoreApi.loadPlayer(uuid).thenApply(fresh -> Result.ok(slotType, null, fresh))
                                : CompletableFuture.completedFuture(Result.fail("pwp_core.skin.equip.core_rejected"))),
                (online, result) -> {
                    if (!result.success) {
                        // core отказал — вид на сервере не трогаем, игрок видит причину
                        reply(online, result);
                        return;
                    }
                    if (com.pwp.api.cosmetics.WeaponSkin.SLOT.equals(slotType)) {
                        WeaponSkinService.remove(online.getUUID(), role);
                        WeaponSkinService.apply(online);
                    } else if (com.pwp.api.cosmetics.KnifeSkin.SLOT.equals(slotType)) {
                        WeaponSkinService.removeKnife(online.getUUID());
                        WeaponSkinService.apply(online);
                    } else if (com.pwp.api.cosmetics.GunFinish.SLOT.equals(slotType)) {
                        WeaponSkinService.removeFinish(online.getUUID());
                        WeaponSkinService.apply(online);
                    } else {
                        refreshLook(online, result.profile);
                    }
                    reply(online, result);
                });
        if (!started) reply(player, Result.fail(BUSY));
    }

    /** Загрузка экипированных скинов игрока при входе на сервер. */
    public static void loadForPlayer(ServerPlayer player) {
        UUID playerUuid = player.getUUID();
        CompletableFuture<Loaded> flow = CoreApi.loadPlayer(playerUuid.toString())
                .thenCombine(SkinCatalog.defs(), (profile, defs) -> {
                    // часы на сервере — из того же профиля (строка «Командир отряда: N ч»)
                    com.pwp.api.core.PlayerHours.putFromProfile(playerUuid, profile);
                    com.pwp.api.core.PlayerRoleTime.putFromProfile(playerUuid, profile); // ранги ролей
                    return new Loaded(cosmeticsOf(profile), defs);
                });
        // Игрок мог выйти, пока шёл HTTP: тогда при следующем входе загрузка повторится
        ServerThread.thenForPlayer(flow, player, (online, loaded) -> {
            if (loaded.cosmetics == null) return; // core-service недоступен — экипировку не трогаем
            WeaponSkinService.clear(playerUuid);
            CosmeticLooks.put(playerUuid, CosmeticLooks.fromCosmetics(loaded.cosmetics, loaded.defs));
            for (JsonElement e : loaded.cosmetics) {
                // битая запись core (не объект, null вместо поля) — пропускаем её, а не всю экипировку
                if (!e.isJsonObject()) continue;
                JsonObject c = e.getAsJsonObject();
                if (!c.has("equipped")
                        || !c.get("equipped").isJsonPrimitive()
                        || !c.get("equipped").getAsBoolean()) continue;
                if (!c.has("skinId") || !c.get("skinId").isJsonPrimitive()) continue;
                String skinId = c.get("skinId").getAsString();
                SkinCatalog.Def def = loaded.defs == null ? null : loaded.defs.get(skinId);
                com.pwp.api.cosmetics.WeaponSkin w = def == null ? null : def.weapon();
                if (w != null) WeaponSkinService.put(playerUuid, w);
                com.pwp.api.cosmetics.KnifeSkin k = def == null ? null : def.knife();
                if (k != null) WeaponSkinService.putKnife(playerUuid, k);
                com.pwp.api.cosmetics.GunFinish f = def == null ? null : def.finish();
                if (f != null) {
                    int wear = c.has("wear") && c.get("wear").isJsonPrimitive()
                            ? c.get("wear").getAsInt()
                            : 0;
                    int seed = c.has("pattern") && c.get("pattern").isJsonPrimitive()
                            ? c.get("pattern").getAsInt()
                            : 0;
                    WeaponSkinService.putFinish(playerUuid, f, wear, seed);
                }
                // старые скины-предметы (нож, форма, «основное») с этапа 8 ничего не меняют: предмет кита — как есть
            }
            WeaponSkinService.apply(online);
        });
    }

    private record Loaded(JsonArray cosmetics, java.util.Map<String, SkinCatalog.Def> defs) {}

    /** Титул и нашивку — из свежего профиля core (каталог — из кэша, имя титула и значок нашивки). */
    private static void refreshLook(ServerPlayer online, JsonObject profile) {
        if (profile == null) return;
        UUID id = online.getUUID();
        ServerThread.thenForPlayer(SkinCatalog.defs(), online, (p, defs) -> {
            CosmeticLooks.Look look = CosmeticLooks.fromProfile(profile, defs);
            if (look != null) CosmeticLooks.put(id, look);
        });
    }

    private static void reply(ServerPlayer player, Result result) {
        if (player.hasDisconnected()) return;
        CosmeticsMod.NETWORK.send(
                PacketDistributor.PLAYER.with(() -> player),
                new PacketCosmeticEquipResult(
                        result.success, result.message, result.profile != null ? result.profile.toString() : ""));
    }

    private static JsonArray cosmeticsOf(JsonObject profile) {
        JsonObject data = CoreApi.dataObject(profile);
        if (data == null || !data.has("cosmetics") || !data.get("cosmetics").isJsonArray()) return null;
        return data.getAsJsonArray("cosmetics");
    }

    /** Предмет инвентаря игрока с данным skinId или null, если не владеет. */
    static JsonObject findOwned(JsonObject profile, String skinId) {
        return findOwned(profile, skinId, null);
    }

    /** Экземпляр {@code itemUuid} этого skinId, если задан и есть у игрока; иначе — первый экземпляр skinId. */
    static JsonObject findOwned(JsonObject profile, String skinId, String itemUuid) {
        JsonArray cosmetics = cosmeticsOf(profile);
        if (cosmetics == null || skinId == null) return null;
        if (itemUuid != null && !itemUuid.isEmpty()) {
            for (JsonElement e : cosmetics) {
                JsonObject c = e.getAsJsonObject();
                if (c.has("itemUuid")
                        && itemUuid.equals(c.get("itemUuid").getAsString())
                        && c.has("skinId")
                        && skinId.equals(c.get("skinId").getAsString())
                        && c.has("slotType")) {
                    return c;
                }
            }
        }
        for (JsonElement e : cosmetics) {
            JsonObject c = e.getAsJsonObject();
            if (c.has("skinId")
                    && skinId.equals(c.get("skinId").getAsString())
                    && c.has("itemUuid")
                    && c.has("slotType")) {
                return c;
            }
        }
        return null;
    }

    private record Result(boolean success, String message, String slotType, String modelPath, JsonObject profile) {
        static Result ok(String slotType, String modelPath, JsonObject profile) {
            return new Result(true, "", slotType, modelPath, profile);
        }

        static Result fail(String message) {
            LOG.debug("Экипировка отклонена: {}", message);
            return new Result(false, message, null, null, null);
        }
    }
}
