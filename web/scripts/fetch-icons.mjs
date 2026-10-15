// 从本机 Minecraft 客户端 jar 里抽取方块/物品贴图 → web/public/icons/
// 用法: node scripts/fetch-icons.mjs [--jar=<客户端jar路径>]
// 说明: 贴图来自用户本机的 Minecraft 安装，仅供本地使用，不要随项目分发。
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { execFileSync } from 'node:child_process'

const here = path.dirname(fileURLToPath(import.meta.url))
const root = path.resolve(here, '..')
const outDir = path.join(root, 'public', 'icons')

function findJar () {
  const arg = process.argv.find((a) => a.startsWith('--jar='))
  if (arg) return arg.slice('--jar='.length)
  if (process.env.MC_JAR) return process.env.MC_JAR
  const roots = [
    'D:\\.minecraft\\versions',
    'F:\\.minecraft\\versions',
    path.join(process.env.APPDATA ?? '', '.minecraft', 'versions')
  ]
  const found = []
  for (const r of roots) {
    if (!r || !fs.existsSync(r)) continue
    for (const v of fs.readdirSync(r)) {
      const dir = path.join(r, v)
      if (!fs.statSync(dir).isDirectory()) continue
      for (const f of fs.readdirSync(dir)) {
        if (!f.endsWith('.jar') || f.includes('natives')) continue
        const full = path.join(dir, f)
        found.push({ file: full, version: v, size: fs.statSync(full).size, mtime: fs.statSync(full).mtimeMs })
      }
    }
  }
  if (!found.length) return null
  // 优先「版本名像 26.x / Fabric」的，其次最近修改过的（整合包的 jar 往往名字很随意）
  const score = (x) => (/^26\./.test(x.version) ? 4 : 0) + (/fabric|主版本/i.test(x.version) ? 2 : 0) + (x.mtime > Date.now() - 30 * 864e5 ? 1 : 0)
  found.sort((a, b) => score(b) - score(a) || b.mtime - a.mtime)
  const picked = found[0]
  console.error(`(在 ${found.length} 个候选里挑了 ${picked.version}；可用 --jar=<路径> 指定)`)
  return picked.file
}

const jar = findJar()
if (!jar || !fs.existsSync(jar)) {
  console.error('找不到 Minecraft 客户端 jar。用 --jar=<路径> 或设 MC_JAR 环境变量指定。')
  process.exit(1)
}
console.log('使用客户端 jar:', jar)

// 用 jar/unzip 命令列表 + 解包（Node 无内置 zip 读，走系统 jar 工具最省事）
function listEntries (jarPath) {
  const out = execFileSync('jar', ['tf', jarPath], { maxBuffer: 1 << 28 }).toString('utf8')
  return out.split(/\r?\n/).filter(Boolean)
}

let entries
try {
  entries = listEntries(jar)
} catch (e) {
  console.error('调用 `jar tf` 失败（需要 JDK 的 jar 工具在 PATH 上）:', e.message)
  process.exit(1)
}

const wanted = entries.filter((n) => /^assets\/minecraft\/textures\/(block|item)\/[^/]+\.png$/.test(n))
console.log(`jar 内 block/item 贴图: ${wanted.length} 张`)

fs.rmSync(outDir, { recursive: true, force: true })
fs.mkdirSync(path.join(outDir, 'block'), { recursive: true })
fs.mkdirSync(path.join(outDir, 'item'), { recursive: true })

// 整目录一次解包（逐个文件名传参会撞上命令行长度的上限）
const tmp = path.join(root, '.icon-tmp')
fs.rmSync(tmp, { recursive: true, force: true })
fs.mkdirSync(tmp, { recursive: true })
execFileSync('jar', ['xf', jar, 'assets/minecraft/textures/block', 'assets/minecraft/textures/item', 'assets/minecraft/textures/entity/chest'], { cwd: tmp, maxBuffer: 1 << 28 })

let copied = 0
for (const kind of ['block', 'item']) {
  const srcDir = path.join(tmp, 'assets', 'minecraft', 'textures', kind)
  if (!fs.existsSync(srcDir)) continue
  for (const f of fs.readdirSync(srcDir)) {
    if (!f.endsWith('.png')) continue
    fs.copyFileSync(path.join(srcDir, f), path.join(outDir, kind, f))
    copied++
  }
}
// 箱子类（chest / trapped_chest / ender_chest）是方块实体，贴图在 entity/chest/
const chestDir = path.join(tmp, 'assets', 'minecraft', 'textures', 'entity', 'chest')
fs.mkdirSync(path.join(outDir, 'chest'), { recursive: true })
for (const f of fs.existsSync(chestDir) ? fs.readdirSync(chestDir) : []) {
  if (!f.endsWith('.png')) continue
  fs.copyFileSync(path.join(chestDir, f), path.join(outDir, 'chest', f))
  copied++
}
fs.rmSync(tmp, { recursive: true, force: true })

const index = {
  generatedFrom: path.basename(jar),
  block: fs.readdirSync(path.join(outDir, 'block')).map((f) => f.replace(/\.png$/, '')).sort(),
  item: fs.readdirSync(path.join(outDir, 'item')).map((f) => f.replace(/\.png$/, '')).sort(),
  chest: fs.readdirSync(path.join(outDir, 'chest')).map((f) => f.replace(/\.png$/, '')).sort()
}
fs.writeFileSync(path.join(outDir, 'index.json'), JSON.stringify(index), 'utf8')

const size = (p) => fs.readdirSync(p).reduce((a, f) => a + fs.statSync(path.join(p, f)).size, 0)
console.log(`已写出 ${copied} 张 → ${outDir}`)
console.log(`  block ${index.block.length} 张 / item ${index.item.length} 张，合计 ${(size(path.join(outDir, 'block')) + size(path.join(outDir, 'item'))) / 1024 / 1024} MB`)
