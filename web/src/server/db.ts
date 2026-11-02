/**
 * 数据层：better-sqlite3 + 建表 + 业务查询。
 *
 * 防超领只走这一条原子 SQL（P5：认领量自动截取剩余上限）：
 *   UPDATE material
 *      SET last_delta = MIN(@req, cap - taken),
 *          taken      = taken + MIN(@req, cap - taken)
 *    WHERE project_id=@pid AND material_id=@mid AND taken < cap
 *   RETURNING taken, last_delta
 * 绝不"先查再写"。SQLite 的 SET 右值按**更新前**的行取值，所以 last_delta 与 taken
 * 同源，返回的 last_delta 就是本次真正接受的量。
 */
import Database from 'better-sqlite3'
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { randomBytes } from 'node:crypto'

export type Db = Database.Database

export interface ProjectRow {
  id: number
  file_name: string
  name: string
  uploader: string
  uploader_uuid: string | null
  total_blocks: number
  material_kinds: number
  volume_x: number
  volume_y: number
  volume_z: number
  region_count: number
  multiplier: number
  allow_over_claim: number
  is_current: number
  author: string
  created_at: string
  updated_at: string
}

export interface MaterialRow {
  id: number
  project_id: number
  /** 材料物品 id（Block.asItem() 口径） */
  material_id: string
  name_zh: string
  category: string
  demand: number
  prepared: number
  cap: number
  taken: number
  delivered: number
  last_delta: number
  confirmed: number
  /** 投影里构成这一行的方块（JSON: [{blockId,count}]） */
  block_ids: string | null
  /** 构成备注（盆栽那种） */
  note: string | null
  updated_at: string
}

export interface ClaimRow {
  id: number
  project_id: number
  material_id: string
  player_uuid: string
  player_name: string
  amount: number
  prepared: number
  delivered: number
  confirmed: number
  created_at: string
  updated_at: string
}

export interface MemberRow {
  uuid: string
  name: string
  role: string
  bound_at: string
  last_seen: string
}

