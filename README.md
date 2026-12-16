# 备货协作台（Stockup）

一套给大型 Minecraft 建筑服用的**材料备货协作系统**，复刻自视频《三个AI做的模组，让骗赞服施工效率大飙升》前 1′37″ 展示的流程：

> 上传投影（`.litematic`）→ 自动生成材料清单 → 网页上派单/认领 → 游戏内 HUD 显示自己的备货任务 → 把材料丢进容器点一下【开始入库】→ 进度回传，两端同步。

---

## 这是什么结构（两套程序 + 一个契约）

| 目录 | 是什么 | 跑在哪 |
|---|---|---|
| **`web/`** | 网站（TypeScript + Node + SQLite + React/Vite）：解析投影、材料清单、派发/认领、进度看板、成员与权限 | 部署在**服务器**上，玩家用浏览器访问 |
| **`mod/`** | Minecraft **客户端**模组（Fabric 26.2 / Java 25）：左上「我的备货任务」HUD、任意容器一键入库、心跳上报 | 每个**玩家**装在自己游戏里 |
| **`图标库/`** | 方块/物品图标库生成器：顺着资源包真实解析链导出「id → 图标 + 中英文名」 | 本地生成，产物供网站使用 |
| `任务书/` | 两份开发任务书（含冻结的接口契约） | 文档 |
| `_verify/` | 独立验收脚本（契约/并发/权限/跨端联调）与验收证据 `evidence.md` | 文档与工具 |
| `analysis/` | 视频逐帧解析报告（含界面截图放大图） | 文档 |

**两端不共享代码**（一边 TS、一边 Java），靠 HTTP 契约连接，所以推荐放同一个仓库：改接口必须同时改两端。

---

## 快速开始

### 网站

```bash
cd web
npm install                 # 若 better-sqlite3 预编译包拉取失败，见下方 FAQ
npm run build               # 产出 dist/（生产用静态产物）
DSH_WEB_NO_VITE=1 HOST=127.0.0.1 PORT=8787 SESSION_TTL_MINUTES=525600 npm start
# 打开 http://127.0.0.1:8787
```

首次访问是登录页：配置了 `MS_CLIENT_ID` 可用「微软正版登录」；否则用「游戏内配对码」
（网页领一个码 → 游戏里 `/stockup bind <码>` → 网页自动登录）。
**第一个登录的人自动成为管理员**，也可用 `ADMIN_UUIDS` 指定。

### 模组

**给玩家：直接下载现成的 jar**（不用自己编译）

> 当前最新客户端版本是 **2.0.9**（`stockup-2.0.9.jar`）；`mod/` 目录仍保留旧的 1.3.x 源码，2.0.9 的源码快照随 Release 附在 `stockup-2.0.9-sources.jar`。本版修复跨维度时反复提示「旧会话已关闭」的问题。xty

👉 <https://github.com/hutaodog/stockup/releases/latest>

下载 `stockup-2.0.9.jar` 丢进 `.minecraft/mods/` 即可（环境要求：Minecraft **26.2** + Fabric Loader ≥ 0.19.5 + Fabric API + Java 25）。

**自己编译**：

```bash
cd mod
./gradlew build             # 需要 JDK 25；产物 build/libs/stockup-1.0.0.jar
```

> ⚠️ 本仓库的 Gradle wrapper 指向本机已有的发行包（`distributionUrl=file:///F:/gradle-home/dist/gradle-9.7.1-bin.zip`，为了绕开慢网络）。
> 换机器/CI 上构建时，把它改回官方地址即可：`distributionUrl=https\://services.gradle.org/distributions/gradle-9.7.1-bin.zip`

把 jar 放进玩家 `.minecraft/mods/`，首启会生成 `config/stockup.json`：

```json
{ "baseUrl": "http://你的域名或IP", "token": "服务端 data/bridge-token.txt 里的那串" }
```

游戏内命令：

```
/stockup bind <配对码>      # 把网页会话绑到你的游戏 UUID
/stockup status            # 查连接地址/令牌/UUID/上次握手/配对状态
/stockup url <地址>         # 改服务端地址（写回配置）
/stockup token <令牌>       # 改共享令牌（写回配置）
```

F6 开关左上角 HUD；打开任意原版容器（木桶/箱子/大箱子/陷阱箱/潜影盒/漏斗/发射器/投掷器/熔炉/烟熏炉/高炉/酿造台）时顶部出现【开始入库】。

### 图标库（仓库里不含图标本体）

图标是 **Mojang 版权素材**，因此不随仓库分发。克隆后自行从本机 Minecraft 客户端生成：

