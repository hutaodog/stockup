# 任务：复刻「方块清单」备货协作台（网页端）

## 0 全局（与《Minecraft 客户端模组》任务书共用，一字不改）
整体：复刻视频《三个AI做的模组，让骗赞服施工效率大飙升》前 1′37″ 的备货系统，两端同时做：
· 本份 = 网页端「方块清单」：解析投影 → 派单认领 → 进度看板 + 成员权限
· 另一份 = 客户端模组（HUD + 任意容器一键入库 + 心跳上报），按你的第 4 节契约调用你
接缝：第 4 节 HTTP 契约**已冻结**，路径与字段名一个字不许改。要改就写 PROGRESS.md 的「契约变更请求」后停手。
工作目录 `F:\xiangmu\mod`（除 analysis\ 外为空）。证据（只读）：`analysis\frames\`（98 张抽帧）、`analysis\crops\`（界面放大图）、`analysis\解析报告-骗赞服模组前97秒.md`。

## 1 开工前（任务 0）
1. `node -v` 应 v22.21.0；**用 npm**（`npm -v` 10.9.4），别用 pnpm——本机 pnpm 11 被 `ERR_PNPM_IGNORED_BUILDS` 卡死、`pnpm test` 必失败（实测）；npm 装 51 包 7 秒、vitest 全绿。
2. 先设 `$env:npm_config_cache="F:\npm-cache"`、`$env:TEMP="F:\tmp"`、`$env:TMP="F:\tmp"`——C 盘只剩 0.16GB。
3. 写 PROGRESS.md 前 10 行（怎么理解、什么顺序、最大风险）后才动工。
4. 先写解析探针跑通第 3 节的 6 个真实投影，实测数字记进 PROGRESS.md，再写业务代码。

## 2 要做出的东西（深色控制台风格，字段与交互照 analysis\crops\ 截图）
· **项目页**：投影列表（文件名、材料总数、N 种材料、上传者、时间、进入项目），当前项目高亮。
· **材料页**：顶部统计条（备货量/原始需求/N 种材料/6 个分类/总进度/已派发/备货倍率 ×1.25）；左栏分类（全部/木材/建筑方块/玻璃与染色/自然材料/红石与功能/其他，带计数、可多选）；材料卡片（图标、中文名、分类、×1.25 备货量、盒/组/个、派发人、进度条）。
· **认领抽屉**：每行「材料名 + 可认领 N + 数字输入框」+【认领所选】；下方「我的任务」（派发人、完成度、已备 x/y）。
· **进度页**：实时看板 4 张卡（整体完成/已派发/已入库/材料种类）+ 6 大类分类进度 + 材料明细表 + 右栏「自动化执行」「备货成员」。
· **成员页/设置页**：成员列表（UUID 绑定、角色：管理员/备货员）、项目设置（倍率、是否允许超领）。
规则：备货量 = ceil(需求 × 倍率)，默认 1.25；1 盒 = 27 组 = 1728 个（只影响显示）；认领必须防超领。

## 3 完成条件（判卷命令，我会复跑）
1. `npm test` 全绿、skipped 0、用例 ≥ 25（基线 0，只许增）。
2. 解析自校验：下列真实投影须「非空气方块数 === Metadata.TotalBlocks」且越界索引 = 0；断言直接读真文件，不许拿自制小 fixture 顶替：
 · `F:\电影\新年建筑群\新年建筑群.litematic` 143 种 / 159319 块，≤3 秒
 · `F:\桌面文件2\schematics\320刷铁鸡.litematic` 21 种 / 32156
 · `F:\桌面文件2\schematics\130w交易所地狱端.litematic` 42 种 / 2573
 · `F:\ddddddd\单输出12gt.litematic` 54 种 / 3212
 · `F:\ddddddd\烟花机\烟花机_水下版(带外饰).litematic` 34 种 / 3582
 · `F:\桌面文件2\schematics\仓库.litematic` 52 种 / 5770
3. 导入：`curl.exe -F "file=@F:\ddddddd\单输出12gt.litematic" http://127.0.0.1:8787/api/v1/projects` 后 `GET /api/v1/projects` 里该项目 materialCount=3212。
4. 防超领：对同一材料真发 20 个并发 HTTP 认领（合计超上限），成功量之和 === 可认领量、0 条超额；必须真起服务打 HTTP，不许直接调函数。
5. 入库增量：同容器先报 64 再报 128（含原 64）→ totalDelivered 只能 = 128；同 clientSeq 重投结果不变；token 错返 401。
6. `npm run dev` 后 `GET /api/health` 200；`npm run build` 通过且 dist\ 有产物。

