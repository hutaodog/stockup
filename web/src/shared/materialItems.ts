/**
 * 材料归一表 —— 照投影 mod（Litematica 26.2）的口径：
 *
 *   `MaterialCache.getItemForStateFromWorld(BlockState, …)` 取的是 **Block.asItem()**（方块的物品形态），
 *   液体另有特判（水/岩浆/细雪 → 桶，炼药锅类 → 炼药锅）；**数量按方块个数累加，不做合成折算**。
 *
 * 所以「红石线」要显示成「红石」、「墙上告示牌」要并进「告示牌」、「海带植株」并进「海带」。
 * 这个文件只做纯函数映射与聚合，方便单测。
 */

export interface BlockIdentity {
  /** 材料物品 id（带 minecraft: 前缀），例如 minecraft:redstone */
  key: string
  /** 盆栽里的内容物（不带前缀），例如 potted_dandelion → 'dandelion' */
  potContent: string | null
}

const NS = 'minecraft:'

export function shortNs (id: string): string {
  return id.startsWith(NS) ? id.slice(NS.length) : id
}

function ns (id: string): string {
  return id.startsWith(NS) || id.includes(':') ? id : NS + id
}

/** 直接映射（全部用不带前缀的 id 写，好读也好改）。 */
const EXPLICIT: Record<string, string> = {
  // —— 没有方块物品的技术态 ——
  redstone_wire: 'redstone', // 红石线就是红石
  tripwire: 'string', // 绊线 = 线
  // —— 液体（asItem 的特判：桶 / 炼药锅）——
  water: 'water_bucket',
  flowing_water: 'water_bucket',
  lava: 'lava_bucket',
  flowing_lava: 'lava_bucket',
  powder_snow: 'powder_snow_bucket',
  water_cauldron: 'cauldron',
  lava_cauldron: 'cauldron',
  powder_snow_cauldron: 'cauldron',
  // —— 植物的"上半截/茎"没有独立物品 ——
  tall_seagrass: 'seagrass',
  kelp_plant: 'kelp',
  big_dripleaf_stem: 'big_dripleaf',
  cave_vines_plant: 'cave_vines',
  twisting_vines_plant: 'twisting_vines',
  weeping_vines_plant: 'weeping_vines',
  // —— 耕地/土径的物品形态就是泥土 ——
  farmland: 'dirt',
  dirt_path: 'dirt',
  // —— 作物的物品形态是种子/果实 ——
  melon_stem: 'melon_seeds',
  attached_melon_stem: 'melon_seeds',
  pumpkin_stem: 'pumpkin_seeds',
  attached_pumpkin_stem: 'pumpkin_seeds',
  wheat: 'wheat_seeds',
  beetroots: 'beetroot_seeds',
  carrots: 'carrot',
  potatoes: 'potato',
  cocoa: 'cocoa_beans',
  sweet_berry_bush: 'sweet_berries',
  // —— 无物品的状态方块：保留原名（Litematica 里也是原样）——
  fire: 'fire',
  soul_fire: 'soul_fire',
  bubble_column: 'bubble_column',
  moving_piston: 'moving_piston',
  piston_head: 'piston_head',
  end_gateway: 'end_gateway'
}

/** 家族规则：墙上变体 / 蜡烛组 / 蜡烛蛋糕 等。 */
const FAMILY_RULES: Array<[RegExp, string]> = [
  [/^(.+)_wall_hanging_sign$/, '$1_hanging_sign'],
  [/^(.+)_wall_sign$/, '$1_sign'],
  [/^(.+)_wall_banner$/, '$1_banner'],
  [/^(.+)_wall_torch$/, '$1_torch'],
  [/^(.+)_wall_fan$/, '$1_fan'],
  [/^(.+)_wall_skull$/, '$1_skull'],
  [/^(.+)_wall_head$/, '$1_head'],
  [/^(.+)_candles$/, '$1_candle'],
  [/^(.+)_candle_cake$/, 'cake']
]

export const POTTED_PREFIX = 'potted_'

/** 方块 id → 材料物品 id。未命中任何规则时原样返回（不误伤）。 */
export function identityForBlock (blockId: string): BlockIdentity {
  const bare = shortNs(blockId)
  if (bare.startsWith(POTTED_PREFIX)) {
    return { key: ns('flower_pot'), potContent: bare.slice(POTTED_PREFIX.length) }
  }
  const hit = EXPLICIT[bare]
  if (hit !== undefined) return { key: ns(hit), potContent: null }
  for (const [re, tpl] of FAMILY_RULES) {
    const m = re.exec(bare)
    if (m) return { key: ns(tpl.replace('$1', m[1])), potContent: null }
  }
  return { key: ns(bare), potContent: null }
}

/** 快捷：只要材料 id。 */
export function materialKeyForBlock (blockId: string): string {
  return identityForBlock(blockId).key
}

export interface BlockSource {
  blockId: string
  count: number
}

