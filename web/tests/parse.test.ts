/**
 * 解析自校验：直接读**真实**投影文件（不许拿自制小 fixture 顶替）。
 * 判据：非空气方块数 === Metadata.TotalBlocks 且越界索引 = 0。
 */
import { describe, expect, it } from 'vitest'
import { bitsForPalette, parseLitematicFile, selfCheck, toUnsignedBig } from '../src/server/litematic.js'
import { AIR_IDS } from '../src/server/litematic.js'

const F = {
  newYear: 'F:\\电影\\新年建筑群\\新年建筑群.litematic',
  ironFarm: 'F:\\桌面文件2\\schematics\\320刷铁鸡.litematic',
  exchange: 'F:\\桌面文件2\\schematics\\130w交易所地狱端.litematic',
  single12gt: 'F:\\ddddddd\\单输出12gt.litematic',
  firework: 'F:\\ddddddd\\烟花机\\烟花机_水下版(带外饰).litematic',
  warehouse: 'F:\\桌面文件2\\schematics\\仓库.litematic'
}

describe('litematic 解析（真实投影）', () => {
  it('新年建筑群：143 种材料 / 159,319 块', async () => {
    const r = await parseLitematicFile(F.newYear)
    expect(r.kinds).toBe(143)
    expect(r.countedBlocks).toBe(159319)
  })

  it('新年建筑群：非空气方块数 === Metadata.TotalBlocks，越界索引 = 0', async () => {
    const r = await parseLitematicFile(F.newYear)
    expect(r.metadataTotalBlocks).toBe(159319)
    expect(r.outOfRange).toBe(0)
    const check = selfCheck(r)
    expect(check.errors).toEqual([])
    expect(check.ok).toBe(true)
  })

  it('新年建筑群：解析耗时 ≤ 3 秒', async () => {
    const r = await parseLitematicFile(F.newYear)
    expect(r.parseMs).toBeLessThanOrEqual(3000)
  })

  it('新年建筑群：水 = 7838（与解析报告一致，流体计入非空气）', async () => {
    const r = await parseLitematicFile(F.newYear)
    const water = r.materials.find((m) => m.id === 'minecraft:water')
    expect(water?.count).toBe(7838)
  })

  it('320刷铁鸡：21 种 / 32,156 块，哨兵通过', async () => {
    const r = await parseLitematicFile(F.ironFarm)
    expect(r.kinds).toBe(21)
    expect(r.countedBlocks).toBe(32156)
    expect(r.metadataTotalBlocks).toBe(32156)
    expect(r.outOfRange).toBe(0)
    expect(selfCheck(r).ok).toBe(true)
  })

  it('130w交易所地狱端：42 种 / 2,573 块，哨兵通过', async () => {
    const r = await parseLitematicFile(F.exchange)
    expect(r.kinds).toBe(42)
    expect(r.countedBlocks).toBe(2573)
    expect(selfCheck(r).ok).toBe(true)
  })

  it('单输出12gt：54 种 / 3,212 块，哨兵通过', async () => {
    const r = await parseLitematicFile(F.single12gt)
    expect(r.kinds).toBe(54)
    expect(r.countedBlocks).toBe(3212)
    expect(r.metadataTotalBlocks).toBe(3212)
    expect(selfCheck(r).ok).toBe(true)
  })

  it('烟花机_水下版(带外饰)：34 种 / 3,582 块，哨兵通过', async () => {
    const r = await parseLitematicFile(F.firework)
    expect(r.kinds).toBe(34)
    expect(r.countedBlocks).toBe(3582)
    expect(selfCheck(r).ok).toBe(true)
  })

  it('仓库：52 种 / 5,770 块，哨兵通过', async () => {
    const r = await parseLitematicFile(F.warehouse)
    expect(r.kinds).toBe(52)
    expect(r.countedBlocks).toBe(5770)
    expect(selfCheck(r).ok).toBe(true)
  })

  it('材料计数合计 === 非空气方块数（不重不漏）', async () => {
    const r = await parseLitematicFile(F.newYear)
    const sum = r.materials.reduce((a, m) => a + m.count, 0)
    expect(sum).toBe(r.countedBlocks)
    expect(r.materials.some((m) => AIR_IDS.has(m.id))).toBe(false)
  })
})

describe('解析核心算法', () => {
  it('bits = max(2, ceil(log2(paletteLen)))', () => {
    expect(bitsForPalette(0)).toBe(2)
    expect(bitsForPalette(1)).toBe(2)
    expect(bitsForPalette(2)).toBe(2)
    expect(bitsForPalette(3)).toBe(2)
    expect(bitsForPalette(4)).toBe(2)
    expect(bitsForPalette(5)).toBe(3)
    expect(bitsForPalette(1024)).toBe(10)
    expect(bitsForPalette(1025)).toBe(11)
  })

  it('long 归一化：[hi, lo] / bigint / number 都得到同一个无符号 64 位值', () => {
    expect(toUnsignedBig([0, 1])).toBe(1n)
    expect(toUnsignedBig([1, 0])).toBe(1n << 32n)
    expect(toUnsignedBig(-1n)).toBe((1n << 64n) - 1n)
    expect(toUnsignedBig(255)).toBe(255n)
    // 高 32 位为 -1（全 1）时也要得到无符号值
    expect(toUnsignedBig([-1, -1])).toBe((1n << 64n) - 1n)
  })

  it('selfCheck 能抓出计数不符（哨兵不是摆设）', async () => {
    const r = await parseLitematicFile(F.warehouse)
    const broken = { ...r, countedBlocks: r.countedBlocks + 1 }
    const check = selfCheck(broken)
    expect(check.ok).toBe(false)
    expect(check.errors.join('')).toContain('Metadata.TotalBlocks')
  })

  it('selfCheck 能抓出越界调色板索引', async () => {
    const r = await parseLitematicFile(F.warehouse)
    const check = selfCheck({ ...r, outOfRange: 3 })
    expect(check.ok).toBe(false)
    expect(check.errors.join('')).toContain('越界调色板索引')
  })
})
