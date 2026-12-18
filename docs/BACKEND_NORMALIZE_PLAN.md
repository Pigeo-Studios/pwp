# План нормализации бэкенда PWP

Статус: аудит 09.12.2026, код не менялся. Охват: `core-service`, клиент core в модах (`CoreApi`), сеть мода (`Net`,
`DataRequests`, legacy `PacketHandler`), общие правила `pwp-logic/src/progress`, боты `bots/`.
Метод: чтение исходников и счёт `grep` по дереву; всё, что ниже названо «N мест», посчитано, а не оценено. Секреты
(`config.json`, `bots/config.py`, ключи) не читались и не приводятся. Строки указаны на 09.12 и уезжают при правках —
искать по имени метода.

**Состояние на 18.12.2026** (остальное в тексте ниже — аудит 09.12, номера строк уехали):
- S7 — сделано: `Idempotency-Key` (`api/Idempotency`, мод — `CoreApi.Retry`) и ключ матча `match_history.match_key`
  UNIQUE (`MatchRepository.saveMatch(match, key)`, ключ — `matchKey` тела или `Idempotency-Key`; повтор — тот же
  `matchId` без начислений). Колонка новая, у старых строк NULL — индекс встаёт без чистки, сбой индекса старт не роняет.
  Спул несохранённых матчей в моде — нет.
- S11/B1 этап 3 — сделано: `ApiErrors` (один конверт, текст исключений не уходит, битый JSON — 400).
- B1 этап 7 (коды по смыслу) — частично: 400/404/409 на путях, которые зовёт только мод (`xp`, `currency`,
  `player/load|create|save`, `shop/buy`, `match/save`). Пути лаунчера, `/auth`, `/account` и деловые отказы `/admin/*`
  остаются «200 + success:false»: лаунчер не читает тело не-2xx, сайт на 401/403 теряет код отказа (`core-site.md`).
- S9, S10 — сделано ранее (`CaseRepository.openCase` нет, `player/ban` — 410).
- Этап 5 (версия миграций, `schema_migrations`) — не начат: в тестах core нет БД (ни Testcontainers, ни H2), а
  условие этапа — тест на пустой БД. Нужен выбор владельца (п. 9 раздела 5).
- ROADMAP №14: мёртвые `/admin/pending-resets`, `/admin/resolve-reset`, `/admin/audit` (отдавал IP журнала без
  `player.private`) и страница `/admin/dashboard` удалены 18.12.

Как читать: раздел 2 отсортирован по вреду. Метки: **S** — безопасность / потеря данных, **B** — баг, **D** — дубль,
**C** — стиль/согласованность. Идентификаторы `S1…` используются в плане этапов (раздел 4).

---

## 1. Карта бэкенда

| Область | Классы / файлы | Как устроено |
|---|---|---|
| Запуск и маршрутизация | `core-service/.../CoreApplication.java` | Javalin, один `before("/api/*")` → `AuthMiddleware.handle`; второй `before("/api/v1/admin/*")` → `AdminController.verifyAdmin` (стр. 70, 86). Контроллеры — по классу на область, регистрация маршрутов в конструкторе (`new XController(app)`). Обработчика исключений (`app.exception`) нет. |
| Аутентификация | `auth/AuthMiddleware`, `auth/AccessPolicy`, `auth/ClientIp` | Три пути: API-ключ (Bearer, серверы и боты), сессия лаунчера (HMAC `X-PWP-Sign` от `ts:path` + токен в заголовке/теле/query), launch-токен агента античита. `AccessPolicy`: список `SERVER_ONLY` (regexp «МЕТОД путь») + правило «сессия меняет только свой uuid». |
| Права админа | `AdminController.verifyAdmin` (стр. 744) | Сессия с ролью `admin`/`owner` в БД либо API-ключ. Роль `moderator` в этой проверке не участвует. |
| Контракт ответа | `model/ApiResponse` | `{success, error, data}`; ошибка в большинстве мест — HTTP 200 + `success:false`. Параллельно — исключения Javalin (`BadRequestResponse` и т. п.) с нетипизированным телом. |
| Контроллеры | `api/*` (≈ 36 файлов), `holiday/HolidayController`, `events/EventsController` | Крупнейшие: `AdminController` 832, `AnticheatController` 904, `LauncherController` 790, `AuthController` 645, `ClanController` 512, `NetworkController` 438. Эталон валидации — `ProgressController`/`CommunityController`/`HolidayController` (хелперы `body/str/uuid`, `BadRequestResponse`). |
| Репозитории / SQL | `db/*Repository`, `db/*Schema`, `cases/CaseService`, `holiday/HolidayRepository` | Сырой JDBC + Hikari, `try (Connection …)` в каждом методе (360 вызовов `getConnection`, из них 50 — прямо в контроллерах). Транзакции вручную (`setAutoCommit(false)`) в 7 файлах. Монолиты: `ClanRepository` 1367, `PlayerRepository` 1044, `DatabaseManager` 918. |
| Схема и миграции | `db/DatabaseManager.createTables`, `MatchPlayerColumns.migrations`, `SocialSchema.migrations`, `core-service/sql/*.sql` | `CREATE TABLE IF NOT EXISTS` (85 в Java) + россыпь `ALTER … ADD COLUMN` в `try/catch` + `migrationFailed` (глушит коды 1050/1060/1061/1091/1826). Таблицы версий нет. Те же таблицы описаны в `sql/schema.sql` + 22 `migration_*.sql` (99 `CREATE TABLE`). |
| Публичное API | `PublicController`, `PublicStats`, `PublicStatsRepository`, `PublicServerView`, `SeedingView`; пути `/api/v1/public/*` | Без ключа, лимит 120/мин на IP (`AuthMiddleware.PUBLIC_PER_MINUTE`), кэш 60 с. Тесты: `PublicSiteTest`, `PublicStatsTest`, `PublicServerViewTest`, `PublicQuestsTest`. |
| События (SSE) | `events/EventHub`, `EventsController`, `EventWatch` | Кольцо 256 событий, `Last-Event-ID`, ≤300 байт, лимит потоков на IP. Покрыто тестами (`EventHubTest`, `EventsControllerTest`, `EventWatchTest`). |
| Праздники/кейсы/кланы/социалка | `holiday/*`, `cases/*`, `db/Clan*`, `db/FriendRepository`, `db/TournamentRepository` | Своя логика в `core`, правила — общие из `pwp-logic/src/progress` (`sourceSets.main.java.srcDir`, `core-service/build.gradle:19`). |
| Исходящее к ботам | `bots/BotOutbox` | Файлы `tg_*.json` в папку `bots/commands` (запись через tmp+rename). Только Telegram; Discord от core ничего не получает. |
| Клиент core в модах | `pwp-core/.../api/core/CoreApi.java` (880 строк, 112 методов), `ServerThread`, `RequestGuard` | `HttpClient` на 4 потоках, таймаут 5 с, API-ключ Bearer; любая ошибка → `null` в `CompletableFuture<JsonObject>`. |
| Сеть мода | `pwp-core/.../api/net/Net.java`; `pwp-game/.../network/PacketHandler.java` (канал `pwpwarfare:main`, протокол 33); `coreclient/network/PacketHandler` (протокол 20) | Net v2 (record + `validate()`): 148 record-пакетов, 57 файлов. Legacy: 58 вызовов `registerMessage` с ручными `encode/decode/handle` в warfare `PacketHandler`. |
| Боты | `bots/telegram_bot.py`, `discord_bot.py`, `auth_handlers/*`, `news_feed.py`, `reports_feed.py`, `clan_bridge.py`, `seeding_call.py`, `tournament_feed.py` | Два процесса в одном `run.py`; в core ходят по `httpx` с Bearer-ключом; ленты `*_feed.py` — «тики» с состоянием в `*_state.json`; тексты — частично `community_texts/`, частично литералы в коде. |