## 4 冻结契约（模组端照此调用，由你实现）
鉴权头 `X-Bridge-Token`，token 存 `web\data\bridge-token.txt`（首启自动生成），模组读同一文件；token 错 → 401。端口 8787，只监听 127.0.0.1。
· `POST /api/v1/handshake` {playerUuid, playerName, mcVersion, modVersion} → {ok, bound, playerName}
· `GET  /api/v1/tasks?playerUuid=` → {generatedAt, tasks:[{materialId, nameZh, need, prepared, delivered, confirmed, box, stack, item, done}]}
· `POST /api/v1/ingest` {playerUuid, dimension, containerPos:[x,y,z], containerType, clientSeq, items:[{materialId, count}]} → {ok, accepted:[{materialId, accepted, totalDelivered}], rejected:[{materialId, reason}]}
 语义：模组每次上报容器**当前完整内容**；你按 `(playerUuid, dimension, containerPos, materialId)` 记历史最大已计数，只把增量计入 delivered；同 clientSeq 重投返回同结果不重复计数；大箱子以坐标较小的一半为 containerPos。
· `POST /api/v1/prepare` {playerUuid, materialId, prepared} → {ok, prepared}
· `GET  /api/health` → {ok, version}

## 5 我替领导拍的板（有异议仍照做，写 PROGRESS.md）
· 技术栈 TypeScript + Node + SQLite + React/Vite（领导已选）；SQLite 用 `better-sqlite3`（实测 2 秒装好、预编译二进制，无需编译工具链）；界面功能等价 + 视频同款深色风格，不追像素级。
· 防超领用一条原子 SQL：`UPDATE claim SET taken=taken+? WHERE material=? AND taken+?<=cap`（实测 20 请求 → 10 成功 10 拒、余量 0）；不许先查再写。
· 中文名走内置 ID→中文映射，缺的显示英文 ID（视频里是中文名，映射不全不算错）。
· 材料只统计非空气方块；水等流体照算（实测 water=7838）。
· 只写 `F:\xiangmu\mod\web\`。

## 6 禁区与止损
· 只许写 `F:\xiangmu\mod\web\**`；不许碰 `mod\**`（对方地界）、`analysis\**`、第 4 节契约。
· 不许删测试、`.skip`、放松断言、mock 被测对象、`|| true`。实现真有问题：写 characterization test 锁现状并标 KNOWN DEFECT。
· 反向验证：故意把 bits 解码或盒/组/个换算改错一处，解析测试必须变红（证明自校验不是摆设），验完改回。
· 同一验收连败 3 次停下换路子，现象写进 BLOCKED.md；比基线差就回滚如实报告。
· 实测坑：C 盘 0.16GB（cache/TEMP 必须指 F:）；pnpm 11 不可用；node 在 `F:\New Folder\node.exe`（路径带空格）；`~/.gitconfig` 里 github 走失效代理 127.0.0.1:65532，git 拉不动，要拉就 HTTPS 下 zip。

## 7 断点续跑
· 每完成一步往 PROGRESS.md 追一行（做了什么、命令、结果数字）。
· 接手会话先读 PROGRESS.md，别重做。
· 卡住写 BLOCKED.md（现象、试过什么、需要什么）后停。
