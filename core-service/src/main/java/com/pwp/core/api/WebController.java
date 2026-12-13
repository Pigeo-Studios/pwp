package com.pwp.core.api;

import static com.pwp.core.api.AccountController.bool;
import static com.pwp.core.api.AccountController.raw;
import static com.pwp.core.api.AccountController.str;

import com.google.gson.JsonObject;
import com.pwp.api.security.WebAccess;
import com.pwp.core.CoreApplication;
import com.pwp.core.auth.Accounts;
import com.pwp.core.auth.AuthMiddleware;
import com.pwp.core.auth.ClientIp;
import com.pwp.core.auth.LoginGuard;
import com.pwp.core.auth.WebAuth;
import com.pwp.core.db.AccountRepository;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.Player;
import io.javalin.Javalin;
import io.javalin.http.Context;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.mindrot.jbcrypt.BCrypt;

/**
 * Вход на сайт (docs/LAUNCH_PROGRAM.md, волна 2) — веб-сессия {@link WebAuth}, отдельно от токена лаунчера.
 *
 * <ul>
 *   <li>{@code POST /api/v1/web/register} {login, password, acceptPrivacy} — аккаунт ({@link Accounts}, лимиты IP) и
 *       сразу вход; в ответе код восстановления {nickname, recoveryCode}
 *   <li>{@code POST /api/v1/web/login} {login, password, acceptPrivacy?} — вход ({@link LoginGuard}); с 2FA —
 *       {2fa_required, uuid}, затем {@code /web/verify-2fa} {uuid, code}
 *   <li>{@code POST /api/v1/web/exchange} {code} — одноразовый код из лаунчера → вход
 *   <li>{@code POST /api/v1/web/logout} — закрыть эту веб-сессию
 *   <li>{@code POST /api/v1/launcher/web-code} — сессия лаунчера: код «открыть сайт уже войдя» (минута, один раз) и
 *       адрес {@code <site.url>/#login/<код>} (код во фрагменте — не оседает в логах прокси)
 * </ul>
 */
public class WebController {
    /** Поиск игрока (тесты подменяют без базы). */
    interface Lookup {
        Player find(String key) throws Exception;
    }

    static volatile Lookup byUuid = PlayerRepository::findByUuid;
    static volatile Lookup byLogin = PlayerRepository::findByLogin;

    public WebController(Javalin app) {
        app.post("/api/v1/web/register", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String pow = com.pwp.core.auth.RegistrationChallenge.verify(o);
            if (pow != null) {
                ctx.json(ApiResponse.error(pow));
                return;
            }
            Accounts.Created r = Accounts.register(str(o, "login"), raw(o, "password"), null, bool(o, "acceptPrivacy"),
                    null, Accounts.VIA_SITE, ClientIp.of(ctx), "");
            if (r.error() != null) {
                ctx.json(ApiResponse.error(r.error()));
                return;
            }
            WebAuth.start(ctx, r.player().uuid);
            ctx.json(ApiResponse.ok(Map.of("nickname", r.player().nickname, "recoveryCode", r.recoveryCode())));
        });

