/**
 * 现场口径复现（真打运行中的服务，默认 127.0.0.1:8787）。
 *
 * mode=seed  ：上传投影 → 认领满额 → 容器报「超过认领量」→ 打印三段数字（应当封顶、done=true、percent=100）
 * mode=dirty ：直接把库改成"老版本脏数据"（delivered > amount、confirmed=0），用于重启归一验证
 * mode=check ：重启后检查归一结果（claim 被压回 amount、confirmed 同步、接口 percent=100/done）
 *
 * 用法：
 *   node scripts/verify-completion.mjs seed
 *   （停服务）node scripts/verify-completion.mjs dirty
 *   （再启服务）node scripts/verify-completion.mjs check
 */
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { createRequire } from 'node:module'

const require = createRequire(import.meta.url)
const Database = require('better-sqlite3')

const BASE = process.env.BASE ?? 'http://127.0.0.1:8787'
const TOKEN = readFileSync(join(process.cwd(), 'data', 'bridge-token.txt'), 'utf8').trim()
const DB_PATH = join(process.cwd(), 'data', 'checklist.db')
const SINGLE = 'F:\\ddddddd\\单输出12gt.litematic'
const MAT = 'minecraft:obsidian'
const CAP = 393
const UUID = 'completion-verify-uuid-0001'
const mode = process.argv[2] ?? 'seed'

let pass = 0
let fail = 0
const check = (name, ok, detail = '') => {
  if (ok) { pass++; console.log(`  PASS  ${name}${detail ? '  → ' + detail : ''}`) }
  else { fail++; console.log(`  FAIL  ${name}${detail ? '  → ' + detail : ''}`) }
}

const jar = new Map()
function absorb (res) {
  const list = typeof res.headers.getSetCookie === 'function' ? res.headers.getSetCookie() : []
  for (const raw of list) {
    const f = raw.split(';')[0]
    const i = f.indexOf('=')
    jar.set(f.slice(0, i).trim(), f.slice(i + 1).trim())
  }
}
async function call (path, o = {}) {
  const h = {}
  if (o.body !== undefined) h['content-type'] = 'application/json'
  if (o.token) h['X-Bridge-Token'] = o.token
  if (jar.size) h.cookie = [...jar].map(([k, v]) => `${k}=${v}`).join('; ')
  const r = await fetch(BASE + path, { method: o.method ?? (o.body !== undefined ? 'POST' : 'GET'), headers: h, body: o.body !== undefined ? JSON.stringify(o.body) : undefined })
  absorb(r)
  const t = await r.text()
  let b = null
  try { b = t ? JSON.parse(t) : null } catch { b = t }
  return { status: r.status, body: b }
}
async function upload () {
  const form = new FormData()
  form.append('file', new Blob([new Uint8Array(readFileSync(SINGLE))]), '单输出12gt.litematic')
  const h = jar.size ? { cookie: [...jar].map(([k, v]) => `${k}=${v}`).join('; ') } : {}
  const r = await fetch(`${BASE}/api/v1/projects`, { method: 'POST', headers: h, body: form })
  absorb(r)
  return r.json()
}
async function login () {
  const code = await call('/api/console/pair/new', { body: {} })
  await call('/api/v1/pair', { token: TOKEN, body: { code: code.body.code, playerUuid: UUID, playerName: 'CompletionTester' } })
}

