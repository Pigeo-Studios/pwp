# Развёртка PWP на VPS / выделенном сервере (Linux)

Одна машина держит всё: MariaDB, core-service, сайт (внутри core, за Caddy), лобби и матч-серверы (лобби само поднимает
их из шаблона), боты и планировщик. Windows Server не нужен. Всё, что можно, делают скрипты `tools/vps/` — файлы на
сервере руками не правятся.

Какой сервер брать (цены, память, доступность из РФ) — [HOSTING_PLAN.md](HOSTING_PLAN.md). Покупку, аккаунт у
провайдера, домен и SSH-ключ делает владелец; ключи и пароли не попадают ни в репозиторий, ни в чаты.

## Что получится

| Где на сервере | Что |
|---|---|
| `/opt/pwp/core/` | `core-service.jar`, `config.json` |
| `/opt/pwp/lobby/` | лобби Forge; `maps/<карта>/` — миры карт (внутри `region/`, `map_config.json`) |
| `/opt/pwp/PWP-Server/match_template/` | шаблон матча (копируется в `lobby/match_NN`) |
| `/opt/pwp/Pwpfiles/` | файлы лаунчера, манифест, античит, `authlib-injector.jar` |
| `/opt/pwp/bots/`, `/opt/pwp/pwp-scheduler/` | боты и планировщик |
| `/opt/pwp/backups/` | дампы БД и прежние jar |
| `/opt/pwp/secrets.env` | пароль БД и ключ API core (создаёт `setup.sh`, `root:pwp`, 640) |
| `/usr/local/lib/pwp/` | скрипты служб и обслуживания |
| `/etc/caddy/Caddyfile` | домен → `127.0.0.1:8080` |

Службы systemd: `pwp-core`, `pwp-lobby` (+ `pwp-lobby.socket` — консоль), `pwp-bots`, `pwp-scheduler`,
`pwp-backup.timer`, `pwp-health.timer` (проверка и оповещения), `caddy`, `mariadb`.

Порты наружу: SSH, 80, 443, TCP 25565–25575, UDP 24454–24470. Закрыты: 8080 (core), 3306 (БД), 35575 (RCON).

## Что приготовить

- Сервер Ubuntu 24.04 (или Debian 12) с входом `root` по SSH-ключу; на выделенном — два диска зеркалом.
- Домен: A-запись на IP сервера (без прокси Cloudflare — его из РФ режут).
- На ПК: этот репозиторий, JDK 17, OpenSSH-клиент Windows; свежий `Pwpfiles` на GitHub (шаг 14 из
  [BETA_PREP.md](BETA_PREP.md)); рабочие `bots/config.py` с токенами.
- Эталон серверных файлов — тестовый стенд `Desktop\PWP-TestLobby` (набор модов и паков; настройки не копировать).

Во всех командах `<IP>` — адрес сервера, `<домен>` — домен без `https://`. Блоки `powershell` выполняются на ПК,
блоки `bash` — на сервере.

## 1. Система

С ПК, из корня репозитория:

```powershell
scp -r tools\vps root@<IP>:/root/pwp-vps
```

```powershell
ssh root@<IP> "bash /root/pwp-vps/setup.sh --domain <домен>"
```

Ставятся Java 17, MariaDB (только `127.0.0.1`), Caddy, Python; заводится пользователь `pwp` и ему кладётся ваш
SSH-ключ (из `authorized_keys` root; другой — `--ssh-key <файл.pub>`); службы, лимиты памяти по объёму машины, дамп БД
каждые 6 часов, файрвол. Повторный запуск безопасен.

Проверка: `ssh pwp@<IP>` пускает без пароля; `https://<домен>` отвечает (пока ошибкой 502 — core ещё не выложен).

## 2. Forge-серверы

```powershell
ssh pwp@<IP>
```

