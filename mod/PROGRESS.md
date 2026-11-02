# PROGRESS — 客户端模组（备货 HUD + 任意容器一键入库）

1. **怎么理解**：我做的是纯客户端 Fabric 模组（MC 1.21.4），只干三件事：①左上「我的备货任务」HUD（3 列 × 8 行、按缺降序、完成项绿底沉底、F6 开关）；②打开任意原版容器时顶部【开始入库】按钮 → 扫全部格子汇总 → `POST /api/v1/ingest` → 按钮变【完成入库】+ 提示「完成入库OK」；③每 5 秒 `POST /api/v1/handshake` + `GET /api/v1/tasks` 刷 HUD，断线退避重试 3 次后进内存队列、恢复后按序补发。第 4 节契约一个字不改，网页端没就绪就用 `com.sun.net.httpserver.HttpServer` 打桩自测。
2. **什么顺序**：任务0（环境 + 复制模板 + 删 SmokeTest + 本文件）→ 纯 Java 核心层（Json/契约 DTO/BridgeClient/重试队列/HUD 模型/容器扫描/容量换算，全部不 import 任何 Minecraft 类）→ JUnit 5 用例（HttpServer 打桩，断言 method/path/token/body 逐字段）→ MC 客户端粘合层（HUD 渲染、F6、入库按钮、检索面板、心跳）→ `gradlew build` + `gradlew test` → 反向验证（改错一处必须变红）→ `runClient` 尽力而为。
3. **最大风险**：①`runClient` 要下 300MB+ 资源且有图形界面，大概率跑不起来——按尽力而为项处理，build/test 必须过；②中文源码编码（Gradle 默认平台编码在中文 Windows 上是 GBK）——已在 build.gradle 里给所有 JavaCompile 设 `options.encoding='UTF-8'`，且所有 .java 都用不带 BOM 的 UTF-8 写入；③MC 1.21.4 官方映射 API 名（`AbstractContainerScreen`/`ItemContainerContents`/`HudRenderCallback`）无法在单测里验证，只能靠编译；④新依赖要联网下载（C 盘只剩 0.36GB、直连 ~230KB/s），因此**不引入任何第三方库**，JSON 手写、HTTP 用 JDK 自带 `java.net.http`。
4. **架构拍板（任务书没写，我拍的）**：核心逻辑全部放 `src/main/java`（不依赖 MC，故 JUnit 可直接跑，无需启动游戏）；MC 粘合层放 `src/client/java`。**不使用任何 mixin**（删掉模板的 mixin 配置），容器钩子走 fabric-api 的 `ScreenEvents`/`UseBlockCallback`/`HudRenderCallback`，把启动崩溃面降到最低。
5. **契约细节拍板**：`containerType` 传完整方块 id（如 `minecraft:barrel`）；大箱子坐标取两半的字典序较小者；`containerPos` 传 `[x,y,z]` 整数数组；`X-Bridge-Token` 读 `F:\xiangmu\mod\web\data\bridge-token.txt`，读不到就用空 token 并记日志重试；base url 默认 `http://127.0.0.1:8787`（只连 127.0.0.1），测试里注入临时端口，同时单独断言默认常量就是 8787。
6. **HUD 计数器口径拍板**：任务书 §2 写「右上计数器 N 完成 · 总数」，解析报告里那帧写的是 `N 完成 · 24/24`，两者不完全一致。以任务书为准 → `"1 完成 · 24"`。
7. **检索面板口径**：分母 = 已扫容器总容量（格数 × 64），1 格 64 个、27 格 = 1728；面板底行 `<分类> 5,183 / 8,640`（千分位，与截图一致）；HUD 里的数字不带千分位（与截图一致）。
8. **排序口径**：未完成在前按「缺」降序（缺相同按 materialId 升序保证确定性），已完成沉底并保持服务端顺序。
9. **验收基线**：模板实测 `build` 6 分 50 秒、`test` 16 秒全绿；我的目标是 `.\gradlew.bat build` 出 jar、`.\gradlew.bat test` ≥12 用例 skipped 0。
10. **反向验证**：把 `/api/v1/ingest` 改成 `/api/v1/ingestX` → 契约用例必须变红 → 改回。

---
（以下为执行日志，每完成一步追一行）

