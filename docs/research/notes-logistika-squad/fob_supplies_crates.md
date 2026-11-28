# Экономика снабжения ФОБа в Squad (OWI), состояние 2025–2026

Как собирали данные: страницы squad.fandom.com читались через MediaWiki API (`api.php?action=parse&prop=wikitext`), потому что обычный fetch отдаёт 402. Даты последней правки взяты из `action=query&prop=revisions`. Патчноуты: все анонсы Steam app 393380 с января 2024 по ноябрь 2026, полученные через Steam News API (`ISteamNews/GetNewsForApp`) и отфильтрованные по supply/logistic/FOB/crate/HAB/radio/rearm. Даты правок вики: Logistic System — 2026-02-10, Deployables — 2026-02-10, Ammo Crate — 2026-02-10, Spawn Bunker — 2025-07-28, Repair Station — 2025-01-22, Forward Operating Base — 2024-07-05.

## 1. Construction и ammo — раздельные пулы? Начальные значения и лимиты ФОБа

### Takeaway
Да. На ФОБе два отдельных счётчика: Construction Points (CP) и Ammo Points (AP). Только что поставленное радио начинает с 0/0. Лимит хранения по вики — 20 000 каждого типа, но эта цифра со ссылкой на 2018 год, свежего подтверждения нет. Цифр 3000 для ФОБа в источниках не нашлось: 3000 — это вместимость логистического грузовика.

