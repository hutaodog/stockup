/**
 * 内置 ID → 中文名映射 + 6 大分类（P9 / P10）。
 * 映射不全不算错：查不到的方块显示英文 ID。
 */

export const CATEGORIES = ['木材', '建筑方块', '玻璃与染色', '自然材料', '红石与功能', '其他'] as const
export type Category = (typeof CATEGORIES)[number]

const COLORS: Array<[string, string]> = [
  ['white', '白色'],
  ['orange', '橙色'],
  ['magenta', '品红色'],
  ['light_blue', '淡蓝色'],
  ['yellow', '黄色'],
  ['lime', '黄绿色'],
  ['pink', '粉红色'],
  ['gray', '灰色'],
  ['light_gray', '淡灰色'],
  ['cyan', '青色'],
  ['purple', '紫色'],
  ['blue', '蓝色'],
  ['brown', '棕色'],
  ['green', '绿色'],
  ['red', '红色'],
  ['black', '黑色']
]

const COLORED_TEMPLATES: Array<[string, string]> = [
  ['wool', '%s羊毛'],
  ['carpet', '%s地毯'],
  ['concrete', '%s混凝土'],
  ['concrete_powder', '%s混凝土粉末'],
  ['terracotta', '%s陶瓦'],
  ['glazed_terracotta', '%s带釉陶瓦'],
  ['stained_glass', '%s染色玻璃'],
  ['stained_glass_pane', '%s染色玻璃板'],
  ['shulker_box', '%s潜影盒'],
  ['banner', '%s旗帜'],
  ['bed', '%s床'],
  ['candle', '%s蜡烛'],
  ['dye', '%s染料']
]

const WOODS: Array<[string, string]> = [
  ['oak', '橡木'],
  ['spruce', '云杉'],
  ['birch', '白桦'],
  ['jungle', '丛林木'],
  ['acacia', '金合欢'],
  ['dark_oak', '深色橡木'],
  ['mangrove', '红树'],
  ['cherry', '樱花'],
  ['bamboo', '竹'],
  ['crimson', '绯红'],
  ['warped', '诡异'],
  ['pale_oak', '苍白橡木']
]

const WOOD_TEMPLATES: Array<[string, string]> = [
  ['log', '%s原木'],
  ['wood', '%s木'],
  ['planks', '%s木板'],
  ['stairs', '%s楼梯'],
  ['slab', '%s台阶'],
  ['fence', '%s栅栏'],
  ['fence_gate', '%s栅栏门'],
  ['door', '%s门'],
  ['trapdoor', '%s活板门'],
  ['sign', '%s告示牌'],
  ['hanging_sign', '%s悬挂告示牌'],
  ['button', '%s按钮'],
  ['pressure_plate', '%s压力板'],
  ['boat', '%s船'],
  ['sapling', '%s树苗'],
  ['leaves', '%s树叶'],
  ['wart_block', '%s疣块']
]

