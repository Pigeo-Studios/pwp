#!/usr/bin/env bash
# Настройки серверов после установки Forge и выкладки файлов — чтобы ничего не править руками:
#   bash /usr/local/lib/pwp/configure.sh --domain play.example.com [--accept-eula]
# --accept-eula — вы принимаете Minecraft EULA (https://aka.ms/MinecraftEULA), пишется eula=true.
# Пишет: user_jvm_args.txt (память, authlib-injector) и authlib-injector.jar, config/pwpcore.txt, pwp-server.json,
# голос, server.properties лобби, core/config.json, настройки планировщика и ботов. Повторный запуск безопасен.
# От root ещё — /etc/pwp/health.env для оповещений healthcheck.sh: токен Telegram-бота (TELEGRAM_TOKEN) и чат
# владельца (первый из ADMIN_IDS) из bots/config.py; --health-chat <id> — другой чат. Заполненное не перезаписывает.
set -euo pipefail

ROOT="${PWP_ROOT:-/opt/pwp}"
MEMINFO="${PWP_MEMINFO:-/proc/meminfo}"
PYTHON="${PWP_PYTHON:-python3}"
AUTHLIB="-javaagent:authlib-injector.jar=http://127.0.0.1:8080/authlib"
MARK="# pwp-vps"

die() { echo "ОШИБКА: $*" >&2; exit 1; }
args=("$@")
domain=""
accept_eula=""
health_chat=""
while [ $# -gt 0 ]; do
  case "$1" in
    --domain) domain="${2:?после --domain нужен домен}"; shift 2 ;;
    --accept-eula) accept_eula=1; shift ;;
    --health-chat) health_chat="${2:?после --health-chat нужен id чата Telegram}"; shift 2 ;;
    *) die "неизвестный параметр: $1" ;;
  esac
done
[[ "$domain" =~ ^[A-Za-z0-9.-]+$ ]] || die "нужен --domain <домен или IP без порта>"
[ -z "$health_chat" ] || [[ "$health_chat" =~ ^-?[0-9]+$ ]] || die "--health-chat — число (id чата Telegram)"

# health_env <bots/config.py> <файл>: токен и чат для healthcheck.sh; значения в лог не печатаются
health_env() {
  BOTS_CONFIG="$1" HEALTH_ENV="$2" HEALTH_CHAT="$health_chat" PYTHONIOENCODING=utf-8 "$PYTHON" - <<'PY'
import ast
import os
from pathlib import Path

env_path = Path(os.environ["HEALTH_ENV"])
values = {"PWP_HEALTH_TG_TOKEN": "", "PWP_HEALTH_TG_CHAT": ""}
lines = []
if env_path.is_file():
    for line in env_path.read_text(encoding="utf-8").splitlines():
        key, sep, value = line.partition("=")
        if sep and key in values:
            values[key] = value.strip()
        else:
            lines.append(line)
found = {}
config = Path(os.environ["BOTS_CONFIG"])
if config.is_file():
    try:  # только разбор литералов: config.py не исполняется
        tree = ast.parse(config.read_text(encoding="utf-8-sig"))
    except (SyntaxError, ValueError) as e:
        print("   ВНИМАНИЕ: не разобрать", config, "-", type(e).__name__)
        tree = ast.Module(body=[], type_ignores=[])
    for node in tree.body:
        if isinstance(node, ast.Assign) and len(node.targets) == 1 and isinstance(node.targets[0], ast.Name):
            try:
                found[node.targets[0].id] = ast.literal_eval(node.value)
            except ValueError:
                pass
token = found.get("TELEGRAM_TOKEN")
admins = found.get("ADMIN_IDS")
if not values["PWP_HEALTH_TG_TOKEN"] and isinstance(token, str):
    values["PWP_HEALTH_TG_TOKEN"] = token.strip()
if os.environ.get("HEALTH_CHAT"):
    values["PWP_HEALTH_TG_CHAT"] = os.environ["HEALTH_CHAT"]
elif not values["PWP_HEALTH_TG_CHAT"] and isinstance(admins, (list, tuple)) and admins:
    values["PWP_HEALTH_TG_CHAT"] = str(admins[0]).strip()
env_path.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
tmp = env_path.with_name(env_path.name + ".tmp")
old_umask = os.umask(0o077)
try:
    body = [l for l in lines if l.strip()] or ["# оповещения healthcheck.sh (configure.sh); заполненное не перезаписывается"]
    body += [f"{k}={v}" for k, v in values.items()]
    tmp.write_text("\n".join(body) + "\n", encoding="utf-8", newline="\n")
finally:
    os.umask(old_umask)
os.chmod(tmp, 0o600)
tmp.replace(env_path)
missing = [k for k, v in values.items() if not v]
if missing:
    print("   ВНИМАНИЕ:", env_path, "- пусто:", ", ".join(missing),
          "(нужны TELEGRAM_TOKEN и ADMIN_IDS в bots/config.py или --health-chat <id>); тревоги — только в журнал")
else:
    print("  ", env_path, "- оповещения в Telegram включены")
PY
}

