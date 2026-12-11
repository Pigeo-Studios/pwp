# Сайт и боты PWP — что изучено (12.2026)

Коротко: источники, что из них берём и что нет. План по итогам — `docs/SITE_BOTS_PLAN.md`.
Пометка «вторично» — сайт не открылся (403), вывод по описаниям; перед копированием проверить вживую.

## 1. Сайт игрового сервера — статьи

| Источник | Берём | Не берём |
|---|---|---|
| [Game Developer: Best practices — game websites](https://www.gamedeveloper.com/game-platforms/best-practices-game-websites-and-landing-pages) | одна яркая кнопка действия на первом экране; кадры только из игры; быстрый первый экран (≈25 % уходят после 4 с) | покупку, конструкторы тем |
| [OG-картинки: размеры](https://dev.to/corbanware/og-image-sizes-the-complete-guide-for-2026-4l6d), [HubSpot: Open Graph](https://blog.hubspot.com/marketing/open-graph-tags-facebook-twitter-linkedin) | `og:title/description/url`, абсолютный https; страница-превью на профиль/матч/новость — ссылки в TG и Discord разворачиваются карточкой | SVG/WebP в `og:image`; генерация картинок 1200×630 — позже (L) |
| [W3C: новое в WCAG 2.2](https://www.w3.org/WAI/standards-guidelines/wcag/new-in-22/) | контраст текста 4,5:1, видимый фокус, цели нажатия ≥ 24 px, липкая шапка не закрывает фокус, ссылка «К содержимому» | AAA целиком |
| [web.dev: Core Web Vitals](https://web.dev/articles/vitals) | бюджет LCP ≤ 2,5 с, INP ≤ 200 мс, CLS ≤ 0,1: без фреймворков, размеры блоков заранее, сжатие | тяжёлые эффекты |
| [NN/g: пустые состояния](https://nngroup.com/articles/empty-state-interface-design) | «пусто» объясняет, что тут будет, и даёт следующий шаг (у PWP это главный случай: игроков пока нет) | большие иллюстрации |
| [Xsolla: лендинг игры](https://xsolla.com/blog/elements-of-a-video-game-landing-page) | порядок: заголовок → действие → живое доказательство → «об игре» | пресс-цитаты, которых нет |

## 2. Разбор сайтов

| Сайт | Что там | Берём | Не берём |
|---|---|---|---|
| [joinsquad.com](https://joinsquad.com) | слоган, «Play Now» в шапке и подвале, роли/фракции/карты карточками, вики и правила в «Community» | главную кнопку и её повтор внизу; правила и вики из меню | три всплывающих окна подряд, рассылку по почте |
| [hellletloose.com](https://www.hellletloose.com) | герой с главной и второстепенной кнопкой, 4 новости с датами, туториалы «Need help getting into the game?» | гайды прямо с главной; новости с датами | карусель героя |
| [hypixel.net](https://hypixel.net), [профиль](https://hypixel.net/player/Thrss) | живое «Join 24 000+ players» и адрес с копированием наверху; профиль — сводка + блоки по 3 главные цифры | живой онлайн в шапке на всех страницах; профиль «сводка + блоки» | форум как главная |
| сторонние статистики Hypixel ([пример](https://github.com/ImPlotzes/Website)) | лидерборд с периодами Daily/Weekly/Monthly/Lifetime | фильтр периода у топа | бот-картинки (позже) |
| [squadmaps.com](https://squadmaps.com) | поиск и фильтры по режиму/фракции | поиск в разделе гайдов | калькуляторы |
| battlemetrics.com (вторично: [1](https://supercraft.host/wiki/project-zomboid/battle-metrics)) | график онлайна за сутки/неделю, пик | «когда заходить» — уже есть «Когда играют» и пульс в статистике | платное, RCON |
| hllrecords.com (вторично: [описание API](https://parse.bot/marketplace/4ab2bdc3-6eb3-4ba9-8d4a-f9e79c68a586/hllrecords-com-api)) | поиск по нику, профиль, период 30 дней / всё время | период у топа; страница матча | ELO при малом онлайне |
| [minecraftservers.org](https://minecraftservers.org/server/667548) | статус + «копировать IP» | статус рядом с главной кнопкой | голосование за сервер; адрес PWP не нужен — его даёт лаунчер |

## 3. Боты — Telegram

| Источник | Берём | Не берём |
|---|---|---|
| [Bot features](https://core.telegram.org/bots/features) | меню команд `setMyCommands` по scope и языку; одна карточка — `editMessageText` вместо потока; deep link `?start=<до 64 символов>` — с сайта «напомнить» и «профиль» | команды-прокладки с переспросом |
| [Bot FAQ](https://core.telegram.org/bots/faq) | не чаще ~1 сообщения/с в чат, 20/мин в группу, ~30/с всего; рассылку растягивать | платные рассылки |
| [Bot API](https://core.telegram.org/bots/api) | `disable_notification` для некритичного (новости, сбор) и в тихие часы; короткий `callback_data` (≤ 64 байт) | `protect_content` |
| Mini Apps ([1](https://innowise.com/blog/telegram-bot-vs-mini-app/), [2](https://vc.ru/services/1949045-telegram-mini-apps-dlya-kogo-podhodyat-i-komu-ne-stoit-ikh-ispolzovat), [3](https://habr.com/en/articles/990338)) | вывод: **не стоит** — есть сайт; кнопка «открыть на сайте» (`#player/<ник>`) даёт то же без второго фронта | отдельный фронт Mini App |

## 4. Боты — Discord

| Источник | Берём | Не берём |
|---|---|---|
| [Application commands](https://docs.discord.com/developers/interactions/application-commands) | slash-команды с одинаковым смыслом в TG и DS; autocomplete; `default_member_permissions` для админских; регистрация без лишних пересозданий | user-install команды |
| [Компоненты](https://docs.discord.com/developers/components/overview), [ответы](https://docs.discord.com/developers/interactions/receiving-and-responding) | кнопки «Напомнить»/«На сайте», ephemeral-ответы для личного; defer, если идём в core (3 с на ответ) | Components V2 для обычных постов |
| [Scheduled Events](https://docs.discord.com/developers/resources/guild-scheduled-event) | EXTERNAL-события для турниров и ивентов, «заинтересованные» = список напоминаний | STAGE/VOICE — позже (L) |
| [Rate limits](https://docs.discord.com/developers/topics/rate-limits) | статус — одно сообщение, бот правит раз в 30–60 с; имя канала — не чаще раза в 10 мин | переименование канала на каждое изменение |
| [AutoMod](https://docs.discord.com/developers/resources/auto-moderation) | встроенный AutoMod вместо самописного фильтра — настройка владельца | свой матч слов в боте |
| [Onboarding](https://support.discord.com/hc/en-us/articles/11074987197975) | Onboarding — «кто ты», панель кнопок — «что получать» (роли подписок) | отдельные боты ролей (Carl-bot) |
| тикеты ([Ticket Tool](https://top.gg/bot/1506999581722804274)) | кнопка → форма → обращение в core, ответ — туда, где написал | платный дашборд вендора |

## 5. Итог — что внедряем

Сайт: одна главная кнопка + живой статус рядом; поиск по нику в шапке; живые обновления (SSE); гайды с поиском;
страница матча; топ с периодом; новости с якорем; «Скоро» — календарь событий с «напомнить»; превью ссылок (OG);
исправления доступности и телефона; честные пустые состояния и «Повторить» при ошибке.
Боты: одно меню в TG и DS (статус, кто играет, профиль, топ, задания, события + «напомнить», ссылки);
подписки с выключателями и тихими часами; статус-сообщение, которое бот правит на месте (есть); роли по кнопке (есть).