/** 基础方块（非颜色/非木材模板）映射。 */
const BASE: Record<string, string> = {
  // —— 石质 / 建筑 ——
  stone: '石头',
  cobblestone: '圆石',
  mossy_cobblestone: '苔石',
  smooth_stone: '平滑石头',
  stone_bricks: '石砖',
  mossy_stone_bricks: '苔石砖',
  cracked_stone_bricks: '裂纹石砖',
  chiseled_stone_bricks: '錾制石砖',
  stone_brick_stairs: '石砖楼梯',
  stone_brick_slab: '石砖台阶',
  stone_brick_wall: '石砖墙',
  stone_stairs: '石头楼梯',
  stone_slab: '石头台阶',
  cobblestone_stairs: '圆石楼梯',
  cobblestone_slab: '圆石台阶',
  cobblestone_wall: '圆石墙',
  mossy_cobblestone_stairs: '苔石楼梯',
  mossy_cobblestone_slab: '苔石台阶',
  mossy_cobblestone_wall: '苔石墙',
  smooth_stone_slab: '平滑石头台阶',
  smooth_stone_stairs: '平滑石头楼梯',
  andesite: '安山岩',
  polished_andesite: '磨制安山岩',
  andesite_stairs: '安山岩楼梯',
  andesite_slab: '安山岩台阶',
  andesite_wall: '安山岩墙',
  diorite: '闪长岩',
  polished_diorite: '磨制闪长岩',
  diorite_stairs: '闪长岩楼梯',
  diorite_slab: '闪长岩台阶',
  diorite_wall: '闪长岩墙',
  granite: '花岗岩',
  polished_granite: '磨制花岗岩',
  granite_stairs: '花岗岩楼梯',
  granite_slab: '花岗岩台阶',
  granite_wall: '花岗岩墙',
  deepslate: '深板岩',
  cobbled_deepslate: '深板岩圆石',
  polished_deepslate: '磨制深板岩',
  deepslate_bricks: '深板岩砖',
  deepslate_tiles: '深板岩瓦',
  chiseled_deepslate: '錾制深板岩',
  cracked_deepslate_bricks: '裂纹深板岩砖',
  cracked_deepslate_tiles: '裂纹深板岩瓦',
  cobbled_deepslate_stairs: '深板岩圆石楼梯',
  cobbled_deepslate_slab: '深板岩圆石台阶',
  cobbled_deepslate_wall: '深板岩圆石墙',
  deepslate_brick_stairs: '深板岩砖楼梯',
  deepslate_brick_slab: '深板岩砖台阶',
  deepslate_tile_stairs: '深板岩瓦楼梯',
  deepslate_tile_slab: '深板岩瓦台阶',
  tuff: '凝灰岩',
  chiseled_tuff: '錾制凝灰岩',
  polished_tuff: '磨制凝灰岩',
  tuff_bricks: '凝灰岩砖',
  calcite: '方解石',
  dripstone_block: '滴水石块',
  pointed_dripstone: '滴水石锥',
  basalt: '玄武岩',
  polished_basalt: '磨制玄武岩',
  smooth_basalt: '平滑玄武岩',
  blackstone: '黑石',
  polished_blackstone: '磨制黑石',
  polished_blackstone_bricks: '磨制黑石砖',
  blackstone_stairs: '黑石楼梯',
  blackstone_slab: '黑石台阶',
  blackstone_wall: '黑石墙',
  gilded_blackstone: '镶金黑石',
  bricks: '红砖块',
  brick_stairs: '红砖楼梯',
  brick_slab: '红砖台阶',
  brick_wall: '红砖墙',
  mud_bricks: '泥砖',
  mud_brick_stairs: '泥砖楼梯',
  mud_brick_slab: '泥砖台阶',
  packed_mud: '泥坯',
  mud: '泥巴',
  quartz_block: '石英块',
  quartz_bricks: '石英砖',
  quartz_pillar: '石英柱',
  quartz_stairs: '石英楼梯',
  quartz_slab: '石英台阶',
  smooth_quartz: '平滑石英块',
  smooth_quartz_stairs: '平滑石英楼梯',
  smooth_quartz_slab: '平滑石英台阶',
  chiseled_quartz_block: '錾制石英块',
  sandstone: '砂岩',
  smooth_sandstone: '平滑砂岩',
  cut_sandstone: '切制砂岩',
  chiseled_sandstone: '錾制砂岩',
  sandstone_stairs: '砂岩楼梯',
  sandstone_slab: '砂岩台阶',
  sandstone_wall: '砂岩墙',
  red_sandstone: '红砂岩',
  smooth_red_sandstone: '平滑红砂岩',
  cut_red_sandstone: '切制红砂岩',
  chiseled_red_sandstone: '錾制红砂岩',
  red_sandstone_stairs: '红砂岩楼梯',
  red_sandstone_slab: '红砂岩台阶',
  prismarine: '海晶石',
  prismarine_bricks: '海晶石砖',
  dark_prismarine: '暗海晶石',
  prismarine_stairs: '海晶石楼梯',
  prismarine_slab: '海晶石台阶',
  prismarine_brick_stairs: '海晶石砖楼梯',
  prismarine_brick_slab: '海晶石砖台阶',
  dark_prismarine_stairs: '暗海晶石楼梯',
  dark_prismarine_slab: '暗海晶石台阶',
  purpur_block: '紫珀块',
  purpur_pillar: '紫珀柱',
  purpur_stairs: '紫珀楼梯',
  purpur_slab: '紫珀台阶',
  end_stone: '末地石',
  end_stone_bricks: '末地石砖',
  end_stone_brick_stairs: '末地石砖楼梯',
  end_stone_brick_slab: '末地石砖台阶',
  end_stone_brick_wall: '末地石砖墙',
  nether_bricks: '下界砖块',
  nether_brick_stairs: '下界砖楼梯',
  nether_brick_slab: '下界砖台阶',
  nether_brick_fence: '下界砖栅栏',
  nether_brick_wall: '下界砖墙',
  red_nether_bricks: '红色下界砖块',
  red_nether_brick_stairs: '红色下界砖楼梯',
  red_nether_brick_slab: '红色下界砖台阶',
  red_nether_brick_wall: '红色下界砖墙',
  polished_blackstone_brick_stairs: '磨制黑石砖楼梯',
  polished_blackstone_brick_slab: '磨制黑石砖台阶',
  polished_blackstone_brick_wall: '磨制黑石砖墙',
  polished_blackstone_stairs: '磨制黑石楼梯',
  polished_blackstone_slab: '磨制黑石台阶',
  polished_blackstone_wall: '磨制黑石墙',
  polished_blackstone_pressure_plate: '磨制黑石压力板',
  copper_block: '铜块',
  cut_copper: '切制铜块',
  cut_copper_stairs: '切制铜楼梯',
  cut_copper_slab: '切制铜台阶',
  chiseled_copper: '錾制铜块',
  waxed_copper_block: '涂蜡铜块',
  oxidized_copper: '氧化铜块',
  weathered_copper: '斑驳的铜块',
  exposed_copper: '氧化的铜块',
  iron_block: '铁块',
  gold_block: '金块',
  diamond_block: '钻石块',
  netherite_block: '下界合金块',
  emerald_block: '绿宝石块',
  lapis_block: '青金石块',
  redstone_block: '红石块',
  coal_block: '煤炭块',
  raw_iron_block: '粗铁块',
  raw_gold_block: '粗金块',
  raw_copper_block: '粗铜块',
  amethyst_block: '紫水晶块',
  budding_amethyst: '紫水晶母岩',
  obsidian: '黑曜石',
  crying_obsidian: '哭泣的黑曜石',
  bedrock: '基岩',
  netherrack: '下界岩',
  soul_sand: '灵魂沙',
  soul_soil: '灵魂土',
  magma_block: '岩浆块',
  glowstone: '荧石',
  shroomlight: '菌光体',
  honey_block: '蜂蜜块',
  slime_block: '黏液块',
  honeycomb_block: '蜜脾块',
  bone_block: '骨块',
  hay_block: '干草捆',
  dried_kelp_block: '干海带块',
  sponge: '海绵',
  wet_sponge: '湿海绵',
  cobweb: '蜘蛛网',
  snow_block: '雪块',
  snow: '雪',
  powder_snow: '细雪',
  packed_ice: '浮冰',
  blue_ice: '蓝冰',
  ice: '冰',
  frosted_ice: '霜冰',
  clay: '黏土',
  gravel: '沙砾',
  sand: '沙子',
  red_sand: '红沙',
  dirt: '泥土',
  coarse_dirt: '砂土',
  rooted_dirt: '缠根泥土',
  podzol: '灰化土',
  mycelium: '菌丝体',
  grass_block: '草方块',
  farmland: '耕地',
  dirt_path: '土径',
  moss_block: '苔藓块',
  moss_carpet: '苔藓地毯',
  pale_moss_block: '苍白苔藓块',
  sculk: '幽匿块',
  sculk_vein: '幽匿脉络',
  sculk_catalyst: '幽匿催发体',
  sculk_shrieker: '幽匿尖啸体',
  sculk_sensor: '幽匿感测体',
  calibrated_sculk_sensor: '校频幽匿感测体',
  crying_obsidian_reserved: '哭泣的黑曜石',
  // —— 自然 ——
  water: '水',
  lava: '岩浆',
  vine: '藤蔓',
  lily_pad: '睡莲',
  seagrass: '海草',
  kelp: '海带',
  kelp_plant: '海带植株',
  sugar_cane: '甘蔗',
  bamboo_sapling: '竹笋',
  cactus: '仙人掌',
  dead_bush: '枯萎的灌木',
  short_grass: '矮草丛',
  tall_grass: '高草丛',
  fern: '蕨',
  large_fern: '大型蕨',
  dandelion: '蒲公英',
  poppy: '虞美人',
  blue_orchid: '兰花',
  allium: '绒球葱',
  azure_bluet: '蓝花美耳草',
  red_tulip: '红色郁金香',
  orange_tulip: '橙色郁金香',
  white_tulip: '白色郁金香',
  pink_tulip: '粉红色郁金香',
  oxeye_daisy: '滨菊',
  cornflower: '矢车菊',
  lily_of_the_valley: '铃兰',
  wither_rose: '凋灵玫瑰',
  sunflower: '向日葵',
  lilac: '丁香',
  rose_bush: '玫瑰丛',
  peony: '牡丹',
  pink_petals: '粉红色花瓣',
  torchflower: '火炬花',
  pitcher_plant: '瓶子草',
  big_dripleaf: '大型垂滴叶',
  small_dripleaf: '小型垂滴叶',
  spore_blossom: '孢子花',
  glow_lichen: '发光地衣',
  hanging_roots: '垂根',
  azalea: '杜鹃花丛',
  flowering_azalea: '盛开的杜鹃花丛',
  azalea_leaves: '杜鹃树叶',
  flowering_azalea_leaves: '盛开的杜鹃树叶',
  brown_mushroom: '棕色蘑菇',
  red_mushroom: '红色蘑菇',
  brown_mushroom_block: '棕色蘑菇方块',
  red_mushroom_block: '红色蘑菇方块',
  mushroom_stem: '蘑菇柄',
  nether_sprouts: '下界苗',
  crimson_roots: '绯红菌索',
  warped_roots: '诡异菌索',
  nether_wart: '下界疣',
  chorus_flower: '紫颂花',
  chorus_plant: '紫颂植株',
  // —— 功能 / 红石 ——
  obsidian_portal: '黑曜石门框',
  nether_portal: '下界传送门',
  end_portal: '末地传送门',
  end_portal_frame: '末地传送门框架',
  end_gateway: '末地折跃门',
  redstone_wire: '红石线',
  redstone_torch: '红石火把',
  redstone_wall_torch: '墙上的红石火把',
  redstone_lamp: '红石灯',
  redstone_repeater: '红石中继器',
  repeater: '红石中继器',
  comparator: '红石比较器',
  piston: '活塞',
  sticky_piston: '黏性活塞',
  piston_head: '活塞头',
  moving_piston: '移动的活塞',
  observer: '侦测器',
  dispenser: '发射器',
  dropper: '投掷器',
  hopper: '漏斗',
  lever: '拉杆',
  tripwire: '绊线',
  tripwire_hook: '绊线钩',
  target: '标靶',
  daylight_detector: '阳光探测器',
  note_block: '音符盒',
  jukebox: '唱片机',
  tnt: 'TNT',
  rail: '铁轨',
  powered_rail: '动力铁轨',
  detector_rail: '探测铁轨',
  activator_rail: '激活铁轨',
  chest: '箱子',
  trapped_chest: '陷阱箱',
  ender_chest: '末影箱',
  barrel: '木桶',
  furnace: '熔炉',
  blast_furnace: '高炉',
  smoker: '烟熏炉',
  crafting_table: '工作台',
  crafter: '合成器',
  anvil: '铁砧',
  chipped_anvil: '开裂的铁砧',
  damaged_anvil: '损坏的铁砧',
  beacon: '信标',
  conduit: '潮涌核心',
  ladder: '梯子',
  scaffolding: '脚手架',
  iron_bars: '铁栏杆',
  chain: '锁链',
  lantern: '灯笼',
  soul_lantern: '灵魂灯笼',
  torch: '火把',
  wall_torch: '墙上的火把',
  soul_torch: '灵魂火把',
  soul_wall_torch: '墙上的灵魂火把',
  end_rod: '末地烛',
  lightning_rod: '避雷针',
  bookshelf: '书架',
  chiseled_bookshelf: '雕纹书架',
  lectern: '讲台',
  composter: '堆肥桶',
  cauldron: '炼药锅',
  water_cauldron: '装有水的炼药锅',
  lava_cauldron: '装有岩浆的炼药锅',
  brewing_stand: '酿造台',
  enchanting_table: '附魔台',
  respawn_anchor: '重生锚',
  lodestone: '磁石',
  bell: '钟',
  campfire: '营火',
  soul_campfire: '灵魂营火',
  flower_pot: '花盆',
  item_frame: '物品展示框',
  glow_item_frame: '荧光物品展示框',
  painting: '画',
  armor_stand: '盔甲架',
  stonecutter: '切石机',
  cartography_table: '制图台',
  fletching_table: '制箭台',
  smithing_table: '锻造台',
  loom: '织布机',
  barrel_reserved: '木桶',
  grindstone: '砂轮',
  blast_furnace_reserved: '高炉',
  sea_lantern: '海晶灯',
  shroomlight_reserved: '菌光体',
  // —— 玻璃 ——
  glass: '玻璃',
  glass_pane: '玻璃板',
  tinted_glass: '深色玻璃',
  // —— 其他 ——
  air: '空气',
  cave_air: '洞穴空气',
  void_air: '虚空空气',
  structure_void: '结构空位',
  barrier: '屏障',
  light: '光源方块',
  command_block: '命令方块',
  chain_command_block: '连锁命令方块',
  repeating_command_block: '循环命令方块',
  structure_block: '结构方块',
  jigsaw: '拼图方块',
  // 生物头颅等杂物
  skeleton_skull: '骷髅头颅',
  wither_skeleton_skull: '凋灵骷髅头颅',
  zombie_head: '僵尸头颅',
  player_head: '玩家头颅',
  creeper_head: '苦力怕头颅',
  dragon_head: '龙首',
  piglin_head: '猪灵头颅',
  // 蜡烛/旗帜底
  candle: '蜡烛',
  white_candle: '白色蜡烛',
  cobbled_deepslate_reserved: '深板岩圆石'
}

