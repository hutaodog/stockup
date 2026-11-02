# API.md —— 方块清单备货协作台 · 内部 HTTP 路由表

服务：`npm run dev`（= `tsx src/server/index.ts`）→ 同时托管 API 与前端页面。
监听地址由 `HOST`/`PORT` 决定，**默认 `127.0.0.1:8787`**（公网部署请保持默认并交给 nginx 反代，见 §7）。
数据库：`web\data\checklist.db`（better-sqlite3，WAL）。Bridge token：`web\data\bridge-token.txt`（首启自动生成，32 位 hex）。

## 0 约定

| 项 | 说明 |
|---|---|
| 基址 | `http://127.0.0.1:8787`（经反代时是你的域名，例如 `https://stockup.example.com`） |
| 模组鉴权头 | `X-Bridge-Token: <token>`（值即 `web\data\bridge-token.txt` 内容） |
| 网页鉴权 | HttpOnly 会话 Cookie `sid`（同源自动携带）；登录方式见 §4.0 |
| 需要 token 的端点（模组端） | `POST /api/v1/handshake`、`GET /api/v1/tasks`、`POST /api/v1/ingest`、`POST /api/v1/prepare`、`POST /api/v1/pair` |
| 需要**登录会话**的端点 | 全部 `/api/console/*`，**例外**：`GET /api/console/session`、`POST /api/console/logout`、`POST /api/console/pair/new`（免登录可访问，见 §4.0） |
| 需要**管理员**的端点 | `PUT /api/console/projects/:id/settings`、`DELETE /api/console/projects/:id`、`POST|PATCH|DELETE /api/console/members*`；备货员调用 → `403 {"ok":false,"error":"forbidden"}` |
| 本机直连例外 | `/api/v1/projects`(GET/POST)、`/api/v1/claims`(GET/POST)：**本机直连**（回环地址且无 `X-Forwarded-For`）可免登录调用，方便运维与验收裸 curl；**经反代**（带转发头）则必须登录。nginx 样例一定会带 `X-Forwarded-For`，见 §7 |
| 错误码 | `401` 未登录/token 错（`{"ok":false,"error":"unauthorized"}`）；`403` 已登录但权限不够（`forbidden`）；`400` 入参非法；`404` 资源不存在 / `not_claimed` / `code_not_found`；`413` 请求体过大；`422` 投影自校验失败；`501` 微软登录未配置；`500` 内部错误 |
| 请求体 | `Content-Type: application/json`（除上传用 `multipart/form-data`） |
| 时间格式 | ISO-8601 字符串，如 `2026-10-14T13:02:06.951Z` |

---

## 1 冻结契约（任务书第 4 节，路径与字段名一字不改）

### 1.1 `GET /api/health` — 健康检查（无鉴权）
- 入参：无
- 出参：`{ ok: boolean, version: string }`
```bash
curl.exe -s http://127.0.0.1:8787/api/health
# {"ok":true,"version":"1.0.0"}
```

### 1.2 `POST /api/v1/handshake` — 模组握手 / 绑定成员（需 token）
- 入参：`playerUuid: string`、`playerName: string`、`mcVersion: string`、`modVersion: string`
- 出参：`{ ok: boolean, bound: boolean, playerName: string }`
- 语义：首次握手自动把 UUID 绑定成成员（角色默认 `hauler` 备货员），因此绑定成功后 `bound` 恒为 `true`。

### 1.3 `GET /api/v1/tasks?playerUuid=<uuid>` — 我的备货任务（需 token）
- 入参（query）：`playerUuid: string`（必填）
- 出参：
```jsonc
{
  "generatedAt": "2026-10-14T13:02:06.951Z",
  "tasks": [{
    "materialId": "minecraft:white_stained_glass", // 方块命名空间 ID
    "nameZh": "白色染色玻璃",                       // 中文名（映射缺则回英文 ID）
    "need": 2510,        // 该玩家对这个材料的认领量（HUD 右分母）
    "prepared": 292,     // 模组端 POST /prepare 上报的"已有"（**信息字段**，不参与完成判定）
    "delivered": 2510,   // 入库累计（**真实入库量，可以超过 need** —— P24 不截断）
    "confirmed": 2510,   // = min(delivered, need) —— 已入库即确认（P21）；不超过 need
    "box": 1, "stack": 12, "item": 14, // need 的 盒/组/个 换算（1盒=27组=1728个）
    "done": true         // **delivered >= need**（P20，与网页进度同一口径）
  }]
}
```
- 语义：只返回**当前项目**里该玩家已认领的材料（HUD 是"当前这栋楼还要备哪些货"）；按"还差多少"降序（`need - delivered`）。
  - 切项目后，旧项目的任务**不会再出现**在 HUD 数据里；当前项目里没有认领行 → `tasks: []`（而不是把别的项目的旧任务塞进来）。
  - 同一材料在多个项目都有认领行时也不会重复出现 —— 因为只查当前项目，天然一材料一行。

