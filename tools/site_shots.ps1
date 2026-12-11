<#
.SYNOPSIS
  Снимки сайта PWP (телефон 375 и ПК 1366) headless-Chrome: «до/после» для docs/ui-mocks/site.

.EXAMPLE
  powershell -File tools\site_shots.ps1 -Out docs\ui-mocks\site\after -Base http://127.0.0.1:8080 home news top player/AnquineNFT
#>
[CmdletBinding(PositionalBinding = $false)]
param(
    [string]$Out = "docs\ui-mocks\site\shots",
    [string]$Base = "http://127.0.0.1:8080",
    [switch]$Frame,
    [string]$Chrome = "C:\Program Files\Google\Chrome\Application\chrome.exe",
    [Parameter(ValueFromRemainingArguments = $true, Position = 0)][string[]]$Sections = @("home")
)
$ErrorActionPreference = "Stop"
New-Item -ItemType Directory -Force $Out | Out-Null
$profile = Join-Path $env:TEMP "pwp-site-shots"
foreach ($s in $Sections) {
    foreach ($w in @(@{size = "375,2600"; tag = "phone"}, @{size = "1366,2200"; tag = "desk"})) {
        $file = Join-Path (Resolve-Path $Out) (($s -replace '[/#?]', '_') + "_" + $w.tag + ".png")
        $url = if ($s.StartsWith("/")) { "$Base$s" } else { "$Base/?nolive#$s" }
        # Chrome не сужает окно меньше ~500 px: телефон — через страницу-рамку стенда (/__phone?<раздел>), если она есть
        if ($w.tag -eq "phone" -and $Frame) { $url = "$Base/__phone?$s"; $w = @{size = "375,2600"; tag = "phone"} }
        Start-Process -FilePath $Chrome -Wait -ArgumentList '--headless=new', '--disable-gpu', '--hide-scrollbars',
            "--user-data-dir=$profile", "--window-size=$($w.size)", '--virtual-time-budget=6000',
            "--screenshot=$file", $url | Out-Null
        Write-Host "$file"
    }
}
