package com.pwp.core.auth;

import com.pwp.api.security.LoginLockout;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.Player;
import io.javalin.http.Context;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Перебор пароля, кода восстановления и кода 2FA — один счёт на все пути: вход лаунчера и сайта, смена пароля,
 * привязка Telegram, «восстановить по коду», действия кабинета с паролем. Правило — pwp-logic {@link LoginLockout}
 * (пара «аккаунт + адрес» — жёсткая пауза, аккаунт целиком — мягкая и не для доверенного адреса); состояние — в
 * памяти core (перезапуск обнуляет).
 *
 * <p>Память ограничена (проверка безопасности 13.12, п. 2): ник не по правилам и uuid не по форме отсекаются до
 * любых ключей ({@link #loginShapeOk}, {@link #uuid}); в картах не больше {@link #MAX_KEYS} ключей — лишние
 * вытесняются по давности обращения.
 */
public final class LoginGuard {
    private LoginGuard() {}

    private static final Logger log = LoggerFactory.getLogger(LoginGuard.class);

    /** Потолок ключей каждой карты: при переполнении уходит самый давний. */
    public static volatile int MAX_KEYS = 20_000; // не final: тест проверяет вытеснение на малом пределе

    private static final Map<String, LoginLockout.State> lockouts = bounded();
    private static final Map<String, Integer> twofaWrong = bounded();

    private static <V> Map<String, V> bounded() {
        return new LinkedHashMap<>(256, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
                return size() > MAX_KEYS;
            }
        };
    }

    /** Адрес уже подтверждён хозяином ({@code trusted_ips}). Шов для тестов. */
    public interface Trust {
        boolean trusted(String uuid, String ip) throws Exception;
    }

    /** Коды 2FA в базе. Шов для тестов. */
    public interface TwoFaCodes {
        String issue(String uuid, String ip) throws Exception;

        boolean validate(String uuid, String code) throws Exception;

        void burn(String uuid) throws Exception;
    }

    public static volatile Trust trust = PlayerRepository::isIpTrusted;
    public static volatile TwoFaCodes codes = new TwoFaCodes() {
        @Override
        public String issue(String uuid, String ip) throws Exception {
            return PlayerRepository.create2faCode(uuid, ip);
        }

        @Override
        public boolean validate(String uuid, String code) throws Exception {
            return PlayerRepository.validate2faCode(uuid, code);
        }

        @Override
        public void burn(String uuid) throws Exception {
            PlayerRepository.burn2faCodes(uuid);
        }
    };

    private static final Pattern UUID_FORM =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    /** Ник по правилам аккаунта: иначе такого аккаунта быть не может, ответ «неверный логин» без ключей в памяти. */
    public static boolean loginShapeOk(String login) {
        return login != null && AccountRules.nickError(login.trim()) == null;
    }

    /** uuid по форме, в нижнем регистре; иначе null. */
    public static String uuid(String s) {
        if (s == null) return null;
        String t = s.trim();
        return UUID_FORM.matcher(t).matches() ? t.toLowerCase(Locale.ROOT) : null;
    }

    /** Попытка проверки пароля или кода, засчитанная заранее. */
    public record Attempt(String pairKey, String accountKey, Player player) {}

    /**
     * Начать проверку: пауза идёт — ответ «попробуйте через N с» уже отправлен, null; иначе попытка засчитана как
     * неудача (снимается {@link #succeeded}). Для несуществующего логина счёт идёт по самому логину — ответ тот же.
     */
    public static Attempt begin(Context ctx, Player pl, String login) {
        String ip = ClientIp.of(ctx);
        String account = pl != null ? "acct:" + pl.uuid : "login:" + (login == null ? "" : login.trim().toLowerCase(Locale.ROOT));
        String pair = account + "|" + LoginLockout.ipGroup(ip);
        boolean trusted = false;
        if (pl != null) {
            try {
                trusted = trust.trusted(pl.uuid, ip);
            } catch (Exception e) {
                log.warn("trusted_ips: проверка адреса не удалась — адрес считаем новым", e);
            }
        }
        long now = System.currentTimeMillis();
        LoginLockout.Attempt a;
        synchronized (lockouts) {
            a = LoginLockout.begin(lockouts.get(pair), lockouts.get(account), trusted, now);
            if (a.allowed()) {
                lockouts.put(pair, a.pair());
                lockouts.put(account, a.account());
            }
        }
        if (!a.allowed()) {
            ctx.json(ApiResponse.error("too many failed attempts, try again in " + LoginLockout.waitSeconds(a.waitMs()) + " s"));
            return null;
        }
        if (a.pair().fails() == LoginLockout.FREE_FAILS) {
            // в журнал — только ключ (uuid или ник по правилам, не длиннее 16): ник проверен до begin
            log.warn("Перебор пароля: {} неудач подряд по {}", a.pair().fails(), account);
            if (pl != null) {
                try {
                    PlayerRepository.log(pl.uuid, "login_locked", ip, a.pair().fails() + " failed attempts in a row");
                } catch (Exception e) { // журнал не должен ломать вход
                    log.warn("login_locked: запись в журнал не удалась", e);
                }
            }
        }
        return new Attempt(pair, account, pl);
    }

    /** Пароль неверный: попытка уже засчитана в {@link #begin}. */
    public static void failed(Attempt a) {
        // счёт уже вырос; метод оставлен, чтобы вызовы читались парой begin → failed/succeeded
    }

    /** Пароль верный: пара с этого адреса чиста, своя попытка снята со счёта аккаунта. */
    public static void succeeded(Attempt a) {
        if (a == null) return;
        synchronized (lockouts) {
            lockouts.remove(a.pairKey());
            LoginLockout.State acc = LoginLockout.undo(lockouts.get(a.accountKey()));
            if (acc.fails() == 0) lockouts.remove(a.accountKey());
            else lockouts.put(a.accountKey(), acc);
        }
    }

    // ── код 2FA: один счёт на аккаунт (лаунчер и сайт), код гаснет после TWOFA_MAX_WRONG неверных ──

    /** Выдать код входа: прежние гаснут, счёт неверных вводов — с нуля. */
    public static String issue2fa(String uuid, String ip) throws Exception {
        String u = uuid(uuid);
        if (u != null) {
            synchronized (twofaWrong) {
                twofaWrong.remove(u);
            }
        }
        return codes.issue(uuid, ip);
    }

    /**
     * Проверить код входа (uuid уже по форме, {@link #uuid}). Ввод засчитывается до проверки: после
     * {@link LoginLockout#TWOFA_MAX_WRONG} неверных код погашен, дальше — «неверный или истёкший», пока не выдан новый.
     */
    public static boolean check2fa(String uuid, String code) throws Exception {
        int n;
        synchronized (twofaWrong) {
            n = twofaWrong.merge(uuid, 1, Integer::sum);
        }
        if (n > LoginLockout.TWOFA_MAX_WRONG) return false;
        boolean ok = code != null && code.length() <= 12 && codes.validate(uuid, code);
        if (ok) {
            synchronized (twofaWrong) {
                twofaWrong.remove(uuid);
            }
            return true;
        }
        if (n == LoginLockout.TWOFA_MAX_WRONG) {
            codes.burn(uuid);
            log.warn("Код 2FA погашен после {} неверных вводов: {}", n, uuid);
        }
        return false;
    }

    /** Для тестов: забыть всё. */
    public static void reset() {
        synchronized (lockouts) {
            lockouts.clear();
        }
        synchronized (twofaWrong) {
            twofaWrong.clear();
        }
    }

    /** Для тестов: сколько ключей держит память. */
    public static int keys() {
        synchronized (lockouts) {
            return lockouts.size();
        }
    }
}
