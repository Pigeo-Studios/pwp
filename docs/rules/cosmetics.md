# Правила PWP: Косметика

Скины, отделки, кейсы и ножи, праздники, ранги ролей, визуалы основателя.
Общие правила (сборка, конвенции кода, «не трогать», graphify) — в корневом `AGENTS.md`; этот файл — точки
входа области. Нашёл новую точку входа — допиши сюда коротко; устаревшее удаляй.

- Значок «Поддержки PWP» у ника — `CosmeticBadges.support` по полю `support` строки игрока (`Supporters.write`); картинки `textures/support/badge_N.png` и крылья `wings_3.png` — из картинок владельца (`tools/icon_src/support`) генератором `tools/generate_support_icons.py` (плоская палитра PWP; нет картинки — не рисуется). Титулы стажа — дорожка `Track.SUPPORT` (`Src.SUPPORT`, ключ `support_months` кладёт core), награда за цель сбора — `Track.SUPPORT_GOAL`. Устройство — `docs/SUPPORT.md`.
- Скины стволов — `WeaponSkin` (`slotType=WEAPON`, `weaponTag=GunId`, `modelPath=display:<id>`) → `WeaponSkinService` ставит TaCZ `GunDisplayId` + `PwpSkin`. GunId скин не меняет никогда; предмет кита скин не подменяет (свой display — `docs/WEAPON_SKINS.md`).
- Косметика (этап 8, без денег): правила — `CosmeticRules` (`pwp-logic/src/progress`, общие с core: титулы/нашивки за уровень и
  мастерство, «как получить», цены по редкости, проверка админ-формы); выдача — core `CosmeticAwards` (запись матча, XP,
  `grantQuestReward` для заданий); «Арсенал» игрока — `SkinInventoryScreen` + тип `arsenal`, одна витрина с покупкой
  («Магазин» — её вкладка «Купить», `PWPShopScreen.open`; состояние/кнопка/порядок плиток — `Showcase`, pwp-logic); админ-выдача — карточка
  «Косметика» (`CosmeticAdminScreen` → `CosmeticAdmin` → `/api/v1/admin/cosmetics/*`). Что видят другие — `CosmeticLooks`
  (сервер) в ответах, прошедших видимость (табло — только своей команде); рисовать — только `CosmeticBadges.draw`
  (рядом с ником — раскладка `NameBadgeFit`: ник не режется ради титула, не влезают — титул второй строкой).
  Значки нашивок — `tools/generate_patch_icons.py` собирает 16x16 из листов ChatGPT (`tools/icon_src/patches`, нарезка `slice_icon_groups.py`; кодом не рисовать) (список = `CosmeticRules.PATCH_ICONS`). Поле ввода в UI-ките — `UITextField`.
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
- Визуалы основателя («демон»: крылья, нимб, печать, частицы, перелив ника на табло) — только OWNER в креативе и не на матч-сервере (`FounderFx`,
  pwp-logic); кто горит — сервер `FounderService` → `FounderFxPacket`, рисует клиент (`FounderLayer`, `FounderFxClient`).
  Крылья — Icarus с разрешения автора, авторы в `textures/founder/CREDITS.md`; текстуры — `tools/generate_founder_fx.py`.
