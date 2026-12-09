package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.javalin.Javalin;
import io.javalin.http.UnauthorizedResponse;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;

class ApiErrorsTest {
    @Test
    void apiErrorsShareOneEnvelope() throws Exception {
        Javalin app = Javalin.create(cfg -> {
            cfg.showJavalinBanner = false;
            GsonMapper.apply(cfg);
        });
        ApiErrors.install(app);
        app.get("/api/v1/denied", ctx -> {
            throw new UnauthorizedResponse("Access denied: expired request");
        });
        app.get("/api/v1/boom", ctx -> {
            throw new IllegalStateException("SELECT * FROM secret_table");
        });
        app.get("/site/boom", ctx -> {
            throw new IllegalStateException("x");
        });
        app.start(0);
        try {
            HttpClient http = HttpClient.newHttpClient();
            String base = "http://127.0.0.1:" + app.port();
            HttpResponse<String> denied = get(http, base + "/api/v1/denied");
            assertEquals(401, denied.statusCode());
            assertTrue(denied.body().contains("\"success\":false"), denied.body());
            assertTrue(denied.body().contains("expired request"), "лаунчер ищет эту подстроку: " + denied.body());

            HttpResponse<String> boom = get(http, base + "/api/v1/boom");
            assertEquals(500, boom.statusCode());
            assertTrue(boom.body().contains("internal error"), boom.body());
            assertFalse(boom.body().contains("secret_table"), "текст исключения не уходит клиенту");

            assertEquals(500, get(http, base + "/site/boom").statusCode());
        } finally {
            app.stop();
        }
    }

    private static HttpResponse<String> get(HttpClient http, String url) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(url)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }
}
