package com.pwp.coreclient.social;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.ClientDataResponses;
import com.pwp.coreclient.network.data.DataRequest;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Профили других игроков на клиенте (волна 3): ответ типа {@code playerProfile} — публичный вид core и клан — по uuid.
 * Свой профиль — по-прежнему {@code PlayerData} (там и Coins); чужие сюда, отдельно.
 */
public final class ClientProfiles {
    private static final Logger LOG = LoggerFactory.getLogger(ClientProfiles.class);
    public static final String TYPE = "playerProfile";

    /** Ответ: {@code profile} (публичный вид), {@code clan} (tag, name, color, style) или {@code error}. */
    private static final Map<String, JsonObject> CACHE = new ConcurrentHashMap<>();

    private static volatile int version;
    private static boolean listening;

    private ClientProfiles() {}

    public static void init() {
        if (listening) return;
        listening = true;
        ClientDataResponses.listen((type, json) -> {
            if (!TYPE.equals(type)) return;
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                String uuid = o.has("uuid") ? o.get("uuid").getAsString() : "";
                if (uuid.isEmpty()) return;
                Minecraft.getInstance().execute(() -> put(uuid, o));
            } catch (JsonParseException | IllegalStateException | UnsupportedOperationException e) {
                LOG.warn("Профиль: битый ответ", e);
            }
        });
    }

    public static void put(String uuid, JsonObject o) {
        CACHE.put(uuid.toLowerCase(java.util.Locale.ROOT), o);
        version++;
    }

    /** Ответ по uuid или null (ещё не пришёл). */
    public static JsonObject get(String uuid) {
        return uuid == null ? null : CACHE.get(uuid.toLowerCase(java.util.Locale.ROOT));
    }

    public static int version() {
        return version;
    }

    /** Фикстура галереи {@code core.profile}: клан, «проверен», титул, цифры и три ранга. */
    public static JsonObject fixture(String uuid, String name) {
        String json = "{\"uuid\":\"" + uuid + "\",\"profile\":{\"player\":{\"uuid\":\"" + uuid + "\",\"nickname\":\""
                + name + "\"},\"level\":27,\"verified\":true,\"title\":\"veteran\",\"titleName\":\"Ветеран\","
                + "\"patch\":\"shield\",\"stats\":{\"kills\":412,\"deaths\":198,\"matchesPlayed\":63,\"wins\":35,"
                + "\"revives\":88,\"playtimeSeconds\":201600},\"roleTime\":{\"medic\":90000,\"rifleman\":40000,"
                + "\"lat\":15000,\"pilot\":300}},\"clan\":{\"tag\":\"PWP\",\"name\":\"Pigeon Warfare\",\"color\":16760576,"
                + "\"style\":\"\"}}";
        return JsonParser.parseString(json).getAsJsonObject();
    }

    public static void request(String uuid) {
        if (uuid == null || Minecraft.getInstance().getConnection() == null) return;
        JsonObject q = new JsonObject();
        q.addProperty("uuid", uuid);
        PacketHandler.INSTANCE.sendToServer(new DataRequest(TYPE, q.toString()));
    }
}