```bash
cd 图标库
node build.mjs              # 自动挑 26.x Fabric 实例；也可 --jar=<客户端jar路径>
cd ../web
npm run sync-icons          # 同步到 web/public/icons 并生成清单
npm run build
```

生成器会顺着 `assets/minecraft/items/*.json`（新版物品模型定义）与 `blockstates/*.json` → `models/*` → `textures` 解析，
并处理灰度遮罩染色（树叶/草/水）、旧版本 id 别名（如 1.21 的 `chain` → 26.2 的 `iron_chain`）。

---

## 接口契约（两端共享，改动需同步）

模组端所有请求带 `X-Bridge-Token`（服务端 `web/data/bridge-token.txt`）：

| 方法 | 路径 | 用途 |
|---|---|---|
| POST | `/api/v1/handshake` | 上报在线（每 5 秒心跳），返回绑定状态 |
| GET | `/api/v1/tasks?playerUuid=` | 拉取**当前项目**里该玩家的备货任务（HUD 数据源） |
| POST | `/api/v1/ingest` | 上报容器完整内容；服务端按 `(玩家,维度,容器坐标,材料)` 记历史最大值、只计增量 |
| POST | `/api/v1/prepare` | 上报"已备"数量 |
| POST | `/api/v1/pair` | 用网页发的配对码换取身份绑定 |
| GET | `/api/health` | 健康检查 |

> ⚠️ **`generatedAt` 的类型（踩过的坑）**：服务端返回的是 **ISO 8601 字符串**（如 `"2026-10-20T12:24:20.064Z"`），
> 不是数字。客户端必须**同时接受字符串与数字**（数字按 epoch 毫秒处理），解析不了就退化成 0 且**不许抛异常**。
> v1.0.0 按数字解析 → 任务列表永远空、异常还把桥接线程打死（HUD 不再刷新）；v1.0.1 已修。

网页侧另有 `/api/console/*`（会话登录 + 角色权限）与 `/api/auth/microsoft/*`（可选的正版登录）。
完整清单见 `web/API.md`。

---

## 部署

- **完整运维手册**：`部署到服务器.md`（目录/依赖、systemd、nginx、首个管理员、玩家配置、自查清单、故障对照）
- nginx 样例：`web/deploy/nginx.conf.example`（HTTPS）与 `web/deploy/nginx-http.conf.example`（纯 HTTP）
- 可选开启微软正版登录：`微软登录注册步骤.md`

---

## FAQ

**`npm install` 时 better-sqlite3 编译失败？**
预编译包从 GitHub 拉取被网络挡住时会回落到 node-gyp。绕过方式：

```bash
npm install --ignore-scripts
# 再从镜像取对应平台的预编译包（Windows/Node22 示例）：
#   https://registry.npmmirror.com/-/binary/better-sqlite3/v11.10.0/better-sqlite3-v11.10.0-node-v127-win32-x64.tar.gz
# 解压后把 build/Release/better_sqlite3.node 放进 node_modules/better-sqlite3/build/Release/
```

**页面很慢？** 没设 `DSH_WEB_NO_VITE=1`，走了 Vite 开发中间件（图标两千多个文件会显著拖慢）。

**游戏里 HUD 不显示任务？** ① 网页与模组的 UUID 是否同一个（`/stockup status` 对比网页右上角）；② 只显示**当前项目**里你认领过的材料；③ 检查 `baseUrl`/`token`。

**`npm test`（网页端）在别的机器上失败？** 正常 —— 其中一部分用例为了"打真文件"而依赖**本机的真实投影**（如 `F:\ddddddd\单输出12gt.litematic`）和 `F:\电影\新年建筑群\新年建筑群.litematic` 等绝对路径，
这些测试文件不随仓库分发（版权与体积原因）。要跑全绿，把对应的 `.litematic` 放到相同路径，或自行改掉用例里的路径。
模组端的 84 个用例是自包含的（网络用 `com.sun.net.httpserver` 打桩），任何机器上都能跑。

**图标没显示？** 仓库不含图标（Mojang 版权）。先在**装了 Minecraft 客户端**的机器上生成：`cd 图标库 && node build.mjs` → `cd ../web && npm run sync-icons` → `npm run build`。

---

## 版权说明

- 本项目代码由使用者与 AI 协作完成，可自行取用。
- `图标库/icons/` 与 `web/public/icons/` 中的贴图**版权属 Mojang Studios**，仅供本地使用，**不得随仓库或成品分发**（因此已从版本控制排除）。
- Minecraft 是 Mojang Studios 的商标；本项目与其无隶属关系。