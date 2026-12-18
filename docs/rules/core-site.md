# Правила PWP: Core-service и сайт

HTTP к core, правила core, сайт и веб-модерация, события, новости, статистика, прогресс, античит.
Общие правила (сборка, конвенции кода, «не трогать», graphify) — в корневом `AGENTS.md`; этот файл — точки
входа области. Нашёл новую точку входа — допиши сюда коротко; устаревшее удаляй.

- HTTP к core — только `CoreApi`. На главном потоке сервера не ждать: `ServerThread.thenOnServer`; с игроком — `thenForPlayer` (игрок ищется заново по UUID); из пакета игрока — `guardedForPlayer` + `RequestGuard`. `CoreApi.await` — только в фоне.
- Адрес core в модах — `http://127.0.0.1:8080`, не `localhost` (на Windows резолвится в `::1`).
- В core: `/api/v1/admin/*` проверяет один `verifyAdmin` (сессия admin/owner или API-ключ); изменения экономики/матча/модерации/контента — в `AccessPolicy.SERVER_ONLY`; сессия меняет только свой uuid; `/api/v1/public/*` — без ключа, без uuid/IP/портов. IP клиента — `ClientIp.of(ctx)`.
  uuid в пути сверяется по раскодированному пути (`%2D` не обходит); тело — общий лимит 256 КБ (`AuthMiddleware`,
  исключения — там же), тело без длины — 413. Наказание с `adminUuid` — исполнитель строго старше цели (`requireOutranks`).
  Сессия лаунчера читает только белый список `AccessPolicy.SESSION_READ` (про чужого — `PUBLIC_PLAYER_VIEW`; новый GET
  для лаунчера — туда; «Сообщество» лаунчера — `/api/v1/launcher/social/*` целиком (справочник гербов — `clan/look`, позвать в клан — `clan/invite`, атлас —
  публичный `/clan-emblems.png`, его тянет Rust лаунчера), uuid только из сессии:
  `LauncherSocial.uuid`, чужой uuid в пути — отказ, поэтому история ЛС — `?with=<uuid>`); секреты аккаунта в `Player` — `transient` (в JSON не уходят). Ошибка 500 — `ApiResponse.internal(где, e)`
  (текст исключения клиенту не отдавать); числа запроса — `Params.intParam`; срок бана — `BanDuration` (мусор — ошибка).
  Начисление, которое повторяют (запись матча, XP, Coins, статистика), — с заголовком `Idempotency-Key` (`api/Idempotency.PATHS`,
  ответ хранится 7 дней); мод повторяет такие запросы через `CoreApi.Retry` (общий бюджет на матч).
