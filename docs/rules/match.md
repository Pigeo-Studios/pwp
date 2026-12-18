# Правила PWP: Матч

Данные игрока и мира, киты и дивизии, отряды, смерть и подъём, командир, метки, захват, режимы, слои, очки.
Общие правила (сборка, конвенции кода, «не трогать», graphify) — в корневом `AGENTS.md`; этот файл — точки
входа области. Нашёл новую точку входа — допиши сюда коротко; устаревшее удаляй.

- Состояние PWP у игроков и сущностей — только `WarfareData.of(entity)` + ключи `WarfareKeys` (имя ключа = имя в NBT, не менять). Что переживает смерть — `PlayerCloneRules`; данные мёртвого до респавна держит `PlayerWarfareData` (capability Forge отключает через секунду после смерти).
- **`WarfareData` на клиент не синхронизируется** (ни игрока, ни машин): на клиенте — только `ClientData` и пакеты (`ClientData.mySquad`, `myCurrentKit`, `DOWNED_PLAYERS`; нок в общем коде — `Downed.is`). Нужны данные машины в GUI — тип `DataRequests` (как `vehicleActions`).
- Мир матча — реестры `WarfareWorldData` (`match`, `squadRegistry`, `structures`, `markers`, `vehicles`, `mapEdit`); новое поле — в свой реестр вместе с save/load.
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
- Мейн-зона (`MainZoneGuard`) стирает в мейне всё, кроме игроков, техники PWP (метка `VEHICLE_TEAM`; дроны мода
  `uncomplicatedfpv` без метки — устанавливаемый, Шахед — по команде хозяина онлайн, `MainZoneGuard.vehicleTeam` +
  `DroneCompat.ownerOf`), предметов и Display; служебная сущность
  PWP, которой там жить (снаряд удара, ящик сброса), — метка `WarfareKeys.MAIN_ZONE_EXEMPT` при создании.
  Зона — столб до неба: `MainProtectionZone.isInside` (снизу `minY`, `maxY` раскладки не ограничивает), выборка
  сущностей — `queryArea()`; своих проверок высоты зоны не заводить. На паузе охрана зоны не тикает. В мейне не
  работают огонь, гранаты и ближний бой (`MainZoneFireGuard.onMeleeInMain`), ралли там не ставится (`trySpawnRally`).
  Предстарт по размеру слоя, как в Squad: `waitingPhaseSeconds` / `waitingPhaseSecondsSmall` (Forge-TOML) →
  `SmallModeRules.waitingSeconds(mode, standard, small)` (малый — не дольше обычного).
- Пауза матча — `MatchPauseGuard` (всё замерло на сервере; тик матча пропускается, но видимость — MapSync и досылка
  сменившим команду — идёт: `GameLogicEvents.syncWhilePaused`; заголовок паузы снимает `ClientboundClearTitlesPacket`); огонь блокируется через `MainZoneFireGuard.isFireBlocked` (мейн-зона и пауза).
  Ставить/снимать паузу — только `MatchPauseGuard.setPaused` (админ, перемирие `TruceService`). **Новая абсолютная
  метка матча («до тика N») — сдвигать при паузе**: мир — в `WarfareWorldData.shiftDeadlines`, данные игрока — в
  `MatchPauseGuard.resumed` (правило сдвига — `PauseSpan`, pwp-logic); кулдауны в памяти — сразу по `matchTicks`.
  Выход из боя на паузе — всё равно смерть (`MatchPauseGuard.killThroughPause`, `DownedHandler.forceGiveUp(p, true)`);
  клиентские отсчёты (кровь в ноке, деплой) — по `ClientData.PAUSE_CLOCK`. Конец по тикетам — `TicketOutcome` (обе на нуле — меньший минус, точки, жребий).
- Смена роли живым — `RoleChangeService` (+ `RoleSource`); мешок патронов — `AmmoBagService` (100 очков, цена предмета —
  `AmmoBagCost`, выдача — `ResupplyHandler.refillFromBag`); полевой ремонт ключом SBW — до потолка категории `FieldRepair`
  (`SbwRepairToolCapMixin`, обновил SBW — проверь `RepairToolItem.onRayHitEntity`); станция техники — `VehicleStationBlockEntity` (ремонт за стройку, БК за патроны; одна на ФОБ, как в Squad — `PacketBuildRequest.stationAtFob`); брошенная техника — `VehicleAbandonService`.