const SCHEMA = `
PRAGMA journal_mode = WAL;
PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS project (
  id               INTEGER PRIMARY KEY AUTOINCREMENT,
  file_name        TEXT    NOT NULL,
  name             TEXT    NOT NULL,
  author           TEXT    NOT NULL DEFAULT '',
  uploader         TEXT    NOT NULL DEFAULT 'zxdnb',
  uploader_uuid    TEXT,
  total_blocks     INTEGER NOT NULL,
  material_kinds   INTEGER NOT NULL,
  volume_x         INTEGER NOT NULL DEFAULT 0,
  volume_y         INTEGER NOT NULL DEFAULT 0,
  volume_z         INTEGER NOT NULL DEFAULT 0,
  region_count     INTEGER NOT NULL DEFAULT 0,
  multiplier       REAL    NOT NULL DEFAULT 1.25,
  allow_over_claim INTEGER NOT NULL DEFAULT 0,
  is_current       INTEGER NOT NULL DEFAULT 0,
  created_at       TEXT    NOT NULL,
  updated_at       TEXT    NOT NULL
);

CREATE TABLE IF NOT EXISTS material (
  id           INTEGER PRIMARY KEY AUTOINCREMENT,
  project_id   INTEGER NOT NULL REFERENCES project(id) ON DELETE CASCADE,
  material_id  TEXT    NOT NULL,
  name_zh      TEXT    NOT NULL,
  category     TEXT    NOT NULL,
  demand       INTEGER NOT NULL,
  prepared     INTEGER NOT NULL,
  cap          INTEGER NOT NULL,
  taken        INTEGER NOT NULL DEFAULT 0,
  delivered    INTEGER NOT NULL DEFAULT 0,
  last_delta   INTEGER NOT NULL DEFAULT 0,
  confirmed    INTEGER NOT NULL DEFAULT 0,
  block_ids    TEXT,
  note         TEXT,
  updated_at   TEXT    NOT NULL,
  UNIQUE (project_id, material_id)
);
CREATE INDEX IF NOT EXISTS idx_material_project ON material(project_id);

CREATE TABLE IF NOT EXISTS claim (
  id           INTEGER PRIMARY KEY AUTOINCREMENT,
  project_id   INTEGER NOT NULL,
  material_id  TEXT    NOT NULL,
  player_uuid  TEXT    NOT NULL,
  player_name  TEXT    NOT NULL,
  amount       INTEGER NOT NULL DEFAULT 0,
  prepared     INTEGER NOT NULL DEFAULT 0,
  delivered    INTEGER NOT NULL DEFAULT 0,
  confirmed    INTEGER NOT NULL DEFAULT 0,
  created_at   TEXT    NOT NULL,
  updated_at   TEXT    NOT NULL,
  UNIQUE (project_id, material_id, player_uuid)
);
CREATE INDEX IF NOT EXISTS idx_claim_player ON claim(player_uuid);

CREATE TABLE IF NOT EXISTS container_count (
  player_uuid  TEXT    NOT NULL,
  dimension    TEXT    NOT NULL,
  cx           INTEGER NOT NULL,
  cy           INTEGER NOT NULL,
  cz           INTEGER NOT NULL,
  material_id  TEXT    NOT NULL,
  max_count    INTEGER NOT NULL DEFAULT 0,
  updated_at   TEXT    NOT NULL,
  PRIMARY KEY (player_uuid, dimension, cx, cy, cz, material_id)
);

CREATE TABLE IF NOT EXISTS ingest_log (
  player_uuid TEXT NOT NULL,
  client_seq  TEXT NOT NULL,
  response    TEXT NOT NULL,
  created_at  TEXT NOT NULL,
  PRIMARY KEY (player_uuid, client_seq)
);

CREATE TABLE IF NOT EXISTS member (
  uuid      TEXT PRIMARY KEY,
  name      TEXT NOT NULL,
  role      TEXT NOT NULL DEFAULT 'hauler',
  bound_at  TEXT NOT NULL,
  last_seen TEXT NOT NULL
);

-- 浏览器会话（公网多人）：匿名访客也有会话，「游戏内配对码」靠它把浏览器登录成某个 UUID
CREATE TABLE IF NOT EXISTS session (
  sid        TEXT PRIMARY KEY,
  uuid       TEXT,
  name       TEXT,
  role       TEXT,
  source     TEXT NOT NULL DEFAULT 'anon',
  created_at TEXT NOT NULL,
  expires_at TEXT NOT NULL,
  last_seen  TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_session_uuid ON session(uuid);

-- 游戏内配对码：一次性、5 分钟有效，绑定到领码的那个浏览器会话
CREATE TABLE IF NOT EXISTS pair_code (
  code       TEXT PRIMARY KEY,
  sid        TEXT NOT NULL,
  created_at TEXT NOT NULL,
  expires_at TEXT NOT NULL,
  used_at    TEXT
);

CREATE TABLE IF NOT EXISTS meta (
  key   TEXT PRIMARY KEY,
  value TEXT NOT NULL
);
`

export function defaultDataDir (): string {
  return join(process.cwd(), 'data')
}

export function openDb (dbPath: string): Db {
  if (dbPath !== ':memory:') mkdirSync(dirname(dbPath), { recursive: true })
  const db = new Database(dbPath)
  db.pragma('journal_mode = WAL')
  db.exec(SCHEMA)
  migrate(db)
  return db
}

/** 老库补列（SQLite 的 ALTER TABLE 只能加列，正好够用）。 */
function ensureColumn (db: Db, table: string, column: string, ddl: string): void {
  const cols = db.prepare(`PRAGMA table_info(${table})`).all() as Array<{ name: string }>
  if (!cols.some((c) => c.name === column)) db.exec(`ALTER TABLE ${table} ADD COLUMN ${ddl}`)
}

