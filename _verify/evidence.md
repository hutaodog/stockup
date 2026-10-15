# 验收证据（滚动更新）

## 2026-10-14 22:5x — 图标/名字修正 + 身份绑定（用户反馈驱动）

### A. 名字与缩略图（用户指出"有些物品名字和缩略图不对"）
- **名字**：44 条材料显示英文 id（`amethyst_cluster`/`shulker_box`/`bubble_column`/`iron_trapdoor`/`oak_wall_sign`…）。根因是服务端 `shared/materials.ts` 手工映射表不全，而**图标库里有全量中文名**。
  修法：`loadLibraryNames()` 让服务端优先用 `public/icons/index.json` 的 1729 条中文名；启动时 `backfillMaterialNames()` 幂等回填历史数据。
  **实测：351 行材料、157 个唯一 id → 全部为中文名**（原 44 条英文）。
- **图标**：26.2 里树叶/草/藤蔓/睡莲/水等贴图是**灰度遮罩**（游戏按群系染色），直接抽出来是灰的。
  修法：新增 `图标库/tints.json`（默认染色表）+ `overrides.json`（贴图覆盖表），构建器用 ffmpeg 给 101 个图标上色。
  实测修复：`water/bubble_column` → RGB(43,80,160) 蓝；`oak_leaves` → 绿；`short_grass` → 绿；`white_banner/white_wall_banner` → 白色旗帜（名字也对）；16 色旗帜全部带色。`grass_block`/`sugar_cane` 本来有颜色，已从染色表移除避免二次上色。
  名称变体回退（`white_wall_banner` → `white_banner` 取名字）也已加入。
- 回归：`npm run build` 通过、`npm test` 65/65。

### B. 身份绑定（用户问"认领完会不会同步到 HUD"）
**发现真 bug**：前端身份是**写死的假 UUID**（`00000000-…-0001`），而模组上报的是游戏内真实 UUID，两边永不相交 → 网页认领**根本不会**出现在 HUD 上。
修法（正版/离线账号通用，无需第三方登录）：
1. 服务端新增 `GET /api/console/online`（列出 90 秒内 handshake 过的真实客户端）与 `POST /api/console/session/bind`（绑定并校验该 UUID 确实见过）。
2. 前端新增 `src/web/identity.ts`（localStorage 持久化 + 订阅），`CURRENT_USER` 改为**动态代理**到绑定身份（旧代码零改动即生效）。
3. App 顶部新增绑定横幅：未绑定时列出在线客户端，一键「这就是我」；也支持手填 UUID（离线账号）。

**端到端实测**（`_verify` 脚本，非推断）：
```
handshake(真实UUID) → /api/console/online 出现该玩家 → bind 200
→ 认领 64 个白色染色玻璃 accepted=64 remaining=1678
→ 模组 GET /api/v1/tasks?playerUuid=… 拉到 1 条：need=64 nameZh=白色染色玻璃
→ ingest 后 delivered=64（HUD 进度会动）
→ 反证：旧写死 UUID 仍有 6 条陈旧任务，证明改前确实不通
```

## 2026-10-14 22:1x — 独立图标库建成（用户要求：所有方块/物品 + 对应名称）

用户要求单独建一个放**全部方块与物品图标、且都带名称**的库，保证"不同投影、不同方块出来时都有图标"。