if (mode === 'seed') {
  console.log('\n===== seed：认领满额 → 容器报「超过认领量」 =====')
  const up = await upload()
  check('上传投影', up.ok === true, `projectId=${up.projectId}`)
  await login()
  const c = await call('/api/v1/claims', { body: { projectId: up.projectId, playerUuid: UUID, playerName: 'CompletionTester', items: [{ materialId: MAT, amount: CAP }] } })
  check(`认领 ${MAT} ${CAP}`, c.body.items[0].accepted === CAP)
  const ing = await call('/api/v1/ingest', {
    token: TOKEN,
    body: { playerUuid: UUID, dimension: 'minecraft:overworld', containerPos: [-101, 103, 259], containerType: 'minecraft:barrel', clientSeq: 1, items: [{ materialId: MAT, count: CAP + 262 }] }
  })
  // P24：不按认领量截断，如实记账
  check('入库响应如实记账（不截断）', ing.body.accepted?.[0]?.accepted === CAP + 262 && ing.body.accepted?.[0]?.totalDelivered === CAP + 262, JSON.stringify(ing.body.accepted))

  const tasks = await call(`/api/v1/tasks?playerUuid=${UUID}`, { token: TOKEN })
  const task = tasks.body.tasks.find((t) => t.materialId === MAT)
  check('tasks: delivered 是真实入库量、confirmed = min(delivered, 认领量)', task.delivered === CAP + 262 && task.confirmed === CAP && task.need === CAP, JSON.stringify({ need: task.need, delivered: task.delivered, confirmed: task.confirmed }))
  check('tasks: done = true（HUD 不会挂「网页待确认」）', task.done === true)

  const mats = await call(`/api/console/projects/${up.projectId}/materials`)
  const m = mats.body.materials.find((x) => x.materialId === MAT)
  check('material 视图: percent 封顶 100 / over / surplus=262 / done', m.percent === 100 && m.over === true && m.surplus === 262 && m.status === 'done', `delivered=${m.delivered} cap=${m.cap} surplus=${m.surplus}`)

  const db = new Database(DB_PATH, { readonly: true })
  const row = db.prepare('SELECT amount, prepared, delivered, confirmed FROM claim WHERE material_id=? AND player_uuid=?').get(MAT, UUID)
  const ledger = db.prepare('SELECT max_count FROM container_count WHERE player_uuid=? AND material_id=?').get(UUID, MAT)
  db.close()
  console.log('  库: claim =', JSON.stringify(row), ' 容器台账 max_count =', ledger?.max_count)
  check('库: delivered 如实记 655（> 认领量）、confirmed=393、prepared=0', row.delivered === CAP + 262 && row.confirmed === CAP && row.prepared === 0)
  check('容器台账与 claim.delivered 一致（655）', ledger?.max_count === CAP + 262)
}

if (mode === 'dirty') {
  console.log('\n===== dirty：把 confirmed 改成老版本的 0（delivered 保留真实值） =====')
  const db = new Database(DB_PATH)
  // 老版本：confirmed = min(prepared, delivered, amount)，模组不上报 prepared → 恒 0
  db.prepare('UPDATE claim SET confirmed = 0 WHERE material_id = ? AND player_uuid = ?').run(MAT, UUID)
  db.prepare('UPDATE material SET confirmed = 0 WHERE material_id = ?').run(MAT)
  const row = db.prepare('SELECT amount, delivered, confirmed FROM claim WHERE material_id=? AND player_uuid=?').get(MAT, UUID)
  db.close()
  check('已造出老口径数据（confirmed=0、delivered 仍是真实值）', row.confirmed === 0 && row.delivered > row.amount, JSON.stringify(row))
  console.log('  → 现在去重启服务（npm run dev），再跑 `node scripts/verify-completion.mjs check`')
}

if (mode === 'check') {
  console.log('\n===== check：重启修正后的结果（只修 confirmed，delivered 不许被改） =====')
  const projects = await call('/api/v1/projects')
  const pid = projects.body.projects[0].id
  const db = new Database(DB_PATH, { readonly: true })
  const row = db.prepare('SELECT amount, delivered, confirmed FROM claim WHERE material_id=? AND player_uuid=?').get(MAT, UUID)
  const mat = db.prepare('SELECT delivered, confirmed, cap FROM material WHERE project_id=? AND material_id=?').get(pid, MAT)
  db.close()
  check('claim.delivered 没被截断（仍 655）', row.delivered === CAP + 262, JSON.stringify(row))
  check('claim.confirmed 修正为 min(delivered, amount)=393', row.confirmed === CAP)
  check('material 聚合同步（delivered=655 / confirmed=393）', mat.delivered === CAP + 262 && mat.confirmed === CAP, JSON.stringify(mat))

  await login()
  const mats = await call(`/api/console/projects/${pid}/materials`)
  const m = mats.body.materials.find((x) => x.materialId === MAT)
  check('接口: percent=100（封顶）/ status=done / surplus=262', m.percent === 100 && m.status === 'done' && m.surplus === 262, JSON.stringify({ percent: m.percent, status: m.status, surplus: m.surplus, delivered: m.delivered }))
  const tasks = await call(`/api/v1/tasks?playerUuid=${UUID}`, { token: TOKEN })
  const task = tasks.body.tasks.find((t) => t.materialId === MAT)
  check('tasks: delivered=655 / confirmed=393 / done=true', task.delivered === CAP + 262 && task.confirmed === CAP && task.done === true)
}

console.log(`\n===== ${mode} 汇总：PASS ${pass} / FAIL ${fail} =====\n`)
process.exitCode = fail === 0 ? 0 : 1
