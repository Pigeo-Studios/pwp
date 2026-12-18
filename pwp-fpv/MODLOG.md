# MODLOG — форк uncomplicated-fpv для PWP

Журнал по циклу скилла universal-modder: пути, версии, что сломалось и почему, следующий шаг.

## Исходные данные
- Оригинал: `Pwpfiles/mods/uncomplicated-fpv-1.0.2.jar`, автор lava_frai, Kotlin (kotlinforforge), modid `uncomplicatedfpv`,
  All-Rights-Reserved. Владелец PWP получил разрешение автора на декомпиляцию и переделку (30.11.2026).
- Игра: Minecraft 1.20.1, Forge 47.3.0, SBW 0.8.9.2 (`superbwarfare-0.8.9.2-mc1.20.1-65d985a64-all.jar`), GeckoLib 4.8.4.
- Маршрут: правка управляемого кода — форк декомпилированного исходника отдельным Java-модулем `pwp-fpv`
  (тот же modid, id, ассеты, NBT), вместо миксинов поверх чужого jar.

## Декомпиляция (как повторить)
1. jar в SRG-именах (reobf). Переименовать: ForgeAutoRenamingTool 1.0.2 (кэш FG) `--map srg_to_official_1.20.1.tsrg`
   `--lib forge-1.20.1-47.3.0-srg.jar` (именно SRG-jar MC: с официальным переопределения не находятся) + SBW/KFF/GeckoLib.
2. Vineflower 1.11.1 (Maven Central, sha1 77767cdb…): с Kotlin-плагином — `.kt`, `--kt-enable=0` — Java. ForgeFlower
   на Kotlin-байткоде падал на 23 классах; Vineflower по SRG-jar падал на метаданных Kotlin (имена в metadata официальные).
3. Результат: `build/ufpv-decompiled/` (в .gitignore).

## Порт Kotlin → Java (что встретилось)
- Метаданные `@Metadata`, `Intrinsics.check*`, `RangesKt/MathKt/StringsKt` — скриптом (scratchpad `dekotlin.py`).
- Маркеры инлайна `int $i$a$-let-… = 0;`, параметры сеттеров `<set-?>` — скриптом.
- Kotlin-лямбды с захватом: синтетический `name$lambda$N(this$0, $x, it)` — ссылка `X::name$lambda$N` не подходит;
  развёрнуто в `it -> X.name$lambda$N(this, x, it)` (scratchpad `lambdas.py`).
- `Companion(null)` (DefaultConstructorMarker) → `Companion()`; `$default`-методы удалены — вызовы руками.
- Значения по умолчанию конструкторов брать из байткода `$default`-конструктора (javap -c): `SignalPropagationConfig`
  maxBlocksPerSegment=2048, earlyExitMarginDb=12.0.
- **SBW прод-jar в SRG**: `super.readAdditionalSaveData` на наследнике SBW не компилируется (javac видит абстрактный
  метод Entity). Решение — `fg.deobf("pwpfiles:superbwarfare:<версия>")` с flatDir на `Pwpfiles/mods`.
- `ResourceLocation.fromNamespaceAndPath` в 1.20.1 нет → `new ResourceLocation(ns, path)`.
- В SBW 0.8.9.2 `DroneEntity.AMMO/MAX_AMMO/DISPLAY_*`, `getCurrentItem()` публичные — рефлексия оригинала не нужна;
  `DroneEntity.getItemId(ItemStack)` — public static final → свой метод переименован в `itemIdOf`.
- `um` (CLI скилла) не запускается: в Python нет Pillow/numpy; база знаний читается напрямую из `knowledge/`.

## Что изменено против оригинала
- Дальность: `link_range_blocks` FPV 600 / Mavic 450 (было 250/200 с потолком 500) — это дистанция реального обрыва
  в поле (в оригинале запас 4 дБ сдвигал обрыв на ×1,58). Новые ключи, т.к. Forge не перезаписывает старые значения.
