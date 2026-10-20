/**
 * 冻结契约（任务书第 4 节）的业务语义实现。路径/字段名一字不改。
 *
 *  · 模组每次上报容器**当前完整内容**；按 (playerUuid, dimension, containerPos, materialId)
 *    记历史最大已计数，只把增量计入 delivered。
 *  · 请求体里没有 projectId（契约如此）：认领行按「**当前项目**优先，否则取最近更新的那条」定位，
 *    响应里回 `projectId` 标明实际记到了哪个项目（多项目下同一种材料每个项目都有，不能瞎猜）。
 *  · 同 clientSeq 重投返回同结果不重复计数。
 *  · confirmed = min(prepared, delivered, need) —— 双端一致才确认（P6）。
 *  · done = confirmed >= need。
 */
import type { Db } from './db.js'
import {
  currentProject,
  findClaim,
  findLatestClaimAnyProject,
  listClaims,
  nowIso,
  refreshConfirmed,
  touchMember,
  upsertMember,
  getMeta,
  setMeta
} from './db.js'
import { toBoxStackItem } from '../shared/units.js'

export interface HandshakePayload {
  playerUuid?: string
  playerName?: string
  mcVersion?: string
  modVersion?: string
}

export interface HandshakeResult {
  ok: boolean
  bound: boolean
  playerName: string
}

export function handshake (db: Db, payload: HandshakePayload): HandshakeResult {
  const uuid = String(payload.playerUuid ?? '').trim()
  const name = String(payload.playerName ?? '').trim()
  if (!uuid) return { ok: false, bound: false, playerName: name }
  const { member } = upsertMember(db, uuid, name || uuid.slice(0, 8))
  if (payload.mcVersion || payload.modVersion) {
    setMeta(db, `client:${uuid}`, JSON.stringify({ mcVersion: payload.mcVersion ?? '', modVersion: payload.modVersion ?? '', at: nowIso() }))
  }
  // P7：首次 handshake 自动绑定成员，因此绑定成功后 bound 恒为 true
  return { ok: true, bound: Boolean(member.uuid), playerName: member.name }
}

export interface TaskItem {
  materialId: string
  nameZh: string
  need: number
  prepared: number
  delivered: number
  confirmed: number
  box: number
  stack: number
  item: number
  done: boolean
}

export interface TasksResult {
  generatedAt: string
  tasks: TaskItem[]
}

export function tasksFor (db: Db, playerUuid: string): TasksResult {
  const uuid = String(playerUuid ?? '').trim()
  if (uuid) touchMember(db, uuid)
  const current = currentProject(db)
  if (!uuid || !current) return { generatedAt: nowIso(), tasks: [] }
  // HUD 的语义是"当前这栋楼还要备哪些货"：**只回当前项目**里该玩家的认领行。
  // 否则切到新项目后，HUD 会把别的项目的旧任务一起列出来（need/delivered 都不是眼前的活）。
  const rows = db
    .prepare(
      `SELECT c.material_id, m.name_zh, c.amount, c.prepared, c.delivered, c.confirmed
         FROM claim c JOIN material m ON m.project_id = c.project_id AND m.material_id = c.material_id
        WHERE c.player_uuid = ? AND c.project_id = ?
        ORDER BY (c.amount - c.delivered) DESC, c.material_id ASC`
    )
    .all(uuid, current.id) as Array<{
    material_id: string
    name_zh: string
    amount: number
    prepared: number
    delivered: number
    confirmed: number
  }>
  const tasks: TaskItem[] = rows.map((r) => {
    const { box, stack, item } = toBoxStackItem(r.amount)
    return {
      materialId: r.material_id,
      nameZh: r.name_zh,
      need: r.amount,
      prepared: r.prepared,
      delivered: r.delivered,
      confirmed: r.confirmed,
      box,
      stack,
      item,
      // P20：完成口径 = **已入库 >= 认领量**（与网页 percent 同一口径）；
      // confirmed（双端一致）只作信息字段，不再参与完成判定。
      done: r.amount > 0 && r.delivered >= r.amount
    }
  })
  return { generatedAt: nowIso(), tasks }
}

export interface PreparePayload {
  playerUuid?: string
  materialId?: string
  prepared?: number
}

export interface PrepareResult {
  ok: boolean
  prepared: number
  error?: string
}

