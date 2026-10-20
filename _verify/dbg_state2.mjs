import Database from "better-sqlite3";
const db=new Database("F:/xiangmu/mod/web/data/checklist.db",{readonly:true});
const n=(t)=>db.prepare(`SELECT COUNT(*) c FROM ${t}`).get().c;
console.log("项目数=%d 成员数=%d 认领数=%d 会话数=%d 台账行=%d", n('project'), n('member'), n('claim'), n('session'), n('container_count'));
for(const p of db.prepare("SELECT id,file_name,total_blocks,material_kinds,is_current FROM project").all()) console.log("  项目 %d: %s (%d 块/%d 种) current=%d", p.id, p.file_name, p.total_blocks, p.material_kinds, p.is_current);
for(const m of db.prepare("SELECT uuid,name,role FROM member").all()) console.log("  成员: %s %s (%s)", m.name, m.uuid, m.role);
for(const r of db.prepare("SELECT player_name,material_id,amount,delivered,confirmed FROM claim ORDER BY id").all()) console.log("  认领: %s %s amount=%d delivered=%d confirmed=%d", r.player_name, r.material_id.replace('minecraft:',''), r.amount, r.delivered, r.confirmed);
db.close();
