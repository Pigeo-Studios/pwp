# Выкладка с этого ПК на VPS (нужен OpenSSH-клиент Windows и ключ к серверу).
#   tools\vps\upload.ps1 -Target pwp@1.2.3.4 [-Build]
# Кладёт свежие jar PWP в лобби и шаблон матча, core-service.jar — в /opt/pwp/core, карты — в шаблон.
# Сервер и мир (первый раз) — отдельно, см. docs/VPS_DEPLOY.md.
param([Parameter(Mandatory = $true)][string]$Target, [switch]$Build)
$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
if ($Build) {
    & "$repo\gradlew.bat" -p $repo build
    & "$repo\core-service\gradlew.bat" -p "$repo\core-service" shadowJar
}
$jars = @(
    (Get-ChildItem "$repo\pwp-core\build\libs\pwp-core-*.jar" | Where-Object { $_.Name -notmatch "sources|dev" } | Select-Object -First 1),
    (Get-ChildItem "$repo\pwp-game\build\libs\pwp-game-*.jar" | Where-Object { $_.Name -notmatch "sources|dev" } | Select-Object -First 1),
    (Get-ChildItem "$repo\sbwchunkload\build\libs\sbwchunkload-*.jar" | Where-Object { $_.Name -notmatch "sources|dev" } | Select-Object -First 1)
)
$core = Get-ChildItem "$repo\core-service\build\libs\*-all.jar" | Select-Object -First 1
$stamp = Get-Date -Format "yyyyMMdd_HHmmss"
# бэкап прежних jar PWP — рядом с папкой сервера (не внутри шаблона: шаблон копируется в каждый матч)
ssh $Target "mkdir -p /opt/pwp/backups/mods_$stamp && cp /opt/pwp/lobby/mods/pwp-*.jar /opt/pwp/lobby/mods/sbwchunkload-*.jar /opt/pwp/backups/mods_$stamp/ 2>/dev/null; rm -f /opt/pwp/lobby/mods/pwp-*.jar /opt/pwp/lobby/mods/sbwchunkload-*.jar /opt/pwp/PWP-Server/match_template/mods/pwp-*.jar /opt/pwp/PWP-Server/match_template/mods/sbwchunkload-*.jar"
foreach ($j in $jars) {
    scp $j.FullName "${Target}:/opt/pwp/lobby/mods/"
    scp $j.FullName "${Target}:/opt/pwp/PWP-Server/match_template/mods/"
}
if ($core) { scp $core.FullName "${Target}:/opt/pwp/core/core-service.jar" }
# карты лобби — папки maps\<карта> с map_config.json (киты и пулы техники — в БД через pwp_content.py push)
ssh $Target "mkdir -p /opt/pwp/lobby/maps"
Get-ChildItem "$repo\maps" -Directory | Where-Object { Test-Path (Join-Path $_.FullName "map_config.json") } | ForEach-Object {
    scp -r $_.FullName "${Target}:/opt/pwp/lobby/maps/"
}
Write-Host "Выложено. Перезапуск: ssh $Target 'sudo systemctl restart pwp-core pwp-lobby'"
