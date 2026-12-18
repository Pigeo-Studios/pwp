# Правила PWP: Персонал

Права и роли, действия персонала, админ-аудит, обращения, наблюдение, болванчики, «Режиссёр».
Общие правила (сборка, конвенции кода, «не трогать», graphify) — в корневом `AGENTS.md`; этот файл — точки
входа области. Нашёл новую точку входа — допиши сюда коротко; устаревшее удаляй.

- Права: роли `AccessLevel` PLAYER < HELPER < MODERATOR < ADMIN < OWNER (op 2–3 = ADMIN, op 4 = OWNER, либо роль в БД:
  `helper`, `moderator`, старое `support` = модератор). Новое — по именованному праву: `PwpPermissions.has(player, StaffPerm)`
  (мод), `StaffAccess.require(ctx, perm)` (core); таблица — `StaffPerm` (pwp-logic `src/progress`, общая с core),
  переопределения владельца — core `staff_permissions` (`StaffPermTable`, мод перечитывает `StaffPermsSync`); маршрут
  `/api/v1/admin/*` → право — `StaffRoutes` (без строки — ADMIN). Проверка — на сервере в каждом пакете; `isCreative()`
  правом не является. Модель и таблица «роль → что может → где» — `docs/STAFF_PLAN.md`.
- Видимость в клиенте — по тем же правам, не по роли: сервер отдаёт права игрока в `adminInfo.perms` (`AdminInfo.build`,
  с переопределениями владельца), клиент спрашивает `AdminPanel.can(StaffPerm)`; вкладка F6 —
  `registerTab(…, StaffPerm, …)`, админ-карточка «Меню PWP» — условием `AdminPanel.can`. Новая вкладка/карточка — то
  право, что проверяет её серверный обработчик (иначе кнопка есть, а сервер откажет).
- Действие персонала (наказание, выдача, заметка…) — одна регистрация `StaffActions.register(StaffAction)` (поля
  `StaffField`, право, `permFor`): из неё сами F6 «Персонал» (`StaffTab`), `/pwp staff <id>`, `/pwp help` и журнал
  (копия в core `staff_audit`). Флажок «да/нет» — `StaffField.flag` (в команде его можно не писать). Выдача и отзыв — core `GrantController` (`/admin/grant`, `/revoke`, причина и
  `Idempotency-Key`); новый титул/нашивка — «Создать» (`grant/item`, имена на трёх языках в `names_json`,
  показ — `CatalogNames`), без Java и ключей lang. Веб-модерация — те же права: вход по паролю, разделы по `/admin/me`.
- Админ-действие — только через `AdminAction.runLocal/run` (иначе его нет в аудит-логе `logs/pwp-admin-audit.log`).
  Цель — первым словом `details` (ник): по нему карточка «Персонал» показывает «На этом сервере» (`AuditTrail.about`,
  право `staff.audit`) и core фильтрует журнал.
- Админ-команда (консоль/op) — запись `AdminAudit.recordSource(src, …)`. Строка-ответ сервера в пакете — ключ lang, клиент показывает `I18n.get`.
- Наказание/действие над игроком — ранг цели через `TargetRank` (в сети → кэш профилей → core, офлайн тоже; core лёг —
  отказ), правило — `TargetRankRules` (pwp-logic). Прямые `/pwpwarfare *` игрока пишет в аудит `CommandAudit`; команду,
  запущенную самой панелью, оборачивать в `AdminAudit.withoutCommandAudit` (без дубля). Повторы к core — `CoreApi.retryAsync`.
- Личные данные игрока (IP, HWID, почта, Telegram, Discord) в ответах `/api/v1/admin/*` — только через core
  `PersonalFields.put` (право `player.private`, иначе поля нет вовсе); токены сессий — `PersonalFields.tokenPrefix`.
  Голый `put` личного поля ловит тест `PersonalFieldsAccessTest`.