- Шум/обрыв картинки — доли дальности (`noise_start_fraction`, `noise_full_fraction`, `signal_loss_fraction`): пороги
  по качеству не зависят от дальности, клиенту не нужна дальность карты.
- Сигнал: пересчёт раз в 4 тика (было каждый тик) + сглаживание; блоки из секций загруженного чанка с пропуском
  пустых секций; потери кэшируются на BlockState.
- РЭБ: реестр глушилок вместо перебора всех сущностей мира на каждый дрон каждый тик; Curios — изолированный класс.
- OSD: дрон кэшируется по UUID (было: поиск сущности + разбор NBT монитора на каждый слой HUD каждый кадр);
  сигнал на OSD плавный.
- Миксин `KeyboardHandlerMixin` удалён: F1 уже ловит `InputEvent.Key` (`DroneHudVisibility.onKeyInput`).
- API `DroneLinkPolicy`: правила PWP (деплой, мейн-зона, дальность карты) — без миксина PWP на чужой класс.

- Управляемость: SBW ставит вертикаль `0.05 × тики удержания` без предела (3 с — ~216 км/ч) и стопорит мгновенно.
  `VerticalFlight` (тесты): потолок подъёма/спуска FPV 12/10 м/с, Mavic 6/5 м/с, разгон/торможение, мягкая посадка
  у земли. Без связи не вмешивается (там падение failsafe). Ключ `flight.smooth_vertical_flight`.
- Эффекты: пыль/трава/брызги от винтов у земли, облачко и звук шага при посадке (`DroneEffects`), Доплер мотора
  снаружи, живая батарея на OSD (`BatteryModel`: 4S LiPo, ток от газа, расход за полёт), писк разряда <20 %
  (подключены lowbat.ogg / lowbat_dji.ogg — в оригинале лежали без регистрации). Шум FPV — один квад (GL_REPEAT).
- Телеметрия FPV: тексты раз в тик (было: луч вниз до 384 блоков, ~15 переводов и разбор шаблона времени на кадр).
- PWP: `DroneLinkRules` (деплой, мейн-зона) вместо `DroneConnectMixin`; пакет `pwp.drone.client` и шейдер `pwpdrone`
  удалены — двойная подписка обработчиков, перебор всех сущностей мира на кадр, шейдер и так выключался при
  Drone HUD++. Сброс GUI после Drone HUD++ и скрытие ванильного HUD на мониторе — `MonitorViewHandler` в моде.
  Незакоммиченная правка тех файлов сохранена: `build/ufpv-decompiled/pwp-drone-client-wip.diff`.
- 1.1.2 (проверка безопасности 13.12, `docs/SECURITY_REVIEW.md`): пакеты `ModNetworking` — с направлением (Forge
  отбрасывает пакет «не в ту сторону» до decode); `LaunchShahedPacket` на сервере — только рация в руке, связанная с
  этим Шахедом, конечные числа, цель не дальше `max_distance`, скорость и высота зажаты в пределы `ServerConfig`
  (в оригинале сервер верил клиенту: любой игрок пускал любой Шахед куда угодно).

## Проверено
- `gradlew :pwp-fpv:build` — компиляция, тесты 11/11, reobf (`baseTick`→`m_6075_`, `move`→`m_6478_`), без Kotlin.
- `gradlew :pwp-game:compileJava` против модуля.
- Изолированный выделенный сервер (Forge 47.4.20 + SBW + KFF + GeckoLib + Curios + форк, порт 38917, scratchpad):
  загрузка, конфиг с новыми ключами, призыв FPV/Mavic/РЭБ/мини-РЭБ/Шахеда через RCON — тики без исключений, дроны
  без управления плавно снижаются; сохранение → перезапуск — сущности на месте, здоровье FPV зажато (super работает).

