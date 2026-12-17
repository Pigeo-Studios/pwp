package com.pwp.api.security;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.support.SupportRules;
import com.pwp.api.time.GameClock;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.entity.player.Player;

/**
 * Сервер: «Поддержка PWP» игроков онлайн ({@code docs/SUPPORT.md}) — сроки ступеней из core (тот же ответ, что роль:
 * {@code AccessSync} при входе и раз в 2 мин). Действующую ступень считает по своим часам ({@link SupportRules#tier}),
 * поэтому истёкший срок гаснет сам, без нового запроса. Читают очередь в матч, значок у ника, эффекты лобби. Силы в
 * бою статус не даёт.
 */
public final class Supporters {
    private static final Map<UUID, long[]> UNTILS = new ConcurrentHashMap<>();
    /** «Всем всё» из core ({@code supportFree}): ступень эффектов лобби для каждого, 0 — выключено. */
    private static volatile int freeTier;

    private Supporters() {}

    /** Действующая ступень (0 — не поддерживает). */
    public static int tier(UUID player) {
        return player == null ? 0 : SupportRules.tier(UNTILS.get(player), GameClock.realMillis());
    }

    public static int tier(Player player) {
        return player == null ? 0 : tier(player.getUUID());
    }

    public static boolean active(Player player) {
        return tier(player) > 0;
    }

    /**
     * Ступень эффектов лобби (след, полёт, пейнтбол, крылья, высадка): своя или «Всем всё», что выше. Значок у ника и
     * место в очереди — только по своей ({@link #tier}).
     */
    public static int perkTier(Player player) {
        return Math.max(tier(player), freeTier);
    }

    public static int freeTier() {
        return freeTier;
    }

    /** Сроки из ответа роли core ({@code data.supportUntil: [до1, до2, до3]}); нет поля — не трогаем. */
    public static void fromRole(UUID player, JsonObject resp) {
        if (player == null
                || resp == null
                || !resp.has("data")
                || !resp.get("data").isJsonObject()) return;
        JsonObject d = resp.getAsJsonObject("data");
        if (d.has("supportFree") && d.get("supportFree").isJsonPrimitive()) {
            int f = d.get("supportFree").getAsJsonPrimitive().isNumber()
                    ? d.get("supportFree").getAsInt()
                    : 0;
            freeTier = SupportRules.validTier(f) ? f : 0;
        }
        if (!d.has("supportUntil") || !d.get("supportUntil").isJsonArray()) return;
        JsonArray a = d.getAsJsonArray("supportUntil");
        long[] out = new long[SupportRules.TIERS];
        for (int i = 0; i < out.length && i < a.size(); i++) {
            JsonElement e = a.get(i);
            out[i] = e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsLong() : 0;
        }
        put(player, out);
    }

    public static void put(UUID player, long[] untils) {
        if (untils == null || allZero(untils)) UNTILS.remove(player);
        else UNTILS.put(player, untils.clone());
    }

    public static void forget(UUID player) {
        UNTILS.remove(player);
    }

    /** Поле {@code support} (ступень) в строку игрока для клиента — значок у ника; нет поддержки — не пишем. */
    public static void write(JsonObject o, UUID player) {
        int t = tier(player);
        if (t > 0) o.addProperty("support", t);
    }

    private static boolean allZero(long[] a) {
        for (long v : a) if (v != 0) return false;
        return true;
    }
}
