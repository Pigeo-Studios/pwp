# Правила PWP: Сеть и видимость

Пакеты, каналы, что и кому сервер шлёт (античит карты), синхронизация карты, таймауты входа.
Общие правила (сборка, конвенции кода, «не трогать», graphify) — в корневом `AGENTS.md`; этот файл — точки
входа области. Нашёл новую точку входа — допиши сюда коротко; устаревшее удаляй.

- Новый пакет — сеть v2: record `Net.C2S` (с `validate()`) / `Net.S2C`, регистрация через `Net.Registrar` **в конец** канала. Один пакет = одно действие. Большие строки S→C — `Payloads.writeLarge`.
- Старый `registerMessage` (pwp-game, pwp-core, косметика, лимиты, pwp-fpv) — только с направлением
  `Optional.of(NetworkDirection.PLAY_TO_SERVER|PLAY_TO_CLIENT)`: Forge проверяет его до `decode`, без него клиент шлёт
  серверу S→C-пакет и сервер его разбирает (массив длиной из пакета, клиентские кэши на сервере). Без направления —
  только пакеты, что ходят в обе стороны (`PacketRemoveMarker`, `PacketRemovePath`). C→S-обработчик не верит ни одному
  числу/id клиента: право, владение, дистанция, `Float.isFinite`, пределы — на сервере (пример — `LaunchShahedPacket`).
- Бюджет пакетов игрока — `PacketFloodGuard` (правило `PacketBudget`, pwp-logic): v2 считает `Net.handleC2S`, старый
  C→S `registerMessage` — только с обработчиком `PacketFloodGuard.guard(...)`. Пакет, что рассылает состояние многим
  (отряды, голосования, метки) или пишет в core, — в `markCostly` при регистрации канала (4 в секунду).
- Сервер без проверки аккаунтов (`online-mode=false`, стенд) пускает только с 127.0.0.1 — `OfflineLoginGuard`
  (правило `OfflineLogin`, pwp-logic). Игра с другими людьми — `online-mode=true` + authlib-injector.
- Каналы `pwpwarfare:main` и `pwp_core_client:network`: удаление/перестановка/новый пакет, без которого старый клиент сломается, — поднять `PROTOCOL_VERSION`.
- Данные для GUI — тип в `DataRequests.register`, не новый пакет.
- C→S пакет, после которого сервер рассылает всем (синхронизация, отряды, голос), — антиспам `PacketThrottle`
  (pwp-game `server`, пачка + пополнение — `BurstLimiter`, pwp-logic): отказ `pwpwarfare.msg.too_fast`, ботов не режет.
  Пакет-выбор (кит, раскладка) не отбрасывать — потеряется последний выбор: сохранять всегда, ограничивать только
  рассылку с отложенной последней (`KitSelectTail`), `PacketThrottle` — лишь от флуда.
  Серверный луч на дальность (пинг) — не грузить чанки: `RayChunks.loadedFraction` + `level.hasChunk`.
- Все `Packet*` warfare обязаны быть в `PacketHandler.register()` (иначе краш при первой отправке).
- Состояние матча (SyncGameData, отряды, нок, игроки на карте) — только через `PacketHandler.sendSync/sendToAllClients/syncSquadsAll/syncSquadsTo/syncDowned`, `MapSyncService` и `PacketHandler.viewerKey` → `TeamVisibility`. Прямой `send(ALL, …)` таких пакетов — мап-хак.
- «Видит всё» — только модератор-наблюдатель (`viewerKey(team, spectator||creative, MODERATOR+)`). Не проверять `isSpectator()||isCreative()` напрямую.
- Ники над головой: `HIDE_FOR_OTHER_TEAMS` (врагу никогда), `hideNametags` → `NEVER`.
- Тег блока клиенту (`getUpdateTag`) уходит всем, кто прогрузил чанк, и врагу — мимо `TeamVisibility`: только то, что
  видно глазом (команда, стадия, прочность, горение). Запасы ФОБа — `HubInfo` в SyncGameData, кулдауны установок и хозяин
  мешка, таймер и груз спавнера техники — полным тегом своему (`HubBlockEntity.sendTeamData`,
  `AmmoBagBlockEntity.sendOwnerTo`, `VehicleSpawnerBlockEntity.sendTeamData` + `VisibilityEvents.onChunkWatch`); `load` берёт такие
  ключи только если они пришли. Скин врага (кит) — по трекингу (`broadcastPlayerSkin` + `VisibilityEvents`), карта китов,
  ралли, убыль, командир и голосование за него в SyncGameData — только своей команде (`TeamVisibility.teamValue`).
  Ванильные сообщения о смерти на матче выключены всегда (`MatchConfigLoader`).
- Метаданные сущности (`SynchedEntityData`) ванильный трекинг шлёт всем, кто её видит, — тоже мимо `TeamVisibility`:
  только видимое глазом. Новое поле или `getUpdateTag` — в `tools/netleak_allow.txt` с причиной (проверка `synced` в
  `check_leaks.py`). Позиция оператора дрона и цель/рация Шахеда (pwp-fpv) — только на сервере. HP чужого игрока врагу
  уходит полным (`EnemyHealthMask` через `EnemyHealthMaskMixin` на `ServerGamePacketListenerImpl.send`, правило
  `TeamVisibility.health`); такая же маска по зрителю — способ спрятать другое поле, которое нужно своим.
- Враг, раскрытый способностью (UAV и т.п.), уходит только обезличенным: `MapPlayerInfo.anonymous` (позиция + команда).
- Метки карты (игроки и техника) — `MapSyncService`: раз в 4 тика на ключ видимости ростер со снимком (только при
  изменениях, новому зрителю, при смене ключа) или разность сдвинувшихся (`MapPositionBook`, числа — `MapSync`,
  pwp-logic); клиент — `MapTracks` раз в кадр пишет плавную точку (`MapTrack`; в прорисовке — по сущности) в
  `MapPlayerInfo.x/z/rot` и `ClientData.clientVehicles`. Координаты техники через `SyncGameData` не гонять; замер —
  сервер с `-Dpwp.mapsync.debug=true` (байты в минуту в логе).
- Таймауты входа (Forge-рукопожатие дольше 30 с): клиент — `ConnectionTimeoutMixin`, сервер — `ServerLoginTimeoutMixin` и `-Dforge.readTimeout` (матчам ставит `ServerManager`).
  «Превышено время ожидания» при переходе лобби ↔ матч было не медленным входом, а гонкой Forge: сокет переставал
  читаться. Чинит `ConnectionReadResumeMixin` (явный `read()` после `Connection.setProtocol`) — не убирать, таймауты её
  не лечат; обновил Forge — проверь `setProtocol` и `sendPacket`.
- Полный `SyncGameData` из событий матча склеивается — `MatchSyncBatch.request` (один пакет на измерение в конце тика), прямой `PacketHandler.sendToAllClients` из события не звать (подробнее — `docs/rules/match.md`).
