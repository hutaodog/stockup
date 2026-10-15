# 任务：复刻 Minecraft 客户端模组（备货 HUD + 任意容器一键入库）

## 0 全局（与《网页端方块清单》任务书共用，一字不改）
整体：复刻视频《三个AI做的模组，让骗赞服施工效率大飙升》前 1′37″ 的备货系统，两端同时做：
· 本份 = Minecraft 客户端模组：左上「我的备货任务」HUD + 任意容器一键入库 + 心跳上报
· 另一份 = 网页端「方块清单」（解析投影、派单认领、进度看板），按第 4 节契约提供服务
接缝：第 4 节契约**已冻结**，路径与字段名一个字不许改。要改就写 PROGRESS.md 的「契约变更请求」后停手。
工作目录 `F:\xiangmu\mod`。证据（只读）：`analysis\crops\`（HUD 与入库 GUI 放大图，界面照它做）。**网页端没就绪也要能编过、能过测试**——用打桩服务端自测。

## 1 开工前（任务 0）
1. 环境（实测组合，别乱换）：`JAVA_HOME=C:\Program Files\Java\jdk-25`（系统默认是 JDK 1.8；Java 21 报 "requires at least JVM runtime version 25"）；`GRADLE_USER_HOME=F:\gradle-home`；`TEMP=TMP=F:\tmp`（C 盘只剩 0.16GB）。
2. 起点 = 已验证模板：`Copy-Item -Recurse F:\xiangmu\mod\_spike\fabric F:\xiangmu\mod\mod`。模板 = Gradle 9.7.1 / loom 1.18-SNAPSHOT / MC 1.21.4 / loader 0.19.5 / fabric_api 0.119.4+1.21.4，wrapper 已指向本地发行包；实测 `build` 6分50秒出 jar、`test` 16 秒全绿。JUnit 5 已配好（junit-bom:5.11.4 + junit-jupiter + testRuntimeOnly junit-platform-launcher + useJUnitPlatform()）——Gradle 9 少了 launcher 报 "Failed to load JUnit Platform"。
3. 删掉模板自带的 `src\test\java\com\example\SmokeTest.java`（我的探针），测试从你自己写的开始数。
4. 写 PROGRESS.md 前 10 行（怎么理解、什么顺序、最大风险）后动工。

## 2 要做出的东西（界面照 analysis\crops\ 截图）
· **备货任务 HUD**（左上，F6 开关）：3 列 × 8 行；表头「我的备货任务」+ 右上计数器「N 完成 · 总数」；每行 = 图标 + 中文名 /「已有 x / y」/ 右侧「缺 z」；已完成行整行绿底 + 左侧绿条，文案变「网站已确认 x / y」+「✓ 已完成」；按缺降序、完成项沉底。
· **任意容器一键入库**：打开任何原版容器（木桶/箱子/大箱子/陷阱箱/潜影盒/漏斗/发射器/投掷器/熔炉/烟熏炉/高炉/酿造台）时顶部出现【开始入库】；点击 → 扫描容器全部格子汇总 → POST /api/v1/ingest；成功后按钮变【完成入库】并提示「完成入库OK」。大箱子扫两半共 54 格。
· **检索面板**：容器界面左侧只读面板（搜索框 + 分类图标 + 物品网格），底部「<分类> 已用 / 已扫容器总容量」（1 格 = 64 个，27 格 = 1728）。最简实现，不做拖拽。
· **心跳**：每 5 秒 POST /api/v1/handshake（幂等）+ GET /api/v1/tasks 刷 HUD；断线退避重试 3 次后进内存队列，恢复后按序补发。

## 3 完成条件（判卷命令，我会复跑）
1. `.\gradlew.bat build` 成功，`build\libs\` 有 jar。
2. `.\gradlew.bat test` 全绿、skipped 0、用例 ≥ 12（基线 0，只许增）。必须含：① 大箱子 54 格汇总正确；② 潜影盒内容物算入；③ 空容器 → items 为空且无异常；④ 石头等非容器不出按钮；⑤ 同 clientSeq 重投只计一次；⑥ 契约 JSON 字段名逐个断言（对第 4 节，少一个字段即失败）；⑦ 断网重试 3 次后入队、恢复后补发；⑧ 缺数 = need − delivered，delivered ≥ need 时判已完成。
3. 契约连通：用例里起 `com.sun.net.httpserver.HttpServer` 打桩，断言模组真实发出的 method / path / `X-Bridge-Token` 头 / body 与第 4 节完全一致（多出未定义字段也算失败）。
4. `.\gradlew.bat runClient` 是尽力而为项（要下 300MB+ 资源、需图形界面，我未实测）：能起来就记 PROGRESS.md，起不来写清现象；1、2、3 必须过。

## 4 冻结契约（网页端实现，你只许照调）
鉴权头 `X-Bridge-Token`，读 `F:\xiangmu\mod\web\data\bridge-token.txt`（网页端启动后生成；读不到就记 PROGRESS.md 并用空 token 重试）。端口 8787，只连 127.0.0.1。
· `POST /api/v1/handshake` {playerUuid, playerName, mcVersion, modVersion} → {ok, bound, playerName}
· `GET  /api/v1/tasks?playerUuid=` → {generatedAt, tasks:[{materialId, nameZh, need, prepared, delivered, confirmed, box, stack, item, done}]}
· `POST /api/v1/ingest` {playerUuid, dimension, containerPos:[x,y,z], containerType, clientSeq, items:[{materialId, count}]} → {ok, accepted:[{materialId, accepted, totalDelivered}], rejected:[{materialId, reason}]}
 语义：每次上报容器**当前完整内容**，不用自己算增量；服务端按 `(playerUuid, dimension, containerPos, materialId)` 记历史最大已计数、只计增量（同 clientSeq 重投返回同结果）；大箱子以坐标较小的一半为 containerPos；token 错 → 401。
· `POST /api/v1/prepare` {playerUuid, materialId, prepared} → {ok, prepared}
· `GET  /api/health` → {ok, version}

## 5 我替领导拍的板（有异议仍照做，写 PROGRESS.md）
· 版本：视频里游戏是 26.1.2，本机没有，按 1.21.4 做（模板即此版本），差异记 PROGRESS.md。
· HUD 默认开启、F6 切换；中文名用网页返回的 nameZh，缺则显示英文 ID。
· 「血量名牌」「目标方块卡片」等视频里其它 HUD 不在本任务范围。

## 6 禁区与止损
· 只许写 `mod\**`；不许碰 `web\**`、`analysis\**`、`_spike\**`（要改模板先复制走）。
· 不许删测试、`.skip`、放松断言、mock 被测对象、`|| true`；不许把网络调用在测试里写成直接 return true。
· 反向验证：把上报 path 或容器扫描改错一处，契约/容器测试必须变红后改回。
· 同一验收连败 3 次停下换路子，现象写进 BLOCKED.md；比基线差就回滚如实报告。
· 实测坑：系统 `JAVA_HOME` 是 JDK 1.8；Java 21 带不动 Loom 1.18；Gradle 9 必须声明 `junit-platform-launcher`；**写 .java 别用 `Set-Content -Encoding UTF8`（带 BOM，javac 报「非法字符 '\ufeff'」）：用编辑器，或 `[IO.File]::WriteAllText(路径,内容,(New-Object Text.UTF8Encoding($false)))`**；直连 services.gradle.org 仅 ~230KB/s、wrapper 默认 10 秒超时必失败（模板已改指本地 zip）；`~/.gitconfig` 里 github 走失效代理 127.0.0.1:65532，git 拉不动，要拉就 HTTPS 下 zip。

## 7 断点续跑
· 每完成一步往 PROGRESS.md 追一行（做了什么、命令、结果数字）。
· 接手会话先读 PROGRESS.md，别重做。
· 卡住写 BLOCKED.md（现象、试过什么、需要什么）后停。