/**
 * 物品形态的中文名（材料身份是 Block.asItem()，会落到这些物品上）。
 * 例：红石线 → 红石；绊线 → 线；水 → 水桶；盆栽 → 花盆。
 */
const ITEM_NAMES: Record<string, string> = {
  redstone: '红石',
  string: '线',
  water_bucket: '水桶',
  lava_bucket: '岩浆桶',
  powder_snow_bucket: '细雪桶',
  milk_bucket: '奶桶',
  cauldron: '炼药锅',
  flower_pot: '花盆',
  melon_seeds: '西瓜种子',
  pumpkin_seeds: '南瓜种子',
  wheat_seeds: '小麦种子',
  beetroot_seeds: '甜菜种子',
  carrot: '胡萝卜',
  potato: '马铃薯',
  cocoa_beans: '可可豆',
  sweet_berries: '甜浆果',
  kelp: '海带',
  seagrass: '海草',
  big_dripleaf: '大型垂滴叶',
  azalea_bush: '杜鹃花丛',
  flowering_azalea_bush: '盛开的杜鹃花丛',
  cave_vines: '洞穴藤蔓',
  twisting_vines: '缠怨藤',
  weeping_vines: '垂泪藤',
  dirt: '泥土',
  fire: '火',
  soul_fire: '灵魂火',
  bubble_column: '气泡柱',
  moving_piston: '移动的活塞',
  piston_head: '活塞头',
  end_gateway: '末地折跃门'
}
Object.assign(BASE, ITEM_NAMES)