# файлы серверов принадлежат pwp: от root перезапускаемся под ним
if [ "$(id -u)" -eq 0 ] && [ -z "${PWP_ROOT:-}" ]; then
  echo "== Оповещения (healthcheck.sh)"
  health_env /opt/pwp/bots/config.py /etc/pwp/health.env || echo "   ВНИМАНИЕ: /etc/pwp/health.env не записан" >&2
  script="$(readlink -f "$0")"
  cd /opt/pwp # из /root пользователь pwp не читает текущий каталог
  exec runuser -u pwp -- bash "$script" "${args[@]}"
fi

lobby="$ROOT/lobby"
template="$ROOT/PWP-Server/match_template"
secrets="$ROOT/secrets.env"
[ -r "$secrets" ] || die "нет $secrets — сначала setup.sh"
db_password="$(sed -n 's/^PWP_DB_PASSWORD=//p' "$secrets" | tr -d '\r')"
core_key="$(sed -n 's/^PWP_CORE_KEY=//p' "$secrets" | tr -d '\r')"
[ -n "$db_password" ] && [ -n "$core_key" ] || die "в $secrets нет пароля БД или ключа core"

mem_gb="$(awk '/^MemTotal:/ {printf "%d", $2 / 1024 / 1024 + 0.5}' "$MEMINFO")"
# docs/HOSTING_PLAN.md: 64 ГБ — два матча по 10 ГБ, 32 ГБ — один на 8 ГБ
if [ "$mem_gb" -ge 56 ]; then
  match_xms=4G match_xmx=10G max_matches=2
elif [ "$mem_gb" -ge 28 ]; then
  match_xms=4G match_xmx=8G max_matches=1
else
  match_xms=2G match_xmx=6G max_matches=1
  echo "ВНИМАНИЕ: памяти ${mem_gb} ГБ — по плану нужно от 32 ГБ"
fi

problems=0
problem() {
  echo "ПРОБЛЕМА: $*" >&2
  problems=$((problems + 1))
}

# set_prop <файл> <ключ> <значение> — заменить или дописать «ключ=значение», остальное не трогать
set_prop() {
  local file="$1" key="$2" value="$3" tmp
  tmp="$file.tmp"
  [ -f "$file" ] || : >"$file"
  KEY="$key" VALUE="$value" awk -F= '
    $1 == ENVIRON["KEY"] { if (!done) print ENVIRON["KEY"] "=" ENVIRON["VALUE"]; done = 1; next }
    { sub(/\r$/, ""); print }
    END { if (!done) print ENVIRON["KEY"] "=" ENVIRON["VALUE"] }' "$file" >"$tmp"
  mv "$tmp" "$file"
}

# Сборщик мусора серверов — флаги Aikar (молодое поколение крупнее, смешанные сборки мельче): короче паузы тика.
# Без -XX:+AlwaysPreTouch и Xms=Xmx: на одной машине несколько матчей, память не занимаем заранее.
G1_FLAGS="-XX:+ParallelRefProcEnabled -XX:+DisableExplicitGC -XX:+UnlockExperimentalVMOptions -XX:G1NewSizePercent=30
-XX:G1MaxNewSizePercent=40 -XX:G1HeapRegionSize=8M -XX:G1ReservePercent=20 -XX:G1HeapWastePercent=5
-XX:G1MixedGCCountTarget=4 -XX:InitiatingHeapOccupancyPercent=15 -XX:G1MixedGCLiveThresholdPercent=90
-XX:G1RSetUpdatingPauseTimePercent=5 -XX:SurvivorRatio=32 -XX:+PerfDisableSharedMem -XX:MaxTenuringThreshold=1"

