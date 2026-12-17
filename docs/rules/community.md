# Правила PWP: Сообщество

Чат, пати, кланы, турниры, друзья, «Баг или идея».
Общие правила (сборка, конвенции кода, «не трогать», graphify) — в корневом `AGENTS.md`; этот файл — точки
входа области. Нашёл новую точку входа — допиши сюда коротко; устаревшее удаляй.

- Чат — только через `ChatGuard.filter` (`ChatText.clean`: без `§`, управляющих и невидимых — нулевой ширины, смена
  направления, пустой Брайль; ≤ 256; фильтр `config/pwp_chat_filter.txt` + антиспам + мут); новый канал чата обязан идти
  через него. Текст одной строкой (описание/объявление клана, «о себе», обращения) — `ChatText.line`. Ванильные `/msg /tell
  /w /me /teammsg /tm` игрокам закрыты (`VanillaChatCommands`, право `CHAT_STAFF`). Своя строка, приходящая и ответом core,
  и лентой (чат клана, ЛС), — один показ через `EchoDedupe`.
- Строка не из игры (сайт, лаунчер, Discord) — только core `OffGameChat.check` (тот же `ChatText`/`ChatRate`/`ChatFilter`
  из pwp-logic `src/progress`, мут из `chat_mutes`, свой `config/pwp_chat_filter.txt` core). Маскируем на входе в PWP,
  показ не маскирует. Откуда строка — колонка `source` (`direct_messages`, `clan_chat`: site/launcher/ds), в игре —
  `ChatNet.sourceFlag` → пометка « · сайт/лаунчер». Маршруты — `OffGameChatController.register(app, префикс, uuidOf, source)`.
- Строка чата игрока — только `ChatLines.send/sendRemote` (S2C `ChatNet.Line`, сеть core v22): канал `ChatChannel`
  (номер на проводе — новые только в конец), кем автор читателю — `ChatRelation`, аватарка — `Avatar.choose`
  (pwp-logic `src/progress`; врагу в бою — нейтральная). Ввод — C2S `ChatNet.Say` → `ChatLines.say`; бой
  (все/команда/отряд) — хук `ChatLines.matchChat` = `PacketSquadChat.route` (pwp-game); пати (`ChatChannel.PARTY`, только
  лобби) — хук `ChatLines.partyChat` = `PartyService.chat` (участники в лобби, `ChatGuard`, блоки). Клиент — канал
  есть, если `ClientParty` в лобби и в пати (состояние пати сбрасывается при выходе с сервера). Системные строки — ванильные.
- Мут чата — в core (`chat_mutes`, `ChatMuteController`, срок `BanDuration`, правило `ChatMute`): выдаёт и снимает
  только действие персонала «mute»/«unmute» (`CoreStaffActions`; `/pwpmute` и «Мут чата» F6 идут в него же);
  серверы узнают о мутах опросом `ban-check` (`BanEnforcer` → `ChatGuard.syncFromCore`).
- Профиль игрока в игре — режим `SocialHubScreen.profile(...)` (из «Сообщества» — «Профиль», из чата — клик по нику
  → клиентская команда `/pwpplayer <uuid> <ник>`); данные — `DataRequests` `playerProfile` (`PlayerProfiles` →
  core `GET /player/{uuid}/public`, только публичный вид). Сайт и лаунчер — поле `avatar` и `GET /patch/<значок>.png`
  (PNG кладёт сборка core из текстур мода).
- Пати, кланы, турниры — `docs/SOCIAL_PLAN.md`. Пати: правила `PartyBook`/`PartyRules`, снимок `PartyJson` (pwp-logic
  `src/progress`); книга одна — core `PartyHub` (таблица `party_state`, место APP — «в сети вне игры»), лобби
  `PartyService` — зеркало из опроса core (действия — в core; core недоступен — последнее зеркало; файл
  `lobby_parties.json` в матчи), кабинет и лаунчер — `PartyController.personal(app, префикс, uuidOf)`; матч
  `PartyMatch`; в очередь пати встаёт одной записью (`JoinQueue`). Кланы: `ClanRules` (`src/progress`, общие с core),
  core `ClanRepository`/`ClanController` (всё `SERVER_ONLY`, сайт — `/public/clans`), мод `ClanService` (тег в Tab и
  чате, чат клана опросом core). Турниры: `Bracket`/`TournamentRules` (`src/progress`; сетка не хранится — посев +
  `tournament_results`), core `TournamentRepository`/`TournamentController`; лобби `TournamentLauncher` (`claim` →
  отдельный сервер с `lobby_roster.json` = `TournamentRoster`, `MatchInfo.tournament` — чужих не пускает), матч
  `TournamentMatch` (только составы и MODERATOR+, команда по сетке, итог в core); судья — `AdminAction` MODERATOR+.
  Болванчики ни в пати, ни в кланах, ни в составах — кроме тест-флага «Боты в пати» (вкладка «Боты», `/pwpbot party`,
  `Bots.partyAllowed`): бот сам принимает приглашение, в матче команду и отряд ему даёт `PartyMatch`. Имя (и uuid)
  бота переживает переброс лобби ↔ матч (`BotHandoff.names`).
