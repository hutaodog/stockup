/**
 * 端到端：真起子进程服务（独立进程 + 独立 data 目录）+ 真 HTTP + 真 SQLite。
 * 覆盖判据 3（导入 materialCount）/ 4（20 并发认领不超领）/ 5（入库增量、幂等、401）/ 6（health）。
 */
import { afterAll, beforeAll, describe, expect, it } from 'vitest'
import Database from 'better-sqlite3'
import { join } from 'node:path'
import { jsonFetch, loginViaPairCode, startTestServer, uploadProject, type TestServer } from './helpers/server.js'

const SINGLE_12GT = 'F:\\ddddddd\\单输出12gt.litematic'
const WAREHOUSE = 'F:\\桌面文件2\\schematics\\仓库.litematic'

/**
 * 单输出12gt 里投影有 54 种**方块**，按投影 mod 的口径（Block.asItem()）归并后是 53 种**材料**
 * —— 其中有若干方块属于同一个物品（告示牌与其墙上变体、液体与桶之类）。
 */
const SINGLE_12GT_KINDS = 53
const SINGLE_12GT_BLOCK_KINDS = 54

let srv: TestServer
let projectId = 0
const used = new Set<string>()

const UUID = (n: number): string => `00000000-0000-4000-8000-${String(n).padStart(12, '0')}`

function db (): Database.Database {
  return new Database(join(srv.dataDir, 'checklist.db'), { readonly: true })
}

async function fetchMaterials (id = projectId): Promise<any[]> {
  const r = await jsonFetch(`${srv.base}/api/console/projects/${id}/materials`)
  expect(r.status).toBe(200)
  return r.body.materials
}

/** 取一个"整块没被动过"的材料，保证用例之间互不污染。 */
async function pickFreshMaterial (minCap: number): Promise<any> {
  const list = await fetchMaterials()
  const m = list.filter((x) => x.taken === 0 && x.cap >= minCap && !used.has(x.materialId)).sort((a, b) => b.cap - a.cap)[0]
  expect(m, `找不到 cap>=${minCap} 且未被占用的材料`).toBeTruthy()
  used.add(m.materialId)
  return m
}

beforeAll(async () => {
  srv = await startTestServer()
  // 控制台端点现在要求登录：先用「游戏内配对码」把会话登录成第一个用户（自动成为管理员）
  const login = await loginViaPairCode(srv.base, srv.token, UUID(1), 'zxdnb')
  expect(login.status).toBe(200)
  expect(login.body).toEqual({ ok: true, bound: true, playerName: 'zxdnb' })
}, 60_000)

afterAll(async () => {
  await srv?.stop()
})

describe('判据 6：健康检查', () => {
  it('GET /api/health 返回 200 且 {ok:true, version}', async () => {
    const r = await jsonFetch(srv.url)
    expect(r.status).toBe(200)
    expect(r.body.ok).toBe(true)
    expect(typeof r.body.version).toBe('string')
  })
})

describe('判据 3：导入投影（multipart 字段名 file）', () => {
  it('POST /api/v1/projects 上传 单输出12gt.litematic → 3212 块 / 53 种材料（54 种方块归并后）', async () => {
    const r = await uploadProject(srv.base, SINGLE_12GT)
    expect(r.status).toBe(200)
    expect(r.body.ok).toBe(true)
    expect(r.body.materialCount).toBe(3212)
    expect(r.body.materialKinds).toBe(SINGLE_12GT_KINDS)
    expect(r.body.selfCheck.ok).toBe(true)
    projectId = r.body.projectId
  })

  it('GET /api/v1/projects 里该项目 materialCount=3212', async () => {
    const r = await jsonFetch(`${srv.base}/api/v1/projects`)
    expect(r.status).toBe(200)
    const p = r.body.projects.find((x: any) => x.id === projectId)
    expect(p).toBeTruthy()
    expect(p.materialCount).toBe(3212)
    expect(p.materialKinds).toBe(SINGLE_12GT_KINDS)
  })

  it('材料真落库：material 表 53 行、需求合计 = 3212（不折算）', () => {
    const d = db()
    try {
      const row = d.prepare('SELECT COUNT(*) AS c, COALESCE(SUM(demand),0) AS s FROM material WHERE project_id = ?').get(projectId) as any
      expect(row.c).toBe(SINGLE_12GT_KINDS)
      expect(row.s).toBe(3212)
    } finally {
      d.close()
    }
  })

  it('备货量 = ceil(需求 × 1.25) 真落库', () => {
    const d = db()
    try {
      const rows = d.prepare('SELECT demand, prepared FROM material WHERE project_id = ?').all(projectId) as any[]
      expect(rows.length).toBe(SINGLE_12GT_KINDS)
      for (const r of rows) expect(r.prepared).toBe(Math.ceil(r.demand * 1.25))
    } finally {
      d.close()
    }
  })

  it('上传缺失文件字段 → 400', async () => {
    const res = await fetch(`${srv.base}/api/v1/projects`, { method: 'POST', body: new FormData() })
    expect(res.status).toBe(400)
  })
})

