/**
 * 方块图标解析：把 minecraft 的 materialId 映射到 public/icons 下的真实贴图。
 *
 * 贴图来自本机 Minecraft 客户端 jar（scripts/fetch-icons.mjs 抽取），与视频里的图标同源。
 * 命名并不规则（例：grass_block 实际是 grass_block_side；stone_brick_stairs 根本没有同名贴图），
 * 所以这里按「item → block → 侧面/顶面/正面/流体 → 去后缀重试 → 别名表」的顺序兜底。
 */

type Manifest = { block: string[]; item: string[]; chest?: string[]; names?: Record<string, string> }

let manifestPromise: Promise<Manifest | null> | null = null

function loadManifest (): Promise<Manifest | null> {
  if (!manifestPromise) {
    manifestPromise = fetch('/icons/index.json')
      .then((r) => (r.ok ? r.json() : null))
      .catch(() => null)
  }
  return manifestPromise
}

const blockSet = new Set<string>()
const itemSet = new Set<string>()
const chestSet = new Set<string>()
let loaded = false

/** 箱子类走方块实体贴图（block/item 目录里根本没有 chest 这张图）。 */
const CHEST_TEX: Record<string, string> = {
  chest: 'normal',
  trapped_chest: 'trapped',
  ender_chest: 'ender'
}

/** 显式别名：id → 贴图名（这些是命名差得比较远的） */
const ALIAS: Record<string, string> = {
  'stone_brick_stairs': 'stone_bricks',
  'stone_brick_slab': 'stone_bricks',
  'stone_brick_wall': 'stone_bricks',
  'mossy_stone_brick_stairs': 'mossy_stone_bricks',
  'mossy_stone_brick_slab': 'mossy_stone_bricks',
  'mossy_stone_brick_wall': 'mossy_stone_bricks',
  'stone_stairs': 'stone',
  'stone_slab': 'stone',
  'cobblestone_stairs': 'cobblestone',
  'cobblestone_slab': 'cobblestone',
  'cobblestone_wall': 'cobblestone',
  'sandstone_stairs': 'sandstone',
  'sandstone_slab': 'sandstone',
  'sandstone_wall': 'sandstone',
  'brick_stairs': 'bricks',
  'brick_slab': 'bricks',
  'brick_wall': 'bricks',
  'nether_brick_stairs': 'nether_bricks',
  'nether_brick_slab': 'nether_bricks',
  'nether_brick_fence': 'nether_bricks',
  'nether_brick_wall': 'nether_bricks',
  'quartz_stairs': 'quartz_block_side',
  'quartz_slab': 'quartz_block_side',
  'smooth_quartz_stairs': 'quartz_block_bottom',
  'smooth_quartz_slab': 'quartz_block_bottom',
  'smooth_quartz': 'quartz_block_bottom',
  'purpur_stairs': 'purpur_block',
  'purpur_slab': 'purpur_block',
  'prismarine_stairs': 'prismarine',
  'prismarine_slab': 'prismarine',
  'prismarine_brick_stairs': 'prismarine_bricks',
  'prismarine_brick_slab': 'prismarine_bricks',
  'dark_prismarine_stairs': 'dark_prismarine',
  'dark_prismarine_slab': 'dark_prismarine',
  'red_sandstone_stairs': 'red_sandstone',
  'red_sandstone_slab': 'red_sandstone',
  'red_sandstone_wall': 'red_sandstone',
  'smooth_sandstone_stairs': 'smooth_sandstone',
  'smooth_sandstone_slab': 'smooth_sandstone',
  'sticky_piston': 'piston_top_sticky',
  'piston': 'piston_top',
  'piston_head': 'piston_top',
  'redstone_wall_torch': 'redstone_torch',
  'redstone_wire': 'redstone_dust_dot',
  'tripwire': 'tripwire',
  'water': 'water_still',
  'lava': 'lava_still',
  'flowing_water': 'water_flow',
  'flowing_lava': 'lava_flow',
  'bubble_column': 'water_still',
  'oak_wall_sign': 'oak_sign',
  'spruce_wall_sign': 'spruce_sign',
  'birch_wall_sign': 'birch_sign',
  'jungle_wall_sign': 'jungle_sign',
  'acacia_wall_sign': 'acacia_sign',
  'dark_oak_wall_sign': 'dark_oak_sign',
  'mangrove_wall_sign': 'mangrove_sign',
  'cherry_wall_sign': 'cherry_sign',
  'bamboo_wall_sign': 'bamboo_sign',
  'crimson_wall_sign': 'crimson_sign',
  'warped_wall_sign': 'warped_sign',
  'wall_torch': 'torch',
  'soul_wall_torch': 'soul_torch',
  'iron_bars': 'iron_bars',
  'chain': 'chain',
  'end_portal_frame': 'end_portal_frame_top',
  'farmland': 'farmland',
  'dirt_path': 'dirt_path_top',
  'podzol': 'podzol_top',
  'mycelium': 'mycelium_top',
  'grass_block': 'grass_block_side'
}