```bash
cd /opt/pwp
curl -fLO https://maven.minecraftforge.net/net/minecraftforge/forge/1.20.1-47.4.20/forge-1.20.1-47.4.20-installer.jar
(cd lobby && java -jar ../forge-1.20.1-47.4.20-installer.jar --installServer)
(cd PWP-Server/match_template && java -jar ../../forge-1.20.1-47.4.20-installer.jar --installServer)
git clone --depth 1 https://github.com/Pigeo-Studios/Pwpfiles.git /opt/pwp/Pwpfiles
exit
```

В обеих папках появятся `run.sh` и `libraries/`.

## 3. Моды, паки, мир

Из стенда, одним архивом на сервер (`libraries/` и `run.bat` стенда не берём; клиентские моды в набор не класть —
набор лобби стенда уже серверный):

```powershell
tar -czf "$env:TEMP\lobby.tgz" -C "$env:USERPROFILE\Desktop\PWP-TestLobby\lobby" --exclude=pwpcore.txt --exclude=pwp-server.json --exclude=pwp_lobby.json --exclude=maps_backup_* mods config defaultconfigs tacz pointblank world maps
```

```powershell
tar -czf "$env:TEMP\template.tgz" -C "$env:USERPROFILE\Desktop\PWP-TestLobby\PWP-Server\match_template" --exclude=pwpcore.txt --exclude=pwp-server.json --exclude=pwp_lobby.json mods config tacz pointblank match_config.json world
```

```powershell
scp "$env:TEMP\lobby.tgz" "$env:TEMP\template.tgz" pwp@<IP>:/opt/pwp/
```

```powershell
ssh pwp@<IP> "cd /opt/pwp && tar -xzf lobby.tgz -C lobby && tar -xzf template.tgz -C PWP-Server/match_template && rm lobby.tgz template.tgz forge-*-installer.jar"
```

- **Карта — это папка `lobby/maps/<карта>/`**, внутри сразу `region/`, `map_config.json`, `metadata.json`, `icon.png`
  (не `…/world`). `lobby/world/` — отдельный мир самого лобби.
- Если карта заранее прогружена, флаг лежит в её папке: `maps/<карта>/data/pwp_map_pregen.txt` — копируется с картой.
- Папку `/opt/pwp/maps` не создавать: лобби взяло бы карты оттуда.
- Мир можно взять не со стенда, а с живого сервера — выбираете вы.
- `match_config.json`: `viewDistance` стенда (22) велик; если на нагрузке MSPT > 40 — уменьшать первым.

## 4. Выкладка PWP

```powershell
tools\vps\upload.ps1 -Target pwp@<IP> -Build
```

Собирает и отправляет: 4 jar (`pwp-core`, `pwp-game`, `sbwchunkload`, `uncomplicated-fpv`) в лобби и шаблон,
`core-service.jar`, `map_config.json` карт из репозитория, SQL для новой базы, код ботов и планировщика (только файлы из
git — `config.py` и токены не уезжают). Не нашёлся какой-то jar — ошибка и ничего не отправлено. Первый раз сервер
доставит и Python-пакеты ботов.

## 5. Боты

Токены — только напрямую с ПК:

```powershell
scp bots\config.py pwp@<IP>:/opt/pwp/bots/config.py
```

