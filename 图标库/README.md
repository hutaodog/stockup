# Minecraft 图标库（方块 / 物品）

由 `build.mjs` 从本机 Minecraft 客户端自动生成，**按 id 命名**，任何投影里的方块/物品都能直接取到图标。

- `icons/item/<id>.png` —— 物品图标
- `icons/block/<id>.png` —— 方块图标
- `index.json` —— `{ meta, entries:[{id,type,en,zh,langKey,icon,source,aliasOf?}] }`，程序读这个
- `names.csv` —— 同一份数据的表格版（UTF-8 BOM，Excel 直接打开）
- `aliases.json` —— **旧版本 id → 新版本 id** 的别名表（不同年代做的投影会带当年的 id，例如 1.21 的 `chain` 在 26.2 已拆成 `iron_chain`）。发现新别名往里加，然后重跑 build.mjs
- `unresolved.json` —— 实在找不到贴图的 id（通常只有空气）

## 统计
- 物品 1536 个 + 别名 95 项；方块 1195 个
- 一次生成共 2826 条，其中别名补齐 95 条

## 重新生成 / 换版本
```bash
node build.mjs                       # 自动挑 26.x Fabric 实例
node build.mjs --jar="D:\.minecraft\versions\<版本>\<版本>.jar"
node build.mjs --out="<别的目录>"
```

## 说明
- 图标由**资源包真实解析链**得出：物品走 `assets/minecraft/items/*.json`（新版物品模型定义）→ `models/*` → `textures`；方块走 `blockstates/*.json` → `models/block/*` → `textures`。所以 `stone_brick_stairs`、`smooth_quartz_slab` 这类"没有同名贴图"的也有正确图标。
- 贴图值可能是对象（`{"sprite": "..."}`）或父模型里的 `#引用`，构建器都会解开。
- 特殊渲染（箱子等方块实体）走 `textures/entity/chest/*.png`。
- 中文名来自本机 `assets/.../lang/zh_cn.json`，英文来自 jar 内 `en_us.json`。
- 贴图版权属 Mojang，此库仅供本地使用，请勿分发。
- 生成于 2026-10-14T14:42:05.694Z，来源 26.2-Fabric主版本.jar，中文名来自 3c1a6e6c941c547d2ec8b6990c8201d6585e3d59。
