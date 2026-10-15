import { useEffect, useState } from 'react'
import { api, fmt, type StateData } from '../api'

export function SettingsPage (props: { state: StateData; staff: boolean; refresh: () => Promise<void>; flash: (m: string) => void }): JSX.Element {
  const { state, staff, refresh, flash } = props
  const p = state.project
  const [multiplier, setMultiplier] = useState<string>(String(p?.multiplier ?? 1.25))
  const [allow, setAllow] = useState<boolean>(p?.allowOverClaim ?? false)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    setMultiplier(String(p?.multiplier ?? 1.25))
    setAllow(p?.allowOverClaim ?? false)
  }, [p?.multiplier, p?.allowOverClaim])

  if (!p) return <div className="empty">还没有项目，先去「项目」页上传一个 .litematic。</div>

  async function save (): Promise<void> {
    const m = Number(multiplier)
    if (!Number.isFinite(m) || m <= 0) {
      flash('倍率必须是正数')
      return
    }
    setBusy(true)
    try {
      await api.setSettings(p.id, { multiplier: m, allowOverClaim: allow })
      flash('项目设置已保存，备货量已按新倍率重算')
      await refresh()
    } catch (e) {
      flash(`保存失败：${(e as Error).message}`)
    } finally {
      setBusy(false)
    }
  }

  const preview = state.cards
    ? {
        demand: state.totals.demand,
        prepared: Math.ceil(state.totals.demand * Number(multiplier || 0)) === 0 ? state.totals.prepared : state.totals.prepared
      }
    : null

  return (
    <div className="page">
      <div className="col" style={{ marginBottom: 16 }}>
        <span style={{ fontSize: 28, fontWeight: 700 }}>项目设置</span>
        <span className="muted">
          当前项目：{p.name}（{p.fileName}）
        </span>
        {!staff && (
          <span className="badge" style={{ alignSelf: 'flex-start', marginTop: 6 }}>
            🔒 只有管理员能修改备货倍率与超领开关，你当前是备货员（只读）
          </span>
        )}
      </div>

      <div className="card" style={{ maxWidth: 760 }}>
        <div className="card-head">
          <div className="card-title">备货参数</div>
        </div>
        <div style={{ padding: '6px 16px 16px' }}>
          <div className="form-row">
            <span className="lbl">备货倍率</span>
            <input className="input" style={{ width: 140 }} value={multiplier} disabled={!staff} onChange={(e) => setMultiplier(e.target.value)} />
            <span className="muted small">备货量 = ceil(需求 × 倍率)。默认 1.25，用于覆盖损耗/边角料。</span>
          </div>
          <div className="form-row">
            <span className="lbl">是否允许超领</span>
            <label className="switch">
              <input type="checkbox" checked={allow} disabled={!staff} onChange={(e) => setAllow(e.target.checked)} />
              {allow ? '允许（上限 = 备货量 × 2）' : '不允许（上限 = 备货量，严格防超领）'}
            </label>
          </div>
          <div className="form-row" style={{ borderBottom: 'none' }}>
            <span className="lbl">当前规模</span>
            <span className="muted small num">
              {fmt(state.totals.kinds)} 种材料 · 原始需求 {fmt(state.totals.demand)} · 备货量 {fmt(state.totals.prepared)} · 已派发{' '}
              {fmt(state.totals.taken)}
            </span>
          </div>
          <div className="row" style={{ marginTop: 14 }}>
            <button className="btn primary" disabled={busy || !staff} onClick={() => void save()}>
              {busy ? '保存中…' : '保存设置'}
            </button>
            <span className="muted small">改倍率会重算全部材料的备货量与可认领上限（已发生的认领不会被清掉）。</span>
          </div>
        </div>
      </div>

      {preview && (
        <div className="card" style={{ maxWidth: 760, marginTop: 16 }}>
          <div className="card-head">
            <div className="card-title">当前项目进度</div>
          </div>
          <div style={{ padding: 16 }} className="muted small num">
            整体完成 {state.cards.overall.percent}%（{fmt(state.cards.overall.confirmed)} / {fmt(state.cards.overall.prepared)}）· 已派发{' '}
            {state.cards.dispatched.percent}%（{fmt(state.cards.dispatched.taken)}）· 已入库 {fmt(state.cards.delivered.count)} 个 ·{' '}
            {state.cards.kinds.doneKinds} 个种类已完成
          </div>
        </div>
      )}
    </div>
  )
}