describe('冻结契约：鉴权（token 错 → 401）', () => {
  it('POST /api/v1/ingest 错 token → 401', async () => {
    const r = await jsonFetch(`${srv.base}/api/v1/ingest`, {
      method: 'POST',
      token: 'wrong-token',
      body: JSON.stringify({ playerUuid: UUID(1), dimension: 'minecraft:overworld', containerPos: [1, 2, 3], containerType: 'minecraft:barrel', clientSeq: 1, items: [] })
    })
    expect(r.status).toBe(401)
  })

  it('GET /api/v1/tasks 错 token → 401，无 token → 401，对 token → 200', async () => {
    const bad = await jsonFetch(`${srv.base}/api/v1/tasks?playerUuid=${UUID(1)}`, { token: 'nope' })
    expect(bad.status).toBe(401)
    const none = await jsonFetch(`${srv.base}/api/v1/tasks?playerUuid=${UUID(1)}`)
    expect(none.status).toBe(401)
    const good = await jsonFetch(`${srv.base}/api/v1/tasks?playerUuid=${UUID(1)}`, { token: srv.token })
    expect(good.status).toBe(200)
    expect(good.body.tasks).toEqual([])
  })

  it('POST /api/v1/prepare 错 token → 401', async () => {
    const r = await jsonFetch(`${srv.base}/api/v1/prepare`, {
      method: 'POST',
      token: 'bad',
      body: JSON.stringify({ playerUuid: UUID(1), materialId: 'minecraft:stone', prepared: 1 })
    })
    expect(r.status).toBe(401)
  })

  it('POST /api/v1/handshake 错 token → 401，对 token → 绑定成员', async () => {
    const bad = await jsonFetch(`${srv.base}/api/v1/handshake`, {
      method: 'POST',
      token: 'bad',
      body: JSON.stringify({ playerUuid: UUID(1), playerName: 'zxdnb' })
    })
    expect(bad.status).toBe(401)
    const ok = await jsonFetch(`${srv.base}/api/v1/handshake`, {
      method: 'POST',
      token: srv.token,
      body: JSON.stringify({ playerUuid: UUID(1), playerName: 'zxdnb', mcVersion: '26.1.2', modVersion: '1.0.0' })
    })
    expect(ok.status).toBe(200)
    expect(ok.body).toEqual({ ok: true, bound: true, playerName: 'zxdnb' })
  })
})

describe('认领（可认领量 / 防超领）', () => {
  it('材料清单：cap === ceil(demand × 倍率)，可认领 = cap - taken', async () => {
    const materials = await fetchMaterials()
    expect(materials.length).toBe(SINGLE_12GT_KINDS)
    for (const m of materials) {
      expect(m.cap).toBe(Math.ceil(m.demand * 1.25))
      expect(m.remaining).toBe(m.cap - m.taken)
    }
  })

  it('单个认领：accepted === 请求量，落库 taken 同步', async () => {
    const target = await pickFreshMaterial(200)
    const r = await jsonFetch(`${srv.base}/api/v1/claims`, {
      method: 'POST',
      body: JSON.stringify({ projectId, playerUuid: UUID(2), playerName: 'zxdnb', items: [{ materialId: target.materialId, amount: 200 }] })
    })
    expect(r.status).toBe(200)
    expect(r.body.ok).toBe(true)
    expect(r.body.claimedTotal).toBe(200)
    expect(r.body.items[0].accepted).toBe(200)
    const d = db()
    try {
      const row = d.prepare('SELECT taken FROM material WHERE project_id=? AND material_id=?').get(projectId, target.materialId) as any
      expect(row.taken).toBe(200)
    } finally {
      d.close()
    }
  })

  it('认领量超过剩余上限时被截取（永不超领）；满池后再领必被拒', async () => {
    // 复用上一个用例占过的那个材料（此时 taken=200）
    const target = (await fetchMaterials()).find((m) => used.has(m.materialId) && m.taken === 200)!
    expect(target).toBeTruthy()
    const remaining = target.cap - target.taken
    const r = await jsonFetch(`${srv.base}/api/v1/claims`, {
      method: 'POST',
      body: JSON.stringify({ projectId, playerUuid: UUID(3), items: [{ materialId: target.materialId, amount: remaining + 9999 }] })
    })
    expect(r.status).toBe(200)
    expect(r.body.items[0].accepted).toBe(remaining)
    expect(r.body.items[0].reason).toBe('clamped_to_remaining')

    const again = await jsonFetch(`${srv.base}/api/v1/claims`, {
      method: 'POST',
      body: JSON.stringify({ projectId, playerUuid: UUID(4), items: [{ materialId: target.materialId, amount: 1 }] })
    })
    expect(again.body.items[0].ok).toBe(false)
    expect(again.body.items[0].reason).toBe('exceeds_cap')
  })

  it('不存在的材料 → unknown_material', async () => {
    const r = await jsonFetch(`${srv.base}/api/v1/claims`, {
      method: 'POST',
      body: JSON.stringify({ projectId, playerUuid: UUID(5), items: [{ materialId: 'minecraft:not_here', amount: 1 }] })
    })
    expect(r.status).toBe(200)
    expect(r.body.items[0].ok).toBe(false)
    expect(r.body.items[0].reason).toBe('unknown_material')
  })
})

describe('判据 4：20 个并发 HTTP 认领不能超领', () => {
  it('合计请求量超上限时，成功量之和 === 可认领量，且 0 条超额', async () => {
    const target = await pickFreshMaterial(20)
    const cap = target.cap
    const per = Math.ceil(cap / 10) // 10 个就够抽干，发 20 个必然超上限

    const requests = Array.from({ length: 20 }, (_, i) =>
      jsonFetch(`${srv.base}/api/v1/claims`, {
        method: 'POST',
        body: JSON.stringify({
          projectId,
          playerUuid: UUID(100 + i),
          playerName: `hauler${i}`,
          items: [{ materialId: target.materialId, amount: per }]
        })
      })
    )
    const responses = await Promise.all(requests)
    for (const r of responses) expect(r.status).toBe(200)

    const successSum = responses.reduce((acc, r) => acc + (r.body.items[0].ok ? r.body.items[0].accepted : 0), 0)
    const successCount = responses.filter((r) => r.body.items[0].ok).length
    expect(successSum).toBe(cap)
    expect(successSum).toBe(target.remaining)
    expect(successCount).toBeGreaterThan(0)
    expect(successCount).toBeLessThanOrEqual(20)

    for (const r of responses) {
      const item = r.body.items[0]
      if (item.ok) expect(item.accepted).toBeLessThanOrEqual(per)
      expect(item.accepted).toBeGreaterThanOrEqual(0)
    }

    const d = db()
    try {
      const m = d.prepare('SELECT cap, taken FROM material WHERE project_id=? AND material_id=?').get(projectId, target.materialId) as any
      expect(m.taken).toBe(cap)
      expect(m.taken).toBeLessThanOrEqual(m.cap)
      const sum = d.prepare('SELECT COALESCE(SUM(amount),0) AS s FROM claim WHERE project_id=? AND material_id=?').get(projectId, target.materialId) as any
      expect(sum.s).toBe(cap)
      const over = d.prepare('SELECT COUNT(*) AS c FROM material WHERE taken > cap').get() as any
      expect(over.c).toBe(0)
      const overClaims = d.prepare('SELECT COUNT(*) AS c FROM claim c JOIN material m ON m.project_id=c.project_id AND m.material_id=c.material_id WHERE c.amount > m.cap').get() as any
      expect(overClaims.c).toBe(0)
    } finally {
      d.close()
    }
  })
})

