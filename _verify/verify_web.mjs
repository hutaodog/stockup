// 独立验收：网页端「方块清单」（明卷）
// 只承认任务书第 4 节的冻结契约；内部端点按 2026-10-14 实测的路径与入参调用。
// 用法: node verify_web.mjs [baseUrl]
import fs from 'node:fs';
import path from 'node:path';

const BASE = process.argv[2] ?? 'http://127.0.0.1:8787';
const WEB = 'F:\\xiangmu\\mod\\web';
const TOKEN_FILE = path.join(WEB, 'data', 'bridge-token.txt');

let pass = 0, fail = 0;
const check = (name, ok, detail = '') => {
  results.push({ name, ok, detail }); ok ? pass++ : fail++;
  console.log(`${ok ? 'PASS' : 'FAIL'}  ${name}${detail ? '  :: ' + detail : ''}`);
};
const results = [];

const token = fs.existsSync(TOKEN_FILE) ? fs.readFileSync(TOKEN_FILE, 'utf8').trim() : '';
console.log(`base=${BASE}  token=${token ? token.slice(0, 8) + '...' : '(缺失)'}\n`);

async function req(method, url, { body, tokenOverride, raw } = {}) {
  const h = {};
  const t = tokenOverride === undefined ? token : tokenOverride;
  if (t) h['X-Bridge-Token'] = t;
  if (typeof cookieJar !== 'undefined' && cookieJar.size) h.cookie = cookieHeader();
  let payload = body;
  if (body && !raw && typeof body === 'object' && !(body instanceof FormData)) {
    h['Content-Type'] = 'application/json';
    payload = JSON.stringify(body);
  }
  const res = await fetch(BASE + url, { method, headers: h, body: payload });
  if (typeof absorb === 'function') absorb(res);
  const text = await res.text();
  let json = null; try { json = JSON.parse(text); } catch { }
  return { status: res.status, json, text };
}

const UUID = 'verify-uuid-0001'

/** 多用户版：控制台接口需要登录会话。这里走真实配对码流程拿一个会话（与服务端实现一致的路径）。 */
const cookieJar = new Map()
function cookieHeader () { return [...cookieJar.entries()].map(([k, v]) => `${k}=${v}`).join('; ') }
function absorb (res) {
  for (const sc of res.headers.getSetCookie?.() ?? []) {
    const [pair] = sc.split(';'); const i = pair.indexOf('=')
    if (i > 0) cookieJar.set(pair.slice(0, i).trim(), pair.slice(i + 1).trim())
  }
}
async function loginByPairing () {
  const s = await fetch(BASE + '/api/console/session', { headers: cookieHeader() ? { cookie: cookieHeader() } : {} })
  absorb(s)
  const mk = await fetch(BASE + '/api/console/pair/new', { method: 'POST', headers: { 'content-type': 'application/json', cookie: cookieHeader() }, body: '{}' })
  absorb(mk)
  const { code } = await mk.json()
  const pr = await fetch(BASE + '/api/v1/pair', {
    method: 'POST',
    headers: { 'content-type': 'application/json', 'X-Bridge-Token': token },
    body: JSON.stringify({ code, playerUuid: UUID, playerName: 'Verifier' })
  })
  absorb(pr)
  const who = await fetch(BASE + '/api/console/session', { headers: { cookie: cookieHeader() } })
  const j = await who.json()
  return j?.user?.uuid === UUID
}
const loggedIn = await loginByPairing()
console.log(`控制台会话：${loggedIn ? '已登录（配对码）' : '登录失败'}\n`);

// ---------- 1. health ----------
try {
  const r = await req('GET', '/api/health');
  check('GET /api/health 返回 200 且 ok:true', r.status === 200 && r.json?.ok === true, JSON.stringify(r.json));
} catch (e) { check('health 可连通', false, e.message); }

// ---------- 2. 鉴权：错 token 必须 401 ----------
try {
  const r = await req('POST', '/api/v1/ingest', {
    tokenOverride: 'wrong-token-on-purpose',
    body: { playerUuid: UUID, dimension: 'minecraft:overworld', containerPos: [0, 64, 0], containerType: 'minecraft:barrel', clientSeq: 1, items: [{ materialId: 'minecraft:stone', count: 1 }] },
  });
  check('错 token 的 /api/v1/ingest 返回 401', r.status === 401, `status=${r.status}`);
} catch (e) { check('错 token 请求可发出', false, e.message); }

