# PWP — правила для агентов и людей

PWP — «Squad в Minecraft» (Forge 1.20.1: сборка против 47.3.0, серверы и игроки — 47.4.20; Java 17, official mappings, UTF-8). Командная тактика: тикеты, точки
захвата, отряды, ФОБы/ралли, медицина, техника по дивизиям фракций, прогрессия и косметика. Режимы — реестр
`com.pwp.api.match.GameModes` (AAS, RAAS, Invasion, «Стычка», «Стрельбище», «Плацдарм» — id `micro` — до 20 игроков, «Разминка»).

| Что | Где |
|---|---|
| Владельцу: папки, запуск, деплой, «что осталось сделать мне» | `docs/OWNER.md` |
| Персоналу: роли, F6, веб-модерация, типовые случаи, все карточки «Меню PWP» | `docs/STAFF.md` |
| Живой план: сейчас, дальше, ждёт владельца | `docs/ROADMAP.md` |
| Поддержка PWP: ступени, сбор на сервер, эффекты лобби | `docs/SUPPORT.md` |
| Что проверить в игре | `docs/TEST_CHECKLIST.md` |
| Запуск беты (владельцу) | `docs/LAUNCH_PLAN.md` |
| Подготовка к закрытой бете по шагам: что решить, что положить на сервер | `docs/BETA_PREP.md` |
| Сообщество к открытию: Discord, Telegram, ролики, набор игроков | `docs/COMMUNITY_LAUNCH.md` |
| Сервер одной командой, карта за 10 минут, правила `community` | `README.md` |
| Развёртка на Linux-VPS с нуля (`setup.sh` → `upload.ps1` → `configure.sh` → `init-db.sh`, службы, консоль `/run/pwp/lobby.in`, копии БД) | `docs/VPS_DEPLOY.md`, `tools/vps/` |
| Какой сервер брать, что мешает переезду (зашитый адрес, порты, RCON) | `docs/HOSTING_PLAN.md` |
| Безопасность: модель угроз, найденные дыры, что сделать руками (Radmin, роутер, брандмауэр, DDoS) | `docs/SECURITY_REVIEW.md` |

История решений и инцидентов — в git (`git log`, старые версии этого файла). Здесь только то, что нужно соблюдать.

Ветка работы — `main`; крупная работа — своя ветка от неё, слитая удаляется (конец — тег `archive/<ветка>`).
В `main` обычно лежат чужие незакоммиченные правки других сессий: коммить только свои пути, а свои строки в чужом
грязном файле — `py -3 tools/git_own.py snap <файл>` до правки и `stage <файл>` перед коммитом; lang-ключи во все
три языка рядом с родственными — `py -3 tools/lang_add.py spec.json`. Работники для
делегирования — субагенты `pwp-worker` (sonnet, рутина) и `pwp-coder` (opus, код с решениями) из `.claude/agents`:
правила репо в них уже есть, в задании — только цель, файлы и проверка.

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
- `pwp-logic` — чистая логика без Minecraft (JUnit 5, `gradlew :pwp-logic:test` ~3 с). Не jar: `src/api`+`src/coreclient`+`src/progress` компилируются в pwp-core (`src/progress` — ещё и в core-service, одна формула), `src/warfare` — в pwp-game. Импорты `net.minecraft`/`net.minecraftforge`/`io.netty` там запрещены; Gson — compileOnly. **Новая логика с правилами — сюда, с тестами.**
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
- Контент без игры — `py -3 tools/pwp_doctor.py` (киты, оружие по ганпакам, пулы, дивизии, карты, lang); `--displays` — display стволов для скинов; `tools/check_leaks.py` (входит в doctor) ловит секреты в git и логах, незакрытые `Files.list/walk`, новые широковещательные пакеты (белый список — `tools/netleak_allow.txt`, `--update-allow`) и static-коллекции игроков без очистки;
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

### Конфиг и адреса
- Конфиг сервера — `config/pwp-server.json` (`ServerSettings` + `CommunitySettings`, доступ `ServerRole.settings()`): роль, лобби, шаблон матчей, папка карт, правила публичного сервера (`community`). Баланс боя — Forge-TOML (`pwpwarfare-common.toml`).
- Адрес сервера не зашивать — только из настроек: моды — `publicHost`/`lanHost` в `pwp-server.json` (**и лобби, и шаблона
  матча**: в лобби возвращает матч), правило переброса и значение по умолчанию — `ServerHosts` (pwp-logic `src/progress`,
  общее с core; выбор адреса игрока — только `TransferHosts.resolveTransferHost`); core — `config.json →
  server.publicHost` (скины authlib); боты — `GAME_ADDRESS` в `bots/config.py` или `PWP_GAME_ADDRESS`
  (`bots/game_address.py`). Клиенту адрес «Играть» даёт лаунчер (`-Dpwp.serverHost`), адреса перебросов — сервер.

