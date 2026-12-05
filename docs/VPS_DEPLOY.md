# Развёртка PWP на VPS / выделенном сервере (Linux)

Одна машина держит всё: MariaDB, core-service, лобби и матч-серверы (лобби само поднимает их из шаблона). С 29.11.2026
лобби запускает матчи и на Linux (`run.sh`, копирование шаблона на Java, `fuser` для зависшего порта) — Windows Server
не нужен. Скрипты — `tools/vps/`.

## Какой сервер брать

Свежие цены (05.12.2026), сравнение, доступность из РФ и ловушки переезда — [HOSTING_PLAN.md](HOSTING_PLAN.md); он
новее цифр ниже.

Нагрузка (замер стенда 29.11): лобби — 3 ГБ, матч с полной сборкой (SBW, TaCZ, DragonRise, FCP) — 8–12 ГБ при 80 игроках,
core + MariaDB — 1–2 ГБ. Minecraft упирается в **один быстрый поток**, а не в число ядер: нужна свежая частота
(Ryzen 7000/8000/9000, не старые Xeon).

| Этап | Минимум | Рекомендация |
|---|---|---|
| Закрытая бета (1 матч ≤ 40 игроков + «Микро») | 6 ядер, 32 ГБ RAM, NVMe 200 ГБ | VPS на Ryzen 9 9950X, 32 ГБ |
| Открытая бета (2 матча по 80, `maxMatches: 2`) | 8 ядер, 64 ГБ RAM, NVMe 500 ГБ | выделенный Ryzen, 64 ГБ |

Кандидаты (цены — из открытых источников на ноябрь 2026, перед заказом сверить на сайте; без НДС):
- **Hetzner AX42** (Германия/Финляндия, выделенный): Ryzen 7 PRO 8700GE, 64 ГБ, 2×512 ГБ NVMe — около €97/мес + €49 за
  подключение. Основной вариант для открытой беты: своё железо целиком, хороший пинг до Украины/России/ЕС.
- **VPS на Ryzen 9 9950X** (Нидерланды/Германия: MC-Node, Vibegames, Reizor и др.) — 16–32 ГБ примерно за €28–80/мес.
  Дешевле для закрытой беты; ядра общие с соседями — перед покупкой прогнать матч с ботами и смотреть MSPT.
- Нужны: несколько TCP-портов (25565–25575), UDP для голоса (24454–24470), защита от DDoS, IPv4.

Покупку, аккаунт у провайдера и SSH-ключ делает владелец; в репо и в чат ключи и пароли не попадают.

## Шаги

1. **Система.** Ubuntu 24.04 (или Debian 12), вход по SSH-ключу. На сервере: скопировать `tools/vps/` и
   `sudo bash setup.sh` — Java 17, MariaDB (только 127.0.0.1), пользователь `pwp`, `/opt/pwp/…`, службы `pwp-core`,
   `pwp-lobby`, дамп БД каждые 6 ч (`pwp-backup.timer`, 14 дней), файрвол. Пароль БД и ключ core —
   `/opt/pwp/secrets.env` (chmod 600).
2. **Forge-серверы.** На сервере: `java -jar forge-1.20.1-47.4.20-installer.jar --installServer` в `/opt/pwp/lobby` и в
   `/opt/pwp/PWP-Server/match_template` (появятся `run.sh`, `libraries/`). В `user_jvm_args.txt`: лобби `-Xmx3G`, шаблон
   матча `-Xmx10G` (на 32 ГБ при одном матче) и G1GC как на стенде. `eula.txt` — `eula=true`.
3. **Файлы.** С ПК: моды и конфиги сборки из Pwpfiles (`mods/`, `config/`, `tacz/`, `pointblank/`) — в лобби и шаблон;
   мир карты — в `/opt/pwp/lobby/maps/<карта>/world` (как на стенде); затем `tools\vps\upload.ps1 -Target pwp@<IP> -Build`
   (jar PWP в лобби и шаблон, core-service.jar, `maps/<карта>`; прежние jar — в `/opt/pwp/backups/mods_<дата>`, не в шаблон:
   шаблон копируется в каждый матч). Флаг прогрузки `data/pwp_map_pregen.txt` — в шаблон с прогруженной картой.
4. **core-service.** `/opt/pwp/core/config.json` — по образцу локального `pwp-local/core-config.json`: `database.user = pwp`,
   пароль и `api.keys` — из `secrets.env`, `server.host = 127.0.0.1`. Тот же ключ — в `config/pwpcore.txt` лобби и шаблона.
   Импорт китов и техники: `py -3 tools/pwp_content.py push --apply` с `PWP_CORE_KEY` (через SSH-туннель
   `ssh -L 8080:127.0.0.1:8080 pwp@<IP>`).
5. **Лобби.** `config/pwp-server.json`: `"role": "lobby"`, `"prewarm": true`, `"matchServers": {"template":
   "../PWP-Server/match_template", "basePort": 25566}`, `maxMatches` — 1 на 32 ГБ, 2 на 64 ГБ. `server.properties`:
   `online-mode` как на проде (вход через лаунчер); `enable-rcon=true`, `rcon.port=35575` и новый `rcon.password` (не тот,
   что на других серверах; значение нигде не записывать). Порт RCON по умолчанию (25575) лежит среди портов матчей;
   35575 наружу не открывать. Матчам лобби RCON выключает само.
6. **Запуск.** `sudo systemctl start pwp-core pwp-lobby`; логи — `journalctl -u pwp-lobby -f`, матчи —
   `/opt/pwp/lobby/match_NN/logs/latest.log` и `console.log`. Остановка лобби — `stop` через RCON (systemd ждёт 2 мин).
7. **Лаунчер и сайт.** Адрес сервера в лаунчере — IP/домен VPS. Сайт и публичное API core — только через обратный
   прокси с HTTPS (nginx/Caddy → 127.0.0.1:8080), `/api/v1/admin/*` наружу не публиковать без надобности.
8. **Проверка.** Вход через лаунчер → лобби → голосование → матч → итоги → лобби, 3 раза подряд; MSPT в F6 → «Сервер»
   < 40 при полном матче; через 6 ч в `/opt/pwp/backups` есть дамп.

## Обновление

`tools\vps\upload.ps1 -Target pwp@<IP> -Build`, затем `ssh pwp@<IP> sudo systemctl restart pwp-core pwp-lobby` — в
пустое время (идущие матчи закроются). При смене `PROTOCOL_VERSION` — одновременно выпустить лаунчер.