Объём тестов `core-service/src/test`: 30 файлов. Не покрыто тестами совсем: `AuthMiddleware`, `AuthController`,
`AdminController` (в т. ч. `verifyAdmin`), `NetworkController`, `LauncherController`, `AnticheatController` (кроме
`AnticheatPolicy`), `PlayerController`/`PlayerRepository`, `XpRepository`, `ShopRepository`, `TournamentRepository`,
`FriendRepository`, `ClanRepository` (1367 строк; только схема ролей и админ-репозиторий), `MatchController` (кроме SQL-теста).

---

## 2. Найденные несогласованности (по вреду)

### 2.1. Безопасность и потеря данных

**S1. Профиль игрока отдаёт хеш пароля, email, HWID, IP любому игроку по uuid.**
`PlayerController.java:71` (`GET /api/v1/player/{uuid}`) и `:18` (`POST /player/load`) кладут в ответ `Player` целиком
(`model/Player.java`: `passwordHash`, `email`, `hwid`, `lastIp`, `telegramId`, `launcher2faEnabled`). `mapPlayer`
(`PlayerRepository.java:958`) заполняет их все. `AccessPolicy.denyReason` (стр. 90) пропускает любой GET сессии
(«чтение не ограничиваем»), значит запрос любого залогиненного лаунчера с чужим uuid вернёт bcrypt-хеш и привязки.
Это самая опасная находка. Нужна DTO без секретов (публичный профиль = то, что уже есть в `PublicController`).

**S2. Остальные «открытые на чтение» GET для сессии, которые не должны быть открыты.**
Тот же корень (`AccessPolicy:90`):
`GET /api/v1/auth/profile-by-tg?telegram_id=` (`AuthController.java:277`) — по Telegram id возвращает `uuid`, `login`,
маскированный email, роль: перебор/сопоставление аккаунтов; нужен только боту → в `SERVER_ONLY`.
`GET /api/v1/discord/by-uuid|by-discord` (`CommunityController.java:83,90`) — связь Discord↔uuid.
`GET /api/v1/currency/{uuid}` (`CurrencyController.java:45`), `/xp/{uuid}`, `/cosmetics/{uuid}`, `/quests/{uuid}`,
`/events/player/{uuid}`, `/voicemute/{uuid}`, `/voicemutes` (`VoiceMuteController.java:60`) — чужой кошелёк и состояние.
`GET /api/v1/network/status` (`NetworkController.java:68`) — в ответе `ip`/`port` каждого сервера. Правило должно быть
обратным: GET сессии — по белому списку (свой uuid или публичные данные), остальное — только ключ.

**S3. `/api/v1/admin/*` целиком минует лимиты и `AccessPolicy`.**
`AuthMiddleware.PUBLIC_PATHS` содержит `"/api/v1/admin/"` (стр. 37) и возвращает до rate limit; право проверяет только
`before("/api/v1/admin/*")` (`CoreApplication.java:86`). Следствия: (а) подбор API-ключа/токена через `/admin/*` не
ограничен по частоте; (б) любой новый маршрут `/admin/*` защищён только этим одним фильтром — это правильно, но теста,
фиксирующего инвариант «каждый `/admin/*` без ключа → 401», нет; (в) 29 вызовов `verifyAdmin(ctx)` внутри хэндлеров
(`AdminController`, `ReportController`, `NewsController`, …) — мёртвые дубли фильтра, вводят в заблуждение (комментарий
`CoreApplication.java:83` прямо говорит, что их можно убрать).

**S4. Сравнение API-ключей не за константное время и в двух местах по-разному.**
`AuthMiddleware.java:85` (`Arrays.asList(keys).contains`), `AdminController.java:770` (`key.equals`). Рядом для HMAC есть
`constantTimeEquals` (стр. ~255). Один метод `ApiKeys.matches(token)` на `MessageDigest.isEqual`.

