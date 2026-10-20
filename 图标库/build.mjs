// 我的世界图标库构建器 —— 把「方块/物品 id → 图标 + 中英文名」建成一个独立可复用的库
//
// 与"按贴图文件名猜"不同，这里顺着资源包的真实解析链走：
//   物品：assets/minecraft/items/<id>.json（新版物品模型定义）→ model 引用 → models/<path>.json → textures
//   方块：assets/minecraft/blockstates/<id>.json → variants/multipart 的模型 → models/block/<x>.json → textures
// 名字：中文来自本机 assets 里的 lang/zh_cn.json，英文来自 jar 里的 lang/en_us.json
//
// 用法: node build.mjs [--jar=<客户端jar>] [--out=<输出目录>] [--keep-tmp]
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { execFileSync } from 'node:child_process'

const here = path.dirname(fileURLToPath(import.meta.url))
const OUT = (process.argv.find((a) => a.startsWith('--out='))?.slice(6)) ?? here
const KEEP_TMP = process.argv.includes('--keep-tmp')

// ---------- 1. 找客户端 jar ----------
function findJar () {
  const arg = process.argv.find((a) => a.startsWith('--jar='))
  if (arg) return arg.slice('--jar='.length)
  if (process.env.MC_JAR) return process.env.MC_JAR
  const roots = ['D:\\.minecraft\\versions', 'F:\\.minecraft\\versions', path.join(process.env.APPDATA ?? '', '.minecraft', 'versions')]
  const found = []
  for (const r of roots) {
    if (!r || !fs.existsSync(r)) continue
    for (const v of fs.readdirSync(r)) {
      const dir = path.join(r, v)
      if (!fs.statSync(dir).isDirectory()) continue
      for (const f of fs.readdirSync(dir)) {
        if (!f.endsWith('.jar') || f.includes('natives')) continue
        const full = path.join(dir, f)
        found.push({ file: full, version: v, mtime: fs.statSync(full).mtimeMs })
      }
    }
  }
  if (!found.length) return null
  const score = (x) => (/^26\./.test(x.version) ? 4 : 0) + (/fabric|主版本/i.test(x.version) ? 2 : 0) + (x.mtime > Date.now() - 30 * 864e5 ? 1 : 0)
  found.sort((a, b) => score(b) - score(a) || b.mtime - a.mtime)
  return found[0].file
}

// ---------- 2. 找中文语言文件（在 assets/objects 里，按索引 hash 定位） ----------
function findZhLang () {
  const bases = ['D:\\.minecraft', 'F:\\.minecraft', path.join(process.env.APPDATA ?? '', '.minecraft')]
  for (const base of bases) {
    const idxDir = path.join(base, 'assets', 'indexes')
    if (!fs.existsSync(idxDir)) continue
    const idxs = fs.readdirSync(idxDir).filter((f) => f.endsWith('.json'))
      .map((f) => ({ f: path.join(idxDir, f), m: fs.statSync(path.join(idxDir, f)).mtimeMs }))
      .sort((a, b) => b.m - a.m)
    for (const { f } of idxs) {
      try {
        const j = JSON.parse(fs.readFileSync(f, 'utf8'))
        const h = j?.objects?.['minecraft/lang/zh_cn.json']?.hash
        if (!h) continue
        const p = path.join(base, 'assets', 'objects', h.slice(0, 2), h)
        if (fs.existsSync(p)) return p
      } catch { /* 换个索引再试 */ }
    }
  }
  return null
}

const jar = findJar()
if (!jar || !fs.existsSync(jar)) {
  console.error('找不到 Minecraft 客户端 jar，可用 --jar=<路径> 指定')
  process.exit(1)
}
console.log('客户端 jar :', jar)

// ---------- 3. 解包需要的资源 ----------
const tmp = path.join(OUT, '.tmp-extract')
fs.rmSync(tmp, { recursive: true, force: true })
fs.mkdirSync(tmp, { recursive: true })
const PREFIXES = [
  'assets/minecraft/items',
  'assets/minecraft/models',
  'assets/minecraft/blockstates',
  'assets/minecraft/textures/block',
  'assets/minecraft/textures/item',
  'assets/minecraft/textures/entity/chest',
  'assets/minecraft/textures/entity/banner',
  'assets/minecraft/lang/en_us.json'
]
execFileSync('jar', ['xf', jar, ...PREFIXES], { cwd: tmp, maxBuffer: 1 << 28 })
const MC = path.join(tmp, 'assets', 'minecraft')
console.log('已解包资源到临时目录')

