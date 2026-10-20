import { useMemo, useState } from 'react'
import { api, fmt, type ClaimView, type MaterialView, type ProgressData, type SessionUser } from '../api'
import { Bar } from '../components'

export function ClaimDrawer (props: {
  data: ProgressData
  me: SessionUser
  selected: string[]
  myClaims: ClaimView[]
  onClose: () => void
  refresh: () => Promise<void>
  flash: (m: string) => void
}): JSX.Element {
  const { data, me, selected, myClaims, onClose, refresh, flash } = props

  const targets: MaterialView[] = useMemo(() => {
    const byId = new Map(data.materials.map((m) => [m.materialId, m]))
    const picked = selected.map((id) => byId.get(id)).filter(Boolean) as MaterialView[]
    // 没有勾选时，默认给出当前还有可认领量的前 20 个材料，方便直接认领
    if (picked.length > 0) return picked
    return data.materials.filter((m) => m.remaining > 0).slice(0, 20)
  }, [data.materials, selected])

  const [amounts, setAmounts] = useState<Record<string, number>>(() => {
    const init: Record<string, number> = {}
    for (const m of targets) init[m.materialId] = m.remaining
    return init
  })
  const [busy, setBusy] = useState(false)
  const [preparedDraft, setPreparedDraft] = useState<Record<string, number>>(() => {
    const init: Record<string, number> = {}
    for (const c of myClaims) init[c.material_id] = c.prepared
    return init
  })

  const totalSelected = targets.reduce((a, m) => a + (amounts[m.materialId] ?? 0), 0)

  async function submit (): Promise<void> {
    setBusy(true)
    try {
      const items = targets
        .map((m) => ({ materialId: m.materialId, amount: Math.max(0, Math.trunc(amounts[m.materialId] ?? 0)) }))
        .filter((i) => i.amount > 0)
      if (items.length === 0) {
        flash('请先填写要认领的数量')
        return
      }
      const r = await api.claim({ projectId: data.project.id, playerUuid: me.uuid, playerName: me.name, items })
      const okCount = r.items.filter((i) => i.ok).length
      flash(`认领完成：${okCount} 项，共 ${fmt(r.claimedTotal)} 个`)
      await refresh()
    } catch (e) {
      flash(`认领失败：${(e as Error).message}`)
    } finally {
      setBusy(false)
    }
  }

  async function savePrepared (materialId: string, value: number): Promise<void> {
    try {
      await api.prepare({ playerUuid: me.uuid, materialId, prepared: Math.max(0, Math.trunc(value)) })
      flash('已上报已备数量')
      await refresh()
    } catch (e) {
      flash(`上报失败：${(e as Error).message}`)
    }
  }

  return (
    <>
      <div className="drawer-mask" onClick={onClose} />
      <aside className="drawer">
        <div className="drawer-head">
          认领材料
          <div className="spacer" />
          <button className="btn sm ghost" onClick={onClose}>
            ✕
          </button>
        </div>
        <div className="drawer-body">
          <div className="muted small" style={{ marginBottom: 8 }}>
            {selected.length > 0 ? `已勾选 ${selected.length} 项` : '未勾选，默认列出仍可认领的材料'}　·　填写要认领的数量（默认可认领上限）
          </div>
          {targets.map((m) => (
            <div className="claim-row" key={m.materialId}>
              <div className="n col">
                <b>{m.nameZh}</b>
                <span className="cap num">可认领 {fmt(m.remaining)}</span>
              </div>
              <input
                type="number"
                min={0}
                max={m.remaining}
                value={amounts[m.materialId] ?? 0}
                onChange={(e) => setAmounts({ ...amounts, [m.materialId]: Number(e.target.value) })}
              />
            </div>
          ))}

          <div className="my-task">
            <h4>
              我的任务 <span className="muted small num">{myClaims.length}</span>
            </h4>
            {myClaims.length === 0 && <div className="muted small">还没有认领任何材料。</div>}
            {myClaims.map((c) => {
              // P20：完成度 = 已入库 / 认领量（与游戏内 HUD 的 done 判定同一口径）
              // P24：进度条封顶 100%，但已入库是真实数字（可能超过认领量）
              const percent = c.amount > 0 ? Math.min(100, Math.round((c.delivered / c.amount) * 1000) / 10) : 0
              const surplus = Math.max(0, c.delivered - c.amount)
              return (
                <div className="task-row" key={`${c.material_id}-${c.id}`}>
                  <div className="r1">
                    <b>{c.name_zh}</b>
                    <span className="spacer" />
                    <span className="num">{percent}%</span>
                  </div>
                  <div className="r1" style={{ marginTop: 6 }}>
                    <span className="muted small">派发人 {c.player_name}</span>
                    <span className="spacer" />
                    <span className="muted small num">
                      已入库 {fmt(c.delivered)} / {fmt(c.amount)}
                      {surplus > 0 ? <span style={{ color: 'var(--amber)' }}>（超额 +{fmt(surplus)}）</span> : null}
                      {c.confirmed > 0 ? `　网页已确认 ${fmt(c.confirmed)}` : ''}
                    </span>
                  </div>
                  <div style={{ marginTop: 6 }}>
                    <Bar percent={percent} />
                  </div>
                  <div className="r2">
                    已备
                    <input
                      type="number"
                      min={0}
                      value={preparedDraft[c.material_id] ?? c.prepared}
                      onChange={(e) => setPreparedDraft({ ...preparedDraft, [c.material_id]: Number(e.target.value) })}
                    />
                    / {fmt(c.amount)}
                    <span className="spacer" />
                    <button className="btn sm ghost" title="上报已备数量" onClick={() => void savePrepared(c.material_id, preparedDraft[c.material_id] ?? c.prepared)}>
                      同步
                    </button>
                    <button className="btn sm ghost" title="刷新" onClick={() => void refresh()}>
                      刷新
                    </button>
                  </div>
                </div>
              )
            })}
          </div>
        </div>
        <div className="drawer-foot">
          <button className="btn primary" disabled={busy || targets.length === 0} onClick={() => void submit()}>
            {busy ? '提交中…' : `认领所选（${targets.length} 项 / ${fmt(totalSelected)} 个）`}
          </button>
        </div>
      </aside>
    </>
  )
}
