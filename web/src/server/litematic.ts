/**
 * .litematic 投影解析器。
 *
 * 关键实现要点（任务书给的实测口径，照做）：
 *  · gzip 解压后交给 prismarine-nbt 的 nbt.parse → nbt.simplify(parsed, { bigInt: true })
 *    （自己手写 long 转换会得到约 0.1%~2% 的错块名）
 *  · 每个 Region：bits = max(2, ceil(log2(paletteLen)))，紧凑跨 long 连续打包：
 *      bit = i*bits; li = bit>>6; off = bit&63;
 *      v = (states[li] >> off) & mask; if (off+bits > 64) v |= (states[li+1] << (64-off)) & mask
 *  · 索引顺序按体积遍历即可（只统计数量，位置无关）
 *  · 自校验哨兵：非空气方块数必须 === Metadata.TotalBlocks，且越界索引 === 0
 */
import { gunzipSync } from 'node:zlib'
import { readFileSync } from 'node:fs'
import { parse as nbtParse, simplify } from 'prismarine-nbt'

/** P2 拍板：空气 = 这三种，水等流体照算（实测 water 计入）。 */
export const AIR_IDS: ReadonlySet<string> = new Set([
  'minecraft:air',
  'minecraft:cave_air',
  'minecraft:void_air'
])

export interface MaterialCount {
  /** 方块命名空间 ID，如 minecraft:stone（P1：忽略 Properties，按方块名聚合） */
  id: string
  /** 非空气方块个数 */
  count: number
}

export interface RegionStat {
  name: string
  size: { x: number; y: number; z: number }
  volume: number
  paletteSize: number
  bits: number
  outOfRange: number
}

export interface LitematicParseResult {
  fileName: string
  name: string
  author: string
  description: string
  regionCount: number
  /** Metadata.TotalBlocks —— 哨兵期望值 */
  metadataTotalBlocks: number
  /** 我们数出来的非空气方块数 —— 必须 === metadataTotalBlocks */
  countedBlocks: number
  /** 越界调色板索引数 —— 必须 === 0 */
  outOfRange: number
  /** 全文件调色板条目总数（不去重，仅诊断用） */
  paletteEntries: number
  materials: MaterialCount[]
  kinds: number
  enclosingSize: { x: number; y: number; z: number }
  regions: RegionStat[]
  parseMs: number
}

const MASK64 = (1n << 64n) - 1n

/** prismarine-nbt 的 long 可能是 bigint / number / [hi, lo]，统一成无符号 64 位大整数。 */
export function toUnsignedBig (v: unknown): bigint {
  if (typeof v === 'bigint') return v & MASK64
  if (typeof v === 'number') return BigInt(Math.trunc(v)) & MASK64
  if (typeof v === 'string') return BigInt(v) & MASK64
  if (Array.isArray(v)) {
    if (v.length === 2) {
      // prismarine-nbt 未简化时 long = [high(int32), low(int32)]
      const hi = BigInt(Math.trunc(Number(v[0]))) & 0xffffffffn
      const lo = BigInt(Math.trunc(Number(v[1]))) & 0xffffffffn
      return ((hi << 32n) | lo) & MASK64
    }
    // 再嵌一层（少数版本会包一层 { value } 或数组）
    if (v.length === 1) return toUnsignedBig(v[0])
  }
  if (typeof v === 'object' && v !== null && 'value' in (v as Record<string, unknown>)) {
    return toUnsignedBig((v as Record<string, unknown>).value)
  }
  throw new TypeError(`无法把 ${Object.prototype.toString.call(v)} 转成 64 位整数`)
}

function toLongArray (v: unknown): bigint[] {
  if (v == null) return []
  if (ArrayBuffer.isView(v)) {
    const out: bigint[] = []
    const arr = v as unknown as ArrayLike<number | bigint>
    for (let i = 0; i < arr.length; i++) out.push(toUnsignedBig(arr[i]))
    return out
  }
  if (Array.isArray(v)) {
    // 形如 [[hi,lo],[hi,lo]...] → 每个元素是一对；形如 [bigint,...] → 每个元素就是一个 long
    const first = v[0]
    if (Array.isArray(first) || (typeof first === 'object' && first !== null)) {
      return v.map(toUnsignedBig)
    }
    return v.map(toUnsignedBig)
  }
  return [toUnsignedBig(v)]
}

/** bits = max(2, ceil(log2(paletteLen)))；paletteLen ≤ 2 时 bits 取 2。 */
export function bitsForPalette (paletteLen: number): number {
  const n = Math.max(2, paletteLen)
  return Math.max(2, Math.ceil(Math.log2(n)))
}

/** 解压：gzip 魔数则 gunzip，否则当作裸 NBT。 */
export function decompress (buf: Buffer): Buffer {
  if (buf.length >= 2 && buf[0] === 0x1f && buf[1] === 0x8b) return gunzipSync(buf)
  return buf
}

