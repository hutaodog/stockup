import { useState, type ReactNode } from 'react'
import { resolveIcon } from './icons'

/** 兜底色块用的名称哈希（贴图缺失时才走这条路）。 */
function hueOf (s: string): number {
  let h = 0
  for (let i = 0; i < s.length; i++) h = (h * 31 + s.charCodeAt(i)) % 360
  return h
}

/**
 * 方块图标：优先用本机 Minecraft 客户端 jar 抽出来的**真实贴图**（与视频里一致），
 * 解析不到才退回「色块 + 中文首字」。
 */
export function BlockIcon ({ id, name, size = 40 }: { id: string; name: string; size?: number }): JSX.Element {
  const [broken, setBroken] = useState(false)
  const src = resolveIcon(id)
  if (src && !broken) {
    return (
      <img
        className="icon icon-img"
        src={src}
        alt={name}
        title={`${name}（${id}）`}
        width={size}
        height={size}
        style={{ width: size, height: size, flex: `0 0 ${size}px` }}
        onError={() => setBroken(true)}
      />
    )
  }
  const hue = hueOf(id)
  const glyph = name.replace(/^(白色|橙色|品红色|淡蓝色|黄色|黄绿色|粉红色|灰色|淡灰色|青色|紫色|蓝色|棕色|绿色|红色|黑色)/, '').slice(0, 1) || name.slice(0, 1)
  return (
    <span
      className="icon"
      title={id}
      style={{
        width: size,
        height: size,
        flex: `0 0 ${size}px`,
        background: `linear-gradient(160deg, hsl(${hue} 42% 62%), hsl(${(hue + 26) % 360} 38% 44%))`,
        fontSize: size * 0.42
      }}
    >
      {glyph}
    </span>
  )
}

export function Bar ({ percent, kind = '' }: { percent: number; kind?: '' | 'blue' | 'amber' }): JSX.Element {
  const p = Math.max(0, Math.min(100, percent))
  return (
    <div className={`bar ${kind}`}>
      <i style={{ width: `${p}%` }} />
    </div>
  )
}

export function Avatar ({ name, size = 24 }: { name: string; size?: number }): JSX.Element {
  const hue = hueOf(name)
  return (
    <span
      className="avatar"
      style={{ width: size, height: size, flex: `0 0 ${size}px`, background: `hsl(${hue} 30% 30%)`, fontSize: size * 0.5 }}
    >
      {name.slice(0, 1).toUpperCase()}
    </span>
  )
}

/* ——— 线性图标（内联 SVG，不引外部资源） ——— */
const S = { fill: 'none', stroke: 'currentColor', strokeWidth: 1.7, strokeLinecap: 'round', strokeLinejoin: 'round' } as const

export function IconCube (): JSX.Element {
  return (
    <svg viewBox="0 0 24 24" {...S}>
      <path d="M12 2.6 20.5 7v10L12 21.4 3.5 17V7z" />
      <path d="M3.5 7 12 11.6 20.5 7M12 11.6v9.8" />
    </svg>
  )
}
export function IconList (): JSX.Element {
  return (
    <svg viewBox="0 0 24 24" {...S}>
      <path d="M4 6h16M4 12h16M4 18h10" />
      <circle cx="18.5" cy="18" r="1.4" />
    </svg>
  )
}
export function IconPulse (): JSX.Element {
  return (
    <svg viewBox="0 0 24 24" {...S}>
      <path d="M3 12h4l2.5-6 4 12L16 12h5" />
    </svg>
  )
}
export function IconProject (): JSX.Element {
  return (
    <svg viewBox="0 0 24 24" {...S}>
      <rect x="3" y="4.5" width="18" height="15" rx="2" />
      <path d="M3 9h18M8 4.5v15" />
      <circle cx="14.5" cy="14" r="2.2" />
    </svg>
  )
}
export function IconUsers (): JSX.Element {
  return (
    <svg viewBox="0 0 24 24" {...S}>
      <circle cx="9" cy="8.5" r="3.2" />
      <path d="M3.5 19.5c0-3 2.5-5 5.5-5s5.5 2 5.5 5" />
      <path d="M16.5 6.2a3 3 0 0 1 0 5.6M17.5 14.8c2 .6 3.3 2.2 3.3 4.7" />
    </svg>
  )
}
export function IconGear (): JSX.Element {
  return (
    <svg viewBox="0 0 24 24" {...S}>
      <circle cx="12" cy="12" r="3.1" />
      <path d="M12 3v2.2M12 18.8V21M4.2 7.6l1.9 1.1M17.9 15.3l1.9 1.1M4.2 16.4l1.9-1.1M17.9 8.7l1.9-1.1" />
    </svg>
  )
}
export function IconSearch (): JSX.Element {
  return (
    <svg viewBox="0 0 24 24" {...S} style={{ width: 16, height: 16 }}>
      <circle cx="11" cy="11" r="6" />
      <path d="m16 16 4 4" />
    </svg>
  )
}
export function IconRefresh (): JSX.Element {
  return (
    <svg viewBox="0 0 24 24" {...S} style={{ width: 16, height: 16 }}>
      <path d="M20 11a8 8 0 1 0-2.3 6.3" />
      <path d="M20 5v6h-6" />
    </svg>
  )
}

export function Card ({ title, extra, children, bodyStyle }: { title?: ReactNode; extra?: ReactNode; children: ReactNode; bodyStyle?: React.CSSProperties }): JSX.Element {
  return (
    <div className="card">
      {title !== undefined && (
        <div className="card-head">
          <div className="card-title">{title}</div>
          <div className="spacer" />
          {extra}
        </div>
      )}
      <div style={bodyStyle}>{children}</div>
    </div>
  )
}