describe('判据 5：入库增量 + clientSeq 幂等', () => {
  const uuid = UUID(900)
  const pos = [10, 64, 10]
  let materialId = ''

  it('准备：认领若干（材料动态选取，cap≥200）', async () => {
    const target = await pickFreshMaterial(200)
    materialId = target.materialId
    const r = await jsonFetch(`${srv.base}/api/v1/claims`, {
      method: 'POST',
      body: JSON.stringify({ projectId, playerUuid: uuid, playerName: 'ingester', items: [{ materialId, amount: 200 }] })
    })
    expect(r.status).toBe(200)
    expect(r.body.items[0].accepted).toBe(200)
  })

  it('报 64 → accepted=64 / totalDelivered=64', async () => {
    const r = await jsonFetch(`${srv.base}/api/v1/ingest`, {
      method: 'POST',
      token: srv.token,
      body: JSON.stringify({ playerUuid: uuid, dimension: 'minecraft:overworld', containerPos: pos, containerType: 'minecraft:barrel', clientSeq: 1, items: [{ materialId, count: 64 }] })
    })
    expect(r.status).toBe(200)
    expect(r.body.ok).toBe(true)
    expect(r.body.accepted).toEqual([{ materialId, projectId, accepted: 64, totalDelivered: 64 }])
    expect(r.body.rejected).toEqual([])
  })

  it('再报 128（含原 64）→ totalDelivered 只能 = 128', async () => {
    const r = await jsonFetch(`${srv.base}/api/v1/ingest`, {
      method: 'POST',
      token: srv.token,
      body: JSON.stringify({ playerUuid: uuid, dimension: 'minecraft:overworld', containerPos: pos, containerType: 'minecraft:barrel', clientSeq: 2, items: [{ materialId, count: 128 }] })
    })
    expect(r.body.accepted).toEqual([{ materialId, projectId, accepted: 64, totalDelivered: 128 }])
    const tasks = await jsonFetch(`${srv.base}/api/v1/tasks?playerUuid=${uuid}`, { token: srv.token })
    const t = tasks.body.tasks.find((x: any) => x.materialId === materialId)
    expect(t.delivered).toBe(128)
  })

  it('同 clientSeq 重投结果不变（不重复计数）', async () => {
    const payload = JSON.stringify({ playerUuid: uuid, dimension: 'minecraft:overworld', containerPos: pos, containerType: 'minecraft:barrel', clientSeq: 2, items: [{ materialId, count: 128 }] })
    const r1 = await jsonFetch(`${srv.base}/api/v1/ingest`, { method: 'POST', token: srv.token, body: payload })
    const r2 = await jsonFetch(`${srv.base}/api/v1/ingest`, { method: 'POST', token: srv.token, body: payload })
    expect(r1.body).toEqual(r2.body)
    expect(r2.body.accepted[0].totalDelivered).toBe(128)
    const d = db()
    try {
      const row = d.prepare('SELECT delivered FROM claim WHERE player_uuid=? AND material_id=?').get(uuid, materialId) as any
      expect(row.delivered).toBe(128)
    } finally {
      d.close()
    }
  })

  it('容器内容变少不倒退：报 100 → accepted=0，delivered 仍 128', async () => {
    const r = await jsonFetch(`${srv.base}/api/v1/ingest`, {
      method: 'POST',
      token: srv.token,
      body: JSON.stringify({ playerUuid: uuid, dimension: 'minecraft:overworld', containerPos: pos, containerType: 'minecraft:barrel', clientSeq: 3, items: [{ materialId, count: 100 }] })
    })
    expect(r.body.accepted).toEqual([{ materialId, projectId, accepted: 0, totalDelivered: 128 }])
  })

  it('换容器坐标按新容器重新计数：新 pos 报 50 → delivered = 178', async () => {
    const r = await jsonFetch(`${srv.base}/api/v1/ingest`, {
      method: 'POST',
      token: srv.token,
      body: JSON.stringify({ playerUuid: uuid, dimension: 'minecraft:overworld', containerPos: [20, 64, 20], containerType: 'minecraft:barrel', clientSeq: 4, items: [{ materialId, count: 50 }] })
    })
    expect(r.body.accepted).toEqual([{ materialId, projectId, accepted: 50, totalDelivered: 178 }])
  })

  it('未认领的材料 → rejected: not_claimed', async () => {
    const r = await jsonFetch(`${srv.base}/api/v1/ingest`, {
      method: 'POST',
      token: srv.token,
      body: JSON.stringify({ playerUuid: UUID(901), dimension: 'minecraft:overworld', containerPos: [0, 0, 0], containerType: 'minecraft:barrel', clientSeq: 9, items: [{ materialId, count: 10 }] })
    })
    expect(r.status).toBe(200)
    expect(r.body.accepted).toEqual([])
    expect(r.body.rejected).toEqual([{ materialId, reason: 'not_claimed' }])
  })
})

