package com.pwp.api.core;

import static com.pwp.api.util.Urls.enc;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.pwp.api.util.ServerThread;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collection;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Единственный HTTP-клиент PWP к core-service (заменил {@code CoreServerApi} и клиентский
 * {@code CoreAPI}).
 *
 * <p>Все методы асинхронные: возвращают {@link CompletableFuture}, который завершается
 * разобранным JSON-ответом при коде 200/201 и {@code null} при ошибке сети/сервера
 * (ошибка уже залогирована). Future никогда не завершается исключением.
 *
 * <p>Результат на главный поток сервера — через
 * {@link ServerThread#thenOnServer}. Блокирующее ожидание {@link #await} разрешено только
 * в фоновых потоках: на главном потоке сервера оно бросает исключение.
 *
 * <p>TLS — стандартная проверка сертификатов JVM (никакого trust-all).
 * Конфигурируется сервером через {@link #configure}; на клиенте не используется.
 */
public final class CoreApi {
    private static final Logger LOG = LoggerFactory.getLogger(CoreApi.class);
    private static final Gson GSON = new Gson();
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(4, new DaemonFactory("pwp-core-api-"));

    /**
     * Ожидания {@link Retry} (спят между повторами до минуты) — свой пул: не HTTP-пул выше (он отвечает на запросы)
     * и не общий {@code ForkJoinPool.commonPool} (его делят все моды и параллельные стримы).
     */
    private static final ExecutorService RETRY_EXECUTOR =
            Executors.newFixedThreadPool(4, new DaemonFactory("pwp-core-retry-"));

    private static final HttpClient HTTP =
            HttpClient.newBuilder().connectTimeout(TIMEOUT).executor(EXECUTOR).build();

    /**
     * Запросов в полёте не больше: очередь HttpClient без предела, и несколько игроков, дёргающих запросы данных,
     * копили бы тысячи ожидающих (проверка безопасности 13.12). Сверх — сразу null, как «core недоступен».
     */
    static final int MAX_IN_FLIGHT = 256;

    private static final java.util.concurrent.Semaphore IN_FLIGHT = new java.util.concurrent.Semaphore(MAX_IN_FLIGHT);

    /** Предупреждения об отказах core — не чаще раза в 30 с на (метод, код, путь без id): игрок не льёт ими лог. */
    private static final com.pwp.api.util.RateLimiter REFUSAL_LOG = new com.pwp.api.util.RateLimiter(30_000);

    // 127.0.0.1, не localhost: Java на Windows резолвит localhost в ::1, а core слушает IPv4 loopback
    private static volatile String baseUrl = "http://127.0.0.1:8080";
    private static volatile String apiKey = "";

    private CoreApi() {}

    /** Ключ API задан (сервер с pwp-core-server) — иначе запросы core заведомо отклонятся. */
    public static boolean isConfigured() {
        return apiKey != null && !apiKey.isEmpty();
    }

    public static void configure(String url, String key) {
        baseUrl = url;
        apiKey = key;
    }

    /**
     * Блокирующее ожидание результата. Только для фоновых потоков: на главном потоке
     * сервера бросает {@link IllegalStateException} (правило «нет синхронного HTTP на тике»).
     */
    public static <T> T await(CompletableFuture<T> future) {
        if (ServerThread.isServerThread()) {
            throw new IllegalStateException(
                    "CoreApi.await на главном потоке сервера — используйте ServerThread.thenOnServer");
        }
        return future.join();
    }

    /** Паузы между повторами {@link Retry}. */
    static final long[] RETRY_DELAYS_MS = {2_000, 5_000, 10_000};

    /**
     * Повторы с общим бюджетом времени (на матч — меньше экрана итогов): core лёг целиком — первые запросы потратят
     * бюджет, остальные пойдут по одному разу, а не по 17 с на каждого игрока. Повторять можно только запросы с
     * ключом повтора ({@code Idempotency-Key}) или без побочных эффектов: иначе повтор начислит второй раз.
     * Ответ null — сеть, тайм-аут, 5xx (в том числе 503 «тот же ключ ещё в работе»), 429; деловой отказ
     * {@code success:false} (и 4xx — {@link #fromHttp}) не повторяется, кроме 409 «в работе» от старого core
     * ({@link #retryable}). Только фоновый поток.
     */
    public static final class Retry {
        private final long deadline;

        public Retry(long budgetMs) {
            this.deadline = System.currentTimeMillis() + budgetMs;
        }

        public JsonObject await(java.util.function.Supplier<CompletableFuture<JsonObject>> call) {
            JsonObject r = CoreApi.await(call.get());
            for (int i = 0; retryable(r) && i < RETRY_DELAYS_MS.length; i++) {
                long wait = Math.min(RETRY_DELAYS_MS[i], deadline - System.currentTimeMillis());
                if (wait <= 0) break;
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    LOG.warn("Core API: повтор прерван", e);
                    return null;
                }
                r = CoreApi.await(call.get());
            }
            return r;
        }
    }

    /**
     * Повторять ли ответ: null (core недоступен, 5xx — и 503 «запрос с этим ключом ещё в работе») или 409 «в работе»
     * от core до перехода на 503 — первый запрос ещё начисляет, повтор получит его сохранённый ответ.
     */
    static boolean retryable(JsonObject r) {
        if (r == null) return true;
        if (httpStatus(r) != 409 || !r.has("error") || !r.get("error").isJsonPrimitive()) return false;
        return r.get("error").getAsString().contains("in progress");
    }

    /** Запрос с повторами {@link Retry} в фоне (пул ожиданий, не commonPool): можно звать с любого потока. */
    public static CompletableFuture<JsonObject> retryAsync(
            long budgetMs, java.util.function.Supplier<CompletableFuture<JsonObject>> call) {
        return CompletableFuture.supplyAsync(() -> new Retry(budgetMs).await(call), RETRY_EXECUTOR);
    }

    // ====== PLAYER ======

    /** Игрок вошёл: создать запись или обновить ник (без лаунчера ник в БД оставался «unknown»). */
    public static CompletableFuture<JsonObject> registerPlayer(String uuid, String nickname) {
        return post("/api/v1/player/create", map("uuid", uuid, "nickname", nickname));
    }

    public static CompletableFuture<JsonObject> loadPlayer(String uuid) {
        return post("/api/v1/player/load", map("uuid", uuid));
    }

    public static CompletableFuture<JsonObject> saveStats(String uuid, JsonObject stats) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid);
        body.add("stats", stats);
        return post("/api/v1/player/save", body);
    }

    /** То же с ключом повтора: повтор с тем же ключом core не засчитает второй раз ({@code Idempotency}). */
    public static CompletableFuture<JsonObject> saveStats(String uuid, JsonObject stats, String idemKey) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid);
        body.add("stats", stats);
        return send("POST", "/api/v1/player/save", body, idemKey);
    }

    // ====== BANS ======

    /** Проверка банов онлайна: сервер передаёт игроков, получает кого кикать. */
    public static CompletableFuture<JsonObject> checkBans(JsonArray players) {
        JsonObject body = new JsonObject();
        body.add("players", players);
        return post("/api/v1/launcher/ban-check", body);
    }

    /** Бан игрока (target — ник или UUID, duration — 30m/1h/7d/perm). */
    public static CompletableFuture<JsonObject> banPlayer(String target, String reason, String duration) {
        return post("/api/v1/launcher/ban", map("target", target, "reason", reason, "duration", duration));
    }

    /**
     * Бан из панели персонала: кто банит, его уровень по этому серверу ({@code AccessLevel.name()}: op + роль — core
     * знает только роль в БД, op без роли получил бы отказ по рангу) и категория шаблона (номер дела — поле
     * {@code case} ответа).
     */
    public static CompletableFuture<JsonObject> banPlayer(
            String target, String reason, String duration, String adminUuid, String adminLevel, String category) {
        return post(
                "/api/v1/launcher/ban",
                map(
                        "target",
                        target,
                        "reason",
                        reason,
                        "duration",
                        duration,
                        "adminUuid",
                        adminUuid == null ? "" : adminUuid,
                        "adminLevel",
                        adminLevel == null ? "" : adminLevel,
                        "category",
                        category == null ? "" : category));
    }

    public static CompletableFuture<JsonObject> unbanPlayer(String target, String adminUuid) {
        return post("/api/v1/launcher/unban", map("target", target, "adminUuid", adminUuid == null ? "" : adminUuid));
    }

    public static CompletableFuture<JsonObject> unbanPlayer(String target) {
        return post("/api/v1/launcher/unban", map("target", target));
    }

    // ====== CURRENCY / XP / RANKS ======

    public static CompletableFuture<JsonObject> addCurrency(String uuid, long amount, String reason) {
        return post("/api/v1/currency/add", map("uuid", uuid, "amount", amount, "reason", reason));
    }

    public static CompletableFuture<JsonObject> addXp(String uuid, long amount, String reason) {
        return post("/api/v1/xp/add", map("uuid", uuid, "amount", amount, "reason", reason));
    }

    /** Начисления с ключом повтора ({@code Idempotency-Key}): повтор не задвоит. */
    public static CompletableFuture<JsonObject> addCurrency(String uuid, long amount, String reason, String idemKey) {
        return send("POST", "/api/v1/currency/add", map("uuid", uuid, "amount", amount, "reason", reason), idemKey);
    }

    public static CompletableFuture<JsonObject> addXp(String uuid, long amount, String reason, String idemKey) {
        return send("POST", "/api/v1/xp/add", map("uuid", uuid, "amount", amount, "reason", reason), idemKey);
    }

    public static CompletableFuture<JsonObject> checkRank(String uuid) {
        return post("/api/v1/ranks/check", map("uuid", uuid));
    }

    // ====== MATCH / REWARDS ======

    public static CompletableFuture<JsonObject> saveMatch(JsonObject matchData) {
        return post("/api/v1/match/save", matchData);
    }

    /** Запись матча с ключом повтора: повтор не создаст второй матч и не начислит задания дважды. */
    public static CompletableFuture<JsonObject> saveMatch(JsonObject matchData, String idemKey) {
        return send("POST", "/api/v1/match/save", matchData, idemKey);
    }

    public static CompletableFuture<JsonObject> calculateRewards(
            String uuid,
            String team,
            String winner,
            int kills,
            int assists,
            int vehicleKills,
            int captures,
            int revives,
            int headshots,
            int durationMinutes) {
        return post(
                "/api/v1/rewards/calculate",
                map(
                        "uuid",
                        uuid,
                        "team",
                        team,
                        "winner",
                        winner,
                        "kills",
                        kills,
                        "assists",
                        assists,
                        "vehicleKills",
                        vehicleKills,
                        "captures",
                        captures,
                        "revives",
                        revives,
                        "headshots",
                        headshots,
                        "durationMinutes",
                        durationMinutes));
    }

    // ====== COSMETICS / SKINS ======

    /** Выдача предмета. Только для серверной логики наград/кейсов — никогда по запросу клиента. */
    public static CompletableFuture<JsonObject> grantItem(String uuid, String skinId, String source) {
        return post("/api/v1/cosmetics/grant", map("uuid", uuid, "skinId", skinId, "source", source));
    }

    /** Экипировка предмета. core-service сам проверяет, что itemUuid принадлежит игроку. */
    public static CompletableFuture<JsonObject> equipItem(String uuid, String itemUuid, String slotType, String role) {
        return post(
                "/api/v1/cosmetics/equip", map("uuid", uuid, "itemUuid", itemUuid, "slotType", slotType, "role", role));
    }

    public static CompletableFuture<JsonObject> unequipItem(String uuid, String slotType, String role) {
        return post("/api/v1/cosmetics/unequip", map("uuid", uuid, "slotType", slotType, "role", role));
    }

    public static CompletableFuture<JsonObject> getCosmetics(String uuid) {
        return get("/api/v1/cosmetics/" + enc(uuid));
    }

    public static CompletableFuture<JsonObject> getSkins() {
        return get("/api/v1/skins");
    }

    public static CompletableFuture<JsonObject> saveSkin(
            String skinId,
            String name,
            String description,
            String slotType,
            String weaponTag,
            String rarity,
            String modelPath) {
        return post(
                "/api/v1/skins/save",
                map(
                        "skinId",
                        skinId,
                        "name",
                        name,
                        "description",
                        description,
                        "slotType",
                        slotType,
                        "weaponTag",
                        weaponTag,
                        "rarity",
                        rarity,
                        "modelPath",
                        modelPath,
                        "enabled",
                        true));
    }

    public static CompletableFuture<JsonObject> deleteSkin(String skinId) {
        return post("/api/v1/skins/delete", map("skinId", skinId));
    }

    // ====== КОСМЕТИКА ЭТАПА 8 (Арсенал, выдача админом) ======

    /**
     * Сетка Арсенала игрока: {@code {data: {items: [{skinId, name, slotType, rarity, weaponTag, modelPath, price,
     * owned, equipped, how, howN}], coins, level, revives, supplies, squadWins}}}.
     */
    public static CompletableFuture<JsonObject> getArsenal(String uuid) {
        return get("/api/v1/cosmetics/arsenal/" + enc(uuid));
    }

    /** Админ: завести/изменить предмет каталога с ценой в Coins (0 — не продаётся). Только после проверки ADMIN+. */
    public static CompletableFuture<JsonObject> adminSaveCosmetic(JsonObject item) {
        return post("/api/v1/admin/cosmetics/item", item);
    }

    /** Админ: выдать предмет игроку ({@code target} — uuid или ник), {@code source} ADMIN|BETA|EVENT. */
    public static CompletableFuture<JsonObject> adminGrantCosmetic(String skinId, String target, String source) {
        return post("/api/v1/admin/cosmetics/grant", map("skinId", skinId, "target", target, "source", source));
    }

    /** Админ: выдать предмет всем участникам беты (у кого есть «Основатель»): {@code {data: {participants, granted}}}. */
    public static CompletableFuture<JsonObject> adminGrantBeta(String skinId) {
        return post("/api/v1/admin/cosmetics/grant-beta", map("skinId", skinId));
    }

    // ====== CASES ======

    /** Включённые кейсы с предметами и процентами: {@code {data: [{caseId, name, price, items: [{..., chance}]}]}}. */
    public static CompletableFuture<JsonObject> getCases() {
        return get("/api/v1/cases");
    }

    /**
     * Открыть кейс (только сервер; выпадение считает core одной транзакцией). {@code requestId} — новый UUID на каждое
     * нажатие: повтор того же номера возвращает уже выпавшее без второго списания.
     */
    public static CompletableFuture<JsonObject> openCase(String uuid, String caseId, String requestId) {
        return post("/api/v1/cases/open", map("uuid", uuid, "caseId", caseId, "requestId", requestId));
    }

    /** Админ: все кейсы (и выключенные) с процентами + кандидаты из каталога (ножи, скины стволов). */
    public static CompletableFuture<JsonObject> adminCases() {
        return get("/api/v1/admin/cases");
    }

    /** Админ: сохранить кейс {caseId, name, description, price, enabled, items: [{skinId, grade, weight}]}. */
    public static CompletableFuture<JsonObject> adminSaveCase(JsonObject body) {
        return post("/api/v1/admin/cases/save", body);
    }

    /** Распылить свой экземпляр предмета кейса в Coins (только сервер): {@code {data: {coins, balance}}}. */
    public static CompletableFuture<JsonObject> salvageItem(String uuid, String itemUuid) {
        return post("/api/v1/cosmetics/salvage", map("uuid", uuid, "itemUuid", itemUuid));
    }

    // ====== LEADERBOARD ======

    public static CompletableFuture<JsonObject> getLeaderboard(String orderBy, int page, int limit) {
        return get("/api/v1/leaderboard?orderBy=" + enc(orderBy) + "&page=" + page + "&limit=" + limit);
    }

    /** Роль игрока в БД: {@code {data: {uuid, role}}} (user/support/admin/owner). Игрока нет — ошибка. */
    public static CompletableFuture<JsonObject> getPlayerRole(String uuid) {
        return get("/api/v1/player/" + enc(uuid) + "/role");
    }

    // ====== ПЕРСОНАЛ (docs/STAFF_PLAN.md) ======

    /** Переопределения таблицы прав: {@code {data:{overrides:{id: ROLE}}}}. */
    public static CompletableFuture<JsonObject> staffPermissions() {
        return get("/api/v1/staff/permissions");
    }

    /** Переопределить право ({@code role} пусто — вернуть умолчание). */
    public static CompletableFuture<JsonObject> setStaffPermission(String perm, String role, String by) {
        return post("/api/v1/admin/staff/permissions", map("perm", perm, "role", role, "by", by));
    }

    /** Строка общего журнала персонала (фоновая отправка, ответ не нужен). */
    public static CompletableFuture<JsonObject> staffAudit(JsonObject entry) {
        return post("/api/v1/staff/audit", entry);
    }

    public static CompletableFuture<JsonObject> staffAuditList(String actor, String target, int limit) {
        return get("/api/v1/admin/staff/audit?limit=" + limit
                + (actor == null || actor.isEmpty() ? "" : "&actor=" + enc(actor))
                + (target == null || target.isEmpty() ? "" : "&target=" + enc(target)));
    }

    /** Итог смены исполнителя за сутки (по ключу API — исполнитель {@code actor}, uuid игрока). */
    public static CompletableFuture<JsonObject> staffSummary(String actor) {
        return get("/api/v1/admin/staff/summary?actor=" + enc(actor));
    }

    /** Роль персонала в core (user|helper|moderator|admin|owner); право проверяет core по ключу/роли. */
    public static CompletableFuture<JsonObject> setRole(String uuid, String role) {
        JsonObject o = new JsonObject();
        o.addProperty("uuid", uuid);
        o.addProperty("role", role);
        return post("/api/v1/admin/set-role", o);
    }

    /**
     * Исключение «один компьютер на двоих» (мультиаккаунт): пара аккаунт–последнее устройство, причина обязательна;
     * право — anticheat.manage (core проверяет по ключу и роли).
     */
    public static CompletableFuture<JsonObject> multiExemption(String uuid, String reason) {
        JsonObject o = new JsonObject();
        o.addProperty("uuid", uuid);
        o.addProperty("reason", reason);
        return post("/api/v1/admin/anticheat/multi-exemption", o);
    }

    /** Карточка игрока (роль, бан, донат-тир, онлайн, античит). */
    public static CompletableFuture<JsonObject> staffPlayerCard(String uuid) {
        return get("/api/v1/admin/player/" + enc(uuid) + "/card");
    }

    public static CompletableFuture<JsonObject> staffNotes(String uuid) {
        return get("/api/v1/admin/player/" + enc(uuid) + "/notes");
    }

    public static CompletableFuture<JsonObject> addStaffNote(String uuid, String text, String by) {
        return post("/api/v1/admin/player/" + enc(uuid) + "/notes", map("text", text, "by", by));
    }

    /** Поиск аккаунта по нику/логину (для карточки офлайн-игрока). */
    public static CompletableFuture<JsonObject> staffFindUser(String query) {
        return post("/api/v1/admin/find-user", map("query", query));
    }

    /** Выдача из каталога: {kind, target, item?, amount?, reason, by}. Повтор с тем же ключом — без второй выдачи. */
    public static CompletableFuture<JsonObject> staffGrant(JsonObject body, String idemKey) {
        return send("POST", "/api/v1/admin/grant", body, idemKey);
    }

    /**
     * «Передать выше»: обращение {@code id} уходит на ступень выше уровня {@code level} исполнителя, с причиной
     * (правила — {@code TicketClaim}, отказ — error {@code ticket_*}).
     */
    public static CompletableFuture<JsonObject> escalateReport(
            long id, String by, com.pwp.api.security.AccessLevel level, String reason) {
        return escalateReport(id, by, level, reason, false);
    }

    /** То же; {@code force} — передать дело, которое ведёт другой (явно, как «Перехватить»; core пишет это в журнал). */
    public static CompletableFuture<JsonObject> escalateReport(
            long id, String by, com.pwp.api.security.AccessLevel level, String reason, boolean force) {
        JsonObject o = reportAction(java.util.List.of(id), by);
        o.addProperty("level", level.name());
        o.addProperty("reason", reason);
        if (force) o.addProperty("force", true);
        return post("/api/v1/admin/reports/escalate", o);
    }

    /** «Создать»: предмет каталога с именами на языках ({@code CatalogNames}), сразу доступен выдаче. */
    public static CompletableFuture<JsonObject> staffCreateItem(JsonObject body) {
        return post("/api/v1/admin/grant/item", body);
    }

    public static CompletableFuture<JsonObject> staffRevoke(JsonObject body) {
        return post("/api/v1/admin/revoke", body);
    }

    /** Что можно выдать: предметы каталога с именами на языках, тиры, роли. */
    public static CompletableFuture<JsonObject> staffGrantCatalog() {
        return get("/api/v1/admin/grant/catalog");
    }

    // ====== NETWORK ======

    public static CompletableFuture<JsonObject> getMatchPolicy() {
        return get("/api/v1/network/match-policy");
    }

    /** Статус всех серверов из core-service (heartbeat'ы) — для живого онлайна матчей. */
    /** Лента новостей (этап 17b) — та же, что у сайта и лаунчера. */
    public static CompletableFuture<JsonObject> news(int limit) {
        return get("/api/v1/public/news?limit=" + Math.max(1, Math.min(50, limit)));
    }

    public static CompletableFuture<JsonObject> fetchServersStatus() {
        return get("/api/v1/network/status");
    }

    /** Метрики core и heartbeat всех серверов (MSPT/TPS/heap/онлайн) — для вкладки «Сервер» админ-панели. */
    public static CompletableFuture<JsonObject> getAdminMetrics() {
        return get("/api/v1/admin/metrics");
    }

    /** Heartbeat сервера (лобби или матч). Тело собирает {@link Heartbeat}. */
    public static CompletableFuture<JsonObject> sendHeartbeat(Heartbeat heartbeat) {
        return post("/api/v1/network/heartbeat", heartbeat.toJson());
    }

    // ====== KITS ======

    public static CompletableFuture<JsonObject> getFactions() {
        return get("/api/v1/kits/factions");
    }

    public static CompletableFuture<JsonObject> getFactionKits(String faction) {
        return get("/api/v1/kits/faction/" + enc(faction.toLowerCase()));
    }

    public static CompletableFuture<JsonObject> getFactionKit(String faction, String kitName) {
        return get("/api/v1/kits/faction/" + enc(faction.toLowerCase()) + "/" + enc(kitName));
    }

    public static CompletableFuture<JsonObject> saveFactionKit(String faction, String kitName, JsonObject kitData) {
        return put("/api/v1/kits/faction/" + enc(faction.toLowerCase()) + "/" + enc(kitName), kitData);
    }

    // ====== FACTION VEHICLES ======

    public static CompletableFuture<JsonObject> getFactionVehicles(String faction) {
        return get("/api/v1/factions/" + enc(faction.toLowerCase()) + "/vehicles");
    }

    public static CompletableFuture<JsonObject> getFactionVehicle(String faction, String vehicleName) {
        return get("/api/v1/factions/" + enc(faction.toLowerCase()) + "/vehicles/" + enc(vehicleName));
    }

    public static CompletableFuture<JsonObject> saveFactionVehicle(
            String faction, String vehicleName, JsonObject data) {
        return put("/api/v1/factions/" + enc(faction.toLowerCase()) + "/vehicles/" + enc(vehicleName), data);
    }

    public static CompletableFuture<JsonObject> deleteFactionVehicle(String faction, String vehicleName) {
        return send("DELETE", "/api/v1/factions/" + enc(faction.toLowerCase()) + "/vehicles/" + enc(vehicleName), null);
    }

    // ====== МАГАЗИН (этап 8 ROADMAP) ======

    /** Витрина {@code {data: [{skinId, name, description, slotType, rarity, priceCoins, priceReal, ...}]}}. */
    public static CompletableFuture<JsonObject> getShop() {
        return get("/api/v1/shop");
    }

    /** Баланс Coins {@code {data: {balance, totalEarned, totalSpent}}}. */
    public static CompletableFuture<JsonObject> getBalance(String uuid) {
        return get("/api/v1/currency/" + enc(uuid));
    }

    /** Покупка за Coins одной транзакцией в core (только сервер): {@code {data: {balance, itemUuid}}} или error. */
    public static CompletableFuture<JsonObject> shopBuy(String uuid, String skinId) {
        return post("/api/v1/shop/buy", map("uuid", uuid, "skinId", skinId));
    }

    // ====== ПУБЛИЧНЫЙ СЕРВЕР — этап 10 ROADMAP (жалобы, наказания, Discord) ======

    /**
     * Обращение игрока — жалоба или просьба о помощи (только сервер): {@code {data: {id, result: create|merge}}} или
     * {@code error} с кодом отказа ({@code limit_*}).
     */
    public static CompletableFuture<JsonObject> sendReport(JsonObject report) {
        return post("/api/v1/reports", report);
    }

    /** Обращения с перепиской для F6: status open|closed|all, новые сверху. */
    public static CompletableFuture<JsonObject> listReports(String status, int limit) {
        return get("/api/v1/admin/reports?status=" + enc(status) + "&after=0&limit=" + limit + "&messages=1");
    }

    /** Закрыть пачкой с вердиктом; авторы получат итог и ответ. */
    public static CompletableFuture<JsonObject> resolveReports(
            Collection<Long> ids, String by, String verdict, String reply) {
        JsonObject o = reportAction(ids, by);
        o.addProperty("verdict", verdict);
        o.addProperty("reply", reply);
        return post("/api/v1/admin/reports/resolve", o);
    }

    public static CompletableFuture<JsonObject> replyReports(Collection<Long> ids, String by, String text) {
        JsonObject o = reportAction(ids, by);
        o.addProperty("text", text);
        return post("/api/v1/admin/reports/reply", o);
    }

    /**
     * «Беру в работу» ({@code release} — отпустить своё). Чужое взятое core не перехватывает и отвечает error
     * {@code ticket_taken}; переданное выше — только уровню не ниже {@code escalated_to} ({@code TicketClaim}).
     */
    public static CompletableFuture<JsonObject> claimReports(
            Collection<Long> ids, String by, com.pwp.api.security.AccessLevel level, boolean release) {
        return claimReports(ids, by, level, release, false);
    }

    /** То же; {@code force} — «Перехватить» чужое взятое (как кнопка сайта; core пишет перехват в журнал). */
    public static CompletableFuture<JsonObject> claimReports(
            Collection<Long> ids, String by, com.pwp.api.security.AccessLevel level, boolean release, boolean force) {
        JsonObject o = reportAction(ids, by);
        o.addProperty("level", level.name());
        o.addProperty("release", release);
        if (force) o.addProperty("force", true);
        return post("/api/v1/admin/reports/claim", o);
    }

    /** Ответ core с отказом по правилу обращений ({@code ticket_*}) → ключ lang; иначе null. */
    public static String ticketError(JsonObject resp) {
        if (resp == null || !resp.has("error") || !resp.get("error").isJsonPrimitive()) return null;
        String e = resp.get("error").getAsString();
        return e.startsWith("ticket_") ? "pwp_core.admin.reports.err." + e : null;
    }

    private static JsonObject reportAction(Collection<Long> ids, String by) {
        JsonObject o = new JsonObject();
        JsonArray a = new JsonArray();
        ids.forEach(a::add);
        o.add("ids", a);
        o.addProperty("by", by);
        return o;
    }

    /** Игрок дописывает в своё открытое обращение (только сервер). */
    public static CompletableFuture<JsonObject> reportMessage(long id, String uuid, String name, String text) {
        return post("/api/v1/reports/" + id + "/message", map("uuid", uuid, "name", name, "text", text));
    }

    /** Последние обращения автора с перепиской. */
    public static CompletableFuture<JsonObject> reportsBy(String uuid) {
        return get("/api/v1/admin/reports/by-reporter/" + enc(uuid));
    }

    /** Сколько на игрока жаловались: {@code {data: {open, closed, action}}}. */
    public static CompletableFuture<JsonObject> reportTarget(String uuid) {
        return get("/api/v1/admin/reports/target/" + enc(uuid));
    }

    /** Непрочитанные ответы игрокам онлайн (выданное помечается доставленным). */
    public static CompletableFuture<JsonObject> claimInbox(Collection<String> uuids) {
        JsonObject o = new JsonObject();
        JsonArray a = new JsonArray();
        uuids.forEach(a::add);
        o.add("uuids", a);
        return post("/api/v1/admin/inbox/claim", o);
    }

    /** Запись в историю наказаний: type KICK|WARN|MUTE|TEAMKILL|AFK; minutes может быть null. */
    /** Наказание с категорией шаблона (PunishTemplates); ответ — {@code {data:{case}}}, номер дела. */
    public static CompletableFuture<JsonObject> recordPunishment(
            String uuid, String type, String reason, String adminUuid, Integer minutes, String category) {
        JsonObject o = new JsonObject();
        o.addProperty("uuid", uuid);
        o.addProperty("type", type);
        o.addProperty("reason", reason == null ? "" : reason);
        if (adminUuid != null) o.addProperty("adminUuid", adminUuid);
        if (minutes != null) o.addProperty("minutes", minutes);
        if (category != null && !category.isEmpty()) o.addProperty("category", category);
        return post("/api/v1/punishments", o);
    }

    public static CompletableFuture<JsonObject> recordPunishment(
            String uuid, String type, String reason, String adminUuid, Integer minutes) {
        JsonObject o = new JsonObject();
        o.addProperty("uuid", uuid);
        o.addProperty("type", type);
        o.addProperty("reason", reason == null ? "" : reason);
        if (adminUuid != null) o.addProperty("adminUuid", adminUuid);
        if (minutes != null) o.addProperty("minutes", minutes);
        return post("/api/v1/punishments", o);
    }

    /** {@code {data: [{type, reason, minutes, admin, createdAt, expiresAt}]}} — новые сверху. */
    public static CompletableFuture<JsonObject> getPunishments(String uuid) {
        return get("/api/v1/admin/player/" + enc(uuid) + "/punishments");
    }

    /** Код привязки Discord: {@code {data: {code, ttlSeconds}}}. */
    public static CompletableFuture<JsonObject> discordCode(String uuid) {
        return post("/api/v1/discord/code", map("uuid", uuid));
    }

    // ====== ВОЗВРАЩАЕМОСТЬ И ОБРАТНАЯ СВЯЗЬ — этапы 6–7 беты ======

    /**
     * Задания недели игрока: {@code {data: {weekStart, endsAt, quests: [{id, kind, target, progress, done, rewardXp,
     * rewardCoins}], level: {level, xp, cost}, founder}}}.
     */
    public static CompletableFuture<JsonObject> getQuests(String uuid) {
        return get("/api/v1/quests/" + enc(uuid));
    }

    /** Праздничный сезон для серверов: событие, фаза, моменты (перемирие) с наградой, флаги боя. */
    public static CompletableFuture<JsonObject> getSeason() {
        return get("/api/v1/network/season");
    }

    /** Праздничное событие игрока: валюта, магазин дня, «Ночной рынок», дорожка, задания события. */
    public static CompletableFuture<JsonObject> getEventState(String uuid) {
        return get("/api/v1/events/player/" + enc(uuid));
    }

    /** Купить вещь магазина дня / рынка (только сервер; цену и наличие проверяет core). */
    public static CompletableFuture<JsonObject> buyEventItem(String uuid, String skinId) {
        return post("/api/v1/events/buy", map("uuid", uuid, "skinId", skinId));
    }

    /** Момент события прошёл (перемирие): кто был в бою — получит награду момента. */
    public static CompletableFuture<JsonObject> reportEventMoment(
            String eventId, String momentId, java.util.List<String> uuids) {
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("eventId", eventId);
        body.put("momentId", momentId);
        body.put("uuids", uuids);
        return post("/api/v1/events/moment", body);
    }

    /** «Баг или идея» (только сервер): {@code {kind, uuid, name, server, map, mode, pos, versions, text, log}}. */
    public static CompletableFuture<JsonObject> sendFeedback(JsonObject feedback) {
        return post("/api/v1/feedback", feedback);
    }

    /** Сообщения игроков для админа, новые сверху; {@code status} — open (незаконченные) или closed. */
    public static CompletableFuture<JsonObject> listFeedback(String status, int limit) {
        return get("/api/v1/admin/feedback?newest=1&status=" + enc(status) + "&limit=" + limit);
    }

    /** Свои баги и идеи игрока со статусами и ответами. */
    public static CompletableFuture<JsonObject> feedbackBy(String uuid) {
        return get("/api/v1/admin/feedback/by-player/" + enc(uuid));
    }

    /** Игрок дописывает в свой баг или идею (только сервер). */
    public static CompletableFuture<JsonObject> feedbackMessage(long id, String uuid, String name, String text) {
        return post("/api/v1/feedback/" + id + "/message", map("uuid", uuid, "name", name, "text", text));
    }

    /** Статус ({@code ""} — не менять) и/или ответ автору ({@code ""} — без ответа). */
    public static CompletableFuture<JsonObject> answerFeedback(long id, String by, String status, String reply) {
        return post("/api/v1/admin/feedback/" + id + "/update", map("by", by, "status", status, "reply", reply));
    }

    /** События воронки пачкой (только сервер): {@code {server, events: [{uuid, step, at}]}}. */
    public static CompletableFuture<JsonObject> sendFunnelEvents(JsonObject batch) {
        return post("/api/v1/metrics/events", batch);
    }

    // ====== ДИВИЗИИ (составы) ФРАКЦИЙ — этап 6 ROADMAP ======

    /** {@code {data: [{faction, divisionId, displayName, modes, mapSizes, vehicles: [...]}]}}. */
    public static CompletableFuture<JsonObject> getFactionDivisions(String faction) {
        return get("/api/v1/factions/" + enc(faction.toLowerCase()) + "/divisions");
    }

    public static CompletableFuture<JsonObject> saveFactionDivision(
            String faction, String divisionId, JsonObject data) {
        return put("/api/v1/factions/" + enc(faction.toLowerCase()) + "/divisions/" + enc(divisionId), data);
    }

    public static CompletableFuture<JsonObject> deleteFactionDivision(String faction, String divisionId) {
        return send("DELETE", "/api/v1/factions/" + enc(faction.toLowerCase()) + "/divisions/" + enc(divisionId), null);
    }

    // ====== MAP LAYOUTS (этап 3: редактор карты) ======

    /** Версии раскладки карты без JSON: {@code {data: [{id, mapName, authorUuid, authorName, createdAt, comment}]}}. */
    public static CompletableFuture<JsonObject> listMapLayouts(String mapName) {
        return get("/api/v1/maps/" + enc(mapName) + "/layouts");
    }

    /** Последняя версия с JSON: {@code {data: {id, …, json}}}; версий нет — {@code {data: null}}. */
    public static CompletableFuture<JsonObject> getLatestMapLayout(String mapName) {
        return get("/api/v1/maps/" + enc(mapName) + "/layouts/latest");
    }

    /** Новая версия; {@code json} — раскладка в формате MapLayoutCodec (строкой). Ответ — сохранённая версия. */
    public static CompletableFuture<JsonObject> saveMapLayout(
            String mapName, String json, String authorUuid, String authorName, String comment) {
        return post(
                "/api/v1/maps/" + enc(mapName) + "/layouts",
                map("json", json, "authorUuid", authorUuid, "authorName", authorName, "comment", comment));
    }

    /** Откат = новая версия-копия {@code id}. Ответ — новая версия с JSON. */
    public static CompletableFuture<JsonObject> rollbackMapLayout(long id, String authorUuid, String authorName) {
        return post(
                "/api/v1/maps/layouts/" + id + "/rollback", map("authorUuid", authorUuid, "authorName", authorName));
    }

    // ====== VOICE MUTE ======

    public static CompletableFuture<JsonObject> voiceMute(
            String uuid, String mutedByUuid, String mutedByNickname, String reason, int durationMinutes) {
        return post(
                "/api/v1/voicemute",
                map(
                        "uuid",
                        uuid,
                        "mutedByUuid",
                        mutedByUuid,
                        "mutedByNickname",
                        mutedByNickname,
                        "reason",
                        reason != null ? reason : "",
                        "durationMinutes",
                        durationMinutes));
    }

    public static CompletableFuture<JsonObject> voiceUnmute(String uuid) {
        return post("/api/v1/voiceunmute", map("uuid", uuid));
    }

    public static CompletableFuture<JsonObject> getVoiceMute(String uuid) {
        return get("/api/v1/voicemute/" + enc(uuid));
    }

    public static CompletableFuture<JsonObject> getVoiceMutes() {
        return get("/api/v1/voicemutes");
    }

    // ====== ПОМОЩНИКИ РАЗБОРА ОТВЕТА ======

    /** true, если ответ core-service успешный ({@code success: true}). */
    public static boolean isSuccess(JsonObject response) {
        return response != null
                && response.has("success")
                && response.get("success").getAsBoolean();
    }

    /** Объект {@code data} ответа или null. */
    public static JsonObject dataObject(JsonObject response) {
        if (response == null || !response.has("data") || !response.get("data").isJsonObject()) return null;
        return response.getAsJsonObject("data");
    }

    /** Массив {@code data} ответа или null. */
    public static JsonArray dataArray(JsonObject response) {
        if (response == null || !response.has("data") || !response.get("data").isJsonArray()) return null;
        return response.getAsJsonArray("data");
    }

    // ====== HTTP ======

    // ── Кланы (docs/SOCIAL_PLAN.md §2; ClanController core, только API-ключ сервера) ──

    /** Опрос зеркала пати лобби (волна 3Б): кто у лобби на месте, ревизия зеркала; ответ — снимок или ревизия. */
    public static CompletableFuture<JsonObject> partyState(java.util.List<String> present, int since) {
        JsonObject o = new JsonObject();
        com.google.gson.JsonArray a = new com.google.gson.JsonArray();
        for (String u : present) a.add(u);
        o.add("present", a);
        o.addProperty("since", since);
        return post("/api/v1/party/state", o);
    }

    /** Действие игрока над пати в core: {@code extra} — цель, код, ответ. */
    public static CompletableFuture<JsonObject> partyAction(
            String actor, String actorName, String action, JsonObject extra) {
        JsonObject o = extra == null ? new JsonObject() : extra.deepCopy();
        o.addProperty("actor", actor);
        o.addProperty("actorName", actorName);
        o.addProperty("action", action);
        return post("/api/v1/party/action", o);
    }

    /** Мут чата в core (волна 3): срок как у бана ({@code 30m}, {@code 7d}, {@code perm}); ответ — {@code until}. */
    public static CompletableFuture<JsonObject> chatMute(String uuid, String duration, String reason, String by) {
        JsonObject o = new JsonObject();
        o.addProperty("uuid", uuid);
        o.addProperty("duration", duration);
        o.addProperty("reason", reason == null ? "" : reason);
        o.addProperty("by", by == null ? "" : by);
        return post("/api/v1/chat/mute", o);
    }

    public static CompletableFuture<JsonObject> chatUnmute(String uuid) {
        JsonObject o = new JsonObject();
        o.addProperty("uuid", uuid);
        return post("/api/v1/chat/unmute", o);
    }

    /** Публичный профиль игрока и его клан (профиль в игре, волна 3) — тот же вид, что сайту. */
    /** Публичный профиль {@code uuid} глазами {@code viewer} (приватность профиля решает core). */
    public static CompletableFuture<JsonObject> playerPublic(String uuid, String viewer) {
        return get("/api/v1/player/" + enc(uuid) + "/public?viewer=" + enc(viewer == null ? "" : viewer));
    }

    public static CompletableFuture<JsonObject> clanMe(String uuid) {
        return get("/api/v1/clans/me/" + enc(uuid));
    }

    public static CompletableFuture<JsonObject> clanList(String query) {
        return get("/api/v1/clans/list?q=" + enc(query == null ? "" : query));
    }

    /** Действие клана: {@code create|invite|apply|answer|member|leave|disband|edit|rename|chat}; тело с {@code uuid}. */
    public static CompletableFuture<JsonObject> clanAction(String action, JsonObject body) {
        return post("/api/v1/clans/" + action, body);
    }

    /** Журнал клана (офицер+; право проверяет core по {@code ClanRules.Action.VIEW_JOURNAL}). */
    public static CompletableFuture<JsonObject> clanJournal(String uuid) {
        return get("/api/v1/clans/journal/" + enc(uuid));
    }

    public static CompletableFuture<JsonObject> clanChatHistory(long clanId) {
        return get("/api/v1/clans/chat/" + clanId);
    }

    public static CompletableFuture<JsonObject> clanChatFeed(java.util.Collection<Long> clans, long after) {
        StringBuilder b = new StringBuilder();
        for (Long id : clans) {
            if (b.length() > 0) b.append(',');
            b.append(id);
        }
        return get("/api/v1/clans/chat-feed?after=" + after + "&clans=" + b);
    }

    // ── Сообщество: настройки, друзья, ЛС (docs/SOCIAL_PLAN.md §6; SocialController core) ──

    /** Действующие настройки сообщества: {@code {values: {ключ: число}}}. */
    public static CompletableFuture<JsonObject> socialConfig() {
        return get("/api/v1/social/config");
    }

    /** Поля настроек с границами — форма админа. */
    // ── Модерация кланов (docs/CLAN_ROLES_PLAN.md §3): уровень присылает сервер, core проверяет ClanAdminRules ──

    public static CompletableFuture<JsonObject> adminClanSearch(String query) {
        return get("/api/v1/admin/clans/search?q=" + enc(query == null ? "" : query));
    }

    public static CompletableFuture<JsonObject> adminClanCard(long id) {
        return get("/api/v1/admin/clans/card/" + id);
    }

    public static CompletableFuture<JsonObject> adminClanAction(JsonObject body) {
        return post("/api/v1/admin/clans/action", body);
    }

    public static CompletableFuture<JsonObject> adminSocialConfig() {
        return get("/api/v1/admin/social/config");
    }

    public static CompletableFuture<JsonObject> adminSocialConfigSet(String key, int value, String by) {
        JsonObject o = new JsonObject();
        o.addProperty("key", key);
        o.addProperty("value", value);
        o.addProperty("by", by);
        return post("/api/v1/admin/social/config", o);
    }

    /** Друзья игрока (со статусом «в лобби / в матче / не в сети»), заявки, блок-лист, недавние. */
    public static CompletableFuture<JsonObject> friends(String uuid) {
        return get("/api/v1/social/friends/" + enc(uuid));
    }

    /**
     * Действие с друзьями: {@code request|answer|cancel|remove|block|unblock}; тело с {@code uuid}, {@code name} и
     * {@code target}/{@code targetUuid}/{@code from}/{@code accept}.
     */
    public static CompletableFuture<JsonObject> friendAction(String action, JsonObject body) {
        return post("/api/v1/social/friends/" + action, body);
    }

    public static CompletableFuture<JsonObject> directMessage(String uuid, String name, String to, String text) {
        JsonObject o = new JsonObject();
        o.addProperty("uuid", uuid);
        o.addProperty("name", name);
        o.addProperty("to", to);
        o.addProperty("text", text);
        return post("/api/v1/social/dm", o);
    }

    public static CompletableFuture<JsonObject> directHistory(String uuid, String other) {
        return get("/api/v1/social/dm/" + enc(uuid) + "/" + enc(other));
    }

    /** Новые ЛС и события для онлайна сервера; {@code -1} — первый опрос (вернёт только «с какого места»). */
    public static CompletableFuture<JsonObject> socialFeed(
            java.util.Collection<String> uuids, long afterDm, long afterEvent) {
        JsonObject o = uuidsBody(uuids);
        o.addProperty("afterDm", afterDm);
        o.addProperty("afterEvent", afterEvent);
        return post("/api/v1/social/feed", o);
    }

    /** Друзья и блок-листы онлайна: {@code {friends: {uuid: [uuid…]}, blocked: {uuid: [uuid…]}}}. */
    public static CompletableFuture<JsonObject> socialRelations(java.util.Collection<String> uuids) {
        return post("/api/v1/social/relations", uuidsBody(uuids));
    }

    private static JsonObject uuidsBody(java.util.Collection<String> uuids) {
        JsonObject o = new JsonObject();
        JsonArray a = new JsonArray();
        for (String u : uuids) a.add(u);
        o.add("uuids", a);
        return o;
    }

    // ── Турниры (docs/SOCIAL_PLAN.md §3; TournamentController core) ──

    public static CompletableFuture<JsonObject> tournamentsMe(String uuid) {
        return get("/api/v1/tournaments/me/" + enc(uuid));
    }

    /** Страница турнира с составами (uuid + ник); {@code admin} — с черновиками. */
    public static CompletableFuture<JsonObject> tournamentView(long id, boolean admin) {
        return get(admin ? "/api/v1/admin/tournaments/" + id : "/api/v1/tournaments/view/" + id);
    }

    /** Действие игрока: {@code register|join|leave}; тело с {@code uuid}, {@code id}. */
    public static CompletableFuture<JsonObject> tournamentAction(String action, JsonObject body) {
        return post("/api/v1/tournaments/" + action, body);
    }

    public static CompletableFuture<JsonObject> tournamentsPending() {
        return get("/api/v1/tournaments/pending");
    }

    public static CompletableFuture<JsonObject> tournamentClaim(long id, int match, String server) {
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        o.addProperty("match", match);
        o.addProperty("server", server);
        return post("/api/v1/tournaments/claim", o);
    }

    public static CompletableFuture<JsonObject> tournamentRelease(long id, int match) {
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        o.addProperty("match", match);
        return post("/api/v1/tournaments/release", o);
    }

    /** Итог с сервера матча. */
    public static CompletableFuture<JsonObject> tournamentResult(long id, int match, long winner, String by) {
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        o.addProperty("match", match);
        o.addProperty("winner", winner);
        o.addProperty("by", by);
        return post("/api/v1/tournaments/result", o);
    }

    public static CompletableFuture<JsonObject> adminTournaments() {
        return get("/api/v1/admin/tournaments");
    }

    /** Управление: {@code status} {status, by}, {@code result} {match, winner, by}, {@code reset} {match}. */
    public static CompletableFuture<JsonObject> adminTournament(long id, String action, JsonObject body) {
        return post("/api/v1/admin/tournaments/" + id + "/" + action, body);
    }

    private static CompletableFuture<JsonObject> get(String path) {
        return send("GET", path, null);
    }

    private static CompletableFuture<JsonObject> post(String path, Object body) {
        return send("POST", path, body);
    }

    private static CompletableFuture<JsonObject> put(String path, Object body) {
        return send("PUT", path, body);
    }

    private static CompletableFuture<JsonObject> send(String method, String path, Object body) {
        return send(method, path, body, null);
    }

    private static CompletableFuture<JsonObject> send(String method, String path, Object body, String idemKey) {
        HttpRequest request;
        try {
            HttpRequest.BodyPublisher publisher = body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(GSON.toJson(body), StandardCharsets.UTF_8);
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(baseUrl + path))
                    .timeout(TIMEOUT)
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .method(method, publisher);
            if (idemKey != null) b.header("Idempotency-Key", idemKey);
            request = b.build();
        } catch (IllegalArgumentException e) {
            LOG.warn("Core API: некорректный запрос {} {}", method, path, e);
            return CompletableFuture.completedFuture(null);
        }
        if (!IN_FLIGHT.tryAcquire()) {
            com.pwp.api.util.LogOnce.warn(
                    LOG,
                    "core_in_flight",
                    "Core API: " + MAX_IN_FLIGHT + " запросов в полёте — новые отклоняются",
                    null);
            return CompletableFuture.completedFuture(null);
        }
        return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .whenComplete((r, e) -> IN_FLIGHT.release())
                .thenApply(response -> parse(method, path, response))
                .exceptionally(error -> {
                    Throwable cause =
                            error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
                    LOG.warn("Core API {} {} не выполнен: {}", method, path, cause.toString());
                    return null;
                });
    }

    /**
     * Тело ответа core в лог — не длиннее 300 знаков: отказы сейчас короткие, но целиком тело уйдёт в лог сервера и с
     * будущими полями (токен, почта), а огромная страница ошибки прокси раздувает файл.
     */
    static String logBody(String body) {
        if (body == null) return "";
        return body.length() <= 300 ? body : body.substring(0, 300) + "…(" + body.length() + ")";
    }

    private static JsonObject parse(String method, String path, HttpResponse<String> response) {
        int code = response.statusCode();
        if (code >= 400 && code < 500 && code != 408 && code != 429) {
            // Деловой отказ (400 мусор, 403 нет права, 404, 409) — не «core недоступен»: вызывающий видит
            // success:false, текст ошибки и код в поле HTTP_STATUS. null — сеть, тайм-аут, 5xx, 408 и 429 (их повторяет
            // Retry).
            if (REFUSAL_LOG.tryAcquire(method + code + path.replaceAll("[0-9a-fA-F-]{8,}|\\d+", "*"))) {
                LOG.warn("Core API {} {} вернул {}: {}", method, path, code, logBody(response.body()));
            }
            return refusal(code, response.body());
        }
        if (code != 200 && code != 201) {
            LOG.warn("Core API {} {} вернул {}: {}", method, path, code, logBody(response.body()));
        }
        JsonObject r = fromHttp(code, response.body());
        if (r == null && (code == 200 || code == 201)) LOG.warn("Core API {} {}: ответ не JSON-объект", method, path);
        return r;
    }

    /**
     * Ответ core по коду. null — «core недоступен» (сеть, 5xx, 408, 429, не JSON): такое повторяет {@link Retry}.
     * Прочие 4xx (400 неверный запрос, 403 нет права, 404 нет такого) — отказ {@code success:false} с полем
     * {@code httpStatus} и текстом core: раньше и они были null, игрок видел «core недоступен», а Retry долбил
     * заведомо отказной запрос до конца бюджета.
     */
    static JsonObject fromHttp(int code, String body) {
        if (code == 200 || code == 201) {
            try {
                return GSON.fromJson(body, JsonObject.class);
            } catch (JsonParseException e) {
                LOG.debug("Core API: тело не JSON", e);
                return null;
            }
        }
        if (code >= 500 || code == 408 || code == 429 || code < 400) return null;
        JsonObject out = new JsonObject();
        out.addProperty("success", false);
        out.addProperty("httpStatus", code);
        String error = "http " + code;
        try {
            JsonObject parsed = body == null || body.isBlank() ? null : GSON.fromJson(body, JsonObject.class);
            if (parsed != null) {
                for (String k : new String[] {"error", "message", "title"}) {
                    if (parsed.has(k) && parsed.get(k).isJsonPrimitive()) {
                        error = parsed.get(k).getAsString();
                        break;
                    }
                }
            }
        } catch (JsonParseException | IllegalStateException e) {
            LOG.debug("Core API: тело отказа {} не JSON", code, e);
        }
        out.addProperty("error", error);
        return out;
    }

    /** Поле ответа с HTTP-кодом делового отказа (4xx); в ответах 200 его нет. */
    public static final String HTTP_STATUS = "httpStatus";

    /** HTTP-код отказа core (403, 429 …) или 0: ответ успешный либо core не ответил вовсе (null). */
    public static int httpStatus(JsonObject response) {
        if (response == null || !response.has(HTTP_STATUS)) return 0;
        try {
            return response.get(HTTP_STATUS).getAsInt();
        } catch (RuntimeException e) {
            LOG.warn("Core API: поле {} не число", HTTP_STATUS, e);
            return 0;
        }
    }

    /** Отказ 4xx как ответ {@code success:false}: тело core, если это JSON-объект, иначе пустое, + код. */
    static JsonObject refusal(int code, String body) {
        JsonObject o = null;
        try {
            o = body == null || body.isBlank() ? null : GSON.fromJson(body, JsonObject.class);
        } catch (JsonParseException e) {
            LOG.debug("Core API: тело отказа {} не JSON", code, e);
        }
        if (o == null) o = new JsonObject();
        o.addProperty("success", false);
        if (!o.has("error")) o.addProperty("error", "http " + code);
        o.addProperty(HTTP_STATUS, code);
        return o;
    }

    static JsonObject map(Object... keysValues) {
        JsonObject obj = new JsonObject();
        for (int i = 0; i < keysValues.length; i += 2) {
            String key = (String) keysValues[i];
            Object val = keysValues[i + 1];
            if (val instanceof String s) obj.addProperty(key, s);
            else if (val instanceof Number n) obj.addProperty(key, n);
            else if (val instanceof Boolean b) obj.addProperty(key, b);
        }
        return obj;
    }

    private static final class DaemonFactory implements java.util.concurrent.ThreadFactory {
        private final AtomicInteger counter = new AtomicInteger();
        private final String prefix;

        DaemonFactory(String prefix) {
            this.prefix = prefix;
        }

        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, prefix + counter.incrementAndGet());
            t.setDaemon(true);
            return t;
        }
    }
}
