package com.pwp.cosmetics;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.core.CoreApi;
import com.pwp.api.cosmetics.CosmeticRules;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent;

/**
 * Что другие видят у игрока (этап 8 беты): надетый титул и нашивка. Сервер держит их в памяти — заполняет вход
 * ({@link CosmeticService#loadForPlayer}) и каждая экипировка; читают табло (тильда) ({@code ScoreboardData} — только
 * своей команде, как подробности отряда) и экран итогов. Клиенту уходит только {@link #write} внутри ответов,
 * которые уже прошли видимость.
 */
public final class CosmeticLooks {
    /** Титул (skinId и запасной текст из каталога) и значок нашивки (id PNG); пустые строки — нет. */
    public record Look(String title, String titleName, String patch) {
        public static final Look NONE = new Look("", "", "");

        public boolean empty() {
            return title.isEmpty() && patch.isEmpty();
        }
    }

    private static final Map<UUID, Look> LOOKS = new ConcurrentHashMap<>();

    private CosmeticLooks() {}

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(CosmeticLooks::onLogout);
    }

    public static Look of(UUID player) {
        return LOOKS.getOrDefault(player, Look.NONE);
    }

    public static void put(UUID player, Look look) {
        if (look == null || look.empty()) LOOKS.remove(player);
        else LOOKS.put(player, look);
    }

    /** Поля {@code title}, {@code titleName}, {@code patch} в JSON для клиента (пусто — не пишем). */
    public static void write(JsonObject o, Look look) {
        if (look == null || look.empty()) return;
        if (!look.title().isEmpty()) {
            o.addProperty("title", look.title());
            o.addProperty("titleName", look.titleName());
        }
        if (!look.patch().isEmpty()) o.addProperty("patch", look.patch());
    }

    /** Из профиля core ({@code data.cosmetics[].equipped}) и каталога (имя титула, modelPath нашивки). */
    public static Look fromProfile(JsonObject profile, Map<String, SkinCatalog.Def> defs) {
        JsonObject data = CoreApi.dataObject(profile);
        if (data == null || !data.has("cosmetics") || !data.get("cosmetics").isJsonArray()) return null;
        return fromCosmetics(data.getAsJsonArray("cosmetics"), defs);
    }

    public static Look fromCosmetics(JsonArray cosmetics, Map<String, SkinCatalog.Def> defs) {
        String title = "", titleName = "", patch = "";
        for (JsonElement e : cosmetics) {
            if (!e.isJsonObject()) continue;
            JsonObject c = e.getAsJsonObject();
            // null/объект вместо булева (битый ответ core) — как «не надето», а не исключение
            if (!c.has("equipped")
                    || !c.get("equipped").isJsonPrimitive()
                    || !c.get("equipped").getAsBoolean()) continue;
            String id = str(c, "skinId");
            String slot = str(c, "slotType");
            SkinCatalog.Def def = defs == null ? null : defs.get(id);
            if (CosmeticRules.TITLE.equals(slot)) {
                title = id;
                titleName = def == null || def.name() == null ? "" : def.name();
            } else if (CosmeticRules.PATCH.equals(slot)) {
                patch = CosmeticRules.patchIcon(id, def == null ? null : def.modelPath());
            }
        }
        return new Look(title, titleName, patch);
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        LOOKS.remove(e.getEntity().getUUID());
    }
}