describe('POST /api/v1/prepare 与 /api/v1/tasks', () => {
  const uuid = UUID(902)
  let materialId = ''

  it('prepare 未认领 → 404 not_claimed', async () => {
    const target = await pickFreshMaterial(60)
    materialId = target.materialId
    const r = await jsonFetch(`${srv.base}/api/v1/prepare`, {
      method: 'POST',
      token: srv.token,
      body: JSON.stringify({ playerUuid: uuid, materialId, prepared: 5 })
    })
    expect(r.status).toBe(404)
    expect(r.body.ok).toBe(false)
    expect(r.body.error).toBe('not_claimed')
  })

  it('认领后 prepare 生效，tasks 返回冻结字段集', async () => {
    await jsonFetch(`${srv.base}/api/v1/claims`, {
      method: 'POST',
      body: JSON.stringify({ projectId, playerUuid: uuid, playerName: 'preparer', items: [{ materialId, amount: 50 }] })
    })
    const p = await jsonFetch(`${srv.base}/api/v1/prepare`, {
      method: 'POST',
      token: srv.token,
      body: JSON.stringify({ playerUuid: uuid, materialId, prepared: 20 })
    })
    expect(p.status).toBe(200)
    expect(p.body).toEqual({ ok: true, prepared: 20 })

    const t = await jsonFetch(`${srv.base}/api/v1/tasks?playerUuid=${uuid}`, { token: srv.token })
    expect(t.status).toBe(200)
    expect(typeof t.body.generatedAt).toBe('string')
    const task = t.body.tasks[0]
    expect(Object.keys(task).sort()).toEqual(['box', 'confirmed', 'delivered', 'done', 'item', 'materialId', 'nameZh', 'need', 'prepared', 'stack'].sort())
    expect(task.materialId).toBe(materialId)
    expect(task.need).toBe(50)
    expect(task.prepared).toBe(20)
    expect(task.delivered).toBe(0)
    expect(task.confirmed).toBe(0) // min(prepared, delivered, need)
    expect(task.done).toBe(false)
  })

  it('双端一致才 done：prepared=50 且 delivered=50 → confirmed=50、done=true', async () => {
    await jsonFetch(`${srv.base}/api/v1/prepare`, {
      method: 'POST',
      token: srv.token,
      body: JSON.stringify({ playerUuid: uuid, materialId, prepared: 50 })
    })
    await jsonFetch(`${srv.base}/api/v1/ingest`, {
      method: 'POST',
      token: srv.token,
      body: JSON.stringify({ playerUuid: uuid, dimension: 'minecraft:overworld', containerPos: [1, 1, 1], containerType: 'minecraft:barrel', clientSeq: 11, items: [{ materialId, count: 30 }] })
    })
    const t1 = await jsonFetch(`${srv.base}/api/v1/tasks?playerUuid=${uuid}`, { token: srv.token })
    expect(t1.body.tasks[0].confirmed).toBe(30)
    expect(t1.body.tasks[0].done).toBe(false)

    await jsonFetch(`${srv.base}/api/v1/ingest`, {
      method: 'POST',
      token: srv.token,
      body: JSON.stringify({ playerUuid: uuid, dimension: 'minecraft:overworld', containerPos: [1, 1, 1], containerType: 'minecraft:barrel', clientSeq: 12, items: [{ materialId, count: 50 }] })
    })
    const t2 = await jsonFetch(`${srv.base}/api/v1/tasks?playerUuid=${uuid}`, { token: srv.token })
    expect(t2.body.tasks[0].confirmed).toBe(50)
    expect(t2.body.tasks[0].done).toBe(true)
  })
})

describe('控制台端点：进度 / 成员 / 设置', () => {
  it('进度：4 张卡 + 分类 + 明细，数字与库一致', async () => {
    const r = await jsonFetch(`${srv.base}/api/console/projects/${projectId}/progress`)
    expect(r.status).toBe(200)
    expect(r.body.cards.kinds.total).toBe(SINGLE_12GT_KINDS)
    expect(r.body.cards.kinds.multiplier).toBe(1.25)
    expect(r.body.totals.demand).toBe(3212)
    const sumPrepared = r.body.materials.reduce((a: number, m: any) => a + m.prepared, 0)
    expect(r.body.totals.prepared).toBe(sumPrepared)
    const sumTaken = r.body.materials.reduce((a: number, m: any) => a + m.taken, 0)
    expect(r.body.totals.taken).toBe(sumTaken)
    expect(Array.isArray(r.body.categories)).toBe(true)
    expect(r.body.categories.length).toBeGreaterThan(0)
    expect(r.body.materials.length).toBe(SINGLE_12GT_KINDS)
    const d = db()
    try {
      const row = d.prepare('SELECT COALESCE(SUM(prepared),0) AS p, COALESCE(SUM(taken),0) AS t FROM material WHERE project_id=?').get(projectId) as any
      expect(row.p).toBe(r.body.totals.prepared)
      expect(row.t).toBe(r.body.totals.taken)
    } finally {
      d.close()
    }
  })

  it('成员：handshake 过的玩家在列表里，可改角色，非法角色 400', async () => {
    const list = await jsonFetch(`${srv.base}/api/console/members`)
    expect(list.status).toBe(200)
    expect(list.body.members.map((m: any) => m.name)).toContain('zxdnb')
    const patch = await jsonFetch(`${srv.base}/api/console/members/${UUID(1)}`, {
      method: 'PATCH',
      body: JSON.stringify({ role: 'admin' })
    })
    expect(patch.status).toBe(200)
    expect(patch.body.members.find((m: any) => m.uuid === UUID(1)).role).toBe('admin')
    const bad = await jsonFetch(`${srv.base}/api/console/members/${UUID(1)}`, { method: 'PATCH', body: JSON.stringify({ role: 'hacker' }) })
    expect(bad.status).toBe(400)
  })

  it('设置：改倍率后 prepared 全量重算并落库，改回后一致', async () => {
    const r = await jsonFetch(`${srv.base}/api/console/projects/${projectId}/settings`, {
      method: 'PUT',
      body: JSON.stringify({ multiplier: 2 })
    })
    expect(r.status).toBe(200)
    expect(r.body.project.multiplier).toBe(2)
    const d = db()
    try {
      const rows = d.prepare('SELECT demand, prepared, cap FROM material WHERE project_id = ?').all(projectId) as any[]
      for (const row of rows) {
        expect(row.prepared).toBe(Math.ceil(row.demand * 2))
        expect(row.cap).toBe(Math.ceil(row.demand * 2)) // 默认不允许超领
      }
    } finally {
      d.close()
    }
    const back = await jsonFetch(`${srv.base}/api/console/projects/${projectId}/settings`, {
      method: 'PUT',
      body: JSON.stringify({ multiplier: 1.25 })
    })
    expect(back.body.project.multiplier).toBe(1.25)
  })

  it('设置：允许超领后 cap 放宽到 2 倍', async () => {
    const r = await jsonFetch(`${srv.base}/api/console/projects/${projectId}/settings`, {
      method: 'PUT',
      body: JSON.stringify({ allowOverClaim: true })
    })
    expect(r.status).toBe(200)
    expect(r.body.project.allowOverClaim).toBe(true)
    const d = db()
    try {
      const row = d.prepare('SELECT prepared, cap FROM material WHERE project_id = ? ORDER BY id LIMIT 1').get(projectId) as any
      expect(row.cap).toBe(row.prepared * 2)
    } finally {
      d.close()
    }
    await jsonFetch(`${srv.base}/api/console/projects/${projectId}/settings`, { method: 'PUT', body: JSON.stringify({ allowOverClaim: false }) })
  })

  it('非法倍率 → 400', async () => {
    const r = await jsonFetch(`${srv.base}/api/console/projects/${projectId}/settings`, {
      method: 'PUT',
      body: JSON.stringify({ multiplier: -1 })
    })
    expect(r.status).toBe(400)
  })

  it('项目切换：上传第二个项目后成为当前项目，可切回', async () => {
    const up = await uploadProject(srv.base, WAREHOUSE)
    expect(up.status).toBe(200)
    expect(up.body.materialCount).toBe(5770)
    const state = await jsonFetch(`${srv.base}/api/console/state`)
    expect(state.body.project.id).toBe(up.body.projectId)
    const act = await jsonFetch(`${srv.base}/api/console/projects/${projectId}/activate`, { method: 'POST', body: JSON.stringify({}) })
    expect(act.status).toBe(200)
    const state2 = await jsonFetch(`${srv.base}/api/console/state`)
    expect(state2.body.project.id).toBe(projectId)
    expect(state2.body.projects.length).toBe(2)
  })

  it('未知端点 → 404 JSON', async () => {
    const r = await jsonFetch(`${srv.base}/api/nope`)
    expect(r.status).toBe(404)
    expect(r.body.error).toBe('not_found')
  })
})