### Cited Findings
- «FOBs start with 0 Construction Points (or "CP") and 0 Ammo Points (or "AP")» — первоисточник Alpha 10 (2018), текст страницы правился 2024-07-05 — [Squad Wiki: Forward Operating Base](https://squad.fandom.com/wiki/Forward_Operating_Base)
- Лимит: «Each FOB can hold a total of 20,000 supplies of each type (20,000 CP + 20,000 AP)». Ссылка на Recap — October 2018 — [Squad Wiki: Forward Operating Base](https://squad.fandom.com/wiki/Forward_Operating_Base). **Цифре 2018 года, в патчах 2024–2026 её изменений не найдено, но и свежего подтверждения нет.**
- В HUD (FOB widget) два числа: слева ammo, справа construction. Оба после установки радио равны 0 — [Squad Wiki: Deployables](https://squad.fandom.com/wiki/Deployables)
- Construction тратится на постройку deployables и на ремонт техники у Repair Station. Ammo тратится на пополнение пехоты, техники и эмплейсментов — [Squad Wiki: Logistic System](https://squad.fandom.com/wiki/Logistic_System)
- Условия установки радио: у SL есть SL-кит, логистическая машина в пределах 30 м и ещё один член команды в пределах 30 м (Lead Crewman или Lead Pilot — трое рядом). Радио ставится не ближе 150 м от мейна и не ближе 400 м от другого своего радио (на малых картах 300 м). Установка мгновенная, копать не нужно. Строить можно в радиусе 150 м от радио — [Squad Wiki: Forward Operating Base](https://squad.fandom.com/wiki/Forward_Operating_Base)
- Уничтоженное радио уходит в «bleedout» на 75 с (с v4.4). Если оно истекло, команда теряет 20 тикетов. Если своё радио выкопать лопатой, оно исчезает сразу и без потери тикетов. При гибели радио пропадают все tech structures (HAB, ammo crate, repair station) и эмплейсменты, фортификации остаются — [Squad Wiki: Forward Operating Base](https://squad.fandom.com/wiki/Forward_Operating_Base)
- Предупреждение о качестве поиска: сводка WebSearch утверждала, что «ammo cap was raised to 2000 from 1000». В первоисточниках (вики, патчноуты 2024–2026) этого не нашлось, считаем недостоверным.

### Inferences
- Для PWP по-прежнему корректна модель «два независимых счётчика на ФОБе со стартом 0/0». Лимит 20 000 на тип на практике почти не достигается: грузовик возит 2000–3000.
- Реальный ограничитель — не лимит ФОБа, а число рейсов логистики.

### Gaps
- Текущий лимит хранения ФОБа в 2025–2026: прямого подтверждения цифры 20 000 из свежего источника нет.

## 2. Сколько везёт логистика и как разгружается

### Takeaway
У машины один общий запас, который водитель делит между CP и AP как хочет. Конвенциональный грузовик — 3000 (некоторые 2000), технический логистический — 1400, UH-60M — 1000, Mi-8/Mi-17/MRH-90/Z-8 — 1500. Загрузка и выгрузка идут через радиальное меню взаимодействия с машиной (F): нажать и держать кнопку. Машина должна стоять и находиться в радиусе ФОБа (150 м, «синий круг»). Подъезжать к самому радио не нужно.

### Cited Findings
- «A conventional army logistics truck … can carry a combined 3000 supply points, and a logistics technical can carry a total of 1400 supply points. A UH-60M helicopter can carry 1000 supply points and a Mi-8 helicopter can carry 1500 points». Пример: 3000 CP + 0 AP или 600 CP + 2400 AP — [Squad Wiki: Logistic System](https://squad.fandom.com/wiki/Logistic_System) (правка 2026-02-10)
- Mi-8, Mi-17, MRH-90 и Z-8 возят до 1500, UH-60M — 1000 — [Squad Wiki: Mi-8](https://squad.fandom.com/wiki/Mi-8) (2025-09-19); [Squad Wiki: UH-60M](https://squad.fandom.com/wiki/UH-60M) (2025-04-16)
- CTM-131 Logistics (PLA): «3000 Ammo or Supply points, depending how it will be loaded» — [Squad Wiki: CTM131](https://squad.fandom.com/wiki/CTM131)
- v8.2 (2024-12-02): «Reduced total supply capacity from 3000 to 2000 on the TLF BMC logistics truck» — [Squad v8.2 Release Notes (Steam)](https://steamstore-a.akamaihd.net/news/externalpost/steam_community_announcements/1784506359151949)
- **Устарело:** в v10 (2018) грузовик возил «combined 2000 resources», техничка — 1000. Тогда же появился свободный выбор пропорции и выгрузка ЛКМ/загрузка ПКМ — [Squad Wiki: WP - Update to v10](https://squad.fandom.com/wiki/WP_-_Update_to_v10). Сейчас ёмкости выше (3000/1400).
- Машина появляется с половиной CP и половиной AP. Чтобы взять другую пропорцию, лишнее сначала выгружают — [Squad Wiki: Logistic System](https://squad.fandom.com/wiki/Logistic_System)
- Грузить и выгружать может любой союзник в машине или рядом с ней, через радиальное меню (держать F, затем зажать ЛКМ на кнопке). Несколько игроков делают это быстрее одного. Кнопки по часовой стрелке: Rearm, Load Constr., Unload Constr., Unload Ammo, Load Ammo, Switch to Crewman. Кнопки краснеют, если запас полон или пуст, если машина едет слишком быстро, а также вне радиуса ФОБа или мейна («No Supply Drop-Point nearby») — [Squad Wiki: Logistic System](https://squad.fandom.com/wiki/Logistic_System)
- Признак того, что машина в радиусе: в левом верхнем углу видны счётчики CP/AP ФОБа. Радиус можно включить на карте — [Squad Wiki: Logistic System](https://squad.fandom.com/wiki/Logistic_System). Мнение сообщества: выгружать можно в любом месте внутри синего круга — [r/joinsquad, 2022 (через redlib)](https://redlib.ssps.io/r/joinsquad/comments/syff7d/130hs_in_squad_and_embarrassed_to_ask/hxxrpwh/?context=3)
- Источники снабжения: мейн (у repair station) или другой ФОБ. С ФОБа можно забрать ресурсы и перевезти на другой. Многие нелогистические машины возят немного ammo, например 300 AP у вариантов CTM-131 — [Squad Wiki: Logistic System](https://squad.fandom.com/wiki/Logistic_System); [Squad Wiki: CTM131](https://squad.fandom.com/wiki/CTM131)
- Ammo Bag стрелка — 100 AP — [Squad Wiki: Ammo Bag](https://squad.fandom.com/wiki/Ammo_Bag)
- v8.0 (2024-06-10): у бронированных конвенциональных юнитов убраны вертолёты (у VDV вертолёт остался, но с задержкой 30 мин). Причина — «the lack of air-mobile logistics». M113A3 стал логистикой у Armored/Mechanized — [Squad v8.0 Release Notes (Steam)](https://steamstore-a.akamaihd.net/news/externalpost/steam_community_announcements/5746109972564419051)
- v10.3 (2026-02-17): у PLA появился новый логистический вариант для мест, «inaccessible to standard logistics trucks», и вертолёт Z-9A как транспортно-логистическая платформа, которая может доставлять радио ФОБа — [Squad 10.3 Patch Notes (Steam)](https://steamstore-a.akamaihd.net/news/externalpost/steam_community_announcements/1824644522848347)
- v10.6 HOTAS-бета: «You can not bind joystick buttons to load and unload supplies yet». Значит, у вертолётов загрузка и выгрузка идут через то же действие «load/unload supplies», а не через сброс ящиков — [Experimental Helicopter Features (Steam)](https://steamstore-a.akamaihd.net/news/externalpost/steam_community_announcements/1845383656383367)

### Inferences
- Модель «один бак у машины, водитель выбирает пропорцию CP/AP, перелив происходит в зоне ФОБа на стоянке, удержанием кнопки» — актуальная механика Squad. Перевозка от ФОБа к ФОБу тоже работает.
- Скорость перелива зависит от числа игроков, которые держат кнопку (по вики). Точная скорость в точках в секунду не найдена.

### Gaps
- Скорость загрузки и выгрузки (точек в секунду или время полного бака) нигде не опубликована.
- Нет актуальной таблицы ёмкостей по каждой машине 2025–2026 (КрАЗ, Lynx, M113A3, MT-LB-логи). Инфокарточки вики — картинки.

## 3. Физические ящики снабжения (supply crates)

### Takeaway
В ванильном Squad (по патчам января 2024 — ноября 2026) физических ящиков снабжения, которые выгружают или сбрасывают, нет. Снабжение передаётся «числами» между машиной и ФОБом. OWI в 2024 году переписала бэкенд ресурсов (Generic Resource System), на котором возможны уничтожаемые ящики, но в патчах это как механика не вышло (на июнь 2024 — инструмент для моддеров).

### Cited Findings
- Dev Blog от 2024-06-07 (Virus.exe): «Generic Resource System … a rework of the backend for our logistics mechanics… enabling us (and modders too!) to create things like physical supply crates that could be dropped from vehicles and could be destroyed by the enemy, or a separate team-wide resource for Commander». Приложена гифка «Resource Crates Destruction» — [Dev Blog - Meet the SQUAD #1 - Virus.exe (Steam)](https://steamstore-a.akamaihd.net/news/externalpost/steam_community_announcements/5746109972553449661)
- По всем анонсам Steam 2024–2026 поиск «supply crate / resource crate / supply drop / construction crate» нашёл только этот дев-блог. Слово «crate» в патчах встречается лишь как Ammo Crate (FOB-структура) — [Steam News API, app 393380](https://api.steampowered.com/ISteamNews/GetNewsForApp/v2/?appid=393380&count=150&maxlength=0&feeds=steam_community_announcements)
- Ammo Bag (100 AP) — ближайший аналог переносного «ящика» у пехоты — [Squad Wiki: Ammo Bag](https://squad.fandom.com/wiki/Ammo_Bag)

### Inferences
- Если в PWP нужны ящики, это расширение сверх Squad. Для «паритета со Squad» достаточно перелива между машиной и ФОБом.

### Gaps
- Не проверялось, есть ли ящики в популярных модах (Squad Workshop). Мод-сцена вне задачи.

## 4. Стоимость построек и из какого пула

### Takeaway
Постройка всегда стоит только construction. Ammo тратится при использовании: пополнение у ящика, перезарядка эмплейсмента, rearm техники у repair station. Ремонт техники у repair station тратит construction. Само радио ресурсов не стоит. По вики: HAB 500 CP (хайдаут нерегулярных — 100), Repair Station 500 (у Insurgents 300), Ammo Crate 100. Мешки 25 или 10 (в зависимости от фракции), колючая проволока 15 или 10. HMG/AGL-тренога 200 CP, HMG-бункер 350, TOW/Milan 600 CP, миномёт 300 CP, ZU-23 400 CP.

### Cited Findings
- Таблица Deployables (Combined Arms, правка 2026-02-10), в формате CP / колонка ammo / лимит на ФОБ — [Squad Wiki: Deployables](https://squad.fandom.com/wiki/Deployables):
  - Spawn Bunker (HAB) — 500 / N/A / 1; хайдаут (нерегулярные) — 100 / N/A / 1 или 2
  - Repair Station — 500 / N/A / 1 (вариант 300)
  - Ammo Crate — 100 / N/A / без лимита
  - Camouflage Wall и Lean-To — 50, Canopy — 100; Hedgehog — 20
  - HESCO Bunker — 150 / лимит 4; HESCO Wall — 150; HESCO Block — 50; Observation Tower — 600 / 2 (вариант 300 / 4); Indirect Fire Shelter — 300 / 3; Hull-down Position — 200 / 2; Tire Fire — 100 / 2; Oil Barrels — 60; Trench Wall и Dirt-Filled Ammo Boxes — 50
  - Sandbags (Line, Pillbox, Crescent) — 25 (у части фракций 10); Razor Wire — 15 (или 10); Ladder — 25 / 5
  - MK19 AGL Tripod — 200 / 50 / 2; M2A1 HMG Tripod — 200 / 50 / 2; M2A1 HMG Bunker — 350 / 50 / 2; BGM-71 TOW и F2 Milan — 600 / 500 / 1; L16A2 и M252 Mortar — 300 / 25 / 2
- Значение ammo-колонки у эмплейсментов: «Emplacements will start empty and unloaded upon finishing construction… upon entering, the player will start the reload cycle provided there is enough ammunition point from the FOB to draw upon». Это ammo с ФОБа на перезарядку, а не цена постройки — [Squad Wiki: Deployables](https://squad.fandom.com/wiki/Deployables). Для миномёта: 25 AP за магазин HE или дыма — [Squad Wiki: Mortar](https://squad.fandom.com/wiki/Mortar)
- HAB: 500 CP у конвенциональных, 100 у хайдаута. Один на ФОБ, кроме Insurgents (2) и Support/Logistics-юнитов (2, с v7.2). Активируется через 30 с после постройки — [Squad Wiki: Spawn Bunker](https://squad.fandom.com/wiki/Spawn_Bunker) (2025-07-28)
- Repair Station: 500 CP (у Insurgents 300), одна на ФОБ. Ремонт тратит construction, rearm тратит ammo. «Each construction point will repair 10 vehicle damage per second». Когда CP или AP кончаются, ремонт или rearm останавливается — [Squad Wiki: Repair Station](https://squad.fandom.com/wiki/Repair_Station) (2025-01-22)
- Ammo Crate: 100 CP, без лимита. Rearm и смена кита списывают AP с ФОБа. Цена смены кита равна цене его полного пополнения (пример: 212 AP) — [Squad Wiki: Ammo Crate](https://squad.fandom.com/wiki/Ammo_Crate)
- Цены rearm у ящика (таблица «as of alpha 13», **может быть устаревшей**): бинт 5, магазин винтовки 2, граната 10, LAT 30–35, HAT 50–90, Demo 50, мина 35, IED 100, мешок пехоты 25, ралли 50, Ammo Bag 100 — [Squad Wiki: Ammo Crate](https://squad.fandom.com/wiki/Ammo_Crate)
- Только радио не копается: «Except for the Radio Hub, all objects need to be shoveled». Отмена недостроенного возвращает ресурсы (исправлено в v9.0: «unfinished FOB deployables were not refunding some of the resources») — [Squad Wiki: Deployables](https://squad.fandom.com/wiki/Deployables); [Squad 9.0 Patch Notes (Steam)](https://steamstore-a.akamaihd.net/news/externalpost/steam_community_announcements/1809235871756104)
- **Устарело:** ZU-23 (v10, 2018) — 400 CP, лимит 1, «100 ammo points to reload» — [Squad Wiki: WP - Update to v10](https://squad.fandom.com/wiki/WP_-_Update_to_v10). В v8.2 у RGF Light Infantry и Support лимит ZU-23 поднят до 2 — [v8.2 (Steam)](https://steamstore-a.akamaihd.net/news/externalpost/steam_community_announcements/1784506359151949)
- Лимиты зависят от юнита: с v8.0 конвенциональный Support — до 6 бункеров и 4 вышек, остальные — 4 и 2 — [Squad v8.0 Release Notes (Steam)](https://steamstore-a.akamaihd.net/news/externalpost/steam_community_announcements/5746109972564419051)

### Inferences
- Чистое разделение: постройка тратит Construction; стрельба и пополнение (ящик, эмплейсмент, rearm техники) тратят Ammo; ремонт техники тратит Construction.

### Gaps
- Цены новых эмплейсментов 2025–2026 (Stugna-P, AGS-17, SPG-9, ZiS-3, HJ-8) в таблице не проверены. Вики-таблица может отставать от патча.
- Таблица цен rearm у ящика помечена «alpha 13» и может быть устаревшей.

## 5. Нужны ли эмплейсментам ammo-очки для перезарядки

### Takeaway
Да. Эмплейсмент после постройки пустой. Перезарядка списывает AP со «своего» ФОБа: HMG и AGL — 50, TOW и Milan — 500, миномёт — 25 за магазин. Без AP на ФОБе стрелять нечем.

### Cited Findings
- «Emplacements will start empty and unloaded… reload cycle provided there is enough ammunition point from the FOB» — [Squad Wiki: Deployables](https://squad.fandom.com/wiki/Deployables)
- Миномёт: 25 AP за магазин HE или дыма — [Squad Wiki: Mortar](https://squad.fandom.com/wiki/Mortar)
- v10.0 (2025-11-10): Stugna-P может перезаряжать любой солдат, взаимодействуя с пусковой — [Squad 10.0 Patch notes (Steam)](https://steamstore-a.akamaihd.net/news/externalpost/steam_community_announcements/1815580768405314)

### Inferences
- Для PWP: эмплейсменты брать ammo из пула «Патроны» ФОБа за каждую перезарядку, а не за постройку.

### Gaps
- Не подтверждено, что ammo-колонка в таблице означает цену одного цикла перезарядки, а не, например, полный боезапас. Формулировка вики подразумевает перезарядку.

## 6. Изменения системы снабжения в 2024–2026

### Takeaway
Базовая система (два пула, бак у машины, перелив в зоне ФОБа) с 2024 по ноябрь 2026 не перерабатывалась. Были точечные изменения: ёмкость отдельных машин, лимиты по юнитам, попытка в 10.6 встроить ammo crate в HAB (откачена в 10.6.3), исправление возврата ресурсов в 9.0 и переписанный бэкенд ресурсов.

### Cited Findings
- 7.2 (2024-03-12): юниты (battlegroups) с разными наборами техники и эмплейсментов ФОБа; у Support и Logistics второй HAB — [Squad 7.2 Release Notes (Steam)](https://steamstore-a.akamaihd.net/news/externalpost/steam_community_announcements/5679673637671132649); [Squad Wiki: Spawn Bunker](https://squad.fandom.com/wiki/Spawn_Bunker)
- 8.0 (2024-06-10): у Armored убраны вертолёты (логистика по воздуху); новые лимиты бункеров и вышек; M113A3 стал логистикой — [v8.0 (Steam)](https://steamstore-a.akamaihd.net/news/externalpost/steam_community_announcements/5746109972564419051)
- 8.0.1 (2024-06-24): у одного оружия цена выстрела поднята с 30 до 50 AP («Increased the cost of ammo cost from 30 to 50 ammo points per round»; контекст в выборке обрезан) — [Squad 8.0.1 Hotfix (Steam)](https://steamstore-a.akamaihd.net/news/externalpost/steam_community_announcements/5759622039991504590)
- 8.1 (2024-09-23): исправлен счётчик ammo/build у машины, который показывал 0 во время загрузки — [v8.1 Hired Guns (Steam)](https://steamstore-a.akamaihd.net/news/externalpost/steam_community_announcements/6341720536517969039)
- 8.2 (2024-12-02): у TLF BMC ёмкость снижена с 3000 до 2000. В режиме Seed не больше 5 штук мешков, ammobox и стен на ФОБ. Радио ФОБа слышно на 50 м — [v8.2 (Steam)](https://steamstore-a.akamaihd.net/news/externalpost/steam_community_announcements/1784506359151949)
- 9.0 (2025-09-02): недостроенные deployables снова возвращают ресурсы. Squad Leader носит до 3 ралли, rearm — 30 AP — [Squad 9.0 Patch Notes (Steam)](https://steamstore-a.akamaihd.net/news/externalpost/steam_community_announcements/1809235871756104)
- 10.0 (2025-11-10): у AFU Support (148-я арт. бригада) упор на ФОБы, «extra logistics vehicles». Новая логистика — КрАЗ-6322 — [Squad 10.0 Patch notes (Steam)](https://steamstore-a.akamaihd.net/news/externalpost/steam_community_announcements/1815580768405314)
- 10.3 (2026-02-17): у PLA новый логистический вариант и Z-9A — [10.3 (Steam)](https://steamstore-a.akamaihd.net/news/externalpost/steam_community_announcements/1824644522848347)
- 10.6 (2026-10-01): «HABs will now automatically include an Ammo Crate inside, allowing for easier resupply without additional shoveling». В «Стычку» (Skirmish) добавлены логистика и HMG-эмплейсменты — [Squad Update 10.6 (Steam)](https://steamstore-a.akamaihd.net/news/externalpost/steam_community_announcements/1845383656383372)
- 10.6.1–10.6.2: правки встроенного ящика (переезд внутрь HAB, удаление вместе с HAB, метки) — [10.6.1 (Steam)](https://steamstore-a.akamaihd.net/news/externalpost/steam_community_announcements/1846018067927017); [10.6.2 (Steam)](https://steamstore-a.akamaihd.net/news/externalpost/steam_community_announcements/1846651706678820)
- **10.6.3 (2026-10-22), действует сейчас:** «The HAB has been reverted to its pre-10.6 behavior, and no longer comes with a pre-built ammo crate upon construction» — [Squad Hotfix 10.6.3 (Steam)](https://steamstore-a.akamaihd.net/news/externalpost/steam_community_announcements/1847286114033734)
- 2024-06-07: Generic Resource System, бэкенд ресурсов переписан и готов к физическим ящикам и ресурсу командира (см. раздел 3) — [Dev Blog Virus.exe (Steam)](https://steamstore-a.akamaihd.net/news/externalpost/steam_community_announcements/5746109972553449661)
- 10.7 (2026-11-03) и хотфиксы 10.6.x не трогали снабжение, кроме HAB — по выборке [Steam News API](https://api.steampowered.com/ISteamNews/GetNewsForApp/v2/?appid=393380&count=150&maxlength=0&feeds=steam_community_announcements)

### Inferences
- На ноябрь 2026 Ammo Crate снова строится отдельно (100 CP), HAB — отдельно (500 CP).

### Gaps
- Правок Squad вне Steam-анонсов (например, только на joinsquad.com) нет в выборке. Сводки поиска о «ammo cap 1000→2000» и «60-секундном bleedout радио (wiki v21)» в первоисточниках не подтвердились, отброшены.
