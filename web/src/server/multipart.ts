/** 极简 multipart/form-data 解析（只处理文件上传，够用且无依赖）。 */

export interface MultipartPart {
  name: string
  filename: string | null
  data: Buffer
}

export function boundaryOf (contentType: string | undefined): string | null {
  if (!contentType) return null
  const m = /boundary=(?:"([^"]+)"|([^;]+))/i.exec(contentType)
  if (!m) return null
  return (m[1] ?? m[2] ?? '').trim()
}

export function parseMultipart (body: Buffer, contentType: string | undefined): MultipartPart[] {
  const boundary = boundaryOf(contentType)
  if (!boundary) return []
  const delim = Buffer.from(`--${boundary}`)
  const parts: MultipartPart[] = []
  let idx = body.indexOf(delim)
  while (idx !== -1) {
    const start = idx + delim.length
    if (body[start] === 0x2d && body[start + 1] === 0x2d) break // 结束分隔符
    const next = body.indexOf(delim, start)
    const end = next === -1 ? body.length : next
    let partStart = start
    if (body[partStart] === 0x0d && body[partStart + 1] === 0x0a) partStart += 2
    let partEnd = end
    if (partEnd - 2 >= partStart && body[partEnd - 2] === 0x0d && body[partEnd - 1] === 0x0a) partEnd -= 2
    const chunk = body.subarray(partStart, partEnd)
    const headerEnd = chunk.indexOf('\r\n\r\n')
    if (headerEnd !== -1) {
      const headerText = chunk.subarray(0, headerEnd).toString('utf8')
      const data = chunk.subarray(headerEnd + 4)
      const nameMatch = /name="([^"]*)"/i.exec(headerText)
      const fileMatch = /filename="([^"]*)"/i.exec(headerText)
      parts.push({
        name: nameMatch ? nameMatch[1] : '',
        filename: fileMatch ? fileMatch[1] : null,
        data: Buffer.from(data)
      })
    }
    if (next === -1) break
    idx = next
  }
  return parts
}
