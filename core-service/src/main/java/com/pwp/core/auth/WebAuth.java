package com.pwp.core.auth;

import com.pwp.api.security.WebAccess;
import com.pwp.core.db.AccountRepository;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.model.Player;
import io.javalin.http.Context;
import io.javalin.http.ForbiddenResponse;
import io.javalin.http.HandlerType;
import io.javalin.http.TooManyRequestsResponse;
import io.javalin.http.UnauthorizedResponse;
import java.net.URI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Веб-сессия сайта (docs/LAUNCH_PROGRAM.md, волна 2) — отдельно от токена лаунчера. Cookie {@value #COOKIE}:
 * HttpOnly, Secure ({@code account.cookieSecure}), SameSite=Strict, срок со скольжением ({@link WebAccess}); в базе —
 * только хэш токена.
 *
 * <p>{@code /api/v1/me/*} — только по этой cookie: uuid берётся из сессии ({@link #uuid}), никогда из запроса.
 * Изменяющий запрос — ещё и с заголовком {@value #HEADER} (чужая страница его не поставит без CORS-разрешения, а
 * cookie с учётными данными CORS чужим источникам не открывает: {@code anyHost()} отдаёт {@code *} без
 * {@code Allow-Credentials}) и без чужого {@code Origin}. Те же два условия — у входа {@code /api/v1/web/*}.
 */
public final class WebAuth {
    private WebAuth() {}

    private static final Logger log = LoggerFactory.getLogger(WebAuth.class);

    public static final String COOKIE = "pwp_web";
    public static final String HEADER = "X-PWP-Web";
    public static final String ME = "/api/v1/me";
    /** Атрибут контекста: id веб-сессии запроса. */
    public static final String SESSION_ID = "webSessionId";

    static final int ME_PER_MINUTE = 240;
    static final int PUBLIC_PER_MINUTE = 30;

    /** Сессия: id и владелец. */
    public record Session(long id, String uuid) {}

    /** Хранилище сессий и кодов (в тестах — память). */
    public interface Store {
        String create(String uuid, String ip, String agent, long now) throws Exception;

        /** Живая сессия незабаненного игрока (срок скользит) или null. */
        Session find(String token, long now) throws Exception;

        void delete(String token) throws Exception;

        String issue(String kind, String uuid, long ttlMs, long now) throws Exception;

        String redeem(String kind, String code, long now) throws Exception;
    }

    /** Боевое хранилище — {@link AccountRepository}. */
    public static final Store DB = new Store() {
        @Override
        public String create(String uuid, String ip, String agent, long now) throws Exception {
            return AccountRepository.createWebSession(uuid, ip, agent, now);
        }

        @Override
        public Session find(String token, long now) throws Exception {
            AccountRepository.WebSession s = AccountRepository.findWebSession(token, now);
            if (s == null) return null;
            Player p = PlayerRepository.findByUuid(s.uuid());
            if (p == null || (p.isBanned && !PlayerRepository.isBanExpired(p))) return null;
            return new Session(s.id(), s.uuid());
        }

        @Override
        public void delete(String token) throws Exception {
            AccountRepository.deleteWebSessionByToken(token);
        }

        @Override
        public String issue(String kind, String uuid, long ttlMs, long now) throws Exception {
            return AccountRepository.issueCode(kind, uuid, ttlMs, now);
        }

        @Override
        public String redeem(String kind, String code, long now) throws Exception {
            return AccountRepository.redeemCode(kind, code, now);
        }
    };

    static volatile Store store = DB;
    static volatile boolean secure = true;

    /** Подменить хранилище и флаг Secure (тесты; core — из настроек при старте). */
    public static void configure(Store s, boolean cookieSecure) {
        store = s;
        secure = cookieSecure;
    }

    public static Store store() {
        return store;
    }

    public static boolean isMe(String path) {
        return path.equals(ME) || path.startsWith(ME + "/");
    }

    /** Проверка {@code /api/v1/me/*} (зовёт AuthMiddleware): сессия по cookie, для записи — заголовок и Origin. */
    public static void handle(Context ctx) {
        if (ctx.method() == HandlerType.OPTIONS) return;
        if (!AuthMiddleware.checkIpRateLimit("me:" + ClientIp.group(ctx), ME_PER_MINUTE)) {
            throw new TooManyRequestsResponse("Rate limit exceeded");
        }
        String token = ctx.cookie(COOKIE);
        Session s;
        try {
            s = token == null ? null : store.find(token, System.currentTimeMillis());
        } catch (Exception e) {
            log.warn("Веб-сессия не прочитана", e);
            s = null;
        }
        if (s == null) throw new UnauthorizedResponse("not logged in");
        if (writes(ctx)) requireSameSite(ctx);
        ctx.attribute(AuthMiddleware.AUTH_KIND, "web");
        ctx.attribute(AuthMiddleware.SESSION_UUID, s.uuid());
        ctx.attribute(SESSION_ID, s.id());
    }

    /** Вход сайта {@code /api/v1/web/*}: лимит по IP; запись — с заголовком и без чужого Origin ({@code site}). */
    public static void handlePublic(Context ctx, boolean site) {
        if (ctx.method() == HandlerType.OPTIONS) return;
        if (!AuthMiddleware.checkIpRateLimit("web:" + ClientIp.group(ctx), PUBLIC_PER_MINUTE)) {
            throw new TooManyRequestsResponse("Rate limit exceeded");
        }
        if (site && writes(ctx)) requireSameSite(ctx);
    }

    private static boolean writes(Context ctx) {
        HandlerType m = ctx.method();
        return m != HandlerType.GET && m != HandlerType.HEAD;
    }

    /** Свой заголовок есть, Origin (если прислан) — этот же хост. */
    static void requireSameSite(Context ctx) {
        if (!"1".equals(ctx.header(HEADER))) throw new ForbiddenResponse("missing " + HEADER);
        String origin = ctx.header("Origin");
        if (origin == null || origin.isEmpty()) return;
        String host = ctx.header("Host");
        try {
            URI o = URI.create(origin);
            String oh = o.getPort() < 0 ? o.getHost() : o.getHost() + ":" + o.getPort();
            if (host == null || oh == null || !oh.equalsIgnoreCase(host)) throw new ForbiddenResponse("foreign origin");
        } catch (IllegalArgumentException e) {
            throw new ForbiddenResponse("bad origin");
        }
    }

    /** Владелец сессии запроса {@code /api/v1/me/*}; запрос без сессии сюда не доходит. */
    public static String uuid(Context ctx) {
        String u = ctx.attribute(AuthMiddleware.SESSION_UUID);
        if (u == null || !"web".equals(ctx.attribute(AuthMiddleware.AUTH_KIND))) {
            throw new UnauthorizedResponse("not logged in");
        }
        return u;
    }

    /**
     * Кто вошёл на сайт — для публичных страниц, которым это важно (приватность профиля): uuid по cookie или пусто.
     * Ничего не требует и не бросает; маршрутов кабинета не открывает.
     */
    public static String optionalUuid(Context ctx) {
        String token = ctx.cookie(COOKIE);
        if (token == null || token.isEmpty()) return "";
        try {
            Session s = store.find(token, System.currentTimeMillis());
            return s == null ? "" : s.uuid();
        } catch (Exception e) {
            log.warn("Веб-сессия не прочитана", e);
            return "";
        }
    }

    public static long sessionId(Context ctx) {
        Long id = ctx.attribute(SESSION_ID);
        return id == null ? 0 : id;
    }

    /** Открыть веб-сессию игроку и поставить cookie. */
    public static void start(Context ctx, String uuid) throws Exception {
        String agent = ctx.header("User-Agent");
        String token = store.create(uuid, ClientIp.of(ctx), agent == null ? "" : agent, System.currentTimeMillis());
        ctx.header("Set-Cookie", cookie(token, WebAccess.SESSION_MS / 1000));
        ctx.header("Cache-Control", "no-store");
    }

    /** Закрыть сессию запроса и стереть cookie. */
    public static void end(Context ctx) throws Exception {
        String token = ctx.cookie(COOKIE);
        if (token != null) store.delete(token);
        ctx.header("Set-Cookie", cookie("", 0));
    }

    static String cookie(String value, long maxAgeSec) {
        return COOKIE + "=" + value + "; Path=/; Max-Age=" + maxAgeSec + "; HttpOnly; SameSite=Strict"
                + (secure ? "; Secure" : "");
    }
}
