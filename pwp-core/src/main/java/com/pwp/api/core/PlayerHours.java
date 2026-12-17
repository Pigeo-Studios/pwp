package com.pwp.api.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Часы игрока на сервере ({@code stats.playtimeSeconds} профиля core) — для строки «Командир отряда: N ч на сервере».
 * Отдельного запроса нет: кэш заполняет загрузка профиля при входе ({@code CosmeticService.loadForPlayer}, тот же
 * ответ core). Кэш — пока игрок на сервере ({@link #forget} при выходе); core был недоступен — часов нет, строка просто не показывается.
 * Боты сюда не попадают: их профиль не грузится.
 */
public final class PlayerHours {
    private static final Map<UUID, Long> SECONDS = new ConcurrentHashMap<>();

    private PlayerHours() {}

    /** Из ответа {@code /api/v1/player/load}: {@code data.stats.playtimeSeconds}. Нет поля — ничего. */
    public static void putFromProfile(UUID player, JsonObject profile) {
        JsonObject data = CoreApi.dataObject(profile);
        if (player == null || data == null) return;
        JsonElement stats = data.get("stats");
        if (stats == null || !stats.isJsonObject()) return;
        JsonElement secs = stats.getAsJsonObject().get("playtimeSeconds");
        if (secs == null
                || !secs.isJsonPrimitive()
                || !secs.getAsJsonPrimitive().isNumber()) return;
        SECONDS.put(player, Math.max(0L, secs.getAsLong()));
    }

    /** Игрок вышел: часы нужны только онлайн-лидеру, при следующем входе профиль загрузится заново. */
    public static void forget(UUID player) {
        if (player != null) SECONDS.remove(player);
    }

    /** Полных часов на сервере или -1, если неизвестно (core недоступен, бот, профиль ещё не загружен). */
    public static int hours(UUID player) {
        Long s = player == null ? null : SECONDS.get(player);
        return s == null ? -1 : (int) Math.min(Integer.MAX_VALUE, s / 3600L);
    }
}
