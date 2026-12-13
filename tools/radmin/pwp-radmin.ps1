<#
.SYNOPSIS
  ВРЕМЕННО: игра с друзьями через Radmin VPN с ПК владельца. -On включает, -Off возвращает всё как было, -Status показывает.

.DESCRIPTION
  Костыль на первые сессии, пока нет VPS (docs\RADMIN_PLAYTEST.md). Архитектуру не меняет — только значения настроек:
    1. publicHost в config\pwp-server.json лобби и шаблона матча = Radmin-IP владельца (переброс лобби ↔ матч);
       у шаблона файла может не быть — тогда он создаётся и при -Off удаляется;
    2. voice_host в голосовом чате лобби = Radmin-IP (друг входит в лобби через 127.0.0.1 — см. pwp-radmin-player.cmd);
    3. server.host в core-config.json стенда = 0.0.0.0 (core слушает не только 127.0.0.1: лаунчеру друга нужен core);
    4. правила брандмауэра «PWP Radmin (временно)» — только на адаптере Radmin VPN: TCP лобби, матчи, core; UDP голос.
  Прежние значения — в <Local>\radmin\state.json, копии файлов — в <Local>\radmin\backup_<дата>.
  -Off: файл, который с -On никто не менял, возвращается из копии байт в байт; изменённый после -On — только поле;
  созданный — удаляется; правила брандмауэра удаляются. Изменения вступают в силу после перезапуска core и лобби.

  Брандмауэр требует прав администратора: без них скрипт сам попросит их (окно UAC) только для этого шага.

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File tools\radmin\pwp-radmin.ps1 -On
  powershell -ExecutionPolicy Bypass -File tools\radmin\pwp-radmin.ps1 -Status
  powershell -ExecutionPolicy Bypass -File tools\radmin\pwp-radmin.ps1 -Off
  powershell -ExecutionPolicy Bypass -File tools\radmin\pwp-radmin.ps1 -Off -Purge   # и удалить копии в <Local>\radmin
#>
param(
    [switch]$On,
    [switch]$Off,
    [switch]$Status,
    [switch]$Purge,
    # адрес вместо найденного на адаптере Radmin (проверка на стенде по LAN-адресу)
    [string]$Ip = "",
    # имя адаптера (InterfaceAlias); по умолчанию — тот, у которого в описании «Radmin»
    [string]$Adapter = "",
    # не трогать брандмауэр (проверка на этом же ПК: свой адрес брандмауэр не режет)
    [switch]$NoFirewall,
    [string]$Lobby = "$env:USERPROFILE\Desktop\PWP-TestLobby\lobby",
    [string]$Template = "",
    [string]$Local = "$env:USERPROFILE\pwp-local",
    # java серверов стенда (как в pwp-local.ps1): -Status ищет запрещающие правила брандмауэра для неё
    [string]$JavaHome = "C:\Program Files\Java\jdk-17",
    # внутреннее: шаг брандмауэра в окне с правами администратора
    [ValidateSet("", "add", "remove")][string]$FirewallStep = "",
    [string]$Ports = ""
)
$ErrorActionPreference = "Stop"
$RuleGroup = "PWP Radmin (временно)"
$stateDir = Join-Path $Local "radmin"
$stateFile = Join-Path $stateDir "state.json"
$utf8 = New-Object System.Text.UTF8Encoding($false)

