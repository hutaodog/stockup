// 定稿版解析探针：simplify + bigInt，输出材料清单与自校验结果
import fs from 'node:fs';
import zlib from 'node:zlib';
import nbt from 'prismarine-nbt';

const files = process.argv.slice(2);
const AIR = /^minecraft:(air|cave_air|void_air)$/;

for (const file of files) {
  const t0 = Date.now();
  const { parsed } = await nbt.parse(zlib.gunzipSync(fs.readFileSync(file)));
  const s = nbt.simplify(parsed, { bigInt: true });
  const md = s.Metadata || {};
  const counts = new Map();
  let volume = 0, longs = 0, badIdx = 0, regions = 0;

  for (const region of Object.values(s.Regions || {})) {
    regions++;
    const palette = region.BlockStatePalette || [];
    const states = (region.BlockStates || []).map((x) =>
      typeof x === 'bigint' ? x : (BigInt.asUintN(32, BigInt(x[0])) << 32n) | BigInt.asUintN(32, BigInt(x[1])));
    longs += states.length;
    const sz = region.Size;
    const count = Math.abs(sz.x * sz.y * sz.z);
    volume += count;
    const bits = Math.max(2, Math.ceil(Math.log2(palette.length || 1)));
    const mask = (1n << BigInt(bits)) - 1n;
    for (let i = 0; i < count; i++) {
      const bit = i * bits, li = bit >> 6, off = bit & 63;
      let v = (states[li] >> BigInt(off)) & mask;
      if (off + bits > 64 && li + 1 < states.length) v |= (states[li + 1] << BigInt(64 - off)) & mask;
      const idx = Number(v);
      if (idx >= palette.length) { badIdx++; continue; }
      const name = palette[idx]?.Name ?? 'minecraft:air';
      if (!AIR.test(name)) counts.set(name, (counts.get(name) || 0) + 1);
    }
  }

  const total = [...counts.values()].reduce((a, b) => a + b, 0);
  const ok = total === Number(md.TotalBlocks) && badIdx === 0;
  console.log('='.repeat(78));
  console.log(`文件     : ${file.split('\\').pop()}`);
  console.log(`名称/作者: ${md.Name} / ${md.Author}  |  区域 ${regions}  |  体积 ${volume}  |  long ${longs}`);
  console.log(`材料种类 : ${counts.size}  |  非空气方块 ${total}  |  元数据 TotalBlocks ${md.TotalBlocks}`);
  console.log(`越界索引 : ${badIdx}  |  自校验 ${ok ? 'PASS' : 'FAIL'}  |  耗时 ${Date.now() - t0} ms`);
  const top = [...counts.entries()].sort((a, b) => b[1] - a[1]).slice(0, 6);
  for (const [k, v] of top) {
    const boxes = Math.floor(v / 1728), rest = v % 1728, stacks = Math.floor(rest / 64), items = rest % 64;
    console.log(`   ${k.replace('minecraft:', '').padEnd(26)} ${String(v).padStart(7)}  = ${boxes}盒 ${stacks}组 ${items}个`);
  }
  const k25 = [...counts.entries()].sort((a, b) => b[1] - a[1]).slice(0, 8)
    .map(([k, v]) => `${k.replace('minecraft:', '')}=${Math.ceil(v * 1.25)}`).join(' ');
  console.log(`   ×1.25 备货量(前8): ${k25}`);
}