const readJson = (p) => { try { return JSON.parse(fs.readFileSync(p, 'utf8')) } catch { return null } }
const listNames = (dir) => (fs.existsSync(dir) ? fs.readdirSync(dir).filter((f) => f.endsWith('.json')).map((f) => f.slice(0, -5)) : [])

const enLang = readJson(path.join(MC, 'lang', 'en_us.json')) ?? {}
const zhPath = findZhLang()
const zhLang = zhPath ? (readJson(zhPath) ?? {}) : {}
console.log('中文语言文件:', zhPath ?? '(没找到，中文名将退回英文)')

// ---------- 4. 模型解析 ----------
const modelCache = new Map()
function loadModel (ref) {
  const key = String(ref).replace(/^minecraft:/, '')
  if (modelCache.has(key)) return modelCache.get(key)
  const p = path.join(MC, 'models', `${key}.json`)
  const j = readJson(p)
  modelCache.set(key, j)
  return j
}

const TEX_PRIORITY = ['all', 'texture', 'side', 'front', 'top', 'end', 'bottom', 'north', 'south', 'east', 'west', 'up', 'down',
  'wall', 'wool', 'pane', 'edge', 'pattern', 'overlay', 'base', 'outer', 'inner', 'content', 'stem', 'tip', 'plant', 'cross',
  'planks', 'log', 'layer0', 'layer1', 'layer2', 'particle']

/** 贴图值可能是字符串，也可能是 {"sprite": "..."} 这类对象（1.21+ 常见） */
function texValue (v) {
  if (v == null) return null
  if (typeof v === 'string') return v.replace(/^minecraft:/, '')
  if (typeof v === 'object') {
    for (const k of ['sprite', 'texture', 'model', 'path']) {
      if (typeof v[k] === 'string') return v[k].replace(/^minecraft:/, '')
    }
    const first = Object.values(v).find((x) => typeof x === 'string')
    if (first) return String(first).replace(/^minecraft:/, '')
  }
  return null
}

/** 顺着 parent 链收集 textures，子级覆盖父级 */
function texturesOf (ref, seen = new Set()) {
  if (!ref) return {}
  const key = String(ref).replace(/^minecraft:/, '')
  if (seen.has(key)) return {}
  seen.add(key)
  const m = loadModel(key)
  if (!m) return {}
  const out = { ...texturesOf(m.parent, seen) }
  for (const [k, v] of Object.entries(m.textures ?? {})) {
    const t = texValue(v)
    if (t) out[k] = t
  }
  return out
}

/** 解析 "#wall" 这类在 textures 表内部的引用 */
function deref (textures, value, depth = 0) {
  if (typeof value !== 'string' || !value.startsWith('#') || depth > 8) return value
  const next = textures[value.slice(1)]
  return next ? deref(textures, next, depth + 1) : null
}

function pickTexture (textures) {
  const texts = {}
  for (const [k, v] of Object.entries(textures)) texts[k] = deref(textures, v)
  const usable = (k) => Boolean(texts[k]) && !String(texts[k]).startsWith('#')
  for (const k of TEX_PRIORITY) if (usable(k)) return texts[k]
  // 兜底：取第一个能解开的、且不是 particle 的
  for (const [k, v] of Object.entries(texts)) {
    if (k === 'particle') continue
    if (v && !String(v).startsWith('#')) return v
  }
  return null
}

/** 在新版物品模型定义里找出第一个可用的 model 引用（condition 优先取 on_false = 默认状态） */
function modelRefFromItemDef (node, depth = 0) {
  if (!node || typeof node !== 'object' || depth > 14) return null
  if (Array.isArray(node)) {
    for (const x of node) { const r = modelRefFromItemDef(x, depth + 1); if (r) return r }
    return null
  }
  const t = node.type
  if (t === 'minecraft:model' && typeof node.model === 'string') return node.model
  if (t === 'minecraft:special') return { special: node }
  for (const key of ['on_false', 'model', 'models', 'fallback', 'cases', 'entries', 'on_true']) {
    if (node[key]) { const r = modelRefFromItemDef(node[key], depth + 1); if (r) return r }
  }
  // 兜底：任意子对象（应对未来新增的 model type）
  for (const v of Object.values(node)) {
    if (v && typeof v === 'object') { const r = modelRefFromItemDef(v, depth + 1); if (r) return r }
  }
  return null
}

