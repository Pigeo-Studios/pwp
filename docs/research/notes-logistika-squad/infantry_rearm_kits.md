# Пополнение пехоты и смена кита в Squad (OWI), состояние 2025–2026

Примечание о качестве источников. Официальная вики (squad.fandom.com) на момент исследования (28.11.2026) отдаёт HTTP 402 на прямой fetch — её содержимое получено только через сниппеты поиска. Таблица стоимостей на ней помечена «as of alpha 13» (≈2019) — **устаревшая**. Новая вики squad.wiki.gg доступна, но страниц Ammo Bag / Kit Role Selection там нет (404). Официальные патчноуты 2025–2026 (9.0, 10.6, 10.6.1–10.6.3) механику пополнения пехоты по числам не меняли, кроме эпизода с HAB. Точных современных таблиц «стоимость полного пополнения по ролям» в открытых источниках я не нашёл.

## 1. Пополнение у ящика с патронами / HAB: стоят ли очки ФОБа, сколько по ролям, частичное пополнение

### Takeaway
Пехота пополняется у Ammo Crate (и у техники, и у сумки стрелка), каждое пополнение списывает очки патронов (Ammunition Supplies) из ФОБа. Пополнение модульное: платишь только за недостающее. HAB сам по себе не пополняет. В 10.6 (01.10.2026) к HAB прикрутили встроенный ящик, но в 10.6.3 (22.10.2026) это откатили.

