/**
 * 交付前的"判据复跑"脚本：对**真实运行中的服务**（默认 127.0.0.1:8787）打真 HTTP，
 * 逐条打印任务书第 3 节的 6 条判据结果。
 *
 * 用法：先 `npm run dev`，另开一个终端 `node scripts/verify-live.mjs`
 */
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { createRequire } from 'node:module'

const require = createRequire(import.meta.url)
const Database = require('better-sqlite3')

const BASE = process.env.BASE ?? 'http://127.0.0.1:8787'
const WEB = process.cwd()
const TOKEN = readFileSync(join(WEB, 'data', 'bridge-token.txt'), 'utf8').trim()
const SINGLE = 'F:\\ddddddd\\单输出12gt.litematic'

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

const uuid = (n) => `00000000-0000-4000-9000-${String(n).padStart(12, '0')}`

/** 会话 Cookie 罐：/api/console/* 现在要求登录，脚本先用配对码登录一次。 */
const jar = new Map()
function absorb (res) {
  const list = typeof res.headers.getSetCookie === 'function' ? res.headers.getSetCookie() : []
  for (const raw of list) {
    const first = raw.split(';')[0]
    const i = first.indexOf('=')
    const k = first.slice(0, i).trim()
    const v = first.slice(i + 1).trim()
    if (v) jar.set(k, v)
    else jar.delete(k)
  }
}
function cookieHeader () {
  return [...jar].map(([k, v]) => `${k}=${v}`).join('; ')
}

async function json (path, init = {}) {
  const headers = { ...(init.headers ?? {}) }
  const ck = cookieHeader()
  if (ck) headers.cookie = ck
  const res = await fetch(BASE + path, { ...init, headers })
  absorb(res)
  const text = await res.text()
  let body = null
  try {
    body = text ? JSON.parse(text) : null
  } catch {
    body = text
  }
  return { status: res.status, body }
}

const post = (path, payload, token) =>
  json(path, {
    method: 'POST',
    headers: { 'content-type': 'application/json', ...(token ? { 'X-Bridge-Token': token } : {}) },
    body: JSON.stringify(payload)
  })

console.log('\n===== 判据 6：npm run dev 后 GET /api/health =====')
const health = await json('/api/health')
check('GET /api/health 200 且 ok=true', health.status === 200 && health.body?.ok === true, JSON.stringify(health.body))

console.log('\n===== 判据 3：导入 + 列表 materialCount =====')
const data = readFileSync(SINGLE)
const form = new FormData()
form.append('file', new Blob([new Uint8Array(data)]), '单输出12gt.litematic')
const up = await json('/api/v1/projects', { method: 'POST', body: form })
check('上传返回 materialCount=3212 / kinds=54', up.status === 200 && up.body.materialCount === 3212 && up.body.materialKinds === 54, `projectId=${up.body?.projectId} parseMs=${up.body?.parseMs}`)
const list = await json('/api/v1/projects')
const proj = list.body.projects.find((p) => p.id === up.body.projectId)
check('GET /api/v1/projects 里 materialCount=3212', proj?.materialCount === 3212, `projects=${list.body.projects.length}`)
const projectId = up.body.projectId

console.log('\n===== 判据 4：20 并发 HTTP 认领不超领 =====')
// /api/console/* 现在要求登录：先领配对码 → 模组核销 → 这个脚本的会话就登录了
const verifierUuid = uuid(1)
const pairCode = await post('/api/console/pair/new', {})
const paired = await post('/api/v1/pair', { code: pairCode.body.code, playerUuid: verifierUuid, playerName: 'Verifier' }, TOKEN)
check('判据 4 前置：配对码登录成功（login 后才能读可认领量）', paired.status === 200 && paired.body.bound === true, `code=${pairCode.body.code}`)
const mats = await json(`/api/console/projects/${projectId}/materials`)
const target = mats.body.materials.filter((m) => m.taken === 0 && m.cap >= 20).sort((a, b) => b.cap - a.cap)[0]
const cap = target.cap
const per = Math.ceil(cap / 10)
const responses = await Promise.all(
  Array.from({ length: 20 }, (_, i) =>
    post('/api/v1/claims', {
      projectId,
      playerUuid: uuid(100 + i),
      playerName: `hauler${i}`,
      items: [{ materialId: target.materialId, amount: per }]
    })
  )
)
const acceptedSum = responses.reduce((a, r) => a + (r.body.items[0].ok ? r.body.items[0].accepted : 0), 0)
const okCount = responses.filter((r) => r.body.items[0].ok).length
check(`成功量之和 === 可认领量（${target.materialId}）`, acceptedSum === cap, `sum=${acceptedSum} cap=${cap} 成功=${okCount} 拒绝=${20 - okCount} 每发=${per}`)
const db = new Database(join(WEB, 'data', 'checklist.db'), { readonly: true })
const over = db.prepare('SELECT COUNT(*) c FROM material WHERE taken > cap').get().c
const takenRow = db.prepare('SELECT taken, cap FROM material WHERE project_id=? AND material_id=?').get(projectId, target.materialId)
const claimSum = db.prepare('SELECT COALESCE(SUM(amount),0) s FROM claim WHERE project_id=? AND material_id=?').get(projectId, target.materialId).s
check('0 条超额（taken <= cap）', over === 0 && takenRow.taken <= takenRow.cap, `taken=${takenRow.taken} cap=${takenRow.cap} 全库超额行=${over}`)
check('认领账目真落库（claim.amount 合计 === taken）', claimSum === takenRow.taken, `claim合计=${claimSum}`)

