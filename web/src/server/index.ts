/**
 * HTTP 服务：冻结契约（/api/v1/*）+ 控制台自用端点（/api/console/*）。
 * 端口 8787，只监听 127.0.0.1；鉴权头 X-Bridge-Token，token 存 web\data\bridge-token.txt。
 */
import { createServer, type IncomingMessage, type Server, type ServerResponse } from 'node:http'
import { createReadStream, existsSync, readFileSync, statSync } from 'node:fs'
import { extname, join, normalize, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import type { Db } from './db.js'
import {
  capFor,
  claimMaterials,
  currentProject,
  deleteProject,
  ensureBridgeToken,
  getProject,
  insertProject,
  listClaims,
  listMaterials,
  listMembers,
  listProjects,
  openDb,
  prepareQty,
  projectProgress,
  removeMember,
  setCurrentProject,
  setMemberRole,
  touchMember,
  updateProjectSettings,
  upsertMember
} from './db.js'
import { handshake, ingest, normalizeConfirmed, prepare, syncMaterialAggregates, tasksFor } from './bridge.js'
import {
  consumePairCode,
  destroySession,
  ensureSession,
  isAdmin,
  isStaff,
  issuePairCode,
  loginAs,
  pruneExpired,
  publicUser,
  type SessionRow
} from './auth.js'
import { msConfigFromEnv, msConfigured, msPoll, msSetupHint, msStart } from './microsoft.js'
import { parseLitematicBuffer, selfCheck } from './litematic.js'
import { parseMultipart } from './multipart.js'
import { categoryOf, loadLibraryNames, nameZh } from '../shared/materials.js'
import { aggregateByMaterialItem, summarizeMaterial, type BlockSource } from '../shared/materialItems.js'
import { rekeyMaterialsToItems } from './rekey.js'
import { toBoxStackItem } from '../shared/units.js'

export const APP_VERSION = '1.0.0'
export const DEFAULT_PORT = 8787

export interface AppContext {
  db: Db
  token: string
  dataDir: string
  version: string
}

/**
 * 载入图标库的中文名（public/icons/index.json，由 scripts/sync-icons.mjs 从 F:\xiangmu\mod\图标库 同步过来）。
 * 它覆盖全部方块/物品，用作 nameZh 的最高优先级来源，避免出现 amethyst_cluster 这类英文 id。
 */
export function loadIconLibraryNames (cwd: string = process.cwd()): number {
  try {
    const p = resolve(cwd, 'public', 'icons', 'index.json')
    if (!existsSync(p)) return 0
    const j = JSON.parse(readFileSync(p, 'utf8')) as { names?: Record<string, string> }
    const names = j.names ?? {}
    loadLibraryNames(Object.keys(names).length ? names : null)
    return Object.keys(names).length
  } catch (err) {
    console.warn('[方块清单] 图标库中文名载入失败：', (err as Error).message)
    return 0
  }
}

/** 把历史数据里「名字还是英文 id」的材料刷成图标库里的中文名。幂等，只动这类行。 */
export function backfillMaterialNames (db: Db): number {
  const rows = db.prepare('SELECT id, material_id, name_zh FROM material').all() as Array<{ id: number; material_id: string; name_zh: string }>
  const upd = db.prepare('UPDATE material SET name_zh = ?, updated_at = ? WHERE id = ?')
  const ts = new Date().toISOString()
  let n = 0
  for (const r of rows) {
    if (!/^[a-z0-9_]+$/.test(r.name_zh)) continue          // 已经是中文，跳过
    const better = nameZh(r.material_id)
    if (better && better !== r.name_zh && !/^[a-z0-9_]+$/.test(better)) {
      upd.run(better, ts, r.id)
      n++
    }
  }
  return n
}

export function createAppContext (opts: { dataDir: string; dbPath?: string }): AppContext {
  const dbPath = opts.dbPath ?? join(opts.dataDir, 'checklist.db')
  const db = openDb(dbPath)
  const token = ensureBridgeToken(opts.dataDir)
  return { db, token, dataDir: opts.dataDir, version: APP_VERSION }
}

interface Ctx {
  req: IncomingMessage
  res: ServerResponse
  url: URL
  params: Record<string, string>
  body: any
  raw: Buffer
  app: AppContext
  session: SessionRow | null
}

/**
 * 访问级别：
 *  · public —— 完全公开（/api/health）
 *  · anon   —— 公开，但需要（可以是匿名的）浏览器会话：会话/配对码/微软登录
 *  · token  —— 模组端，X-Bridge-Token
 *  · user   —— 登录即可（认领 / 上报 / 导入 / 读数据）
 *  · admin  —— 管理员专属（设置 / 成员 / 删项目）
 *  · local  —— 本机直连（运维与验收用的裸 curl）放行，经反代（带 X-Forwarded-For）则要求登录
 */
type Access = 'public' | 'anon' | 'token' | 'user' | 'admin' | 'local'

interface Route {
  method: string
  path: string
  access: Access
  handler: (ctx: Ctx) => unknown | Promise<unknown>
}

const routes: Route[] = []
/** 第三个参数沿用旧写法：true = 模组 token，false = 公开。 */
function route (method: string, path: string, access: boolean | Access, handler: Route['handler']): void {
  const normalized: Access = typeof access === 'boolean' ? (access ? 'token' : 'public') : access
  routes.push({ method, path, access: normalized, handler })
}

/** 本机直连判定：回环地址且没有反代转发头（nginx 会带 X-Forwarded-For）。 */
export function isLocalOperator (req: IncomingMessage): boolean {
  const addr = req.socket.remoteAddress ?? ''
  const loopback = addr === '127.0.0.1' || addr === '::1' || addr === '::ffff:127.0.0.1'
  if (!loopback) return false
  if (req.headers['x-forwarded-for'] || req.headers['x-real-ip'] || req.headers['forwarded']) return false
  return true
}

class HttpError extends Error {
  status: number
  payload: unknown
  constructor (status: number, payload: unknown) {
    super(typeof payload === 'string' ? payload : JSON.stringify(payload))
    this.status = status
    this.payload = payload
  }
}

/** 认领：同时挂在冻结命名空间与控制台命名空间下（同一个实现）。 */
function claimHandler (ctx: Ctx): unknown {
  const b = ctx.body ?? {}
  const project = b.projectId ? getProject(ctx.app.db, Number(b.projectId)) : currentProject(ctx.app.db)
  if (!project) throw new HttpError(404, { ok: false, error: 'no_active_project' })
  const playerUuid = String(b.playerUuid ?? '').trim()
  if (!playerUuid) throw new HttpError(400, { ok: false, error: 'missing_playerUuid' })
  const playerName = String(b.playerName ?? playerUuid.slice(0, 8))
  let items: Array<{ materialId: string; amount: number }> = []
  if (Array.isArray(b.items)) {
    items = b.items.map((i: any) => ({ materialId: String(i?.materialId ?? ''), amount: Number(i?.amount ?? 0) }))
  } else if (b.materialId !== undefined) {
    items = [{ materialId: String(b.materialId), amount: Number(b.amount ?? 0) }]
  }
  if (items.length === 0) throw new HttpError(400, { ok: false, error: 'empty_items' })
  const result = claimMaterials(ctx.app.db, { projectId: project.id, playerUuid, playerName, items })
  return {
    ok: true,
    projectId: project.id,
    claimedTotal: result.claimedTotal,
    items: result.items,
    accepted: result.items.filter((i) => i.ok).map((i) => ({ materialId: i.materialId, accepted: i.accepted, remaining: i.remaining })),
    rejected: result.items.filter((i) => !i.ok).map((i) => ({ materialId: i.materialId, reason: i.reason ?? 'rejected' }))
  }
}

function materialSources (m: { block_ids: string | null; material_id: string; demand: number }): BlockSource[] {
  if (m.block_ids) {
    try {
      const parsed = JSON.parse(m.block_ids) as BlockSource[]
      if (Array.isArray(parsed) && parsed.length > 0) return parsed
    } catch {
      /* 坏数据就按单方块处理 */
    }
  }
  return [{ blockId: m.material_id, count: m.demand }]
}

function materialView (m: ReturnType<typeof listMaterials>[number], claimerNames: Map<string, string[]>) {
  const remaining = Math.max(0, m.cap - m.taken)
  const rawPercent = m.cap > 0 ? Math.round((m.delivered / m.cap) * 1000) / 10 : 0
  const surplus = Math.max(0, m.delivered - m.cap)
  const sources = materialSources(m)
  return {
    materialId: m.material_id,
    nameZh: m.name_zh,
    category: m.category,
    demand: m.demand,
    prepared: m.prepared,
    cap: m.cap,
    taken: m.taken,
    remaining,
    // P24：已入库是**真实数字**（允许超过备货量，不截断）
    delivered: m.delivered,
    confirmed: m.confirmed,
    boxStackItem: toBoxStackItem(m.prepared),
    box: toBoxStackItem(m.prepared).box,
    stack: toBoxStackItem(m.prepared).stack,
    item: toBoxStackItem(m.prepared).item,
    // 进度条封顶 100%（不会画出 167% 的条），但 delivered / surplus 如实给
    percent: Math.min(100, rawPercent),
    confirmedPercent: Math.min(100, m.cap > 0 ? Math.round((m.confirmed / m.cap) * 1000) / 10 : 0),
    /** 是否超设备货量（用户要的"我入库了 100、投影只要 60"就要能看出来） */
    over: surplus > 0,
    /** 超出的数量 = max(0, delivered - cap) */
    surplus,
    /** 投影里构成这一行材料的方块（溯源：redstone_wire×123 …） */
    blockIds: sources.map((s) => s.blockId),
    sources,
    /** 构成备注（盆栽：花盆×1 + 蒲公英×1） */
    note: m.note ?? null,
    claimers: claimerNames.get(m.material_id) ?? [],
    status: m.delivered >= m.cap && m.cap > 0 ? 'done' : m.taken > 0 || m.delivered > 0 ? 'active' : 'idle'
  }
}

function claimerMap (db: Db, projectId: number): Map<string, string[]> {
  const rows = db.prepare('SELECT material_id, player_name FROM claim WHERE project_id = ? ORDER BY updated_at ASC').all(projectId) as Array<{
    material_id: string
    player_name: string
  }>
  const map = new Map<string, string[]>()
  for (const r of rows) {
    const list = map.get(r.material_id) ?? []
    list.push(r.player_name)
    map.set(r.material_id, list)
  }
  return map
}

function registerRoutes (): void {
  // ——————————————————— 冻结契约 ———————————————————
  route('GET', '/api/health', false, () => ({ ok: true, version: APP_VERSION }))

  route('POST', '/api/v1/handshake', true, (ctx) => handshake(ctx.app.db, ctx.body ?? {}))

  route('GET', '/api/v1/tasks', true, (ctx) => tasksFor(ctx.app.db, ctx.url.searchParams.get('playerUuid') ?? ''))

  route('POST', '/api/v1/ingest', true, (ctx) => ingest(ctx.app.db, ctx.body ?? {}))

  route('POST', '/api/v1/prepare', true, (ctx) => {
    const r = prepare(ctx.app.db, ctx.body ?? {})
    if (!r.ok) throw new HttpError(404, r)
    return r
  })

  // 游戏内配对码核销（模组端，带 X-Bridge-Token）：把领码的那个浏览器会话登录成该 UUID
  route('POST', '/api/v1/pair', true, (ctx) => {
    const b = ctx.body ?? {}
    const code = String(b.code ?? '').trim()
    const playerUuid = String(b.playerUuid ?? '').trim()
    const playerName = String(b.playerName ?? '').trim()
    if (!code) throw new HttpError(400, { ok: false, error: 'missing_code' })
    if (!playerUuid) throw new HttpError(400, { ok: false, error: 'missing_playerUuid' })
    const r = consumePairCode(ctx.app.db, code, { uuid: playerUuid, name: playerName || playerUuid.slice(0, 8) })
    if (!r.ok) throw new HttpError(404, { ok: false, error: 'code_not_found' })
    return { ok: true, bound: true, playerName: r.user.name }
  })

  // 本机直连免登录（验收方 curl -F 上传投影走这条），经反代一律要登录
  route('POST', '/api/v1/projects', 'local', uploadProject)

  route('GET', '/api/v1/projects', 'local', (ctx) => ({
    projects: listProjects(ctx.app.db),
    currentProjectId: currentProject(ctx.app.db)?.id ?? null
  }))

  // 认领同时挂在 /api/v1/claims 与 /api/console/claims（同一实现，契约未改）
  route('POST', '/api/v1/claims', 'local', claimHandler)
  route('GET', '/api/v1/claims', 'local', (ctx) => {
    const projectId = Number(ctx.url.searchParams.get('projectId') ?? currentProject(ctx.app.db)?.id ?? 0)
    const playerUuid = ctx.url.searchParams.get('playerUuid') ?? undefined
    return { claims: projectId ? listClaims(ctx.app.db, { projectId, playerUuid }) : [] }
  })

  // ——————————————————— 身份（免登录可访问） ———————————————————
  route('GET', '/api/console/session', 'anon', (ctx) => ({
    ok: true,
    user: publicUser(ctx.session),
    staff: isStaff(ctx.session)
  }))

  route('POST', '/api/console/logout', 'anon', (ctx) => {
    if (ctx.session) destroySession(ctx.app.db, ctx.session.sid)
    ctx.res.setHeader('Set-Cookie', 'sid=; Path=/; HttpOnly; SameSite=Lax; Max-Age=0')
    return { ok: true }
  })

  route('POST', '/api/console/pair/new', 'anon', (ctx) => {
    const row = issuePairCode(ctx.app.db, ctx.session!.sid)
    return { ok: true, code: row.code, expiresAt: row.expires_at }
  })

  route('GET', '/api/auth/microsoft/start', 'anon', async () => {
    const cfg = msConfigFromEnv()
    if (!msConfigured(cfg)) {
      throw new HttpError(501, { ok: false, error: 'ms_not_configured', message: msSetupHint(cfg.publicBaseUrl) })
    }
    const r = await msStart(cfg)
    return {
      ok: true,
      userCode: r.userCode,
      verificationUri: r.verificationUri,
      deviceCode: r.deviceCode,
      interval: r.interval,
      expiresIn: r.expiresIn,
      message: r.message
    }
  })

  route('POST', '/api/auth/microsoft/start', 'anon', async () => {
    const cfg = msConfigFromEnv()
    if (!msConfigured(cfg)) {
      throw new HttpError(501, { ok: false, error: 'ms_not_configured', message: msSetupHint(cfg.publicBaseUrl) })
    }
    const r = await msStart(cfg)
    return { ok: true, userCode: r.userCode, verificationUri: r.verificationUri, deviceCode: r.deviceCode, interval: r.interval, expiresIn: r.expiresIn, message: r.message }
  })

  route('GET', '/api/auth/microsoft/config', 'anon', () => {
    const cfg = msConfigFromEnv()
    return { ok: true, configured: msConfigured(cfg), tenant: cfg.tenant, publicBaseUrl: cfg.publicBaseUrl, hint: msConfigured(cfg) ? '' : msSetupHint(cfg.publicBaseUrl) }
  })

  route('POST', '/api/auth/microsoft/poll', 'anon', async (ctx) => {
    const cfg = msConfigFromEnv()
    if (!msConfigured(cfg)) {
      throw new HttpError(501, { ok: false, error: 'ms_not_configured', message: msSetupHint(cfg.publicBaseUrl) })
    }
    const deviceCode = String(ctx.body?.deviceCode ?? '').trim()
    const outcome = await msPoll(cfg, deviceCode)
    switch (outcome.kind) {
      case 'pending':
        return { ok: true, status: 'pending' }
      case 'slow_down':
        return { ok: true, status: 'slow_down' }
      case 'expired':
        return { ok: true, status: 'expired' }
      case 'denied':
        return { ok: true, status: 'expired', message: outcome.message }
      case 'error':
        return { ok: false, status: 'error', error: outcome.code, message: outcome.message }
      case 'done': {
        const user = loginAs(ctx.app.db, ctx.session!.sid, outcome.profile.uuid, outcome.profile.name, 'microsoft')
        return { ok: true, status: 'done', user }
      }
    }
  })

  // ——————————————————— 控制台（登录后可用） ———————————————————
  route('GET', '/api/console/state', 'user', (ctx) => {
    const db = ctx.app.db
    const project = currentProject(db)
    const members = listMembers(db)
    const view = project ? projectSummaryView(db, project.id) : null
    return {
      version: APP_VERSION,
      ...(view ?? { project: null, cards: null, totals: null, categories: [], materials: [] }),
      ok: true,
      projects: listProjects(db),
      members,
      online: members.filter((m) => m.online).length,
      user: publicUser(ctx.session),
      staff: isStaff(ctx.session)
    }
  })

  route('GET', '/api/console/projects', 'user', (ctx) => ({
    projects: listProjects(ctx.app.db),
    currentProjectId: currentProject(ctx.app.db)?.id ?? null
  }))

  route('POST', '/api/console/projects/:id/activate', 'user', (ctx) => {
    const id = Number(ctx.params.id)
    if (!getProject(ctx.app.db, id)) throw new HttpError(404, { ok: false, error: 'project_not_found' })
    setCurrentProject(ctx.app.db, id)
    return { ok: true, projectId: id }
  })

  // 删项目：管理员专属
  route('DELETE', '/api/console/projects/:id', 'admin', (ctx) => {
    const id = Number(ctx.params.id)
    if (!deleteProject(ctx.app.db, id)) throw new HttpError(404, { ok: false, error: 'project_not_found' })
    return { ok: true, projectId: id, projects: listProjects(ctx.app.db) }
  })

  route('GET', '/api/console/projects/:id/materials', 'user', (ctx) => {
    const id = Number(ctx.params.id)
    const p = getProject(ctx.app.db, id)
    if (!p) throw new HttpError(404, { ok: false, error: 'project_not_found' })
    const names = claimerMap(ctx.app.db, id)
    const materials = listMaterials(ctx.app.db, id).map((m) => materialView(m, names))
    return { ok: true, projectId: id, materials }
  })

  route('GET', '/api/console/projects/:id/progress', 'user', (ctx) => {
    const id = Number(ctx.params.id)
    return projectSummaryView(ctx.app.db, id)
  })

  // 改设置：管理员专属
  route('PUT', '/api/console/projects/:id/settings', 'admin', (ctx) => {
    const id = Number(ctx.params.id)
    const b = ctx.body ?? {}
    const patch: { multiplier?: number; allowOverClaim?: boolean } = {}
    if (b.multiplier !== undefined) {
      const mult = Number(b.multiplier)
      if (!Number.isFinite(mult) || mult <= 0) throw new HttpError(400, { ok: false, error: 'invalid_multiplier' })
      patch.multiplier = mult
    }
    if (b.allowOverClaim !== undefined) patch.allowOverClaim = Boolean(b.allowOverClaim)
    const p = updateProjectSettings(ctx.app.db, id, patch)
    if (!p) throw new HttpError(404, { ok: false, error: 'project_not_found' })
    return { ...projectSummaryView(ctx.app.db, id), ok: true }
  })

  route('POST', '/api/console/claims', 'user', claimHandler)

  // 网页端手工上报"已备"（模组端走 /api/v1/prepare + X-Bridge-Token）
  route('POST', '/api/console/prepare', 'user', (ctx) => {
    const r = prepare(ctx.app.db, ctx.body ?? {})
    if (!r.ok) throw new HttpError(404, r)
    return r
  })

  route('GET', '/api/console/claims', 'user', (ctx) => {
    const projectId = Number(ctx.url.searchParams.get('projectId') ?? currentProject(ctx.app.db)?.id ?? 0)
    const playerUuid = ctx.url.searchParams.get('playerUuid') ?? undefined
    return { claims: projectId ? listClaims(ctx.app.db, { projectId, playerUuid }) : [] }
  })

  route('GET', '/api/console/members', 'user', (ctx) => ({ members: listMembers(ctx.app.db) }))

  // 在线客户端：**仅供展示**（谁在线）。身份一律走会话/配对码/微软登录，
  // 不再有"点谁是谁"的绑定入口 —— 公网多用户下那是冒充入口。
  route('GET', '/api/console/online', 'user', (ctx) => {
    const members = listMembers(ctx.app.db)
    return {
      online: members.filter((m) => m.online).map((m) => ({ uuid: m.uuid, name: m.name, lastSeen: m.last_seen })),
      recent: members.slice(0, 20).map((m) => ({ uuid: m.uuid, name: m.name, lastSeen: m.last_seen, online: m.online }))
    }
  })

  // 成员管理：管理员专属
  route('POST', '/api/console/members', 'admin', (ctx) => {
    const b = ctx.body ?? {}
    const uuid = String(b.uuid ?? '').trim()
    if (!uuid) throw new HttpError(400, { ok: false, error: 'missing_uuid' })
    const { member, created } = upsertMember(ctx.app.db, uuid, String(b.name ?? uuid.slice(0, 8)), String(b.role ?? 'hauler'))
    return { ok: true, member, created }
  })

  route('PATCH', '/api/console/members/:uuid', 'admin', (ctx) => {
    const role = String(ctx.body?.role ?? '')
    if (!['admin', 'hauler'].includes(role)) throw new HttpError(400, { ok: false, error: 'invalid_role' })
    if (!setMemberRole(ctx.app.db, ctx.params.uuid, role)) throw new HttpError(404, { ok: false, error: 'member_not_found' })
    return { ok: true, members: listMembers(ctx.app.db) }
  })

  route('DELETE', '/api/console/members/:uuid', 'admin', (ctx) => {
    if (!removeMember(ctx.app.db, ctx.params.uuid)) throw new HttpError(404, { ok: false, error: 'member_not_found' })
    return { ok: true, members: listMembers(ctx.app.db) }
  })

  route('GET', '/api/console/tasks', 'user', (ctx) => tasksFor(ctx.app.db, ctx.url.searchParams.get('playerUuid') ?? ''))

  route('POST', '/api/console/heartbeat', 'user', (ctx) => {
    const uuid = String(ctx.body?.playerUuid ?? '').trim()
    if (uuid) touchMember(ctx.app.db, uuid)
    return { ok: true }
  })
}

function projectSummaryView (db: Db, id: number) {
  const p = getProject(db, id)
  if (!p) throw new HttpError(404, { ok: false, error: 'project_not_found' })
  const names = claimerMap(db, id)
  const materials = listMaterials(db, id).map((m) => materialView(m, names))
  const prog = projectProgress(db, id)
  const members = listMembers(db)
  const t = prog.totals
  // 进度 = 已入库 / 备货量（P20），进度条封顶 100%（P24：delivered 是真实数字，可能超过备货量）
  const percent = Math.min(100, t.cap > 0 ? Math.round((t.delivered / t.cap) * 1000) / 10 : 0)
  const confirmedPercent = Math.min(100, t.cap > 0 ? Math.round((t.confirmed / t.cap) * 1000) / 10 : 0)
  const dispatched = Math.min(100, t.prepared > 0 ? Math.round((t.taken / t.prepared) * 1000) / 10 : 0)
  const surplus = Math.max(0, t.delivered - t.cap)
  const lastSync = new Date().toISOString()
  return {
    ok: true,
    project: {
      id: p.id,
      name: p.name,
      fileName: p.file_name,
      author: p.author,
      uploader: p.uploader,
      multiplier: p.multiplier,
      allowOverClaim: p.allow_over_claim === 1,
      volume: { x: p.volume_x, y: p.volume_y, z: p.volume_z },
      regionCount: p.region_count,
      updatedAt: p.updated_at
    },
    cards: {
      // 整体完成 = 已入库 / 备货量（P20，与材料行、游戏内 HUD 同一口径）
      overall: { percent, delivered: t.delivered, prepared: t.prepared, cap: t.cap, confirmed: t.confirmed },
      dispatched: { percent: dispatched, taken: t.taken, prepared: t.prepared },
      delivered: { count: t.delivered, prepared: t.prepared, confirmed: t.confirmed },
      kinds: { total: t.kinds, tasks: prog.claims.tasks, multiplier: p.multiplier, doneKinds: t.doneKinds, players: prog.claims.players }
    },
    totals: {
      demand: t.demand,
      prepared: t.prepared,
      cap: t.cap,
      taken: t.taken,
      delivered: t.delivered,
      confirmed: t.confirmed,
      kinds: t.kinds,
      percent,
      confirmedPercent,
      surplus
    },
    categories: prog.categories.map((c: any) => ({
      category: c.category,
      kinds: c.kinds,
      demand: c.demand,
      prepared: c.prepared,
      cap: c.cap,
      taken: c.taken,
      delivered: c.delivered,
      confirmed: c.confirmed,
      percent: Math.min(100, c.cap > 0 ? Math.round((c.delivered / c.cap) * 1000) / 10 : 0),
      confirmedPercent: Math.min(100, c.cap > 0 ? Math.round((c.confirmed / c.cap) * 1000) / 10 : 0),
      surplus: Math.max(0, c.delivered - c.cap)
    })),
    materials,
    members: { online: members.filter((m) => m.online).length, total: members.length, list: members },
    automation: {
      status: members.some((m) => m.online) ? 'waiting_server_config' : 'idle',
      statusText: members.some((m) => m.online) ? '等待服务端配置' : '暂无客户端连接',
      clientConnected: members.filter((m) => m.online).length,
      note: `检测到 ${members.filter((m) => m.online).length} 个客户端连接，任务可继续回传进度。`,
      bridge: 'Superwy 未连接 · 网页进度仍可手动更新'
    },
    lastSync
  }
}

async function uploadProject (ctx: Ctx): Promise<unknown> {
  const ct = ctx.req.headers['content-type']
  let fileBuf: Buffer | null = null
  let fileName = 'upload.litematic'
  let uploader = 'zxdnb'
  if (ct && ct.includes('multipart/form-data')) {
    for (const part of parseMultipart(ctx.raw, ct)) {
      if (part.filename !== null && (part.name === 'file' || !fileBuf)) {
        fileBuf = part.data
        if (part.filename) fileName = part.filename
      } else if (part.name === 'uploader') {
        uploader = part.data.toString('utf8').trim() || uploader
      } else if (part.name === 'name') {
        fileName = `${part.data.toString('utf8').trim()}.litematic`
      }
    }
  } else if (ctx.raw.length > 0) {
    fileBuf = ctx.raw
  }
  if (!fileBuf || fileBuf.length === 0) throw new HttpError(400, { ok: false, error: 'missing_file_field' })

  const parsed = await parseLitematicBuffer(fileBuf, fileName)
  const check = selfCheck(parsed)
  if (!check.ok) throw new HttpError(422, { ok: false, error: 'self_check_failed', details: check.errors })
  const baseName = fileName.replace(/\.litematic$/i, '')
  const aggregated = aggregateByMaterialItem(parsed.materials, (id) => nameZh(id))
  const pid = insertProject(ctx.app.db, {
    fileName,
    name: parsed.name || baseName,
    author: parsed.author,
    uploader,
    uploaderUuid: null,
    totalBlocks: parsed.countedBlocks,
    volume: parsed.enclosingSize,
    regionCount: parsed.regionCount,
    multiplier: 1.25,
    // 材料身份照投影 mod（Litematica）的口径：**Block.asItem()**（物品形态），
    // 同一物品的多个方块 id 合成一行（红石线→红石、墙告示牌→告示牌、海带植株→海带…），
    // 数量仍是方块个数累加（不做合成折算）。
    materials: aggregated.map((agg) => {
      const summary = summarizeMaterial(agg.materialId, agg.sources, (id) => nameZh(id))
      return {
        materialId: agg.materialId,
        nameZh: summary.nameZh,
        category: categoryOf(agg.materialId),
        demand: agg.demand,
        sources: agg.sources,
        note: summary.note
      }
    })
  })
  // 最近上传的项目自动成为当前项目（"最近更新的项目优先显示"）
  setCurrentProject(ctx.app.db, pid)
  return {
    ok: true,
    projectId: pid,
    fileName,
    materialCount: parsed.countedBlocks,
    /** 材料种数（按物品归并后）；blockKinds 是投影里的方块种数 */
    materialKinds: aggregated.length,
    blockKinds: parsed.kinds,
    selfCheck: check,
    parseMs: parsed.parseMs
  }
}

registerRoutes()

function matchRoute (method: string, pathname: string): { route: Route; params: Record<string, string> } | null {
  for (const r of routes) {
    if (r.method !== method) continue
    if (r.path === pathname) return { route: r, params: {} }
    if (r.path.includes(':')) {
      const rSeg = r.path.split('/')
      const pSeg = pathname.split('/')
      if (rSeg.length !== pSeg.length) continue
      const params: Record<string, string> = {}
      let ok = true
      for (let i = 0; i < rSeg.length; i++) {
        if (rSeg[i].startsWith(':')) params[rSeg[i].slice(1)] = decodeURIComponent(pSeg[i])
        else if (rSeg[i] !== pSeg[i]) {
          ok = false
          break
        }
      }
      if (ok) return { route: r, params }
    }
  }
  return null
}

function readBody (req: IncomingMessage, limit = 64 * 1024 * 1024): Promise<Buffer> {
  return new Promise((resolvePromise, reject) => {
    const chunks: Buffer[] = []
    let total = 0
    req.on('data', (c: Buffer) => {
      total += c.length
      if (total > limit) {
        reject(new HttpError(413, { ok: false, error: 'payload_too_large' }))
        req.destroy()
        return
      }
      chunks.push(c)
    })
    req.on('end', () => resolvePromise(Buffer.concat(chunks)))
    req.on('error', reject)
  })
}

function sendJson (res: ServerResponse, status: number, payload: unknown): void {
  const body = JSON.stringify(payload)
  res.writeHead(status, { 'content-type': 'application/json; charset=utf-8', 'content-length': Buffer.byteLength(body) })
  res.end(body)
}

/* ————————————————— 静态资源 / SPA 兜底 ————————————————— */

const STATIC_CONTENT_TYPES: Record<string, string> = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.mjs': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.map': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.gif': 'image/gif',
  '.webp': 'image/webp',
  '.ico': 'image/x-icon',
  '.txt': 'text/plain; charset=utf-8',
  '.xml': 'application/xml; charset=utf-8',
  '.woff': 'font/woff',
  '.woff2': 'font/woff2',
  '.ttf': 'font/ttf',
  '.wasm': 'application/wasm',
  '.mp3': 'audio/mpeg',
  '.ogg': 'audio/ogg',
  '.wav': 'audio/wav',
  '.webmanifest': 'application/manifest+json'
}

