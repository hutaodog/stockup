/**
 * 公网鉴权的端到端实跑（打真实运行中的服务，默认 127.0.0.1:8787）：
 *   handshake(真实UUID) → 网页领配对码 → 模组 POST /api/v1/pair → 带 Cookie 看 session
 *   → 认领 → GET /api/v1/tasks?playerUuid= 能拉到 → 未登录/越权都拦住
 *
 * 用法：先 `npm run dev`，另开终端 `node scripts/verify-auth.mjs`
 */
import { readFileSync } from 'node:fs'
import { join } from 'node:path'

const BASE = process.env.BASE ?? 'http://127.0.0.1:8787'
const TOKEN = readFileSync(join(process.cwd(), 'data', 'bridge-token.txt'), 'utf8').trim()

let pass = 0
let fail = 0
function check (name, ok, detail = '') {
  if (ok) {
    pass++
    console.log(`  PASS  ${name}${detail ? '  → ' + detail : ''}`)
  } else {
    fail++
    console.log(`  FAIL  ${name}${detail ? '  → ' + detail : ''}`)
  }
}

class Jar {
  constructor () { this.c = new Map() }
  header () { return [...this.c].map(([k, v]) => `${k}=${v}`).join('; ') }
  absorb (res) {
    const list = typeof res.headers.getSetCookie === 'function' ? res.headers.getSetCookie() : []
    for (const raw of list) {
      const first = raw.split(';')[0]
      const i = first.indexOf('=')
      const k = first.slice(0, i).trim()
      const v = first.slice(i + 1).trim()
      if (v) this.c.set(k, v)
      else this.c.delete(k)
    }
  }
}

async function call (jar, path, opts = {}) {
  const headers = { ...(opts.headers ?? {}) }
  if (opts.body !== undefined) headers['content-type'] = 'application/json'
  if (opts.token) headers['X-Bridge-Token'] = opts.token
  if (jar && jar.header()) headers.cookie = jar.header()
  const res = await fetch(BASE + path, {
    method: opts.method ?? (opts.body !== undefined ? 'POST' : 'GET'),
    headers,
    body: opts.body !== undefined ? JSON.stringify(opts.body) : undefined
  })
  if (jar) jar.absorb(res)
  const text = await res.text()
  let body = null
  try { body = text ? JSON.parse(text) : null } catch { body = text }
  return { status: res.status, body }
}

const REAL_UUID = '2f7c1b3a-9d4e-4a51-8f6b-0c1d2e3f4a5b'

console.log('\n===== 1. 未登录：控制台一律 401 =====')
const anon = new Jar()
const s0 = await call(anon, '/api/console/state')
check('GET /api/console/state 未登录 → 401', s0.status === 401 && s0.body?.error === 'unauthorized', `status=${s0.status}`)
const c0 = await call(anon, '/api/console/claims', { body: { playerUuid: REAL_UUID, items: [{ materialId: 'minecraft:stone', amount: 1 }] } })
check('POST /api/console/claims 未登录 → 401', c0.status === 401)
const set0 = await call(anon, '/api/console/projects/1/settings', { method: 'PUT', body: { multiplier: 9 } })
check('PUT settings 未登录 → 401', set0.status === 401)

console.log('\n===== 2. 匿名会话仍在（未登录 ≠ 无会话） =====')
const sess0 = await call(anon, '/api/console/session')
check('GET /api/console/session → user=null, staff=false', sess0.status === 200 && sess0.body.user === null && sess0.body.staff === false, JSON.stringify(sess0.body))
check('已下发 sid Cookie', Boolean(anon.c.get('sid')), `sid=${(anon.c.get('sid') ?? '').slice(0, 8)}…`)

console.log('\n===== 3. 模组握手 + 网页领码 + 游戏内核销 =====')
const hs = await call(null, '/api/v1/handshake', { token: TOKEN, body: { playerUuid: REAL_UUID, playerName: 'Notch', mcVersion: '26.1.2', modVersion: '1.0.0' } })
check('POST /api/v1/handshake → bound', hs.status === 200 && hs.body.bound === true, JSON.stringify(hs.body))
const code = await call(anon, '/api/console/pair/new', { body: {} })
check('POST /api/console/pair/new → 易读码', code.status === 200 && /^[A-HJ-NP-Z2-9]{3}-[A-HJ-NP-Z2-9]{3}$/.test(code.body.code), `code=${code.body.code}`)
const pair = await call(null, '/api/v1/pair', { token: TOKEN, body: { code: code.body.code, playerUuid: REAL_UUID, playerName: 'Notch' } })
check('POST /api/v1/pair → bound', pair.status === 200 && pair.body.bound === true, JSON.stringify(pair.body))
const replay = await call(null, '/api/v1/pair', { token: TOKEN, body: { code: code.body.code, playerUuid: REAL_UUID, playerName: 'Notch' } })
check('重放已用过的码 → 404 code_not_found', replay.status === 404 && replay.body.error === 'code_not_found')
const badToken = await call(null, '/api/v1/pair', { token: 'wrong-token', body: { code: 'AAA-111', playerUuid: REAL_UUID } })
check('配对接口错 token → 401', badToken.status === 401)

console.log('\n===== 4. 同一个浏览器会话已经登录 =====')
const sess1 = await call(anon, '/api/console/session')
check('带 Cookie 看 session → 就是那个 UUID', sess1.body.user?.uuid === REAL_UUID, JSON.stringify(sess1.body.user))
check('第一个登录的人 = 管理员（staff=true）', sess1.body.staff === true)
const state1 = await call(anon, '/api/console/state')
check('GET /api/console/state → 200', state1.status === 200, `project=${state1.body?.project?.fileName}`)

console.log('\n===== 5. 认领 → 模组 tasks 能拉到 =====')
const mats = await call(anon, `/api/console/projects/${state1.body.project.id}/materials`)
const target = mats.body.materials.filter((m) => m.remaining > 0).sort((a, b) => b.cap - a.cap)[0]
const claim = await call(anon, '/api/console/claims', {
  body: { projectId: state1.body.project.id, playerUuid: REAL_UUID, playerName: 'Notch', items: [{ materialId: target.materialId, amount: 64 }] }
})
check('认领 64 个', claim.status === 200 && claim.body.items[0].accepted === 64, `${target.nameZh} accepted=${claim.body.items[0]?.accepted}`)
const tasks = await call(null, `/api/v1/tasks?playerUuid=${REAL_UUID}`, { token: TOKEN })
const task = tasks.body.tasks.find((t) => t.materialId === target.materialId)
check('GET /api/v1/tasks 拉到该任务（游戏内 HUD 数据源）', Boolean(task) && task.need === 64, `need=${task?.need} nameZh=${task?.nameZh}`)

console.log('\n===== 6. 退出登录 =====')
const out = await call(anon, '/api/console/logout', { body: {} })
check('POST /api/console/logout → ok', out.status === 200 && out.body.ok === true)
const after = await call(anon, '/api/console/state')
check('退出后同一 Cookie → 401', after.status === 401)

console.log(`\n===== 鉴权实跑汇总：PASS ${pass} / FAIL ${fail} =====\n`)
process.exitCode = fail === 0 ? 0 : 1
