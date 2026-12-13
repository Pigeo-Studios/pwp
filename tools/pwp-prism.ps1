<#
.SYNOPSIS
  PWP: инстанс Prism Launcher для разработки и теста на локальном стенде — одной командой.

.DESCRIPTION
  Создаёт (или обновляет) инстанс Prism «1.20.1» — тот же, в который кладёт jar tools\pwp-local.ps1 (второй инстанс
  не заводить) — с той же сборкой, что у игроков:
    - Minecraft 1.20.1 + Forge той же версии, что в установщике Pwpfiles (forge-installer.jar);
    - моды из Pwpfiles\mods (кроме клиента античита — он работает только с лаунчером PWP) + jar PWP из build\libs (pwp-core, pwp-game, sbwchunkload, uncomplicated-fpv из pwp-fpv, клиентский tacz-pip-scope из pwp-pip);
    - config, ганпаки tacz, pointblank, ресурспаки, шейдеры, options.txt из Pwpfiles — только недостающие файлы
      (свои настройки не перетираются; -ForceConfig — перезаписать config из Pwpfiles);
    - minecraft\config\pwp_server_host.txt = -ServerHost (по умолчанию 127.0.0.1 — локальный стенд tools\pwp-local.ps1).
  Лишние jar из mods уходят в mods_removed_<дата> (не удаляются). instance.cfg пишется только при создании:
  открытый Prism перезаписывает его сам.

  -Zip дополнительно собирает build\prism\<Name>.zip — Prism: «Добавить экземпляр» → «Импорт» → этот файл.

  Это инстанс для РАЗРАБОТКИ и стенда: вход на прод — только через лаунчер PWP (сессия, античит-агент).

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File tools\pwp-prism.ps1 -Build
.EXAMPLE
  powershell -ExecutionPolicy Bypass -File tools\pwp-prism.ps1 -Zip
#>
param(
    # один инстанс на стенд — «1.20.1»: в него же кладёт jar tools\pwp-local.ps1 (параметр -Client)
    [string]$Name = "1.20.1",
    [string]$Instances = "$env:APPDATA\PrismLauncher\instances",
    [string]$Pwpfiles = "",
    [string]$ServerHost = "127.0.0.1",
    [int]$MemoryMb = 6144,
    [string]$JavaHome = "C:\Program Files\Java\jdk-17",
    [switch]$Build,
    [switch]$ForceConfig,
    [switch]$Zip
)
$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.IO.Compression.FileSystem
$repo = Split-Path -Parent $PSScriptRoot
if (-not $Pwpfiles) {
    $Pwpfiles = if ($env:PWPFILES_DIR) { $env:PWPFILES_DIR } else { Join-Path (Split-Path -Parent $repo) "Pwpfiles" }
}
if (-not (Test-Path -LiteralPath (Join-Path $Pwpfiles "mods"))) { throw "Нет Pwpfiles\mods: $Pwpfiles (задайте -Pwpfiles или PWPFILES_DIR)" }

# ---------------------------------------------------------------- 1. Сборка и jar PWP
if ($Build) {
    Write-Host "== Сборка модов (gradlew build -x test) ..."
    Push-Location $repo
    try {
        & .\gradlew.bat build -x test "-Dorg.gradle.java.home=$JavaHome" --console=plain
        if ($LASTEXITCODE -ne 0) { throw "gradlew build упал (код $LASTEXITCODE)" }
    } finally { Pop-Location }
}
$pwpJars = @(
    (Join-Path $repo "pwp-core\build\libs\pwp-core-2.0.0.jar"),
    (Join-Path $repo "pwp-game\build\libs\pwp-game-2.0.0.jar"),
    (Get-ChildItem (Join-Path $repo "sbwchunkload\build\libs") -Filter "sbwchunkload-*.jar" -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch "sources|dev|slim" } | Select-Object -First 1 -ExpandProperty FullName),
    # дроны — форк uncomplicated-fpv из модуля pwp-fpv (заменяет оригинал из Pwpfiles)
    (Get-ChildItem (Join-Path $repo "pwp-fpv\build\libs") -Filter "uncomplicated-fpv-*.jar" -ErrorAction SilentlyContinue |
        Select-Object -First 1 -ExpandProperty FullName),
    # PiP-прицелы TaCZ — форк из модуля pwp-pip (только клиент: серверам не нужен)
    (Get-ChildItem (Join-Path $repo "pwp-pip\build\libs") -Filter "tacz-pip-scope-*.jar" -ErrorAction SilentlyContinue |
        Select-Object -First 1 -ExpandProperty FullName)
)
foreach ($j in $pwpJars) { if (-not $j -or -not (Test-Path -LiteralPath $j)) { throw "Нет jar PWP ($j) — запустите с -Build" } }

