import Database from "better-sqlite3";
const db=new Database("F:/xiangmu/mod/web/data/checklist.db",{readonly:true});
const cur=db.prepare("SELECT id,file_name FROM project WHERE is_current=1").get();
console.log("当前项目:", cur?.id, cur?.file_name);
console.log("\n=== 认领行（谁认领了什么、入库多少）===");
for(const r of db.prepare("SELECT player_name,material_id,amount,delivered,confirmed,updated_at FROM claim WHERE project_id=? ORDER BY updated_at DESC LIMIT 12").all(cur.id))
  console.log("  %s | %s | amount=%d delivered=%d confirmed=%d | %s", r.player_name, r.material_id.replace('minecraft:',''), r.amount, r.delivered, r.confirmed, r.updated_at);
console.log("\n=== 容器台账（同一容器每材料的历史最大值）===");
for(const r of db.prepare("SELECT player_uuid,dimension,cx,cy,cz,material_id,max_count,updated_at FROM container_count ORDER BY updated_at DESC LIMIT 12").all())
  console.log("  %s @(%d,%d,%d) %s max=%d  %s", r.material_id.replace('minecraft:',''), r.cx,r.cy,r.cz, (r.dimension||'').replace('minecraft:',''), r.max_count, r.updated_at);
console.log("\n=== 同一容器有几种坐标（看是不是每次都当新容器）===");
for(const r of db.prepare("SELECT cx,cy,cz,COUNT(*) n,COUNT(DISTINCT material_id) kinds FROM container_count GROUP BY cx,cy,cz ORDER BY n DESC LIMIT 6").all())
  console.log("  (%d,%d,%d) 记录 %d 条 / %d 种材料", r.cx,r.cy,r.cz,r.n,r.kinds);
console.log("\n=== 最近 10 次 ingest 的响应 ===");
for(const r of db.prepare("SELECT client_seq,response,created_at FROM ingest_log ORDER BY created_at DESC LIMIT 10").all())
  console.log("  seq=%s %s %s", r.client_seq, r.created_at, String(r.response).slice(0,150));
db.close();