- «Сообщество» — одно окно (`docs/ui-mocks/community.md`, вариант B): «Главная» `SocialHubScreen` (все люди
  списком — `SocialRoster`, pwp-logic: один человек — одна строка, сведения сливаются по uuid; справа карточка с
  действиями `SocialMenu`, приглашения — полосой сверху), слева колонка разделов `SocialHub` — у «Главной» и у экранов
  друзей/пати/клана/турниров (`SocialScreen.inHub`); переход по колонке заменяет экран. Новый раздел — `SocialHub.Section`;
  плитка «Меню PWP» раздела открывает его через `SocialHub.open`. Статус соклановцев — поле `status` в `/clans/me` (как у друзей).
  «Где человек» — только `WhereNow` (pwp-logic `src/progress`; своим — место, чужим — «в сети / нет»), core `Presence`.
- Строка статуса с тегами — только `StatusLine` (pwp-logic `src/progress`): место, в бою своим — «карта · режим», «В
  пати N/M» своим, «Ищу пати» всем, кто видит человека в сети; ник — «[ТЕГ] Ник ✓». Слова — таблица `StatusLine.WORDS`
  (ru/uk/en); копии слово в слово: lang игры `pwp_core.status.*`, сайт `STATUS_WORDS`, лаунчер `status.*` — тест
  `StatusWordsTest` (core-service). Теги в ответах core кладёт `Presence.put` (`lfg`, `partySize`/`partyMax`), игра
  собирает строку в `ClientStatus`, сайт — `statusLine`, лаунчер — `src/lib/status.ts`.
- «Ищу пати» — действие пати `lfg` (`PartyHub`, в памяти core; снимается само в пати и вне сети — `StatusLine.keepLfg`):
  игра `PartyData.Lfg` → `PartyService.lfg`, сайт и лаунчер — `…/party/lfg`. Других ручных статусов не заводить.
- Discord лаунчера строится из своего статуса core (`GET …/launcher/social/status`, `PartyController.status`): фронт
  `src/lib/presence.ts` → команда `discord_presence`. Стороны и фракции там нет; отдельного канала игра → лаунчер нет
  (`LauncherStatusReporter` удалён, `/status` лаунчер принимает и молчит).
- То же «Сообщество» вне игры (волна 3Б): сайт — вкладки кабинета `#me/community`, `#me/clan` (`site/index.html`:
  `meCommunity`, `meClan`; отказы `SOC_ERR` = lang игры, тест `SiteDenyTextsTest`); лаунчер — вкладка «Сообщество»
  (`pwp-launcher` `src/screens/Community.tsx`, команда Rust `social` → core `LauncherSocial`, `/api/v1/launcher/social/*`).
  Действие клана с сайта — те же обработчики `ClanController.ACTS` (набор `CABINET`, опасное — с паролем); новое
  действие клана — в `ACTS`, и если ему место в кабинете — в `CABINET`. Лаунчер берёт из клана только ответ на
  приглашение и чат, остальное — `open_site("clan")`.
- Соц-2 (`docs/SOCIAL_PLAN.md` §6–7): настройки пати/кланов/друзей/Discord — одна таблица `SocialConfig` (pwp-logic
  `src/progress`, core `social_config`), в моде — только `SocialSettings.get()` (кэш 60 с), правка — карточка «Настройки
  сообщества» (`SocialConfigScreen` → `SocialAdmin.Set` → `AdminAction`); новое поле — в `FIELDS` + lang
  `pwp_core.social_cfg.<ключ_в_нижнем_регистре>` и `.desc`. Друзья — core `FriendRepository`/`SocialController`, мод
  `FriendService` + `FriendData`, экран `PWPFriendsScreen`; онлайн и «где друг» — из heartbeat (`Heartbeat.players`,
  без ботов). Блок (`FriendService.blocks/blockedEither`) обязан уважать любой новый способ писать или звать игрока.
  События клана — системные строки `clan_chat` (`source = sys`, `вид|кто|кого|число`), текст — `ClanFeedText`;
  новое событие — в `ClanRepository.SYSTEM_LINES` + lang `pwp_core.clan.feed.<вид>`. Уровень/контракт/вызовы клана —
  `ClanLevels` (недельный потолок опыта с матчей, звёзды престижа)/`ClanContracts` (контракт недели, выбор — действие
  `CONTRACT`, пакет `ClanData.Contract` → core `ClanProgress.choose`)/`ChallengeRules` (Elo — раз в неделю на пару);
  активные бойцы, лиги и рейтинг — `ClanActivity` (core `clan_member_matches`, `ClanProgress.activeCount`); баланс —
  тест-симуляция `ClanBalanceTest`, план — `docs/QUESTS_CLANS_SEASONS_PLAN.md`; бонус «вместе» к XP — `TogetherBonus` (конец матча). Мост с Discord —
  `bots/clan_bridge.py` (опрос ленты core, каналы от `/pwp-clan link`).
