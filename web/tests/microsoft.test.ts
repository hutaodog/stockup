/**
 * 微软正版登录（device code）端到端：本地起一个**假微软**（真 HTTP 服务），
 * 把 MS_LOGIN_BASE / MS_XBL_BASE / MS_XSTS_BASE / MS_PROFILE_BASE 指过去，
 * 于是被测服务走的是**真实的完整链路**（换 token → XBL → XSTS → Minecraft 档案 → 建会话），
 * 只有"微软那一侧"是本地替身 —— 被测代码本身没有被 mock 掉任何一行。
 */
import { afterAll, beforeAll, describe, expect, it } from 'vitest'
import { createServer, type Server } from 'node:http'
import { ApiClient, startTestServer, type TestServer } from './helpers/server.js'

type Mode = 'ok' | 'pending' | 'pending2' | 'slow_down' | 'expired' | 'xsts_err' | 'no_profile' | 'declined'

const PROFILE_UUID = '069a79f4-44e9-4726-a5be-fca90e38aaf5'

let fake: Server
let fakeUrl = ''
let srv: TestServer
let mode: Mode = 'ok'
let tokenCalls = 0
const seen: { tokenClientId?: string; authHeader?: string; scope?: string } = {}

function readBody (req: any): Promise<string> {
  return new Promise((resolve) => {
    let s = ''
    req.on('data', (c: Buffer) => { s += c.toString('utf8') })
    req.on('end', () => resolve(s))
  })
}

function json (res: any, status: number, payload: unknown): void {
  const body = JSON.stringify(payload)
  res.writeHead(status, { 'content-type': 'application/json', 'content-length': Buffer.byteLength(body) })
  res.end(body)
}

beforeAll(async () => {
  fake = createServer((req, res) => {
    void (async () => {
      const url = new URL(req.url ?? '/', 'http://127.0.0.1')
      const body = await readBody(req)
      const form = new URLSearchParams(body)
      if (url.pathname === '/consumers/oauth2/v2.0/devicecode') {
        seen.scope = form.get('scope') ?? ''
        if (!form.get('client_id')) return json(res, 400, { error: 'invalid_client' })
        return json(res, 200, {
          device_code: 'DEV-CODE-1',
          user_code: 'WXYZ-1234',
          verification_uri: 'https://microsoft.com/link',
          expires_in: 900,
          interval: 1,
          message: 'To sign in, use a web browser…'
        })
      }
      if (url.pathname === '/consumers/oauth2/v2.0/token') {
        tokenCalls++
        seen.tokenClientId = form.get('client_id') ?? ''
        if (form.get('grant_type') !== 'urn:ietf:params:oauth:grant-type:device_code') {
          return json(res, 400, { error: 'unsupported_grant_type' })
        }
        if (mode === 'pending') return json(res, 400, { error: 'authorization_pending' })
        if (mode === 'pending2' && tokenCalls <= 2) return json(res, 400, { error: 'authorization_pending' })
        if (mode === 'slow_down') return json(res, 400, { error: 'slow_down' })
        if (mode === 'expired') return json(res, 400, { error: 'expired_token' })
        if (mode === 'declined') return json(res, 400, { error: 'authorization_declined' })
        return json(res, 200, { access_token: 'MS-ACCESS-TOKEN', token_type: 'Bearer', expires_in: 3600 })
      }
      if (url.pathname === '/user/authenticate') {
        return json(res, 200, { Token: 'XBL-TOKEN', DisplayClaims: { xui: [{ uhs: 'uhs-1' }] } })
      }
      if (url.pathname === '/xsts/authorize') {
        if (mode === 'xsts_err') return json(res, 401, { Identity: '0', XErr: 2148916233, Message: 'no xbox account' })
        return json(res, 200, { Token: 'XSTS-TOKEN', DisplayClaims: { xui: [{ uhs: 'uhs-1' }] } })
      }
      if (url.pathname === '/minecraft/profile') {
        seen.authHeader = String(req.headers.authorization ?? '')
        if (mode === 'no_profile') return json(res, 404, { path: '/minecraft/profile', error: 'NOT_FOUND' })
        return json(res, 200, { id: PROFILE_UUID, name: 'Notch' })
      }
      return json(res, 404, { error: 'not_found', path: url.pathname })
    })()
  })
  await new Promise<void>((resolvePromise) => fake.listen(0, '127.0.0.1', () => resolvePromise()))
  const addr = fake.address()
  const port = typeof addr === 'object' && addr ? addr.port : 0
  fakeUrl = `http://127.0.0.1:${port}`

  srv = await startTestServer({
    MS_CLIENT_ID: 'test-client-id',
    MS_TENANT: 'consumers',
    MS_LOGIN_BASE: fakeUrl,
    MS_XBL_BASE: fakeUrl,
    MS_XSTS_BASE: fakeUrl,
    MS_PROFILE_BASE: fakeUrl,
    PUBLIC_BASE_URL: 'https://stockup.example.com'
  })
}, 60_000)

