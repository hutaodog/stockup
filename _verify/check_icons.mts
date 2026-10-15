// 用真实 index.json 跑一遍图标解析，检查当前项目 62 种材料的映射覆盖率
// 用法（在 web 目录下）: npx tsx ../_verify/check_icons.mts
import fs from 'node:fs'

const WEB = 'F:/xiangmu/mod/web'
const manifest = JSON.parse(fs.readFileSync(`${WEB}/public/icons/index.json`, 'utf8'))

// 先用真 fetch 拿服务端数据，再打桩 fetch 供 icons.ts 读清单（否则会把 API 也劫持掉）
const list = await (await fetch('http://127.0.0.1:8787/api/v1/projects')).json()
const pid = list.currentProjectId ?? list.projects?.[0]?.id
const mj = await (await fetch(`http://127.0.0.1:8787/api/console/projects/${pid}/materials`)).json()

;(globalThis as any).fetch = async () => ({ ok: true, json: async () => manifest })

const { loadIcons, resolveIcon } = await import('file:///F:/xiangmu/mod/web/src/web/icons.ts')
await loadIcons()

const mats: Array<{ materialId: string; nameZh: string }> = mj.materials ?? mj.items ?? []

console.log(`当前项目 id=${pid}，材料 ${mats.length} 种\n`)
let miss = 0
const rows: string[] = []
for (const m of mats) {
  const p = resolveIcon(m.materialId)
  if (!p) { miss++; rows.push(`  MISS  ${m.materialId.padEnd(34)} ${m.nameZh}`) } else {
    const exists = fs.existsSync(WEB + '/public' + p)
    rows.push(`  ${exists ? 'OK  ' : 'BAD '} ${m.materialId.padEnd(34)} ${m.nameZh.padEnd(12)} → ${p}`)
    if (!exists) miss++
  }
}
console.log(rows.join('\n'))
console.log(`\n覆盖率: ${mats.length - miss}/${mats.length}${miss ? `  ❌ 有 ${miss} 条没解析到` : '  ✅ 全部解析到真实贴图'}`)
