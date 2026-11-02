/**
 * 材料归一表（照投影 mod / Litematica 的口径：**Block.asItem()**）。
 *
 * 红石线就是红石、墙上告示牌就是告示牌、海带植株就是海带；
 * 数量仍按方块个数累加，不做合成折算。这里把映射与聚合都钉死。
 */
import { describe, expect, it, beforeAll, afterAll } from 'vitest'
import { existsSync } from 'node:fs'
import { join } from 'node:path'
import { aggregateByMaterialItem, identityForBlock, materialKeyForBlock, summarizeMaterial } from '../src/shared/materialItems.js'
import { nameZh } from '../src/shared/materials.js'
import { jsonFetch, loginViaPairCode, startTestServer, uploadProject, type TestServer } from './helpers/server.js'

const SINGLE_12GT = 'F:\\ddddddd\\单输出12gt.litematic'

describe('方块 → 材料物品（asItem 口径）', () => {
  it('① redstone_wire → 红石（名称 + item/redstone 图标存在）', () => {
    expect(materialKeyForBlock('minecraft:redstone_wire')).toBe('minecraft:redstone')
    expect(nameZh('minecraft:redstone')).toBe('红石')
    // 图标库里有 item/redstone.png（前端按材料 id 出图）
    const icon = join(process.cwd(), 'public', 'icons', 'item', 'redstone.png')
    expect(existsSync(icon), '图标库里应该有 item/redstone.png').toBe(true)
  })

  it('② oak_wall_sign → 橡木告示牌', () => {
    expect(materialKeyForBlock('minecraft:oak_wall_sign')).toBe('minecraft:oak_sign')
    expect(nameZh('minecraft:oak_sign')).toBe('橡木告示牌')
  })

  it('墙上变体：活字招牌 / 旗帜 / 火把 / 珊瑚扇 / 头颅', () => {
    expect(materialKeyForBlock('minecraft:oak_wall_hanging_sign')).toBe('minecraft:oak_hanging_sign')
    expect(materialKeyForBlock('minecraft:white_wall_banner')).toBe('minecraft:white_banner')
    expect(materialKeyForBlock('minecraft:redstone_wall_torch')).toBe('minecraft:redstone_torch')
    expect(materialKeyForBlock('minecraft:soul_wall_torch')).toBe('minecraft:soul_torch')
    expect(materialKeyForBlock('minecraft:tube_coral_wall_fan')).toBe('minecraft:tube_coral_fan')
    expect(materialKeyForBlock('minecraft:skeleton_wall_skull')).toBe('minecraft:skeleton_skull')
  })

  it('③ tall_seagrass → 海草', () => {
    expect(materialKeyForBlock('minecraft:tall_seagrass')).toBe('minecraft:seagrass')
    expect(nameZh('minecraft:seagrass')).toBe('海草')
  })

  it('④ kelp_plant → 海带', () => {
    expect(materialKeyForBlock('minecraft:kelp_plant')).toBe('minecraft:kelp')
    expect(nameZh('minecraft:kelp')).toBe('海带')
  })

  it('⑤ water → 水桶；lava → 岩浆桶；powder_snow → 细雪桶', () => {
    expect(materialKeyForBlock('minecraft:water')).toBe('minecraft:water_bucket')
    expect(nameZh('minecraft:water_bucket')).toBe('水桶')
    expect(materialKeyForBlock('minecraft:lava')).toBe('minecraft:lava_bucket')
    expect(nameZh('minecraft:lava_bucket')).toBe('岩浆桶')
    expect(materialKeyForBlock('minecraft:powder_snow')).toBe('minecraft:powder_snow_bucket')
  })

  it('⑥ 炼药锅类 → 炼药锅', () => {
    expect(materialKeyForBlock('minecraft:water_cauldron')).toBe('minecraft:cauldron')
    expect(materialKeyForBlock('minecraft:lava_cauldron')).toBe('minecraft:cauldron')
    expect(materialKeyForBlock('minecraft:powder_snow_cauldron')).toBe('minecraft:cauldron')
    expect(nameZh('minecraft:cauldron')).toBe('炼药锅')
  })

  it('其它技术态：绊线→线、蜡烛组→蜡烛、蜡烛蛋糕→蛋糕、耕地/土径→泥土、瓜茎→种子', () => {
    expect(materialKeyForBlock('minecraft:tripwire')).toBe('minecraft:string')
    expect(materialKeyForBlock('minecraft:candle')).toBe('minecraft:candle')
    expect(materialKeyForBlock('minecraft:white_candles')).toBe('minecraft:white_candle')
    expect(materialKeyForBlock('minecraft:white_candle_cake')).toBe('minecraft:cake')
    expect(materialKeyForBlock('minecraft:farmland')).toBe('minecraft:dirt')
    expect(materialKeyForBlock('minecraft:dirt_path')).toBe('minecraft:dirt')
    expect(materialKeyForBlock('minecraft:melon_stem')).toBe('minecraft:melon_seeds')
    expect(materialKeyForBlock('minecraft:attached_pumpkin_stem')).toBe('minecraft:pumpkin_seeds')
  })

  it('⑦ potted_dandelion → 花盆（蒲公英），并带构成备注', () => {
    const ident = identityForBlock('minecraft:potted_dandelion')
    expect(ident.key).toBe('minecraft:flower_pot')
    expect(ident.potContent).toBe('dandelion')
    const summary = summarizeMaterial('minecraft:flower_pot', [{ blockId: 'potted_dandelion', count: 1 }], (id) => nameZh(id))
    expect(summary.nameZh).toBe('花盆（蒲公英）')
    expect(summary.note).toBe('花盆×1 + 蒲公英×1')
  })

  it('⑩ 未命中归一表的 id 保持原样（不误伤）', () => {
    for (const id of ['minecraft:stone', 'minecraft:andesite', 'minecraft:oak_planks', 'minecraft:glass', 'minecraft:hopper']) {
      expect(materialKeyForBlock(id)).toBe(id)
    }
  })
})

