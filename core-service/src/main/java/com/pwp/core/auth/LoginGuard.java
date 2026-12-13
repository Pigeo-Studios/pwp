package com.pwp.core.auth;

import com.pwp.api.security.LoginLockout;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.Player;
import io.javalin.http.Context;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Перебор пароля и кода восстановления по аккаунту — один счёт на все пути: вход лаунчера и сайта, смена пароля,
 * привязка Telegram, «восстановить по коду». Правило — pwp-logic {@link LoginLockout}; состояние — в памяти core
 * (перезапуск обнуляет).
 */
public final class LoginGuard {
    private LoginGuard() {}

    private static final Logger log = LoggerFactory.getLogger(LoginGuard.class);
    private static final ConcurrentHashMap<String, LoginLockout.State> lockouts = new ConcurrentHashMap<>();

    /** Ключ счёта: аккаунт, а для несуществующего логина — сам логин (ответ одинаковый, перебор ников не помогает). */
    public static String key(Player pl, String login) {
        if (pl != null) return "acct:" + pl.uuid;
        return "login:" + (login == null ? "" : login.trim().toLowerCase(Locale.ROOT));
    }

    /** Пауза ещё идёт — ответ «попробуйте через N с» уже отправлен (пароль при этом не проверяется). */
    public static boolean lockedOut(Context ctx, String key) {
        long wait = LoginLockout.waitMs(lockouts.get(key), System.currentTimeMillis());
        if (wait <= 0) return false;
        ctx.json(ApiResponse.error("too many failed attempts, try again in " + LoginLockout.waitSeconds(wait) + " s"));
        return true;
    }

    public static void failed(String key, Player pl) {
        long now = System.currentTimeMillis();
        if (lockouts.size() > 10_000) {
            lockouts.entrySet().removeIf(e -> e.getValue().fresh(now).fails() == 0);
        }
        LoginLockout.State s = lockouts.compute(key, (k, old) -> LoginLockout.fail(old, now));
        if (s.fails() == LoginLockout.FREE_FAILS) {
            log.warn("Перебор пароля: {} неудач подряд по {}", s.fails(), key);
            if (pl != null) {
                try {
                    PlayerRepository.log(pl.uuid, "login_locked", "", s.fails() + " failed attempts in a row");
                } catch (java.sql.SQLException e) {
                    log.warn("login_locked: запись в журнал не удалась", e);
                }
            }
        }
    }

    public static void succeeded(String key) {
        lockouts.remove(key);
    }
}
