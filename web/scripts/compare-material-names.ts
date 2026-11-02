/**
 * 材料命名改口径的**前后对照**（只读，不改库）。
 *
 * 旧口径：材料 = 方块 id（红石线、墙上告示牌、海带植株…）
 * 新口径：材料 = Block.asItem()（红石、告示牌、海带…），同一物品的多个方块合成一行，数量不折算
 *
 * 用法：node_modules/tsx/dist/cli.mjs scripts/compare-material-names.ts
 *      可选参数：项目 id（默认取材料种数最多的那个项目）
 */
import Database from 'better-sqlite3'
import { readFileSync, existsSync } from 'node:fs'
import { join } from 'node:path'
import { loadLibraryNames, nameZh } from '../src/shared/materials.js'
import { aggregateByMaterialItem, summarizeMaterial } from '../src/shared/materialItems.js'

// 跟服务端一致：优先用图标库里那份全量中文名
const iconsIndex = join(process.cwd(), 'public', 'icons', 'index.json')
if (existsSync(iconsIndex)) {
  try {
    const j = JSON.parse(readFileSync(iconsIndex, 'utf8')) as { names?: Record<string, string> }
    if (j.names && Object.keys(j.names).length > 0) loadLibraryNames(j.names)
  } catch {
    /* 图标库坏了就退回内置映射 */
  }
}

const db = new Database(join(process.cwd(), 'data', 'checklist.db'), { readonly: true })
const argId = process.argv[2] ? Number(process.argv[2]) : null
const project = argId
  ? (db.prepare('SELECT * FROM project WHERE id = ?').get(argId) as any)
  : (db.prepare('SELECT * FROM project ORDER BY material_kinds DESC LIMIT 1').get() as any)

if (!project) {
  console.error('库里没有项目')
  process.exit(1)
}

const rows = db.prepare('SELECT material_id, name_zh, demand FROM material WHERE project_id = ? ORDER BY demand DESC').all(project.id) as Array<{
  material_id: string
  name_zh: string
  demand: number
}>
db.close()

// 旧：一行一个方块 id；新：按物品归并
const aggregated = aggregateByMaterialItem(rows.map((r) => ({ id: r.material_id, count: r.demand })), (id) => nameZh(id))
const newNameByKey = new Map<string, string>()
for (const agg of aggregated) newNameByKey.set(agg.materialId, summarizeMaterial(agg.materialId, agg.sources, (id) => nameZh(id)).nameZh)
const newNoteByKey = new Map<string, string | null>()
for (const agg of aggregated) newNoteByKey.set(agg.materialId, summarizeMaterial(agg.materialId, agg.sources, (id) => nameZh(id)).note)

const totalBlocks = rows.reduce((a, r) => a + r.demand, 0)
const bare = (id: string): string => id.replace(/^minecraft:/, '')
const diffs = rows
  .map((r) => {
    // sources 里存的是不带前缀的 id
    const oldBare = bare(r.material_id)
    const agg = aggregated.find((a) => a.sources.some((s) => s.blockId === oldBare))
    const newId = agg?.materialId ?? r.material_id
    const newName = newNameByKey.get(newId) ?? r.name_zh
    const others = agg ? agg.sources.filter((s) => s.blockId !== oldBare) : []
    return {
      oldId: r.material_id,
      oldName: r.name_zh,
      demand: r.demand,
      newId: bare(newId),
      newName,
      mergedWith: others.length > 0 ? others.map((s) => `${s.blockId}×${s.count}`) : null,
      note: newNoteByKey.get(newId) ?? null,
      changed: bare(r.material_id) !== bare(newId) || r.name_zh !== newName
    }
  })
  .filter((d) => d.changed)
  .sort((a, b) => b.demand - a.demand)

console.log(`\n项目：${project.file_name}（id=${project.id}）`)
console.log(`方块总数 ${totalBlocks}｜材料种数 ${rows.length} → ${aggregated.length}（归并掉了 ${rows.length - aggregated.length} 种）\n`)

const LIMIT = 25
// 同一个新材料的多个旧方块（盆栽那种）合成一条，别刷屏
const byNew = new Map<string, typeof diffs>()
for (const d of diffs) {
  const list = byNew.get(d.newId) ?? []
  list.push(d)
  byNew.set(d.newId, list)
}
const groups = [...byNew.entries()]
  .map(([newId, list]) => ({
    newId,
    newName: list[0].newName,
    note: list[0].note,
    total: list.reduce((a, x) => a + x.demand, 0),
    members: list.sort((a, b) => b.demand - a.demand)
  }))
  .sort((a, b) => b.total - a.total)

console.log(`—— 前 ${Math.min(LIMIT, groups.length)} 条差异（共 ${groups.length} 组 / ${diffs.length} 行）——`)
console.log('旧材料名(方块 id) × 数量'.padEnd(52) + '→  新材料名(物品 id)')
console.log('─'.repeat(100))
for (const g of groups.slice(0, LIMIT)) {
  if (g.members.length === 1) {
    const d = g.members[0]
    console.log(`${(`${d.oldName}(${bare(d.oldId)})`).padEnd(44)}${String(d.demand).padStart(7)}  →  ${g.newName}(${g.newId})`)
  } else {
    const names = g.members.map((m) => `${m.oldName}(${bare(m.oldId)})×${m.demand}`)
    const shown = names.slice(0, 3).join('、') + (names.length > 3 ? ` … 等 ${names.length} 种` : '')
    console.log(`${shown.padEnd(44)}${String(g.total).padStart(7)}  →  ${g.newName}(${g.newId})`)
  }
  if (g.note) console.log(`${' '.repeat(44)}${' '.repeat(7)}     备注：${g.note}`)
}
console.log('─'.repeat(100))

const mergedRows = aggregated.filter((a) => a.sources.length > 1)
console.log(`\n被合并的方块组（${mergedRows.length} 组）：`)
for (const agg of mergedRows.slice(0, 15)) {
  console.log(`  ${agg.materialId.replace(/^minecraft:/, '')} = ${agg.sources.map((s) => `${s.blockId}×${s.count}`).join(' + ')}`)
}
