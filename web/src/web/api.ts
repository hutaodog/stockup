/** 控制台 API 封装。全部走同源 /api/console/*，身份靠 HttpOnly 会话 Cookie（同源自动带上）。 */

/** 登录用户（服务端会话里的身份；未登录为 null）。 */
export interface SessionUser {
  uuid: string
  name: string
  role: string
}

export interface SessionData {
  ok: boolean
  user: SessionUser | null
  staff: boolean
}

export interface ProjectBrief {
  id: number
  name: string
  fileName: string
  materialCount: number
  materialKinds: number
  uploader: string
  updatedAt: string
  current: boolean
  multiplier: number
  allowOverClaim: boolean
  volume: { x: number; y: number; z: number }
  regionCount: number
  progress: { prepared: number; delivered: number; percent: number }
}

export interface MaterialView {
  materialId: string
  nameZh: string
  category: string
  demand: number
  prepared: number
  cap: number
  taken: number
  remaining: number
  delivered: number
  confirmed: number
  box: number
  stack: number
  item: number
  percent: number
  /** 双端确认 / 上限（信息字段，不参与完成判定；P21） */
  confirmedPercent: number
  /** 已入库 > 备货量（P24：用户要求如实显示"我入库了 100"） */
  over: boolean
  /** 超出的数量 = max(0, delivered - cap) */
  surplus: number
  /** 投影里构成这一行材料的方块 id（材料身份 = 物品形态，可能由多种方块组成） */
  blockIds: string[]
  /** 同上，带个数（溯源 tooltip 用） */
  sources: Array<{ blockId: string; count: number }>
  /** 构成备注（盆栽：花盆×1 + 蒲公英×1） */
  note: string | null
  claimers: string[]
  status: 'idle' | 'active' | 'done'
}

export interface MemberView {
  uuid: string
  name: string
  role: string
  bound_at: string
  last_seen: string
  online: boolean
}

export interface ClaimView {
  id: number
  project_id: number
  material_id: string
  name_zh: string
  category: string
  player_uuid: string
  player_name: string
  amount: number
  prepared: number
  delivered: number
  confirmed: number
  cap: number
  taken: number
}

export interface ProgressData {
  ok: boolean
  project: {
    id: number
    name: string
    fileName: string
    author: string
    uploader: string
    multiplier: number
    allowOverClaim: boolean
    volume: { x: number; y: number; z: number }
    regionCount: number
    updatedAt: string
  }
  cards: {
    /** overall.percent = 已入库 / 备货量（P20） */
    overall: { percent: number; delivered: number; prepared: number; cap: number; confirmed: number }
    dispatched: { percent: number; taken: number; prepared: number }
    delivered: { count: number; prepared: number; confirmed: number }
    kinds: { total: number; tasks: number; multiplier: number; doneKinds: number; players: number }
  }
  totals: {
    demand: number
    prepared: number
    cap: number
    taken: number
    delivered: number
    confirmed: number
    kinds: number
    percent: number
    confirmedPercent: number
    surplus: number
  }
  categories: Array<{
    category: string
    kinds: number
    demand: number
    prepared: number
    cap: number
    taken: number
    delivered: number
    confirmed: number
    percent: number
    confirmedPercent: number
    surplus: number
  }>
  materials: MaterialView[]
  members: { online: number; total: number; list: MemberView[] }
  automation: { status: string; statusText: string; clientConnected: number; note: string; bridge: string }
  lastSync: string
  projects?: ProjectBrief[]
  members_?: never
}

export interface StateData extends Omit<ProgressData, 'members'> {
  version: string
  projects: ProjectBrief[]
  /** /api/console/state 里 members 是数组（进度页的 progress 里才是 {online,total,list}） */
  members: MemberView[]
  online: number
  user: SessionUser | null
  staff: boolean
}

export class ApiError extends Error {
  status: number
  body: any
  constructor (status: number, body: any) {
    super(body?.error ? String(body.error) : `HTTP ${status}`)
    this.status = status
    this.body = body
  }
}

async function request<T> (path: string, init?: RequestInit): Promise<T> {
  const res = await fetch(path, {
    ...init,
    headers: { ...(init?.body ? { 'content-type': 'application/json' } : {}), ...(init?.headers ?? {}) }
  })
  const text = await res.text()
  let body: any = null
  try {
    body = text ? JSON.parse(text) : null
  } catch {
    body = text
  }
  if (!res.ok) throw new ApiError(res.status, body)
  return body as T
}

