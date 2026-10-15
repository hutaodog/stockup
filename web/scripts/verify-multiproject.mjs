/**
 * 复现并验证「多项目下入库记错项目」的修复（真打运行中的服务，默认 127.0.0.1:8787）。
 *
 * 场景与线上一致：两个项目**都含同一种材料**，玩家在两个项目里都认领过。
 *   旧行为：入库可能记到旧项目 → 当前项目 delivered 永远是 0 → HUD 显示"我入库了但 HUD 不动"。
 *   新行为：当前项目优先；当前项目没认领时回退到最近更新的那条，并在 accepted[].projectId 里标明。
 *
 * 用法：先 `npm run dev`，另开终端 `node scripts/verify-multiproject.mjs`
 */
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { createRequire } from 'node:module'

const require = createRequire(import.meta.url)
const Database = require('better-sqlite3')

const BASE = process.env.BASE ?? 'http://127.0.0.1:8787'
const TOKEN = readFileSync(join(process.cwd(), 'data', 'bridge-token.txt'), 'utf8').trim()
const SINGLE = 'F:\\ddddddd\\单输出12gt.litematic'
const U = 'multiproject-verify-uuid-0001'
const U2 = 'multiproject-verify-uuid-0002'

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
    const first = raw.split(';')[0]
    const i = first.indexOf('=')
    jar.set(first.slice(0, i).trim(), first.slice(i + 1).trim())
  }
}
async function call (path, { method, body, token, cookies = true } = {}) {
  const headers = {}
  if (body !== undefined) headers['content-type'] = 'application/json'
  if (token) headers['X-Bridge-Token'] = token
  if (cookies && jar.size) headers.cookie = [...jar].map(([k, v]) => `${k}=${v}`).join('; ')
  const res = await fetch(BASE + path, { method: method ?? (body !== undefined ? 'POST' : 'GET'), headers, body: body !== undefined ? JSON.stringify(body) : undefined })
  absorb(res)
  const text = await res.text()
  let parsed = null
  try { parsed = text ? JSON.parse(text) : null } catch { parsed = text }
  return { status: res.status, body: parsed }
}
async function upload (file) {
  const form = new FormData()
  form.append('file', new Blob([new Uint8Array(readFileSync(file))]), file.split('\\').pop())
  const headers = jar.size ? { cookie: [...jar].map(([k, v]) => `${k}=${v}`).join('; ') } : {}
  const res = await fetch(`${BASE}/api/v1/projects`, { method: 'POST', headers, body: form })
  absorb(res)
  return { status: res.status, body: await res.json() }
}

console.log('\n===== 准备：两个都含同一种材料的项目 =====')
const A = await upload(SINGLE)
const B = await upload(SINGLE)
check('导入两个同材料项目', A.status === 200 && B.status === 200 && A.body.projectId !== B.body.projectId, `A=${A.body.projectId} B=${B.body.projectId}`)
// 上传后 B 自动成为当前项目
const st = await call('/api/console/state')
// 控制台要登录：先走配对码（本脚本顺带再验一次配对链路）
const code = await call('/api/console/pair/new', { body: {} })
await call('/api/v1/pair', { token: TOKEN, body: { code: code.body.code, playerUuid: U, playerName: 'MultiTester' } })
const state = await call('/api/console/state')
check('当前项目 = 后导入的那个（B）', state.body.project.id === B.body.projectId, `current=${state.body.project.id}`)

const materials = await call(`/api/console/projects/${B.body.projectId}/materials`)
const target = materials.body.materials.filter((m) => m.demand >= 100)[0]

console.log('\n===== 核心：两个项目都认领同一材料，再入库 =====')
const ca = await call('/api/v1/claims', { body: { projectId: A.body.projectId, playerUuid: U, playerName: 'MultiTester', items: [{ materialId: target.materialId, amount: 100 }] } })
const cb = await call('/api/v1/claims', { body: { projectId: B.body.projectId, playerUuid: U, playerName: 'MultiTester', items: [{ materialId: target.materialId, amount: 100 }] } })
check('两项目各认领 100', ca.body.items[0].accepted === 100 && cb.body.items[0].accepted === 100, target.nameZh)

