# 独立验收：客户端模组（不认执行者自述，只看命令与产物）
$ErrorActionPreference = 'Continue'
$env:JAVA_HOME = "C:\Program Files\Java\jdk-25"
$env:Path = "C:\Program Files\Java\jdk-25\bin;$env:Path"
$env:GRADLE_USER_HOME = "F:\gradle-home"
$env:TEMP = "F:\tmp"; $env:TMP = "F:\tmp"

$mod = "F:\xiangmu\mod\mod"
$pass = 0; $fail = 0
function Check($name, $ok, $detail = '') {
  if ($ok) { $script:pass++; Write-Output ("PASS  " + $name + $(if ($detail) { "  :: " + $detail } else { '' })) }
  else { $script:fail++; Write-Output ("FAIL  " + $name + $(if ($detail) { "  :: " + $detail } else { '' })) }
}

if (!(Test-Path $mod)) { Write-Output "FAIL  模组目录不存在: $mod"; exit 1 }
Set-Location $mod

# 1. build
$log = "F:\xiangmu\mod\_verify\mod_build.log"
& .\gradlew.bat build --no-daemon *>&1 | Out-File $log -Encoding UTF8
$buildOk = (Select-String -Path $log -Pattern 'BUILD SUCCESSFUL' -Quiet)
Check 'gradlew build 成功' $buildOk
$jars = Get-ChildItem "$mod\build\libs" -Filter *.jar -ErrorAction SilentlyContinue | Where-Object { $_.Name -notmatch 'sources' }
Check '产出 jar' ($jars.Count -ge 1) (($jars | ForEach-Object { $_.Name }) -join ', ')

# 2. test
$tlog = "F:\xiangmu\mod\_verify\mod_test.log"
& .\gradlew.bat test --no-daemon *>&1 | Out-File $tlog -Encoding UTF8
Check 'gradlew test 成功' (Select-String -Path $tlog -Pattern 'BUILD SUCCESSFUL' -Quiet)
$xml = Get-ChildItem "$mod\build\test-results\test" -Filter *.xml -ErrorAction SilentlyContinue
$tests = 0; $skipped = 0; $failures = 0; $errors = 0
foreach ($f in $xml) {
  # 测试名里有中文：PS 5.1 默认按 ANSI 读会让 [xml] 解析失败，必须显式 UTF-8 读取再用正则取值
  $raw = Get-Content $f.FullName -Raw -Encoding UTF8
  if ($raw -match '<testsuite[^>]*tests="(\d+)"[^>]*skipped="(\d+)"[^>]*failures="(\d+)"[^>]*errors="(\d+)"') {
    $tests += [int]$Matches[1]; $skipped += [int]$Matches[2]
    $failures += [int]$Matches[3]; $errors += [int]$Matches[4]
  } else {
    Write-Output ("  (无法解析测试报告: " + $f.Name + ")")
  }
}
Check '测试数 >= 12' ($tests -ge 12) "tests=$tests"
Check 'skipped = 0' ($skipped -eq 0) "skipped=$skipped"
Check 'failures = 0 且 errors = 0' (($failures + $errors) -eq 0) "failures=$failures errors=$errors"

# 3. 契约打桩是否真起 HttpServer（而非 mock 掉网络层）
$testSrc = Get-ChildItem "$mod\src\test" -Recurse -Filter *.java -ErrorAction SilentlyContinue
$hasHttp = $false; $hasSkip = $false; $hasJunit = $false
foreach ($f in $testSrc) {
  $s = Get-Content $f.FullName -Raw
  if ($s -match 'com\.sun\.net\.httpserver|HttpServer') { $hasHttp = $true }
  if ($s -match '\.skip\(|@Disabled|assumeTrue') { $hasSkip = $true }
  if ($s -match '@Test') { $hasJunit = $true }
}
Check '测试里真起 HttpServer（不是 mock 网络）' $hasHttp
Check '没有 @Disabled / assumeTrue 之类跳过' (-not $hasSkip)
Check '存在真实 @Test' $hasJunit

# 4. 契约字段名逐个出现在源码里
$allSrc = (Get-ChildItem "$mod\src" -Recurse -Filter *.java | ForEach-Object { Get-Content $_.FullName -Raw }) -join "`n"
$fields = @('playerUuid','dimension','containerPos','containerType','clientSeq','items','materialId','count',
            'accepted','rejected','totalDelivered','generatedAt','tasks','nameZh','prepared','delivered','confirmed','done','box','stack','item')