### 1.4 `POST /api/v1/ingest` — 容器入库回传（需 token）
- 入参：
```jsonc
{
  "playerUuid": "uuid",
  "dimension": "minecraft:overworld",
  "containerPos": [10, 64, 10],      // 大箱子取坐标较小的一半
  "containerType": "minecraft:barrel",
  "clientSeq": 17,                    // 同一玩家内唯一即可（数字或字符串）
  "items": [{ "materialId": "minecraft:stone", "count": 64 }]  // 容器当前完整内容
}
```
- 出参：`{ ok: boolean, accepted: [{ materialId, projectId, accepted, totalDelivered }], rejected: [{ materialId, reason }] }`
  - `projectId` 是**新增字段**（契约原有字段一个没动）：标明这次增量实际记到了哪个项目，方便多项目排查；模组端不解析它也不会坏。
- 语义（**重要，验收按这个判**）：
  - 请求体里**没有 projectId**（契约如此），所以认领行按这个优先级定位：
    1. **当前项目**（`project.is_current = 1`）里该 `(playerUuid, materialId)` 的认领行 —— 命中就用它；
    2. 否则取该玩家对该材料**最近更新的**那条认领行（多项目下同一种材料每个项目都有一行），并在响应里回它的 `projectId`；
    3. 都没有 → `rejected: [{ materialId, reason: "not_claimed" }]`。
  - 为什么必须这样：几十个投影里石头/玻璃/木板**每个项目都有**，若按 `(playerUuid, materialId)` 瞎猜就会把增量记到旧项目上 → 游戏内 HUD 读当前项目永远显示 0（"我入库了但 HUD 不动"）。
  - 按 `(playerUuid, dimension, containerPos, materialId)` 记**历史最大已计数**（这个台账跨项目共用，符合"容器是物理的"直觉），只把 `count - max_count > 0` 的增量计入 `delivered`；容器内容变少不倒退（`accepted = 0`）。
  - 模拟箱子两半坐标会当成两个容器分别计数。
  - 同 `clientSeq` 重投 → **原样返回首次结果**，不重复计数（`ingest_log` 表）。
  - 入库后 `confirmed` 立即按 `min(delivered, amount)` 重算（**已入库即确认**，P21）；被写到的项目都会同步 `material` 表的 `delivered/confirmed` 聚合。
  - **`claim.delivered` 如实记账、不截断（P24）**：用户明确要求「投影只要 60、我入了 100 就要显示 100」，所以允许 `delivered > amount`。**百分比**在展示层封顶 100%，同时给出 `over` / `surplus` 字段，前端据此显示「超额 +N」。
  - 启动时**只重算 `confirmed`**（`min(delivered, amount)`），**绝不改动 `delivered`** —— 那是"箱子里到底有多少"的真实数据。

### 1.5 `POST /api/v1/prepare` — 上报"已备"（需 token）
- 入参：`{ playerUuid: string, materialId: string, prepared: number }`
- 出参：`{ ok: true, prepared: number }`
- 失败：`404 {"ok":false,"prepared":0,"error":"not_claimed"}`（该玩家没认领过这个材料）

### 1.6 `POST /api/v1/pair` — 游戏内配对码核销（需 token）
- 入参：`{ code: string, playerUuid: string, playerName: string }`
- 出参：`200 { ok: true, bound: true, playerName: string }`
- 失败：`404 { ok:false, error:"code_not_found" }`（码不存在 / 已用过 / 已过期，一律 404 不泄露码状态）；`400 { ok:false, error:"missing_code" | "missing_playerUuid" }`；`401` token 错
- 语义：核销该一次性码，并把**领码的那个浏览器会话**登录成该 UUID 对应的用户（用户不存在则创建，角色规则见 §4.0）；模组端只关心成功与否。
- 玩家在游戏里执行 `/stockup bind <code>` → 模组调这个接口。

