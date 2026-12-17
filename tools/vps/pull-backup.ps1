# Копия последнего дампа БД с сервера на этот ПК (копия вне сервера) и проверка, что он целый.
#   tools\vps\pull-backup.ps1 -Target pwp@1.2.3.4 [-Dest <папка>]
# Раз в день — Планировщиком Windows (команда в docs/VPS_DEPLOY.md). Ключ SSH без пароля или через ssh-agent.
param(
    [Parameter(Mandatory = $true)][string]$Target,
    [string]$Dest = "$env:USERPROFILE\pwp-backups",
    [int]$MaxAgeHours = 13
)
$ErrorActionPreference = "Stop"
New-Item -ItemType Directory -Force -Path $Dest | Out-Null

$latest = ssh -o BatchMode=yes $Target "ls -1t /opt/pwp/backups/pwp_core-*.sql.gz | head -n 1"
if ($LASTEXITCODE -ne 0 -or -not $latest) { throw "На сервере $Target не нашлось дампа (или не пускает по ключу)" }
$latest = "$latest".Trim()
$file = Join-Path $Dest ($latest -replace "^.*/", "")
scp -o BatchMode=yes "${Target}:$latest" $file
if ($LASTEXITCODE -ne 0) { throw "scp: код $LASTEXITCODE" }

# архив распаковывается до конца, а дамп дописан (mysqldump ставит «Dump completed» последней строкой)
$last = ""
$stream = [System.IO.File]::OpenRead($file)
try {
    $gzip = New-Object System.IO.Compression.GZipStream($stream, [System.IO.Compression.CompressionMode]::Decompress)
    $reader = New-Object System.IO.StreamReader($gzip, [System.Text.Encoding]::UTF8)
    while ($null -ne ($line = $reader.ReadLine())) { if ($line.Trim()) { $last = $line } }
    $reader.Dispose()
} finally { $stream.Dispose() }
if ($last -notmatch "Dump completed") { throw "Дамп оборван: $file" }

if ($file -match "-(\d{8})-(\d{4})\.sql\.gz$") {
    $at = [datetime]::ParseExact($Matches[1] + $Matches[2], "yyyyMMddHHmm", $null)
    # время в имени — по часам сервера (обычно UTC)
    $age = ([datetime]::UtcNow - $at).TotalHours
    if ($age -gt $MaxAgeHours) { throw "Свежего дампа нет: последнему $([int]$age) ч — смотрите systemctl status pwp-backup" }
}
# метка на сервере «ПК забрал целую копию»: старше 48 ч — healthcheck.sh пришлёт владельцу тревогу
ssh -o BatchMode=yes $Target "touch /opt/pwp/backups/.pulled-by-pc"
if ($LASTEXITCODE -ne 0) { Write-Warning "Копия цела, но метку на сервере не поставить (ssh: код $LASTEXITCODE) — через 48 ч придёт тревога" }
Write-Host "Копия: $file ($([int]((Get-Item $file).Length / 1KB)) КБ)"