export function contentTypeForFile (file: string): string {
  return STATIC_CONTENT_TYPES[extname(file).toLowerCase()] ?? 'application/octet-stream'
}

/**
 * 这个请求看起来是在要**一个文件**吗？
 * 带扩展名、或以 /assets/ /icons/ 开头 —— 这类请求找不到就必须 404，
 * 绝不能返回 SPA 的 index.html（否则"图没显示"会被误判成"地址通了"）。
 */
export function isAssetLikePath (pathname: string): boolean {
  if (extname(pathname) !== '') return true
  return pathname.startsWith('/assets/') || pathname.startsWith('/icons/')
}

/** 只有"导航请求"才配拿到插件的 HTML：没扩展名 + Accept 含 text/html（或干脆没带 Accept）。 */
export function isNavigationRequest (req: IncomingMessage): boolean {
  const accept = req.headers.accept
  if (accept === undefined) return true
  const value = String(accept).trim().toLowerCase()
  if (value === '') return true
  return value.includes('text/html')
}

function resolveStaticFile (root: string, pathname: string): string | null {
  const rel = normalize(pathname).replace(/^([/\\])+/, '')
  if (rel === '' || rel.includes('..')) return null
  const file = join(root, rel)
  try {
    return statSync(file).isFile() ? file : null
  } catch {
    return null
  }
}