**S5. Хардкод-секрет «подписи лаунчера» в двух файлах ботов.**
`bots/auth_handlers/utils.py:8` и `bots/discord_bot.py:25` — одна и та же константа `LAUNCHER_SECRET` в исходниках
репозитория; ею подписывается `X-PWP-Sign`. Подпись бесполезна: бот ходит с API-ключом, а core проверяет ключ раньше
HMAC (`AuthMiddleware.java:80-92`, возврат до ветки сессии), и HMAC всё равно считается по секрету сессии из БД, а не
по такой константе. Значение считать скомпрометированным (в git), код — удалить вместе с заголовком.
Там же `admin_headers()` шлёт `X-Admin-UUID`, который core нигде не читает (поиск по репозиторию — 0 совпадений в Java).

**S6. Публичные пути без лимита по IP.**
`PUBLIC_PATHS` (стр. 28–42) возвращается до `checkIpRateLimit`: `launcher/logs` (запись в БД до 500 записей на запрос;
проверка размера по `ctx.contentLength()`, при chunked он `-1` и ограничение не срабатывает — `LauncherController.java:244`,
общий потолок тела 64 МБ, `CoreApplication.java:64`), `launcher/p5/*`, `auth/verify-2fa` (свой лимит 10/мин на IP,
но без счётчика на uuid — 6-значный код перебирается с ротацией IP), `launcher/anticheat/artifact/`.
Лимиты (`AuthMiddleware` два набора `ConcurrentHashMap`, `AuthController.loginBuckets`, `RateBucket` ×2 класса,
`resetBuckets`) — три разных реализации одного и того же.

**S7. Match save и начисления — без идемпотентности и без очереди повтора: матч теряется при недоступном core.**
`MatchStatsTracker.java:654` вызывает `CoreApi.saveMatch`, затем отдельными запросами `addXp` (:669), `addCurrency` (:670),
`checkRank`, `saveStats` (:698) — 4+N вызовов на игрока, каждый без `requestId` и без повторной попытки
(`CoreApi.send` :818 при любой ошибке возвращает `null`, строка лога «Core API may be down» — и всё). Итог: если core
лежит 5 секунд в конце матча, матч и награды пропадают без следа; если «повторять руками» — начисления задвоятся.
`MatchController.java:23` — ключ матча не принимается (в отличие от `cases/open` с `requestId UNIQUE`). Нужен `matchKey`
(UUID матча) с UNIQUE в `match_history`, один составной эндпоинт, и локальный «спул» несохранённых матчей в моде.

**S8. Миграции схемы: нет версии, ошибки глушатся, часть DDL исполняется при каждом старте.**
`DatabaseManager.java:222-350`: десятки `ALTER` в `try/catch (Exception ignored) { migrationFailed(...) }`. Любой код, не
входящий в список из 5 «безобидных» (например 1064 — синтаксис, 1054 — нет колонки, 1146 — нет таблицы), уходит в
`log.warn` и старт продолжается с неполной схемой: падение проявится позже случайным 500. `:262`
`DROP TABLE IF EXISTS server_tokens` выполняется на каждом старте (таблица легаси и пустая, но DDL-удаление в бою без
версии — прецедент; правило AGENTS «удалять только с ок владельца» формально нарушено кодом). Две «истины» схемы:
Java (85 таблиц) и `sql/*.sql` (99), сверка только по подмножеству (`CosmeticSchemaTest`).

**S9. Мёртвый небезопасный код: `CaseRepository.openCase` (стр. 137).**
Розыгрыш через `Math.random()`, вызывающих нет (grep по `openCase(` пуст). Рабочий путь — `CaseService` (SecureRandom).
Удалить, чтобы никто не подключил по ошибке.

**S10. Заглушка-успех: `POST /api/v1/player/ban`** (`PlayerController.java:131`) отвечает `success:true "not implemented"`.
Вызывающий считает бан выполненным. Параллельно три живых пути бана (см. D1).

**S11. `ctx.bodyAsClass` без перехвата + нет глобального обработчика ошибок.**
`JsonSyntaxException`/`NullPointerException` в хэндлере (в `AdminController`/`AuthController`/`PlayerController` тело
читается сразу `bodyAsClass`) → HTTP 500 с телом Javalin по умолчанию и без записи в лог причины. В `AuthController:358`
и `:463` текст исключения (`e.getMessage()`) уходит клиенту (`"internal error: " + …`) — утечка внутренностей;
то же в `AuthLibController.java:76-164` (9 мест, SQL-тексты ошибок игрового логина), `SkinV2Controller`, `SecurityController`.

### 2.2. Баги и несогласованность контракта

**B1. Два несовместимых формата ошибки, и HTTP-код не отражает исход.**
246 вызовов `ApiResponse.error`, из них только 39 рядом со `status(…)`: ≈ 207 ошибок возвращаются как **HTTP 200** +
`success:false`. Остальное — исключения Javalin (`BadRequestResponse`: `ProgressController` 23, `DivisionController` 16,
`MapLayoutController` 15, `NewsController` 12, `CommunityController` 12) с телом Javalin и без поля `success`; `AuthMiddleware`
бросает `UnauthorizedResponse("Access denied: …")` — тоже вне конверта. `AuthLibController.java:237` — третий формат
(`errorCode`/`cause` под Yggdrasil — он допустим, но обязан быть явно изолирован). Бот уже вынужден парсить оба
(`bots/auth_handlers/utils.py:55-60`: «ответ Javalin об ошибке — без success/error»). Статусы 4xx в коде встречаются
(400/403/404/410/413/429/500/503), но без единой таблицы.

**B2. Мод не отличает «core недоступен» от «ошибка бизнес-логики» и не имеет единого разбора конверта.**
`CoreApi.parse` (стр. 844) возвращает `null` при коде ≠ 200/201, при не-JSON и при исключении; бизнес-ошибка при этом
приходит как 200 + `success:false`, и её каждый вызывающий проверяет сам: 32 строки `"success"` в 25 файлах мода,
94 ручных извлечения `"data"`. Ретраев нет; таймаут 5 с для всех вызовов (включая `saveMatch` с большим телом и
`getSkins` на старте); пул 4 потока на все 112 методов. `ServerThread.thenOnServer/thenForPlayer` используются (68 мест),
но «голые» `CoreApi.x().thenApply/thenAccept` остаются (210 вызовов вне `await/thenOnServer`, проверить каждый на потоке).

