# 一键恢复用户可测状态：
#  1) 停掉 8787 上的实例（保留 bridge-token.txt，所以 token 不会再变）
#  2) 只清 SQLite 库（项目/认领/成员/会话），重新导入你那个海岛别墅投影
#  3) 把游戏端 config/stockup.json 的 token 同步成当前值
# 用法: powershell -NoProfile -ExecutionPolicy Bypass -File restore_user_state.ps1
$ErrorActionPreference = 'Stop'
$data    = "F:\xiangmu\mod\web\data"
$cfg     = "D:\.minecraft\versions\26.2-Fabric主版本\config\stockup.json"
$fixture = "D:\.minecraft\versions\26.2-Fabric主版本\schematics\2023.6.21海岛别墅教程投影.litematic"
$web     = "F:\xiangmu\mod\web"

Write-Output "=== 1) 停 8787 ==="
$pids = (netstat -ano | Select-String ":8787.*LISTENING") -replace '.*\s(\d+)$','$1'
foreach ($p in $pids) { if ($p -and $p -ne '40300') { try { Stop-Process -Id ([int]$p) -Force; Write-Output "  已停 pid=$p" } catch {} } }
Get-CimInstance Win32_Process -Filter "Name='cmd.exe'" | Where-Object { $_.CommandLine -match 'npm-cli.js' -and $_.CommandLine -match 'start' } | ForEach-Object { try { Stop-Process -Id $_.ProcessId -Force } catch {} }
Start-Sleep -Seconds 3

Write-Output "=== 2) 只清库（保留 token 文件） ==="
$token = if (Test-Path "$data\bridge-token.txt") { (Get-Content "$data\bridge-token.txt" -Raw).Trim() } else { '' }
Remove-Item "$data\checklist.db","$data\checklist.db-wal","$data\checklist.db-shm" -Force -ErrorAction SilentlyContinue
Write-Output "  token（保留）: $token"

Write-Output "=== 3) 起服务 ==="
$env:npm_config_cache = "F:\npm-cache"; $env:TEMP = "F:\tmp"; $env:TMP = "F:\tmp"
$env:DSH_WEB_NO_VITE = "1"; $env:SESSION_TTL_MINUTES = "525600"
Start-Process -FilePath "cmd.exe" -ArgumentList "/c node `"F:\New Folder/node_modules/npm/bin/npm-cli.js`" start > `"F:\tmp\stockup_server.log`" 2>&1" -WorkingDirectory $web -WindowStyle Hidden | Out-Null
$ok = $false
for ($i = 0; $i -lt 25; $i++) { Start-Sleep -Seconds 2; try { $null = Invoke-WebRequest "http://127.0.0.1:8787/api/health" -TimeoutSec 3 -UseBasicParsing; $ok = $true; break } catch {} }
if (-not $ok) { Write-Output "  ❌ 服务没起来"; exit 1 }
Write-Output "  health OK"

Write-Output "=== 4) 导入海岛别墅投影 ==="
$r = curl.exe -s -F "file=@$fixture" http://127.0.0.1:8787/api/v1/projects | Out-String
Write-Output ("  " + $r.Trim())

Write-Output "=== 5) 同步游戏端配置 ==="
$token = (Get-Content "$data\bridge-token.txt" -Raw).Trim()
$json = "{`n  `"_comment`": `"stockup config: baseUrl = web app address; token = bridge token from the server admin.`",`n  `"baseUrl`": `"http://127.0.0.1:8787`",`n  `"token`": `"$token`"`n}`n"
[IO.File]::WriteAllText($cfg, $json, (New-Object Text.UTF8Encoding($false)))
Write-Output "  配置 token = $token"

Write-Output "=== 最终状态 ==="
Write-Output "  token: $token"
$p = (curl.exe -s http://127.0.0.1:8787/api/v1/projects | Out-String | ConvertFrom-Json)
Write-Output ("  项目: " + ($p.projects | ForEach-Object { $_.fileName + " (" + $_.materialCount + " 块/" + $_.materialKinds + " 种)" }))
Write-Output "  （成员/认领应为 0 → 你第一个登录仍是管理员）"
