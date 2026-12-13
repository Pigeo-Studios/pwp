package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.core.auth.AccessPolicy;
import com.pwp.core.auth.AuthMiddleware;
import com.pwp.core.model.Player;
import com.pwp.core.social.PartyHub;
import com.pwp.core.social.PartyHubTestAccess;
import io.javalin.Javalin;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Пати в core (волна 3Б, H): приглашение из лаунчера/сайта, принятие с другого клиента (игра), выход лидера, чужой
 * uuid в теле кабинета не работает, маршруты сервера — только по ключу.
 */
class PartyCoreTest {
    static final String A = "aaaaaaaa-0000-0000-0000-00000000000a";
    static final String B = "aaaaaaaa-0000-0000-0000-00000000000b";
    static final String C = "aaaaaaaa-0000-0000-0000-00000000000c";
    static final Map<String, String> NICK = Map.of(A, "Alpha", B, "Bravo", C, "Charlie");

    Javalin app;
    HttpClient http = HttpClient.newHttpClient();
    String base;
    PartyController.Players oldPlayers;
    String blocked = "";
    String closed = "";
    PartyController.ClanTag oldClanTag;

    @BeforeEach
    void start() {
        PartyHubTestAccess.reset();
        PartyHub.store = null;
        PartyHub.lookup = name -> NICK.entrySet().stream()
                .filter(e -> e.getValue().equalsIgnoreCase(name))
                .findFirst()
                .map(e -> new String[] {e.getKey(), e.getValue()})
                .orElse(null);
        PartyHub.blocks = (a, b) -> blocked.equals(a + b) || blocked.equals(b + a);
        PartyHub.gate = (a, t) -> closed.equals(t) ? com.pwp.api.social.Privacy.DENY : null;
        oldPlayers = PartyController.players;
        oldClanTag = PartyController.clanTag;
        PartyController.players = uuid -> {
            if (!NICK.containsKey(uuid)) return null;
            Player p = new Player();
            p.uuid = uuid;
            p.nickname = NICK.get(uuid);
            return p;
        };
        // все трое «в сети»: B и C — в лаунчере/на сайте, A — лобби назвало сам
        com.pwp.core.social.Presence.appOpen(B, com.pwp.core.social.Presence.App.LAUNCHER);
        com.pwp.core.social.Presence.appOpen(C, com.pwp.core.social.Presence.App.SITE);
        app = Javalin.create(c -> {
            c.showJavalinBanner = false;
            GsonMapper.apply(c);
        });
        ApiErrors.install(app);
        // вместо веб-сессии: заголовок теста — чья сессия
        app.before("/api/v1/me/*", ctx -> {
            ctx.attribute(AuthMiddleware.AUTH_KIND, "web");
            ctx.attribute(AuthMiddleware.SESSION_UUID, ctx.header("X-Test-Uuid"));
        });
        // сессия лаунчера (волна 3Б K): тот же заголовок теста
        app.before("/api/v1/launcher/*", ctx -> ctx.attribute(AuthMiddleware.SESSION_UUID, ctx.header("X-Test-Uuid")));
        PartyController.routes(app);
        app.start(0);
        base = "http://127.0.0.1:" + app.port();
    }

    @AfterEach
    void stop() {
        app.stop();
        PartyController.players = oldPlayers;
        PartyController.clanTag = oldClanTag;
        PartyHub.gate = (a, t) -> null;
        com.pwp.core.social.Presence.appClose(B, com.pwp.core.social.Presence.App.LAUNCHER);
        com.pwp.core.social.Presence.appClose(C, com.pwp.core.social.Presence.App.SITE);
    }