function blockStateModel (id) {
  const j = readJson(path.join(MC, 'blockstates', `${id}.json`))
  if (!j) return null
  const firstVariant = j.variants ? Object.values(j.variants)[0] : null
  const v = Array.isArray(firstVariant) ? firstVariant[0] : firstVariant
  if (v?.model) return v.model
  const mp = Array.isArray(j.multipart) ? j.multipart[0]?.apply : null
  const a = Array.isArray(mp) ? mp[0] : mp
  return a?.model ?? null
}

/** 特殊渲染（箱子/潜影盒/床/旗帜…）→ 尽量给出一个能看的图标 */
function resolveSpecial (node, id) {
  const type = node?.model?.type
  if (type === 'minecraft:chest') {
    const tex = String(node.model.texture ?? 'normal').replace(/^minecraft:/, '')
    const p = path.join(MC, 'textures', 'entity', 'chest', `${tex}.png`)
    if (fs.existsSync(p)) return { file: p, from: 'entity/chest' }
  }
  const base = node?.base ? String(node.base).replace(/^minecraft:/, '') : null
  if (base) {
    const tex = pickTexture(texturesOf(base))
    if (tex && fs.existsSync(path.join(MC, 'textures', `${tex}.png`))) return { file: path.join(MC, 'textures', `${tex}.png`), from: `special/${base}` }
  }
  return null
}

/** 贴图覆盖表：模型链给出灰度遮罩/通用底图时，在这里直接指定（overrides.json） */
const overridePath = path.join(here, 'overrides.json')
const overrides = (fs.existsSync(overridePath) ? readJson(overridePath)?.overrides : null) ?? {}
function overrideTexture (id) {
  const rel = overrides[id]
  if (!rel) return null
  const p = path.join(MC, 'textures', `${String(rel).replace(/^minecraft:/, '')}.png`)
  return fs.existsSync(p) ? { file: p, from: `override→${rel}` } : null
}

/** 解析一个 id → 贴图绝对路径 */
function resolve (id, kind) {
  // 0) 覆盖表优先（水/气泡柱/旗帜这类模型链给不出合适贴图的）
  const ov = overrideTexture(id)
  if (ov) return ov
  if (kind === 'item') {
    const def = readJson(path.join(MC, 'items', `${id}.json`))
    if (def) {
      const ref = modelRefFromItemDef(def.model ?? def)
      if (ref?.special) { const s = resolveSpecial(ref.special, id); if (s) return s }
      else if (ref) {
        const tex = pickTexture(texturesOf(ref))
        if (tex && fs.existsSync(path.join(MC, 'textures', `${tex}.png`))) return { file: path.join(MC, 'textures', `${tex}.png`), from: `items→${String(ref).replace(/^minecraft:/, '')}` }
      }
    }
  }
  const mref = blockStateModel(id)
  if (mref) {
    const tex = pickTexture(texturesOf(mref))
    if (tex && fs.existsSync(path.join(MC, 'textures', `${tex}.png`))) return { file: path.join(MC, 'textures', `${tex}.png`), from: `blockstates→${String(mref).replace(/^minecraft:/, '')}` }
  }
  return null
}

// ---------- 5. 逐个 id 生成 ----------
const blockIds = listNames(path.join(MC, 'blockstates')).sort()
const itemIds = listNames(path.join(MC, 'items')).sort()
console.log(`待处理：方块 ${blockIds.length} 个 / 物品 ${itemIds.length} 个`)

fs.rmSync(path.join(OUT, 'icons'), { recursive: true, force: true })
fs.mkdirSync(path.join(OUT, 'icons', 'block'), { recursive: true })
fs.mkdirSync(path.join(OUT, 'icons', 'item'), { recursive: true })

