# Управление кланом: роли, права, админ — план (05.12.2026)

**Состояние (05.12):** этапы 1–7 из §5.6 сделаны в ветке `claude/party-clans-2a5ac2`; в игре и на снимках не
проверено — `docs/TEST_CHECKLIST.md` раздел AW. Отклонение от плана: меню бойца — ряд кнопок под составом (не ПКМ).

Просьба владельца: «нормальный путь, как управлять кланом: админу, владельцу и т. д., заместитель клана и ещё что-то
в клане». Это надстройка над готовым `docs/SOCIAL_PLAN.md` §2 и §6 (кланы, Соц-1/Соц-2). Код здесь не пишется — только
решения и порядок работ. Правила проекта (`AGENTS.md`): логика с правами — в `pwp-logic` с тестами, GUI вместо команд,
тексты — ключи lang в трёх языках, админ-действия — через `AdminAction`, данные не удаляем.

Кратко: лестница **Глава → Заместитель → Офицер → Боец** (+ «Новобранец» как вычисляемая метка первых суток), одно
правило прав `ClanPermissions` в pwp-logic (его читают core, мод и экран — как `SquadColumn`), заморозка и разбор
спорного клана модератором, автопередача главы после 30 дней тишины, MOTD, журнал для офицеров, политика набора из трёх
значений. Схема core расширяется только добавлением колонок и таблиц.

---

## 0. Что есть сейчас (по коду)

### 0.1 Роли и права

Роли: `ClanRules.Role` = `MEMBER < OFFICER < LEADER` (`pwp-logic/src/progress/java/com/pwp/api/social/ClanRules.java`),
в БД — `clan_members.role VARCHAR(8)` (`LEADER`/`OFFICER`/`MEMBER`; `Role.of` неизвестное читает как `MEMBER`), глава
дублируется в `clans.leader_uuid`. Право решает `ClanRules.deny(Action, actor, target)`; ту же функцию зовут core
(`ClanRepository`) и мод (кнопки по роли — но через булевы `officer()/leader()` в `ClientClan`, а не через неё).

| Действие | Глава | Офицер | Боец | Где проверяется |
|---|---|---|---|---|
| Пригласить, принять/отклонить заявку (`INVITE`) | да | да | нет | `ClanRepository.invite/answer` |
| Исключить бойца (`KICK`) | да | да | нет | `ClanRules.deny` |
| Исключить офицера | да | нет | нет | то же |
| Главу исключить | нельзя (`kick_leader`) | | | |
| Повысить бойца до офицера (`PROMOTE`), лимит офицеров от уровня клана (`ClanLevels.officers`: 2 + за 3/5/7 ур., не больше `clan.maxOfficers`=5) | да | нет | нет | `ClanRepository.member` |
| Понизить офицера (`DEMOTE`) | да | нет | нет | то же |
| Передать главу (`TRANSFER`; бывший глава становится офицером) | да | нет | нет | то же |
| Описание, «набор открыт» (`EDIT`), цвет тега (`/clans/color`, тоже `EDIT`) | да | нет | нет | `edit`, `setColor` |
| Заявка на переименование (`RENAME`, раз в 30 дней, решает модератор) | да | нет | нет | `rename`, `decideRename` |
| Распустить (`DISBAND`) | да | нет | нет | `disband` |
| Выйти (`LEAVE`) | нет, пока есть другие (`leader_leave`); один — клан распускается | да | да | `leave` |
| Вызвать клан на бой / ответить на вызов | да | да | нет | `ChallengeRules` (`atLeast(OFFICER)`) |
| Заявить клан в турнир | да | да | нет | `TournamentRules.registerDeny` (`not_officer`) |
| Привязать/отвязать канал Discord | **только глава** | нет | нет | `ClanDiscord.link/unlink` (`== LEADER`) |
| Писать в чат клана | все (мута внутри клана нет; общий `/pwpmute` через `ChatGuard`) | | | `ClanRepository.chat` |

Лимиты: до `clan.maxMembers` (50) бойцов, места растут с уровнем (`ClanLevels.slots`: 20 + 5 за уровень), офицеры по
уровню. Кулдаун после выхода/исключения — 24 ч (`clan_cooldowns`).

### 0.2 Данные и поток

- core: таблицы `clans` (+`xp`, `elo`, `tag_color`, `pending_*`, `disbanded`), `clan_members`, `clan_requests`
  (`kind` invite/apply), `clan_cooldowns`, `clan_points`, `clan_chat` (`source` ''/`ds`/`sys`), `clan_history`,
  `clan_discord`, `clan_challenges` — `SocialSchema` (`CREATE TABLE IF NOT EXISTS` + список `migrations()`:
  `ALTER … ADD COLUMN`, повтор «колонка есть» пропускается), `core-service/sql/migration_add_clans.sql`.
- **Журнал уже есть:** `clan_history(clan_id, kind, actor, target, detail, created_at)`; `actor`/`target` — **ники** (не
  uuid, `VARCHAR(32)`); `ClanRepository.history(...)` пишет и системную строку в `clan_chat`, если вид в
  `SYSTEM_LINES`. Текст события — `ClanFeedText` (`pwp_core.clan.feed.<вид>` с `%1$s` кто, `%2$s` кого, `%3$s` число).
  Показывается последние 20 (`feed(c, clanId, 20)`) во вкладке «Прогресс»; Discord-бот берёт `historyFeed`.