**B3. Пагинация — четыре стиля и ни одного общего.**
`limit/offset` (`AdminController:131,261,572`), `page/limit` (`PlayerController:109`), `after`-курсор
(`NetworkController:212`, `ProgressController:114`, `ReportController:66`, `ClanController:214`, `TournamentController:133`),
фиксированный `limit` без смещения (`NewsController:41`, `PublicController:71`). Ограничения разные: 20 без потолка
(`AdminController:131`), 50/200 (стр. 261), 50 без потолка (`NetworkController:212`), `PlayerController:110` — `limit`
без верхней границы и `Integer.parseInt` без перехвата (`?limit=abc` → 500; `?limit=1000000` → выборка всей таблицы;
`page=0` → отрицательный `OFFSET`). Эндпоинт `GET /api/v1/leaderboard` доступен любой сессии.

**B4. Тихое превращение невалидного срока бана в вечный.**
`AdminController.java:63-72` и `LauncherController.java:396-405`: `parseDuration` бросает, `catch` пишет warn и оставляет
`expiresClause = "NULL"` → бан «на 2xh» становится перманентным без ответа админу об ошибке.

**B5. Один и тот же `uuid` обрабатывается пятью способами.**
`CommunityController.uuid`, `ProgressController.uuid`, `HolidayController.uuid`, `MapLayoutController.uuid`,
`CaseService.UUID_RE`, плюс `AccessPolicy.norm` (без дефисов, нижний регистр). Хранится в БД с дефисами; запрос без
дефисов пройдёт `AccessPolicy` как «свой», но может не найти строку (или создать вторую). Нужна одна
`Uuids.canonical(String)`.

**B6. Админ по API-ключу не попадает в аудит.**
`verifyAdmin` ставит `ctx.attribute("adminUuid")` только для сессии (стр. 755); при ключе атрибут пуст, и
`PunishmentRepository.addRecord(…, ctx.attribute("adminUuid"), …)` (`AdminController:80`) пишет `null` — действия
скриптов/ботов в журнале наказаний безымянны.

**B7. Награды: формула разорвана на три источника.**
XP матча — `XpRules.matchXp` в моде (`MatchStatsTracker:634`), Coins — core `RewardController` (`reward_config` из БД,
`/rewards/calculate`, `coinsFromCore` :736 — HTTP-вызов на каждого игрока) и запасной `XpRules.fallbackCoins`. Правило
«одна формула в `pwp-logic/src/progress`» (как `LevelCurve`) здесь не выполнено: при падении core игрок получает другие
Coins, а вызов `calculate` — лишний сетевой раунд на каждого (до 100+ на матч).

**B8. `login` возвращает `telegram_id` до завершения 2FA** (`AuthController:169`): неаутентифицированному вызывающему
(после правильного пароля) отдаётся Telegram-идентификатор — раскрывать не нужно, клиенту достаточно `2fa_required`.

### 2.3. Дубли

**D1. Бан реализован 3 раза** (`AdminController:55-90` + `banDevice` :789; `LauncherController:386-470`;
`HWIDBanController`; заглушка `PlayerController:131`). Общие шаги — поиск игрока, срок, `players.is_banned`, `hwid_bans`,
`ip_blocks`, запись наказания, уведомление в Telegram — написаны отдельно, с разным порядком и разной обработкой ошибок
(в `LauncherController` одно соединение без транзакции, в `AdminController` — `setBan` + отдельное соединение под
`banDevice`). Нужен `PunishmentService.ban(target, reason, duration, actor)` в одной транзакции.

**D2. Хелперы разбора ввода — копии.** `parseInt/parseLong/parse` ×7 (`AdminController:784`, `ClanController:500`,
`CommunityController:159`, `NetworkController:339`, `ProgressController:408`, `ReportController:202`,
`TournamentController:165`), `str(JsonObject,…)` ×11, `body(String)` ×6, `uuid()` ×5, `Pattern UUID` ×5. Общий
`Parse.intOr/longOr` для core уже существует по смыслу в моде (AGENTS: «числа из ввода — `Parse.intOr/floatOr`»).

**D3. SQL в контроллерах (слой нарушен).** 50 `getConnection` в `api/*` (22 в `AnticheatController`, 19 в
`AdminController`, 14 в `LauncherController`); 25 запросов `FROM players WHERE …` в 8 файлах. Повторяются одни и те же
выборки «игрок по uuid/нику/telegram_id/login».

**D4. Лимитеры скорости** — см. S6 (3 копии). **EventHub** считает свои лимиты ещё отдельно (оправданно, ключ другой).

**D5. Состояние лент ботов — копия `_load/_save` в 5 файлах** (`news_feed.py:56`, `reports_feed.py:25`, `seeding_call.py:26`,
`tournament_feed.py:37`, `clan_bridge.py:50`): одинаковое «tmp + replace». Повреждённый файл молча превращается в `{}`
(для `news_feed` это «первый запуск» — старое не шлётся, для `tournament_feed`/`reports_feed` — возможный повтор).

**D6. Бот TG и бот DS дублируют обвязку лент**: в обоих по одному циклу на `reports_feed`, `seeding_call`, `news_feed`,
`tournament_feed` (`telegram_bot.py:295-400`, `discord_bot.py:744-953`) с одинаковой логикой «опрос → pending → send →
mark_sent». Общего раннера нет, различаются только `send`.

**D7. Два API для одних данных в ботах.** `telegram_bot.py` берёт онлайн/здоровье/сидинг/квесты из `/api/v1/public/*`
(без ключа), `discord_bot.py:119-224` — из закрытых `/api/v1/network/{status,top,statistics}` с ключом (они же отдают
`ip/port`). Источник должен быть один — публичный.

**D8. Две «истины» схемы** — см. S8. **Две «истины» формулы кармы наград** — B7.

