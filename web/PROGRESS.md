# PROGRESS — 网页端「方块清单」备货协作台

## 开工前 10 行（怎么理解 / 什么顺序 / 最大风险）
1. 理解：这不是"画个网页"，是要把视频里的备货闭环做通 —— 解析 `.litematic` 投影得到材料清单 → 网页派单/认领（防超领）→ 模组 HUD 读任务 → 容器入库把增量回传 → 双端一致才算完成。
2. 理解：**第 4 节 HTTP 契约已冻结**，路径/字段名/语义一个字不改；模组端是另一个 agent，它只会照契约调我。
3. 顺序：① 建 `web/` + 本文件 → ② package.json + `npm i`（先起，装包是长杆）→ ③ **解析探针**先跑通第 3 节 6 个真实投影、把实测数字记下来 → ④ SQLite 层（原子 SQL 防超领）→ ⑤ HTTP 服务（契约 5 个端点 + 网页自用端点）→ ⑥ 测试（真起服务打 HTTP，≥25 例）→ ⑦ React 深色控制台（材料/进度/项目/成员/设置 + 认领抽屉）→ ⑧ `npm test` / `npm run build` / `npm run dev` + 6 条判据自测 → ⑨ API.md。
4. 最大风险 1：litematic 的 `bits = max(2, ceil(log2(palette)))` 紧凑**跨 long** 打包，long 必须走 BigInt（手写 Number 转换会错 0.1%~2% 的方块）。自校验哨兵 = 非空气方块数 === `Metadata.TotalBlocks`，不通过就说明解码错了。
5. 最大风险 2：C 盘只剩 0.16GB —— 每条命令前必须设 `npm_config_cache=F:\npm-cache`、`TEMP=TMP=F:\tmp`；pnpm 11 在本机被 `ERR_PNPM_IGNORED_BUILDS` 卡死，只用 npm。
6. 最大风险 3：防超领必须是**一条原子 SQL**（`taken = taken + MIN(req, cap-taken) ... WHERE taken < cap`），绝不"先查再写"；20 并发 HTTP 打同一材料，成功量之和必须正好 === 可认领量。
7. 最大风险 4：入库必须是"容器当前完整内容"的**增量**语义（记 `(playerUuid, dimension, containerPos, materialId)` 历史最大已计数），先报 64 再报 128 只能 = 128；`clientSeq` 重投幂等。
8. 最大风险 5：node 在 `F:\New Folder\node.exe`（路径带空格），脚本里绝不硬编码，一律用 `process.execPath` / `& "$env:NODE_BIN"`。
9. 地界：只写 `F:\xiangmu\mod\web\**`；`mod\**`、`analysis\**`、`_spike\**`、`任务书\**` 只读。
10. 判定标准就一句：`npm test` 全绿 skipped 0（≥25 例）+ `npm run build` 出产物 + `npm run dev` 后 `/api/health` 200 + 第 3 节 6 条判据实测通过。

---

## 拍板记录（任务书没写到的细节，按第 5 节口径自定）
- P1 材料 ID = 方块命名空间 ID（`minecraft:stone`）；**按方块名聚合材料**，忽略 `Properties`（朝向/半砖等状态不另算一种材料），否则"113 种材料"会变成几千种。
- P2 `Metadata.TotalBlocks` = 非空气方块总数；空气 = `minecraft:air` / `cave_air` / `void_air`；水等流体照算（实测 water 计入）。
- P3 备货量（cap）= `ceil(需求 × 倍率)`，倍率默认 1.25；**可认领量 = 备货量 − 已认领**。
- P4 "是否允许超领" 默认 **false**（严格防超领，cap = 备货量）；置 true 时上限放宽到 `备货量 × 2`（给损耗兜底）。判据 4 跑在默认值上。
- P5 认领量**自动截取剩余可认领量**（请求 111、只剩 103 → 接受 103）：这样"总请求 ≥ 上限"时水池必定被正好抽干，`成功量之和 === 可认领量` 恒成立，且永不超额。
- P6 `/api/v1/tasks` 的 `need` = 该玩家对该材料的认领量；`prepared` = 模组端 `POST /prepare` 上报的已备数；`delivered` = 入库增量累计；`confirmed` = `min(prepared, delivered, need)`（双端一致才确认）；`done` = `confirmed >= need`；`box/stack/item` = `need` 的盒/组/个换算。
- P7 `POST /api/v1/handshake` 首次调用自动把 UUID 绑定为成员（角色默认"备货员"），返回 `bound` = 该 UUID 是否已绑定成员（绑定后为 true）。
- P8 1 盒 = 27 组、1 组 = 64 个 → 1 盒 = 1728 个；只影响显示，不影响存储。
- P9 中文名走内置 ID→中文映射（覆盖常用方块），映射缺的显示英文 ID（任务书明说映射不全不算错）。
- P10 6 个分类：木材 / 建筑方块 / 玻璃与染色 / 自然材料 / 红石与功能 / 其他。
- P11 前端方块图标：不联网，用"名称哈希 → 稳定色块 + 中文首字"的 CSS 图标代替真实材质贴图（任务书说不追像素级）。
- P12 端口 8787、只监听 127.0.0.1；token 存 `web\data\bridge-token.txt`，首启自动生成。