describe('按材料物品聚合', () => {
  const nameOf = (id: string): string => nameZh(id)

  it('⑧ 同一物品的多个方块 id 聚合成一行，blockIds 完整', () => {
    const agg = aggregateByMaterialItem(
      [
        { id: 'minecraft:redstone_wire', count: 123 },
        { id: 'minecraft:redstone_wall_torch', count: 4 },
        { id: 'minecraft:redstone_torch', count: 6 },
        { id: 'minecraft:stone', count: 50 }
      ],
      nameOf
    )
    // 红石线 → 红石（一种方块，单独一行）
    const redstone = agg.find((a) => a.materialId === 'minecraft:redstone')!
    expect(redstone).toBeTruthy()
    expect(redstone.demand).toBe(123)
    expect(redstone.blockIds).toEqual(['redstone_wire'])

    // 红石火把 + 墙上的红石火把 → 同一个物品，合成一行
    const torch = agg.find((a) => a.materialId === 'minecraft:redstone_torch')!
    expect(torch).toBeTruthy()
    expect(torch.demand).toBe(10) // 4 + 6
    expect(torch.blockIds.sort()).toEqual(['redstone_torch', 'redstone_wall_torch'])

    // 石头不受影响
    expect(agg.find((a) => a.materialId === 'minecraft:stone')?.demand).toBe(50)
  })

  it('⑨ 数量不折算：41 个墙上告示牌还是 41', () => {
    const agg = aggregateByMaterialItem([{ id: 'minecraft:oak_wall_sign', count: 41 }], nameOf)
    expect(agg).toHaveLength(1)
    expect(agg[0].materialId).toBe('minecraft:oak_sign')
    expect(agg[0].demand).toBe(41) // 没有任何合成配方折算
    expect(agg[0].blockIds).toEqual(['oak_wall_sign'])
  })

  it('盆栽聚合：多种内容物合成一个花盆行，名字与备注都写清', () => {
    const agg = aggregateByMaterialItem(
      [
        { id: 'minecraft:potted_dandelion', count: 3 },
        { id: 'minecraft:potted_poppy', count: 2 }
      ],
      nameOf
    )
    expect(agg).toHaveLength(1)
    const pot = agg[0]
    expect(pot.materialId).toBe('minecraft:flower_pot')
    expect(pot.demand).toBe(5)
    const summary = summarizeMaterial(pot.materialId, pot.sources, nameOf)
    expect(summary.nameZh).toBe('花盆（多种植物）')
    expect(summary.note).toContain('花盆×5')
    expect(summary.note).toContain('蒲公英×3')
    expect(summary.note).toContain('虞美人×2')
  })

  it('只有水/岩浆时聚成桶，且总方块数守恒', () => {
    const input = [
      { id: 'minecraft:water', count: 7838 },
      { id: 'minecraft:lava', count: 12 },
      { id: 'minecraft:stone', count: 100 }
    ]
    const agg = aggregateByMaterialItem(input, nameOf)
    expect(agg.reduce((a, x) => a + x.demand, 0)).toBe(7950) // 不丢不折
    expect(agg.find((a) => a.materialId === 'minecraft:water_bucket')?.demand).toBe(7838)
    expect(agg.find((a) => a.materialId === 'minecraft:lava_bucket')?.demand).toBe(12)
  })
})

/* ————————————————— 端到端：真投影上传后库里就是物品口径 ————————————————— */
describe('端到端：导入真实投影后材料是物品口径', () => {
  let srv: TestServer
  beforeAll(async () => {
    srv = await startTestServer()
    await loginViaPairCode(srv.base, srv.token, '00000000-0000-4000-c000-000000000001', 'MatTester')
  }, 60_000)
  afterAll(async () => {
    await srv?.stop()
  })

  it('上传 单输出12gt → 材料 id 里没有 *_wire / *_wall_sign，数量总和仍是 3212（不折算）', async () => {
    const up = await uploadProject(srv.base, SINGLE_12GT)
    expect(up.status).toBe(200)
    const mats = await jsonFetch(`${srv.base}/api/console/projects/${up.body.projectId}/materials`)
    expect(mats.status).toBe(200)
    const list = mats.body.materials as any[]

    // 没有任何"方块态"的 id 漏出来
    for (const m of list) {
      expect(m.materialId).not.toMatch(/_wire$|_wall_sign$|_wall_banner$|_wall_torch$|_plant$|_stem$/)
      expect(Array.isArray(m.sources)).toBe(true)
      expect(m.sources.length).toBeGreaterThan(0)
      expect(m.blockIds.length).toBe(m.sources.length)
      expect(typeof m.note === 'string' || m.note === null).toBe(true)
    }
    // 数量守恒：方块总数不变
    const total = list.reduce((a, m) => a + m.demand, 0)
    expect(total).toBe(3212)
    // 聚合后种类只会变少或不变
    expect(list.length).toBeLessThanOrEqual(54)
  }, 60_000)
})
