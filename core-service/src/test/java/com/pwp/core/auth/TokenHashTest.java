package com.pwp.core.auth;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Токены в БД — SHA-256 (проверка безопасности 13.12): известный вектор, длина под колонку, null. */
class TokenHashTest {
    @Test
    void knownVectorAndColumnWidth() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", TokenHash.of("abc"));
        // auth_tokens.token — VARCHAR(64), sessions.* — VARCHAR(128)
        assertEquals(64, TokenHash.of(PlayerRepositoryTokens.sample()).length());
        assertNull(TokenHash.of(null));
    }

    @Test
    void sameTokenSameHashDifferentTokenDifferentHash() {
        String t = PlayerRepositoryTokens.sample();
        assertEquals(TokenHash.of(t), TokenHash.of(t));
        assertNotEquals(TokenHash.of(t), TokenHash.of(t + "x"));
        assertNotEquals(t, TokenHash.of(t));
    }

    /** Токен того же вида, что выдаёт core. */
    static final class PlayerRepositoryTokens {
        static String sample() {
            return com.pwp.core.db.PlayerRepository.generateTokenPart();
        }
    }
}