    JsonObject post(String path, String uuid, String body) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .header("Content-Type", "application/json");
        if (uuid != null) b.header("X-Test-Uuid", uuid);
        return JsonParser.parseString(http.send(b.build(), HttpResponse.BodyHandlers.ofString()).body())
                .getAsJsonObject();
    }

    JsonObject view(String uuid) throws Exception {
        return JsonParser.parseString(http.send(
                                HttpRequest.newBuilder(URI.create(base + "/api/v1/me/party"))
                                        .header("X-Test-Uuid", uuid)
                                        .build(),
                                HttpResponse.BodyHandlers.ofString())
                        .body())
                .getAsJsonObject()
                .getAsJsonObject("data");
    }

    static boolean ok(JsonObject r) {
        return r.get("success").getAsBoolean();
    }

    @Test
    void inviteFromSiteAcceptInGameLeaderLeaves() throws Exception {
        // лобби назвало A своим — он «в лобби»
        post("/api/v1/party/state", null, "{\"present\":[\"" + A + "\"],\"since\":-1}");
        // B в лаунчере зовёт C по нику — пати создаётся, C видит приглашение на сайте
        assertTrue(ok(post("/api/v1/me/party/invite", B, "{\"name\":\"charlie\"}")));
        JsonObject inv = view(C).getAsJsonObject("invite");
        assertNotNull(inv);
        assertEquals("Bravo", inv.get("from").getAsString());
        // B зовёт A; A принимает из игры (действие сервера)
        assertTrue(ok(post("/api/v1/me/party/invite", B, "{\"name\":\"Alpha\"}")));
        assertTrue(ok(post("/api/v1/party/action", null,
                "{\"actor\":\"" + A + "\",\"actorName\":\"Alpha\",\"action\":\"answer\",\"accept\":true}")));
        JsonObject party = view(B).getAsJsonObject("party");
        assertEquals(2, party.getAsJsonArray("members").size());
        assertTrue(party.get("leader").getAsBoolean());
        // зеркало лобби получает тот же состав
        JsonObject snap = post("/api/v1/party/state", null, "{\"present\":[],\"since\":-1}").getAsJsonObject("data");
        assertEquals(1, snap.getAsJsonArray("parties").size());
        int rev = snap.get("revision").getAsInt();
        assertFalse(post("/api/v1/party/state", null, "{\"since\":" + rev + "}")
                .getAsJsonObject("data")
                .has("parties"));
        // лидер B выходит — лидером становится A
        assertTrue(ok(post("/api/v1/me/party/leave", B, "{}")));
        assertNull(view(B).get("party"));
        assertTrue(view(A).getAsJsonObject("party").get("leader").getAsBoolean());
    }

    @Test
    void foreignUuidInBodyIsIgnoredAndBotFlagOnlyFromServer() throws Exception {
        assertTrue(ok(post("/api/v1/me/party/create", B, "{\"actor\":\"" + C + "\"}")));
        assertNotNull(view(B).get("party"));
        assertNull(view(C).get("party")); // пати у владельца сессии, не у того, кто в теле
        // кабинет не зовёт по uuid мимо базы
        JsonObject r = post("/api/v1/me/party/invite", B, "{\"target\":\"aaaaaaaa-0000-0000-0000-0000000000ff\"}");
        assertFalse(ok(r));
        assertEquals("offline", r.get("error").getAsString());
        // неизвестное действие
        assertEquals("unknown", post("/api/v1/me/party/explode", B, "{}").get("error").getAsString());
    }

    @Test
    void blockedFriendCannotBeInvitedAndOfflineIsDenied() throws Exception {
        blocked = B + C;
        assertEquals("blocked", post("/api/v1/me/party/invite", B, "{\"name\":\"Charlie\"}").get("error").getAsString());
        // A не в сети нигде
        assertEquals("offline", post("/api/v1/me/party/invite", B, "{\"name\":\"Alpha\"}").get("error").getAsString());
    }

    @Test
    void privacyClosesInvites() throws Exception {
        // C закрыл приглашения в пати (Privacy.PARTY_INVITES) — отказ с причиной, приглашения нет
        closed = C;
        assertEquals("privacy", post("/api/v1/me/party/invite", B, "{\"name\":\"Charlie\"}").get("error").getAsString());
        closed = "";
        assertTrue(ok(post("/api/v1/me/party/invite", B, "{\"name\":\"Charlie\"}")));
    }

    @Test
    void serverRoutesNeedKey() {
        assertNotNull(AccessPolicy.denyReason("POST", "/api/v1/party/state", null, B));
        assertNotNull(AccessPolicy.denyReason("POST", "/api/v1/party/action", null, B));
    }

    @Test
    void launcherAndSiteShareOneParty() throws Exception {
        // B зовёт C из лаунчера, C принимает на сайте; лаунчер B видит C в составе
        assertTrue(ok(post("/api/v1/launcher/social/party/invite", B, "{\"name\":\"Charlie\"}")));
        assertTrue(ok(post("/api/v1/me/party/answer", C, "{\"accept\":true}")));
        JsonObject v = JsonParser.parseString(http.send(
                                HttpRequest.newBuilder(URI.create(base + "/api/v1/launcher/social/party"))
                                        .header("X-Test-Uuid", B)
                                        .build(),
                                HttpResponse.BodyHandlers.ofString())
                        .body())
                .getAsJsonObject()
                .getAsJsonObject("data");
        assertEquals(2, v.getAsJsonObject("party").getAsJsonArray("members").size());
        // без сессии лаунчера — отказ
        assertFalse(ok(post("/api/v1/launcher/social/party/leave", null, "{}")));
    }

    @Test
    void lookingForPartyShowsToOthersAndDropsInParty() throws Exception {
        PartyController.clanTag = uuid -> B.equals(uuid) ? "ABC" : "";
        // C (сайт) включает «Ищу пати» — чужой видит только «в сети» и флаг, без пати
        assertTrue(ok(post("/api/v1/me/party/lfg", C, "{\"on\":true}")));
        assertTrue(view(C).get("lfg").getAsBoolean());
        java.util.Map<String, Object> other = new java.util.HashMap<>();
        com.pwp.core.social.Presence.put(other, C, com.pwp.api.social.WhereNow.Viewer.OTHER, System.currentTimeMillis());
        assertEquals("ONLINE", other.get("status"));
        assertEquals(true, other.get("lfg"));
        assertFalse(other.containsKey("partySize"));
        // B (лаунчер) зовёт C, C принимает — флаг снят сам; свой статус B — с пати, тегом клана и без стороны
        assertTrue(ok(post("/api/v1/launcher/social/party/invite", B, "{\"name\":\"Charlie\"}")));
        assertTrue(ok(post("/api/v1/me/party/answer", C, "{\"accept\":true}")));
        assertFalse(view(C).get("lfg").getAsBoolean());
        JsonObject st = JsonParser.parseString(http.send(
                                HttpRequest.newBuilder(URI.create(base + "/api/v1/launcher/social/status"))
                                        .header("X-Test-Uuid", B)
                                        .build(),
                                HttpResponse.BodyHandlers.ofString())
                        .body())
                .getAsJsonObject()
                .getAsJsonObject("data");
        assertEquals("LAUNCHER", st.get("status").getAsString());
        assertEquals("ABC", st.get("clan").getAsString());
        assertEquals(2, st.get("partySize").getAsInt());
        assertTrue(st.get("partyId").getAsString().matches("[0-9a-f]{16}"));
        assertFalse(st.has("server") || st.has("faction") || st.has("team"));
        // в пати «Ищу пати» не включить
        assertEquals("already_in_party", post("/api/v1/me/party/lfg", C, "{\"on\":true}").get("error").getAsString());
    }

    @Test
    void launcherSessionCannotReachForeignUuid() {
        // история ЛС лаунчера — собеседник в query; в пути чужой uuid сессии не дают; чужой uuid в теле — тоже
        assertNull(AccessPolicy.denyReason("GET", "/api/v1/launcher/social/dm", null, B));
        assertEquals("foreign uuid", AccessPolicy.denyReason("GET", "/api/v1/launcher/social/dm/" + C, null, B));
        assertEquals("foreign uuid",
                AccessPolicy.denyReason("POST", "/api/v1/launcher/social/party/leave", "{\"uuid\":\"" + C + "\"}", B));
        assertNull(AccessPolicy.denyReason("POST", "/api/v1/launcher/social/dm", "{\"to\":\"" + C + "\",\"text\":\"hi\"}", B));
    }
}
