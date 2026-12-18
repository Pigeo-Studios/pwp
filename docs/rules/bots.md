# Правила PWP: Боты Telegram и Discord

Бот регистрации, тексты команд, раскладка Discord-сервера.
Общие правила (сборка, конвенции кода, «не трогать», graphify) — в корневом `AGENTS.md`; этот файл — точки
входа области. Нашёл новую точку входа — допиши сюда коротко; устаревшее удаляй.

- Telegram-бот регистрации (`docs/TG_BOT_UX.md`): одна карточка — `bots/auth_handlers/bot.py`, тексты и кнопки —
  `cards.py` (чистые функции), ник/пароль/ошибки игроку — `rules.py` (= core `AccountRules`: ник = логин = ник в игре,
  3–16), шаг ввода — `session.py` (пароль на диск не пишется). Аккаунт — только в личке, в группе — «в личке».
  Регистрация — `/auth/register` по ключу бота (`acceptPrivacy` тем же запросом; тот же `Accounts.register`, что у сайта
  и лаунчера), новый пароль — `/auth/tg/set-password` (без админа), Telegram игрок не отвязывает. Аккаунт с сайта или
  из лаунчера привязывает Telegram ссылкой `?start=link_<код>` из кабинета → `_link_telegram` → `/auth/tg/link`
  (карточка `cards.tg_linked`). Несколько аккаунтов на Telegram (альты владельца/админа, core `TelegramShare`) —
  кнопка `cards.SWITCH` в меню, выбор — `session.picked_uuid`, его `uuid` уходит в `profile-by-tg` и `tg/set-password`. Прогресс заданий игрока — `/api/v1/quests/<uuid>` по ключу (`_my_quests`): в
  публичном профиле его больше нет. Тексты команд игроков — `tg_commands.py`, Discord берёт те же через
  `to_markdown`; напоминания об ивентах — `reminders.py` (одна книга на оба бота, `due(…, "tg:"|"ds:")`, без `await`
  между чтением и записью); подписки в личку — `subs.KINDS` (+ тихие часы `subs.quiet`). Сообщения core игроку (2FA, новый IP, бан) — только `BotOutbox`
  (`config.json → bots.commandsDir`). Описание и меню команд бота — `bots/tg_profile.py` (`--apply`), не при старте.
- Discord-сервер — раскладка `bots/discord_layout.json` → `bots/discord_setup.py` (сухой прогон по умолчанию, `--apply`,
  ничего не удаляет; ID — `discord_layout_state.json`, боты читают через `community_ids.cfg_id`); тексты закрепов,
  отсчёта открытия (`launch_countdown.py`, `LAUNCH_AT`) и TG-чата — `bots/community_texts/`; правила, приветствие,
  экскурс и вики — страницы `guide/*.md` (поле `pages`: серия сообщений бота, `#имя-канала` → ссылка, правка на месте;
  в Discord руками не править — правка файла и `--apply --posts`; `--replace-old` удаляет чужие сообщения только в
  каналах с `replace_old`). Каналы сервера — все в раскладке (старые имена — `aliases`). Тесты ботов —
  из `bots/`: `py -3 -m unittest test_community test_news_feed test_seeding_call test_reports_feed test_screenshot_feed test_clan_bridge test_tournament_feed test_game_address test_tg_account test_tg_flow test_theme test_state_file test_reminders`.
  Цвета сообщений ботов — только `bots/theme.py` (`embed_color(вид)`, = PWPTheme/TeamPalette; `test_theme` ловит литералы).
  Кадры экрана от лаунчера (запрос с веб-модерации или правило античита) — `screenshot_feed.py` → `screenshots_loop`
  в `discord_bot.py`: картинкой в `DISCORD_SCREENSHOTS_CHANNEL_ID` («📸・кадры», доступ `staff` = право `anticheat.view`),
  не задан — в канал жалоб; курсор — `screenshot_state.json`. В открытые каналы кадры не слать.
  Файлы состояния ботов (что отправлено, ID) — только `bots/state_file.py` (`load`/`save`: битый файл — `{}`, запись через `.tmp`).
- Telegram-чат игроков — `tg_chat_guard.py` (`TG_CHAT_ID`, 0 — выкл.): приветствие новичку и запрет ссылок первые часы; боту нужны права «Удалять сообщения». Метки входа `?start=<метка>` — `start_sources.py` (сводка `py start_sources.py`). Привязка Discord обычным сообщением — `discord_link.py`; роли-подписки, автороли по профилю и голосовые комнаты отрядов — чистые правила `community_rules.py` (тесты — `test_community`).
- Расписание сервера — `pwp-scheduler/scheduler.py` (режимы `schedule`/`evening`/`always`, МСК; `config.json` не в git, образец — `config.example.json`, ключ — `PWP_CORE_KEY`): сам запускает и мягко гасит сервер по окнам, статус пишет в `bots/scheduler_status.json` (боты показывают «когда играем»). Новый режим — в `load_config`.
