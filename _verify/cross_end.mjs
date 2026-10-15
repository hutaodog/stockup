// 端到端联调（网页端 ↔ 模组语义）：完全按冻结契约走一遍真实故事线
// 用法: node cross_end.mjs [baseUrl]
import fs from 'node:fs';
import path from 'node:path';

const BASE = process.argv[2] ?? 'http://127.0.0.1:8787';
const WEB = 'F:\\xiangmu\\mod\\web';
const UUID = 'cross-end-uuid-0001';
const token = fs.existsSync(path.join(WEB, 'data', 'bridge-token.txt'))
  ? fs.readFileSync(path.join(WEB, 'data', 'bridge-token.txt'), 'utf8').trim() : '';

let pass = 0, fail = 0;
const check = (n, ok, d = '') => { ok ? pass++ : fail++; console.log(`${ok ? 'PASS' : 'FAIL'}  ${n}${d ? '  :: ' + d : ''}`); };

async function call(method, url, body) {
  const h = { 'X-Bridge-Token': token };
  let payload;
  if (body instanceof FormData) payload = body;
  else if (body) { h['Content-Type'] = 'application/json'; payload = JSON.stringify(body); }
  const r = await fetch(BASE + url, { method, headers: h, body: payload });
  const t = await r.text();
  let j = null; try { j = JSON.parse(t); } catch { }
  return { status: r.status, json: j, text: t };
}

// 发现内部端点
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
if (fs.existsSync(WEB) && !routes.length) {
  for (const f of walk(WEB)) routes.push(...((fs.readFileSync(f, 'utf8').match(/['"`]\/api\/[A-Za-z0-9_\-/:{}.]*['"`]/g) ?? []).map((s) => s.slice(1, -1))));
}
routes = [...new Set(routes)];
const importRoute = routes.find((r) => /projects?$/.test(r) && !r.includes('{') && !r.includes(':'));
const claimRoute = routes.find((r) => /claim|认领/i.test(r) && !r.includes('{') && !r.includes(':'));
console.log('端点:', { importRoute, claimRoute });
console.log('全部:', routes.join(' , '), '\n');

// 0. 握手（模组上线）
{
  const r = await call('POST', '/api/v1/handshake', { playerUuid: UUID, playerName: 'CrossEnd', mcVersion: '1.21.4', modVersion: 'verify' });
  check('握手成功', r.status === 200 && r.json?.ok === true, JSON.stringify(r.json));
}

// 1. 导入投影
const FIX = 'F:\\桌面文件2\\schematics\\仓库.litematic'; // 小、快、真实
let projectId = null;
if (importRoute) {
  const fd = new FormData();
  fd.append('file', new Blob([fs.readFileSync(FIX)]), path.basename(FIX));
  const up = await call('POST', importRoute, fd);
  projectId = up.json?.id ?? up.json?.projectId ?? up.json?.project?.id ?? null;
  check('导入 仓库.litematic（我的真值：52 种 / 5770 块）', up.status < 300, `status=${up.status} ${up.text.slice(0, 120)}`);
}

// 2. 认领：拿一条任务
let claimed = null;
if (claimRoute) {
  const r = await call('POST', claimRoute, { playerUuid: UUID, items: [{ materialId: 'minecraft:oak_planks', count: 1212 }] });
  check('认领请求成功', r.status < 300, `status=${r.status} ${r.text.slice(0, 140)}`);
}

// 3. /api/v1/tasks 应出现该任务
{
  const r = await call('GET', `/api/v1/tasks?playerUuid=${UUID}`);
  const t = r.json?.tasks ?? [];
  claimed = t.find((x) => x.materialId === 'minecraft:oak_planks') ?? t[0] ?? null;
  check('tasks 返回非空（HUD 有数据源）', t.length > 0, `tasks=${t.length}`);
  if (claimed) {
    check('任务字段完整且 need>0', claimed.need > 0 && typeof claimed.done === 'boolean', JSON.stringify(claimed).slice(0, 200));
    check('未入库前 delivered = 0', Number(claimed.delivered) === 0, `delivered=${claimed.delivered}`);
  }
}

// 4. 入库 → delivered 增加 → 双端确认
if (claimed) {
  const need = Number(claimed.need);
  const seq = Date.now() % 100000;
  const body = (count, s) => ({
    playerUuid: UUID, dimension: 'minecraft:overworld', containerPos: [3, 70, 3],
    containerType: 'minecraft:chest', clientSeq: s, items: [{ materialId: claimed.materialId, count }],
  });
  const r1 = await call('POST', '/api/v1/ingest', body(Math.floor(need / 2), seq));
  const after1 = await call('GET', `/api/v1/tasks?playerUuid=${UUID}`);
  const d1 = Number(after1.json?.tasks?.find((x) => x.materialId === claimed.materialId)?.delivered);
  check(`入库一半后 delivered = ${Math.floor(need / 2)}`, d1 === Math.floor(need / 2), `delivered=${d1}`);

  const r2 = await call('POST', '/api/v1/ingest', body(need, seq + 1));
  const after2 = await call('GET', `/api/v1/tasks?playerUuid=${UUID}`);
  const t2 = after2.json?.tasks?.find((x) => x.materialId === claimed.materialId);
  check(`补满后 delivered = ${need}（增量语义，不是叠加）`, Number(t2?.delivered) === need, `delivered=${t2?.delivered}`);
  check('箱子够数即 confirmed>0（网页已确认）', Number(t2?.confirmed) > 0, `confirmed=${t2?.confirmed}`);
  check('done 与 confirmed>=need 一致', !!t2?.done === (Number(t2?.confirmed) >= need), `done=${t2?.done} confirmed=${t2?.confirmed} need=${need}`);

  // 5. 多容器：换个箱子位置再报一份，按契约是独立实物，应累计
  const r3 = await call('POST', '/api/v1/ingest', {
    playerUuid: UUID, dimension: 'minecraft:overworld', containerPos: [9, 70, 9],
    containerType: 'minecraft:barrel', clientSeq: seq + 2, items: [{ materialId: claimed.materialId, count: need }],
  });
  const after3 = await call('GET', `/api/v1/tasks?playerUuid=${UUID}`);
  const d3 = Number(after3.json?.tasks?.find((x) => x.materialId === claimed.materialId)?.delivered);
  check('第二个容器独立计数（不同容器=不同实物，累计 2 倍）', d3 === need * 2, `delivered=${d3}`);
}

// 6. 入库账目可查（进度页数据源）
{
  const r = await call('GET', '/api/v1/tasks?playerUuid=' + UUID);
  check('tasks 可重复拉取（模组每 5 秒轮询不会 500）', r.status === 200, `status=${r.status}`);
}

console.log(`\n===== 端到端结果：${pass} 通过 / ${fail} 失败 =====`);
process.exit(fail === 0 ? 0 : 1);