export function prepare (db: Db, payload: PreparePayload): PrepareResult {
  const uuid = String(payload.playerUuid ?? '').trim()
  const materialId = String(payload.materialId ?? '').trim()
  const value = Math.max(0, Math.trunc(Number(payload.prepared ?? 0)))
  if (!uuid || !materialId) return { ok: false, prepared: 0, error: 'missing_player_or_material' }
  const project = currentProject(db)
  if (!project) return { ok: false, prepared: 0, error: 'no_active_project' }
  const claim = findClaim(db, project.id, materialId, uuid)
  if (!claim) return { ok: false, prepared: 0, error: 'not_claimed' }
  db.prepare('UPDATE claim SET prepared = ?, updated_at = ? WHERE id = ?').run(value, nowIso(), claim.id)
  refreshConfirmed(db, claim.id)
  syncMaterialAggregates(db, project.id)
  const after = findClaim(db, project.id, materialId, uuid)!
  return { ok: true, prepared: after.prepared }
}

export interface IngestItem {
  materialId: string
  count: number
}

export interface IngestPayload {
  playerUuid?: string
  dimension?: string
  containerPos?: [number, number, number] | number[]
  containerType?: string
  clientSeq?: number | string
  items?: IngestItem[]
}

export interface IngestAccepted {
  materialId: string
  /** 这次增量实际记到了哪个项目（多项目下排查用；模组端不解析也不影响） */
  projectId: number
  accepted: number
  totalDelivered: number
}

export interface IngestRejected {
  materialId: string
  reason: string
}

export interface IngestResult {
  ok: boolean
  accepted: IngestAccepted[]
  rejected: IngestRejected[]
}

/** 把 material 表的累计列从 claim 表推导出来（一条 SQL，不做读改写）。 */
export function syncMaterialAggregates (db: Db, projectId: number): void {  db.prepare(
    `UPDATE material
        SET delivered = COALESCE((SELECT SUM(c.delivered) FROM claim c
                                   WHERE c.project_id = material.project_id AND c.material_id = material.material_id), 0),
            confirmed = COALESCE((SELECT SUM(c.confirmed) FROM claim c
                                   WHERE c.project_id = material.project_id AND c.material_id = material.material_id), 0)
      WHERE project_id = ?`
  ).run(projectId)
}

function normalizePos (pos: unknown): [number, number, number] | null {
  if (!Array.isArray(pos) || pos.length !== 3) return null
  const nums = pos.map((v) => Math.trunc(Number(v)))
  if (nums.some((v) => !Number.isFinite(v))) return null
  return [nums[0], nums[1], nums[2]]
}

