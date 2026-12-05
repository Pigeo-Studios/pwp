# Журнал: скины, магазин, кейсы (переживает сжатие контекста)

Задача — `docs/SKINS_CASES_PROMPT.md`; план — `docs/SKINS_CASES_PLAN.md`. Здесь — факты, пути, что не вышло, следующий шаг.

## 30.11.2026 — фаза 1 (исследование)

- Лицензии (по прежнему анализу, удалён 05.12): ножи CS2 (`cs2_wt`/`delta_wt`) — ARR + ИС Valve: не продавать, не выдавать
  наградой, «камуфляж ножа» не делать. Ассеты TaCZ и всех ганпаков китов — CC BY-NC-ND (CIBR — автор против любой
  коммерции): не перекрашивать, не продавать. Кейсы — только за заработанные Coins, шансы открыто. LR Tactical — GPL-3.0.
- LR Tactical 0.4.4 (`Pwpfiles/mods/lrtactical-forge-1.20.1-0.4.4.jar`): один id = статы + вид. Статы —
  `data/<ns>/index/melee/<id>.json` (`type lrtactical:normal`, `base_item lrtactical:melee`, `data.attributes`,
  `attack_left/right` с hitbox cone), вид — `assets/<ns>/display/melee/<id>.json` (`model`, `animation`,
  `state_machine`, `texture`, `slot_texture`, `transforms`). Скины cs2-пака — отдельные id с общей моделью.
  Пак ножей: `Pwpfiles/mods/Knifes pack from cs2.jar` (modid `delta_wt`, ns `cs2_wt`, ARR). Своего пака PWP нет.
- TaCZ в сборке — 1.2.0-hotfix (не 1.1.x). Display — одна `texture` на файл; другой вид = другой display.
- Встроенный пак LR Tactical тоже ARR (`gunpack_info.json`). Кости ножа под анимацию `lrtactical:melee/karambit`:
  root/bone/knife_and_right/karambit/weapon, righthand/righthand_pos, lefthand/lefthand_pos, constraint, camera,
  view(refit/iron/idle), positioning(ground/thirdperson_hand/fixed). Анимации: static_idle, draw, put_away, inspect,
  melee_1..3, idle, run*, walk*.
- core: кейсы выключены (`CaseController.CASES_ENABLED=false`) и небезопасны (Math.random, не одна транзакция, нет
  идемпотентности, `/cases/open` не SERVER_ONLY). Никто их не зовёт. `player_cosmetics` — строка на экземпляр.
  Coins за матч: core `RewardController.calculate` по `reward_config` (kill 10, assist 5, vehicle 30, capture 25,
  revive 15, win 50/loss 20), фолбэк `XpRules.fallbackCoins`.