### 公网多人架构升级（追加需求）
- P13 会话：SQLite 表 `session`，Cookie 名 `sid`，`HttpOnly; SameSite=Lax; Path=/`；`X-Forwarded-Proto: https` 或直连 TLS 时加 `Secure`。**匿名访客也建会话**（配对码要挂在"领码的那个浏览器"上），登录只是把会话补上 `uuid/name/role`。登录会话 30 天（`SESSION_TTL_MINUTES`），匿名 60 分钟（`ANON_SESSION_TTL_MINUTES`）。
- P14 `GET /api/console/session` 的 `staff` = **是否管理员**（能改设置 / 管成员 / 删项目）；`role` 只有 `admin`/`hauler`。
- P15 角色：`ADMIN_UUIDS`（逗号分隔）名单内 = 管理员；**全站第一个成功登录的人**自动成为管理员；其余 = 备货员。管理员专属端点对备货员返回 `403 {ok:false,error:"forbidden"}`，未登录返回 `401 unauthorized`。
- P16 **兼容例外（必须留，否则和任务书第 3 节判据 3/4 打架）**：`/api/v1/projects`(GET/POST) 与 `/api/v1/claims`(GET/POST) 这 4 个**冻结命名空间**端点在**本机直连**（回环地址 + 无 `X-Forwarded-For`/`X-Real-IP`/`Forwarded`）时免登录，经反代（nginx 必带 XFF）则要求登录 —— 验收方那条 `curl.exe -F "file=@..."` 裸请求仍 200，真正的公网访客一律 401。**其余所有 `/api/console/*` 一律严格要登录**。
- P17 删除 `POST /api/console/session/bind`（"点在线玩家即绑定身份"）：公网多用户下那是冒充入口。`GET /api/console/online` 保留但**仅供展示**。
- P18 微软登录用 OAuth2 **device code**（不需要回调地址/证书）。base URL 可用 `MS_LOGIN_BASE`/`MS_XBL_BASE`/`MS_XSTS_BASE`/`MS_PROFILE_BASE` 覆盖，默认官方端点 —— **只为让端到端测试在本地起一个假微软跑完整链路**，生产不要设。没配 `MS_CLIENT_ID` → `501 ms_not_configured` + 中文配置步骤文案。
- P19 `HOST`/`PORT` 环境变量，默认 `127.0.0.1:8787`；`HOST=0.0.0.0` 打印醒目警告。反代样例 `deploy\nginx.conf.example`。

### 完成口径统一（用户实机测试反馈）
- P20 **完成口径 = 已入库**：`tasks.done` 改成 `delivered >= amount`；材料行 / 分类 / 卡片 / 抽屉的进度一律 `已入库 / 可认领上限(cap)`（`percent`），新增 `confirmedPercent` 作信息字段，**`confirmed` 不再参与任何完成判定**。原因：游戏内 HUD 用 `delivered >= need`，网页却用 `confirmed/prepared`，玩家没报"已备"时两边结论相反（HUD 打勾、网页 0%）。
- P21 **`confirmed = MIN(delivered, amount)`**（已入库即确认）。原式 `MIN(prepared, delivered, amount)` 依赖模组上报 `prepared`，但模组**从不上报**（只发 handshake/ingest/tasks）→ `confirmed` 恒 0 → HUD 每条完成任务都挂"网页待确认"的噪音。`prepared`（已备）退化为纯信息字段，仍可上报/展示。
- P22 **`claim.delivered` 按认领量封顶**：`delivered = MIN(delivered + 增量, amount)`；容器里多出来的部分**不丢**，仍如实记在 `container_count.max_count` 台账，只是不计入认领完成量。于是 `delivered <= amount` 恒成立、两端数字一致。
- P23 **存量脏数据启动即归一**：`startServer` 跑 `UPDATE claim SET delivered = MIN(delivered, amount), …`（导出 `normalizeClaimDelivered`）。
- P24 **（覆盖 P22、修正 P23）已入库如实显示、不截断**：用户原话"投影只要 60 个，我入库了 100 个，但网站和 HUD 还是显示入库了 60 个，就是按它上限来的。如果我要入库 100 个，投影里也做显示。" → `claim.delivered = delivered + 增量`（**允许 > amount**）；**进度百分比封顶 100%**（`percent = min(100, delivered/cap*100)`）但**数字如实**；视图新增 `over` / `surplus`（前端显示「超额 +N」）。`confirmed = MIN(delivered, amount)` 不变、`done = delivered >= amount` 不变。
- P25 **启动只重算 confirmed，绝不动 delivered**：`normalizeClaimDelivered` 删除，换 `normalizeConfirmed`（`UPDATE claim SET confirmed = MIN(delivered, amount)` + 聚合刷新）。上一版的 `delivered = MIN(delivered, amount)` 属于主动篡改真实数据，已去掉。

