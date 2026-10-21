# 打包网页端发布包（可重复执行）
# 用法: powershell -NoProfile -ExecutionPolicy Bypass -File pack-web.ps1 [-Version 1.2.0]
param([string]$Version = "")
$ErrorActionPreference = 'Stop'
$root = "F:\xiangmu\mod"
$web  = Join-Path $root "web"
$outDir = Join-Path $root "_dist"

if ([string]::IsNullOrWhiteSpace($Version)) {
    $p = Get-Content (Join-Path $root "mod\gradle.properties") -Raw
    if ($p -match 'version\s*=\s*([\w\.\-]+)') { $Version = $Matches[1] } else { $Version = "dev" }
}
Write-Output "打包版本: $Version"

if (-not (Test-Path $outDir)) { New-Item -ItemType Directory -Force -Path $outDir | Out-Null }

# ---------- 1. 准备暂存目录 ----------
$stage = Join-Path $env:TEMP "stockup-web-pack"
if (Test-Path $stage) { Remove-Item $stage -Recurse -Force }
$stageWeb = Join-Path $stage "stockup-web"
New-Item -ItemType Directory -Force -Path $stageWeb | Out-Null

# 只拷这些（白名单，避免把 data/node_modules/icons 带进去）
$includeFiles = @("package.json","package-lock.json","tsconfig.json","vite.config.ts","index.html","API.md","README.md","PROGRESS.md")
foreach ($f in $includeFiles) {
    $src = Join-Path $web $f
    if (Test-Path $src) { Copy-Item $src (Join-Path $stageWeb $f) -Force }
}
foreach ($d in @("src","dist","deploy","scripts","tests")) {
    $src = Join-Path $web $d
    if (Test-Path $src) { Copy-Item $src (Join-Path $stageWeb $d) -Recurse -Force }
}
# 关键：图标属于 Mojang 素材，只走独立包，主包里必须剥掉（vite 会把 public/ 打进 dist/）
$stageDistIcons = Join-Path $stageWeb "dist\icons"
if (Test-Path $stageDistIcons) { Remove-Item $stageDistIcons -Recurse -Force }
# 空目录占位（首次启动会自动建库与 token）
New-Item -ItemType Directory -Force -Path (Join-Path $stageWeb "data") | Out-Null
New-Item -ItemType Directory -Force -Path (Join-Path $stageWeb "public") | Out-Null
Set-Content -LiteralPath (Join-Path $stageWeb "data\.keep") -Value "" -Encoding ASCII
Set-Content -LiteralPath (Join-Path $stageWeb "public\.keep") -Value "" -Encoding ASCII

# ---------- 2. 启动脚本与说明 ----------
$startSh = @'
#!/usr/bin/env bash
# 备货清单网站 —— 一键启动（Linux/macOS）
set -e
cd "$(dirname "$0")"
if [ ! -d node_modules ]; then
  echo "[1/2] 首次运行，安装依赖…"
  npm install
fi
if [ ! -f dist/index.html ] || [ ! -f dist/icons/index.json ]; then
  echo "[2/2] 构建前端…"
  npm run build
fi
export DSH_WEB_NO_VITE=1
export HOST="${HOST:-127.0.0.1}"
export PORT="${PORT:-8787}"
export SESSION_TTL_MINUTES="${SESSION_TTL_MINUTES:-525600}"
echo "启动中：http://$HOST:$PORT  （Ctrl+C 停止）"
exec npx tsx src/server/index.ts
'@
[IO.File]::WriteAllText((Join-Path $stageWeb "start.sh"), ($startSh -replace "`r`n","`n"), (New-Object Text.UTF8Encoding($false)))

$startBat = @'
@echo off
chcp 65001 >nul
cd /d "%~dp0"
if not exist node_modules (
  echo [1/2] 首次运行，安装依赖...
  call npm install || goto :err
)
if not exist dist\index.html goto :build
if not exist dist\icons\index.json goto :build
goto :run
:build
echo [2/2] 构建前端...
call npm run build || goto :err
:run
set DSH_WEB_NO_VITE=1
if "%HOST%"=="" set HOST=127.0.0.1
if "%PORT%"=="" set PORT=8787
if "%SESSION_TTL_MINUTES%"=="" set SESSION_TTL_MINUTES=525600
echo 启动中: http://%HOST%:%PORT%
call npx tsx src/server/index.ts
goto :eof
:err
echo 启动失败，请检查 Node.js 是否已安装（需要 22 或更高）
pause
'@
[IO.File]::WriteAllText((Join-Path $stageWeb "start.bat"), $startBat, (New-Object Text.UTF8Encoding($true)))

$readme = @"
备货清单 · 网站端 $Version
=====================================

