package com.pwp.api.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.progress.RoleRank;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Время игры ролями (фича 9 AAS, ранги ролей) по игрокам на этом сервере: {@code data.roleTime} профиля core, который
 * сервер и так грузит при входе ({@code CosmeticService.loadForPlayer}). Новый ранг виден со следующего захода —
 * время ролей начисляет core при записи матча. Ботов здесь нет (их профиль не грузится).
 */
public final class PlayerRoleTime {
    private static final Map<UUID, Map<String, Long>> BY_PLAYER = new ConcurrentHashMap<>();

    private PlayerRoleTime() {}

    public static void putFromProfile(UUID player, JsonObject profile) {
        JsonObject data = CoreApi.dataObject(profile);
        if (player == null || data == null) return;
        JsonElement rt = data.get("roleTime");
        if (rt == null || !rt.isJsonObject()) return;
        Map<String, Long> m = new HashMap<>();
        for (Map.Entry<String, JsonElement> e : rt.getAsJsonObject().entrySet()) {
            if (e.getValue().isJsonPrimitive()
                    && e.getValue().getAsJsonPrimitive().isNumber()) {
                m.put(e.getKey(), e.getValue().getAsLong());
            }
        }
        BY_PLAYER.put(player, m);
    }

    /** Игрок вышел: значок нужен только онлайн-бойцу, при следующем входе профиль загрузится заново. */
    public static void forget(UUID player) {
        if (player != null) BY_PLAYER.remove(player);
    }

    /**
     * Ранг игрока на роли кита {@code kitName} для значка у ника: уровень {@link RoleRank}, если он не ниже
     * {@link RoleRank#BADGE_FROM}; иначе 0 (значка нет, данных нет).
     */
    public static int badge(UUID player, String kitName) {
        Map<String, Long> m = player == null ? null : BY_PLAYER.get(player);
        String role = RoleRank.roleKey(kitName);
        if (m == null || role.isEmpty()) return 0;
        int level = RoleRank.level(m.getOrDefault(role, 0L));
        return level >= RoleRank.BADGE_FROM ? level : 0;
    }
}