- Артналёт: расписание (пристрелка → тишина → 3 залпа) и зона (круг/полоса/ползущий `CREEP` — залп бьёт свою треть полосы; контур для запрета по мейнам) —
  `ArtilleryPlan` (pwp-logic); зона в `ActiveStrike.zone()` (сохраняется и синхронизируется своей команде), выбор на
  карте — `SquadMapRenderer.artAim` → `CommanderAbilities.UseArtillery`.
- Подъём раненого: бинтом — любой боец своей команды (`BandageItem`, 8 с, цель запоминается в начале; решение
  владельца 01.12), аптечкой — только медик (канал `DownedHandler.onReviveInteract`); правила — `CombatRules`.
  Ход подъёма всем рядом — `ReviveFeedback.progress/stop` (новый способ подъёма обязан слать их) → `ClientRevive`:
  поза на колене (`RevivePose`, миксин `RevivePoseMixin`), полоса у поднимающего и на экране раненого. Тому, кто
  стоит над раненым, «позвать медика» не писать (решение владельца 01.12). Пока идёт подъём (любой способ — шаг
  `ReviveFeedback.progress`), кровь раненого стоит: `DownedHandler.noteReviveStep` → `beingRevived` сдвигает
  `DOWNED_TICK` на тик (окно — `CombatRules.bleedHeld`), таймер `DownedScreen` тоже стоит, пока `ClientRevive.of(я)`.
- Голосование за дивизию — `DivisionVote` (pwp-logic) + `DivisionVoteService` (в ожидании; пока идёт —
  `WarfareWorldData.activeDivision` даёт null и площадки команды ждут), экран `DivisionVoteScreen`.
- Киты и лимиты в бою — только `WarfareWorldData.effectiveKits` и `KitAccess.rule` (киты фракции + `kits`/`limits`
  дивизии); `blueKits`/`redKits` напрямую — только редактор. Свой кит дивизии: `kits = [{ base = "<файл кита>", … }]`.
- Киты, техника и дивизии фракций из core — `FactionDataLoader`; удачный ответ пишется в запас — общую `config/pwp-cache` лобби (путь матчу — переменная `MatchLaunch.FACTION_CACHE_ENV` от `ServerManager`; папка матча удаляется; техника без дивизий хороший запас не перетирает)
  (правило «свежий / запас / ждать» — `FactionDataCache`, pwp-logic): core лёг — матч берёт запас, повторы к core идут.
- Обучение первого матча — шаги `Tutorial` (pwp-logic); прогресс хранится по имени шага (`Step.fromSaved`) — новый шаг
  не включает обучение заново у прошедших.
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
- Способности командира — `CommanderAbilities` (+ `CommanderRules`, готовность — тип данных `commanderState`); артналёт и подтверждение запроса лидера — одна способность. Свои в зоне удара: прицел карты (`SquadMapScreen.withFriendlies`, по меткам своей команды `ClientData.mapPlayers`) — до подтверждения, сервер — плашка командиру после вызова (`ArtilleryPlan.Zone.contains` + `DANGER_MARGIN`, авиаудар — `CommanderRules.nearAny`). Удары — снаряды SBW по `StrikeArc` (`StrikeShells`), звук и дрон разведки — `AbilityEffects`; владелец снаряда — командир (`ActiveStrike.owner`), тимкилл ударом (`StrikeShells.isStrike`) — без лестницы; проверка без кулдауна — `/pwpwarfare strike <способность> <x> <z>`.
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
- «Чем убит» — правило `DeathInfo` (pwp-logic, видимость: врагу без ника), сервер `DeathInfoService.send` (нок и смерть
  без нока), клиент `ClientDeathInfo.line()` (нок, экран смерти, плашка над картой меню K; убит союзником — «Огонь
  союзника: ник» и кнопка «Пожаловаться» на плашке деплоя — существующая жалоба `ReportData.Send`, причина
  `teamkill`, одна на смерть). Своё убийство без стрелка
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
- Командная игра (ФОБ, ралли, спавн на твоём, разрушенное вражеское, защита, подвоз, помощь по технике): когда
  засчитывать — `TeamPlay` (pwp-logic), начисление — методы `MatchStatsTracker.record*` (атакующие построек —
  `recordStructureHit` из взрывов/пуль/лопаты/рук, гибель — `recordStructureKilled`); владелец ФОБа — `HubInfo.owner`,
  ралли — `Squad.rallyOwner`. В core счётчики уходят в запись матча (`MatchPlayer`, `match_players`) и в накопительную
  статистику (`PlayerStats`, `player_stats`): ключи — `MatchStatsTracker.addTeamPlay`, колонки — один список
  `MatchPlayerColumns` (вставка, миграции; новый счётчик — строка там + `schema.sql`). Начисления по матчу (задания,
  праздничная валюта) читают поля прямо из `MatchResult` в `MatchController`.