# ------------------------------------------------------------------ брандмауэр (в т.ч. повышенный дочерний процесс)
function Test-Admin {
    $id = [Security.Principal.WindowsIdentity]::GetCurrent()
    return (New-Object Security.Principal.WindowsPrincipal($id)).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
}
function Remove-Rules {
    Get-NetFirewallRule -Group $RuleGroup -ErrorAction SilentlyContinue | Remove-NetFirewallRule
}
function Add-Rules([string]$alias, [string]$portsJson) {
    $p = $portsJson | ConvertFrom-Json
    Remove-Rules
    New-NetFirewallRule -DisplayName "$RuleGroup — игра и core (TCP)" -Group $RuleGroup -Direction Inbound -Action Allow `
        -Protocol TCP -LocalPort ([string[]]$p.tcp) -InterfaceAlias $alias -Profile Any | Out-Null
    New-NetFirewallRule -DisplayName "$RuleGroup — голос (UDP)" -Group $RuleGroup -Direction Inbound -Action Allow `
        -Protocol UDP -LocalPort ([string[]]$p.udp) -InterfaceAlias $alias -Profile Any | Out-Null
}
if ($FirewallStep) {
    # сюда попадаем только из Invoke-Firewall в окне администратора
    if ($FirewallStep -eq "add") { Add-Rules $Adapter ([Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($Ports))) }
    else { Remove-Rules }
    exit 0
}
function Invoke-Firewall([string]$step, [string]$alias, [object]$ports) {
    $json = if ($ports) { $ports | ConvertTo-Json -Compress } else { "{}" }
    if (Test-Admin) {
        if ($step -eq "add") { Add-Rules $alias $json } else { Remove-Rules }
        return
    }
    Write-Host "      Нужны права администратора — подтвердите окно Windows (UAC)."
    $b64 = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($json))
    $argList = @("-NoProfile", "-ExecutionPolicy", "Bypass", "-File", "`"$PSCommandPath`"", "-FirewallStep", $step,
        "-Adapter", "`"$alias`"", "-Ports", $b64)
    $p = Start-Process powershell.exe -Verb RunAs -WindowStyle Hidden -Wait -PassThru -ArgumentList $argList
    if ($p.ExitCode -ne 0) { throw "брандмауэр: шаг «$step» не выполнен (код $($p.ExitCode))" }
}

# ------------------------------------------------------------------ файлы: точечная правка без переформатирования
function Read-Text([string]$path) { return [IO.File]::ReadAllText($path, $utf8) }
function Write-Text([string]$path, [string]$text) { [IO.File]::WriteAllText($path, $text, $utf8) }
function Get-Sha([string]$path) { return (Get-FileHash -Algorithm SHA256 -LiteralPath $path).Hash }

