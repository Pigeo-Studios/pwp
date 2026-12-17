package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.social.ClanRules;
import com.pwp.api.social.ClanRules.Action;
import com.pwp.api.social.ClanRules.Role;
import com.pwp.core.auth.AuthMiddleware;
import com.pwp.core.auth.WebAuth;
import com.pwp.core.model.ApiResponse;
import io.javalin.Javalin;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Клан из кабинета сайта (волна 3Б, J): дело идёт тем же обработчиком, что у игры, от имени uuid сессии; права —
 * {@link ClanRules#deny} (боец не может то, что глава), чужой uuid в теле не работает, роспуск и передача главы — с
 * паролем. База не нужна: обработчики дел подменяются заглушками, которые решают тем же {@link ClanRules#deny}, что
 * {@code ClanRepository}.
 */
class ClanCabinetTest {
    static final String LEADER = "cccccccc-0000-0000-0000-0000000000a1";
    static final String MEMBER = "cccccccc-0000-0000-0000-0000000000b2";
    static final String OFFICER = "cccccccc-0000-0000-0000-0000000000c3";
    static final Map<String, Role> ROLES = Map.of(LEADER, Role.LEADER, MEMBER, Role.MEMBER, OFFICER, Role.OFFICER);

    Javalin app;
    HttpClient http = HttpClient.newHttpClient();
    String base;
    final Map<String, ClanController.Act> saved = new HashMap<>();
    final List<String> done = new ArrayList<>();

    @BeforeEach
    void start() {
        app = Javalin.create(c -> {
            c.showJavalinBanner = false;
            GsonMapper.apply(c);
        });
        ApiErrors.install(app);
        app.before("/api/v1/me/*", ctx -> {
            ctx.attribute(AuthMiddleware.AUTH_KIND, "web");
            ctx.attribute(AuthMiddleware.SESSION_UUID, ctx.header("X-Test-Uuid"));
        });
        new ClanController(app);
        saved.putAll(ClanController.ACTS);
        // заглушки дел: решение — тем же ClanRules.deny, что у ClanRepository; записать, кто и что сделал
        ClanController.ACTS.put("member", (ctx, uuid, o) -> {
            Action a = Action.valueOf(o.get("action").getAsString().toUpperCase(Locale.ROOT));
            String deny = ClanRules.deny(a, ROLES.get(uuid), ROLES.get(o.get("target").getAsString()));
            reply(ctx, deny, uuid + ":" + a);
        });
        ClanController.ACTS.put("disband", (ctx, uuid, o) -> reply(ctx, ClanRules.deny(Action.DISBAND, ROLES.get(uuid), null), uuid + ":DISBAND"));
        ClanController.ACTS.put("motd", (ctx, uuid, o) -> reply(ctx, ClanRules.deny(Action.SET_MOTD, ROLES.get(uuid), null), uuid + ":MOTD"));
        ClanController.cabinet(app, WebAuth::uuid, (ctx, uuid, o) -> {
            boolean ok = o.has("password") && "верный".equals(o.get("password").getAsString());
            if (!ok) ctx.json(ApiResponse.error("password required"));
            return ok;
        });
        app.start(0);
        base = "http://127.0.0.1:" + app.port();
    }

    void reply(io.javalin.http.Context ctx, String deny, String what) {
        if (deny != null) {
            ctx.json(ApiResponse.error(deny));
            return;
        }
        done.add(what);
        ctx.json(ApiResponse.ok(Map.of()));
    }

    @AfterEach
    void stop() {
        app.stop();
        ClanController.ACTS.putAll(saved);
    }

    JsonObject post(String path, String uuid, String body) throws Exception {
        HttpRequest r = HttpRequest.newBuilder(URI.create(base + path))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .header("Content-Type", "application/json")
                .header("X-Test-Uuid", uuid)
                .build();
        return JsonParser.parseString(http.send(r, HttpResponse.BodyHandlers.ofString()).body()).getAsJsonObject();
    }

    static boolean ok(JsonObject r) {
        return r.get("success").getAsBoolean();
    }

    @Test
    void memberCannotWhatLeaderCan() throws Exception {
        String kick = "{\"action\":\"kick\",\"target\":\"" + OFFICER + "\"}";
        JsonObject r = post("/api/v1/me/clan/member", MEMBER, kick);
        assertFalse(ok(r));
        assertEquals(ClanRules.deny(Action.KICK, Role.MEMBER, Role.OFFICER), r.get("error").getAsString());
        assertFalse(ok(post("/api/v1/me/clan/motd", MEMBER, "{\"text\":\"сбор\"}")));
        assertTrue(ok(post("/api/v1/me/clan/member", LEADER, kick)));
        assertTrue(ok(post("/api/v1/me/clan/motd", LEADER, "{\"text\":\"сбор\"}")));
        assertEquals(List.of(LEADER + ":KICK", LEADER + ":MOTD"), done);
    }

    @Test
    void foreignUuidInBodyIgnored() throws Exception {
        // боец подставляет uuid главы в тело — дело всё равно от его сессии, и права бойца
        JsonObject r = post(
                "/api/v1/me/clan/member",
                MEMBER,
                "{\"uuid\":\"" + LEADER + "\",\"action\":\"kick\",\"target\":\"" + OFFICER + "\"}");
        assertFalse(ok(r));
        assertTrue(done.isEmpty());
    }

    @Test
    void dangerousNeedsPassword() throws Exception {
        assertEquals("password required", post("/api/v1/me/clan/disband", LEADER, "{}").get("error").getAsString());
        String transfer = "{\"action\":\"transfer\",\"target\":\"" + OFFICER + "\"";
        assertFalse(ok(post("/api/v1/me/clan/member", LEADER, transfer + "}")));
        assertFalse(ok(post("/api/v1/me/clan/member", LEADER, transfer + ",\"password\":\"нет\"}")));
        assertTrue(done.isEmpty());
        assertTrue(ok(post("/api/v1/me/clan/member", LEADER, transfer + ",\"password\":\"верный\"}")));
        assertTrue(ok(post("/api/v1/me/clan/disband", LEADER, "{\"password\":\"верный\"}")));
        // пароль не делает бойца главой
        assertFalse(ok(post("/api/v1/me/clan/disband", MEMBER, "{\"password\":\"верный\"}")));
        assertEquals(List.of(LEADER + ":TRANSFER", LEADER + ":DISBAND"), done);
    }

    @Test
    void adminDisbandByTagNeedsAdminLevel() throws Exception {
        // роспуск по тегу — тот же уровень, что op=disband в clans/action: модератору отказ до любых запросов к базе
        // (уровень без сессии — поле level, как у игрового сервера; не прислан — модератор)
        assertEquals(
                "no_permission",
                post("/api/v1/admin/clans/disband", LEADER, "{\"tag\":\"ABC\",\"level\":\"MODERATOR\"}")
                        .get("error")
                        .getAsString());
        assertEquals(
                "no_permission",
                post("/api/v1/admin/clans/disband", LEADER, "{\"tag\":\"ABC\"}").get("error").getAsString());
    }

    @Test
    void cabinetHasNoChallengesOrDiscord() throws Exception {
        HttpRequest r = HttpRequest.newBuilder(URI.create(base + "/api/v1/me/clan/challenge"))
                .POST(HttpRequest.BodyPublishers.ofString("{}"))
                .header("X-Test-Uuid", LEADER)
                .build();
        assertEquals(404, http.send(r, HttpResponse.BodyHandlers.ofString()).statusCode());
    }

    @Test
    void lookCatalogLocksByLevel() {
        com.pwp.api.social.SocialConfig cfg = com.pwp.core.db.SocialConfigStore.get();
        Map<String, Object> low = ClanController.lookCatalog(1, cfg);
        Map<String, Object> top = ClanController.lookCatalog(com.pwp.api.social.ClanLevels.MAX_LEVEL, cfg);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> s1 = (List<Map<String, Object>>) low.get("symbols");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> s10 = (List<Map<String, Object>>) top.get("symbols");
        long open1 = s1.stream().filter(x -> (Boolean) x.get("open")).count();
        assertEquals(com.pwp.api.social.ClanEmblem.symbolsUnlocked(1, cfg), (int) open1);
        assertTrue(s10.stream().allMatch(x -> (Boolean) x.get("open")));
        assertEquals(com.pwp.api.social.ClanEmblem.SYMBOLS.get(0), s1.get(0).get("id"));
    }
}
