# Stockup Bridge（备货 HUD + 任意容器一键入库 + 配对码绑定）

Minecraft **26.2** 纯客户端 Fabric 模组，对接网页端「方块清单」的本地/远程桥接接口。

## 功能

* **左上「我的备货任务」HUD**（F6 开关）：3 列 × 8 行，表头 + 右上计数器；每行 = 图标 + 中文名 /
  「已有 x / y」/ 右侧橙色「缺 z」；完成行整行绿底 + 左侧绿条，文案变「网站已确认 x / y」+「✓ 已完成」；
  按缺降序、完成项沉底。配对成功后表头旁显示「已配对」。
* **任意容器一键入库**：打开木桶 / 箱子 / 大箱子（54 格）/ 陷阱箱 / 潜影盒 / 漏斗 / 发射器 / 投掷器 /
  熔炉 / 烟熏炉 / 高炉 / 酿造台时，容器界面顶部出现【开始入库】→ 扫描容器**当前全部内容**（含潜影盒内容物）
  → `POST /api/v1/ingest` → 成功后按钮变【完成入库】并在聊天栏提示「完成入库OK」。石头等非容器不出按钮。
* **左侧只读检索面板**：分类按钮（红石 / 工具 / 战斗 / 食物 / 材料 / 杂项 / 全部）+ 物品网格 +
  底部「&lt;分类&gt; 已用 / 已扫容器总容量」（1 格 = 64 个，27 格 = 1728）。
* **心跳**：每 5 秒 `POST /api/v1/handshake` + `GET /api/v1/tasks` 刷新 HUD；断线退避重试 3 次后进内存队列，
  恢复后按序补发。

## 配置文件

位置：`<gameDir>/config/stockup.json`（**首次启动自动创建**）：

```json
{
  "_comment": "备货模组连接配置：baseUrl=网站地址（外网玩家填服务器地址，如 http://你的域名:8787）；token=管理员分发的桥接令牌；playerName=配对成功后自动记录。改完保存即可，游戏内也能用 /stockup url <地址>、/stockup token <令牌> 修改。baseUrl 留空则回退环境变量 STOCKUP_BASE_URL，再回退默认 http://127.0.0.1:8787。",
  "baseUrl": "http://127.0.0.1:8787",
  "token": "",
  "playerName": ""
}
```

**读取优先级（逐字段独立回退）**：

1. 配置文件 `config/stockup.json`（非空值）
2. 环境变量 `STOCKUP_BASE_URL` / `STOCKUP_TOKEN`
3. 旧的本地 token 文件（`web/data/bridge-token.txt`，兼容保留）
4. 默认值：`baseUrl` 回落 `http://127.0.0.1:8787`；`token` 末位兜底为空串（用空 token 重试，服务端会回 401）

> 注意：模板里 `baseUrl` 写的是默认值（非空），按"配置文件优先"它会盖过 `STOCKUP_BASE_URL`；
> 想让环境变量生效，把文件里的 `baseUrl` 置空，或游戏内用 `/stockup url <地址>` 直接改。
> `token` 模板默认空串，所以环境变量 / 旧 token 文件能正常接管。
> 配置文件损坏（非法 JSON）不会崩，整份当没读到，继续走环境变量/默认值。

## 游戏内命令

| 命令 | 作用 |
|---|---|
| `/stockup status` | 显示连接地址（含来源）、令牌是否已配、当前 UUID 与名字、上次握手结果、配对状态 |
| `/stockup bind <配对码>` | 用网页上领的配对码绑定账号（`POST /api/v1/pair`，body `{code,playerUuid,playerName}`） |
| `/stockup url <baseUrl>` | 改网站地址并写回 `config/stockup.json`（立刻生效，会话重建） |
| `/stockup token <令牌>` | 改桥接令牌并写回 `config/stockup.json` |
| `/stockup` / `/stockup help` | 帮助 |

配对结果提示：成功「配对成功：&lt;名字&gt;，之后网页的认领会同步到你的 HUD」；
`404 / code_not_found` → 「配对码无效或已过期（网页上重新领一个）」；其它错误原样显示服务端 `error`。

