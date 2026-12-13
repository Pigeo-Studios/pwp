package com.pwp.api.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Защита регистрации от ботов без внешней капчи: задача «proof of work». Core выдаёт подписанную задачу, клиент
 * (сайт — скрипт страницы, лаунчер — Rust) подбирает число {@code nonce}, чтобы SHA-256 от {@code salt:nonce}
 * начинался с {@code bits} нулевых бит; человек этого не видит (доли секунды, пока заполняет форму), а массовая
 * регистрация скриптом стоит процессорного времени на каждый аккаунт. Не замена лимитам по IP и устройству
 * ({@link AccountLimits}) — дополнение к ним: задача отсекает простые скрипты, лимиты — остальное.
 *
 * <p>Почему не reCAPTCHA/hCaptcha/Turnstile: сторонний скрипт и передача данных игрока чужому сервису, в лаунчере
 * (страница {@code tauri://}) виджеты не работают по домену, часть игроков — из России, где доступ к ним ненадёжен.
 *
 * <p>Задача: {@code <выдана мс>.<bits>.<salt>.<подпись>}, подпись — HMAC-SHA256 ключом core (ключ живёт в памяти,
 * перезапуск core гасит выданные задачи). Задача живёт {@link #TTL_MS} и решается один раз ({@link Spent}).
 */
public final class RegistrationPow {
    private RegistrationPow() {}

    /**
     * 2^20 ≈ миллион хэшей в среднем: скрипт сайта на ПК — около 0,35 с (замер Node 13.12), телефон — несколько
     * секунд, лаунчер (Rust) — доли секунды; считается в фоне, пока игрок заполняет форму.
     */
    public static final int DEFAULT_BITS = 20;
    /** Больше — телефон считает минуты; настройка выше обрезается. */
    public static final int MAX_BITS = 24;

    public static final long TTL_MS = 10 * 60_000L;
    /** Часы клиента и core тут ни при чём (время выдачи пишет core), запас — на смену часов сервера. */
    private static final long SKEW_MS = 60_000L;

    /** Коды отказа (сайт и лаунчер переводят игроку; на любой — взять новую задачу и решить заново). */
    public static final String REQUIRED = "challenge_required";

    public static final String INVALID = "challenge_invalid";
    public static final String EXPIRED = "challenge_expired";
    public static final String USED = "challenge_used";
    public static final String UNSOLVED = "challenge_unsolved";

    /** Выданная задача: {@code token} вернуть с ответом, {@code salt} и {@code bits} — что считать. */
    public record Challenge(String token, String salt, int bits, long expiresAt) {}

    /** @param saltBytes случайные байты соли (core — SecureRandom, 16 байт) */
    public static Challenge issue(byte[] key, long now, int bits, byte[] saltBytes) {
        int b = clampBits(bits);
        String salt = B64.encodeToString(saltBytes);
        String body = now + "." + b + "." + salt;
        return new Challenge(body + "." + sign(key, body), salt, b, now + TTL_MS);
    }

    public static int clampBits(int bits) {
        return Math.max(0, Math.min(MAX_BITS, bits));
    }

    /**
     * Проверить решение (одноразовость — отдельно, {@link Spent}).
     *
     * @param minBits сколько бит требует core сейчас: задача, выданная до повышения настройки, — недействительна
     * @return null — решено, иначе код отказа
     */
    public static String check(byte[] key, String token, String nonce, long now, int minBits) {
        if (token == null || token.isEmpty()) return REQUIRED;
        if (token.length() > 200) return INVALID;
        String[] p = token.split("\\.", -1);
        if (p.length != 4) return INVALID;
        String body = p[0] + "." + p[1] + "." + p[2];
        if (!MessageDigest.isEqual(
                sign(key, body).getBytes(StandardCharsets.US_ASCII), p[3].getBytes(StandardCharsets.US_ASCII))) {
            return INVALID;
        }
        long issued;
        int bits;
        try {
            issued = Long.parseLong(p[0]);
            bits = Integer.parseInt(p[1]);
        } catch (NumberFormatException e) {
            return INVALID; // подпись сошлась, а числа нет — ключ не наш; так не бывает, но и пропускать нечего
        }
        if (issued > now + SKEW_MS) return INVALID;
        if (now - issued > TTL_MS) return EXPIRED;
        if (bits < clampBits(minBits)) return INVALID;
        if (!nonceShapeOk(nonce)) return UNSOLVED;
        return leadingZeroBits(sha256(p[2] + ":" + nonce)) >= bits ? null : UNSOLVED;
    }

    /** Соль из задачи (ключ одноразовости); null — не по форме. */
    public static String saltOf(String token) {
        if (token == null) return null;
        String[] p = token.split("\\.", -1);
        return p.length == 4 ? p[2] : null;
    }

    /** Решить перебором — для тестов и как образец клиентам (сайт и лаунчер делают то же). */
    public static String solve(String salt, int bits) {
        for (long n = 0; ; n++) {
            if (leadingZeroBits(sha256(salt + ":" + n)) >= bits) return Long.toString(n);
        }
    }

    public static int leadingZeroBits(byte[] h) {
        int n = 0;
        for (byte b : h) {
            if (b == 0) {
                n += 8;
                continue;
            }
            return n + Integer.numberOfLeadingZeros(b & 0xFF) - 24;
        }
        return n;
    }

    private static boolean nonceShapeOk(String nonce) {
        if (nonce == null || nonce.isEmpty() || nonce.length() > 15) return false;
        for (int i = 0; i < nonce.length(); i++) {
            char c = nonce.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();

    private static String sign(byte[] key, String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return B64.encodeToString(mac.doFinal(body.getBytes(StandardCharsets.US_ASCII)));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 недоступен", e);
        }
    }

    static byte[] sha256(String s) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 недоступен", e);
        }
    }

    /**
     * Решённые задачи — до конца их срока, чтобы одно решение не завело два аккаунта. Размер ограничен: при
     * переполнении вытесняются самые старые (их срок кончится первым).
     */
    public static final class Spent {
        private final int max;
        private final LinkedHashMap<String, Long> until = new LinkedHashMap<>();

        public Spent(int max) {
            this.max = max;
        }

        /** @return true — задача потрачена сейчас; false — уже была потрачена */
        public synchronized boolean spend(String salt, long now) {
            purge(now);
            if (until.containsKey(salt)) return false;
            if (until.size() >= max) {
                Iterator<String> it = until.keySet().iterator();
                it.next();
                it.remove();
            }
            until.put(salt, now + TTL_MS + SKEW_MS);
            return true;
        }

        public synchronized int size() {
            return until.size();
        }

        private void purge(long now) {
            Iterator<Map.Entry<String, Long>> it = until.entrySet().iterator();
            while (it.hasNext()) {
                if (it.next().getValue() > now) break; // порядок вставки = порядок срока
                it.remove();
            }
        }
    }
}