### 2.4. Стиль и единообразие

**C1. Именование путей.** Преимущественно kebab-case в сегментах (`check-ip-confirm`, `tg/set-password`,
`set-password-after-reset`, `match-policy`), но встречаются `bot-heartbeat`/`heartbeat` рядом с camel в телах; ресурсы то
во множественном (`/clans`, `/reports`, `/skins`), то в единственном (`/player/{uuid}`, `/match/save`, `/shop`,
`/xp`, `/currency`). Глаголы в путях (`/cases/open`, `/shop/buy`, `/cosmetics/salvage`, `/clans/tag-info`) — допустимо как
«команда», но смешано с REST-стилем (`PUT/DELETE /factions/{f}/vehicles/{v}`). `PATCH` нигде. Две версии префикса
(`/api/v1`, `/api/v2/skins`). Менять пути нельзя (клиенты в проде) — только зафиксировать правило для нового кода и
алиасы при необходимости.

**C2. Поля JSON.** Тела и ответы смешивают `snake_case` (`telegram_id`, `privacy_accepted`, `2fa_enabled`,
`registered_at`) и `camelCase` (`accessToken`/`access_token` принимаются оба — `AuthMiddleware.findSessionSecret`).
Ключ `2fa_required` начинается с цифры.

**C3. Пустые/«проглоченные» исключения в лог-шаблоне.** 30 мест
`catch (Exception ignored) { log.warn("Класс.Класс: исключение", ignored); }` (одна строка без контекста: какой запрос,
какой uuid). Формально правило «пустой catch запрещён» соблюдено, по сути — шум без диагностики
(`AdminController`, `LauncherController`, `CoreApplication.loadVersion`).

**C4. Регион ошибок логов.** Логи с `e.getMessage()` без стека в `MatchController` (6 мест) и `CoreApi` — теряется причина
(SQLState).

**C5. Тексты для игрока в core на русском литералами** (`BotOutbox`-сообщения «Аккаунт заблокирован», `LauncherController:585-600`,
сообщения 2FA в `AuthController:605`) и параллельные тексты в `bots/auth_handlers/cards.py`: единой точки текстов нет,
Discord получает свои строки отдельно (`discord_bot.py`), от core в Discord не уходит ничего.

**C6. Боты: `print(...)` вместо логирования** (72 вызова), нет уровней/ротации; ошибки HTTP в `discord_bot.api_get`
возвращают `None` без различия таймаута и 4xx; таймауты разные (5 / 10 / 15 / 20 с).

**C7. Состояние `bots/`.** `.gitignore` корректно скрывает `*_state.json`, `tg_sessions.json`, `notify_subs.json`
(проверено `git check-ignore`); при этом `bots/channels.json` и `dashboard.json` также только локальные — ок. Нужно, чтобы
в `docs/VPS_DEPLOY.md` было сказано, что этот набор — «данные, не код» и входит в копии.

### 2.5. Сеть мода

**N1. Legacy-пакеты с ручным разбором.** 58 `registerMessage(...)` в `pwp-game/.../network/PacketHandler.java` (+2 в
`pwp-core` `PacketHandler`, +2 `CosmeticsMod`, +1 `limit/network/NetworkHandler`) — с `encode/decode/handle` статическими
методами. В них `FriendlyByteBuf.readUtf()` без явной границы (76 вызовов на 5 с границей) — по умолчанию 32767 символов
на поле; размеры массивов (`PacketSaveKit.decode`: `new boolean[49]`, карты `slotSkins`) читаются из потока без
проверки диапазона. Новые пакеты (148 record) этого лишены (`validate()`), старые — нет.

**N2. Один пакет — несколько действий.** `PacketRequestAmmo` и `PacketRequestCrateAmmo` (`switch` по типу запроса),
`PacketDownedAction`, `PacketRadioAction`, `ClanAdmin.Act` (`op`), `AdminAction.LobbyLayer(op, layer)`,
`CoreApi.friendAction(action, …)`/`tournamentAction(action, …)` (в core это уже разные маршруты, а в моде — строка
действия). Нарушает «один пакет = одно действие»; проверка прав по ветке — каждая сама.

**N3. Версии каналов.** `pwpwarfare:main` — "33", `pwp_core_client:network` — "20", плюс `limit`/`cosmetics` вешаются на
один канал через `register(ch, id)`. Нет теста, что список регистраций только растёт (порядок id критичен при
сверке «новый пакет в конец»).

---

## 3. Единые правила и как их проверять

Каждое правило — коротко; в скобках — автоматическая проверка. Все проверки идут в `core-service/src/test` (JUnit +
Javalin на свободном порту, как `EventsControllerTest`) либо в `tools/pwp_doctor.py`, либо в тесте `pwp-logic`.

1. **Контракт ответа.** Один конверт: успех — `200` + `{success:true, data}`; ошибка — HTTP-код по смыслу + `{success:false,
   error:"<машинный_код>", message?:"<для логов>"}`. Коды: 400 неверный ввод, 401 нет/плох ключ/сессия, 403 нет права,
   404 нет объекта, 409 конфликт/повтор, 429 лимит, 5xx внутреннее. Деталей исключений клиенту не отдавать.
   Реализация: `ApiError` + `app.exception(HttpResponseException…)`, `app.exception(Exception…)` (лог со стеком +
   `{success:false,error:"internal"}`), `ctx.json(ApiResponse.error(...))` заменить на `throw ApiError.badRequest(code)`.
   Совместимость: пока старые клиенты ждут «200 + success:false» — этап с флагом `compat200` (см. раздел 4, этап 6).
   *Проверка:* тест, обходящий зарегистрированные маршруты (`app.unsafeConfig()`/реестр) и бьющий в них заведомо
   неверным телом: ответ обязан быть конвертом; 500 без `success:false` — падение теста.