## 桥接契约（冻结，字段名不许改）

鉴权头 `X-Bridge-Token`，端口 8787（默认）。

* `POST /api/v1/handshake` `{playerUuid, playerName, mcVersion, modVersion}` → `{ok, bound, playerName}`
* `GET  /api/v1/tasks?playerUuid=` → `{generatedAt, tasks:[{materialId, nameZh, need, prepared, delivered, confirmed, box, stack, item, done}]}`
* `POST /api/v1/ingest` `{playerUuid, dimension, containerPos:[x,y,z], containerType, clientSeq, items:[{materialId, count}]}` → `{ok, accepted:[{materialId, accepted, totalDelivered}], rejected:[{materialId, reason}]}`
* `POST /api/v1/prepare` `{playerUuid, materialId, prepared}` → `{ok, prepared}`
* `GET  /api/health` → `{ok, version}`
* `POST /api/v1/pair` `{code, playerUuid, playerName}` → `{ok, bound, playerName}`（404 时 `{ok:false,error}`）

### 响应侧的宽容约定（1.0.1 起）

冻结契约只固定了**字段名**，没固定**类型**，所以模组对响应是宽容的、对请求仍是逐字严格的：

* `generatedAt`：**ISO 8601 字符串**（`"2026-10-20T12:24:20.064Z"`）、数字、数字字符串都吃；解析不了按 `0`，打一条 debug，**绝不抛异常**。
* `tasks[]` 里 `need/prepared/delivered/confirmed/box/stack/item` 数字或数字字符串均可；`done` 缺省 false；`nameZh` 允许缺失（回退 `materialId`）。
* `tasks` 缺失 / 不是数组 → 当空列表；单条任务坏数据（缺 `materialId`）→ 跳过这一条，不影响其它任务。
* 任何刷新异常都**不会打死桥接线程**：每轮每个阶段各自兜住 `Throwable`，失败只记一条限流 warn，下一轮照常重试。

## 更新日志

* **1.0.3** — ① 入库防连点：点击后 1.5 秒冷却窗 + 在途期间按钮置灰显示「正在入库…」，冷却窗内点击直接忽略；扫描内容与上次成功上报的指纹完全相同则不重复提交（提示「内容未变化，无需重复入库」）；失败有明确失败提示且不更新指纹（可重试）。② 撤掉 1.0.2 的显示截断：`已有` 一律显示服务端真实 `delivered`，`delivered > need` 时行尾加暗绿「（超额 N）」，多备的货看得见。
* **1.0.2** — 修 HUD 显示口径：完成行第二行统一显示 `已有 {delivered} / {need}`（以前显示 `网站已确认 {confirmed}`，玩家没报"已备"时恒为 0，出现「网站已确认 0 / 314 + ✓ 已完成」的误读）；`confirmed < need` 时行尾加暗黄小字「（网页待确认）」；`confirmed` 信息挪到 `/stockup status` 的「进度」行。
* **1.0.1** — 修两个实机 bug：① `generatedAt` 是 ISO 字符串导致 `tasks` 解析抛异常（任务永远为空）；② 一次异常把 `stockup-bridge` 线程打死、之后不再刷新。响应侧改为宽容解析 + 轮询全程 `try/catch(Throwable)` + 失败日志限流。
* **1.0.0** — 备货 HUD、任意容器一键入库、心跳上报、可配置连接（`config/stockup.json`）、配对码绑定 `/stockup bind`。

## 构建与测试

```powershell
$env:JAVA_HOME="C:\Program Files\Java\jdk-25"
$env:GRADLE_USER_HOME="F:\gradle-home"; $env:TEMP="F:\tmp"; $env:TMP="F:\tmp"
.\gradlew.bat build   # 出 build\libs\stockup-1.0.3.jar
.\gradlew.bat test    # JUnit 5（107 例），契约用 com.sun.net.httpserver 真打桩
```

## License

This template is available under the CC0 license. Feel free to learn from it and incorporate it in your own projects.
