/**
 * 把**已经在库里**的材料行按投影 mod 的口径（Block.asItem()）重新归并。
 *
 * 老版本按方块 id 存材料，所以库里会有「红石线」「墙上告示牌」「海带植株」这种行。
 * 服务启动时跑一次：把能安全合并的行合并（同名的多行 → 一行），并补上溯源 block_ids。
 *
 * 安全边界：只要这一组里有**认领/入库记录**（taken/delivered/confirmed > 0）或有 claim 行引用，
 * 就整组跳过 —— 宁可少归一，也不能把玩家的账目搞乱。
 */
import type { Db, MaterialRow } from './db.js'
import { capFor, prepareQty } from './db.js'
import { aggregateByMaterialItem, materialKeyForBlock, summarizeMaterial, type BlockSource } from '../shared/materialItems.js'

export interface RekeyResult {
  renamed: number
  merged: number
  skipped: number
}

function sourcesOfRow (row: MaterialRow): BlockSource[] {
  if (row.block_ids) {
    try {
      const parsed = JSON.parse(row.block_ids) as BlockSource[]
      if (Array.isArray(parsed) && parsed.length > 0) return parsed
    } catch {
      /* 坏数据就退回下面按单方块处理 */
    }
  }
  return [{ blockId: row.material_id, count: row.demand }]
}

export function rekeyMaterialsToItems (
  db: Db,
  nameOf: (id: string) => string,
  categoryOf: (id: string) => string
): RekeyResult {
  const result: RekeyResult = { renamed: 0, merged: 0, skipped: 0 }
  const ts = new Date().toISOString()
  const projects = db.prepare('SELECT id, multiplier, allow_over_claim FROM project').all() as Array<{
    id: number
    multiplier: number
    allow_over_claim: number
  }>

  const tx = db.transaction(() => {
    for (const p of projects) {
      const rows = db.prepare('SELECT * FROM material WHERE project_id = ?').all(p.id) as MaterialRow[]
      if (rows.length === 0) continue

      const groups = new Map<string, MaterialRow[]>()
      for (const row of rows) {
        const key = materialKeyForBlock(row.material_id)
        const list = groups.get(key) ?? []
        list.push(row)
        groups.set(key, list)
      }

      for (const [key, list] of groups) {
        const needsWork = list.length > 1 || list[0].material_id !== key || list.some((r) => !r.block_ids)
        if (!needsWork) continue

        const hasProgress = list.some((r) => r.taken > 0 || r.delivered > 0 || (r.confirmed ?? 0) > 0)
        const placeholders = list.map(() => '?').join(',')
        const claimCount = (db
          .prepare(`SELECT COUNT(*) AS c FROM claim WHERE project_id = ? AND material_id IN (${placeholders})`)
          .get(p.id, ...list.map((r) => r.material_id)) as { c: number }).c
        if (hasProgress || claimCount > 0) {
          result.skipped++
          continue
        }

        const sources = new Map<string, number>()
        for (const row of list) {
          for (const s of sourcesOfRow(row)) sources.set(s.blockId, (sources.get(s.blockId) ?? 0) + s.count)
        }
        const merged: BlockSource[] = [...sources.entries()]
          .map(([blockId, count]) => ({ blockId, count }))
          .sort((a, b) => b.count - a.count || a.blockId.localeCompare(b.blockId))
        const demand = merged.reduce((a, s) => a + s.count, 0)
        const prepared = prepareQty(demand, p.multiplier)
        const summary = summarizeMaterial(key, merged, nameOf)

        const survivor = list.find((r) => r.material_id === key) ?? list[0]
        db.prepare(
          `UPDATE material
              SET material_id = ?, name_zh = ?, category = ?, demand = ?, prepared = ?, cap = ?,
                  block_ids = ?, note = ?, updated_at = ?
            WHERE id = ?`
        ).run(key, summary.nameZh, categoryOf(key), demand, prepared, capFor(prepared, p.allow_over_claim), JSON.stringify(merged), summary.note, ts, survivor.id)

        for (const row of list) {
          if (row.id === survivor.id) continue
          db.prepare('DELETE FROM material WHERE id = ?').run(row.id)
        }
        if (list.length > 1) result.merged += list.length - 1
        else result.renamed++
      }

      // 种数可能变了（归并之后），project 上的 material_kinds 也要跟着改
      const kinds = (db.prepare('SELECT COUNT(*) AS c FROM material WHERE project_id = ?').get(p.id) as { c: number }).c
      const stored = (db.prepare('SELECT material_kinds AS k FROM project WHERE id = ?').get(p.id) as { k: number }).k
      if (kinds !== stored) db.prepare('UPDATE project SET material_kinds = ?, updated_at = ? WHERE id = ?').run(kinds, ts, p.id)
    }
  })
  tx()
  return result
}

/** 聚合工具（导出方便单测/脚本复用）。 */
export { aggregateByMaterialItem }
