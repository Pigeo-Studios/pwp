package com.pwp.core.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Токены входа в БД — только SHA-256 (проверка безопасности 13.12): дамп или бэкап базы раньше давал все живые входы
 * лаунчера и игры, в том числе персонала. Токены случайные (256+ бит), соль не нужна; в базу и в запросы уходит только
 * {@link #of}. Касается {@code sessions.token/access_token/refresh_token} и {@code auth_tokens.token};
 * {@code hmac_secret} и {@code session_key} нужны core для проверки подписи и хранятся как есть.
 */
public final class TokenHash {
    private TokenHash() {}

    /** 64 hex-символа; null — null. */
    public static String of(String token) {
        if (token == null) return null;
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(64);
            for (byte b : d) sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 недоступен", e);
        }
    }
}