## Краши клиента 30.11 (1.1.0) и что усвоено
1. `ExceptionInInitializerError: Registry Object not present: superbwarfare:short_list_list_serializer` — в
   конструкторе мода звался статический метод `AddonDroneEntity`: класс грузится раньше реестров SBW (его статика
   берёт объекты реестра). Правило: в конструкторе мода не трогать классы сущностей; клиентское — в `FMLClientSetupEvent`.
2. `Overlay already registered` — `ClientSetup` помечен `@EventBusSubscriber` и был подписан ещё раз руками.
3. Смоук-сервер такие ошибки не ловит — клиентскую загрузку проверять запуском клиента до главного меню.
4. Сервер лобби (15:00) — `NoClassDefFoundError: AddonDroneEntity$Companion` при постановке дрона: jar того же имени
   перезаписан (`Copy-Item -Force`) поверх, пока лобби работало. JVM читает jar по старому оглавлению — ещё не
   загруженные классы «пропадают». Код ни при чём: после перезапуска лобби призыв FPV/Mavic/РЭБ через RCON без ошибок.
   Правило: jar работающего сервера не перезаписывать — только перенос старого (`pwp-server.ps1` так и делает) и
   перезапуск; новая сборка — новый номер версии.
- 1.1.1: оба исправлены, клиент Prism доходит до меню. Старые jar (1.0.0/1.0.2/1.1.0) убраны из Pwpfiles,
  PWP-Server (mods, match_template, match_01), стенда и Prism → `C:\Users\Maksym\pwp-local\fpv_backup_20261130_145509`.

## Не проверено (нужен клиент)
- OSD, шум, эффекты, звук, вертикаль под управлением, отказ из мейна — стенд был занят другими сессиями.
- Раздача игрокам: заменить `Pwpfiles/mods/uncomplicated-fpv-1.0.2.jar` на `pwp-fpv/build/libs/uncomplicated-fpv-1.1.0-pwp.jar`
  и пересобрать манифесты (`gen.ps1`) — только с «ок» владельца. Серверы получают jar через `pwp-server.ps1`.
- 2026-12-17: клиентские обработчики (звук чужих дронов, звук Шахеда, DroneEffects) берут дронов из `client/ClientDroneIndex` (Join/Leave-события) вместо обхода `entitiesForRendering()` каждый тик; поиск Шахеда в контроллерах — через карту UUID→сущность. Поведение звука/эффектов прежнее.
- 2026-12-17: `LaunchShahedPacket` — сервер сам проверяет запуск: пульт в руке привязан к этому Шахеду, игрок — владелец
  (если `OwnerUUID` известен), Шахед в пределах `fpv_drone.link_range_blocks`, цель — в границе и высоте мира и не дальше
  `shahed136.max_distance`, скорость/высота — конечные и в диапазоне конфига (иначе запуск отброшен, в лог). Отказы —
  экшенбар (`item.uncomplicatedfpv.radio.not_linked/not_owner/too_far/target_out_of_world`). `Shahed136Entity.getOwnerUUID`.
- 2026-12-17: Шахед держит чанки по пути полёта регион-тикетами `uncomplicatedfpv:shahed` (таймаут 40 тиков, продление
  каждый тик, значение — id сущности, дистанция 2 как у форса) вместо `setChunkForced`: форс писался в сохранение и после
  краша в полёте оставался навсегда, а снятие при счёте 0 снимало чужой форс (танкодром лобби). Старые миры, где форс
  уже остался, этим не чистятся (свой форс от чужого в сохранении не отличить) — `/forceload query` руками.
- 2026-12-18 (античит): позиция оператора (`OPERATOR_POS_*`) у `AddonDroneEntity` и цель/рация/скорость/высота/уклонение у `Shahed136Entity` больше не в `SynchedEntityData` — их трекинг слал всем, кто видит дрон, и враг узнавал, где лежит оператор и куда летит Шахед. Цель Шахеда — поля сущности (NBT те же); на клиенте позиции оператора нет, HUD сигнала считает дистанцию от глаз своего игрока (`DroneOverlayContext`).
