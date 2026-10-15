# 启动网页端服务（验收用；作为后台任务运行，日志落 _verify）
$env:npm_config_cache = "F:\npm-cache"
$env:TEMP = "F:\tmp"; $env:TMP = "F:\tmp"
$web = "F:\xiangmu\mod\web"
Set-Location $web

if (!(Test-Path "$web\node_modules")) {
  Write-Output "node_modules 不存在，先 npm install"
  npm install --no-audit --no-fund 2>&1 | Select-Object -Last 5 | Write-Output
}

# 由 package.json 决定启动命令
$pkg = Get-Content "$web\package.json" -Raw | ConvertFrom-Json
$script = if ($pkg.scripts.dev) { 'dev' } elseif ($pkg.scripts.start) { 'start' } else { $null }
if (-not $script) { Write-Output "FAIL  package.json 里既没有 dev 也没有 start 脚本"; exit 1 }
Write-Output ("启动: npm run " + $script)

$job = Start-Job -ScriptBlock {
  param($dir, $s)
  Set-Location $dir
  $env:npm_config_cache = "F:\npm-cache"; $env:TEMP = "F:\tmp"; $env:TMP = "F:\tmp"
  npm run $s 2>&1
} -ArgumentList $web, $script

$ok = $false
for ($i = 0; $i -lt 60; $i++) {
  Start-Sleep -Seconds 2
  try {
    $r = Invoke-WebRequest "http://127.0.0.1:8787/api/health" -TimeoutSec 3 -UseBasicParsing
    if ($r.StatusCode -eq 200) { Write-Output ("health 200 :: " + $r.Content); $ok = $true; break }
  } catch { }
  if ($job.State -eq 'Failed' -or $job.State -eq 'Completed') { break }
}
if (-not $ok) {
  Write-Output "FAIL  120 秒内 /api/health 未返回 200，服务输出如下："
  Receive-Job $job | Select-Object -Last 40 | Write-Output
  exit 1
}
Write-Output "服务已就绪，保持运行（用 job_kill 停止）。以下是服务日志："
while ($true) {
  Receive-Job $job | Select-Object -Last 20 | Write-Output
  if ($job.State -eq 'Completed' -or $job.State -eq 'Failed') { Write-Output "服务进程退出"; break }
  Start-Sleep -Seconds 20
}
