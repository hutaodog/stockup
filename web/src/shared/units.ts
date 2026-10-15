/**
 * 盒 / 组 / 个 换算与通用格式化。
 * P8 拍板：1 组 = 64 个，1 盒 = 27 组 = 1728 个（只影响显示，不影响存储）。
 */
export const ITEMS_PER_STACK = 64
export const STACKS_PER_BOX = 27
export const ITEMS_PER_BOX = ITEMS_PER_STACK * STACKS_PER_BOX // 1728

export interface BoxStackItem {
  box: number
  stack: number
  item: number
}

export function toBoxStackItem(n: number): BoxStackItem {
  const total = Math.max(0, Math.trunc(n))
  const box = Math.floor(total / ITEMS_PER_BOX)
  const rest = total % ITEMS_PER_BOX
  const stack = Math.floor(rest / ITEMS_PER_STACK)
  const item = rest % ITEMS_PER_STACK
  return { box, stack, item }
}

/** 1728 → "1盒"；1742 → "1盒 14个"；115 → "1组 51个"；3 → "3个" */
export function formatBoxStackItem(n: number): string {
  const { box, stack, item } = toBoxStackItem(n)
  const parts: string[] = []
  if (box > 0) parts.push(`${box}盒`)
  if (stack > 0) parts.push(`${stack}组`)
  if (item > 0 || parts.length === 0) parts.push(`${item}个`)
  return parts.join(' ')
}

/** 12345 → "12,345" */
export function formatNumber(n: number): string {
  return Math.trunc(n).toLocaleString('en-US')
}
