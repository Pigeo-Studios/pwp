# Правила PWP: Лобби

Экран лобби, мир лобби и стрельбище, голосования, переброс в матч и обратно, запуск матчей.
Общие правила (сборка, конвенции кода, «не трогать», graphify) — в корневом `AGENTS.md`; этот файл — точки
входа области. Нашёл новую точку входа — допиши сюда коротко; устаревшее удаляй.

- Лобби запускает матчи и на Windows (`cmd start` + robocopy), и на Linux (`run.sh`, копия на Java, `fuser`) — `ServerManager`;
  `mods_backup_*` шаблона в матч не копируются. Снять матч — только `ServerManager.killTree` (всё дерево: `destroy()` гасит
  лишь обёртку `cmd`, java матча остаётся зомби); настройки лобби до готовности папки ждут в `pendingSettings`. Номер матча N (папка `match_NN`, порты `25565+N` и голос
  `24454+N`) — наименьший свободный (`MatchNumbers`, pwp-logic), свободен после `stopServer`, когда процессы матча умерли:
  номер не уникален за жизнь лобби — состояние по `serverId` сбрасывать, имена архивов делать неповторимыми; RCON матчам
  выключен (в `server.properties` матча). Команда запуска — `MatchLaunch` (Windows — `.\run.bat`, не голое имя:
  при `NoDefaultCurrentDirectoryInExePath` cmd его не найдёт). VPS — `tools\vps\upload.ps1 -Target pwp@<IP> -Build`.
- Лобби (`PWPLobbyScreen`) — как «Меню PWP» (решение владельца 09.12): колонка разделов `HubRailItem`, «Главная» —
  плитки `HubTile`/`HubBento` (`HomeTabRenderer`): «Сейчас» (этап, шаги, карта фоном, кнопка действия в углу) и
  карточки «Меню PWP» по id (`lobby_range`, `quests`, `party` — их обложки и живые строки, `PwpHub.tile`); новая плитка
  лобби — карточка «Меню PWP» + id в `HomeTabRenderer.layout`. «Ждём N игроков» — `LobbyHome.goal`, пороги — тип
  `DataRequests` `lobbySeeding`. Живой заголовок плитки — `PwpHub.Tile.title`. Голосование — «лист» сверху
  (`VoteTabRenderer.renderSheet`: карта › режим › стороны, выбранное — из `result*` пакета, сброс в `LobbyMod.newCycle`). Один выбор из нескольких (2–5) —
  `UISegmented`, не пара кнопок ACCENT/DARK.
- «Тихое стрельбище» — `LobbyQuiet` (pwp-logic): на пехоте/танкодроме и на дуэльной арене (`LobbyRange.quiet`) меню лобби само не всплывает, чат цикла не
  сыплется, в матч без голоса за цикл не перебрасывает; где игрок — сервер `LobbyPresence`, клиент
  `LobbyHud.setRangeCheck`. Попадания на стрельбище — одна плашка на очередь (`HitStreak`).
- «До боя не хватает N» — одно правило `SeedingGoal` (pwp-logic `src/progress`: лобби `LobbyHome.goal`, core
  `GET /api/v1/public/seeding`, бот); пороги лобби уходят в core в heartbeat (`Heartbeat.seeding`). Призыв бота —
  `bots/seeding_call.py` (каналы `DISCORD_CALL_CHANNEL_ID`/`TG_CALL_CHAT_ID`, пусто — выключено).
- Возврат в лобби после матча — только `MatchShutdown.schedule` (`MatchStatsTracker.scheduleServerShutdown` зовёт его).
  Шаги и сроки — `LobbyReturn` (pwp-logic `src/warfare`): проверка, что лобби отвечает, повтор переброса, при
  недоступном лобби — ожидание с отсчётом и кик с причиной по пределу 120 с.
  Сроки (экран итогов, halt, сколько лобби ждёт после `stop.signal`) — только `MatchStopTiming` (pwp-logic): лобби ждёт
  дольше, чем матч показывает итоги. Имя матча в heartbeat — `MatchServerName` (имя папки `match_NN`). Папку снятого
  матча лобби удаляет в фоне, в очереди подготовки (`ServerManager.stopServer`) — на главном потоке это ~6 с зависания.
- Подключение игрока к матчу из лобби — только `MatchAllocator.connectOrQueue` (очередь + резервные слоты); ступени очереди — `JoinQueue.rank` (персонал → «Поддержка PWP» → остальные; резерв — только персоналу).
- Подсчёт голосований лобби — только `VoteTally` (pwp-logic: ничья — жребий среди лидеров, без голосов — первый
  вариант, «лидирует» — только единственный лидер); стороны — `SideVote` (две колонки, считаются отдельно, < 6 фракций —
  пополам, по одной в колонке — фаза пропускается). Вышел из лобби — голос снят (`removeVote` в `LobbyMod.onPlayerLeave`).
  Голос возвращает `VoteResult` (принят, сменён, повтор, нет варианта, закрыто); ответ — плашкой `PlayerFeedback`
  (`LobbyMod.voteReply`), не строкой чата; подсказки в чате — клавиша меню `LobbyMod.lobbyKey()` (`Component.keybind`),
  не команды. Картинка карты — `PWPLobbyScreen.getTexture`: `worldPath` — путь на диске сервера, у игрока — картинка
  мода `pwpwarfare:textures/gui/maps/<папка карты>.png`.
