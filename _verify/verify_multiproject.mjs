// 专项验收：同一种材料出现在多个项目时，入库必须记到「当前项目」的认领上（否则 HUD 不显示）
// 用法: node verify_multiproject.mjs [baseUrl]
import fs from 'node:fs'
import path from 'node:path'

const BASE = process.argv[2] ?? 'http://127.0.0.1:8787'
const WEB = 'F:\\xiangmu\\mod\\web'
const token = fs.readFileSync(path.join(WEB, 'data', 'bridge-token.txt'), 'utf8').trim()
const FIX_A = 'F:\\ddddddd\\单输出12gt.litematic'
const FIX_B = 'F:\\桌面文件2\\schematics\\仓库.litematic'

let pass = 0, fail = 0
const check = (n, ok, d = '') => { ok ? pass++ : fail++; console.log(`${ok ? 'PASS' : 'FAIL'}  ${n}${d ? '  :: ' + d : ''}`) }

const jar = new Map()
const ck = () => [...jar.entries()].map(([k, v]) => `${k}=${v}`).join('; ')
function absorb (r) {
  for (const sc of r.headers.getSetCookie?.() ?? []) {
    const [p] = sc.split(';'); const i = p.indexOf('=')
    if (i > 0) jar.set(p.slice(0, i).trim(), p.slice(i + 1).trim())
  }
}
async function req (m, u, b, extra = {}) {
  const h = { ...extra }
  if (jar.size) h.cookie = ck()
  let pl = b
  if (b && typeof b === 'object' && !(b instanceof FormData)) { h['content-type'] = 'application/json'; pl = JSON.stringify(b) }
  const r = await fetch(BASE + u, { method: m, headers: h, body: pl })
  absorb(r)
  const t = await r.text(); let j = null
  try { j = JSON.parse(t) } catch { }
  return { s: r.status, j, t }
}
const T = { 'X-Bridge-Token': token }

const UUID = `mp-${Date.now().toString(16)}`
// 登录（配对码）
await req('GET', '/api/console/session')
const { j: { code } } = await req('POST', '/api/console/pair/new', {})
const pr = await req('POST', '/api/v1/pair', { code, playerUuid: UUID, playerName: '多项目验收员' }, T)
check('配对登录成功', pr.s === 200 && pr.j?.ok === true, JSON.stringify(pr.j))

async function importAndActivate (file) {
  const fd = new FormData()
  fd.append('file', new Blob([fs.readFileSync(file)]), path.basename(file))
  const up = await req('POST', '/api/v1/projects', fd)
  const id = up.j?.projectId ?? up.j?.id
  await req('POST', `/api/console/projects/${id}/activate`, {})
  const mats = (await req('GET', `/api/console/projects/${id}/materials`)).j?.materials ?? []
  return { id, mats }
}

const A = await importAndActivate(FIX_A)
const B = await importAndActivate(FIX_B)
check('导入并激活项目 A / B', !!A.id && !!B.id, `A=${A.id} B=${B.id}`)

// 找两个项目都有的材料
const setB = new Set(B.mats.map((m) => m.materialId))
const common = A.mats.filter((m) => setB.has(m.materialId) && m.cap - m.taken > 20)
check('两个项目存在同一种可认领材料', common.length > 0, common.length ? `共 ${common.length} 种，示例 ${common[0].materialId}` : '没有交集，无法验证')
if (!common.length) { console.log(`\n===== 多项目验收：${pass} 通过 / ${fail} 失败 =====`); process.exit(1) }
const MAT = common[0].materialId

// 回到 A 为当前项目，在 A 里认领
await req('POST', `/api/console/projects/${A.id}/activate`, {})
const c1 = await req('POST', '/api/console/claims', { playerUuid: UUID, playerName: '多项目验收员', items: [{ materialId: MAT, amount: 100 }] })
check('在项目 A 认领 100', c1.s === 200 && (c1.j?.claimedTotal ?? 0) > 0, `claimedTotal=${c1.j?.claimedTotal}`)

// 关键：A 是当前项目时入库，账必须记到 A
const ing1 = await req('POST', '/api/v1/ingest', { playerUuid: UUID, dimension: 'minecraft:overworld', containerPos: [1, 70, 1], containerType: 'minecraft:barrel', clientSeq: 1, items: [{ materialId: MAT, count: 100 }] }, T)
const acc1 = ing1.j?.accepted?.[0]
check('入库 100 成功', ing1.s === 200 && acc1?.accepted === 100, JSON.stringify(ing1.j))
check('响应里带上了实际记账的项目 id（新增字段）', Number(acc1?.projectId) === Number(A.id), `projectId=${acc1?.projectId} 期望=${A.id}`)

const t1 = await (await fetch(`${BASE}/api/v1/tasks?playerUuid=${UUID}`, { headers: T })).json()
const rowA = (t1.tasks ?? []).find((x) => x.materialId === MAT)
check('当前项目 A 的 HUD 任务看得到 delivered=100', Number(rowA?.delivered) === 100, `delivered=${rowA?.delivered}`)

// 再切到 B：B 里没有认领 → 不该凭空出现 delivered
await req('POST', `/api/console/projects/${B.id}/activate`, {})
const t2 = await (await fetch(`${BASE}/api/v1/tasks?playerUuid=${UUID}`, { headers: T })).json()
check('切到项目 B 后 B 里没有该任务（未被误记）', (t2.tasks ?? []).find((x) => x.materialId === MAT) === undefined, JSON.stringify(t2.tasks ?? []))

// 在 B 里也认领并入库，两边应各记各的
const c2 = await req('POST', '/api/console/claims', { playerUuid: UUID, playerName: '多项目验收员', items: [{ materialId: MAT, amount: 40 }] })
check('在项目 B 也认领 40', c2.s === 200 && (c2.j?.claimedTotal ?? 0) > 0, `claimedTotal=${c2.j?.claimedTotal}`)
const ing2 = await req('POST', '/api/v1/ingest', { playerUuid: UUID, dimension: 'minecraft:overworld', containerPos: [2, 70, 2], containerType: 'minecraft:barrel', clientSeq: 2, items: [{ materialId: MAT, count: 40 }] }, T)
const acc2 = ing2.j?.accepted?.[0]
check('B 里入库 40 记到 B', Number(acc2?.projectId) === Number(B.id) && Number(acc2?.accepted) === 40, JSON.stringify(acc2))
const t3 = await (await fetch(`${BASE}/api/v1/tasks?playerUuid=${UUID}`, { headers: T })).json()
const rowB = (t3.tasks ?? []).find((x) => x.materialId === MAT)
check('B 的 HUD 任务 delivered=40', Number(rowB?.delivered) === 40, `delivered=${rowB?.delivered}`)

// 回到 A 复核：A 仍是 100，没有被 B 的入库覆盖
await req('POST', `/api/console/projects/${A.id}/activate`, {})
const t4 = await (await fetch(`${BASE}/api/v1/tasks?playerUuid=${UUID}`, { headers: T })).json()
const rowA2 = (t4.tasks ?? []).find((x) => x.materialId === MAT)
check('回到 A：delivered 仍为 100（两项目各记各的）', Number(rowA2?.delivered) === 100, `delivered=${rowA2?.delivered}`)

console.log(`\n===== 多项目验收：${pass} 通过 / ${fail} 失败 =====`)
process.exit(fail === 0 ? 0 : 1)
