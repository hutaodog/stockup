/**
 * 公网多用户鉴权：会话 Cookie / 配对码 / 角色与管理员专属端点 / 会话与码的过期。
 * 全部走真服务（子进程）+ 真 HTTP + 真 SQLite。
 */
import { afterAll, beforeAll, describe, expect, it } from 'vitest'
import Database from 'better-sqlite3'
import { join } from 'node:path'
import { ApiClient, startTestServer, uploadProject, type TestServer } from './helpers/server.js'

const SINGLE_12GT = 'F:\\ddddddd\\单输出12gt.litematic'

let srv: TestServer
let projectId = 0
/** 全站第一个成功登录的人 —— 按规则自动成为管理员。 */
let adminClient: ApiClient

const U = (n: number): string => `00000000-0000-4000-a000-${String(n).padStart(12, '0')}`
const U_ADMIN_ENV = 'aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee'

function db (readonly = true): Database.Database {
  return new Database(join(srv.dataDir, 'checklist.db'), { readonly })
}

/** 领码 → 模组核销：把某个浏览器会话登录成 uuid。 */
async function loginWithPair (client: ApiClient, uuid: string, name: string): Promise<void> {
  const code = await client.post('/api/console/pair/new')
  expect(code.status).toBe(200)
  const res = await client.post('/api/v1/pair', { code: code.body.code, playerUuid: uuid, playerName: name }, { token: srv.token })
  expect(res.status).toBe(200)
  expect(res.body).toEqual({ ok: true, bound: true, playerName: name })
}

beforeAll(async () => {
  srv = await startTestServer()
  const up = await uploadProject(srv.base, SINGLE_12GT)
  expect(up.status).toBe(200)
  projectId = up.body.projectId
  // 全局第一个登录的人 = 管理员
  adminClient = new ApiClient(srv.base)
  await loginWithPair(adminClient, U(1), 'Boss')
}, 60_000)

afterAll(async () => {
  await srv?.stop()
})

describe('未登录 → 401（所有 /api/console/* 除会话与配对码）', () => {
  it('GET /api/console/state 未登录 → 401 unauthorized', async () => {
    const anon = new ApiClient(srv.base)
    const r = await anon.get('/api/console/state')
    expect(r.status).toBe(401)
    expect(r.body).toEqual({ ok: false, error: 'unauthorized' })
  })

  it('GET /api/console/projects/:id/materials 未登录 → 401', async () => {
    const anon = new ApiClient(srv.base)
    const r = await anon.get(`/api/console/projects/${projectId}/materials`)
    expect(r.status).toBe(401)
  })

  it('POST /api/console/claims 未登录 → 401（不能匿名认领）', async () => {
    const anon = new ApiClient(srv.base)
    const r = await anon.post('/api/console/claims', { projectId, playerUuid: U(9), items: [{ materialId: 'minecraft:stone', amount: 1 }] })
    expect(r.status).toBe(401)
  })

  it('PUT /api/console/projects/:id/settings 未登录 → 401', async () => {
    const anon = new ApiClient(srv.base)
    const r = await anon.put(`/api/console/projects/${projectId}/settings`, { multiplier: 3 })
    expect(r.status).toBe(401)
  })

  it('GET /api/console/session 未登录 → 200 {user:null, staff:false} 并下发 sid Cookie', async () => {
    const anon = new ApiClient(srv.base)
    const r = await anon.get('/api/console/session')
    expect(r.status).toBe(200)
    expect(r.body).toEqual({ ok: true, user: null, staff: false })
    expect(anon.jar.cookies.get('sid')).toBeTruthy()
  })

  it('匿名访客也能领配对码（未登录 ≠ 无会话）', async () => {
    const anon = new ApiClient(srv.base)
    const r = await anon.post('/api/console/pair/new')
    expect(r.status).toBe(200)
    expect(r.body.ok).toBe(true)
    expect(typeof r.body.code).toBe('string')
  })
})

