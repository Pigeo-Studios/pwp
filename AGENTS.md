# PWP — правила для агентов и людей

PWP — «Squad в Minecraft» (Forge 1.20.1: сборка против 47.3.0, серверы и игроки — 47.4.20; Java 17, official mappings, UTF-8). Командная тактика: тикеты, точки
захвата, отряды, ФОБы/ралли, медицина, техника по дивизиям фракций, прогрессия и косметика. Режимы — реестр
`com.pwp.api.match.GameModes` (AAS, RAAS, Invasion, «Стычка», «Стрельбище», «Плацдарм» — id `micro` — до 20 игроков, «Разминка»).

| Что | Где |
|---|---|
| Живой план, этапы, что сделано | `docs/ROADMAP.md` |
| Что проверить в игре | `docs/TEST_CHECKLIST.md` |
| Запуск беты (владельцу) | `docs/LAUNCH_PLAN.md` |
| Подготовка к закрытой бете по шагам: что решить, что положить на сервер | `docs/BETA_PREP.md` |
| Сообщество к открытию: Discord, Telegram, ролики, набор игроков | `docs/COMMUNITY_LAUNCH.md` |
| Сервер одной командой, карта за 10 минут, правила `community` | `README.md` |
| Развёртка на Linux-VPS с нуля (`setup.sh` → `upload.ps1` → `configure.sh` → `init-db.sh`, службы, консоль `/run/pwp/lobby.in`, копии БД) | `docs/VPS_DEPLOY.md`, `tools/vps/` |
| Какой сервер брать, что мешает переезду (зашитый адрес, порты, RCON) | `docs/HOSTING_PLAN.md` |

История решений и инцидентов — в git (`git log`, старые версии этого файла). Здесь только то, что нужно соблюдать.

Ветка работы — `main`; крупная работа — своя ветка от неё, слитая удаляется (конец — тег `archive/<ветка>`).

## Структура

Четыре мода — одинаковый набор на клиенте, лобби и матч-серверах:

| jar | modid | Состав (пакеты) |
|---|---|---|
| `pwp-core` | `pwpcore` | `com.pwp.api` (общее), `com.pwp.coreclient` (UI, сеть, админ-панель, меню), `com.pwp.coreserver` (ключ core, баны, `community`: жалобы/чат/резерв), `com.pwp.lobby` (только на лобби), `com.pwp.cosmetics`. Один `@Mod` — `com.pwp.api.PwpCoreMod` |
| `pwp-game` | `pwpwarfare` | `com.pigeostudios.pwp.warfare` (матч), `.medicine`, `.limits`, `.movement`, `com.pwp.blastprotection`. Один `@Mod` — `WarfareMod` |
| `sbwchunkload` | `sbwchunkload` | серверный аддон SBW: чанки для снарядов и дронов |
| `uncomplicated-fpv` (модуль `pwp-fpv`) | `uncomplicatedfpv` | форк мода дронов lava_frai на Java (`ru.lavafrai.uncomplicatedfpv`, разрешение автора): FPV/Mavic, РЭБ, Шахед. id/ассеты/NBT как у оригинала; без зависимости от pwp-core; журнал — `pwp-fpv/MODLOG.md` |

- `pwp-pip` (jar `tacz-pip-scope`, modid `tacz_pip_scope`) — только клиент: PiP-прицелы TaCZ (мир второй раз с узкой
  проекцией — только в линзе, вокруг обычный FOV). Форк «TaCZ Enhanced PiP Scopes» (автор shumoi, разрешение,
  без упоминаний); пакет/конфиг как у оригинала, правки под TaCZ 1.2.0 и что сверять при обновлении — `pwp-pip/MODLOG.md`.
  Миксины без рефмапа (`remap = false`, имена mcp+SRG). Тепловизор/ПНВ TaCZ — родной рендер TaCZ.
- `pwp-logic` — чистая логика без Minecraft (JUnit 5, `gradlew :pwp-logic:test` ~3 с). Не jar: `src/api`+`src/coreclient` компилируются в pwp-core, `src/warfare` — в pwp-game. Импорты `net.minecraft`/`net.minecraftforge`/`io.netty` там запрещены; Gson — compileOnly. **Новая логика с правилами — сюда, с тестами.**
- `core-service` — HTTP API + MySQL (Javalin), свой Gradle (`core-service/gradlew shadowJar`), тесты `core-service/src/test`.
- `bots/` (TG/Discord, `py run.py`), `pwp-scheduler/` (расписание сервера), `maps/` (карты, киты, техника, дивизии), `tools/` (генераторы, проверки, запуск), `guide/` (гайды игрокам).
- **Неймспейсы не менялись при слиянии:** реестры `pwpwarfare:*`, `pwp_medicine:*`; ассеты/lang `pwp_core_client`, `pwp_lobby`, `pwp_cosmetics`, `pwp_medicine`, `pwpwarfare`. Строка `"pwp_core_client"` — неймспейс, не modid.
- `@Mod.EventBusSubscriber(modid = …)` — только `pwpcore` (в pwp-core) или `pwpwarfare` (в pwp-game), иначе Forge молча не подпишет класс.
- Forge-конфиги бывших модов — с прежними именами файлов (`pwp_medicine-common.toml`, `pwplimit-server.toml`, `pwpblast.toml`).

## Сборка, проверка, деплой

- `gradlew build` — все моды + тесты + spotless (~10–12 мин, запускать в фоне); `gradlew spotlessApply` перед сборкой.
- `gradlew :pwp-logic:test` — после каждого шага чистой логики.
- reobf гарантирует сама сборка (`jar` → `reobfJar` → проверка SRG); готовые jar — `py -3 tools/check_reobf.py`.
- Киты, пулы техники, дивизии — исходники в `content/factions/<ф>/` (TOML); `py -3 tools/pwp_content.py build` → `maps/`
  (`check` — сверка байт, есть в doctor и CI); в core — `push` (план, `--apply` отправляет), из core — `pull`; ключ — только
  `PWP_CORE_KEY` из окружения. `maps/kits`, `maps/vehicles/*.sql` руками не править.
- Кит — «в 5 строк»: `role = "<шаблон content/roles>"` + `primary = { gun = "<ключ content/guns.toml>" }` + отличия в
  `[slots]`; общее фракции (гранаты, нож, броня, прицелы, пистолет) — `content/factions/<ф>/gear.toml`. Правишь роль для
  всех фракций — шаблон; после — `build`. `export`/`pull`/`compact` пишут кит компактно, если развёртка совпадает байт в байт.
- Патроны кита — `{ ammo = "$primary", mags = N }` (запасные магазины); стопки сверх `stack_size` TaCZ (`content/ammo.toml`)
  сборка раскладывает по следующим слотам. Оружие китов — только TaCZ, трубы — SBW/vvp (`pointblank:*` doctor запрещает).
  Лимиты стандартных ролей — `KitLimits.SQUAD_RULES` (шаблоны повторяют, тест `KitSquadRulesTest`).
- Контент без игры — `py -3 tools/pwp_doctor.py` (киты, оружие по ганпакам, пулы, дивизии, карты, lang); `--displays` — display стволов для скинов;
  `--balance` — DPS основного ствола по ролям и фракциям (у роли одна полоса, «!» — выброс; новый ствол кита — сверить).
  В `gear.toml` фракции, кроме общего, — `lat_name` (имя трубы LAT в описании) и `sapper_mine_alt` (мины спец-альта сапёра).
- Клиент для стенда — один Prism-инстанс `1.20.1`: `tools\pwp-prism.ps1 [-Build] [-Zip]` (Forge и моды как у игроков, сервер `127.0.0.1`), jar туда же кладёт `pwp-local.ps1`; второй инстанс не заводить; на прод — только лаунчер PWP.
- Экран ранней загрузки клиента (окно Forge, где грузятся моды) — мод SimpleCustomEarlyLoading; фоны, APNG-анимации и конфиг
  (`config/simple-custom-early-loading*`, провайдер в `config/fml.toml`) собирает `tools\pwp-loading-screen.ps1 [-Prism]`
  в Pwpfiles из фонов меню (`textures/gui/bg`); руками не править, игрокам — через `gen.ps1` → `file_manifests`.
