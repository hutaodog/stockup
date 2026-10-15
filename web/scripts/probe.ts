/**
 * 解析探针：跑第 3 节 2 的 6 个真实投影，打印实测数字（材料种数 / 非空气方块数 /
 * Metadata.TotalBlocks / 越界索引 / 耗时），并做自校验哨兵。
 *
 * 跑法：npm run probe
 */
import { parseLitematicFile, selfCheck } from '../src/server/litematic.js'

const TARGETS: Array<{ path: string; kinds: number; blocks: number }> = [
  { path: 'F:\\电影\\新年建筑群\\新年建筑群.litematic', kinds: 143, blocks: 159319 },
  { path: 'F:\\桌面文件2\\schematics\\320刷铁鸡.litematic', kinds: 21, blocks: 32156 },
  { path: 'F:\\桌面文件2\\schematics\\130w交易所地狱端.litematic', kinds: 42, blocks: 2573 },
  { path: 'F:\\ddddddd\\单输出12gt.litematic', kinds: 54, blocks: 3212 },
  { path: 'F:\\ddddddd\\烟花机\\烟花机_水下版(带外饰).litematic', kinds: 34, blocks: 3582 },
  { path: 'F:\\桌面文件2\\schematics\\仓库.litematic', kinds: 52, blocks: 5770 }
]

let allOk = true
for (const t of TARGETS) {
  try {
    const r = await parseLitematicFile(t.path)
    const chk = selfCheck(r)
    const kindsOk = r.kinds === t.kinds
    const blocksOk = r.countedBlocks === t.blocks
    const ok = chk.ok && kindsOk && blocksOk
    if (!ok) allOk = false
    console.log(
      [
        ok ? 'PASS' : 'FAIL',
        r.fileName,
        `kinds=${r.kinds}(期望${t.kinds})`,
        `counted=${r.countedBlocks}(期望${t.blocks})`,
        `meta=${r.metadataTotalBlocks}`,
        `outOfRange=${r.outOfRange}`,
        `regions=${r.regionCount}`,
        `volume=${r.regions.reduce((a, x) => a + x.volume, 0)}`,
        `bits=${r.regions.map((x) => x.bits).join('/')}`,
        `${r.parseMs}ms`,
        `size=${r.enclosingSize.x}x${r.enclosingSize.y}x${r.enclosingSize.z}`
      ].join('  ')
    )
    if (!chk.ok) console.log('      哨兵错误: ' + chk.errors.join(' | '))
    const head = r.materials.slice(0, 5).map((m) => `${m.id}=${m.count}`).join(', ')
    console.log(`      TOP5: ${head}`)
  } catch (err) {
    allOk = false
    console.log(`ERROR ${t.path}: ${(err as Error).message}`)
  }
}
console.log(allOk ? '\nALL 6 PROJECTIONS OK' : '\nSOME PROJECTIONS FAILED')
process.exitCode = allOk ? 0 : 1
