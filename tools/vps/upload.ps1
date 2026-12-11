# Выкладка с этого ПК на сервер (нужен OpenSSH-клиент Windows и ключ пользователя pwp, его ставит setup.sh).
#   tools\vps\upload.ps1 -Target pwp@1.2.3.4 [-Build]
# Одним архивом: 4 jar PWP (в лобби и шаблон матча), core-service.jar, map_config карт, SQL для init-db.sh, код ботов
# и планировщика (только файлы из git: config.py и токены не уезжают). На сервере раскладывает apply-upload.sh;
# прежние jar — в /opt/pwp/backups. Не нашёлся хоть один jar — ошибка, ничего не отправляется.
# -StageOnly <папка> — только собрать пакет в папку и остановиться (проверить, что поедет).
param(
    [string]$Target,
    [switch]$Build,
    [string]$StageOnly,
    [string]$JavaHome = "C:\Program Files\Java\jdk-17"
)
$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
if (-not $Target -and -not $StageOnly) { throw "Нужен -Target pwp@<IP> (или -StageOnly <папка>)" }

function Assert-Native([string]$what) {
    if ($LASTEXITCODE -ne 0) { throw "$what — код $LASTEXITCODE" }
}

if ($Build) {
    Push-Location $repo
    try {
        & "$repo\gradlew.bat" build "-Dorg.gradle.java.home=$JavaHome" --console=plain
        Assert-Native "Сборка модов упала"
        Push-Location core-service
        try {
            & .\gradlew.bat shadowJar "-Dorg.gradle.java.home=$JavaHome" --console=plain
            Assert-Native "Сборка core-service упала"
        } finally { Pop-Location }
    } finally { Pop-Location }
}

# ровно один jar на модуль: старая сборка рядом с новой или пустая папка — ошибка, а не «выложили что нашлось»
function Get-OneJar([string]$dir, [string]$prefix) {
    $path = Join-Path $repo $dir
    $found = @(Get-ChildItem -Path $path -Filter "$prefix-*.jar" -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch "-(sources|dev|plain|javadoc)\.jar$" })
    if ($found.Count -ne 1) {
        throw "Нужен ровно один $prefix-*.jar в $path (найдено $($found.Count)). Соберите: upload.ps1 -Build"
    }
    return $found[0]
}
$mods = @(
    (Get-OneJar "pwp-core\build\libs" "pwp-core"),
    (Get-OneJar "pwp-game\build\libs" "pwp-game"),
    (Get-OneJar "sbwchunkload\build\libs" "sbwchunkload"),
    (Get-OneJar "pwp-fpv\build\libs" "uncomplicated-fpv")
)
$core = Get-OneJar "core-service\build\libs" "core-service"

if (Get-Command py -ErrorAction SilentlyContinue) {
    Push-Location $repo
    try {
        & py -3 tools\check_reobf.py
        Assert-Native "check_reobf: jar не reobf — на сервер нельзя"
    } finally { Pop-Location }
}

# ---------------------------------------------------------------- пакет
$stamp = Get-Date -Format "yyyyMMdd_HHmmss"
if ($StageOnly) {
    $stage = $StageOnly
    if ((Test-Path $stage) -and @(Get-ChildItem -LiteralPath $stage -Force).Count -gt 0) { throw "Папка $stage не пуста" }
} else {
    $stage = Join-Path ([System.IO.Path]::GetTempPath()) "pwp-upload-$stamp"
}
foreach ($d in "mods", "core", "maps", "db", "code") { New-Item -ItemType Directory -Force -Path (Join-Path $stage $d) | Out-Null }
foreach ($j in $mods) { Copy-Item -LiteralPath $j.FullName -Destination (Join-Path $stage "mods") }
Copy-Item -LiteralPath $core.FullName -Destination (Join-Path $stage "core\core-service.jar")
# версия core (/api/v1/version): файлы пишет сборка core-service (writeVersionFiles)
foreach ($f in "version.txt", "commit.txt", "changelog.txt") {
    $src = Join-Path $repo "core-service\$f"
    if (Test-Path -LiteralPath $src) { Copy-Item -LiteralPath $src -Destination (Join-Path $stage "core\$f") }
}

# карты — папки maps\<карта> с map_config.json (киты и пулы техники потом — pwp_content.py push)
Get-ChildItem (Join-Path $repo "maps") -Directory |
    Where-Object { Test-Path (Join-Path $_.FullName "map_config.json") } |
    ForEach-Object { Copy-Item -LiteralPath $_.FullName -Destination (Join-Path $stage "maps") -Recurse }

$sql = @{
    "core-service\sql\schema.sql"                         = "schema.sql"
    "core-service\sql\migration_add_skins_cases.sql"      = "migration_add_skins_cases.sql"
    "core-service\sql\migration_add_faction_vehicles.sql" = "migration_add_faction_vehicles.sql"
    "core-service\sql\migration_add_vehicle_category.sql" = "migration_add_vehicle_category.sql"
    "core-service\sql\seed_skins.sql"                     = "seed_skins.sql"
    "maps\kits\import.sql"                                = "kits.sql"
    "maps\vehicles\import.sql"                            = "vehicles.sql"
    "maps\vehicles\divisions.sql"                         = "divisions.sql"
}
foreach ($e in $sql.GetEnumerator()) {
    Copy-Item -LiteralPath (Join-Path $repo $e.Key) -Destination (Join-Path $stage "db\$($e.Value)")
}

$tracked = @(& git -C $repo -c core.quotepath=off ls-files bots pwp-scheduler)
Assert-Native "git ls-files (боты и планировщик берутся только из git)"
foreach ($rel in $tracked) {
    $dst = Join-Path (Join-Path $stage "code") $rel.Replace("/", "\")
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $dst) | Out-Null
    Copy-Item -LiteralPath (Join-Path $repo $rel) -Destination $dst
}

# серверная половина едет в том же пакете (переводы строк — LF, bash не понимает CRLF)
$apply = [System.IO.File]::ReadAllText((Join-Path $PSScriptRoot "apply-upload.sh")).Replace("`r`n", "`n")
[System.IO.File]::WriteAllText((Join-Path $stage "apply-upload.sh"), $apply, (New-Object System.Text.UTF8Encoding($false)))

if ($StageOnly) { Write-Host "Пакет собран: $stage (не отправлен)"; return }

# ---------------------------------------------------------------- отправка
# явный путь: tar из Git на PATH принял бы «C:\…» за адрес другой машины
$tar = Join-Path $env:SystemRoot "System32\tar.exe"
$archive = "$stage.tgz"
try {
    & $tar -czf $archive -C $stage .
    Assert-Native "tar"
    ssh $Target "mkdir -p /opt/pwp/staging/$stamp"
    Assert-Native "ssh $Target (ключ пользователя pwp ставит setup.sh)"
    scp $archive "${Target}:/opt/pwp/staging/$stamp.tgz"
    Assert-Native "scp"
    $d = "/opt/pwp/staging/$stamp"
    ssh $Target "tar -xzf $d.tgz -C $d && rm $d.tgz && bash $d/apply-upload.sh"
    Assert-Native "Раскладка на сервере"
} finally {
    Remove-Item -LiteralPath $archive -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $stage -Recurse -Force -ErrorAction SilentlyContinue
}
$server = $Target -replace "^.*@", ""
Write-Host ""
Write-Host "Выложено. Перезапуск (от root, в пустое время — идущие матчи закроются):"
Write-Host "  ssh root@$server systemctl restart pwp-core pwp-lobby pwp-bots pwp-scheduler"