2. **Права.** `/api/v1/admin/*` — только через общий фильтр (убрать 29 дублей); новое GET-чтение сессии — по белому
   списку `AccessPolicy.SESSION_READ` (свой uuid или публичные данные), иначе `SERVER_ONLY`; запись чужих данных —
   запрещена. Роли — `AccessLevel` (PLAYER<MODERATOR<ADMIN<OWNER), а не строки `"admin"`/`"owner"`.
   *Проверка:* тест «каждый маршрут из реестра попал ровно в одну категорию (public / session-own / server-only /
   admin)»; тест «`/admin/*` без ключа → 401 для каждого маршрута»; тест на `AccessPolicy`: GET чужого uuid → 403 для
   всех путей с `{uuid}`.
3. **Секреты не в ответах.** Любой ответ строится из DTO, а не из модели БД (`Player`, `PlayerProfile.player`).
   *Проверка:* тест сериализует каждый DTO профиля и ищет подстроки `passwordHash|email|hwid|lastIp|telegramId`.
   Публичное API — тест `PublicHostTest`-стиля: нет ключей `uuid|ip|port` в JSON `/api/v1/public/*`
   (рекурсивный обход ответа; исключение — явный список ников в рекордах).
4. **Валидация.** Входные числа/строки/uuid — только через `Parse`/`Uuids`/`Input` (один набор в `com.pwp.core.http`):
   длина, диапазон, формат; `limit` ограничен (по умолчанию 50, максимум 200), `offset ≥ 0`.
   *Проверка:* ArchUnit-подобный grep-тест «в `core-service/src/main` нет `Integer.parseInt(ctx.` и локальных
   `static … parseInt|parseLong|str(`».
5. **Пагинация.** Для списков с ростом — курсор `after` (id) + `limit`; для небольших справочников — без пагинации.
   Ответ: `{items:[…], next:<id|null>}`. Старые `page/limit/offset` остаются, но проходят тот же `Page.of(ctx)` с потолком.
6. **Идемпотентность записи денег/статистики.** Любой POST, меняющий баланс/XP/статистику/матч, принимает `requestId`
   (UUID) с `UNIQUE` в журнале; повтор возвращает прежний результат, не удваивает. *Проверка:* тест «два одинаковых
   `match/save` → одна запись и один набор начислений».
7. **Слои.** `api/*` не открывает соединений; SQL — в `db/*Repository`; транзакция — `Tx.run(conn -> …)` в одном
   месте. *Проверка:* grep-тест «в `core-service/src/main/java/com/pwp/core/api` нет `DatabaseManager.getConnection`»
   (с allowlist на время миграции — монотонно убывающий счётчик).
8. **Логирование.** SLF4J, один контекст на запись: метод + путь + uuid (если есть) + исключение целиком; без секретов
   (токены, коды 2FA, пароли). Ошибки интеграции с Minecraft-серверами — `warn`, ошибки БД — `error` со стеком.
   *Проверка:* grep-тест на `getMessage()` внутри `ctx.json(…)` и на шаблон `catch (Exception ignored)`.
9. **Миграции.** Версионная таблица `schema_migrations(version, applied_at)`; миграция — файл в
   `core-service/src/main/resources/migrations/NNNN_<имя>.sql` (идемпотентная, без `DROP`); ошибка миграции останавливает
   старт. `sql/schema.sql` генерируется из той же цепочки (или удаляется). Удаление таблиц/данных — только после «ок»
   владельца, запись в миграции с комментарием «OK <дата>». *Проверка:* тест поднимает пустую БД (Testcontainers
   MariaDB или H2-режим MySQL), накатывает всё, сверяет колонки с ожидаемым списком `schema.sql`.
10. **Клиент core в моде.** `CoreApi` возвращает `CoreResult<T>` (`ok(data)`, `failed(code, message, transient)`) вместо
    `null`; ретраи 2× с паузой — только для идемпотентных вызовов и `transient`; таймаут задаётся на вызов (5 с
    по умолчанию, 15 с — `saveMatch`); пул 8 потоков; несохранённые матчи — в спул-файл `pwp-spool/` и повтор по таймеру.
    *Проверка:* тест `CoreApi` на `HttpServer` JDK (ответы 200/200+success:false/500/таймаут/не-JSON) — результат
    однозначный; тест «спул переживает перезапуск».
11. **Сеть мода.** Новый пакет — только Net v2; legacy-пакет, который трогаем, переписывается на record + `validate()`;
    `readUtf(N)` с границей; один пакет — одно действие. *Проверка:* тест (pwp-logic или pwp-game) читает список
    `registerMessage` и падает, если счётчик legacy вырос; doctor-скрипт — «нет `readUtf()` без аргумента в новых файлах».
12. **Общие формулы.** Любая формула игровой экономики/прогрессии, нужная и core, и моду, — в `pwp-logic/src/progress`;
    в `core-service` и в моде — только вызов. *Проверка:* grep-тест «в `core-service/src/main` нет констант вида
    `XP_PER_LEVEL`, `* 5 + `» и тесты в `pwp-logic` на контрольные значения (уже есть для `XpRules`, `LevelCurve`).
13. **Боты.** Один HTTP-слой `bots/core_client.py` (ключ из конфига, таймауты, разбор конверта + «ответ Javalin»,
    логирование); один `feeds.py` (`load/save` состояния, общий `run_feed`); `logging` вместо `print`; данные для
    ботов — только `/api/v1/public/*` или `/api/v1/bots/*` по ключу. *Проверка:* `bots/test_*.py` + grep-тест «нет
    `httpx` вне `core_client.py`» и «нет `LAUNCHER_SECRET`».
14. **Тексты.** Сообщения core → игрок/бот — ключи (`bots/community_texts/` или lang-файл core) и один рендер на канал
    (TG HTML, DS markdown); литералов на русском в Java-классах `api/*` быть не должно. *Проверка:* doctor ищет
    кириллицу в строках `BotOutbox.send(…` вне файла текстов.

---

## 4. План по этапам

