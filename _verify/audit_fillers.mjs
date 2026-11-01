import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";
const LIB = "F:\\xiangmu\\mod\\图标库\\icons";
const idx = JSON.parse(fs.readFileSync("F:\\xiangmu\\mod\\图标库\\index.json", "utf8"));
const h = (p) => crypto.createHash("sha256").update(fs.readFileSync(p)).digest("hex");
// 常见"填充贴图"（模型只有 particle 时会被取到）
const fillers = ["block/oak_planks", "block/stone", "block/dirt", "block/bedrock", "block/oak_log"];
const fillerHash = {};
for (const f of fillers) {
  const p = path.join(LIB, f + ".png");
  if (fs.existsSync(p)) fillerHash[h(p)] = f;
}
const suspicious = [];
for (const e of idx.entries) {
  const p = path.join("F:\\xiangmu\\mod\\图标库", e.icon);
  if (!fs.existsSync(p)) continue;
  const hh = h(p);
  if (fillerHash[hh]) {
    // 自身就是该贴图的（如 oak_planks 自己）不算
    if (e.id === path.basename(fillerHash[hh]).replace("block/", "")) continue;
    suspicious.push({ key: e.type + "/" + e.id, zh: e.zh, filler: fillerHash[hh] });
  }
}
console.log("仍共用填充贴图的图标:", suspicious.length);
const byFiller = {};
for (const s of suspicious) { (byFiller[s.filler] ||= []).push(s); }
for (const [f, list] of Object.entries(byFiller)) {
  console.log("\n  [" + f + "] " + list.length + " 个:");
  console.log("    " + list.slice(0, 14).map(x => x.key + "(" + x.zh + ")").join(", ") + (list.length > 14 ? " …" : ""));
}