jvm_args() { # jvm_args <папка сервера> <Xms> <Xmx>
  local file="$1/user_jvm_args.txt"
  if grep -q "^$MARK" "$file" 2>/dev/null; then
    echo "   $file — уже настроен, не трогаю"
    return
  fi
  [ -f "$file" ] && cp "$file" "$file.orig"
  printf '%s\n' \
    "$MARK: записано configure.sh; повторный запуск не перезапишет, пока эта строка на месте" \
    "-Xms$2" "-Xmx$3" "-XX:+UseG1GC" "-XX:MaxGCPauseMillis=100" $G1_FLAGS "$AUTHLIB" >"$file"
  echo "   $file: -Xmx$3"
}

echo "== Серверы"
for dir in "$lobby" "$template"; do
  mkdir -p "$dir/config/voicechat"
  [ -f "$dir/run.sh" ] || problem "нет $dir/run.sh — установите Forge-сервер"
  if [ ! -f "$dir/authlib-injector.jar" ]; then
    if [ -f "$ROOT/Pwpfiles/authlib-injector.jar" ]; then
      cp "$ROOT/Pwpfiles/authlib-injector.jar" "$dir/"
    else
      problem "нет $dir/authlib-injector.jar (берётся из $ROOT/Pwpfiles) — без него сервер не запустится"
    fi
  fi
  if [ -n "$accept_eula" ]; then
    echo "eula=true" >"$dir/eula.txt"
  elif ! grep -q '^eula=true' "$dir/eula.txt" 2>/dev/null; then
    problem "не принята Minecraft EULA в $dir — повторите с --accept-eula"
  fi
  (umask 077 && printf '%s\n' "$core_key" >"$dir/config/pwpcore.txt")
  voice="$dir/config/voicechat/voicechat-server.properties"
  set_prop "$voice" port 24454
  # без порта: матчи слушают 24454+N, клиент берёт порт того сервера, на котором он сейчас
  set_prop "$voice" voice_host "$domain"
done
jvm_args "$lobby" 1G 3G
jvm_args "$template" "$match_xms" "$match_xmx"

echo "== server.properties лобби"
props="$lobby/server.properties"
# в файле пароль RCON: создаём и переписываем (set_prop: .tmp → mv) сразу с правами 600, а не 644 до chmod в конце
saved_umask="$(umask)"
umask 077
[ -f "$props" ] && chmod 600 "$props"
if [ ! -f "$props" ]; then
  # мир лобби — плоский: на нём мод строит стрельбище (LobbyRange). Без построек: плоский мир без
  # structure_overrides включает ВСЕ наборы построек, и постройки модов висят в небе над площадкой
  printf '%s\n' level-name=world gamemode=adventure difficulty=peaceful allow-flight=true spawn-animals=false \
    spawn-monsters=false max-players=100 view-distance=16 simulation-distance=4 "motd=PWP Tactical Warfare" \
    'level-type=minecraft\:flat' generate-structures=false \
    'generator-settings={"layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:dirt","height":2},{"block":"minecraft:grass_block","height":1}],"biome":"minecraft:plains","structure_overrides":[]}' \
    >"$props"
fi
# стрельбище лобби: мишень на 200 м видна при прорисовке от 14 чанков (LobbyRange.VIEW_DISTANCE)
set_prop "$props" view-distance 16
# мир лобби мод перестраивает сам (LobbyRange): fsync на каждый чанк при автосохранении только подвешивает тик
set_prop "$props" sync-chunk-writes false
set_prop "$props" server-port 25565
set_prop "$props" online-mode true
set_prop "$props" enforce-secure-profile false
set_prop "$props" enable-rcon true
# не 25575 по умолчанию: тот лежит среди портов матчей; 35575 файрвол наружу не пускает
set_prop "$props" rcon.port 35575
if ! grep -qE '^rcon\.password=.+' "$props"; then
  set_prop "$props" rcon.password "$(head -c 24 /dev/urandom | base64 | tr -d '/+=\n')"
fi
chmod 600 "$props"
umask "$saved_umask"

echo "== pwp-server.json, core, планировщик, боты"
DOMAIN="$domain" ROOT_DIR="$ROOT" CORE_KEY="$core_key" DB_PASSWORD="$db_password" MAX_MATCHES="$max_matches" \
  PYTHONIOENCODING=utf-8 "$PYTHON" - <<'PY'
import json
import os
from pathlib import Path

domain = os.environ["DOMAIN"]
root_text = os.environ.get("ROOT_DIR", "/opt/pwp")
root = Path(root_text)
unix_root = "/opt/pwp"


def load(path):
    return json.loads(path.read_text(encoding="utf-8-sig")) if path.is_file() else {}


