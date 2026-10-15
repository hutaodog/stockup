# 方块清单 · 备货协作台（网页端）

把 Minecraft `.litematic` 投影变成一份可协作的备货清单：**解析投影 → 派单认领 → 双端确认入库 → 实时进度看板**。
对应视频《三个AI做的模组，让骗赞服施工效率大飙升》前 1′37″ 里那套网页控制台。

## 快速开始

```bash
npm install
npm run dev            # 默认 http://127.0.0.1:8787 ，同时托管 API 与前端页面
npm test               # 106 个用例（真起服务 + 真 HTTP + 真 SQLite 对账）
npm run build          # 产出 dist/（生产用 DSH_WEB_NO_VITE=1 只发静态产物）
```

首次启动会生成：

- `data/bridge-token.txt` —— 模组端用的共享密钥（`X-Bridge-Token`）
- `data/checklist.db` —— SQLite（项目 / 材料 / 认领 / 会话 / 配对码 …）

## 登录（公网多人，各自登录自己的账号）

| 方式 | 适用 | 怎么做 |
|---|---|---|
| **微软正版登录** | 有正版账号的玩家 | 登录页点「用微软账号登录」→ 打开微软验证页 → 输入网页给的验证码 → 授权。走的是 OAuth2 **device code**，**不需要回调地址/证书**。需要服务端配 `MS_CLIENT_ID`（见 `API.md` §7.2） |
| **游戏内配对码** | 离线账号 / 没买正版 / 微软登录不通的兜底 | 登录页点「游戏内配对码」→ 网页显示 `ABC-123` → 进游戏执行 `/stockup bind ABC-123` → 网页自动登录。码一次性、5 分钟有效 |

- **匿名访客也有会话**（配对码要挂在"领码的那个浏览器"上），未登录访问控制台一律 `401`。
- 角色：`ADMIN_UUIDS` 名单里的人 = **管理员**；**全站第一个成功登录的人**自动成为管理员；其余 = **备货员**。
- **管理员专属**：改备货倍率/超领开关、删项目、增删改成员。**登录即可**：认领、上报已备、导入投影、切换项目、读数据。
- 会话：Cookie `sid`（`HttpOnly; SameSite=Lax`），HTTPS 下自动加 `Secure`；登录 30 天，匿名 60 分钟。

## 部署（用户自己有 nginx）

Node 服务**默认只监听 `127.0.0.1:8787`**，由 nginx 对外提供 HTTPS：样例配置见 **`deploy/nginx.conf.example`**（已含 `X-Forwarded-Proto`、`X-Forwarded-For`、WebSocket 升级头、`client_max_body_size 64m`）。

```bash
npm run build
DSH_WEB_NO_VITE=1 HOST=127.0.0.1 PORT=8787 npm start
```

- 把 `HOST` 设成 `0.0.0.0` 会打印醒目警告（等于绕过反代直接暴露控制台，不建议）。
- 反代必须转发 `X-Forwarded-Proto`（决定 Cookie 是否加 `Secure`）与 `X-Forwarded-For`（服务端据此区分「本机直连」与「公网来客」）。

> ### ⚠️ 安全警告：nginx 必须带 `X-Forwarded-For`
>
> **nginx 必须照 `deploy/nginx.conf.example` 带上 `X-Forwarded-For`，否则 `/api/v1/projects` 与 `/api/v1/claims` 会对公网匿名开放。**
>
> 服务端用「回环地址 + 没有 `X-Forwarded-For` / `X-Real-IP` / `Forwarded`」来识别"本机运维与验收的裸 curl"并放行这 4 个冻结端点（这样任务书那条 `curl.exe -F "file=@..."` 验收命令仍然可用）。一旦反代**没有**转发 XFF，公网请求也会被当成"本机直连"放行 —— 等于把**导入投影**和**认领**接口匿名开放给全世界。
>
> ```nginx
> proxy_set_header X-Forwarded-For   $proxy_add_x_forwarded_for;   # 必须
> proxy_set_header X-Forwarded-Proto $scheme;                       # 必须（https 时 Cookie 才加 Secure）
> ```
>
> 建议再叠一层内网/白名单限制。其余 `/api/console/*` 端点不受此影响，任何时候都要求登录。

- 完整环境变量表见 `API.md` §7.1。

## 功能

- **项目页**：投影列表（文件名 / 材料总数 / N 种材料 / 上传者 / 时间 / 进入项目），上传 `.litematic` 即自动解析，当前项目高亮。
- **材料页**：统计条（备货量 / 原始需求 / N 种材料 / 6 个分类 / 总进度 / 已派发 / 备货倍率 ×1.25）+ 左栏 6 分类多选 + 材料卡片（图标 / 中文名 / 分类 / 盒组个换算 / 派发人 / 进度条）+ 网格/列表切换 + 搜索。
- **认领抽屉**：每行「材料名 + 可认领 N + 数字输入框」→【认领所选】；下方「我的任务」（派发人 / 完成度 / 已备 x/y）。
- **进度页**：实时看板 4 张卡 + 6 大类分类进度 + 材料明细表（全部/未派发/进行中/已完成 + 分类 + 搜索）+ 右栏「自动化执行」「备货成员」，**每 2 秒自动刷新**。
- **成员页 / 设置页**：成员 UUID 绑定与角色（管理员/备货员）；项目设置（备货倍率、是否允许超领）——这两页非管理员只读。

规则：`备货量 = ceil(需求 × 倍率)`（默认 ×1.25）；`1 盒 = 27 组 = 1728 个`（只影响显示）；
**认领防超领**由一条原子 SQL 保证（`UPDATE ... SET taken = taken + MIN(req, cap-taken) WHERE taken < cap RETURNING ...`），20 个并发请求也绝不超领。

## 与模组端的接缝

契约冻结在 `API.md` §1（`/api/health`、`/api/v1/handshake|tasks|ingest|prepare|pair`）。
模组端读同一个 `data/bridge-token.txt` 作为 `X-Bridge-Token`。
语义：模组每次上报容器**当前完整内容**，服务端按 `(playerUuid, dimension, containerPos, materialId)` 记历史最大值、只把增量计入 `delivered`；同 `clientSeq` 重投幂等。

## 目录

```
src/server/   解析 litematic、SQLite、HTTP 路由、会话鉴权、微软登录
src/shared/   ID→中文名映射、6 大分类、盒/组/个换算
src/web/      React 深色控制台（项目/材料/进度/成员/设置 + 认领抽屉 + 登录页）
tests/        vitest（真起子进程服务 + 真 HTTP + 真 SQLite 对账）
deploy/       nginx 反代样例
API.md        全部 HTTP 端点、字段、鉴权与部署说明
PROGRESS.md   断点续跑记录（怎么理解、拍板、每步实测数字）
```
