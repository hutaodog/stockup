import { useEffect, useMemo, useState } from 'react'
import { fmt, hx, type ClaimView, type MaterialView, type ProgressData } from '../api'
import { Avatar, Bar, BlockIcon, IconSearch } from '../components'
import { CATEGORIES_ORDER } from './categories'

type SortKey = 'demand' | 'name' | 'category'

export function MaterialsPage (props: {
  data: ProgressData
  selected: string[]
  setSelected: (ids: string[]) => void
  onOpenDrawer: () => void
  refresh: () => Promise<void>
  flash: (m: string) => void
  myClaims: ClaimView[]
}): JSX.Element {
  const { data, selected, setSelected, onOpenDrawer } = props
  const [cats, setCats] = useState<string[]>([])
  const [q, setQ] = useState('')
  const [sort, setSort] = useState<SortKey>('demand')
  const [showOriginal, setShowOriginal] = useState(false)
  const [mode, setMode] = useState<'grid' | 'list'>('grid')

  useEffect(() => {
    const onKey = (e: KeyboardEvent): void => {
      if (e.key === 'Escape') setSelected([])
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [setSelected])

  const counts = useMemo(() => {
    const m = new Map<string, number>()
    for (const x of data.materials) m.set(x.category, (m.get(x.category) ?? 0) + 1)
    return m
  }, [data.materials])

  const filtered = useMemo(() => {
    let list = data.materials.filter((m) => (cats.length === 0 ? true : cats.includes(m.category)))
    const needle = q.trim().toLowerCase()
    if (needle) list = list.filter((m) => m.nameZh.toLowerCase().includes(needle) || m.materialId.toLowerCase().includes(needle))
    const sorted = [...list]
    if (sort === 'name') sorted.sort((a, b) => a.nameZh.localeCompare(b.nameZh, 'zh-CN'))
    else if (sort === 'category') sorted.sort((a, b) => a.category.localeCompare(b.category, 'zh-CN') || b.demand - a.demand)
    else sorted.sort((a, b) => b.demand - a.demand)
    return sorted
  }, [data.materials, cats, q, sort])

  const total = data.totals
  const percent = total.prepared > 0 ? Math.round((total.confirmed / total.prepared) * 1000) / 10 : 0

  const toggleCat = (c: string): void => setCats((prev) => (prev.includes(c) ? prev.filter((x) => x !== c) : [...prev, c]))
  const toggleItem = (id: string): void => setSelected(selected.includes(id) ? selected.filter((x) => x !== id) : [...selected, id])

  return (
    <div className="page">
      {/* 顶部统计条 */}
      <div className="statbar">
        <div className="stat">
          <span className="k">备货量</span>
          <span className="v num">{fmt(total.prepared)}</span>
        </div>
        <div className="stat">
          <span className="k">原始需求</span>
          <span className="v sm num muted">{fmt(total.demand)}</span>
        </div>
        <div className="stat">
          <span className="v sm num">{total.kinds}</span>
          <span className="k">种材料</span>
        </div>
        <div className="stat">
          <span className="v sm num">{CATEGORIES_ORDER.length}</span>
          <span className="k">个分类</span>
        </div>
        <div className="stat grow" style={{ flexDirection: 'column', alignItems: 'stretch', gap: 6 }}>
          <div className="row">
            <span className="k">总进度</span>
            <span className="num" style={{ fontWeight: 700 }}>
              {fmt(total.confirmed)} / {fmt(total.prepared)}
            </span>
            <div className="spacer" />
            <span className="num">{percent}%</span>
          </div>
          <Bar percent={percent} />
        </div>
        <div className="stat">
          <span className="k">已派发</span>
          <span className="v sm num">{fmt(total.taken)}</span>
        </div>
        <div className="stat">
          <span className="k">备货倍率</span>
          <span className="v sm num">×{data.project.multiplier}</span>
        </div>
      </div>

      <div className="materials-layout">
        {/* 左栏分类 */}
        <div className="card rail">
          <div className="rail-head">
            材料分类 <span className="muted num">{total.kinds}</span>
          </div>
          <div
            className={`rail-row ${cats.length === 0 ? 'on' : ''}`}
            onClick={() => setCats([])}
          >
            <span className="name">全部</span>
            <span className="cnt num">{total.kinds}</span>
          </div>
          {CATEGORIES_ORDER.map((c) => (
            <div key={c} className={`rail-row ${cats.includes(c) ? 'on' : ''}`} onClick={() => toggleCat(c)}>
              <span className="name">{c}</span>
              <span className="cnt num">{counts.get(c) ?? 0}</span>
              <input type="checkbox" checked={cats.includes(c)} onChange={() => toggleCat(c)} onClick={(e) => e.stopPropagation()} />
            </div>
          ))}
        </div>

        <div>
          {/* 工具栏 */}
          <div className="toolbar">
            <span className="muted">
              已选 <b className="num">{selected.length}</b> 项 | 当前 <b className="num">{filtered.length}</b> 项
            </span>
            <span className="row" style={{ position: 'relative' }}>
              <span style={{ position: 'absolute', left: 9, color: 'var(--muted-2)', display: 'inline-flex' }}>
                <IconSearch />
              </span>
              <input
                className="input"
                style={{ paddingLeft: 30 }}
                placeholder="搜索材料或物品 ID"
                value={q}
                onChange={(e) => setQ(e.target.value)}
              />
            </span>
            <select className="input" style={{ minWidth: 130 }} value={sort} onChange={(e) => setSort(e.target.value as SortKey)}>
              <option value="demand">按需求排序</option>
              <option value="name">按名称排序</option>
              <option value="category">按分类排序</option>
            </select>
            <span className="muted small">当前显示 倍率后备货量 ×{data.project.multiplier}</span>
            <label className="switch">
              <input type="checkbox" checked={showOriginal} onChange={(e) => setShowOriginal(e.target.checked)} />
              查看原数量
            </label>
            <div className="seg">
              <button className={mode === 'grid' ? 'on' : ''} onClick={() => setMode('grid')}>
                网格
              </button>
              <button className={mode === 'list' ? 'on' : ''} onClick={() => setMode('list')}>
                列表
              </button>
            </div>
            <div className="spacer" />
            <button className="btn" onClick={() => setSelected(filtered.map((m) => m.materialId))}>
              全选当前
            </button>
            <button className="btn primary" disabled={selected.length === 0} onClick={onOpenDrawer}>
              认领所选
            </button>
          </div>

          {filtered.length === 0 && <div className="card empty">没有匹配的材料</div>}

          {mode === 'grid' ? (
            <div className="grid">
              {filtered.map((m) => (
                <MaterialCard
                  key={m.materialId}
                  m={m}
                  multiplier={data.project.multiplier}
                  showOriginal={showOriginal}
                  selected={selected.includes(m.materialId)}
                  onToggle={() => toggleItem(m.materialId)}
                />
              ))}
            </div>
          ) : (
            <div className="card">
              <table className="tbl">
                <thead>
                  <tr>
                    <th style={{ width: 40 }} />
                    <th>材料</th>
                    <th>分类</th>
                    <th style={{ textAlign: 'right' }}>需求</th>
                    <th style={{ textAlign: 'right' }}>备货量</th>
                    <th style={{ textAlign: 'right' }}>可认领</th>
                    <th style={{ width: 160 }}>进度</th>
                    <th>派发人</th>
                  </tr>
                </thead>
                <tbody>
                  {filtered.map((m) => (
                    <tr key={m.materialId} className={selected.includes(m.materialId) ? 'on' : ''}>
                      <td>
                        <input type="checkbox" checked={selected.includes(m.materialId)} onChange={() => toggleItem(m.materialId)} />
                      </td>
                      <td>
                        <div className="row" title={sourcesTooltip(m)}>
                          <BlockIcon id={m.materialId} name={m.nameZh} size={28} />
                          <div className="col">
                            <b>{m.nameZh}</b>
                            <span className="muted small">{m.materialId}</span>
                            {m.note && <span className="muted small num">{m.note}</span>}
                          </div>
                        </div>
                      </td>
                      <td className="muted">{m.category}</td>
                      <td className="num" style={{ textAlign: 'right' }}>
                        {fmt(m.demand)}
                      </td>
                      <td className="num" style={{ textAlign: 'right', fontWeight: 700 }}>
                        {fmt(m.prepared)}
                      </td>
                      <td className="num" style={{ textAlign: 'right' }}>
                        {fmt(m.remaining)}
                      </td>
                      <td>
                        <div className="col">
                          <span className="num small">
                            {fmt(m.delivered)} / {fmt(m.cap)}　{m.percent}%
                            {m.surplus > 0 ? <span style={{ color: 'var(--amber)' }}>　超额 +{fmt(m.surplus)}</span> : null}
                          </span>
                          <Bar percent={m.percent} />
                        </div>
                      </td>
                      <td>{m.claimers.length > 0 ? <span className="row"><Avatar name={m.claimers[0]} /> {m.claimers[0]}</span> : <span className="muted">？ 未派发</span>}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      </div>
    </div>
  )
}

/** 溯源 tooltip：这一行材料由投影里哪些方块组成（材料身份 = 物品形态，例如红石线 → 红石）。 */
export function sourcesTooltip (m: MaterialView): string {
  const list = (m.sources ?? []).map((s) => `${s.blockId} ×${s.count}`).join('、')
  const head = (m.sources ?? []).length > 1 ? `由 ${m.sources.length} 种方块组成：${list}` : `投影中的方块：${list}`
  return m.note ? `${head}\n构成：${m.note}` : head
}

function MaterialCard (props: {
  m: MaterialView
  multiplier: number
  showOriginal: boolean
  selected: boolean
  onToggle: () => void
}): JSX.Element {
  const { m } = props
  const shown = props.showOriginal ? m.demand : m.prepared
  const { box, stack, item } = { box: m.box, stack: m.stack, item: m.item }
  const shownHx = props.showOriginal
    ? { box: Math.floor(m.demand / 1728), stack: Math.floor((m.demand % 1728) / 64), item: m.demand % 64 }
    : { box, stack, item }
  return (
    <div className={`mat ${props.selected ? 'sel' : ''}`} title={sourcesTooltip(m)}>
      <span className={`stripe ${m.status}`} />
      <div className="mat-top">
        <input type="checkbox" checked={props.selected} onChange={props.onToggle} style={{ marginTop: 4 }} />
        <BlockIcon id={m.materialId} name={m.nameZh} />
        <div className="col" style={{ minWidth: 0 }}>
          <span className="mat-name">{m.nameZh}</span>
          <span className="mat-cat">{m.category}</span>
          {m.note && <span className="muted small num">{m.note}</span>}
        </div>
        <div className="mat-qty">
          <div className="label">{props.showOriginal ? '原始需求' : `备货量 ×${props.multiplier}`}</div>
          <div className="big">{fmt(shown)}</div>
          <div className="hx">{hx(shownHx.box, shownHx.stack, shownHx.item)}</div>
        </div>
      </div>
      <div className="mat-foot">
        {m.claimers.length > 0 ? (
          <>
            <Avatar name={m.claimers[0]} />
            <span>{m.claimers.length === 1 ? m.claimers[0] : `${m.claimers[0]} 等 ${m.claimers.length} 人`}</span>
          </>
        ) : (
          <span className="muted">？ 未派发</span>
        )}
        <div className="spacer" />
        <span className="num muted small" title="已入库 / 备货量（可认领上限）—— 已入库是真实数量，可能超过备货量">
          已入库 {fmt(m.delivered)} / {fmt(m.cap)}
        </span>
        {m.surplus > 0 && (
          <span className="num small" style={{ color: 'var(--amber)' }} title="箱子里的数量超过了投影需求">
            超额 +{fmt(m.surplus)}
          </span>
        )}
        <span className="num small">{m.percent}%</span>
      </div>
      {m.confirmed > 0 && (
        <div className="muted small num" title="网页与游戏双端都确认过的数量（信息字段，不参与完成判定）">
          网页已确认 {fmt(m.confirmed)}（{m.confirmedPercent}%）
        </div>
      )}
      <Bar percent={m.percent} kind={m.status === 'done' ? '' : 'blue'} />
    </div>
  )
}