- Снимки «до»: `%APPDATA%\PrismLauncher\instances\1.20.1\minecraft\screenshots\cosmetics_before2\ru_ru\`.
- **Решение владельца 30.11: перекраску стволов (тинт/узор на рендере) делать сейчас** — под выключателем
  `gunFinishes`, только за заработанные Coins.
- План записан: `docs/SKINS_CASES_PLAN.md`. Следующий шаг — этап 1 (pwp-logic: CaseGrade, CaseOdds, Wear, KnifeSkin, CaseReel).
- ЭТАП 1 готов: pwp-logic `CaseGrade`, `CaseOdds`, `ItemTraits` (progress), `KnifeSkin` (api), `CaseReel`
  (coreclient) + 17 тестов, `:pwp-logic:test` зелёный.
- ЭТАП 2: `tools/generate_knife_pack.py` → `pwp-core/src/main/resources/{assets,data}/pwp/...` (20 ножей: база
  `bayonet`/`bayonet_officer`, 15 штык-ножей по ступеням, 3 «★ Коготь») + `core-service/src/main/resources/catalog/
  knife_cases.json`. TaCZ 1.2 грузит паки как обычные ресурсы (GunPackLoader регистрирует папку `tacz/` ванильным
  Pack; cs2-пак — просто jar мода), поэтому пак в ресурсах pwp-core должен подхватиться — ПРОВЕРИТЬ В ИГРЕ.
  Кит-ножи всех фракций → `pwp:bayonet` / `pwp:bayonet_officer` (статы cs2-ножей китов одинаковые, урон 11 — баланс
  тот же). doctor: `check_knife_pack` + запрет `cs2_wt:` в китах.
- ЭТАП 3 (core) готов, тесты зелёные: `cases/CaseService` (open: одна транзакция, SecureRandom, requestId UNIQUE,
  номер через `skin_serials` + LAST_INSERT_ID; salvage: FOR UPDATE, `salvaged_at`, Coins по ступени),
  `cases/CaseCatalog` (seed из `catalog/knife_cases.json` при старте, INSERT IGNORE), `CaseController` переписан
  (GET /cases и /public/cases с процентами, POST /cases/open, POST /cosmetics/salvage — SERVER_ONLY). Арсенал core:
  KNIFE, `grade`, `count`, `instances`; инвентарь/экипировка/магазин не видят распылённое. Схема: колонки экземпляра в
  `player_cosmetics`, таблицы `case_openings`, `skin_serials` (+ `sql/migration_cases_v2.sql`, schema.sql, тест схемы).
  НЕ ПРОВЕРЕНО на живой БД — сделать на стенде (этап 4).
- ЭТАП 4 (код готов, собирается, `gradlew build` зелёный): мод — `CaseData` (тип `cases`, C2S `Open`/`Salvage`,
  выпавшее — тип `caseOpened` через `DataRequests.send`, анонс ≥ Засекреченное: лобби — всем, матч — хук
  `CaseData.matchAnnouncer`), `PROTOCOL_VERSION` 16; `WeaponSkinService` ставит `MeleeWeaponId` на базовые ножи
  (`KNIFE_BASES`), метки `PwpSkin`/`PwpBaseMelee`; `CosmeticService` — экипировка KNIFE (role ALL); `SkinCatalog.knifeStack`;
  экран `CaseScreen` (карточка хаба `cases`, шансы по ступеням, лента `CaseReel`, итог «Надеть/Ещё раз»); Арсенал —
  вкладка «Ножи», цвет/подпись ступени, «×N», «#N · износ». Звуки — `tools/generate_case_sounds.py` →
  `assets/pwp_cosmetics/sounds/case/*.ogg` + `sounds.json` (играются по ResourceLocation без реестра).
  Галерея: `cosmetics.cases`, `.poor`, `.reel` (заморозка 0.72), `.result`, `cosmetics.skins.knives`.
  Второго инстанса Prism нет (AGENTS) → «видит другой» проверяем болванчиком с ножом + свой нож от 3-го лица.
- 30.11 ПЕРЕДЕЛАНО по замечанию владельца: у LR Tactical есть `DisplayId` (как `GunDisplayId`, `IMeleeWeapon.getDisplayId`,
  `LrTacticalAPI.getMeleeDisplay(stack)` рисует по нему, индекс урона — по `MeleeWeaponId`). Скин ножа = `DisplayId`,
  index только у `bayonet`/`bayonet_officer`, `PwpBaseMelee` убран, каталог кейса — поле `display`.
- Владелец: сначала доделать всё, проверки и снимки — в конце дешёвыми агентами (проверочный работник остановлен).
- 30.11 ДОДЕЛАНО (код, без проверки в игре): распыление в Арсенале (кнопка с подтверждением, `CaseData.Salvage`),
  анонс редкого дропа в матче своей команде (`WarfareMod` → `CaseData.matchAnnouncer` = `tellTeam`), «Мой вид»
  (`SkinInventoryScreen.Mode.LOOKS`, карточка `looks`, ссылка в `ProfileTabRenderer`), админ-форма кейсов
  (`CaseAdminScreen`, `CaseAdmin`, `/api/v1/admin/cases[/save]`, `CaseAdminRules`), отделки стволов (`GunFinish`,
  `GunFinishTextures`, `TaczGunFinishMixin`, `gunFinishes`, «Оружейный кейс» `weapon_case_1` в core).
  Миксин бьёт по лямбдам TaCZ 1.2.0: `lambda$renderByItem$6`, `lambda$renderFirstPerson$5` (сверено javap).
- 30.11 ПРОВЕРКА НА СТЕНДЕ (Sonnet, ~70 %, остановлен — владелец вернулся к ПК): каталог 36 предметов, 2 кейса, сумма
  шансов 1.0; открытие из GUI, лента, «Надеть»; нож — `DisplayId` ставится, иконка с отделкой; отделка «Шершень» видна
  от первого и третьего лица (миксин работает); распыление +80; API: 200 открытий (105/47/24/16/6/2/0), повтор
  requestId — repeat без списания, COUNT = 200, без ключа — 401. Снимки: `screenshots/cases_v2/`, `screenshots/2026-11-30_23.*`.
  Найдено и исправлено: пустая кнопка «Мой вид»/«Ранги» на узком экране, «НОЖ» (старый ключ lang), наезды в админ-форме
  при GUI 3 (короткие ступени, поля в 2 ряда), на экране кейса видно 4 из 7 ступеней, длинные сноски, нож со стороны
  мелкий (scale 1.4–1.5), отделка не на иконке и не на земле (перехват `getSlotTexture` и LOD). Ошибка GeckoLib
  `melee_3 '0-'` — не наш пак (анимации LR Tactical её не содержат; вероятно cs2-пак).
  НЕ проверено: «Сохранить» админ-формы, `gunFinishes=false`, удар ножом от первого лица, исправления выше.
  Тестовые данные в локальной БД стенда: игрок CASETEST (200 открытий), Coins/кейсы у AnquineNFT.
- 30.11 ПЕРЕДЕЛАНО по владельцу: ножи — пак CS2 (`cs2_wt`). Свой пак `pwp` и `tools/generate_knife_pack.py` удалены.
  Киты: ножи фракций как были, офицерам тот же простой нож. Кейс `knife_case_cs` (19 ножей: Classic/Push/Tactical →
  ★ M9 Сапфир/Изумруд) из `catalog/knife_cases.json`; старый `knife_case_1` core скрывает (enabled=false, не удаляя).
  Скин — `DisplayId` на любом `cs2_wt:*` (`KnifeSkin.isCs2Knife`). Doctor: проверка своего пака и запрет cs2 убраны.
  Превью отделок на иконках AK/AUG/Glock/AWP — scratchpad `finprev/gun_finishes.png` (отправлено владельцу).
- 30.11 Отделки переделаны по владельцу («разбавь, добавь анимированные реже ножей»): 22 отделки, металл тёмный,
  плотность от размера текстуры, 4 ★ анимированные (`GunFinish.animated`, `apply(..., t)`, `GunFinishTextures.Live` +
  `onClientTick`). Оружейный кейс — `weapon_case_finish`, только отделки; `weapon_case_1` (с ножами) core скрывает.
  Превью: scratchpad `finprev/gun_finishes_v2.png`, `animated_finishes.gif` (отправлены).
- 30.11 Износ отделок: `GunFinish.apply(..., t, wearMilli)` — выцветание, сколы до металла, пыль (плавно 0..999);
  NBT ствола `PwpFinishWear` из износа надетого экземпляра (`CosmeticService.loadForPlayer` → `putFinish(f, wear)`);
  текстуры на клиенте — ступенями по 25. Тёмные отделки высветлены, нижний порог яркости поднят. Проба для тестов:
  `/pwpskin finish <id> [износ]` / `finish off` (op 2+, аудит, до перезахода). Превью — `finprev/wear_levels.png`.
- Скин ствола сейчас: `WeaponSkinService` раз в 2 с ставит `GunDisplayId` + `PwpSkin`; display — из своего ганпака.
- 02.12 Наслоение отделок — разбор. Сейчас в 3D красится каждый кубик, кроме «дерева по цвету» (решение по кубику,
  большинство пикселей): ствол, затвор, спуск, патроны в магазине тоже в камуфляже; насадки (прицел, рукоять,
  глушитель) и гильзы рисуются внутри рендера ствола, их кубики тонируются поверх их родной цветной текстуры.
  У каждого кубика TaCZ есть кость `BedrockPart.name`; по имени ближайшего осмысленного предка (словарь ролей) в
  146 моделях CIBR + default роль получают 82 % кубиков (sight 16, mag 14, body 12, fore 9, stock 8, action 7,
  barrel 6,5, служебные 6,5 %), 18 % — безымянные `bone*/group*` без осмысленного предка; < 10 % неизвестного у 88/146.
  Проверка (боковые виды стволов китов, роль по кубикам): «body» — не материал, а кость-контейнер: `Gunbody` kar98 и
  `main_body` m700 держат деревянное ложе вместе со стволом. Неизвестные у sv98 230 кубиков, у negev 581. Ошибки
  словаря: `mag_release` ушёл в mag, `GunFront` — в прицельные. Итого надёжно по имени ~70 %, остальное — цвет +
  геометрия + ручная правка. Детект дерева `GunFinish.wood`: орех, бук, красное дерево ловит; почти чёрное дерево и
  светлую берёзу — нет; койот/FDE, коричневый пластик, латунь, медь, ржавчина и красные детали (200,40,40) ложно
  считает деревом. Подтверждено байткодом TaCZ 1.2.0: прицел (`AttachmentRender.renderAttachment`), остальные
  насадки (функциональные рендеры на узлах) и гильзы (`ShellRender` → `BedrockAmmoModel.render`) рисуются внутри
  рендера ствола; `renderAccelerated` — только с модом Accelerated Rendering (в сборке нет).
- 02.12 Наслоение отделок — сделано: `GunParts` (pwp-logic `warfare/finish`, тесты `GunPartsTest`) + `GunFinishParts`
  (разметка модели TaCZ по костям `getShouldRender` → `children`), `GunFinishRender.tint` (тон только размеченным
  кубикам, кэш на кубик — было 4 расчёта шума), текстура по карте материалов (`Parts.masks`: родное побеждает на общих
  пикселях). Узор — в системе модели: координаты кубика TaCZ от точки вращения кости (`convertOrigin`), кость — от
  родителя (`convertPivot`), без суммы смещений узор рвался на каждом стыке костей. Дерево — два окна цвета, пороги
  сняты с паков: орех АК/kar98/ППШ оттенок 6–9° насыщенность 0,41–0,49, СВД 16–18° 0,75; тан FN Evolys 19–20° 0,38–0,44,
  SCAR 22–28° 0,36–0,41. Словарь: `righthand_and_gun` (корень CIBR) не служебная, `slide` — корпус (красят, как в CS).
  Правки в `gun_parts.json`: fn_evolys `*wood`, m4a1 `deco2`, type56 приклад и рукоять. Превью без игры (зеркало
  правил на Python) — scratchpad `parts/preview.py`, `diag.py`.
- 02.12 Проверка в игре (стенд, лобби по RCON + `item_display`, кадры F2, ввод `WinDrive.ps1` из universal-modder):
  отладочный вид на 12 стволах китов. Найдено и исправлено: вне первого лица TaCZ рисует LOD (одна кость `lod`,
  у Glock кожух `Slide` — потомок `Barrel`) — материал LOD теперь голосованием по полной модели (`GunParts.vote`,
  точки поверхности, вложенные варианты считаются раз, `mag_extended_*`/`additional_mag*` не голосуют); узор на
  тёмных деталях был почти чёрным — светотень `neutralOnPart` от среднего детали (тон 0,80, детали ×1,6).
  `GunFinish` компилируется в pwp-core: новый метод при старом pwp-core в клиенте = `NoSuchMethodError` (падение).
  Дамп разметки в лог при `-Dpwp.finish.debugParts=true`. Не досмотрено: «Лес» на тёмных коробках после последней
  сборки, type56 в отладке после исключения скрытых магазинов, глушитель/рукоять/гильзы, вид другим игроком.