describe('游戏内配对码全流程', () => {
  it('码是 6~9 位易读码，5 分钟有效', async () => {
    const c = new ApiClient(srv.base)
    const r = await c.post('/api/console/pair/new')
    expect(r.status).toBe(200)
    expect(r.body.code).toMatch(/^[A-HJ-NP-Z2-9]{3}-[A-HJ-NP-Z2-9]{3}$/)
    expect(r.body.code.length).toBeGreaterThanOrEqual(6)
    expect(r.body.code.length).toBeLessThanOrEqual(9)
    const ttl = Date.parse(r.body.expiresAt) - Date.now()
    expect(ttl).toBeGreaterThan(4 * 60_000)
    expect(ttl).toBeLessThanOrEqual(5 * 60_000 + 2000)
  })

  it('领码 → POST /api/v1/pair（带 X-Bridge-Token）→ 该浏览器会话变成该用户', async () => {
    const c = new ApiClient(srv.base)
    const code = await c.post('/api/console/pair/new')
    const res = await c.post('/api/v1/pair', { code: code.body.code, playerUuid: U(2), playerName: 'zxdnb' }, { token: srv.token })
    expect(res.status).toBe(200)
    expect(res.body).toEqual({ ok: true, bound: true, playerName: 'zxdnb' })

    const s = await c.get('/api/console/session')
    // 全站第一个登录的人（U(1)）已经是管理员，所以这里按规则是备货员
    expect(s.body.user).toEqual({ uuid: U(2), name: 'zxdnb', role: 'hauler' })
    expect(s.body.staff).toBe(false)

    // 登录后控制台可用
    const state = await c.get('/api/console/state')
    expect(state.status).toBe(200)
    expect(state.body.user.uuid).toBe(U(2))
  })

  it('重放已用过的码 → 404 code_not_found', async () => {
    const c = new ApiClient(srv.base)
    const code = await c.post('/api/console/pair/new')
    const first = await c.post('/api/v1/pair', { code: code.body.code, playerUuid: U(3), playerName: 'replayer' }, { token: srv.token })
    expect(first.status).toBe(200)
    const again = await c.post('/api/v1/pair', { code: code.body.code, playerUuid: U(3), playerName: 'replayer' }, { token: srv.token })
    expect(again.status).toBe(404)
    expect(again.body).toEqual({ ok: false, error: 'code_not_found' })
  })

  it('不存在的码 → 404；缺 code → 400 missing_code；缺 playerUuid → 400 missing_playerUuid', async () => {
    const c = new ApiClient(srv.base)
    const notFound = await c.post('/api/v1/pair', { code: 'ZZZ-999', playerUuid: U(4), playerName: 'x' }, { token: srv.token })
    expect(notFound.status).toBe(404)
    expect(notFound.body.error).toBe('code_not_found')

    const noCode = await c.post('/api/v1/pair', { playerUuid: U(4) }, { token: srv.token })
    expect(noCode.status).toBe(400)
    expect(noCode.body.error).toBe('missing_code')

    const noUuid = await c.post('/api/v1/pair', { code: 'ABC-234' }, { token: srv.token })
    expect(noUuid.status).toBe(400)
    expect(noUuid.body.error).toBe('missing_playerUuid')
  })

  it('配对码接口同样受 X-Bridge-Token 保护（错 token → 401）', async () => {
    const c = new ApiClient(srv.base)
    const code = await c.post('/api/console/pair/new')
    const bad = await c.post('/api/v1/pair', { code: code.body.code, playerUuid: U(5) }, { token: 'wrong' })
    expect(bad.status).toBe(401)
  })

  it('过期的配对码 → 404', async () => {
    const c = new ApiClient(srv.base)
    const code = await c.post('/api/console/pair/new')
    const d = db(false)
    try {
      d.prepare('UPDATE pair_code SET expires_at = ? WHERE code = ?').run(new Date(Date.now() - 1000).toISOString(), code.body.code)
    } finally {
      d.close()
    }
    const r = await c.post('/api/v1/pair', { code: code.body.code, playerUuid: U(6), playerName: 'late' }, { token: srv.token })
    expect(r.status).toBe(404)
    expect(r.body.error).toBe('code_not_found')
  })
})

