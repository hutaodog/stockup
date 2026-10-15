// 覆盖面检查：把**所有已导入项目**的材料全跑一遍图标解析，报告唯一 id 的覆盖率
// 用法（在 web 目录下）: npx tsx ../_verify/check_icons_all.mts
import fs from 'node:fs'

const WEB = 'F:/xiangmu/mod/web'
const manifest = JSON.parse(fs.readFileSync(`${WEB}/public/icons/index.json`, 'utf8'))

const projects = (await (await fetch('http://127.0.0.1:8787/api/v1/projects')).json()).projects ?? []
const all = new Map<string, string>()   // id → 中文名
for (const p of projects) {
  const mj = await (await fetch(`http://127.0.0.1:8787/api/console/projects/${p.id}/materials`)).json()
  for (const m of mj.materials ?? mj.items ?? []) all.set(m.materialId, m.nameZh)
}

;(globalThis as any).fetch = async () => ({ ok: true, json: async () => manifest })
const { loadIcons, resolveIcon, libraryName } = await import('file:///F:/xiangmu/mod/web/src/web/icons.ts')
await loadIcons()

let miss = 0
const rows: string[] = []
for (const [id, zh] of [...all.entries()].sort()) {
  const p = resolveIcon(id)
  const libZh = libraryName(id)
  if (!p) { miss++; rows.push(`  MISS  ${id.padEnd(32)} 服务端名=${zh}`) }
  else if (!fs.existsSync(WEB + '/public' + p)) { miss++; rows.push(`  BAD   ${id.padEnd(32)} 文件不存在 ${p}`) }
  else rows.push(`  OK    ${id.padEnd(32)} ${(libZh ?? zh ?? '').padEnd(12)} → ${p}`)
}
console.log(`已导入项目 ${projects.length} 个，唯一材料 id ${all.size} 个\n`)
console.log(rows.join('\n'))
console.log(`\n覆盖率: ${all.size - miss}/${all.size}${miss ? `  ❌ 缺 ${miss}` : '  ✅ 全部命中'}`)
