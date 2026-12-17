package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.core.auth.AccessPolicy;
import io.javalin.Javalin;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** {@code /api/v2/skins/bind}: только сервер, формат тега и скина, привязать можно только свой скин. */
class SkinBindTest {
    static final String P = "aaaaaaaa-0000-0000-0000-000000000009";

    Javalin app;
    final HttpClient http = HttpClient.newHttpClient();
    String base;
    final Map<String, String> bound = new HashMap<>();
    final Set<String> owned = Set.of(P + "|ak_gold");
    SkinV2Controller.Store old;

    @BeforeEach
    void start() {
        old = SkinV2Controller.store;
        SkinV2Controller.store = new SkinV2Controller.Store() {
            @Override
            public boolean owns(String uuid, String skinId) {
                return owned.contains(uuid + "|" + skinId);
            }

            @Override
            public void bind(String uuid, String weaponTag, String skinId) {
                bound.put(uuid + "|" + weaponTag, skinId);
            }

            @Override
            public void unbind(String uuid, String weaponTag) {
                bound.remove(uuid + "|" + weaponTag);
            }
        };
        app = Javalin.create(c -> {
            c.showJavalinBanner = false;
            GsonMapper.apply(c);
        });
        ApiErrors.install(app);
        new SkinV2Controller(app);
        app.start(0);
        base = "http://127.0.0.1:" + app.port();
    }

    @AfterEach
    void stop() {
        app.stop();
        SkinV2Controller.store = old;
    }

    private HttpResponse<String> post(String path, String body) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + path))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .header("Content-Type", "application/json")
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void sessionCannotBind() {
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v2/skins/bind"));
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v2/skins/unbind"));
    }

    @Test
    void formatIsChecked() {
        assertNull(SkinV2Controller.bindError(P, "tacz:ak47", "ak_gold", true));
        assertNull(SkinV2Controller.bindError(P, "ak47", null, false));
        assertEquals("bad uuid", SkinV2Controller.bindError("nope", "ak47", "ak_gold", true));
        // мягкая форма uuid — не та же строка, что в базе
        assertEquals("bad uuid", SkinV2Controller.bindError("+" + P.substring(1), "ak47", "x", true));
        assertEquals("uuid required", SkinV2Controller.bindError(null, "ak47", "ak_gold", true));
        assertEquals("bad weaponTag", SkinV2Controller.bindError(P, "", "ak_gold", true));
        assertEquals("bad weaponTag", SkinV2Controller.bindError(P, "a".repeat(33), "ak_gold", true));
        assertEquals("bad weaponTag", SkinV2Controller.bindError(P, "ak 47'", "ak_gold", true));
        assertEquals("bad skinId", SkinV2Controller.bindError(P, "ak47", null, true));
        assertEquals("bad skinId", SkinV2Controller.bindError(P, "ak47", "x".repeat(65), true));
        assertEquals("bad skinId", SkinV2Controller.bindError(P, "ak47", "<script>", true));
    }

    @Test
    void onlyOwnedSkinIsBound() throws Exception {
        var foreign = post("/api/v2/skins/bind", "{\"uuid\":\"" + P + "\",\"weaponTag\":\"ak47\",\"skinId\":\"m4_dragon\"}");
        assertEquals(403, foreign.statusCode());
        assertTrue(bound.isEmpty(), "чужой скин не привязан");

        var bad = post("/api/v2/skins/bind", "{\"uuid\":\"" + P + "\",\"weaponTag\":\"ak 47\",\"skinId\":\"ak_gold\"}");
        assertEquals(400, bad.statusCode());

        var ok = post("/api/v2/skins/bind", "{\"uuid\":\"" + P + "\",\"weaponTag\":\"ak47\",\"skinId\":\"ak_gold\"}");
        assertEquals(200, ok.statusCode());
        assertEquals("ak_gold", bound.get(P + "|ak47"));

        var un = post("/api/v2/skins/unbind", "{\"uuid\":\"" + P + "\",\"weaponTag\":\"ak47\"}");
        assertEquals(200, un.statusCode());
        assertTrue(bound.isEmpty());
    }
}
