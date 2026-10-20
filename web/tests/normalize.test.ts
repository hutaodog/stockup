/**
 * P21 存量数据归一：老版本没按认领量封顶，库里可能有 `delivered > amount` 的脏行
 * （现场那条 sand：delivered=576 / amount=314）。服务重启时应在**启动阶段**把它压回 amount，
 * 并同步 material 聚合 —— 验收方不用手工改库。
 *
 * 做法：起服务 A 造一条正常认领 → 停掉 → 直接往库里写脏数据（模拟老库）→ 用**同一个 data 目录**
 * 再起服务 B → 启动归一必须生效。全程真 HTTP + 真 SQLite，没有任何 mock。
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

describe('启动时归一 delivered > amount 的历史脏数据', () => {
  it('重启后 claim.delivered 被压到 amount，confirmed 同步，material 聚合一致', async () => {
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

    // ——— 2) 停服务，直接把库改成"老版本留下的脏数据" ———
    await srvA.stop()
    const dbPath = join(DATA_DIR, 'checklist.db')
    const dirty = new Database(dbPath)
    try {
      // 现场那条：容器里 576 个，认领量 314 —— 老版本会把 576 全记进 delivered
      dirty.prepare('UPDATE claim SET delivered = ?, confirmed = 0 WHERE project_id = ? AND material_id = ? AND player_uuid = ?').run(CAP + 262, pid, MAT, uuid)
      dirty.prepare('UPDATE material SET delivered = ?, confirmed = 0 WHERE project_id = ? AND material_id = ?').run(CAP + 262, pid, MAT)
      const before = dirty.prepare('SELECT delivered, amount FROM claim WHERE project_id=? AND material_id=?' ).get(pid, MAT) as any
      expect(before.delivered).toBe(CAP + 262)
      expect(before.delivered).toBeGreaterThan(before.amount)
    } finally {
      dirty.close()
    }

    // ——— 3) 用同一个 data 目录再起一次 → 启动阶段归一 ———
    first = await startTestServer({}, { dataDir: DATA_DIR })
    expect(first.stdout()).toContain('已归一 1 条入库数超过认领量的历史认领记录')

    const db = new Database(dbPath, { readonly: true })
    try {
      const row = db.prepare('SELECT delivered, confirmed, amount FROM claim WHERE project_id=? AND material_id=? AND player_uuid=?').get(pid, MAT, uuid) as any
      expect(row.delivered).toBe(CAP)
      expect(row.delivered).toBe(row.amount)
      expect(row.confirmed).toBe(CAP)

      const mat = db.prepare('SELECT delivered, confirmed, cap FROM material WHERE project_id=? AND material_id=?').get(pid, MAT) as any
      expect(mat.delivered).toBe(CAP) // 聚合也同步了
      expect(mat.confirmed).toBe(CAP)
      expect(mat.delivered).toBeLessThanOrEqual(mat.cap)
    } finally {
      db.close()
    }
  }, 90_000)

  it('归一后接口口径正确：delivered=confirmed=amount，percent=100，done=true', async () => {
    const srv = first!
    // /api/console/* 要登录会话：走一次配对码（顺带验证重启后配对链路仍可用）
    const login = await loginViaPairCode(srv.base, srv.token, UUID(981), 'Normalizer')
    expect(login.status).toBe(200)

    const pid = (await jsonFetch(`${srv.base}/api/v1/projects`)).body.projects[0].id as number
    const mats = await jsonFetch(`${srv.base}/api/console/projects/${pid}/materials`)
    expect(mats.status).toBe(200)
    const m = mats.body.materials.find((x: any) => x.materialId === MAT)
    expect(m.delivered).toBe(CAP)
    expect(m.confirmed).toBe(CAP)
    expect(m.percent).toBe(100)
    expect(m.status).toBe('done')
    // 视图里也有 confirmedPercent（新增字段，不删既有字段）
    expect(m.confirmedPercent).toBe(100)
  }, 60_000)
})