const SUFFIX_STRIP = ['_stairs', '_slab', '_wall', '_fence_gate', '_fence', '_wall_torch', '_wall_sign', '_button', '_pressure_plate', '_door', '_trapdoor', '_carpet']

function candidates (id: string): Array<{ kind: 'item' | 'block' | 'chest'; name: string }> {
  const name = id.replace(/^minecraft:/, '')
  const out: Array<{ kind: 'item' | 'block' | 'chest'; name: string }> = []
  const push = (kind: 'item' | 'block' | 'chest', n: string) => {
    if (!out.some((o) => o.kind === kind && o.name === n)) out.push({ kind, name: n })
  }

  if (CHEST_TEX[name]) push('chest', CHEST_TEX[name])

  const variants = (n: string) => {
    push('item', n)
    push('block', n)
    for (const s of ['_side', '_top', '_front', '_still', '_outside', '_foot_up', '_head_up', '_inner']) push('block', n + s)
  }

  variants(name)
  if (ALIAS[name]) variants(ALIAS[name])
  // 去掉装饰性后缀再试（stairs/slab/wall/fence… → 基础材质）
  for (const s of SUFFIX_STRIP) {
    if (name.endsWith(s)) {
      const base = name.slice(0, -s.length)
      variants(base)
      variants(base + 's')            // brick → bricks
      variants(base + '_planks')      // oak_fence → oak_planks
      variants(base + '_block')
      if (ALIAS[base]) variants(ALIAS[base])
    }
  }
  // 末路：把 id 里的下划线逐段回退（深色橡木一类长 id）
  const parts = name.split('_')
  while (parts.length > 1) {
    parts.pop()
    variants(parts.join('_'))
  }
  return out
}

/**
 * 同步解析（需要先 await loadIcons()）；解析不到返回 null。
 *
 * 优先**按 id 直取**——图标库（F:\xiangmu\mod\图标库，由 scripts/sync-icons.mjs 同步过来）
 * 已经把全部方块/物品按 id 命名好了，所以这一条就覆盖 2700+ 项；
 * 后面那套兜底链只是给"库外"的旧数据留条活路。
 */
export function resolveIcon (id: string): string | null {
  if (!loaded) return null
  const bare = id.replace(/^minecraft:/, '')
  if (itemSet.has(bare)) return `/icons/item/${bare}.png`
  if (blockSet.has(bare)) return `/icons/block/${bare}.png`
  for (const c of candidates(id)) {
    const set = c.kind === 'item' ? itemSet : c.kind === 'chest' ? chestSet : blockSet
    if (set.has(c.name)) return `/icons/${c.kind}/${c.name}.png`
  }
  return null
}

/** 图标库里的中文名（查不到返回 null，交由调用方回退到服务端的 nameZh）。 */
export function libraryName (id: string): string | null {
  const bare = id.replace(/^minecraft:/, '')
  return namesMap[bare] ?? null
}

const namesMap: Record<string, string> = {}

/** 预载贴图清单；页面启动时调一次即可。 */
export async function loadIcons (): Promise<void> {
  const m = await loadManifest()
  if (!m) return
  for (const n of m.block) blockSet.add(n)
  for (const n of m.item) itemSet.add(n)
  for (const n of m.chest ?? []) chestSet.add(n)
  for (const [k, v] of Object.entries(m.names ?? {})) namesMap[k] = v
  loaded = true
}

export function iconsReady (): boolean {
  return loaded
}
