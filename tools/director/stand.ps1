<#
.SYNOPSIS
  Отдельный матч-сервер для съёмки «Режиссёра»: копия шаблона стенда + карта takmachka, порт 25590, RCON 25591.

.DESCRIPTION
  Общий стенд (лобби :25565, матчи с :25566) не трогает. Повторный запуск пересоздаёт папку целиком — карта снова
  чистая (воронки прошлых дублей стенд не чинит). Jar кладёт tools\pwp-server.ps1 из build\libs.
  Роль — match явно: «auto» узнаёт матч только по папке match_*, а здесь папка «match» → лобби, где боты не думают
  (ни команды, ни ходьбы). Пароль RCON — <папка>\..\rcon.txt (его читает rcon.py).

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File tools\director\stand.ps1
#>
param(
    [string]$Repo = (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)),
    [string]$Dir = "$env:USERPROFILE\pwp-director-stand\match",
    [string]$Template = "$env:USERPROFILE\Desktop\PWP-TestLobby\PWP-Server\match_template",
    [string]$Map = "$env:USERPROFILE\Desktop\PWP-TestLobby\lobby\maps\takmachka",
    # фракции сторон на стенде: в кадре стороны должны читаться (форма, техника); пусто — как в карте
    [string]$Blue = "usa",
    [string]$Red = "russia"
)
$ErrorActionPreference = "Stop"
foreach ($p in $Template, $Map) { if (-not (Test-Path $p)) { throw "Нет $p — сначала стенд: tools\pwp-local.ps1 -Build" } }
if (Test-Path $Dir) { Remove-Item -Recurse -Force $Dir }
New-Item -ItemType Directory -Force $Dir | Out-Null
robocopy $Template $Dir /E /XD "mods_backup_*" /NFL /NDL /NJH /NJS /NP | Out-Null
robocopy $Map "$Dir\takmachka" /E /NFL /NDL /NJH /NJS /NP | Out-Null
& "$Repo\tools\pwp-server.ps1" -Server $Dir | Out-Null
$mapCfg = "$Dir\takmachka\map_config.json"
if ((Test-Path $mapCfg) -and ($Blue -or $Red)) {
    $m = Get-Content -Raw -Encoding UTF8 $mapCfg | ConvertFrom-Json
    if ($Blue) { $m.teams.BLUE.faction = $Blue }
    if ($Red) { $m.teams.RED.faction = $Red }
    [IO.File]::WriteAllText($mapCfg, ($m | ConvertTo-Json -Depth 30), (New-Object Text.UTF8Encoding $false))
}
Remove-Item -Recurse -Force "$Dir\mods_backup_*" -ErrorAction SilentlyContinue

$rcon = -join ((48..57) + (97..122) | Get-Random -Count 16 | ForEach-Object { [char]$_ })
Set-Content -Encoding ascii "$Dir\..\rcon.txt" $rcon
$voidGen = '{"layers":[{"block":"minecraft:air","height":1}],"biomes":"minecraft:the_void","structures":{"structures":{}}}'
@(
  "server-port=25590", "level-name=takmachka", "max-players=30", "online-mode=false", "enforce-secure-profile=false",
  "level-type=minecraft:superflat", "generator-settings=$voidGen", "generate-structures=false",
  "spawn-animals=false", "spawn-monsters=false", "spawn-npcs=false", "difficulty=peaceful", "gamemode=adventure",
  "allow-flight=true", "view-distance=12", "simulation-distance=6", "entity-broadcast-range-percentage=100",
  "enable-rcon=true", "rcon.port=25591", "rcon.password=$rcon"
) | Set-Content -Encoding ascii "$Dir\server.properties"

$cfg = "$Dir\config\pwp-server.json"
if (Test-Path $cfg) {
    $json = Get-Content -Raw $cfg | ConvertFrom-Json
    $json.role = "match"
    $text = $json | ConvertTo-Json -Depth 20
} else { $text = '{ "role": "match" }' }
New-Item -ItemType Directory -Force "$Dir\config" | Out-Null
[IO.File]::WriteAllText($cfg, $text, (New-Object Text.UTF8Encoding $false))

# голос — свой порт, чтобы не спорить с матчами общего стенда
$vc = "$Dir\config\voicechat\voicechat-server.properties"
if (Test-Path $vc) { (Get-Content $vc) -replace 'port=\d+', 'port=24490' | Set-Content -Encoding ascii $vc }
# меньше памяти: на машине ещё клиент и общий стенд
@("-Xmx3G", "-Xms1G", "-XX:+UseG1GC", "-XX:MaxGCPauseMillis=100", "-Dforge.readTimeout=120") |
    Set-Content -Encoding ascii "$Dir\user_jvm_args.txt"
"ready: $Dir"
