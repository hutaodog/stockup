// 独立验收：新口径（已入库**不封顶**、confirmed=min(已入库,认领量)、done=已入库>=认领量、进度按备货量封顶 100%）
// 用法: node verify_completion.mjs [baseUrl] [tokenFile] [dbPath]
import fs from 'node:fs'
import Database from 'better-sqlite3'

const BASE = process.argv[2] ?? 'http://127.0.0.1:8787'
const TOKEN_FILE = process.argv[3] ?? 'F:\\xiangmu\\mod\\web\\data\\bridge-token.txt'
const DB = process.argv[4] ?? 'F:\\xiangmu\\mod\\web\\data\\checklist.db'
const token = fs.readFileSync(TOKEN_FILE, 'utf8').trim()
let pass = 0, fail = 0
const check = (n, ok, d = '') => { ok ? pass++ : fail++; console.log(`${ok ? 'PASS' : 'FAIL'}  ${n}${d ? '  :: ' + d : ''}`) }

const jar = new Map()
const ck = () => [...jar.entries()].map(([k, v]) => `${k}=${v}`).join('; ')
function absorb (r) { for (const sc of r.headers.getSetCookie?.() ?? []) { const [p] = sc.split(';'); const i = p.indexOf('='); if (i > 0) jar.set(p.slice(0, i).trim(), p.slice(i + 1).trim()) } }
async function req (m, u, b, extra = {}) {
  const h = { ...extra }; if (jar.size) h.cookie = ck()
  let pl = b
  if (b && typeof b === 'object') { h['content-type'] = 'application/json'; pl = JSON.stringify(b) }
  const r = await fetch(BASE + u, { method: m, headers: h, body: pl }); absorb(r)
  const t = await r.text(); let j = null; try { j = JSON.parse(t) } catch {}
  return { s: r.status, j, t }
}
const T = { 'X-Bridge-Token': token }
const UUID = `capcheck-${Date.now().toString(16)}`
console.log(`base=${BASE}\ndb=${DB}\n`)

await req('GET', '/api/console/session')
const mk = await req('POST', '/api/console/pair/new', {})
const pr = await req('POST', '/api/v1/pair', { code: mk.j.code, playerUuid: UUID, playerName: '口径验收员' }, T)
check('配对登录', pr.s === 200, JSON.stringify(pr.j))

const proj = (await (await fetch(BASE + '/api/v1/projects')).json())
const pid = proj.currentProjectId
const mats = (await req('GET', `/api/console/projects/${pid}/materials`)).j?.materials ?? []
check('读到当前项目材料', mats.length > 0, `项目 ${pid}，${mats.length} 种`)

// —— 场景一：入库量 > 认领量（要求如实显示，不再截断）——
const A = mats.find((m) => m.cap - m.taken > 700)
const CLAIM_A = 393, INGEST_A = 655
await req('POST', '/api/console/claims', { playerUuid: UUID, playerName: '口径验收员', items: [{ materialId: A.materialId, amount: CLAIM_A }] })
const seqA = Date.now() % 1e9
const ingA = await req('POST', '/api/v1/ingest', {
  playerUuid: UUID, dimension: 'minecraft:overworld', containerPos: [-101, 103, 259], containerType: 'minecraft:barrel',
  clientSeq: seqA, items: [{ materialId: A.materialId, count: INGEST_A }]
}, T)
check('入库响应 accepted 如实记 655（不截断）', Number(ingA.j?.accepted?.[0]?.accepted) === INGEST_A, JSON.stringify(ingA.j))

const db = new Database(DB, { readonly: true })
const row = db.prepare('SELECT amount, delivered, confirmed FROM claim WHERE player_uuid=? AND material_id=?').get(UUID, A.materialId)
check('库内 delivered 如实 655（> 认领量 393）', row?.delivered === INGEST_A, `amount=${row?.amount} delivered=${row?.delivered} confirmed=${row?.confirmed}`)
check('confirmed 按认领量取 min = 393', row?.confirmed === CLAIM_A, `confirmed=${row?.confirmed}`)
const cc = db.prepare('SELECT max_count FROM container_count WHERE material_id=? ORDER BY updated_at DESC LIMIT 1').get(A.materialId)
check('容器台账 max_count = 655', cc?.max_count === INGEST_A, `max_count=${cc?.max_count}`)

