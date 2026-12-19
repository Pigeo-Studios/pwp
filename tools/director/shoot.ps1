<#
.SYNOPSIS
  Съёмка «Режиссёра» без рук одной командой: стенд :25590 → клиент со сценарием → кадры и лист-обзор.

.DESCRIPTION
  1. Нет стенда или -NewStand — пересоздаёт его (tools\director\stand.ps1: чистая карта takmachka, роль match).
  2. Сервер стенда не запущен — запускает без окна (лог — <стенд>\..\server.log) и ждёт RCON.
  3. Prism должен быть закрыт: открытый Prism перезаписывает instance.cfg. Скрипт дописывает в JvmArgs инстанса
     -Dpwp.director.autotest=<сценарий>, запускает клиент сразу на 127.0.0.1:25590 и сам жмёт «Yes» в окне Prism
     о нехватке памяти.
  4. Сценарий кончается строкой quit — клиент закрывается; скрипт закрывает Prism и ВОЗВРАЩАЕТ прежние JvmArgs
     (и при ошибке/Ctrl+C тоже).
  5. Кадры — в minecraft\screenshots\director_<сцена>_<время> инстанса + contact_sheet.png (sheet.py).
  -Record — писать видео окна клиента 1920x1080 60 к/с со звуком игры в <кадры>\take.mp4 (tools\director\record.py:
  um win record по PID клиента; старт — когда мир загружен и сценарий пошёл, конец — выход клиента или -Seconds).
  На время съёмки instance.cfg получает окно -Width x -Height, options.txt — fullscreen:false, maxFps:60; после
  съёмки оба файла возвращаются как были. В сценарии для видео не должно быть burst/shot (кадр F2 тормозит).
  -StopServer — после съёмки остановить стенд (RCON stop). Сценарии — tools\director\scenes\*.txt, формат —
  шапка DirectorAutoTest.java.

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File tools\director\shoot.ps1 -Scene assault_rain
.EXAMPLE
  powershell -ExecutionPolicy Bypass -File tools\director\shoot.ps1 -Scene column_sunset -NewStand -StopServer
#>
param(
    [Parameter(Mandatory = $true)][string]$Scene,
    [switch]$NewStand,
    [switch]$StopServer,
    [string]$Instance = "1.20.1",
    [string]$Instances = "$env:APPDATA\PrismLauncher\instances",
    [string]$Prism = "$env:LOCALAPPDATA\Programs\PrismLauncher\prismlauncher.exe",
    [string]$StandDir = "$env:USERPROFILE\pwp-director-stand\match",
    [int]$TimeoutMin = 20,
    [switch]$Record,
    # писать курсор мыши (ручные кадры с интерфейсом)
    [switch]$Cursor,
    [switch]$NoShaders,
    [string]$ShaderPack = "ComplementaryReimagined_r5.8.1.zip",
    # настройки пака на время записи (дымка); файл <пак>.txt в shaderpacks после записи возвращается как был
    [string]$ShaderOpts = "",
    # дальность прорисовки на время записи: туман шейдера на границе считается от неё, при 32 чанках край прогрузки
    # сервера (12-22) открыт; 16 — край под туманом и выше fps
    [int]$RenderDistance = 16,
    [int]$Seconds = 600,
    [int]$Width = 1920,
    [int]$Height = 1080
)
$ErrorActionPreference = "Stop"
$here = $PSScriptRoot
if (-not $ShaderOpts) { $ShaderOpts = Join-Path $here "trailer\shader_opts.txt" }
$utf8 = New-Object Text.UTF8Encoding $false
$env:PYTHONIOENCODING = "utf-8"

