<#
.SYNOPSIS
  ВРЕМЕННО: игра с друзьями через Radmin VPN с ПК владельца. -On включает, -Off возвращает всё как было, -Status показывает.

.DESCRIPTION
  Костыль на первые сессии, пока нет VPS (docs\RADMIN_PLAYTEST.md). Архитектуру не меняет — только значения настроек:
    1. publicHost в config\pwp-server.json лобби и шаблона матча = Radmin-IP владельца (переброс лобби ↔ матч);
       у шаблона файла может не быть — тогда он создаётся и при -Off удаляется;
    2. voice_host в голосовом чате лобби = Radmin-IP (друг входит в лобби через 127.0.0.1 — см. pwp-radmin-player.cmd);
    3. server.host в core-config.json стенда = 0.0.0.0 (лаунчеру друга нужен core);
    4. проверка аккаунтов, как на живом сервере: online-mode=true в лобби, run.bat шаблона ставит матчу true вместо
       false, в user_jvm_args.txt лобби и шаблона — authlib-injector на core стенда; jar authlib-injector кладётся,
       если его нет (берётся у живого сервера или из Pwpfiles). Без этого любой в сети Radmin зашёл бы под ником
       владельца с его правами;
    5. брандмауэр, группа «PWP Radmin (временно)»: на адаптере Radmin — TCP лобби, матчи, core и UDP голос;
       «запретить» на всех адаптерах — core для всех, кроме подсети Radmin, и RCON лобби для всех (свой ПК не режется).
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
    # откуда взять authlib-injector.jar, если его нет в лобби/шаблоне: первый найденный
    [string[]]$AuthlibSources = @("$env:USERPROFILE\Desktop\PWP-Server\authlib-injector.jar",
        "$env:USERPROFILE\Desktop\Pwpfiles\authlib-injector.jar"),
    # внутреннее: шаг брандмауэра в окне с правами администратора
    [ValidateSet("", "add", "remove")][string]$FirewallStep = "",
    [string]$Plan = ""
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
function Add-Rules([string]$planJson) {
    $p = $planJson | ConvertFrom-Json
    Remove-Rules
    New-NetFirewallRule -DisplayName "$RuleGroup — игра и core (TCP)" -Group $RuleGroup -Direction Inbound -Action Allow `
        -Protocol TCP -LocalPort ([string[]]$p.tcp) -InterfaceAlias $p.alias -Profile Any | Out-Null
    New-NetFirewallRule -DisplayName "$RuleGroup — голос (UDP)" -Group $RuleGroup -Direction Inbound -Action Allow `
        -Protocol UDP -LocalPort ([string[]]$p.udp) -InterfaceAlias $p.alias -Profile Any | Out-Null
    # «запретить» сильнее любого «разрешить» (в т.ч. старых широких правил для java.exe)
    foreach ($b in @($p.block)) {
        New-NetFirewallRule -DisplayName "$RuleGroup — закрыть $($b.name)" -Group $RuleGroup -Direction Inbound -Action Block `
            -Protocol TCP -LocalPort ([string]$b.port) -RemoteAddress ([string[]]$b.remote) -Profile Any | Out-Null
    }
}
if ($FirewallStep) {
    # сюда попадаем только из Invoke-Firewall в окне администратора
    if ($FirewallStep -eq "add") { Add-Rules ([Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($Plan))) }
    else { Remove-Rules }
    exit 0
}
function Invoke-Firewall([string]$step, [object]$plan) {
    $json = if ($plan) { $plan | ConvertTo-Json -Compress -Depth 5 } else { "{}" }
    if (Test-Admin) {
        if ($step -eq "add") { Add-Rules $json } else { Remove-Rules }
        return
    }
    Write-Host "      Нужны права администратора — подтвердите окно Windows (UAC)."
    $b64 = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($json))
    $argList = @("-NoProfile", "-ExecutionPolicy", "Bypass", "-File", "`"$PSCommandPath`"", "-FirewallStep", $step, "-Plan", $b64)
    $p = Start-Process powershell.exe -Verb RunAs -WindowStyle Hidden -Wait -PassThru -ArgumentList $argList
    if ($p.ExitCode -ne 0) { throw "брандмауэр: шаг «$step» не выполнен (код $($p.ExitCode))" }
}

# Адреса IPv4 «все, кроме» заданных диапазонов (+ весь IPv6, кроме ::1) — для RemoteAddress правила «запретить»
function ConvertTo-UInt([string]$ip) {
    $b = ([Net.IPAddress]::Parse($ip)).GetAddressBytes()
    return ([uint32]$b[0] -shl 24) + ([uint32]$b[1] -shl 16) + ([uint32]$b[2] -shl 8) + [uint32]$b[3]
}
function ConvertFrom-UInt([uint32]$v) {
    return "{0}.{1}.{2}.{3}" -f (($v -shr 24) -band 255), (($v -shr 16) -band 255), (($v -shr 8) -band 255), ($v -band 255)
}
function Get-Complement([object[]]$exclude) {
    # $exclude: пары @(начало, конец) как uint32
    $out = @()
    $next = [uint64]0
    # List, не конвейер: один диапазон конвейер развернул бы в два числа
    $list = New-Object System.Collections.Generic.List[object]
    foreach ($e in $exclude) { $list.Add($e) }
    $list.Sort([Comparison[object]] { param($x, $y) ([uint32]$x[0]).CompareTo([uint32]$y[0]) })
    foreach ($r in $list) {
        if ([uint64]$r[0] -gt $next) { $out += "$(ConvertFrom-UInt ([uint32]$next))-$(ConvertFrom-UInt ([uint32]($r[0] - 1)))" }
        $next = [Math]::Max($next, [uint64]$r[1] + 1)
    }
    if ($next -le [uint64][uint32]::MaxValue) { $out += "$(ConvertFrom-UInt ([uint32]$next))-255.255.255.255" }
    return $out + @("::2-ffff:ffff:ffff:ffff:ffff:ffff:ffff:ffff")
}
function Get-Subnet([string]$ip, [int]$prefix) {
    $v = ConvertTo-UInt $ip
    $mask = if ($prefix -le 0) { [uint32]0 } else { [uint32]([uint64][uint32]::MaxValue -shl (32 - $prefix) -band [uint32]::MaxValue) }
    $lo = $v -band $mask
    return , @([uint32]$lo, [uint32]($lo + ([uint32]::MaxValue -bxor $mask)))
}

# ------------------------------------------------------------------ файлы: точечная правка без переформатирования
function Read-Text([string]$path) { return [IO.File]::ReadAllText($path, $utf8) }
function Write-Text([string]$path, [string]$text) { [IO.File]::WriteAllText($path, $text, $utf8) }
function Get-Sha([string]$path) { return (Get-FileHash -Algorithm SHA256 -LiteralPath $path).Hash }

$EDITS = @(
    @{ id = "lobby_publicHost"; kind = "json"; key = "publicHost" },
    @{ id = "template_publicHost"; kind = "json"; key = "publicHost" },
    @{ id = "lobby_voice_host"; kind = "props"; key = "voice_host" },
    @{ id = "core_host"; kind = "core"; key = "server.host" },
    @{ id = "lobby_online_mode"; kind = "props"; key = "online-mode" },
    @{ id = "template_runbat_online"; kind = "runbat"; key = "online-mode" },
    @{ id = "lobby_authlib"; kind = "jvmline"; key = "-javaagent:authlib-injector.jar" },
    @{ id = "template_authlib"; kind = "jvmline"; key = "-javaagent:authlib-injector.jar" }
)
function Get-Pattern([string]$kind, [string]$key) {
    switch ($kind) {
        "json" { return '("' + $key + '"\s*:\s*")([^"]*)(")' }
        "props" { return '(?m)^(' + [regex]::Escape($key) + '=)([^\r\n]*)()' }
        "core" { return '("server"\s*:\s*\{[^{}]*?"host"\s*:\s*")([^"]*)(")' }
        # run.bat шаблона: «-replace '^online-mode=.*','online-mode=false'» — меняем только значение
        "runbat" { return "(,'online-mode=)(true|false)(')" }
        "jvmline" { return '(?m)^()(' + [regex]::Escape($key) + '=[^\r\n]*)()' }
    }
}
function Get-Value([string]$text, [string]$kind, [string]$key) {
    $m = [regex]::Match($text, (Get-Pattern $kind $key))
    if ($m.Success) { return $m.Groups[2].Value }
    return $null
}
function Set-Value([string]$text, [string]$kind, [string]$key, [string]$value) {
    $re = [regex](Get-Pattern $kind $key)
    if ($kind -eq "jvmline" -and -not $value) {
        # убрать строку целиком (её не было до -On)
        return ([regex]('(?m)^' + [regex]::Escape($key) + '=[^\r\n]*\r?\n?')).Replace($text, "")
    }
    if ($re.IsMatch($text)) {
        $ev = [Text.RegularExpressions.MatchEvaluator] { param($m) $m.Groups[1].Value + $value + $m.Groups[3].Value }
        return $re.Replace($text, $ev, 1)
    }
    switch ($kind) {
        # ключа нет: JSON — первой строкой объекта, остальное — строкой в конец
        "json" { return ([regex]'\{').Replace($text, "{`n  `"$key`": `"$value`",", 1) }
        "props" { return $text.TrimEnd("`r", "`n") + "`r`n$key=$value`r`n" }
        "jvmline" { return $text.TrimEnd("`r", "`n") + "`r`n$value`r`n" }
        "core" { throw "в core-config.json нет секции server.host — поправьте руками" }
        "runbat" { throw "run.bat шаблона не похож на стенд (нет замены online-mode) — проверьте руками" }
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
        lobby_online_mode = Join-Path $Lobby "server.properties"
        template_runbat_online = Join-Path $tpl "run.bat"
        lobby_authlib = Join-Path $Lobby "user_jvm_args.txt"
        template_authlib = Join-Path $tpl "user_jvm_args.txt"
        lobby_jar = Join-Path $Lobby "authlib-injector.jar"
        template_jar = Join-Path $tpl "authlib-injector.jar"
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
    return @{ alias = $nic.Name; status = "$($nic.Status)"; ip = $(if ($addr) { $addr.IPAddress } else { "" });
        prefix = $(if ($addr) { [int]$addr.PrefixLength } else { 32 }) }
}
function Get-StandPorts {
    $lobbyPort = 25565; $basePort = 25566; $maxMatches = 1; $voice = 24454; $corePort = 8080; $rcon = $null
    $props = Join-Path $Lobby "server.properties"
    if (Test-Path $props) {
        $t = Read-Text $props
        $m = [regex]::Match($t, '(?m)^server-port=(\d+)')
        if ($m.Success) { $lobbyPort = [int]$m.Groups[1].Value }
        if ($t -match '(?m)^enable-rcon=true') {
            $m = [regex]::Match($t, '(?m)^rcon\.port=(\d+)')
            $rcon = if ($m.Success) { [int]$m.Groups[1].Value } else { 25575 }
        }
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
        core = $corePort
        rcon = $rcon
    }
}

# ------------------------------------------------------------------ -Status
function Show-Status {
    $paths = Get-Paths
    $rad = Find-Radmin
    Write-Host "== Radmin VPN"
    if ($rad) { Write-Host "   адаптер «$($rad.alias)»: $($rad.status), адрес $($rad.ip)/$($rad.prefix)" }
    else { Write-Host "   адаптер Radmin не найден (Radmin VPN не установлен или выключен)" }
    $state = $null
    if (Test-Path $stateFile) { $state = Read-Text $stateFile | ConvertFrom-Json }
    Write-Host "== Режим: $(if ($state) { "ВКЛЮЧЁН с $($state.at), адрес $($state.ip)" } else { 'выключен' })"
    Write-Host "== Настройки"
    foreach ($e in $EDITS) {
        $p = $paths[$e.id]
        $v = if (Test-Path $p) { Get-Value (Read-Text $p) $e.kind $e.key } else { "(файла нет)" }
        if ($null -eq $v) { $v = "(нет)" }
        Write-Host ("   {0,-24} {1}" -f $e.id, $v)
    }
    foreach ($k in @("lobby_jar", "template_jar")) {
        Write-Host ("   {0,-24} {1}" -f $k, $(if (Test-Path $paths[$k]) { "есть" } else { "(нет)" }))
    }
    Write-Host "== Брандмауэр (группа «$RuleGroup»)"
    $rules = @(Get-NetFirewallRule -Group $RuleGroup -ErrorAction SilentlyContinue)
    if (-not $rules) { Write-Host "   правил нет" }
    foreach ($r in $rules) {
        $pf = $r | Get-NetFirewallPortFilter
        $ifc = ($r | Get-NetFirewallInterfaceFilter).InterfaceAlias -join ","
        Write-Host "   $($r.DisplayName): $($r.Action) $($pf.Protocol) $($pf.LocalPort -join ','), адаптер $ifc"
    }
    # «запретить» для java серверов (нажатая когда-то «Отмена» в окне брандмауэра) сильнее любого «разрешить»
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
    $specs = @($ports.tcp) + $(if ($ports.rcon) { @("$($ports.rcon)") } else { @() })
    foreach ($spec in $specs) {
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
    foreach ($k in @("lobby_publicHost", "core_host", "lobby_online_mode", "lobby_authlib", "template_authlib", "template_runbat_online")) {
        if (-not (Test-Path $paths[$k])) { throw "нет файла $($paths[$k]) — стенд не разложен (tools\pwp-local.ps1)" }
    }
    $ports = Get-StandPorts
    $authlib = "-javaagent:authlib-injector.jar=http://127.0.0.1:$($ports.core)/authlib"
    $jarSrc = $AuthlibSources | Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
    if (-not $jarSrc -and -not ((Test-Path $paths.lobby_jar) -and (Test-Path $paths.template_jar))) {
        throw "нет authlib-injector.jar (искал: $($AuthlibSources -join '; ')) — задайте -AuthlibSources"
    }
    $values = @{ lobby_publicHost = $ip; template_publicHost = $ip; lobby_voice_host = $ip; core_host = "0.0.0.0";
        lobby_online_mode = "true"; template_runbat_online = "true"; lobby_authlib = $authlib; template_authlib = $authlib }

    $stamp = Get-Date -Format "yyyyMMdd_HHmmss"
    $backup = Join-Path $stateDir "backup_$stamp"
    New-Item -ItemType Directory -Force $backup | Out-Null
    $changes = @()
    $n = 0
    Write-Host "== [1/2] Настройки -> $ip, проверка аккаунтов (копии: $backup)"
    foreach ($e in $EDITS) {
        $n++
        $p = $paths[$e.id]
        $existed = Test-Path $p
        if (-not $existed -and $e.id -eq "lobby_voice_host") { Write-Host "   $($e.id): файла нет, пропускаю"; continue }
        $bkName = "$n-$($e.id)$([IO.Path]::GetExtension($p))"
        if ($existed) {
            $text = Read-Text $p
            Copy-Item -LiteralPath $p (Join-Path $backup $bkName)
            $old = Get-Value $text $e.kind $e.key
            $new = Set-Value $text $e.kind $e.key $values[$e.id]
        } else {
            New-Item -ItemType Directory -Force (Split-Path -Parent $p) | Out-Null
            $old = $null
            $new = "{`n  `"$($e.key)`": `"$($values[$e.id])`"`n}`n"
        }
        Write-Text $p $new
        $changes += [pscustomobject]@{ id = $e.id; path = $p; existed = $existed; old = $old; new = $values[$e.id];
            sha = (Get-Sha $p); backup = $(if ($existed) { $bkName } else { $null }) }
        Write-Host ("   {0,-24} {1} -> {2}" -f $e.id, $(if ($existed) { if ($null -eq $old) { "(не было)" } else { $old } } else { "(файл создан)" }), $values[$e.id])
    }
    foreach ($k in @("lobby_jar", "template_jar")) {
        if (Test-Path $paths[$k]) { Write-Host ("   {0,-24} уже есть" -f $k); continue }
        Copy-Item -LiteralPath $jarSrc $paths[$k]
        $changes += [pscustomobject]@{ id = $k; path = $paths[$k]; existed = $false; old = $null; new = $jarSrc;
            sha = (Get-Sha $paths[$k]); backup = $null; binary = $true }
        Write-Host ("   {0,-24} скопирован из {1}" -f $k, $jarSrc)
    }
    $state = [pscustomobject]@{ at = (Get-Date -Format "yyyy-MM-dd HH:mm:ss"); ip = $ip; backup = $backup;
        firewall = $false; adapter = $null; changes = $changes }
    # состояние пишем до брандмауэра: откажут в UAC — -Off всё равно вернёт настройки
    Write-Text $stateFile ($state | ConvertTo-Json -Depth 5)

    if ($NoFirewall) { Write-Host "== [2/2] Брандмауэр: пропущен (-NoFirewall)" }
    elseif (-not $rad) { Write-Host "== [2/2] Брандмауэр: адаптера Radmin нет — правила не добавлены (друзья не подключатся)" }
    else {
        $loop = , @((ConvertTo-UInt "127.0.0.0"), (ConvertTo-UInt "127.255.255.255"))
        $block = @(@{ name = "core $($ports.core) вне Radmin"; port = $ports.core;
                remote = (Get-Complement (@($loop) + @(, (Get-Subnet $rad.ip $rad.prefix)))) })
        if ($ports.rcon) { $block += @{ name = "RCON $($ports.rcon)"; port = $ports.rcon; remote = (Get-Complement @($loop)) } }
        $plan = @{ alias = $rad.alias; tcp = $ports.tcp; udp = $ports.udp; block = $block }
        Write-Host "== [2/2] Брандмауэр: на «$($rad.alias)» разрешить TCP $($ports.tcp -join ',') и UDP $($ports.udp -join ',');"
        Write-Host "         закрыть $(($block | ForEach-Object { $_.name }) -join ', ')"
        Invoke-Firewall "add" $plan
        $state.firewall = $true; $state.adapter = $rad.alias
        Write-Text $stateFile ($state | ConvertTo-Json -Depth 5)
    }
    Write-Host ""
    Write-Host "ВКЛЮЧЕНО. Перезапустите core и лобби (пульт: «Остановить всё» → «Запустить всё»), иначе они не узнают адрес."
    Write-Host "Вход теперь только через лаунчер PWP с аккаунтом (Prism с офлайн-ником не пустит)."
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
                elseif ($c.binary) { Write-Host "   $($c.id): файл заменён после -On — оставляю" }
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
                if ($null -eq $c.old -and $e.kind -ne "jvmline") {
                    Write-Host "   $($c.id): ключа до -On не было, файл менялся — оставляю «$(Get-Value $text $e.kind $e.key)», проверьте руками"
                    continue
                }
                Write-Text $c.path (Set-Value $text $e.kind $e.key $(if ($null -eq $c.old) { "" } else { $c.old }))
                Write-Host "   $($c.id): файл менялся после -On — вернул только значение «$($c.old)»"
            }
        }
    }
    $rules = @(Get-NetFirewallRule -Group $RuleGroup -ErrorAction SilentlyContinue)
    if ($rules) {
        Write-Host "== [2/2] Брандмауэр: удаляю правила «$RuleGroup» ($($rules.Count) шт.)"
        Invoke-Firewall "remove" $null
    } else { Write-Host "== [2/2] Брандмауэр: правил нет" }
    if (Test-Path $stateFile) { Remove-Item -LiteralPath $stateFile }
    if ($Purge -and (Test-Path $stateDir)) {
        Remove-Item -LiteralPath $stateDir -Recurse -Force
        Write-Host "   копии в $stateDir удалены"
    }
    Write-Host ""
    Write-Host "ВЫКЛЮЧЕНО. Перезапустите core и лобби, чтобы они вернулись к прежним настройкам."
}

# ------------------------------------------------------------------ main
$picked = @(@($On, $Off, $Status) | Where-Object { $_ })
if ($picked.Count -ne 1) { throw "укажите одно: -On, -Off или -Status" }
if ($On) { Enable-Radmin }
elseif ($Off) { Disable-Radmin }
else { Show-Status }