export interface AggregatedMaterial {
  /** 材料物品 id */
  materialId: string
  /** 投影里构成它的方块（含个数），按数量降序 */
  sources: BlockSource[]
  /** 方块 id 列表（= sources.map） */
  blockIds: string[]
  /** 方块总数（不做合成折算，与 MaterialListEntry.countTotal 同义） */
  demand: number
  /** 盆栽内容物 id（不带前缀），没有则 null */
  potContent: string | null
  /** 构成备注，例如 "花盆×3 + 蒲公英×3"；普通材料为 null */
  note: string | null
}

/**
 * 把「方块 id → 个数」聚合成「材料物品 → 个数」。
 * 同一物品的多个方块 id 合并成一行，`sources` 保留溯源；数量仍是方块个数之和。
 */
export function aggregateByMaterialItem (
  blockCounts: Array<{ id: string; count: number }>,
  nameOf: (id: string) => string = shortNs
): AggregatedMaterial[] {
  interface Slot {
    materialId: string
    sources: Map<string, number>
    potContent: string | null
    total: number
  }
  const groups = new Map<string, Slot>()

  for (const { id, count } of blockCounts) {
    if (count <= 0) continue
    const ident = identityForBlock(id)
    // 盆栽按"内容物"再细分一下，好把「花盆（蒲公英）」和「花盆（罂粟）」区分开做提示；
    // 但两者最终仍归到同一个 flower_pot 材料行。
    const groupKey = ident.potContent ? `${ident.key}#${ident.potContent}` : ident.key
    let slot = groups.get(groupKey)
    if (!slot) {
      slot = { materialId: ident.key, sources: new Map(), potContent: ident.potContent, total: 0 }
      groups.set(groupKey, slot)
    }
    slot.total += count
    const bare = shortNs(id)
    slot.sources.set(bare, (slot.sources.get(bare) ?? 0) + count)
  }

  // 同一个 flower_pot 下可能有多个内容物分组 → 合并成一行，但备注里列全
  const byMaterial = new Map<string, { sources: Map<string, number>; potContents: Map<string, number>; total: number }>()
  for (const slot of groups.values()) {
    let acc = byMaterial.get(slot.materialId)
    if (!acc) {
      acc = { sources: new Map(), potContents: new Map(), total: 0 }
      byMaterial.set(slot.materialId, acc)
    }
    acc.total += slot.total
    for (const [k, v] of slot.sources) acc.sources.set(k, (acc.sources.get(k) ?? 0) + v)
    if (slot.potContent) acc.potContents.set(slot.potContent, (acc.potContents.get(slot.potContent) ?? 0) + slot.total)
  }

  const out: AggregatedMaterial[] = []
  for (const [materialId, acc] of byMaterial) {
    const sources: BlockSource[] = [...acc.sources.entries()]
      .map(([blockId, count]) => ({ blockId, count }))
      .sort((a, b) => b.count - a.count || a.blockId.localeCompare(b.blockId))
    const potContents = [...acc.potContents.entries()].sort((a, b) => b[1] - a[1])
    let note: string | null = null
    if (potContents.length > 0) {
      const potPart = `花盆×${acc.total}`
      const contents = potContents.map(([id, n]) => `${nameOf(NS + id)}×${n}`).join(' + ')
      note = `${potPart} + ${contents}`
    }
    out.push({
      materialId,
      sources,
      blockIds: sources.map((s) => s.blockId),
      demand: acc.total,
      potContent: potContents.length === 1 ? potContents[0][0] : potContents.length > 1 ? '*' : null,
      note
    })
  }
  out.sort((a, b) => b.demand - a.demand || a.materialId.localeCompare(b.materialId))
  return out
}

/** 盆栽材料的显示名：只有一个内容物 → "花盆（蒲公英）"，多个 → "花盆（3 种植物）"。 */
export function pottedDisplayName (potContent: string | null, nameOf: (id: string) => string): string | null {
  if (!potContent) return null
  if (potContent === '*') return '花盆（多种植物）'
  return `花盆（${nameOf(NS + potContent)}）`
}

/**
 * 给一个材料行算「显示名 + 构成备注」。
 * 普通材料：名字就是物品名，备注为空；
 * 盆栽：名字带内容物（"花盆（蒲公英）"），备注写构成（"花盆×3 + 蒲公英×3"）。
 */
export function summarizeMaterial (
  materialId: string,
  sources: BlockSource[],
  nameOf: (id: string) => string
): { nameZh: string; note: string | null } {
  const total = sources.reduce((a, s) => a + s.count, 0)
  const pots = new Map<string, number>()
  for (const s of sources) {
    const ident = identityForBlock(s.blockId)
    if (ident.potContent) pots.set(ident.potContent, (pots.get(ident.potContent) ?? 0) + s.count)
  }
  if (pots.size === 0) return { nameZh: nameOf(materialId), note: null }
  const entries = [...pots.entries()].sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0]))
  const nameZh = entries.length === 1 ? `花盆（${nameOf(NS + entries[0][0])}）` : '花盆（多种植物）'
  const note = `花盆×${total} + ${entries.map(([id, n]) => `${nameOf(NS + id)}×${n}`).join(' + ')}`
  return { nameZh, note }
}