---

## 2 项目导入 / 列表（本机直连免登录，验收方按此复跑）

### 2.1 `POST /api/v1/projects` — 上传 `.litematic`（`multipart/form-data`，字段名 **`file`**）
- 入参（form-data）：`file`（必填，文件）；`uploader`（可选，默认 `zxdnb`）；`name`（可选，覆盖项目名）
- 出参：`{ ok, projectId, fileName, materialCount, materialKinds, blockKinds, selfCheck: { ok, errors }, parseMs }`
  - `materialCount` = 非空气方块总数（= `Metadata.TotalBlocks`）
  - `materialKinds` = **材料种数**（按投影 mod 的口径 = `Block.asItem()` 归并后）
  - `blockKinds` = 投影里出现的**方块种数**（归并前；通常 ≥ materialKinds）
- **材料身份口径（照 Litematica 26.2）**：材料 = 方块的**物品形态**（`Block.asItem()`），液体特判成桶/炼药锅；
  同一物品的多个方块 id 合成一行（红石线→红石、墙上告示牌→告示牌、海带植株→海带、盆栽→花盆…），
  **数量仍是方块个数累加，不做合成折算**。归一表在 `src/shared/materialItems.ts`。
- 失败：`400 missing_file_field`；`422 {"error":"self_check_failed","details":[...]}`（哨兵不过就不入库）
- 上传成功后该项目自动成为**当前项目**。
```bash
curl.exe -F "file=@F:\ddddddd\单输出12gt.litematic" http://127.0.0.1:8787/api/v1/projects
# {"ok":true,"projectId":1,"fileName":"单输出12gt.litematic","materialCount":3212,"materialKinds":54,...}
```

### 2.2 `GET /api/v1/projects` — 项目列表（无鉴权）
- 出参：`{ projects: ProjectBrief[], currentProjectId: number|null }`
- `ProjectBrief`：
```jsonc
{
  "id": 1, "name": "单输出12gt", "fileName": "单输出12gt.litematic",
  "materialCount": 3212,     // 材料总数（= 非空气方块数）
  "materialKinds": 54,       // N 种材料
  "uploader": "zxdnb", "uploaderUuid": null,
  "updatedAt": "ISO", "createdAt": "ISO", "current": true,
  "multiplier": 1.25, "allowOverClaim": false,
  "volume": { "x": 18, "y": 22, "z": 18 }, "regionCount": 1, "author": "",
  "progress": { "prepared": 4015, "delivered": 0, "percent": 0 }
}
```

---

## 3 认领（**验收方做并发防超领测试就用这个**）

### 3.1 `POST /api/v1/claims`（无鉴权）—— 与 `POST /api/console/claims` 是**同一个实现**
- 入参（两种写法都支持）：
```jsonc
// A. 批量（推荐）
{ "projectId": 1, "playerUuid": "uuid", "playerName": "zxdnb",
  "items": [{ "materialId": "minecraft:stone", "amount": 100 }] }
// B. 单个
{ "projectId": 1, "playerUuid": "uuid", "playerName": "zxdnb",
  "materialId": "minecraft:stone", "amount": 100 }
```
  - `projectId` 省略时用**当前项目**；`playerName` 省略时用 uuid 前 8 位。
- 出参：
```jsonc
{
  "ok": true, "projectId": 1, "claimedTotal": 100,
  "items": [{ "materialId": "minecraft:stone", "ok": true,
              "requested": 100, "accepted": 100, "remaining": 1102,
              "reason": "clamped_to_remaining" /* 仅在 accepted < requested 时出现 */ }],
  "accepted": [{ "materialId": "minecraft:stone", "accepted": 100, "remaining": 1102 }],
  "rejected": [{ "materialId": "...", "reason": "exceeds_cap" }]
}
```
- **防超领语义**：可认领量 = `cap - taken`；`cap = ceil(需求 × 倍率)`（"允许超领"开关打开时 `cap = 备货量 × 2`，默认关闭）。
  - 请求量 > 剩余 → **自动截取到剩余**（`accepted = 剩余`，`reason = clamped_to_remaining`）。
  - 剩余为 0 → `ok=false`，`accepted=0`，`reason = "exceeds_cap"`；未知材料 → `reason = "unknown_material"`；`amount <= 0` → `reason = "invalid_amount"`。
  - 由**一条原子 SQL** 完成，`UPDATE material SET last_delta = MIN(@req, cap-taken), taken = taken + MIN(@req, cap-taken) WHERE project_id=? AND material_id=? AND taken < cap RETURNING taken, last_delta`，不存在"先查再写"。
  - 因此：**并发发 N 个请求、合计超过上限时，成功量之和恒等于请求前的可认领量，且 `taken` 永不超过 `cap`**。