Туда же — файлы состояния, если есть (`discord_layout_state.json`, `notify_subs.json`, `*_state.json`,
`start_sources.json` из `bots\`), иначе боты начнут «с нуля» и могут повторить рассылки.

**Боты с одним токеном должны работать в одном месте**: перед запуском на сервере остановите их дома.

## 6. Настройки

```powershell
ssh root@<IP> "bash /usr/local/lib/pwp/configure.sh --domain <домен> --accept-eula"
```

`--accept-eula` означает, что вы принимаете [Minecraft EULA](https://aka.ms/MinecraftEULA). Скрипт пишет (повторный
запуск свои правки не затирает, чего-то не хватает — скажет и вернёт ошибку):

| Файл | Что |
|---|---|
| `lobby/` и шаблон: `user_jvm_args.txt` | память (лобби 3 ГБ; матч 10 ГБ на 64 ГБ, 8 ГБ на 32 ГБ), G1GC и `-javaagent:authlib-injector.jar=http://127.0.0.1:8080/authlib` |
| оба: `authlib-injector.jar`, `eula.txt` | копия из `Pwpfiles` — без неё аккаунты PWP не войдут |
| оба: `config/pwpcore.txt` | ключ API core |
| оба: `config/pwp-server.json` | `publicHost` — адрес переброса лобби ↔ матч; лобби: `role: lobby`, `maxMatches`, шаблон, `basePort: 25566`; шаблон: `role: auto` |
| оба: `config/voicechat/voicechat-server.properties` | `port=24454`, `voice_host=<домен>` — **без порта**: матчи слушают 24454+N |
| `lobby/server.properties` | `server-port=25565`, `online-mode=true`, `enforce-secure-profile=false`, `enable-rcon=true`, `rcon.port=35575`, свой случайный `rcon.password` |
| `core/config.json` | `server.host=127.0.0.1`, `server.publicHost` (скины), `database.*`, `api.keys`, `launcher.filesDir`, `anticheat.screenshotDir`, `anticheat.artifactsDir` (по умолчанию в коде — пути чужого Windows-ПК) |
| `pwp-scheduler/config.json` | из примера: расписание вечеров для объявлений |
| `bots/config.py` (в конце файла) | `CORE_API_URL`, `CORE_API_KEY`, `LAUNCHER_FILES_DIR`, `GAME_ADDRESS`, `SITE_URL` этого сервера |
| `/etc/pwp/health.env` (root, 600) | токен бота и чат владельца для оповещений (раздел 10) |

Адрес (`publicHost`, `server.publicHost`, `GAME_ADDRESS`) читает только сборка, где адрес вынесен в настройки (шаг 5 из
`BETA_PREP.md`). Со сборкой без этой правки лобби перебросит игроков на старый зашитый адрес. Поле `lanHost` на VPS
оставьте пустым; если перед сервером прокси или NAT и игроки приходят с частных адресов — впишите в него тот же домен.

RCON: порт по умолчанию (25575) лежит среди портов матчей, поэтому 35575; наружу он не открыт. Для обычных команд он не
нужен — есть консоль (ниже). Пароль — в `lobby/server.properties`, больше его нигде не записывать.

По желанию — вписать в `core/config.json` то, что скрипт знать не может: `api.adminTelegramIds`,
`site.botUrl/discordUrl/telegramUrl/launcherUrl/schedule`, `beta.founderUntil`; в `lobby/config/pwp-server.json` —
правила `community` (README).

## 7. База данных (новая, пустая)

```powershell
ssh root@<IP> "bash /usr/local/lib/pwp/init-db.sh"
```

Порядок тот же, что у `tools\pwp-local.ps1`: схема и сиды → старт core (он досоздаёт таблицы и колонки) → киты, техника,
дивизии → манифест лаунчера из `Pwpfiles/manifest_seed.sql`. Заполняет только пустое, повторный запуск ничего не стирает.
`seed_skins.sql` — тестовый набор скинов магазина, тот же, что на стенде.

Дальше при изменениях:

- киты, техника, дивизии из `content/` — с ПК через туннель (первая команда держит его открытым, остальное — в другом
  окне), ключ `PWP_CORE_KEY` берётся из `/opt/pwp/secrets.env` и вводится только в переменную окружения:

```powershell
ssh -L 18080:127.0.0.1:8080 root@<IP>
```

```powershell
$env:PWP_CORE_URL = "http://127.0.0.1:18080"; $env:PWP_CORE_KEY = Read-Host "Ключ core"; py -3 tools\pwp_content.py push
```

  (без `--apply` — только план);
- обновили `Pwpfiles`: на сервере `git -C /opt/pwp/Pwpfiles pull` (от `pwp`), затем
  `bash /usr/local/lib/pwp/db-manifest.sh` (от `root`).

## 8. Запуск

```bash
systemctl start pwp-core pwp-lobby pwp-bots pwp-scheduler
journalctl -u pwp-lobby -f
```

Логи матчей — `/opt/pwp/lobby/match_NN/logs/latest.log` и `console.log`. Все службы включены и поднимаются после
перезагрузки машины.

**Консоль лобби** (от `root` или `pwp`), ответ виден в `journalctl -u pwp-lobby`:

```bash
echo "list" > /run/pwp/lobby.in
```

**Остановка** — только `systemctl stop pwp-lobby`: служба пишет `stop` в консоль, ждёт сохранения мира до 2 минут, потом
гасит оставшиеся матчи. `/stop` из игры или консоли лобби перезапустит.

**Роль владельца.** Зарегистрируйтесь (сайт или лаунчер), войдите, затем на сервере:

```bash
mysql -uroot pwp_core -e "UPDATE players SET role='owner' WHERE nickname='<ваш ник>'"
```

**Расписание.** Сервер работает круглосуточно; планировщик только показывает ботам статус по расписанию из
`pwp-scheduler/config.json` (`mode`, `evening`, `schedule`). `start_command`/`stop_command` оставьте пустыми.

**Веб-модерация извне не нужна** — раскомментируйте блок `@admin` в `/etc/caddy/Caddyfile`, затем
`systemctl reload caddy`.

## 9. Копия БД вне сервера

`pwp-backup.timer` пишет на тот же диск — этого мало. Раз в день дамп забирает ваш ПК:

```powershell
tools\vps\pull-backup.ps1 -Target pwp@<IP>
```

Скрипт кладёт копию в `%USERPROFILE%\pwp-backups`, проверяет, что дамп целый и свежий, иначе — ошибка. Расписание
(Планировщик Windows; ключ SSH без пароля или через `ssh-agent`), из корня репозитория:

```powershell
schtasks /Create /TN "PWP backup" /SC DAILY /ST 12:00 /TR "powershell -NoProfile -ExecutionPolicy Bypass -File `"$PWD\tools\vps\pull-backup.ps1`" -Target pwp@<IP>"
```

`secrets.env`, `core/config.json` и `bots/config.py` один раз сохраните в менеджер паролей.

**Проверка восстановления** (сделать один раз до беты и после крупных изменений БД). Последний дамп на сервере:

```powershell
ssh root@<IP> "bash /usr/local/lib/pwp/restore-check.sh"
```

Копию с ПК — так же, передав файл:

```powershell
scp "$env:USERPROFILE\pwp-backups\<файл>.sql.gz" root@<IP>:/tmp/check.sql.gz
```

```powershell
ssh root@<IP> "bash /usr/local/lib/pwp/restore-check.sh /tmp/check.sql.gz && rm /tmp/check.sql.gz"
```

Скрипт разворачивает дамп во временную базу, печатает число строк рядом с живой и удаляет временную.

**Восстановить по-настоящему** (после аварии, на новом сервере после шагов 1–6, до `init-db.sh`):

```bash
gzip -dc <файл>.sql.gz | mysql -uroot pwp_core
```

## 10. Оповещения и внешний мониторинг

**Оповещения с самого сервера.** `pwp-health.timer` раз в минуту запускает `healthcheck.sh` и пишет владельцу в
Telegram от бота PWP, если: не работает `pwp-core`, `pwp-lobby` или `pwp-bots` (если включена); core не отвечает или не
видит БД; лобби не принимает игроков на своём порту (`server-port`); последнему дампу больше 26 ч; диск занят больше
85 %; ПК не забирал копию БД больше 48 ч (метку `backups/.pulled-by-pc` ставит `pull-backup.ps1`). Падение, после
которого systemd сам поднял службу, — отдельное сообщение. В каждой строке — команда, чем посмотреть.

- Без спама: тревога — после двух плохих проверок подряд, затем только новая беда, напоминание раз в 6 ч и
  «снова в порядке».
- Куда слать — `/etc/pwp/health.env`: `configure.sh` берёт `TELEGRAM_TOKEN` и первый из `ADMIN_IDS` из `bots/config.py`
  (другой чат — `--health-chat <id>`; боту нужно один раз написать `/start`). Заполненное не перезаписывает.
- Обслуживание без тревог: `touch /opt/pwp/health.mute` — 3 часа тишины; `rm /opt/pwp/health.mute` — сразу назад.
- Посмотреть: `journalctl -u pwp-health -n 20`; проверить сразу — `systemctl start pwp-health`.

Машина целиком (выключилась, сеть) сама о себе не напишет — для этого внешний сервис ниже.

Сервис вне вашего сервера (например, UptimeRobot, бесплатного тарифа обычно хватает), два монитора с письмом или
Telegram-уведомлением:

| Монитор | Тип | Что ловит |
|---|---|---|
| `https://<домен>/api/v1/public/health` | HTTP(S), ждать 200 | core, БД, Caddy, сертификат, сама машина |
| `<домен>`, порт 25565 | TCP-порт | лобби |

Эндпоинт отвечает 200 и при лежащем лобби, поэтому нужен второй монитор. Проверка: `systemctl stop pwp-lobby` на
несколько минут — должно прийти уведомление.

## 11. Лаунчер

Адреса зашиты в лаунчер (`pwp-launcher`, `src-tauri/src/config.rs`): `DEFAULT_API_URL` — `https://<домен>`,
`PUBLIC_GAME_HOST`, списки разрешённых хостов; затем `npm run tauri build` и выпуск (шаг 15 `BETA_PREP.md`).

## 12. Проверка

- Чистый ПК: бот → лаунчер → вход → лобби → голосование → матч → итоги → лобби, 3 раза подряд.
- Чужой ник и клиент без лаунчера не пускает; нет кика «missing profile public key».
- Голос слышно в лобби и в матче.
- 60–99 ботов, MSPT в F6 → «Сервер» < 40.
- `systemctl restart pwp-lobby` — в `journalctl` штатная остановка (`Stopping server`, `Saving worlds`); после
  перезагрузки машины всё поднимается само.
- Снаружи недоступны 8080, 3306, 35575.
- На следующий день в `pwp-backups` на ПК есть дамп; `restore-check.sh` проходит.

## Обновление

В пустое время (идущие матчи закроются):

```powershell
tools\vps\upload.ps1 -Target pwp@<IP> -Build
```

```powershell
ssh root@<IP> "systemctl restart pwp-core pwp-lobby pwp-bots pwp-scheduler"
```

- Прежние jar — в `/opt/pwp/backups/mods_<дата>/`, прежние `map_config.json` — в `backups/maps_<дата>/`.
- Изменились файлы `tools/vps/` — повторите шаг 1 (безопасно), затем перезапуск служб.
- При смене `PROTOCOL_VERSION` — одновременно выпустить лаунчер и `Pwpfiles`.

## Что проверено, а что нет

Проверено 05.12.2026 на Windows: синтаксис скриптов (`bash -n`, разбор PowerShell); раскладка пакета, настройки, запуск
и остановка лобби — на поддельной папке сервера; наполнение базы, дамп и проверка восстановления — на временной MariaDB
с настоящим core.

**Не проверено: на Linux ничего не запускалось** — `setup.sh`, службы systemd, консоль-FIFO и остановка настоящего
Forge-сервера, Caddy, боты и планировщик, `shellcheck` не прогонялся. `healthcheck.sh` (17.12) проверен только в Git
Bash с поддельными `systemctl`/`curl`: настоящая отправка в Telegram и таймер не запускались. Первую развёртку делать с запасом времени и
пройти раздел 12.