console.log('\n===== 判据 5：入库增量 64→128 + 幂等 + 401 =====')
const u = uuid(900)
const m2 = mats.body.materials.filter((m) => m.taken === 0 && m.cap >= 200 && m.materialId !== target.materialId).sort((a, b) => b.cap - a.cap)[0]
await post('/api/v1/claims', { projectId, playerUuid: u, playerName: 'ingester', items: [{ materialId: m2.materialId, amount: 200 }] })
const pos = [10, 64, 10]
const i1 = await post('/api/v1/ingest', { playerUuid: u, dimension: 'minecraft:overworld', containerPos: pos, containerType: 'minecraft:barrel', clientSeq: 1, items: [{ materialId: m2.materialId, count: 64 }] }, TOKEN)
check('先报 64 → accepted=64 / totalDelivered=64', i1.body.accepted?.[0]?.accepted === 64 && i1.body.accepted?.[0]?.totalDelivered === 64, JSON.stringify(i1.body.accepted))
const i2 = await post('/api/v1/ingest', { playerUuid: u, dimension: 'minecraft:overworld', containerPos: pos, containerType: 'minecraft:barrel', clientSeq: 2, items: [{ materialId: m2.materialId, count: 128 }] }, TOKEN)
check('再报 128（含原 64）→ totalDelivered=128', i2.body.accepted?.[0]?.totalDelivered === 128 && i2.body.accepted?.[0]?.accepted === 64, JSON.stringify(i2.body.accepted))
const again = await post('/api/v1/ingest', { playerUuid: u, dimension: 'minecraft:overworld', containerPos: pos, containerType: 'minecraft:barrel', clientSeq: 2, items: [{ materialId: m2.materialId, count: 128 }] }, TOKEN)
const delivered = db.prepare('SELECT delivered FROM claim WHERE player_uuid=? AND material_id=?').get(u, m2.materialId).delivered
check('同 clientSeq 重投结果不变（库中 delivered 仍 128）', JSON.stringify(again.body) === JSON.stringify(i2.body) && delivered === 128, `delivered=${delivered}`)
const bad = await post('/api/v1/ingest', { playerUuid: u, dimension: 'minecraft:overworld', containerPos: pos, containerType: 'minecraft:barrel', clientSeq: 3, items: [] }, 'wrong-token')
const badTasks = await json(`/api/v1/tasks?playerUuid=${u}`, { headers: { 'X-Bridge-Token': 'wrong-token' } })
const goodTasks = await json(`/api/v1/tasks?playerUuid=${u}`, { headers: { 'X-Bridge-Token': TOKEN } })
check('token 错 → 401（ingest / tasks）', bad.status === 401 && badTasks.status === 401, `ingest=${bad.status} tasks=${badTasks.status}`)
check('token 对 → tasks 200，字段齐全', goodTasks.status === 200 && Object.keys(goodTasks.body.tasks[0]).sort().join(',') === 'box,confirmed,delivered,done,item,materialId,nameZh,need,prepared,stack', `tasks=${goodTasks.body.tasks.length}`)
db.close()

console.log('\n===== 判据 1 / 2（见 npm test 输出）=====')
console.log('  npm test 覆盖：6 个真实投影自校验 + 耗时 ≤3s + 全量用例')
console.log('  npm run build 覆盖：dist/index.html + assets')

console.log(`\n===== 实跑汇总：PASS ${pass} / FAIL ${fail} =====\n`)
process.exitCode = fail === 0 ? 0 : 1
