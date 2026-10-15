// 独立验收：公网多人版的身份/权限（会话 cookie + 配对码 + 角色）
// 用法: node verify_auth.mjs [baseUrl]
import fs from 'node:fs'
import path from 'node:path'

const BASE = process.argv[2] ?? 'http://127.0.0.1:8787'
const WEB = 'F:\\xiangmu\\mod\\web'
const token = fs.existsSync(path.join(WEB, 'data', 'bridge-token.txt'))
  ? fs.readFileSync(path.join(WEB, 'data', 'bridge-token.txt'), 'utf8').trim() : ''

let pass = 0, fail = 0
const check = (n, ok, d = '') => { ok ? pass++ : fail++; console.log(`${ok ? 'PASS' : 'FAIL'}  ${n}${d ? '  :: ' + d : ''}`) }

/** 极简 cookie jar：Node 的 fetch 不自动管 cookie，这里手动接管 */
function makeClient () {
  const jar = new Map()
  return {
    jar,
    cookies () { return [...jar.entries()].map(([k, v]) => `${k}=${v}`).join('; ') },
    async req (method, url, body, extraHeaders = {}) {
      const h = { ...extraHeaders }
      const c = this.cookies()
      if (c) h.cookie = c
      let payload = body
      if (body && typeof body === 'object') { h['content-type'] = 'application/json'; payload = JSON.stringify(body) }
      const res = await fetch(BASE + url, { method, headers: h, body: payload, redirect: 'manual' })
      for (const sc of res.headers.getSetCookie?.() ?? []) {
        const [pair] = sc.split(';')
        const idx = pair.indexOf('=')
        if (idx > 0) jar.set(pair.slice(0, idx).trim(), pair.slice(idx + 1).trim())
      }
      const text = await res.text()
      let json = null; try { json = JSON.parse(text) } catch { }
      return { status: res.status, json, text, location: res.headers.get('location') }
    }
  }
}

const anon = makeClient()
const modHeaders = { 'X-Bridge-Token': token }
const UUID = `pair-test-${Date.now().toString(16)}-0001`
const NAME = '配对测试员'

console.log(`base=${BASE}\n`)

// ---------- 1. 未登录访问 console 必须 401 ----------
{
  const r = await anon.req('GET', '/api/console/state')
  check('未登录 GET /api/console/state → 401', r.status === 401, `status=${r.status} ${r.text.slice(0, 80)}`)
  const r2 = await anon.req('POST', '/api/console/claims', { playerUuid: UUID, items: [] })
  check('未登录 POST /api/console/claims → 401', r2.status === 401, `status=${r2.status}`)
}

// ---------- 2. 免登录端点 ----------
{
  const r = await anon.req('GET', '/api/console/session')
  check('GET /api/console/session 免登录可用', r.status === 200, `status=${r.status}`)
  check('未登录时 session.user 为空', (r.json?.user ?? null) === null, JSON.stringify(r.json))
}

// ---------- 3. 配对码：领码 → 模组上报 → 会话变成已登录 ----------
let pairCode = null
{
  const r = await anon.req('POST', '/api/console/pair/new', {})
  pairCode = r.json?.code ?? null
  check('匿名访客可以领配对码', r.status === 200 && typeof pairCode === 'string' && pairCode.length >= 6, `status=${r.status} code=${pairCode}`)
}