# ---------------------------------------------------------------- сценарий
$sceneFile = if (Test-Path $Scene) { (Resolve-Path $Scene).Path } else { Join-Path $here "scenes\$Scene.txt" }
if (-not (Test-Path $sceneFile)) {
    $list = (Get-ChildItem (Join-Path $here "scenes") -Filter *.txt | ForEach-Object BaseName) -join ", "
    throw "Нет сценария $Scene (есть: $list)"
}
if ($sceneFile -match '\s') { throw "Путь сценария с пробелом не пройдёт в JvmArgs Prism: $sceneFile" }
$sceneName = [IO.Path]::GetFileNameWithoutExtension($sceneFile)
$inst = Join-Path $Instances $Instance
$mc = Join-Path $inst "minecraft"
$cfg = Join-Path $inst "instance.cfg"
if (-not (Test-Path $cfg)) { throw "Нет инстанса Prism $inst (tools\pwp-prism.ps1)" }
if (-not (Test-Path $Prism)) { throw "Нет Prism: $Prism (задайте -Prism)" }
if (Get-Process prismlauncher -ErrorAction SilentlyContinue) { throw "Закройте Prism: открытый он перезапишет instance.cfg" }

function Test-Port([int]$port) {
    $c = New-Object Net.Sockets.TcpClient
    try { $c.Connect("127.0.0.1", $port); return $true } catch { return $false } finally { $c.Close() }
}

