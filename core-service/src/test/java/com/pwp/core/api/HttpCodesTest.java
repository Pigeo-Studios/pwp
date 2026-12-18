package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.javalin.Javalin;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;

/**
 * Отказы путей, которые зовёт только игровой сервер (мод читает отказ 4xx как {@code success:false} с тем же текстом):
 * неверный ввод — 400 в общем конверте, а не 200 с ошибкой и не 500 (5xx мод повторяет до конца бюджета). Проверки
 * ввода идут до базы — тест без БД.
 */
class HttpCodesTest {

    @Test
    void badInputIs400InEnvelope() throws Exception {
        Javalin app = Javalin.create(cfg -> {
            cfg.showJavalinBanner = false;
            GsonMapper.apply(cfg);
        });
        ApiErrors.install(app);
        new XpController(app);
        new CurrencyController(app);
        new ShopController(app);
        new MatchController(app);
        app.start(0);
        try {
            HttpClient http = HttpClient.newHttpClient();
            String base = "http://127.0.0.1:" + app.port();
            String uuid = "11111111-2222-3333-4444-555555555555";
            check(http, base + "/api/v1/xp/add", "{\"uuid\":\"" + uuid + "\",\"amount\":0}", "amount must be positive");
            check(http, base + "/api/v1/xp/add", "{\"amount\":5}", "uuid is required");
            check(http, base + "/api/v1/xp/add", "", "uuid is required");
            check(http, base + "/api/v1/currency/add", "{\"uuid\":\"" + uuid + "\",\"amount\":-3}", "amount must be positive");
            check(http, base + "/api/v1/currency/spend", "{\"amount\":3}", "uuid is required");
            check(http, base + "/api/v1/shop/buy", "{\"uuid\":\"x\",\"skinId\":\"a\"}", "bad request");
            check(http, base + "/api/v1/match/save", "", "match required");
            check(http, base + "/api/v1/match/save", "[1,2]", "bad json");
        } finally {
            app.stop();
        }
    }

    private static void check(HttpClient http, String url, String body, String error) throws Exception {
        HttpResponse<String> r = http.send(
                HttpRequest.newBuilder(URI.create(url)).POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(400, r.statusCode(), url + " " + body + " → " + r.body());
        assertTrue(r.body().contains("\"success\":false"), r.body());
        assertTrue(r.body().contains(error), r.body());
    }
}
