<#
.SYNOPSIS
    Экран ранней загрузки клиента PWP (окно Forge, где грузятся моды) — мод SimpleCustomEarlyLoading 2.2.

.DESCRIPTION
    Собирает картинки, анимации и конфиг экрана загрузки в стиле главного меню PWP.

    Фон (pwp_loading_<0..2>.png, при каждом запуске случайный) — кадры руин меню (pwp-core textures/gui/bg) с
    затемнением, тёплым тоном, виньеткой, тёмным низом под полосы Forge и тонкой чертой над ними. Логотип и скобки
    в фон НЕ запечены — их рисуют анимации.

    Анимации (APNG). Окно Forge перерисовывается раз в 50 мс (20 кадров/с — потолок, DisplayWindow), а мод листает
    кадр, только если прошло СТРОГО больше задержки кадра: задержка 40 мс = смена на каждой перерисовке (при 50 мс
    кадр менялся через раз — 10 кадров/с). После передачи окна игре (ForgeLoadingOverlay, кадры игры) 40 мс дают те
    же ~20–25 кадров/с. Мод листает кадры, только пока элемент виден, и после последнего прохода оставляет последний.
      Вход (один раз, ~4,5 с; первый пустой кадр держится 0,5 с — окно успевает показаться):
        pwp_intro.apng          — дорожка черты пробегает слева направо, буквы P-W-P по очереди падают со вспышкой,
                                  подзаголовок «PIGEO WARFARE PROJECT» печатается с курсором; застывает готовым логотипом;
        pwp_corner_<tl|tr|bl|br>.apng — угловые скобки «прицела» прорисовываются и мигают, по очереди.
      Пока грузится:
        pwp_progress.apng       — черта под логотипом заполняется по общему прогрессу (TOTAL_LOADING_IMAGE, 101 кадр);
        pwp_shine.apng          — блик по буквам «PWP» (5 с пауза + 1,4 с проход);
        pwp_radar.apng          — радар в правом нижнем углу (оборот 3 с): луч со шлейфом, отметки вспыхивают под лучом.
      Конец (один раз, ~1,8 с, когда прогресс Minecraft ≥ 80 % — после 100 % окно сразу гаснет):
        pwp_outro_streak.apng   — черта вспыхивает белым, световая полоса разлетается на всю ширину;
        pwp_outro_logo.apng     — вспышка по буквам и «ударная волна» контуром логотипа.
      Пасхалки (редкие: случайный выбор картинки из списка при запуске, шанс = доля в списке):
        pwp_egg_pigeon.apng     — 1/15: через ~7 с по верху экрана пролетает голубь (Pigeo!);
        pwp_intro_typo.apng     — 1/20: вход с опечаткой «PIGEON» — курсор мигает, N стирается, печать дальше;
        pwp_radar_pigeon.apng   — 1/12: на радаре одна из отметок — голубь, по кругу навстречу лучу (бесшовный цикл);
        pwp_none.png            — пустышка 1x1 (пасхалка не выпала).
    Полосы прогресса Forge — по центру ниже логотипа; лог, версия Forge, наковальня и полоса CPU выключены.

    Пишет в Pwpfiles (то, что раздаёт лаунчер):
      config\simple-custom-early-loading\*.png, *.apng
      config\simple-custom-early-loading.json
      config\fml.toml — earlyWindowProvider = "SimpleCustomEarlyLoading" (без этого мод не включается,
                        а на старом конфиге при каждом запуске спрашивает разрешения его поправить).
    С -Prism то же копирует в инстанс Prism стенда (pwp-prism.ps1 копирует config только недостающим).

    После правки Pwpfiles игрокам изменения уходят с манифестом лаунчера: Pwpfiles\gen.ps1 → manifest_seed.sql
    в core (file_manifests — по нему же сверяет файлы античит).

    Картинки — System.Drawing (Windows), шрифт Bahnschrift (есть в Windows 10+). Координаты — в кадре 1920x1080;
    фон растягивается на всё окно, поэтому элементы поверх него заданы в процентах окна (ширина и высота).

.EXAMPLE
    tools\pwp-loading-screen.ps1 -Prism
#>
param(
    [string]$Pwpfiles = "",
    [switch]$Prism,
    [string]$Instance = "$env:APPDATA\PrismLauncher\instances\1.20.1"
)
$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.Drawing

$repo = Split-Path -Parent $PSScriptRoot
if (-not $Pwpfiles) {
    $Pwpfiles = if ($env:PWPFILES_DIR) { $env:PWPFILES_DIR } else { Join-Path (Split-Path -Parent $repo) "Pwpfiles" }
}
$cfgDir = Join-Path $Pwpfiles "config"
if (-not (Test-Path -LiteralPath $cfgDir)) { throw "Нет Pwpfiles\config: $cfgDir (задайте -Pwpfiles или PWPFILES_DIR)" }
$outDir = Join-Path $cfgDir "simple-custom-early-loading"
New-Item -ItemType Directory -Force $outDir | Out-Null
$bgDir = Join-Path $repo "pwp-core\src\main\resources\assets\pwp_core_client\textures\gui\bg"
$utf8 = New-Object System.Text.UTF8Encoding($false)
$inv = [Globalization.CultureInfo]::InvariantCulture

# ---------------------------------------------------------------- палитра (PWPTheme.Colors)
function C([int]$a, [int]$rgb) {
    $a = [Math]::Max(0, [Math]::Min(255, $a))
    [Drawing.Color]::FromArgb($a, ($rgb -shr 16) -band 255, ($rgb -shr 8) -band 255, $rgb -band 255)
}
function Brush([int]$a, [int]$rgb) { New-Object Drawing.SolidBrush (C $a $rgb) }
$ACCENT = 0xC8812A
$ACCENT_HOT = 0xFFD39A   # светлая «голова» черты, вспышки
$WHITE_HOT = 0xFFF1DC
$BACKGROUND = 0x0A0C0E
$TEXT_PRIMARY = 0xC8CBCE
$TEXT_SECONDARY = 0x7A7D84

$SW = 1920; $SH = 1080
$FRAME_MS = 40   # задержка кадра APNG (см. шапку: 40 мс = каждая перерисовка окна Forge)
$BRACKET_M = 56; $BRACKET_LEN = 96   # угловые скобки: отступ от края и длина