- Сайт и веб-модерация — `core-service/src/main/resources/site/` (отдаёт core на `/` и `/admin/moderation`); только публичное API или `/api/v1/admin/*` с ключом, вывод — `textContent`.
  Страницы сайта сверх статистики — `SiteController` (правила — `SitePages`, SQL — `SiteRepository`, тест `SitePagesTest`):
  топ за период `/public/leaders`, бои `/public/matches`, `/public/match/{id}`, гайды `/public/guides[?q=]`/`guide/{id}`
  (`guide/*.md` кладёт в jar `processResources`), превью для мессенджеров `/p/<ник>`, `/m/<id>`, `/n/<id>` (OG-мета,
  адрес — `config.json → site.url`; картинка — `/img/hero.webp`), `/robots.txt` и `/sitemap.xml` (`SitePages.robots/sitemap`).
  Снимки сайта — `tools/site_shots.ps1` (`?nolive` глушит SSE, `-Frame` — телефон).
  Разделы сайта связаны строкой соседей `SUBNAV` (Онлайн·Бои·Статистика·Топ, Кланы·Турниры, Правила·Вопросы·Банлист·
  Поддержать, Как начать·Гайды), подстраница подсвечивает пункт меню родителя — `NAV_PARENT`; новый раздел — туда же.
  Загрузчик страницы — с `fresh('<ключ>')`: поздний ответ прошлого вызова не рисуется; якорь — через `safeDec`.
  Неизвестный якорь — раздел `#lost` («Связь потеряна»), не главная.
  Живой слой (пасхалки, находки, снег, персонажи) — блок `// ===== живой слой` в `index.html`: каждая фишка под `funSafe`,
  клавиши не ловятся в полях ввода, «Тихий режим» (футер, `html.quiet`, класс `.fun`) глушит снег, звук и полёты;
  состояние — только `localStorage pwp.fun.v1`. Новая находка — строка в `FUN_SECRETS` (подсказку видно в `#bunker`),
  команда поиска `/…` — в `funCommand`. Снег — тема сезона `particles = snow` в фазе `live`. Персонажи (`FUN_ACTORS`:
  голубь, БТР) — только из сгенерированных картинок `site/img/fun_*.webp` (детали техники — нарезкой одного эталона, см. `docs/ideas/site-fun-ideas.md` §13); нет файла — персонажа нет, кодом не рисуем.
  Гербы и теги кланов для всех — каталог `/api/v1/public/clan-look`; список `/public/clans` несёт `emblem`, `tagStyle`, `maxMembers`.
  Модерация одна — `/admin/moderation` (выход гасит сессию — `POST /api/v1/admin/logout`): жалобы, баны, **античит** (детекты с фильтрами и вердиктом, кадры, сигнатуры,
  сессии, HWID-баны) и **карточка игрока** (`/api/v1/admin/player/{uuid}/card`, поддержка, наказания, жалобы, баги);
  ссылки `#ac`, `#player/<uuid>`, `#find/<ник>` (F6 — `ModerationSite`, пульт — `OPENABLE`). Правила античита в core —
  `AnticheatPolicy`: серьёзность — из правила БД (клиенту — потолок 9), кадр экрана агент снимает только по запросу
  (`anticheat_screenshot_requests` — он же аудит: правило при кике или модератор с причиной).
  «Поддержка PWP» (`docs/SUPPORT.md`): `SupportController` (`/api/v1/public/support`, `/api/v1/admin/support`, `/admin/support/goal`, `/admin/support/free` — «Всем всё», таблица `support_config`, `freeTier` в ответе `/admin/support`, `supportFree` в `/player/{uuid}/role`), `SupportService`, выдача — `GrantController` вид `support`, сроки моду — `supportUntil` в `/player/{uuid}/role`, кабинет `/me/support`, `/me/support/wall`, `site.supportUrl` в `/public/site`.
  Аккаунт на сайте (волна 2): веб-сессия — `WebAuth` (cookie `pwp_web` HttpOnly+SameSite=Strict, Secure по
  `account.cookieSecure`; в базе только хэш, `web_sessions`, 30 дней со скольжением — `WebAccess`), вход/регистрация/обмен
  кода лаунчера/выход — `WebController` (`/api/v1/web/*`), личный кабинет — `MeController` (`/api/v1/me/*`: uuid только из
  сессии, запись — с заголовком `X-PWP-Web: 1` и без чужого `Origin`; CORS `anyHost()` отдаёт `*` без
  Allow-Credentials — ответы с cookie чужим сайтам не открыты). Правила кабинета — те же репозитории, что у игры
  (друзья — `SocialController.friendsView/requestFriend/answerFriend`, Арсенал — `CosmeticAdminController.arsenal`,
  обращения — `ReportRepository` + `TicketRules`); второго слоя правил не заводить. Личные события сайту — SSE
  `/api/v1/me/events`. Клан из кабинета — `ClanController.cabinet` (`/api/v1/me/clan/<действие>` = те же `ACTS`, что у
  игры, плюс `journal` и `look`; права в ответе — `withCan`); эмблемы — `/clan-emblems.png` (атлас мода копирует
  сборка core). Картинки оформления (главная, плитки, шапки страниц `--ph`) — `GET /img/<имя>` из `site/img`
  (имя `[a-z0-9_].webp|jpg|png`, `SiteController.SITE_IMG`); исходники — `docs/ui-mocks/site/v2/out`, картинки генерирует владелец. «Мой профиль» — тот, кто вошёл; чужие профили (`#player/<ник>`) — без входа (кто вошёл — `WebAuth.optionalUuid`:
приватность профиля и клана, `docs/rules/community.md`); вкладка кабинета «Приватность» — `mePrivacy`, переключатель — `privChoice`. Прогресс заданий —
  личное: в публичном профиле его нет (только `founder`), владельцу — `/api/v1/me/quests`, боту и игре —
  `/api/v1/quests/{uuid}`; задания недели без данных игроков — `GET /api/v1/public/quests`. «Открыть сайт» из лаунчера —
  `POST /api/v1/launcher/web-code` → `<site.url>/#login/<код>` (код на минуту, один раз, во фрагменте; сайт стирает его
  из адреса до обмена; `#login/<код>/<вкладка>` открывает вкладку кабинета). Тест — `WebSessionTest`.
  Игре — игровой токен, не токен сессии лаунчера: выдаёт `/launcher/server-token` (`PlayerRepository.createGameToken`,
  `auth_tokens`, сутки со скольжением, ≤ 7 дней), принимает только authlib через `GameTokens.uuidFor` (токен сессии —
  только при `account.gameTokenOnly` = false; по умолчанию true); маршрутов аккаунта он не открывает (тест `GameTokenTest`). Новый маршрут
  authlib — тоже через `GameTokens`. Шапка лаунчера — `GET /api/v1/launcher/account`. Текст новости — абзацы и пункты «- …», ссылки; сайт рисует их DOM-ом.
  Разделы и тексты сайта — `docs/SITE_CONTENT.md`; ссылки (лаунчер, Discord, Telegram-канал, бот регистрации `botUrl`) и текст
  расписания — `config.json → site` → `GET /api/v1/public/site` (наружу только `http(s)`). Регистрация — одна (`Accounts.register`): сайт `/api/v1/web/register`, лаунчер `/api/v1/account/register` (с HWID),
  Telegram-бот `/auth/register`; `telegram_id` необязателен (2FA и подтверждение IP без Telegram не включаются — игроку
  причина). Лимиты по IP и устройству — `AccountLimits` (pwp-logic, числа — `config.json → account`), бронь до bcrypt —
  `RegistrationGate`. Защита от ботов (вместо внешней капчи) — задача proof-of-work `RegistrationPow` (pwp-logic, тест):
  `GET /api/v1/account/challenge` → сайт (`powTask`/`powH0`) и лаунчер (`auth/pow.rs`) решают в фоне, сайт и лаунчер
  присылают `{challenge, nonce}`; проверка и одноразовость — `RegistrationChallenge.verify` до любых шагов регистрации;
  сложность — `account.powBits` (0 — выкл.). Бот Telegram задачу не решает (его барьер — сам Telegram). Мультиаккаунт — одно правило `MultiAccount` (pwp-logic) и одна служба `MultiAccounts` (core):
  регистрация, `anticheat/init` (отказ `code = multi_account`), `ban-check` (только пометка); связи модератору —
  `MultiAccounts.linked` (карточка, право `anticheat.view`), исключение — `multiaccount_exemptions`. Проверенный аккаунт
  (Telegram 1 к 1) — `AccountTrust` (pwp-logic); исключение — альты владельца/админа на их Telegram (`TelegramShare`:
  `canLink`, главный аккаунт — `pick`; в core `PlayerRepository.findAllByTelegramId`/`canLinkTelegram`, маршруты бота
  берут `uuid` выбранного аккаунта; в базе `telegram_id` без UNIQUE): код `account_not_verified`, топы — `PlayerRepository.RANKED` и
  `PublicStatsRepository.RANKED_NICK`, награда за привязку — `TrustReward.grant` в каждом месте записи `telegram_id`.
  Код восстановления — только bcrypt-хэш (`players.recovery_hash`),
  «Забыли пароль» — `/api/v1/account/recover` (через `LoginGuard`, закрывает все входы, выдаёт новый код). Привязка
  Telegram после регистрации — одноразовый код кабинета → бот `t.me/<бот>?start=link_<код>` → `/auth/tg/link`.