describe('前端接线（dist 产物 + 页面用到的控制台端点）', () => {
  it('GET / 返回 200 且是 SPA 外壳（挂载点 #root）', async () => {
    const res = await fetch(`${srv.base}/`)
    expect(res.status).toBe(200)
    expect(res.headers.get('content-type')).toContain('text/html')
    const html = await res.text()
    expect(html).toContain('id="root"')
    expect(html).toMatch(/<script[^>]+src="\/assets\/[^"]+\.js"/)
  })

  it('前端 JS/CSS 产物能真的取到（200 + 正确 content-type）', async () => {
    const html = await (await fetch(`${srv.base}/`)).text()
    const js = /src="(\/assets\/[^"]+\.js)"/.exec(html)![1]
    const css = /href="(\/assets\/[^"]+\.css)"/.exec(html)![1]
    const jsRes = await fetch(`${srv.base}${js}`)
    expect(jsRes.status).toBe(200)
    expect(jsRes.headers.get('content-type')).toContain('javascript')
    expect((await jsRes.text()).length).toBeGreaterThan(1000)
    const cssRes = await fetch(`${srv.base}${css}`)
    expect(cssRes.status).toBe(200)
    expect(cssRes.headers.get('content-type')).toContain('css')
  })

  it('/api/console/state 返回页面所需的全部块（project/cards/totals/categories/materials/members/automation）', async () => {
    const r = await jsonFetch(`${srv.base}/api/console/state`)
    expect(r.status).toBe(200)
    for (const key of ['project', 'cards', 'totals', 'categories', 'materials', 'members', 'automation', 'projects', 'user']) {
      expect(r.body[key], `缺字段 ${key}`).toBeDefined()
    }
    expect(r.body.project.fileName).toBe('单输出12gt.litematic')
    expect(r.body.cards.overall.percent).toBeGreaterThanOrEqual(0)
    expect(r.body.automation.note).toContain('客户端连接')
    expect(r.body.user.name).toBe('zxdnb')
  })

  it('/api/console/claims?playerUuid= 只回该玩家的任务（认领抽屉「我的任务」数据源）', async () => {
    const r = await jsonFetch(`${srv.base}/api/console/claims?projectId=${projectId}&playerUuid=${UUID(902)}`)
    expect(r.status).toBe(200)
    expect(r.body.claims.length).toBeGreaterThan(0)
    for (const c of r.body.claims) {
      expect(c.player_uuid).toBe(UUID(902))
      expect(typeof c.name_zh).toBe('string')
      expect(typeof c.amount).toBe('number')
    }
  })

  it('/api/console/prepare 可手工上报已备（网页端不需要 token）', async () => {
    const mine = await jsonFetch(`${srv.base}/api/console/claims?projectId=${projectId}&playerUuid=${UUID(902)}`)
    const materialId = mine.body.claims[0].material_id
    const r = await jsonFetch(`${srv.base}/api/console/prepare`, {
      method: 'POST',
      body: JSON.stringify({ playerUuid: UUID(902), materialId, prepared: 42 })
    })
    expect(r.status).toBe(200)
    expect(r.body).toEqual({ ok: true, prepared: 42 })
  })
})

/**
 * 回归：同一种材料在多个项目里都有认领行时，入库必须记到**当前项目**上，
 * 否则游戏内 HUD（读当前项目）永远显示 0 —— "我入库了但 HUD 不动"。
 */