const COLORED: Record<string, string> = {}
for (const [cKey, cZh] of COLORS) {
  for (const [suffix, tpl] of COLORED_TEMPLATES) {
    COLORED[`${cKey}_${suffix}`] = tpl.replace('%s', cZh)
  }
}

const WOOD: Record<string, string> = {}
for (const [wKey, wZh] of WOODS) {
  for (const [suffix, tpl] of WOOD_TEMPLATES) {
    WOOD[`${wKey}_${suffix}`] = tpl.replace('%s', wZh)
  }
}

// 少量特例覆盖（模板生成得不对的）
Object.assign(WOOD, {
  'oak_wood': '橡木',
  'spruce_wood': '云杉木',
  'birch_wood': '白桦木',
  'jungle_wood': '丛林木',
  'acacia_wood': '金合欢木',
  'dark_oak_wood': '深色橡木',
  'mangrove_wood': '红树木',
  'cherry_wood': '樱花木',
  'crimson_stem': '绯红菌柄',
  'warped_stem': '诡异菌柄',
  'crimson_hyphae': '绯红菌核',
  'warped_hyphae': '诡异菌核',
  'stripped_oak_log': '去皮橡木原木',
  'stripped_spruce_log': '去皮云杉原木',
  'stripped_birch_log': '去皮白桦原木',
  'stripped_jungle_log': '去皮丛林原木',
  'stripped_acacia_log': '去皮金合欢原木',
  'stripped_dark_oak_log': '去皮深色橡木原木',
  'stripped_mangrove_log': '去皮红树原木',
  'stripped_cherry_log': '去皮樱花原木',
  'stripped_crimson_stem': '去皮绯红菌柄',
  'stripped_warped_stem': '去皮诡异菌柄',
  'bamboo_block': '竹块',
  'bamboo_planks': '竹板',
  'bamboo_mosaic': '竹马赛克',
  'mangrove_roots': '红树根',
  'muddy_mangrove_roots': '沾泥的红树根'
})