function migrate (db: Db): void {
  // 材料身份改成"物品形态"后，需要记录这一行由投影里哪些方块组成（溯源 / 提示用）
  ensureColumn(db, 'material', 'block_ids', 'block_ids TEXT')
  ensureColumn(db, 'material', 'note', 'note TEXT')
}

/** token 存 web\data\bridge-token.txt，首启自动生成（契约第 4 节）。 */
export function ensureBridgeToken (dataDir: string): string {
  mkdirSync(dataDir, { recursive: true })
  const file = join(dataDir, 'bridge-token.txt')
  if (existsSync(file)) {
    const t = readFileSync(file, 'utf8').trim()
    if (t.length > 0) return t
  }
  const token = randomBytes(16).toString('hex')
  writeFileSync(file, token + '\n', 'utf8')
  return token
}

export function nowIso (): string {
  return new Date().toISOString()
}

export function getMeta (db: Db, key: string): string | null {
  const row = db.prepare('SELECT value FROM meta WHERE key = ?').get(key) as { value: string } | undefined
  return row?.value ?? null
}

export function setMeta (db: Db, key: string, value: string): void {
  db.prepare('INSERT INTO meta(key, value) VALUES(?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value').run(key, value)
}

/** 备货量 = ceil(需求 × 倍率)（P3）。 */
export function prepareQty (demand: number, multiplier: number): number {
  return Math.ceil(demand * multiplier)
}

/** 可认领上限（P4）：默认严格 = 备货量；允许超领时放宽到 2 倍。 */
export function capFor (prepared: number, allowOverClaim: number): number {
  return allowOverClaim ? prepared * 2 : prepared
}

export interface ProjectSummary {
  id: number
  name: string
  fileName: string
  materialCount: number
  materialKinds: number
  uploader: string
  uploaderUuid: string | null
  updatedAt: string
  createdAt: string
  current: boolean
  multiplier: number
  allowOverClaim: boolean
  volume: { x: number; y: number; z: number }
  regionCount: number
  author: string
  progress: { prepared: number; cap: number; delivered: number; confirmed: number; percent: number }
}

export function listProjects (db: Db): ProjectSummary[] {
  const rows = db
    .prepare('SELECT * FROM project ORDER BY is_current DESC, updated_at DESC, id DESC')
    .all() as ProjectRow[]
  return rows.map((p) => projectSummary(db, p))
}

export function projectSummary (db: Db, p: ProjectRow): ProjectSummary {
  const agg = db
    .prepare(
      `SELECT COALESCE(SUM(cap),0) AS cap,
              COALESCE(SUM(prepared),0) AS prepared,
              COALESCE(SUM(delivered),0) AS delivered,
              COALESCE(SUM(confirmed),0) AS confirmed
         FROM material WHERE project_id = ?`
    )
    .get(p.id) as { cap: number; prepared: number; delivered: number; confirmed: number }
  return {
    id: p.id,
    name: p.name,
    fileName: p.file_name,
    materialCount: p.total_blocks,
    materialKinds: p.material_kinds,
    uploader: p.uploader,
    uploaderUuid: p.uploader_uuid,
    updatedAt: p.updated_at,
    createdAt: p.created_at,
    current: p.is_current === 1,
    multiplier: p.multiplier,
    allowOverClaim: p.allow_over_claim === 1,
    volume: { x: p.volume_x, y: p.volume_y, z: p.volume_z },
    regionCount: p.region_count,
    author: p.author,
    progress: {
      prepared: agg.prepared,
      cap: agg.cap,
      delivered: agg.delivered,
      confirmed: agg.confirmed,
      // 进度一律以「已入库 / 备货量」为准（P20）；进度条封顶 100%（P24 允许超入库，数字仍如实）
      percent: agg.cap > 0 ? Math.min(100, Math.round((agg.delivered / agg.cap) * 1000) / 10) : 0
    }
  }
}