describe('多项目：同材料多项目时入库记到当前项目', () => {
  const u = UUID(950)
  let materialId = ''
  let projectB = 0

  it('取一个还有可认领量的材料 + 再导入一份同样的投影作为第二个项目', async () => {
    const fresh = await pickFreshMaterial(100) // 前面的用例已经用掉不少材料，这里必须挑没动过的
    materialId = fresh.materialId
    const up = await uploadProject(srv.base, SINGLE_12GT)
    expect(up.status).toBe(200)
    projectB = up.body.projectId
    expect(projectB).not.toBe(projectId)
    const state = await jsonFetch(`${srv.base}/api/console/state`)
    expect(state.body.project.id).toBe(projectB)
  })

  it('两个项目都认领同一材料后，入库只记在当前项目、老项目不动', async () => {
    // 线上场景：几十个投影，玻璃/石头每个项目都有 → 同一玩家在两个项目里各有一行
    const a = await jsonFetch(`${srv.base}/api/v1/claims`, {
      method: 'POST',
      body: JSON.stringify({ projectId, playerUuid: u, playerName: 'multi', items: [{ materialId, amount: 100 }] })
    })
    expect(a.body.items[0].accepted).toBe(100)
    const b = await jsonFetch(`${srv.base}/api/v1/claims`, {
      method: 'POST',
      body: JSON.stringify({ projectId: projectB, playerUuid: u, playerName: 'multi', items: [{ materialId, amount: 100 }] })
    })
    expect(b.body.items[0].accepted).toBe(100)

    const ing = await jsonFetch(`${srv.base}/api/v1/ingest`, {
      method: 'POST',
      token: srv.token,
      body: JSON.stringify({
        playerUuid: u,
        dimension: 'minecraft:overworld',
        containerPos: [7, 7, 7],
        containerType: 'minecraft:barrel',
        clientSeq: 1,
        items: [{ materialId, count: 64 }]
      })
    })
    expect(ing.status).toBe(200)
    // 响应里标明实际记到了哪个项目（新增字段，不算改契约）
    expect(ing.body.accepted).toEqual([{ materialId, projectId: projectB, accepted: 64, totalDelivered: 64 }])

    const d = db()
    try {
      const rowA = d.prepare('SELECT delivered FROM claim WHERE project_id=? AND material_id=? AND player_uuid=?').get(projectId, materialId, u) as any
      const rowB = d.prepare('SELECT delivered FROM claim WHERE project_id=? AND material_id=? AND player_uuid=?').get(projectB, materialId, u) as any
      expect(rowA.delivered).toBe(0) // 老项目绝不能被写
      expect(rowB.delivered).toBe(64)
    } finally {
      d.close()
    }
  })

  it('GET /api/v1/tasks（HUD 数据源）看到当前项目的 delivered 增长，且同材料不重复', async () => {
    const r = await jsonFetch(`${srv.base}/api/v1/tasks?playerUuid=${u}`, { token: srv.token })
    expect(r.status).toBe(200)
    const hits = r.body.tasks.filter((t: any) => t.materialId === materialId)
    expect(hits).toHaveLength(1) // 同一种材料只回一条（当前项目那条）
    expect(hits[0].delivered).toBe(64)
    expect(hits[0].need).toBe(100)
    expect(hits[0].done).toBe(false)
  })

  it('当前项目没认领过时，回退到最近更新的那条认领行，并在响应里标明项目', async () => {
    const u2 = UUID(951)
    // 只在老项目 A 里认领
    const act = await jsonFetch(`${srv.base}/api/console/projects/${projectId}/activate`, { method: 'POST', body: '{}' })
    expect(act.status).toBe(200)
    await jsonFetch(`${srv.base}/api/v1/claims`, {
      method: 'POST',
      body: JSON.stringify({ projectId, playerUuid: u2, playerName: 'legacy', items: [{ materialId, amount: 10 }] })
    })
    // 切回 B（u2 在 B 里没有认领行）
    await jsonFetch(`${srv.base}/api/console/projects/${projectB}/activate`, { method: 'POST', body: '{}' })

    const ing = await jsonFetch(`${srv.base}/api/v1/ingest`, {
      method: 'POST',
      token: srv.token,
      body: JSON.stringify({
        playerUuid: u2,
        dimension: 'minecraft:overworld',
        containerPos: [8, 8, 8],
        containerType: 'minecraft:barrel',
        clientSeq: 1,
        items: [{ materialId, count: 5 }]
      })
    })
    expect(ing.body.accepted).toEqual([{ materialId, projectId, accepted: 5, totalDelivered: 5 }])

    const d = db()
    try {
      const rowA = d.prepare('SELECT delivered FROM claim WHERE project_id=? AND material_id=? AND player_uuid=?').get(projectId, materialId, u2) as any
      expect(rowA.delivered).toBe(5)
    } finally {
      d.close()
    }
  })

  it('两个项目都没认领过 → 仍然 rejected: not_claimed', async () => {
    const ing = await jsonFetch(`${srv.base}/api/v1/ingest`, {
      method: 'POST',
      token: srv.token,
      body: JSON.stringify({
        playerUuid: UUID(952),
        dimension: 'minecraft:overworld',
        containerPos: [9, 9, 9],
        containerType: 'minecraft:barrel',
        clientSeq: 1,
        items: [{ materialId, count: 5 }]
      })
    })
    expect(ing.body.accepted).toEqual([])
    expect(ing.body.rejected).toEqual([{ materialId, reason: 'not_claimed' }])
  })

  it('切项目后旧项目的任务不再出现在 HUD 数据里（只回当前项目）', async () => {
    const u2 = UUID(951) // 只在项目 A 里有认领行；当前项目是 B
    const inB = await jsonFetch(`${srv.base}/api/v1/tasks?playerUuid=${u2}`, { token: srv.token })
    expect(inB.status).toBe(200)
    expect(inB.body.tasks).toEqual([])

    // 切回 A → 那条任务又出现（HUD 是"当前这栋楼要备的货"）
    await jsonFetch(`${srv.base}/api/console/projects/${projectId}/activate`, { method: 'POST', body: '{}' })
    const inA = await jsonFetch(`${srv.base}/api/v1/tasks?playerUuid=${u2}`, { token: srv.token })
    expect(inA.body.tasks.map((t: any) => t.materialId)).toContain(materialId)
    expect(inA.body.tasks.find((t: any) => t.materialId === materialId).delivered).toBe(5)

    // 收尾：切回 B（本 describe 之后没有用例依赖当前项目，但保持一致）
    await jsonFetch(`${srv.base}/api/console/projects/${projectB}/activate`, { method: 'POST', body: '{}' })
  })
})

/**
 * P20：完成口径统一为「已入库」。
 * 现场 bug：玩家没报"已备" → confirmed 恒 0 → 网页进度 0%，但游戏内 HUD 因为看 delivered 已经打勾。
 * 现在两端都以 delivered 为准，claim.delivered 按认领量封顶。
 *
 * 注：现场那个材料是 demand=251 / 备货量=314；本用例用 单输出12gt 里的
 * obsidian（demand=314 → 备货量 ceil(314×1.25)=393），断言一律按实际 cap 计算。
 */
