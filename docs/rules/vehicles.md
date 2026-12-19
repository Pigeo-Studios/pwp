# Правила PWP: Техника

Логистика, БК, площадки, остовы, совместимость SBW/FCP, дроны, гайд по технике.
Общие правила (сборка, конвенции кода, «не трогать», graphify) — в корневом `AGENTS.md`; этот файл — точки
входа области. Нашёл новую точку входа — допиши сюда коротко; устаревшее удаляй.

- Логистика — `LogisticsService` + `TruckSupply`: бак грузовика (`VEHICLE_BUILD` + `VEHICLE_MATS` ≤ `VEHICLE_MAX_MATS`), выгрузка/загрузка — пункты меню техники J; радио ставят у своего грузовика, не в мейне и не ближе 30 блоков к своему и только с бойцами отряда рядом (`FobPlacement`, `matesNeeded`); выгружают и у недостроенного ФОБа, забирают — только с достроенного (`VehicleActions.logistics(…, fobBuilt, …)`). «Выгрузить всё» — сначала стройка, при полном пуле ФОБа — патроны (`TruckSupply.unloadAllBuild`). Ящик (`SupplyCrateEntity`) — только сброс командира.
- БК техники — слоты пула `vehicles.toml` (правило и таблица — `docs/VEHICLE_AMMO.md`). Патроны по типу (`@RifleAmmo`,
  `@HeavyAmmo` …) — одна `superbwarfare:ammo_box` на тип с запасом в NBT (`tag = { HeavyAmmo = N }`), не стопки
  `rifle_ammo`/`heavy_ammo` (1 патрон = 1 предмет, 64 в слоте — машине не хватало лент); снаряды и ракеты — стопками.
  Пополнение станцией — `VehicleRearm` (pwp-logic: шаг, ключи NBT коробки).
- Техника на карте — площадки слотов (`VehiclePad` в `VehicleRegistry.pads`, тик `VehiclePadService`, таймер `PadTimer`, размер и значок — `VehicleCategory`); выставление машины — только `VehicleSpawning.spawn` (его же зовёт старый блок-спавнер). Таймеры техники клиентам — `PacketHandler.syncSpawners` (только своей команде). Имя машины игроку — только
  `VehicleNames` (перевод сущности мода по `vehicleId` → `display` пула); ключ пула (`vehicleName`) не показывать.
- Площадки `GROUND`/`AIR` в `map_config` — универсальные: машины ставит дивизия (`DivisionPlan.fillGeneric`, остаток после
  слотов своих ролей по кругу). Скин машины — поле `skin` пула (SkinId SBW/FCP) → `VehicleSpawning.applySkin`.
- Уничтоженная машина SBW остаётся остовом (`isAlive`, флаг `isWreck`): проверка — `VehicleLossEvents.isWreck`, не
  `isAlive`; метку снимает `settleWrecks` (каждый тик), остов не чинят и не пополняют; груз и лут обломков стирает
  `SbwVehicleWreckMixin` (обновил SBW — проверь, что подбитая машина ничего не роняет). Остов площадку не занимает
  (`VehiclePadService.blocksPad`; перед выставлением его убирает `clearWrecks`) и сам убирается через минуту
  (`VehicleLossEvents.WRECK_REMOVE_TICKS`, `removeQuietly`). Станция чинит/пополняет машину раз за шаг, не по членам экипажа
  и не по числу станций рядом (`VehicleStationBlockEntity.SERVED_AT`). Полевой ремонт ключом SBW — `FieldRepairService`
  (потолок `FieldRepair`, остов не чинится).
- Площадка ждёт, а на ней стоят свои (или их машина) — им плашка «площадка занята» (`VehiclePadService.tellBlockers`);
  выставление, не вошедшее в мир (`addFreshEntity` = false), откатывает запись машины.
- Закрепление: номера отрядов переиспользуются (`SquadActions` — наименьший свободный), поэтому закрепление за
  распавшимся отрядом снимается с замком сразу при распаде (`VehicleActionService.releaseOrphanClaims` из
  `SquadActions.leaveCurrentSquad`/`disband`; страховка — `releaseOrphanClaim` в тике записей техники `GameLogicEvents`).
  Лимит `VehicleClaim.MAX_PER_SQUAD` — закрепления плюс резервы площадок: один счёт `VehicleActionService.claimsOf`
  (пункт CLAIM, посадка водителем, резерв, выезд зарезервированной машины `applyReserve`).
- Брошенная техника — `VehicleAbandonService` (правило `VehicleAbandon`): без экипажа и игроков рядом, вне мейна и не у
  своей площадки (`PAD_RADIUS`, и для выгруженного чанка) — в пул через `vehicleAbandonMinutes`; сообщения — `PacketHandler.tellTeam`.
