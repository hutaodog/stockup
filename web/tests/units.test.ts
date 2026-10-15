/** 盒 / 组 / 个 换算 + 中文名 + 6 分类。 */
import { describe, expect, it } from 'vitest'
import { ITEMS_PER_BOX, ITEMS_PER_STACK, formatBoxStackItem, formatNumber, toBoxStackItem } from '../src/shared/units.js'
import { CATEGORIES, categoryOf, nameZh, shortId } from '../src/shared/materials.js'

describe('盒 / 组 / 个 换算', () => {
  it('1 盒 = 27 组 = 1728 个（P8）', () => {
    expect(ITEMS_PER_STACK).toBe(64)
    expect(ITEMS_PER_BOX).toBe(1728)
    expect(ITEMS_PER_BOX).toBe(27 * 64)
  })

  it('黑曜石 2,510 → 1盒 12组 14个（与视频读数一致）', () => {
    expect(toBoxStackItem(2510)).toEqual({ box: 1, stack: 12, item: 14 })
    expect(formatBoxStackItem(2510)).toBe('1盒 12组 14个')
  })

  it('杜鹃树叶 11,407 → 6盒 16组 15个（与视频读数一致）', () => {
    expect(toBoxStackItem(11407)).toEqual({ box: 6, stack: 16, item: 15 })
    expect(formatBoxStackItem(11407)).toBe('6盒 16组 15个')
  })

  it('云杉原木 1,147 → 17组 59个（与视频读数一致）', () => {
    expect(formatBoxStackItem(1147)).toBe('17组 59个')
  })

  it('边界值：0 / 1 / 64 / 1728 / 1729', () => {
    expect(formatBoxStackItem(0)).toBe('0个')
    expect(formatBoxStackItem(1)).toBe('1个')
    expect(formatBoxStackItem(64)).toBe('1组')
    expect(formatBoxStackItem(1728)).toBe('1盒')
    expect(formatBoxStackItem(1729)).toBe('1盒 1个')
    expect(toBoxStackItem(1729)).toEqual({ box: 1, stack: 0, item: 1 })
  })

  it('大数字格式化带千分位', () => {
    expect(formatNumber(188726)).toBe('188,726')
    expect(formatNumber(0)).toBe('0')
  })
})

describe('中文名与分类', () => {
  it('内置 ID → 中文映射', () => {
    expect(nameZh('minecraft:obsidian')).toBe('黑曜石')
    expect(nameZh('minecraft:dark_oak_planks')).toBe('深色橡木木板')
    expect(nameZh('minecraft:white_concrete')).toBe('白色混凝土')
    expect(nameZh('minecraft:light_blue_stained_glass')).toBe('淡蓝色染色玻璃')
    expect(nameZh('minecraft:water')).toBe('水')
    expect(nameZh('minecraft:oak_slab')).toBe('橡木台阶')
  })

  it('映射缺的显示英文 ID（P9），且 shortId 去前缀', () => {
    expect(nameZh('minecraft:not_a_real_block_xyz')).toBe('not_a_real_block_xyz')
    expect(shortId('minecraft:stone')).toBe('stone')
    expect(shortId('modded:thing')).toBe('modded:thing')
  })

  it('6 个分类齐全', () => {
    expect([...CATEGORIES]).toEqual(['木材', '建筑方块', '玻璃与染色', '自然材料', '红石与功能', '其他'])
  })

  it('分类规则：木材 / 建筑 / 玻璃与染色 / 自然 / 红石 / 其他', () => {
    expect(categoryOf('minecraft:spruce_log')).toBe('木材')
    expect(categoryOf('minecraft:dark_oak_planks')).toBe('木材')
    expect(categoryOf('minecraft:stone_bricks')).toBe('建筑方块')
    expect(categoryOf('minecraft:white_stained_glass')).toBe('玻璃与染色')
    expect(categoryOf('minecraft:white_wool')).toBe('玻璃与染色')
    expect(categoryOf('minecraft:azalea_leaves')).toBe('自然材料')
    expect(categoryOf('minecraft:water')).toBe('自然材料')
    expect(categoryOf('minecraft:observer')).toBe('红石与功能')
    expect(categoryOf('minecraft:redstone_torch')).toBe('红石与功能')
    expect(categoryOf('minecraft:barrel')).toBe('红石与功能')
    expect(categoryOf('minecraft:whatever_unknown')).toBe('其他')
  })
})