Правила для всех этапов: один этап — один коммит (`fix(core): …`/`refactor(core): …`), перед коммитом
`core-service/gradlew test` + `gradlew spotlessApply`; изменения контракта — только обратно-совместимые для текущих
лаунчера (`/api/v1/launcher/*`, `auth/*`), сайта (`/api/v1/public/*`), модов (`CoreApi`) и ботов; **никаких удалений
таблиц и данных**, `DROP`/`DELETE` только после «ок» владельца. Порядок — от вреда.

| # | Этап | Что делаем | Совместимость | Тест/проверка |
|---|---|---|---|---|
| 1 | **Закрыть утечки (S1, S2, B8)** | DTO публичного профиля вместо `Player` в `PlayerController` (стр. 18, 71); `profile-by-tg`, `discord/by-*`, `network/status` (ip/port) → `SERVER_ONLY`; GET `currency|xp|cosmetics|quests|events/player|voicemute` для сессии — только свой uuid; убрать `telegram_id` из ответа login. | Лаунчер читает «своё» — не ломается; бот и моды ходят по ключу. Перед выкаткой сверить, какие GET лаунчер реально шлёт чужому uuid (лог `Session denied`). | `AccessPolicyTest` (+GET чужого uuid), тест «в JSON профиля нет passwordHash/email/hwid/lastIp». |
| 2 | **Аутентификация (S3, S4, S5, B6)** | `ApiKeys.matches` (константное время) в одном месте; лимит по IP и на `/api/v1/admin/*` (отдельная, щадящая корзина); убрать 29 `verifyAdmin(ctx)` внутри хэндлеров; в `verifyAdmin` при ключе ставить `adminUuid="api-key"`; из ботов убрать `LAUNCHER_SECRET`/`X-PWP-Sign`/`X-Admin-UUID`. Ключ-подпись «как в git» заменить/ротировать на стороне владельца (см. открытые вопросы). | Не меняет ответов. Боты и так проходят по ключу. | Новый `AdminGuardTest`: все `/api/v1/admin/*` из реестра → 401 без ключа; тест на лимит. |
| 3 | **Единый «конверт» ошибок, ещё без смены HTTP-кодов (S11, B1 часть)** | `app.exception(...)`: любые необработанные исключения и `HttpResponseException` → `ApiResponse.error` с тем же кодом статуса, что был; убрать `e.getMessage()` из ответов (`AuthController:358,463`, `AuthLibController`, `SkinV2Controller`, `SecurityController`, `LauncherController`); завести `ApiError`. | Статусы и поле `success` как раньше; добавляется только `error`-код. Бот уже умеет «title/http N». | Тест «заведомо неверное тело → конверт» по реестру маршрутов. |
| 4 | **Деньги и матч (S7, B7)** | `matchKey` (UUID матча) в `MatchResult` + `UNIQUE` на `match_history.match_key` (новая колонка — через миграцию, без удаления); повтор `match/save` с тем же ключом возвращает первую запись; `requestId` в `xp/add`, `currency/add`, `stats/save` (таблица журнала с `UNIQUE`); мод: спул несохранённых матчей + повтор. Coins-формула — в `pwp-logic/src/progress` (`CoinRules` из `reward_config` как параметров), `rewards/calculate` остаётся для старых клиентов. | Старые моды не шлют ключ → поведение как раньше. Новые — идемпотентно. | Тест двойного `match/save`; тест спула в pwp-core; `XpRulesTest`/`CoinRulesTest`. |
| 5 | **Миграции (S8, S9, S10)** | `schema_migrations`; перенести `ALTER` из `DatabaseManager` в нумерованные миграции (идемпотентные: проверка `information_schema`); критичная ошибка — остановка старта; убрать `DROP TABLE IF EXISTS server_tokens` (оставить таблицу — удаление только с «ок»); удалить `CaseRepository.openCase`; заглушку `player/ban` — реализовать через единый `PunishmentService` (этап 6) либо вернуть 501. | Схема БД остаётся прежней; новая только `schema_migrations` и ключи. | Тест «пустая БД → все миграции → список таблиц/колонок = ожидаемый»; сверка с `sql/schema.sql`. |
| 6 | **Дубли core (D1–D3, B3–B5)** | `com.pwp.core.http`: `Parse`, `Uuids`, `Input`, `Page`; `PunishmentService.ban/unban` (одна транзакция, ошибка срока → 400, а не «навсегда»); `PlayerRepository.find*` как единственные выборки игрока; SQL из `AdminController`/`LauncherController`/`AnticheatController` — в репозитории (по 1 контроллеру на коммит, внутри этапа). | Те же пути и тела. Только `limit` получает потолок (200) — осознанное сужение. | Грепы-тесты «нет локальных parseInt/str/uuid»; тест `PunishmentService` на сроки; счётчик `getConnection` в `api/*` падает до 0 по коммитам. |
| 7 | **Контракт HTTP-кодов (B1 остальное)** | Включить правило «ошибка = 4xx/5xx» для новых клиентов: заголовок `X-PWP-Api: 2` (или версия в `CoreApi`) → коды по смыслу; без заголовка — прежний «200 + success:false». Мод, боты, сайт переводятся по очереди, потом флаг снимается. | Двойной режим, пока все клиенты не перейдут. | Параметризованный тест: оба режима для каждой группы маршрутов. |
| 8 | **Клиент core в моде (B2)** | `CoreResult<T>`; метод `CoreApi.call(...)` с таймаутом и политикой ретрая на вызов; единый разбор конверта (убрать 32 ручные проверки `"success"` и 94 `"data"` в 25 файлах — постепенно, по пакетам); пул 8; журнал `warn` со стеком; в `await` сохранить запрет на главном потоке. | Старые сигнатуры остаются как тонкие обёртки, пока не мигрирует последний вызывающий. | `CoreApiTest` на локальном `HttpServer`; существующий `CoreApiDataTest`. |
| 9 | **Сеть мода (N1–N3)** | Заморозить legacy: тест-счётчик (58) не растёт; при любой правке пакета — переписать на Net v2 с `validate()` и `readUtf(N)`; разделить «многодейственные» (`PacketRequestAmmo`, `PacketRadioAction`, `PacketDownedAction`) на пакеты по действию — **поднять `PROTOCOL_VERSION`** (канал `pwpwarfare:main` 33→34), т. к. меняется набор. Делать малыми пачками вместе с задачами владельца по этим экранам. | Меняет протокол — совместимо только с одновременным обновлением клиента и серверов (как любой релиз мода). | Тест реестра регистраций; существующие pwp-logic-тесты. |
| 10 | **Боты (D5–D7, C5, C6, S5)** | `bots/core_client.py` (единый HTTP-слой, ретраи, «Javalin»-ответы, логирование); `bots/feeds.py` (`load/save` + `run_feed(poll, send)`) — переключить 5 лент; `print` → `logging`; Discord-статус на `/api/v1/public/*`; в `docs/VPS_DEPLOY.md` описать данные ботов; уведомления core → ботам: `BotOutbox` получает канал `ds_*.json` и общий рендер из `community_texts/`. | Формат файлов `commands/tg_*.json` не меняется; `ds_*.json` — расширение. | `py -3 -m unittest …` (список из AGENTS) + новые тесты на `core_client`, `feeds`. |
| 11 | **Тесты и doctor** | Реестр маршрутов + категория (public/session/server/admin) как тест; `tools/pwp_doctor.py --backend` (грепы раздела 3: нет `Math.random` вне тестов, нет `DROP`, нет `getMessage()` в ответах, нет `print`/`LAUNCHER_SECRET` в `bots`); покрытие: `AuthMiddleware`, `AuthController` (login, 2FA, лимит), `AdminController.verifyAdmin`, `PlayerController`, `MatchController`, `XpRepository` (граница уровней). | Только проверки. | Сам этап — тесты. |
| 12 | **Документация** | `docs/API_CONTRACT.md` (конверт, коды, категории маршрутов, пагинация); 1 абзац в `AGENTS.md` «Core-service (HTTP)» со ссылкой; чек-лист «новый эндпоинт». | — | — |