- Убрать машину без последствий боя (админ, возврат брошенной) — `VehicleActionService.removeQuietly`: голый `discard()` = `DISCARDED`, снимает тикеты и высыпает груз.
- Совместимость со SBW 0.8.9.2: vvp — `VvpCompat`, DragonRise — `DamageModifierCompatMixin`; обновляешь SBW, vvp или DragonRise — проверь урон по их машинам.
- Дроны uncomplicated-fpv — свой модуль `pwp-fpv` (оригинальный jar не ставить: тот же modid, деплой-скрипты его
  убирают). Правила матча — API мода `DroneLinkPolicy` (в PWP — `DroneLinkRules`: деплой, мейн-зона), не миксины на
  мод. Дальность/сигнал — `uncomplicatedfpv-server.toml` (`link_range_blocks` — где связь рвётся в поле), вертикаль —
  `VerticalFlight`, батарея OSD — `BatteryModel` (тесты `gradlew :pwp-fpv:test`); монитор SBW и HUD — `MonitorViewHandler`.
  Обрыв картинки (гибель дрона/потеря связи: застывший кадр, снег) — `FeedLossEffect` (OSD зовёт `capture` каждый кадр).
  Установка дрона — `DroneDeploymentEvents` (точка — у клика, на первой опоре; по готовности монитор привязывается сам —
  `DroneCompat.autoLinkMonitor`); Shift+ПКМ по упавшему дрону противника без связи — трофей (`tryCaptureEnemyDrone`),
  свой/союзный по-прежнему не разбирается. OSD FPV — `FpvTelemetryHudRenderer` + `OsdFormat` (Betaflight, латиница).
  SBW в модуле — через `fg.deobf` из `Pwpfiles/mods` (по SRG-jar не компилируется `super` у переопределений SBW).
- Камера дрона дальше своих чанков — аддон `sbw_mavic_extender` (переносит центр прогруза клиента на дрон); чанки
  оператора на выходе бережёт `MavicChunkReturnMixin` + `DroneViewChunks` — обновляешь аддон, проверь его методы
  `setCenter`/`forget`/`resendSquare`.
- Гайд по технике: строки карточки и справочника — только `VehicleGuide` (pwp-logic: вид машины по категории, кто
  нужен, место, ремонт; ключи `gui.pwpwarfare.vguide.*`), HUD — `VehicleGuideHud` (левая колонка, счётчик посадок
  `config/pwp_vehicle_guide.json`), справочник — карточка «Техника» (`VehicleGuideScreen`, тип `vehicleGuide`, только своя фракция).
- Мотор FCP — только `FcpEngine` (рефлексия, FCP необязателен); раздел «Двигатель» меню J — правило `EngineMenu` (pwp-logic), сервер `EngineStartService` (удержание пункта = `WarfareRadialScreen.Entry.hold`).
- Установка дрона: кулдаун у FPV и Mavic свой (`WarfareKeys.DRONE_DEPLOY_CD` / `DRONE_DEPLOY_CD_MAVIC`), отсчёт от старта установки; на лимите свой старый дрон, что лежит на земле без управления, списывается ради нового (мониторы отвязываются) — общий кулдаун и «забытый дрон блокирует установку» не возвращать (`DroneDeploymentEvents`).
- Потеря связи и конец полёта — застывший кадр: экран `FeedLostScreen` (FPV — снег, Mavic — окно DJI «Связь потеряна»; «Выйти», Esc, пробел, Enter, сам через 20 с), кадр снимает `FeedLossEffect`. HUD: Mavic — `MavicHudOverlay` + `MavicTelemetryHudRenderer` (как DJI Fly), FPV — `DroneHudOverlay`.
- Сигнал и РЭБ в `pwp-fpv` — `SignalPropagationEngine` + `DroneSignalRules` (ослабление блоками), станции РЭБ — `BaseRebEntity`/`RebEntity`/`RebMiniEntity` через `RebRegistry`; Шахед — `Shahed136Entity` (запуск `LaunchShahedPacket`, цель и оператор врагу не уходят). Ход форка и что сверять — `pwp-fpv/MODLOG.md`.
- Ретранслятор связи (`DroneRelayEntity`, модель — `tools/generate_drone_relay_model.py`, руками geo/текстуры не править):
  оператор своей команды в `relay_operator_radius` (15) от мачты получает второй путь связи — с верхушки антенны, дальность
  ×`relay_range_fraction` (1,5), РЭБ у мачты (`relay_shield_radius`) гасится; берётся лучший путь (`DroneRelayLink`,
  правило — `RelayRules`, тесты). Отошёл от мачты — связь как обычно. OSD: «RLY» (`AddonDroneEntity.isViaRelay`).