# ---------------------------------------------------------------- стенд
if ($NewStand -or -not (Test-Path $StandDir)) {
    if (Test-Port 25590) { throw "Стенд :25590 запущен — остановите его (py -3 tools\director\rcon.py stop), потом -NewStand" }
    Write-Host "== Пересоздаю стенд $StandDir"
    & (Join-Path $here "stand.ps1") -Dir $StandDir
}
# всегда свежий сервер перед клиентом: сторож матча гасит пустой сервер через ~3 мин, а клиент грузится 1,5 мин
if (Test-Port 25590) {
    Write-Host "== Стенд уже запущен — перезапускаю (иначе сторож пустого матча успеет его погасить)"
    & py -3 (Join-Path $here "rcon.py") "stop" | Out-Null
    $deadline = (Get-Date).AddSeconds(120)
    while ((Test-Port 25590) -and (Get-Date) -lt $deadline) { Start-Sleep -Seconds 2 }
    Start-Sleep -Seconds 3
}
if (-not (Test-Port 25590)) {
    $log = Join-Path (Split-Path -Parent $StandDir) "server.log"
    Write-Host "== Запускаю сервер стенда (лог $log)"
    Start-Process cmd.exe -ArgumentList "/c .\run.bat nogui > `"$log`" 2>&1" -WorkingDirectory $StandDir -WindowStyle Hidden
    $deadline = (Get-Date).AddMinutes(6)
    while (-not (Test-Port 25591)) {
        if ((Get-Date) -gt $deadline) { throw "Сервер стенда не поднялся за 6 мин — смотрите $log" }
        Start-Sleep -Seconds 3
    }
    Write-Host "== Сервер стенда готов"
}

# ---------------------------------------------------------------- клиент
$cfgText = [IO.File]::ReadAllText($cfg)
$m = [regex]::Match($cfgText, '(?m)^JvmArgs=(.*)$')
$origLine = if ($m.Success) { $m.Value } else { $null }
$origArgs = if ($m.Success) { $m.Groups[1].Value.Trim().Trim('"') } else { "" }
$baseArgs = ($origArgs -replace '\s*-Dpwp\.director\.autotest=\S+', '').Trim()
$newLine = 'JvmArgs="' + ("$baseArgs -Dpwp.director.autotest=" + ($sceneFile -replace '\\', '/')).Trim() + '"'

# полные копии instance.cfg и options.txt: на съёмку меняем окно, потом возвращаем байт в байт
$opts = Join-Path $mc "options.txt"
$cfgBackup = $cfgText
$optsBackup = if (Test-Path $opts) { [IO.File]::ReadAllText($opts) } else { $null }
# шейдеры на съёмку (Oculus): config/oculus.properties, после съёмки возвращаем байт в байт
$oculus = Join-Path $mc "config\oculus.properties"
$oculusBackup = if (Test-Path $oculus) { [IO.File]::ReadAllText($oculus) } else { $null }
$packOpts = Join-Path $mc "shaderpacks\$ShaderPack.txt"
$packOptsBackup = if (Test-Path $packOpts) { [IO.File]::ReadAllText($packOpts) } else { $null }

function Restore-Cfg {
    if ($Record) {
        [IO.File]::WriteAllText($cfg, $cfgBackup, $utf8)
        if ($null -ne $optsBackup) { [IO.File]::WriteAllText($opts, $optsBackup, $utf8) }
        if ($null -ne $oculusBackup) { [IO.File]::WriteAllText($oculus, $oculusBackup, $utf8) }
        if ($null -ne $packOptsBackup) { [IO.File]::WriteAllText($packOpts, $packOptsBackup, $utf8) }
        elseif (Test-Path $packOpts) { Remove-Item $packOpts -Force }
        return
    }
    $t = [IO.File]::ReadAllText($cfg)
    # строка целиком через MatchEvaluator: в JvmArgs бывают $ и \, шаблон замены их бы съел
    if ($origLine) { $t = [regex]::Replace($t, '(?m)^JvmArgs=.*$', { param($x) $origLine }) }
    else { $t = [regex]::Replace($t, '(?m)^JvmArgs=.*\r?\n?', '') }
    [IO.File]::WriteAllText($cfg, $t, $utf8)
}

$shots = Join-Path $mc "screenshots\director"
$stamp = Get-Date -Format "yyyyMMdd_HHmmss"
if (Test-Path $shots) { Rename-Item $shots "director_prev_$stamp" }

try {
    $t = if ($m.Success) { [regex]::Replace($cfgText, '(?m)^JvmArgs=.*$', { param($x) $newLine }) }
         else { $cfgText -replace '(?m)^\[General\]\r?$', "[General]`n$newLine" }
    if ($Record) {
        $t = [regex]::Replace($t, '(?m)^MinecraftWinWidth=.*$', "MinecraftWinWidth=$Width")
        $t = [regex]::Replace($t, '(?m)^MinecraftWinHeight=.*$', "MinecraftWinHeight=$Height")
        $t = [regex]::Replace($t, '(?m)^LaunchMaximized=.*$', 'LaunchMaximized=false')
        if ($t -notmatch '(?m)^MinecraftWinWidth=') { $t = $t -replace '(?m)^\[General\]\r?$', "[General]`nMinecraftWinWidth=$Width`nMinecraftWinHeight=$Height`nOverrideWindow=true" }
        if ($null -ne $optsBackup) {
            $o = $optsBackup
            foreach ($kv in @(@('fullscreen','false'), @('maxFps','60'), @('overrideWidth','0'), @('overrideHeight','0'),
                    @('renderDistance', "$RenderDistance"))) {
                $o = [regex]::Replace($o, "(?m)^$($kv[0]):.*$", "$($kv[0]):$($kv[1])")
            }
            [IO.File]::WriteAllText($opts, $o, $utf8)
        }
    }
    if ($Record -and -not $NoShaders -and $null -ne $oculusBackup) {
        $x = [regex]::Replace($oculusBackup, '(?m)^shaderPack=.*$', "shaderPack=$ShaderPack")
        $x = [regex]::Replace($x, '(?m)^enableShaders=.*$', 'enableShaders=true')
        [IO.File]::WriteAllText($oculus, $x, $utf8)
        if ($ShaderOpts -and (Test-Path $ShaderOpts)) {
            # Iris читает настройки пака из <пак>.txt; поверх прежних ключей — наши
            $kv = [ordered]@{}
            if ($null -ne $packOptsBackup) {
                foreach ($l in $packOptsBackup -split "`r?`n") { if ($l -match '^([^#=]+)=(.*)$') { $kv[$matches[1].Trim()] = $matches[2] } }
            }
            foreach ($l in [IO.File]::ReadAllLines($ShaderOpts)) { if ($l -match '^([^#=]+)=(.*)$') { $kv[$matches[1].Trim()] = $matches[2].Trim() } }
            [IO.File]::WriteAllText($packOpts, (($kv.Keys | ForEach-Object { "$_=$($kv[$_])" }) -join "`n") + "`n", $utf8)
        }
    }
    [IO.File]::WriteAllText($cfg, $t, $utf8)
    Write-Host "== Клиент со сценарием $sceneName"
    Start-Process $Prism -ArgumentList "--launch", $Instance, "--server", "127.0.0.1:25590"

    # окно Prism «Недостаток свободной памяти» — Yes; ждём java клиента
    Add-Type -AssemblyName UIAutomationClient
    $ua = [System.Windows.Automation.AutomationElement]
    $yes = New-Object System.Windows.Automation.PropertyCondition($ua::NameProperty, "Yes")
    $client = $null
    $deadline = (Get-Date).AddMinutes(3)
    while (-not $client) {
        if ((Get-Date) -gt $deadline) { throw "Клиент не запустился за 3 мин" }
        $p = Get-Process prismlauncher -ErrorAction SilentlyContinue
        if ($p) {
            foreach ($w in $ua::RootElement.FindAll([System.Windows.Automation.TreeScope]::Children,
                    [System.Windows.Automation.Condition]::TrueCondition)) {
                if ($w.Current.ProcessId -ne $p.Id) { continue }
                $b = $w.FindFirst([System.Windows.Automation.TreeScope]::Descendants, $yes)
                if ($b) { $b.GetCurrentPattern([System.Windows.Automation.InvokePattern]::Pattern).Invoke() }
            }
        }
        $client = Get-CimInstance Win32_Process -Filter "Name='javaw.exe' OR Name='java.exe'" |
            Where-Object { $_.CommandLine -like "*instances*$Instance*" } | Select-Object -First 1
        Start-Sleep -Seconds 2
    }
    Write-Host "== Клиент запущен (PID $($client.ProcessId)), жду конца сценария (до $TimeoutMin мин)"
    $rec = $null
    if ($Record) {
        $take = Join-Path (Join-Path $mc "screenshots") "director_${sceneName}_$stamp"
        New-Item -ItemType Directory -Force $take | Out-Null
        $recArgs = @("-3", (Join-Path $here "record.py"), "--pid", $client.ProcessId, "--out", (Join-Path $take "take"),
            "--log", (Join-Path $mc "logs\latest.log"), "--max-seconds", $Seconds)
        if ($Cursor) { $recArgs += "--cursor" }
        $rec = Start-Process py -ArgumentList $recArgs -PassThru -NoNewWindow -RedirectStandardOutput (Join-Path $take "record.log")
        Write-Host "== Запись: $take\take.mp4 (PID записи $($rec.Id))"
    }
    $deadline = (Get-Date).AddMinutes($TimeoutMin)
    while (Get-Process -Id $client.ProcessId -ErrorAction SilentlyContinue) {
        if ((Get-Date) -gt $deadline) {
            Write-Warning "Сценарий не закончился за $TimeoutMin мин — закрываю клиент"
            Stop-Process -Id $client.ProcessId -Force
            break
        }
        Start-Sleep -Seconds 5
    }
    if ($rec) { $rec.WaitForExit(900000) | Out-Null }
} finally {
    Get-Process prismlauncher -ErrorAction SilentlyContinue | Stop-Process -Force
    Start-Sleep -Seconds 1
    Restore-Cfg
    Write-Host "== JvmArgs инстанса возвращены"
}

# ---------------------------------------------------------------- кадры
if (Test-Path $shots) {
    $dest = Join-Path $mc "screenshots\director_${sceneName}_$stamp"
    if (Test-Path $dest) { Move-Item (Join-Path $shots "*") $dest -Force; Remove-Item $shots -Force }  # папка записи уже есть
    else { Rename-Item $shots (Split-Path -Leaf $dest) }
    $n = (Get-ChildItem $dest -Filter *.png).Count
    & py -3 (Join-Path $here "sheet.py") $dest | Out-Null
    Write-Host "== Кадров: $n — $dest (лист: contact_sheet.png)"
} elseif (-not $Record) {
    Write-Warning "Кадров нет — смотрите $mc\logs\latest.log, строки [DIRECTOR-TEST]"
}
if ($StopServer) {
    & py -3 (Join-Path $here "rcon.py") "pwpbot remove" "stop" | Out-Null
    Write-Host "== Стенд остановлен"
}