const t1 = (await (await fetch(`${BASE}/api/v1/tasks?playerUuid=${UUID}`, { headers: T })).json()).tasks ?? []
const taskA = t1.find((t) => t.materialId === A.materialId)
check('tasks 如实返回 delivered=655 / need=393 / done=true（超额可见）',
  taskA?.delivered === INGEST_A && taskA?.need === CLAIM_A && taskA?.done === true,
  JSON.stringify(taskA))

const matA = ((await req('GET', `/api/console/projects/${pid}/materials`)).j?.materials ?? []).find((m) => m.materialId === A.materialId)
check('材料行 delivered=655（不截断）', matA?.delivered === INGEST_A, `delivered=${matA?.delivered} cap=${matA?.cap}`)
check('进度百分比 = delivered/cap 且封顶 100',
  (matA?.percent ?? 999) <= 100 && Math.abs(matA.percent - Math.min(100, INGEST_A / matA.cap * 100)) < 1.5,
  `percent=${matA?.percent} 期望≈${Math.min(100, INGEST_A / matA.cap * 100).toFixed(1)}`)

// —— 场景二：重复上报同一内容不累加 ——
const again = await req('POST', '/api/v1/ingest', {
  playerUuid: UUID, dimension: 'minecraft:overworld', containerPos: [-101, 103, 259], containerType: 'minecraft:barrel',
  clientSeq: (seqA + 1) % 1e9, items: [{ materialId: A.materialId, count: INGEST_A }]
}, T)
check('同容器同样内容再报一次：accepted=0（不累加）', Number(again.j?.accepted?.[0]?.accepted ?? -1) === 0, JSON.stringify(again.j))
const row2 = db.prepare('SELECT delivered FROM claim WHERE player_uuid=? AND material_id=?').get(UUID, A.materialId)
check('重复上报后 delivered 仍是 655', row2?.delivered === INGEST_A, `delivered=${row2?.delivered}`)

// —— 场景三：部分入库不标完成 ——
const B = mats.find((m) => m.materialId !== A.materialId && m.cap - m.taken > 150)
if (B) {
  const CLAIM_B = 100, INGEST_B = 40
  await req('POST', '/api/console/claims', { playerUuid: UUID, playerName: '口径验收员', items: [{ materialId: B.materialId, amount: CLAIM_B }] })
  await req('POST', '/api/v1/ingest', {
    playerUuid: UUID, dimension: 'minecraft:overworld', containerPos: [-102, 103, 259], containerType: 'minecraft:barrel',
    clientSeq: (seqA + 2) % 1e9, items: [{ materialId: B.materialId, count: INGEST_B }]
  }, T)
  const t2 = (await (await fetch(`${BASE}/api/v1/tasks?playerUuid=${UUID}`, { headers: T })).json()).tasks ?? []
  const taskB = t2.find((t) => t.materialId === B.materialId)
  check('部分入库：delivered=40 且 done=false', taskB?.delivered === INGEST_B && taskB?.done === false, JSON.stringify(taskB))
  const mB = ((await req('GET', `/api/console/projects/${pid}/materials`)).j?.materials ?? []).find((m) => m.materialId === B.materialId)
  check('部分入库材料行 percent 自洽', Math.abs((mB?.percent ?? -1) - Math.min(100, mB.delivered / mB.cap * 100)) < 1.5,
    `percent=${mB?.percent} delivered=${mB?.delivered} cap=${mB?.cap}`)
}
db.close()

console.log(`\n===== 口径验收：${pass} 通过 / ${fail} 失败 =====`)
process.exit(fail === 0 ? 0 : 1)