function sendText (res: ServerResponse, status: number, text: string, extra: Record<string, string> = {}): void {
  res.writeHead(status, { 'content-type': 'text/plain; charset=utf-8', 'content-length': Buffer.byteLength(text), ...extra })
  res.end(text)
}

function sendFile (req: IncomingMessage, res: ServerResponse, file: string): void {
  const ext = extname(file).toLowerCase()
  // 图标包变化不频繁，给长一点的缓存；其它产物 5 分钟
  const cache = ext === '.png' || ext === '.jpg' || ext === '.jpeg' || ext === '.svg' || ext === '.webp'
    ? 'public, max-age=86400'
    : 'public, max-age=300'
  const size = statSync(file).size
  res.writeHead(200, {
    'content-type': contentTypeForFile(file),
    'content-length': String(size),
    'cache-control': cache
  })
  if ((req.method ?? 'GET') === 'HEAD') {
    res.end()
    return
  }
  createReadStream(file).pipe(res)
}

export interface WebFileOptions {
  distDir: string
  /** 图标包（public/）：`/icons/*` 允许落在它下面的 public/icons/ 里 */
  packDir: string
  indexPath: string
  transformIndexHtml?: (html: string) => Promise<string>
}

/**
 * 静态文件 + SPA 兜底：
 *  1. 命中真文件 → 200（正确的 Content-Type + Cache-Control）
 *  2. 像"要文件"的路径（带扩展名 / /assets/ / /icons/）找不到 → **404 纯文本**（绝不回 HTML）
 *  3. 无扩展名的导航请求（Accept 含 text/html 或没带 Accept）→ index.html 200
 *  4. 其它 → 404
 */
