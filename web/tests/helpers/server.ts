/**
 * 测试用真服务：**起一个独立的子进程**跑 src/server/index.ts，
 * 测试全部通过真实 HTTP（fetch）打它 —— 不直接调函数。
 */
import { spawn, type ChildProcess } from 'node:child_process'
import { mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'

export interface TestServer {
  url: string
  token: string
  dataDir: string
  base: string
  stop: () => Promise<void>
  child: ChildProcess
  stdout: () => string
}

function tsxCli (): string {
  return join(process.cwd(), 'node_modules', 'tsx', 'dist', 'cli.mjs')
}

/* ————————————————— Cookie 罐 ————————————————— */

export class CookieJar {
  cookies = new Map<string, string>()

  header (): string {
    return [...this.cookies.entries()].map(([k, v]) => `${k}=${v}`).join('; ')
  }

  absorb (res: Response): void {
    const anyHeaders = res.headers as unknown as { getSetCookie?: () => string[] }
    const list = typeof anyHeaders.getSetCookie === 'function'
      ? anyHeaders.getSetCookie()
      : (res.headers.get('set-cookie') ? [res.headers.get('set-cookie') as string] : [])
    for (const raw of list) {
      const first = raw.split(';')[0]
      const i = first.indexOf('=')
      if (i < 0) continue
      const k = first.slice(0, i).trim()
      const v = first.slice(i + 1).trim()
      if (v === '') this.cookies.delete(k)
      else this.cookies.set(k, v)
    }
  }
}

export interface JsonResult {
  status: number
  body: any
  headers: Headers
}

export interface RequestOptions {
  method?: string
  body?: unknown
  token?: string | null
  headers?: Record<string, string>
}

/** 一个带独立 Cookie 罐的客户端（auth 测试要同时扮演多个身份）。 */
export class ApiClient {
  jar = new CookieJar()
  constructor (public base: string) {}

  async json (path: string, opts: RequestOptions = {}): Promise<JsonResult> {
    const headers: Record<string, string> = { ...(opts.headers ?? {}) }
    let body: BodyInit | undefined
    if (opts.body !== undefined) {
      headers['content-type'] = 'application/json'
      body = JSON.stringify(opts.body)
    }
    if (opts.token) headers['X-Bridge-Token'] = opts.token
    const cookie = this.jar.header()
    if (cookie) headers.cookie = cookie
    const res = await fetch(this.base + path, { method: opts.method ?? (body ? 'POST' : 'GET'), headers, body })
    this.jar.absorb(res)
    const text = await res.text()
    let parsed: any = null
    try {
      parsed = text ? JSON.parse(text) : null
    } catch {
      parsed = text
    }
    return { status: res.status, body: parsed, headers: res.headers }
  }

  get (path: string, opts: RequestOptions = {}): Promise<JsonResult> {
    return this.json(path, { ...opts, method: 'GET' })
  }

  post (path: string, body?: unknown, opts: RequestOptions = {}): Promise<JsonResult> {
    return this.json(path, { ...opts, method: 'POST', body: body ?? {} })
  }

  put (path: string, body?: unknown, opts: RequestOptions = {}): Promise<JsonResult> {
    return this.json(path, { ...opts, method: 'PUT', body: body ?? {} })
  }

  patch (path: string, body?: unknown, opts: RequestOptions = {}): Promise<JsonResult> {
    return this.json(path, { ...opts, method: 'PATCH', body: body ?? {} })
  }

  del (path: string, opts: RequestOptions = {}): Promise<JsonResult> {
    return this.json(path, { ...opts, method: 'DELETE' })
  }
}

/* ————————————————— 启动真服务 ————————————————— */

export async function startTestServer (env: Record<string, string> = {}, reuse?: { dataDir: string }): Promise<TestServer> {
  const dataDir = reuse?.dataDir ?? mkdtempSync(join(tmpdir(), 'dsh-web-test-'))
  const child = spawn(process.execPath, [tsxCli(), join(process.cwd(), 'src', 'server', 'index.ts')], {
    cwd: process.cwd(),
    env: {
      ...process.env,
      PORT: '0', // 交给操作系统分配空闲端口，避免并发端口冲突
      DATA_DIR: dataDir,
      DSH_WEB_NO_VITE: '1',
      ...env
    },
    stdio: ['ignore', 'pipe', 'pipe']
  })

  let stdout = ''
  let stderr = ''
  child.stdout?.on('data', (d: Buffer) => {
    stdout += d.toString('utf8')
  })
  child.stderr?.on('data', (d: Buffer) => {
    stderr += d.toString('utf8')
  })

  const base = await new Promise<string>((resolvePromise, reject) => {
    const timer = setTimeout(() => {
      reject(new Error(`服务 30 秒内没起来\nstdout:\n${stdout}\nstderr:\n${stderr}`))
    }, 30_000)
    const check = (): void => {
      // 必须等到整行（URL 后面紧跟「（监听 …）」）：stdout 分块时可能把端口号截成半截，
      // 半截端口会变成 bad port 让 fetch 直接失败。
      const m = /服务已启动 (http:\/\/127\.0\.0\.1:\d+)（/.exec(stdout)
      if (m) {
        clearTimeout(timer)
        resolvePromise(m[1])
        return
      }
      if (child.exitCode !== null) {
        clearTimeout(timer)
        reject(new Error(`服务进程退出 code=${child.exitCode}\nstdout:\n${stdout}\nstderr:\n${stderr}`))
        return
      }
      setTimeout(check, 100)
    }
    check()
  })

  const token = readFileSync(join(dataDir, 'bridge-token.txt'), 'utf8').trim()

  return {
    url: `${base}/api/health`,
    base,
    token,
    dataDir,
    stdout: () => stdout,
    child,
    stop: async () => {
      await new Promise<void>((resolvePromise) => {
        if (child.exitCode !== null) {
          resolvePromise()
          return
        }
        child.once('exit', () => resolvePromise())
        child.kill()
        setTimeout(() => {
          if (child.exitCode === null) child.kill('SIGKILL')
          resolvePromise()
        }, 3000)
      })
      try {
        if (!reuse) rmSync(dataDir, { recursive: true, force: true })
      } catch {
        /* 清理失败不影响测试结论 */
      }
    }
  }
}

/* ————————————————— 兼容旧写法的全局罐 ————————————————— */

const defaultJar = new CookieJar()

export async function jsonFetch (
  url: string,
  init?: RequestInit & { token?: string | null }
): Promise<{ status: number; body: any }> {
  const headers = new Headers(init?.headers as HeadersInit | undefined)
  if (init?.body && typeof init.body === 'string') headers.set('content-type', 'application/json')
  if (init?.token) headers.set('X-Bridge-Token', init.token)
  const cookie = defaultJar.header()
  if (cookie) headers.set('cookie', cookie)
  const res = await fetch(url, { ...init, headers })
  defaultJar.absorb(res)
  const text = await res.text()
  let body: any = null
  try {
    body = text.length > 0 ? JSON.parse(text) : null
  } catch {
    body = text
  }
  return { status: res.status, body }
}

/** 用「游戏内配对码」把全局罐登录成某个 UUID（配对码全流程）。 */
export async function loginViaPairCode (
  base: string,
  token: string,
  uuid: string,
  name: string
): Promise<{ status: number; body: any }> {
  await jsonFetch(`${base}/api/console/session`)
  const code = await jsonFetch(`${base}/api/console/pair/new`, { method: 'POST', body: '{}' })
  return jsonFetch(`${base}/api/v1/pair`, {
    method: 'POST',
    token,
    body: JSON.stringify({ code: code.body.code, playerUuid: uuid, playerName: name })
  })
}

export async function uploadProject (
  base: string,
  filePath: string,
  field = 'file'
): Promise<{ status: number; body: any }> {
  const data = readFileSync(filePath)
  const form = new FormData()
  form.append(field, new Blob([new Uint8Array(data)]), filePath.split(/[\\/]/).pop() ?? 'x.litematic')
  return jsonFetch(`${base}/api/v1/projects`, { method: 'POST', body: form })
}