- Живые события лаунчера и сайта — SSE core `EventHub` (кольцо с `Last-Event-ID`, событие ≤300 байт, лимит потоков на IP):
  `GET /api/v1/public/events` (публичный) и `/api/v1/launcher/events` (сессия: + личное). Источники — `NewsController.announce`,
  `ReportRepository.addInbox` (`reply`), опрос `EventWatch` (`seeding`, `match` без счёта, `update` по подписи манифеста);
  личные события сообщества — `dm`, `clan` (`{kind, from}`, текст — запросом), `party` (`invite`/`changed`).
  Новый тип — `publish`/`publishTo` из места события; в событие — только id и заголовок, полное — обычным запросом.
- Праздники лаунчера — те же события core в БД (`HolidayService`, отдельного календаря нет): `GET /api/v1/public/season`
  с ETag — `active`/`next` в формате `pwp-launcher/docs/SEASONS.md` (`LauncherSeason`; `active` — с фазы тизера, `start` = день
  тизера) + полное `event` для сайта;
  начало/конец — событие `season` от `EventWatch` по `HolidayService.activeSeasonId`, рост цели — `HolidayService.publisher`.
- Новости — одна лента `news` core (сайт, лаунчер, игра); публикуют пульт PWP («Новости», превью сайт/лаунчер/TG/DS) и веб-модерация.
  У ивента — `startsAt` (мс; не прислан — правка его не трогает): лаунчер предлагает «Напомнить за 15 мин».
  Боты рассылают новые опубликованные с `notifyTg`/`notifyDiscord` — `bots/news_feed.py` (один раз, старое при первом запуске не шлют;
  каналы `TG_NEWS_CHAT_ID`/`DISCORD_NEWS_POST_CHANNEL_ID`, иначе каналы призыва; ссылка «на сайте» — `SITE_URL`).
  Отложенная публикация — `publishAt` (core `news.publish_at`; в публичной ленте `createdAt` = время появления, боты
  шлют по нему). Подзаголовок «Что нового:» — одно правило в пульте (`NEWS_HEADING`), на сайте и в `news_feed.HEADING`;
  шаблоны новостей — `tools/panel/news_templates.json`.
