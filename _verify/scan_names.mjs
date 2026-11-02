import fs from "node:fs";
import Database from "better-sqlite3";
const db = new Database("F:\\xiangmu\\mod\\web\\data\\checklist.db", { readonly: true });
const cur = db.prepare("SELECT id FROM project WHERE is_current=1").get();
const rows = db.prepare("SELECT material_id, demand FROM material WHERE project_id=? ORDER BY demand DESC").all(cur.id);
const idx = JSON.parse(fs.readFileSync("F:\\xiangmu\\mod\\图标库\\index.json", "utf8"));
const zh = {};
for (const e of idx.entries) if (!zh[e.id]) zh[e.id] = e.zh;
// 技术性/状态性方块的样子
const tech = /(_wire$|^tripwire$|^tripwire_hook$|wall_torch$|redstone_wall_torch$|soul_wall_torch$|^wall_|_wall_sign$|_wall_hanging_sign$|_wall_banner$|^potted_|_stage\d|_age\d|_plant$|_stem$|_head$|_foot$|_candles$|^snow_layer$|^fire$|^soul_fire$|^bubble_column$|moving_piston|piston_head|_cauldron$|water_cauldron|lava_cauldron|powder_snow_cauldron|^farmland$|^dirt_path$|_flower_pot$|^attached_|^small_dripleaf$|^big_dripleaf$|^kelp_plant$|^tall_|_top$|_bottom$)/;
const flagged = rows.map(r => {
  const id = r.material_id.replace("minecraft:", "");
  return { id, demand: r.demand, zh: zh[id] || id, tech: tech.test(id) };
});
console.log("当前项目材料:", flagged.length, " 其中像'技术性方块'的:", flagged.filter(f => f.tech).length);
console.log("\n=== 疑似技术性/状态性（应改成材料名）===");
for (const f of flagged.filter(x => x.tech)) console.log("  " + f.id.padEnd(30) + (f.zh + " ").padEnd(14) + "×" + f.demand);
console.log("\n=== 全项目材料名里含'线/墙/盆栽/阶段/茎/头'等字样的 ===");
for (const f of flagged.filter(x => /线|墙|盆栽|阶段|茎|头|脚|篝|坩埚|耕地|土径/.test(x.zh))) console.log("  " + f.id.padEnd(30) + (f.zh + " ").padEnd(20) + "×" + f.demand);
db.close();