## 执行日志（每完成一步追一行）
- [E1] 环境实测：`node -v` = v22.21.0（`F:\New Folder\node.exe`）、`npm -v` = 10.9.4、registry 已是 `https://registry.npmmirror.com/`。C 盘 0.16GB 的对策已落到每条命令：`npm_config_cache=F:\npm-cache`、`TEMP=TMP=F:\tmp`。
- [E2] 已建 `F:\xiangmu\mod\web\` 并先写本文件前 10 行（怎么理解 / 什么顺序 / 最大风险），再动代码。
- [E3] **坑（与任务书不同，实测）**：`npm install` 装 better-sqlite3 时，prebuild-install 去 GitHub releases 拉预编译包失败（本机 GitHub 走失效代理），回落 node-gyp → `Could not find any Visual Studio installation to use` → 整个 install 回滚。**解法**：`npm install --ignore-scripts`（159 包 11 秒）后，从 npmmirror 二进制镜像手动取预编译包：
  `https://registry.npmmirror.com/-/binary/better-sqlite3/v11.10.0/better-sqlite3-v11.10.0-node-v127-win32-x64.tar.gz`（937,089 字节，node-v127 = Node 22 ABI）→ 解压后把 `build/Release/better_sqlite3.node` 放到 `node_modules/better-sqlite3/build/Release/`。实测 `require('better-sqlite3')` OK，`sqlite_version()` = 3.49.2。若 node_modules 被清掉，重跑这两条即可（不再需要 VS 工具链）。
- [E4] **解析探针 `npm run probe` 一次通过**，6 个真实投影全部「非空气方块数 === Metadata.TotalBlocks」且越界索引 = 0：
  · 新年建筑群.litematic 143 种 / 159,319 块 / meta=159,319 / outOfRange=0 / regions=1 / volume=2,915,367 / bits=10 / **361ms**（≤3 秒达标）/ size 181×91×177
  · 320刷铁鸡.litematic 21 种 / 32,156 / 101ms · 130w交易所地狱端.litematic 42 种 / 2,573 / 39ms · 单输出12gt.litematic 54 种 / 3,212 / 4ms · 烟花机_水下版(带外饰).litematic 34 种 / 3,582 / 5ms · 仓库.litematic 52 种 / 5,770 / 7ms
  · 新年建筑群 TOP5：stone_bricks=24,031 / andesite=20,469 / grass_block=18,328 / dark_prismarine_slab=7,940 / **water=7,838**（与解析报告 4.x 的 water=7838 完全吻合 → 流体计入的口径正确）
- [E5] 数据层 `src/server/db.ts`：better-sqlite3 + 7 张表（project / material / claim / container_count / ingest_log / member / meta）。防超领就是那一条原子 SQL（含 `RETURNING`）：
  `UPDATE material SET last_delta = MIN(@req, cap-taken), taken = taken + MIN(@req, cap-taken) WHERE project_id=? AND material_id=? AND taken < cap RETURNING taken, last_delta` —— SQLite 的 SET 右值按更新前行取值，所以 `last_delta` 就是本次真正接受的量，全程没有"先查再写"。
