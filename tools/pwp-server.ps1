<#
.SYNOPSIS
  PWP: собрать моды и разложить их по серверам одной командой (+ запустить лобби).

.DESCRIPTION
  1. -Build: gradlew build (моды + тесты; reobf-гарантия внутри сборки).
  2. Берёт 4 jar: pwp-core, pwp-game, sbwchunkload, uncomplicated-fpv (форк, модуль pwp-fpv) — по одному свежему из build/libs.
  3. В каждой папке -Server: старые jar PWP (в т.ч. 11 бывших модов до слияния 25.11.2026) ПЕРЕНОСИТ
     в mods_backup_<дата> (хранит последние 10), кладёт новые 3 jar; map_config.json карт — из репозитория maps\
     (в папки карт, которые ищет лобби; старый — в maps_backup_<дата>).
  4. -Start: запускает run.bat первой папки (обычно лобби) в отдельном окне.

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File tools\pwp-server.ps1 -Build -Start `
    -Server "C:\srv\lobby","C:\srv\PWP-Server\match_template"
#>
param(
    [Parameter(Mandatory = $true)][string[]]$Server,
    [switch]$Build,
    [switch]$Start,
    [string]$JavaHome = "C:\Program Files\Java\jdk-17"
)
$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $PSScriptRoot

if ($Build) {
    Write-Host "== Сборка (gradlew build) ..."
    Push-Location $repo
    try {
        & "$repo\gradlew.bat" build "-Dorg.gradle.java.home=$JavaHome" --console=plain
        if ($LASTEXITCODE -ne 0) { throw "Сборка упала (код $LASTEXITCODE)" }
    } finally { Pop-Location }
}

function Get-OneJar([string]$module, [string]$prefix) {
    $jars = @(Get-ChildItem -Path (Join-Path $repo "$module\build\libs") -Filter "$prefix-*.jar" -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notlike "*-sources.jar" })
    if ($jars.Count -ne 1) { throw "Нужен ровно один $prefix-*.jar в $module\build\libs (найдено $($jars.Count)). Запустите с -Build." }
    return $jars[0]
}
$new = @(
    (Get-OneJar "pwp-core" "pwp-core"),
    (Get-OneJar "pwp-game" "pwp-game"),
    (Get-OneJar "sbwchunkload" "sbwchunkload"),
    (Get-OneJar "pwp-fpv" "uncomplicated-fpv")
)

$py = Get-Command py -ErrorAction SilentlyContinue
if ($py) {
    Push-Location $repo
    try {
        & py -3 tools\check_reobf.py
        if ($LASTEXITCODE -ne 0) { throw "check_reobf: jar не reobf — в прод нельзя" }
    } finally { Pop-Location }
} else {
    Write-Warning "py не найден — пропускаю tools\check_reobf.py (reobf всё равно проверяется в сборке)"
}

# Все имена jar PWP: текущие 3 + бывшие моды до слияния (их нужно убрать, иначе дубли modid → краш)
$legacy = @("pwp-api-", "pwp-core-client-", "pwp-core-server-", "pwp-lobby-", "pwp-cosmetics-", "pwp-warfare-",
    "pwp-medicine-", "pwp-movement-", "pwp-limits-", "pwp-blast-protection-", "pwp-drone-",
    "pwp-core-", "pwp-game-", "sbwchunkload-",
    # дроны: оригинал uncomplicated-fpv-1.0.x заменяет форк из pwp-fpv (тот же modid — два jar = краш)
    "uncomplicated-fpv-")
$stamp = Get-Date -Format "yyyyMMdd_HHmmss"

# map_config.json карт — из репозитория (maps\<карта>\) в папку карт сервера, иначе лобби отдаёт матчу старую
# раскладку (30.11.2026: «Разминка» без техники и границы). Папки карт — те же, что ищет лобби (LobbyMod:
# maps, ..\maps, ..\PWP-Server\maps); кладём только в уже существующие и только карты, которые там есть.
# Миры (region) не трогаем; отличающийся старый конфиг -> maps_backup_<дата>\<карта>\.
function Sync-MapConfigs([string]$dir) {
    $roots = @("maps", "..\maps", "..\PWP-Server\maps") | ForEach-Object { Join-Path $dir $_ } |
        Where-Object { Test-Path -LiteralPath $_ -PathType Container } |
        ForEach-Object { (Resolve-Path -LiteralPath $_).Path } | Select-Object -Unique
    foreach ($root in $roots) {
        foreach ($m in @(Get-ChildItem -LiteralPath $root -Directory)) {
            $src = Join-Path $repo "maps\$($m.Name)\map_config.json"
            $dst = Join-Path $m.FullName "map_config.json"
            if (-not (Test-Path -LiteralPath $src) -or -not (Test-Path -LiteralPath $dst)) { continue }
            if ((Get-FileHash -LiteralPath $src).Hash -eq (Get-FileHash -LiteralPath $dst).Hash) { continue }
            $backup = Join-Path (Split-Path -Parent $root) "maps_backup_$stamp\$($m.Name)"
            New-Item -ItemType Directory -Force -Path $backup | Out-Null
            Copy-Item -LiteralPath $dst -Destination $backup
            Copy-Item -LiteralPath $src -Destination $dst
            Write-Host "  $root : map_config $($m.Name) обновлён (старый -> $backup)"
        }
    }
}

foreach ($dir in $Server) {
    $mods = Join-Path $dir "mods"
    if (-not (Test-Path $mods)) { throw "Нет папки mods: $mods" }
    $old = @(Get-ChildItem -Path $mods -Filter "*.jar" | Where-Object {
        $n = $_.Name; ($legacy | Where-Object { $n.StartsWith($_) }).Count -gt 0 })
    if ($old.Count -gt 0) {
        $backup = Join-Path $dir "mods_backup_$stamp"
        New-Item -ItemType Directory -Force -Path $backup | Out-Null
        foreach ($f in $old) { Move-Item -LiteralPath $f.FullName -Destination $backup }
        Write-Host "  $dir : $($old.Count) старых jar -> $backup"
    }
    foreach ($j in $new) { Copy-Item -LiteralPath $j.FullName -Destination $mods }
    Write-Host "  $dir : положены $($new.Name -join ', ')"
    Sync-MapConfigs $dir
    # бэкапы прошлых деплоев: последние 10 (каждый — сотни МБ jar), имя с датой — сортировка по времени
    foreach ($pattern in @((Join-Path $dir "mods_backup_*"), (Join-Path (Split-Path -Parent $dir) "maps_backup_*"))) {
        $all = @(Get-ChildItem -Path $pattern -Directory -ErrorAction SilentlyContinue | Sort-Object Name)
        if ($all.Count -gt 10) {
            $all | Select-Object -First ($all.Count - 10) | ForEach-Object {
                Remove-Item -LiteralPath $_.FullName -Recurse -Force
                Write-Host "  убран старый бэкап $($_.FullName)"
            }
        }
    }
}

if ($Start) {
    $first = $Server[0]
    $run = Join-Path $first "run.bat"
    if (-not (Test-Path $run)) { throw "Нет $run" }
    Write-Host "== Запуск $run"
    # .\run.bat — явным путём: при NoDefaultCurrentDirectoryInExePath голое run.bat cmd не находит
    Start-Process -FilePath "cmd.exe" -ArgumentList "/c", ".\run.bat" -WorkingDirectory $first
}
Write-Host "Готово."
