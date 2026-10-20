/**
 * P24 存量修正：服务启动时**只重算 confirmed，绝不截断 delivered**。
 *
 * 老版本按 `min(prepared, delivered, amount)` 算 confirmed（模组不上报 prepared → 恒 0）。
 * 上一版还犯过一次错：启动时 `UPDATE claim SET delivered = MIN(delivered, amount)`，
 * 那会把"箱子里到底有多少"抹掉 —— 用户明确要求如实显示，所以这里必须验"不截断"。
 *
 * 做法：起服务 A 造一条正常认领 → 停掉 → 直接往库里写脏数据（模拟老库）→ 用同一个 data 目录
 * 再起服务 B → 启动修正必须只动 confirmed。全程真 HTTP + 真 SQLite，没有任何 mock。
 */
import { afterAll, describe, expect, it } from 'vitest'
import Database from 'better-sqlite3'
import { mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { jsonFetch, loginViaPairCode, startTestServer, uploadProject, type TestServer } from './helpers/server.js'

const SINGLE_12GT = 'F:\\ddddddd\\单输出12gt.litematic'
const UUID = (n: number): string => `00000000-0000-4000-b000-${String(n).padStart(12, '0')}`
const MAT = 'minecraft:obsidian'
const CAP = 393

/** 两次启动共用同一个 data 目录（reuse 模式，stop 时不会删掉它）。 */
const DATA_DIR = mkdtempSync(join(tmpdir(), 'dsh-web-norm-'))
let first: TestServer | null = null

afterAll(async () => {
  await first?.stop()
  try {
    rmSync(DATA_DIR, { recursive: true, force: true })
  } catch {
    /* 清理失败不影响结论 */
  }
})

describe('启动修正：只重算 confirmed，不截断 delivered', () => {
  it('重启后 delivered 保留真实值（不被压到 amount），confirmed 变成 min(delivered, amount)', async () => {
    // ——— 1) 用这个 data 目录起服务，造一条正常认领 ———
    const srvA = await startTestServer({}, { dataDir: DATA_DIR })
    const up = await uploadProject(srvA.base, SINGLE_12GT)
    expect(up.status).toBe(200)
    const pid = up.body.projectId as number
    const uuid = UUID(980)

    const claim = await jsonFetch(`${srvA.base}/api/v1/claims`, {
      method: 'POST',
      body: JSON.stringify({ projectId: pid, playerUuid: uuid, playerName: 'Legacy', items: [{ materialId: MAT, amount: CAP }] })
    })
    expect(claim.body.items[0].accepted).toBe(CAP)

    // ——— 2) 停服务，把库改成"老版本留下的数据"：delivered 超过认领量、confirmed 还是老口径的 0 ———
    await srvA.stop()
    const dbPath = join(DATA_DIR, 'checklist.db')
    const dirty = new Database(dbPath)
    try {
      dirty.prepare('UPDATE claim SET delivered = ?, confirmed = 0 WHERE project_id = ? AND material_id = ? AND player_uuid = ?').run(CAP + 262, pid, MAT, uuid)
      dirty.prepare('UPDATE material SET delivered = ?, confirmed = 0 WHERE project_id = ? AND material_id = ?').run(CAP + 262, pid, MAT)
      const before = dirty.prepare('SELECT delivered, amount, confirmed FROM claim WHERE project_id=? AND material_id=?').get(pid, MAT) as any
      expect(before.delivered).toBe(CAP + 262)
      expect(before.confirmed).toBe(0)
    } finally {
      dirty.close()
    }

    // ——— 3) 用同一个 data 目录再起一次 → 启动修正 ———
    first = await startTestServer({}, { dataDir: DATA_DIR })
    expect(first.stdout()).toContain('已修正 1 条认领记录的 confirmed')

    const db = new Database(dbPath, { readonly: true })
    try {
      const row = db.prepare('SELECT delivered, confirmed, amount FROM claim WHERE project_id=? AND material_id=? AND player_uuid=?').get(pid, MAT, uuid) as any
      // P24 核心断言：真实入库量必须原样保留
      expect(row.delivered).toBe(CAP + 262)
      expect(row.delivered).toBeGreaterThan(row.amount)
      expect(row.confirmed).toBe(CAP) // = min(delivered, amount)

      const mat = db.prepare('SELECT delivered, confirmed, cap FROM material WHERE project_id=? AND material_id=?').get(pid, MAT) as any
      expect(mat.delivered).toBe(CAP + 262) // 聚合也是真实值
      expect(mat.confirmed).toBe(CAP)
    } finally {
      db.close()
    }
  }, 90_000)

  it('修正后接口口径：已入库 655 / 备货量 393、percent 封顶 100、surplus=262、done=true', async () => {
    const srv = first!
    // /api/console/* 要登录会话：走一次配对码
    const login = await loginViaPairCode(srv.base, srv.token, UUID(981), 'Normalizer')
    expect(login.status).toBe(200)

    const pid = (await jsonFetch(`${srv.base}/api/v1/projects`)).body.projects[0].id as number
    const mats = await jsonFetch(`${srv.base}/api/console/projects/${pid}/materials`)
    expect(mats.status).toBe(200)
    const m = mats.body.materials.find((x: any) => x.materialId === MAT)
    expect(m.delivered).toBe(CAP + 262)
    expect(m.cap).toBe(CAP)
    expect(m.percent).toBe(100)
    expect(m.over).toBe(true)
    expect(m.surplus).toBe(262)
    expect(m.status).toBe('done')
    expect(m.confirmed).toBe(CAP)
  }, 60_000)
})
