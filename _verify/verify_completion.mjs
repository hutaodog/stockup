// 独立验收：完成口径（已入库≥认领量）+ 入库封顶 + confirmed 跟随 delivered
// 用法: node verify_completion.mjs [baseUrl]
import fs from 'node:fs'
import path from 'node:path'
import Database from 'better-sqlite3'

const BASE = process.argv[2] ?? 'http://127.0.0.1:8787'
const DB = 'F:\\xiangmu\\mod\\web\\data\\checklist.db'
const token = fs.readFileSync('F:\\xiangmu\\mod\\web\\data\\bridge-token.txt', 'utf8').trim()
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

// 登录
await req('GET', '/api/console/session')
const mk = await req('POST', '/api/console/pair/new', {})
const pr = await req('POST', '/api/v1/pair', { code: mk.j.code, playerUuid: UUID, playerName: '封顶验收员' }, T)
check('配对登录', pr.s === 200, JSON.stringify(pr.j))

const proj = (await (await fetch(BASE + '/api/v1/projects')).json())
const pid = proj.currentProjectId
const mats = (await req('GET', `/api/console/projects/${pid}/materials`)).j?.materials ?? []
check('读到当前项目材料', mats.length > 0, `项目 ${pid}，${mats.length} 种`)

// —— 场景一：入库量 > 认领量（用户遇到的那个）——
const A = mats.find((m) => m.cap - m.taken > 400)
const CLAIM_A = 393, INGEST_A = 655
await req('POST', '/api/console/claims', { playerUuid: UUID, playerName: '封顶验收员', items: [{ materialId: A.materialId, amount: CLAIM_A }] })
const ingA = await req('POST', '/api/v1/ingest', {
  playerUuid: UUID, dimension: 'minecraft:overworld', containerPos: [-101, 103, 259], containerType: 'minecraft:barrel',
  clientSeq: Date.now() % 1e9, items: [{ materialId: A.materialId, count: INGEST_A }]
}, T)
const accA = ingA.j?.accepted?.[0]
check('入库响应 accepted 按认领量封顶', Number(accA?.accepted) === CLAIM_A, JSON.stringify(ingA.j))

const db = new Database(DB, { readonly: true })
const row = db.prepare('SELECT amount, delivered, confirmed FROM claim WHERE player_uuid=? AND material_id=?').get(UUID, A.materialId)
check('库内 delivered 封顶到认领量', row?.delivered === CLAIM_A, `amount=${row?.amount} delivered=${row?.delivered} confirmed=${row?.confirmed}`)
check('confirmed 跟随 delivered（不再是 0）', row?.confirmed === CLAIM_A, `confirmed=${row?.confirmed}`)
const cc = db.prepare('SELECT max_count FROM container_count WHERE material_id=? ORDER BY updated_at DESC LIMIT 1').get(A.materialId)
check('容器台账保留了真实 655（数据没丢）', cc?.max_count === INGEST_A, `max_count=${cc?.max_count}`)

const t1 = (await (await fetch(`${BASE}/api/v1/tasks?playerUuid=${UUID}`, { headers: T })).json()).tasks ?? []
const taskA = t1.find((t) => t.materialId === A.materialId)
check('tasks: need=delivered=confirmed=393 且 done=true',
  taskA?.need === CLAIM_A && taskA?.delivered === CLAIM_A && taskA?.confirmed === CLAIM_A && taskA?.done === true,
  JSON.stringify(taskA))

const mats2 = (await req('GET', `/api/console/projects/${pid}/materials`)).j?.materials ?? []
const matA = mats2.find((m) => m.materialId === A.materialId)
// 口径说明：网页 percent = 已入库 / 备货量(cap)（项目级进度）；HUD 的 need = 你自己的认领量（个人任务）。
// 两者本来就不该相等 —— 除非认领量正好等于备货量。
// 自洽断言：percent 必须等于「该材料当前已入库 / 备货量」，与别的测试数据无关
check('材料行 percent = 已入库/备货量（项目级口径）',
  Math.abs((matA?.percent ?? -1) - (matA.delivered / matA.cap * 100)) < 1.5,
  `percent=${matA?.percent} delivered=${matA?.delivered} cap=${matA?.cap} 期望≈${(matA.delivered / matA.cap * 100).toFixed(1)}`)
check('confirmedPercent 与 percent 一致（已入库即确认）',
  matA?.confirmedPercent === undefined || Math.abs(matA.confirmedPercent - matA.percent) < 0.01,
  `percent=${matA?.percent} confirmedPercent=${matA?.confirmedPercent}`)

// —— 场景二：部分入库（未完成，不该标绿）——
const B = mats.find((m) => m !== A && m.cap - m.taken > 150)
if (B) {
  const CLAIM_B = 100, INGEST_B = 40
  await req('POST', '/api/console/claims', { playerUuid: UUID, playerName: '封顶验收员', items: [{ materialId: B.materialId, amount: CLAIM_B }] })
  await req('POST', '/api/v1/ingest', {
    playerUuid: UUID, dimension: 'minecraft:overworld', containerPos: [-102, 103, 259], containerType: 'minecraft:barrel',
    clientSeq: (Date.now() + 1) % 1e9, items: [{ materialId: B.materialId, count: INGEST_B }]
  }, T)
  const t2 = (await (await fetch(`${BASE}/api/v1/tasks?playerUuid=${UUID}`, { headers: T })).json()).tasks ?? []
  const taskB = t2.find((t) => t.materialId === B.materialId)
  check('部分入库：delivered=40 done=false（未完成不标绿）',
    taskB?.delivered === INGEST_B && taskB?.done === false, JSON.stringify(taskB))
  const mB = ((await req('GET', `/api/console/projects/${pid}/materials`)).j?.materials ?? []).find((m) => m.materialId === B.materialId)
  check('部分入库材料行 percent = 已入库/备货量', Math.abs((mB?.percent ?? -1) - (mB.delivered / mB.cap * 100)) < 1.5, `percent=${mB?.percent} delivered=${mB?.delivered} cap=${mB?.cap}`)
}
db.close()

// —— 场景三：重复上报同一容器不重复计数 ——
const before = (await (await fetch(`${BASE}/api/v1/tasks?playerUuid=${UUID}`, { headers: T })).json()).tasks ?? []
const again = await req('POST', '/api/v1/ingest', {
  playerUuid: UUID, dimension: 'minecraft:overworld', containerPos: [-101, 103, 259], containerType: 'minecraft:barrel',
  clientSeq: (Date.now() + 2) % 1e9, items: [{ materialId: A.materialId, count: INGEST_A }]
}, T)
check('同容器内容不变再报一次：不再增加（历史最大值口径）', Number(again.j?.accepted?.[0]?.accepted ?? 0) === 0, JSON.stringify(again.j))

console.log(`\n===== 完成口径验收：${pass} 通过 / ${fail} 失败 =====`)
console.log(`（测试用 UUID: ${UUID}，稍后可清理）`)
process.exit(fail === 0 ? 0 : 1)