const zhCache = new Map<string, string>()

/**
 * 图标库（F:\xiangmu\mod\图标库，由 scripts/sync-icons.mjs 同步到 public/icons/index.json）
 * 带的全量中文名。它覆盖全部方块/物品，所以优先级最高——否则像 amethyst_cluster、
 * shulker_box、bubble_column 这些手工表里没有的 id 会直接显示成英文 id。
 */
let libraryNames: Record<string, string> | null = null

export function loadLibraryNames (map: Record<string, string> | null): void {
  libraryNames = map && Object.keys(map).length ? map : null
  zhCache.clear()
}

/** 去掉 minecraft: 前缀。 */
export function shortId (materialId: string): string {
  return materialId.startsWith('minecraft:') ? materialId.slice('minecraft:'.length) : materialId
}

/** 中文名：图标库 → 手工表 → 规则兜底 → 英文 ID（P9）。 */
export function nameZh (materialId: string): string {
  const cached = zhCache.get(materialId)
  if (cached) return cached
  const id = shortId(materialId)
  const fromLib = libraryNames?.[id]
  let name: string | undefined = fromLib ?? BASE[id] ?? WOOD[id] ?? COLORED[id]
  if (!name) {
    // 兜底规则：染色前缀 + 已知后缀
    for (const [cKey, cZh] of COLORS) {
      if (id.startsWith(cKey + '_')) {
        const rest = id.slice(cKey.length + 1)
        const tpl = COLORED_TEMPLATES.find(([s]) => s === rest)
        if (tpl) {
          name = tpl[1].replace('%s', cZh)
          break
        }
      }
    }
  }
  const result = name ?? shortId(materialId)
  zhCache.set(materialId, result)
  return result
}