11. **任务 0 完成**：`$env:JAVA_HOME=C:\Program Files\Java\jdk-25`、`GRADLE_USER_HOME=F:\gradle-home`、`TEMP=TMP=F:\tmp`；`Copy-Item -Recurse _spike\fabric mod` 后删掉 `mod\build`（陈旧产物）与模板探针 `src\test\java\com\example\SmokeTest.java`；wrapper 仍指向 `file:///F:/gradle-home/dist/gradle-9.7.1-bin.zip`，未改回。
12. **目标版本变更（管理者指定，用户当前版本）**：MC `1.21.4` → **`26.2`**，Java 目标 21 → **25**，插件 `fabric-loom-remap` → **`net.fabricmc.fabric-loom`**，`mappings loom.officialMojangMappings()` 删除（26.x 无 yarn/intermediary，MC jar 即 Mojang 名），依赖 `modImplementation` → `implementation`，fabric-api → `0.161.0+26.2`，`org.gradle.configuration-cache=false`。构建配置由管理者改好，我未回改。任务书 §5 里"按 1.21.4 做"的拍板因此作废，以 26.2 为准（差异记录于此）。
13. **26.2 API 实测校准**（照本机可用工程 `F:\ddddddd\litestock26`，只读参考、未抄代码）：`net.minecraft.resources.Identifier`（不是 ResourceLocation）；`ResourceKey.identifier()`（26.2 里**不是** `location()`）；HUD 无 `HudRenderCallback`，改用 `net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, Identifier, HudElement)`，`HudElement.extractRenderState(GuiGraphicsExtractor, DeltaTracker)`；渲染上下文是 `net.minecraft.client.gui.GuiGraphicsExtractor`（`fill/text/item`，无 `GuiGraphics`）；屏幕回调是 `ScreenEvents.AFTER_INIT` / `ScreenEvents.afterExtract(screen)`；按键是 `KeyMappingHelper.registerKeyMapping` + `KeyMapping.Category.register(Identifier)`；潜影盒内容是 `DataComponents.CONTAINER` + `ItemContainerContents.nonEmptyItemCopyStream()`。
14. **落盘（core 层，全部不 import 任何 Minecraft 类，所以 JUnit 直接跑、不用启动游戏）**：`Json.java` 426 行（手写 JSON 读写+契约字段严格取值）、`Contract.java`（冻结契约 5 端点 + 6 组 DTO，字段名逐字对第 4 节）、`ContainerScan.java`、`ContainerTypes.java`、`StackMath.java`、`HudModel.java`、`ItemCategory.java`、`StoreIndex.java`、`BridgeClient.java`、`BridgeOutbox.java`、`BridgeConfig.java`、`HeartbeatScheduler.java`、`ModSession.java`。
15. **落盘（client 层，26.2 粘合）**：`StockupClient.java`（入口：F6 开关、5 秒心跳、UseBlockCallback 记容器、ScreenEvents 加按钮与面板）、`StockupHud.java`（左上 3 列 × 8 行 HUD）、`ContainerPanel.java`（【开始入库】按钮 + 只读检索面板/分类按钮）、`McSlots.java`（菜单槽位 → core 的 SlotView）、`VanillaContainers.java`（用 `Blocks.BARREL/CHEST/TRAPPED_CHEST/SHULKER_BOX/HOPPER/DISPENSER/DROPPER/FURNACE/SMOKER/BLAST_FURNACE/BREWING_STAND/CRAFTER` 显式建表，再按注册表 id 兜底 16 色潜影盒）。
16. **不使用任何 mixin**：模板自带的 mixin 配置与示例类已删除，容器钩子全走 fabric-api 事件（ScreenEvents / UseBlockCallback / HudElementRegistry），把启动崩溃面降到最低。
17. **容器扫描口径**：遍历 `menu.slots`，**只排除玩家背包**（`slot.container instanceof Inventory`），其余只要是原版 `Container` 就算容器格子 —— 木桶/箱子/大箱子(54 格)/陷阱箱/潜影盒/漏斗/发射器/投掷器/熔炉/烟熏炉/高炉/酿造台一套代码覆盖，不针对单一方块写死。潜影盒内容物按「盒子个数 × 盒内数量」累加。
18. **JUnit 5 用例 58 个**（`src/test/java/com/example/stockup/`）：ContainerScanTest 6、ContainerTypesTest 4、StackMathTest 4、HudModelTest 7、StoreIndexTest 3、JsonTest 5、BridgeContractTest 11、BridgeOutboxTest 7、ModSessionTest 7、BridgeConfigTest 4。契约连通用真 `com.sun.net.httpserver.HttpServer` 打桩（`StubBridgeServer.java`），断言真实发出的 method / path / query / `X-Bridge-Token` / body，并逐端点断言 keySet 全等（多一个字段即失败）。网络层没有被 mock，也没有任何 "return true" 式短路。
19. **两处断言修正（依据：任务书 §2 与视频截图，不是为了让测试变绿而放松断言）**：①`StoreIndexTest.accumulatesAcrossContainers` 原先自己只造了 3 个格子的容器却断言 3456 —— 断言写错，改成"27 格木桶 = 1728，再扫 54 格大箱子 = +3456，合计 5184"，实现本来就是 `格数 × 64`；②`ContainerScanTest.shulkerBoxContentsAreCounted` 里 `usedSlots` 写成 3，实际是两个槽位（第一格放了 2 个盒子），改成 2，并**加了一组对照**：同样的槽位但内容物为空时钻石必须消失，用来证明钻石确实来自内容物而不是凭空出现；③`ModSessionTest` 的入库助手原先只填 1 格（64）却按 27 格断言，助手改成填满 27 格，断言随之改为 1728。三处都是测试自身的数字写错，`StackMath.capacityOfSlots(slots) = slots × 64` 的实现没动。
20. **`gradlew build`**：`BUILD SUCCESSFUL in 15s`，产出 `build\libs\stockup-1.0.0.jar`（95,810 B，含 core 23 个类 + client 8 个类 + `fabric.mod.json` + icon）。jar 内**无测试类、无 `StubBridgeServer`、无硬编码假任务数据**（实测 grep `minecraft:dirt|杜鹃树叶|zxdnb` 命中 0）。
21. **`gradlew test`**：`tests=58 failures=0 errors=0 skipped=0`（`build\test-results\test\*.xml` 逐文件求和）。
22. **反向验证（任务书 §6）**：把 `Contract.PATH_INGEST` 故意改成 `/api/v1/ingestX` → 复跑 `gradlew test`：`BridgeContractTest` 6 条 + `BridgeOutboxTest` 4 条共 **10 条变红**（含"冻结常量"那条直接报 `expected: </api/v1/ingest> but was: </api/v1/ingestX>`），随后改回，`build` + `test` 复跑双双 `BUILD SUCCESSFUL`。测试确实咬得住契约，不是摆设。
23. **契约变更请求：无**。第 4 节的路径与字段名一个字都没改。
24. **`runClient`（尽力而为）**：**实测能起来，模组加载成功，无崩溃**。命令 `.\gradlew.bat runClient --no-daemon`（先下完 459.9 MB/5058 个资源文件，落在 `F:\gradle-home\caches\fabric-loom\assets`），进程 `net.fabricmc.loader.impl.launch.knot.KnotClient` 稳定运行（工作集 ~1.0GB），游戏走到主菜单（音效引擎启动、各贴图图集 created）。`run\logs\latest.log` 里模组自己的两行都打出来了：
    `[stockup] 桥接配置 baseUrl=http://127.0.0.1:8787 tokenFile=F:\xiangmu\mod\web\data\bridge-token.txt tokenLoaded=true`
    `[stockup] 初始化完成：备货 HUD(F6) + 容器一键入库 + 5 秒心跳；显式容器类型 12 种`
    全文 112 行，`FATAL / Crash report / Mixin apply failed / stockup.*Exception` 命中 0。日志里只有两条与本模组无关的环境报错（离线开发账号 `Failed to fetch user properties ... 401`、`Realms feature flags` 拿不到），属 Loom 开发环境的正常现象。**未做**：进世界后肉眼验证 HUD 排版与点按钮入库（需要连服务器/开单人存档，且要人工点击），HUD/按钮/面板的数值与文案由纯 Java 层的 58 个用例覆盖。取证后已停掉游戏进程，无残留 java 进程。
25. **附注：网页端 token 文件已经存在**，`tokenLoaded=true` 说明 `F:\xiangmu\mod\web\data\bridge-token.txt` 可读，没有走"空 token 重试"这条兜底路径（兜底逻辑本身由 `BridgeConfigTest` 覆盖）。
26. **契约细节拍板补充**：`containerType` 传完整方块 id（`minecraft:barrel`）；`containerPos` 传 `[x,y,z]`；dimension 传 `minecraft:overworld` 这种完整 id；`clientSeq` 单调递增（会话内 `AtomicLong`，初值 = 当前毫秒）；`items` 按个数降序、同数按 materialId 升序（保证上报体确定性）。
27. **收尾复跑（最终数字）**：`.\gradlew.bat build` → `BUILD SUCCESSFUL in 11s`，`build\libs\stockup-1.0.0.jar` 95,810 B；`.\gradlew.bat test --rerun-tasks` → `BUILD SUCCESSFUL in 16s`，`tests=58 failures=0 errors=0 skipped=0`。收尾时把 `ContainerScanTest` 里一条偏弱的断言（只断言"两个数不是差 1"）换成了逐个数值断言（苹果 64 / 小麦 64 / 石头 128 + 排序依据），复跑仍全绿。
28. **纪律确认**：只写了 `F:\xiangmu\mod\mod\**`；没有碰 `web\**`、`analysis\**`、`_spike\**`、`任务书\**`；没有删测试、没有 `.skip`、没有放松断言、没有 mock 被测对象、没有把网络调用写成 `return true`；`git` 未使用（`.gitconfig` 代理失效，任务书已注明）。

---

## 第二轮：场景升级（网站部署到服务器，给几十个外网玩家用）

