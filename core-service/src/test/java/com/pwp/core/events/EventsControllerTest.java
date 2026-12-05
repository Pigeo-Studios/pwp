package com.pwp.core.events;

import static org.junit.jupiter.api.Assertions.*;

import io.javalin.Javalin;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Настоящий Javalin на свободном порту: формат SSE, Last-Event-ID, пинг, 429 сверх лимита, личный поток. */
class EventsControllerTest {
    EventHub hub;
    Javalin app;
    EventsController ctl;
    HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @BeforeEach
    void start() {
        hub = new EventHub(2, 100, System::currentTimeMillis);
        app = Javalin.create(cfg -> cfg.showJavalinBanner = false);
        // в тесте «сессия» — заголовок X-Test-Uuid (в core — атрибут AuthMiddleware после проверки HMAC)
        ctl = new EventsController(app, hub, ctx -> "127.0.0.1", () -> Map.of("online", 87),
                ctx -> ctx.header("X-Test-Uuid"), 200);
        app.start(0);
    }

    @AfterEach
    void stop() {
        ctl.stop();
        app.stop();
    }

    BufferedReader open(String path, String lastId, String uuid) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + app.port() + path))
                .header("Accept", "text/event-stream");
        if (lastId != null) b.header("Last-Event-ID", lastId);
        if (uuid != null) b.header("X-Test-Uuid", uuid);
        HttpResponse<java.io.InputStream> r = http.send(b.build(), HttpResponse.BodyHandlers.ofInputStream());
        assertEquals(200, r.statusCode());
        assertTrue(r.headers().firstValue("Content-Type").orElse("").startsWith("text/event-stream"));
        return new BufferedReader(new InputStreamReader(r.body(), StandardCharsets.UTF_8));
    }

    /** Строки одного события (до пустой строки), комментарии пинга пропускаются. */
    static List<String> nextEvent(BufferedReader in) throws Exception {
        List<String> lines = new ArrayList<>();
        String l;
        while ((l = in.readLine()) != null) {
            if (l.startsWith(":")) continue;
            if (l.isEmpty()) {
                if (!lines.isEmpty()) return lines;
                continue;
            }
            lines.add(l);
        }
        return lines;
    }

    void awaitSubscribers(int n) throws InterruptedException {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (hub.size() != n && System.nanoTime() < until) Thread.sleep(20);
        assertEquals(n, hub.size());
    }

    @Test
    void streamSendsStateThenEventsWithIds() throws Exception {
        try (BufferedReader in = open(EventsController.PUBLIC_PATH, null, null)) {
            List<String> state = nextEvent(in);
            assertTrue(state.contains("event: state"), state.toString());
            assertTrue(state.contains("data: {\"online\":87}"), state.toString());
            assertTrue(state.stream().noneMatch(l -> l.startsWith("id:")), "снимок — без id");

            awaitSubscribers(1);
            EventHub.Event e = hub.publish("news", null, Map.of("id", 41, "title", "Обновление 0.9"));
            List<String> ev = nextEvent(in);
            assertTrue(ev.contains("event: news"), ev.toString());
            assertTrue(ev.contains("id: " + e.id()), ev.toString());
            assertTrue(ev.contains("data: {\"id\":41,\"title\":\"Обновление 0.9\"}") || ev.contains("data: {\"title\":\"Обновление 0.9\",\"id\":41}"), ev.toString());
        }
    }

    @Test
    void reconnectWithLastEventIdGetsMissed() throws Exception {
        EventHub.Event a = hub.publish("news", null, Map.of("id", 1));
        EventHub.Event b = hub.publish("event", null, Map.of("id", 2));
        try (BufferedReader in = open(EventsController.PUBLIC_PATH, Long.toString(a.id()), null)) {
            nextEvent(in); // state
            List<String> ev = nextEvent(in);
            assertTrue(ev.contains("id: " + b.id()), ev.toString());
            assertTrue(ev.contains("event: event"), ev.toString());
        }
    }

    @Test
    void pingKeepsStreamAlive() throws Exception {
        try (BufferedReader in = open(EventsController.PUBLIC_PATH, null, null)) {
            nextEvent(in);
            String l;
            boolean ping = false;
            long until = System.currentTimeMillis() + 3000;
            while (!ping && System.currentTimeMillis() < until && (l = in.readLine()) != null) ping = l.startsWith(":");
            assertTrue(ping, "пинг-комментарий пришёл");
        }
    }

    @Test
    void tooManyStreamsFromOneIpIs429() throws Exception {
        try (BufferedReader a = open(EventsController.PUBLIC_PATH, null, null);
                BufferedReader b = open(EventsController.PUBLIC_PATH, null, null)) {
            nextEvent(a);
            nextEvent(b);
            awaitSubscribers(2);
            HttpResponse<String> r = http.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + app.port() + EventsController.PUBLIC_PATH)).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(429, r.statusCode());
        }
    }

    @Test
    void personalStreamGetsOwnReplyOnly() throws Exception {
        try (BufferedReader alice = open(EventsController.LAUNCHER_PATH, null, "alice");
                BufferedReader anon = open(EventsController.PUBLIC_PATH, null, null)) {
            nextEvent(alice);
            nextEvent(anon);
            awaitSubscribers(2);
            hub.publishTo("alice", "reply", Map.of("ticket", 7));
            hub.publish("news", null, Map.of("id", 1));
            assertTrue(nextEvent(alice).contains("event: reply"));
            assertTrue(nextEvent(alice).contains("event: news"));
            assertTrue(nextEvent(anon).contains("event: news"), "аноним личного не видит — первым идёт news");
        }
    }

    @Test
    void launcherStreamWithoutSessionCloses() throws Exception {
        HttpResponse<String> r = http.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + app.port() + EventsController.LAUNCHER_PATH))
                        .timeout(Duration.ofSeconds(5)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals("", r.body().trim());
        assertEquals(0, hub.size());
    }
}