const nameOf = (id, kind) => {
  const variants = [id, id.replace('_wall_', '_'), id.replace('_wall', ''), id.replace('_floor', ''), id.replace('_ceiling', '')]
  for (const v of variants) {
    const keys = kind === 'item' ? [`item.minecraft.${v}`, `block.minecraft.${v}`] : [`block.minecraft.${v}`, `item.minecraft.${v}`]
    for (const k of keys) if (zhLang[k]) return { zh: zhLang[k], key: k }
  }
  for (const v of variants) {
    const keys = kind === 'item' ? [`item.minecraft.${v}`, `block.minecraft.${v}`] : [`block.minecraft.${v}`, `item.minecraft.${v}`]
    for (const k of keys) if (enLang[k]) return { zh: enLang[k], key: k }
  }
  return { zh: id, key: null }
}
const enOf = (id, kind) => {
  const keys = kind === 'item' ? [`item.minecraft.${id}`, `block.minecraft.${id}`] : [`block.minecraft.${id}`, `item.minecraft.${id}`]
  for (const k of keys) if (enLang[k]) return enLang[k]
  return id
}

const entries = []
const stat = { item: { ok: 0, miss: [] }, block: { ok: 0, miss: [] } }

for (const id of itemIds) {
  const r = resolve(id, 'item')
  if (r) {
    fs.copyFileSync(r.file, path.join(OUT, 'icons', 'item', `${id}.png`))
    stat.item.ok++
    entries.push({ id, type: 'item', en: enOf(id, 'item'), zh: nameOf(id, 'item').zh, langKey: nameOf(id, 'item').key, icon: `icons/item/${id}.png`, source: r.from })
  } else stat.item.miss.push(id)
}
for (const id of blockIds) {
  const r = resolve(id, 'block')
  if (r) {
    fs.copyFileSync(r.file, path.join(OUT, 'icons', 'block', `${id}.png`))
    stat.block.ok++
    entries.push({ id, type: 'block', en: enOf(id, 'block'), zh: nameOf(id, 'block').zh, langKey: nameOf(id, 'block').key, icon: `icons/block/${id}.png`, source: r.from })
  } else stat.block.miss.push(id)
}

// ---------- 5.5 别名补齐：不同年代做的投影会带旧 id（如 1.21 的 chain 在 26.2 已拆成 iron_chain） ----------
const aliasPath = path.join(here, 'aliases.json')
const aliasMap = (fs.existsSync(aliasPath) ? readJson(aliasPath)?.aliases : null) ?? {}
const byId = new Map()
for (const e of entries) {
  const cur = byId.get(e.id) ?? {}
  cur[e.type] = e
  byId.set(e.id, cur)
}
let aliasAdded = 0
const aliasLog = []
for (const [oldId, rawTarget] of Object.entries(aliasMap)) {
  let target = rawTarget
  for (let g = 0; aliasMap[target] && aliasMap[target] !== target && g < 8; g++) target = aliasMap[target]
  const t = byId.get(target)
  if (!t) continue
  for (const type of ['item', 'block']) {
    const src = t[type]
    if (!src) continue
    const existing = byId.get(oldId)?.[type]
    if (existing) continue
    const rel = `icons/${type}/${oldId}.png`
    fs.copyFileSync(path.join(OUT, src.icon), path.join(OUT, rel))
    const nm = nameOf(oldId, type)
    const en = enOf(oldId, type)
    // 旧 id 常常没有语言条目：那就沿用目标方块的名字，别显示成 id
    const entry = {
      id: oldId, type,
      en: en === oldId ? src.en : en,
      zh: nm.key ? nm.zh : src.zh,
      langKey: nm.key,
      icon: rel,
      source: `alias→${target}`,
      aliasOf: target
    }
    entries.push(entry)
    const cur = byId.get(oldId) ?? {}
    cur[type] = entry
    byId.set(oldId, cur)
    aliasAdded++
    aliasLog.push(`${oldId}(${type}) → ${target}`)
  }
}

entries.sort((a, b) => a.type.localeCompare(b.type) || a.id.localeCompare(b.id))