- Ключ `match_history` — `match_id` (schema.sql), в старых БД core — `id`: в SQL только `MatchHistorySchema.id()`.
  Ключ повтора матча — `match_history.match_key` (UNIQUE, NULL у старых строк): `MatchRepository.saveMatch(match, key)`,
  ключ — `matchKey` тела, иначе `Idempotency-Key`; повтор отдаёт тот же `matchId` с пустыми `players`/`event` и ничего
  не начисляет (тест `MatchKeyTest`). Колонки нет (миграция не прошла) — `MatchHistorySchema.hasMatchKey()` false, пишем без ключа.
- Коды ошибок `/api/*` — конверт `{success:false, error}` (`ApiErrors`; битый JSON тела — 400, не 500). 400/404/409 по
  смыслу — только там, где все вызывающие это переживают (мод `CoreApi.fromHttp` читает 4xx кроме 408/429 как отказ с
  тем же `error`; 5xx/408/429 — «core недоступен» и повтор): сейчас `xp`, `currency`, `player/load|create|save`,
  `shop/buy`, `match/save` (тест `HttpCodesTest`). Не менять коды на путях лаунчера (`/launcher`, `/auth`, `/account`,
  `/public`): Rust лаунчера не-2xx превращает в строку «HTTP N», 401 — в обновление токена. На `/admin/*` сайт
  (`admin.html` `call`) на 401 выходит из сессии, на 403 пишет «нет права» без кода отказа — деловой отказ там не 401/403.
- Перехват обращения — `POST /api/v1/admin/reports/claim` с `force: true` (и `.../escalate`): один путь сайта и игры;
  по ключу исполнитель и уровень — `by`/`level` из тела (право `tickets.reply` проверил игровой сервер), строку журнала
  по ключу пишет сам сервер (`/api/v1/staff/audit`), по сессии — `StaffController.install` («take force id←кто был»).
- Новые таблицы — `CREATE TABLE IF NOT EXISTS` в `DatabaseManager` (+ `.sql` в `core-service/sql`). **Удалять таблицы/данные — только с «ок» владельца.** Импорт SQL с кириллицей — `cmd /c "mysql … < file.sql"`, не PowerShell-пайп.
- Публичная статистика сайта — `PublicStats.aggregate` (сборка без SQL, тест `PublicStatsTest`, кэш 60 с) + `PublicStatsRepository`;
  uuid наружу не отдаётся, ник — только в рекордах. Новый график — поле в `aggregate`, рисунок — своя функция `draw*` сайта.
- «Состояние серверов» сайта — `GET /api/v1/public/health`: журнал heartbeat'ов за час в памяти core `ServerHealth`
  (статус, стабильность, просадки, обрывы, поминутная история; тест `ServerHealthTest`) + нагрузка машины `HostLoad`;
  данные шлёт `Heartbeat.perf` (TPS/MSPT, heap, CPU процесса, аптайм). Новая метрика — поле в `perf` и в `ServerHealth.Sample`.