# ---------------------------------------------------------------- 2. Версия Forge как у игроков
$forge = "47.4.20"
$installer = Join-Path $Pwpfiles "forge-installer.jar"
if (Test-Path -LiteralPath $installer) {
    $z = [IO.Compression.ZipFile]::OpenRead($installer)
    try {
        $e = $z.GetEntry("install_profile.json")
        if ($e) {
            $r = New-Object IO.StreamReader($e.Open())
            $m = [regex]::Match($r.ReadToEnd(), '"version"\s*:\s*"1\.20\.1-forge-([0-9.]+)"')
            $r.Close()
            if ($m.Success) { $forge = $m.Groups[1].Value }
        }
    } finally { $z.Dispose() }
}
Write-Host "== Forge 1.20.1-$forge (как в установщике Pwpfiles)"

# ---------------------------------------------------------------- 3. Инстанс
$inst = Join-Path $Instances $Name
$mc = Join-Path $inst "minecraft"
$utf8 = New-Object Text.UTF8Encoding $false
New-Item -ItemType Directory -Force (Join-Path $mc "mods"), (Join-Path $mc "config") | Out-Null
if (Get-Process prismlauncher -ErrorAction SilentlyContinue) {
    Write-Warning "Prism открыт — новый инстанс появится в списке после перезапуска Prism или F5"
}
$cfg = Join-Path $inst "instance.cfg"
if (-not (Test-Path -LiteralPath $cfg)) {
    $cfgText = @"
[General]
ConfigVersion=1.3
InstanceType=OneSix
name=$Name
iconKey=default
AutomaticJava=true
OverrideMemory=true
MinMemAlloc=1024
MaxMemAlloc=$MemoryMb
OverrideJavaArgs=true
JvmArgs="-XX:+UseG1GC -XX:MaxGCPauseMillis=37 -XX:+ParallelRefProcEnabled -XX:+UnlockExperimentalVMOptions -XX:G1NewSizePercent=20 -XX:G1ReservePercent=20 -XX:G1HeapRegionSize=16M -XX:+DisableExplicitGC"
notes=PWP: стенд разработки (tools\\pwp-prism.ps1). Сервер — minecraft\\config\\pwp_server_host.txt
"@
    [IO.File]::WriteAllText($cfg, $cfgText.Replace("`r`n", "`n"), $utf8)
    Write-Host "== Создан инстанс $inst"
}
$pack = @"
{
    "components": [
        { "uid": "org.lwjgl3", "version": "3.3.1", "dependencyOnly": true },
        { "uid": "net.minecraft", "version": "1.20.1", "important": true },
        { "uid": "net.minecraftforge", "version": "$forge" }
    ],
    "formatVersion": 1
}
"@
[IO.File]::WriteAllText((Join-Path $inst "mmc-pack.json"), $pack.Replace("`r`n", "`n"), $utf8)

# ---------------------------------------------------------------- 4. Моды: Pwpfiles + PWP, лишнее — в сторону
$mods = Join-Path $mc "mods"
$want = @{}
foreach ($f in Get-ChildItem -LiteralPath (Join-Path $Pwpfiles "mods") -Filter "*.jar" -File) {
    # свои jar — только из build\libs (оригинал PiP-прицелов — тот же modid, два jar = краш)
    if ($f.Name -match '^pwp-|^sbwchunkload-|^uncomplicated-fpv-|^tacz-pip-scope-|^tacz-enhanced-pip-scopes-') { continue }
    # клиент античита — только с лаунчером PWP (агент + сессия); на стенде его сервера нет, без лаунчера мешает запуску
    if ($f.Name -match '^anticheat-') { continue }
    $want[$f.Name] = $f.FullName
}
foreach ($j in $pwpJars) { $want[(Split-Path -Leaf $j)] = $j }
$stamp = Get-Date -Format "yyyyMMdd_HHmmss"
$removed = 0
foreach ($f in Get-ChildItem -LiteralPath $mods -Filter "*.jar" -File) {
    if (-not $want.ContainsKey($f.Name)) {
        $dst = Join-Path $mc "mods_removed_$stamp"
        New-Item -ItemType Directory -Force $dst | Out-Null
        Move-Item -LiteralPath $f.FullName -Destination (Join-Path $dst $f.Name)
        $removed++
    }
}
$copied = 0
foreach ($k in $want.Keys) {
    $dst = Join-Path $mods $k
    $src = Get-Item -LiteralPath $want[$k]
    if (-not (Test-Path -LiteralPath $dst) -or (Get-Item -LiteralPath $dst).Length -ne $src.Length -or
            (Get-Item -LiteralPath $dst).LastWriteTimeUtc -lt $src.LastWriteTimeUtc) {
        Copy-Item -LiteralPath $src.FullName -Destination $dst -Force
        $copied++
    }
}
Write-Host ("== Моды: {0} в сборке, обновлено {1}, убрано в сторону {2}" -f $want.Count, $copied, $removed)