- 并发验收示例：
```bash
# 1) 取材料和可认领量
curl.exe -s http://127.0.0.1:8787/api/v1/projects            # 拿 projectId
curl.exe -s http://127.0.0.1:8787/api/console/projects/1/materials   # 拿 materialId / cap / taken / remaining
# 2) 20 发并发（PowerShell）—— 把 $mid 换成目标材料
1..20 | ForEach-Object -Parallel {
  curl.exe -s -X POST http://127.0.0.1:8787/api/v1/claims -H "content-type: application/json" `
    -d "{\"projectId\":1,\"playerUuid\":\"00000000-0000-4000-8000-$($_.ToString('000000000000'))\",\"items\":[{\"materialId\":\"$using:mid\",\"amount\":100}]}"
}
# 3) 断言：各响应 accepted 之和 === 请求前的 remaining；且库中 SELECT COUNT(*) FROM material WHERE taken > cap → 0
```

### 3.2 `GET /api/v1/claims?projectId=&playerUuid=`（无鉴权）
- 出参：`{ claims: [{ id, project_id, material_id, name_zh, category, player_uuid, player_name, amount, prepared, delivered, confirmed, cap, taken }] }`
- `playerUuid` 省略则返回项目全部认领行。

---

## 4 控制台端点（前端用）

### 4.0 身份与会话（**协议冻结**）

| 方法 | 路径 | 入参 | 出参 | 鉴权 |
|---|---|---|---|---|
| GET | `/api/console/session` | — | `{ok:true, user:{uuid,name,role}\|null, staff:boolean}` | 免登录（未登录 `user:null`、`staff:false`） |
| POST | `/api/console/logout` | — | `{ok:true}` | 免登录（有会话就清掉，并下发过期 Cookie） |
| POST | `/api/console/pair/new` | — | `{ok:true, code:"ABC-123", expiresAt:"ISO"}` | 免登录（匿名访客也能领码） |
| GET | `/api/auth/microsoft/start` | — | `{ok:true, userCode, verificationUri, deviceCode, interval, expiresIn, message}`；**未配置 `MS_CLIENT_ID` → `501 {ok:false,error:"ms_not_configured",message:"配置步骤…"}`** | 免登录 |
| POST | `/api/auth/microsoft/poll` | `{deviceCode}` | `{ok:true, status:"pending"\|"slow_down"\|"expired"\|"done", user?:{uuid,name,role}}`；链路报错 `{ok:false,status:"error",error,message}` | 免登录 |
| GET | `/api/auth/microsoft/config` | — | `{ok:true, configured:boolean, tenant, publicBaseUrl, hint}`（`hint` 就是配置步骤文案） | 免登录 |

- `staff` = **是否管理员**（能改设置 / 管成员 / 删项目）。`role` 只有 `admin`（管理员）与 `hauler`（备货员）两种。
- 会话实现：SQLite 表 `session`，Cookie 名 `sid`，`HttpOnly; SameSite=Lax; Path=/`，HTTPS（含 `X-Forwarded-Proto: https`）下自动加 `Secure`。登录会话默认 30 天，匿名会话默认 60 分钟。
- 角色规则：`ADMIN_UUIDS`（逗号分隔的 UUID 列表）里的人 = 管理员；**全站第一个成功登录的人**自动成为管理员；其余 = 备货员。
- 配对码：6 位易读字符（去掉 I/O/0/1）+ 连字符，形如 `ABC-123`；**一次性**、默认 300 秒有效；绑定到"领码的那个浏览器会话"。
- 微软登录：OAuth2 **device code** 流程（不需要回调地址）。链路 = device code → token → Xbox Live → XSTS → `api.minecraftservices.com/minecraft/profile` 拿真实 UUID/名字 → upsert 用户 + 建会话。没买游戏（profile 404）会返回明确文案引导改用配对码。

> ⚠ 已删除 **`POST /api/console/session/bind`**（原先"点在线玩家即绑定身份"的入口）—— 公网多用户下那是冒充入口。
> `GET /api/console/online` 保留，但**仅供展示**谁在线。

### 4.1 其余控制台端点（**均需登录**，标 🔒 的需管理员）

| 方法 | 路径 | 入参 | 出参 | 权限 |
|---|---|---|---|---|
| GET | `/api/console/state` | — | `{ ok, version, project, cards, totals, categories, materials, members(数组), online, projects, automation, lastSync, user, staff }`（页面首屏全量数据） | 登录 |
| GET | `/api/console/projects` | — | `{ projects: ProjectBrief[], currentProjectId }` | 登录 |
| POST | `/api/console/projects/:id/activate` | body 可空 `{}` | `{ ok, projectId }`（切换当前项目） | 登录 |
| DELETE | `/api/console/projects/:id` | — | `{ ok, projectId, projects }`（连带删材料与认领；当前项目自动落到下一个） | 🔒 管理员 |
| GET | `/api/console/projects/:id/materials` | — | `{ ok, projectId, materials: MaterialView[] }` | 登录 |
| GET | `/api/console/projects/:id/progress` | — | 同 `state` 去掉 `projects/members数组/user`：`{ ok, project, cards, totals, categories, materials, members:{online,total,list}, automation, lastSync }` | 登录 |
| PUT | `/api/console/projects/:id/settings` | `{ multiplier?: number, allowOverClaim?: boolean }` | `{ ok, ...progress }`（改倍率会重算全部材料的 `prepared`/`cap` 并落库；非法倍率 400） | 🔒 管理员 |
| POST | `/api/console/claims` | 同 3.1 | 同 3.1 | 登录 |
| GET | `/api/console/claims?projectId=&playerUuid=` | — | `{ claims: [...] }` | 登录 |
| POST | `/api/console/prepare` | `{ playerUuid, materialId, prepared }`（网页端手工上报"已备"；未认领 404） | `{ ok, prepared }` | 登录 |
| GET | `/api/console/members` | — | `{ members: [{ uuid, name, role, bound_at, last_seen, online }] }` | 登录 |
| POST | `/api/console/members` | `{ uuid, name?, role? }`（role: `admin`/`hauler`） | `{ ok, member, created }` | 🔒 管理员 |
| PATCH | `/api/console/members/:uuid` | `{ role: "admin" \| "hauler" }` | `{ ok, members: [...] }`（非法角色 400，无此人 404） | 🔒 管理员 |
| DELETE | `/api/console/members/:uuid` | — | `{ ok, members: [...] }` | 🔒 管理员 |
| GET | `/api/console/online` | — | `{ online: [{uuid,name,lastSeen}], recent: [...] }`（**仅供展示**，不再用于绑定身份） | 登录 |
| GET | `/api/console/tasks?playerUuid=` | — | 同 `GET /api/v1/tasks`（网页端免 token 版） | 登录 |
| POST | `/api/console/heartbeat` | `{ playerUuid }` | `{ ok }`（刷新成员 last_seen） | 登录 |

### 4.2 关键字段结构

`MaterialView`（材料页卡片 / 明细表 / 抽屉都用它）：
```jsonc
{
  "materialId": "minecraft:obsidian", "nameZh": "黑曜石", "category": "建筑方块",
  "demand": 2008,        // 原始需求（投影里的方块数）
  "prepared": 2510,      // 备货量 = ceil(demand × 倍率)
  "cap": 2510,           // 可认领上限（允许超领时 = prepared × 2）
  "taken": 2510,         // 已认领/已派发
  "remaining": 0,        // 可认领 = cap - taken
  "delivered": 82,       // **真实入库量**（可能 > cap，P24 不截断）
  "confirmed": 82,       // = min(delivered, 认领量)（已入库即确认；信息字段）
  "box": 1, "stack": 12, "item": 14,  // prepared 的 盒/组/个
  "percent": 3.3,        // **min(100, 已入库 / cap × 100)**（P20 口径 + P24 封顶）
  "confirmedPercent": 3.3, // 双端确认 / cap × 100（信息字段，新增；不参与完成判定）
  "over": true,          // 已入库 > cap（P24 新增）
  "surplus": 40,         // max(0, delivered - cap)（P24 新增，前端显示「超额 +N」）
  "blockIds": ["redstone_wire"],           // 投影里构成这一行材料的方块（材料=物品形态，可能有多个）
  "sources": [{ "blockId": "redstone_wire", "count": 123 }],  // 同上，带个数（tooltip 溯源用）
  "note": "花盆×1 + 蒲公英×1",              // 构成备注（盆栽那类才有，否则 null）
  "claimers": ["zxdnb"], // 派发人昵称数组（空 = 未派发）
  "status": "idle"       // idle 未派发 / active 进行中 / done 已完成（delivered >= cap）
}
```

`/api/console/projects/:id/progress` 的 `cards`（进度页 4 张卡）：
```jsonc
{
  "overall":    { "percent": 0,  "delivered": 0, "cap": 235951, "prepared": 235951, "confirmed": 0 },
  "dispatched": { "percent": 70, "taken": 164783, "prepared": 235951 },
  "delivered":  { "count": 128,  "prepared": 235951, "confirmed": 0 },
  "kinds":      { "total": 113,  "tasks": 25, "multiplier": 1.25, "doneKinds": 0, "players": 2 }
}
```
`overall.percent` = **min(100, 已入库 / 备货量)**（P20 口径 + P24 封顶）；`confirmed` 只是信息字段。
`categories`：`[{ category, kinds, demand, prepared, cap, taken, delivered, confirmed, percent, confirmedPercent, surplus }]`，`percent` = min(100, delivered/cap)；6 大类取值为 `木材 / 建筑方块 / 玻璃与染色 / 自然材料 / 红石与功能 / 其他`。
`totals` 里同样给了 `cap`、`confirmedPercent`、`surplus`（新增字段，既有字段一律保留）。
`automation`：`{ status, statusText, clientConnected, note, bridge }`（对应截图里的「自动化执行 · 假人/Mod 心跳」卡片）。

---

## 5 静态资源

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/` | 前端首页（永远返回 HTML，`curl` 这种 `Accept: */*` 也照发） |
| GET | 无扩展名路径（如 `/materials`、`/progress`） | **导航请求**才兜底 `index.html` 200：`Accept` 含 `text/html` 或没带 `Accept`；否则 `404` |
| GET | 带扩展名的路径（`.png/.js/.css/.json/.ico/.map/.txt`…） | 文件存在 → `200` + 正确 `Content-Type` + `Cache-Control`（图标 `max-age=86400`，其它 `max-age=300`）；**不存在 → `404` 纯文本**（绝不返回 `index.html`） |
| GET | `/assets/*`、`/icons/*` | 同上；**任何找不到的路径一律 `404`**（即使没有扩展名） |
| GET | `/api/*` 未匹配 | `404 {"ok":false,"error":"not_found","path":"..."}`（永远是 JSON，不会是 HTML） |