// ---------- 5.7 染色：树叶/草/水/旗帜等在资源包里是灰度遮罩，游戏按群系染色，这里按 tints.json 上色 ----------
const tintPath = path.join(here, 'tints.json')
const tints = (fs.existsSync(tintPath) ? readJson(tintPath)?.tints : null) ?? {}
function findFfmpeg () {
  const cands = ['ffmpeg', 'D:\\ffmpeg\\ffmpeg-8.1.2-essentials_build\\bin\\ffmpeg.exe', 'C:\\ffmpeg\\bin\\ffmpeg.exe']
  for (const c of cands) {
    try { execFileSync(c, ['-version'], { stdio: 'ignore' }); return c } catch { /* 试下一个 */ }
  }
  return null
}
let tinted = 0
const tintIds = Object.keys(tints)
if (tintIds.length) {
  const ff = findFfmpeg()
  if (!ff) {
    console.warn('⚠ 没找到 ffmpeg，跳过染色（树叶/草/水等图标会是灰的）')
  } else {
    const scratch = path.join(OUT, '.tint.png')
    for (const e of entries) {
      const hex = tints[e.id]
      if (!hex) continue
      const file = path.join(OUT, e.icon)
      if (!fs.existsSync(file)) continue
      const r = (parseInt(hex.slice(1, 3), 16) / 255).toFixed(4)
      const g = (parseInt(hex.slice(3, 5), 16) / 255).toFixed(4)
      const b = (parseInt(hex.slice(5, 7), 16) / 255).toFixed(4)
      try {
        execFileSync(ff, ['-y', '-loglevel', 'error', '-i', file, '-vf', `lutrgb=r=val*${r}:g=val*${g}:b=val*${b}`, '-frames:v', '1', scratch], { stdio: 'ignore' })
        fs.renameSync(scratch, file)
        e.source += ` +tint${hex}`
        tinted++
      } catch (err) {
        console.warn(`  染色失败 ${e.id}: ${err.message}`)
      }
    }
    if (fs.existsSync(scratch)) fs.rmSync(scratch, { force: true })
    console.log(`已按 tints.json 染色 ${tinted} 个图标`)
  }
}


// ---------- 5.8 动画贴图裁帧：water/fire/lava/kelp 等在资源包里是「竖向动画帧拼图」（如 16x512），
// 直接塞进方形图标框会变成一条细线，所以只取第一帧（顶部 16x16）。
function pngSize (file) {
  try {
    const buf = fs.readFileSync(file)
    if (buf.length < 24 || buf.readUInt32BE(0) !== 0x89504e47) return null
    return { width: buf.readUInt32BE(16), height: buf.readUInt32BE(20) }
  } catch { return null }
}
{
  const ff = findFfmpeg()
  const cropped = []
  if (ff) {
    const scratch = path.join(OUT, '.crop.png')
    for (const e of entries) {
      const file = path.join(OUT, e.icon)
      if (!fs.existsSync(file)) continue
      const size = pngSize(file)
      if (!size) continue
      const { width, height } = size
      if (height <= width || height % width !== 0) continue
      try {
        execFileSync(ff, ['-y', '-loglevel', 'error', '-i', file, '-vf', `crop=${width}:${width}:0:0`, '-frames:v', '1', scratch], { stdio: 'ignore' })
        fs.renameSync(scratch, file)
        e.source += ` +cropFrame(${width}x${height}→${width}x${width})`
        cropped.push(e.id)
      } catch (err) {
        console.warn(`  裁帧失败 ${e.id}: ${err.message}`)
      }
    }
    if (fs.existsSync(scratch)) fs.rmSync(scratch, { force: true })
  } else {
    console.warn('⚠ 没找到 ffmpeg，跳过动画帧裁剪（水/火/海带等图标会是一条细线）')
  }
  if (cropped.length) {
    console.log(`已把 ${cropped.length} 张动画帧拼图裁成首帧：${cropped.slice(0, 12).join(', ')}${cropped.length > 12 ? ' …' : ''}`)
  }
}