export function getProject (db: Db, id: number): ProjectRow | undefined {
  return db.prepare('SELECT * FROM project WHERE id = ?').get(id) as ProjectRow | undefined
}

export function currentProject (db: Db): ProjectRow | undefined {
  return db.prepare('SELECT * FROM project WHERE is_current = 1 ORDER BY updated_at DESC LIMIT 1').get() as ProjectRow | undefined
}

/** 删除项目（管理员专属）：连带 material / claim，删完把当前项目落到最近更新的那个。 */
export function deleteProject (db: Db, id: number): boolean {
  const tx = db.transaction((pid: number) => {
    db.prepare('DELETE FROM claim WHERE project_id = ?').run(pid)
    db.prepare('DELETE FROM material WHERE project_id = ?').run(pid)
    const res = db.prepare('DELETE FROM project WHERE id = ?').run(pid)
    if (res.changes === 0) return false
    const next = db.prepare('SELECT id FROM project ORDER BY updated_at DESC LIMIT 1').get() as { id: number } | undefined
    db.prepare('UPDATE project SET is_current = 0').run()
    if (next) db.prepare('UPDATE project SET is_current = 1 WHERE id = ?').run(next.id)
    return true
  })
  return tx(id)
}

export function getMember (db: Db, uuid: string): MemberRow | undefined {
  return db.prepare('SELECT * FROM member WHERE uuid = ?').get(uuid) as MemberRow | undefined
}

/** 是否已存在管理员（用于「第一个成功登录的人自动成为管理员」）。 */
export function hasAdmin (db: Db): boolean {
  const row = db.prepare("SELECT COUNT(*) AS c FROM member WHERE role = 'admin'").get() as { c: number }
  return row.c > 0
}

export function setMemberName (db: Db, uuid: string, name: string): void {
  db.prepare('UPDATE member SET name = ? WHERE uuid = ?').run(name, uuid)
}

export function setCurrentProject (db: Db, id: number): void {
  const tx = db.transaction((pid: number) => {
    db.prepare('UPDATE project SET is_current = 0').run()
    db.prepare('UPDATE project SET is_current = 1 WHERE id = ?').run(pid)
  })
  tx(id)
}

export interface NewMaterial {
  materialId: string
  nameZh: string
  category: string
  demand: number
  /** 投影里构成这一行的方块（溯源用） */
  sources?: Array<{ blockId: string; count: number }>
  /** 构成备注（盆栽那种） */
  note?: string | null
}

export function insertProject (
  db: Db,
  info: {
    fileName: string
    name: string
    author: string
    uploader: string
    uploaderUuid: string | null
    totalBlocks: number
    volume: { x: number; y: number; z: number }
    regionCount: number
    multiplier: number
    materials: NewMaterial[]
  }
): number {
  const ts = nowIso()
  const tx = db.transaction((i: typeof info) => {
    const res = db
      .prepare(
        `INSERT INTO project (file_name, name, author, uploader, uploader_uuid, total_blocks, material_kinds,
            volume_x, volume_y, volume_z, region_count, multiplier, allow_over_claim, is_current, created_at, updated_at)
         VALUES (@fileName, @name, @author, @uploader, @uploaderUuid, @totalBlocks, @kinds,
            @vx, @vy, @vz, @regionCount, @multiplier, 0, 0, @ts, @ts)`
      )
      .run({
        fileName: i.fileName,
        name: i.name,
        author: i.author,
        uploader: i.uploader,
        uploaderUuid: i.uploaderUuid,
        totalBlocks: i.totalBlocks,
        kinds: i.materials.length,
        vx: i.volume.x,
        vy: i.volume.y,
        vz: i.volume.z,
        regionCount: i.regionCount,
        multiplier: i.multiplier,
        ts
      })
    const pid = Number(res.lastInsertRowid)
    const ins = db.prepare(
      `INSERT INTO material (project_id, material_id, name_zh, category, demand, prepared, cap, taken, delivered, last_delta, confirmed, block_ids, note, updated_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, 0, 0, 0, 0, ?, ?, ?)`
    )
    for (const m of i.materials) {
      const prepared = prepareQty(m.demand, i.multiplier)
      ins.run(
        pid,
        m.materialId,
        m.nameZh,
        m.category,
        m.demand,
        prepared,
        capFor(prepared, 0),
        m.sources && m.sources.length > 0 ? JSON.stringify(m.sources) : null,
        m.note ?? null,
        ts
      )
    }
    return pid
  })
  return tx(info)
}

