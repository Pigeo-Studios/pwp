<#
.SYNOPSIS
  PWP Панель — открыть пульт управления стендом и сервером (ярлык «PWP Панель» на рабочем столе ведёт сюда).

.DESCRIPTION
  Поднимает локальный сервер панели (tools\panel\pwp_panel.py, только стандартный Python 3.11+, без окна) на
  http://127.0.0.1:8765/ и открывает его окном-приложением Edge (свой профиль, без вкладок и адресной строки).
  Уже запущенная панель не дублируется — просто открывается окно. Закрыли окно — сервер панели сам выходит через
  30 с (если не идёт сборка); запущенные им база, core, лобби и боты продолжают работать.

  Что внутри: статус и запуск/остановка всего стенда одной кнопкой (база → core и сайт → лобби → боты) без окон
  консолей, живые консоли всех частей в одном окне, сайт и публичная статистика, БД (таблицы, бэкап и
  восстановление), формы всех настроек с проверкой и историей, сборка и деплой с прогрессом.

.PARAMETER AutoStart
  Сразу включить «Авто: держать стенд запущенным» (база → core → лобби поднимаются сами).
.PARAMETER Status
  Без окна: напечатать состояние стенда и выйти.
.EXAMPLE
  powershell -ExecutionPolicy Bypass -File tools\pwp-control.ps1 -AutoStart
#>
param(
    [switch]$Status,
    [switch]$AutoStart,
    [int]$Port = 8765
)
$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $PSScriptRoot
$panel = Join-Path $PSScriptRoot "panel\pwp_panel.py"
$url = "http://127.0.0.1:$Port/"

function Show-Error([string]$text) {
    if ($Status) { Write-Error $text; exit 1 }
    Add-Type -AssemblyName System.Windows.Forms
    [void][System.Windows.Forms.MessageBox]::Show($text, "PWP Панель", "OK", "Error")
    exit 1
}

function Find-Python {
    $probe = "import sys; print(sys.executable if sys.version_info >= (3, 11) else '')"
    $py = Get-Command py.exe -ErrorAction SilentlyContinue
    if ($py) {
        $exe = (& $py.Source -3 -c $probe 2>$null | Select-Object -First 1)
        if ($exe) { return $exe.Trim() }
    }
    $python = Get-Command python.exe -ErrorAction SilentlyContinue
    if ($python) {
        $exe = (& $python.Source -c $probe 2>$null | Select-Object -First 1)
        if ($exe) { return $exe.Trim() }
    }
    return $null
}

function Test-Panel {
    try { return (Invoke-RestMethod -TimeoutSec 1 -Uri "$($url)api/hello").app -eq "pwp-panel" }
    catch { return $false }
}

$python = Find-Python
if (-not $python) { Show-Error "Нужен Python 3.11 или новее (python.org). Панель работает на стандартном Python без пакетов." }

if ($Status) {
    & $python $panel --status
    exit $LASTEXITCODE
}

if (-not (Test-Panel)) {
    $pythonw = Join-Path (Split-Path -Parent $python) "pythonw.exe"
    if (-not (Test-Path $pythonw)) { $pythonw = $python }
    $panelArgs = @("`"$panel`"", "--port", "$Port")
    if ($AutoStart) { $panelArgs += "--auto" }
    Start-Process -FilePath $pythonw -ArgumentList $panelArgs -WorkingDirectory $repo -WindowStyle Hidden
    $ok = $false
    for ($i = 0; $i -lt 60; $i++) {
        Start-Sleep -Milliseconds 200
        if (Test-Panel) { $ok = $true; break }
    }
    if (-not $ok) {
        Show-Error "Панель не запустилась за 12 с. Порт $Port занят другой программой или ошибка в панели — смотрите $env:USERPROFILE\pwp-local\panel\panel.log"
    }
}

# Окно-приложение: свой профиль Edge (или Chrome) — без вкладок и адресной строки, своя иконка на панели задач
$browsers = @(
    "${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe",
    "$env:ProgramFiles\Microsoft\Edge\Application\msedge.exe",
    "$env:ProgramFiles\Google\Chrome\Application\chrome.exe",
    "$env:LOCALAPPDATA\Google\Chrome\Application\chrome.exe"
)
$browser = $browsers | Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
if ($browser) {
    $profileDir = Join-Path $env:LOCALAPPDATA "PWP-Panel\browser"
    Start-Process -FilePath $browser -ArgumentList @(
        "--app=$url", "--user-data-dir=`"$profileDir`"", "--window-size=1500,940", "--no-first-run",
        "--no-default-browser-check", "--disable-features=Translate,msEdgeSidebarV2,msEdgeShoppingUI"
    )
} else {
    Start-Process $url
}
