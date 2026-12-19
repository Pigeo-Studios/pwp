# Правила PWP: Постройки

ФОБ, рация и спавн-бункер, стадии стройки, снос взрывами, огонь по постройкам, установки, мины.
Общие правила (сборка, конвенции кода, «не трогать», graphify) — в корневом `AGENTS.md`; этот файл — точки
входа области. Нашёл новую точку входа — допиши сюда коротко; устаревшее удаляй.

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
- Прикапывание мин (удержание ПКМ лопатой) — `MineBurial` (pwp-logic) + `MineBurialService`: меняется только картинка
  (`MineBurialOffsetMixin`, клочки грунта `ClientMineBurial`), сущность не двигать — мины SBW срабатывают по хитбоксу;
  только TM-62 и BLU-43 (Claymore стоит над землёй); обновил SBW — проверь высоту их моделей (`Kind.sink`).
- Установки Frontline Combat Pack (АГС-17, «Корнет», ДШК — `Structure.FCP_*`, wire id 26–28, раздел «Огневые точки») — `FcpEmplacements`: сущности `fcp:empl_*` из реестра (у FCP нет compile-зависимости, мод необязателен — `available()`), каркас — блок M2/АГС/ТОУ-стройки с флагом `fcp` (свой макет `fcp_*_construction`, ход стройки общий), цена — `WarfareConfig.FCP_*_BUILD_COST`. Достроенная установка пуста: патроны — у ФОБа (пункты «Станковое оружие», `PacketRequestAmmo` 5/6; ракеты «Корнета» — тот же пункт ПТРК). Макеты — `tools/generate_emplacement_blueprints.py` (геометрия из jar FCP, цепочка поворотов кубов и костей как в GeckoLib, масштаб 1:1 от центра блока). Они ЗАМЕНЯЮТ прежние M2 / АГС-30 / ТОУ (`FcpEmplacements.replacement/isReplaced`: пока мод FCP стоит, старых нет в радиалке стройки и в пунктах снабжения ящиков M2/АГС, сервер их отклоняет; без мода всё как раньше; код старых установок и построенные остаются); миномёт, РЭБ и мини-РЭБ не заменены. Метки карты «пулемёт/ПТРК» ставит лидер вручную, как «Emplaced HMG/AT» в Squad; сами постройки на карте не рисуются.
- Ретранслятор связи дронов (`Structure.DRONE_RELAY`, wire 29, раздел «Огневые точки», один на ФОБ, `relayMaxPerTeam`
  на карте) — каркас РЭБ со свойством `relay` (`RebConstructionBlock.isRelay`, модель каркаса — `tools/generate_reb_blueprint.py`),
  готовый — сущность `uncomplicatedfpv:drone_relay` (команду ставит `DroneRelayBridge`); разбор/вкл-выкл — как у РЭБ
  (`RebDeploymentEvents`). Правило связи — в моде дронов (`docs/rules/vehicles.md`).
- Разбор установок-сущностей лопатой — `Emplacements` (метка при постройке). Установка несёт `VEHICLE_TEAM`, но это не
  техника: меню J, закрепление/замок, запрос на вождение и правила экипажа её пропускают (`Emplacements.is`) — новое правило техники тоже; прогрузка всей карты — `MapPregen` (флаг `data/pwp_map_pregen.txt`).
