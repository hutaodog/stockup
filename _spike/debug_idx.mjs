import fs from 'node:fs';
import zlib from 'node:zlib';
import nbt from 'prismarine-nbt';

const file = process.argv[2];
const uncompressed = zlib.gunzipSync(fs.readFileSync(file));
const { parsed } = await nbt.parse(uncompressed);

function plain(tag) {
  if (tag === null || tag === undefined) return tag;
  if (typeof tag !== 'object') return tag;
  if (Array.isArray(tag)) return tag.map(plain);
  if (tag.type && 'value' in tag) {
    const t = tag.type;
    if (t === 'compound' || t === 'list') return plain(tag.value);
    if (t === 'long') {
      const v = tag.value;
      if (typeof v === 'bigint') return v;
      if (Array.isArray(v)) return { hi: v[0], lo: v[1] };
      return BigInt(v);
    }
    return tag.value;
  }
  const o = {};
  for (const [k, v] of Object.entries(tag)) o[k] = plain(v);
  return o;
}

const r = plain(parsed.value);
let negHi = 0, totalLongs = 0;
const report = [];
for (const [name, region] of Object.entries(r.Regions || {})) {
  const palette = region.BlockStatePalette || [];
  const rawStates = region.BlockStates || [];
  totalLongs += rawStates.length;
  const states = rawStates.map((x) => {
    if (typeof x === 'bigint') return x;
    if (x && typeof x === 'object' && 'hi' in x) {
      if (x.hi < 0) negHi++;
      return (BigInt.asUintN(32, BigInt(x.hi)) << 32n) | BigInt.asUintN(32, BigInt(x.lo));
    }
    return BigInt(x);
  });
  const s = region.Size || {};
  const count = Number(s.x) * Number(s.y) * Number(s.z);
  const bits = Math.max(2, Math.ceil(Math.log2(palette.length || 1)));
  const mask = (1n << BigInt(bits)) - 1n;
  let maxIdx = -1, over = 0, air = 0;
  const hist = new Map();
  for (let i = 0; i < count; i++) {
    const bit = i * bits, li = bit >> 6, off = bit & 63;
    let v = (states[li] >> BigInt(off)) & mask;
    if (off + bits > 64 && li + 1 < states.length) v |= (states[li + 1] << BigInt(64 - off)) & mask;
    const idx = Number(v);
    if (idx > maxIdx) maxIdx = idx;
    if (idx >= palette.length) over++;
    const b = palette[idx];
    if (!b) continue;
    if (b.Name && b.Name.endsWith(':air')) air++;
    hist.set(b.Name, (hist.get(b.Name) || 0) + 1);
  }
  report.push({ name, paletteLen: palette.length, bits, longs: rawStates.length, count, maxIdx, over, air,
    paletteSample: palette.slice(0, 3).map((p) => p && p.Name) });
}
console.log(JSON.stringify(report, null, 1));
console.log('负数高位的 long 数:', negHi, '/', totalLongs);
console.log('最大索引是否越界:', report.some((x) => x.over > 0) ? '有越界' : '无越界');