- [E6] 业务层 `src/server/bridge.ts`：handshake / tasks / ingest / prepare 四个冻结端点的语义。`confirmed = min(prepared, delivered, need)`，`done = confirmed >= need`（双端一致才打勾）；入库按 `(playerUuid, dimension, containerPos, materialId)` 记历史最大已计数走增量；`clientSeq` 命中 `ingest_log` 就原样返回首次响应。
- [E7] `src/server/index.ts`：Node 原生 http，端口 8787 只监听 127.0.0.1；`X-Bridge-Token` 只挂在 handshake/tasks/ingest/prepare 四个端点（`/api/health`、`/api/v1/projects`、`/api/v1/claims` 与 `/api/console/*` 不带 token —— 验收方的 `curl -F "file=@..."` 与并发认领都是裸请求，这是实测对齐后的口径，见 API.md §0）。`npm run dev` 用 Vite 中间件同端口托管前端，`DSH_WEB_NO_VITE=1` 时回退 `dist/`。
- [E8] 前端 `src/web/`：深色控制台（照 crops 截图），左栏「方块清单 / 材料 / 进度 / 项目 / 成员 / 设置」+ 底部 `zxdnb · 势力 UUID 已绑定`；顶部项目栏（项目名 / 文件：xxx.litematic / Syncmatica 自动项目 / 在线使用 N / ● 已连接 实时同步 / 刷新，材料页多两个按钮 任务认领 + 导出认领表）；5 个页面 + 认领抽屉（可认领 N + 数字输入 + 认领所选 + 我的任务 已备/同步/刷新）。**每 2 秒**轮询 `/api/console/state` + `/progress`（对应视频里"每 2 秒自动检查更新"）。方块图标 = 名称哈希稳定色块 + 中文首字（P11）。
- [E9] 测试 65 例 4 文件，`npm test` 65 passed / **skipped 0** / 0 failed；`npm run build` 出 `dist/index.html + assets/index-*.js 176KB + *.css + ClaimDrawer chunk`。api 用例**真起子进程服务**（`spawn(node, tsx cli, src/server/index.ts)`，PORT=0 + 独立临时 DATA_DIR）并用 `fetch` 打真 HTTP，再直接开 SQLite 对账 —— 没有直接调函数、没有 mock 被测对象。
- [E10] **反向验证（任务书 §6）**：把 `bitsForPalette` 故意 `+1`（解码错一位）→ `tests/parse.test.ts` 立刻 **9 条红**（143→142 种、越界索引 48202、water 3052≠7838、32156→22672 …），改回后 65 例全绿。证明自校验哨兵不是摆设。
- [E11] 实跑判据（`node scripts/verify-live.mjs` 打真实运行中的 8787）：**PASS 11 / FAIL 0** —— health 200；上传 materialCount=3212/kinds=54/selfCheck.ok/35ms；`GET /api/v1/projects` 里 materialCount=3212；20 并发 HTTP 认领 white_stained_glass **sum=1207 === cap=1207，成功 10 拒 10，每发 121**，全库 `taken > cap` 行数 0，`claim.amount` 合计 1207 === `material.taken`；入库 64→128（第二次 accepted=64/totalDelivered=128）；同 clientSeq 重投结果不变、库中 delivered 仍 128；错 token 打 ingest / tasks 都是 401，对 token tasks 200 且 10 个冻结字段齐全。
- [E12] `API.md` 写好：冻结 5 端点 + `/api/v1/projects`(GET/POST) + `/api/v1/claims`(GET/POST) + 15 个 `/api/console/*` 端点，逐个标了方法/路径/入参字段/出参字段/是否需要 token，另附并发认领复跑示例、MaterialView 字段含义、6 张表的对账 SQL。
- [E13] 交付状态：`web\data\` 已重置为干净状态（首启重新生成 `bridge-token.txt` = `70a2ba42dae7d39e726bc27988744dd5`，库里只有 1 个项目「单输出12gt.litematic」3212 块 / 54 种、0 条认领），方便验收方从零复跑。服务当前正在 `http://127.0.0.1:8787` 运行。

## 追加需求：从"本机小工具"升级为"公网多人网站"

