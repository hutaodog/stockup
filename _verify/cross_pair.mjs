// 跨端联调编排：网页领码 → 调模组 jar 的核心类兑换 → 校验同一浏览器会话已登录
// 用法: node cross_pair.mjs [baseUrl]
import fs from 'node:fs'
import path from 'node:path'
import { execFileSync } from 'node:child_process'

const BASE = process.argv[2] ?? 'http://127.0.0.1:8787'
const WEB = 'F:\\xiangmu\\mod\\web'
// 自动取最新的非 sources jar（版本会随修复递增，不能写死）
const LIBS = 'F:\\xiangmu\\mod\\mod\\build\\libs'
const JAR = fs.readdirSync(LIBS)
  .filter((n) => n.startsWith('stockup-') && n.endsWith('.jar') && !n.includes('sources'))
  .map((n) => path.join(LIBS, n))
  .sort((a, b) => fs.statSync(b).mtimeMs - fs.statSync(a).mtimeMs)[0]
const OUT = 'F:\\tmp\\pairtest'
const token = fs.readFileSync(path.join(WEB, 'data', 'bridge-token.txt'), 'utf8').trim()

let pass = 0, fail = 0
const check = (n, ok, d = '') => { ok ? pass++ : fail++; console.log(`${ok ? 'PASS' : 'FAIL'}  ${n}${d ? '  :: ' + d : ''}`) }

function browser () {
  const jar = new Map()
  return {
    async req (method, url, body) {
      const h = {}
      const c = [...jar.entries()].map(([k, v]) => `${k}=${v}`).join('; ')
      if (c) h.cookie = c
      let payload = body
      if (body && typeof body === 'object') { h['content-type'] = 'application/json'; payload = JSON.stringify(body) }
      const res = await fetch(BASE + url, { method, headers: h, body: payload })
      for (const sc of res.headers.getSetCookie?.() ?? []) {
        const [pair] = sc.split(';'); const i = pair.indexOf('=')
        if (i > 0) jar.set(pair.slice(0, i).trim(), pair.slice(i + 1).trim())
      }
      const text = await res.text(); let json = null
      try { json = JSON.parse(text) } catch { }
      return { status: res.status, json, text }
    }
  }
}

// 1) 准备：编译模组侧的联调程序（用它的 jar 当 classpath，真调用它的类）
fs.mkdirSync(OUT, { recursive: true })
try {
  execFileSync('javac', ['-encoding', 'UTF-8', '-cp', JAR, '-d', OUT, 'F:\\xiangmu\\mod\\_verify\\PairE2E.java'], { stdio: 'inherit' })
  check('编译联调程序（以模组 jar 为 classpath）', true)
} catch (e) {
  check('编译联调程序', false, e.message); process.exit(1)
}

// 2) 浏览器匿名会话领一个配对码
const me = browser()
const sess0 = await me.req('GET', '/api/console/session')
check('匿名会话可用（GET /api/console/session 200）', sess0.status === 200, `${sess0.status} ${sess0.text.slice(0, 80)}`)
const mk = await me.req('POST', '/api/console/pair/new', {})
const code = mk.json?.code
check('网页领到配对码', mk.status === 200 && !!code, `status=${mk.status} code=${code}`)
if (!code) process.exit(1)

// 3) 用模组 jar 的核心类去兑换
const UUID = '9f2c7d1a-4b3e-4c5d-9e8f-abcdef012345'
const NAME = '跨端联调员'
let out = ''
try {
  // 注意：Windows 上 execFileSync 默认按 GBK 解码子进程输出，Java 打的是 UTF-8 中文，必须自己转
  const buf = execFileSync('java', ['-Dfile.encoding=UTF-8', '-Dstdout.encoding=UTF-8', '-cp', `${JAR};${OUT}`, 'PairE2E', BASE, token, code, UUID, NAME])
  out = buf.toString('utf8')
} catch (e) {
  out = String(e.stdout?.toString?.('utf8') ?? '') + String(e.stderr?.toString?.('utf8') ?? '')
}
console.log('--- 模组侧输出 ---')
console.log(out.trim().split('\n').map((l) => '  ' + l).join('\n'))
console.log('------------------')

const status = Number(/PAIR_STATUS=(\d+)/.exec(out)?.[1] ?? 0)
check('模组兑换配对码 → HTTP 200', status === 200, `status=${status}`)
check('模组解析出 ok/bound', /PAIR_OK=true bound=true/.test(out), (out.match(/PAIR_OK=.*/) ?? [''])[0])
check('模组拿到的 playerName 正确', out.includes(`playerName=${NAME}`), (out.match(/playerName=\S+/) ?? [''])[0])
check('模组对错误码走 404 分支', /BAD_STATUS=404/.test(out), (out.match(/BAD_STATUS=\d+/) ?? [''])[0])

// 4) 关键：刚才那个浏览器会话应当已自动登录成该 UUID
const sess1 = await me.req('GET', '/api/console/session')
check('配对后，同一浏览器会话已登录为该玩家',
  sess1.json?.user?.uuid === UUID, JSON.stringify(sess1.json))

// 5) 登录后认领 → 模组按同一 UUID 能拉到（HUD 数据源）
const proj = await (await fetch(BASE + '/api/v1/projects')).json()
const mats = (await me.req('GET', `/api/console/projects/${proj.currentProjectId}/materials`)).json?.materials ?? []
const target = mats.find((m) => m.cap - m.taken > 3)
if (target) {
  const amount = Math.min(3, target.cap - target.taken)
  const c = await me.req('POST', '/api/console/claims', { playerUuid: UUID, playerName: NAME, items: [{ materialId: target.materialId, amount }] })
  check('登录后可认领', c.status === 200 && (c.json?.claimedTotal ?? 0) > 0, `claimedTotal=${c.json?.claimedTotal}`)
  const tasks = await (await fetch(`${BASE}/api/v1/tasks?playerUuid=${UUID}`, { headers: { 'X-Bridge-Token': token } })).json()
  check('模组按该 UUID 拉到任务（HUD 会显示）', (tasks?.tasks ?? []).length > 0, `tasks=${(tasks?.tasks ?? []).length}`)
} else {
  check('当前项目有可认领材料', false, '无 cap-taken>3 的材料')
}

console.log(`\n===== 跨端配对：${pass} 通过 / ${fail} 失败 =====`)
process.exit(fail === 0 ? 0 : 1)
