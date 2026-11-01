# 生成"当前项目材料图标对照图" + 可疑图标清单
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$lib = "F:\xiangmu\mod\图标库\icons"
$idx = Get-Content "F:\xiangmu\mod\图标库\index.json" -Raw -Encoding UTF8 | ConvertFrom-Json
$zh = @{}
foreach ($e in $idx.entries) { $zh[$e.id] = $e.zh }

# 取当前项目的材料（由外部 node 查询导出到 mats.txt，避免依赖解析问题）
$lines = @()
if (Test-Path "F:\tmp\mats.txt") { $lines = Get-Content "F:\tmp\mats.txt" -Encoding UTF8 }
$mats = @()
foreach ($l in $lines) {
    if ($l -notmatch "\|") { continue }
    $p2 = $l -split "\|"
    $id = $p2[0]; $demand = [int]$p2[1]
    $path = $null
    foreach ($t2 in @("block", "item")) { $c = Join-Path $lib "$t2\$id.png"; if (Test-Path $c) { $path = $c; break } }
    $name = if ($zh.ContainsKey($id)) { $zh[$id] } else { $id }
    $mats += [pscustomobject]@{ Id = $id; Name = $name; Demand = $demand; Path = $path }
}
Write-Output ("=== 当前项目材料: " + $mats.Count + " 种 ===")
$noIcon = $mats | Where-Object { -not $_.Path }
Write-Output ("  没有图标: " + $noIcon.Count + $(if ($noIcon.Count) { " -> " + (($noIcon | ForEach-Object { $_.Id }) -join ", ") } else { "" }))

# 拼图：10 列，每格 110×86（图标 48×48 + 名称两行）
$cols = 10
$cellW = 110; $cellH = 86
$rows = [math]::Ceiling($mats.Count / $cols)
$W = $cols * $cellW; $H = $rows * $cellH + 40
$bmp = [System.Drawing.Bitmap]::new($W, $H)
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.Clear([System.Drawing.ColorTranslator]::FromHtml("#151A21"))
$g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::NearestNeighbor
$g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::Half
$fName = [System.Drawing.Font]::new("Microsoft YaHei UI", 9)
$fId = [System.Drawing.Font]::new("Consolas", 7)
$brText = [System.Drawing.SolidBrush]::new([System.Drawing.ColorTranslator]::FromHtml("#DCE3EA"))
$brDim = [System.Drawing.SolidBrush]::new([System.Drawing.ColorTranslator]::FromHtml("#7C8B9B"))
$title = [System.Drawing.Font]::new("Microsoft YaHei UI", 14, [System.Drawing.FontStyle]::Bold)
$g.DrawString(("当前项目材料图标对照（" + $mats.Count + " 种，按需求量降序）"), $title, $brText, 12, 8)

$i = 0
foreach ($m in $mats) {
    $cx = ($i % $cols) * $cellW + 8
    $cy = [math]::Floor($i / $cols) * $cellH + 42
    # 格子底
    $cellBrush = [System.Drawing.SolidBrush]::new([System.Drawing.ColorTranslator]::FromHtml("#1D242D"))
    $g.FillRectangle($cellBrush, $cx, $cy, $cellW - 8, $cellH - 8)
    $cellBrush.Dispose()
    if ($m.Path) {
        $img = [System.Drawing.Image]::FromFile($m.Path)
        $g.DrawImage($img, $cx + 6, $cy + 6, 48, 48)
        # 若图标本身小于 48 会拉伸；这里保持像素感
        $img.Dispose()
    } else {
        $g.DrawString("?", [System.Drawing.Font]::new("Consolas", 20), $brDim, $cx + 14, $cy + 12)
    }
    $nm = if ($m.Name.Length -gt 8) { $m.Name.Substring(0, 8) } else { $m.Name }
    $g.DrawString($nm, $fName, $brText, $cx + 58, $cy + 8)
    $g.DrawString($m.Id, $fId, $brDim, $cx + 58, $cy + 30)
    $g.DrawString(("×" + $m.Demand), $fId, $brDim, $cx + 58, $cy + 44)
    $i++
}
$g.Dispose()
$out = "F:\xiangmu\mod\_dist\图标对照-海岛别墅.png"
$bmp.Save($out, [System.Drawing.Imaging.ImageFormat]::Png)
$bmp.Dispose()
Write-Output ("  生成对照图: " + $out + "  " + $W + "x" + $H)

# 可疑：几乎全透明 / 尺寸异常
Write-Output "=== 可疑图标（几乎全透明 或 尺寸非 16×16 且非整数倍） ==="
$sus = @()
Get-ChildItem $lib -Recurse -Filter *.png | ForEach-Object {
    $img = [System.Drawing.Image]::FromFile($_.FullName)
    $w = $img.Width; $h = $img.Height
    $b = [System.Drawing.Bitmap]::new($img)
    $op = 0
    for ($y = 0; $y -lt $h; $y++) { for ($x = 0; $x -lt $w; $x++) { if ($b.GetPixel($x, $y).A -gt 32) { $op++ } } }
    $pct = $op * 100.0 / ($w * $h)
    $b.Dispose(); $img.Dispose()
    if ($pct -lt 5) { $sus += [pscustomobject]@{ F = $_.FullName.Replace($lib + "\", ""); W = $w; H = $h; Pct = [math]::Round($pct, 1) } }
    elseif (($w -lt 16) -or ($h -lt 16) -or ($w % 16 -ne 0) -or ($h % 16 -ne 0)) { $sus += [pscustomobject]@{ F = $_.FullName.Replace($lib + "\", ""); W = $w; H = $h; Pct = [math]::Round($pct, 1) } }
}
$sus | Sort-Object Pct | ForEach-Object { Write-Output ("  " + $_.F.PadRight(40) + $_.W + "x" + $_.H + "  不透明 " + $_.Pct + "%") }
Write-Output ("  合计 " + $sus.Count + " 张")
