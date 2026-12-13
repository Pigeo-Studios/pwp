package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.core.auth.AccessPolicy;
import io.javalin.Javalin;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Мут чата в базе (волна 3): срок как у бана, «навсегда» не по опечатке, снятие, ответ опроса, только сервер. */
class ChatMuteControllerTest {
    static final String P = "aaaaaaaa-0000-0000-0000-000000000007";

    Javalin app;
    HttpClient http = HttpClient.newHttpClient();
    String base;
    final Map<String, Long> db = new HashMap<>();
    ChatMuteController.Store old;

    @BeforeEach
    void start() {
        old = ChatMuteController.store;
        ChatMuteController.store = new ChatMuteController.Store() {
            @Override
            public void set(String uuid, long until, String reason, String by, long now) {
                db.put(uuid, until);
            }

            @Override
            public boolean clear(String uuid) {
                return db.remove(uuid) != null;
            }

            @Override
            public Map<String, Long> active(Collection<String> uuids, long now) {
                Map<String, Long> out = new HashMap<>();
                for (String u : uuids) {
                    Long until = db.get(u);
                    if (com.pwp.api.moderation.ChatMute.active(until, now)) out.put(u, until);
                }
                return out;
            }
        };
        app = Javalin.create(c -> {
            c.showJavalinBanner = false;
            GsonMapper.apply(c);
        });
        ApiErrors.install(app);
        new ChatMuteController(app);
        app.start(0);
        base = "http://127.0.0.1:" + app.port();
    }

    @AfterEach
    void stop() {
        app.stop();
        ChatMuteController.store = old;
    }

    String post(String path, String body) throws Exception {
        return http.send(
                        HttpRequest.newBuilder(URI.create(base + path))
                                .POST(HttpRequest.BodyPublishers.ofString(body))
                                .header("Content-Type", "application/json")
                                .build(),
                        HttpResponse.BodyHandlers.ofString())
                .body();
    }

    @Test
    void muteByBanDurationAndUnmute() throws Exception {
        long before = System.currentTimeMillis();
        assertTrue(post("/api/v1/chat/mute", "{\"uuid\":\"" + P + "\",\"duration\":\"30m\",\"reason\":\"мат\"}")
                .contains("\"success\":true"));
        long until = db.get(P);
        assertTrue(until >= before + 30 * 60_000L && until <= System.currentTimeMillis() + 30 * 60_000L);
        assertEquals(List.of(P), List.copyOf(ChatMuteController.activeFor(List.of(P, "other")).keySet()));
        assertTrue(post("/api/v1/chat/unmute", "{\"uuid\":\"" + P + "\"}").contains("\"removed\":true"));
        assertTrue(ChatMuteController.activeFor(List.of(P)).isEmpty());
    }

    @Test
    void permIsForeverAndTypoIsRejected() throws Exception {
        post("/api/v1/chat/mute", "{\"uuid\":\"" + P + "\",\"duration\":\"perm\"}");
        assertEquals(0L, db.get(P));
        db.clear();
        assertTrue(post("/api/v1/chat/mute", "{\"uuid\":\"" + P + "\",\"duration\":\"7x\"}").contains("bad duration"));
        assertTrue(db.isEmpty());
    }

    @Test
    void onlyServerKey() {
        assertNotNull(AccessPolicy.denyReason("POST", "/api/v1/chat/mute", null, P));
        assertNotNull(AccessPolicy.denyReason("POST", "/api/v1/chat/unmute", null, P));
    }
}