describe('角色：第一个登录的人是管理员，其余是备货员', () => {
  let hauler: ApiClient

  beforeAll(async () => {
    hauler = new ApiClient(srv.base)
    await loginWithPair(hauler, U(21), 'HaulerTwo')
  })

  it('第一个登录的人 staff=true / role=admin', async () => {
    const s = await adminClient.get('/api/console/session')
    expect(s.body.staff).toBe(true)
    expect(s.body.user.role).toBe('admin')
    expect(s.body.user.uuid).toBe(U(1))
  })

  it('第二个登录的人 staff=false / role=hauler', async () => {
    const s = await hauler.get('/api/console/session')
    expect(s.body.staff).toBe(false)
    expect(s.body.user.role).toBe('hauler')
  })

  it('备货员可以读数据、认领（登录即可）', async () => {
    const mats = await hauler.get(`/api/console/projects/${projectId}/materials`)
    expect(mats.status).toBe(200)
    const target = mats.body.materials.find((m: any) => m.remaining > 0)
    const claim = await hauler.post('/api/console/claims', {
      projectId,
      playerUuid: U(21),
      playerName: 'HaulerTwo',
      items: [{ materialId: target.materialId, amount: 1 }]
    })
    expect(claim.status).toBe(200)
    expect(claim.body.items[0].ok).toBe(true)
  })

  it('备货员改设置 → 403 forbidden', async () => {
    const r = await hauler.put(`/api/console/projects/${projectId}/settings`, { multiplier: 9 })
    expect(r.status).toBe(403)
    expect(r.body.error).toBe('forbidden')
  })

  it('备货员加/改/删成员 → 403', async () => {
    const add = await hauler.post('/api/console/members', { uuid: U(99), name: 'sneak', role: 'admin' })
    expect(add.status).toBe(403)
    const patch = await hauler.patch(`/api/console/members/${U(1)}`, { role: 'hauler' })
    expect(patch.status).toBe(403)
    const del = await hauler.del(`/api/console/members/${U(1)}`)
    expect(del.status).toBe(403)
  })

  it('备货员删项目 → 403', async () => {
    const r = await hauler.del(`/api/console/projects/${projectId}`)
    expect(r.status).toBe(403)
  })

  it('管理员改设置 → 200 且真落库', async () => {
    const r = await adminClient.put(`/api/console/projects/${projectId}/settings`, { multiplier: 1.5 })
    expect(r.status).toBe(200)
    expect(r.body.project.multiplier).toBe(1.5)
    const d = db()
    try {
      const row = d.prepare('SELECT demand, prepared FROM material WHERE project_id = ? ORDER BY id LIMIT 1').get(projectId) as any
      expect(row.prepared).toBe(Math.ceil(row.demand * 1.5))
    } finally {
      d.close()
    }
    await adminClient.put(`/api/console/projects/${projectId}/settings`, { multiplier: 1.25 })
  })

  it('管理员加成员 / 改角色 / 移除 → 200', async () => {
    const add = await adminClient.post('/api/console/members', { uuid: U(98), name: 'helper', role: 'hauler' })
    expect(add.status).toBe(200)
    const patch = await adminClient.patch(`/api/console/members/${U(98)}`, { role: 'admin' })
    expect(patch.status).toBe(200)
    const del = await adminClient.del(`/api/console/members/${U(98)}`)
    expect(del.status).toBe(200)
  })
})

describe('会话生命周期', () => {
  it('POST /api/console/logout 清会话 → 之后同样 Cookie 也是 401', async () => {
    const c = new ApiClient(srv.base)
    await loginWithPair(c, U(30), 'Bye')
    expect((await c.get('/api/console/state')).status).toBe(200)
    const out = await c.post('/api/console/logout')
    expect(out.status).toBe(200)
    expect(out.body).toEqual({ ok: true })
    expect((await c.get('/api/console/state')).status).toBe(401)
    expect((await c.get('/api/console/session')).body.user).toBe(null)
  })

  it('会话过期 → 401（服务端按 expires_at 判定）', async () => {
    const c = new ApiClient(srv.base)
    await loginWithPair(c, U(31), 'Expired')
    expect((await c.get('/api/console/state')).status).toBe(200)
    const sid = c.jar.cookies.get('sid')!
    const d = db(false)
    try {
      d.prepare('UPDATE session SET expires_at = ? WHERE sid = ?').run(new Date(Date.now() - 60_000).toISOString(), sid)
    } finally {
      d.close()
    }
    const after = await c.get('/api/console/state')
    expect(after.status).toBe(401)
    expect(after.body.error).toBe('unauthorized')
    const s = await c.get('/api/console/session')
    expect(s.body.user).toBe(null)
  })

  it('会话真落库，且 sid 是随机不为空的串', async () => {
    const c = new ApiClient(srv.base)
    await loginWithPair(c, U(32), 'Stored')
    const sid = c.jar.cookies.get('sid')!
    expect(sid.length).toBeGreaterThanOrEqual(20)
    const d = db()
    try {
      const row = d.prepare('SELECT uuid, role, source FROM session WHERE sid = ?').get(sid) as any
      expect(row.uuid).toBe(U(32))
      expect(row.role).toBe('hauler')
      expect(row.source).toBe('pair')
    } finally {
      d.close()
    }
  })
})

