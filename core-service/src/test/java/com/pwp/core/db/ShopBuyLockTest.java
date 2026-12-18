package com.pwp.core.db;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * Покупка за Coins дважды разом не выдаёт предмет дважды: первым в транзакции — блокировка кошелька
 * ({@code FOR UPDATE}), до проверки «уже есть». Иначе обе покупки проходили проверку владения и списывали дважды.
 */
class ShopBuyLockTest {

    @Test
    void walletLockedBeforeOwnershipCheck() throws IOException {
        assertTrue(ShopRepository.LOCK_WALLET_SQL.endsWith("FOR UPDATE"));
        String src = Files.readString(
                Path.of("src/main/java/com/pwp/core/db/ShopRepository.java"), StandardCharsets.UTF_8);
        int buy = src.indexOf("public static BuyResult buyWithCoins");
        int lock = src.indexOf("lockWallet(c, uuid);", buy);
        int firstRead = src.indexOf("SELECT * FROM shop_items", buy);
        int owned = src.indexOf("SELECT 1 FROM player_cosmetics", buy);
        assertTrue(buy > 0 && lock > buy, "блокировка в buyWithCoins");
        assertTrue(lock < firstRead && lock < owned, "блокировка — до первого чтения");
    }
}
