import fs from 'node:fs';
import zlib from 'node:zlib';
import nbt from 'prismarine-nbt';

const file = process.argv[2];
const { parsed } = await nbt.parse(zlib.gunzipSync(fs.readFileSync(file)));

// 直接看原始 tag 结构，不做任何简化
const regionsTag = parsed.value.Regions.value;
for (const [rname, rtag] of Object.entries(regionsTag)) {
  const region = rtag.value;
  const palTag = region.BlockStatePalette;
  const list = palTag.value.value;            // 真正的数组
  console.log('区域:', rname);
  console.log('  palette NBT 声明长度:', palTag.value.length, '| 实际条目数:', list.length, '| 元素类型:', palTag.value.type);
  const sigs = list.map((e) => JSON.stringify(e.value));
  const uniq = new Set(sigs);
  console.log('  去重后条目数:', uniq.size, '=> 存在重复条目:', uniq.size !== sigs.length ? '是(说明解析有误)' : '否');
  console.log('  前 6 条:');
  for (let i = 0; i < Math.min(6, list.length); i++) console.log('   ', i, sigs[i]);
  const st = region.BlockStates;
  console.log('  BlockStates tag 类型:', st.type, '| 长度:', st.value.length, '| 首元素类型:', typeof st.value[0], JSON.stringify(st.value[0]));
}