- Эндпоинты `/api/v1/clans/*` — `ClanController`, только игровые серверы по ключу (`AccessPolicy.SERVER_ONLY`,
  правило `(GET|POST) /api/v1/clans(/.*)?`): me, list, tags/tag-info, create, invite, apply, answer, member
  (`kick|promote|demote|transfer`), leave, disband, edit, rename, chat, chat-feed, color, challenge(+answer/start),
  discord/*, card/{tag}. Админ: `GET /api/v1/admin/clans/renames`, `POST /api/v1/admin/clans/{id}/rename`
  `{approve, by}`, `POST /api/v1/admin/clans/disband` `{tag, by}`; публично `/api/v1/public/clans`, `/public/clan/{tag}`.
- Мод: `ClanService` (pwp-core `coreserver/social`; `ACTIONS` — белый список; `INFO` — клан игрока онлайн; опрос ленты
  раз в 3 с), `ClanData` (пакеты `Create/Invite/Apply/Answer/Member/Leave/Disband/Edit/Rename/Chat/Color/Challenge*`,
  тип данных `clan`/`clanList`), `ClientClan` (`State`, `Clan.leader()/officer()`), `PWPClanScreen` (вкладки Состав,
  Чат, Прогресс, Вызовы, Заявки (офицер+), Настройки (глава), Кланы, Создать), карточка «Клан» в «Меню PWP» →
  «Сообщество» (`CoreHubEntries`), фолбэк-команды `ClanCommands` (`/clan create|invite|apply|leave`, `/cc`).
  Опасные кнопки — «второй щелчок за 3 с» (`PWPClanScreen.confirm`).
- Админ: **в игре админ-карточки кланов нет** (карточка «Настройки сообщества» `social_cfg`, ADMIN+, правит лишь числа
  `SocialConfig`: места, офицеры, кулдауны и т. п.). Переименования и роспуск по тегу — только веб-модерация
  `core-service/src/main/resources/site/admin.html` (раздел «Кланы»: список переименований + «Распустить по тегу»,
  `by: modName()`), в `AdminAudit` игры эти действия не попадают. `AdminAction.run(player, action, details, level, call)`
  умеет уровень `MODERATOR` (так сделан судья турнира), `PwpPermissions.has(player, AccessLevel)`.
- Чего нет: заместителя, мута в клановом чате, MOTD, журнала сверх 20 строк, политики набора кроме «открыт/закрыт»,
  минимального уровня для вступления, текста в заявке, заморозки, исключения/смены главы модератором, автопередачи
  главы, цвета тега для не-главы, различия «прав офицера» и «прав замов» (по сути два уровня власти + боец).

### 0.3 Что делают другие (чтобы взять разумный минимум)

| Источник | Лестница |
|---|---|
| Squad (кланы — внешние: теги, Discord) | рангов клана в игре нет; власть — роли на сервере Discord; свои названия рангов — как у всех сообществ |
| Hell Let Loose / Battlefield (платуны, клан-теги) | лидер + офицеры/модераторы, остальные участники; приглашать/исключать, цвет и описание — лидер |
| CS2/FACEIT/ESEA-команды | владелец, администратор/менеджер, участник; передача владения, запасные |
| MMO-гильдии (WoW, Albion, EVE) | мастер, офицеры (2–5 уровней), участники, новички; настраиваемые права и названия рангов, «неактивный мастер → автопередача» |

Вывод: трёх-четырёх фиксированных ступеней хватает; **настраиваемые права по рангам** и **собственные названия**
для малого сообщества — «настройки ради настроек» (вместо них — одна таблица прав в коде, видная игроку в подсказках).
Из MMO берём автопередачу неактивному главе и вычисляемого новичка.

---

## 1. Роли внутри клана

### 1.1 Лестница

| Роль | Код в БД | Название (lang `pwp_core.clan.role.*`) | Смысл |
|---|---|---|---|
| Глава | `LEADER` | Глава (`leader`) | один; владеет кланом, решает роспуск и передачу |
| Заместитель | `DEPUTY` (новая) | Заместитель (`deputy`) | правая рука: ведёт клан, пока главы нет; меняет настройки и офицеров |
| Офицер | `OFFICER` | Офицер (`officer`) | набор, дисциплина бойцов, вызовы и турниры |
| Боец | `MEMBER` | Боец (`member`) | рядовой участник |
| Новобранец | — (не хранится) | Новобранец (`recruit`) | **метка**, а не роль: боец, вступивший менее 24 ч назад |

Новобранец: `ClanRules.isRecruit(joinedAt, now)` (константа `RECRUIT_MS = 24 ч`, настройки нет). Что даёт метка:
значок «нов.» у ника в списке состава, **нельзя ставить в состав вызова/турнира** (защита от «подсадных» перед боем —
сейчас от этого защищает только заморозка состава в идущем турнире) и нельзя быть целью `PROMOTE`. Больше ничего: не
режем чат и приглашения — малому клану это вредит. В БД роль остаётся `MEMBER`, миграция не нужна.

Совместимость: `role VARCHAR(8)` вмещает `DEPUTY`; `Role.of` старого мода/сайта прочитает неизвестное как `MEMBER`
(безопасная деградация); порядок enum `MEMBER, OFFICER, DEPUTY, LEADER` оставляет `atLeast(OFFICER)` истинным и для
заместителя — вызовы, турниры и «заявки» работают у него без правок кода. Роли в БД не конвертируем.

### 1.2 Таблица прав

Обозначения: ✓ — да; (цель ниже) — только над ролью ниже своей; «—» — нет. Код действий — `ClanRules.Action`
(новые выделены **жирным**).

| Действие | Глава | Заместитель | Офицер | Боец |
|---|---|---|---|---|
| Пригласить, принять/отклонить заявку (`INVITE`) | ✓ | ✓ | ✓ | — |
| Исключить (`KICK`) | ✓ (цель ниже) | ✓ (цель ниже: офицера и бойца) | ✓ (только бойца) | — |
| Повысить (`PROMOTE`) | ✓: боец→офицер, офицер→заместитель | ✓: боец→офицер | — | — |
| Понизить (`DEMOTE`) | ✓: заместитель→офицер, офицер→боец | ✓: офицер→боец | — | — |
| Передать главу (`TRANSFER`) | ✓ (любому, кроме новобранца) | — | — | — |
| Описание клана, политика набора, мин. уровень, цвет тега (`EDIT`, **`SET_POLICY`**, **`SET_COLOR`**) | ✓ | ✓ | — | — |
| MOTD — объявление при входе (**`SET_MOTD`**) | ✓ | ✓ | ✓ | — |
| Заявка на переименование (`RENAME`) | ✓ | — | — | — |
| Распустить (`DISBAND`) | ✓ | — | — | — |
| Вызвать клан, ответить на вызов (`ChallengeRules`) | ✓ | ✓ | ✓ | — |
| Заявить клан в турнир, выбрать состав (`TournamentRules`) | ✓ | ✓ | ✓ | — |
| Привязать/отвязать Discord (**`DISCORD`**) | ✓ | ✓ | — | — |
| Мут в чате клана (**`MUTE`/`UNMUTE`**: 15 мин / 1 ч / 24 ч) | ✓ (цель ниже) | ✓ (цель ниже) | ✓ (только бойца) | — |
| Читать полный журнал (**`VIEW_JOURNAL`**, до 100 записей с фильтром) | ✓ | ✓ | ✓ | краткая лента (как сейчас, 20) |
| Писать в чат клана | ✓ | ✓ | ✓ | ✓ (если не в муте) |
| Выйти (`LEAVE`) | нет, пока есть другие: сначала передать | ✓ | ✓ | ✓ |

Почему так: заместитель — полноценный второй человек (настройки и офицеры), но **не может** распустить, переименовать,
исключить главу и передать главенство — необратимое остаётся у главы. Офицер — рабочий набора и порядка. Привязка
Discord отдана заместителю: канал связывает тот, кто вообще сидит в Discord (требование «у автора привязан Discord
к PWP» остаётся, `ClanDiscord`).

### 1.3 Общие правила

1. **Нельзя трогать равного или старшего.** Любое действие над бойцом (`KICK`, `PROMOTE`, `DEMOTE`, `MUTE`) допустимо,
   только если роль цели **строго ниже** роли действующего (`actor.ordinal() > target.ordinal()`); повысить можно только
   до роли **строго ниже своей** (глава — до заместителя, заместитель — до офицера). Одно правило вместо набора
   `if`: `ClanPermissions.deny`.
2. **Лимиты ступеней** (новое поле `ClanLevels.deputies`): заместителей **1** на уровнях клана 1–5, **2** с 6-го; предел
   в настройках `clan.maxDeputies` (по умолчанию 2, 0–5; 0 — заместителей нет). Офицеров — как сейчас
   (`ClanLevels.officers`). При выключенных уровнях клана (`clan.levels` = 0) лимит — значение настройки. Превышение —
   отказ `deputies_full`/`officers_full` (текст с числом из `maxOfficers`/`maxDeputies`, а не «(5)» зашитое в lang —
   сейчас `officers_full` содержит «5» в тексте, поправить).
3. **Главенство.**
   - Передача главы — только глава, цель — любой действующий участник старше новобранца, подтверждение «второй
     щелчок». Бывший глава становится заместителем, если есть свободный слот, иначе офицером (сейчас всегда офицер).
   - Глава не может выйти, пока есть другие (код `leader_leave` остаётся; кнопка «Выйти» у главы подсказывает
     «сначала передайте» и ведёт в меню бойца с «Сделать главой»).
   - **Автопередача** (по умолчанию включена, `clan.leaderIdleDays` = 30, 0 = выключено): если глава не заходил в игру
     (`players.last_join`, плюс `Presence` для онлайна) больше N дней, раз в час core выбирает преемника
     `ClanSuccession.pick`: наивысшая роль среди **активных** (заходили за последние 14 дней), при равенстве —
     вступивший раньше; если активных нет — клан остаётся как есть («спящий»), никого не назначаем. За 7 дней до срока
     глава и заместители получают предупреждение (`player_inbox` и тост при входе). Бывший глава становится
     **офицером**; событие `leader_auto_transfer` в журнал и системную строку чата.
   - Заместитель вместо главы не действует «автоматически» — он просто может всё, что написано в таблице.
   - Глава, которого сняли модератором, — см. §3.
4. **Кулдауны и анти-абуз** не меняются: выход/исключение — 24 ч, переименование — 30 дней; заморозка состава на время
   турнира.
5. **Отказ всегда с причиной:** `deny` возвращает код (как сейчас), экран показывает `pwp_core.clan.deny.<код>`; в меню
   недоступное действие рисуется серым с подсказкой (§4).

---

## 2. Что ещё полезно в клане

| Что | Статус | Решение |
|---|---|---|
| **MOTD / объявление** | новое | `clans.motd` (≤200). Ставят офицер+. Показывается: строкой в чат при входе (`ClanService.reload(…, greet=true)`), плашкой над составом, в карточке «Клан». Через `ChatGuard.filter` на сервере игрока; модератор может сбросить. |
| **Журнал действий** | **есть** (`clan_history`) | Не заводим вторую таблицу. Добавляем виды событий (§5.3), офицеру+ — вкладка «Журнал» с фильтром («состав», «настройки», «модерация») и 100 записями; бойцу — краткая лента как сейчас. Действия модератора пишутся тем же способом, актор — «Модерация» без ника. |
| **Политика набора + минимальный уровень** | расширение | Сейчас `recruiting` 0/1 («заявки/только приглашения»). Новое — три значения `join_policy`: **закрыт** (только приглашения) / **по заявке** (как сейчас) / **открыт** (вступление в один клик, если уровень игрока ≥ `min_join_level`, 1–50, по умолчанию 1). Колонка `recruiting` остаётся и синхронизируется (старый код и сайт). |
| **Заявка с текстом** | новое | Поле «о себе» ≤80 знаков в заявке (`clan_requests.message`), видно офицеру+ в «Заявках». Через `ChatGuard.filter`. Вопроса «от клана» не заводим (настройка ради настройки). |
| **Мут в клановом чате** | новое | `clan_mutes`; офицер+ по таблице прав; нужен, чтобы офицеры могли остановить спам, не прося модератора. Модератору мут клана доступен всегда. |
| **Отряд клана в матче** | есть частично | Бонус «вместе» (`TogetherBonus`, опыт клана ×1.5 за бойца клана в отряде) и пати уже работают; отдельный «отряд клана» не вводим — пати + клан закрывают сценарий. |
| **Казна, общие награды** | не делаем | Без денег по решению владельца; опыт и очки клана — уже есть (`ClanLevels`, задания). |

Не берём: свои названия рангов, права «по галочкам», ранги в матче, клановые склады.

---

## 3. Админ сервера: что можно сделать с любым кланом

Уровни `AccessLevel` (`pwp-logic/src/api/.../AccessLevel`): `MODERATOR` < `ADMIN` < `OWNER`. Принцип: **MODERATOR
гасит проблему быстро и обратимо, ADMIN меняет власть и сносит клан, OWNER — всё, плюс откат.**

| Действие над кланом | MODERATOR | ADMIN | OWNER | Что видит клан / запись |
|---|---|---|---|---|
| Посмотреть карточку: состав с ролями, журнал целиком, MOTD, заявки, мьюты | ✓ | ✓ | ✓ | не пишется (чтение) |
| Сбросить описание / MOTD (очистка) | ✓ | ✓ | ✓ | журнал `admin_reset_text`, глава получает сообщение с причиной |
| Сбросить цвет тега в обычный | ✓ | ✓ | ✓ | `admin_reset_color` |
| Одобрить / отклонить заявку на переименование | ✓ | ✓ | ✓ | как сейчас (`rename`/`rename_denied`) |
| Исключить участника (не главу) | ✓ | ✓ | ✓ | `admin_kick`; 24 ч кулдаун ему не ставим (не виноват клан) — ставим при нарушении по решению админа (флажок) |
| Мут/снятие мута в чате клана | ✓ | ✓ | ✓ | `mute`/`unmute` |
| **Заморозить / разморозить клан** (до решения; нельзя приглашать, принимать, писать в чат клана, вызывать, заявляться в турнир; выйти — можно; тег виден) | ✓ | ✓ | ✓ | `admin_freeze`/`admin_unfreeze`, причина обязательна, глава получает сообщение |
| Принудительное переименование (тег/имя сразу, без кулдауна) | — | ✓ | ✓ | `admin_rename` |
| Повысить/понизить любого участника, назначить роль | — | ✓ | ✓ | `admin_role` |
| **Снять главу / назначить нового** (из состава клана) | — | ✓ | ✓ | `admin_set_leader` |
| Исключить главу | — | через «назначить нового главу», затем исключить | ✓ | как выше |
| **Распустить клан** (мягко: `disbanded = 1`, данные целы, тег свободен) | — | ✓ | ✓ | `admin_disband` |
| Восстановить распущенный клан (если тег не занят; состав не возвращается, глава указывается) | — | — | ✓ | `admin_restore` |
| Правка чисел (`SocialConfig`) | — | ✓ (как сейчас, `social_cfg`) | ✓ | в аудит игры |

Требования ко всем модераторским действиям:
- В игре — **только через `AdminAction.run(player, action, details, level, call)`** (константы `clan.admin.*` в
  `AdminAction`), `details` = «`[TAG] цель, причина`»; аудит `logs/pwp-admin-audit.log` и `AdminAudit` получают и
  успехи, и отказы по правам.
- Запись в журнал клана с актором-меткой «Модерация» (ник модератора — только в аудите и веб-логе, игрокам не
  показываем), причина — в `detail` (клип 64).
- Причина обязательна (≥3 знака) для исключения, заморозки, сброса текстов, смены главы, роспуска; сервер валидирует
  (`ClanAdminRules.deny`), клиенту не доверяем.
- Уведомление главе (и заместителям) — `player_inbox` + тост (`UIToast`), с причиной. Автору заморозки не пишем.
- Новые изменения в core ставит `ClanAdminRules`/`ClanPermissions`; ссылка на модератора — `by` как у `decideRename`.
- Удаления данных нет: роспуск и заморозка — флаги; журнал и очки хранятся.

Где это делается:
1. **Игра:** новая карточка «Меню PWP» → «Админ» → **«Кланы»** (`clan_admin`, `CoreHubEntries`, видна `MODERATOR+`,
   `AdminPanel.level().atLeast(MODERATOR)`, lang `pwp_core.hub.clan_admin.title/.desc`). Кнопки сверх уровня серые с
   подсказкой «нужен ADMIN».
2. **Веб-модерация** `site/admin.html` (раздел «Кланы» уже есть): добавить поиск по тегу → карточка клана (состав с
   ролями, журнал, MOTD, заморозка) и те же действия. Вывод — `textContent`. Права в вебе — как у остальных
   `/api/v1/admin/*` (`verifyAdmin`: сессия admin/owner или ключ). **Проверить на этапе 6:** различает ли сессия core
   MODERATOR и ADMIN; если нет — в вебе доступны ADMIN-действия любой админ-сессии (веб — только для admin/owner), а
   различие по уровню соблюдает игра.
3. Бот Discord уже шлёт журнал в канал клана (`historyFeed`): модераторские виды событий в Discord **не отправляем**
   (список видов, исключённых из `DISCORD_FEED`, — `admin_*`, `mute`, `unmute`).

---

## 4. UI

Принципы: один список возможностей из правила pwp-logic (`ClanPermissions`) для кнопок, меню и подсказок — как
`SquadColumn`; никаких `if (role == LEADER)` в экране; недоступное — серым с причиной; опасное — «второй щелчок» (как
сейчас `PWPClanScreen.confirm`); UI-кит `com.pwp.coreclient.ui`, цвета `PWPTheme`.

### 4.1 Вкладки по ролям (`PWPClanScreen.tabs`)

| Вкладка | Боец | Офицер | Заместитель | Глава |
|---|---|---|---|---|
| Состав (список, меню бойца, MOTD) | ✓ (только просмотр + «Выйти») | ✓ (+ приглашение) | ✓ | ✓ |
| Чат | ✓ | ✓ (+ мут) | ✓ | ✓ |
| Прогресс (уровень, задания, лента 20) | ✓ | ✓ | ✓ | ✓ |
| Вызовы | ✓ (просмотр) | ✓ (вызвать/ответить) | ✓ | ✓ |
| Заявки (`requests`, с текстом «о себе») | — | ✓ | ✓ | ✓ |
| **Журнал** (100 записей, фильтр) | — | ✓ | ✓ | ✓ |
| Настройки: описание, MOTD, набор и мин. уровень, цвет, Discord | — | только MOTD | ✓ без переименования | ✓ (+ переименовать, распустить, передать) |
| Кланы (поиск/заявка) | ✓ | ✓ | ✓ | ✓ |

### 4.2 «Клан → Состав»

```
┌ Клан [PWP]  «Pigeo Warfare»   ур. 4   Рейтинг 1042 ─────────────── 23/35 бойцов ┐
│ [Состав] [Чат] [Прогресс] [Вызовы] [Заявки (2)] [Журнал] [Настройки] [Кланы]   │
├──────────────────────────────────────────────────────────────────────────────────┤
│ Объявление (Офицер Kot, 2 ч назад):  Сегодня 20:00 вызов на [ABC], сбор в лобби  │
├──────────────────────────────────────────────────────────────────────────────────┤
│ Ник             Роль          В сети         В клане    Матчи                    │
│ PIGEO           Глава         лобби          92 дня     310                      │
│ Rider           Заместитель   матч «Мост»    60 дней    280                      │
│ Kot             Офицер        —              40 дней    120                      │
│ Fox             Боец          лобби          12 дней    44                       │
│ Newbie   [нов.] Боец          лобби          3 ч        0     ← ПКМ              │
│                    ┌──────────────────────────┐                                  │
│                    │ Повысить до офицера      │ ← только если можно мне          │
│                    │ Понизить                 │   (серым: «Нужен заместитель»)   │
│                    │ Мут в чате клана ▸ 15м 1ч 24ч                               │
│                    │ Исключить…        (красн.)│                                  │
│                    │ Сделать главой…          │ ← только у главы                 │
│                    └──────────────────────────┘                                  │
├──────────────────────────────────────────────────────────────────────────────────┤
│ [Ник игрока .........] [Пригласить]                         [Выйти из клана]     │
└──────────────────────────────────────────────────────────────────────────────────┘
```

- Строки: ник, роль цветом (`roleColor`: глава — акцент, заместитель — золотой, офицер — зелёный, боец — серый),
  «нов.» для новобранца, «В сети» из `Presence` (core отдаёт `online`/`where`), «В клане» — дней.
- Меню: ПКМ по участнику (на клавиатуре — `Enter`/кнопка «⋯» в строке). Пункты — `ClanPermissions.menuFor(myRole,
  targetRole, ctx)`: `List<MenuItem(action, enabled, reasonCode)>`; клик → `ClanData.Member(uuid, action)` как сейчас.
  Меню на самого себя — только «Выйти».
- Нижняя строка: приглашение видно с офицера; у главы «Выйти» ведёт на подсказку «передайте главенство».

### 4.3 «Настройки» (заместитель / глава)

```
┌ Настройки клана ───────────────────────────────────────────────────┐
│ Описание   [ Играем по вечерам, тактика, Squad-стиль ............ ] │
│ Объявление [ Сегодня 20:00 вызов на [ABC] ...................... ] │  ← офицер: только это поле
│ Набор      ( ) Закрыт  (•) По заявке  ( ) Открыт   Мин. уровень [ 5 ] │
│ Цвет тега  ■ ■ ■ ■ ■ □ □ □      (открывается с уровня клана)       │
│ Discord    Канал: #pwp-clan  [Отвязать]   или [Как связать]          │
│ ────────────────────────────────────────────────────────────────── │
│ Название и тег  [PWP / Pigeo Warfare]  [Заявка на переименование]   │  ← только глава
│ [Передать главу…]                                [Распустить клан…] │  ← только глава
└─────────────────────────────────────────────────────────────────────┘
```

### 4.4 Админ-карточка «Кланы» (`clan_admin`, MODERATOR+)

```
┌ Кланы · модерация ─────────────────────────────────────────────────────────┐
│ [Поиск по тегу/имени ......] [Найти]    Вкладки: [Клан] [На модерации (3)] │
├────────────────────────────────────────────────────────────────────────────┤
│ [PWP] Pigeo Warfare · ур.4 · 23 бойца · набор: по заявке · ❄ заморожен     │
│ Глава: PIGEO (не был 12 дн.)   Описание: «Играем...»  [Сбросить текст]     │
│ Объявление: «Сегодня...»                                [Сбросить]         │
│ Состав: PIGEO Глава · Rider Заместитель · Kot Офицер · …   (клик → меню)   │
│   меню участника: Исключить… · Мут в клане · Роль ▸ (ADMIN) · Глава (ADMIN)│
│ Журнал (последние 100):  05.12 20:14  Kot исключил Fox                     │
│                          05.12 19:50  Модерация: сброшено описание — «мат» │
│ [Заморозить…] [Принудительно переименовать (ADMIN)] [Распустить (ADMIN)]   │
└────────────────────────────────────────────────────────────────────────────┘
 Кнопки сверх уровня — серые, подсказка «Нужен уровень ADMIN».
 Причина вводится в `AdminForm` (обязательное поле) перед каждым действием.
```

Вкладка «На модерации» — переименования (сегодняшний `GET /api/v1/admin/clans/renames`), одобрить/отклонить.

---

## 5. Техника реализации

### 5.1 pwp-logic (общие с core: `pwp-logic/src/progress/java/com/pwp/api/social`)

Без `net.minecraft`/`netty`; Gson не нужен.

- `ClanRules.Role`: `MEMBER, OFFICER, DEPUTY, LEADER`; `Role.of` понимает `DEPUTY`; `atLeast`; вспомогательное
  `Role.below(Role)`/`labelKey()`. Новые константы: `RECRUIT_MS`, `MOTD_MAX = 200`, `JOIN_MESSAGE_MAX = 80`,
  `MIN_JOIN_LEVEL_MAX = 50`, `MUTE_CHOICES_MIN = {15, 60, 1440}`, `JOURNAL_MAX = 100`.
- `ClanRules.Action` + `SET_MOTD, SET_POLICY, SET_COLOR, MUTE, UNMUTE, DISCORD, VIEW_JOURNAL`.
  `ClanRules.deny(Action, actor, target)` остаётся точкой входа и **делегирует** `ClanPermissions` (все вызывающие —
  `ClanRepository`, `ClanDiscord`, `ChallengeRules`, `TournamentRules` — не ломаются).
- **`ClanPermissions`** (новый): таблица прав в одном месте.
  - `static String deny(Action a, Role actor, Role target)` — код отказа или null (`no_rights`, `bad_target`,
    `kick_leader`, `leader_leave`, `not_member`, `outranked` — «цель не ниже вас»).
  - `static boolean allowed(...)`.
  - `static Role promotesTo(Role from)`/`demotesTo(Role from)` — следующая ступень.
  - `static String promoteDeny(Role actor, Role target, boolean recruit)` — «цель строго ниже; до роли ниже своей;
    новобранца не повышать».
  - `static List<MenuItem> menuFor(Role actor, Role target, boolean targetRecruit, Capacity cap)` —
    `record MenuItem(Action action, Role newRole, boolean enabled, String reasonCode)`; порядок: повысить, понизить, мут,
    исключить, передать главу; самому себе — пусто.
  - `static String capacityDeny(Role to, int officers, int officersMax, int deputies, int deputiesMax)` —
    `officers_full`/`deputies_full`.
- `ClanSuccession` (новый): `record Candidate(String uuid, Role role, long joinedAt, long lastSeenAt)`;
  `static boolean leaderIdle(long leaderLastSeen, long now, int idleDays)`; `static long warnAt(...)`;
  `static Optional<String> pick(List<Candidate>, long now, int activeDays)` (наивысшая роль, затем ранний `joinedAt`,
  затем uuid — детерминированно); `static boolean shouldWarn(...)`.
- `ClanAdminRules` (новый): `enum AdminAction { VIEW, RESET_TEXT, RESET_COLOR, DECIDE_RENAME, KICK, MUTE, FREEZE,
  FORCE_RENAME, SET_ROLE, SET_LEADER, DISBAND, RESTORE }`; `static AccessLevel required(AdminAction)`;
  `static String deny(AccessLevel level, AdminAction a, Role target, String reason)` — `no_permission`, `reason_required`,
  `target_leader` (модератор не трогает главу), `bad_target`. Здесь же `AccessLevel` — он в `src/api`, доступен.
- `ClanLevels.deputies(level, SocialConfig)`; `SocialConfig` — поля `clan.maxDeputies` (2, 0–5),
  `clan.leaderIdleDays` (30, 0–365; 0 выкл.), `clan.activeDays` (14, 3–90) — **три** новых поля, все в `FIELDS` + lang
  `pwp_core.social_cfg.<ключ>` и `.desc` (три языка), групповое `Group.CLAN`.
- `ClanJoinPolicy` (новый, маленький): `enum Policy {CLOSED, REQUEST, OPEN}`, `static Policy of(int stored, boolean
  recruiting)` (`stored < 0` → из `recruiting`), `static String joinDeny(Policy, int playerLevel, int minLevel, boolean
  invited)` (`closed`, `low_level_join`).

Тесты (`pwp-logic/src/test/java/com/pwp/api/social`, ~3 с):
`ClanPermissionsTest` — полная матрица actor×target×action (4×4×каждое действие, в т. ч. «нельзя трогать равного»,
повышение только до роли ниже своей, глава не может выйти, офицер кикает только бойца, заместитель не распускает и не
передаёт); `ClanPermissionsMenuTest` — меню для каждой пары ролей и новобранца, self-меню пустое; `ClanSuccessionTest` —
выбор (роль → стаж → uuid), неактивные пропускаются, нет кандидатов → пусто, пороги warn/idle, `idleDays = 0` выключено;
`ClanAdminRulesTest` — уровни (модератор не кикает главу, не распускает; admin распускает; reason обязателен);
`ClanLevelsTest` — `deputies` на границах уровней и при выключенных уровнях; `ClanJoinPolicyTest` — миграция
`stored < 0`, мин. уровень; `ClanRulesTest` (существующий) — `Role.of("DEPUTY")`, `isRecruit`, `deny` через делегат совпадает
со старыми ответами для `MEMBER/OFFICER/LEADER`; `SocialConfigTest` — новые поля в границах.

### 5.2 Схема core (только добавление; `SocialSchema.migrations()` + `core-service/sql/migration_add_clans.sql`)

| Изменение | SQL (идемпотентно через «колонка есть — пропуск») | Миграция старых данных |
|---|---|---|
| Роли | **без изменений схемы:** `role VARCHAR(8)` вмещает `DEPUTY` | `LEADER/OFFICER/MEMBER` остаются как есть |
| MOTD | `ALTER TABLE clans ADD COLUMN motd VARCHAR(200) NOT NULL DEFAULT ''`; `motd_by VARCHAR(32) NOT NULL DEFAULT ''`; `motd_at BIGINT NOT NULL DEFAULT 0` | пусто |
| Политика набора | `ALTER TABLE clans ADD COLUMN join_policy TINYINT NOT NULL DEFAULT -1`; `min_join_level INT NOT NULL DEFAULT 1` | `-1` = «не задано, брать `recruiting`» (`ClanJoinPolicy.of`); `UPDATE` не нужен и не запускается при каждом старте. `edit` пишет и `join_policy`, и `recruiting = (policy <> CLOSED)` |
| Заморозка | `ALTER TABLE clans ADD COLUMN frozen TINYINT NOT NULL DEFAULT 0`; `frozen_reason VARCHAR(64) NOT NULL DEFAULT ''`; `frozen_at BIGINT NOT NULL DEFAULT 0` | нули |
| Автопередача | `ALTER TABLE clans ADD COLUMN leader_warned_at BIGINT NOT NULL DEFAULT 0` | нули |
| Заявка с текстом | `ALTER TABLE clan_requests ADD COLUMN message VARCHAR(80) NOT NULL DEFAULT ''` | пусто |
| Муты | `CREATE TABLE IF NOT EXISTS clan_mutes (clan_id BIGINT NOT NULL, uuid VARCHAR(36) NOT NULL, until_at BIGINT NOT NULL, by_name VARCHAR(32) NOT NULL DEFAULT '', created_at BIGINT NOT NULL, PRIMARY KEY (clan_id, uuid))` | — |
| Журнал | таблица та же; новые `kind` ≤ 24 знаков (колонка уже `VARCHAR(24)`); `actor` модератора — метка `#mod` | старые записи без изменений |
| Откат роспуска | `ClanRepository.disband` стирает `clan_members`; для `admin_restore` состав не возвращается — это принято и показано владельцу в диалоге | — |

Список видов журнала (все в `clan_history.kind`); отмечено, идёт ли и в системную строку чата (`SYSTEM_LINES`):

| kind | Событие | В чат клана (`sys`) | Новый ключ lang `pwp_core.clan.feed.<kind>` (`%1$s` кто, `%2$s` кого, `%3$s` число/причина) |
|---|---|---|---|
| `promote` (есть) | боец → офицер | да | есть |
| `promote_deputy` | офицер → заместитель | да | «%2$s — теперь заместитель главы» |
| `demote` (есть) | офицер → боец | нет | есть («больше не офицер»; в `SYSTEM_LINES` пока отсутствует — добавить) |
| `demote_officer` | заместитель → офицер | нет | «%2$s больше не заместитель» |
| `leader_auto_transfer` | автопередача по неактивности | да | «Глава %1$s давно не в игре — %2$s новый глава» |
| `motd` | новое объявление | да | «Объявление: %3$s» |
| `settings` | набор/мин. уровень/цвет | нет | «%1$s изменил настройки набора» |
| `mute`, `unmute` | мут в чате клана | нет (только в журнале офицеров) | «%1$s заглушил %2$s на %3$s мин», «%1$s снял мут с %2$s» |
| `admin_reset_text` | модератор сбросил описание/MOTD | нет | «Модерация сбросила текст клана: %3$s» |
| `admin_reset_color` | сброс цвета | нет | «Модерация сбросила цвет тега» |
| `admin_kick` | исключён модератором | да | «%2$s исключён модерацией: %3$s» |
| `admin_role` | роль назначена модерацией | да | «Модерация изменила роль %2$s» |
| `admin_set_leader` | смена главы | да | «Модерация назначила главу: %2$s» |
| `admin_freeze`, `admin_unfreeze` | заморозка | да (`freeze` — тоже: клан должен знать) | «Клан заморожен модерацией: %3$s», «Клан разморожен» |
| `admin_rename` | принудительное переименование | да | «Модерация переименовала клан: %2$s» |
| `admin_restore` | восстановление распущенного | нет (членов нет) | «Клан восстановлен модерацией» |
| `admin_disband` (есть) | роспуск | нет | есть |

Кроме добавления ключей, исключить из ленты Discord (`ClanController` `/discord/feed`) виды `admin_*`, `mute`,
`unmute`, `settings`. В `ClanFeedText` код не меняется (вид — `[a-z_]{1,24}`, все новые уложились).

### 5.3 core (`core-service`)

- `ClanRepository`: все права идут через `ClanPermissions.deny`; `member` расширяется действиями `PROMOTE`/`DEMOTE` с
  новой лестницей и `capacityDeny` (счётчик заместителей/офицеров по роли); `TRANSFER` — бывший глава становится
  заместителем (свободный слот) или офицером; `edit(uuid, description, policy, minLevel)` — права `EDIT/SET_POLICY`;
  `setMotd`, `setColor` — `SET_COLOR`; `apply(uuid, tag, message)`; `join` проверяет `ClanJoinPolicy.joinDeny` и
  `frozen` (`frozen` → `clan_frozen`); `chat` — проверка `clan_mutes` (`muted`) и заморозки.
- `ClanDiscord.link/unlink`: `== LEADER` заменить на `ClanPermissions.deny(DISCORD, role, null)` (заместитель — можно).
- `ClanChallenges`, `TournamentRepository`: без правки ролей (`atLeast(OFFICER)`), но при выборе состава — отказ для
  новобранца (`ClanRules.isRecruit`) и для замороженного клана (`clan_frozen`).
- `ClanController` (все в `AccessPolicy.SERVER_ONLY`: правило `(GET|POST) /api/v1/clans(/.*)?` уже покрывает):
  - `POST /api/v1/clans/member` — те же `action` + `mute` `{minutes}` / `unmute`;
  - `POST /api/v1/clans/motd` `{uuid, text}`;
  - `POST /api/v1/clans/edit` — добавить `policy`, `minLevel`; `POST /api/v1/clans/apply` — `message`;
  - `GET /api/v1/clans/journal/{uuid}` — до 100 записей с фильтром (офицер+, проверка роли на core);
  - `GET /api/v1/clans/me/{uuid}` — добавить поля: `role` (включая `DEPUTY`), `motd`, `motdBy`, `motdAt`, `policy`,
    `minJoinLevel`, `maxDeputies`, `frozen`, `muted` (для себя), у участника — `online/where`, `recruit`.
  - Публичные `/public/clans`, `/public/clan/{tag}`: не отдавать uuid; роли — как сейчас (теперь есть «Заместитель»);
    замороженные — с пометкой, MOTD не отдаём (внутреннее).
- Админ-эндпоинты `/api/v1/admin/clans/*` (проверка `verifyAdmin`; мод ходит по ключу, веб — по сессии; уровень
  **модератор/админ проверяет мод** `AdminAction.run`, веб — сессия admin/owner; core дополнительно проверяет
  причину и цель через `ClanAdminRules`, как требует `AGENTS.md` «проверять и на core»):
  - `GET /admin/clans/search?q=` — список; `GET /admin/clans/{id}` — карточка (состав, журнал 100, MOTD, заявки, муты);
  - `POST /admin/clans/{id}/reset-text` `{what: description|motd|both, reason, by}`; `/reset-color`;
  - `POST /admin/clans/{id}/kick` `{target, reason, by, cooldown}`; `/mute` `{target, minutes, reason, by}`;
  - `POST /admin/clans/{id}/freeze` `{frozen, reason, by}`; `/force-rename` `{tag, name, reason, by}`;
  - `POST /admin/clans/{id}/role` `{target, role, reason, by}`; `/leader` `{target, reason, by}`;
  - `POST /admin/clans/disband` (есть; добавить `reason`); `POST /admin/clans/{id}/restore` `{leader, reason, by}`.
  - **Проверить на этапе 6** `AccessPolicy`: мутирующие админ-эндпоинты кланов не в `SERVER_ONLY` (сейчас переименование
    и роспуск доступны веб-сессии admin); `AGENTS.md` требует `SERVER_ONLY` для изменений модерации — решить: оставить
    веб-доступ сессии admin/owner (как сегодня) и не расширять; новые маршруты следуют тому же правилу.
- Автопередача: `ClanSuccessionJob` в core (раз в час, где уже стартуют фоновые задачи `CoreApplication`):
  для каждого активного клана — `leaderIdle`? → `pick` → в одной транзакции смена главы, журнал
  `leader_auto_transfer`, запись `player_inbox` (старому и новому главе), `leader_warned_at` ставит предупреждение за
  7 дней. Без игроков онлайн — тоже работает (core общий).
- `AdminAudit` в core: у веб-действий — запись «модератор, клан, действие, причина» в серверный журнал (сегодня
  веб-действия кланов только в `clan_history`) — отдельная таблица не нужна, достаточно существующего журнала core.

### 5.4 Мод (pwp-core)

- `ClanData` (**новые C2S в конец канала**, record с `validate()`, `Net.Registrar`, `PROTOCOL_VERSION` не поднимаем: старый
  клиент не ломается, просто не видит новое): `Mute(uuid, minutes)`, `SetMotd(text)`, расширить существующие
  `Edit(description, recruiting)` → новый пакет `EditSettings(description, policy, minLevel)` (старый оставить
  принимающим), `Apply` + поле сообщения → `ApplyWithMessage(tag, message)`; `Member` получает действия `mute`,
  `unmute` (строка `action` уже общая). Один пакет — одно действие.
- `ClanService.ACTIONS` + `motd`, `settings`, `member`(+mute), `journal` (последний — тип данных, не пакет:
  `DataRequests.register("clanJournal", …)`). `INFO` дополнить ролью и состоянием заморозки; приветствие при входе —
  MOTD строкой в чат (не чаще раза за вход) и `UIToast`.
- Админ: C2S `ClanAdmin.*` по одному на действие (`Search`, `Open`, `ResetText`, `Kick`, `Mute`, `Freeze`, `ForceRename`,
  `SetRole`, `SetLeader`, `Disband`, `Restore`, `DecideRename`) → `AdminAction.run(player, "clan.admin.<действие>",
  details, ClanAdminRules.required(action), () -> CoreApi.adminClan…)` с проверкой `ClanAdminRules.deny` до HTTP;
  `CoreApi` получает методы под новые эндпоинты (адрес `127.0.0.1:8080`, на главном потоке не ждать:
  `ServerThread.guardedForPlayer`). Данные карточки — типы `DataRequests` `clanAdminSearch`, `clanAdminCard`.
- Клиент: `ClientClan` — поле `role` (включая `DEPUTY`) и `Clan.can(Action, targetRole)` через `ClanPermissions`
  (в pwp-core компилируется `src/progress`); `leader()/officer()` остаются как обёртки (`atLeast`). `PWPClanScreen`: меню
  участника (`ClanMemberMenu`, UI-кит `UIContextMenu`/эквивалент — проверить, есть ли в `coreclient.ui`; если нет —
  `UIButton`-список в оверлее), вкладка `JOURNAL`, раздел настроек; админ-экран `ClanAdminScreen` (+ `CoreHubEntries`:
  `"clan_admin"`, `Section.ADMIN`, видимость `AdminPanel.level().atLeast(AccessLevel.MODERATOR)`). Экраны в галерее
  `/pwpui` на фикстурах (роль × клан), без пакетов в превью.
- `ClanCommands` (фолбэк): без новых команд, кроме `/clan motd <текст>` по желанию — **не делаем** (GUI вместо команд).
- Тег и чат: `ClanService.line` не меняется; мут клана проверяет core (текст прошёл `ChatGuard.filter`).

### 5.5 Lang (три языка `en_us`/`ru_ru`/`uk_ua`, `tools/pwp_doctor.py` проверяет)

- Роли: `pwp_core.clan.role.deputy`, `.recruit`.
- Вкладки: `pwp_core.clan.tab.journal`, `pwp_core.clan.tab.settings` (есть) + подписи полей настроек:
  `pwp_core.clan.set.motd`, `.policy`, `.policy.closed`, `.policy.request`, `.policy.open`, `.min_level`, `.color`,
  `.discord`.
- Меню участника: `pwp_core.clan.member.mute`, `.unmute`, `.promote_deputy` («В заместители»), `.promote` («В офицеры»,
  есть), `.demote`, `.kick`, `.transfer`; подсказки причин: `pwp_core.clan.hint.outranked`,
  `.need_deputy`, `.need_leader`, `.recruit`.
- Отказы `pwp_core.clan.deny.*`: `deputies_full`, `outranked`, `clan_frozen`, `muted`, `low_level_join`, `closed` (есть),
  `reason_required`, `target_leader`, `no_permission`, `leader_idle`; поправить `officers_full` без зашитого «(5)»
  (число аргументом).
- Лента: ключи `pwp_core.clan.feed.<kind>` из таблицы §5.2.
- Админ-карточка: `pwp_core.hub.clan_admin.title/.desc`, `pwp_core.clan_admin.*` (поиск, действия, «Нужен уровень ADMIN»,
  подтверждения, поле причины); уведомления главе: `pwp_core.clan.inbox.frozen|reset|kicked|leader|idle_warn`.
- Настройки сообщества: `pwp_core.social_cfg.clan_maxdeputies`/`.desc`, `clan_leaderidledays`, `clan_activedays`.
- Журнал аудита игры: коды действий `clan.admin.*` (в `AdminAudit` действия — не ключи lang, но подписи в просмотре
  аудита, если они есть — в lang).

### 5.6 Этапы (один коммит на этап; от правила к UI)

| # | Коммит | Содержание | Проверка |
|---|---|---|---|
| 1 | `feat(clans): роли и права в pwp-logic` | `Role.DEPUTY`, `Action` ширится, `ClanPermissions`, `ClanSuccession`, `ClanAdminRules`, `ClanJoinPolicy`, `ClanLevels.deputies`, три поля `SocialConfig`; `ClanRules.deny` делегирует; все тесты из §5.1 | `gradlew :pwp-logic:test` (~3 с) |
| 2 | `feat(clans): схема и роли в core` | миграции колонок/таблиц §5.2, `ClanRepository` на `ClanPermissions` (лестница, лимиты, `TRANSFER` → заместитель), `ClanDiscord` (заместитель), `isRecruit` в составах вызовов/турниров, `join_policy`/`min_join_level`/`apply(message)`, MOTD, муты, заморозка; обновить `/clans/me`; тесты `core-service/src/test` (ClanRepository: лестница, лимиты, миграция роли `LEADER/OFFICER/MEMBER` без изменений, `join_policy = -1`) | `core-service/gradlew test` |
| 3 | `feat(clans): автопередача главы` | `ClanSuccessionJob`, предупреждение за 7 дней, `player_inbox`, событие `leader_auto_transfer`; тест job на фиктивном времени | то же |
| 4 | `feat(clans): управление кланом в моде` | пакеты `ClanData` (MOTD, настройки, мут, заявка с текстом), `ClanService`/`ClientClan` на `ClanPermissions`, lang (роль, меню, отказы, лента) в трёх языках | `gradlew build`, `pwp_doctor.py` |
| 5 | `feat(clans): экран клана — меню участника, журнал, настройки` | `PWPClanScreen`: вкладки по роли, ПКМ-меню (`ClanMemberMenu` из `menuFor`), MOTD-плашка, вкладка «Журнал», раздел настроек; фикстуры `/pwpui` по ролям и снимки (`UiGalleryShooter`: `ru_ru:3,en_us:3`); обновить `docs/UI_AUDIT.md` | снимки до/после, `TEST_CHECKLIST` |
| 6 | `feat(clans): админ-управление кланами` | core: админ-эндпоинты §5.3, `ClanAdminRules` на core; мод: `ClanAdmin.*` через `AdminAction.run` (MODERATOR/ADMIN), `CoreApi`, `ClanAdminScreen` + карточка `clan_admin`; веб `admin.html` — карточка клана, заморозка, действия; исключение `admin_*` из ленты Discord | тест `ClanAdmin` в core, стенд |
| 7 | `docs(clans): план, чек-лист, дорожная карта` | `docs/SOCIAL_PLAN.md` §2.3 (новая таблица ролей), `docs/ROADMAP.md` (строка «Соц-3 — управление кланом»), `docs/TEST_CHECKLIST.md` (новый раздел: роли, меню, заморозка, автопередача, MOTD, мут), `AGENTS.md` (точки входа: `ClanPermissions`, `ClanAdminRules`, `ClanSuccession`; «роль — только через `ClanPermissions`, не `== LEADER`»), `bots/` — упоминание заместителя в `/clan` карточке | `pwp_doctor.py`, чек-лист |

Порядок зависимостей: 1 → 2 → 3 (параллельно 4) → 5 → 6 → 7. Этапы 1–3 можно закрыть без клиента: тесты и стенд
(`tools\pwp-local.ps1 -Build -Start`, `gradlew` core).

---

## 6. Решения по умолчанию

Рекомендация помечена ★; «владелец обычно берёт рекомендованное». Принципы: как в актуальном Squad/игровых сообществах,
GUI вместо команд, без настроек ради настроек.

| № | Вопрос | Рекомендация ★ | Альтернатива |
|---|---|---|---|
| 1 | Лестница | ★ Глава → Заместитель → Офицер → Боец (+ метка «Новобранец») | Только Глава/Офицер/Боец (сейчас) — не хватает «второго человека» |
| 2 | Новобранец | ★ вычисляемая метка 24 ч, не роль: значок «нов.», нет состава вызова/турнира | Хранимая роль `RECRUIT` с ручным «принять в полноценные»: лишняя возня офицеров; или без новобранца |
| 3 | Названия рангов | ★ фиксированные (lang), как в MMO/FACEIT по умолчанию | Названия настраивает глава — усложняет lang, фильтр, сайт |
| 4 | Права по рангам | ★ одна таблица в коде (`ClanPermissions`) | Настраиваемые галочки — «настройки ради настроек» |
| 5 | Лимит заместителей | ★ 1 на уровнях 1–5, 2 с 6-го, предел настроек `clan.maxDeputies` = 2 | Всегда 1; или без лимита |
| 6 | Кто меняет настройки набора и описание | ★ заместитель и глава | Только глава (как сейчас) |
| 7 | MOTD | ★ офицер+ | Только заместитель+ |
| 8 | Discord-канал | ★ заместитель и глава | Только глава (как сейчас) |
| 9 | Автопередача неактивному главе | ★ включена, 30 дней, преемник — высшая роль среди активных, предупреждение за 7 дней, неактивных не назначаем | Выключена по умолчанию; или модератор решает вручную |
| 10 | Бывший глава после передачи | ★ заместитель (если слот), иначе офицер; при автопередаче — офицер | Всегда офицер (как сейчас) |
| 11 | Политика набора | ★ три значения: закрыт / по заявке / открыт + мин. уровень | Оставить «открыт/закрыт» |
| 12 | Заявка с вопросом | ★ только свободное «о себе» ≤80 | Вопрос от клана — лишнее поле |
| 13 | Журнал | ★ тот же `clan_history`, офицеру+ вкладка «Журнал» (100) | Отдельная таблица `clan_audit` — дубль |
| 14 | Мут в клановом чате | ★ офицер+ над рангом ниже, 15 мин/1 ч/24 ч | Только заместитель+; или только модераторы |
| 15 | Модератор (MODERATOR) | ★ видит, сбрасывает тексты/цвет, исключает (не главу), мутит, замораживает, решает переименование | Только смотреть и замораживать |
| 16 | Что оставить ADMIN | ★ смена главы и ролей, принудительное переименование, роспуск | Распуск и для модератора (риск необратимого) |
| 17 | OWNER | ★ плюс восстановление распущенного | То же ADMIN — и так обратимо через флаг |
| 18 | Роспуск | ★ мягкий (`disbanded = 1`, тег свободен, данные целы) — как сейчас | Жёсткое удаление — запрещено правилами (нужен «ок» владельца) |
| 19 | Веб-права | ★ веб — только сессия admin/owner, различие MODERATOR/ADMIN соблюдает игра (проверить на этапе 6, что умеет сессия core) | Завести MODERATOR-сессию в core |
| 20 | Протокол мода | ★ не поднимать `PROTOCOL_VERSION`: новые C2S в конец канала, старый клиент не ломается | Поднять до 19 для единообразия с деплоем |

### Где нужна воля владельца (не больше трёх)

1. **Автопередача главы за 30 дней тишины** — включать по умолчанию? (Рекомендация: да; это решение «чужим кланом
   управляет код», поэтому спросить; по умолчанию с предупреждением за 7 дней.)
2. **Граница MODERATOR/ADMIN в кланах**: модератору можно исключать участников, мутить, замораживать и сбрасывать
   тексты; смена главы, ролей, принудительное переименование и роспуск — только ADMIN (рекомендация). Если нужно
   «модератор не трогает составы» — урезаем до просмотра и заморозки.
3. **«Новобранец»**: метка на 24 ч с запретом в составе вызова/турнира (рекомендация) или без неё вообще (проще, но
   «подсадные» перед турниром остаются возможными вне идущего турнира).

### Риски и замечания

- Порядок enum `Role` важен: `DEPUTY` между `OFFICER` и `LEADER`; нигде нельзя сохранять `ordinal` (сейчас хранится имя).
- `ClanRepository.members()` сортирует по `ordinal` убыванию — заместитель окажется между главой и офицерами сам собой.
- Старые клиенты не знают `DEPUTY`: читают как `MEMBER` (кнопок нет, журнал не видят) — безопасно; лаунчер всё равно
  обновляет мод.
- `ClanDiscord` и `ClanController` содержат прямые проверки `== LEADER` — заменить единым `ClanPermissions.deny`
  (проверка `grep "Role.LEADER"` перед коммитом этапа 2).
- Неактивность главы считается по `players.last_join`; боты кланов не имеют (`Bots.isBot`), в автопередаче не участвуют.
- Анти-фарм: заморозка клана не отменяет начисленных очков; турнир с замороженным кланом — решает судья (`AdminAction`
  MODERATOR+), в пользу клана не автоматом.