export async function serveWebFile (req: IncomingMessage, res: ServerResponse, opts: WebFileOptions): Promise<void> {
  const method = req.method ?? 'GET'
  if (method !== 'GET' && method !== 'HEAD') {
    sendText(res, 404, 'not found')
    return
  }
  let pathname = '/'
  try {
    pathname = decodeURIComponent(new URL(req.url ?? '/', 'http://127.0.0.1').pathname)
  } catch {
    sendText(res, 400, 'bad request')
    return
  }

  if (pathname !== '/') {
    const file = resolveStaticFile(opts.distDir, pathname) ?? (pathname.startsWith('/icons/') ? resolveStaticFile(opts.packDir, pathname) : null)
    if (file) {
      sendFile(req, res, file)
      return
    }
  }

  if (isAssetLikePath(pathname)) {
    sendText(res, 404, `404 not found: ${pathname}`)
    return
  }

  // 根路径 / 永远是首页（curl / Invoke-WebRequest 默认 Accept: */*，不能因此 404）；
  // 其它无扩展名路径只有"导航请求"才兜底成 SPA。
  if (pathname !== '/' && !isNavigationRequest(req)) {
    sendText(res, 404, `404 not found: ${pathname}`)
    return
  }

  try {
    let html = readFileSync(opts.indexPath, 'utf8')
    if (opts.transformIndexHtml) html = await opts.transformIndexHtml(html)
    res.writeHead(200, {
      'content-type': 'text/html; charset=utf-8',
      'content-length': String(Buffer.byteLength(html)),
      'cache-control': 'no-cache'
    })
    if (method === 'HEAD') res.end()
    else res.end(html)
  } catch (err) {
    console.warn('[web] 读取 index.html 失败：', (err as Error).message)
    sendText(res, 404, 'not found')
  }
}

