package com.pwp.coreserver.holiday;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.bot.Bots;
import com.pwp.api.core.CoreApi;
import com.pwp.api.holiday.TruceSchedule;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.ServerThread;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Праздничный сезон на любом сервере (лобби и матч, {@code docs/HOLIDAY_EVENTS_PLAN.md} §4.1): раз в
 * {@link #PERIOD_MS} спрашивает core {@code /api/v1/network/season}, держит событие, фазу, флаги боя и моменты
 * (перемирие). Пока момент идёт, раз в минуту сообщает core, кто из людей в сети, — награда момента («Встретил 2027 в
 * бою»; core выдаёт один раз). Саму паузу боя на перемирие ставит pwp-game ({@code TruceService}) по {@link #moments()}.
 */
public final class SeasonState {
    private static final Logger LOG = LoggerFactory.getLogger(SeasonState.class);
    static final long PERIOD_MS = 60_000L;
    /** За минуту до момента опрашиваем чаще: пульт мог сдвинуть время (репетиция на стенде). */
    static final long PERIOD_NEAR_MS = 10_000L;

    static final long REPORT_EVERY_MS = 60_000L;

    private static volatile JsonObject event;
    private static volatile List<TruceSchedule.Moment> moments = List.of();
    private static long next;
    private static boolean inFlight;
    private static final Map<String, Long> REPORTED = new HashMap<>();

    /** Текущее событие ({@code event} ответа core) или null. */
    public static JsonObject event() {
        return event;
    }

    public static String eventId() {
        JsonObject e = event;
        return e == null || !e.has("id") ? "" : e.get("id").getAsString();
    }

    /** Моменты события (перемирие) с началом в epoch ms. */
    public static List<TruceSchedule.Moment> moments() {
        return moments;
    }

    /** Флаг боя события ({@code flags.<name>}), например {@code giftDrops}. */
    public static boolean flag(String name) {
        JsonObject e = event;
        if (e == null || !e.has("flags") || !e.get("flags").isJsonObject()) return false;
        JsonElement f = e.getAsJsonObject("flags").get(name);
        return f != null && f.isJsonPrimitive() && f.getAsJsonPrimitive().isBoolean() && f.getAsBoolean();
    }

    /** Обновить без ожидания (команда админа, смена настроек). */
    public static void soon() {
        next = 0L;
    }

    @SubscribeEvent
    public void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !CoreApi.isConfigured()) return;
        MinecraftServer server = event.getServer();
        long now = GameClock.realMillis();
        reportMoments(server, now);
        if (inFlight || now < next) return;
        boolean near = TruceSchedule.upcoming(moments, now, 90) != null || TruceSchedule.active(moments, now) != null;
        next = now + (near ? PERIOD_NEAR_MS : PERIOD_MS);
        inFlight = true;
        ServerThread.thenOnServer(CoreApi.getSeason(), server, resp -> {
            inFlight = false;
            JsonObject d = CoreApi.isSuccess(resp) ? CoreApi.dataObject(resp) : null;
            if (d == null) return; // core недоступен — держим прежнее
            apply(d.has("event") && d.get("event").isJsonObject() ? d.getAsJsonObject("event") : null);
        });
    }

    static void apply(JsonObject ev) {
        event = ev;
        List<TruceSchedule.Moment> out = new ArrayList<>();
        if (ev != null && ev.has("moments") && ev.get("moments").isJsonArray()) {
            for (JsonElement e : ev.getAsJsonArray("moments")) {
                if (!e.isJsonObject()) continue;
                JsonObject m = e.getAsJsonObject();
                long start = m.has("startMs") ? m.get("startMs").getAsLong() : -1;
                if (start <= 0 || !m.has("id")) continue;
                int secs = m.has("seconds") ? m.get("seconds").getAsInt() : TruceSchedule.DEFAULT_SECONDS;
                String reward = m.has("rewardSkinId") ? m.get("rewardSkinId").getAsString() : "";
                out.add(new TruceSchedule.Moment(m.get("id").getAsString(), start, secs, reward));
            }
        }
        moments = List.copyOf(out);
    }

    /** Пока момент идёт — раз в минуту: кто из людей в сети (core сам выдаёт награду один раз). */
    private static void reportMoments(MinecraftServer server, long now) {
        TruceSchedule.Moment m = TruceSchedule.active(moments, now);
        if (m == null || m.rewardSkinId() == null || m.rewardSkinId().isBlank()) return;
        String key = eventId() + ":" + m.id();
        Long last = REPORTED.get(key);
        if (last != null && now - last < REPORT_EVERY_MS) return;
        REPORTED.put(key, now);
        List<String> online = new ArrayList<>();
        for (ServerPlayer p : new ArrayList<>(server.getPlayerList().getPlayers())) {
            if (!Bots.isBot(p)) online.add(p.getStringUUID());
        }
        if (online.isEmpty()) return;
        ServerThread.thenOnServer(CoreApi.reportEventMoment(eventId(), m.id(), online), server, resp -> {
            if (!CoreApi.isSuccess(resp)) LOG.warn("Праздники: момент {} не засчитан в core", key);
        });
    }
}