一、这是什么
  Minecraft 备货协作台的网站端（Node + SQLite + React）。
  玩家用浏览器访问它来认领材料、看进度；游戏内的模组连同一地址上报入库。

二、第一次启动
  Linux/macOS:   chmod +x start.sh && ./start.sh
  Windows:       双击 start.bat
  需要 Node.js 22 或更高（https://nodejs.org）。

  首次运行会自动：
    · 安装依赖（npm install）
    · 构建前端（npm run build，本包已带 dist，通常可跳过）
    · 生成 data/checklist.db 与 data/bridge-token.txt（共享令牌，要发给玩家）

三、图标（必须做，否则界面只有文字）
  本站的方块/物品图标属于 Mojang 素材，不随本包分发。两种办法：
    A. 下载配套的 stockup-web-icons-$Version.zip，解压到本目录，使路径为
         public/icons/block/*.png  与  public/icons/item/*.png  +  public/icons/index.json
    B. 在有 Minecraft 客户端的机器上，用仓库里的 图标库/build.mjs 生成后拷过来。

四、对外网提供服务
  默认只监听 127.0.0.1:8787（安全）。用 nginx 反代对外，样例见 deploy/nginx.conf.example。
  关键：反代必须转发 X-Forwarded-For（安全必需）与 X-Forwarded-Proto（HTTPS 下 Cookie 需要）。

五、玩家怎么登录
  · 微软正版登录：需要设置环境变量 MS_CLIENT_ID（见 API.md 的 §7.2）
  · 游戏内配对码（不需要任何额外配置）：网页上领一个码 → 游戏里 /stockup bind <码>

六、玩家怎么连模组
  把 https://github.com/hutaodog/stockup/releases 里的 stockup-*.jar 放进 mods，
  然后在 config/stockup.json 填：
    { "baseUrl": "http://你的域名或IP:端口", "token": "<data/bridge-token.txt 里的那串>" }

七、备份
  只需要备份 data/ 目录（数据库 + 令牌）。

八、常见问题
  · 页面很慢      → 忘了设置 DSH_WEB_NO_VITE=1（start.sh / start.bat 已帮你设好）
  · npm install 失败 → better-sqlite3 需要预编译包，网络受限时见 README.md 的 FAQ
  · 打不开 / 模组显示未连接 → 看进程是否在跑：curl http://127.0.0.1:8787/api/health
"@
[IO.File]::WriteAllText((Join-Path $stageWeb "首次部署.txt"), $readme, (New-Object Text.UTF8Encoding($true)))

# ---------- 3. 打 zip ----------
Add-Type -AssemblyName System.IO.Compression.FileSystem
function New-Zip($srcDir, $zipPath) {
    if (Test-Path $zipPath) { Remove-Item $zipPath -Force }
    [System.IO.Compression.ZipFile]::CreateFromDirectory($srcDir, $zipPath, [System.IO.Compression.CompressionLevel]::Optimal, $false)
}
$webZip = Join-Path $outDir "stockup-web-$Version.zip"
New-Zip $stageWeb $webZip
Write-Output ("已生成: " + $webZip + "  " + [math]::Round((Get-Item $webZip).Length/1KB,0) + " KB")

# ---------- 4. 图标包 ----------
$iconsZip = $null
$iconsDir = Join-Path $stage "icons"
New-Item -ItemType Directory -Force -Path (Join-Path $iconsDir "public") | Out-Null
if (Test-Path (Join-Path $web "public\icons")) {
    Copy-Item (Join-Path $web "public\icons") (Join-Path $iconsDir "public\icons") -Recurse -Force
    $note = @"
备货清单 · 图标包 $Version
=====================================
解压后把 public/icons 覆盖到网站目录的 public/icons 即可。

注意：这些贴图版权属于 Mojang Studios，仅供本人在自建服务器上使用，
      请勿公开分发（因此本包与主包分开，仓库转公开时不要发布本包）。
"@
    [IO.File]::WriteAllText((Join-Path $iconsDir "图标包说明.txt"), $note, (New-Object Text.UTF8Encoding($true)))
    $iconsZip = Join-Path $outDir "stockup-web-icons-$Version.zip"
    New-Zip $iconsDir $iconsZip
    Write-Output ("已生成: " + $iconsZip + "  " + [math]::Round((Get-Item $iconsZip).Length/1KB,0) + " KB")
}

# ---------- 5. 清单 ----------
Write-Output "=== 主包内容（前 25 项 + 统计） ==="
$zip = [System.IO.Compression.ZipFile]::OpenRead($webZip)
$zip.Entries | Select-Object -First 25 | ForEach-Object { Write-Output ("  " + $_.FullName) }
Write-Output ("  共 " + $zip.Entries.Count + " 个条目")
$zip.Dispose()
Remove-Item $stage -Recurse -Force
Write-Output "完成。"