# Каждая правка: файл, регулярка с группами (до)(значение)(после), строка «ключ=значение» на случай, если ключа нет
$EDITS = @(
    @{ id = "lobby_publicHost"; kind = "json" ; key = "publicHost" },
    @{ id = "template_publicHost"; kind = "json"; key = "publicHost" },
    @{ id = "lobby_voice_host"; kind = "props"; key = "voice_host" },
    @{ id = "core_host"; kind = "core" ; key = "server.host" }
)
function Get-Pattern([string]$kind, [string]$key) {
    switch ($kind) {
        "json" { return '("' + $key + '"\s*:\s*")([^"]*)(")' }
        "props" { return '(?m)^(' + $key + '=)([^\r\n]*)()' }
        "core" { return '("server"\s*:\s*\{[^{}]*?"host"\s*:\s*")([^"]*)(")' }
    }
}
function Get-Value([string]$text, [string]$kind, [string]$key) {
    $m = [regex]::Match($text, (Get-Pattern $kind $key))
    if ($m.Success) { return $m.Groups[2].Value }
    return $null
}
function Set-Value([string]$text, [string]$kind, [string]$key, [string]$value) {
    $re = [regex](Get-Pattern $kind $key)
    if ($re.IsMatch($text)) {
        $ev = [Text.RegularExpressions.MatchEvaluator] { param($m) $m.Groups[1].Value + $value + $m.Groups[3].Value }
        return $re.Replace($text, $ev, 1)
    }
    switch ($kind) {
        # ключа нет: JSON — первой строкой объекта, properties — в конец
        "json" { return ([regex]'\{').Replace($text, "{`n  `"$key`": `"$value`",", 1) }
        "props" { return $text.TrimEnd("`r", "`n") + "`r`n$key=$value`r`n" }
        "core" { throw "в core-config.json нет секции server.host — поправьте руками" }
    }
}

function Get-Paths {
    $tpl = $Template
    if (-not $tpl) { $tpl = Join-Path (Split-Path -Parent $Lobby) "PWP-Server\match_template" }
    return @{
        lobby_publicHost = Join-Path $Lobby "config\pwp-server.json"
        template_publicHost = Join-Path $tpl "config\pwp-server.json"
        lobby_voice_host = Join-Path $Lobby "config\voicechat\voicechat-server.properties"
        core_host = Join-Path $Local "core-config.json"
        template = $tpl
    }
}

# ------------------------------------------------------------------ адрес и порты
function Find-Radmin {
    $nic = $null
    if ($Adapter) { $nic = Get-NetAdapter -Name $Adapter -ErrorAction SilentlyContinue }
    else { $nic = Get-NetAdapter -ErrorAction SilentlyContinue | Where-Object { $_.InterfaceDescription -like "*Radmin*" } | Select-Object -First 1 }
    if (-not $nic) { return $null }
    $addr = Get-NetIPAddress -InterfaceIndex $nic.ifIndex -AddressFamily IPv4 -ErrorAction SilentlyContinue | Select-Object -First 1
    return @{ alias = $nic.Name; status = "$($nic.Status)"; ip = $(if ($addr) { $addr.IPAddress } else { "" }) }
}
function Get-StandPorts {
    $lobbyPort = 25565; $basePort = 25566; $maxMatches = 1; $voice = 24454; $corePort = 8080
    $props = Join-Path $Lobby "server.properties"
    if (Test-Path $props) {
        $m = [regex]::Match((Read-Text $props), '(?m)^server-port=(\d+)')
        if ($m.Success) { $lobbyPort = [int]$m.Groups[1].Value }
    }
    $srv = Join-Path $Lobby "config\pwp-server.json"
    if (Test-Path $srv) {
        $j = Read-Text $srv | ConvertFrom-Json
        if ($j.matchServers -and $j.matchServers.basePort) { $basePort = [int]$j.matchServers.basePort }
        if ($j.lobby -and $j.lobby.maxMatches) { $maxMatches = [int]$j.lobby.maxMatches }
    }
    $vc = Join-Path $Lobby "config\voicechat\voicechat-server.properties"
    if (Test-Path $vc) {
        $m = [regex]::Match((Read-Text $vc), '(?m)^port=(\d+)')
        if ($m.Success) { $voice = [int]$m.Groups[1].Value }
    }
    $core = Join-Path $Local "core-config.json"
    if (Test-Path $core) {
        $j = Read-Text $core | ConvertFrom-Json
        if ($j.server -and $j.server.port) { $corePort = [int]$j.server.port }
    }
    # номера матчей переиспользуются (наименьший свободный), запас — на 10 одновременных; голос матча N — 24454+N
    $n = [Math]::Max(10, $maxMatches)
    return [pscustomobject]@{
        tcp = @("$lobbyPort", "$basePort-$($basePort + $n - 1)", "$corePort")
        udp = @("$voice", "$(24454 + 1)-$(24454 + $n)")
    }
}

# ------------------------------------------------------------------ -Status
function Show-Status {
    $paths = Get-Paths
    $rad = Find-Radmin
    Write-Host "== Radmin VPN"
    if ($rad) { Write-Host "   адаптер «$($rad.alias)»: $($rad.status), адрес $($rad.ip)" }
    else { Write-Host "   адаптер Radmin не найден (Radmin VPN не установлен или выключен)" }
    $state = $null
    if (Test-Path $stateFile) { $state = Read-Text $stateFile | ConvertFrom-Json }
    Write-Host "== Режим: $(if ($state) { "ВКЛЮЧЁН с $($state.at), адрес $($state.ip)" } else { 'выключен' })"
    Write-Host "== Настройки"
    foreach ($e in $EDITS) {
        $p = $paths[$e.id]
        $v = if (Test-Path $p) { Get-Value (Read-Text $p) $e.kind $e.key } else { "(файла нет)" }
        if ($null -eq $v) { $v = "(ключа нет)" }
        Write-Host ("   {0,-22} {1}" -f $e.id, $v)
    }
    Write-Host "== Брандмауэр (группа «$RuleGroup»)"
    $rules = @(Get-NetFirewallRule -Group $RuleGroup -ErrorAction SilentlyContinue)
    if (-not $rules) { Write-Host "   правил нет" }
    foreach ($r in $rules) {
        $pf = $r | Get-NetFirewallPortFilter
        $ifc = ($r | Get-NetFirewallInterfaceFilter).InterfaceAlias -join ","
        Write-Host "   $($r.DisplayName): $($pf.Protocol) $($pf.LocalPort -join ','), адаптер $ifc"
    }
    # «Запретить» для java (нажатая когда-то «Отмена» в окне брандмауэра) сильнее любого «Разрешить»
    $serverJava = (Join-Path $JavaHome "bin\java.exe").ToLowerInvariant()
    $block = @(Get-NetFirewallRule -Direction Inbound -Action Block -Enabled True -ErrorAction SilentlyContinue |
        Where-Object { ([string]($_ | Get-NetFirewallApplicationFilter).Program).ToLowerInvariant() -eq $serverJava })
    if ($block) {
        Write-Host "   ВНИМАНИЕ: правила «запретить» для $serverJava ($($block.Count) шт.) — они сильнее наших. Брандмауэр"
        Write-Host "   Windows → «Дополнительные параметры» → «Правила для входящих подключений» → удалить эти правила."
        foreach ($b in $block) { Write-Host "     - $($b.DisplayName) ($($b.Profile))" }
    }
    Write-Host "== Порты (кто слушает)"
    $ports = Get-StandPorts
    $tcp = Get-NetTCPConnection -State Listen -ErrorAction SilentlyContinue
    foreach ($spec in $ports.tcp) {
        $a, $b = ($spec -split "-") + $spec | Select-Object -First 2
        $hits = $tcp | Where-Object { $_.LocalPort -ge [int]$a -and $_.LocalPort -le [int]$b } |
            Sort-Object LocalPort | ForEach-Object { "$($_.LocalAddress):$($_.LocalPort)" } | Select-Object -Unique
        Write-Host "   TCP $spec : $(if ($hits) { $hits -join ', ' } else { 'никто' })"
    }
}

# ------------------------------------------------------------------ -On
function Enable-Radmin {
    if (Test-Path $stateFile) { throw "уже включено ($stateFile). Сначала -Off или -Status." }
    $paths = Get-Paths
    $rad = Find-Radmin
    $ip = $Ip
    if (-not $ip) {
        if (-not $rad -or -not $rad.ip) { throw "Radmin VPN не найден: установите и включите его (docs\RADMIN_PLAYTEST.md) или задайте -Ip" }
        $ip = $rad.ip
    }
    if (-not ($ip -match '^\d{1,3}(\.\d{1,3}){3}$')) { throw "-Ip: нужен IPv4, а не «$ip»" }
    foreach ($k in @("lobby_publicHost", "core_host")) {
        if (-not (Test-Path $paths[$k])) { throw "нет файла $($paths[$k]) — стенд не разложен (tools\pwp-local.ps1)" }
    }
    if (-not (Test-Path $paths.template)) { throw "нет шаблона матча $($paths.template)" }
    $values = @{ lobby_publicHost = $ip; template_publicHost = $ip; lobby_voice_host = $ip; core_host = "0.0.0.0" }

    $stamp = Get-Date -Format "yyyyMMdd_HHmmss"
    $backup = Join-Path $stateDir "backup_$stamp"
    New-Item -ItemType Directory -Force $backup | Out-Null
    $changes = @()
    $n = 0
    Write-Host "== [1/2] Настройки -> $ip (копии: $backup)"
    foreach ($e in $EDITS) {
        $n++
        $p = $paths[$e.id]
        $existed = Test-Path $p
        if (-not $existed -and $e.id -eq "lobby_voice_host") { Write-Host "   $($e.id): файла нет, пропускаю"; continue }
        if ($existed) {
            $text = Read-Text $p
            Copy-Item -LiteralPath $p (Join-Path $backup "$n-$($e.id)$([IO.Path]::GetExtension($p))")
            $old = Get-Value $text $e.kind $e.key
            $new = Set-Value $text $e.kind $e.key $values[$e.id]
        } else {
            New-Item -ItemType Directory -Force (Split-Path -Parent $p) | Out-Null
            $old = $null
            $new = "{`n  `"$($e.key)`": `"$($values[$e.id])`"`n}`n"
        }
        Write-Text $p $new
        $changes += [pscustomobject]@{ id = $e.id; path = $p; existed = $existed; old = $old; new = $values[$e.id];
            sha = (Get-Sha $p); backup = $(if ($existed) { "$n-$($e.id)$([IO.Path]::GetExtension($p))" } else { $null }) }
        Write-Host ("   {0,-22} {1} -> {2}" -f $e.id, $(if ($existed) { if ($null -eq $old) { "(ключа не было)" } else { $old } } else { "(файл создан)" }), $values[$e.id])
    }
    $state = [pscustomobject]@{ at = (Get-Date -Format "yyyy-MM-dd HH:mm:ss"); ip = $ip; backup = $backup;
        firewall = $false; adapter = $null; changes = $changes }
    # состояние пишем до брандмауэра: откажут в UAC — -Off всё равно вернёт настройки
    Write-Text $stateFile ($state | ConvertTo-Json -Depth 5)

    if ($NoFirewall) { Write-Host "== [2/2] Брандмауэр: пропущен (-NoFirewall)" }
    elseif (-not $rad) { Write-Host "== [2/2] Брандмауэр: адаптера Radmin нет — правила не добавлены (друзья не подключатся)" }
    else {
        $ports = Get-StandPorts
        Write-Host "== [2/2] Брандмауэр: разрешить на «$($rad.alias)» TCP $($ports.tcp -join ',') и UDP $($ports.udp -join ',')"
        Invoke-Firewall "add" $rad.alias $ports
        $state.firewall = $true; $state.adapter = $rad.alias
        Write-Text $stateFile ($state | ConvertTo-Json -Depth 5)
    }
    Write-Host ""
    Write-Host "ВКЛЮЧЕНО. Перезапустите core и лобби (пульт: «Остановить всё» → «Запустить всё»), иначе они не узнают адрес."
    Write-Host "Друзьям: адрес $ip и файл tools\radmin\pwp-radmin-player.cmd (docs\RADMIN_PLAYTEST.md)."
}

# ------------------------------------------------------------------ -Off
function Disable-Radmin {
    $state = $null
    if (Test-Path $stateFile) { $state = Read-Text $stateFile | ConvertFrom-Json }
    if (-not $state) { Write-Host "== Режим Radmin не включён — настройки не трогаю" }
    else {
        Write-Host "== [1/2] Возврат настроек (включено было $($state.at), адрес $($state.ip))"
        $list = @($state.changes)
        [array]::Reverse($list)
        foreach ($c in $list) {
            if (-not (Test-Path $c.path)) { Write-Host "   $($c.id): файла уже нет — пропускаю"; continue }
            if (-not $c.existed) {
                if ((Get-Sha $c.path) -eq $c.sha) { Remove-Item -LiteralPath $c.path; Write-Host "   $($c.id): созданный файл удалён" }
                else {
                    # файл создали мы, но потом его дописал сервер (ключи по умолчанию): убрать только наш адрес
                    $t = Set-Value (Read-Text $c.path) "json" "publicHost" ""
                    Write-Text $c.path $t
                    Write-Host "   $($c.id): файл менялся после -On — publicHost очищен (будет адрес по умолчанию)"
                }
                continue
            }
            $bk = Join-Path $state.backup $c.backup
            if ((Get-Sha $c.path) -eq $c.sha -and (Test-Path $bk)) {
                Copy-Item -LiteralPath $bk $c.path -Force
                Write-Host "   $($c.id): восстановлен из копии"
            } else {
                $e = $EDITS | Where-Object { $_.id -eq $c.id }
                $text = Read-Text $c.path
                if ($null -eq $c.old) {
                    Write-Host "   $($c.id): ключа до -On не было, файл менялся — оставляю «$(Get-Value $text $e.kind $e.key)», проверьте руками"
                    continue
                }
                Write-Text $c.path (Set-Value $text $e.kind $e.key $c.old)
                Write-Host "   $($c.id): файл менялся после -On — вернул только значение «$($c.old)»"
            }
        }
    }
    $rules = @(Get-NetFirewallRule -Group $RuleGroup -ErrorAction SilentlyContinue)
    if ($rules) {
        Write-Host "== [2/2] Брандмауэр: удаляю правила «$RuleGroup» ($($rules.Count) шт.)"
        Invoke-Firewall "remove" "" $null
    } else { Write-Host "== [2/2] Брандмауэр: правил нет" }
    if (Test-Path $stateFile) { Remove-Item -LiteralPath $stateFile }
    if ($Purge -and (Test-Path $stateDir)) {
        Remove-Item -LiteralPath $stateDir -Recurse -Force
        Write-Host "   копии в $stateDir удалены"
    }
    Write-Host ""
    Write-Host "ВЫКЛЮЧЕНО. Перезапустите core и лобби, чтобы они вернулись к прежним адресам."
}

# ------------------------------------------------------------------ main
$picked = @(@($On, $Off, $Status) | Where-Object { $_ })
if ($picked.Count -ne 1) { throw "укажите одно: -On, -Off или -Status" }
if ($On) { Enable-Radmin }
elseif ($Off) { Disable-Radmin }
else { Show-Status }