export function createRequestHandler (app: AppContext, fallback?: (req: IncomingMessage, res: ServerResponse) => void) {
  return async function handle (req: IncomingMessage, res: ServerResponse): Promise<void> {
    const url = new URL(req.url ?? '/', `http://127.0.0.1:${DEFAULT_PORT}`)
    const matched = matchRoute(req.method ?? 'GET', url.pathname)
    if (!matched) {
      if (url.pathname.startsWith('/api/')) {
        sendJson(res, 404, { ok: false, error: 'not_found', path: url.pathname })
        return
      }
      if (fallback) {
        fallback(req, res)
        return
      }
      sendJson(res, 404, { ok: false, error: 'not_found' })
      return
    }
    try {
      const access = matched.route.access
      let session: SessionRow | null = null
      if (access !== 'public' && access !== 'token') {
        // 匿名访客也会拿到会话（配对码要挂在"领码的那个浏览器"上）
        session = ensureSession(app, req, res)
      }
      if (access === 'token') {
        const token = req.headers['x-bridge-token']
        if (!token || String(token) !== app.token) {
          sendJson(res, 401, { ok: false, error: 'unauthorized' })
          return
        }
      } else if (access === 'user') {
        if (!session?.uuid) {
          sendJson(res, 401, { ok: false, error: 'unauthorized' })
          return
        }
      } else if (access === 'admin') {
        if (!session?.uuid) {
          sendJson(res, 401, { ok: false, error: 'unauthorized' })
          return
        }
        if (!isAdmin(session)) {
          sendJson(res, 403, { ok: false, error: 'forbidden', message: '该操作只有管理员可以做' })
          return
        }
      } else if (access === 'local') {
        // 本机直连（运维 / 验收裸 curl）放行；经反代（带 X-Forwarded-For）必须登录
        if (!session?.uuid && !isLocalOperator(req)) {
          sendJson(res, 401, { ok: false, error: 'unauthorized' })
          return
        }
      }
      let raw: Buffer = Buffer.alloc(0)
      if (req.method !== 'GET' && req.method !== 'HEAD') raw = (await readBody(req)) as unknown as Buffer
      let body: any = null
      const ct = req.headers['content-type'] ?? ''
      if (raw.length > 0 && ct.includes('application/json')) {
        try {
          body = JSON.parse(raw.toString('utf8'))
        } catch {
          throw new HttpError(400, { ok: false, error: 'invalid_json' })
        }
      }
      const ctx: Ctx = { req, res, url, params: matched.params, body, raw, app, session }
      const result = await matched.route.handler(ctx)
      if (!res.writableEnded) sendJson(res, 200, result)
    } catch (err) {
      if (err instanceof HttpError) {
        sendJson(res, err.status, err.payload)
        return
      }
      sendJson(res, 500, { ok: false, error: 'internal_error', message: (err as Error).message })
    }
  }
}