const RULES: Array<[RegExp, Category]> = [
  // 红石与功能（先判，避免按钮/压力板被木材规则误吞）
  [/redstone|_button$|_pressure_plate$|piston|observer|dispenser|dropper|hopper|repeater|comparator|_rail$|tnt|target$|daylight_detector|note_block|jukebox|lever|tripwire|chest|barrel|furnace|smoker|crafting_table|crafter|anvil|beacon|conduit|lectern|composter|cauldron|brewing_stand|enchanting_table|respawn_anchor|lodestone|bell$|campfire|flower_pot|item_frame|painting|armor_stand|stonecutter|cartography_table|fletching_table|smithing_table|loom$|grindstone|sculk|_torch$|wall_torch|lantern|chain$|lightning_rod|end_rod|ladder|scaffolding|command_block|structure_block|jigsaw|barrier|structure_void|^light$/, '红石与功能'],
  // 玻璃与染色
  [/glass|wool|carpet|concrete|terracotta|banner|_bed$|candle|^dye$|shulker_box/, '玻璃与染色'],
  // 木材
  [/_log$|_wood$|_planks$|_stem$|_hyphae$|_fence$|_fence_gate$|_door$|_trapdoor$|_sign$|bamboo|_stairs$|_slab$/, '木材'],
  // 自然材料
  [/water$|lava$|^water|^lava|dirt|grass|sand$|sandstone|gravel|clay|leaves|_leaf|snow|ice$|^ice|moss|vine|kelp|seagrass|_grass$|flower|tulip|daisy|orchid|allium|bluet|cornflower|lily|rose|peony|lilac|sunflower|sapling|mushroom|fungus|roots?$|wart|chorus|netherrack|soul_sand|soul_soil|magma|obsidian|amethyst|sponge|cactus|sugar_cane|dead_bush|fern|azalea|petal|pitcher|torchflower|dripleaf|spore_blossom|lichen|hanging_roots|glowstone|shroomlight|pumpkin|melon|hay_block|bone_block/, '自然材料'],
  // 建筑方块
  [/stone|brick|deepslate|blackstone|basalt|tuff|calcite|quartz|prismarine|purpur|concrete|copper|iron_block|gold_block|diamond_block|netherite|emerald|lapis|coal_block|_block$|_pillar$|_tiles$|andesite|diorite|granite|terracotta|mud|planks/, '建筑方块']
]

/** 分类：规则命中即返回，都不中落到「其他」（P10）。 */
export function categoryOf (materialId: string): Category {
  const id = shortId(materialId)
  if (id === 'air' || id === 'cave_air' || id === 'void_air') return '其他'
  for (const [re, cat] of RULES) {
    if (re.test(id)) return cat
  }
  return '其他'
}