**产物 `F:\xiangmu\mod\图标库\`**
| 文件 | 内容 |
|---|---|
| `icons/item/<id>.png` | **1573 张**（1536 物品 + 别名补齐） |
| `icons/block/<id>.png` | **1236 张**（1195 方块 + 别名补齐） |
| `index.json` (706KB) | `{meta, entries:[{id,type,en,zh,langKey,icon,source,aliasOf?}]}` |
| `names.csv` (339KB) | 同数据的表格版（UTF-8 BOM，Excel 直开） |
| `aliases.json` | 旧版本 id → 新版本 id 别名表（可手加后重跑） |
| `unresolved.json` | 唯一未解析项：`air / cave_air / void_air`（本就不是材料） |
| `build.mjs` | 生成器，可 `--jar=` 换版本、`--out=` 换目录 |

**关键点**：不是按贴图文件名猜，而是走**资源包真实解析链**——物品 `assets/minecraft/items/<id>.json`（26.x 新版物品模型定义）→ `models/*` → `textures`；方块 `blockstates/<id>.json` → `models/block/*` → `textures`。途中解决三类坑：① 贴图值可能是对象 `{"sprite": "..."}`；② 父模型里的 `#引用`（如 `#wall`）需解开，否则会去找不存在的 `#wall.png`；③ 物品模型的 `condition` 类型（弓/罗盘/鞘翅）键是 `on_true/on_false`。特殊渲染（箱子）走 `entity/chest/*`。中文名取自本机 `assets/.../lang/zh_cn.json`，英文取自 jar 内 `en_us.json`。

**别名机制（应答"不同投影"）**：老投影带的是当年的 id —— 实测当前库里 `minecraft:chain`（1.21 时代）在 26.2 已拆成 `iron_chain`，构建器按 `aliases.json` 自动补出图标与名称（共 78 条别名生效，如 `fence → oak_fence`「橡木栅栏」）。

**验证**
- 全量覆盖：物品 1536/1537、方块 1195/1198，未解析的只有 `air/cave_air/void_air`。
- 真实语料：**全部 6 个已导入项目的 157 个唯一材料 id → 157/157 命中**（`_verify\check_icons_all.mts`，用真解析器跑真 index.json）。
- 网页端已接入：`web\scripts\sync-icons.mjs`（`npm run sync-icons`）把库同步到 `web\public\icons\` + 生成 111KB 清单（含 1729 条中文名）；`icons.ts` 改为**按 id 直取**，旧兜底链保留；`BlockIcon` 用真实贴图。
- 回归：`npm run build` 通过、`npm test` 仍 **65/65**；HTTP 实测 `/icons/index.json` 200(111KB)、`chain/hopper/black_stained_glass/diamond_sword/gold_block` 均 200 且 PNG 魔数正确。

## 2026-10-14 21:4x — 追加需求：方块图标改成真实贴图（用户要求"跟原视频一样"）

用户反馈网页端材料卡片用的是「色块 + 中文首字」占位图标，要求换成**对应的真实方块图标**。

**做法**：从用户本机的 Minecraft 26.2 客户端 jar（`D:\.minecraft\versions\26.2-Fabric主版本\26.2-Fabric主版本.jar`）抽取贴图 → `web\public\icons\`（block 1269 张 / item 796 张 / chest 22 张，共 2087 张，**0.48 MB**），前端按兜底链解析；纯本地、不联网、不依赖第三方 CDN。
- 抽取脚本 `web\scripts\fetch-icons.mjs`（`npm run icons`，可用 `--jar=` 或 `MC_JAR` 指定版本；自动挑选 26.x/Fabric 实例，避开整合包 jar）。
- 解析器 `web\src\web\icons.ts`：`item → block → _side/_top/_front/_still/_outside → 去后缀重试 → 别名表`，另含**箱子类走方块实体贴图**（`entity/chest/normal|trapped|ender`）。
- `BlockIcon` 改为 `<img>`（`image-rendering: pixelated`），解析不到才退回原来的色块兜底；`main.tsx` 先 `loadIcons()` 再渲染。

**验证**
- 覆盖率：当前项目 62 种材料 **62/62 全部解析到真实贴图**（脚本 `_verify\check_icons.mts`，用真实 index.json 跑真解析器）。修前是 58/62，缺的 4 条正是 `chest / ender_chest`（贴图在 `entity/chest/`）与 `smooth_quartz_stairs|slab`（实际用 `quartz_block_bottom`）。
- 贴图正确性：直接读像素均值确认非灰度蒙版——金块 `(252,219,67)`、蓝冰 `(116,168,254)`、岩浆 `(213,88,17)`、黏液块 `(111,191,91)`、沙子 `(219,206,162)`、海晶灯 `(191,211,202)`、漏斗 `(41,42,41)`、黑曜石 `(16,11,25)`。
- 回归：`npm run build` 通过（dist 内含 2087 个图标文件）；`npm test` 仍 **65/65**；HTTP 实测 `/icons/index.json` 200(39KB)、`/icons/item/hopper.png` 200 且 PNG 魔数正确。
- 游戏内一侧无需改动：模组 HUD 走 `McSlots.iconFor(materialId)` + `g.item(...)`，本来就渲染真实物品图标。

**注**：贴图取自用户本机 Minecraft 安装，仅供本地使用；换版本重跑 `npm run icons -- --jar=<客户端jar>` 即可。此改动取代了原 `PROGRESS.md` 里 P11「不联网取材质贴图，用色块」的拍板。

## 2026-10-14 21:2x — 终验：两端全部通过（管理者独立复跑）

### 网页端「方块清单」
| 项 | 命令 | 结果 |
|---|---|---|
| 单测 | `npm test` | **65 / 65 通过**，skipped 0（4 个文件） |
| 生产构建 | `npm run build` | **通过**，产出 `dist/index.html` + `assets/`（JS 176KB / CSS 11KB / ClaimDrawer 懒加载 chunk） |
| 冻结契约明卷 | `node _verify/verify_web.mjs` | **27 / 27 通过** |
| 并发防超领明卷 | `node _verify/verify_concurrent.mjs` | **9 / 9 通过** |
| 暗卷 | `node _verify/verify_web_dark.mjs` | **10 / 10 通过** |
| 解析对拍 | 独立探针 + 服务端 | **7 / 7 投影**（含 3 个书里从未出现过的）非空气数/种类数与我的独立解析器**逐项一致**，越界索引 0 |
| 交付物 | — | 5 个页面（项目/材料/进度/成员/设置）+ 认领抽屉 + `API.md`(13.9KB) + `PROGRESS.md` |

关键实测数字：导入 `单输出12gt.litematic` → `materialCount=3212 / materialKinds=54 / selfCheck.ok=true / 38ms`；认领回来 `accepted:1000, remaining:207`（cap 1207 = ceil(965×1.25)）；`0盒15组40个 = 1000`（1盒=27组=1728）；入库 64→128 为增量、同 clientSeq 幂等、换容器独立计数累计 256；`confirmed = min(prepared, delivered, need)`；20 发并发共 4000 → 接受合计**正好 1212**、`taken===cap`、续领被拒 `exceeds_cap`。

### 模组端（MC **26.2** / Java 25）
| 项 | 命令 | 结果 |
|---|---|---|
| 单测 | `.\gradlew.bat test` | **58 / 58 通过**，skipped 0，errors 0 |
| 打包 | `.\gradlew.bat build` | **BUILD SUCCESSFUL**，`stockup-1.0.0.jar`（95,810 B）+ sources jar |
| 契约静态合规 | `_verify/verify_mod.ps1` | 5 路径 + `X-Bridge-Token` + 8787 ✅；20 个契约字段名一个不缺 ✅；容器 11 种方块 id ✅；大箱子 54 格 ✅；jar 无硬编码假数据 ✅ |
| jar 可加载性 | 解包核对 | `fabric.mod.json`: `id=stockup, environment=client, entrypoints.client=com.example.stockup.client.StockupClient`，**该类确实在 jar 内**；`depends: minecraft ~26.2 / java >=25 / fabricloader >=0.19.5` |
| MC 粘合层 | — | `StockupClient`(ClientTickEvents + ScreenEvents + F6)、`StockupHud`、`ContainerPanel`(【开始入库】按钮 + 只读检索面板)、`McSlots`、`VanillaContainers` |

### 未能验证的一项（环境所限，任务书已列为尽力而为）
**已部分关闭**：模组**确实在真实 MC 26.2 客户端里加载成功**——由管理者直接核对 `mod\run\logs\latest.log`（112 行）确认：
```
[21:21:26] Loading Minecraft 26.2 with Fabric Loader 0.19.5
[21:21:26] Loading 52 mods: … - stockup 1.0.0
[21:21:37] (stockup) 桥接配置 baseUrl=http://127.0.0.1:8787 tokenFile=F:\xiangmu\mod\web\data\bridge-token.txt tokenLoaded=true
[21:21:37] (stockup) 初始化完成：备货 HUD(F6) + 容器一键入库 + 5 秒心跳；显式容器类型 12 种
```
磁盘佐证：F: 可用空间 18.49GB → 17.97GB（≈459.9MB 客户端资源，与执行流自述一致）。
日志里 "FATAL/Crash/Exception" 命中 8 条，逐条核对后**无一是模组缺陷**：7 条是模组名 `fabric-crash-report-info-v1` 被 grep 误伤，1 条是离线启动无微软账号导致的 `InvalidCredentialsException: 401`（authlib 正常行为）。

**仍然未做的**：进世界后的**肉眼观感**——HUD 的排版细节、手点【开始入库】按钮的实际反馈。需要开存档/连服务器并人工点击，本会话做不到。代码层证据是完整的（对 26.2 编译通过、58 用例全绿含契约打桩逐字段断言、jar 入口类存在、真机初始化成功）。

### 期间抓到并修掉的实质缺陷（均由管理者独立复跑发现）
1. 网页端解析器 `require is not defined`（ESM 里用 require）——阻断级，会导致一行投影都读不出；
2. 模组 `fabric.mod.json` depends 仍是 `~1.21.4`/`>=21`——会导致 26.2 下拒绝加载；
3. 模组 `StoreIndex`/`ModSession` 容量口径（未按"格数×64"）与潜影盒内容物未计入——2 个用例暴露，已修；
4. 网页端设置接口未全量重算落库、成员角色回包缺字段、项目切换 current 标志——3 个用例暴露，已修；
5. 验收工具自身 3 处假阴性/错误假设（PS 5.1 不认 `.jar` 解压、容器判据过窄、跨容器计数判据与契约矛盾、明卷未显式激活项目）。

## 2026-10-14 21:0x–21:1x — 两端单测独立复跑（中途快照）

| 端 | 命令 | 用例 | 通过 | 失败 | skipped |
|---|---|---|---|---|---|
| 网页端 | `npm test` | 60 | 57 → 28（重构中） | 3 → 32（重构中） | 0 |
| 模组端 | `gradlew test` | 47 | 45 → 编译失败（改测试中） | 2 | 0 |

- 网页端曾出现 3 个稳定失败（设置改倍率后 prepared 未全量重算落库、成员角色回包字段缺失、项目切换 current 标志），随后执行流开始重构 `litematic.ts`/`index.ts`，`parse.test.ts` 全线转红——**属中途状态，不作为结论**。
- 模组端曾出现 2 个稳定失败：`ContainerScanTest 潜影盒内容物算入汇总`（expected 3 but was 2）、`StoreIndexTest 容量按格数×64 累加`（expected 3456 but was 192），随后执行流改测试文件导致 `compileTestJava` 失败——**同属中途状态**。
- 已向两条执行流下发时间盒与优先级：web 先让 `npm test` 全绿 → 立即做前端 5 页面（允许最简）→ `API.md`；mod 先修编译与 2 个失败 → 立即做 MC 粘合层（HUD + 容器入库按钮 + 心跳，检索面板可简化）。
- **已知缺口（截止本轮）**：`web\src` 下无任何 `.tsx`，`API.md` 未生成；`mod\src\client` 为空（MC 粘合层未开始）。

### 已最终确认、不受重构影响的验收结论
- 解析层 7/7 投影（含 3 个未公开投影）✅
- 冻结契约 26/26 ✅
- 并发防超领 9/9 ✅（20 发并发共 4000 → 接受合计正好 1212、taken===cap、续领被拒）
- 模组 26.2 构建 ✅、契约静态合规 19 项 ✅

## 2026-10-14 21:0x — 网页端 HTTP 服务：独立验收 35 项全绿（服务已在 127.0.0.1:8787 运行）

### A. 冻结契约明卷（`_verify\verify_web.mjs`）＝ 26 通过 / 0 失败
- `GET /api/health` 200 且 `{ok:true,version:"1.0.0"}`；只监听 127.0.0.1（netstat 实测）。
- **错 token → 401**（`/api/v1/ingest`）。
- `POST /api/v1/handshake` 200，返回 `{ok,bound:true,playerName}`。
- **导入真投影** `curl -F "file=@单输出12gt.litematic" /api/v1/projects` → `{ok:true, projectId, materialCount:3212, materialKinds:54, selfCheck:{ok:true}, parseMs:38}` —— 与我的独立解析器真值**逐项一致**。
- 项目列表 materialCount 一致。
- 认领 1000 个成功，`accepted:1000, remaining:207`（cap 1207 = ceil(965×1.25)，**×1.25 倍率生效**）。
- `/api/v1/tasks` 的 task **十个契约字段齐全**：`{materialId,nameZh:"白色染色玻璃",need:1000,prepared:0,delivered:0,confirmed:0,box:0,stack:15,item:40,done:false}`；`0盒15组40个 = 1000` → **盒/组/个换算（1盒=27组=1728个）正确**。
- **入库增量语义**：同容器 64 → 128，`delivered` 为 **128 而非 192**；响应 `accepted[].totalDelivered` 与账目一致；同 clientSeq 重投**幂等**；内容不变再投仍 128（历史最大值口径）；**换一个容器再报 128 → 累计 256**（不同容器=不同实物，符合契约）。
- `POST /api/v1/prepare` 后 `prepared=300`，`confirmed = min(prepared, delivered, need) = 256` —— **双端一致才确认**语义正确。

### B. 并发防超领明卷（`_verify\verify_concurrent.mjs`）＝ 9 通过 / 0 失败
- 全新导入 `仓库.litematic`（materialCount 5770，与我的真值一致）并激活；读到 `oak_planks` 的 `cap=1212`（=ceil(969×1.25)）。
- **20 发并发认领、合计请求 4000**（远超上限）→ 无任何 5xx/4xx，耗时 22ms，**接受合计正好 1212**，单发均未超额。
- 事后 `taken === cap === 1212`；再领 1 个被拒 `{"reason":"exceeds_cap"}`。**零超领、池子正好抽干。**

### C. 模组端明卷（`_verify\verify_mod.ps1`）＝ 16 通过 / 3 失败（失败项全是"测试还没写"）
- `gradlew build` ✅（MC **26.2** + Java 25，增量 11s），产出 `stockup-1.0.0.jar`。
- 契约 5 路径 + `X-Bridge-Token` + 8787 ✅；20 个契约字段名一个不缺 ✅。
- 容器覆盖 11 种方块 id ✅（含陷阱箱、16 色潜影盒、烟熏炉、高炉、酿造台、合成器）；大箱子 54 格 ✅；`Container` 泛化扫描 ✅。
- jar 内无硬编码假数据 ✅；mod id 与 jar 名一致 ✅；`fabric.mod.json` 的 `minecraft: ~26.2` / `java: >=25` ✅。
- ❌ 待补：`tests=0`、测试里没有 `HttpServer`、没有 `@Test` —— 等执行流写 JUnit。

### 本轮抓到的 bug（均已修）
1. **模组加载阻断**：`fabric.mod.json` 的 depends 仍是 `~1.21.4` / `>=21` → 已改 `~26.2` / `>=25`，并把这个检查加进 verify_mod.ps1 防回归。
2. 验收脚本自身两个假阴性：PS 5.1 `Expand-Archive` 不认 `.jar`（改走 `ZipFile`）；容器判据只认类名（放宽为方块 id 与 `Blocks.*` 两类写法都认）。
3. 我先前写的 `cross_end.mjs` 有一条判据与冻结契约矛盾（误以为"换容器不该重复计数"）→ 已按契约改为"不同容器独立计数"。

## 2026-10-14 19:2x — 网页端解析层：独立验证通过

**方式**：不采信执行者自述，由管理者用独立探针 `_verify\probe_their_parser.mts` 直接 import 他们的 `web\src\server\litematic.ts` 跑真实投影，与我的独立解析器真值对拍。

| 投影 | 我的真值(种类/方块) | 他们数出 | 越界 | 耗时 | 判定 |
|---|---|---|---|---|---|
| 单输出12gt.litematic | 54 / 3212 | 54 / 3212 | 0 | 18ms | PASS |
| 仓库.litematic | 52 / 5770 | 52 / 5770 | 0 | 14ms | PASS |
| 320刷铁鸡.litematic | 21 / 32156 | 21 / 32156 | 0 | 120ms | PASS |
| **推爆全树种最终版.litematic**（暗卷） | 57 / 5598 | 57 / 5598 | 0 | 19ms | PASS |
| **80W猪人塔收集.litematic**（暗卷） | 72 / 5435 | 72 / 5435 | 0 | 11ms | PASS |
| **130w交易所主世界端.litematic**（暗卷） | 62 / 6235 | 62 / 6235 | 0 | 32ms | PASS |
| 新年建筑群.litematic | 143 / 159319 | 143 / 159319 | 0 | 358ms | PASS |

`selfCheck()` 三项（非空气数 === Metadata.TotalBlocks、越界索引 === 0、材料计数合计 === 非空气数）全部 ok。
另外他们自己的 `scripts\probe.ts` 覆盖了任务书规定的全部 6 个投影，输出与我一致（含 130w交易所地狱端 42/2573、烟花机_水下版 34/3582）。

**期间抓到并已修复的阻断级 bug**：`src/server/litematic.ts` 在 ESM 工程里用 `require('node:module')` → `ReferenceError: require is not defined`，三个投影全解析不了。已推给执行流，改用 `prismarine-nbt` 自带的同步入口后修复，并改为 async API。

**尚未验证**（等交付）：HTTP 服务与页面、并发认领不超领、入库增量语义、`npm test` / `npm run build`、模组端 build/test。

## 2026-10-14 20:5x — 目标版本切换到 MC 26.2：构建验证通过

用户指定其当前版本为 **26.2**，模组端目标由 1.21.4 改为 26.2。

**依据（本机实测校准，参考工程 `F:\ddddddd\litestock26`——一个真实可用的 26.2 Fabric 模组）**
- Fabric 支持 26.2：loader `0.19.5`、fabric-api `0.161.0+26.2`；**26.x 无 yarn/intermediary**，MC jar 直接使用 Mojang 名。
- 配置要害四处：插件 id `net.fabricmc.fabric-loom`（非 `-remap`）、**不写 mappings**、依赖用 `implementation`（非 `modImplementation`）、Java 目标 **25**；关闭 Gradle 配置缓存。
- 复用本机已有 26.2 Loom 缓存 `F:\ddddddd\lshome\caches\fabric-loom\26.2`（119.3 MB）到 `F:\gradle-home`，省掉 MC 26.2 大件下载。
- 用户本机 26.2 运行环境：`D:\.minecraft\versions\26.2-Fabric主版本`（clientVersion 26.2，Fabric KnotClient，fabric-loader 0.19.5）。

**构建结果**：`gradlew build --no-daemon` → **BUILD SUCCESSFUL in 1m16s**（Loom 1.18.4），产出 `stockup-1.0.0.jar`（40,855 B）与 sources jar；`compileJava` 真编译（非 NO-SOURCE），说明执行流的纯 Java 核心层在 Java 25 下通过编译。

**顺带审查：网页端防超领 SQL（`web\src\server\db.ts`）写法正确**
```sql
UPDATE material
   SET last_delta = MIN(@req, cap - taken),
       taken      = taken + MIN(@req, cap - taken)
 WHERE project_id=@pid AND material_id=@mid AND taken < cap
 RETURNING taken, last_delta
```
包在 `db.transaction()` 里，靠 SQLite「SET 右值取更新前行值」+ `WHERE taken < cap` 保证原子性与永不超领，不是我明令禁止的"先查再写"。验收时用并发 HTTP 实测确认。

## 2026-10-14 19:58 — 网页端依赖与测试配置：独立确认

- `node -e "require('better-sqlite3')…"` 在 **它的工程里** 加载成功，`sqlite_version()=3.49.2`，建表/写入/读取正常。
- 关键依赖齐全：better-sqlite3、prismarine-nbt、react、vite、vitest、tsx 全部已装。
- vitest 配置指向 `tests/**/*.test.ts`；此刻 `npm test` 退出码 1（"No test files found"）——符合预期，测试尚未编写。
- **执行者自己踩到的坑（已记在它 PROGRESS.md E3）**：`npm install` 装 better-sqlite3 时 prebuild-install 走 GitHub releases 失败 → 回落 node-gyp → 无 VS 工具链 → 整体回滚。它的解法是 `npm install --ignore-scripts` + 从 npmmirror 二进制镜像取 `better-sqlite3-v11.10.0-node-v127-win32-x64.tar.gz`，把 `better_sqlite3.node` 放进 `build/Release/`。**验收时不得清空 `web\node_modules`**，否则该依赖无法重建。
- 另一处环境事实：本机 npm registry 已指向 `https://registry.npmmirror.com/`。