$missing = $fields | Where-Object { $allSrc -notmatch [regex]::Escape($_) }
Check '契约字段名全部出现在实现里' ($missing.Count -eq 0) ("缺: " + ($missing -join ','))
$paths = @('/api/v1/handshake','/api/v1/tasks','/api/v1/ingest','/api/v1/prepare','/api/health','/api/v1/pair','X-Bridge-Token')
$mp = $paths | Where-Object { $allSrc -notmatch [regex]::Escape($_) }
Check '契约路径/鉴权头全部出现' ($mp.Count -eq 0) ("缺: " + ($mp -join ','))

# 5. 容器白名单覆盖（任意容器，不只是木桶）——接受两种写法：方块 id 字符串 或 Blocks.* 常量/类名
$byId = @('minecraft:barrel','minecraft:chest','minecraft:trapped_chest','minecraft:shulker_box','minecraft:hopper','minecraft:dispenser','minecraft:dropper','minecraft:furnace','minecraft:smoker','minecraft:blast_furnace','minecraft:brewing_stand')
$missId = $byId | Where-Object { $allSrc -notmatch [regex]::Escape($_) }
$byClass = @('BarrelBlock','ChestBlock','ShulkerBoxBlock','HopperBlock','DispenserBlock','DropperBlock','FurnaceBlock')
$missClass = $byClass | Where-Object { $allSrc -notmatch $_ }
if ($missId.Count -eq 0) {
  Check '容器覆盖齐全（方块 id 写法）' $true "命中 $($byId.Count) 种"
} elseif ($missClass.Count -eq 0) {
  Check '容器覆盖齐全（Blocks 常量写法）' $true "命中 $($byClass.Count) 种"
} else {
  Check '容器覆盖齐全' $false ("id 写法缺: " + ($missId -join ',') + " ; 类名写法缺: " + ($missClass -join ','))
}
$genericInventory = ($allSrc -match 'Inventory' -or $allSrc -match 'Container')
Check '用 Inventory/Container 泛化扫描（而非硬编码单一方块）' $genericInventory
Check '大箱子按 54 格处理' ($allSrc -match '54')

# 6. jar 内不应有硬编码假数据
if ($jars.Count -ge 1) {
  $tmp = "F:\tmp\jarcheck"
  if (Test-Path $tmp) { Remove-Item $tmp -Recurse -Force }
  # PS 5.1 的 Expand-Archive 只认 .zip 扩展名，这里改用 ZipFile 直接解 .jar
  Add-Type -AssemblyName System.IO.Compression.FileSystem
  $zipCopy = "F:\tmp\jarcheck.zip"
  Copy-Item $jars[0].FullName $zipCopy -Force
  try {
    [System.IO.Compression.ZipFile]::ExtractToDirectory($zipCopy, $tmp)
  } catch {
    Write-Output ("  (解压 jar 失败: " + $_.Exception.Message + ")")
  }
  $classFiles = Get-ChildItem $tmp -Recurse -Filter *.class -ErrorAction SilentlyContinue
  $raw = ($classFiles | ForEach-Object { [System.Text.Encoding]::UTF8.GetString([IO.File]::ReadAllBytes($_.FullName)) }) -join ''
  Check 'jar 里没有硬编码假任务数据（12094/159319 之类样例数字）' (-not ($raw -match '12094|159319|188726'))
  $fmj = Join-Path $tmp 'fabric.mod.json'
  Check 'fabric.mod.json 存在' (Test-Path $fmj)
  if (Test-Path $fmj) {
    $j = Get-Content $fmj -Raw -Encoding UTF8 | ConvertFrom-Json
    Check 'mod id 与 jar 名一致' ($jars[0].Name -like "$($j.id)*") "id=$($j.id) jar=$($jars[0].Name)"
    # depends 的 mc / java 必须与 gradle.properties 的目标一致，否则游戏里直接拒绝加载
    $mcTarget = (Select-String -Path "$mod\gradle.properties" -Pattern '^minecraft_version=(.+)$').Matches[0].Groups[1].Value.Trim()
    $mcDep = [string]$j.depends.minecraft
    Check "fabric.mod.json 的 minecraft 依赖跟上了目标 $mcTarget" ($mcDep -match [regex]::Escape($mcTarget)) "依赖=$mcDep 目标=$mcTarget"
    $javaDep = [string]$j.depends.java
    $javaWant = if ($mcTarget -match '^26\.') { '25' } else { '21' }
    Check "fabric.mod.json 的 java 依赖 >= $javaWant" ($javaDep -match $javaWant) "依赖=$javaDep"
  }
}

Write-Output ""
Write-Output ("===== 明卷结果：$pass 通过 / $fail 失败 =====")
