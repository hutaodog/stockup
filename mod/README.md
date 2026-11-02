# Stockup Bridge（备货 HUD + 任意容器一键入库 + 备货任务大图 + 配对码绑定）

Minecraft **26.2** 纯客户端 Fabric 模组，对接网页端「方块清单」的桥接接口。

## 功能

* **左上「我的备货任务」HUD**（`Ctrl+F10` 开关，1.3.0 卡片式重做）：圆角半透明深色面板 + 1px 描边；
  标题栏 = 迷你图标 +「我的备货任务」+ 状态徽标（已配对绿点 / 未配对灰点）+ 右侧 `N/M 完成`；
  标题栏下 3px 总体进度条（蓝→绿渐变）；行 = 图标 + 中文名 + 第二行 `已有 x / y`（灰）+
  右侧琥珀胶囊 `缺 z`（完成换绿色 ✓）+ 完成行淡绿底与左侧绿条 + 超额 `+N` + 行间分隔线；
  超出显示时底部「还有 N 项…」；空态居中两行（第二行显示**你实际设的**大图快捷键）。
  列的宽度按最长材料名自适应（120–156，最多 3 列），支持**紧凑模式**（行高 18→14）。
* **任意容器一键入库**：木桶 / 箱子 / 大箱子（54 格）/ 陷阱箱 / 潜影盒 / 漏斗 / 发射器 / 投掷器 /
  熔炉 / 烟熏炉 / 高炉 / 酿造台，容器界面顶部【开始入库】→ 扫描**当前全部内容**（含潜影盒内容物）
  → `POST /api/v1/ingest` → 【完成入库】+「完成入库OK」。石头等非容器不出按钮。
  1.0.3 起有防连点：在途 1.5 秒内按钮置灰显示「正在入库…」，内容没变直接提示「内容未变化，无需重复入库」。
* **备货任务大图**（`Ctrl+G` 或 `/stockup menu`）：标题区（连接/配对/最后刷新 + 刷新/设置/关闭）、
  筛选页签（全部/未完成/已完成，带条数）、排序切换（按缺少量 / 按名称）、
  列表（图标 + 名称 + 已有/需 + 进度条 + 缺/✓ + 超额标记 + 网页待确认）、滚轮滚动、
  选中一行后「上报已备 +1 / +1 组(64) / 自定义 / 一键报满本页」→ `POST /api/v1/prepare`。
  `Esc` 或 `Ctrl+G` 关闭，`R` 刷新。
* **设置界面**（`Ctrl+F9` / 大图「设置」/ ModMenu 齿轮，1.3.0 分四页）：
  **外观**（HUD 显示、透明度 5% 步进、缩放 0.1× 步进、每列行数、**紧凑模式**、背景板、排序）、
  **快捷键**（三行 + 捕获 + 冲突提示）、**连接与配对**（只读，token 掩码显示，含「立即重连」「打开任务大图」）、
  **关于**（版本 / 模组 id / 项目主页 / 快捷键速查）。改完即时生效并写回配置文件。
* **心跳**：每 5 秒 `POST /api/v1/handshake` + `GET /api/v1/tasks` 刷 HUD；断线退避重试 3 次后进内存队列，
  恢复后按序补发；任何刷新异常都不会打死桥接线程（失败日志限流）。

## 配置文件

位置：`<gameDir>/config/stockup.json`（**首次启动自动创建**）：

```json
{
  "_comment": "备货模组连接配置：……（改完保存即可）",
  "baseUrl": "http://127.0.0.1:8787",
  "token": "",
  "playerName": "",
  "hud": { "visible": true, "opacity": 0.85, "scale": 1.0, "maxRows": 8,
           "showBackground": true, "sort": "missingDesc", "compact": false,
           "offsetX": 4, "offsetY": 4 },
  "keys": { "openBoard": "ctrl+f7", "openSettings": "ctrl+f9", "toggleHud": "ctrl+f10" }
}
```

**读取优先级（逐字段独立回退）**：

1. 配置文件 `config/stockup.json`（非空值）
2. 环境变量 `STOCKUP_BASE_URL` / `STOCKUP_TOKEN`
3. 旧的本地 token 文件（`web/data/bridge-token.txt`，兼容保留）
4. 默认值：`baseUrl` 回落 `http://127.0.0.1:8787`；`token` 末位兜底为空串（用空 token 重试，服务端会回 401）