- Очки матча — только `ScoreRules` (pwp-logic) от счётчиков `PlayerMatchStats` (табло, итоги, `match_players.score`); XP за матч и за событие — `XpRules` (очки × 5 + минуты + исход; Coins — core). «+XP · причина» — `MatchStatsTracker.award` → `RewardPackets.XpGain` → `ClientXpToast` (UIToast `XP`), своих тостов не заводить. Анти-фарм: лечение — `HealCredit`, подвоз — `SupplyCredit` (ключ машины `VEHICLE_FOB_LOADED`), стройка — `BuildCredit` (новая постройка: `completed` при достройке, `dismantledByOwnTeam` при разборе своей). Роль в итогах — `RoleTime` (где дольше живым). Экран итогов: вклад и «лучшие по ролям» — тип `matchSummary` (`MatchSummary`, `MatchHighlights`), уровень и задания — `matchProgress`; блоки — `InfoBlock` в прокрутке (текст переносится, без «…»). Трекер включается на GO; бой из сохранённого мира подхватывает `MatchStatsEvents`; награды на экран победы уходят до сохранения в core (`persistResults`). Кэш профилей `PlayerData` сбрасывается при смене сервера (`PlayerDataReset`).
- Команда при входе — выбор игрока (экран команды, автоназначения нет); правило выбора/смены — `TeamBalance.check`
  (как в Squad: сменить — до и после старта боя, только в меньшую; в бою после смены — кулдаун 5 мин), сервер —
  `StagingService.selectTeam`.
- Новая карта — генератором `tools/mapgen` (Python, по seed: тема, рельеф, дома с интерьерами, мосты; README там):
  `py -3 tools/mapgen/gen.py <id>` пишет мир в `pwp-local\mapgen-out\<id>`, `maps/<id>/map_config.json`, PNG и lang.
  Точки — сеть слоёв (RAAS) + линии `LANES` (свободные паттерны AAS/«Вторжения»). Ориентация моделей Doomsday —
  перед на север при `facing=north` (у стены — `facing=OPP[стена]`, стул — `furnish.chair`); тест сверяет с jar.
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
  `ModeIcons` (PNG из `tools/generate_mode_icons.py`; новый режим — исходник в `tools/icon_src/modes`, тест `GameModesIconsTest`).
- Сторож матча — `MatchWatchdog`; AFK — `AfkTicker`/`AfkWatch` (в «Разминке» кика нет); тимкилл — `TeamkillLadder`; закрепление техники — `VehicleClaim` (лимит на отряд), резерв слота площадки — `PadReserve`.
- Замок отряда — `SquadLock` (pwp-logic): закрыть от 3 бойцов, отряд экипажа (лидер в роли «только лидер», не
  «Офицер») — исключение; меньше порога — открывается сам (`SquadActions.unlockIfTooSmall` при уходе и исключении).
  Боец без отряда в бою — плашка «вступите в отряд» с клавишей меню K (`SquadNudgeService`, сроки — `SquadNudge`:
  150 с, повтор 2 мин, без кика).
- «Стрельбище» (`training`): раскладка — `modes.training` карты, трасса и мишени — блок `range` (`RangeConfig`, без
  него — автокольцо и ряд мишеней), правила — `RangeCourse`/`RangeTargets`, сервер — `RangeService` (мишени с меткой
  `RANGE_TARGET`: без команды, не в `markedVehicles`, сесть нельзя), пакеты `RangePackets` → `ClientRange` (рекорд у
  клиента); весь пул на площадках — `DivisionPlan.everything`; пункты J «Починить»/«Вернуть» — `VehicleActions.training`.