export function listMaterials (db: Db, projectId: number): MaterialRow[] {
  return db
    .prepare('SELECT * FROM material WHERE project_id = ? ORDER BY demand DESC, material_id ASC')
    .all(projectId) as MaterialRow[]
}

/** 项目设置：倍率 / 是否允许超领 → 重算 prepared 与 cap。 */
export function updateProjectSettings (
  db: Db,
  projectId: number,
  patch: { multiplier?: number; allowOverClaim?: boolean }
): ProjectRow | undefined {
  const p = getProject(db, projectId)
  if (!p) return undefined
  const multiplier = patch.multiplier ?? p.multiplier
  const allow = patch.allowOverClaim === undefined ? p.allow_over_claim : patch.allowOverClaim ? 1 : 0
  const ts = nowIso()
  const tx = db.transaction(() => {
    db.prepare('UPDATE project SET multiplier = ?, allow_over_claim = ?, updated_at = ? WHERE id = ?').run(multiplier, allow, ts, projectId)
    db.prepare('UPDATE material SET prepared = CAST(CEIL(demand * ?) AS INTEGER), cap = CAST(CEIL(demand * ?) AS INTEGER) * ?, updated_at = ? WHERE project_id = ?').run(
      multiplier,
      multiplier,
      allow ? 2 : 1,
      ts,
      projectId
    )
    // 倍率下调时，已认领量可能超过新上限 —— 保留已发生的认领（不静默吞掉玩家劳动），
    // 只保证后续认领被新上限卡住；cap 可能 < taken，此时该材料不可再领。
    db.prepare('UPDATE material SET updated_at = ? WHERE project_id = ?').run(ts, projectId)
  })
  tx()
  return getProject(db, projectId)
}

export interface ClaimResultItem {
  materialId: string
  ok: boolean
  requested: number
  accepted: number
  remaining: number
  reason?: string
}

/**
 * 认领：单条原子 SQL 完成"截取 + 记账"，不可能超领。
 * allowOverClaim 只影响 cap 列，SQL 本身不变。
 */