describe('P20：完成口径 = 已入库（与游戏内 HUD 一致）', () => {
  const MAT = 'minecraft:obsidian'
  const MAT_CAP = 393 // ceil(314 × 1.25)

  /** 每个用例都上传一份新投影，拿到干净的目标材料。 */
  async function freshProject (uuid: string, amount = MAT_CAP): Promise<{ projectId: number; cap: number }> {
    const up = await uploadProject(srv.base, SINGLE_12GT)
    const pid = up.body.projectId
    const mats = await jsonFetch(`${srv.base}/api/console/projects/${pid}/materials`)
    const mat = mats.body.materials.find((m: any) => m.materialId === MAT)
    expect(mat, `新项目里应该有 ${MAT}`).toBeTruthy()
    expect(mat.cap).toBe(MAT_CAP)
    const claim = await jsonFetch(`${srv.base}/api/v1/claims`, {
      method: 'POST',
      body: JSON.stringify({ projectId: pid, playerUuid: uuid, playerName: 'Hauler', items: [{ materialId: MAT, amount }] })
    })
    expect(claim.body.items[0].accepted).toBe(amount)
    return { projectId: pid, cap: mat.cap }
  }

  async function materialOf (pid: number): Promise<any> {
    const mats = await jsonFetch(`${srv.base}/api/console/projects/${pid}/materials`)
    return mats.body.materials.find((m: any) => m.materialId === MAT)
  }

  async function taskOf (uuid: string): Promise<any> {
    const t = await jsonFetch(`${srv.base}/api/v1/tasks?playerUuid=${uuid}`, { token: srv.token })
    return t.body.tasks.find((x: any) => x.materialId === MAT)
  }

  function ingest (uuid: string, containerPos: number[], count: number, clientSeq: number) {
    return jsonFetch(`${srv.base}/api/v1/ingest`, {
      method: 'POST',
      token: srv.token,
      body: JSON.stringify({
        playerUuid: uuid,
        dimension: 'minecraft:overworld',
        containerPos,
        containerType: 'minecraft:barrel',
        clientSeq,
        items: [{ materialId: MAT, count }]
      })
    })
  }

  it('① 认领 393、容器报 655 → delivered 如实记 655（不截断）、percent 封顶 100、done=true', async () => {
    const uuid = UUID(970)
    const { projectId: pid } = await freshProject(uuid)

    const r = await ingest(uuid, [-101, 103, 259], 655, 1)
    expect(r.status).toBe(200)
    // P24：入库量如实记账，不再按认领量截断
    expect(r.body.accepted).toEqual([{ materialId: MAT, projectId: pid, accepted: 655, totalDelivered: 655 }])

    const m = await materialOf(pid)
    expect(m.delivered).toBe(655)
    expect(m.cap).toBe(MAT_CAP)
    expect(m.percent).toBe(100) // 进度条封顶
    expect(m.over).toBe(true)
    expect(m.surplus).toBe(655 - MAT_CAP)
    expect(m.status).toBe('done')

    const task = await taskOf(uuid)
    expect(task.done).toBe(true)
    expect(task.delivered).toBe(655) // 真实入库量
    // P21：confirmed = MIN(delivered, amount) → 认领量封顶，用来做"双端确认"信息
    expect(task.confirmed).toBe(MAT_CAP)
  })

  it('② 玩家没报"已备"（prepared=0）时 done 仍为 true，且 confirmed 不再恒 0', async () => {
    const uuid = UUID(971)
    const { projectId: pid } = await freshProject(uuid)
    await ingest(uuid, [-101, 104, 259], MAT_CAP, 1)
    const task = await taskOf(uuid)
    expect(task.prepared).toBe(0) // 从没调用过 /prepare
    expect(task.done).toBe(true)
    expect(task.confirmed).toBe(MAT_CAP) // P21：不再因为没报 prepared 而恒 0

    const d = db()
    try {
      const row = d.prepare('SELECT prepared, delivered, confirmed, amount FROM claim WHERE project_id=? AND material_id=? AND player_uuid=?').get(pid, MAT, uuid) as any
      expect(row.prepared).toBe(0) // prepared 只是信息字段
      expect(row.confirmed).toBe(MAT_CAP)
      expect(row.confirmed).toBe(row.delivered)
      expect(row.delivered).toBe(row.amount)
    } finally {
      d.close()
    }
  })

  it('③ 已入库 50 / 393 → percent = 12.7、done=false', async () => {
    const uuid = UUID(972)
    const { projectId: pid } = await freshProject(uuid)
    await ingest(uuid, [-102, 103, 259], 50, 1)
    const m = await materialOf(pid)
    expect(m.delivered).toBe(50)
    expect(m.cap).toBe(MAT_CAP)
    expect(m.percent).toBe(Math.round((50 / MAT_CAP) * 1000) / 10)
    expect(m.percent).toBe(12.7)
    const task = await taskOf(uuid)
    expect(task.done).toBe(false)
    expect(task.delivered).toBe(50)
  })

  it('④ 同一容器重复上报不累加（accepted=0），继续加量则如实累加', async () => {
    const uuid = UUID(973)
    const { projectId: pid } = await freshProject(uuid)
    const pos = [-103, 103, 259]

    expect((await ingest(uuid, pos, 655, 1)).body.accepted).toEqual([{ materialId: MAT, projectId: pid, accepted: 655, totalDelivered: 655 }])
    // 同内容重投（新 clientSeq）→ 0 增量，不重复计数
    expect((await ingest(uuid, pos, 655, 2)).body.accepted).toEqual([{ materialId: MAT, projectId: pid, accepted: 0, totalDelivered: 655 }])
    // 再涨到 999 → 只加 344（容器增量），delivered 如实到 999
    expect((await ingest(uuid, pos, 999, 3)).body.accepted).toEqual([{ materialId: MAT, projectId: pid, accepted: 344, totalDelivered: 999 }])

    const d = db()
    try {
      const claim = d.prepare('SELECT delivered, amount, confirmed FROM claim WHERE project_id=? AND material_id=? AND player_uuid=?').get(pid, MAT, uuid) as any
      expect(claim.delivered).toBe(999) // 真实入库量，不截断
      expect(claim.amount).toBe(MAT_CAP)
      expect(claim.delivered).toBeGreaterThan(claim.amount) // 允许超入库
      expect(claim.confirmed).toBe(MAT_CAP) // confirmed 仍按 min(delivered, amount)
      const ledger = d.prepare('SELECT max_count FROM container_count WHERE player_uuid=? AND material_id=? AND cx=? AND cy=? AND cz=?').get(uuid, MAT, ...pos) as any
      expect(ledger.max_count).toBe(999)
    } finally {
      d.close()
    }
    const m = await materialOf(pid)
    expect(m.delivered).toBe(999)
    expect(m.percent).toBe(100) // 封顶
    expect(m.surplus).toBe(999 - MAT_CAP)
  })

  it('⑤ tasks 的 done 与网页 percent 同源（都基于 delivered）', async () => {
    // 半程：196 / 393 → 49.9%，未完成
    const u1 = UUID(974)
    const p1 = await freshProject(u1)
    await ingest(u1, [-104, 103, 259], 196, 1)
    const halfTask = await taskOf(u1)
    expect((await materialOf(p1.projectId)).percent).toBe(49.9)
    expect(halfTask.done).toBe(false)

    // 满载：另起一个项目，393 / 393 → 100%，已完成
    const u2 = UUID(975)
    const p2 = await freshProject(u2)
    await ingest(u2, [-105, 103, 259], MAT_CAP, 1)
    const fullTask = await taskOf(u2)
    expect((await materialOf(p2.projectId)).percent).toBe(100)
    expect(fullTask.done).toBe(true)
    expect(fullTask.delivered).toBe(MAT_CAP)
  })
})