export interface StartedServer {
  server: Server
  port: number
  url: string
  app: AppContext
  host: string
}

export async function startServer (opts: {
  port?: number
  host?: string
  dataDir?: string
  dbPath?: string
  serveWeb?: boolean
}): Promise<StartedServer> {
  const dataDir = opts.dataDir ?? resolve(process.cwd(), 'data')
  const app = createAppContext({ dataDir, dbPath: opts.dbPath })
  const port = opts.port ?? DEFAULT_PORT
  const host = opts.host ?? process.env.HOST ?? '127.0.0.1'

  // 过期的会话/配对码顺手清掉
  try {
    const pruned = pruneExpired(app.db)
    if (pruned) console.log(`[方块清单] 已清理过期的会话/配对码 ${pruned} 条`)
  } catch (err) {
    console.warn('[方块清单] 清理过期会话失败：', (err as Error).message)
  }

  // 存量修正：只重算 confirmed，**不截断 delivered**（P24）。旧版本按 min(prepared,…) 算过 confirmed。
  try {
    const fixed = normalizeConfirmed(app.db)
    if (fixed) console.log(`[方块清单] 已修正 ${fixed} 条认领记录的 confirmed（= min(已入库, 认领量)；未改动入库量）`)
  } catch (err) {
    console.warn('[方块清单] 修正历史 confirmed 失败：', (err as Error).message)
  }

  const cfg = msConfigFromEnv()
  if (msConfigured(cfg)) {
    console.log(`[方块清单] 微软正版登录已启用（tenant=${cfg.tenant}）`)
  } else {
    console.log('[方块清单] 未配置 MS_CLIENT_ID —— 微软登录返回 501，可用「游戏内配对码」登录')
  }

  // 图标库中文名（全量 2700+）→ 刷新历史数据里还是英文 id 的材料名
  const loaded = loadIconLibraryNames()
  if (loaded) console.log(`[方块清单] 已载入图标库中文名 ${loaded} 条`)

  // 材料身份照投影 mod 的口径（Block.asItem()）：把库里还是"方块 id"的行归并一次。
  // 有认领/入库记录的行整组跳过，绝不动玩家的账。
  try {
    const rk = rekeyMaterialsToItems(app.db, (id) => nameZh(id), (id) => categoryOf(id))
    if (rk.renamed || rk.merged) {
      console.log(
        `[方块清单] 材料已按投影口径归并：改名 ${rk.renamed} 行、合并 ${rk.merged} 行${rk.skipped ? `（跳过 ${rk.skipped} 组有认领记录的）` : ''}`
      )
    }
  } catch (err) {
    console.warn('[方块清单] 材料归并失败：', (err as Error).message)
  }

  const fixed = backfillMaterialNames(app.db)
  if (fixed) console.log(`[方块清单] 已用图标库刷新 ${fixed} 条材料名`)

  let fallback: ((req: IncomingMessage, res: ServerResponse) => void) | undefined
  if (opts.serveWeb !== false) {
    const distDir = resolve(process.cwd(), 'dist')
    const packDir = resolve(process.cwd(), 'public')
    const sourceIndexPath = resolve(process.cwd(), 'index.html')
    const builtIndexPath = join(distDir, 'index.html')

    // 开发模式：Vite 中间件（appType: 'custom' —— HTML 兜底由我们自己做，
    // 免得 Vite 给不存在的静态文件也回 index.html）
    if (!process.env.DSH_WEB_NO_VITE) {
      try {
        const { createServer: createViteServer } = await import('vite')
        const vite = await createViteServer({
          server: { middlewareMode: true },
          appType: 'custom'
        })
        fallback = (req, res) => {
          vite.middlewares(req, res, () => {
            void serveWebFile(req, res, {
              distDir,
              packDir,
              // 开发模式下 SPA 兜底要发**源码** index.html，再交给 Vite 注入 HMR
              indexPath: sourceIndexPath,
              transformIndexHtml: async (html) => vite.transformIndexHtml(req.url ?? '/', html)
            })
          })
        }
      } catch (err) {
        console.warn('[web] vite 中间件不可用，回退到 dist 静态目录：', (err as Error).message)
      }
    }
    if (!fallback && existsSync(distDir)) {
      fallback = (req, res) => {
        // 静态模式只发 build 产物：SPA 兜底必须是 dist/index.html
        void serveWebFile(req, res, { distDir, packDir, indexPath: builtIndexPath })
      }
    }
  }

  const handler = createRequestHandler(app, fallback)
  const server = createServer((req, res) => {
    void handler(req, res)
  })
  await new Promise<void>((resolvePromise, reject) => {
    server.once('error', reject)
    server.listen(port, host, () => resolvePromise())
  })
  const address = server.address()
  const actualPort = typeof address === 'object' && address ? address.port : port
  const shown = host === '0.0.0.0' || host === '::' ? '127.0.0.1' : host
  return { server, port: actualPort, url: `http://${shown}:${actualPort}`, app, host }
}

