package com.pwp.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.core.model.CosmeticItem;
import com.pwp.core.model.Player;
import com.pwp.core.model.PlayerProfile;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Чужой профиль сессии: видно то же, что в игре; Coins, логин, донат, причина бана и инвентарь — нет. */
class PlayerPublicViewTest {
    @Test
    void hidesPrivateFields() {
        Player p = new Player();
        p.uuid = "u1";
        p.nickname = "Ivan";
        p.accountId = 42;
        p.login = "ivan_login";
        p.donateTier = "gold";
        p.banReason = "aimbot signature 0x1f";
        p.bannedUntil = "2027-01-01";
        p.isBanned = true;
        CosmeticItem worn = new CosmeticItem();
        worn.equipped = true;
        CosmeticItem stash = new CosmeticItem();
        PlayerProfile full = new PlayerProfile();
        full.player = p;
        full.coins = 99_999;
        full.totalEarned = 5;
        full.level = 17;
        full.cosmetics = List.of(worn, stash);

        PlayerProfile v = PlayerController.publicView(full);

        assertEquals("Ivan", v.player.nickname);
        assertEquals("u1", v.player.uuid);
        assertTrue(v.player.isBanned);
        assertEquals(17, v.level);
        assertEquals(0, v.coins);
        assertEquals(0, v.totalEarned);
        assertEquals(0, v.player.accountId);
        assertNull(v.player.login);
        assertNull(v.player.donateTier);
        assertNull(v.player.banReason);
        assertNull(v.player.bannedUntil);
        assertEquals(List.of(worn), v.cosmetics);
    }
}