- [E14] **E7 的口径已作废**（原文写的"`/api/console/*` 不带 token"是升级前的状态）。现在：`/api/console/*` 全部要登录会话（例外只有 `GET /api/console/session`、`POST /api/console/logout`、`POST /api/console/pair/new` 与 `/api/auth/*`）；模组端 5 个 `/api/v1/*` 仍走 `X-Bridge-Token`；P16 的 4 个冻结端点本机直连免登录。
- [E15] 新增 `src/server/auth.ts`：会话表读写、Cookie 序列化（HttpOnly/SameSite=Lax/Secure）、匿名会话、`ensureSession` 中间件原语、角色判定（`ADMIN_UUIDS` → 首登自动管理员 → 备货员）、配对码（`A-Z2-9` 去掉 I/O/0/1，`ABC-123` 形态、一次性、300 秒）、`pruneExpired`。`db.ts` 加 `session`/`pair_code` 两张表 + `deleteProject`/`getMember`/`hasAdmin`/`setMemberName`。
- [E16] 新增 `src/server/microsoft.ts`：device code → token → XBL(`user.auth.xboxlive.com/user/authenticate`) → XSTS(`xsts.auth.xboxlive.com/xsts/authorize`) → `api.minecraftservices.com/minecraft/profile`。状态机覆盖 `pending/slow_down/expired/authorization_declined`，XErr 2148916233/235/238 有中文解释，profile 404（没买游戏）给"请改用配对码"的明确文案，未配 `MS_CLIENT_ID` → 501 + 配置步骤。
- [E17] `index.ts` 路由改成 6 档访问级别（`public/anon/token/user/admin/local`）+ 中间件；新增 `GET /api/console/session`、`POST /api/console/logout`、`POST /api/console/pair/new`、`GET|POST /api/auth/microsoft/start`、`POST /api/auth/microsoft/poll`、`GET /api/auth/microsoft/config`、`POST /api/v1/pair`、`DELETE /api/console/projects/:id`（管理员）；**删除** `/api/console/session/bind`；`HOST`/`PORT` + `0.0.0.0` 警告 + 启动清理过期会话。
- [E18] 前端：新增 `LoginPage.tsx`（微软 device code 大字验证码 + 配对码 + 倒计时 + **每 2 秒轮询 session 自动进入控制台**）与 `login.css`；`App.tsx` 未登录即登录页、侧栏显示当前账号与角色 + 退出登录；**删掉 `identity.ts`（localStorage 假身份）与"点在线玩家即绑定"横幅**；认领/上报一律用会话身份；设置页与成员页对备货员只读（🔒 提示），项目页管理员多一个「删除」。
- [E19] `deploy/nginx.conf.example`（反代 + `X-Forwarded-Proto`/`X-Forwarded-For` + WebSocket 升级 + `client_max_body_size 64m` + 限流/内网放行注释）、`README.md`（快速开始 / 两种登录方式 / 部署 / 环境变量 / 功能清单）。
- [E20] 测试 **65 → 106 例**（6 文件，skipped 0）：新增 `tests/auth.test.ts` 33 例（未登录 → 401、配对码全流程、重放码 → 404、缺字段 → 400、备货员 → 403、管理员 → 200、会话过期 → 401、logout、`ADMIN_UUIDS`、本机直连 vs 带 XFF、`session/bind` 已 404、MS 未配置 501）与 `tests/microsoft.test.ts` 8 例 —— 后者**在本地真起一个假微软 HTTP 服务**并把 `MS_*_BASE` 指过去，被测服务跑的是**真实完整链路**（换 token → XBL → XSTS → 档案 → 建会话），只有"微软那一侧"是替身，被测代码一行没 mock。
- [E21] 实跑（`node scripts/verify-auth.mjs`，真打 8787）：**PASS 17 / FAIL 0** —— 未登录 console 三连 401；匿名 session `{user:null,staff:false}` + 下发 sid；handshake → 领码 `CQ3-426` → `/api/v1/pair` → 同一浏览器会话变成 `{uuid,name:Notch,role:admin}` + `staff:true`；重放码 404；错 token 401；认领 64 个 → `GET /api/v1/tasks?playerUuid=` 拉到 `need=64 白色染色玻璃`；logout 后同 Cookie 401。原 6 条判据复跑 `node scripts/verify-live.mjs` 仍 **PASS 12 / FAIL 0**（并发认领 sum=1207===cap=1207）。`npm test` 106/106、`npm run build` 通过。
- [E22] 交付状态：`web\data\` 再次重置为干净状态（新 token `78749e70c2976531b5068d32f2098010`，库里 1 个项目「单输出12gt.litematic」3212 块 / 54 种、0 条认领、0 个用户）——**第一个登录的人会成为管理员**。服务正在 `http://127.0.0.1:8787` 运行，未登录访问 `GET /` 会看到登录页。
- [E23] 收口校验：`npx tsc --noEmit` **0 error**（顺手修了 4 处：`simplify` 的 bigInt 选项类型、Buffer 泛型、两处 `ok` 被展开覆盖、`StateData` 与 `ProgressData` 的 `members` 类型冲突）；`npm test` **106/106**；`npm run build` 通过；反作弊扫描（`.skip`/`.only`/`|| true`/`vi.mock`）**0 命中**。

## 修 Bug：多项目下入库记错项目（"我入库了但 HUD 不动"）

- [E24] **现象（管理者实测）**：`/api/v1/ingest` 请求体里没有 projectId（冻结契约如此），而几十个投影里玻璃/石头/木板**每个项目都有** → 增量可能记到**旧项目**的认领行上，当前项目的 `delivered` 永远是 0，游戏内 HUD（读当前项目）表现为"入库了但进度不动"。
- [E25] **修法**（按管理者给的优先级，不改契约）：
  1. 认领行定位改成「**当前项目**（`is_current=1`）优先 → 否则取该玩家对该材料**最近更新**的那条认领行 → 都没有才 `not_claimed`」；
  2. `accepted[]` 每项**新增 `projectId`** 字段（新增不算改契约），标明这次增量实际记到了哪个项目；
  3. 入库后对被写到的**每个**项目分别 `syncMaterialAggregates`（原来只同步当前项目）。
  4. **顺带修了同一个病的另一半**：`GET /api/v1/tasks`（HUD 数据源）原来把该玩家在**所有项目**的认领行都列出来 —— 同一种材料出现两行，而且 `ORDER BY (amount-delivered) DESC` 会把**旧项目那条 0 进度**排在最前，模组 `find(materialId)` 一取正好取到它，症状与上面完全一样。现在按同一优先级**每种材料只回一条**（当前项目优先），冻结字段一个没改。
  - 容器台账（历史最大值）保持 `(playerUuid, dimension, containerPos, materialId)` 口径不变（容器是物理的，跨项目共用一个台账才对）。
