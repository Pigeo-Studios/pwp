package com.pwp.core.model;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.core.api.GsonMapper;
import org.junit.jupiter.api.Test;

/** Профиль игрока открыт любой сессии лаунчера: секреты аккаунта в JSON не уходят ни при каком ответе. */
class PlayerJsonTest {

    @Test
    void secretsNeverSerialized() {
        Player p = new Player();
        p.uuid = "0f8fad5b-d9cb-469f-a165-70867728950e";
        p.nickname = "Grom";
        p.email = "secret-mail@example.com";
        p.passwordHash = "$2a$10$hashhashhash";
        p.telegramId = 123456789L;
        p.hwid = "HWID-SECRET";
        p.lastIp = "203.0.113.7";
        p.launcher2faEnabled = true;

        PlayerProfile profile = new PlayerProfile();
        profile.player = p;
        String json = new GsonMapper().toJsonString(ApiResponse.ok(profile), ApiResponse.class);

        assertTrue(json.contains("Grom"), json);
        assertTrue(json.contains(p.uuid), json);
        for (String secret : new String[] {
            "secret-mail", "hashhash", "123456789", "HWID-SECRET", "203.0.113.7",
            "passwordHash", "email", "hwid", "lastIp", "telegramId", "launcher2faEnabled"
        }) {
            assertFalse(json.contains(secret), "в JSON профиля утекло: " + secret);
        }
    }
}