/**
 * P24（用户原话）："投影只要 60 个，我入库了 100 个，但网站和 HUD 还是显示入库了 60 个，就是按它上限来的。
 * 如果我要入库 100 个，投影里也做显示。"
 * → 真实入库量必须如实显示，进度条封顶 100%。
 *
 * 复刻方式：把项目倍率调到 0.19，让 obsidian（需求 314）的备货量正好 = ceil(314 × 0.19) = 60；
 * 认领 60 后往箱子里放 100。
 */
describe('P24：投影只要 60、入库 100 → 显示 100（进度封顶 100%、带超额标记）', () => {
  const MAT24 = 'minecraft:obsidian'
  const CAP24 = 60
  const NEED = 60
  const DELIVERED = 100

  let pid = 0
  const uuid = UUID(990)

  async function initProject (): Promise<number> {
    const up = await uploadProject(srv.base, SINGLE_12GT)
    const id = up.body.projectId
    // 倍率 0.19 → ceil(314 × 0.19) = 60
    const put = await jsonFetch(`${srv.base}/api/console/projects/${id}/settings`, {
      method: 'PUT',
      body: JSON.stringify({ multiplier: 0.19 })
    })
    expect(put.status).toBe(200)
    const mats = await jsonFetch(`${srv.base}/api/console/projects/${id}/materials`)
    const mat = mats.body.materials.find((m: any) => m.materialId === MAT24)
    expect(mat, `新项目里应该有 ${MAT24}`).toBeTruthy()
    expect(mat.cap).toBe(CAP24)
    const claim = await jsonFetch(`${srv.base}/api/v1/claims`, {
      method: 'POST',
      body: JSON.stringify({ projectId: id, playerUuid: uuid, playerName: 'OverDeliver', items: [{ materialId: MAT24, amount: NEED }] })
    })
    expect(claim.body.items[0].accepted).toBe(NEED)
    return id
  }

  function ingestMat (count: number, clientSeq: number) {
    return jsonFetch(`${srv.base}/api/v1/ingest`, {
      method: 'POST',
      token: srv.token,
      body: JSON.stringify({
        playerUuid: uuid,
        dimension: 'minecraft:overworld',
        containerPos: [-77, 64, 88],
        containerType: 'minecraft:barrel',
        clientSeq,
        items: [{ materialId: MAT24, count }]
      })
    })
  }

  it('① 认领 60 → 入库 100：claim.delivered=100、confirmed=60、tasks {need:60, delivered:100, done:true}', async () => {
    pid = await initProject()
    const r = await ingestMat(DELIVERED, 1)
    expect(r.status).toBe(200)
    expect(r.body.accepted).toEqual([{ materialId: MAT24, projectId: pid, accepted: DELIVERED, totalDelivered: DELIVERED }])

    const d = db()
    try {
      const row = d.prepare('SELECT amount, delivered, confirmed FROM claim WHERE project_id=? AND material_id=? AND player_uuid=?').get(pid, MAT24, uuid) as any
      expect(row.amount).toBe(NEED)
      expect(row.delivered).toBe(DELIVERED) // 真实入库量，没被截断
      expect(row.confirmed).toBe(NEED) // min(delivered, amount)
    } finally {
      d.close()
    }

    const t = await jsonFetch(`${srv.base}/api/v1/tasks?playerUuid=${uuid}`, { token: srv.token })
    const task = t.body.tasks.find((x: any) => x.materialId === MAT24)
    expect(task.need).toBe(NEED)
    expect(task.delivered).toBe(DELIVERED)
    expect(task.confirmed).toBe(NEED)
    expect(task.done).toBe(true)
  })

  it('② 材料行：delivered=100 / cap=60，percent 封顶 100，并带超额标记 surplus=40', async () => {
    const mats = await jsonFetch(`${srv.base}/api/console/projects/${pid}/materials`)
    const m = mats.body.materials.find((x: any) => x.materialId === MAT24)
    expect(m.delivered).toBe(DELIVERED)
    expect(m.cap).toBe(CAP24)
    expect(m.percent).toBe(100) // 封顶，不出现 166.7
    expect(m.over).toBe(true)
    expect(m.surplus).toBe(DELIVERED - CAP24) // 40
    expect(m.status).toBe('done')
  })

  it('③ 同一容器重复上报仍然不累加：第二次 accepted=0', async () => {
    const again = await ingestMat(DELIVERED, 2)
    expect(again.body.accepted).toEqual([{ materialId: MAT24, projectId: pid, accepted: 0, totalDelivered: DELIVERED }])
    const mats = await jsonFetch(`${srv.base}/api/console/projects/${pid}/materials`)
    const m = mats.body.materials.find((x: any) => x.materialId === MAT24)
    expect(m.delivered).toBe(DELIVERED) // 没被重复计数
  })
})
