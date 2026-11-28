# Squad (OWI): ремонт и перевооружение техники (состояние 2025–2026)

Примечание по источникам: squad.fandom.com (Official Squad Wiki) отдаёт HTTP 402 на прямой fetch. Цифры с него взяты из
поисковых выдержек, а не из полного текста страницы. squad.wiki.gg (новая вики сообщества) и joinsquad.com читались
напрямую. Многие страницы fandom датированы эпохой Alpha 13 (2019), поэтому всё, что с них, помечено как
«возможно устарело».

## Repair Station: стоимость, радиус, скорость ремонта, расход очков ФОБа

### Takeaway
Repair Station относится к Tech Structure ФОБа. Стоит 500 construction (300 у MEI/IMF, раньше «Insurgents»), на ФОБ можно
поставить одну, исчезает вместе с радио. Ремонт расходует construction ФОБа, перевооружение расходует ammo ФОБа. Когда
на ФОБе кончаются очки, ремонт и пополнение останавливаются. На мейне такие же станции, но с бесконечным запасом.

### Cited Findings
- Тип Tech Structure, 500 Construction Supplies (по умолчанию), вариант MEI/IMF 300, Ammunition Supplies N/A, лимит 1 на ФОБ — [squad.wiki.gg Deployables](https://squad.wiki.gg/wiki/Deployables)
- Tech Structures «essential to the proper use of the FOB» исчезают, если уничтожено радио — [squad.wiki.gg Deployables](https://squad.wiki.gg/wiki/Deployables)
- Деплоиблы ставят Squad Leader и Fireteam Leader в радиусе стройки ФОБа 150 м, достраивает другой игрок лопатой — [squad.wiki.gg Deployables](https://squad.wiki.gg/wiki/Deployables)
- «A vehicle parked near a Repair Station will begin to repair its health at the cost of construction points and resupply its ammo at the expense of ammo points» — [Official Squad Wiki (fandom), Repair Station](https://squad.fandom.com/wiki/Repair_Station) (из поисковой выдержки)
- Скорость, по выдержке с fandom: «each construction point will repair 10 vehicle damage per second». Формулировка в выдержке двусмысленная: то ли 1 CP = 10 HP, то ли темп 10 HP/с — [fandom Repair Station](https://squad.fandom.com/wiki/Repair_Station)
- Когда у ФОБа кончаются construction или ammo, «repairs and/or resupply will cease». Тогда ФОБ надо пополнить или ехать на мейн — [fandom Repair Station](https://squad.fandom.com/wiki/Repair_Station)
- Стоимость 500 CP, у Insurgents 300 (старое название фракции, теперь MEI/IMF), одна станция на ФОБ — [fandom Repair Station](https://squad.fandom.com/wiki/Repair_Station)
- Ответ игрока на Steam (03.05.2022): станции нужны «ammo points for rearming and building points for repairing the vehicle» — [Steam discussion](https://steamcommunity.com/app/393380/discussions/0/3270186319537022779/)
- Пост о механиках на r/joinsquad (2018): станция перевооружает «based on the weapons rearm cost if ammo is available» — [reddit mirror](https://reddit.rtrace.io/r/joinsquad/comments/7xeh9g/squad_game_mechanics_post/du8lr2j/?context=3)
- В Squad 9.0 (04.09.2025) по Repair Station только косметика: «Fixed repair station clipping into barrier» (Goose Bay) — [Squad 9.0 Release Notes](https://www.joinsquad.com/updates/squad-9-0-release-notes)
- В v3.0 (2022) у недостроенной станции и станции в процессе стройки сделали «more accurate visual footprint» — [UpdateMonitor v3.0](https://www.updatemonitor.com/app/393380/news/6214419350723173006)

### Inferences
- Ремонт на ФОБе не бесплатный: станция тянет construction, перевооружение тянет ammo из общего пула ФОБа. На мейне
  расход формально тоже есть, но пул бесконечный, так что для игрока это бесплатно.
- Ремонт идёт постепенно, «тиками», пока машина стоит рядом. Это следует из «begin to repair» и цены за точку.
- Для PWP «как в Squad»: станция за 500 стройки, одна на ФОБ, удаляется вместе с радио/хабом. Ремонт списывает
  стройку ФОБа, перевооружение списывает патроны ФОБа, при нуле оба процесса встают с причиной.

### Gaps
- Точный радиус действия станции не найден: ни на wiki.gg, ни в выдержках fandom его нет. Его надо замерить в игре или
  взять из SDK (BP станции).
- Точная скорость ремонта в HP/с и курс CP→HP не подтверждены. Выдержка fandom двусмысленна и, скорее всего, времён Alpha.
- Нет данных, лечит ли станция одну машину или несколько сразу, и работает ли она по зависшему вертолёту.

## Перевооружение техники: где, сколько ammo, постепенно ли

### Takeaway
Технику перевооружает только Repair Station (на ФОБе или на мейне). Цена задаётся для каждого оружия машины в ammo
points и списывается с ФОБа. Цены выставлены отдельно для каждой машины и оружия и регулярно правятся в патчах.

### Cited Findings
- Пример цены: FV432 L37A2 RWS, «every 100 bullets costs 75 ammo points to rearm» — [fandom FV432](https://squad.fandom.com/wiki/FV432) (из выдержки)
- v3.0 (2022): у ряда машин с GPMG снизили цену, например «USA MATV CROWS w/M240B: full rearm cost reduced to 150 ammo points (down from 563)» — [UpdateMonitor v3.0](https://www.updatemonitor.com/app/393380/news/6214419350723173006)
- На fandom есть таблица цен перевооружения по машинам (содержимое недоступно) — [fandom Repair Station](https://squad.fandom.com/wiki/Repair_Station)
- 9.0 (09.2025): «Fixed a bug that kept the Team 2 mainbase from resupplying vehicles» (Chora). Значит, мейн пополняет технику — [Squad 9.0](https://www.joinsquad.com/updates/squad-9-0-release-notes)
- Известная проблема 9.0: некоторые машины «can only resupply their ATGM ammunition when all shots have been fired» — [Squad 9.0](https://www.joinsquad.com/updates/squad-9-0-release-notes)
- 9.0: у Recon Drone «high ammo cost to rearm»; у CRF SL роли «up to three rallies with a cheap 30-ammo rearm». Это цены ролей пехоты, а не техники — [Squad 9.0](https://www.joinsquad.com/updates/squad-9-0-release-notes)
- 10.4 (30.04.2026): «Adjusted Grenadier QLZ87 rearm cost per mag to be 40» (тоже пехота) — [xpgained 10.4](https://xpgained.co.uk/patch-notes/squad-10-4-patch-notes-30th-april-2026)
- Пехотные цены (старые, Steam): лёгкий AT 40, тяжёлый AT US/GB 80, RU 100. Сумка патронов вмещает 100 ammo, логи до 3000 — [Steam discussion](https://steamcommunity.com/app/393380/discussions/0/1744480967034690586)

### Inferences
- Цена «на ствол» складывается из цены за порцию боекомплекта (например, за 100 патронов). Значит, перевооружение
  порционное, постепенное, и частично расстрелянная машина платит меньше. Дословного подтверждения «gradual» нет.
- Для PWP: держать таблицу «оружие машины → цена за порцию» в TOML пулов техники, а списывать по мере пополнения.

### Gaps
- Нет актуальной (2025–2026) полной таблицы цен перевооружения техники. Нужен SDK или полная страница fandom.
- Нет данных, может ли техника пополниться от Ammo Crate. Страница Deployables на wiki.gg прямо пишет только о
  крейтах для пехоты и эмплейсментов, о технике ничего.

## Логистический грузовик: ремонтирует ли и перевооружает ли других

### Takeaway
Логи-машина не ремонтирует и не перевооружает технику. Она возит construction и ammo в общем пуле, грузится на мейне
или у ФОБа и разгружается в ФОБ. Пехота может пополнять кит у любой машины, где есть ammo supplies.

### Cited Findings
- Логи-машины держат Construction и Ammunition Supplies «in a shared pool». Грузятся «from the Main Base or a nearby Forward Operating Base», разгружаются в ближайший ФОБ кнопками в радиальном меню (удержание) — [squad.wiki.gg Vehicles](https://squad.wiki.gg/wiki/Vehicles)
- Типы логи-машин: Logistics Trucks, Logistics Jeeps, Tracked Logistics APCs, Logistics Boats — [squad.wiki.gg Vehicles](https://squad.wiki.gg/wiki/Vehicles)
- У всех машин есть ёмкость Ammunition Supplies, с которой они появляются. Пехота пополняется кнопкой rearm в радиальном меню машины — [squad.wiki.gg Vehicles](https://squad.wiki.gg/wiki/Vehicles)
- Смена кита у APC/IFV даёт доступ ко всем ролям, у остальных машин только Lead Crewman и Crewman. Роль с «higher total rearm cost» списывает разницу из ammo машины, более дешёвая роль возвращает её — [squad.wiki.gg Vehicles](https://squad.wiki.gg/wiki/Vehicles)
- v3.3: MT-LB Amphibious Logistics вмещает «1000 construction points, 1000 ammo points» — [UpdateMonitor v3.3](https://www.updatemonitor.com/app/393380/news/4589754330750987945)
- 10.2 (19.01.2026): «Increased AFU MT-LB Logistics Vehicle ticket cost from 1 to 5 to match standards» — [patched.gg 10.2](https://patched.gg/games/squad/squad-102-patch-notes)
- Игроки просили мобильную ремонтную машину. Встречное мнение: «it does not make sense to have a portable repair station on top of a logistics truck» (мнение игрока, а не решение OWI) — [Steam discussion](https://steamcommunity.com/app/393380/discussions/0/6303323545005026209/)
- Логи пополняет себя только загрузкой на мейне или с ФОБа — [squad.wiki.gg Vehicles](https://squad.wiki.gg/wiki/Vehicles)

### Inferences
- Чтобы перевооружить технику в поле, логи привозит очки на ФОБ, а машина встаёт к Repair Station этого ФОБа.
  Отдельной «машины-ремонтника» в Squad нет.

### Gaps
- Не нашёл, может ли логи-машина сама отремонтироваться на станции так же, как любая другая. Логично, что да, но
  источника нет.

## Ремонтный ящик экипажа (wrench/toolbox): что чинит, до какого HP, бесплатно ли

### Takeaway
Repair toolbox есть у Crewman, Combat Engineer и Sapper. Он чинит частично и бесплатно, очки ФОБа не тратит. Корпус
поднимается до 25% (данные Alpha 13), башня до 25%. По двигателю источники расходятся: 50% или 80% у APC и тяжелее,
100% у лёгких. Колёса, гусеницы и двигатель можно поднять из уничтоженного состояния. Полный ремонт только на станции.

### Cited Findings
- «As of Alpha 13, the repair tool box can only repair a vehicle's overall health back to 25%» — [fandom Vehicle Repair Tools](https://squad.fandom.com/wiki/Repair_toolbox)
- Двигатель: лёгкие машины до 100%, «APCs and higher» до 80% — [fandom Repair toolbox](https://squad.fandom.com/wiki/Repair_toolbox); старый патч Steam (~2019) говорит иначе: «Hulls back to 25% health and Vehicle engines up to 50%» — [Steam News](https://store.steampowered.com/news/?appids=393380&enddate=1546329600&appgroupname=Squad). **Конфликт, оба источника старые.**
- Башню инструмент чинит до 25%, для полной работы башни «take their vehicles back to a repair station» — [Steam News (~2019)](https://store.steampowered.com/news/?appids=393380&enddate=1546329600&appgroupname=Squad); [fandom](https://squad.fandom.com/wiki/Repair_toolbox)
- Корпус, двигатель, колёса/гусеницы и башня чинятся одновременно. Колёса, гусеницы и двигатель могут быть уничтожены, и тогда инструмент часто единственный способ снова поехать — [fandom Repair toolbox](https://squad.fandom.com/wiki/Repair_toolbox)
- Набор есть у Crewman, Combat Engineer и Sapper. Инженер «can assist in vehicle repairs» — [fandom Repair toolbox](https://squad.fandom.com/wiki/Repair_toolbox); [fandom Combat Engineer](https://squad.fandom.com/wiki/Combat_Engineer)
- «Vehicles can be partially repaired with the Repair toolbox but will need to park near a Repair Station in order to be fully repaired and rearmed» — [fandom Repair Station](https://squad.fandom.com/wiki/Repair_Station)
- 10.5 (около 09.2026, не подтверждено официальным источником): SquidBots больше не уничтожают брошенную технику врага, а пробивают ей шины и гусеницы и «leave the vehicle for players to repair it» — [whatsnew.fyi Squad](https://whatsnew.fyi/product/squad)

### Inferences
- Ремонт ключом бесплатный: ни один источник не говорит о расходе очков, цену имеет только станция.
- Для PWP: лимит корпуса 25%, лимит двигателя на выбор (50% или 80%), колёса и гусеницы чинятся полностью. Ключ без
  расхода очков, полный ремонт только у станции.

### Gaps
- Нет актуальных (2024–2026) лимитов ключа. Значение 25% со времён Alpha 13 и могло измениться.
- Нет скорости ремонта ключом и разницы скоростей между Crewman и инженером (сравнение «engineer x3» на форуме
  относится к Project Reality, а не к Squad).

## Мейн-база: ремонт и перевооружение

### Takeaway
На мейне стоят Repair Station с бесконечным запасом. Ремонт и перевооружение там фактически бесплатны и до 100%.

### Cited Findings
- «Repair Stations can also be found at every main base with an unlimited amount of supply» — [fandom Repair Station](https://squad.fandom.com/wiki/Repair_Station)
- Для 100% HP надо ехать к станции на мейне или на ФОБе — [fandom Repair toolbox](https://squad.fandom.com/wiki/Repair_toolbox)
- Ответ игрока (05.2022): «Rearm at the repair station at main» — [Steam](https://steamcommunity.com/app/393380/discussions/0/3270186319537022779/)
- Баги мейна в 9.0: Team 2 не пополняла технику на Chora (исправлено); на Fallujah Skirmish отсутствовали ammo crates на мейне — [Squad 9.0](https://www.joinsquad.com/updates/squad-9-0-release-notes)

### Gaps
- Нет данных, быстрее ли станция на мейне, чем на ФОБе.

## Радиальное меню машины и смена мест

### Takeaway
Меню открывается удержанием F. В нём: вход и выход (держать курсор в центре 2 с), Roles (смена кита), rearm (пехоте),
загрузка и выгрузка construction/ammo у логи-машин, reset позиции, push для лодок и вертолётов. Места переключаются
клавишами F1–F10, переход занимает 2 с, занятое место выбрать нельзя. Перед вождением машину нужно закрепить (claim).

### Cited Findings
- Удержание F открывает меню. Вход и выход: курсор в центре 2 с — [squad.wiki.gg Vehicles](https://squad.wiki.gg/wiki/Vehicles)
- «press F1 to F10» для мест 1–10, смена «requires 2 seconds», занятое место не выбрать — [squad.wiki.gg Vehicles](https://squad.wiki.gg/wiki/Vehicles)
- Перед вождением «you must first claim the Vehicle» — [squad.wiki.gg Vehicles](https://squad.wiki.gg/wiki/Vehicles)
- Reset: повернуть на 45° вправо или влево, либо на месте. Время зависит от машины. Лодки и вертолёты можно толкать (push) — [squad.wiki.gg Vehicles](https://squad.wiki.gg/wiki/Vehicles)
- Пополнение и смена кита работают у движущейся машины из радиального меню. APC Logistics, APC, IFV и транспортные вертолёты дают любой пехотный кит — [fandom Vehicles](https://squad.fandom.com/wiki/Vehicles) (выдержка)
- Пока машина стоит, «any teammate in or next to the vehicle can load and unload the supplies» через радиальное меню — [fandom](https://squad.fandom.com/wiki/Vehicles) (выдержка)
- Известная проблема 9.0: у CAF LUV A1 Transport и Logi нет функции «push» — [Squad 9.0](https://www.joinsquad.com/updates/squad-9-0-release-notes)

### Gaps
- Пункта «запросить ремонт» в меню машины не найдено.
- Не проверено, работает ли выгрузка из движущейся машины. Выдержка говорит «while the vehicle is stopped».

## Изменения в патчах 2024–2026 (по теме)

### Cited Findings
- 9.0 (04.09.2025, переход на UE5): фикс клиппинга станции на Goose Bay, фикс пополнения техники Team 2 на Chora,
  известная проблема с ATGM (пополняется только после всех выстрелов), правки скоростей и разгона техники — [Squad 9.0](https://www.joinsquad.com/updates/squad-9-0-release-notes)
- 10.2 (19.01.2026): тикетная цена AFU MT-LB Logistics поднята с 1 до 5 — [patched.gg](https://patched.gg/games/squad/squad-102-patch-notes)
- 10.4 (30.04.2026): фикс спавна PLA Lynx 8x8 Logistics на Jensen's Range, цена QLZ87 40 ammo за магазин — [xpgained](https://xpgained.co.uk/patch-notes/squad-10-4-patch-notes-30th-april-2026)
- 10.5 (около 09.2026, агрегатор): брошенную технику SquidBots оставляют с пробитыми шинами и гусеницами, чтобы игроки её починили — [whatsnew.fyi](https://whatsnew.fyi/product/squad)

### Inferences
- За 2024–2026 базовая модель (станция за construction и ammo ФОБа, ключ до лимита, мейн бесконечен) по найденным
  патчноутам не менялась. Правились только цены отдельных стволов и баги.

### Gaps
- Полные заметки 10.0, 10.1, 10.3 и 10.5 на ремонт и перевооружение я не прочитал. Нужна проверка в
  [Steam announcements](https://steamcommunity.com/app/393380/announcements/).