> 注意：模板里 `baseUrl` 写的是默认值（非空），按"配置文件优先"它会盖过 `STOCKUP_BASE_URL`；
> 想让环境变量生效，把文件里的 `baseUrl` 置空，或游戏内用 `/stockup url <地址>` 直接改。
> 配置文件损坏（非法 JSON）不会崩，整份当没读到，继续走环境变量/默认值。

### HUD 设置（1.1.0）

`hud` 子对象就是设置界面改的东西，改完即时生效并写回：

* `opacity` 0–1（5% 步进）、`scale` 0.5–2.0（0.1× 步进，锚点固定左上并自动收紧不出屏）、
  `maxRows` ∈ {8,12,16}（每列行数）、`showBackground` 背景板开关、`sort` = `missingDesc` / `name`。
* **旧配置没有 `hud` 字段 → 自动补默认值，不算损坏文件**；`hud` 里多字段/字符串数字/越界值都容错并 clamp。

### 快捷键（1.2.0）

```json
"keys": { "openBoard": "ctrl+f7", "openSettings": "ctrl+f9", "toggleHud": "ctrl+f10" }
```

* 字符串格式 `[ctrl+][alt+][shift+]<键>`，键用短名（`f7`、`x`、`semicolon`）。
* **旧配置没有 `keys` 段 → 自动补默认值，不算损坏文件**；某一行缺失/写坏只回退那一行。
* 默认值换了 F 区是因为实测整合里 `G` / `H` 被语音聊天、耐久显示等模组占用；
  1.0.x/1.1.0 的旧默认（`G` / `H` / `5`）会被自动迁移，**玩家手动改过的键保留不动**。

## 游戏内命令与快捷键

| 命令 / 快捷键 | 作用 |
|---|---|
| `Ctrl+F7` / `/stockup menu` | 打开/关闭「备货任务大图」 |
| `Ctrl+F9` | 打开「备货清单设置」（也能从大图里点「设置」、或用 ModMenu 的齿轮进） |
| `Ctrl+F10` | 隐藏/显示 HUD（等价于设置里的 HUD 显示开关，会持久化） |
| `/stockup status` | 连接地址（含来源）、令牌状态、UUID 与名字、上次握手、配对状态、进度摘要 |
| `/stockup bind <配对码>` | 用网页上领的配对码绑定账号（`POST /api/v1/pair`） |
| `/stockup url <baseUrl>` | 改网站地址并写回 `config/stockup.json`（立刻生效，会话重建） |
| `/stockup token <令牌>` | 改桥接令牌并写回 `config/stockup.json` |
| `/stockup` / `/stockup help` | 帮助 |

三个快捷键都注册在「控制 → 备货清单」里，玩家也能在**模组设置界面**里点按钮重新捕获
（支持 Ctrl/Alt/Shift + 任意键，Esc 取消，改完立即生效并写回配置）。
vanilla 的按键绑定只存单键，所以修饰键前缀由模组在运行时判定。

**配对状态**只认最近一次 `handshake` 响应的 `bound`：`bound=true` 才显示「已配对」；
`bound=false` 显示「未配对：网页领码后 /stockup bind <码>」；连不上 / 401 / 没握手过显示「未配对·未连接」。
配置文件里的 `playerName` 只用于显示，**不参与配对判断**。

**ModMenu（可选）**：装了 ModMenu 就能在模组列表点齿轮打开设置；没装也完全不影响，
`fabric.mod.json` 里只在 `entrypoints.modmenu` + `suggests` 声明，没有写进 `depends`。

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

* `generatedAt`：**ISO 8601 字符串**、数字、数字字符串都吃；解析不了按 `0`，打一条 debug，**绝不抛异常**。
* `tasks[]` 里数字字段数字或数字字符串均可；`done` 缺省 false；`nameZh` 允许缺失（回退 `materialId`）。
* `tasks` 缺失 / 不是数组 → 当空列表；单条任务坏数据（缺 `materialId`）→ 跳过这一条。
* 任何刷新异常都**不会打死桥接线程**：每轮每个阶段各自兜住 `Throwable`，失败只记一条限流 warn。

## 分层

