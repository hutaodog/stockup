# 图标审计：检查所有方块/物品图标是否正常
#   1) 文件是否齐全（库 vs 网站）
#   2) 尺寸、不透明占比、色彩饱和度（灰度遮罩没染色会露馅）
#   3) 多个不同 id 共用同一张图（错误映射）
#   4) 当前项目里用到的材料是否都有正常图标
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

$libRoot = "F:\xiangmu\mod\图标库"
$libIcons = Join-Path $libRoot "icons"
$webIcons = "F:\xiangmu\mod\web\public\icons"
$idxPath = Join-Path $libRoot "index.json"

# ---------- 索引 ----------
$idx = Get-Content $idxPath -Raw -Encoding UTF8 | ConvertFrom-Json
$meta = @{}
foreach ($e in $idx.entries) { $meta[$e.type + "/" + $e.id] = $e }

function Get-PngStats([string]$path) {
    $bmp = [System.Drawing.Bitmap]::new($path)
    $w = $bmp.Width; $h = $bmp.Height
    $rect = [System.Drawing.Rectangle]::new(0, 0, $w, $h)
    $data = $bmp.LockBits($rect, [System.Drawing.Imaging.ImageLockMode]::ReadOnly, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $bytes = [byte[]]::new($data.Stride * $h)
    [System.Runtime.InteropServices.Marshal]::Copy($data.Scan0, $bytes, 0, $bytes.Length)
    $bmp.UnlockBits($data)
    $total = $w * $h
    $opaque = 0; $satSum = 0.0; $colored = 0
    for ($y = 0; $y -lt $h; $y++) {
        $row = $y * $data.Stride
        for ($x = 0; $x -lt $w; $x++) {
            $i = $row + $x * 4
            $b = $bytes[$i]; $g = $bytes[$i + 1]; $r = $bytes[$i + 2]; $a = $bytes[$i + 3]
            if ($a -gt 32) {
                $opaque++
                $mx = [Math]::Max($r, [Math]::Max($g, $b))
                $mn = [Math]::Min($r, [Math]::Min($g, $b))
                $sat = if ($mx -gt 0) { ($mx - $mn) / [double]$mx } else { 0.0 }
                $satSum += $sat
                if ($sat -gt 0.08) { $colored++ }
            }
        }
    }
    $bmp.Dispose()
    $avgSat = if ($opaque -gt 0) { $satSum / $opaque } else { 0.0 }
    [pscustomobject]@{
        W = $w; H = $h
        AlphaPct = [math]::Round($opaque * 100.0 / $total, 1)
        AvgSat = [math]::Round($avgSat, 3)
        ColoredPct = if ($opaque -gt 0) { [math]::Round($colored * 100.0 / $opaque, 0) } else { 0 }
    }
}

Write-Output "=== 1) 文件清点 ==="
$libFiles = Get-ChildItem $libIcons -Recurse -Filter *.png
$webFiles = Get-ChildItem $webIcons -Recurse -Filter *.png
Write-Output ("  图标库: " + $libFiles.Count + " 张")
Write-Output ("  网站  : " + $webFiles.Count + " 张")
$webRel = @{}
foreach ($f in $webFiles) { $webRel[$f.FullName.Replace($webIcons + "\", "").Replace("\", "/")] = $true }
$libRel = @{}
foreach ($f in $libFiles) { $libRel[$f.FullName.Replace($libIcons + "\", "").Replace("\", "/")] = $true }

$missingInWeb = $libRel.Keys | Where-Object { -not $webRel.ContainsKey($_) }
Write-Output ("  网站缺失: " + $missingInWeb.Count + " 张" + $(if ($missingInWeb.Count -gt 0) { "（" + ($missingInWeb | Select-Object -First 5) + "…）" } else { "" }))

Write-Output "=== 2) 逐张检查（尺寸 / 不透明度 / 灰度） ==="
$bad = @()
foreach ($f in $libFiles) {
    $rel = $f.FullName.Replace($libIcons + "\", "").Replace("\", "/")
    $parts = $rel -split "/"
    $type = $parts[0]; $id = [IO.Path]::GetFileNameWithoutExtension($parts[1])
    $st = Get-PngStats $f.FullName
    $m = $meta[$type + "/" + $id]
    $zh = if ($m) { $m.zh } else { "" }
    $flags = @()
    if ($st.W -ne 16 -or $st.H -ne 16) { $flags += ("尺寸 " + $st.W + "x" + $st.H) }
    if ($st.AlphaPct -lt 5) { $flags += ("几乎全透明 " + $st.AlphaPct + "%") }
    if ($st.AlphaPct -gt 0 -and $st.AlphaPct -lt 20) { $flags += ("很稀疏 " + $st.AlphaPct + "%") }
    if ($st.AvgSat -lt 0.10 -and $st.AlphaPct -gt 20) { $flags += ("偏灰 sat=" + $st.AvgSat + " colored=" + $st.ColoredPct + "%") }
    if ($flags.Count -gt 0) { $bad += [pscustomobject]@{ Rel = $rel; Id = $id; Zh = $zh; Flags = ($flags -join " / "); Alpha = $st.AlphaPct; Sat = $st.AvgSat } }
}
Write-Output ("  有问题: " + $bad.Count + " 张 / " + $libFiles.Count)
Write-Output "=== 2a) 按问题类型分组 ==="
$bad | ForEach-Object { ($_.Flags -split " / ")[0] } | Group-Object | Sort-Object Count -Descending | ForEach-Object { Write-Output ("  " + $_.Name + " × " + $_.Count) }
Write-Output "=== 2b) 逐条明细（前 60） ==="
$bad | Sort-Object Alpha | Select-Object -First 60 | ForEach-Object { Write-Output ("  " + $_.Rel.PadRight(38) + ($_.Zh + " ").PadRight(12) + $_.Flags) }

Write-Output "=== 3) 多个 id 共用同一张图（错误映射嫌疑） ==="
$hashes = @{}
foreach ($f in $libFiles) {
    $h = (Get-FileHash $f.FullName -Algorithm SHA256).Hash
    if (-not $hashes.ContainsKey($h)) { $hashes[$h] = @() }
    $hashes[$h] += $f.FullName.Replace($libIcons + "\", "").Replace("\", "/")
}
$dupGroups = $hashes.Values | Where-Object { $_.Count -gt 3 } | Sort-Object { $_.Count } -Descending
Write-Output ("  同一张图被 >3 个 id 共用的组: " + $dupGroups.Count)
$dupGroups | Select-Object -First 10 | ForEach-Object { Write-Output ("  [" + $_.Count + "] " + ($_ -join ", ")) }

Write-Output "=== 4) 当前项目（海岛别墅）用到的材料是否都有正常图标 ==="
$db = "F:\xiangmu\mod\web\data\checklist.db"
if (Test-Path $db) {
    $env:TEMP = "F:\tmp"
    $q = @'
import Database from "better-sqlite3";
const db = new Database("F:/xiangmu/mod/web/data/checklist.db", {readonly:true});
const cur = db.prepare("SELECT id FROM project WHERE is_current=1").get();
const rows = db.prepare("SELECT DISTINCT material_id FROM material WHERE project_id=?").all(cur.id);
console.log(rows.map(r => r.material_id).join("\n"));
db.close();
'@
    [IO.File]::WriteAllText("F:\tmp\q_mats.mjs", $q, (New-Object Text.UTF8Encoding($false)))
    $mats = & node "F:\tmp\q_mats.mjs" 2>$null
    $ids = $mats | Where-Object { $_ -match "^minecraft:" } | ForEach-Object { $_.Replace("minecraft:", "") }
    Write-Output ("  当前项目材料种类: " + $ids.Count)
    $noIcon = @(); $badIcon = @()
    foreach ($id in $ids) {
        $found = $null
        foreach ($t in @("block", "item")) { if ($libRel.ContainsKey("$t/$id.png")) { $found = "$t/$id.png" } }
        if (-not $found) { $noIcon += $id; continue }
        $b = $bad | Where-Object { $_.Rel -eq $found }
        if ($b) { $badIcon += ($id + " → " + $b.Flags + "（" + $b.Zh + "）") }
    }
    Write-Output ("  找不到图标: " + $noIcon.Count + " 个" + $(if ($noIcon.Count -gt 0) { " → " + ($noIcon -join ", ") } else { "" }))
    Write-Output ("  图标有问题: " + $badIcon.Count + " 个")
    $badIcon | ForEach-Object { Write-Output ("    " + $_) }
} else {
    Write-Output "  数据库不存在，跳过"
}
Write-Output "完成。"
