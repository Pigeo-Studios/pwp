package com.pwp.core.auth;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Что может сессия игрока (HMAC лаунчера). Раньше любая валидная сессия проходила ко ВСЕМ
 * эндпоинтам: игрок мог начислить себе валюту/XP/скины, сохранить матч, забанить, отключить
 * чужую 2FA — достаточно подставить uuid.
 *
 * <p>Правила: 1) серверные эндпоинты ({@link #SERVER_ONLY}) — только по API-ключу (игровые
 * серверы, боты); 2) изменяющий запрос (POST/PUT/DELETE) сессии может касаться только её
 * владельца: каждый uuid в пути и в полях тела {@link #UUID_FIELDS} должен совпадать с uuid сессии;
 * 3) чтение (GET) — белый список {@link #SESSION_READ}: свои данные, справочники и публичный вид других игроков
 * ({@link #PUBLIC_PLAYER_VIEW}). Раньше «GET всем» отдавал любой сессии чужую валюту, привязки Discord, профиль по
 * Telegram и адреса серверов. Лаунчер читает только {@code /launcher}, {@code /auth}, {@code /public}.
 */
public final class AccessPolicy {
    private AccessPolicy() {}

    /** "МЕТОД регэксп-пути": изменения экономики/матча/модерации/контента — только сервер. */
    static final List<Pattern> SERVER_ONLY = List.of(
            p("POST /api/v1/currency/add"),
            p("POST /api/v1/xp/add"),
            p("POST /api/v1/cosmetics/grant"),
            p("POST /api/v2/skins/grant"),
            // вызывающих нет — только сервер; формат и владение скином проверяет сам SkinV2Controller
            p("POST /api/v2/skins/(bind|unbind)"),
            p("POST /api/v1/player/(ban|save|create)"),
            p("POST /api/v1/match/save"),
            p("POST /api/v1/launcher/(ban|unban|warn|ban-check)"),
            p("POST /api/v1/(voicemute|voiceunmute)"),
            p("POST /api/v1/chat/(mute|unmute)"),
            p("POST /api/v1/party/(state|action)"),
            p("POST /api/v1/rewards/config/update"),
            p("POST /api/v1/skins/(save|delete)"),
            p("POST /api/v1/cases/(save|open)"),
            p("POST /api/v1/cosmetics/salvage"),
            p("POST /api/v1/kits/faction/[^/]+/bulk"),
            p("(PUT|DELETE) /api/v1/kits/faction/[^/]+/[^/]+"),
            p("(PUT|DELETE) /api/v1/factions/[^/]+/vehicles/[^/]+"),
            p("POST /api/v1/network/(heartbeat|bot-heartbeat|match-policy)"),
            p("POST /api/v1/maps/[^/]+/layouts"),
            p("POST /api/v1/maps/layouts/[^/]+/rollback"),
            p("(PUT|DELETE) /api/v1/factions/[^/]+/divisions/[^/]+"),
            p("POST /api/v1/shop/buy"),
            p("POST /api/v1/reports"),
            p("POST /api/v1/reports/[^/]+/message"),
            p("POST /api/v1/punishments"),
            p("POST /api/v1/discord/(code|link)"),
            // аккаунт через Telegram-бота: регистрация, новый пароль, отвязка и подтверждение IP — только бот
            p("POST /api/v1/auth/(register|unlink-telegram|confirm-ip|confirm-login)"),
            // привязка Telegram по логину и паролю (старый аккаунт): telegramId присылает бот, сессия игрока подставила бы
            // любой и получила «проверенный» статус и TrustReward без владения Telegram
            p("POST /api/v1/auth/link-telegram"),
            p("POST /api/v1/auth/tg/.+"),
            // этап 7 беты: «Баг или идея» и события воронки пишут только игровые серверы
            p("POST /api/v1/feedback"),
            p("POST /api/v1/feedback/[^/]+/message"),
            p("POST /api/v1/metrics/events"),
            // праздничные события: покупку и награду момента (перемирие) шлёт только игровой сервер
            p("POST /api/v1/events/(buy|moment)"),
            // кланы: и чтение (чат, заявки), и запись — только игровые серверы; сайту — /api/v1/public/clan*
            p("(GET|POST) /api/v1/clans(/.*)?"),
            p("(GET|POST) /api/v1/tournaments(/.*)?"),
            // друзья, ЛС, лента сообщества, настройки сообщества (чтение) — только игровые серверы и бот
            p("(GET|POST) /api/v1/social(/.*)?"),
            // чтение для бота и серверов: профиль по Telegram, привязки Discord, голосовые муты, адреса серверов
            p("GET /api/v1/auth/profile-by-tg"),
            // профиль по uuid из query (логин, роль, почта): AccessPolicy query не видит — только сервер и бот
            p("GET /api/v1/auth/profile"),
            p("GET /api/v1/discord/.+"),
            p("GET /api/v1/voicemutes"),
            p("GET /api/v1/network/(status|match-policy)"),
            // персонал: переопределения прав и журнал игры — только игровые серверы (docs/STAFF_PLAN.md)
            p("(GET|POST) /api/v1/staff(/.*)?"));

    /** Что сессия игрока может читать (полный путь). uuid в пути — только свой, кроме {@link #PUBLIC_PLAYER_VIEW}. */
    static final List<Pattern> SESSION_READ = List.of(
            Pattern.compile("^/api/v1/(launcher|auth|public)/.+$"),
            Pattern.compile("^/api/v1/health/?$"),
            // справочники без личных данных
            Pattern.compile("^/api/v1/(kits|factions|skins|shop|cases|ranks|maps)(/.*)?$"),
            Pattern.compile("^/api/v2/skins/(weapon-tags|owned/[^/]+|equipped/[^/]+)/?$"),
            Pattern.compile("^/api/v1/(rewards/config|leaderboard)/?$"),
            Pattern.compile("^/api/v1/network/(statistics|top|release)/?$"),
            // данные игрока по uuid
            Pattern.compile("^/api/v1/player/[^/]+(/rank|/role)?/?$"),
            Pattern.compile("^/api/v1/(currency|xp|cosmetics|cosmetics/arsenal|equipment|quests|voicemute)/[^/]+/?$"));

    /** Чтение про ДРУГОГО игрока: только то, что и так видно (ник, статистика, ранг, надетые скины). */
    static final List<Pattern> PUBLIC_PLAYER_VIEW = List.of(
            Pattern.compile("^/api/v1/player/[^/]+(/rank|/role)?/?$"),
            Pattern.compile("^/api/v1/ranks/player/[^/]+/?$"),
            Pattern.compile("^/api/v1/equipment/[^/]+/?$"),
            Pattern.compile("^/api/v2/skins/equipped/[^/]+/?$"));

    static final List<String> UUID_FIELDS = List.of("uuid", "playerUuid", "player_uuid", "targetUuid", "target_uuid");

    private static final Pattern UUID_IN_PATH =
            Pattern.compile("(?<![0-9a-fA-F-])([0-9a-fA-F]{8}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{12})(?![0-9a-fA-F-])");

    private static Pattern p(String rule) {
        int sp = rule.indexOf(' ');
        return Pattern.compile("^(" + rule.substring(0, sp) + ") " + rule.substring(sp + 1) + "/?$");
    }

    public static boolean serverOnly(String method, String path) {
        String key = method.toUpperCase(Locale.ROOT) + " " + path;
        for (Pattern rule : SERVER_ONLY) {
            if (rule.matcher(key).matches()) return true;
        }
        return false;
    }

    /**
     * null — разрешено; иначе причина отказа. {@code sessionUuid} — владелец сессии (null —
     * сессия без игрока: тогда изменяющие запросы с чужим uuid тоже запрещены).
     */
    public static String denyReason(String method, String path, String body, String sessionUuid) {
        String m = method.toUpperCase(Locale.ROOT);
        if (serverOnly(m, path)) return "server only";
        if (m.equals("OPTIONS")) return null;
        String owner = norm(sessionUuid);
        // маршрут Javalin выбирает по сырому пути, а pathParam отдаёт хэндлеру раскодированным: uuid сверяем по
        // раскодированному, иначе «%30f8…» или «…%2D…» проходил мимо проверки чужого uuid
        String decoded = decodePath(path);
        if (decoded == null) return "bad path";
        if (m.equals("GET") || m.equals("HEAD")) return readDeny(path, decoded, owner);
        if (foreignUuidInPath(decoded, owner)) return "foreign uuid";
        if (body != null && !body.isBlank() && body.trim().startsWith("{")) {
            JsonObject json;
            try {
                json = JsonParser.parseString(body).getAsJsonObject();
            } catch (RuntimeException e) {
                return null; // не JSON — хэндлер сам ответит ошибкой разбора
            }
            for (String f : UUID_FIELDS) {
                JsonElement v = json.get(f);
                if (v != null && v.isJsonPrimitive() && !v.getAsString().isBlank()
                        && !norm(v.getAsString()).equals(owner)) {
                    return "foreign uuid";
                }
            }
        }
        return null;
    }

    private static String readDeny(String path, String decoded, String owner) {
        // белый список — по сырому пути: по нему же Javalin выбирает маршрут (литералы пути не раскодируются)
        if (!matchesAny(SESSION_READ, path)) return "session read not allowed";
        if (foreignUuidInPath(decoded, owner) && !matchesAny(PUBLIC_PLAYER_VIEW, path)) return "foreign uuid";
        return null;
    }

    /**
     * Есть ли в раскодированном пути uuid не владельца: и подстрока вида uuid, и целый сегмент, который принимает
     * {@link UUID#fromString} (он мягче: «f8fad5b-…» без ведущего нуля — тот же uuid, а регэксп его не видит).
     */
    static boolean foreignUuidInPath(String decoded, String owner) {
        Matcher pm = UUID_IN_PATH.matcher(decoded);
        while (pm.find()) {
            if (!norm(pm.group(1)).equals(owner)) return true;
        }
        for (String seg : decoded.split("/")) {
            String s = seg.trim();
            if (s.chars().filter(ch -> ch == '-').count() != 4 || s.length() > 36) continue;
            UUID parsed;
            try {
                parsed = UUID.fromString(s);
            } catch (IllegalArgumentException e) {
                continue; // сегмент с дефисами, но не uuid (имя кита и т. п.)
            }
            if (!norm(parsed.toString()).equals(owner)) return true;
        }
        return false;
    }

    /**
     * Путь с раскодированными {@code %XX} (как pathParam у Javalin: «+» остаётся «+»); null — битая кодировка.
     */
    static String decodePath(String path) {
        if (path == null) return "";
        if (path.indexOf('%') < 0) return path;
        try {
            return URLDecoder.decode(path.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean matchesAny(List<Pattern> rules, String path) {
        for (Pattern r : rules) {
            if (r.matcher(path).matches()) return true;
        }
        return false;
    }

    /** uuid без дефисов в нижнем регистре; null → "" (не совпадёт ни с одним uuid). */
    static String norm(String uuid) {
        return uuid == null ? "" : uuid.replace("-", "").toLowerCase(Locale.ROOT);
    }
}