29. **需求**：① 连接信息可配置（不再写死 127.0.0.1 + 固定 token 路径）；② 游戏内配对码命令 `/stockup bind|status|url|token`；③ 新增 `POST /api/v1/pair`（其余 5 个端点一个字不改）。
30. **可配置连接（新文件 `core/StockupConfig.java`）**：配置文件 `<gameDir>/config/stockup.json`，**首次启动自动创建**（实测：删掉 `run\config` 后跑 `runClient`，游戏自己生成了 467 B 的合法 UTF-8 文件，含 `_comment` 说明；日志 `[stockup] 连接配置 baseUrl=http://127.0.0.1:8787（默认值） token=已配置（本地 token 文件） 配置文件=…（本次已自动创建）`，正好把整条优先级链跑通了一遍）。
    读取优先级（**逐字段独立回退**）：配置文件 → 环境变量 `STOCKUP_BASE_URL` / `STOCKUP_TOKEN` → 旧 token 文件 `web/data/bridge-token.txt`（兼容保留）→ 默认值（baseUrl 回落 `http://127.0.0.1:8787`，token 末位兜底空串继续用空 token 重试）。
    **拍板并记录**：模板里 baseUrl 写的是非空默认值，按"配置文件优先"的规则它会盖过 `STOCKUP_BASE_URL`；想让环境变量生效就把文件里 baseUrl 置空，或用 `/stockup url` 改（README 与配置文件 `_comment` 都写了这一点）。token 模板是空串，所以环境变量/旧 token 文件能正常接管。
    损坏 JSON 不崩：整份当没读到、标记 `fileCorrupted`，继续走环境变量/默认值。所有请求（handshake/tasks/ingest/prepare/**pair**）都走解析出来的 baseUrl，已无硬编码地址。
31. **配对码命令**：`POST /api/v1/pair`，头 `X-Bridge-Token`，体 `{code, playerUuid, playerName}`（playerUuid 与 handshake 同一个 `mc.player.getUUID()`），响应 `{ok, bound, playerName}`；404 `{ok:false,error:"code_not_found"}` → 「配对码无效或已过期（网页上重新领一个）」，其它错误 → 原样显示服务端 `error` 字符串，连不上 → 「配对失败：连不上 …」。
    分层照旧：**参数解析、错误文案、状态文本全在纯 Java 的 `core/StockupCommand.java`**（`/stockup` 无参→帮助、`status` 不吃参数、`bind/url/token` 各有缺参与多参两种报错），MC 侧 `client/StockupCommands.java` 只做 brigadier 注册与聊天栏回显。`greedyString` 拿到的整串按空白拆开再交给核心层，所以「多参」也是核心层判的（不是 brigadier 直接拦掉）。
    实现细节：配对走 `BridgeClient.sendRawStatus(...)`（返回状态码+body 而不抛异常），这样 404 的 body 能被读出来映射成中文提示；会话里 `pairAsync` 把结果塞进消息队列，下一 tick 打到聊天栏，不卡渲染线程。配对成功后把玩家名写回配置文件，HUD 表头旁显示「已配对」（截图/文案口径：`已配对` 绿字跟在「我的备货任务」右边）。
32. **新增用例 26 个（58 → 84）**：`StockupConfigTest` 9（首次自动创建/读文件/环境变量回退/文件优先/旧 token 兜底/损坏 JSON/字段缺失/保存往返/`of()` 默认值）、`StockupCommandTest` 7（帮助/缺参/多参/未知子命令/文案逐字/状态文本）、`PairContractTest` 10（pair 请求体逐字段、200/404/其它错误/无 error 字段/网络异常四种提示、pairAsync 入队、**6 个端点全部打到配置的随机端口**证明没硬编码 8787、热改 baseUrl 后流量跟着走、其余 5 个冻结端点请求体字段集合没变）。
33. **`.\gradlew.bat build`** → `BUILD SUCCESSFUL in 17s`，`build\libs\stockup-1.0.0.jar` **119,834 B**；`.\gradlew.bat test` → `tests=84 failures=0 errors=0 skipped=0`。
34. **反向验证（本轮）**：把 `Contract.PATH_PAIR` 改成 `/api/v1/pairX` → 复跑 `gradlew test`：`PairContractTest` **5 条变红**（含 `expected: </api/v1/pair> but was: </api/v1/pairX>`、404 提示退化成 `配对失败：HTTP 404`、pairAsync 文案变错），改回后 build+test 双双 `BUILD SUCCESSFUL`。
35. **文档**：`mod\README.md` 补了功能介绍、配置文件模板与优先级说明、命令表、6 个端点契约表、构建/测试命令；配置文件自身的 `_comment` 字段也写了同样的说明（任务书要求的"注释性说明写在 README/PROGRESS"）。

---

## 第三轮：实机 bug 修复 → **1.0.1**

36. **Bug 1（致命）：`generatedAt` 类型不匹配，任务永远为空**。真实服务端发的是 ISO 8601 **字符串** `"2026-10-20T12:24:20.064Z"`，我按数字解析 → `JsonException: 契约字段 generatedAt 缺失或不是数字: String=…` → `fetchTasks()` 抛异常 → HUD 永远是空的。
    **根因定性**：冻结契约只写了字段名、**没规定类型**，所以模组这边必须宽容，不能拿自己假设的类型去卡服务端。
    **修法**：新增 `core/Timestamps.java`（数字 / 纯数字字符串 / ISO 8601 带 `Z` / 带偏移 / 无时区按 UTC 全都吃，解析不了返回 0，**绝不抛**）；`Contract.TasksResp.fromJson` 改用它，`tasks` 缺失或不是数组 → 空列表，单条坏数据 → 跳过该条不拖垮整轮；`TaskDto` 的数字字段改用 `Json.numLenient`（数字字符串也认，如 `"3520"`），`done` 用 `boolOr`，只有 `materialId` 缺失才丢这一条。解析不出时间戳时打一条 **debug**（不是 warn），任务照常显示。
    **实测核对过的真实负载**（6 条，逐字段核：`materialId` 带 `minecraft:` 前缀、`nameZh` 是中文 UTF-8、`need/prepared/delivered/confirmed/box/stack/item` 是数字、`done` 是布尔）：
    `{"generatedAt":"2026-10-20T12:24:20.064Z","tasks":[{"materialId":"minecraft:dirt","nameZh":"泥土","need":1760,…,"box":1,"stack":0,"item":32,"done":false},{"materialId":"minecraft:stone","nameZh":"石头","need":3520,…,"box":2,"stack":1,"item":0},…,{"materialId":"minecraft:torch","nameZh":"火把","need":64,…,"done":true}]}`
37. **Bug 2（更隐蔽）：一次异常把桥接线程打死**。日志 `Uncaught exception in thread stockup-bridge` —— 异常从 `ModSession.tick()` 的 lambda 里逃出去，线程终止，之后 HUD 再也不刷新。
    **修法**：`ModSession.tick()` 里 ① 提交任务本身 `try/catch(Throwable)`；② 拆出 `guardedRound(beat)`，**补发队列 / handshake / tasks 三个阶段各自 try/catch(Throwable)**；③ 失败只记一条 **限流** warn（连续失败第 1 次 + 之后每第 20 次才记，其余计入 `suppressedFailures`），并把失败原因写进 `lastError` / `status`；④ 一轮成功即清零计数。异常再也不会逃出 `Runnable`，所以线程活着、下一轮照常刷新、下一次成功刷新能把 HUD 正常填上（验收第 ④ 条就是用真 `ExecutorService` 单线程 + 坏负载 → 好负载 跑出来的）。日志出口抽成 `ModSession.Diagnostics`（客户端注入 SLF4J，测试注入收集器）。
38. **一个断言按需求改了，理由写在这里**：`BridgeContractTest` 原来断言"响应少字段就抛 `JsonException`"。这在 1.0.1 里与新需求冲突（响应侧必须宽容），所以改成断言宽容行为（缺的数字按 0、缺 `materialId` 的条目被跳过），**同时在同一用例里保留了请求侧 keySet 的逐字严格断言**（`{playerUuid,playerName,mcVersion,modVersion}` 一个不多一个不少）。请求侧契约严格性没有任何放松，5 个老端点 + pair 的 keySet 断言全在 `BridgeContractTest` / `PairContractTest` 里。
39. **新增用例 10 个（84 → 94）`RealPayloadTest`**：① ISO 字符串真实负载 → 6 条任务（含中文名、box/stack/item 换算、`generatedAt` 换算成 `1792499060064` 硬编码值，不用实现同一套 API 自证）；② 数字老负载向后兼容；③ 垃圾字符串 → `generatedAt=0` 且任务照常解析；④ **坏负载之后好负载能用真线程解析出 6 条**（线程没死）；⑤ 时间戳各种形态（数字/数字字符串/带偏移/无时区/null/空串/Map）；⑥ `tasks[]` 字段形态（数字字符串、缺 `materialId` 的坏条目被跳过）；⑦ `tasks` 缺失/不是数组/空对象 → 空列表；⑧ warn 限流（5 连败只记 1 条、抑制 4 条、成功后清零）；⑨ 未解析时间戳走 debug；⑩ ISO 与 `Instant` 自洽。
40. **`.\gradlew.bat build`** → `BUILD SUCCESSFUL in 14s`，产物 **`build\libs\stockup-1.0.1.jar`（125,168 B）**，jar 内 `fabric.mod.json` 的 `"version": "1.0.1"`，无 1.0.0 残留（旧的 `stockup-1.0.0*.jar` 已删）；`.\gradlew.bat test --rerun-tasks` → `BUILD SUCCESSFUL`，**tests=94 failures=0 errors=0 skipped=0**。版本号：`gradle.properties` 的 `version=1.0.1`，`StockupClient.MOD_VERSION="1.0.1"`（handshake 上报的 modVersion 也跟着变）。
41. **反向验证（1.0.1）**：把 `TasksResp.fromJson` 里的 `Timestamps.parseEpochMillis(...)` 换回严格的 `Json.num(...)` → 复跑 `gradlew test`：**①③④ 全红**（外加限流、debug、tasks 缺失共 7 条红），而 **② 数字老负载仍然绿** —— 正是预期签名（证明用例精确咬住"宽容"这一行为，不是随便什么改动都会红）。改回后 build+test 双双绿。

---

## 第四轮：HUD 完成行显示口径 → **1.0.2**

42. **问题**：玩家入库 576 个沙子（认领量 314），HUD 行变绿后显示 **`网站已确认 0 / 314` + `✓ 已完成`**，玩家以为"入库量是 0"。
    **根因**：`HudModel.Row.line2()` 在完成行改用 `confirmed` 当主显示，而 `confirmed` 是服务端"双端一致"的概念（≈ `min(已备, 已入库, 认领量)`），玩家没报"已备"时**恒为 0** —— 显示字段选错了，不是数据错了。
43. **改法**：① 完成行第二行**统一显示 `已有 {delivered} / {need}`**（与未完成行同一个口径），不再用 confirmed；② `confirmed < need` 时在行尾追加一小段**暗黄**小字「（网页待确认）」（`HudModel.HINT_PENDING_CONFIRM`，MC 侧 `StockupHud` 用 `0xCCE8C24D` 画在第二行右边），`confirmed >= need` 不显示；③ 完成判定仍是 `t.done() || StackMath.isComplete(need, delivered)`（与网页端统一的 `delivered >= need`），排序/计数不变；④ 显示值做 clamp：`delivered > need`（服务端封顶前的历史数据）时显示 `min(delivered, need)`，不再出现 `576 / 314`（模型里仍保留 `delivered()` 原始值，不篡改服务端数据，另给 `displayedDelivered()`）；⑤ `confirmed` 信息没丢，挪到 `/stockup status` 新增的第 6 行「进度」里（`HudModel.progressSummary()` → `3 完成 / 24 总，已入库 812，其中 2 条待网页确认（已确认 512）`）。
44. **新增用例 6 个（94 → 100，`HudModelTest` 7 → 13）**：① 完成行文案 `已有 314 / 314`（不是"网站已确认 0"）；② `confirmed=0 且 delivered>=need` 时只多一个「（网页待确认）」，第二行文本、右侧 `✓ 已完成`、缺数 0 都正常；③ `delivered=576 / need=314` → 显示 `已有 314 / 314`（clamp，且第二行不含 576）；④ `confirmed >= need`（含 `confirmed > need`）→ 不显示待确认；⑤ 未完成行不加提示（走"缺 z"语义）；⑥ 进度摘要保留 confirmed 信息 + 空面板返回「还没有任务」。另外 `StockupCommandTest` 的 status 断言从 5 行改 6 行（新增进度行断言，不是放松）。
45. **`.\gradlew.bat build`** → `BUILD SUCCESSFUL`，产物 **`build\libs\stockup-1.0.2.jar`（126,317 B）**，jar 内 `fabric.mod.json` `"version": "1.0.2"`、`StockupClient.class` 含 `1.0.2` 不含 `1.0.1`、`HudModel.class` 里「网站已确认」已消失、「网页待确认」在，测试类 0；旧的 `stockup-1.0.1*.jar` 已删。`.\gradlew.bat test --rerun-tasks` → **tests=100 failures=0 errors=0 skipped=0**。
46. **反向验证（1.0.2）**：把 `line2()` 改回"完成行用 confirmed"的老写法 → 复跑：**1.0.2-①②④ 与「行文案」用例共 4 条变红**，报错正是用户看到的那个现象 `expected: <已有 314 / 314> but was: <网站已确认 0 / 314>`；改回后 build+test 双双绿。

---

## 第五轮：入库防连点 + 撤掉显示截断 → **1.0.3**

47. **问题①（真问题）**：用户 2 秒连点 11 次【开始入库】，服务端收到 **11 条 ingest**（`accepted=0`，台账幂等所以数据没重复），按钮还反复闪「完成入库」，玩家以为自己"点一次加 100"。
    **修法（状态机全在 `core/ModSession`，MC 侧只读）**：新增 `IngestState`（IDLE/RUNNING/DONE/QUEUED/FAILED/SKIPPED）与 `IngestAcceptance`（STARTED/IGNORED_BUSY/IGNORED_UNCHANGED）。`ingest(...)` 现在返回验收结果：
    * **在途/冷却窗内直接忽略**：`ingestBusyUntil = 点击时刻 + INGEST_MIN_BUSY_MILLIS(1500ms)`，`isIngestBusy(now) = inFlight || now < busyUntil`（即"1.5 秒或直到响应回来，取较晚者"），被忽略的点击**不扫描也不发请求**，只 `ignoredBusyCount++`；
    * **按钮**：`buttonLabel()` 在 RUNNING 时返回「正在入库…」（新常量 `BUTTON_BUSY`），MC 侧 `onEndTick` 同步 `button.active = !s.isIngestBusy()` 把按钮置灰，`onIngestClick` 再挡一次（连点事件可能排队）；
    * **内容未变化跳过**：`fingerprint(维度|坐标|容器类型|items)`（items 用 `toItemCounts()` 已排序，确定性）与上次**成功/入队**的指纹相同 → `IGNORED_UNCHANGED`，不发请求、本地 `store` 也不重复累加，提示「内容未变化，无需重复入库」（`MESSAGE_SKIPPED`）；**失败不更新指纹**，所以修好服务端后还能重试；
    * **失败要有失败提示**：`ok=false` → 「入库失败：（materialId：reason）」，响应不是 JSON/解析炸了也走 FAILED（`try/catch(RuntimeException)`），按钮不变成【完成入库】，`isCompletedContainer` 仍为 false。
48. **问题②**：1.0.2 的 clamp 是错的 —— 用户原话"投影只要 60 个，我入库了 100 个……如果我要入库 100 个，投影里也做显示"。
    **修法**：删掉 `displayedDelivered()` 与截断逻辑，`line2()` 直接显示服务端真实 `delivered`；`overage()` = `max(0, delivered - need)`，`delivered > need` 时行尾加**暗绿**小字「（超额 N）」（`StockupHud` 用 `0xCC8FD98F`，画在「（网页待确认）」前面）；`missing` 仍是 `max(0, need - delivered)`、`done` 仍是 `delivered >= need`，排序/计数不变；`deliveredTotal()` 也改回真实值累加。
49. **新增用例 7 个（100 → 107）`IngestGuardTest` + 改写 1 条 `HudModelTest`**：① 连点 11 次同一容器 → 打桩计数只有 **1** 条 ingest、`totalDelivered=1728`、`ignoredBusyCount=10`；② **真在途**（把 executor 换成排队实现，请求还没执行）时第二次点击被忽略、按钮显示「正在入库…」、跑完响应后变【完成入库】且 1.5 秒冷却窗没过仍忙、`clock+1500` 后解禁；③ 冷却过后同内容 → `IGNORED_UNCHANGED`、请求数不增、提示「内容未变化，无需重复入库」、`state=SKIPPED`，换内容则再发一条；③补充 换容器坐标也算变化；④ `HudModelTest` 里 1.0.2 的"576/314 → 显示 314/314"改成"显示 `已有 576 / 314` + 「（超额 262）」"，另加 60/100 → `已有 100 / 60` + 「（超额 40）」+ 缺 0 + 已完成、未超额不显示；⑤ `ok=false`（rejected.reason=unknown_material）→ 失败提示含原因、按钮仍【开始入库】、`lastOutcome.state=FAILED`、冷却后重试能成功；⑤补充 响应不是 JSON → 同样 FAILED；另加指纹确定性用例（维度/坐标/类型/内容任一变化都算变化）。
50. **`.\gradlew.bat build`** → `BUILD SUCCESSFUL in 11s`，产物 **`build\libs\stockup-1.0.3.jar`（131,158 B）**，jar 内 `fabric.mod.json` `"version": "1.0.3"`、`StockupClient.class` 含 `1.0.3` 不含 `1.0.2`、`ModSession.class` 含「正在入库…」「内容未变化」、`HudModel$Row.class` 含「已有 」「（超额 」「网页待确认」且**不含「网站已确认」**，测试类 0；旧 `stockup-1.0.2*.jar` 已删。`.\gradlew.bat test --rerun-tasks` → **tests=107 failures=0 errors=0 skipped=0**。
51. **反向验证（1.0.3）**：同时把 ① `ingest()` 的 `isIngestBusy` 守卫改成 `false &&`、② `line2()` 改回 clamp → 复跑：**3 条变红** —— `①连点11次`（第 2 次点击变成 `IGNORED_UNCHANGED` 而不是 `IGNORED_BUSY`）、`②在途期间点击`（变成 `STARTED`，即真的会多发请求）、`1.0.3-④`（`expected: <已有 100 / 60> but was: <已有 60 / 60>`）；③ 仍绿（指纹去重是另一道闸，本来就没动），正好证明两道防线各自独立生效。改回后 build+test 双双绿。

---

## 第六轮：配置菜单 + 任务大图 + 快捷键 → **1.1.0**

52. **快捷键（两个，注册进 vanilla「控制 → 备货清单」）**：`Ctrl+G` 开/关「备货任务大图」、`Ctrl+H` 隐藏/显示 HUD。
    * 26.2 的 `KeyMapping` 只能绑单键、没有"读当前键名"的公开方法，所以：**字母键走 KeyMapping，Ctrl 这半截由 `StockupKeys.controlDown()`（`InputConstants.isKeyDown(mc.getWindow(), LEFT/RIGHT_CONTROL)`）在运行时判定**；lang 里把按键名写成「打开备货任务大图（Ctrl+G）」，玩家在控制界面看到的就是组合键。
    * 类别：`KeyMapping.Category.register(Identifier.fromNamespaceAndPath("stockup","key.categories.stockup"))`，lang 映射成「备货清单」。
    * **修掉实测坑**：1.0.x 的 `key.stockup.toggle_hud` 默认值是 `key.keyboard.5`，撞快捷栏第 5 格。启动时用 `TOGGLE_HUD.matches(InputConstants.getKey("key.keyboard.5"))` 判断当前绑定是不是 5 → 是就 `setKey(key.keyboard.h)` 并打一条 warn 说明；玩家自己改过的值不动。默认值/显示名/迁移规则都在纯 Java 的 `StockupKeysInfo`（可单测）。
    * 只注册一次（`registered` 标志），按 HUD 键**不再刷聊天栏**（只有一条 actionbar 风格提示），大图走 Screen。
53. **备货任务大图（`client/TaskBoardScreen`，原生 Screen）**：标题区（标题 + 项目名占位 + 连接状态 + 配对状态 + 最后刷新时间 + 刷新/设置/关闭按钮）、筛选页签（全部/未完成/已完成，各自带条数）、排序切换（按缺少量 / 按名称）、列表每行（`ItemStack` 图标，取不到给 BARRIER 占位 + 中文名 + `已有 / 需` + 进度条 + 橙色「缺 N」/绿色「✓ 已完成」+ 行尾「超额 N」「网页待确认」小字）、滚轮滚动（`mouseScrolled` + `enableScissor` 裁剪 + `x-y / 总` 提示）、`Esc`/`Ctrl+G` 关闭、`R` 刷新、选中一行后底部「上报已备 +1 / +1 组(64) / 自定义数量 / 一键报满本页」→ `POST /api/v1/prepare`，成功/失败都有 toast；空态分三种（没连上 / 没任务 / 筛选为空）都有明确文案。
    * 渲染分层拍板：所有绘制放在 `extractBackground(GuiGraphicsExtractor,...)` 里（面板+行+标题），控件由 `super.extractRenderState` 之后画 → 控件永远在面板之上，不用跟渲染状态排序打架。
54. **设置界面（`client/SettingsScreen`）**：HUD 显示开关、透明度（5% 步进，0–100%）、缩放（0.1× 步进，0.5–2.0×）、每列行数（8/12/16）、背景板开关、排序方式，**改一下即时生效并写回 `config/stockup.json`**；底部只读信息：baseUrl（含来源）、token 是否已配置、UUID、配对状态、两个快捷键、Esc 返回。
    * HUD 渲染按设置走：`opacity` 乘到所有颜色 alpha（文字保底 25%，不至于全看不见）、`scale` 用 `pose().pushMatrix()/translate/scale` 缩放且**锚点固定在左上**，并按 `guiWidth/guiHeight` 自动收紧，保证放大也不跑出屏幕；`maxRows` 决定 3 列 × N 行；`showBackground=false` 时不画底板。
    * 配置结构：`{ baseUrl, token, playerName, hud:{ visible, opacity, scale, maxRows, showBackground, sort } }`；**旧配置没有 `hud` 字段 → 补默认值且不算损坏**，`hud` 里多字段/字符串数字/越界值都容错（`HudSettings.fromJson` + 构造器 clamp）。
55. **`/stockup menu`** 直接开大图（`StockupCommand.Action.MENU` + 命令注册 + 帮助文案）。
56. **新增用例 21 个（107 → 128）**：`HudSettingsTest` 7（①opacity/scale 越界 clamp、maxRows 吸附、步进到头停住、②JSON 往返+缺/多/错字段容错、alpha 换算、不可变切换、模板含 hud）、`TaskBoardModelTest` 5（③筛选三态计数、④三种排序、⑤超额显示值、空态文案、行文本完整）、`StockupKeysInfoTest` 3（⑦默认 Ctrl+G/Ctrl+H、⑧`key.keyboard.5`→`key.keyboard.h`、大图键迁移）、`PrepareBridgeTest` 3（⑥prepare 的 URL 与 3 字段 + 三种步进 + 参数校验）、`StockupConfigTest` +3（旧配置缺 hud 补默认、设置持久化往返、hud 部分/多余字段容错）。
57. **`.\gradlew.bat build`** → `BUILD SUCCESSFUL`，产物 **`build\libs\stockup-1.1.0.jar`（165,166 B）**，jar 内 `fabric.mod.json` `"version": "1.1.0"`、`StockupClient.class` 含 `1.1.0`、`assets/stockup/lang/{zh_cn,en_us}.json` 已打进 jar、测试类 0；旧 `stockup-1.0.3*.jar` 已删。`.\gradlew.bat test --rerun-tasks` → **tests=128 failures=0 errors=0 skipped=0**。
58. **实机自测（runClient 两次，都无 crash）**：
    * **第一次（冷启动，先删掉 `run\config`）**：`run\config\stockup.json` 自动创建且**带 hud 段**（`{"visible":true,"opacity":0.85,"scale":1,"maxRows":8,"showBackground":true,"sort":"missingDesc"}`）；日志 `[stockup] 快捷键已注册：key.stockup.open_board = Ctrl+G，key.stockup.toggle_hud = Ctrl+H（类别：key.categories.stockup）` + `[stockup] 读到的 HUD 设置：{...}`；`FATAL/Crash/stockup.*Exception` 命中 0。
    * **第二次（把配置改成 visible=false / 0.4 / 1.6 / 16 / 关背景 / 按名称 后重启）**：日志 `[stockup] 读到的 HUD 设置：{visible=false, opacity=0.4, scale=1.6, maxRows=16, showBackground=false, sort=name}` —— **重进游戏后设置还在**（③④ 里的"持久化 + 重启还在"由这次实测坐实）。
    * **没能做的人工项（如实记录）**：`Ctrl+G` 真按键开大图、设置界面里拖滑块/点按钮这些需要人手操作，我没有输入注入手段；这两处的**数据与文案逻辑**由 128 个纯 Java 用例覆盖（`TaskBoardModel` / `HudSettings` / `StockupKeysInfo`），Screen 的绘制与输入只在编译与启动层面验证过（游戏能起到主菜单、无异常）。取证后两台游戏进程都已停掉，无残留 java 进程。
59. **反向验证（1.1.0）**：同时把 ① `HudSettings.clamp`/`snapMaxRows` 改成直接 return、② `DEFAULT_HUD_KEY` 改回 `key.keyboard.5` → 复跑：**7 条变红** —— `①clamp`（`expected: <1.0> but was: <5.0>`）、`①maxRows`（`expected: <8> but was: <3>`）、步进（`expected: <1.0> but was: <1.05>`）、alpha（`expected: <255> but was: <765>`）、JSON clamp、`⑦默认键位`（`expected: <key.keyboard.h> but was: <key.keyboard.5>`）、`⑧旧值迁移`；改回后 build+test 双双绿。

---

## 第七轮：配对状态修正 + 键位换 F 区 + 模组菜单/改键 → **1.2.0**

60. **①【bug】没绑定却显示「已配对」（真机）**：用户配置文件里残留 `"playerName":"Ayanami005"`（服务端重置过库），HUD 却显示已配对。
    **根因定性**：1.1.0 及以前，配对状态的显示路径上混进了"本地缓存的 playerName / 上一次成功过"的乐观痕迹，而**唯一权威来源应当是最近一次 handshake 响应的 `bound` 字段**。
    **修法**：`ModSession` 引入 `PairStatus{UNKNOWN, OFFLINE, UNBOUND, BOUND}` 与 `pairStatusText()`：
    * `bound=true` → `BOUND`（文案「已配对：<服务端返回的名字>」）；
    * `bound=false` → `UNBOUND`（「未配对：网页领码后 /stockup bind <码>」）；
    * 请求失败 / 401 / 进队列 → `OFFLINE`（「未配对·未连接（上次握手：…）」）；
    * 没握手过 → `UNKNOWN`（「未配对·未连接（还没握手成功）」）；
    * 握手响应体坏掉（拿不到 bound）→ 按 `OFFLINE` 处理，**绝不猜**；
    * `bound()` 改成 `pairStatus == BOUND` 的派生值，HUD/设置/status 全部走它；`boundName` 降级为纯展示字段，**不再参与任何判断**。
    * `playerName` 仍然会在配对成功后写进配置，但只用来显示，不影响配对状态。
61. **②【bug】默认快捷键撞车（上一轮判断有误，已更正）**：实测玩家整合 184 条绑定里 `G` 被 `voice_chat_group / push_to_talk / quickActions / debug.showChunkBorders / punchy` 占、`H` 被 `durabilityviewer / hide_icons / debug.showAdvancedTooltips` 占。
    **新默认**：`Ctrl+F7` 备货大图 / `Ctrl+F9` 模组设置 / `Ctrl+F10` 隐藏显示 HUD（三个都注册进「控制 → 备货清单」，`KeyMapping.Category` 不变）。
    **迁移**：`StockupKeysInfo.KeyAction` 带旧默认清单（BOARD: `key.keyboard.g`；HUD: `key.keyboard.h` + 1.0.x 的 `key.keyboard.5`；SETTINGS 新增无旧值）。`StockupKeys.applyBindings` 的判定顺序：① 已经是目标键 → 不动；② 是旧默认 → 改成新默认 + warn；③ **玩家在 vanilla 控制里手动改过 → 原样保留**（用 `getDefaultKey()` 区分"没动过"和"改过"）；④ 没动过且配置要求不同（用户在设置界面改过键）→ 以配置为准。
62. **③【新需求】能从模组菜单和快捷键改设置**：
    * `fabric.mod.json` 加可选 `entrypoints.modmenu → com.example.stockup.client.ModMenuIntegration` + `suggests.modmenu`（**没有进 depends**，没装 ModMenu 时这个类不会被加载，`NoClassDefFoundError` 不会出现，其它功能照常——本次实机日志里就没有任何 `terraformers` 相关错误）；
    * 编译期用本机现成的 `F:\ddddddd\mods-26.2\modmenu-20.0.3.jar`，复制到项目 `libs/` 后 `compileOnly files('libs/modmenu-20.0.3.jar')`——离线可复现、**不会被打进 jar**（实测 jar 内 `terraformers` 类 0 个）；
    * `/stockup menu` 开大图、`Ctrl+F9` 直接开设置、大图里「设置」按钮、ModMenu 齿轮四个入口都指向同一套 `SettingsScreen`。
    * 设置界面新增**快捷键区块**（三行，每行右边一个按钮显示当前组合键，点一下进入「按下新的组合键…」捕获态；只按修饰键不算，`Esc` 取消）→ 确定后 `KeyCombo`（`ctrl+f7` / `alt+x` / `f8` 这种字符串）写进配置并立即 `setKey` 生效；**冲突检测**在捕获后枚举 `mc.options.keyMappings` 比"目标键"，命中就在 toast 里显示黄字「该键已被 xxx 占用（仅字母键可见，组合键前缀无法检测）」，但**允许保存**。
    * 配置结构追加 `"keys": {"openBoard":"ctrl+f7","openSettings":"ctrl+f9","toggleHud":"ctrl+f10"}`；缺段/缺行/非法值都回默认，**不算损坏文件**。
63. **新增用例 17 个（128 → 145）**：`PairStatusTest` 7（bound=true → 已配对；bound=false → 未配对 + 提示；连不上 → 未配对·未连接；有 playerName 但没握手 → 仍未配对；配对码 404 → 未配对；配对成功 → 已配对；握手响应坏掉 → 未配对）、`KeyBindingsTest` 6（默认 F7/F9/F10、组合键解析与非法值回退、迁移与"手动改过不迁移"、配置容错、冲突文案、ModMenu 入口静态存在）、`StockupKeysInfoTest` 5（重写：动作元数据、旧值清单、键名显示、token 映射、迁移边界）、`StockupConfigTest` +2（旧配置缺 `keys` 补默认、快捷键持久化往返）。
64. **`.\gradlew.bat build`** → `BUILD SUCCESSFUL`，产物 **`build\libs\stockup-1.2.0.jar`（181,824 B）**，jar 内 `fabric.mod.json` `"version":"1.2.0"` + `modmenu` 入口 + `suggests`、`lang` 含 `open_settings`、`ModMenuIntegration.class` 在、`terraformers` 类 0、测试类 0；旧 1.1.0 产物已删。`.\gradlew.bat test --rerun-tasks` → **tests=145 failures=0 errors=0 skipped=0**。
65. **实机自测（runClient 三次，均无 crash）**：
    * 第一次（冷启动，先删 `run\config`）：配置自动创建且**带 `keys` 段** `{"openBoard":"ctrl+f7","openSettings":"ctrl+f9","toggleHud":"ctrl+f10"}`；日志 `[stockup] 快捷键已注册：备货大图 = Ctrl+F7，模组设置 = Ctrl+F9，隐藏/显示 HUD = Ctrl+F10（类别：key.categories.stockup）`；无 `NoClassDefFound`（ModMenu 没装也没事）。
    * 第二次（把配置改成 `alt+b` / `f8` / `ctrl+shift+h` 重启）：读回正确；此时发现"只改配置的组合键在**进世界前**不会应用"，于是把 `applyBindings` 提前到 `onInitializeClient`（顺手把初始化日志改成显示实际组合键）。
    * 第三次：日志出现 `备货大图 按配置设成 Alt+B` / `模组设置 按配置设成 F8` / `隐藏/显示 HUD 按配置设成 Ctrl+Shift+H`，**自定义键在启动时就生效**；三轮都无异常，取证后进程已停。
    * 仍然需要人手的部分（如实记录）：真按 `Ctrl+F7/F9/F10` 触发界面、在设置界面里点按钮捕获新键——没有输入注入手段，这些交互的数据/logic 由 145 个纯 Java 用例覆盖，Screen 只在编译+启动层面验证。
66. **反向验证（1.2.0）**：同时把 ① `doHandshake` 里的 `pairStatus = resp.bound() ? BOUND : UNBOUND` 改成无条件 `BOUND`（还原"乐观配对"）、② 默认组合键改回 `G`/`H` 并把旧值清单清空 → 复跑：**10 条变红**（`PairStatusTest`：bound=false 仍显示已配对、旧 playerName 也算已配对；`KeyBindingsTest`：④默认值、⑧迁移、配置容错；`StockupKeysInfoTest`：元数据/旧值清单/迁移边界/键名映射）；改回后 build+test 双双绿。

---

## 第八轮：HUD 视觉重做 + 分页设置 + 新图标 → **1.3.0**

67. **⓪ 图标**：用户已把 `assets/stockup/icon.png` 换成 256×256 / **7,772 字节**的新封面（另有 `icon-128.png`、`icon-64.png`），我没有动这些文件。**实测打进 jar 后仍是 7,772 字节、256×256**（要求 ≥7,000），`fabric.mod.json` 的 `"icon"` 保持 `assets/stockup/icon.png`。
68. **① HUD 视觉重做**：面板改成**卡片式**——圆角 5px（用两个交叉矩形近似，`#0E1116`，alpha = 设置透明度 × 0.72）+ 1px 白色 12% 描边；标题栏 = 迷你清单图标（16×16 手绘：深底 + 三条横线 + 绿勾）+「我的备货任务」+ 状态徽标（已配对绿点 / 未配对灰点）+ 右侧 `N/M 完成`；标题栏下 3px 总体进度条，蓝 `#3B82F6`→绿 `#22C55E` 按 16 段线性插值（GuiGraphics 只有纯色 fill）；行 = 18×18 图标（紧凑 16）+ 名称（白色带阴影）+ 第二行 `已有 x / y`（灰 `#9AA6B4`）+ 右侧**琥珀胶囊** `缺 z`（底 `#F59E0B` 22%、字 `#FBBF24`，用两个交叉矩形做胶囊形状）或绿色 ✓ + 完成行淡绿底 + 左侧 3px 绿条 + 超额 `+N`（`#4ADE80`）+ 行间 1px 分隔线；超出显示时底部「还有 N 项…」；空态居中两行，第二行的快捷键取**配置里的实际值**。
    **几何/文案全部在 core 的新类 `HudLayout`**（列宽自适应并夹在 120–156、列数 ≤3、每列行数 ≤maxRows、面板宽高、进度千分比与填充宽度、像素级文本截断、空态文案、溢出文案、超额后缀），MC 侧只按数值画。
69. **新增设置项 `hud.compact`**：`HudSettings` 加第 7 个字段 `compact`（默认 false），行高 18→14、图标 18→16；JSON 读宽容（缺字段/类型不对 → false）；写回 `config/stockup.json` 并实测能读回。
70. **② 分页设置界面**：`core/SettingsTab`（外观 / 快捷键 / 连接与配对 / 关于，默认「外观」，`next()/previous()/byLabel()`），`SettingsScreen` 顶部四个标签按钮 + `Tab` 键循环切换：
    * **外观**：HUD 开关、透明度（5%）、缩放（0.1×）、每列行数、**紧凑模式**、背景板、排序 —— 全部即时生效 + 写回；
    * **快捷键**：三行 + 捕获态 + 冲突提示（保持 1.2.0 行为）；
    * **连接与配对**（只读）：baseUrl（含来源）、**令牌掩码**（`SecretMask`：露前 6 位 + 等号，长度 ≤6 全盖住，最多 12 个等号，`describe()` 还给出位数与来源）、UUID、配对状态（`pairStatusText()`），按钮「立即重连」（`ModSession.reconnectAsync()` → `Reconnect.resultText()` 四种文案）与「打开任务大图」，并说明 `/stockup bind|url|token` 的用法（界面里**不提供改 token**，避免误操作）；
    * **关于**：版本、模组 id、MC 版本、GitHub 链接（点击 `Util.getPlatform().openUri(...)`）、快捷键速查、「网页端与模组通过 HTTP 契约连接」一句说明。
71. **新增用例 14 个（145 → 159）**：`HudLayoutTest` 8（列数/每列行数五种规模、列宽 clamp、24 条面板宽高精确值 362×190、30 条溢出 6 且高度 202、紧凑 158 且行高 14/图标 16、进度千分比与填充宽度、截断（假宽度函数）、空态与超额文案）、`SettingsSupportTest` 6（compact 默认/切换/JSON 往返与容错、compact 写回文件后读回、四个标签与默认页/循环/按名取、token 掩码与短令牌全盖住、立即重连请求字段与四种结果文案、ok=false 时不算配对成功）。
72. **`.\gradlew.bat build`** → `BUILD SUCCESSFUL`，产物 **`build\libs\stockup-1.3.0.jar`（209,164 B）**，jar 内 `fabric.mod.json` `"version":"1.3.0"`、**`assets/stockup/icon.png` = 7,772 字节 / 256×256**（≥7,000 ✓）、`icon-128/64.png` 都在、测试类 0；旧 1.2.0 产物已删。`.\gradlew.bat test --rerun-tasks` → **tests=159 failures=0 errors=0 skipped=0**。
73. **实机自测（runClient 一次）**：无 crash；日志 `读到的 HUD 设置：{…, compact=true}`（证明新字段能读）、`快捷键已注册：备货大图 = Ctrl+F7，模组设置 = Ctrl+F9，隐藏/显示 HUD = Ctrl+F10`、三个自定义键 `Alt+B / F8 / Ctrl+Shift+H` 都按配置生效；`FATAL/Crash/stockup.*Exception/NoSuchMethod/NoClassDefFound` 命中 0。
    **如实说明没能验证的部分**：HUD 只在**世界里**渲染，而这里没有可进的服务器/存档，所以"有任务/无任务两种 HUD 绘制、四个标签页点击切换、改 compact 后行高变化"这三项需要人手在游戏里看；它们的几何/文案/状态逻辑已由 159 个纯 Java 用例覆盖（含面板宽高精确值、行高 14/18、标签切换），Screen 与 HUD 的绘制本身只验证到"能编译、能启动、无异常"。
74. **反向验证（1.3.0）**：同时把 ① `HudLayout.columnWidth` 的 clamp 去掉（直接 return 200）、② `rowHeight` 改回恒为 18 → 复跑：**4 条变红** —— `②列宽 clamp`（`expected: <120> but was: <200>`）、`③面板尺寸`（宽度算错）、`⑤紧凑模式`（`expected: <14> but was: <18>`）、`⑨hud.compact`（`紧凑行高 14 ==> expected: <14> but was: <18>`）；改回后 build+test 双双绿。

---

## 第九轮：可拖拽调整 HUD 位置 → **1.3.1**

75. **① `HudSettings` 增加位置**：记录追加 `offsetX` / `offsetY`（默认 4 / 4，构造器保证非负）；新增 `withOffset(x,y)`、`resetOffset()`、`clampToScreen(guiW, guiH, panelW, panelH)`（**按缩放后的实际尺寸**夹：`0 ≤ x ≤ guiW-panelW`）、静态 `maxOffsetX/maxOffsetY`；JSON 写/读 `offsetX`/`offsetY`，**旧配置缺字段补默认、不算损坏**；读取时也做 clamp（`HudLayout.position` 每次绘制都按当前 GUI 宽高重新夹，所以"屏幕尺寸/缩放变了"不会把面板留在屏幕外）。
76. **② `HudLayout` 支持位置**：新增 `scaledWidth/scaledHeight`、`position(settings, metrics, guiW, guiH)`、`dragTo(startX, startY, mouseDx, mouseDy, metrics, scale, guiW, guiH)`（拖动换算：起点 + 鼠标位移，再按**放大后的面板尺寸**夹）、`drawArea(...)`、`hitTest(...)`、`handles(...)`（四角把手）、`HANDLE=3`。HUD 绘制从固定的 (4,4) 改成读 offset（`StockupHud.renderWith(g, session, settings, allowPlaceholder)`，同时支持"强制可见 + 占位行"，给位置界面复用同一个面板）。
77. **③④ 设置界面 + 新界面**：「外观」页新增一行 `HUD 位置 (x, y)` + 按钮「调整位置…」→ 打开新的 `HudPositionScreen`：压暗背景 + **实时绘制真实 HUD**（按当前透明度/缩放/紧凑/排序，没数据就画 3 行占位）+ 1px 高亮描边 + 四角小方块把手；左键在面板内按下拖动实时移动（`mouseDragged` 用位移增量，自动夹屏；拖动期间 `mouseClicked` 直接返回 true，不触发外部点击）；底部「确认 / 重置默认 / 取消」，Esc = 取消并还原打开前坐标；顶部一行提示 + 实时坐标与可用范围。
    **状态与换算都在 core**：`HudPositionDraft`（原坐标、当前坐标、`moveBy/moveTo/resetToDefault/cancel/commit/isDirty`，构造时就把越界坐标夹回来）。
78. **⑤ 与 scale 联动**：`dragTo` 与 `position` 都用 `scaledWidth/Height` 算可移动范围 —— 实测用例：1000 宽的屏幕下 1.0× 最大 x=638，2.0× 只剩 276，同一段拖动位移在 2.0× 时会被夹到 276。
79. **新增用例 11 个（159 → 170，`HudPositionTest`）**：① 默认 (4,4)（大窗口原样、小窗口 x 夹 0）② offset 持久化往返（写回文件后读回 120/77，JSON 里是数字）③ 越界 clamp（负数、超屏、大屏右/下边界）④ 屏幕变小后重新夹住 ⑤ 缩放 2.0 时范围与拖动换算 ⑥ 重置回 (4,4) ⑦ `HudLayout` 用 offset 定位（drawArea/hitTest/handles 四角）⑧ 旧配置缺 offset 补默认（含负值存量被夹到 0）⑨ 紧凑模式下可拖区域 158 高、可用范围更大 ⑩ 取消还原/确认才写设置/拖动夹屏 + 草稿创建时就夹。
80. **`.\gradlew.bat build`** → `BUILD SUCCESSFUL`，产物 **`build\libs\stockup-1.3.1.jar`（217,970 B）**，jar 内 `"version":"1.3.1"`、**`icon.png` 仍为 7,772 字节（一张 PNG 都没动）**；旧 1.3.0 产物已删。`.\gradlew.bat test --rerun-tasks` → **tests=170 failures=0 errors=0 skipped=0**。
81. **实机自测（runClient 一次）**：无 crash；日志 `读到的 HUD 设置：{…, compact=true, offsetX=120, offsetY=90}`（位置字段能读能存）；`FATAL/Crash/stockup.*Exception/NoSuchMethod/NoClassDefFound/IllegalArgument` 命中 0。
    **如实说明**：拖动交互、位置界面观感需要人手在游戏里看（我没有输入注入手段）；夹取/换算/取消/重置这些逻辑由 170 个用例覆盖，`HudPositionScreen` 只验证到能编译、能启动、无异常。
82. **反向验证（1.3.1）**：同时把 ① `clampToScreen` 改成直接 `return this`（不夹）、② `resetToDefault` 改成 `moveTo(0,0)` → 复跑：**5 条变红**（`①默认位置`、`③越界 clamp`、`④屏幕变小`、`⑥重置回默认`、`⑩草稿创建时夹住`）；改回后 build+test 双双绿。