- Деплой: `tools\pwp-server.ps1 -Build -Server <лобби>,<match_template>` (старые jar → `mods_backup_<дата>`; `map_config.json` карт — из репо `maps\` в папки карт лобби, старый → `maps_backup_<дата>`). Полный локальный стенд — `tools\pwp-local.ps1 -Build -Start`; пульт управления — ярлык «PWP Панель» →
  `tools\pwp-control.ps1` → `tools\panel\pwp_panel.py` (stdlib Python, веб-окно Edge, `127.0.0.1:8765`, токен в заголовке):
  серверы запускает без окон с выводом в `pwp-local\panel\logs`, секреты в браузер не отдаёт, настройки пишет с копией в
  `pwp-local\panel\backups`; новая настройка/часть стенда — схема или запись в `pwp_panel.py`, подписи TOML — `labels_ru.json`.
- Лобби запускает матчи и на Windows (`cmd start` + robocopy), и на Linux (`run.sh`, копия на Java, `fuser`) — `ServerManager`;
  `mods_backup_*` шаблона в матч не копируются. Снять матч — только `ServerManager.killTree` (всё дерево: `destroy()` гасит
  лишь обёртку `cmd`, java матча остаётся зомби); настройки лобби до готовности папки ждут в `pendingSettings`. Номер матча N (папка `match_NN`, порты `25565+N` и голос
  `24454+N`) — наименьший свободный (`MatchNumbers`, pwp-logic), свободен после `stopServer`, когда процессы матча умерли:
  номер не уникален за жизнь лобби — состояние по `serverId` сбрасывать, имена архивов делать неповторимыми; RCON матчам
  выключен (в `server.properties` матча). Команда запуска — `MatchLaunch` (Windows — `.\run.bat`, не голое имя:
  при `NoDefaultCurrentDirectoryInExePath` cmd его не найдёт). VPS — `tools\vps\upload.ps1 -Target pwp@<IP> -Build`.
- Сборщик мусора: клиент — `CLIENT_GC_FLAGS` лаунчера (`launch/runner.rs`, тот же набор — `tools/pwp-prism.ps1`),
  серверы — `G1_FLAGS` в `tools/vps/configure.sh`; ZGC на Java 17 не брать (без поколений). Миры матчей и лобби —
  `sync-chunk-writes=false` (матчу пишет `ServerManager`).
- JDK 17: `-Dorg.gradle.java.home=<JDK17>`; Pwpfiles по умолчанию `../Pwpfiles` (или `PWPFILES_DIR`). Новый compileOnly-жарник — добавить в sparse-checkout CI (`.github/workflows/build.yml`).
- Сервер Linux настраивают только скрипты `tools/vps/` (файлы там руками не правят): новый jar, SQL начальной базы,
  настройка сервера или служба — дописать в `upload.ps1`/`apply-upload.sh`/`configure.sh`/`init-db.sh`/`setup.sh`.
- Обфускация релиза — `gradlew obfuscatePwpMods` (`proguard.pro`). Добавил `Class.forName`/рефлексию или Gson-маппинг POJO по именам полей — **добавь keep в `proguard.pro`**. Миксин-пакеты, `@Mod`, enum, `voicechat` уже в keep.
- Лаунчер (отдельный репо): сборка только `npm run tauri build` (голый `cargo build` даёт exe, открывающий localhost). Ганпаки zip — не PowerShell `Compress-Archive` (пути с `\` ломают TaCZ).

## Конвенции кода

### Общее
- Комментарии и документы — на русском. Файлы — UTF-8.
- Пустой `catch` запрещён: минимум `LOG.warn(…, e)`; в покадровом коде — `LogOnce.warn`. `System.out/err` запрещены. Числа из ввода — `Parse.intOr/floatOr`.
- Время на сервере — только `GameClock`: `serverTicks` (в памяти: каналы, таймеры) или `worldTicks` (что сохраняется в данные игрока/SavedData); `realMillis` — для настенного времени (антиспам, очереди). Кулдаун — абсолютная метка «до», перезаписывается, не прибавляется.
- Исключение — `sbwchunkload`: отдельный мод без зависимости от pwp-core, тики — `server.getTickCount()`.
- Клиенту не доверять: C→S несёт только идентификаторы/намерение, сервер сам проверяет право и сам строит предметы/состояние.
- Отказ действия игрока — всегда с причиной (`PlayerFeedback.deny/info` из `com.pwp.api.util`, ключ lang; экшенбар-плашка, не чат — в чате удержание клавиши даёт спам). Молча — только для заведомо битого ввода.
- Кик/`disconnect()` в цикле по `getPlayerList().getPlayers()` — только по копии списка: на серверном потоке игрок удаляется сразу (CME).
- Строка в чат о потерях и делах команды (ФОБ, ралли, тикеты, отряд) — только `PacketHandler.tellTeam` (своим и
  модератору-наблюдателю), не `broadcastSystemMessage`.

### Сеть
- Новый пакет — сеть v2: record `Net.C2S` (с `validate()`) / `Net.S2C`, регистрация через `Net.Registrar` **в конец** канала. Один пакет = одно действие. Большие строки S→C — `Payloads.writeLarge`.
- Каналы `pwpwarfare:main` и `pwp_core_client:network`: удаление/перестановка/новый пакет, без которого старый клиент сломается, — поднять `PROTOCOL_VERSION`.
- Данные для GUI — тип в `DataRequests.register`, не новый пакет.
- Все `Packet*` warfare обязаны быть в `PacketHandler.register()` (иначе краш при первой отправке).

### Видимость по командам (античит карты)
- Состояние матча (SyncGameData, отряды, нок, игроки на карте) — только через `PacketHandler.sendSync/sendToAllClients/syncSquadsAll/syncSquadsTo/syncDowned`, `MapSyncService` и `PacketHandler.viewerKey` → `TeamVisibility`. Прямой `send(ALL, …)` таких пакетов — мап-хак.
- «Видит всё» — только модератор-наблюдатель (`viewerKey(team, spectator||creative, MODERATOR+)`). Не проверять `isSpectator()||isCreative()` напрямую.
- Ники над головой: `HIDE_FOR_OTHER_TEAMS` (врагу никогда), `hideNametags` → `NEVER`.
- Враг, раскрытый способностью (UAV и т.п.), уходит только обезличенным: `MapPlayerInfo.anonymous` (позиция + команда).

### Core-service (HTTP)
- HTTP к core — только `CoreApi`. На главном потоке сервера не ждать: `ServerThread.thenOnServer`; с игроком — `thenForPlayer` (игрок ищется заново по UUID); из пакета игрока — `guardedForPlayer` + `RequestGuard`. `CoreApi.await` — только в фоне.
- Адрес core в модах — `http://127.0.0.1:8080`, не `localhost` (на Windows резолвится в `::1`).
- В core: `/api/v1/admin/*` проверяет один `verifyAdmin` (сессия admin/owner или API-ключ); изменения экономики/матча/модерации/контента — в `AccessPolicy.SERVER_ONLY`; сессия меняет только свой uuid; `/api/v1/public/*` — без ключа, без uuid/IP/портов. IP клиента — `ClientIp.of(ctx)`.
  Сессия лаунчера читает только белый список `AccessPolicy.SESSION_READ` (про чужого — `PUBLIC_PLAYER_VIEW`; новый GET
  для лаунчера — туда); секреты аккаунта в `Player` — `transient` (в JSON не уходят). Ошибка 500 — `ApiResponse.internal(где, e)`
  (текст исключения клиенту не отдавать); числа запроса — `Params.intParam`; срок бана — `BanDuration` (мусор — ошибка).
  Начисление, которое повторяют (запись матча, XP, Coins, статистика), — с заголовком `Idempotency-Key` (`api/Idempotency.PATHS`,
  ответ хранится 7 дней); мод повторяет такие запросы через `CoreApi.Retry` (общий бюджет на матч).
- Сайт и веб-модерация — `core-service/src/main/resources/site/` (отдаёт core на `/` и `/admin/moderation`); только публичное API или `/api/v1/admin/*` с ключом, вывод — `textContent`.
  Страницы сайта сверх статистики — `SiteController` (правила — `SitePages`, SQL — `SiteRepository`, тест `SitePagesTest`):
  топ за период `/public/leaders`, бои `/public/matches`, `/public/match/{id}`, гайды `/public/guides[?q=]`/`guide/{id}`
  (`guide/*.md` кладёт в jar `processResources`), превью для мессенджеров `/p/<ник>`, `/m/<id>`, `/n/<id>` (OG-мета,
  адрес — `config.json → site.url`). Снимки сайта — `tools/site_shots.ps1` (`?nolive` глушит SSE, `-Frame` — телефон).
  Модерация одна — `/admin/moderation`: жалобы, баны, **античит** (детекты с фильтрами и вердиктом, кадры, сигнатуры,
  сессии, HWID-баны) и **карточка игрока** (`/api/v1/admin/player/{uuid}/card`, донат-тир, наказания, жалобы, баги);
  ссылки `#ac`, `#player/<uuid>`, `#find/<ник>` (F6 — `ModerationSite`, пульт — `OPENABLE`). Правила античита в core —
  `AnticheatPolicy`: серьёзность — из правила БД (клиенту — потолок 9), кадр экрана агент снимает только по запросу
  (`anticheat_screenshot_requests` — он же аудит: правило при кике или модератор с причиной).
  «Мой профиль» на сайте — без входа: ник в `localStorage` (`pwp.me`), ссылки `#player/<ник>`; задания недели — `GET /api/v1/public/quests`
  (без данных игроков), прогресс игрока — поле `quests` профиля. Текст новости — абзацы и пункты «- …», ссылки; сайт рисует их DOM-ом.
  Разделы и тексты сайта — `docs/SITE_CONTENT.md`; ссылки (лаунчер, Discord, Telegram-канал, бот регистрации `botUrl`) и текст
  расписания — `config.json → site` → `GET /api/v1/public/site` (наружу только `http(s)`). Регистрация — только Telegram-бот (core требует `telegram_id`).
- Telegram-бот регистрации (`docs/TG_BOT_UX.md`): одна карточка — `bots/auth_handlers/bot.py`, тексты и кнопки —
  `cards.py` (чистые функции), ник/пароль/ошибки игроку — `rules.py` (= core `AccountRules`: ник = логин = ник в игре,
  3–16), шаг ввода — `session.py` (пароль на диск не пишется). Аккаунт — только в личке, в группе — «в личке».
  Регистрация — `/auth/register` по ключу бота (`acceptPrivacy` тем же запросом), новый пароль — `/auth/tg/set-password`
  (без админа), Telegram игрок не отвязывает. Тексты команд игроков — `tg_commands.py`, Discord берёт те же через
  `to_markdown`; напоминания об ивентах — `reminders.py` (одна книга на оба бота, `due(…, "tg:"|"ds:")`, без `await`
  между чтением и записью); подписки в личку — `subs.KINDS` (+ тихие часы `subs.quiet`). Сообщения core игроку (2FA, новый IP, бан) — только `BotOutbox`
  (`config.json → bots.commandsDir`). Описание и меню команд бота — `bots/tg_profile.py` (`--apply`), не при старте.
- Живые события лаунчера и сайта — SSE core `EventHub` (кольцо с `Last-Event-ID`, событие ≤300 байт, лимит потоков на IP):
  `GET /api/v1/public/events` (публичный) и `/api/v1/launcher/events` (сессия: + личное). Источники — `NewsController.announce`,
  `ReportRepository.addInbox` (`reply`), опрос `EventWatch` (`seeding`, `match` без счёта, `update` по подписи манифеста).
  Новый тип — `publish`/`publishTo` из места события; в событие — только id и заголовок, полное — обычным запросом.
- Праздники лаунчера — те же события core в БД (`HolidayService`, отдельного календаря нет): `GET /api/v1/public/season`
  с ETag — `active`/`next` в формате `pwp-launcher/docs/SEASONS.md` (`LauncherSeason`) + полное `event` для сайта;
  начало/конец — событие `season` от `EventWatch` по `HolidayService.activeSeasonId`, рост цели — `HolidayService.publisher`.
- Новости — одна лента `news` core (сайт, лаунчер, игра); публикуют пульт PWP («Новости», превью сайт/лаунчер/TG/DS) и веб-модерация.
  У ивента — `startsAt` (мс; не прислан — правка его не трогает): лаунчер предлагает «Напомнить за 15 мин».
  Боты рассылают новые опубликованные с `notifyTg`/`notifyDiscord` — `bots/news_feed.py` (один раз, старое при первом запуске не шлют;
  каналы `TG_NEWS_CHAT_ID`/`DISCORD_NEWS_POST_CHANNEL_ID`, иначе каналы призыва; ссылка «на сайте» — `SITE_URL`).
  Отложенная публикация — `publishAt` (core `news.publish_at`; в публичной ленте `createdAt` = время появления, боты
  шлют по нему). Подзаголовок «Что нового:» — одно правило в пульте (`NEWS_HEADING`), на сайте и в `news_feed.HEADING`;
  шаблоны новостей — `tools/panel/news_templates.json`.
- Discord-сервер — раскладка `bots/discord_layout.json` → `bots/discord_setup.py` (сухой прогон по умолчанию, `--apply`,
  ничего не удаляет; ID — `discord_layout_state.json`, боты читают через `community_ids.cfg_id`); тексты закрепов,
  отсчёта открытия (`launch_countdown.py`, `LAUNCH_AT`) и TG-чата — `bots/community_texts/`; правила, приветствие,
  экскурс и вики — страницы `guide/*.md` (поле `pages`: серия сообщений бота, `#имя-канала` → ссылка, правка на месте;
  в Discord руками не править — правка файла и `--apply --posts`; `--replace-old` удаляет чужие сообщения только в
  каналах с `replace_old`). Каналы сервера — все в раскладке (старые имена — `aliases`). Тесты ботов —
  из `bots/`: `py -3 -m unittest test_community test_news_feed test_seeding_call test_reports_feed test_clan_bridge test_tournament_feed test_game_address test_tg_account test_tg_flow test_theme test_state_file test_reminders`.
  Цвета сообщений ботов — только `bots/theme.py` (`embed_color(вид)`, = PWPTheme/TeamPalette; `test_theme` ловит литералы).
  Файлы состояния ботов (что отправлено, ID) — только `bots/state_file.py` (`load`/`save`: битый файл — `{}`, запись через `.tmp`).
- Ключ `match_history` — `match_id` (schema.sql), в старых БД core — `id`: в SQL только `MatchHistorySchema.id()`.
- Новые таблицы — `CREATE TABLE IF NOT EXISTS` в `DatabaseManager` (+ `.sql` в `core-service/sql`). **Удалять таблицы/данные — только с «ок» владельца.** Импорт SQL с кириллицей — `cmd /c "mysql … < file.sql"`, не PowerShell-пайп.

### Данные и состояние
- Состояние PWP у игроков и сущностей — только `WarfareData.of(entity)` + ключи `WarfareKeys` (имя ключа = имя в NBT, не менять). Что переживает смерть — `PlayerCloneRules`; данные мёртвого до респавна держит `PlayerWarfareData` (capability Forge отключает через секунду после смерти).
- **`WarfareData` на клиент не синхронизируется** (ни игрока, ни машин): на клиенте — только `ClientData` и пакеты (`ClientData.mySquad`, `myCurrentKit`, `DOWNED_PLAYERS`; нок в общем коде — `Downed.is`). Нужны данные машины в GUI — тип `DataRequests` (как `vehicleActions`).
- Мир матча — реестры `WarfareWorldData` (`match`, `squadRegistry`, `structures`, `markers`, `vehicles`, `mapEdit`); новое поле — в свой реестр вместе с save/load.
- Конфиг сервера — `config/pwp-server.json` (`ServerSettings` + `CommunitySettings`, доступ `ServerRole.settings()`): роль, лобби, шаблон матчей, папка карт, правила публичного сервера (`community`). Баланс боя — Forge-TOML (`pwpwarfare-common.toml`).
- Адрес сервера не зашивать — только из настроек: моды — `publicHost`/`lanHost` в `pwp-server.json` (**и лобби, и шаблона
  матча**: в лобби возвращает матч), правило переброса и значение по умолчанию — `ServerHosts` (pwp-logic `src/progress`,
  общее с core; выбор адреса игрока — только `TransferHosts.resolveTransferHost`); core — `config.json →
  server.publicHost` (скины authlib); боты — `GAME_ADDRESS` в `bots/config.py` или `PWP_GAME_ADDRESS`
  (`bots/game_address.py`). Клиенту адрес «Играть» даёт лаунчер (`-Dpwp.serverHost`), адреса перебросов — сервер.
- Права: роли `AccessLevel` PLAYER < HELPER < MODERATOR < ADMIN < OWNER (op 2–3 = ADMIN, op 4 = OWNER, либо роль в БД:
  `helper`, `moderator`, старое `support` = модератор). Новое — по именованному праву: `PwpPermissions.has(player, StaffPerm)`
  (мод), `StaffAccess.require(ctx, perm)` (core); таблица — `StaffPerm` (pwp-logic `src/progress`, общая с core),
  переопределения владельца — core `staff_permissions` (`StaffPermTable`, мод перечитывает `StaffPermsSync`); маршрут
  `/api/v1/admin/*` → право — `StaffRoutes` (без строки — ADMIN). Проверка — на сервере в каждом пакете; `isCreative()`
  правом не является. Модель и таблица «роль → что может → где» — `docs/STAFF_PLAN.md`.
- Действие персонала (наказание, выдача, заметка…) — одна регистрация `StaffActions.register(StaffAction)` (поля
  `StaffField`, право, `permFor`): из неё сами F6 «Персонал» (`StaffTab`), `/pwp staff <id>`, `/pwp help` и журнал
  (копия в core `staff_audit`). Выдача и отзыв — core `GrantController` (`/admin/grant`, `/revoke`, причина и
  `Idempotency-Key`); новый титул/нашивка — «Создать» (`grant/item`, имена на трёх языках в `names_json`,
  показ — `CatalogNames`), без Java и ключей lang. Веб-модерация — те же права: вход по паролю, разделы по `/admin/me`.
- Админ-действие — только через `AdminAction.runLocal/run` (иначе его нет в аудит-логе `logs/pwp-admin-audit.log`).
- Админ-команда (консоль/op) — запись `AdminAudit.recordSource(src, …)`. Строка-ответ сервера в пакете — ключ lang, клиент показывает `I18n.get`.

### UI
- Только `GuiGraphics` и UI-кит `com.pwp.coreclient.ui` (`UIButton`, `UICard`, `UIScrollArea`, `AdminForm`, …) + лейаут `ui/layout` (`Rect`, `Flow`, `Grid`, `TextFit`). Цвета/отступы — `PWPTheme` (warfare — `WTheme` поверх). Публичный API кита меняется только добавлением.
- **Новый экран игрока или админа — карточка в «Меню PWP»** (`PwpHub.register`, lang `pwp_core.hub.<id>.title/.desc`; core — `CoreHubEntries`, warfare — `WarfareHubEntries`). Не новая кнопка паузы, не предмет, не команда (команда — только фолбэк).
  Вид плитки — `PwpHub.tile(id)`: размер (`HubBento`, pwp-logic), обложка `Cover` (core — `HubCovers`, warfare —
  `WarfareHubTiles`), «живая строка» состояния, вес большой плитки «сейчас» (`hero`), место на «Главной» (`home()`).
- Статус человека (в лобби / в бою / не в сети — формой) и счётчик «новое» — только `UIStatus`.
- Строка игрока в списках «Сообщества» — только `UIPlayerRow` (ник не режется ради тега, роли, «где»).
- Звук интерфейса — только `UISound` (`click/back/open`, наведение — `UISound.hoverEdge` в `render` кликабельного
  виджета; звуки — `tools/generate_ui_sounds.py`, мягкие и глухие); ванильный `UI_BUTTON_CLICK` в экранах PWP не играть.
- HUD — только зоны `Hud.zones()`/`HudZones` (перекрытий нет по построению, тест на разрешения); гейт `WHud.hudVisible()`.
  Ванильный чат рисуется на z+50: `Hud.onChatPost` сбрасывает глубину, HUD PWP — поверх чата (рисовать после `CHAT_PANEL`);
  низ чата — над HP/БК (`HudZones.chatBottom`).
- Подсказка-текст в HUD — `WHud.hintPlate` (перенос строк), не `stackPlate` с `null`-значением (режет троеточием).
  Отказ `PlayerFeedback` (экшенбар → `FeedbackMessageBlock`) переносится в ширину низа-центра, /title ужимает `TitleFit`.
  Табло (тильда «`», Ё; Tab — боковая карта) — колонки только через `ScoreboardLayout` (pwp-logic, тест на окнах и GUI 2/3/4); про врага `ScoreboardData`
  шлёт только ник и пинг (ни очков, ни тикетов). Тикеты врага клиенту не уходят вообще (`TeamVisibility.tickets`
  → `HIDDEN_TICKETS`, на экране — `ticketsText`); сменилась команда/наблюдение — досылает `PacketHandler.viewersChanged`. Плашки в технике — `ClientVehicleSeats.vehicleStack()` (справа снизу HUD SBW). Номер отряда игроку — `SquadUIHelper.displayNumber`, не `squad.id`.
- Имя карты и режима игроку — `MatchNames` (warfare-клиент: `gui.pwpwarfare.map.name.<id>`, `pwp_core.mode.<id>`), не id.
- Лобби (`PWPLobbyScreen`) — как «Меню PWP» (решение владельца 09.12): колонка разделов `HubRailItem`, «Главная» —
  плитки `HubTile`/`HubBento` (`HomeTabRenderer`): «Сейчас» (этап, шаги, карта фоном, кнопка действия в углу) и
  карточки «Меню PWP» по id (`lobby_range`, `quests`, `party` — их обложки и живые строки, `PwpHub.tile`); новая плитка
  лобби — карточка «Меню PWP» + id в `HomeTabRenderer.layout`. «Ждём N игроков» — `LobbyHome.goal`, пороги — тип
  `DataRequests` `lobbySeeding`. Живой заголовок плитки — `PwpHub.Tile.title`. Голосование — «лист» сверху
  (`VoteTabRenderer.renderSheet`: карта › режим › стороны, выбранное — из `result*` пакета, сброс в `LobbyMod.newCycle`). Один выбор из нескольких (2–5) —
  `UISegmented`, не пара кнопок ACCENT/DARK.
- «Тихое стрельбище» — `LobbyQuiet` (pwp-logic): на пехоте/танкодроме меню лобби само не всплывает, чат цикла не
  сыплется, в матч без голоса за цикл не перебрасывает; где игрок — сервер `LobbyPresence`, клиент
  `LobbyHud.setRangeCheck`. Попадания на стрельбище — одна плашка на очередь (`HitStreak`).
- Цвета смысла (свои/враг/отряд/команда, BLUE/RED, успех/опасность) — только `TeamPalette` (pwp-logic, тест
  различимости в симуляции дальтонизма) → `TeamColors` → поля `PWPTheme`/`HudTheme`/`WTheme` (не `final`, их присваивает
  `applyPalette`/`refreshPalette`); своих литералов команды не зашивать. Форма «враг — ромб, свой — круг» — только
  `TeamColors.drawShape`; значки карты перекрашивает `MapIconRecolor` по картам ролей генератора — новый значок `_g/_r/_y`
  получает их сам. Режимы и проверка — `docs/COLORBLIND.md`.
- Подписи на картах — через `map/LabelPlacer` (`reset` → `block` иконок → `place`), а не голым `drawString`.
- Экраны с `EditBox`: Esc обрабатывать до делегирования в поле. Экраны в превью (`/pwpui`, `-Dpwp.uitest=true`) не шлют пакетов — сеть через слой «источник данных».
- Снимки «до/после» всей галереи — `UiGalleryShooter` (`-Dpwp.uitest.shoot=all|<префиксы>`, `-Dpwp.uitest.shoot.combos=ru_ru:3,en_us:3`,
  `-Dpwp.uitest.shoot.dir`, `-Dpwp.uitest.shoot.quit`; кадры в `screenshots/<dir>/<язык>/`), разбор — `docs/UI_AUDIT.md`. В JvmArgs Prism значение — в кавычках
  (иначе Prism режет по запятым).
- Текст игроку — только ключи lang (`en_us`/`ru_ru`/`uk_ua`), аргументы `%s`, цвет `withStyle`, §-коды запрещены. Новый ключ — сразу во все три языка (`tools/pwp_doctor.py` проверяет).
- Иконки — процедурные силуэты, ячейка 32 px на прежний экранный размер: UI-кит `tools/generate_ui_textures.py`
  (порядок = `UIIcon`), warfare `tools/generate_warfare_ui_textures.py` (= `WarfareIcon`), роли `tools/generate_kit_icons.py`
  (белые, без рамок, символ во всю ячейку; командир — звезда, группа — ряд сетки ролей; оружие и техника — силуэты меток карты `tools/icon_src` через `mask_shape`, свои угловатые фигуры не рисовать); новая иконка — в конец списка, у разных предметов разные силуэты.
  Значки карты, компаса и меток (`textures/gui/map_icons`, техника видом сверху, `_g/_r/_y` — сторона) — только
  `tools/generate_map_icons.py` (`--prune` убирает файлы не от генератора); «до/после» — `tools/icon_contact_sheet.py`.
  Форму значка можно взять из листа генератора картинок: `tools/slice_icon_sheet.py` режет его в маску
  `tools/icon_src/<функция фигуры>.pgm`, цвет и ободок кладёт генератор (промпты и формат — `docs/ui-mocks/markers/PROMPTS.md`).
- Клавиши — `KeyMapping` (переназначаемые); важная клавиша — в `assets/pwp_core_client/controls/whitelist.json`.
- Клавиша в подсказке — только `KeyNames.of(KeyMapping)` (латиница по коду GLFW, мышь — ЛКМ/ПКМ), не `getTranslatedKeyMessage`.
- Точка мира на экране — `ScreenProjection` с FOV кадра `RenderedFov.get()`, не `options.fov()`.
- Рисуешь в мире поверх всего (`RenderLevelStageEvent`) — как `WorldMarkersHud`: PoseStack камеры снять в `AFTER_WEATHER`,
  рисовать в `AFTER_LEVEL` с единичной глобальной modelview. В `AFTER_LEVEL` Forge 47.x отдаёт PoseStack проекции, не камеры;
  в `AFTER_WEATHER` поворот камеры уже и в modelview (дважды), а при «Фантастической» графике это слой погоды — без глубины уходит под блоки.

### Игровые системы — точки входа
- Доступность кита — только `KitAccess.unavailableReason` (→ `KitLimits`; минимум отряда по режиму — `KitLimits.minSquadFor`, в «Разминке» его нет); кит игрока — `KitUtil.getEffectiveKit`; синхронизация — `KitUtil.syncMyKit` (сбросил `CURRENT_KIT` — синхронизируй, иначе клиент «видит» кит).
- Лидер отряда — только роль лидера (`KitLimits` причина `leader_kit`, роль — `KitAccess.leaderKitFor`); стал лидером
  (создал, повышен, унаследовал) — `SquadActions.onBecameLeader`. Рекомендованная роль — `RoleAdvice` (в `sendKitMenu`
  как «выбранная», пока своей нет); «Быстро в отряд» — `SquadPick`; готовность команд к досрочному старту — `ReadyRules`.
- Меню K живому: главная кнопка и строка «что сейчас делать» — шаг `DeployGuide` (pwp-logic); «Взять снаряжение» —
  по инвентарю (`ClientStaging.isEquipped`), а не по выбранной роли (`hasKit` = PendingKit ?: CurrentKit).
- Причина недоступности роли игроку — `KitReasonText.withHint` (причина + `pwpwarfare.kit.hint.<код>`); новая причина
  в `KitLimits.Reason` — сразу ключи reason и hint во все три языка.
- Дивизии и пулы техники — `Division`/`DivisionPlan` (pwp-logic) + `WarfareWorldData.applyDivisions`. Параметры дивизии
  (лимит ФОБов, прибавка к сбросу, стартовые тикеты; 0 — по умолчанию) — `Division.Params`, у команды —
  `WarfareWorldData.divisionParams(team)`; новое поле дивизии — TOML (`DIV_OPTIONAL` в `pwp_content.py`), колонка
  `faction_divisions`, `DivisionController`, `Division.toJson/fromJson`. «Наша против вражеской» — тип `divisionMatchup`
  (`DivisionMatchup`, без тикетов врага), карточка «Дивизии».
- Скины стволов — `WeaponSkin` (`slotType=WEAPON`, `weaponTag=GunId`, `modelPath=display:<id>`) → `WeaponSkinService` ставит TaCZ `GunDisplayId` + `PwpSkin`. GunId скин не меняет никогда; предмет кита скин не подменяет (свой display — `docs/WEAPON_SKINS.md`).
- Косметика (этап 8, без денег): правила — `CosmeticRules` (`pwp-logic/src/progress`, общие с core: титулы/нашивки за уровень и
  мастерство, «как получить», цены по редкости, проверка админ-формы); выдача — core `CosmeticAwards` (запись матча, XP,
  `grantQuestReward` для заданий); «Арсенал» игрока — `SkinInventoryScreen` + тип `arsenal`, одна витрина с покупкой
  («Магазин» — её вкладка «Купить», `PWPShopScreen.open`; состояние/кнопка/порядок плиток — `Showcase`, pwp-logic); админ-выдача — карточка
  «Косметика» (`CosmeticAdminScreen` → `CosmeticAdmin` → `/api/v1/admin/cosmetics/*`). Что видят другие — `CosmeticLooks`
  (сервер) в ответах, прошедших видимость (табло — только своей команде); рисовать — только `CosmeticBadges.draw`
  (рядом с ником — раскладка `NameBadgeFit`: ник не режется ради титула, не влезают — титул второй строкой).
  Значки нашивок — `tools/generate_patch_icons.py` (список = `CosmeticRules.PATCH_ICONS`). Поле ввода в UI-ките — `UITextField`.
  Заработанное (контент — `docs/COSMETICS_CONTENT_PLAN.md`): предмет = строка `CosmeticRules.EARNED` с дорожкой
  `Track` (счётчик: уровень, мастерство, колонка `player_stats`, часы ролей, дни с матчами; подвиг за матч — `feats`,
  только бой от 10 людей без ботов); все счётчики игрока — core `CosmeticAwards.progress`, выдача идемпотентна и
  догоняется задним числом (`checkEarned`: запись матча, XP, открытие «Арсенала»). Новый титул/нашивка — строка в
  `EARNED` (+ значок в `PATCH_ICONS` и генераторе) и lang ×3 (`title_text.*`/`patch.*`, дорожка — `how.<Track.id>`,
  подвиг — `feat.<id>`, скрытый — `hint.<id>`); клиент правил не знает — «сейчас N», тему и «скрыт» шлёт core в
  `arsenal` (`cur`, `theme`, `hidden`). Поиск, «Есть | Почти | Нет», тема, сортировка — `CatalogQuery` (pwp-logic),
  избранное — `CosmeticPrefs` (`config/pwp_cosmetics.json`, только клиент).
- Кейсы и ножи (`docs/SKINS_CASES_PLAN.md`): ступени, шансы, распыление — `CaseGrade`/`CaseOdds`/`ItemTraits`
  (pwp-logic `src/progress`, общие с core); выпадение — только core `cases/CaseService` (одна транзакция, `SecureRandom`,
  `requestId` UNIQUE в `case_openings`, номер — `skin_serials`); распыляется только выпавшее из кейса (`origin_case`), выдача — нет, встроенный кейс — `catalog/knife_cases.json` (сеет
  `CaseCatalog` при старте). Мод: тип `cases` + `CaseData.Open/Salvage`, выпавшее — тип `caseOpened`, экран `CaseScreen`
  (лента `CaseReel`), звуки — `tools/generate_case_sounds.py`. Ножи — пак ножей CS2 (`cs2_wt`, Pwpfiles/mods; решение
  владельца 30.11): кит-нож — нож пака, скин — `KnifeSkin`: NBT LR Tactical `DisplayId` = display другого ножа пака (только
  вид, как `GunDisplayId`; урон — по `MeleeWeaponId`), ставит `WeaponSkinService` на ножи `cs2_wt:*`; ножевой кейс —
  `catalog/knife_cases.json` (`knife_case_cs`). Экземпляр — строка `player_cosmetics`
  (номер, износ, узор); распылённое — `salvaged_at`, его не видят инвентарь/экипировка/магазин. Отделки стволов —
  `GunFinish` (pwp-logic, одна на все стволы, NBT `PwpFinish` ставит `WeaponSkinService`), перекраску родной текстуры
  делает клиент (`GunFinishTextures` + `TaczGunFinishMixin` на лямбды рендера TaCZ, `require = 0` — обновил TaCZ,
  проверь отделки; узор 3D — цвет кубиков `TaczCubeTintMixin` по `GunFinish.cube` в системе модели (смещения костей);
  VBO-меш TaCZ вне первого лица для ствола с отделкой пропускается). Узор по умолчанию запекается в текстуру по
  текселям в системе модели — `FinishBake` (pwp-logic `warfare/finish`: план развёртки, режим кубика BAKED/TINT/FOLLOW,
  износ по открытым кромкам; фон-поток, кэш по байтам GPU в `GunFinishTextures`), цвет кубиков остаётся «палитровым»
  кубикам и ★-анимированным; узор экземпляра — NBT `PwpFinishSeed` (`GunFinish.seedShift`). Точки TaCZ сверяет
  `GunFinishHooks` (строка в логе клиента при старте), лист без игры — `FinishPreview`; решение — `docs/COSMETICS_DESIGN.md`.
  Выключатели: `gunFinishBake` (новый путь) и `gunFinishes` в `pwpwarfare-common.toml` (выключить до денег без «да» авторов паков).
  Что из чего у ствола — только `GunParts` (pwp-logic `warfare/finish`: роль по имени кости и предков, кости-контейнеры
  без роли, дерево по цвету, длинный тонкий — металл, сглаживание; что красит отделка — `GunParts.paints`), разметка
  модели — `GunFinishParts` (кубик → материал), текстура — серая только под крашеными кубиками, тон краски на детали
  одинаковый (`GunFinish.neutralOnPart`: от родной текстуры только швы и тени — чёрный пластик не «съедает» узор).
  Вне первого лица (земля, рамка, другие игроки) TaCZ рисует LOD-модель с безымянными костями — её кубики берут
  материал у полной модели (`GunParts.vote`, точки поверхности; скрытые варианты `mag_extended_*` не голосуют).
  Тонируются лишь кубики самого ствола: насадки и гильзы TaCZ рисует внутри ствола, их не трогать. Ошибся детект —
  правка в `assets/pwpwarfare/gun_parts.json` (кость → материал, `*wood` — тан-пластик), проверка — клиент с
  `-Dpwp.finish.debugParts=true` (материалы цветами, в логе — «кость → материалы» для правок). `GunFinish` живёт в
  pwp-core: поменял его — клади в клиент оба jar.
  Экраны: «Арсенал» (`SkinInventoryScreen`, режим GEAR — стволы, отделки, ножи) и «Мой вид» (режим LOOKS — титул,
  нашивка, ранги; ссылка в профиле лобби), админ-форма кейсов `CaseAdminScreen` (`CaseAdmin`, `CaseAdminRules`).
- Праздничные события (`docs/HOLIDAY_EVENTS_PLAN.md`): правила — pwp-logic `com.pwp.api.holiday` (календарь, фазы,
  `EventTokens`, `DailyOffers`, `EventTrack`, `CommunityGoal`, `TruceSchedule`, `EventQuests`; общие с core); событие —
  запись core `holiday_events` (JSON `HolidayConfig`, всё настраивается в `/api/v1/admin/events`), начисление — только
  core `HolidayService.applyMatch` (боты — поле `bot` записи матча); покупка — `EventData.Buy` → `POST /api/v1/events/buy`
  (цену и «сегодня ли в предложениях» проверяет core); сезон на сервере — `SeasonState`, перемирие — `TruceService`
  (пауза через `match.isPaused`), флаги боя — `SeasonState.flag` (`giftDrops`, `lobbySnowballs`), «12 дней фронта» —
  `AdventCalendar`; пульт — раздел «Праздники». Праздничные отделки `GunFinish.event()` в оружейный кейс не идут.
- Ранги ролей: формула — `RoleRank` (pwp-logic `src/progress`, общая с core), ключ роли — `RoleRank.roleKey(кит)`;
  мод шлёт `roleSeconds` в записи матча (не ботов) → core `player_role_time` (`RoleTimeRepository`), профиль и
  `arsenal` отдают `roleTime`; на сервере — `PlayerRoleTime.badge`, в строке игрока — поле `rank` (только своей
  команде), рисует `CosmeticBadges.draw/rank`; значки — `tools/generate_rank_icons.py`.
- Визуалы основателя («демон»: крылья, нимб, печать, частицы, перелив ника на табло) — только OWNER в креативе (`FounderFx`,
  pwp-logic); кто горит — сервер `FounderService` → `FounderFxPacket`, рисует клиент (`FounderLayer`, `FounderFxClient`).
  Крылья — Icarus с разрешения автора, авторы в `textures/founder/CREDITS.md`; текстуры — `tools/generate_founder_fx.py`.
- Чат — только через `ChatGuard.filter` (`ChatText.clean`: без `§` и управляющих, ≤ 256; фильтр `config/pwp_chat_filter.txt` + антиспам + мут `/pwpmute`); новый канал чата обязан идти через него.
- Уведомления игроку — одна система `UIToast` (на экранах — справа сверху, в HUD — ярус ленты `HudZones.feed()`); сервер → клиент — `PacketNotification` (ключ lang). Своих тостов/лент не заводить.
- Мейн-зона (`MainZoneGuard`) стирает в мейне всё, кроме игроков, техники PWP, предметов и Display; служебная сущность
  PWP, которой там жить (снаряд удара, ящик сброса), — метка `WarfareKeys.MAIN_ZONE_EXEMPT` при создании.
- Размер экранов PWP отдельно от GUI Minecraft — `ScreenScale` (настройка `core.screen_scale`); экраны — классы
  `com.pwp.*`/`com.pigeostudios.*`. Масштаб окна меняет только `Init.Pre` показанного экрана (`== mc.screen`): моды
  инициализируют скрытые экраны (ReplayMod — jGui-обёртку каждого экрана), и чужой init сбивал масштаб открытому PWP.
- Пауза матча — `MatchPauseGuard` (всё замерло на сервере; тик матча пропускается, но видимость — MapSync и досылка
  сменившим команду — идёт: `GameLogicEvents.syncWhilePaused`; заголовок паузы снимает `ClientboundClearTitlesPacket`); огонь блокируется через `MainZoneFireGuard.isFireBlocked` (мейн-зона и пауза).
- Снос блоков взрывами и снарядами — одно правило `BlastRules` (pwp-logic) через `BlastGuard` (`com.pwp.blastprotection`):
  постройки PWP (неймспейсы `pwpwarfare`/`pwp_medicine`, кроме ралли) не сносит ничто, мир — только в пробоине
  `BlastRules.breachRadius` по калибру снаряда (`StructureFireEvents.caliberOf`) или радиусу взрыва; блок копит износ
  (`BlockWearBook`, трещины `destroyBlockProgress`; свой обход пробоины в `ExplosionEvent.Start` — `BlastGuard.wearAround`, он же бережёт мейн-зоны и лобби — защиты в `Detonate` его не видят; дерево — `BlastRules.blastHardness`; КПВТ и бронебойный автопушки точат блок прямым попаданием — `BlastRules.directWear` → `BlastGuard.directWear`; воронки EO у мейна и в лобби гасит `ExplosionOverhaulCraterSiteMixin`,
  калькулятор взрыва сносит только ралли: лучи SBW до камня у малых взрывов не доходят) и вылетает по прочности от твёрдости: кирпич от автопушки — с 4–7,
  песок — с пары, танк — дыра около 3×3 (`breachScale` в `pwpblast.toml`; воронки EO — только грунт). Путей сноса четыре, закрыт каждый: калькулятор взрыва (ваниль, TaCZ, SBW — у SBW снос в отложенной
  задаче, `ExplosionEvent.Detonate` приходит с пустым списком), детонация Forge (`BlastEvents`), прямой `destroyBlock`
  снарядов SBW/DragonRise (`ProjectileBlockHitMixin`, SRG-имена), воронки Explosion Overhaul (`ExplosionOverhaulCraterMixin`
  на его чёрный список). Обновил SBW, DragonRise или Explosion Overhaul — сверь эти места; новый путь сноса — через `BlastGuard`.
- Огонь по постройкам (рация ФОБа, стены, колючка, станция техники) — одно правило `StructureFire` (pwp-logic): прямое
  попадание — по калибру (таблица «сколько попаданий держит», стрелковое не берёт; числа урона снарядов FCP мелкие —
  не брать), осколки снаряда — доля попадания со спадом, взрыв без калибра (FPV, C4, миномёт) — по силе (`FobDamage`).
  События — `StructureFireEvents` (`ExplosionEvent.Start`, попадания TaCZ/SBW; калибр — `caliberOf` по классу снаряда
  SBW: обновил SBW/FCP — сверь). Износ стены/колючки/станции = прогресс разбора (`takeFire`: стадии оседают, свои
  досыпают лопатой, на нуле — снос без возврата материалов); рация — `HubBlockEntity.takeDamage` (HP `fobHealth`).
  Своя команда не бьёт; блоки построек взрыв не сносит (`BlastGuard`).
- Ресурсы ФОБа — `FobSupply` (pwp-logic): «Стройка» (`HubBlockEntity.getMaterials`) и «Патроны» (`getAmmo`) раздельно, новый ФОБ с нуля (без логистики у команды — `SmallModeRules.fobStartSupply`); пополнение кита — `ResupplyHandler.refillKit`. Лопата — `ShovelRules` (ПКМ строит, ЛКМ разбирает/подкапывает, `ShovelService`).
- Стадии построек (ФОБ, станция, стены, колючка) — `BuildStages` (pwp-logic): чертёж-голограмма до первого удара;
  станция и колючка работают только целыми (`EntrenchingToolItem.isOperational(state)`). Ход стройки клиентам —
  `BuildStages.shouldSync`, полоса — `BuildProgressView`. Имя постройки у прицела — ключ `block.pwpwarfare.<id>`.
- Рация ФОБа — как в Squad, `FobRadio` (pwp-logic): износ = подкоп + огонь; ниже 75 % — спавна нет
  (`HubBlockEntity.spawnAllowed` → `HubInfo.isBlocked`, остальное работает); враг довёл до нуля — горит 75 с
  (`bleedUntil`, NBT `BleedUntil`): враг не копает, свои чинят лопатой или сносят без тикетов; догорела — тикеты
  (`fobDestroyPenalty`). Свой полный разбор — без тикетов. Рации нет — `FobFall.clearAround` сносит станции, спавн-бункеры
  и установки в радиусе (стены и колючка остаются).
- Спавн на ФОБе — как в Squad, одно правило `FobSpawn` (pwp-logic): рация сама спавна не даёт, лидер строит у неё
  спавн-бункер (`Structure.HAB`, wire 19, 500 стройки, один на ФОБ; блок `HabBlock`/`HabBlockEntity` — наследники станции
  техники, модель — `tools/generate_hab_blueprint.py`), бойцы появляются вокруг бункера; выключают его рация (горит/<75 %),
  недострой/разбор бункера и перевес врагов 2 в 20 … 8 в 80 блоков (`habOverrun`). Бункер не нужен (`needsHab`) в малых
  режимах, на «Стрельбище» и без логистики — там спавн у рации и прежнее `hubBlockRadius`/`hubBlockEnemyCount`. Сервер —
  только `FobSpawnService` (тик матча, рация, `PacketRespawnRequest`): бункер ФОБа — ближайший свой в `hubBuildRadius`
  (реестр `structures.habs`), причина — `HubInfo.spawnReason` → клиенту (статус деплоя `NO_HAB`/`HAB_DOWN`).
- Логистика — `LogisticsService` + `TruckSupply`: бак грузовика (`VEHICLE_BUILD` + `VEHICLE_MATS` ≤ `VEHICLE_MAX_MATS`), выгрузка/загрузка — пункты меню техники J; радио ставят у своего грузовика, не в мейне и не ближе 30 блоков к своему и только с бойцами отряда рядом (`FobPlacement`, `matesNeeded`); выгружают и у недостроенного ФОБа, забирают — только с достроенного (`VehicleActions.logistics(…, fobBuilt, …)`). Ящик (`SupplyCrateEntity`) — только сброс командира.
- Смена роли живым — `RoleChangeService` (+ `RoleSource`); мешок патронов — `AmmoBagService` (100 очков, цена предмета —
  `AmmoBagCost`, выдача — `ResupplyHandler.refillFromBag`); полевой ремонт ключом SBW — до потолка категории `FieldRepair`
  (`SbwRepairToolCapMixin`, обновил SBW — проверь `RepairToolItem.onRayHitEntity`); станция техники — `VehicleStationBlockEntity` (ремонт за стройку, БК за патроны; одна на ФОБ, как в Squad — `PacketBuildRequest.stationAtFob`); брошенная техника — `VehicleAbandonService`.
- БК техники — слоты пула `vehicles.toml` (правило и таблица — `docs/VEHICLE_AMMO.md`). Патроны по типу (`@RifleAmmo`,
  `@HeavyAmmo` …) — одна `superbwarfare:ammo_box` на тип с запасом в NBT (`tag = { HeavyAmmo = N }`), не стопки
  `rifle_ammo`/`heavy_ammo` (1 патрон = 1 предмет, 64 в слоте — машине не хватало лент); снаряды и ракеты — стопками.
  Пополнение станцией — `VehicleRearm` (pwp-logic: шаг, ключи NBT коробки).
- Артналёт: расписание (пристрелка → тишина → 3 залпа) и зона (круг/полоса/ползущий `CREEP` — залп бьёт свою треть полосы; контур для запрета по мейнам) —
  `ArtilleryPlan` (pwp-logic); зона в `ActiveStrike.zone()` (сохраняется и синхронизируется своей команде), выбор на
  карте — `SquadMapRenderer.artAim` → `CommanderAbilities.UseArtillery`.
- Подъём раненого: бинтом — любой боец своей команды (`BandageItem`, 8 с, цель запоминается в начале; решение
  владельца 01.12), аптечкой — только медик (канал `DownedHandler.onReviveInteract`); правила — `CombatRules`.
  Ход подъёма всем рядом — `ReviveFeedback.progress/stop` (новый способ подъёма обязан слать их) → `ClientRevive`:
  поза на колене (`RevivePose`, миксин `RevivePoseMixin`), полоса у поднимающего и на экране раненого. Тому, кто
  стоит над раненым, «позвать медика» не писать (решение владельца 01.12).
- Голосование за дивизию — `DivisionVote` (pwp-logic) + `DivisionVoteService` (в ожидании; пока идёт —
  `WarfareWorldData.activeDivision` даёт null и площадки команды ждут), экран `DivisionVoteScreen`.
- Киты и лимиты в бою — только `WarfareWorldData.effectiveKits` и `KitAccess.rule` (киты фракции + `kits`/`limits`
  дивизии); `blueKits`/`redKits` напрямую — только редактор. Свой кит дивизии: `kits = [{ base = "<файл кита>", … }]`.
- Запросы поддержки (арта, разведка, сброс, CAS) — одна очередь по отрядам `MatchState.artRequests` (`SupportRequests`,
  сервер `SupportRequestService`: 60 с на ответ, подтверждение — та же способность командира с её кулдауном, тост отряду);
  журнал персонала (метки, пути, запросы, деплой) — `StaffLog` → `logs/pwp-staff.log` (строка — `StaffLogLine`); звуки связи — `ClientRadioSounds`
  (`tools/generate_radio_sounds.py`); флаги и скины «Германии» и «Ополчения» — `tools/generate_faction_art.py`.
- Смерть игрока не вызывать (`kill()`) изнутри `LivingHurtEvent`: внешний `hurt()` убьёт его второй раз (двойные
  тикеты и убийства). Добитый лежачий — `DownedHandler.FINISHING`, `forceGiveUp` на его тике.
- ПКМ по сущности с оружием TaCZ в руках до сервера не доходит (TaCZ отменяет всё, кроме рамок) — как
  `ClientDrag.onUseKey`, шли взаимодействие сам. Shift + взаимодействие с игроком не отменять
  (`InteractionEvents.onGlobalEntityInteract` бережёт только инвентарь техники).
- Название дивизии игроку — `DivisionNames` (lang `pwpwarfare.division.<фракция>.<id>`, три языка; `name` в TOML — ru).
- Перетаскивание раненого — `DragRules` (pwp-logic) + `DragService` (старт из `DownedHandler.onReviveInteract`, Shift без
  аптечки), клиент — `ClientDrag`; тащащему стрелять нельзя через `MainZoneFireGuard.isFireBlocked`. Живого раненого
  двигает его клиент (`DragRules.followStep`), сервер лишь поправляет при отрыве: телепорт каждый тик ставит позицию
  без интерполяции — у игрока дёргается картинка. Проверка без второго клиента — приказ ботам «Тащить раненых» (F6).
- Способности командира — `CommanderAbilities` (+ `CommanderRules`, готовность — тип данных `commanderState`); артналёт и подтверждение запроса лидера — одна способность. Удары — снаряды SBW по `StrikeArc` (`StrikeShells`), звук и дрон разведки — `AbilityEffects`; владелец снаряда — командир (`ActiveStrike.owner`), тимкилл ударом (`StrikeShells.isStrike`) — без лестницы; проверка без кулдауна — `/pwpwarfare strike <способность> <x> <z>`.
- Таймер возрождения проверяет сервер (`PacketRespawnRequest`, `RespawnTimerMixin`) по часам матча без пауз —
  `MatchPauseGuard.matchTicks` (`PauseClock`, pwp-logic); новое «ждать N с в бою» — по ним же, не `serverTicks`.
- Метки — одно правило `MapMarks` (pwp-logic `map`): кто ставит (SL/FTL, командир), цвет = сторона (враг — красная,
  командир — жёлтая только со своей вкладки, лидеры — зелёная; решает сервер, не пакет), кто видит (метки, пути, запрос
  арты — вся команда; приказы и пинги — отряд/звено), кто снимает (автор или командир — метку и путь одинаково), какие значки у какой стороны (`ENEMY_ICONS`/`OWN_ICONS`,
  `iconAllowed` — сервер отбрасывает чужой), срок и
  угасание каждого вида (`Kind`). Сервер меток и путей — один `MarkerManager` (поставить/снять/погасить/сохранить/синк);
  ввод на карте M и карте деплоя — один `MapMarkInput` (меню `SquadContextMenu`, ПКМ по метке или пути — корзина);
  своих сроков, цветов и копий ввода не заводить. Способности командира — только вкладка «Поддержка», не меню меток.
  Приказы и пинги — в мире и на карте (дальномер только у приказа), метки карты и «враг здесь» — только карта и компас;
  что рисовать в мире — `WorldMarks`, рендер — один `WorldMarkersHud` (мировые координаты, не HUD-проекция).
- Обращения (жалобы и «позвать админа») — `ReportService.report/help/followUp/auto` → core `ReportController`. Антиспам и
  склейка повторов — только `TicketRules` (pwp-logic `src/progress`, общие с core: одно открытое обращение автора на
  игрока). Очередь F6 → «Обращения» → «Жалобы» группирует `ReportCases` (одно дело на нарушителя), подсказка наказания —
  `ModerationAdvice`; ответы авторам — core `player_inbox` → `TicketInbox` (опрос на любом сервере). История
  наказаний — `CoreApi.recordPunishment`.
- Наблюдение модератора (трассеры, рамки, пути пуль, камера за игроком) — сервер `warfare/observe/ObserverService`
  (счётчики — `ShotBook`, pwp-logic), клиент `client/observe`. Позиции и пули шлются только при `viewerKey == ALL`
  и правах MODERATOR+: любой новый поток «всё про всех» — через ту же проверку, иначе это wallhack.
- «До боя не хватает N» — одно правило `SeedingGoal` (pwp-logic `src/progress`: лобби `LobbyHome.goal`, core
  `GET /api/v1/public/seeding`, бот); пороги лобби уходят в core в heartbeat (`Heartbeat.seeding`). Призыв бота —
  `bots/seeding_call.py` (каналы `DISCORD_CALL_CHANNEL_ID`/`TG_CALL_CHAT_ID`, пусто — выключено).
- «Чем убит» — правило `DeathInfo` (pwp-logic, видимость: врагу без ника), сервер `DeathInfoService.send` (нок и смерть
  без нока), клиент `ClientDeathInfo.line()` (нок, экран смерти, плашка над картой меню K). Своё убийство без стрелка
  (как зона мейна — `DeathInfoService.killInEnemyMain`) — своя причина в конец `DeathInfo.Cause`, не «Ранение».
- Кто нанёс урон — `DamageOwner.of` (warfare `util`), не `getSource().getEntity()`: мины и C4 SBW не `Projectile`, а
  хозяина-покойника SBW не находит. Новый заряд SBW — его id в `DamageOwner.CHARGES`.
- Приглашение в отряд — `SquadInvites` (pwp-logic) + `SquadInviteService` (книга в памяти, 60 с); вступление мимо замка —
  только `SquadActions.join(…, invited = true)`.
- Колонка отрядов K: что можно с бойцом (меню и зоны перетаскивания — один список), ПКМ-меню отряда, «Без отряда» —
  `SquadColumn` (pwp-logic) → `SquadList`; кнопка строки командира (стать / снять кандидатуру / сложить полномочия) —
  `CommanderOffice` + `CommanderOfficeService`.
- Звено: кто-то перестал командовать звеном (ушёл, исключён, переведён, унаследовал отряд) — `SquadActions.passFireteamLead`
  (правило `FireteamRules`), бойцу — тост `notifyMember`. Часы лидера на сервере — `PlayerHours` (из профиля core при входе,
  без отдельного запроса) → `SquadActions.leaderHours` → тег `LeaderHours` в пакете отрядов.
- Захват точки — как в Squad v2.15, правило `CaptureRules` (pwp-logic): двигает большинство, поровну — оспорена;
  скорость — от перевеса по кривой Squad (`captureTimeMinutes` карты — время при перевесе 1); вражескую точку сбивают
  от `captureMinEnemy` своих (Forge-TOML, 3). `|captureRate|` в `PacketSyncPoint` — перевес; шевроны плашки
  (`CapturePointTile`) — `CaptureBar.arrows/arrowAlpha`, цвет полосы — кто влияет, иначе чей прогресс (`progressSide`).
- Степень победы — `VictoryDegree` (pwp-logic) от тикетов на GO (`MatchState.blue/redStartTickets`), считает сервер в
  `executeVictory`, клиенту — только код в `PacketOpenVictoryScreen`. Заставка старта боя — `MatchIntroService.send` на GO
  → `MatchIntroOverlay` (вместо /title); значок дивизии — `DivisionIcon` (PNG из `tools/generate_division_icons.py`),
  звуки начала и конца матча — `ModSounds.MATCH_*` (`tools/generate_match_sounds.py`, нужен ffmpeg).
- Слои карт (`docs/LAYERS_PLAN.md`; **ночь отложена** — `NightShelf.SHELVED`: ночных слоёв нет в лобби, тьмы/ПНВ/фонарей нет): слой = карта + режим + раскладка + стороны + время/погода — `map_config.layers`,
  разбор и значения по умолчанию — `Layers` (pwp-logic `api/match/layer`), выбор вариантов/ротация/без повторов —
  `LayerPool` (карта — не 2 раунда подряд, `MAP_NO_REPEAT`; фракции — `FactionRotation`, 5 раундов, история
  `factionHistory`), пул и «следующий» — `config/pwp-layers.json` (`LayerSettings`, лобби — `LobbyLayers`; админ — F6
  «Лобби» → «Слои» через `AdminAction.LobbyLayer`, пульт, `/pwp server layer|nextlayer`). Лобби → матч — поле `layer`
  в `lobby_settings.json` (`MatchHandoff.Settings`) → `map_config.layer`; небо матча держит `LayerSkyService` (время,
  погода, ПНВ — право проверяет сервер), клиент — `ClientLayerSky` (туман `LayerSky`, потолок яркости, фильтр ПНВ).
  ПНВ-шлемы WRB — `NvgHelmets` (id шлемов и NBT `nvg_down` из jar мода; обновил WRB — сверь): очки шлема и клавиша N —
  одно состояние, слой не разрешает — сервер поднимает очки. Картинка ПНВ — прибор `NvgDevice` (pwp-logic, профиль по
  шлему) → пост-шейдер `NvgPostEffect`; шейдер и клавишу WRB перехватывают `WrbVisionShaderMixin`/`WrbNvgKeyMixin`
  (обновил WRB — проверь `VisionShaderManager.isNightVisionActive`, `NVGToggleHandler.handleVisionToggle`). Вид ПНВ без
  рук — клиент с `-Dpwp.nvg.autotest=true` (`NvgAutoTest`: ночь у себя, все приборы, кадры `screenshots/nvg_autotest_*`, выход). Тьма ночи — своя: пост-проход `NightDarkness` после фонарей Open
  Lights (свет блоков по сеткам вокруг камеры — только `getBrightness`, у игроков Starlight; руки — затемнённая карта света; `docs/LAYERS_PLAN.md` §6.3), в трубке
  ПНВ и с шейдер-паком его нет; рисуешь в `AFTER_LEVEL` поверх мира — приоритет LOWEST (после тьмы); мод True Darkness
  не нужен, если стоит — его глушит `TrueDarknessOffMixin`. Фонарь с лучом — моды Open Lights + TACZ Open Lights, **убраны со всех серверов и клиентов 07.12** (решение владельца;
  вернуть — только с ночью: jar в Pwpfiles, лобби и шаблон; миксины луча ×5 удалены, искать в git) (насадка в слоте LASER, спека кита `laser`); конфликт его клавиши с K снимает `KeyDefaultsMigration.fixConflicts`.
  Ночью (`Layer.flashlights`) фонарь на стволы ставит сервер — `NightLightsService.equip` в конце `applyKitToPlayer`
  (выбор насадки — `NightLights`, правило TaCZ `IGun.allowAttachment`), киты не трогать; лазер TaCZ — ИК, виден
  только в опущенном ПНВ (`TaczIrLaserMixin`; обновил TaCZ — проверь `BeamRenderer.renderLaserBeam*`). Ореол ПНВ —
  от источников из мира (`NvgLights`: светящиеся блоки + фонари Open Lights, если мод стоит, — `WeaponLightManager.activeLights`), не по яркости пикселей; вид засветки (белое пятно + дымка) подогнан по кадрам
  Tarkov — профиль и коэффициенты в `docs/LAYERS_PLAN.md` §6.2, менять — со сверкой самопроверкой.
  Подписи слоя — `LayerText` по частям (карта, режим, время, погода), не ключ lang на слой.
- Пати, кланы, турниры — `docs/SOCIAL_PLAN.md`. Пати: правила `PartyBook`/`PartyRules` (pwp-logic `src/api`), лобби
  `PartyService` (книга в памяти, файл `lobby_parties.json` в матчи, присутствие по `match_online.json`), матч
  `PartyMatch`; в очередь пати встаёт одной записью (`JoinQueue`). Кланы: `ClanRules` (`src/progress`, общие с core),
  core `ClanRepository`/`ClanController` (всё `SERVER_ONLY`, сайт — `/public/clans`), мод `ClanService` (тег в Tab и
  чате, чат клана опросом core). Турниры: `Bracket`/`TournamentRules` (`src/progress`; сетка не хранится — посев +
  `tournament_results`), core `TournamentRepository`/`TournamentController`; лобби `TournamentLauncher` (`claim` →
  отдельный сервер с `lobby_roster.json` = `TournamentRoster`, `MatchInfo.tournament` — чужих не пускает), матч
  `TournamentMatch` (только составы и MODERATOR+, команда по сетке, итог в core); судья — `AdminAction` MODERATOR+.
  Болванчики ни в пати, ни в кланах, ни в составах — кроме тест-флага «Боты в пати» (вкладка «Боты», `/pwpbot party`,
  `Bots.partyAllowed`): бот сам принимает приглашение, в матче команду и отряд ему даёт `PartyMatch`. Имя (и uuid)
  бота переживает переброс лобби ↔ матч (`BotHandoff.names`).
- «Сообщество» — одно окно (`docs/ui-mocks/community.md`, вариант B): «Главная» `SocialHubScreen` (все люди
  списком — `SocialRoster`, pwp-logic: один человек — одна строка, сведения сливаются по uuid; справа карточка с
  действиями `SocialMenu`, приглашения — полосой сверху), слева колонка разделов `SocialHub` — у «Главной» и у экранов
  друзей/пати/клана/турниров (`SocialScreen.inHub`); переход по колонке заменяет экран. Новый раздел — `SocialHub.Section`;
  плитка «Меню PWP» раздела открывает его через `SocialHub.open`. Статус соклановцев — поле `status` в `/clans/me` (как у друзей).
- Соц-2 (`docs/SOCIAL_PLAN.md` §6–7): настройки пати/кланов/друзей/Discord — одна таблица `SocialConfig` (pwp-logic
  `src/progress`, core `social_config`), в моде — только `SocialSettings.get()` (кэш 60 с), правка — карточка «Настройки
  сообщества» (`SocialConfigScreen` → `SocialAdmin.Set` → `AdminAction`); новое поле — в `FIELDS` + lang
  `pwp_core.social_cfg.<ключ_в_нижнем_регистре>` и `.desc`. Друзья — core `FriendRepository`/`SocialController`, мод
  `FriendService` + `FriendData`, экран `PWPFriendsScreen`; онлайн и «где друг» — из heartbeat (`Heartbeat.players`,
  без ботов). Блок (`FriendService.blocks/blockedEither`) обязан уважать любой новый способ писать или звать игрока.
  События клана — системные строки `clan_chat` (`source = sys`, `вид|кто|кого|число`), текст — `ClanFeedText`;
  новое событие — в `ClanRepository.SYSTEM_LINES` + lang `pwp_core.clan.feed.<вид>`. Уровень/задания/вызовы клана —
  `ClanLevels`/`ClanQuests`/`ChallengeRules`; бонус «вместе» к XP — `TogetherBonus` (конец матча). Мост с Discord —
  `bots/clan_bridge.py` (опрос ленты core, каналы от `/pwp-clan link`).
- Вид клана (`docs/CLAN_PARTY_STYLE_PLAN.md` §4): тег — `TagStyle`, герб — `ClanEmblem` (pwp-logic `src/progress`,
  что показывать при упавшем уровне — `shown`); core — колонки `clans.tag_style`/`emblem`, `/api/v1/clans/style|emblem`
  (`ClanData.Style/Emblem`), отдаёт в `/clans/me` и `tagInfo` (`s`). Рисовать тег и герб на экранах PWP — только
  `CosmeticBadges.drawTag/drawEmblem` (атлас — `tools/generate_clan_emblems.py`, порядок = `SHAPES`/`SYMBOLS`, новые —
  в конец); ванильный чат и Tab — застывший `ClanService.tagComponent`. Редактор — «Клан › Управление › Вид».
- Управление кланом (Соц-3, `docs/CLAN_ROLES_PLAN.md`): роль и право в клане — только `ClanPermissions` (pwp-logic
  `src/progress`, core и мод; меню бойца — `menuFor`, клиент — `ClientClan.Clan.can/menuFor`), не `== LEADER`/`"OFFICER"`.
  Лестница `Role` MEMBER < OFFICER < DEPUTY < LEADER (в БД — имя), новобранец — метка `ClanRules.isRecruit`. Набор —
  `ClanJoinPolicy` (`join_policy = -1` — старый `recruiting`); автопередача главы — `ClanSuccession` + core
  `ClanSuccessionJob` (раз в час); создать клан — заслужить: `ClanRules.CreateNeeds` (уровень, дни с матчами,
  Coins списываются в транзакции создания, пороги — `SocialConfig`); модерация — `ClanAdminRules` (уровень на действие) → core `ClanAdminRepository`
  (`/api/v1/admin/clans/search|card|action`), в игре — `ClanAdmin.Act` через `AdminAction` и `ClanAdminScreen`;
  в журнал — `actor = moderation` и причина, ник модератора — только в аудит. Письма клана — `player_inbox` вида
  `clan` (`TicketInbox` → `pwp_core.clan.inbox.<вид>`). Событие `admin_*`/`mute`/`settings` в Discord не уходит
  (`ClanRepository.discordHidden`).
- Возврат в лобби после матча — только `MatchShutdown.schedule` (`MatchStatsTracker.scheduleServerShutdown` зовёт его).
  Сроки (экран итогов, halt, сколько лобби ждёт после `stop.signal`) — только `MatchStopTiming` (pwp-logic): лобби ждёт
  дольше, чем матч показывает итоги. Имя матча в heartbeat — `MatchServerName` (имя папки `match_NN`). Папку снятого
  матча лобби удаляет в фоне, в очереди подготовки (`ServerManager.stopServer`) — на главном потоке это ~6 с зависания.
- Публичная статистика сайта — `PublicStats.aggregate` (сборка без SQL, тест `PublicStatsTest`, кэш 60 с) + `PublicStatsRepository`;
  uuid наружу не отдаётся, ник — только в рекордах. Новый график — поле в `aggregate`, рисунок — своя функция `draw*` сайта.
- «Состояние серверов» сайта — `GET /api/v1/public/health`: журнал heartbeat'ов за час в памяти core `ServerHealth`
  (статус, стабильность, просадки, обрывы, поминутная история; тест `ServerHealthTest`) + нагрузка машины `HostLoad`;
  данные шлёт `Heartbeat.perf` (TPS/MSPT, heap, CPU процесса, аптайм). Новая метрика — поле в `perf` и в `ServerHealth.Sample`.
- «Баг или идея» — карточка `PWPFeedbackScreen` → `ProgressData.SendFeedback` → `FeedbackService.submit` (кулдаун,
  координаты, карта/режим через `FeedbackService.matchContext`, версии, хвост лога) → core `player_feedback` → боты
  (`reports_feed.poll_feedback`). Лог чистится дважды — `FeedbackRules` (pwp-logic): клиенту не доверяем.
  У бага обязательна связь Telegram/Discord (`FeedbackContact`, видят только админы). Статусы — `FeedbackStatus`,
  переписка — `feedback_messages`; ответ/статус (`FeedbackData.Answer`, веб-модерация) уходит автору через `player_inbox`.
- Все обращения — одним видом: у админа вкладка F6 «Обращения» (`TicketsTab`: `ReportsTab` + `FeedbackTab`, баги —
  ADMIN+), у игрока «Мои обращения» (`MyTicketsPane`, общая для «Сообщества» и «Бага или идеи»). Переписка рисуется
  только `UIChat` (реплики — `TicketBubbles`), в веб-модерации — те же карточки с пузырями.
- Уровень, задания недели, «Основатель», воронка, D1/D7 — правила в `pwp-logic/src/progress/java` (`LevelCurve`,
  `WeeklyQuests`, `FounderAward`, `Funnel`, `Retention`); эти исходники компилируют pwp-core И core-service — одна формула.
  Прогресс заданий начисляет core при записи матча (`MatchController` → `QuestService.applyMatch`), не клиент. Показ:
  тип `weeklyQuests` (карточка «Задания», плитка на «Главной» лобби), после матча — тип `matchProgress`.
- Воронка новичка — только сервер: `FunnelEvents.record` (шаг раз за сессию лобби/за матч, пачкой в core); лобби —
  вход и голоса, матч — `MatchFunnel` (раз в секунду по состоянию). Метрики — `/api/v1/admin/metrics/funnel|retention`.
- Командная игра (ФОБ, ралли, спавн на твоём, разрушенное вражеское, защита, подвоз, помощь по технике): когда
  засчитывать — `TeamPlay` (pwp-logic), начисление — методы `MatchStatsTracker.record*` (атакующие построек —
  `recordStructureHit` из взрывов/пуль/лопаты/рук, гибель — `recordStructureKilled`); владелец ФОБа — `HubInfo.owner`,
  ралли — `Squad.rallyOwner`. В core счётчики уходят в запись матча (`MatchPlayer`, `match_players`) и в накопительную
  статистику (`PlayerStats`, `player_stats`): ключи — `MatchStatsTracker.addTeamPlay`, колонки — один список
  `MatchPlayerColumns` (вставка, миграции; новый счётчик — строка там + `schema.sql`). Начисления по матчу (задания,
  праздничная валюта) читают поля прямо из `MatchResult` в `MatchController`.
- Очки матча — только `ScoreRules` (pwp-logic) от счётчиков `PlayerMatchStats` (табло, итоги, `match_players.score`); XP за матч и за событие — `XpRules` (очки × 5 + минуты + исход; Coins — core). «+XP · причина» — `MatchStatsTracker.award` → `RewardPackets.XpGain` → `ClientXpToast` (UIToast `XP`), своих тостов не заводить. Анти-фарм: лечение — `HealCredit`, подвоз — `SupplyCredit` (ключ машины `VEHICLE_FOB_LOADED`), стройка — `BuildCredit` (новая постройка: `completed` при достройке, `dismantledByOwnTeam` при разборе своей). Роль в итогах — `RoleTime` (где дольше живым). Экран итогов: вклад и «лучшие по ролям» — тип `matchSummary` (`MatchSummary`, `MatchHighlights`), уровень и задания — `matchProgress`; блоки — `InfoBlock` в прокрутке (текст переносится, без «…»). Трекер включается на GO; бой из сохранённого мира подхватывает `MatchStatsEvents`; награды на экран победы уходят до сохранения в core (`persistResults`). Кэш профилей `PlayerData` сбрасывается при смене сервера (`PlayerDataReset`).
- Подключение игрока к матчу из лобби — только `MatchAllocator.connectOrQueue` (очередь + резервные слоты).
- Команда при входе — выбор игрока (экран команды, автоназначения нет); правило выбора/смены — `TeamBalance.check`
  (как в Squad: сменить — до и после старта боя, только в меньшую; в бою после смены — кулдаун 5 мин), сервер —
  `StagingService.selectTeam`.
- Голосования лобби — `VotePhases` (карта 60 / режим 30 / стороны 30 с; один вариант — фаза пропускается); режимы
  голосования — `GameModes.votable` («Стычки» и «Разминки» там нет) + сидинг `Seeding.modes` (1–5 игроков —
  «Разминка», если карта объявила `modes.warmup`; с 6 она идёт ещё 5 мин боя и кончается — `WarmupCountdown`,
  `MatchWatchdogTicker`). Разминка и стрельбище не идут в статистику (`StatModes`: мод не шлёт `saveStats`, core
  отсеивает их из сайта и истории), XP/Coins/задания — идут; новый запрос по `match_history` для статистики — с
  `PublicStatsRepository.countedMode`. «Плацдарм» — при
  онлайне ≤ 20 (`Seeding.withinPlayerCap`); подсказка «Главной» — `LobbyHome.goal(…, warmup, micro)` по режимам,
  объявленным картами (тип `lobbySeeding`), чтобы не обещать режим, которого сидинг не выберет.
- Своя раскладка режима — `modes.<режим>` в `map_config` (`pattern` + `mainZones`/`spawns`/`mapBounds`/`vehicleSpawners`),
  наложение — `ModeLayout.apply` (pwp-logic) в `WarfareMod.applyMapConfig`; паттерн режима закреплён за ним
  (`ModePatterns.choose`: AAS его не получит). Спавн без `y` — на поверхности (`WarfareMod.spawnPos`). Версия раскладки
  из БД участок режима не перетирает, «навсегда» его не сохранить (`MapLayoutState.modeLayout`).
- Техника — во всех режимах (`Mode.vehicles`, тест `ModeLayoutTest`: у каждой команды ≥1 площадка); «Разминка» — 2 MRAP +
  транспорт в мейне и своя граница участка (`modes.warmup.mapBounds`, ~1,1 км), без снабжения (ФОБ без грузовика).
  Малый режим («Плацдарм», «Стычка», «Разминка» — `GameModes.isSmall`): ближе ралли/ФОБы, ожидание ≤ 90 с —
  `SmallModeRules`, лёгкая дивизия — `DivisionPlan.sizeFor`. Списать тикеты (смерть, ФОБ, ралли, техника) — только через `MatchState.ticketCost`: в «Разминке» и на «Стрельбище» он даёт 0. ФОБ без грузовика и с запасом 500/500 — только если у
  команды нет площадки с машиной снабжения (`VehicleRegistry.teamHasLogistics`), не по режиму. Убыль тикетов —
  `TicketBleed`. Слот техники с `"surface": true` встаёт на рельеф (`VehicleSlot.onSurface`). Значок режима —
  `ModeIcons` (PNG из `tools/generate_mode_icons.py`; новый режим — функция там же, тест `GameModesIconsTest`).
- Метки карты (игроки и техника) — `MapSyncService`: раз в 4 тика на ключ видимости ростер со снимком (только при
  изменениях, новому зрителю, при смене ключа) или разность сдвинувшихся (`MapPositionBook`, числа — `MapSync`,
  pwp-logic); клиент — `MapTracks` раз в кадр пишет плавную точку (`MapTrack`; в прорисовке — по сущности) в
  `MapPlayerInfo.x/z/rot` и `ClientData.clientVehicles`. Координаты техники через `SyncGameData` не гонять; замер —
  сервер с `-Dpwp.mapsync.debug=true` (байты в минуту в логе).
- Техника на карте — площадки слотов (`VehiclePad` в `VehicleRegistry.pads`, тик `VehiclePadService`, таймер `PadTimer`, размер и значок — `VehicleCategory`); выставление машины — только `VehicleSpawning.spawn` (его же зовёт старый блок-спавнер). Таймеры техники клиентам — `PacketHandler.syncSpawners` (только своей команде). Имя машины игроку — только
  `VehicleNames` (перевод сущности мода по `vehicleId` → `display` пула); ключ пула (`vehicleName`) не показывать.
- Площадки `GROUND`/`AIR` в `map_config` — универсальные: машины ставит дивизия (`DivisionPlan.fillGeneric`, остаток после
  слотов своих ролей по кругу). Скин машины — поле `skin` пула (SkinId SBW/FCP) → `VehicleSpawning.applySkin`.
- Таймауты входа (Forge-рукопожатие дольше 30 с): клиент — `ConnectionTimeoutMixin`, сервер — `ServerLoginTimeoutMixin` и `-Dforge.readTimeout` (матчам ставит `ServerManager`).
  «Превышено время ожидания» при переходе лобби ↔ матч было не медленным входом, а гонкой Forge: сокет переставал
  читаться. Чинит `ConnectionReadResumeMixin` (явный `read()` после `Connection.setProtocol`) — не убирать, таймауты её
  не лечат; обновил Forge — проверь `setProtocol` и `sendPacket`.
- Сторож матча — `MatchWatchdog`; AFK — `AfkTicker`/`AfkWatch` (в «Разминке» кика нет); тимкилл — `TeamkillLadder`; закрепление техники — `VehicleClaim` (лимит на отряд), резерв слота площадки — `PadReserve`.
- Уничтоженная машина SBW остаётся остовом (`isAlive`, флаг `isWreck`): проверка — `VehicleLossEvents.isWreck`, не
  `isAlive`; метку снимает `settleWrecks` (каждый тик), остов не чинят и не пополняют; груз и лут обломков стирает
  `SbwVehicleWreckMixin` (обновил SBW — проверь, что подбитая машина ничего не роняет).
- Убрать машину без последствий боя (админ, возврат брошенной) — `VehicleActionService.removeQuietly`: голый `discard()` = `DISCARDED`, снимает тикеты и высыпает груз.
- Прикапывание мин (удержание ПКМ лопатой) — `MineBurial` (pwp-logic) + `MineBurialService`: меняется только картинка
  (`MineBurialOffsetMixin`, клочки грунта `ClientMineBurial`), сущность не двигать — мины SBW срабатывают по хитбоксу;
  только TM-62 и BLU-43 (Claymore стоит над землёй); обновил SBW — проверь высоту их моделей (`Kind.sink`).
- Установки Frontline Combat Pack (АГС-17, «Корнет», ДШК — `Structure.FCP_*`, wire id 26–28, раздел «Огневые точки») — `FcpEmplacements`: сущности `fcp:empl_*` из реестра (у FCP нет compile-зависимости, мод необязателен — `available()`), каркас — блок M2/АГС/ТОУ-стройки с флагом `fcp` (свой макет `fcp_*_construction`, ход стройки общий), цена — `WarfareConfig.FCP_*_BUILD_COST`. Достроенная установка пуста: патроны — у ФОБа (пункты «Станковое оружие», `PacketRequestAmmo` 5/6; ракеты «Корнета» — тот же пункт ПТРК). Макеты — `tools/generate_emplacement_blueprints.py` (геометрия из jar FCP, цепочка поворотов кубов и костей как в GeckoLib, масштаб 1:1 от центра блока). Они ЗАМЕНЯЮТ прежние M2 / АГС-30 / ТОУ (`FcpEmplacements.replacement/isReplaced`: пока мод FCP стоит, старых нет в радиалке стройки и в пунктах снабжения ящиков M2/АГС, сервер их отклоняет; без мода всё как раньше; код старых установок и построенные остаются); миномёт, РЭБ и мини-РЭБ не заменены. Метки карты «пулемёт/ПТРК» ставит лидер вручную, как «Emplaced HMG/AT» в Squad; сами постройки на карте не рисуются.
- Разбор установок-сущностей лопатой — `Emplacements` (метка при постройке). Установка несёт `VEHICLE_TEAM`, но это не
  техника: меню J, закрепление/замок, запрос на вождение и правила экипажа её пропускают (`Emplacements.is`) — новое правило техники тоже; прогрузка всей карты — `MapPregen` (флаг `data/pwp_map_pregen.txt`).
- Совместимость со SBW 0.8.9.2: vvp — `VvpCompat`, DragonRise — `DamageModifierCompatMixin`; обновляешь SBW, vvp или DragonRise — проверь урон по их машинам.
- Дроны uncomplicated-fpv — свой модуль `pwp-fpv` (оригинальный jar не ставить: тот же modid, деплой-скрипты его
  убирают). Правила матча — API мода `DroneLinkPolicy` (в PWP — `DroneLinkRules`: деплой, мейн-зона), не миксины на
  мод. Дальность/сигнал — `uncomplicatedfpv-server.toml` (`link_range_blocks` — где связь рвётся в поле), вертикаль —
  `VerticalFlight`, батарея OSD — `BatteryModel` (тесты `gradlew :pwp-fpv:test`); монитор SBW и HUD — `MonitorViewHandler`.
  SBW в модуле — через `fg.deobf` из `Pwpfiles/mods` (по SRG-jar не компилируется `super` у переопределений SBW).
- Камера дрона дальше своих чанков — аддон `sbw_mavic_extender` (переносит центр прогруза клиента на дрон); чанки
  оператора на выходе бережёт `MavicChunkReturnMixin` + `DroneViewChunks` — обновляешь аддон, проверь его методы
  `setCenter`/`forget`/`resendSquare`.
- Болванчики (тестовые игроки лобби и матча; вкладка «Боты» админ-панели, фолбэк `/pwpbot`) — `BotService`/`BotBrain`,
  приказы `BotOrders`, взгляд и стрельба `BotGaze`, «суета» `BotChaos`, переброс лобби ↔ матч `BotTravel` (файлы `pwp_bots_*.json`), правила —
  `BotRules`/`BotSteering`/`BotHandoff` (pwp-logic). Это `ServerPlayer` с `BotConnection` (тикает сервис), действуют теми
  же путями, что и люди; ответ сервера боту — `Bots.takeReply` (отчёт «кому отказано»). Касается людей (core, баны,
  AFK, воронка, наказания, роли, сторож пустого матча) — пропускай `Bots.isBot`; считает занятые места (онлайн,
  очередь, резерв, сидинг) — `Bots.slotCount`/`occupiesSlot`. Матч с ботами пишется в core (боты — игроки
  `BOT_NN`) только при включённой «Писать статистику в базу».
- «Режиссёр» (съёмка на ботах, ADMIN+, карточка «Меню PWP», `docs/BOT_DIRECTOR.md`) — сервер `director/DirectorService`
  (киты/наборы, сцены, дубль «Запомнить/Мотор!/Сброс», погода), вождение и наводчик `DirectorDrive`, пакеты
  `DirectorPackets` (тип данных `director`); правила — `RouteDriver`/`SplinePath`/`CameraPath`/`DirectorScene`
  (pwp-logic `warfare/director`). Ботом управляет только через `BotDirection` (мозг сам не ходит, пока `directed`).
  Машину SBW ведёт `VehicleEntity.processInput(битовые клавиши)` на сервере; «без урона» — `SbwVehicleArmorMixin`
  (`m_6469_`): обновил SBW — проверь оба; патроны наводчика — `creative_ammo_box` в инвентаре бота (SBW ищет его
  у экипажа), тяга после «Сброса» — `VehicleEntity.POWER`. Сцены и наборы — вне мира (`~/pwp-director`,
  `-Dpwp.director.dir`): папку матча стирают. Камера — только клиент (`client/director/DirectorCamera`, наблюдатель; первую позу ставит сервер —
  `CameraAt`, иначе «moved too quickly»). Правило ожидания боя (удержание в мейне и т. п.), правила посадки
  (`EntityMountEvent`: кит экипажа, «до старта за руль нельзя», закрепление) и «суета» ботов актёров пропускают —
  `BotDirection.isDirected` (ставить `direct` до посадки). Прогон без рук — сценарий `-Dpwp.director.autotest=<файл>` (`DirectorAutoTest`, кадры в
  `screenshots/director/`); журнал вождения на сервере — `-Dpwp.director.debug=true`. Съёмка одной командой —
  `tools\director\shoot.ps1 -Scene <scenes/*.txt>` (свой стенд :25590 с ролью `match`: папка не `match_*` → лобби,
  где боты не думают — ни команды, ни ходьбы).
- Гайд по технике: строки карточки и справочника — только `VehicleGuide` (pwp-logic: вид машины по категории, кто
  нужен, место, ремонт; ключи `gui.pwpwarfare.vguide.*`), HUD — `VehicleGuideHud` (левая колонка, счётчик посадок
  `config/pwp_vehicle_guide.json`), справочник — карточка «Техника» (`VehicleGuideScreen`, тип `vehicleGuide`, только своя фракция).
- «Стрельбище» (`training`): раскладка — `modes.training` карты, трасса и мишени — блок `range` (`RangeConfig`, без
  него — автокольцо и ряд мишеней), правила — `RangeCourse`/`RangeTargets`, сервер — `RangeService` (мишени с меткой
  `RANGE_TARGET`: без команды, не в `markedVehicles`, сесть нельзя), пакеты `RangePackets` → `ClientRange` (рекорд у
  клиента); весь пул на площадках — `DivisionPlan.everything`; пункты J «Починить»/«Вернуть» — `VehicleActions.training`.
- Мир лобби — три зоны (решение владельца 07.12: стрельбище в лобби, отдельный матч не занимать; «общая платформа,
  где ждут, и отдельные места подальше»): хаб у места появления, пехотное стрельбище к северу, танкодром к югу.
  Раскладка от (0, 0) — `LobbyRange` (pwp-logic `training`: зоны `areas()`, дорожки, корпуса, площадки, трасса, точки
  переноса, подписи, чанки; поменял — подними `VERSION`, мир перестроится). Постройка, починка сломанного по кругу,
  место появления, огневые чанки (forced), киты и наземная техника всех фракций из core — `LobbyRangeService` (метка
  `data/pwp_lobby_range.txt`; взрывы в лобби блоки не ломают); мишени и трасса — тот же `RangeService` (ключ `LOBBY`).
  Машина танкодрома — метка `WarfareKeys.LOBBY_VEHICLE` без команды и типа: правила матча (посадка до старта, кит
  экипажа, закрепление) её не видят; одна на игрока, уходит, если уехала с танкодрома (`LobbyRange.inTankZone`), брошена,
  подбита или хозяин вышел; J — «Починить»/«Вернуть» (`VehicleActionService.trainingAction`). Карточка «Стрельбище»
  (`LobbyRangeScreen`, тип `lobbyRange`): зоны (перенос), «Снаряжение | Техника» (`UISegmented`), фракции флагами,
  роли и машины плитками (клик — взять) → `LobbyRangePackets`
  (кит роли + бесконечный ящик TaCZ `AllTypeCreative`; машина на свободную площадку). Мир лобби — плоский без построек
  (`generate-structures=false`), прорисовка ≥ `LobbyRange.VIEW_DISTANCE` (`tools/vps/configure.sh`).
- Мотор FCP — только `FcpEngine` (рефлексия, FCP необязателен); раздел «Двигатель» меню J — правило `EngineMenu` (pwp-logic), сервер `EngineStartService` (удержание пункта = `WarfareRadialScreen.Entry.hold`).
- Рация B/G — `RadioPtt` (клавиши опрашиваются раз в тик: автоповтор и кнопки мыши) шлёт канал и сам открывает микрофон
  SVC (`SvcRadioPttMixin`: SVC читает свою PTT сырым GLFW, `KeyMapping.setDown` на ней бесполезен); маршрут голоса и
  строки «кто говорит» — `WarfareVoicechatPlugin`.
  Прямая рация командира отряда (нампад 1–9 — командиру отряда с этим номером, 0 — командиру, как в Squad) —
  `DirectRadio` (pwp-logic) + `DirectVoicePacket` (только адресат; право и адресата сервер проверяет на каждом пакете голоса).
- Ряд магазинов под блоком оружия TaCZ — `MagazineRow` (pwp-logic) + `MagazineHud` (запас — россыпь TaCZ, делённая на
  ёмкость магазина; обновил TaCZ — сверь `IGun`/`IAmmoBox`/`AttachmentDataUtils`). Волны возрождения — `SpawnRules.waveTicks`
  (ралли — 60 с, ФОБ — 20 с); цена смерти в тикетах — `DeathTickets` (командир вдвое дороже).
- Выносливость одна — `Stamina` (pwp-logic): клиент `StaminaClient` (на нуле бег не включается — `SprintBlockMixin`, не гасить бег в конце тика: руки дёргаются), сервер `StaminaServer`. ParCool — только анимации и перелазы: его выносливость держит полной и полоску прячет `ParCoolStaminaOff`.
- Раскачка прицела (усталость, подавление, ранение) — одна кривая `AimSway` (pwp-logic), применяет `AimSwayClient`
  каждый кадр по настоящему взгляду (TaCZ стреляет по повороту на сервере). Не крутить камеру в `ComputeCameraAngles`
  и не вешать `CONFUSION`: картинка расходится с направлением пули.
  «Фокус» (задержка дыхания при прицеливании, клавиша `FOCUS_KEY`, как Shift в Squad) — `Focus` (pwp-logic) +
  `FocusClient`: режет раскачку от усталости и ранения (не подавление), приближение — множитель FOV кадра.
- «Наблюдать» — пинг любого бойца отряда в общий пинг отряда: `MapMarks.observeWait/observeReplaces`, `PacketPlacePing.observe`.
- Выход с сервера посреди боя — смерть (`LeaveRules`, `PlayerLifecycleEvents.onPlayerLoggedOut`); время маршрутов карты — `PathLife` (тики мира с обеих сторон).
- Краш-отчёты матча лобби копирует в `crash-reports/match_NN-<время>/` до удаления папки матча (`ServerManager.archiveCrashReports`).

## Mixins
- Конфиги в `<mod>.mixins.json` (с `refmap`), код в пакетах `mixin`; клиентский — `@OnlyIn(Dist.CLIENT)`, серверный — секция `server`.
- Модуль с миксинами — плагин `org.spongepowered.mixin` + `annotationProcessor mixin:0.8.5:processor` + guard на refmap в jar.
- Не `@Invoker` на генерик-методы, унаследованные подклассами; доступ к полям — `@Accessor`, не `@Shadow`; инжект в унаследованный метод — с owner-квалификацией.
- На чужие моды (SBW/pointblank/TaCZ) — `remap = false`, таргет через compileOnly прод-жарник. Лучше — единая точка на vanilla (`ServerLevel.addFreshEntity` + `instanceof`) вместо миксина в чужой класс.
- `sbwchunkload` (2.4.x) — без миксинов: снаряды и дроны ловятся `EntityJoinLevelEvent`/`EntityLeaveLevelEvent`; уровень тикета `min(3, simulationDistance)`; свой `TicketType<Integer>` с таймаутом; тикеты — только через `ChunkTicketManager.applyCorridor/releaseAll` (каждый трек держит свой набор чанков); проверка `isPositionEntityTicking`; TaCZ/PointBlank — рефлексией (опциональны); SBW — compileOnly из Pwpfiles.

## Античит (лаунчер + core)
- Java-агент никогда не кикает сам: репортит в core и кикает только по ответу `{action: kick}`. Seed-маркеры — телеметрия; кик — правила из БД с severity ≥ `anticheat.banSeverity` (по умолчанию 100 = только отчёты).
- Эвристика нестандартных имён классов — только вне доверенных корней (`-Dac.trusted`).

## НЕ ТРОГАТЬ
- `explosionoverhaul.mixins.json` в корне.
- Секреты: не коммитить, не логировать, не выводить (`core-service/config.json`, API-ключ в `build.bat`/`start.bat`, `bots/config.py`).
- Рабочий стол пользователя: `.bat`, `Desktop\PWP-Server` (живой сервер), прод, содержимое Pwpfiles — без явного запроса.

## Этот файл
- Нашёл важное, чего тут нет (новая точка входа, правило сборки, конвенция), — допиши коротко, в нужный раздел.
- Устаревшее — удаляй. История и подробности — в коммитах; `docs/ROADMAP.md` — только состояние, план, решения, задачи владельцу (не журнал).

## graphify

Граф кода проекта — `graphify-out/` (Graphify, строится локально без токенов; в git не идёт, исключения — `.graphifyignore`).

- Вопрос по коду — сначала граф, потом grep и чтение файлов; это же правило — в промпт каждого работника, который изучает код.
- Точечно (ответ `файл:строка`): `graphify def ИМЯ`, `graphify callers ИМЯ` / `callees ИМЯ` (`--depth 3` — вызывающие вызывающих;
  `callers` сам сверяется с rg — повторно не грепать), `graphify chain ОТ ДО`, `graphify importers ФАЙЛ`, `graphify tests ИМЯ`,
  `graphify outline ФАЙЛ`. Как фича размазана по файлам — `graphify query "<вопрос>"`; связь двух вещей — `graphify path "A" "B"`;
  одно понятие — `graphify explain "X"`; раздел документа — `graphify section "<заголовок>"`.
- Файлы читать только в местах, на которые указал граф. `graphify-out/GRAPH_REPORT.md` — лишь для обзора архитектуры.
- Поменял код — `graphify update .` (после коммита, смены ветки и слияния граф обновляют git-хуки). Графа нет — та же команда строит его за минуту.
- Не пользоваться графом — только если задача про сам граф или владелец сказал.