// ---------- 6. 落库：index.json / names.csv / README ----------
const meta = {
  generatedAt: new Date().toISOString(),
  jar: path.basename(jar),
  zhLang: zhPath ? path.basename(zhPath) : null,
  counts: { item: stat.item.ok, block: stat.block.ok, alias: aliasAdded, total: entries.length },
  missing: { item: stat.item.miss, block: stat.block.miss },
  aliasApplied: aliasLog
}
fs.writeFileSync(path.join(OUT, 'index.json'), JSON.stringify({ meta, entries }, null, 1), 'utf8')
fs.writeFileSync(path.join(OUT, 'unresolved.json'), JSON.stringify({
  说明: '这些 id 在客户端里找不到模型/贴图，通常是空气或该版本已移除的方块；旧版本 id 可在 aliases.json 里补映射。',
  item: stat.item.miss,
  block: stat.block.miss
}, null, 1), 'utf8')

const csv = ['id,类型,英文名,中文名,图标文件,解析来源']
for (const e of entries) csv.push([e.id, e.type, `"${e.en.replace(/"/g, '""')}"`, `"${e.zh.replace(/"/g, '""')}"`, e.icon, e.source].join(','))
fs.writeFileSync(path.join(OUT, 'names.csv'), '\uFEFF' + csv.join('\r\n'), 'utf8')   // BOM 让 Excel 正确识别中文

fs.writeFileSync(path.join(OUT, 'README.md'), `# Minecraft 图标库（方块 / 物品）

由 \`build.mjs\` 从本机 Minecraft 客户端自动生成，**按 id 命名**，任何投影里的方块/物品都能直接取到图标。

- \`icons/item/<id>.png\` —— 物品图标
- \`icons/block/<id>.png\` —— 方块图标
- \`index.json\` —— \`{ meta, entries:[{id,type,en,zh,langKey,icon,source,aliasOf?}] }\`，程序读这个
- \`names.csv\` —— 同一份数据的表格版（UTF-8 BOM，Excel 直接打开）
- \`aliases.json\` —— **旧版本 id → 新版本 id** 的别名表（不同年代做的投影会带当年的 id，例如 1.21 的 \`chain\` 在 26.2 已拆成 \`iron_chain\`）。发现新别名往里加，然后重跑 build.mjs
- \`unresolved.json\` —— 实在找不到贴图的 id（通常只有空气）

## 统计
- 物品 ${stat.item.ok} 个 + 别名 ${aliasAdded} 项；方块 ${stat.block.ok} 个
- 一次生成共 ${entries.length} 条，其中别名补齐 ${aliasAdded} 条

## 重新生成 / 换版本
\`\`\`bash
node build.mjs                       # 自动挑 26.x Fabric 实例
node build.mjs --jar="D:\\.minecraft\\versions\\<版本>\\<版本>.jar"
node build.mjs --out="<别的目录>"
\`\`\`

## 说明
- 图标由**资源包真实解析链**得出：物品走 \`assets/minecraft/items/*.json\`（新版物品模型定义）→ \`models/*\` → \`textures\`；方块走 \`blockstates/*.json\` → \`models/block/*\` → \`textures\`。所以 \`stone_brick_stairs\`、\`smooth_quartz_slab\` 这类"没有同名贴图"的也有正确图标。
- 贴图值可能是对象（\`{"sprite": "..."}\`）或父模型里的 \`#引用\`，构建器都会解开。
- 特殊渲染（箱子等方块实体）走 \`textures/entity/chest/*.png\`。
- 中文名来自本机 \`assets/.../lang/zh_cn.json\`，英文来自 jar 内 \`en_us.json\`。
- 贴图版权属 Mojang，此库仅供本地使用，请勿分发。
- 生成于 ${meta.generatedAt}，来源 ${meta.jar}，中文名来自 ${meta.zhLang ?? '(英文回退)'}。
`, 'utf8')

if (!KEEP_TMP) fs.rmSync(tmp, { recursive: true, force: true })

console.log(`\n物品 ${stat.item.ok}/${itemIds.length}，方块 ${stat.block.ok}/${blockIds.length}，合计 ${entries.length}`)
if (stat.item.miss.length) console.log(`物品缺图 ${stat.item.miss.length}: ${stat.item.miss.slice(0, 30).join(', ')}${stat.item.miss.length > 30 ? ' …' : ''}`)
if (stat.block.miss.length) console.log(`方块缺图 ${stat.block.miss.length}: ${stat.block.miss.slice(0, 30).join(', ')}${stat.block.miss.length > 30 ? ' …' : ''}`)
console.log(`输出目录: ${OUT}`)