- Обращения (жалобы и «позвать админа») — `ReportService.report/help/followUp/auto` → core `ReportController`. Антиспам и
  склейка повторов — только `TicketRules` (pwp-logic `src/progress`, общие с core: одно открытое обращение автора на
  игрока). Очередь F6 → «Обращения» → «Жалобы» группирует `ReportCases` (одно дело на нарушителя), подсказка наказания —
  `ModerationAdvice`; ответы авторам — core `player_inbox` → `TicketInbox` (опрос на любом сервере). История
  наказаний — `CoreApi.recordPunishment`. Кто ведёт обращение («Взять», «Отпустить», «Перехватить», «Передать выше» с
  причиной на ступень выше) — правила `TicketClaim` (pwp-logic, рядом с `TicketRules`), один путь core
  `reports/claim|escalate` для сайта и F6; исполнитель сессии сайта — из сессии, не из тела; отказ — error `ticket_*`
  (F6 — ключ `pwp_core.admin.reports.err.*`, сайт — `ERR_RU`); строку журнала сайта хэндлер уточняет атрибутами
  `ReportController.AUDIT_*`. В F6 «Перехватить» — `ReportData.Claim(force)`, чужое «Передать выше» — флажок `force`
  действия `ticket_escalate`; оба с подтверждением, как на сайте. Кнопки дела `ReportsTab` включаются по праву
  серверного обработчика (`may(StaffPerm)`: ответ — `tickets.reply`, закрыть — `tickets.resolve`, наказания — право пакета).
- Голосовые муты в F6 — вкладка «Голос» (`VoiceMutesTab`, право `voice.mute`): тип данных и снятие по uuid —
  `VoiceMuteAdmin` (pwp-game, ранг цели — `TargetRank`, сброс кэша голоса). Голосование «готовы» за старт — одна
  точка `MatchAdmin.setStartVote` (кнопка «Матч» и `/pwpwarfare votestart`).
- Наблюдение модератора (трассеры, рамки, пути пуль, камера за игроком) — сервер `warfare/observe/ObserverService`
  (счётчики — `ShotBook`, pwp-logic), клиент `client/observe`. Позиции и пули шлются только при `viewerKey == ALL`
  и правах MODERATOR+: любой новый поток «всё про всех» — через ту же проверку, иначе это wallhack.
- Все обращения — одним видом: у админа вкладка F6 «Обращения» (`TicketsTab`: `ReportsTab` + `FeedbackTab`, баги —
  ADMIN+), у игрока «Мои обращения» (`MyTicketsPane`, общая для «Сообщества» и «Бага или идеи»). Переписка рисуется
  только `UIChat` (реплики — `TicketBubbles`), в веб-модерации — те же карточки с пузырями.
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
  Наводчик: бот смотрит вдоль ствола с баллистикой SBW (`TrajectoryCalculator`), башню за взглядом SBW крутит сам
  (`adjustTurretAngle`, его скорость) — `turretAutoAimFromVector` ждёт направление, не точку; миномёт мест не имеет —
  наводит ближайший бот (`look`/`TARGET_PITCH`, мина в слот 0, `vehicleShoot`); `gunner aim|fire` — навести/один
  выстрел, как ствол навёлся. Камера за снарядом/«мимо»/глазами дрона — `DirectorShellCamera` (своя `Marker`-камера:
  игрок быстрее 10 бл/тик не пускается), логика — `ShellCam`; полёт дрона по точкам и подрыв — `DirectorDrone`
  (действия `d*` пакета `Route`; оператор в `CONTROLLER`, без него SBW не взрывает камикадзе-заряд).
  Постройки без лопаты — `DirectorFob` (действия `fob*/rally*/finish` пакета `Route`): ФОБ и ралли под прицелом
  настоящими постройками (реестр `structures`, без проверок матча), «достроить» — `addCreativeProgress` до конца.
  Нок и подъём ботов (`/pwpbot down|up|medic`) — `BotMedic`: нок — `DownedHandler.enterDownedState`, подъём — бот
  команды перевязывает настоящим бинтом во второй руке (`BotBrain` его не водит). Свои частицы основателя на съёмке
  гасит `FounderFxClient.quiet` (розовые споры в кадре).
- Команды персонала — фолбэк к панели F6: `/pwp staff <действие>` и `/pwp help` (`StaffCommands`, тот же `StaffActions.execute`), `/pwpban`/`/pwpunban` (`BanCommand`/`UnbanCommand`, core), `/pwpwarfare *` (`ModCommands`, `ModerationCommands`, `MatchCommands`, `MapCommands`, `BotCommands` — игрока пишет `CommandAudit`). Новое действие — в реестр `StaffActions`, не новой командой.
