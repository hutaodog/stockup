// 探针：无头解析 .litematic，逐方块统计，并用 Metadata.TotalBlocks 自校验
import fs from 'node:fs';
import zlib from 'node:zlib';
import nbt from 'prismarine-nbt';

const file = process.argv[2];
if (!file) { console.error('usage: node litematic_spike.mjs <file.litematic>'); process.exit(2); }

const raw = fs.readFileSync(file);
let uncompressed;
try { uncompressed = zlib.gunzipSync(raw); }
catch (e) { uncompressed = raw; }

const { parsed } = await nbt.parse(uncompressed);
const root = parsed.value;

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
      if (Array.isArray(v)) return (BigInt(v[0]) << 32n) | (BigInt(v[1]) & 0xffffffffn);
      return BigInt(v);
    }
    return tag.value;
  }
  const o = {};
  for (const [k, v] of Object.entries(tag)) o[k] = plain(v);
  return o;
}

const r = plain(root);
const md = r.Metadata || {};
console.log('数据版本:', r.MinecraftDataVersion, '| litematic Version:', r.Version);
console.log('名称:', md.Name, '| 作者:', md.Author);
console.log('包围盒:', JSON.stringify(md.EnclosingSize), '| 区域数:', md.RegionCount,
            '| TotalBlocks(元数据):', md.TotalBlocks, '| TotalVolume:', md.TotalVolume);

function unpack(states, bits, count, mode) {
  const out = new Int32Array(count);
  const mask = (1n << BigInt(bits)) - 1n;
  if (mode === 'compact') {
    for (let i = 0; i < count; i++) {
      const bit = i * bits, li = bit >> 6, off = bit & 63;
      let v = (states[li] >> BigInt(off)) & mask;
      if (off + bits > 64 && li + 1 < states.length) {
        v |= (states[li + 1] << BigInt(64 - off)) & mask;
      }
      out[i] = Number(v);
    }
  } else {
    const per = Math.floor(64 / bits);
    if (per < 1) return out;
    for (let i = 0; i < count; i++) {
      const li = Math.floor(i / per), off = (i % per) * bits;
      const w = states[li];
      out[i] = w === undefined ? 0 : Number((w >> BigInt(off)) & mask);
    }
  }
  return out;
}

const counts = new Map();
const countsPadded = new Map();
let total = 0, regionInfo = [];

for (const [name, region] of Object.entries(r.Regions || {})) {
  const palette = region.BlockStatePalette || [];
  const states = (region.BlockStates || []).map((x) => (typeof x === 'bigint' ? x : BigInt(x)));
  const s = region.Size || {};
  const count = Number(s.x) * Number(s.y) * Number(s.z);
  const bits = Math.max(2, Math.ceil(Math.log2(palette.length || 1)));
  const unpacked = unpack(states, bits, count, 'compact');
  const unpackedPadded = unpack(states, bits, count, 'padded');
  regionInfo.push({ name, size: `${s.x}x${s.y}x${s.z}`, palette: palette.length, bits, volume: count });
  for (const idx of unpacked) {
    const b = palette[idx] || { Name: 'unknown' };
    counts.set(b.Name, (counts.get(b.Name) || 0) + 1);
  }
  for (const idx of unpackedPadded) {
    const b = palette[idx] || { Name: 'unknown' };
    countsPadded.set(b.Name, (countsPadded.get(b.Name) || 0) + 1);
  }
  total += count;
}

const nonAir = (m) => [...m.entries()].filter(([k]) => k !== 'minecraft:air' && k !== 'minecraft:cave_air' && k !== 'minecraft:void_air')
  .reduce((a, [, v]) => a + v, 0);

console.log('\n区域:', JSON.stringify(regionInfo));
console.log('compact 解包 方块总量:', total, '| 非空气:', nonAir(counts));
console.log('padded  解包 非空气:', nonAir(countsPadded));
console.log('元数据 TotalBlocks:', md.TotalBlocks, '=> compact 自校验:', nonAir(counts) === Number(md.TotalBlocks) ? 'PASS' : 'FAIL');

const sorted = [...counts.entries()].filter(([k]) => !k.endsWith(':air')).sort((a, b) => b[1] - a[1]);
console.log('\n非空气方块种类数:', sorted.length);
console.log('前 12 名:');
for (const [k, v] of sorted.slice(0, 12)) {
  const stacks = Math.floor(v / 64), rest = v % 64;
  const boxes = Math.floor(stacks / 27), st2 = stacks % 27;
  console.log(`  ${k.padEnd(34)} ${String(v).padStart(7)}  = ${boxes}盒 ${st2}组 ${rest}个`);
}