export function syncAggregates (db: Db, projectId: number): void {
  syncMaterialAggregates(db, projectId)
}

export { capFor, prepareQty }

const isMain = (() => {
  try {
    return process.argv[1] && resolve(process.argv[1]) === resolve(fileURLToPath(import.meta.url))
  } catch {
    return false
  }
})()

if (isMain) {
  const port = Number(process.env.PORT ?? DEFAULT_PORT)
  const host = process.env.HOST ?? '127.0.0.1'
  const dataDir = process.env.DATA_DIR ?? resolve(process.cwd(), 'data')
  startServer({ port, host, dataDir })
    .then((s) => {
      if (s.host === '0.0.0.0' || s.host === '::') {
        console.warn('')
        console.warn('  ⚠⚠⚠  正在监听 0.0.0.0 —— 这是把控制台直接暴露到网络上！')
        console.warn('  ⚠  强烈建议：HOST 保持 127.0.0.1，由 nginx 反向代理对外（deploy\\nginx.conf.example），')
        console.warn('  ⚠  并在反代上加 HTTPS + 访问控制；HTTP 明文下会话 Cookie 会被中间人截获。')
        console.warn('')
      }
      console.log(`[方块清单] 服务已启动 ${s.url}（监听 ${s.host}:${s.port}）`)
      console.log(`[方块清单] bridge token: ${s.app.token}`)
      console.log(`[方块清单] 健康检查: ${s.url}/api/health`)
    })
    .catch((err) => {
      console.error('[方块清单] 启动失败:', err)
      process.exit(1)
    })
}

export { readFileSync }
