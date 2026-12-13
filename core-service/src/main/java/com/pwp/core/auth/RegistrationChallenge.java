package com.pwp.core.auth;

import com.google.gson.JsonObject;
import com.pwp.api.security.RegistrationPow;
import com.pwp.core.CoreApplication;
import java.security.SecureRandom;

/**
 * Задача «proof of work» открытой регистрации ({@link RegistrationPow}): выдаёт {@code GET /api/v1/account/challenge},
 * проверяют {@code /api/v1/web/register} (сайт) и {@code /api/v1/account/register} (лаунчер) до любых других шагов.
 * Сложность — {@code config.json → account.powBits} (0 — проверка выключена). Ключ подписи — случайный на запуск core.
 */
public final class RegistrationChallenge {
    private RegistrationChallenge() {}

    private static final SecureRandom RNG = new SecureRandom();
    private static final byte[] KEY = new byte[32];
    /** Одноразовость: 50 000 задач за 10 минут — больше, чем пропустит лимит запросов с адреса. */
    private static final RegistrationPow.Spent SPENT = new RegistrationPow.Spent(50_000);

    static {
        RNG.nextBytes(KEY);
    }

    /** Часы (тест подменяет). */
    static volatile java.util.function.LongSupplier clock = System::currentTimeMillis;

    public static int bits() {
        CoreApplication.AccountConfig a = CoreApplication.config == null ? null : CoreApplication.config.account;
        return RegistrationPow.clampBits(a == null ? RegistrationPow.DEFAULT_BITS : a.powBits);
    }

    public static RegistrationPow.Challenge issue() {
        byte[] salt = new byte[16];
        RNG.nextBytes(salt);
        return RegistrationPow.issue(KEY, clock.getAsLong(), bits(), salt);
    }

    /**
     * Проверить и потратить решение из тела запроса ({@code challenge}, {@code nonce}).
     *
     * @return null — можно регистрировать, иначе код отказа {@link RegistrationPow}
     */
    public static String verify(JsonObject body) {
        int bits = bits();
        if (bits <= 0) return null;
        String token = str(body, "challenge");
        String nonce = str(body, "nonce");
        long now = clock.getAsLong();
        String err = RegistrationPow.check(KEY, token, nonce, now, bits);
        if (err != null) return err;
        return SPENT.spend(RegistrationPow.saltOf(token), now) ? null : RegistrationPow.USED;
    }

    private static String str(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString().trim() : "";
    }
}
