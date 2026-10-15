// 把「图标库」同步进网页端：icons/<id>.png + 供前端解析的 index.json
// 用法: node scripts/sync-icons.mjs [--lib=<图标库目录>]
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const here = path.dirname(fileURLToPath(import.meta.url))
const root = path.resolve(here, '..')
const arg = process.argv.find((a) => a.startsWith('--lib='))
const LIB = arg ? arg.slice(6) : path.resolve(root, '..', '图标库')
const SRC = path.join(LIB, 'icons')
const DST = path.join(root, 'public', 'icons')

if (!fs.existsSync(path.join(LIB, 'index.json'))) {
  console.error(`图标库不存在或不完整：${LIB}\n先在图标库目录跑 \`node build.mjs\`。`)
  process.exit(1)
}

const lib = JSON.parse(fs.readFileSync(path.join(LIB, 'index.json'), 'utf8'))
fs.rmSync(DST, { recursive: true, force: true })
fs.mkdirSync(path.join(DST, 'item'), { recursive: true })
fs.mkdirSync(path.join(DST, 'block'), { recursive: true })

const names = {}       // id → 中文名（方块/物品同名时以方块为准，材料清单里用的就是方块 id）
const have = { item: [], block: [] }
for (const e of lib.entries) {
  const from = path.join(SRC, e.type, `${e.id}.png`)
  if (!fs.existsSync(from)) continue
  fs.copyFileSync(from, path.join(DST, e.type, `${e.id}.png`))
  have[e.type].push(e.id)
  if (e.type === 'block' && e.zh) names[e.id] = e.zh
}
for (const e of lib.entries) {
  if (e.type === 'item' && e.zh && !names[e.id]) names[e.id] = e.zh
}

fs.writeFileSync(path.join(DST, 'index.json'), JSON.stringify({
  generatedAt: lib.meta?.generatedAt ?? null,
  jar: lib.meta?.jar ?? null,
  item: have.item.sort(),
  block: have.block.sort(),
  names
}), 'utf8')

const kb = (n) => `${Math.round(n / 1024)}KB`
console.log(`图标库来源: ${LIB}`)
console.log(`已同步 物品 ${have.item.length} / 方块 ${have.block.length} → ${DST}`)
console.log(`index.json ${kb(fs.statSync(path.join(DST, 'index.json')).size)}（含 ${Object.keys(names).length} 条中文名）`)
