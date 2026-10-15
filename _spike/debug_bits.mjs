import fs from 'node:fs';
import zlib from 'node:zlib';
import nbt from 'prismarine-nbt';

const file = process.argv[2];
const { parsed } = await nbt.parse(zlib.gunzipSync(fs.readFileSync(file)));

// 用简化层取数据（已验证可用）
const s = nbt.simplify(parsed, { bigInt: true });
const region = Object.values(s.Regions)[0];
const palette = region.BlockStatePalette;
const rawStates = region.BlockStates;
const states = rawStates.map((x) =>
  typeof x === 'bigint' ? x : (BigInt.asUintN(32, BigInt(x[0])) << 32n) | BigInt.asUintN(32, BigInt(x[1])));
const sz = region.Size;
const count = sz.x * sz.y * sz.z;
const bits = Math.max(2, Math.ceil(Math.log2(palette.length)));
const mask = (1n << BigInt(bits)) - 1n;

console.log('palette=', palette.length, 'bits=', bits, 'volume=', count, 'longs=', states.length,
            '理论longs=', Math.ceil((count * bits) / 64));

let badStraddle = 0, badPlain = 0, okStraddle = 0;
const badPositions = [];
for (let i = 0; i < count; i++) {
  const bit = i * bits, li = bit >> 6, off = bit & 63;
  const straddle = off + bits > 64;
  let v = (states[li] >> BigInt(off)) & mask;
  if (straddle && li + 1 < states.length) v |= (states[li + 1] << BigInt(64 - off)) & mask;
  const idx = Number(v);
  if (idx >= palette.length) {
    if (straddle) badStraddle++; else badPlain++;
    if (badPositions.length < 12) badPositions.push({ i, off, straddle, idx });
  } else if (straddle) okStraddle++;
}
console.log('越界条目: 跨long边界=', badStraddle, ' 非跨边界=', badPlain);
console.log('跨边界且合法=', okStraddle);
console.log('越界样例:', JSON.stringify(badPositions));

// 反推：如果存在一个"真 palette"长度 N，使 bits 变化，试试不同 bits 下越界数量
for (const b of [2, 4, 5, 6, 7, 8, 9, 10, 12, 16]) {
  if (b === bits) continue;
  const m2 = (1n << BigInt(b)) - 1n;
  let over = 0, air = 0;
  const needed = Math.ceil((count * b) / 64);
  if (needed > states.length) { console.log(`bits=${b}: long 数不足(${needed}>${states.length})，跳过`); continue; }
  for (let i = 0; i < count; i++) {
    const bit = i * b, li = bit >> 6, off = bit & 63;
    let v = (states[li] >> BigInt(off)) & m2;
    if (off + b > 64 && li + 1 < states.length) v |= (states[li + 1] << BigInt(64 - off)) & m2;
    const idx = Number(v);
    if (idx >= palette.length) over++;
    else if (palette[idx] && String(palette[idx].Name).endsWith(':air')) air++;
  }
  console.log(`bits=${b}: 越界=${over} 空气=${air} 非空气=${count - air}`);
}