* `src/main/java/com/example/stockup/core/`：**纯 Java、不 import 任何 Minecraft 类**，因此能被 JUnit 直接测。
  JSON 手写、契约 DTO、HTTP 客户端、退避重试队列、容器扫描、HUD 模型、大图模型、设置与 clamp、键位规则、命令解析。
* `src/client/java/com/example/stockup/client/`：MC 侧只做渲染与输入（HUD、大图 Screen、设置 Screen、键位注册、
  容器按钮与检索面板），界面文案与判定全部取自 core。

## 更新日志

* **1.3.1** — HUD 位置可拖拽：`hud.offsetX/offsetY`（默认 4,4，按缩放后尺寸自动夹在屏幕内，屏幕/缩放变化后重新夹）；设置「外观」页新增 `HUD 位置 (x, y)` + 「调整位置…」→ 专门的 `HudPositionScreen`（压暗背景、实时画真实 HUD、高亮描边 + 四角把手、左键拖动、确认/重置默认/取消、Esc 取消还原）。位置换算与草稿状态全在 core（`HudLayout` / `HudPositionDraft`），可单测。
* **1.3.0** — ① HUD 卡片式重做（圆角面板 + 标题栏 + 渐变进度条 + 琥珀胶囊「缺 z」+ 完成行淡绿 + 分隔线 + 「还有 N 项…」+ 空态），新增**紧凑模式** `hud.compact`；② 设置界面改**四个标签页**（外观 / 快捷键 / 连接与配对 / 关于），连接页 token 掩码 + 「立即重连」；③ 打包新图标（256×256 / 7,772 B）。几何与文案逻辑全在 core 的 `HudLayout`，可单测。
* **1.2.0** — ① 修「没绑定却显示已配对」：配对状态只认最近一次 `handshake` 的 `bound`，配置里的 `playerName` 只作展示；
  ② 默认快捷键换成实测空闲的 F 区（`Ctrl+F7` 大图 / `Ctrl+F9` 设置 / `Ctrl+F10` HUD），旧默认自动迁移、玩家手改的保留；
  ③ 新增 ModMenu 可选集成 + 设置界面「快捷键」区（捕获 Ctrl/Alt/Shift + 任意键、冲突提示、立即生效并写回 `keys` 段）。
* **1.1.0** — 新增 `Ctrl+G`「备货任务大图」、`Ctrl+H` 开关 HUD、设置界面（HUD 显示/透明度/缩放/行数/背景板/排序，
  即时生效 + 持久化到 `config/stockup.json` 的 `hud` 段）、`/stockup menu`；
  修掉 1.0.x 的 HUD 快捷键 `5` 撞快捷栏第 5 格（自动迁移成 `Ctrl+H`）。
* **1.0.3** — ① 入库防连点（1.5 秒冷却窗 + 在途按钮置灰「正在入库…」+ 内容未变化跳过 + 失败提示可重试）；
  ② 撤掉 1.0.2 的显示截断：`已有` 显示真实 `delivered`，超额跟「（超额 N）」。
* **1.0.2** — 修 HUD 显示口径：完成行统一 `已有 {delivered} / {need}`（不再用 `confirmed` 当主显示）；
  `confirmed < need` 时行尾「（网页待确认）」；`confirmed` 信息挪到 `/stockup status` 的「进度」行。
* **1.0.1** — 修两个实机 bug：`generatedAt` 是 ISO 字符串导致 `tasks` 解析抛异常（任务永远为空）；
  一次异常把桥接线程打死、之后不再刷新（响应宽容解析 + 轮询全程 `try/catch(Throwable)` + 失败日志限流）。
* **1.0.0** — 备货 HUD、任意容器一键入库、心跳上报、可配置连接、配对码绑定。

## 构建与测试

```powershell
$env:JAVA_HOME="C:\Program Files\Java\jdk-25"
$env:GRADLE_USER_HOME="F:\gradle-home"; $env:TEMP="F:\tmp"; $env:TMP="F:\tmp"
.\gradlew.bat build   # 出 build\libs\stockup-1.3.1.jar
.\gradlew.bat test    # JUnit 5（170 例），契约用 com.sun.net.httpserver 真打桩
```

## License

This template is available under the CC0 license. Feel free to learn from it and incorporate it in your own projects.