> 为什么这么严：以前找不到的静态文件会回 SPA 的 HTML + 200，导致「图标地址通了、只是图没显示」这种假象。
> **图标包（`public/icons`，~2800 张）不烤进主包**：`npm run build` 产出的 `dist/` 里没有它，所以解压主包后
> `/icons/block/stone.png` 是 **404**；把图标包放到部署目录的 `public/icons/` 下就会自动变成 `200 image/png`（无需重新 build）。
> 图标取不到时前端会自动退回色块图标，不会白屏。

## 6 数据落库（验收方可直接读库对账）

`web\data\checklist.db`：

| 表 | 关键列 |
|---|---|
| `project` | `id, file_name, name, total_blocks, material_kinds, multiplier, allow_over_claim, is_current, created_at, updated_at` |
| `material` | `project_id, material_id, name_zh, category, demand, prepared, cap, taken, delivered, last_delta, confirmed`（每材料一行，`UNIQUE(project_id, material_id)`） |
| `claim` | `project_id, material_id, player_uuid, player_name, amount, prepared, delivered, confirmed`（每玩家每材料一行） |
| `container_count` | `player_uuid, dimension, cx, cy, cz, material_id, max_count`（主键即这 6 列） |
| `ingest_log` | `player_uuid, client_seq, response`（clientSeq 幂等） |
| `member` | `uuid, name, role, bound_at, last_seen`（就是用户表；`role` = `admin`/`hauler`） |
| `session` | `sid, uuid(nullable), name, role, source(anon/microsoft/pair), created_at, expires_at, last_seen` |
| `pair_code` | `code, sid, created_at, expires_at, used_at`（一次性配对码，绑到领码的会话） |