describe('公网暴露面：本机直连 vs 经反代', () => {
  it('本机直连（无 X-Forwarded-For）允许裸 curl 导入/列项目 —— 验收口径', async () => {
    const r = await uploadProject(srv.base, SINGLE_12GT)
    expect(r.status).toBe(200)
    expect(r.body.materialCount).toBe(3212)
  })

  it('带 X-Forwarded-For（经 nginx）且未登录 → 401', async () => {
    const anon = new ApiClient(srv.base)
    const denied = await anon.get('/api/v1/projects', { headers: { 'x-forwarded-for': '203.0.113.9' } })
    expect(denied.status).toBe(401)
    const deniedUpload = await anon.json('/api/v1/projects', {
      method: 'POST',
      headers: { 'x-forwarded-for': '203.0.113.9', 'content-type': 'application/json' },
      body: {}
    })
    expect(deniedUpload.status).toBe(401)
  })

  it('已登录用户经反代也能列项目', async () => {
    const c = new ApiClient(srv.base)
    await loginWithPair(c, U(40), 'Proxied')
    const ok = await c.get('/api/v1/projects', { headers: { 'x-forwarded-for': '203.0.113.9', 'x-forwarded-proto': 'https' } })
    expect(ok.status).toBe(200)
    expect(Array.isArray(ok.body.projects)).toBe(true)
  })

  it('不安全的「点谁是谁」绑定入口已经删掉 → 404', async () => {
    const c = new ApiClient(srv.base)
    await loginWithPair(c, U(41), 'Nope')
    const r = await c.post('/api/console/session/bind', { uuid: U(20) })
    expect(r.status).toBe(404)
    expect(r.body.error).toBe('not_found')
  })

  it('GET /api/console/online 仅展示用途（需登录）', async () => {
    const anon = new ApiClient(srv.base)
    expect((await anon.get('/api/console/online')).status).toBe(401)
    const c = new ApiClient(srv.base)
    await loginWithPair(c, U(42), 'Watcher')
    const r = await c.get('/api/console/online')
    expect(r.status).toBe(200)
    expect(Array.isArray(r.body.online)).toBe(true)
  })
})

describe('ADMIN_UUIDS 环境变量指定管理员', () => {
  let srv2: TestServer
  beforeAll(async () => {
    srv2 = await startTestServer({ ADMIN_UUIDS: U_ADMIN_ENV })
  }, 60_000)
  afterAll(async () => {
    await srv2?.stop()
  })

  it('名单里的人即使不是第一个登录的，也是管理员', async () => {
    const first = new ApiClient(srv2.base)
    await loginWithPair2(first, U(50), 'FirstGuy')
    const second = new ApiClient(srv2.base)
    await loginWithPair2(second, U_ADMIN_ENV, 'BossGuy')

    const s1 = await first.get('/api/console/session')
    expect(s1.body.staff).toBe(true) // 第一个登录 → 管理员
    const s2 = await second.get('/api/console/session')
    expect(s2.body.staff).toBe(true) // 环境变量指定 → 管理员
    expect(s2.body.user.role).toBe('admin')

    const settings = await second.put('/api/console/projects/1/settings', { multiplier: 1.3 })
    expect([200, 404]).toContain(settings.status) // 没有项目时 404，有项目时 200；关键是不 403
    expect(settings.status).not.toBe(403)
  })

  it('不在名单里且不是第一个登录的 → 备货员', async () => {
    const third = new ApiClient(srv2.base)
    await loginWithPair2(third, U(51), 'ThirdGuy')
    const s = await third.get('/api/console/session')
    expect(s.body.staff).toBe(false)
    expect(s.body.user.role).toBe('hauler')
  })

  async function loginWithPair2 (client: ApiClient, uuid: string, name: string): Promise<void> {
    const code = await client.post('/api/console/pair/new')
    const res = await client.post('/api/v1/pair', { code: code.body.code, playerUuid: uuid, playerName: name }, { token: srv2.token })
    expect(res.status).toBe(200)
  }
})

describe('微软登录未配置时的行为', () => {
  it('GET /api/auth/microsoft/start → 501 ms_not_configured，且文案里有配置步骤', async () => {
    const c = new ApiClient(srv.base)
    const r = await c.get('/api/auth/microsoft/start')
    expect(r.status).toBe(501)
    expect(r.body.ok).toBe(false)
    expect(r.body.error).toBe('ms_not_configured')
    expect(r.body.message).toContain('MS_CLIENT_ID')
    expect(r.body.message).toContain('Azure')
  })

  it('POST /api/auth/microsoft/poll → 501 ms_not_configured', async () => {
    const c = new ApiClient(srv.base)
    const r = await c.post('/api/auth/microsoft/poll', { deviceCode: 'x' })
    expect(r.status).toBe(501)
    expect(r.body.error).toBe('ms_not_configured')
  })

  it('GET /api/auth/microsoft/config 报告未配置 + 提示文案', async () => {
    const c = new ApiClient(srv.base)
    const r = await c.get('/api/auth/microsoft/config')
    expect(r.status).toBe(200)
    expect(r.body.configured).toBe(false)
    expect(r.body.hint).toContain('配对码')
  })
})