export const api = {
  state: () => request<StateData>('/api/console/state'),
  progress: (id: number) => request<ProgressData>(`/api/console/projects/${id}/progress`),
  materials: (id: number) => request<{ ok: boolean; materials: MaterialView[] }>(`/api/console/projects/${id}/materials`),
  activate: (id: number) => request<{ ok: boolean }>(`/api/console/projects/${id}/activate`, { method: 'POST', body: '{}' }),
  claims: (projectId: number, playerUuid?: string) =>
    request<{ claims: ClaimView[] }>(
      `/api/console/claims?projectId=${projectId}${playerUuid ? `&playerUuid=${encodeURIComponent(playerUuid)}` : ''}`
    ),
  claim: (payload: { projectId: number; playerUuid: string; playerName: string; items: Array<{ materialId: string; amount: number }> }) =>
    request<{ ok: boolean; claimedTotal: number; items: Array<{ materialId: string; ok: boolean; accepted: number; remaining: number; reason?: string }> }>(
      '/api/console/claims',
      { method: 'POST', body: JSON.stringify(payload) }
    ),
  /** 网页端自己上报"已备"（模组端走 /api/v1/prepare + token）。 */
  prepare: (payload: { playerUuid: string; materialId: string; prepared: number }) =>
    request<{ ok: boolean; prepared: number }>('/api/console/prepare', { method: 'POST', body: JSON.stringify(payload) }),
  setSettings: (id: number, patch: { multiplier?: number; allowOverClaim?: boolean }) =>
    request<ProgressData>(`/api/console/projects/${id}/settings`, { method: 'PUT', body: JSON.stringify(patch) }),
  members: () => request<{ members: MemberView[] }>('/api/console/members'),
  /** 在线客户端（模组 handshake 过来的真实游戏 UUID）——绑定身份用。 */
  online: () =>
    request<{ online: Array<{ uuid: string; name: string; lastSeen: string }>; recent: Array<{ uuid: string; name: string; lastSeen: string; online: boolean }> }>(
      '/api/console/online'
    ),
  addMember: (payload: { uuid: string; name: string; role: string }) =>
    request<{ ok: boolean; member: MemberView }>('/api/console/members', { method: 'POST', body: JSON.stringify(payload) }),
  setRole: (uuid: string, role: string) =>
    request<{ ok: boolean; members: MemberView[] }>(`/api/console/members/${encodeURIComponent(uuid)}`, { method: 'PATCH', body: JSON.stringify({ role }) }),
  removeMember: (uuid: string) =>
    request<{ ok: boolean; members: MemberView[] }>(`/api/console/members/${encodeURIComponent(uuid)}`, { method: 'DELETE' }),
  deleteProject: (id: number) =>
    request<{ ok: boolean; projectId: number }>(`/api/console/projects/${id}`, { method: 'DELETE' }),

  /* ——— 身份（会话 / 配对码 / 微软登录） ——— */
  session: () => request<SessionData>('/api/console/session'),
  logout: () => request<{ ok: boolean }>('/api/console/logout', { method: 'POST', body: '{}' }),
  pairNew: () => request<{ ok: boolean; code: string; expiresAt: string }>('/api/console/pair/new', { method: 'POST', body: '{}' }),
  msStart: () =>
    request<{ ok: boolean; userCode: string; verificationUri: string; deviceCode: string; interval: number; expiresIn: number; message?: string }>(
      '/api/auth/microsoft/start'
    ),
  msPoll: (deviceCode: string) =>
    request<{ ok: boolean; status: 'pending' | 'slow_down' | 'expired' | 'done' | 'error'; user?: SessionUser; error?: string; message?: string }>(
      '/api/auth/microsoft/poll',
      { method: 'POST', body: JSON.stringify({ deviceCode }) }
    ),
  msConfig: () => request<{ ok: boolean; configured: boolean; tenant: string; publicBaseUrl: string; hint: string }>('/api/auth/microsoft/config'),

  upload: async (file: File) => {
    const form = new FormData()
    form.append('file', file)
    const res = await fetch('/api/v1/projects', { method: 'POST', body: form })
    const body = await res.json()
    if (!res.ok) throw new Error(body?.error ?? `HTTP ${res.status}`)
    return body as { ok: boolean; projectId: number; materialCount: number; materialKinds: number }
  }
}

export function fmt (n: number): string {
  return Math.trunc(n).toLocaleString('en-US')
}

export function hx (box: number, stack: number, item: number): string {
  const parts: string[] = []
  if (box > 0) parts.push(`${box}盒`)
  if (stack > 0) parts.push(`${stack}组`)
  if (item > 0 || parts.length === 0) parts.push(`${item}个`)
  return parts.join(' ')
}

export function timeAgo (iso: string): string {
  const t = Date.parse(iso)
  if (!Number.isFinite(t)) return '-'
  const diff = Date.now() - t
  if (diff < 60_000) return '刚刚'
  if (diff < 3_600_000) return `${Math.floor(diff / 60_000)} 分钟前`
  if (diff < 86_400_000) return `${Math.floor(diff / 3_600_000)} 小时前`
  return new Date(t).toLocaleString('zh-CN', { hour12: false })
}
