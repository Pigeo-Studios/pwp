package com.pwp.core.auth;

import com.pwp.api.security.AccountLimits;
import com.pwp.api.security.WebAccess;
import com.pwp.core.CoreApplication;
import com.pwp.core.db.AccountRepository;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.model.Player;
import java.util.List;
import java.util.UUID;
import org.mindrot.jbcrypt.BCrypt;

/**
 * Заведение аккаунта и восстановление пароля — один код для всех путей (docs/LAUNCH_PROGRAM.md, волна 2): бот
 * регистрации ({@code /auth/register}, с Telegram), сайт ({@code /web/register}) и лаунчер
 * ({@code /account/register}) — без Telegram, с лимитами по IP и устройству ({@link AccountLimits}).
 *
 * <p>Код восстановления выдаётся при открытой регистрации один раз (в базе — bcrypt): «ник + код + новый пароль»
 * задаёт пароль, закрывает все входы и выдаёт новый код. У аккаунта из бота код не выдаётся сразу — его
 * восстановление идёт через Telegram; код можно получить в личном кабинете.
 */
public final class Accounts {
    private Accounts() {}

    public static final String VIA_BOT = "bot";
    public static final String VIA_SITE = "site";
    public static final String VIA_LAUNCHER = "launcher";

    /** Итог: аккаунт и код восстановления (null — не выдавался) или код ошибки. */
    public record Created(Player player, String recoveryCode, String error) {
        static Created fail(String error) {
            return new Created(null, null, error);
        }
    }

    /**
     * Завести аккаунт.
     *
     * @param telegramId Telegram (бот) или null — открытая регистрация: лимиты IP и устройства, код восстановления
     * @param hwid устройство (лаунчер) или пусто
     */
    public static Created register(String login, String password, String email, boolean acceptPrivacy, Long telegramId,
            String via, String ip, String hwid) throws Exception {
        String nickErr = AccountRules.nickError(login);
        if (nickErr != null) return Created.fail(nickErr);
        String passErr = AccountRules.passwordError(password, login);
        if (passErr != null) return Created.fail(passErr);
        boolean open = telegramId == null;
        long now = System.currentTimeMillis();
        if (open) {
            CoreApplication.AccountConfig cfg = config();
            if (!cfg.openRegistration) return Created.fail("registration closed");
            if (!acceptPrivacy) return Created.fail("privacy policy not accepted");
            List<String> onDevice = AccountRepository.accountsOnDevice(hwid);
            String deny = AccountLimits.registerDeny(
                    AccountRepository.registrationsFromIp(ip, now - 60 * 60_000L),
                    AccountRepository.registrationsFromIp(ip, now - WebAccess.DAY_MS),
                    onDevice.size(),
                    cfg.limits());
            if (deny != null) return Created.fail(deny);
        } else if (PlayerRepository.findByTelegramId(telegramId) != null) {
            return Created.fail("telegram account already registered");
        }
        if (PlayerRepository.findByLogin(login) != null || PlayerRepository.findByNickname(login) != null) {
            return Created.fail("login already taken");
        }
        String hash = BCrypt.hashpw(password, BCrypt.gensalt(12));
        // новый uuid всегда; ник, занятый между проверкой и записью, — тоже «занят»
        Player pl = PlayerRepository.register(UUID.randomUUID().toString(), login, login, email, hash, telegramId);
        if (pl == null) return Created.fail("login already taken");
        if (acceptPrivacy) PlayerRepository.acceptPrivacy(pl.uuid);
        String code = open ? newRecoveryCode(pl.uuid) : null;
        // бот — не считается в лимит IP (его IP — сервер ботов)
        AccountRepository.recordRegistration(pl.uuid, via, open ? ip : "", hwid, now);
        PlayerRepository.log(pl.uuid, "register", ip, "registered via " + via);
        return new Created(pl, code, null);
    }

    /** Выдать новый код восстановления (прежний перестаёт действовать); сам код — только в ответе. */
    public static String newRecoveryCode(String uuid) throws Exception {
        String code = AccountRepository.newRecoveryCode();
        AccountRepository.setRecoveryHash(uuid, BCrypt.hashpw(WebAccess.normalizeRecovery(code), BCrypt.gensalt(10)));
        return code;
    }

    /** Итог восстановления: новый код или ошибка (ответ «попробуйте через N» LoginGuard уже отправлен — {@code locked}). */
    public record Recovered(String recoveryCode, String error, boolean locked) {}

    /**
     * «Ник + код + новый пароль»: тот же счёт неудач, что у пароля ({@link LoginGuard}); удача закрывает все входы
     * (лаунчер, сайт, токены игры) и выдаёт новый код.
     */
    public static Recovered recover(io.javalin.http.Context ctx, String login, String code, String newPassword)
            throws Exception {
        Player pl = login == null ? null : PlayerRepository.findByLogin(login.trim());
        String key = LoginGuard.key(pl, login);
        if (LoginGuard.lockedOut(ctx, key)) return new Recovered(null, null, true);
        String typed = WebAccess.normalizeRecovery(code);
        String hash = pl == null ? null : AccountRepository.recoveryHash(pl.uuid);
        if (pl == null || typed == null || hash == null || !BCrypt.checkpw(typed, hash)) {
            LoginGuard.failed(key, pl);
            return new Recovered(null, "invalid login or recovery code", false);
        }
        String passErr = AccountRules.passwordError(newPassword, pl.nickname);
        if (passErr != null) return new Recovered(null, passErr, false); // код верный — счёт не растёт
        LoginGuard.succeeded(key);
        PlayerRepository.updatePassword(pl.uuid, BCrypt.hashpw(newPassword, BCrypt.gensalt(12)));
        closeAllSessions(pl);
        String fresh = newRecoveryCode(pl.uuid);
        PlayerRepository.log(pl.uuid, "recover_password", ClientIp.of(ctx), "password set by recovery code, sessions closed");
        return new Recovered(fresh, null, false);
    }

    /** Закрыть все входы аккаунта: лаунчер, сайт, игровые токены. */
    public static void closeAllSessions(Player pl) throws Exception {
        PlayerRepository.deleteSessionsByUuid(pl.uuid);
        AccountRepository.deleteWebSessions(pl.uuid, 0);
        PlayerRepository.revokeAllForAccount(pl.accountId);
    }

    /** Устройство пускает аккаунт в игру ({@code anticheat/init})? null — да, иначе причина игроку. */
    public static String deviceDeny(String uuid, String hwid) throws Exception {
        if (hwid == null || hwid.isEmpty()) return null;
        List<String> known = AccountRepository.accountsOnDevice(hwid);
        boolean mine = known.stream().anyMatch(u -> u.equalsIgnoreCase(uuid));
        int others = mine ? known.size() - 1 : known.size();
        int max = config().perDevice;
        if (AccountLimits.deviceAllows(others, mine, max)) return null;
        return "С этого компьютера уже играют другие аккаунты PWP (" + others + "), а больше " + max
                + " с одного устройства нельзя. Зайдите одним из них; если это ошибка — напишите в поддержку.";
    }

    private static CoreApplication.AccountConfig config() {
        CoreApplication.Config c = CoreApplication.config;
        return c == null || c.account == null ? new CoreApplication.AccountConfig() : c.account;
    }
}
