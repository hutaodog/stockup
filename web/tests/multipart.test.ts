/** multipart 解析器（上传投影用的就是它）。 */
import { describe, expect, it } from 'vitest'
import { boundaryOf, parseMultipart } from '../src/server/multipart.js'

function buildBody (boundary: string, parts: Array<{ name: string; filename?: string; content: string | Buffer }>): Buffer {
  const chunks: Buffer[] = []
  for (const p of parts) {
    const headers = [`--${boundary}`, `Content-Disposition: form-data; name="${p.name}"${p.filename ? `; filename="${p.filename}"` : ''}`]
    chunks.push(Buffer.from(headers.join('\r\n') + '\r\n\r\n', 'utf8'))
    chunks.push(Buffer.isBuffer(p.content) ? p.content : Buffer.from(p.content, 'utf8'))
    chunks.push(Buffer.from('\r\n', 'utf8'))
  }
  chunks.push(Buffer.from(`--${boundary}--\r\n`, 'utf8'))
  return Buffer.concat(chunks)
}

describe('multipart/form-data 解析', () => {
  it('从 content-type 取 boundary', () => {
    expect(boundaryOf('multipart/form-data; boundary=abc123')).toBe('abc123')
    expect(boundaryOf('multipart/form-data; boundary="q-1"')).toBe('q-1')
    expect(boundaryOf('application/json')).toBe(null)
    expect(boundaryOf(undefined)).toBe(null)
  })

  it('解析出文件字段的 name / filename / 二进制内容（含 \\r\\n 与 0x00）', () => {
    const boundary = '----test123'
    const binary = Buffer.from([0x1f, 0x8b, 0x00, 0x0d, 0x0a, 0xff, 0x7f])
    const body = buildBody(boundary, [{ name: 'file', filename: '单输出12gt.litematic', content: binary }])
    const parts = parseMultipart(body, `multipart/form-data; boundary=${boundary}`)
    expect(parts).toHaveLength(1)
    expect(parts[0].name).toBe('file')
    expect(parts[0].filename).toBe('单输出12gt.litematic')
    expect(Buffer.compare(parts[0].data, binary)).toBe(0)
  })

  it('解析多个字段（文件 + 普通表单字段）', () => {
    const boundary = 'BOUND'
    const body = buildBody(boundary, [
      { name: 'uploader', content: 'zxdnb' },
      { name: 'file', filename: 'a.litematic', content: 'hello' }
    ])
    const parts = parseMultipart(body, `multipart/form-data; boundary=${boundary}`)
    expect(parts.map((p) => p.name)).toEqual(['uploader', 'file'])
    expect(parts[0].data.toString('utf8')).toBe('zxdnb')
    expect(parts[1].data.toString('utf8')).toBe('hello')
    expect(parts[1].filename).toBe('a.litematic')
  })

  it('没有 boundary 时返回空数组，不抛异常', () => {
    expect(parseMultipart(Buffer.from('x'), 'multipart/form-data')).toEqual([])
  })
})