- Уровень, задания недели, «Основатель», воронка, D1/D7 — правила в `pwp-logic/src/progress/java` (`LevelCurve`,
  `WeeklyQuests`, `FounderAward`, `Funnel`, `Retention`); эти исходники компилируют pwp-core И core-service — одна формула.
  Прогресс заданий начисляет core при записи матча (`MatchController` → `QuestService.applyMatch`), не клиент. Показ:
  тип `weeklyQuests` (карточка «Задания», плитка на «Главной» лобби), после матча — тип `matchProgress`.
- Воронка новичка — только сервер: `FunnelEvents.record` (шаг раз за сессию лобби/за матч, пачкой в core); лобби —
  вход и голоса, матч — `MatchFunnel` (раз в секунду по состоянию). Метрики — `/api/v1/admin/metrics/funnel|retention`.
- «Только через лаунчер»: `ban-check` (`LauncherController`, мод — `BanEnforcer` раз в 20 с и при входе) при
  `anticheat.requireLauncher` отдаёт `requireLauncher` и `launcher: [{uuid, state}]` — состояние последней неистёкшей
  сессии `anticheat_sessions` (`AnticheatController.launcherState`, время — `TIMESTAMPDIFF` в БД); правило свежести,
  загрузки и отсрочки входа — `LauncherPresence` (pwp-logic `src/progress`), причины кика — `pwp_core.launcher.kick.*`.
  `anticheat.enforceFiles`: `unknown-mod`/`tampered-mod` из `/files` отзывают сессию (`revoke_reason = files`). Обе
  выключены по умолчанию (стенд, Prism). Игрока `anticheat/init` берёт из сессии (`AuthMiddleware.SESSION_UUID`).
  Маршруты и настройки P5 (`p5/*`, `p5Enforce`, `p5Secret`) не используются.
- Токен сессии — только заголовок `X-PWP-Access` или тело (`AuthMiddleware.sessionToken`); из адреса не принимается.
  В БД токены входа (`sessions.token/access_token/refresh_token`, `auth_tokens.token`) — только `TokenHash.of(...)`
  (SHA-256): новый запрос с токеном в SQL — тоже через него.
  Проверка пароля — с паузой по аккаунту `LoginLockout` (вход, смена пароля, привязка Telegram); новый пароль —
  `AccountRules.passwordError`, смена закрывает остальные сессии. Веб-модерация входит `access_token` из
  `/auth/login`, 2FA — `/auth/verify-2fa`.
- Java-агент никогда не кикает сам: репортит в core и кикает только по ответу `{action: kick}`. Seed-маркеры — телеметрия; кик — правила из БД с severity ≥ `anticheat.banSeverity` (по умолчанию 100 = только отчёты).
- Эвристика нестандартных имён классов — только вне доверенных корней (`-Dac.trusted`).
- Таблица «Наказания» на странице «Правила» сайта — статический HTML в `index.html` (`#rules`), зеркало лестниц `PunishTemplates` (pwp-logic `api/moderation`, их берёт панель персонала): меняешь ступень — правь оба места и `docs/RULES_DRAFT.md`.
- Привязка скина к оружию — `SkinV2Controller` (`/api/v2/skins/bind|unbind`): формат тега/id и владение скином проверяет core (не доверять клиенту), доступ — `AccessPolicy`. Коды привязки Discord — `LinkCodes` (только память, перебор запирает ввод).
- Копии БД core — `BackupService` по `BackupPlan` (`/api/v1/admin/backup`, ручной запуск там же); серверные копии и проверка — `tools/vps/backup.sh`/`restore-check.sh` (`docs/VPS_DEPLOY.md`). Пакеты core: `api` (контроллеры, регистрация — `CoreApplication`), `auth`, `db` (`DatabaseManager` — схема, `*Repository`), `staff`, `social`, `events`, `holiday`, `anticheat`, `backup`.
- Веб-модерация (`admin.html`): кнопки и вкладки — по `perms` из `GET /api/v1/admin/me` (та же таблица прав, что проверяет сервер), не по роли; загрузчик раздела — `setState/loading/failed` («Повторить» при ошибке) и `fresh(key)` от поздних ответов; вывод только `textContent`/DOM, `innerHTML` запрещён.
