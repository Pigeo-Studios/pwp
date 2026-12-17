package com.pwp.core.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AccessPolicyTest {
    static final String ME = "0f8fad5b-d9cb-469f-a165-70867728950e";
    static final String OTHER = "7c9e6679-7425-40de-944b-e07fc1f90ae7";

    @Test
    void economyAndModerationAreServerOnly() {
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/currency/add"));
        // привязка Telegram по коду из кабинета (волна 2) — только бот; код лаунчера на сайт — сессии можно
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/auth/tg/link"));
        assertFalse(AccessPolicy.serverOnly("POST", "/api/v1/launcher/web-code"));
        assertTrue(AccessPolicy.serverOnly("post", "/api/v1/xp/add"));
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v2/skins/grant"));
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v2/skins/bind"));
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v2/skins/unbind"));
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/match/save"));
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/player/ban"));
        assertTrue(AccessPolicy.serverOnly("PUT", "/api/v1/kits/faction/usa/Rifleman"));
        assertTrue(AccessPolicy.serverOnly("DELETE", "/api/v1/factions/usa/vehicles/m1a2"));
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/maps/takmachka/layouts"));
        assertTrue(AccessPolicy.serverOnly("PUT", "/api/v1/factions/usa/divisions/mech"));
        assertTrue(AccessPolicy.serverOnly("DELETE", "/api/v1/factions/usa/divisions/mech"));
        assertFalse(AccessPolicy.serverOnly("GET", "/api/v1/factions/usa/divisions"));
        // кланы: чат и заявки читают и пишут только серверы; сайт — через /public
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/clans/create"));
        assertTrue(AccessPolicy.serverOnly("GET", "/api/v1/clans/chat/5"));
        assertTrue(AccessPolicy.serverOnly("GET", "/api/v1/clans/me/00000000-0000-0000-0000-000000000001"));
        assertTrue(AccessPolicy.serverOnly("GET", "/api/v1/clans"));
        assertFalse(AccessPolicy.serverOnly("GET", "/api/v1/public/clans"));
        assertFalse(AccessPolicy.serverOnly("GET", "/api/v1/clansx"));
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/tournaments/register"));
        assertTrue(AccessPolicy.serverOnly("GET", "/api/v1/tournaments/pending"));
        assertFalse(AccessPolicy.serverOnly("GET", "/api/v1/public/tournaments"));
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/social/friends/request"));
        assertTrue(AccessPolicy.serverOnly("GET", "/api/v1/social/config"));
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/social/feed"));
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/shop/buy"));
        assertFalse(AccessPolicy.serverOnly("GET", "/api/v1/shop"));
        assertEquals("server only", AccessPolicy.denyReason("POST", "/api/v1/currency/add", "{}", ME));
    }

    @Test
    void feedbackAndFunnelAreServerOnlyQuestsReadable() {
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/feedback"));
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/feedback/7/message"));
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/metrics/events"));
        assertFalse(AccessPolicy.serverOnly("GET", "/api/v1/quests/" + ME));
        // чтение чужих заданий сессией режет сам хэндлер (ProgressController.ownOnly), политика GET не трогает
        assertNull(AccessPolicy.denyReason("GET", "/api/v1/quests/" + ME, null, ME));
    }

    @Test
    void readsAndOwnActionsAreAllowed() {
        assertFalse(AccessPolicy.serverOnly("GET", "/api/v1/kits/faction/usa/Rifleman"));
        assertFalse(AccessPolicy.serverOnly("POST", "/api/v1/currency/spend"));
        assertNull(AccessPolicy.denyReason("GET", "/api/v1/currency/" + ME, null, ME));
        assertNull(AccessPolicy.denyReason("POST", "/api/v1/cosmetics/equip", "{\"uuid\":\"" + ME + "\"}", ME));
        // uuid без дефисов и в другом регистре — тот же игрок
        assertNull(AccessPolicy.denyReason(
                "POST", "/api/v1/cosmetics/equip", "{\"uuid\":\"" + ME.replace("-", "").toUpperCase() + "\"}", ME));
        // кейсы и распыление — только через игровой сервер (выпадение и списание считает core по его запросу)
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/cases/open"));
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/cosmetics/salvage"));
        assertNull(AccessPolicy.denyReason("POST", "/api/v1/auth/logout", "{\"accessToken\":\"x\"}", ME));
        assertNull(AccessPolicy.denyReason("POST", "/api/v1/auth/logout", "not json", ME));
    }

    @Test
    void foreignUuidIsDenied() {
        assertEquals("foreign uuid",
                AccessPolicy.denyReason("POST", "/api/v1/auth/toggle-2fa", "{\"uuid\":\"" + OTHER + "\"}", ME));
        assertEquals("foreign uuid",
                AccessPolicy.denyReason("POST", "/api/v1/currency/spend", "{\"playerUuid\":\"" + OTHER + "\"}", ME));
        assertEquals("foreign uuid", AccessPolicy.denyReason("DELETE", "/api/v1/things/" + OTHER, null, ME));
        // сессия без игрока не может менять чужое
        assertEquals("foreign uuid",
                AccessPolicy.denyReason("POST", "/api/v1/cosmetics/equip", "{\"uuid\":\"" + ME + "\"}", null));
    }

    @Test
    void linkTelegramIsBotOnly() {
        // telegramId в теле присылает бот (ключ API); сессия лаунчера подставила бы любой и стала «проверенной»
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/auth/link-telegram"));
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/auth/link-telegram/"));
        assertEquals("server only", AccessPolicy.denyReason("POST", "/api/v1/auth/link-telegram",
                "{\"login\":\"me\",\"password\":\"x\",\"telegramId\":42}", ME));
        assertTrue(AccessPolicy.serverOnly("POST", "/api/v1/auth/unlink-telegram"));
    }

    @Test
    void encodedForeignUuidInPathIsDenied() {
        // Javalin раскодирует pathParam: «%30» = «0», «%2D» = «-», «%61» = «a» — тот же чужой uuid
        String enc0 = "/api/v1/things/%37" + OTHER.substring(1);
        String encDash = "/api/v1/things/" + OTHER.replaceFirst("-", "%2D");
        String encHex = "/api/v1/things/" + OTHER.replace("e", "%65");
        assertEquals("foreign uuid", AccessPolicy.denyReason("POST", enc0, null, ME));
        assertEquals("foreign uuid", AccessPolicy.denyReason("DELETE", encDash, null, ME));
        assertEquals("foreign uuid", AccessPolicy.denyReason("POST", encHex, null, ME));
        // чтение: кошелёк чужого в кодировке — тоже отказ; публичный вид — можно
        assertEquals("foreign uuid",
                AccessPolicy.denyReason("GET", "/api/v1/currency/" + OTHER.replace("7c9e", "%37c9e"), null, ME));
        assertEquals("foreign uuid",
                AccessPolicy.denyReason("GET", "/api/v1/xp/" + OTHER.replace("-", "%2d"), null, ME));
        assertNull(AccessPolicy.denyReason("GET", "/api/v1/player/" + OTHER.replace("-", "%2D"), null, ME));
        // свой uuid в кодировке — можно
        assertNull(AccessPolicy.denyReason("GET", "/api/v1/xp/" + ME.replace("-", "%2D"), null, ME));
        assertNull(AccessPolicy.denyReason("POST", "/api/v1/things/" + ME.replace("0f8f", "%30f8f"), null, ME));
        // мягкая форма UUID.fromString (без ведущих нулей) регэкспу не видна — ловит разбор сегмента
        assertEquals("foreign uuid",
                AccessPolicy.denyReason("POST", "/api/v1/things/f8fad5b-d9cb-469f-a165-70867728950e", null, OTHER));
        assertEquals("foreign uuid",
                AccessPolicy.denyReason("GET", "/api/v1/xp/%2Bf8fad5b-d9cb-469f-a165-70867728950e", null, OTHER));
        // битая кодировка — отказ, а не пропуск
        assertEquals("bad path", AccessPolicy.denyReason("POST", "/api/v1/things/%zz", null, ME));
        // сегмент с дефисами, но не uuid — как раньше
        assertNull(AccessPolicy.denyReason("POST", "/api/v1/kits/x-y-z-w-q", null, ME));
    }

    @Test
    void sessionReadsAreWhitelisted() {
        // лаунчер: свои пути, публичное API, справочники
        assertNull(AccessPolicy.denyReason("GET", "/api/v1/launcher/progress", null, ME));
        assertNull(AccessPolicy.denyReason("GET", "/api/v1/launcher/events", null, ME));
        assertNull(AccessPolicy.denyReason("GET", "/api/v1/public/news", null, ME));
        assertNull(AccessPolicy.denyReason("GET", "/api/v1/health", null, ME));
        assertNull(AccessPolicy.denyReason("GET", "/api/v1/kits/faction/usa/Rifleman", null, ME));
        assertNull(AccessPolicy.denyReason("GET", "/api/v1/leaderboard", null, ME));
        // публичный вид другого игрока — можно; его кошелёк, XP, инвентарь, задания — нет
        assertNull(AccessPolicy.denyReason("GET", "/api/v1/player/" + OTHER, null, ME));
        assertNull(AccessPolicy.denyReason("GET", "/api/v1/player/" + OTHER + "/rank", null, ME));
        assertNull(AccessPolicy.denyReason("GET", "/api/v2/skins/equipped/" + OTHER, null, ME));
        assertEquals("foreign uuid", AccessPolicy.denyReason("GET", "/api/v1/currency/" + OTHER, null, ME));
        assertEquals("foreign uuid", AccessPolicy.denyReason("GET", "/api/v1/xp/" + OTHER, null, ME));
        assertEquals("foreign uuid", AccessPolicy.denyReason("GET", "/api/v1/cosmetics/" + OTHER, null, ME));
        assertEquals("foreign uuid", AccessPolicy.denyReason("GET", "/api/v2/skins/owned/" + OTHER, null, ME));
        assertNull(AccessPolicy.denyReason("GET", "/api/v1/xp/" + ME, null, ME));
        // бот и серверы: профиль по Telegram, привязки Discord, муты, адреса серверов
        assertEquals("server only", AccessPolicy.denyReason("GET", "/api/v1/auth/profile-by-tg", null, ME));
        // профиль по uuid из query (логин, роль, почта) и доверие IP по Telegram — не сессии (аудит 12.2026)
        assertEquals("server only", AccessPolicy.denyReason("GET", "/api/v1/auth/profile", null, ME));
        assertEquals("server only", AccessPolicy.denyReason("POST", "/api/v1/auth/confirm-login", "{}", ME));
        assertEquals("server only", AccessPolicy.denyReason("POST", "/api/v1/launcher/ban-check", "{}", ME));
        assertEquals("server only", AccessPolicy.denyReason("GET", "/api/v1/discord/by-uuid/" + ME, null, ME));
        assertEquals("server only", AccessPolicy.denyReason("GET", "/api/v1/voicemutes", null, ME));
        assertEquals("server only", AccessPolicy.denyReason("GET", "/api/v1/network/status", null, ME));
        // неизвестное чтение — закрыто по умолчанию
        assertEquals("session read not allowed", AccessPolicy.denyReason("GET", "/api/v1/something/new", null, ME));
        assertNull(AccessPolicy.denyReason("OPTIONS", "/api/v1/something/new", null, ME));
    }
}