Оценка: этапы 1–3 — по одному дню; 4–5 — 2–3 дня каждый (миграции и спул); 6 — 3–4 дня (много кода, но механически);
7–10 — по 2–3 дня; 11–12 — 1–2 дня. Этапы 1–3 стоит выкатить до закрытой беты — они закрывают утечку данных и
неограниченный подбор ключей.

---

## 5. Открытые вопросы и рекомендации

1. **Ротация ключей после S5.** Константа лаунчера и (возможно) ключи ботов жили в git. Рекомендация: считать константу
   утёкшей — после этапа 2 заменить API-ключи ботов/серверов (владелец, на VPS); в `AccessPolicy` ничего не зависит от
   константы, поэтому ротация безопасна. Нужен «ок» владельца на смену ключей и перезапуск служб.
2. **Нужны ли модераторам (`moderator`) права в веб-модерации?** Сейчас `verifyAdmin` пускает только `admin/owner`, а
   AGENTS описывает `AccessLevel` с MODERATOR. Рекомендация: ввести уровни на маршрут (`/admin/moderation/*` —
   MODERATOR, экономика/контент — ADMIN), `AccessLevel` вынести в общий `pwp-logic`. Решение владельца: давать ли
   модераторам доступ к веб-панели вообще.
3. **Режим ошибок «200 + success:false» → 4xx.** Рекомендация — двойной режим с заголовком (этап 7), потому что
   лаунчер (отдельный репозиторий) обновляется отдельно и опирается на конверт. Нужен ответ: можно ли ломать
   старые версии лаунчера после выхода обновления (есть ли принудительное обновление в `launcher/version`).
4. **Источник схемы: Java или SQL?** Рекомендация: нумерованные SQL-миграции в ресурсах (этап 5), `sql/schema.sql`
   генерировать из них для ручного импорта, Java-`createTables` оставить как «bootstrap» только пока нет миграции 0001.
5. **Куда девать `core ↔ bots` через файловую папку (`BotOutbox`).** Связывает core и боты одной машиной
   (`docs/HOSTING_PLAN.md`). Рекомендация: оставить, пока всё на одном VPS, но добавить HTTP-путь
   `GET /api/v1/bots/outbox?after=` с ключом (бот опрашивает) — это снимает привязку и даёт Discord.
6. **Спул несохранённых матчей: где хранить?** Рекомендация: `pwp-spool/matches/<matchKey>.json` рядом с
   `config/pwp-server.json`; на матч-серверах папка стирается (`ServerManager`) — перед удалением папки матча лобби
   должно вычитывать спул или матч хранит его в `pwp-director`-подобной внешней папке. Решение о месте — владельцу.
7. **Идемпотентность `xp/add`/`currency/add` для ручных начислений админа.** Без `requestId` ручная выдача остаётся
   возможной (повтор админом — осознанный), с `requestId` — защита от дубля скриптов. Рекомендация: `requestId`
   обязателен для API-ключа ботов/серверов, необязателен для админ-панели.
8. **Лимит 64 МБ тела** (`CoreApplication:64`) нужен лишь для скриншотов античита. Рекомендация: оставить глобально
   небольшой потолок (2 МБ), для `/launcher/anticheat/screenshot` — свой, через `ctx.req` до чтения тела.
9. **Тестовая БД для миграций.** Рекомендация: Testcontainers MariaDB (медленнее, но точнее H2). Требует Docker на CI;
   если Docker на CI не хочется — H2 в `MODE=MySQL` с ограничениями (ALTER … AFTER не поддержан), и тогда отдельный
   «дымовой» прогон миграций на стенде (`tools\pwp-local.ps1`) в чек-листе. Нужен выбор.
10. **Объём этапа 9 (сеть).** Переписать 58 legacy-пакетов разом дорого и рискованно. Рекомендация: не делать
    «большой взрыв», а подчинить правило «тронул — перепиши» и закрепить счётчик в тесте; делить многодейственные
    пакеты вместе с редизайном соответствующих экранов (радиалка техники, меню ФОБа).
