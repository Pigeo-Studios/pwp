package com.pwp.core.api;

import com.google.gson.JsonObject;
import com.pwp.core.auth.AccountRules;
import com.pwp.core.auth.Accounts;
import com.pwp.core.auth.ClientIp;
import com.pwp.core.auth.RegistrationChallenge;
import com.pwp.core.db.AccountRepository;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.Player;
import io.javalin.Javalin;
import java.util.Map;

/**
 * Аккаунт без Telegram и вход на сайт (docs/LAUNCH_PROGRAM.md, волна 2).
 *
 * <ul>
 *   <li>{@code GET  /api/v1/account/check-nick?login=} — свободен ли ник {available, error?}
 *   <li>{@code GET  /api/v1/account/challenge} — задача защиты от ботов {challenge, salt, bits, expiresIn}
 *       ({@link RegistrationChallenge}): найти {@code nonce}, чтобы SHA-256 от {@code salt:nonce} начинался с
 *       {@code bits} нулевых бит, и прислать {challenge, nonce} в регистрации (сайт и лаунчер)
 *   <li>{@code POST /api/v1/account/register} {login, password, acceptPrivacy, hwid, challenge, nonce} — лаунчер:
 *       аккаунт и код восстановления {uuid, login, recoveryCode}
 *   <li>{@code POST /api/v1/account/recover} {login, code, newPassword} — новый пароль по коду; все входы
 *       закрываются, ответ — новый код {recoveryCode}
 *   <li>{@code POST /api/v1/auth/tg/link} {code, telegramId} — только бот: привязать Telegram по коду из ссылки
 *       {@code t.me/<бот>?start=link_<код>} (код выдаёт личный кабинет)
 * </ul>
 */
public class AccountController {
    public AccountController(Javalin app) {
        app.get("/api/v1/account/check-nick", ctx -> {
            String login = ctx.queryParam("login");
            String err = AccountRules.nickError(login);
            if (err != null) {
                ctx.json(ApiResponse.ok(Map.of("available", false, "error", err)));
                return;
            }
            boolean taken = PlayerRepository.findByLogin(login) != null || PlayerRepository.findByNickname(login) != null;
            ctx.json(ApiResponse.ok(Map.of("available", !taken)));
        });

        app.get("/api/v1/account/challenge", ctx -> {
            com.pwp.api.security.RegistrationPow.Challenge c = RegistrationChallenge.issue();
            ctx.header("Cache-Control", "no-store");
            ctx.json(ApiResponse.ok(Map.of("challenge", c.token(), "salt", c.salt(), "bits", c.bits(),
                    "expiresIn", com.pwp.api.security.RegistrationPow.TTL_MS / 1000)));
        });

        app.post("/api/v1/account/register", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String pow = RegistrationChallenge.verify(o);
            if (pow != null) {
                ctx.json(ApiResponse.error(pow));
                return;
            }
            Accounts.Created r = Accounts.register(str(o, "login"), raw(o, "password"), null, bool(o, "acceptPrivacy"),
                    null, Accounts.VIA_LAUNCHER, ClientIp.of(ctx), clip(str(o, "hwid"), 64));
            if (r.error() != null) {
                ctx.json(ApiResponse.error(r.error()));
                return;
            }
            ctx.json(ApiResponse.ok(Map.of(
                    "uuid", r.player().uuid, "login", r.player().nickname, "recoveryCode", r.recoveryCode())));
        });

        app.post("/api/v1/account/recover", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            Accounts.Recovered r = Accounts.recover(ctx, str(o, "login"), str(o, "code"), raw(o, "newPassword"));
            if (r.locked()) return;
            ctx.json(r.error() != null ? ApiResponse.error(r.error()) : ApiResponse.ok(Map.of("recoveryCode", r.recoveryCode())));
        });

        // ── бот: привязка Telegram по ссылке из личного кабинета ──
        app.post("/api/v1/auth/tg/link", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            long tg = o.has("telegramId") && o.get("telegramId").isJsonPrimitive() ? o.get("telegramId").getAsLong() : 0;
            if (tg <= 0) {
                ctx.json(ApiResponse.error("telegram_id is required"));
                return;
            }
            String code = str(o, "code");
            // код одноразовый и гаснет при любом исходе; Telegram уже у другого аккаунта — игрок видит причину и берёт
            // в кабинете новую ссылку
            Player other = PlayerRepository.findByTelegramId(tg);
            String uuid = AccountRepository.redeemCode(AccountRepository.CODE_TG, code, System.currentTimeMillis());
            Player pl = uuid == null ? null : PlayerRepository.findByUuid(uuid);
            if (pl == null) {
                ctx.json(ApiResponse.error("invalid or expired code"));
                return;
            }
            if (other != null && !other.uuid.equals(pl.uuid)) {
                ctx.json(ApiResponse.error("telegram already linked to another account"));
                return;
            }
            if (pl.telegramId != null && pl.telegramId != tg) {
                ctx.json(ApiResponse.error("account already has telegram"));
                return;
            }
            PlayerRepository.setTelegram(pl.uuid, tg);
            PlayerRepository.log(pl.uuid, "link_telegram", ClientIp.of(ctx), "telegram linked via site link");
            com.pwp.core.auth.TrustReward.grant(pl.uuid); // разовая награда за подтверждение (AccountTrust)
            ctx.json(ApiResponse.ok(Map.of("nickname", pl.nickname)));
        });
    }

    static String str(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString().trim() : "";
    }

    /** Строка как есть (пароль: пробелы по краям — его часть). */
    static String raw(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    static boolean bool(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() && o.get(key).getAsJsonPrimitive().isBoolean()
                && o.get(key).getAsBoolean();
    }

    private static String clip(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