export function ingest (db: Db, payload: IngestPayload): IngestResult {
  const uuid = String(payload.playerUuid ?? '').trim()
  const dimension = String(payload.dimension ?? 'minecraft:overworld')
  const pos = normalizePos(payload.containerPos)
  const containerType = String(payload.containerType ?? 'minecraft:chest')
  const seqRaw = payload.clientSeq
  const items = Array.isArray(payload.items) ? payload.items : []

  if (!uuid || !pos || seqRaw === undefined || seqRaw === null || String(seqRaw).length === 0) {
    return { ok: false, accepted: [], rejected: [{ materialId: '*', reason: 'invalid_payload' }] }
  }
  const clientSeq = String(seqRaw)

  const run = db.transaction((): IngestResult => {
    const project = currentProject(db)
    if (!project) return { ok: false, accepted: [], rejected: [{ materialId: '*', reason: 'no_active_project' }] }

    const accepted: IngestAccepted[] = []
    const rejected: IngestRejected[] = []
    const touchedProjects = new Set<number>()
    const readMax = db.prepare(
      `SELECT max_count FROM container_count
        WHERE player_uuid=? AND dimension=? AND cx=? AND cy=? AND cz=? AND material_id=?`
    )
    const writeMax = db.prepare(
      `INSERT INTO container_count (player_uuid, dimension, cx, cy, cz, material_id, max_count, updated_at)
       VALUES (@uuid, @dim, @cx, @cy, @cz, @mid, @count, @ts)
       ON CONFLICT(player_uuid, dimension, cx, cy, cz, material_id)
         DO UPDATE SET max_count = excluded.max_count, updated_at = excluded.updated_at`
    )
    // P20：claim.delivered 按**认领量封顶** —— 超出部分仍如实记在容器台账（container_count.max_count），
    // 只是不再计入"认领完成量"。这样 delivered <= amount 恒成立，网页与游戏内数字一致。
    const addDelivered = db.prepare('UPDATE claim SET delivered = MIN(delivered + ?, amount), updated_at = ? WHERE id = ?')
    const readDelivered = db.prepare('SELECT delivered FROM claim WHERE id = ?')

    for (const it of items) {
      const materialId = String(it?.materialId ?? '').trim()
      const count = Math.max(0, Math.trunc(Number(it?.count ?? 0)))
      if (!materialId) {
        rejected.push({ materialId: '*', reason: 'invalid_material' })
        continue
      }
      // ① 当前项目里的认领行优先（模组请求体没有 projectId，只能这样定位）
      let claim = findClaim(db, project.id, materialId, uuid)
      // ② 当前项目没认领过 → 取最近更新的那条（多项目下同一种材料每个项目都有），并回报实际项目
      if (!claim) claim = findLatestClaimAnyProject(db, materialId, uuid)
      if (!claim) {
        rejected.push({ materialId, reason: 'not_claimed' })
        continue
      }
      const claimProjectId = claim.project_id
      touchedProjects.add(claimProjectId)
      const before = (readDelivered.get(claim.id) as { delivered: number }).delivered
      const prev = (readMax.get(uuid, dimension, pos[0], pos[1], pos[2], materialId) as { max_count: number } | undefined)?.max_count ?? 0
      if (count > prev) {
        // 容器台账记真实历史最大值（不封顶，不丢数据）
        writeMax.run({ uuid, dim: dimension, cx: pos[0], cy: pos[1], cz: pos[2], mid: materialId, count, ts: nowIso() })
        addDelivered.run(count - prev, nowIso(), claim.id)
        refreshConfirmed(db, claim.id)
      }
      const after = readDelivered.get(claim.id) as { delivered: number }
      // accepted = 这次真正计入"认领完成量"的增量（封顶后可能小于容器里新增的量）
      accepted.push({ materialId, projectId: claimProjectId, accepted: after.delivered - before, totalDelivered: after.delivered })
    }
    for (const pid of touchedProjects) syncMaterialAggregates(db, pid)
    return { ok: true, accepted, rejected }
  })

  const cached = db
    .prepare('SELECT response FROM ingest_log WHERE player_uuid = ? AND client_seq = ?')
    .get(uuid, clientSeq) as { response: string } | undefined
  if (cached) return JSON.parse(cached.response) as IngestResult

  const result = run()
  if (result.ok) {
    db.prepare('INSERT OR REPLACE INTO ingest_log (player_uuid, client_seq, response, created_at) VALUES (?, ?, ?, ?)').run(
      uuid,
      clientSeq,
      JSON.stringify(result),
      nowIso()
    )
  }
  return result
}

/** 供进度页 / 抽屉用的"我的任务"。 */
export function claimsView (db: Db, projectId: number, playerUuid?: string) {
  return listClaims(db, { projectId, playerUuid })
}

export function lastIngestAt (db: Db, playerUuid: string): string | null {
  return getMeta(db, `client:${playerUuid}`)
}

/**
 * 存量数据归一（启动时跑一次，P21）：
 * 老版本没有"按认领量封顶"，库里可能有 `delivered > amount` 的脏行（现场那个 sand 就是 576/314）。
 * 这里把它们压到 amount 并按新口径重算 confirmed，再同步 material 聚合 —— 验收方不用手工改库。
 */
export function normalizeClaimDelivered (db: Db): number {
  const dirty = db.prepare('SELECT id, project_id FROM claim WHERE delivered > amount').all() as Array<{ id: number; project_id: number }>
  if (dirty.length === 0) return 0
  const projects = [...new Set(dirty.map((r) => r.project_id))]
  const tx = db.transaction(() => {
    // SET 右值按更新前的行取值：confirmed 拿到的是 MIN(旧 delivered, amount) = amount
    db.prepare('UPDATE claim SET delivered = MIN(delivered, amount), confirmed = MIN(delivered, amount) WHERE delivered > amount').run()
    for (const pid of projects) syncMaterialAggregates(db, pid)
  })
  tx()
  return dirty.length
}