- [E26] 回归测试 +5 例（`tests/api.test.ts` 新增 describe「多项目：同材料多项目时入库记到当前项目」）：两项目各认领同一材料 → 入库 → 断言 `accepted[0].projectId === 当前项目`、**老项目那行 delivered 必须仍是 0**、当前项目那行 64；`tasks` 里该材料**只回一条**且 `delivered=64`（HUD 不再卡 0）；当前项目没认领时回退到 A 并在响应里标明；两项目都没认领仍 `not_claimed`。`npm test` **106 → 111 全绿**（skipped 0）、`tsc` 0 error、`npm run build` 通过。
- [E27] 实跑复现脚本 `scripts/verify-multiproject.mjs`（真打 8787，照管理者的复现场景）：**PASS 11 / FAIL 0** —— A=1/B=2 两个同材料项目各认领 100，当前项目=B；入库 `accepted=[{white_stained_glass, projectId:2, accepted:64, totalDelivered:64}]`；库里 `projectA.delivered=0`、`projectB.delivered=64`；`tasks` 该材料 `hits=1 delivered=64`；回退规则给出 `projectId=1`；未认领仍 `not_claimed`。
- [E28] README 加**警告级**说明：nginx 必须照 `deploy/nginx.conf.example` 带 `X-Forwarded-For`，否则 `/api/v1/projects` 与 `/api/v1/claims` 会对公网匿名开放（"本机直连免登录"那一档就是靠"回环地址 + 没有 XFF"识别的）。`API.md` §1.3/§1.4 同步写清新定位规则与 `projectId` 字段。
- [E29] 交付状态：`web\data\` 又重置为干净状态（1 个项目、0 认领、0 用户），服务在 `http://127.0.0.1:8787` 运行；**第一个登录的人即管理员**。
- [E30] **口径定案（管理者问的 tasks 归属）**：`GET /api/v1/tasks` 改成**只回当前项目**里该玩家的认领行。理由：视频里 HUD 的语义是"**当前这栋楼**要备的货"（左上角那份清单是对着眼前这个投影干活的），把别的项目的旧任务也塞进来会让 `need/delivered` 变成毫不相干的数字；而且切项目后旧任务仍出现，玩家会以为"这个项目也有这个活"。代价：玩家在旧项目里未完成的认领，切到新项目后 HUD 不再提醒 —— 但那些活本来就该等切回那个项目再做。冻结字段一个没改，只是结果集范围变了。补了用例「切项目后旧项目的任务不再出现（只回当前项目）」：u2 只在 A 有认领，当前项目 B 时 `tasks === []`，切回 A 又出现且 `delivered=5`。`npm test` **111 → 112 全绿**、`tsc` 0 error、`build` 通过。

## 修口径 Bug：网页 0% 而游戏内已「✓ 已完成」（用户实机测试）

- [E31] **现场**：`claim: sand amount=314 prepared=0 delivered=576 confirmed=0`；`material: sand demand=251 cap=314 taken=314 delivered=576`；容器台账 `sand @-101,103,259 max=576`。玩家点【开始入库】后 HUD 标绿「✓ 已完成」，网页每行仍是 `0 / 314`、0%。
- [E32] **根因**：两端完成口径不一致 —— 游戏内看 `delivered >= need`（已成立），网页看 `confirmed / prepared`（`confirmed = MIN(prepared,…)`，而模组从不上报 `prepared` → 恒 0）。同一个"是否备齐"，两个端给出相反答案。
- [E33] 改动（P20–P23）：`tasks.done` → `delivered >= amount`；`refreshConfirmed` → `MIN(delivered, amount)`；入库 `delivered = MIN(delivered + 增量, amount)`（容器台账不封顶）；材料/分类/项目级进度一律 `delivered / cap`；`MaterialView` 新增 `confirmedPercent`；前端材料卡片、列表行、进度页四卡与分类、抽屉「我的任务」、设置页摘要全部改成"已入库 X / 上限"，`confirmed` 只在 `> 0` 时以"网页已确认 X（Y%）"作次要提示。
- [E34] 存量归一（P23）：启动日志会打印 `已归一 N 条入库数超过认领量的历史认领记录`；`tests/normalize.test.ts` 用**同一 data 目录重启两次**真验：造脏数据 655/393 → 重启后 `claim.delivered=393`、`confirmed=393`、`material` 聚合同步、接口 `percent=100 / status=done / confirmedPercent=100`。
- [E35] 测试 **112 → 119 例 / 7 文件全绿（skipped 0）**；新增 P20 五条（认领 393 报 576 → delivered 封顶 393 / percent 100 / done true / confirmed=393；prepared=0 时 done 仍 true 且 confirmed 不再恒 0；50/393 → percent 12.7、done false；同容器重复与超量上报不再增长且台账记 999；tasks.done 与 percent 同源）＋ 归一 2 条。`npx tsc --noEmit` 0 error、`npm run build` 通过。
- [E36] 顺手修了测试脚手架的偶发 flake：`startTestServer` 原来用 `/服务已启动 (http:\/\/127\.0\.0\.1:\d+)/` 抓端口，**stdout 分块**时可能抓到半截端口号（`bad port` 直接 fetch 失败）—— 现在要求整行匹配（URL 后面紧跟「（监听 …）」）。连跑两次 `npm test` 均 119/119，确认稳定。