### Cited Findings
- Ammo Crate — техническое сооружение ФОБа, есть у всех фракций: 100 Construction Supplies, без лимита на ФОБ. «Ammunition Supplies are necessary to provide ammunition for Emplacements and Ammo Crates» — [squad.wiki.gg Deployables](https://squad.wiki.gg/wiki/Deployables)
- Технические сооружения исчезают, если уничтожить радио ФОБа — [squad.wiki.gg Deployables](https://squad.wiki.gg/wiki/Deployables)
- HAB (Spawn Bunker): 500 Construction (у основных фракций), 100 у IMF/MEI, 0 патронов. Лимит 1 на ФОБ, у MEI 2. Сам пополнять не умеет, на странице об этом ничего нет — [squad.wiki.gg Deployables](https://squad.wiki.gg/wiki/Deployables)
- Update 10.6 (01.10.2026): «HABs will now automatically include an Ammo Crate inside, allowing for easier resupply without additional shoveling» — [PatchBot, Update 10.6](https://patchbot.io/games/squad/articles/1644-update-106-release-notes)
- Hotfix 10.6.1 (07.10.2026): исправлено, что ящик переживал HAB («ghost crate» с бесконечным пополнением). Ящик теперь уничтожается вместе с HAB и перенесён внутрь HAB — [PatchBot 10.6.1](https://patchbot.io/games/squad/articles/1704-hotfix-1061-release-notes); [RespawnHost](https://respawnhost.com/en/news/squad-hotfix-10-6-1-server-crash-hab-ammo/)
- Hotfix 10.6.2 (15.10.2026): на чертеже HAB показаны колышки там, где появится ящик, чтобы игроки не застревали. Разработчики пообещали откатить изменение — [PatchBot 10.6.2](https://patchbot.io/games/squad/articles/1807-hotfix-1062-release-notes)
- Hotfix 10.6.3 (22.10.2026): «The HAB has been reverted to its pre-10.6 behavior, and no longer comes with a pre-built ammo crate». Систему обещают переделать позже — [PatchBot 10.6.3](https://patchbot.io/games/squad/articles/1903-hotfix-1063-release-notes)
- Стоимость отдельных предметов в очках патронов (пост разработчика fuzzhead, 16.01.2019, **устарело**): магазин пистолета 1, магазин винтовки 2, бинт 5, граната 10, LAT 40, HAT 80 (US/GB) / 100 (RU). Логи-грузовик — до 3000 очков, общий пул со стройкой. Там же обещано «granular rearming», то есть выбор, что пополнять — [Steam discussion](https://steamcommunity.com/app/393380/discussions/0/1744480967034690586)
- Таблица на вики «as of alpha 13» (по сниппету): field dressing 5, мины 35, подрывной заряд 50, IED 100, колючая проволока 25 — [squad.fandom Ammo Bag](https://squad.fandom.com/wiki/Ammo_Bag) (через поиск, страница недоступна для fetch)
- Пополнение модульное, тратятся очки только за недостающее: «it only eats up as much ammo as the stuff you're missing» (r/joinsquad, 2018) — [reddit recap](https://redlib.ssps.io/r/joinsquad/comments/941jws/july_2018_recap/e3hzcyb/?context=3). Свежий гайд это подтверждает: «rearming is modular, so you pay only for what you replenish» — [Rusty In Places, сниппет](https://www.rustyinplaces.org/squad-academy/301-basic-infantry)
- Старое правило Alpha 12: если требуется больше, чем есть в источнике, пополниться нельзя (**устарело**) — [Overclockers forum](https://forums.overclockers.co.uk/goto/post?id=32270075)
- Ралли-пойнт сам не пополняет. По одному гайду, перестановка ралли стоит 50 патронов (источник ненадёжный, без даты) — сниппет поиска, [squad.fandom Rally Point](https://squad.fandom.com/wiki/Rally_Point)
- Эмплейсменты стоят пустыми, перезарядка требует, чтобы «there is enough Ammunition Point in the FOB to draw upon» — [squad.wiki.gg Deployables](https://squad.wiki.gg/wiki/Deployables)
- По опыту игроков (2019), патроны важны прежде всего для AT, гренадёров и иногда медиков. После смерти бесплатного пополнения нет (persistent ammo) — [Steam discussion](https://steamcommunity.com/app/393380/discussions/0/1744480967034690586)

### Inferences
- Для PWP: пополнение у ящика стоит столько, сколько стоит недостающее (сумма по предметам), а не фиксированную цену «за роль». Цена роли — это сумма стоимостей всех её предметов («total rearm cost» из формулировки вики про смену роли, см. п. 4).
- Боеприпасы сохраняются после смерти (persistent ammo): возрождение не пополняет. Поэтому ящик и сумка — единственные источники вне мейна.
- В мейне пополнение бесплатное, лимита нет (сумку тоже пополняют «at an Ammo Crate or Main Base»).

### Gaps
- Актуальной таблицы цен по предметам и ролям (версии 8.x–10.x) в открытом доступе не нашёл. Цифры 2019 года — ориентир, не текущие значения.
- Не подтверждено источником, работает ли пополнение у ящика радиусом или только вплотную. Радиус ящика не найден.

## 2. Сумка с патронами стрелка: ёмкость, расход, время жизни, кто может пользоваться, подбор

### Takeaway
Сумка есть только у Rifleman. В ней 100 очков, и тратятся они так же, как у ящика. У игрока в мире может быть одна сумка. Сумка пропадает, когда опустеет или когда её хозяин пополнится у ящика. Враги ею пользоваться не могут. Сумку подбирает её хозяин, а также другой стрелок своей команды.

### Cited Findings
- Rifleman — единственный кит с Ammo Bag. В сумке 100 очков патронов. Persistent ammo распространяется и на неё: после смерти сумка не восстанавливается — [squad.fandom Rifleman](https://squad.fandom.com/wiki/Rifleman) (сниппет)
- «Each player can only have 1 ammo bag in the world at any time»; сумки ставятся «up to 100 ammo points each» — [squad.fandom Ammo Bag](https://squad.fandom.com/wiki/Ammo_Bag) (сниппет)
- Сумка исчезает, когда запас исчерпан, «or when the original Rifleman restocks their ammo bag at an Ammo Crate». Пополнять её надо «at an Ammo Crate or Main Base» — [squad.fandom Ammo Bag](https://squad.fandom.com/wiki/Ammo_Bag)
- «Enemy infantry cannot interact with your Ammo Bag, either to restock or pick up». Подобрать сумку может её хозяин, а также «another Rifleman on your team» — [squad.fandom Ammo Bag](https://squad.fandom.com/wiki/Ammo_Bag) (сниппет)
- Любой союзник жмёт F у сумки и открывает меню пополнения патронов, взрывчатки, бинтов и прочих расходников — сниппет поиска по [squad.fandom Ammo Bag](https://squad.fandom.com/wiki/Ammo_Bag)
- 100 очков сумки хватает на бинты и магазины нескольким бойцам или на один выстрел LAT (2019) — [Steam discussion](https://steamcommunity.com/app/393380/discussions/0/1744480967034690586)
- Сумку используют, чтобы СЛ мог переставить ралли (ралли «rearm») — сниппет гайда [sqguide](https://sqguide.github.io)

### Inferences
- Таймера жизни у сумки нет: в источниках есть только «опустела» и «хозяин пополнился у ящика / поставил новую» (лимит 1 в мире).
- Для PWP: сумка — это переносной ящик на 100 очков без привязки к ФОБу, видна и доступна только своей команде.

### Gaps
- Изменения сумки в 2024–2026 в патчноутах не найдены. Статья вики устарела, текущая ёмкость (100) свежими источниками не подтверждена.
- Не найдено, пополняет ли сумка сама себя у ящика без подбора, и сколько стоит её пополнение (вероятно, разница до 100).

## 3. Можно ли пополняться прямо из логистики / транспорта

### Takeaway
Да. У всей техники есть запас Ammunition Supplies, и с ним открывается радиальное меню (F) с пополнением и сменой роли. У логистики этот запас общий со стройкой.

### Cited Findings
- «All Vehicles have a capacity for Ammunition Supplies and spawn loaded with them». Пополнение — левым кликом по иконке rearm в радиальном меню техники. Загрузка Ammo Supplies в мейне или у ближайшего ФОБа — удержанием кнопки загрузки — [squad.wiki.gg Vehicles](https://squad.wiki.gg/wiki/Vehicles)
- Логистика возит ещё и Construction Supplies, они делят пул с Ammunition Supplies — [squad.wiki.gg Vehicles](https://squad.wiki.gg/wiki/Vehicles)
- 2019: «Rearming at FOBs and vehicles is available to most players», стрелки там же пополняют сумку — [Steam discussion](https://steamcommunity.com/app/393380/discussions/0/1744480967034690586)
- Update 10.6: в режим Skirmish добавили логистику, «so teams no longer have to exclusively rely on Rally Points» — [PatchBot 10.6](https://patchbot.io/games/squad/articles/1644-update-106-release-notes)

### Inferences
- Пехота пополняется у любой своей техники с запасом патронов (меню F). Расход идёт из запаса машины.

### Gaps
- Вики не уточняет, что пополняет иконка rearm: только машину или и пехотинца. Точный набор опций радиала у пехоты рядом с машиной не подтверждён свежим источником.

## 4. Смена роли/кита у ящика или ФОБа: цена, условия, лимиты, кулдаун, близость

### Takeaway
Сменить кит можно у Ammo Crate или у техники. Цена — разница «полной стоимости пополнения» новой и текущей роли. Если новая роль дешевле, разница возвращается. Лимиты ролей по размеру отряда действуют как в меню. У техники APC/IFV доступны все роли, у прочей — только экипаж. Кулдаун смены кита в источниках не упомянут.

### Cited Findings
- «Similar to FOBs, switching to a Role which has a higher total rearm cost than your current ammo will cost Ammunition Supplies». Переход на роль с меньшей стоимостью возвращает Ammunition Supplies — [squad.wiki.gg Vehicles](https://squad.wiki.gg/wiki/Vehicles)
- В технике с внутренним классом APC/IFV доступны все роли (иконка Roles в радиале). В прочей — только Lead Crewman и Crewman — [squad.wiki.gg Vehicles](https://squad.wiki.gg/wiki/Vehicles)
- «Players can also change their kits in-game at an Ammo Crate or at a vehicle, although restrictions do apply» — [squad.fandom Kit Role Selection](https://squad.fandom.com/wiki/Kit_Role_Selection) (сниппет)
- «Players must be careful to not select a new Role/kit outside of main as this can cost the team a lot in ammunition points» — [squad.fandom Kit Role Selection](https://squad.fandom.com/wiki/Kit_Role_Selection) (сниппет)
- Сниппет со страницы вики об исключении из ограничений ролей: «The only exception to this is if players use an Ammo Crate, spawn at the main base, or it's the first time the player spawns during the match». Контекст обрезан: скорее всего речь о правиле на смену роли при деплое — [squad.fandom Kit Role Selection](https://squad.fandom.com/wiki/Kit_Role_Selection)
- Кит СЛ-экипажа (Иран) требует быть СЛ: «as intended» (10.6). Значит, требования к роли проверяются при выдаче кита — [PatchBot 10.6](https://patchbot.io/games/squad/articles/1644-update-106-release-notes)
- Гайд Squad Academy советует менять роль у ящика только с разрешения СЛ — [Rusty In Places, сниппет](https://www.rustyinplaces.org/squad-academy/301-basic-infantry)

### Inferences
- Формула для PWP: `цена = max(0, totalRearmCost(новая) − текущий_боезапас_в_очках)`. При отрицательной разнице очки возвращаются в ФОБ. Это совпадает с моделью модульного пополнения.
- У ящика, судя по всему, действуют обычные ограничения роли: лимит на размер отряда, лимит на команду, требование СЛ для СЛ-китов.

### Gaps
- Кулдаун смены кита у ящика не найден ни в одном источнике.
- Не подтверждено, нужна ли ещё и близость к ФОБу/радио, или достаточно стоять у ящика. Радиус взаимодействия не найден.
- Таблиц лимитов ролей по размеру отряда в версиях 2025–2026 не нашёл (вики 402, wiki.gg без страницы). Есть лишь модификаторы юнитов: например, Air Assault и Light Infantry получают «+2 (4) maximum Heavy Anti-Tank roles» — [squad.wiki.gg Units](https://squad.wiki.gg/wiki/Units)

## 5. Способ взаимодействия: радиал / F, опции на ящиках и сумках

### Takeaway
Ящик, сумка и техника открываются клавишей F (взаимодействие). Появляется радиальное меню с пунктами rearm (пополнение) и Roles (смена роли). Пункт выбирают левым кликом.

### Cited Findings
- Техника: радиальное меню, ЛКМ по иконке rearm. Загрузка ящиков — удержание ЛКМ на кнопке загрузки. Роли — через иконку Roles или crewman — [squad.wiki.gg Vehicles](https://squad.wiki.gg/wiki/Vehicles)
- Ящик: встать рядом, нажать F, выбрать «resupply», ЛКМ — [Using weapons and equipment, сниппет](https://squad.fandom.com/wiki/Using_weapons_and_equipment); [Rusty In Places, сниппет](https://www.rustyinplaces.org/squad-academy/301-basic-infantry)
- Сумка: любой союзник жмёт F и получает меню пополнения — сниппет по [squad.fandom Ammo Bag](https://squad.fandom.com/wiki/Ammo_Bag)

### Inferences
- Для PWP: одно действие «взаимодействовать» (ПКМ или клавиша) с ящиком, сумкой или машиной открывает меню «Пополнить / Сменить роль». Это соответствует правилу проекта «GUI вместо команд».

### Gaps
- Пункты радиала и их порядок в текущей версии (UE5, 9.0+) по первоисточнику не проверены. Удержание F или нажатие — не уточнено.

## 6. Изменения в патчах 2024–2026

### Takeaway
За 2025–2026 единственное заметное изменение пополнения пехоты — эпизод «HAB со встроенным ящиком»: добавлен в 10.6, откачен в 10.6.3. Переход на UE5 в 9.0 (04.09.2025) логистику не менял.

### Cited Findings
- 9.0 (04.09.2025) — переход на Unreal Engine 5, про пополнение ничего — [joinsquad 9.0 release notes](https://www.joinsquad.com/updates/squad-9-0-release-notes) (по сниппету поиска)
- 10.6 (01.10.2026): ящик в HAB. 10.6.1 (07.10): исправлен ghost crate. 10.6.2 (15.10): колышки на чертеже. 10.6.3 (22.10): откат — [PatchBot 10.6](https://patchbot.io/games/squad/articles/1644-update-106-release-notes), [10.6.1](https://patchbot.io/games/squad/articles/1704-hotfix-1061-release-notes), [10.6.2](https://patchbot.io/games/squad/articles/1807-hotfix-1062-release-notes), [10.6.3](https://patchbot.io/games/squad/articles/1903-hotfix-1063-release-notes)
- 10.6: в Skirmish добавлена логистика. У иранского медика исправлено лишнее число магазинов пистолета — [PatchBot 10.6](https://patchbot.io/games/squad/articles/1644-update-106-release-notes)
- Отдельно (дата не установлена): стоимость пополнения Mk19 на USMC AAVP поднята до 75 очков за магазин (было 8). Также изменены цены пополнения GPMG на ряде турелей — сниппет поиска по патчноутам (без даты, не проверено)

### Inferences
- Текущее состояние (ноябрь 2026) = состояние до 10.6. HAB без ящика, ящик строится отдельно за 100 стройки.

### Gaps
- Полные патчноуты 2024 года (v7/v8) по пополнению пехоты не просмотрены: лимит инструментов исчерпан.
- Источник guildorder.com («обновлено 24.10.2026») выглядит компилятивным и без первоисточников: ралли — кулдаун «about 120 seconds», волны каждые ~60 с, блок при враге в 50 м, уничтожение при враге в 30 м. Для расчётов не использовать без проверки — [guildorder FOB and Rally](https://guildorder.com/games/squad/wiki/fob-and-rally-system)