// ---------- 3. handshake ----------
try {
  const r = await req('POST', '/api/v1/handshake', { body: { playerUuid: UUID, playerName: 'Verifier', mcVersion: '26.2', modVersion: 'verify' } });
  check('POST /api/v1/handshake 200 且含 ok/bound', r.status === 200 && 'ok' in (r.json ?? {}) && 'bound' in (r.json ?? {}), JSON.stringify(r.json));
} catch (e) { check('handshake 可调用', false, e.message); }

// ---------- 4. 导入真实投影（对拍我的独立解析器真值）----------
const FIXTURE = 'F:\\ddddddd\\单输出12gt.litematic';
const ORACLE_TOTAL = 3212, ORACLE_KINDS = 54;
let projectId = null;
try {
  const fd = new FormData();
  fd.append('file', new Blob([fs.readFileSync(FIXTURE)]), path.basename(FIXTURE));
  const up = await req('POST', '/api/v1/projects', { body: fd, raw: true });
  projectId = up.json?.projectId ?? up.json?.id ?? null;
  check('导入 单输出12gt.litematic 成功', up.status < 300 && up.json?.ok === true, `status=${up.status} ${up.text.slice(0, 140)}`);
  check(`导入结果 materialCount = ${ORACLE_TOTAL}（对拍独立解析器）`, Number(up.json?.materialCount) === ORACLE_TOTAL, `服务端=${up.json?.materialCount}`);
  check(`导入结果 materialKinds = ${ORACLE_KINDS}`, Number(up.json?.materialKinds) === ORACLE_KINDS, `服务端=${up.json?.materialKinds}`);
  check('导入自校验 selfCheck.ok = true', up.json?.selfCheck?.ok === true, JSON.stringify(up.json?.selfCheck));
  // 关键：多次运行后"当前项目"可能停在别的项目上，显式激活刚导入的这个，否则认领/入库会打到别的项目
  if (projectId !== null) {
    const act = await req('POST', `/api/console/projects/${projectId}/activate`, {});
    check('激活刚导入的项目（后续认领/入库都打它）', act.status < 300, `status=${act.status}`);
  }
} catch (e) { check('导入流程可跑', false, e.message); }

// ---------- 5. 项目列表 ----------
try {
  const r = await req('GET', '/api/v1/projects');
  const arr = r.json?.projects ?? (Array.isArray(r.json) ? r.json : []);
  const p = arr.find((x) => x.id === projectId) ?? arr[0];
  check('项目列表能查到该项目且 materialCount 一致', Number(p?.materialCount) === ORACLE_TOTAL, `服务端=${p?.materialCount}`);
} catch (e) { check('项目列表可查', false, e.message); }

// ---------- 6. 认领（内部端点，实测形状）----------
const MATERIAL = 'minecraft:white_stained_glass';
const CLAIM_AMOUNT = 1000;
try {
  const r = await req('POST', '/api/v1/claims', { body: { playerUuid: UUID, playerName: 'Verifier', items: [{ materialId: MATERIAL, amount: CLAIM_AMOUNT }] } });
  const acc = r.json?.accepted?.find((x) => x.materialId === MATERIAL);
  check('认领 1000 个成功', r.status < 300 && !!acc, `status=${r.status} ${r.text.slice(0, 160)}`);
  check('认领返回值带 accepted/remaining', acc !== undefined && acc.accepted !== undefined && acc.remaining !== undefined, JSON.stringify(acc));
} catch (e) { check('认领可调用', false, e.message); }