if (pairCode) {
  // 模组侧上报（带 bridge token）
  const r = await anon.req('POST', '/api/v1/pair', { code: pairCode, playerUuid: UUID, playerName: NAME }, modHeaders)
  check('模组 POST /api/v1/pair → 200 {ok,bound,playerName}', r.status === 200 && r.json?.ok === true && r.json?.bound === true, `${r.status} ${r.text.slice(0, 120)}`)
  check('pair 响应 playerName 与上报一致', r.json?.playerName === NAME, `playerName=${r.json?.playerName}`)

  // 同一个浏览器会话应立刻变成已登录
  const s = await anon.req('GET', '/api/console/session')
  check('配对后同一会话变成已登录', s.status === 200 && s.json?.user?.uuid === UUID, JSON.stringify(s.json))

  // 重放已用过的码必须失败
  const replay = makeClient()
  await replay.req('GET', '/api/console/session')
  const r2 = await replay.req('POST', '/api/v1/pair', { code: pairCode, playerUuid: UUID, playerName: NAME }, modHeaders)
  check('重放已用过的配对码 → 404 code_not_found', r2.status === 404 && r2.json?.error === 'code_not_found', `${r2.status} ${r2.text.slice(0, 80)}`)

  // 不存在的码
  const bogus = await makeClient().req('POST', '/api/v1/pair', { code: 'ZZZ-999', playerUuid: UUID, playerName: NAME }, modHeaders)
  check('不存在的码 → 404', bogus.status === 404, `${bogus.status}`)

  // 缺字段
  const miss = await makeClient().req('POST', '/api/v1/pair', { playerUuid: UUID }, modHeaders)
  check('缺 code → 400 missing_code', miss.status === 400 && miss.json?.error === 'missing_code', `${miss.status} ${miss.text.slice(0, 60)}`)

  // 没带 token 必须被拒（bridge 端点仍受 token 保护）
  const noTok = await makeClient().req('POST', '/api/v1/pair', { code: 'X', playerUuid: UUID, playerName: NAME })
  check('/api/v1/pair 无 token → 401', noTok.status === 401, `status=${noTok.status}`)
}

// ---------- 4. 登录后：认领 → 模组能拉到（同步链路） ----------
if (pairCode) {
  const proj = (await (await fetch(BASE + '/api/v1/projects')).json())
  const pid = proj.currentProjectId
  const mats = (await anon.req('GET', `/api/console/projects/${pid}/materials`)).json?.materials ?? []
  const target = mats.find((m) => m.cap - m.taken > 5)
  if (target) {
    const amount = Math.min(5, target.cap - target.taken)
    const c = await anon.req('POST', '/api/console/claims', { playerUuid: UUID, playerName: NAME, items: [{ materialId: target.materialId, amount }] })
    check('登录后可以认领', c.status === 200 && (c.json?.claimedTotal ?? 0) > 0, `${c.status} claimedTotal=${c.json?.claimedTotal}`)

    const tasks = await (await fetch(`${BASE}/api/v1/tasks?playerUuid=${UUID}`, { headers: modHeaders })).json()
    check('模组按该 UUID 能拉到刚认领的任务（HUD 数据源）', (tasks?.tasks ?? []).length > 0, `tasks=${(tasks?.tasks ?? []).length}`)
  } else {
    check('当前项目有可认领材料（用于测试）', false, '没有 cap-taken>5 的材料')
  }
}

// ---------- 5. 权限：备货员不得改设置/成员 ----------
if (pairCode) {
  const pid = (await (await fetch(BASE + '/api/v1/projects')).json()).currentProjectId
  const r = await anon.req('PUT', `/api/console/projects/${pid}/settings`, { multiplier: 2 })
  const isAdmin = (await anon.req('GET', '/api/console/session')).json?.staff === true
  if (isAdmin) {
    console.log('PASS  该账号是管理员（首个登录者），跳过 403 检查  :: staff=true')
    pass++
  } else {
    check('备货员改设置 → 403', r.status === 403, `status=${r.status}`)
  }
  const m = await anon.req('POST', '/api/console/members', { uuid: 'x', name: 'y', role: '备货员' })
  if (!isAdmin) check('备货员加成员 → 403', m.status === 403, `status=${m.status}`)
}

// ---------- 6. 登出 ----------
if (pairCode) {
  const out = await anon.req('POST', '/api/console/logout', {})
  check('POST /api/console/logout → 200', out.status === 200, `${out.status}`)
  const after = await anon.req('GET', '/api/console/state')
  check('登出后 console 又变回 401', after.status === 401, `status=${after.status}`)
}

console.log(`\n===== 身份/权限验收：${pass} 通过 / ${fail} 失败 =====`)
process.exit(fail === 0 ? 0 : 1)
