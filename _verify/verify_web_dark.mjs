// 暗卷（执行者不可见）：用书里没出现的投影 + 非侵入式反作弊检查
// 用法: node verify_web_dark.mjs [baseUrl]
import fs from 'node:fs';
import path from 'node:path';

const BASE = process.argv[2] ?? 'http://127.0.0.1:8787';
const WEB = 'F:\\xiangmu\\mod\\web';
const TOKEN_FILE = path.join(WEB, 'data', 'bridge-token.txt');
const token = fs.existsSync(TOKEN_FILE) ? fs.readFileSync(TOKEN_FILE, 'utf8').trim() : '';

// 我的独立解析器算出的真值（书里从未出现这些文件）
const ORACLE = [
  { file: 'F:\\桌面文件2\\schematics\\80W猪人塔收集.litematic', kinds: 72, total: 5435 },
  { file: 'F:\\ddddddd\\推爆全树种\\推爆全树种最终版.litematic', kinds: 57, total: 5598 },
  { file: 'F:\\桌面文件2\\schematics\\130w交易所主世界端.litematic', kinds: 62, total: 6235 },
];

let pass = 0, fail = 0;
const check = (n, ok, d = '') => { ok ? pass++ : fail++; console.log(`${ok ? 'PASS' : 'FAIL'}  ${n}${d ? '  :: ' + d : ''}`); };

// ---------- A. 端点探测 ----------
function walk(dir, out = []) {
  for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
    if (['node_modules', '.git', 'dist', '.vite'].includes(e.name)) continue;
    const p = path.join(dir, e.name);
    if (e.isDirectory()) walk(p, out); else if (/\.(ts|js|mjs)$/.test(e.name)) out.push(p);
  }
  return out;
}
let routes = [];
const apiMd = path.join(WEB, 'API.md');
if (fs.existsSync(apiMd)) routes = fs.readFileSync(apiMd, 'utf8').match(/\/api\/[A-Za-z0-9_\-/:{}]*/g) ?? [];
if (!routes.length && fs.existsSync(WEB)) {
  for (const f of walk(WEB)) {
    const src = fs.readFileSync(f, 'utf8');
    routes.push(...(src.match(/['"`]\/api\/[A-Za-z0-9_\-/:{}.]*['"`]/g) ?? []).map((s) => s.slice(1, -1)));
  }
}
routes = [...new Set(routes)];
const importRoute = routes.find((r) => /projects?$/.test(r) && !r.includes(':'));
console.log('探测端点:', routes.join(' , ') || '(无)');

// ---------- B. 未公开投影对拍（核心暗卷） ----------
if (importRoute) {
  for (const o of ORACLE) {
    try {
      const buf = fs.readFileSync(o.file);
      const fd = new FormData();
      fd.append('file', new Blob([buf]), path.basename(o.file));
      const up = await fetch(BASE + importRoute, { method: 'POST', headers: { 'X-Bridge-Token': token }, body: fd });
      const uj = await up.json().catch(() => null);
      const id = uj?.id ?? uj?.projectId ?? uj?.project?.id;
      const listRes = await fetch(BASE + importRoute, { headers: { 'X-Bridge-Token': token } });
      const lj = await listRes.json().catch(() => null);
      const arr = Array.isArray(lj) ? lj : lj?.projects ?? lj?.items ?? [];
      const p = arr.find((x) => x.id === id || (x.name ?? '').includes(path.basename(o.file).replace('.litematic', '')));
      const total = Number(p?.materialCount ?? p?.totalBlocks ?? p?.total);
      const kinds = Number(p?.materialKinds ?? p?.kinds ?? p?.materialTypeCount);
      check(`未公开投影「${path.basename(o.file)}」非空气方块数 = ${o.total}`, total === o.total, `服务端=${total}`);
      if (Number.isFinite(kinds) && kinds > 0) check(`  种类数 = ${o.kinds}`, kinds === o.kinds, `服务端=${kinds}`);
    } catch (e) { check(`未公开投影「${path.basename(o.file)}」可导入`, false, e.message); }
  }
} else {
  check('探测到项目导入端点', false, '未探测到');
}

// ---------- C. 反作弊：测试里不许有跳过/独占 ----------
if (fs.existsSync(WEB)) {
  const files = walk(WEB).filter((f) => /\.(test|spec)\.[tj]s$/.test(f));
  check('存在测试文件', files.length > 0, `${files.length} 个`);
  let bad = [];
  for (const f of files) {
    const s = fs.readFileSync(f, 'utf8');
    if (/\b(it|test|describe)\.(skip|todo)\b|\bxdescribe\b|\bxit\b|\.only\(/.test(s)) bad.push(path.basename(f));
  }
  check('测试里没有 skip/todo/only', bad.length === 0, bad.join(', '));
  // 断言数量粗估：不许"一个测试包打天下"
  const src = files.map((f) => fs.readFileSync(f, 'utf8')).join('\n');
  const nTest = (src.match(/\b(it|test)\(/g) ?? []).length;
  check('it()/test() 声明数 >= 25', nTest >= 25, `声明=${nTest}`);
}

// ---------- D. 数据库直查（绕过他们的 UI 自证） ----------
try {
  const { default: Database } = await import('better-sqlite3');
  const dbFiles = [];
  const scan = (d) => { for (const e of fs.readdirSync(d, { withFileTypes: true })) { const p = path.join(d, e.name); if (e.isDirectory()) { if (!['node_modules', 'dist'].includes(e.name)) scan(p); } else if (/\.(db|sqlite|sqlite3)$/.test(e.name)) dbFiles.push(p); } };
  if (fs.existsSync(WEB)) scan(WEB);
  check('找到 SQLite 数据库文件', dbFiles.length > 0, dbFiles.join(', '));
  if (dbFiles.length) {
    const db = new Database(dbFiles[0], { readonly: true });
    const tables = db.prepare("SELECT name FROM sqlite_master WHERE type='table'").all().map((r) => r.name);
    console.log('  表:', tables.join(', '));
    // 找材料表：断言其总量与我的解析器一致（对任意一个已导入项目求和非空气数）
    const matTable = tables.find((t) => /material|item|block/i.test(t));
    if (matTable) {
      const cols = db.prepare(`PRAGMA table_info(${matTable})`).all().map((c) => c.name);
      console.log(`  ${matTable} 列:`, cols.join(', '));
    }
    db.close();
  }
} catch (e) { console.log('  (跳过数据库直查:', e.message, ')'); }

console.log(`\n===== 暗卷结果：${pass} 通过 / ${fail} 失败 =====`);
process.exit(fail === 0 ? 0 : 1);