const ing = await call('/api/v1/ingest', {
  token: TOKEN,
  body: { playerUuid: U, dimension: 'minecraft:overworld', containerPos: [11, 22, 33], containerType: 'minecraft:barrel', clientSeq: 1, items: [{ materialId: target.materialId, count: 64 }] }
})
check('accepted[] 里带 projectId 且 = 当前项目', ing.body.accepted?.[0]?.projectId === B.body.projectId, JSON.stringify(ing.body.accepted))
check('accepted=64 / totalDelivered=64', ing.body.accepted?.[0]?.accepted === 64 && ing.body.accepted?.[0]?.totalDelivered === 64)

const db = new Database(join(process.cwd(), 'data', 'checklist.db'), { readonly: true })
const rowA = db.prepare('SELECT delivered FROM claim WHERE project_id=? AND material_id=? AND player_uuid=?').get(A.body.projectId, target.materialId, U)
const rowB = db.prepare('SELECT delivered FROM claim WHERE project_id=? AND material_id=? AND player_uuid=?').get(B.body.projectId, target.materialId, U)
check('老项目那一行没被动（delivered=0）', rowA.delivered === 0, `projectA.delivered=${rowA.delivered}`)
check('当前项目那一行记上了（delivered=64）', rowB.delivered === 64, `projectB.delivered=${rowB.delivered}`)

console.log('\n===== HUD 数据源：GET /api/v1/tasks =====')
const tasks = await call(`/api/v1/tasks?playerUuid=${U}`, { token: TOKEN })
const hits = tasks.body.tasks.filter((t) => t.materialId === target.materialId)
check('同一材料只回一条（不再出现两行）', hits.length === 1, `hits=${hits.length}`)
check('HUD 看到 delivered 增长（不再是 0）', hits[0]?.delivered === 64, `delivered=${hits[0]?.delivered}`)

console.log('\n===== 回退规则：当前项目没认领过 → 记到最近更新的那条并标明 =====')
await call(`/api/console/projects/${A.body.projectId}/activate`, { body: {} })
const target2 = materials.body.materials.filter((m) => m.demand >= 50 && m.materialId !== target.materialId)[0]
await call('/api/v1/claims', { body: { projectId: A.body.projectId, playerUuid: U2, playerName: 'LegacyOnly', items: [{ materialId: target2.materialId, amount: 50 }] } })
await call(`/api/console/projects/${B.body.projectId}/activate`, { body: {} })
const ing2 = await call('/api/v1/ingest', {
  token: TOKEN,
  body: { playerUuid: U2, dimension: 'minecraft:overworld', containerPos: [44, 55, 66], containerType: 'minecraft:barrel', clientSeq: 1, items: [{ materialId: target2.materialId, count: 20 }] }
})
check('当前项目没认领 → 记到 A，并在响应里标明 projectId=A', ing2.body.accepted?.[0]?.projectId === A.body.projectId && ing2.body.accepted?.[0]?.accepted === 20, JSON.stringify(ing2.body.accepted))

const ing3 = await call('/api/v1/ingest', {
  token: TOKEN,
  body: { playerUuid: 'never-claimed-uuid-9999', dimension: 'minecraft:overworld', containerPos: [1, 1, 1], containerType: 'minecraft:barrel', clientSeq: 1, items: [{ materialId: target.materialId, count: 10 }] }
})
check('两个项目都没认领 → not_claimed', ing3.body.rejected?.[0]?.reason === 'not_claimed', JSON.stringify(ing3.body.rejected))
db.close()

console.log(`\n===== 多项目入库汇总：PASS ${pass} / FAIL ${fail} =====\n`)
process.exitCode = fail === 0 ? 0 : 1
