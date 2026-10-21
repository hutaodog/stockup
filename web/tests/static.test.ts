/**
 * 静态资源 & SPA 兜底：
 *  · 找不到的静态文件必须 **404**，绝不能返回 index.html（否则"图没显示"会被当成"地址通了"）。
 *  · SPA 兜底只给"导航请求"（无扩展名 + Accept 含 text/html 或没带 Accept）。
 *  · /api/* 的 404 依旧是 JSON。
 *
 * 跑在**静态模式**（DSH_WEB_NO_VITE=1，用 `npm run build` 产出的 dist/）。
 */
import { afterAll, beforeAll, describe, expect, it } from 'vitest'
import { readdirSync } from 'node:fs'
import { join } from 'node:path'
import { startTestServer, type TestServer } from './helpers/server.js'

let srv: TestServer

beforeAll(async () => {
  srv = await startTestServer() // helper 默认 DSH_WEB_NO_VITE=1
}, 60_000)

afterAll(async () => {
  await srv?.stop()
})

async function get (path: string, headers: Record<string, string> = {}): Promise<{ status: number; ctype: string; body: string; cache: string }> {
  const res = await fetch(`${srv.base}${path}`, { headers })
  return {
    status: res.status,
    ctype: String(res.headers.get('content-type') ?? ''),
    cache: String(res.headers.get('cache-control') ?? ''),
    body: await res.text()
  }
}

describe('静态资源缺失一律 404（不回 SPA 的 HTML）', () => {
  it('① /icons/block/不存在的.png → 404，且响应体里没有 <html', async () => {
    const r = await get('/icons/block/definitely_not_here.png')
    expect(r.status).toBe(404)
    expect(r.body.toLowerCase()).not.toContain('<html')
    expect(r.ctype).toContain('text/plain')
  })

  it('② /assets/不存在的.js → 404，且不是 HTML', async () => {
    const r = await get('/assets/nope-12345.js')
    expect(r.status).toBe(404)
    expect(r.body.toLowerCase()).not.toContain('<html')
    expect(r.ctype).toContain('text/plain')
  })

  it('带扩展名的其它缺失资源（favicon.ico / x.css / x.json / x.map）都 404', async () => {
    for (const p of ['/favicon.ico', '/x.css', '/x.json', '/x.map', '/deep/nested/thing.txt']) {
      const r = await get(p)
      expect(r.status, `${p} 应该是 404`).toBe(404)
      expect(r.body.toLowerCase(), `${p} 不该回 HTML`).not.toContain('<html')
    }
  })

  it('/icons/ 与 /assets/ 前缀下**没有扩展名**的缺失路径也 404', async () => {
    for (const p of ['/icons/nothing', '/assets/nothing']) {
      const r = await get(p)
      expect(r.status, `${p} 应该是 404`).toBe(404)
      expect(r.body.toLowerCase()).not.toContain('<html')
    }
  })
})

describe('SPA 兜底只给导航请求', () => {
  it('③ /materials（无扩展名 + Accept: text/html）→ 200 且是 HTML', async () => {
    const r = await get('/materials', { accept: 'text/html,application/xhtml+xml' })
    expect(r.status).toBe(200)
    expect(r.ctype).toContain('text/html')
    expect(r.body).toContain('id="root"')
  })

  it('GET / → 200 HTML（首页永远可用，哪怕 Accept: */*）', async () => {
    const r = await get('/', { accept: '*/*' })
    expect(r.status).toBe(200)
    expect(r.ctype).toContain('text/html')
    expect(r.body).toContain('id="root"')
  })

  it('无扩展名但 Accept 不含 text/html（fetch 的 */*）→ 404，不兜底', async () => {
    const r = await get('/materials', { accept: '*/*' })
    expect(r.status).toBe(404)
    expect(r.body.toLowerCase()).not.toContain('<html')
  })
})

describe('命中真文件时的 Content-Type / Cache-Control', () => {
  it('⑤ 存在的图标 → 200 + image/png + 长缓存', async () => {
    // 图标包是可选资源（public/icons），从里面挑一张真实存在的
    const dir = join(process.cwd(), 'public', 'icons', 'block')
    const png = readdirSync(dir).find((f) => f.endsWith('.png'))
    expect(png, 'public/icons/block 下应该有 png').toBeTruthy()
    const r = await get(`/icons/block/${png}`)
    expect(r.status).toBe(200)
    expect(r.ctype).toBe('image/png')
    expect(r.cache).toContain('max-age=86400')
  })

  it('存在的 JS/CSS 产物 → 200 + 正确 Content-Type + 短缓存', async () => {
    const html = (await get('/', { accept: 'text/html' })).body
    const js = /src="(\/assets\/[^"]+\.js)"/.exec(html)![1]
    const css = /href="(\/assets\/[^"]+\.css)"/.exec(html)![1]
    const jsRes = await get(js)
    expect(jsRes.status).toBe(200)
    expect(jsRes.ctype).toContain('javascript')
    expect(jsRes.cache).toContain('max-age=300')

    const cssRes = await get(css)
    expect(cssRes.status).toBe(200)
    expect(cssRes.ctype).toContain('css')
  })

  it('/icons/index.json（图标清单）→ 200 + application/json', async () => {
    const r = await get('/icons/index.json')
    expect(r.status).toBe(200)
    expect(r.ctype).toContain('application/json')
    expect(r.body.length).toBeGreaterThan(10)
  })
})

describe('/api 不受影响', () => {
  it('④ /api/v1/不存在 → 404 且是 JSON，不是 HTML', async () => {
    const r = await get('/api/v1/definitely-not-a-route')
    expect(r.status).toBe(404)
    expect(r.ctype).toContain('application/json')
    expect(JSON.parse(r.body).error).toBe('not_found')
  })

  it('/api/health 依旧 200 JSON', async () => {
    const r = await get('/api/health')
    expect(r.status).toBe(200)
    expect(r.ctype).toContain('application/json')
  })
})