export function claimMaterials (
  db: Db,
  args: { projectId: number; playerUuid: string; playerName: string; items: Array<{ materialId: string; amount: number }> }
): { items: ClaimResultItem[]; claimedTotal: number } {
  const ts = nowIso()
  const stmt = db.prepare(
    `UPDATE material
        SET last_delta = MIN(@req, cap - taken),
            taken      = taken + MIN(@req, cap - taken),
            updated_at = @ts
      WHERE project_id = @pid AND material_id = @mid AND taken < cap
      RETURNING taken, last_delta`
  )
  const exists = db.prepare('SELECT id, cap, taken FROM material WHERE project_id = ? AND material_id = ?')
  const upsert = db.prepare(
    `INSERT INTO claim (project_id, material_id, player_uuid, player_name, amount, prepared, delivered, confirmed, created_at, updated_at)
     VALUES (@pid, @mid, @uuid, @name, @amount, 0, 0, 0, @ts, @ts)
     ON CONFLICT(project_id, material_id, player_uuid)
       DO UPDATE SET amount = amount + excluded.amount, player_name = excluded.player_name, updated_at = excluded.updated_at`
  )
  const results: ClaimResultItem[] = []
  let claimedTotal = 0
  const tx = db.transaction((a: typeof args) => {
    for (const it of a.items) {
      const req = Math.trunc(it.amount)
      const meta = exists.get(a.projectId, it.materialId) as { id: number; cap: number; taken: number } | undefined
      if (!meta) {
        results.push({ materialId: it.materialId, ok: false, requested: req, accepted: 0, remaining: 0, reason: 'unknown_material' })
        continue
      }
      if (!Number.isFinite(req) || req <= 0) {
        results.push({
          materialId: it.materialId,
          ok: false,
          requested: Number.isFinite(req) ? req : 0,
          accepted: 0,
          remaining: Math.max(0, meta.cap - meta.taken),
          reason: 'invalid_amount'
        })
        continue
      }
      const row = stmt.get({ req, pid: a.projectId, mid: it.materialId, ts }) as
        | { taken: number; last_delta: number }
        | undefined
      if (!row) {
        results.push({
          materialId: it.materialId,
          ok: false,
          requested: req,
          accepted: 0,
          remaining: Math.max(0, meta.cap - meta.taken),
          reason: 'exceeds_cap'
        })
        continue
      }
      const accepted = row.last_delta
      upsert.run({ pid: a.projectId, mid: it.materialId, uuid: a.playerUuid, name: a.playerName, amount: accepted, ts })
      claimedTotal += accepted
      results.push({
        materialId: it.materialId,
        ok: true,
        requested: req,
        accepted,
        remaining: Math.max(0, meta.cap - row.taken),
        ...(accepted < req ? { reason: 'clamped_to_remaining' } : {})
      })
    }
  })
  tx(args)
  return { items: results, claimedTotal }
}

export interface ClaimRowView extends ClaimRow {
  name_zh: string
  category: string
  cap: number
  taken: number
}

export function listClaims (db: Db, args: { projectId?: number; playerUuid?: string }): ClaimRowView[] {
  const where: string[] = []
  const params: unknown[] = []
  if (args.projectId !== undefined) {
    where.push('c.project_id = ?')
    params.push(args.projectId)
  }
  if (args.playerUuid !== undefined) {
    where.push('c.player_uuid = ?')
    params.push(args.playerUuid)
  }
  const sql = `SELECT c.*, m.name_zh, m.category, m.cap, m.taken
                 FROM claim c JOIN material m ON m.project_id = c.project_id AND m.material_id = c.material_id
                ${where.length ? 'WHERE ' + where.join(' AND ') : ''}
                ORDER BY c.updated_at DESC`
  return db.prepare(sql).all(...params) as ClaimRowView[]
}

/** 找当前项目里某玩家的认领行。 */
export function findClaim (db: Db, projectId: number, materialId: string, playerUuid: string): ClaimRow | undefined {
  return db
    .prepare('SELECT * FROM claim WHERE project_id = ? AND material_id = ? AND player_uuid = ?')
    .get(projectId, materialId, playerUuid) as ClaimRow | undefined
}

/**
 * 跨项目找该玩家对某材料的认领行（最近更新的那条）。
 * 用途：`/api/v1/ingest` 请求体里没有 projectId（冻结契约如此），当前项目里没有认领行时按这条兜底，
 * 并在响应里回 `projectId` 标明实际记到了哪个项目 —— 否则多项目下"入库记到旧项目、HUD 不动"。
 */
export function findLatestClaimAnyProject (db: Db, materialId: string, playerUuid: string): ClaimRow | undefined {
  return db
    .prepare('SELECT * FROM claim WHERE material_id = ? AND player_uuid = ? ORDER BY updated_at DESC, id DESC LIMIT 1')
    .get(materialId, playerUuid) as ClaimRow | undefined
}