- Эффекты «Поддержки PWP» в лобби — `SupportFxService` (список ступеней пакетом `SupportFxPacket`, полёт «Ветерану»+; на матче молчит), клиент `cosmetics/client/support` (`SupportFxClient`, `SupportWingsLayer`, `WingMesh`), правила `SupportPerks`, настройка `CoreUiSettings.SUPPORT_FX`. Пейнтбол и хлопушка — `PaintballService`/`PaintballPackets` (стреляют предметом лобби), клиент `PaintballClient`/`PaintBodyLayer`; высадка с Ми-8 — `SupportDropService`; ступень эффектов — `Supporters.perkTier` (учитывает «Всем всё»: `freeTier` из core). Устройство — `docs/SUPPORT.md`.
- Игрушки лобби вместо клавиш — предметы в хотбаре: правила `LobbyGadget` (pwp-logic `api/lobby`: кому положено, куда класть), сервер и ПКМ `lobby/gadget/LobbyGadgets` (выдача раз в секунду, ваниль предметов выключена, не выбросить; на клиенте те же обработчики ПКМ гасят предсказание ванили); в дуэли не трогаются — `pauseWhen(DuelService::inDuel)` из `WarfareMod`. Новая игрушка — значение в `LobbyGadget` + ветка в `LobbyGadgets.onRightClickItem` + строки `item.pwp_core.gadget.<id>` (`.lore`, `.lore2`).
- «Сесть» (всем, только лобби) — правила `LobbySit` (pwp-logic `api/lobby`), сервер `lobby/sit/SitService` (предмет «Сесть»: ПКМ — на месте или по ступеньке/нижней плите; то же пустой рукой по ступеньке/плите); сиденье — невидимая стойка-маркер с меткой `pwp_seat`, снимается, как только пуста, в мир не сохраняется.
- Голосования лобби — `VotePhases` (карта 60 / режим 30 / стороны 30 с; один вариант — фаза пропускается); режимы
  голосования — `GameModes.votable` («Стычки» и «Разминки» там нет) + сидинг `Seeding.modes` (1–5 игроков —
  «Разминка», если карта объявила `modes.warmup`; с 6 она идёт ещё 5 мин боя и кончается — `WarmupCountdown`,
  `MatchWatchdogTicker`). Разминка и стрельбище не идут в статистику (`StatModes`: мод не шлёт `saveStats`, core
  отсеивает их из сайта и истории), XP/Coins/задания — идут; новый запрос по `match_history` для статистики — с
  `PublicStatsRepository.countedMode`. «Плацдарм» — при
  онлайне ≤ 20 (`Seeding.withinPlayerCap`); подсказка «Главной» — `LobbyHome.goal(…, warmup, micro)` по режимам,
  объявленным картами (тип `lobbySeeding`), чтобы не обещать режим, которого сидинг не выберет.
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
- Дуэли 1 на 1, как на UKN (просьба владельца 13.12; исследование — `docs/LOBBY_DUELS.md`): карточка «Дуэли» в «Меню
  PWP» (Esc в лобби, `DuelScreen`, тип `lobbyDuels`) → `DuelPackets` (сеть warfare 35). Игрок создаёт комнату и сам её
  настраивает (настройки у хозяина, не у админа): имя, арена — пять дизайнов или «Случайная» по зерну (`DuelDesign`),
  кит хозяина и кит соперника (одинаковые или разные), до 1/2/3 побед, раунд 1/2/3 мин, «Открытая / По приглашению»;
  зовёт игроков или ждёт; «Быстрый вход» — в первую открытую. Правила — pwp-logic `duel` (`DuelHall`: комнаты,
  приглашения 30 с, кулдауны, «принимать приглашения», уход с сервера = поражение + 60 с; `DuelMatch`: отсчёт 3 с,
  раунды, очко по «смерти» или по здоровью в конце времени, ничьи, сдача; числа — `DuelRules`). Сервер — `DuelService`:
  у комнаты свой слот-арена далеко на востоке (`LobbyRange.DUEL_*`, 16 слотов сеткой от x = 700; в `areas()` не
  входят), строится процедурно при создании и перед каждым боем (`LobbyRangeService.buildArena`). Урон — только между
  двумя в бою (`onAttack`, `DownedHandler` пропускает `DuelService.duelHit`), смерть не настоящая; счёт — полоса босса,
  раунды — титры; после итога — в хаб, кит забран, инвентарь лобби возвращён (и при выходе — до сохранения игрока).
  Приглашение позванному — тост и карточка запроса (`ClientDuel`, `DuelHud`, общие PageUp/PageDown — `RequestQueue.DUEL`).
  В дуэли «Стрельбище» (кит, перенос, машина) закрыто (`DuelService.denyInDuel`). Ничего не пишет в статистику и core.
- Краш-отчёты матча лобби копирует в `crash-reports/match_NN-<время>/` до удаления папки матча (`ServerManager.archiveCrashReports`).