# ---------------------------------------------------------------- 5. Конфиги и паки (только недостающее)
function Copy-Missing([string]$from, [string]$to, [bool]$overwrite) {
    if (-not (Test-Path -LiteralPath $from)) { return 0 }
    $n = 0
    $base = (Get-Item -LiteralPath $from).FullName.TrimEnd('\')
    foreach ($f in Get-ChildItem -LiteralPath $from -Recurse -File -Force) {
        if ($f.Name -eq ".metadata.json") { continue }
        $rel = $f.FullName.Substring($base.Length + 1)
        $dst = Join-Path $to $rel
        if ($overwrite -or -not (Test-Path -LiteralPath $dst)) {
            New-Item -ItemType Directory -Force (Split-Path -Parent $dst) | Out-Null
            Copy-Item -LiteralPath $f.FullName -Destination $dst -Force
            $n++
        }
    }
    return $n
}
$c = Copy-Missing (Join-Path $Pwpfiles "config") (Join-Path $mc "config") ([bool]$ForceConfig)
foreach ($d in "tacz", "pointblank", "resourcepacks", "shaderpacks") {
    $c += Copy-Missing (Join-Path $Pwpfiles $d) (Join-Path $mc $d) $false
}
$opt = Join-Path $Pwpfiles "options.txt"
if ((Test-Path -LiteralPath $opt) -and -not (Test-Path -LiteralPath (Join-Path $mc "options.txt"))) {
    Copy-Item -LiteralPath $opt -Destination (Join-Path $mc "options.txt"); $c++
}
[IO.File]::WriteAllText((Join-Path $mc "config\pwp_server_host.txt"), $ServerHost, $utf8)
Write-Host "== Конфиги и паки: добавлено файлов $c; сервер по кнопке «Играть» — $ServerHost"

# ---------------------------------------------------------------- 6. Zip для импорта в Prism
if ($Zip) {
    $outDir = Join-Path $repo "build\prism"
    New-Item -ItemType Directory -Force $outDir | Out-Null
    $out = Join-Path $outDir "$Name.zip"
    if (Test-Path -LiteralPath $out) { Remove-Item -LiteralPath $out }
    $instFull = (Get-Item -LiteralPath $inst).FullName.TrimEnd('\')
    $include = @("instance.cfg", "mmc-pack.json", "minecraft\mods", "minecraft\config", "minecraft\tacz",
        "minecraft\pointblank", "minecraft\resourcepacks", "minecraft\shaderpacks", "minecraft\options.txt")
    $archive = [IO.Compression.ZipFile]::Open($out, [IO.Compression.ZipArchiveMode]::Create)
    try {
        foreach ($rel in $include) {
            $p = Join-Path $instFull $rel
            if (-not (Test-Path -LiteralPath $p)) { continue }
            $files = if ((Get-Item -LiteralPath $p).PSIsContainer) { Get-ChildItem -LiteralPath $p -Recurse -File -Force } else { @(Get-Item -LiteralPath $p) }
            foreach ($f in $files) {
                # пути в zip — только через «/» (с «\» Prism и TaCZ ломаются)
                $entry = $f.FullName.Substring($instFull.Length + 1).Replace('\', '/')
                [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, $f.FullName, $entry,
                    [IO.Compression.CompressionLevel]::Optimal) | Out-Null
            }
        }
    } finally { $archive.Dispose() }
    Write-Host ("== Zip для импорта: {0} ({1:N0} МБ)" -f $out, ((Get-Item -LiteralPath $out).Length / 1MB))
}
Write-Host "Готово: Prism → «$Name» → Играть. Стенд — tools\pwp-local.ps1 -Start (вход с офлайн-аккаунтом Prism)."