        app.post("/api/v1/web/login", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String login = str(o, "login");
            String password = raw(o, "password");
            if (login.isEmpty() || password.isEmpty()) {
                ctx.json(ApiResponse.error("login and password required"));
                return;
            }
            // ник не по правилам — такого аккаунта нет: ответ тот же, ключей в памяти не заводим
            if (!LoginGuard.loginShapeOk(login) || password.length() > 256) {
                ctx.json(ApiResponse.error("invalid login or password"));
                return;
            }
            Player pl = byLogin.find(login);
            LoginGuard.Attempt attempt = LoginGuard.begin(ctx, pl, login);
            if (attempt == null) return;
            if (pl == null || pl.passwordHash == null || !BCrypt.checkpw(password, pl.passwordHash)) {
                LoginGuard.failed(attempt);
                ctx.json(ApiResponse.error("invalid login or password"));
                return;
            }
            LoginGuard.succeeded(attempt);
            if (pl.isBanned && !PlayerRepository.isBanExpired(pl)) {
                ctx.json(AuthController.banned(pl));
                return;
            }
            if (!pl.privacyPolicyAccepted) {
                // старый аккаунт без согласия: сайт показывает галочку и повторяет вход с acceptPrivacy
                if (!bool(o, "acceptPrivacy")) {
                    ctx.json(ApiResponse.error("privacy policy not accepted"));
                    return;
                }
                PlayerRepository.acceptPrivacy(pl.uuid);
            }
            String ip = ClientIp.of(ctx);
            if (pl.launcher2faEnabled && pl.telegramId != null && !PlayerRepository.isIpTrusted(pl.uuid, ip)) {
                String code = LoginGuard.issue2fa(pl.uuid, ip);
                PlayerRepository.log(pl.uuid, "2fa_sent", ip, "2fa code sent (site)");
                AuthController.send2faToTelegram(pl.telegramId, code);
                ctx.json(ApiResponse.ok(Map.of("2fa_required", true, "uuid", pl.uuid)));
                return;
            }
            signedIn(ctx, pl, "login_site");
        });

        app.post("/api/v1/web/verify-2fa", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = LoginGuard.uuid(str(o, "uuid"));
            String code = str(o, "code");
            if (uuid == null || code.isEmpty()) {
                ctx.json(ApiResponse.error("uuid and code required"));
                return;
            }
            // 6 цифр: один счёт на аккаунт с лаунчером (LoginGuard), код гаснет после 5 неверных вводов
            if (!LoginGuard.check2fa(uuid, code)) {
                ctx.json(ApiResponse.error("invalid or expired code"));
                return;
            }
            Player pl = byUuid.find(uuid);
            if (pl == null || (pl.isBanned && !PlayerRepository.isBanExpired(pl))) {
                ctx.json(ApiResponse.error("player not found or banned"));
                return;
            }
            PlayerRepository.trustIp(pl.uuid, ClientIp.of(ctx));
            signedIn(ctx, pl, "login_site_2fa");
        });

        app.post("/api/v1/web/exchange", ctx -> {
            JsonObject o = CommunityController.body(ctx.body());
            String uuid = WebAuth.store().redeem(AccountRepository.CODE_WEB, str(o, "code"), System.currentTimeMillis());
            Player pl = uuid == null ? null : byUuid.find(uuid);
            if (pl == null || (pl.isBanned && !PlayerRepository.isBanExpired(pl))) {
                ctx.json(ApiResponse.error("invalid or expired code"));
                return;
            }
            signedIn(ctx, pl, "login_site_launcher");
        });

        app.post("/api/v1/web/logout", ctx -> {
            WebAuth.end(ctx);
            ctx.json(ApiResponse.ok("logged out"));
        });

        // ── лаунчер → сайт одним кликом ──
        app.post("/api/v1/launcher/web-code", ctx -> {
            String uuid = ctx.attribute(AuthMiddleware.SESSION_UUID);
            if (uuid == null) {
                ctx.json(ApiResponse.error("session required"));
                return;
            }
            String code = WebAuth.store().issue(AccountRepository.CODE_WEB, uuid, WebAccess.WEB_CODE_MS, System.currentTimeMillis());
            String site = siteUrl();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", code);
            m.put("expiresIn", WebAccess.WEB_CODE_MS / 1000);
            if (!site.isEmpty()) m.put("url", site + "/#login/" + code);
            ctx.json(ApiResponse.ok(m));
        });
    }

    /** Веб-сессия открыта: cookie, журнал, ответ {nickname}. */
    private static void signedIn(Context ctx, Player pl, String event) throws Exception {
        String ip = ClientIp.of(ctx);
        WebAuth.start(ctx, pl.uuid);
        try {
            PlayerRepository.log(pl.uuid, event, ip, "web session");
        } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger(WebController.class).warn("Журнал входа на сайт не записан", e);
        }
        ctx.json(ApiResponse.ok(Map.of("nickname", pl.nickname)));
    }

    /** Адрес сайта из {@code site.url} без хвостового «/»; пусто — не задан. */
    static String siteUrl() {
        CoreApplication.Config c = CoreApplication.config;
        String u = c == null || c.site == null || c.site.url == null ? "" : c.site.url.trim();
        if (!u.startsWith("https://") && !u.startsWith("http://")) return "";
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }
}