- Рация B/G — `RadioPtt` (клавиши опрашиваются раз в тик: автоповтор и кнопки мыши) шлёт канал и сам открывает микрофон
  SVC (`SvcRadioPttMixin`: SVC читает свою PTT сырым GLFW, `KeyMapping.setDown` на ней бесполезен); маршрут голоса и
  строки «кто говорит» — `WarfareVoicechatPlugin`.
  Прямая рация командира отряда (нампад 1–9 — командиру отряда с этим номером, 0 — командиру, как в Squad) —
  `DirectRadio` (pwp-logic) + `DirectVoicePacket` (только адресат; право и адресата сервер проверяет на каждом пакете голоса).
- Магазины как в Squad: подсумок — `MagazinePouch` (pwp-logic; разбиение россыпи TaCZ на магазины, тег ствола
  `PwpMags` — `MagazineAmmo`); перезарядка вставляет самый полный, вынутый возвращается со своими патронами —
  `MagazineReload` через `TaczMagazineReloadMixin` (`ModernKineticGunScriptAPI.consumeAmmoFromPlayer`, только подача
  `MAGAZINE`). HUD TaCZ (`tacz:tac_gun_hud_overlay`, цифры и строка версии) погашен в `limit/client/ClientEvents`;
  вместо него `MagazineHud` (силуэт ствола, режим огня, ряд `MagazineRow`, без счёта патронов). Обновил TaCZ — сверь
  `consumeAmmoFromPlayer`/`getNeededAmmoAmount`, id оверлея, `IGun`/`IAmmoBox`/`AttachmentDataUtils`. Волны возрождения — `SpawnRules.waveTicks`
  (ралли — 60 с, ФОБ — 20 с); цена смерти в тикетах — `DeathTickets` (командир вдвое дороже).
- Выносливость одна — `Stamina` (pwp-logic): клиент `StaminaClient` (на нуле бег не включается — `SprintBlockMixin`, не гасить бег в конце тика: руки дёргаются), сервер `StaminaServer`. ParCool — только анимации и перелазы: его выносливость держит полной и полоску прячет `ParCoolStaminaOff`.
- Раскачка прицела (усталость, подавление, ранение) — одна кривая `AimSway` (pwp-logic), применяет `AimSwayClient`
  каждый кадр по настоящему взгляду (TaCZ стреляет по повороту на сервере). Не крутить камеру в `ComputeCameraAngles`
  и не вешать `CONFUSION`: картинка расходится с направлением пули.
  «Фокус» (задержка дыхания при прицеливании, клавиша `FOCUS_KEY` — левый Ctrl, бег: как Shift в Squad; TaCZ при
  прицеливании не бежит) — `Focus` (pwp-logic) +
  `FocusClient`: режет раскачку от усталости и ранения (не подавление), приближение — множитель FOV кадра.
- «Наблюдать» — пинг любого бойца отряда в общий пинг отряда: `MapMarks.observeWait/observeReplaces`, `PacketPlacePing.observe`.
- Выход с сервера посреди боя — смерть (`LeaveRules`, `PlayerLifecycleEvents.onPlayerLoggedOut`).
- Лечение — `com.pigeostudios.pwp.medicine`: бинт/аптечка `BandageItem`/`MedkitItem`; цель — только `Patient` (выбирается один раз в начале, хранится в теге предмета, враг не цель, взглядом не меняется), сквозь стены не лечат и не поднимают — `LineOfSight` (`warfare.util`), числа — `CombatRules`; кровотечение — `BleedingEffect`, конфиг `pwp_medicine-common.toml`. Новое лечение — через `Patient`, не прямым `heal`.
- Прыжок с бега — клиент держит кулдаун (`limit.client.ClientEvents`), сервер проверяет `SprintJumpGuard` (pwp-logic `movement`) в `limit.ServerEvents`: настенное `realMillis`, не тики; запас на лаг, одно нарушение прощается, наказание со второго подряд.
- Полный `SyncGameData` из событий матча — только `MatchSyncBatch.request` (измерение помечается, один пакет в конце тика из `GameLogicEvents.onServerTick`); `sendNow` — вход игрока и разовые случаи, не слать полный пакет из каждого события.