- Вид клана (`docs/CLAN_PARTY_STYLE_PLAN.md` §4): тег — `TagStyle`, герб — `ClanEmblem` (pwp-logic `src/progress`,
  что показывать при упавшем уровне — `shown`); core — колонки `clans.tag_style`/`emblem`, `/api/v1/clans/style|emblem`
  (`ClanData.Style/Emblem`), отдаёт в `/clans/me` и `tagInfo` (`s`). Рисовать тег и герб на экранах PWP — только
  `CosmeticBadges.drawTag/drawEmblem` (атлас — `tools/generate_clan_emblems.py`, порядок = `SHAPES`/`SYMBOLS`, новые —
  в конец); ванильный чат и Tab — застывший `ClanService.tagComponent`. Редактор — «Клан › Управление › Вид».
- Управление кланом (Соц-3, `docs/CLAN_ROLES_PLAN.md`): роль и право в клане — только `ClanPermissions` (pwp-logic
  `src/progress`, core и мод; меню бойца — `menuFor`, клиент — `ClientClan.Clan.can/menuFor`), не `== LEADER`/`"OFFICER"`.
  Лестница `Role` MEMBER < OFFICER < DEPUTY < LEADER (в БД — имя), новобранец — метка `ClanRules.isRecruit`. Набор —
  `ClanJoinPolicy` (`join_policy = -1` — старый `recruiting`); автопередача главы — `ClanSuccession` + core
  `ClanSuccessionJob` (раз в час); создать клан — заслужить: `ClanRules.CreateNeeds` (уровень, дни с матчами,
  Coins списываются в транзакции создания, пороги — `SocialConfig`); модерация — `ClanAdminRules` (уровень на действие) → core `ClanAdminRepository`
  (`/api/v1/admin/clans/search|card|action`), в игре — `ClanAdmin.Act` через `AdminAction` и `ClanAdminScreen`;
  в журнал — `actor = moderation` и причина, ник модератора — только в аудит. Письма клана — `player_inbox` вида
  `clan` (`TicketInbox` → `pwp_core.clan.inbox.<вид>`). Событие `admin_*`/`mute`/`settings` в Discord не уходит
  (`ClanRepository.discordHidden`).
- Приватность — одно правило `Privacy` (pwp-logic `src/progress`): ответы «все / свои (друзья и клан) / никто» на
  профиль (цифры, матчи, роль; ник, уровень, клан, место в топе — всем), «в сети», заявки в друзья («свои» — ещё друзья
  друзей), ЛС (друзья / никто), приглашения в пати и клан; клан — состав и журнал всем или только бойцам
  (`clans.roster_privacy`). Проверяет только core: `PrivacyRepository.deny/allows` (настройки `player_privacy`, связь
  друг/соклановец/друг друга) в `FriendRepository.request/dm`, клан `invite`, `PartyHub.gate`; «в сети» —
  `Presence.put/shown` по `Privacy.Relation`; профиль — `PublicController.hideDetails`, `PlayerController.publicView(…,
  viewer)` (игра шлёт `?viewer=`), превью `/p/`. Новый способ звать/писать/показывать человека — через них же. Маршруты
  настроек — `PrivacyController` (сайт `/me/privacy`, лаунчер `/launcher/social/privacy`, игра `/social/privacy`); от
  топов не скрываются (в топ и так только проверенные, `AccountTrust`).
- «Баг или идея» — карточка `PWPFeedbackScreen` → `ProgressData.SendFeedback` → `FeedbackService.submit` (кулдаун,
  координаты, карта/режим через `FeedbackService.matchContext`, версии, хвост лога) → core `player_feedback` → боты
  (`reports_feed.poll_feedback`). Лог чистится дважды — `FeedbackRules` (pwp-logic): клиенту не доверяем.
  У бага обязательна связь Telegram/Discord (`FeedbackContact`, видят только админы). Статусы — `FeedbackStatus`,
  переписка — `feedback_messages`; ответ/статус (`FeedbackData.Answer`, веб-модерация) уходит автору через `player_inbox`.
