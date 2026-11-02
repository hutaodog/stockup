import { useMemo, useState } from 'react'
import { fmt, timeAgo, type ProgressData } from '../api'
import { Avatar, Bar, BlockIcon, IconSearch } from '../components'
import { CATEGORIES_ORDER } from './categories'

type Tab = 'all' | 'idle' | 'active' | 'done'

export function ProgressPage ({ data }: { data: ProgressData }): JSX.Element {
  const [tab, setTab] = useState<Tab>('all')
  const [cat, setCat] = useState('')
  const [q, setQ] = useState('')

  const materials = useMemo(() => {
    const needle = q.trim().toLowerCase()
    return data.materials.filter((m) => {
      if (cat && m.category !== cat) return false
      if (tab === 'idle' && m.status !== 'idle') return false
      if (tab === 'active' && m.status !== 'active') return false
      if (tab === 'done' && m.status !== 'done') return false
      if (needle && !m.nameZh.toLowerCase().includes(needle) && !m.materialId.toLowerCase().includes(needle)) return false
      return true
    })
  }, [data.materials, tab, cat, q])

  const cards = data.cards
  const syncAt = new Date(data.lastSync)

  return (
    <div className="page">
      <div className="row" style={{ marginBottom: 14 }}>
        <div className="col">
          <span className="muted small">实时备货看板</span>
          <span style={{ fontSize: 28, fontWeight: 700 }}>备货进度</span>
          <span className="muted small">
            按投影需求追踪派发、已备和已入库数量。<b>每 2 秒自动检查更新</b>，最后同步于{' '}
            {syncAt.toLocaleString('zh-CN', { hour12: false })}
          </span>
        </div>
        <div className="spacer" />
        <span className="badge green">
          <span className="dot" /> 实时连接
        </span>
        <span className="muted small">{data.members.online} 人在线</span>
      </div>

      <div className="progress-layout">
        <div>
          <div className="metric-grid">
            <div className="metric">
              <div className="k">整体完成</div>
              <div className="v">{cards.overall.percent}%</div>
              <div className="muted small num">
                {fmt(cards.overall.delivered)} / {fmt(cards.overall.cap)}
              </div>
              <div style={{ marginTop: 8 }}>
                <Bar percent={cards.overall.percent} />
              </div>
            </div>
            <div className="metric">
              <div className="k">已派发</div>
              <div className="v">{cards.dispatched.percent}%</div>
              <div className="muted small num">{fmt(cards.dispatched.taken)} 个目标数量</div>
              <div style={{ marginTop: 8 }}>
                <Bar percent={cards.dispatched.percent} kind="blue" />
              </div>
            </div>
            <div className="metric">
              <div className="k">已入库</div>
              <div className="v">{fmt(cards.delivered.count)}</div>
              <div className="muted small">个物品（网站已确认 {fmt(cards.overall.confirmed)}）</div>
              <div style={{ marginTop: 8 }}>
                <Bar percent={cards.overall.percent} kind="amber" />
              </div>
            </div>
            <div className="metric">
              <div className="k">材料种类</div>
              <div className="v">{cards.kinds.total}</div>
              <div className="muted small num">
                {cards.kinds.tasks} 个任务 · ×{cards.kinds.multiplier}；{cards.kinds.doneKinds} 已完成种类
              </div>
            </div>
          </div>

          <div className="cat-grid" style={{ marginBottom: 16 }}>
            {CATEGORIES_ORDER.filter((c) => data.categories.some((x) => x.category === c)).map((name) => {
              const c = data.categories.find((x) => x.category === name)!
              return (
                <div key={name} className={`cat ${cat === name ? 'sel' : ''}`} onClick={() => setCat(cat === name ? '' : name)}>
                  <div className="row">
                    <b>{name}</b>
                    <span className="spacer" />
                    <span className="muted small num">{c.kinds} 种</span>
                  </div>
                  <div className="row" style={{ margin: '6px 0' }}>
                    <span className="num" style={{ fontWeight: 700 }}>
                      {c.percent}%
                    </span>
                    <span className="spacer" />
                    <span className="muted small num">
                      {fmt(c.delivered)} / {fmt(c.cap)}
                    </span>
                  </div>
                  <Bar percent={c.percent} />
                </div>
              )
            })}
          </div>

          <div className="card">
            <div className="card-head" style={{ flexWrap: 'wrap' }}>
              <div className="card-title">
                <span className="num">
                  {materials.length}/{data.materials.length}
                </span>{' '}
                种材料
              </div>
              <div className="spacer" />
              <div className="tabs">
                {(
                  [
                    ['all', '全部'],
                    ['idle', '未派发'],
                    ['active', '进行中'],
                    ['done', '已完成']
                  ] as Array<[Tab, string]>
                ).map(([k, label]) => (
                  <button key={k} className={tab === k ? 'on' : ''} onClick={() => setTab(k)}>
                    {label}
                  </button>
                ))}
              </div>
              <select className="input" style={{ minWidth: 120 }} value={cat} onChange={(e) => setCat(e.target.value)}>
                <option value="">全部分类</option>
                {CATEGORIES_ORDER.map((c) => (
                  <option key={c} value={c}>
                    {c}
                  </option>
                ))}
              </select>
              <span style={{ position: 'relative' }}>
                <span style={{ position: 'absolute', left: 9, top: 3, color: 'var(--muted-2)' }}>
                  <IconSearch />
                </span>
                <input className="input" style={{ paddingLeft: 30 }} placeholder="搜索材料名称或 ID" value={q} onChange={(e) => setQ(e.target.value)} />
              </span>
            </div>
            <table className="tbl">
              <thead>
                <tr>
                  <th>材料</th>
                  <th>分类 · 派发</th>
                  <th style={{ width: 220 }}>进度</th>
                  <th style={{ textAlign: 'right' }}>已覆盖目标</th>
                  <th>更新时间</th>
                </tr>
              </thead>
              <tbody>
                {materials.map((m) => (
                  <tr key={m.materialId}>
                    <td>
                      <div className="row" title={(m.sources ?? []).map((s) => `${s.blockId} ×${s.count}`).join('、')}>
                        <BlockIcon id={m.materialId} name={m.nameZh} size={28} />
                        <div className="col">
                          <b>{m.nameZh}</b>
                          <span className="muted small">{m.materialId}</span>
                          {m.note && <span className="muted small num">{m.note}</span>}
                        </div>
                      </div>
                    </td>
                    <td className="muted small">
                      {m.category} · {m.claimers.length} 个任务
                      {m.claimers.length > 0 && (
                        <div className="row" style={{ marginTop: 4 }}>
                          <Avatar name={m.claimers[0]} size={18} />
                          <span>{m.claimers.join('、')}</span>
                        </div>
                      )}
                    </td>
                    <td>
                      <div className="num small">
                        {fmt(m.delivered)} / {fmt(m.cap)}　{m.percent}%
                        {m.surplus > 0 ? <span style={{ color: 'var(--amber)' }}>　超额 +{fmt(m.surplus)}</span> : null}
                      </div>
                      <div style={{ marginTop: 4 }}>
                        <Bar percent={m.percent} kind={m.status === 'done' ? '' : 'blue'} />
                      </div>
                    </td>
                    <td className="num" style={{ textAlign: 'right' }}>
                      {fmt(m.delivered)}
                    </td>
                    <td className="muted small">{timeAgo(data.lastSync)}</td>
                  </tr>
                ))}
                {materials.length === 0 && (
                  <tr>
                    <td colSpan={5} className="empty">
                      没有符合条件的材料
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        </div>

        {/* 右栏 */}
        <div>
          <div className="side-card">
            <div className="h">
              自动化执行 <span className="tag">假人 / Mod 心跳</span>
            </div>
            <div className="b">
              <div className="row">
                <span className={`dot ${data.automation.clientConnected > 0 ? '' : 'off'}`} />
                <b style={{ color: data.automation.clientConnected > 0 ? 'var(--amber)' : 'var(--muted)' }}>{data.automation.statusText}</b>
              </div>
              <div>{data.automation.note}</div>
              <div className="muted small">{data.automation.bridge}</div>
            </div>
          </div>

          <div className="side-card">
            <div className="h">
              备货成员 <span className="muted small num">{data.members.online} 人在线 · {data.members.total} 人参与</span>
            </div>
            <div className="b">
              {data.members.list.length === 0 && <div className="muted">还没有成员，等客户端首次握手后自动绑定。</div>}
              {data.members.list.map((m) => (
                <div className="row" key={m.uuid}>
                  <Avatar name={m.name} />
                  <div className="col">
                    <b>{m.name}</b>
                    <span className="muted small">{m.role === 'admin' ? '管理员' : '备货员'}</span>
                  </div>
                  <div className="spacer" />
                  <span className={`badge ${m.online ? 'green' : ''}`}>{m.online ? '在线' : '离线'}</span>
                </div>
              ))}
            </div>
          </div>
        </div>
      </div>
    </div>
  )
}