## Трогаешь область — прочитай файл

Точки входа и правила по областям — в `docs/rules/`. Перед правкой кода области прочитай её файл целиком (он
короткий); то же правило — в задание каждому работнику. Нашёл новую точку входа — допиши в файл области.

| Область | Файл | Что там |
|---|---|---|
| Сеть и видимость | `docs/rules/network.md` | пакеты сети v2, `PROTOCOL_VERSION`, `DataRequests`, что и кому шлёт сервер (античит карты), синхронизация карты, таймауты входа |
| Интерфейс | `docs/rules/ui.md` | UI-кит, «Меню PWP», HUD и зоны, цвета `TeamPalette`, иконки, клавиши, текст игроку, звуки, `ScreenScale`, тосты |
| Матч | `docs/rules/match.md` | `WarfareData`/`WarfareWorldData`, киты и дивизии, отряды и звенья, смерть, нок и подъём, командир и поддержка, метки, захват, режимы и слои, очки, пауза, мейн-зона, рация, выносливость |
| Постройки | `docs/rules/buildings.md` | ФОБ, рация и спавн-бункер, стадии стройки, снос взрывами, огонь по постройкам, установки FCP, мины |
| Техника | `docs/rules/vehicles.md` | логистика, БК, площадки, остовы, совместимость SBW/FCP, дроны, гайд по технике, мотор |
| Косметика | `docs/rules/cosmetics.md` | скины и отделки стволов, косметика и заработанное, кейсы и ножи, праздники, ранги ролей, визуалы основателя |
| Сообщество | `docs/rules/community.md` | чат, пати, кланы (вид, роли), турниры, друзья, «Сообщество», «Баг или идея» |
| Core и сайт | `docs/rules/core-site.md` | HTTP к core, правила core, сайт и веб-модерация, SSE, новости, праздники лаунчера, статистика, прогресс и воронка, античит |
| Боты | `docs/rules/bots.md` | Telegram-бот регистрации, тексты команд, раскладка Discord |
| Лобби | `docs/rules/lobby.md` | экран лобби, мир лобби и стрельбище, голосования, переброс в матч и обратно, запуск матчей `ServerManager`, сидинг |
| Персонал | `docs/rules/staff.md` | роли и права, `StaffActions`, `AdminAction` и аудит, обращения, наблюдение, болванчики, «Режиссёр» |

## Mixins
- Конфиги в `<mod>.mixins.json` (с `refmap`), код в пакетах `mixin`; клиентский — `@OnlyIn(Dist.CLIENT)`, серверный — секция `server`.
- Модуль с миксинами — плагин `org.spongepowered.mixin` + `annotationProcessor mixin:0.8.5:processor` + guard на refmap в jar.
- Не `@Invoker` на генерик-методы, унаследованные подклассами; доступ к полям — `@Accessor`, не `@Shadow`; инжект в унаследованный метод — с owner-квалификацией.
- На чужие моды (SBW/pointblank/TaCZ) — `remap = false`, таргет через compileOnly прод-жарник. Лучше — единая точка на vanilla (`ServerLevel.addFreshEntity` + `instanceof`) вместо миксина в чужой класс.
- `sbwchunkload` (2.4.x) — без миксинов: снаряды и дроны ловятся `EntityJoinLevelEvent`/`EntityLeaveLevelEvent`; уровень тикета `min(3, simulationDistance)`; свой `TicketType<Integer>` с таймаутом; тикеты — только через `ChunkTicketManager.applyCorridor/releaseAll` (каждый трек держит свой набор чанков); проверка `isPositionEntityTicking`; TaCZ/PointBlank — рефлексией (опциональны); SBW — compileOnly из Pwpfiles.

## НЕ ТРОГАТЬ
- `explosionoverhaul.mixins.json` в корне.
- Секреты: не коммитить, не логировать, не выводить (`core-service/config.json`, API-ключ в `build.bat`/`start.bat`, `bots/config.py`).
- Рабочий стол пользователя: `.bat`, `Desktop\PWP-Server` (живой сервер), прод, содержимое Pwpfiles — без явного запроса.

## Этот файл
- Нашёл важное, чего тут нет, — допиши коротко: общее (сборка, конвенция) — сюда, точку входа области — в её файл `docs/rules/`.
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
