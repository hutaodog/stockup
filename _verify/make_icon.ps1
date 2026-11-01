# 生成模组封面与图标（纯自绘，不使用任何 Mojang 素材）
# 产出：assets/stockup/icon.png（256×256）、icon@128.png、banner（1200×400，给 README/Release 用）
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$res = "F:\xiangmu\mod\mod\src\main\resources\assets\stockup"
New-Item -ItemType Directory -Force -Path $res | Out-Null

function New-Brush([string]$hex) {
    [System.Drawing.SolidBrush]::new([System.Drawing.ColorTranslator]::FromHtml($hex))
}
function New-Pen([string]$hex, [float]$w) {
    $p = [System.Drawing.Pen]::new([System.Drawing.ColorTranslator]::FromHtml($hex), $w)
    $p.LineJoin = [System.Drawing.Drawing2D.LineJoin]::Round
    $p
}
function Round-Rect([System.Drawing.Graphics]$g, $x, $y, $w, $h, $r, [System.Drawing.Brush]$fill, [System.Drawing.Pen]$stroke) {
    $path = [System.Drawing.Drawing2D.GraphicsPath]::new()
    $d = $r * 2
    $path.AddArc($x, $y, $d, $d, 180, 90)
    $path.AddArc($x + $w - $d, $y, $d, $d, 270, 90)
    $path.AddArc($x + $w - $d, $y + $h - $d, $d, $d, 0, 90)
    $path.AddArc($x, $y + $h - $d, $d, $d, 90, 90)
    $path.CloseFigure()
    if ($fill) { $g.FillPath($fill, $path) }
    if ($stroke) { $g.DrawPath($stroke, $path) }
    $path.Dispose()
}

function Draw-Icon([string]$path, [int]$size) {
    $bmp = [System.Drawing.Bitmap]::new($size, $size)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $g.Clear([System.Drawing.Color]::Transparent)
    $s = $size / 256.0
    function S([double]$v) { [int]($v * $script:s) }
    $script:s = $s

    # 底板：深色圆角 + 边框 + 顶部微光
    $bgBrush = New-Brush "#232B36"
    $bgPen = New-Pen "#0D1117" ([float](S 8))
    Round-Rect $g (S 12) (S 12) (S 232) (S 232) (S 40) $bgBrush $bgPen
    $glow = [System.Drawing.Drawing2D.LinearGradientBrush]::new(
        [System.Drawing.Point]::new(0, (S 12)), [System.Drawing.Point]::new(0, (S 150)),
        [System.Drawing.ColorTranslator]::FromHtml("#33A855F7"), [System.Drawing.ColorTranslator]::FromHtml("#00A855F7"))
    Round-Rect $g (S 20) (S 20) (S 216) (S 130) (S 34) $glow $null

    # 木箱：箱体
    $crateX = S 58; $crateY = S 122; $crateW = S 140; $crateH = S 108
    $wood = New-Brush "#A9743F"
    $woodDark = New-Pen "#6E4622" ([float](S 6))
    Round-Rect $g $crateX $crateY $crateW $crateH (S 10) $wood $woodDark
    # 箱盖（浅一点 + 上边高光）
    $lid = New-Brush "#C08A4E"
    Round-Rect $g $crateX (S 112) $crateW (S 34) (S 10) $lid $woodDark
    # 木板缝
    $seam = New-Pen "#6E4622" ([float](S 4))
    $g.DrawLine($seam, (S 70), (S 172), (S 186), (S 172))
    $g.DrawLine($seam, (S 70), (S 198), (S 186), (S 198))
    # 金属锁扣
    $metal = New-Brush "#8B97A6"
    Round-Rect $g (S 118) (S 140) (S 20) (S 34) (S 4) $metal (New-Pen "#46505C" ([float](S 3)))

    # 清单纸（叠在箱子上方）
    $paperX = S 76; $paperY = S 34; $paperW = S 116; $paperH = S 120
    $paper = New-Brush "#F2F5F8"
    Round-Rect $g $paperX $paperY $paperW $paperH (S 8) $paper (New-Pen "#C6CFDA" ([float](S 4)))
    # 纸张顶部蓝色书签条
    $strip = New-Brush "#3B82F6"
    Round-Rect $g $paperX (S 34) $paperW (S 22) (S 8) $strip $null
    # 三行：绿勾 + 灰线
    $check = New-Pen "#16A34A" ([float](S 10))
    $line = New-Pen "#9AA6B4" ([float](S 6))
    $rows = @(74, 98, 122)
    foreach ($ry in $rows) {
        $x1 = S 90; $y1 = S ($ry + 4)
        $g.DrawLine($check, $x1, $y1, $x1 + (S 7), $y1 + (S 8))
        $g.DrawLine($check, $x1 + (S 7), $y1 + (S 8), $x1 + (S 19), $y1 - (S 8))
        $g.DrawLine($line, (S 118), (S $ry), (S 180), (S $ry))
    }

    $g.Dispose()
    $bmp.Save($path, [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
    Write-Output ("  生成: " + $path + "  " + $size + "x" + $size)
}

function Draw-Banner([string]$path) {
    $w = 1200; $h = 400
    $bmp = [System.Drawing.Bitmap]::new($w, $h)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.TextRenderingHint = [System.Drawing.Text.TextRenderingHint]::AntiAliasGridFit
    $bg = [System.Drawing.Drawing2D.LinearGradientBrush]::new(
        [System.Drawing.Point]::new(0,0), [System.Drawing.Point]::new($w,$h),
        [System.Drawing.ColorTranslator]::FromHtml("#1B2430"), [System.Drawing.ColorTranslator]::FromHtml("#0E1319"))
    $g.FillRectangle($bg, 0, 0, $w, $h)
    # 左侧图标
    $iconPath = Join-Path $res "icon.png"
    if (Test-Path $iconPath) {
        $ico = [System.Drawing.Image]::FromFile($iconPath)
        $g.DrawImage($ico, 60, 80, 240, 240)
        $ico.Dispose()
    }
    # 文字
    $f1 = [System.Drawing.Font]::new("Microsoft YaHei UI", 52, [System.Drawing.FontStyle]::Bold)
    $f2 = [System.Drawing.Font]::new("Microsoft YaHei UI", 24)
    $white = New-Brush "#F2F6FA"
    $dim = New-Brush "#8FA0B3"
    $g.DrawString("备货清单", $f1, $white, 340, 118)
    $g.DrawString("Stockup · 投影材料备货协作台", $f2, $dim, 344, 208)
    $g.DrawString("认领任务 · 游戏内 HUD · 一键入库 · 双端同步", $f2, $dim, 344, 252)
    $g.Dispose()
    $bmp.Save($path, [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
    Write-Output ("  生成: " + $path + "  " + $w + "x" + $h)
}

Write-Output "=== 生成模组图标与封面 ==="
Draw-Icon (Join-Path $res "icon.png") 256
Draw-Icon (Join-Path $res "icon-128.png") 128
Draw-Icon (Join-Path $res "icon-64.png") 64
Draw-Banner "F:\xiangmu\mod\_dist\banner.png"
Write-Output "=== 文件确认 ==="
Get-ChildItem $res -Filter "icon*.png" | ForEach-Object { Write-Output ("  " + $_.Name + "  " + $_.Length + " 字节") }
Get-ChildItem "F:\xiangmu\mod\_dist" -Filter "banner.png" -ErrorAction SilentlyContinue | ForEach-Object { Write-Output ("  " + $_.Name + "  " + $_.Length + " 字节") }
