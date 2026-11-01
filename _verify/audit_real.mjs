import fs from "node:fs";
import path from "node:path";
const TEX = "F:\\tmp\\texscan\\assets\\minecraft\\textures";
const idx = JSON.parse(fs.readFileSync("F:\\xiangmu\\mod\\图标库\\index.json", "utf8"));
const entries = idx.entries;
let checked = 0;
const missing = [];
for (const e of entries) {
  const raw = String(e.source || "");
  const src = raw.replace(/\s\+.*$/, "");           // 去掉 +tint#xxx / +cropFrame(...)
  let tex = null;
  let m;
  if ((m = src.match(/^(?:blockstates|items|override)→(.+)$/))) tex = m[1];
  else if ((m = src.match(/^special\/(.+)$/))) tex = m[1];
  else if (/^alias→/.test(src)) continue;            // 别名沿用源图标
  else if (/^default/.test(src)) tex = null;
  if (!tex) continue;
  checked++;
  if (!fs.existsSync(path.join(TEX, tex + ".png"))) missing.push({ key: e.type + "/" + e.id, zh: e.zh || "", tex });
}
console.log("检查条目数:", checked, " 缺失:", missing.length);
const byTex = new Map();
for (const m of missing) { if (!byTex.has(m.tex)) byTex.set(m.tex, []); byTex.get(m.tex).push(m); }
const uniq = [...byTex.keys()].sort();
console.log("去重后的缺失贴图路径:", uniq.length);
const kinds = new Map();
const kindOf = (p) => {
  if (/_inventory$/.test(p)) return "模型变体 *_inventory";
  if (/_rot_\d+$/.test(p)) return "模型变体 *_sign_rot_*";
  if (/_(inner|outer)$/.test(p)) return "楼梯内外层";
  if (/_(post|side)$/.test(p)) return "墙 post/side";
  if (/_(horizontal|vertical)$/.test(p)) return "原木横放";
  if (/_raised_/.test(p)) return "铁轨斜放";
  if (/_carpet$/.test(p)) return "地毯(应 *_wool)";
  if (/_trapdoor/.test(p)) return "活板门(应 *_trapdoor)";
  if (/_door_/.test(p)) return "门";
  if (/_(slab|stairs|wall|fence|fence_gate|button|pressure_plate)$/.test(p)) return "应基材";
  if (/(_head|_skull)$/.test(p) || p === "block/skull") return "头(应 entity/skull)";
  if (/stage|_age/.test(p)) return "作物阶段";
  if (/^entity\//.test(p)) return "实体贴图";
  return "其它";
};
for (const p of uniq) { const k = kindOf(p); kinds.set(k, (kinds.get(k) || 0) + 1); }
console.log("\n=== 归类 ===");
[...kinds.entries()].sort((a,b)=>b[1]-a[1]).forEach(([k,v]) => console.log("  " + k + " : " + v));
console.log("\n=== 其它类明细（前 40）===");
uniq.filter(p => kindOf(p) === "其它").slice(0, 40).forEach(p => console.log("  " + p));
console.log("\n=== 受影响的图标样例（每类前 3）===");
for (const [k] of [...kinds.entries()].sort((a,b)=>b[1]-a[1]).slice(0,6)) {
  const list = uniq.filter(p => kindOf(p) === k).slice(0,3);
  for (const p of list) {
    const ids = (byTex.get(p) || []).slice(0,3).map(x => x.key + "(" + x.zh + ")").join(", ");
    console.log("  [" + k + "] " + p + "  ← " + ids);
  }
}