function Clamp01([double]$v) { [Math]::Max(0.0, [Math]::Min(1.0, $v)) }
function EaseOut([double]$t) { $t = Clamp01 $t; 1 - [Math]::Pow(1 - $t, 3) }
function EaseOutBack([double]$t) { $t = Clamp01 $t; $c = 1.70158; 1 + ($c + 1) * [Math]::Pow($t - 1, 3) + $c * [Math]::Pow($t - 1, 2) }
function Lerp-Rgb([int]$a, [int]$b, [double]$t) {
    $t = Clamp01 $t
    $r = [int](($a -shr 16 -band 255) + ((($b -shr 16) -band 255) - (($a -shr 16) -band 255)) * $t)
    $g = [int]((($a -shr 8) -band 255) + ((($b -shr 8) -band 255) - (($a -shr 8) -band 255)) * $t)
    $bl = [int](($a -band 255) + (($b -band 255) - ($a -band 255)) * $t)
    return ($r -shl 16) -bor ($g -shl 8) -bor $bl
}

function New-Gfx($bmp) {
    $g = [Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.InterpolationMode = [Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $g.TextRenderingHint = [Drawing.Text.TextRenderingHint]::AntiAlias
    $g.PixelOffsetMode = [Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    return $g
}
function New-Frame([int]$w, [int]$h) { New-Object Drawing.Bitmap $w, $h, ([Drawing.Imaging.PixelFormat]::Format32bppArgb) }
# Копия пути: масштаб $s вокруг ($cx,$cy) и сдвиг ($dx,$dy).
function Transform-Path($path, [double]$s, [double]$cx, [double]$cy, [double]$dx, [double]$dy) {
    $p = $path.Clone()
    $m = New-Object Drawing.Drawing2D.Matrix
    $m.Translate([float]($cx + $dx), [float]($cy + $dy)); $m.Scale([float]$s, [float]$s); $m.Translate([float](-$cx), [float](-$cy))
    $p.Transform($m); $m.Dispose()
    return $p
}

# ---------------------------------------------------------------- раскладка логотипа (одна на все слои)
# Текст — контурами (GraphicsPath), по букве на путь, с разрядкой: все анимации берут одни и те же пути.
function Get-LetterPaths($g, [string]$text, [string]$family, [float]$size, [float]$x, [float]$y, [float]$spacing) {
    $fam = New-Object Drawing.FontFamily $family
    $font = New-Object Drawing.Font $fam, $size, ([Drawing.FontStyle]::Regular), ([Drawing.GraphicsUnit]::Pixel)
    $fmt = [Drawing.StringFormat]::GenericTypographic
    $paths = @(); $xs = @()
    foreach ($ch in $text.ToCharArray()) {
        $xs += $x
        $s = [string]$ch
        $p = New-Object Drawing.Drawing2D.GraphicsPath
        $p.FillMode = [Drawing.Drawing2D.FillMode]::Winding   # у Bahnschrift контуры глифов перекрываются
        if ($s -ne " ") { $p.AddString($s, $fam, [int][Drawing.FontStyle]::Regular, $size, (New-Object Drawing.PointF $x, $y), $fmt) }
        $paths += , $p
        $x += $g.MeasureString($s, $font, 10000, $fmt).Width + $spacing
    }
    $font.Dispose()
    return @{ paths = $paths; xs = $xs }
}
function Join-Paths($paths) {
    $all = New-Object Drawing.Drawing2D.GraphicsPath
    $all.FillMode = [Drawing.Drawing2D.FillMode]::Winding
    foreach ($p in $paths) { if ($p.PointCount -gt 0) { $all.AddPath($p, $false) } }
    return $all
}

$tmpBmp = New-Frame 8 8
$tg = New-Gfx $tmpBmp
$L = @{}
$logoText = "PWP"; $subText = "PIGEO WARFARE PROJECT"
$probe = Join-Paths (Get-LetterPaths $tg $logoText "Bahnschrift SemiBold" 230 0 0 18).paths; $lb = $probe.GetBounds()
$probe2 = Join-Paths (Get-LetterPaths $tg $subText "Bahnschrift SemiLight" 38 0 0 14).paths; $sb = $probe2.GetBounds()
# Видимые буквы логотипа: верх 360, по центру кадра.
$L.letters = (Get-LetterPaths $tg $logoText "Bahnschrift SemiBold" 230 ((($SW - $lb.Width) / 2) - $lb.X) (360 - $lb.Y) 18).paths
$L.logoPath = Join-Paths $L.letters
$L.logoBounds = $L.logoPath.GetBounds()
$L.barW = [Math]::Round([Math]::Max($lb.Width, $sb.Width) + 40)
$L.barX = [Math]::Round(($SW - $L.barW) / 2)
$L.barY = [Math]::Round($L.logoBounds.Bottom + 34)
$L.barH = 6
$subX = (($SW - $sb.Width) / 2) - $sb.X; $subY = $L.barY + $L.barH + 24 - $sb.Y
$subLay = Get-LetterPaths $tg $subText "Bahnschrift SemiLight" 38 $subX $subY 14
$L.subChars = $subLay.paths; $L.subXs = $subLay.xs
$L.subPath = Join-Paths $L.subChars
$L.subBounds = $L.subPath.GetBounds()
# для пасхалки-опечатки: «N» на месте пробела после «PIGEO» (та же раскладка, что у подзаголовка)
$L.typoN = (Get-LetterPaths $tg "PIGEON" "Bahnschrift SemiLight" 38 $subX $subY 14).paths[5]
$L.subEndX = $L.subBounds.Right + 7
$tg.Dispose(); $tmpBmp.Dispose()

# ---------------------------------------------------------------- фон
function New-LoadingImage([string]$bgPath, [string]$outPath) {
    $bmp = New-Object Drawing.Bitmap $SW, $SH, ([Drawing.Imaging.PixelFormat]::Format24bppRgb)
    $g = New-Gfx $bmp

    # 1. Кадр меню — «cover» на 1920x1080 по центру.
    $src = [Drawing.Image]::FromFile($bgPath)
    $k = [Math]::Max($SW / $src.Width, $SH / $src.Height)
    $dw = $src.Width * $k; $dh = $src.Height * $k
    $g.DrawImage($src, [float](($SW - $dw) / 2), [float](($SH - $dh) / 2), [float]$dw, [float]$dh)
    $src.Dispose()

    # 2. Затемнение и тёплый тон акцента.
    $g.FillRectangle((Brush 50 $BACKGROUND), 0, 0, $SW, $SH)
    $g.FillRectangle((Brush 20 $ACCENT), 0, 0, $SW, $SH)

    # 3. Виньетка: эллипс шире кадра, углы кадра внутри него.
    $path = New-Object Drawing.Drawing2D.GraphicsPath
    $path.AddEllipse(-480, -300, $SW + 960, $SH + 600)
    $pg = New-Object Drawing.Drawing2D.PathGradientBrush $path
    $pg.CenterColor = C 0 $BACKGROUND
    $pg.SurroundColors = @(C 200 0x06080A)
    $blend = New-Object Drawing.Drawing2D.Blend 3
    $blend.Factors = [float[]]@(1.0, 0.25, 0.0)
    $blend.Positions = [float[]]@(0.0, 0.45, 1.0)
    $pg.Blend = $blend
    $g.FillRectangle($pg, 0, 0, $SW, $SH)
    $pg.Dispose(); $path.Dispose()

    # 4. Тёмный низ — под белые полосы прогресса Forge (с 65% высоты).
    $top = [int]($SH * 0.50)
    $lg = New-Object Drawing.Drawing2D.LinearGradientBrush (New-Object Drawing.Rectangle 0, ($top - 1), $SW, ($SH - $top + 2)), (C 0 $BACKGROUND), (C 238 $BACKGROUND), 90.0
    $g.FillRectangle($lg, 0, $top, $SW, $SH - $top)
    $lg.Dispose()

    # 5. Тонкая черта-разделитель над полосами прогресса.
    $g.FillRectangle((Brush 90 $TEXT_SECONDARY), [float](($SW - 520) / 2), [float]($SH * 0.65 - 26), 520, 2)

    $g.Dispose()
    $bmp.Save($outPath, [Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
}

# ---------------------------------------------------------------- APNG
# Кадры (одного размера, 32bppArgb) сохраняются в PNG через GDI+, их IDAT переупаковываются в fcTL/fdAT.
# Каждый кадр — полный (смещение 0, dispose NONE, blend SOURCE). $plays: 0 — по кругу, 1 — один раз.
if (-not ("PwpPngCrc" -as [type])) {
    Add-Type -TypeDefinition @"
public static class PwpPngCrc {
    static readonly uint[] T = Build();
    static uint[] Build() {
        var t = new uint[256];
        for (uint n = 0; n < 256; n++) { uint c = n; for (int k = 0; k < 8; k++) c = (c & 1) != 0 ? 0xEDB88320u ^ (c >> 1) : c >> 1; t[n] = c; }
        return t;
    }
    public static uint Of(byte[] b) { uint c = 0xFFFFFFFFu; foreach (byte x in b) c = T[(c ^ x) & 0xFF] ^ (c >> 8); return c ^ 0xFFFFFFFFu; }
}
"@
}
function Get-Crc([byte[]]$bytes) { [PwpPngCrc]::Of($bytes) }
function BE32([uint32]$v) { $b = [BitConverter]::GetBytes($v); [Array]::Reverse($b); return , $b }
function BE16([uint16]$v) { $b = [BitConverter]::GetBytes($v); [Array]::Reverse($b); return , $b }
function Write-Chunk($out, [string]$type, [byte[]]$data) {
    $t = [Text.Encoding]::ASCII.GetBytes($type)
    $len = BE32 ([uint32]$data.Length); $out.Write($len, 0, 4)
    $td = New-Object byte[] ($t.Length + $data.Length)
    [Array]::Copy($t, 0, $td, 0, 4); [Array]::Copy($data, 0, $td, 4, $data.Length)
    $out.Write($td, 0, $td.Length)
    $crc = BE32 (Get-Crc $td); $out.Write($crc, 0, 4)
}
function Get-PngParts($bmp) {
    $ms = New-Object IO.MemoryStream
    $bmp.Save($ms, [Drawing.Imaging.ImageFormat]::Png)
    $d = $ms.ToArray(); $ms.Dispose()
    $pos = 8; $ihdr = $null; $idat = New-Object IO.MemoryStream
    while ($pos -lt $d.Length) {
        $len = ([int]$d[$pos] -shl 24) -bor ([int]$d[$pos + 1] -shl 16) -bor ([int]$d[$pos + 2] -shl 8) -bor [int]$d[$pos + 3]
        $type = [Text.Encoding]::ASCII.GetString($d, $pos + 4, 4)
        if ($type -eq "IHDR") { $ihdr = New-Object byte[] $len; [Array]::Copy($d, $pos + 8, $ihdr, 0, $len) }
        elseif ($type -eq "IDAT") { $idat.Write($d, $pos + 8, $len) }
        $pos += 12 + $len
    }
    return @{ ihdr = $ihdr; idat = $idat.ToArray() }
}
function Save-Apng($frames, [string]$path, [int]$plays, $delays = $null) {
    $parts = @(); foreach ($f in $frames) { $parts += , (Get-PngParts $f) }
    $ihdr = $parts[0].ihdr
    foreach ($p in $parts) { if ([Convert]::ToBase64String($p.ihdr) -ne [Convert]::ToBase64String($ihdr)) { throw "APNG: кадры разного формата ($path)" } }
    $w = $frames[0].Width; $h = $frames[0].Height
    $out = New-Object IO.MemoryStream
    $sig = [byte[]](0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A); $out.Write($sig, 0, 8)
    Write-Chunk $out "IHDR" $ihdr
    Write-Chunk $out "acTL" ([byte[]]((BE32 ([uint32]$frames.Count)) + (BE32 ([uint32]$plays))))
    [uint32]$seq = 0
    for ($i = 0; $i -lt $parts.Count; $i++) {
        $fc = [byte[]]((BE32 $seq) + (BE32 ([uint32]$w)) + (BE32 ([uint32]$h)) + (BE32 0) + (BE32 0) + (BE16 ([uint16]$(if ($delays) { $delays[$i] } else { $FRAME_MS }))) + (BE16 1000) + [byte[]](0, 0))
        Write-Chunk $out "fcTL" $fc; $seq++
        if ($i -eq 0) { Write-Chunk $out "IDAT" $parts[$i].idat }
        else { Write-Chunk $out "fdAT" ([byte[]]((BE32 $seq) + $parts[$i].idat)); $seq++ }
    }
    Write-Chunk $out "IEND" (New-Object byte[] 0)
    [IO.File]::WriteAllBytes($path, $out.ToArray()); $out.Dispose()
    foreach ($f in $frames) { $f.Dispose() }
    Write-Host ("  {0} ({1} кадров, {2:N0} КБ)" -f (Split-Path -Leaf $path), $frames.Count, ((Get-Item -LiteralPath $path).Length / 1KB))
}

# Позиция элемента поверх фона: прямоугольник кадра 1920x1080 → проценты окна (ширина и высота заданы обе).
function Pos-Over([double]$x, [double]$y, [double]$w, [double]$h) {
    [ordered]@{
        position_anchor = "TOP_LEFT"; position_unit = "PERCENTAGE"
        x = [Math]::Round($x * 100 / $SW, 4); y = [Math]::Round($y * 100 / $SH, 4)
        size_unit = "PERCENTAGE"; width = [Math]::Round($w * 100 / $SW, 4); height = [Math]::Round($h * 100 / $SH, 4)
    }
}
# Кадры анимации над областью кадра 1920x1080: $draw получает Graphics в координатах кадра и номер кадра.
function Render-Region([double]$x, [double]$y, [int]$w, [int]$h, [int]$count, [scriptblock]$draw, [double]$scale = 1.0) {
    $frames = @()
    for ($f = 0; $f -lt $count; $f++) {
        $bmp = New-Frame ([int][Math]::Ceiling($w * $scale)) ([int][Math]::Ceiling($h * $scale)); $g = New-Gfx $bmp
        $g.ScaleTransform([float]$scale, [float]$scale)
        $g.TranslateTransform([float](-$x), [float](-$y))
        & $draw $g $f
        $g.Dispose(); $frames += $bmp
    }
    return , $frames
}

# Логотип в покое (последний кадр входа): тень, буквы, дорожка черты, подзаголовок.
function Draw-LogoLetter($g, $path, [int]$alpha, [double]$flash) {
    $sp = Transform-Path $path 1 0 0 6 8
    $g.FillPath((Brush ([int](150 * $alpha / 255)) 0x000000), $sp); $sp.Dispose()
    $g.FillPath((Brush $alpha $ACCENT), $path)
    if ($flash -gt 0) { $g.FillPath((Brush ([int](230 * $flash)) $WHITE_HOT), $path) }
}
function Draw-SubChar($g, $path, [int]$rgb) {
    if ($path.PointCount -eq 0) { return }
    $sp = Transform-Path $path 1 0 0 3 3
    $g.FillPath((Brush 160 0x000000), $sp); $sp.Dispose()
    $g.FillPath((Brush 255 $rgb), $path)
}

# --- Вход: логотип (один раз). $typo — пасхалка: «PIGEO» + «N», курсор мигает, N стирается, печать дальше.
# Подзаголовок печатается с курсором (оранжевая черта у следующего символа), в конце курсор мигает и гаснет.
function New-IntroAnim([string]$outPath, [bool]$typo) {
    $x = $L.barX - 40; $y = $L.logoBounds.Y - 70
    $w = [int]($L.barW + 80); $h = [int]($L.subBounds.Bottom + 16 - $y)
    # расписание символов подзаголовка: кадр появления каждого
    $n = $L.subChars.Count
    $at = New-Object int[] $n
    $f0 = 38; $cps = 1.4   # кадр начала печати; кадров на символ
    $nOn = -1; $nOff = -1; $resume = -1
    if ($typo) {
        for ($k = 0; $k -lt 5; $k++) { $at[$k] = $f0 + [int][Math]::Floor($cps * $k) }   # P I G E O
        $nOn = $f0 + [int][Math]::Floor($cps * 5); $nOff = $nOn + 20                     # N висит 1 с, потом стирается
        $resume = $nOff + 8
        for ($k = 5; $k -lt $n; $k++) { $at[$k] = $resume + [int][Math]::Floor($cps * ($k - 5)) }
    } else {
        for ($k = 0; $k -lt $n; $k++) { $at[$k] = $f0 + [int][Math]::Floor($cps * $k) }
    }
    $typedEnd = $at[$n - 1]
    $count = $typedEnd + 26
    $capTop = $L.subBounds.Y - 3; $capH = $L.subBounds.Height + 6
    $nRight = if ($typo) { $L.typoN.GetBounds().Right + 7 } else { 0 }
    $frames = Render-Region $x $y $w $h $count {
        param($g, $f)
        # дорожка черты: кадры 3..19, слева направо, со светлой головой
        $t = EaseOut (($f - 3) / 16.0)
        if ($t -gt 0) {
            $tw = [float]($L.barW * $t)
            $g.FillRectangle((Brush 70 $ACCENT), [float]$L.barX, [float]$L.barY, $tw, [float]$L.barH)
            if ($t -lt 1) {
                $g.FillRectangle((Brush 230 $ACCENT_HOT), [float]($L.barX + $tw - 24), [float]$L.barY, 24, [float]$L.barH)
                $g.FillRectangle((Brush 60 $ACCENT_HOT), [float]($L.barX + $tw - 40), [float]($L.barY - 5), 40, [float]($L.barH + 10))
            }
        }
        # буквы: старт 12 + 7·i, падение 11 кадров (масштаб 1.35→1, сверху), затем вспышка 7 кадров
        for ($i = 0; $i -lt $L.letters.Count; $i++) {
            $s0 = 12 + 7 * $i; $lt = ($f - $s0) / 11.0
            if ($lt -le 0) { continue }
            $p = $L.letters[$i]; $b = $p.GetBounds()
            $e = EaseOutBack $lt
            $scale = 1.35 - 0.35 * $e; $dy = -40 * (1 - $e)
            $alpha = [int](255 * (Clamp01 ($lt * 1.6)))
            $flash = if ($lt -ge 1) { Clamp01 (1 - ($f - $s0 - 11) / 7.0) } else { 0 }
            $tp = Transform-Path $p $scale ($b.X + $b.Width / 2) ($b.Y + $b.Height / 2) 0 $dy
            Draw-LogoLetter $g $tp $alpha $flash
            $tp.Dispose()
        }
        # подзаголовок: символ появляется светлым и за 5 кадров остывает
        $next = $n   # индекс следующего символа (под курсором)
        for ($k = 0; $k -lt $n; $k++) {
            $age = $f - $at[$k]
            if ($age -lt 0) { if ($k -lt $next) { $next = $k }; continue }
            Draw-SubChar $g $L.subChars[$k] (Lerp-Rgb $ACCENT_HOT $TEXT_PRIMARY ($age / 5.0))
        }
        $nVisible = $typo -and $f -ge $nOn -and $f -lt $nOff
        if ($nVisible) { Draw-SubChar $g $L.typoN (Lerp-Rgb $ACCENT_HOT $TEXT_PRIMARY (($f - $nOn) / 5.0)) }
        # курсор: с начала печати до конца, на паузах мигает, после печати мигает и гаснет
        if ($f -ge $f0 - 4) {
            $cx = if ($next -lt $n) { $L.subXs[$next] - 7 } else { $L.subEndX }
            if ($nVisible) { $cx = $nRight }
            $paused = $typo -and $f -ge $nOn + 1 -and $f -lt $resume
            $show = $true
            if ($paused -or $f -gt $typedEnd) { $show = ([Math]::Floor($f / 5) % 2) -eq 0 }
            if ($f -gt $typedEnd + 20) { $show = $false }
            if ($show) { $g.FillRectangle((Brush 235 $ACCENT), [float]$cx, [float]$capTop, 3, [float]$capH) }
        }
    }
    Save-Apng $frames $outPath 1 (@(500) + @($FRAME_MS) * ($count - 1))
    return (Pos-Over $x $y $w $h)
}

# --- Вход: угловая скобка (прорисовка + мигание), $sx/$sy — куда смотрят плечи скобки.
function New-CornerAnim([string]$outPath, [int]$cxp, [int]$cyp, [int]$sx, [int]$sy, [int]$delay) {
    $pad = 8; $size = $BRACKET_LEN + 2 * $pad
    $x = if ($sx -gt 0) { $cxp - $pad } else { $cxp - $BRACKET_LEN - $pad }
    $y = if ($sy -gt 0) { $cyp - $pad } else { $cyp - $BRACKET_LEN - $pad }
    $count = 34 + $delay
    $frames = Render-Region $x $y $size $size $count {
        param($g, $f)
        $t = ($f - $delay - 2) / 11.0
        if ($t -le 0) { return }
        $len = $BRACKET_LEN * (EaseOut $t)
        $age = $f - $delay - 13
        # мигание после прорисовки: ярко — тускло — ярко, затем ровно
        $alpha = 210
        if ($age -ge 0 -and $age -lt 12) { $alpha = @(255, 255, 60, 60, 255, 255, 90, 90, 255, 255, 230, 230)[$age] }
        $pen = New-Object Drawing.Pen (C $alpha $ACCENT), 4
        $g.DrawLine($pen, [float]$cxp, [float]$cyp, [float]($cxp + $sx * $len), [float]$cyp)
        $g.DrawLine($pen, [float]$cxp, [float]$cyp, [float]$cxp, [float]($cyp + $sy * $len))
        $pen.Dispose()
        if ($t -lt 1) { $g.FillEllipse((Brush 200 $ACCENT_HOT), [float]($cxp - 5), [float]($cyp - 5), 10, 10) }
    }
    Save-Apng $frames $outPath 1 (@(500) + @($FRAME_MS) * ($count - 1))
    return (Pos-Over $x $y $size $size)
}

# --- Черта прогресса: 101 кадр (0..100 %), поверх дорожки из входа.
function New-ProgressAnim([string]$outPath) {
    $pad = 12
    $x = $L.barX - $pad; $y = $L.barY - $pad; $w = [int]($L.barW + 2 * $pad); $h = [int]($L.barH + 2 * $pad)
    $frames = Render-Region $x $y $w $h 101 {
        param($g, $p)
        $fill = [float]($L.barW * $p / 100.0)
        if ($fill -lt 1) { return }
        $g.FillRectangle((Brush 40 $ACCENT), [float]$L.barX, [float]($L.barY - 4), $fill, [float]($L.barH + 8))
        $g.FillRectangle((Brush 255 $ACCENT), [float]$L.barX, [float]$L.barY, $fill, [float]$L.barH)
        if ($p -lt 100) {
            $hx = $L.barX + $fill
            $hw = [float][Math]::Min(36, $fill)
            $hg = New-Object Drawing.Drawing2D.LinearGradientBrush (New-Object Drawing.RectangleF ($hx - $hw - 1), $L.barY, ($hw + 1), $L.barH), (C 0 $ACCENT_HOT), (C 255 $ACCENT_HOT), 0.0
            $g.FillRectangle($hg, [float]($hx - $hw), [float]$L.barY, $hw, [float]$L.barH); $hg.Dispose()
            $glow = New-Object Drawing.Drawing2D.GraphicsPath
            $glow.AddEllipse([float]($hx - 10), [float]($L.barY + $L.barH / 2 - 10), 20, 20)
            $gb = New-Object Drawing.Drawing2D.PathGradientBrush $glow
            $gb.CenterColor = C 200 $ACCENT_HOT; $gb.SurroundColors = @(C 0 $ACCENT_HOT)
            $g.FillPath($gb, $glow); $gb.Dispose(); $glow.Dispose()
        }
    }
    Save-Apng $frames $outPath 0
    return (Pos-Over $x $y $w $h)
}

# --- Блик по буквам «PWP»: 100 кадров пауза (первый проход — после входа), 28 кадров проход.
function New-ShineAnim([string]$outPath) {
    $b = $L.logoBounds
    $x = [Math]::Floor($b.X) - 2; $y = [Math]::Floor($b.Y) - 2
    $w = [int]([Math]::Ceiling($b.Right) + 2 - $x); $h = [int]([Math]::Ceiling($b.Bottom) + 2 - $y)
    $idle = 100; $move = 28; $band = 120; $skew = $h * 0.45
    $frames = Render-Region $x $y $w $h ($idle + $move) {
        param($g, $f)
        if ($f -lt $idle) { return }
        $g.SetClip($L.logoPath)
        $t = ($f - $idle) / ($move - 1.0)
        $x0 = $b.X - $band - $skew + $t * ($b.Width + $band + 2 * $skew)
        $poly = [Drawing.PointF[]]@(
            (New-Object Drawing.PointF ($x0 + $skew), $b.Y), (New-Object Drawing.PointF ($x0 + $skew + $band), $b.Y),
            (New-Object Drawing.PointF ($x0 + $band), $b.Bottom), (New-Object Drawing.PointF $x0, $b.Bottom))
        $sbr = New-Object Drawing.Drawing2D.LinearGradientBrush (New-Object Drawing.RectangleF ($x0 - 1), $b.Y, ($band + $skew + 2), $b.Height), (C 0 0xFFFFFF), (C 0 0xFFFFFF), 0.0
        $cb = New-Object Drawing.Drawing2D.ColorBlend 3
        $cb.Colors = @((C 0 $WHITE_HOT), (C 150 $WHITE_HOT), (C 0 $WHITE_HOT)); $cb.Positions = [float[]]@(0.0, 0.5, 1.0)
        $sbr.InterpolationColors = $cb
        $g.FillPolygon($sbr, $poly); $sbr.Dispose()
    }
    Save-Apng $frames $outPath 0
    return (Pos-Over $x $y $w $h)
}

# --- Радар: оборот за 60 кадров (3 с), шлейф луча, отметки вспыхивают под лучом и гаснут.
# $pigeon — пасхалка: третья отметка — голубь, за оборот луча облетает полный круг навстречу (цикл без скачка).
function New-RadarAnim([string]$outPath, [bool]$pigeon) {
    $S = 168; $r = 76.0
    $x = $SW - $BRACKET_M - 24 - $S; $y = $SH - $BRACKET_M - 24 - $S
    $cx = $x + $S / 2.0; $cy = $y + $S / 2.0
    $blips = @(@(35, 0.62), @(140, 0.38), @(215, 0.80), @(300, 0.52))   # угол (°), доля радиуса
    $count = 60
    $frames = Render-Region $x $y $S $S $count {
        param($g, $i)
        $a = $i * 360.0 / $count   # угол луча, по часовой от «востока» (как в System.Drawing)
        $g.FillEllipse((Brush 150 $BACKGROUND), [float]($cx - $r), [float]($cy - $r), [float](2 * $r), [float](2 * $r))
        $ring = New-Object Drawing.Pen (C 80 $ACCENT), 1.5
        foreach ($q in 1, 2, 3) { $rr = $r * $q / 3; $g.DrawEllipse($ring, [float]($cx - $rr), [float]($cy - $rr), [float](2 * $rr), [float](2 * $rr)) }
        $ring.Dispose()
        $cross = New-Object Drawing.Pen (C 50 $ACCENT), 1
        $g.DrawLine($cross, [float]($cx - $r), [float]$cy, [float]($cx + $r), [float]$cy)
        $g.DrawLine($cross, [float]$cx, [float]($cy - $r), [float]$cx, [float]($cy + $r))
        $cross.Dispose()
        for ($j = 0; $j -lt 45; $j++) {
            $g.FillPie((Brush ([int](110 * (1 - $j / 45.0))) $ACCENT), [float]($cx - $r), [float]($cy - $r), [float](2 * $r), [float](2 * $r), [float]($a - 2 * ($j + 1)), 2.2)
        }
        $beam = New-Object Drawing.Pen (C 240 $ACCENT_HOT), 2
        $rad = $a * [Math]::PI / 180
        $g.DrawLine($beam, [float]$cx, [float]$cy, [float]($cx + $r * [Math]::Cos($rad)), [float]($cy + $r * [Math]::Sin($rad)))
        $beam.Dispose()
        for ($bi = 0; $bi -lt $blips.Count; $bi++) {
            $bl = $blips[$bi]
            $ang = $bl[0]
            $isPigeon = $pigeon -and $bi -eq 2
            # голубь за цикл облетает полный круг против луча (луч проходит по нему дважды) — повтор без скачка
            if ($isPigeon) { $ang = ($bl[0] - 360.0 * $i / $count + 360) % 360 }
            $behind = ($a - $ang + 360) % 360   # сколько градусов назад по отметке прошёл луч
            $alpha = [int](255 * [Math]::Max(0, 1 - $behind / 270.0))
            if ($isPigeon) { $alpha = [Math]::Max($alpha, 90) }   # голубя видно всегда, под лучом ярче
            if ($alpha -le 8) { continue }
            $br = $ang * [Math]::PI / 180; $d = $r * $bl[1]
            $px = $cx + $d * [Math]::Cos($br); $py = $cy + $d * [Math]::Sin($br)
            if ($isPigeon) {
                # летит по касательной к кругу (против часовой); 9 взмахов за цикл — крылья тоже без скачка
                Draw-Pigeon $g $px $py 0.34 ($ang - 90) (2 * [Math]::PI * 9 * $i / $count) (C $alpha $ACCENT_HOT) $null
                continue
            }
            $g.FillEllipse((Brush ([int]($alpha * 0.35)) $ACCENT), [float]($px - 7), [float]($py - 7), 14, 14)
            $g.FillEllipse((Brush $alpha $ACCENT_HOT), [float]($px - 3.5), [float]($py - 3.5), 7, 7)
        }
        $g.FillEllipse((Brush 255 $ACCENT), [float]($cx - 3), [float]($cy - 3), 6, 6)
        $edge = New-Object Drawing.Pen (C 170 $ACCENT), 2
        $g.DrawEllipse($edge, [float]($cx - $r), [float]($cy - $r), [float](2 * $r), [float](2 * $r))
        $edge.Dispose()
    }
    Save-Apng $frames $outPath 0
    return (Pos-Over $x $y $S $S)
}

# --- Конец: вспышка черты и световая полоса на всю ширину (36 кадров, один раз; последний кадр пустой).
function New-OutroStreakAnim([string]$outPath) {
    $cyb = $L.barY + $L.barH / 2.0
    $y = [Math]::Floor($cyb - 44); $h = 88
    $frames = Render-Region 0 $y $SW $h 36 {
        param($g, $f)
        $t = $f / 35.0
        $fade = [Math]::Pow(1 - $t, 1.3)
        if ($fade -le 0.01) { return }
        # черта — добела
        $g.FillRectangle((Brush ([int](90 * $fade)) $ACCENT_HOT), [float]($L.barX - 10), [float]($L.barY - 10), [float]($L.barW + 20), [float]($L.barH + 20))
        $g.FillRectangle((Brush ([int](255 * $fade)) $WHITE_HOT), [float]$L.barX, [float]$L.barY, [float]$L.barW, [float]$L.barH)
        # полоса разлетается от краёв черты к краям экрана
        $half = $L.barW / 2.0 + ($SW / 2.0 - $L.barW / 2.0) * (EaseOut ($f / 20.0))
        $lx = $SW / 2.0 - $half
        foreach ($ln in @(@(0, 5, 245), @(-10, 2, 130), @(10, 2, 130))) {
            $ly = $cyb + $ln[0] - $ln[1] / 2.0
            $rect = New-Object Drawing.RectangleF ([float]($lx - 1)), ([float]$ly), ([float](2 * $half + 2)), ([float]$ln[1])
            $lg = New-Object Drawing.Drawing2D.LinearGradientBrush $rect, (C 0 $WHITE_HOT), (C 0 $WHITE_HOT), 0.0
            $cb = New-Object Drawing.Drawing2D.ColorBlend 3
            $a = [int]($ln[2] * $fade)
            $cb.Colors = @((C 0 $ACCENT_HOT), (C $a $WHITE_HOT), (C 0 $ACCENT_HOT)); $cb.Positions = [float[]]@(0.0, 0.5, 1.0)
            $lg.InterpolationColors = $cb
            $g.FillRectangle($lg, $rect); $lg.Dispose()
        }
    }
    Save-Apng $frames $outPath 1
    return (Pos-Over 0 $y $SW $h)
}

# --- Конец: вспышка по буквам и «ударная волна» контуром логотипа (36 кадров, один раз; последний пустой).
function New-OutroLogoAnim([string]$outPath) {
    $b = $L.logoBounds
    $cx = $b.X + $b.Width / 2; $cy = $b.Y + $b.Height / 2
    $padX = [int]($b.Width * 0.18) + 10; $padY = [int]($b.Height * 0.18) + 10
    $x = [Math]::Floor($b.X) - $padX; $y = [Math]::Floor($b.Y) - $padY
    $w = [int]($b.Width + 2 * $padX); $h = [int]($b.Height + 2 * $padY)
    $frames = Render-Region $x $y $w $h 36 {
        param($g, $f)
        $t = $f / 35.0
        if ($f -lt 14) { $g.FillPath((Brush ([int](235 * (1 - $f / 14.0))) $WHITE_HOT), $L.logoPath) }
        foreach ($wave in @(@(0, 0.30), @(6, 0.18))) {   # две волны: сдвиг старта (кадры), рост масштаба
            $wt = ($f - $wave[0]) / (35.0 - $wave[0])
            if ($wt -le 0 -or $wt -ge 1) { continue }
            $sc = 1 + $wave[1] * (EaseOut $wt)
            $wp = Transform-Path $L.logoPath $sc $cx $cy 0 0
            $pen = New-Object Drawing.Pen (C ([int](210 * (1 - $wt))) $ACCENT_HOT), ([float](5 * (1 - $wt) + 1))
            $g.DrawPath($pen, $wp); $pen.Dispose(); $wp.Dispose()
        }
    }
    Save-Apng $frames $outPath 1
    return (Pos-Over $x $y $w $h)
}

# ---------------------------------------------------------------- пасхалки
# Силуэт голубя (смотрит вправо до поворота): тело, голова, клюв, хвост, крыло; $phase — фаза взмаха (рад),
# $rot — поворот (°), $s — масштаб (1 ≈ 70 px в длину).
function Draw-Pigeon($g, [double]$px, [double]$py, [double]$s, [double]$rot, [double]$phase, $fill, $rim) {
    $st = $g.Save()
    $g.TranslateTransform([float]$px, [float]$py); $g.RotateTransform([float]$rot); $g.ScaleTransform([float]$s, [float]$s)
    # детали — отдельными путями (у эллипсов и многоугольников разный обход: в одном пути перекрытия дают дыры)
    $parts = @()
    $e1 = New-Object Drawing.Drawing2D.GraphicsPath; $e1.AddEllipse(-20, -9, 40, 18); $parts += $e1   # тело
    $e2 = New-Object Drawing.Drawing2D.GraphicsPath; $e2.AddEllipse(14, -15, 15, 14); $parts += $e2   # голова
    $tipY = -30 * [Math]::Cos($phase)                                                                  # взмах крыла
    $polys = @(
        @(@(27, -10), @(35, -7), @(27, -5)),                                                           # клюв
        @(@(-16, -4), @(-34, -9), @(-36, 3), @(-16, 5)),                                               # хвост
        @(@(10, -5), @(2, ($tipY * 0.55 - 4)), @(-10, $tipY), @(-15, ($tipY + 5)), @(-12, -1))         # крыло
    )
    foreach ($poly in $polys) {
        $pp = New-Object Drawing.Drawing2D.GraphicsPath
        $pp.AddPolygon([Drawing.PointF[]]($poly | ForEach-Object { New-Object Drawing.PointF ([float]$_[0]), ([float]$_[1]) }))
        $parts += $pp
    }
    # обводка только снаружи: толстые контуры всех деталей, сверху одна заливка их объединения
    if ($rim) {
        $pen = New-Object Drawing.Pen $rim, ([float](3.2 / $s)); $pen.LineJoin = [Drawing.Drawing2D.LineJoin]::Round
        foreach ($pp in $parts) { $g.DrawPath($pen, $pp) }
        $pen.Dispose()
    }
    $region = New-Object Drawing.Region $parts[0]
    for ($k = 1; $k -lt $parts.Count; $k++) { $region.Union($parts[$k]) }
    $g.FillRegion((New-Object Drawing.SolidBrush $fill), $region)
    $region.Dispose(); foreach ($pp in $parts) { $pp.Dispose() }
    $g.Restore($st)
}

# Голубь пролетает по верху экрана: первый кадр пустой и висит 7 с, потом 3,2 с полёта (полразрешения), один раз.
function New-PigeonFlyby([string]$outPath) {
    $x = 0; $y = 60; $w = $SW; $h = 220
    $fly = 64
    $frames = Render-Region $x $y $w $h ($fly + 2) {
        param($g, $f)
        if ($f -eq 0 -or $f -gt $fly) { return }
        $t = ($f - 1) / ($fly - 1.0)
        $px = -90 + ($SW + 180) * $t
        $py = 170 - 70 * $t + 18 * [Math]::Sin($t * [Math]::PI * 3)    # набирает высоту, покачиваясь
        $tilt = -8 + 6 * [Math]::Cos($t * [Math]::PI * 3)
        Draw-Pigeon $g $px $py 1.5 $tilt ($f * 1.05) (C 255 0x24272D) (C 210 $ACCENT)
    } 0.5
    $delays = @(7000) + @($FRAME_MS) * ($fly + 1)
    Save-Apng $frames $outPath 1 $delays
    return (Pos-Over $x $y $w $h)
}

function New-Empty([string]$outPath) {
    $b = New-Frame 1 1; $b.Save($outPath, [Drawing.Imaging.ImageFormat]::Png); $b.Dispose()
}

# ---------------------------------------------------------------- сборка
$names = @()
for ($i = 0; $i -lt 3; $i++) {
    $bg = Join-Path $bgDir "bg_$i.png"
    if (-not (Test-Path -LiteralPath $bg)) { throw "Нет фона меню: $bg" }
    $name = "pwp_loading_$i.png"
    New-LoadingImage $bg (Join-Path $outDir $name)
    $names += $name
    Write-Host "  $name"
}
$M = $BRACKET_M
$elements = @([ordered]@{ image = $names; position = (Pos-Over 0 0 $SW $SH) })
$files = @()
# $file — имя или список имён (случайный выбор при запуске); в $files попадают все уникальные.
function Add-Anim($file, $pos, [string]$type = "", $conditions = $null) {
    $e = [ordered]@{ image = $file }
    if ($type) { $e.type = $type }
    if ($conditions) { $e.display_conditions = $conditions }
    $e.position = $pos
    $script:elements += $e
    foreach ($one in @($file)) { if ($script:files -notcontains $one) { $script:files += $one } }
}
# Список для случайного выбора: редкая картинка 1 раз + обычная ($n - 1) раз → шанс 1/$n.
function Rare([string]$rare, [string]$usual, [int]$n) { , (@($rare) + @($usual) * ($n - 1)) }
$introPos = New-IntroAnim (Join-Path $outDir "pwp_intro.apng") $false
$null = New-IntroAnim (Join-Path $outDir "pwp_intro_typo.apng") $true
Add-Anim (Rare "pwp_intro_typo.apng" "pwp_intro.apng" 20) $introPos
$corners = @(@("tl", $M, $M, 1, 1, 0), @("tr", ($SW - $M), $M, -1, 1, 4), @("br", ($SW - $M), ($SH - $M), -1, -1, 8), @("bl", $M, ($SH - $M), 1, -1, 12))
foreach ($c in $corners) {
    $f = "pwp_corner_$($c[0]).apng"
    Add-Anim $f (New-CornerAnim (Join-Path $outDir $f) $c[1] $c[2] $c[3] $c[4] $c[5])
}
Add-Anim "pwp_shine.apng" (New-ShineAnim (Join-Path $outDir "pwp_shine.apng"))
Add-Anim "pwp_progress.apng" (New-ProgressAnim (Join-Path $outDir "pwp_progress.apng")) "TOTAL_LOADING_IMAGE"
$radarPos = New-RadarAnim (Join-Path $outDir "pwp_radar.apng") $false
$null = New-RadarAnim (Join-Path $outDir "pwp_radar_pigeon.apng") $true
Add-Anim (Rare "pwp_radar_pigeon.apng" "pwp_radar.apng" 12) $radarPos
New-Empty (Join-Path $outDir "pwp_none.png")
Add-Anim (Rare "pwp_egg_pigeon.apng" "pwp_none.png" 15) (New-PigeonFlyby (Join-Path $outDir "pwp_egg_pigeon.apng"))
# Конец загрузки: прогресс Minecraft ≥ 80 % (после 100 % окно сразу гаснет — концовке нужен запас); hold_after_trigger — не пропадает, если прогресс дёрнется назад.
$outro = @([ordered]@{ type = "LOADING_PERCENTAGE"; minimum = 80; minimum_inclusive = $true; maximum = 100; maximum_inclusive = $true; hold_after_trigger = $true })
Add-Anim "pwp_outro_streak.apng" (New-OutroStreakAnim (Join-Path $outDir "pwp_outro_streak.apng")) "" $outro
Add-Anim "pwp_outro_logo.apng" (New-OutroLogoAnim (Join-Path $outDir "pwp_outro_logo.apng")) "" $outro

# ---------------------------------------------------------------- конфиг мода
$config = [ordered]@{
    elements        = $elements
    progress_bar    = [ordered]@{
        bar_count = 3
        position  = [ordered]@{ position_anchor = "TOP_CENTER"; position_unit = "PERCENTAGE"; x = 50; y = 65 }
    }
    log_messages    = $false
    forge_version   = $false
    anvil           = $false
    performance_bar = $false
}
$old = [Threading.Thread]::CurrentThread.CurrentCulture
[Threading.Thread]::CurrentThread.CurrentCulture = $inv   # дробные проценты — с точкой
try { $json = $config | ConvertTo-Json -Depth 8 } finally { [Threading.Thread]::CurrentThread.CurrentCulture = $old }
[IO.File]::WriteAllText((Join-Path $cfgDir "simple-custom-early-loading.json"), $json, $utf8)
Write-Host "  simple-custom-early-loading.json"

# ---------------------------------------------------------------- fml.toml: провайдер окна
function Set-Provider([string]$fml) {
    if (-not (Test-Path -LiteralPath $fml)) { Write-Host "  нет $fml — пропуск"; return }
    $text = [IO.File]::ReadAllText($fml)
    $m = [regex]::Match($text, '(?m)^earlyWindowProvider[ \t]*=[ \t]*"([^"]*)"')
    if ($m.Success -and $m.Groups[1].Value -eq "SimpleCustomEarlyLoading") { return }   # уже стоит (Forge пишет CRLF — не трогаем)
    $new = [regex]::Replace($text, '(?m)^earlyWindowProvider[ \t]*=[^\r\n]*', 'earlyWindowProvider = "SimpleCustomEarlyLoading"')
    if ($new -ne $text) { [IO.File]::WriteAllText($fml, $new, $utf8); Write-Host "  $fml — провайдер SimpleCustomEarlyLoading" }
}
Set-Provider (Join-Path $cfgDir "fml.toml")

# ---------------------------------------------------------------- стенд Prism
if ($Prism) {
    $mcCfg = Join-Path $Instance "minecraft\config"
    if (-not (Test-Path -LiteralPath $mcCfg)) { throw "Нет инстанса Prism: $mcCfg" }
    $dst = Join-Path $mcCfg "simple-custom-early-loading"
    New-Item -ItemType Directory -Force $dst | Out-Null
    foreach ($n in ($names + $files)) { Copy-Item -LiteralPath (Join-Path $outDir $n) -Destination $dst -Force }
    Copy-Item -LiteralPath (Join-Path $cfgDir "simple-custom-early-loading.json") -Destination $mcCfg -Force
    Set-Provider (Join-Path $mcCfg "fml.toml")
    Write-Host "  Prism: $mcCfg"
}
Write-Host "Готово. Игрокам: Pwpfiles\gen.ps1 -> manifest_seed.sql в core."
