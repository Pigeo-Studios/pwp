package com.pwp.core.events;

import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.TooManyRequestsResponse;
import io.javalin.http.sse.SseClient;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Потоки живых событий (SSE):
 *
 * <ul>
 *   <li>{@code GET /api/v1/public/events} — публичный: новости, обновления, «Сбор на бой», бой на карте. Без ключа
 *       (лимит публичного API по IP — AuthMiddleware), без uuid/IP/портов.
 *   <li>{@code GET /api/v1/launcher/events} — поток лаунчера по сессии (HMAC, как прочие {@code /launcher/*}):
 *       публичное + личное игрока (ответ на обращение). Лаунчер держит один поток.
 * </ul>
 *
 * При подключении — событие {@code state} без id (онлайн и цель сбора, для трея), дальше — события с id;
 * {@code Last-Event-ID} досылает пропущенное. Пинг-комментарий раз в {@link #PING_MS}. Сверх лимита потоков с
 * IP — 429 до открытия потока (клиент ждёт дольше и спрашивает раз в 5 мин обычным запросом).
 */
public final class EventsController {
    public static final long PING_MS = 25_000;
    public static final String PUBLIC_PATH = "/api/v1/public/events";
    public static final String LAUNCHER_PATH = "/api/v1/launcher/events";
    /** Личные события сайта: тот же поток, что у лаунчера, по веб-сессии (cookie; WebAuth ставит uuid). */
    public static final String ME_PATH = "/api/v1/me/events";

    private final EventHub hub;
    private final Function<Context, String> ip;
    private final Supplier<Map<String, ?>> snapshot;
    private final ScheduledExecutorService pinger;

    /**
     * @param ip       IP клиента ({@code ClientIp::of})
     * @param snapshot состояние для события {@code state} при подключении (null — не слать)
     * @param uuidOf   uuid владельца сессии запроса или null ({@code ctx.attribute(SESSION_UUID)})
     */
    public EventsController(Javalin app, EventHub hub, Function<Context, String> ip, Supplier<Map<String, ?>> snapshot,
            Function<Context, String> uuidOf, long pingMs) {
        this.hub = hub;
        this.ip = ip;
        this.snapshot = snapshot;

        app.before(PUBLIC_PATH, this::limit);
        app.before(LAUNCHER_PATH, this::limit);
        app.before(ME_PATH, this::limit);
        app.sse(PUBLIC_PATH, c -> open(c, null, null));
        for (String personal : new String[] {LAUNCHER_PATH, ME_PATH}) {
            app.sse(personal, c -> {
                String uuid = uuidOf.apply(c.ctx());
                if (uuid == null) {
                    c.close(); // ключ сервера, а не сессия игрока: личного потока нет
                    return;
                }
                // где человек вне игры (волна 3Б): поток открыт — «в лаунчере» / «на сайте»
                // (у SseClient один onClose — закрытие места делает open вместе с отпиской)
                var where = personal.equals(ME_PATH)
                        ? com.pwp.core.social.Presence.App.SITE
                        : com.pwp.core.social.Presence.App.LAUNCHER;
                com.pwp.core.social.Presence.appOpen(uuid, where);
                open(c, uuid, () -> com.pwp.core.social.Presence.appClose(uuid, where));
            });
        }

        pinger = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "pwp-events-ping");
            t.setDaemon(true);
            return t;
        });
        pinger.scheduleAtFixedRate(hub::ping, pingMs, pingMs, TimeUnit.MILLISECONDS);
    }

    public void stop() {
        pinger.shutdownNow();
    }

    private void limit(Context ctx) {
        if (hub.check(ip.apply(ctx)) != EventHub.Open.OK) throw new TooManyRequestsResponse("too many event streams");
    }

    private void open(SseClient c, String uuid, Runnable onClose) {
        EventHub.Sink sink = sink(c);
        c.onClose(() -> {
            hub.unsubscribe(sink);
            if (onClose != null) onClose.run();
        });
        String last = c.ctx().header("Last-Event-ID");
        EventHub.Open o = hub.subscribe(sink, ip.apply(c.ctx()), uuid, last, snapshot == null ? null : snapshot.get());
        if (o != EventHub.Open.OK) {
            c.close(); // лимит заняли между проверкой и открытием
            return;
        }
        c.keepAlive();
    }

    static EventHub.Sink sink(SseClient c) {
        return new EventHub.Sink() {
            @Override
            public synchronized boolean send(String id, String type, String data) {
                if (c.terminated()) return false;
                if (id == null) c.sendEvent(type, data);
                else c.sendEvent(type, data, id);
                return !c.terminated();
            }

            @Override
            public synchronized boolean ping() {
                if (c.terminated()) return false;
                c.sendComment("p");
                return !c.terminated();
            }

            @Override
            public void close() {
                c.close();
            }
        };
    }
}