// ---------- 7. 冻结契约 tasks：字段逐个断言 ----------
const FIELDS = ['materialId', 'nameZh', 'need', 'prepared', 'delivered', 'confirmed', 'box', 'stack', 'item', 'done'];
try {
  const r = await req('GET', `/api/v1/tasks?playerUuid=${UUID}`);
  check('GET /api/v1/tasks 返回 200', r.status === 200, `status=${r.status}`);
  check('tasks 顶层含 generatedAt / tasks', 'generatedAt' in (r.json ?? {}) && Array.isArray(r.json?.tasks), JSON.stringify(r.json)?.slice(0, 120));
  const t = r.json?.tasks?.find((x) => x.materialId === MATERIAL);
  check('认领后 tasks 里出现该材料', !!t, t ? '' : `tasks=${r.json?.tasks?.length ?? 0} 条`);
  if (t) {
    const missing = FIELDS.filter((f) => !(f in t));
    check('task 十个契约字段齐全', missing.length === 0, missing.length ? '缺: ' + missing.join(',') : JSON.stringify(t).slice(0, 200));
    check('need = 认领量', Number(t.need) === CLAIM_AMOUNT, `need=${t.need}`);
    check('入库前 delivered = 0', Number(t.delivered) === 0, `delivered=${t.delivered}`);
    const pack = Number(t.box) * 1728 + Number(t.stack) * 64 + Number(t.item);
    check('box/stack/item 换算合计 = need（1盒=27组=1728个）', pack === Number(t.need), `${t.box}盒${t.stack}组${t.item}个 = ${pack}`);
  }
} catch (e) { check('tasks 可调用', false, e.message); }

// ---------- 8. 冻结契约 ingest：增量语义 + 幂等 + 容器隔离 ----------
try {
  const mk = (count, seq, pos = [10, 64, 10]) => ({
    playerUuid: UUID, dimension: 'minecraft:overworld', containerPos: pos,
    containerType: 'minecraft:barrel', clientSeq: seq, items: [{ materialId: MATERIAL, count }],
  });
  const read = async () => {
    const r = await req('GET', `/api/v1/tasks?playerUuid=${UUID}`);
    return Number(r.json?.tasks?.find((x) => x.materialId === MATERIAL)?.delivered);
  };

  await req('POST', '/api/v1/ingest', { body: mk(64, 1001) });
  const d1 = await read();
  check('容器内 64 个 → delivered = 64', d1 === 64, `delivered=${d1}`);

  const r2 = await req('POST', '/api/v1/ingest', { body: mk(128, 1002) });
  const td = r2.json?.accepted?.find((a) => a.materialId === MATERIAL)?.totalDelivered;
  const d2 = await read();
  check('同一容器涨到 128 → delivered = 128（增量，不是 64+128）', d2 === 128, `delivered=${d2} 响应 totalDelivered=${td}`);
  check('响应体 accepted[].totalDelivered 与账目一致', Number(td) === 128, `totalDelivered=${td}`);

  await req('POST', '/api/v1/ingest', { body: mk(128, 1002) });
  const d3 = await read();
  check('同 clientSeq 重投不重复计数（幂等）', d3 === 128, `delivered=${d3}`);

  await req('POST', '/api/v1/ingest', { body: mk(128, 1003) });
  const d4 = await read();
  check('同容器内容不变再投一次，仍为 128（历史最大值口径）', d4 === 128, `delivered=${d4}`);

  await req('POST', '/api/v1/ingest', { body: mk(128, 1004, [20, 64, 20]) });
  const d5 = await read();
  check('换一个容器再报 128 → 累计 256（不同容器是不同实物，按契约各自计数）', d5 === 256, `delivered=${d5}`);
} catch (e) { check('入库流程可跑', false, e.message); }

// ---------- 9. prepare ----------
try {
  const r = await req('POST', '/api/v1/prepare', { body: { playerUuid: UUID, materialId: MATERIAL, prepared: 300 } });
  check('POST /api/v1/prepare 200', r.status === 200, `${r.status} ${r.text.slice(0, 120)}`);
  const t = await req('GET', `/api/v1/tasks?playerUuid=${UUID}`);
  const row = t.json?.tasks?.find((x) => x.materialId === MATERIAL);
  check('prepare 后 tasks 的 prepared = 300', Number(row?.prepared) === 300, `prepared=${row?.prepared}`);
  check('confirmed = min(prepared, delivered, need)（双端一致才确认）',
    Number(row?.confirmed) === Math.min(Number(row?.prepared), Number(row?.delivered), Number(row?.need)),
    `confirmed=${row?.confirmed} prepared=${row?.prepared} delivered=${row?.delivered} need=${row?.need}`);
} catch (e) { check('prepare 可调用', false, e.message); }

console.log(`\n===== 明卷结果：${pass} 通过 / ${fail} 失败 =====`);
process.exit(fail === 0 ? 0 : 1);