对账语句：
```sql
SELECT COUNT(*) FROM material WHERE taken > cap;                       -- 必须 0（从不超领）
SELECT material_id, SUM(amount) FROM claim GROUP BY project_id, material_id;  -- 与 material.taken 一致
SELECT SUM(demand) FROM material WHERE project_id = 1;                 -- 必须 = 3212（单输出12gt）
SELECT uuid, role FROM member;                                         -- 谁是管理员一目了然
SELECT COUNT(*) FROM session WHERE expires_at <= datetime('now');       -- 未清理的过期会话
```

---

## 7 部署与环境变量

### 7.1 监听与反代

Node 服务**默认只监听 `127.0.0.1:8787`**，由 nginx 对外提供 HTTPS —— 样例见 `deploy\nginx.conf.example`。

| 环境变量 | 默认值 | 说明 |
|---|---|---|
| `HOST` | `127.0.0.1` | 监听地址。设成 `0.0.0.0` 会打印醒目警告（等于把控制台直接暴露到公网，不建议） |
| `PORT` | `8787` | 监听端口 |
| `DATA_DIR` | `<cwd>/data` | 数据库与 `bridge-token.txt` 所在目录 |
| `ADMIN_UUIDS` | 空 | 逗号分隔的玩家 UUID，名单内的人登录即管理员 |
| `SESSION_TTL_MINUTES` | `43200`（30 天） | 登录会话有效期 |
| `ANON_SESSION_TTL_MINUTES` | `60` | 匿名会话有效期（够走完配对码） |
| `PAIR_CODE_TTL_SECONDS` | `300` | 配对码有效期 |
| `MS_CLIENT_ID` | 空 | 微软登录的应用(客户端) ID；**为空时 `/api/auth/microsoft/*` 返回 501** |
| `MS_TENANT` | `consumers` | 个人微软账号用 `consumers`；组织账号填租户 id 或域名 |
| `PUBLIC_BASE_URL` | 空 | **仅用于文案展示**（例如提示用户访问哪个域名） |
| `MS_LOGIN_BASE` / `MS_XBL_BASE` / `MS_XSTS_BASE` / `MS_PROFILE_BASE` | 微软官方端点 | 仅供测试指向本地替身，正常部署**不要设置** |
| `DSH_WEB_NO_VITE` | 空 | 设 `1` 则不启用 Vite 中间件，只发 `dist/` 产物（生产推荐：先 `npm run build`） |