afterAll(async () => {
  await srv?.stop()
  await new Promise<void>((resolvePromise) => fake.close(() => resolvePromise()))
})

describe('微软 device code 登录', () => {
  it('配置了就返回 userCode / verificationUri / deviceCode / interval / expiresIn', async () => {
    mode = 'ok'
    tokenCalls = 0
    const c = new ApiClient(srv.base)
    const r = await c.get('/api/auth/microsoft/start')
    expect(r.status).toBe(200)
    expect(r.body.ok).toBe(true)
    expect(r.body.userCode).toBe('WXYZ-1234')
    expect(r.body.verificationUri).toBe('https://microsoft.com/link')
    expect(r.body.deviceCode).toBe('DEV-CODE-1')
    expect(r.body.interval).toBe(1)
    expect(r.body.expiresIn).toBe(900)
    expect(seen.scope).toContain('XboxLive.signin')
  })

  it('授权未完成 → status=pending（不建会话）', async () => {
    mode = 'pending'
    tokenCalls = 0
    const c = new ApiClient(srv.base)
    const start = await c.get('/api/auth/microsoft/start')
    const r = await c.post('/api/auth/microsoft/poll', { deviceCode: start.body.deviceCode })
    expect(r.status).toBe(200)
    expect(r.body).toEqual({ ok: true, status: 'pending' })
    expect((await c.get('/api/console/session')).body.user).toBe(null)
  })

  it('微软要求放慢 → status=slow_down', async () => {
    mode = 'slow_down'
    const c = new ApiClient(srv.base)
    const start = await c.get('/api/auth/microsoft/start')
    const r = await c.post('/api/auth/microsoft/poll', { deviceCode: start.body.deviceCode })
    expect(r.body.status).toBe('slow_down')
  })

  it('验证码过期 → status=expired', async () => {
    mode = 'expired'
    const c = new ApiClient(srv.base)
    const start = await c.get('/api/auth/microsoft/start')
    const r = await c.post('/api/auth/microsoft/poll', { deviceCode: start.body.deviceCode })
    expect(r.body.status).toBe('expired')
  })

  it('用户拒绝授权 → status=expired 且带原因', async () => {
    mode = 'declined'
    const c = new ApiClient(srv.base)
    const start = await c.get('/api/auth/microsoft/start')
    const r = await c.post('/api/auth/microsoft/poll', { deviceCode: start.body.deviceCode })
    expect(r.body.status).toBe('expired')
    expect(r.body.message).toContain('拒绝')
  })

  it('pending 之后成功 → status=done，会话变成该正版账号（UUID/名字来自 Minecraft 档案）', async () => {
    mode = 'pending2'
    tokenCalls = 0
    const c = new ApiClient(srv.base)
    const start = await c.get('/api/auth/microsoft/start')

    expect((await c.post('/api/auth/microsoft/poll', { deviceCode: start.body.deviceCode })).body.status).toBe('pending')
    expect((await c.post('/api/auth/microsoft/poll', { deviceCode: start.body.deviceCode })).body.status).toBe('pending')

    const done = await c.post('/api/auth/microsoft/poll', { deviceCode: start.body.deviceCode })
    expect(done.status).toBe(200)
    expect(done.body.status).toBe('done')
    expect(done.body.user).toEqual({ uuid: PROFILE_UUID, name: 'Notch', role: 'admin' })
    expect(seen.authHeader).toBe('Bearer XSTS-TOKEN')
    expect(seen.tokenClientId).toBe('test-client-id')

    const s = await c.get('/api/console/session')
    expect(s.body.user.uuid).toBe(PROFILE_UUID)
    expect(s.body.staff).toBe(true)
    // 真正建立会话：能访问控制台
    const state = await c.get('/api/console/state')
    expect(state.status).toBe(200)
  })

  it('XSTS 报 2148916233（没有 Xbox 档案）→ 明确中文提示', async () => {
    mode = 'xsts_err'
    const c = new ApiClient(srv.base)
    const start = await c.get('/api/auth/microsoft/start')
    const r = await c.post('/api/auth/microsoft/poll', { deviceCode: start.body.deviceCode })
    expect(r.status).toBe(200)
    expect(r.body.ok).toBe(false)
    expect(r.body.error).toBe('xsts_2148916233')
    expect(r.body.message).toContain('Xbox')
  })

  it('拿不到 Minecraft 正版档案 → 明确报错并引导用配对码', async () => {
    mode = 'no_profile'
    const c = new ApiClient(srv.base)
    const start = await c.get('/api/auth/microsoft/start')
    const r = await c.post('/api/auth/microsoft/poll', { deviceCode: start.body.deviceCode })
    expect(r.status).toBe(200)
    expect(r.body.ok).toBe(false)
    expect(r.body.error).toBe('no_minecraft_profile')
    expect(r.body.message).toContain('配对码')
    expect((await c.get('/api/console/session')).body.user).toBe(null)
  })
})