## 口径回摆：已入库如实显示，不按认领量截断（用户明确要求）

- [E37] **用户原话**："投影只要 60 个，我入库了 100 个，但网站和 HUD 还是显示入库了 60 个，就是按它上限来的。如果我要入库 100 个，投影里也做显示。" → P22 的"按认领量封顶"是错的，按 P24 回退：`delivered` 如实累加（允许 > amount），**百分比封顶 100%**，新增 `over` / `surplus`。
- [E38] 同步改动：`normalizeClaimDelivered`（会写 `delivered = MIN(...)`）**删除**，换成 `normalizeConfirmed` —— 启动只跑 `UPDATE claim SET confirmed = MIN(delivered, amount)` + 聚合刷新，**永不改 delivered**。前端材料卡片 / 列表行 / 进度表 / 抽屉都显示「已入库 X / cap」，`surplus > 0` 时加一条琥珀色「超额 +N」；进度条用封顶后的 `percent`。
- [E39] 测试：P20 五条按新口径重写（655 如实入库 / surplus=262 / 重复上报 accepted=0 / 继续加量如实累加），另加 `describe('P24：投影只要 60、入库 100 → 显示 100…')` 三条 —— 用 `PUT settings {multiplier: 0.19}` 把 obsidian（需求 314）的备货量精确调成 **60**，认领 60 后入库 100：`claim {amount:60, delivered:100, confirmed:60}`、`tasks {need:60, delivered:100, done:true}`、材料行 `percent=100 / over=true / surplus=40`、重复上报 `accepted=0`。`tests/normalize.test.ts` 改为断言**不截断**：脏数据 655/393 → 重启后 `delivered` 仍 655、`confirmed` 变 393、聚合 `delivered=655/confirmed=393`、接口 `percent=100 / surplus=262 / done`。
- [E40] `npm test` **119 → 122 全绿（7 文件，skipped 0）**；`tsc` 0 error；`npm run build` 通过。实跑 `scripts/verify-completion.mjs`（真打 8787）：`seed` **8/8**（入库 655 如实记账、`tasks {need:393, delivered:655, confirmed:393, done:true}`、`percent 100 / surplus 262`、台账与 claim 都是 655）；`dirty` 1/1（confirmed 改 0、delivered 保留 655）；重启后 `check` **5/5**（**delivered 没被截断仍 655**、confirmed 修正 393、聚合同步、接口 100%/done/surplus 262、tasks 一致）。

## 修 Bug：缺失静态文件返回 SPA HTML + 200（会误导排查）

- [E41] **现象（管理者实测）**：静态模式下发 `GET /icons/block/stone.png`（dist 里没有图标）→ **200 + text/html**（其实是登录页 HTML）。运维/玩家会以为"图标地址通了、只是图没显示"，排查绕大弯。
- [E42] **根因**：`startServer` 的静态兜底是"找不到文件就发 `dist/index.html`"，对任何路径都生效，且不看扩展名 / Accept。
- [E43] 重写为 `serveWebFile()`（导出，可单测）：① 命中真文件 → 200 + 正确 `Content-Type` + `Cache-Control`（图片 86400、其它 300）；② **像"要文件"的路径**（带扩展名，或 `/assets/`、`/icons/` 前缀）找不到 → **404 纯文本**；③ 无扩展名的**导航请求**（`Accept` 含 `text/html` 或没带 Accept）→ `index.html` 200；④ 根路径 `/` 永远发 HTML（`curl`/`Invoke-WebRequest` 默认 `Accept: */*`，不能因此 404）；⑤ `/api/*` 不走这套，404 仍是 JSON。
- [E44] Vite 中间件从 `appType: 'spa'` 改成 **`'custom'`** —— 否则开发模式下 Vite 自己也会给缺失静态资源回 index.html，和生产的 404 不一致。
- [E45] **图标包不再烤进主包**：`vite.config.ts` 加 `publicDir: false`。`/icons/*` 改由服务端从部署目录的 `public/icons/` 直接对外（同一个 `serveWebFile`，dist 优先、图标包兜底）。于是「解压主包（只有 dist）」→ `/icons/block/stone.png` **404**；「放上图标包 `public/icons/`」→ 自动 **200 image/png**，不用重新 build。图标取不到时前端退回色块（`icons.ts` 本来就会 catch manifest 取不到）。
- [E46] 测试 122 → **134 例 / 8 文件全绿（skipped 0）**，新增 `tests/static.test.ts` **12 条**：缺失图标/JS → 404 且 body 不含 `<html>`；`/favicon.ico`、`/x.css`、`/x.json`、`/x.map`、`/deep/nested/thing.txt`、`/icons/nothing`、`/assets/nothing` 全 404；`/materials`（Accept text/html）→ 200 HTML；`/materials`（`*/*`）→ 404；真实图标 → `200 image/png` + `max-age=86400`；主包 JS/CSS → 200 + 正确类型 + `max-age=300`；`/icons/index.json` → 200 JSON；`/api/v1/不存在` → 404 JSON。
- [E47] 实跑三种部署形态（真打端口）：**dev（vite 中间件）**：缺失图标/JS → 404 纯文本、`/materials`(text/html) → 200、`/` → 200、`/api/v1/nope` → 404 JSON、真实图标 → 200 image/png(86400)、`/src/web/main.tsx` → 200；**静态模式（`DSH_WEB_NO_VITE=1`）**：同上且 `/icons/index.json` → 200 JSON；**只解压主包（dist-only，cwd 下没有 `public/`）**：`/icons/block/stone.png` → **404 纯文本**、`/` → 200 HTML、`/assets/index-*.js` → 200 text/javascript。`tsc` 0 error、`build` 通过。