**Cookie 与 HTTPS**：服务端按 `X-Forwarded-Proto: https` 判断是否安全连接，是则给 `sid` 加 `Secure`。
反代**必须**转发 `X-Forwarded-Proto` 与 `X-Forwarded-For`（后者同时用于区分"本机直连"与"公网来客"，见 §0）。

### 7.2 开启微软正版登录（用户要做的三步）

1. 打开 <https://portal.azure.com> → **Microsoft Entra ID（Azure AD）→ 应用注册 → 新注册**（账户类型任选，个人账号选"任何组织目录中的账户和个人 Microsoft 账户"）。
2. 在应用的**身份验证**页把 **「允许公共客户端流」/ Allow public client flows 设为"是"**。**不需要填回调地址**（device code 流程不用）。
3. 复制**应用程序(客户端) ID**，启动网页端前设置环境变量：
   ```bash
   MS_CLIENT_ID=xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx
   MS_TENANT=consumers            # 个人微软账号
   PUBLIC_BASE_URL=https://stockup.example.com   # 可选，仅文案
   ```
   重启服务后 `/api/auth/microsoft/config` 会返回 `configured:true`，登录页的「用微软账号登录」即可用。

没配也能用：登录页的**「游戏内配对码」**——网页领码 → 游戏里 `/stockup bind <码>`。

### 7.3 Bridge token（模组端）

`web\data\bridge-token.txt` 是模组端与服务端之间的共享密钥。公网部署建议**把它当作服务器密钥**：
模组端改为每玩家配置文件持有（另一条流在做），服务端这边 `X-Bridge-Token` 的校验逻辑不变。
`npm run dev` 启动时会把它打印出来，方便复制。