function num (v: unknown, fallback = 0): number {
  if (typeof v === 'number') return v
  if (typeof v === 'bigint') return Number(v)
  return fallback
}

export async function parseLitematicFile (filePath: string): Promise<LitematicParseResult> {
  const fileName = filePath.split(/[\\/]/).pop() ?? filePath
  return parseLitematicBuffer(readFileSync(filePath), fileName)
}

export async function parseLitematicBuffer (buf: Buffer, fileName = 'unknown.litematic'): Promise<LitematicParseResult> {
  const started = Date.now()
  const raw = decompress(buf)
  const { parsed } = await nbtParse(raw)
  // prismarine-nbt 的类型定义只声明了 1 个参数，运行时支持 { bigInt: true }（任务书给的口径）
  const simplifyFn = simplify as unknown as (data: unknown, opts?: { bigInt?: boolean }) => unknown
  const data = simplifyFn(parsed, { bigInt: true }) as Record<string, any>
  return collectResult(data, fileName, started)
}

export function collectResult (data: Record<string, any>, fileName: string, started: number): LitematicParseResult {
  const metadata = data?.Metadata ?? {}
  const regionsRaw = data?.Regions ?? {}
  const materials = new Map<string, number>()
  const regions: RegionStat[] = []
  let countedBlocks = 0
  let outOfRange = 0
  let paletteEntries = 0

  for (const regionName of Object.keys(regionsRaw)) {
    const region = regionsRaw[regionName] ?? {}
    const size = region.Size ?? {}
    const sx = Math.abs(num(size.x))
    const sy = Math.abs(num(size.y))
    const sz = Math.abs(num(size.z))
    const volume = sx * sy * sz

    const palette: any[] = Array.isArray(region.BlockStatePalette) ? region.BlockStatePalette : []
    paletteEntries += palette.length
    // 预先把调色板摊平成方块名，内循环只做数组下标
    const paletteNames: string[] = palette.map((entry: any) => String(entry?.Name ?? 'minecraft:air'))
    const bits = bitsForPalette(palette.length)
    const states = toLongArray(region.BlockStates)
    let regionOut = 0

    if (volume > 0 && palette.length > 0) {
      const mask = (1n << BigInt(bits)) - 1n
      const bitsBig = BigInt(bits)
      for (let i = 0; i < volume; i++) {
        const bit = BigInt(i) * bitsBig
        const li = Number(bit >> 6n)
        const off = Number(bit & 63n)
        let v = ((states[li] ?? 0n) >> BigInt(off)) & mask
        if (off + bits > 64) {
          const next = states[li + 1] ?? 0n
          v |= (next << BigInt(64 - off)) & mask
        }
        const idx = Number(v)
        if (idx >= paletteNames.length) {
          regionOut++
          outOfRange++
          continue
        }
        const id = paletteNames[idx]
        if (AIR_IDS.has(id)) continue
        countedBlocks++
        materials.set(id, (materials.get(id) ?? 0) + 1)
      }
    }

    regions.push({
      name: regionName,
      size: { x: sx, y: sy, z: sz },
      volume,
      paletteSize: palette.length,
      bits,
      outOfRange: regionOut
    })
  }

  const list: MaterialCount[] = [...materials.entries()]
    .map(([id, count]) => ({ id, count }))
    .sort((a, b) => b.count - a.count || a.id.localeCompare(b.id))

  const enclosing = metadata.EnclosingSize ?? {}
  return {
    fileName,
    name: String(metadata.Name ?? ''),
    author: String(metadata.Author ?? ''),
    description: String(metadata.Description ?? ''),
    regionCount: num(metadata.RegionCount, Object.keys(regionsRaw).length),
    metadataTotalBlocks: num(metadata.TotalBlocks),
    countedBlocks,
    outOfRange,
    paletteEntries,
    materials: list,
    kinds: list.length,
    enclosingSize: { x: num(enclosing.x), y: num(enclosing.y), z: num(enclosing.z) },
    regions,
    parseMs: Date.now() - started
  }
}

/** 自校验哨兵：非空气方块数 === Metadata.TotalBlocks 且越界索引 === 0。 */
export function selfCheck (r: LitematicParseResult): { ok: boolean; errors: string[] } {
  const errors: string[] = []
  if (r.countedBlocks !== r.metadataTotalBlocks) {
    errors.push(`非空气方块数 ${r.countedBlocks} !== Metadata.TotalBlocks ${r.metadataTotalBlocks}`)
  }
  if (r.outOfRange !== 0) errors.push(`越界调色板索引 ${r.outOfRange} !== 0`)
  const sum = r.materials.reduce((acc, m) => acc + m.count, 0)
  if (sum !== r.countedBlocks) errors.push(`材料计数合计 ${sum} !== 非空气方块数 ${r.countedBlocks}`)
  return { ok: errors.length === 0, errors }
}