def save(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_name(path.name + ".tmp")
    tmp.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    os.chmod(tmp, 0o600)
    tmp.replace(path)
    print("  ", path)


# лобби: роль, матчи, адрес для переброса лобби ↔ матч (поле publicHost)
path = root / "lobby/config/pwp-server.json"
data = load(path)
new = not data
data["role"] = "lobby"
data["publicHost"] = domain
lobby = data.setdefault("lobby", {})
if new:
    lobby.update({"autostart": True, "minPlayers": 1, "prewarm": True})
lobby.setdefault("maxMatches", int(os.environ["MAX_MATCHES"]))
matches = data.setdefault("matchServers", {})
matches.setdefault("template", "../PWP-Server/match_template")
matches.setdefault("basePort", 25566)
save(path, data)

# шаблон матча: адрес нужен и ему — из матча в лобби игроков возвращает сам матч-сервер
path = root / "PWP-Server/match_template/config/pwp-server.json"
data = load(path)
if data.get("role") != "match":
    data["role"] = "auto"
data["publicHost"] = domain
save(path, data)

# core: новый файл — целиком; в существующем правим только адрес и чужие (Windows) пути
path = root / "core/config.json"
data = load(path)
if not data:
    data = {
        "server": {"host": "127.0.0.1", "port": 8080},
        "database": {"host": "127.0.0.1", "port": 3306, "name": "pwp_core", "user": "pwp",
                     "password": os.environ["DB_PASSWORD"], "poolSize": 10},
        "api": {"keys": [os.environ["CORE_KEY"]], "rateLimitPerMinute": 3000, "rateLimitPerMinuteAdmin": 6000,
                "adminTelegramIds": ""},
        "launcher": {},
        "anticheat": {},
        "site": {"enabled": True},
        "beta": {"founderUntil": ""},
    }
data.setdefault("server", {})["publicHost"] = domain  # оттуда клиент берёт скины
# лимит ключа серверов: конец матча на 90+ игроков — ~5 запросов на игрока (XP, Coins, ранг, статистика) плюс
# heartbeat лобби и матчей; при 500–600 в минуту хвост игроков оставался без наград (аудит 12.2026)
api = data.setdefault("api", {})
if int(api.get("rateLimitPerMinute", 0) or 0) < 3000:
    api["rateLimitPerMinute"] = 3000
for section, key, value in (
        ("launcher", "filesDir", f"{unix_root}/Pwpfiles"),
        ("anticheat", "screenshotDir", f"{unix_root}/anticheat-screenshots"),
        ("anticheat", "artifactsDir", f"{unix_root}/Pwpfiles/anticheat"),
        ("bots", "commandsDir", f"{unix_root}/bots/commands")):  # сообщения core → Telegram-бот
    block = data.setdefault(section, {})
    current = str(block.get(key) or "")
    if not current.startswith("/"):
        block[key] = value
save(path, data)

# планировщик: из примера; сервер на VPS работает круглосуточно, расписание — для объявлений ботов
path = root / "pwp-scheduler/config.json"
example = root / "pwp-scheduler/config.example.json"
if not path.is_file() and example.is_file():
    data = load(example)
    data.pop("core_api_key", None)
    save(path, data)

# боты: токены остаются из своего config.py, значения этого сервера дописываются в конец и перекрывают их
path = root / "bots/config.py"
mark = "# pwp-vps: значения этого сервера (configure.sh) — перекрывают то, что выше"
if path.is_file():
    text = path.read_text(encoding="utf-8-sig").split(mark)[0].rstrip() + "\n"
    values = {
        "CORE_API_URL": "http://127.0.0.1:8080",
        "CORE_API_KEY": os.environ["CORE_KEY"],
        "LAUNCHER_FILES_DIR": f"{unix_root}/Pwpfiles",
        "GAME_ADDRESS": f"{domain}:25565",
        "SITE_URL": f"https://{domain}",
    }
    block = "\n".join(f"{k} = {v!r}" for k, v in values.items())
    path.write_text(f"{text}\n{mark}\n{block}\n", encoding="utf-8", newline="\n")
    os.chmod(path, 0o600)
    print("  ", path)
else:
    print("   боты: нет", path, "— скопируйте свой bots/config.py и запустите configure.sh ещё раз")
PY

echo
if [ "$problems" -gt 0 ]; then
  echo "Не всё готово: проблем $problems (см. выше). Исправьте и запустите ещё раз."
  exit 1
fi
echo "Настроено. Дальше: init-db.sh (новая база) и systemctl start pwp-core pwp-lobby."