## 改口径：材料身份 = 方块的物品形态（照投影 mod / Litematica 26.2）

- [E48] **用户反馈**："哪里有红石线这种东西？红石就是红石"。管理者反编译 `litematica-fabric-26.2-0.28.8.jar` 核实：`MaterialCache.getItemForStateFromWorld` 取的是 **`Block.asItem()`**（方块的物品形态），液体特判成桶/炼药锅，**数量按方块个数累加、不折算**。
- [E49] 新增 `src/shared/materialItems.ts`（纯函数，可单测）：
  · `identityForBlock` / `materialKeyForBlock`：方块 id → 材料物品 id。直接映射（红石线→红石、绊线→线、水→水桶、岩浆→岩浆桶、细雪→细雪桶、三种炼药锅→炼药锅、耕田/土径→泥土、西瓜/南瓜茎→种子、作物→种子、高海草→海草、海带植株→海带、大垂滴叶茎→大垂滴叶、洞穴藤蔓茎→洞穴藤蔓、盆栽→花盆…）+ 家族规则（`*_wall_sign/_wall_hanging_sign/_wall_banner/_wall_torch/_wall_fan/_wall_skull/_wall_head/_candles/_candle_cake`）。
  · `aggregateByMaterialItem`：按材料物品归并，保留 `sources`（每个方块 id 的个数）与 `blockIds`；**数量只累加不折算**。
  · `summarizeMaterial`：盆栽显示名「花盆（蒲公英）」/「花盆（多种植物）」+ 构成备注「花盆×3 + 蒲公英×3」。
- [E50] `db.ts` 加 `material.block_ids` / `material.note` 两列（`openDb` 里用 `PRAGMA table_info` 判重后 `ALTER TABLE`，老库自动补列）。
- [E51] 上传时按物品归并再入库（`insertProject` 存 sources/note）；`MaterialView` 新增 `blockIds` / `sources` / `note`；上传响应新增 `blockKinds`（方块种数），`materialKinds` 改成**材料种数**。
- [E52] **存量项目启动自动归并**（`src/server/rekey.ts`）：按物品重新归并/material_kinds 重算；**安全边界**——某组里有 `taken/delivered/confirmed > 0` 或有 claim 行引用的，整组跳过（绝不改玩家账目），启动日志会打印「改名 X 行、合并 Y 行」。
- [E53] 前端：材料卡片/列表行/进度表在 name 下显示构成备注，整行 `title` 是溯源 tooltip（`由 N 种方块组成：redstone_wire ×123、…`）。
- [E54] 测试 134 → **149 例 / 9 文件全绿**：新增 `tests/material-items.test.ts` 15 条 —— 红石线→红石（含 `public/icons/item/redstone.png` 存在性）、橡木墙上告示牌→橡木告示牌、高海草→海草、海带植株→海带、水/岩浆→桶、炼药锅、盆栽名+备注、多方块归并 `blockIds` 完整、**41 个墙上告示牌仍是 41（不折算）**、未命中不误伤、以及**端到端**：上传 单输出12gt 后库里没有 `*_wire/_wall_sign/_plant/_stem`、`sum(demand) === 3212`、种数 ≤ 54。
- [E55] 用户项目实测（**没重置库，直接读现有 `web\data`**）：`2023.6.21海岛别墅教程投影.litematic` 方块 5219、材料 **139 → 124**（归并掉 15 种），`sum(demand)` 仍是 5219；启动归并日志已生效，`project.material_kinds` 同步改成 124。前后对照（12 组 / 22 行差异）见下方清单。