/**
 * 刷新某条认领行的 confirmed（P21）：**已入库即确认**。
 * 原来 `MIN(prepared, delivered, amount)` 依赖模组上报 prepared，但模组从不上报 → confirmed 恒 0
 * → 游戏内 HUD 每条完成任务都挂一句"网页待确认"，纯噪音。
 * 现在 confirmed = MIN(delivered, amount)；`prepared`（已备）退化为独立的信息字段。
 */
export function refreshConfirmed (db: Db, claimId: number): void {
  db.prepare(
    `UPDATE claim
        SET confirmed = MIN(delivered, amount)
      WHERE id = ?`
  ).run(claimId)
}

export function upsertMember (db: Db, uuid: string, name: string, role = 'hauler'): { member: MemberRow; created: boolean } {
  const ts = nowIso()
  const existing = db.prepare('SELECT * FROM member WHERE uuid = ?').get(uuid) as MemberRow | undefined
  if (existing) {
    db.prepare('UPDATE member SET name = ?, last_seen = ? WHERE uuid = ?').run(name || existing.name, ts, uuid)
    return { member: { ...existing, name: name || existing.name, last_seen: ts }, created: false }
  }
  db.prepare('INSERT INTO member (uuid, name, role, bound_at, last_seen) VALUES (?, ?, ?, ?, ?)').run(uuid, name, role, ts, ts)
  return { member: { uuid, name, role, bound_at: ts, last_seen: ts }, created: true }
}

export function touchMember (db: Db, uuid: string): void {
  db.prepare('UPDATE member SET last_seen = ? WHERE uuid = ?').run(nowIso(), uuid)
}

export function listMembers (db: Db, onlineWindowMs = 90_000): Array<MemberRow & { online: boolean }> {
  const rows = db.prepare('SELECT * FROM member ORDER BY last_seen DESC').all() as MemberRow[]
  const cutoff = Date.now() - onlineWindowMs
  return rows.map((m) => ({ ...m, online: Date.parse(m.last_seen) >= cutoff }))
}

export function setMemberRole (db: Db, uuid: string, role: string): boolean {
  return db.prepare('UPDATE member SET role = ? WHERE uuid = ?').run(role, uuid).changes > 0
}

export function removeMember (db: Db, uuid: string): boolean {
  return db.prepare('DELETE FROM member WHERE uuid = ?').run(uuid).changes > 0
}

/** 项目级统计（进度页 4 张卡 + 6 个分类）。进度一律 = 已入库 / 备货量（P20）。 */
export function projectProgress (db: Db, projectId: number) {
  const totals = db
    .prepare(
      `SELECT COALESCE(SUM(demand),0) AS demand,
              COALESCE(SUM(prepared),0) AS prepared,
              COALESCE(SUM(cap),0) AS cap,
              COALESCE(SUM(taken),0) AS taken,
              COALESCE(SUM(delivered),0) AS delivered,
              COALESCE(SUM(confirmed),0) AS confirmed,
              COUNT(*) AS kinds,
              SUM(CASE WHEN delivered >= cap AND cap > 0 THEN 1 ELSE 0 END) AS doneKinds
         FROM material WHERE project_id = ?`
    )
    .get(projectId) as any
  const cats = db
    .prepare(
      `SELECT category,
              COUNT(*) AS kinds,
              COALESCE(SUM(demand),0) AS demand,
              COALESCE(SUM(prepared),0) AS prepared,
              COALESCE(SUM(cap),0) AS cap,
              COALESCE(SUM(taken),0) AS taken,
              COALESCE(SUM(delivered),0) AS delivered,
              COALESCE(SUM(confirmed),0) AS confirmed
         FROM material WHERE project_id = ? GROUP BY category`
    )
    .all(projectId) as any[]
  const claimAgg = db
    .prepare('SELECT COUNT(*) AS tasks, COALESCE(SUM(amount),0) AS claimed, COUNT(DISTINCT player_uuid) AS players FROM claim WHERE project_id = ?')
    .get(projectId) as any
  return { totals, categories: cats, claims: claimAgg }
}
