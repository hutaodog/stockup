import fs from "node:fs";
import Database from "better-sqlite3";
const BASE="http://127.0.0.1:8787";
const token=fs.readFileSync("F:/xiangmu/mod/web/data/bridge-token.txt","utf8").trim();
const jar=new Map(); const ck=()=>[...jar.entries()].map(([k,v])=>`${k}=${v}`).join("; ");
function absorb(r){ for(const sc of r.headers.getSetCookie?.()??[]){ const [p]=sc.split(";"); const i=p.indexOf("="); if(i>0) jar.set(p.slice(0,i).trim(),p.slice(i+1).trim()); } }
async function req(m,u,b,extra={}){ const h={...extra}; if(jar.size) h.cookie=ck(); let pl=b; if(b&&typeof b==="object"){h["content-type"]="application/json";pl=JSON.stringify(b);} const r=await fetch(BASE+u,{method:m,headers:h,body:pl}); absorb(r); const t=await r.text(); let j=null; try{j=JSON.parse(t)}catch{} return {s:r.status,j,t,sc:r.headers.getSetCookie?.()??[]}; }
await req("GET","/api/console/session");
const mk=await req("POST","/api/console/pair/new",{});
const UUID="ttl-check-"+Date.now().toString(16);
const pr=await req("POST","/api/v1/pair",{code:mk.j.code,playerUuid:UUID,playerName:"有效期检查"},{ "X-Bridge-Token":token });
console.log("配对:",pr.s,JSON.stringify(pr.j));
const sess=await req("GET","/api/console/session");
console.log("会话:",JSON.stringify(sess.j));
console.log("Cookie:",(sess.sc[0]??"(无)").slice(0,120));
const db=new Database("F:/xiangmu/mod/web/data/checklist.db",{readonly:true});
const row=db.prepare("SELECT sid,uuid,created_at,expires_at FROM session WHERE uuid=? ORDER BY created_at DESC LIMIT 1").get(UUID);
if(row){
  const days=(Date.parse(row.expires_at)-Date.parse(row.created_at))/86400000;
  console.log("库内会话: created="+row.created_at+"  expires="+row.expires_at);
  console.log("有效期 = " + days.toFixed(1) + " 天（期望 365）");
} else console.log("没查到会话行");
db.close();
