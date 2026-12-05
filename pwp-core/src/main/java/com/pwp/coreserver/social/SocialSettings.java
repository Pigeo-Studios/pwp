package com.pwp.coreserver.social;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.core.CoreApi;
import com.pwp.api.social.SocialConfig;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.ServerThread;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Настройки сообщества на игровом сервере ({@code docs/SOCIAL_PLAN.md} §6.6): копия {@link SocialConfig} из core,
 * перечитывается раз в {@link #REFRESH_MS} и сразу после правки админом. Хранит core ({@code social_config}); здесь —
 * только чтение для пати (лимиты {@code PartyBook}), ЛС и тостов друзей. Нет core — значения по умолчанию.
 */
public final class SocialSettings {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(SocialSettings.class);
    private static final long REFRESH_MS = 60_000L;

    private static volatile SocialConfig current = SocialConfig.defaults();
    private static volatile int version;
    private static long nextRefresh;
    /** Запрос в пути до этого времени (сбой цепочки не оставит флаг навсегда). */
    private static long inFlightUntil;

    public static SocialConfig get() {
        return current;
    }

    /** Растёт при каждой смене значений (пати перекладывает лимиты в книгу). */
    public static int version() {
        return version;
    }

    /** Перечитать сейчас (после правки админом). */
    public static void refreshSoon() {
        nextRefresh = 0;
    }

    /** Разобрать ответ core {@code {values: {...}}} (и GET, и POST правки отдают его). */
    public static void accept(JsonObject data) {
        if (data == null || !data.has("values") || !data.get("values").isJsonObject()) return;
        Map<String, Object> raw = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : data.getAsJsonObject("values").entrySet()) {
            if (e.getValue().isJsonPrimitive()) {
                try {
                    raw.put(e.getKey(), e.getValue().getAsInt());
                } catch (NumberFormatException ex) {
                    LOG.warn("Настройка сообщества {}: не число", e.getKey(), ex);
                }
            }
        }
        SocialConfig next = SocialConfig.fromMap(raw);
        if (!next.toMap().equals(current.toMap())) {
            current = next;
            version++;
        }
    }

    @SubscribeEvent
    public void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !CoreApi.isConfigured()) return;
        long now = GameClock.realMillis();
        if (now < nextRefresh || now < inFlightUntil) return;
        nextRefresh = now + REFRESH_MS;
        inFlightUntil = now + 30_000L;
        ServerThread.thenOnServer(CoreApi.socialConfig(), event.getServer(), resp -> {
            inFlightUntil = 0;
            if (CoreApi.isSuccess(resp)) accept(CoreApi.dataObject(resp));
        });
    }
}
