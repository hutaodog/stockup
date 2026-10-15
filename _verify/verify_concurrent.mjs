// 明卷第 4 条：并发认领不超领（真起服务、真打 HTTP）
// 自包含：先导入全新项目并激活，再对同一材料并发 20 发，合计远超上限
// 用法: node verify_concurrent.mjs [baseUrl] [并发数] [每发请求量]
import fs from 'node:fs';
import path from 'node:path';

const BASE = process.argv[2] ?? 'http://127.0.0.1:8787';
const N = Number(process.argv[3] ?? 20);
const PER = Number(process.argv[4] ?? 200);
const WEB = 'F:\\xiangmu\\mod\\web';
const token = fs.readFileSync(path.join(WEB, 'data', 'bridge-token.txt'), 'utf8').trim();

let pass = 0, fail = 0;
const check = (n, ok, d = '') => { ok ? pass++ : fail++; console.log(`${ok ? 'PASS' : 'FAIL'}  ${n}${d ? '  :: ' + d : ''}`); };

const cookieJar = new Map()
const cookieHeader = () => [...cookieJar.entries()].map(([k, v]) => `${k}=${v}`).join('; ')
function absorb (res) {
  for (const sc of res.headers.getSetCookie?.() ?? []) {
    const [pair] = sc.split(';'); const i = pair.indexOf('=')
    if (i > 0) cookieJar.set(pair.slice(0, i).trim(), pair.slice(i + 1).trim())
  }
}
async function req(method, url, body, raw = false) {
  const h = { 'X-Bridge-Token': token };
  if (cookieJar.size) h.cookie = cookieHeader()
  let payload = body;
  if (body && !raw && typeof body === 'object' && !(body instanceof FormData)) { h['Content-Type'] = 'application/json'; payload = JSON.stringify(body); }
  const res = await fetch(BASE + url, { method, headers: h, body: payload });
  absorb(res)
  const text = await res.text();
  let json = null; try { json = JSON.parse(text); } catch { }
  return { status: res.status, json, text };
}

/** 多用户版：控制台接口要登录，先走一次真实配对码流程拿会话 */
async function loginByPairing (uuid, name) {
  const s = await fetch(BASE + '/api/console/session', { headers: cookieJar.size ? { cookie: cookieHeader() } : {} })
  absorb(s)
  const mk = await fetch(BASE + '/api/console/pair/new', { method: 'POST', headers: { 'content-type': 'application/json', cookie: cookieHeader() }, body: '{}' })
  absorb(mk)
  const { code } = await mk.json()
  const pr = await fetch(BASE + '/api/v1/pair', { method: 'POST', headers: { 'content-type': 'application/json', 'X-Bridge-Token': token }, body: JSON.stringify({ code, playerUuid: uuid, playerName: name }) })
  absorb(pr)
  const who = await fetch(BASE + '/api/console/session', { headers: { cookie: cookieHeader() } })
  return (await who.json())?.user?.uuid === uuid
}
const CONC_UUID = 'conc-verifier-0001'
if (!(await loginByPairing(CONC_UUID, '并发验收员'))) { console.log('FAIL  控制台登录失败，无法继续'); process.exit(1) }
console.log('控制台会话：已登录（配对码）\n')

// 1. 导入一份全新项目（仓库.litematic：oak_planks 969 → cap = ceil(969*1.25) = 1212）
const FIX = 'F:\\桌面文件2\\schematics\\仓库.litematic';
const MATERIAL = 'minecraft:oak_planks';
const fd = new FormData();
fd.append('file', new Blob([fs.readFileSync(FIX)]), path.basename(FIX));
const up = await req('POST', '/api/v1/projects', fd, true);
const pid = up.json?.projectId ?? up.json?.id;
check('导入新项目成功', up.status < 300 && !!pid, `pid=${pid} materialCount=${up.json?.materialCount}`);
check('仓库.litematic materialCount = 5770（我的真值）', Number(up.json?.materialCount) === 5770, `服务端=${up.json?.materialCount}`);

// 2. 激活（导入通常已是当前项目；显式激活一次更稳）
const act = await req('POST', `/api/console/projects/${pid}/activate`, {});
check('激活项目', act.status < 300, `status=${act.status}`);

// 3. 读取该材料的备货量上限（cap）
const mats = await req('GET', `/api/console/projects/${pid}/materials`);
const list = mats.json?.materials ?? mats.json?.items ?? (Array.isArray(mats.json) ? mats.json : []);
const row = list.find((m) => (m.materialId ?? m.id) === MATERIAL);
const cap = Number(row?.cap ?? row?.prepared);
check('读到该材料的上限 cap', Number.isFinite(cap) && cap > 0, `cap=${cap} taken=${row?.taken}`);

// 4. 并发认领 N 发（合计 N*PER，必须远超 cap）
const before = Number(row?.taken ?? 0);
const remaining = cap - before;
const t0 = Date.now();
const results = await Promise.all(Array.from({ length: N }, (_, i) =>
  req('POST', '/api/v1/claims', { playerUuid: `conc-${i}`, playerName: `C${i}`, projectId: pid, items: [{ materialId: MATERIAL, amount: PER }] })
));
const ms = Date.now() - t0;

let acceptedSum = 0, rejectedCount = 0, overCap = 0, errors = 0;
for (const r of results) {
  if (r.status >= 400) { errors++; continue; }
  const acc = r.json?.accepted?.find((x) => x.materialId === MATERIAL);
  const rej = r.json?.rejected?.find((x) => x.materialId === MATERIAL);
  if (acc) acceptedSum += Number(acc.accepted ?? 0);
  if (rej) rejectedCount++;
  if (Number(acc?.accepted ?? 0) > PER) overCap++;
}
check(`并发 ${N} 发（合计请求 ${N * PER}）没有 5xx/4xx 异常`, errors === 0, `errors=${errors} 耗时=${ms}ms`);
check(`成功量之和 === 可认领余量 ${remaining}（正好抽干）`, acceptedSum === remaining, `接受合计=${acceptedSum}`);
check('没有任何一发被超额接受（单发 ≤ 请求量）', overCap === 0, `超额发数=${overCap}`);

// 5. 复查服务端账目：taken 必须 === cap，且不再可领
const after = await req('GET', `/api/console/projects/${pid}/materials`);
const list2 = after.json?.materials ?? after.json?.items ?? (Array.isArray(after.json) ? after.json : []);
const row2 = list2.find((m) => (m.materialId ?? m.id) === MATERIAL);
check('服务端 taken === cap（水池正好抽干，无超领）', Number(row2?.taken) === cap, `taken=${row2?.taken} cap=${cap}`);

const extra = await req('POST', '/api/v1/claims', { playerUuid: 'conc-extra', items: [{ materialId: MATERIAL, amount: 1 }] });
const extraAcc = extra.json?.accepted?.find((x) => x.materialId === MATERIAL)?.accepted ?? 0;
const extraRej = extra.json?.rejected?.some((x) => x.materialId === MATERIAL);
check('抽干后再领 1 个必被拒', extraAcc === 0 && !!extraRej, `accepted=${extraAcc} rejected=${JSON.stringify(extra.json?.rejected)}`);

console.log(`\n===== 并发明卷：${pass} 通过 / ${fail} 失败 =====`);
process.exit(fail === 0 ? 0 : 1);
