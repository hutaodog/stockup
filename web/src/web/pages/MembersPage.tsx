import { useState } from 'react'
import { api, timeAgo, type StateData } from '../api'
import { Avatar } from '../components'

export function MembersPage (props: { state: StateData; staff: boolean; refresh: () => Promise<void>; flash: (m: string) => void }): JSX.Element {
  const { state, staff, refresh, flash } = props
  const [uuid, setUuid] = useState('')
  const [name, setName] = useState('')
  const [role, setRole] = useState('hauler')

  async function add (): Promise<void> {
    if (!uuid.trim()) {
      flash('请填写 UUID')
      return
    }
    try {
      await api.addMember({ uuid: uuid.trim(), name: name.trim() || uuid.trim().slice(0, 8), role })
      flash('成员已添加')
      setUuid('')
      setName('')
      await refresh()
    } catch (e) {
      flash(`添加失败：${(e as Error).message}`)
    }
  }

  async function changeRole (u: string, r: string): Promise<void> {
    await api.setRole(u, r)
    flash('角色已更新')
    await refresh()
  }

  async function remove (u: string): Promise<void> {
    await api.removeMember(u)
    flash('成员已移除')
    await refresh()
  }

  return (
    <div className="page">
      <div className="col" style={{ marginBottom: 16 }}>
        <span style={{ fontSize: 28, fontWeight: 700 }}>备货成员</span>
        <span className="muted">玩家首次进入游戏由模组握手自动绑定 UUID；也可以在这里手工添加。</span>
        {!staff && (
          <span className="badge" style={{ alignSelf: 'flex-start', marginTop: 6 }}>
            👀 只有管理员能改成员与角色，你当前是备货员（只读）
          </span>
        )}
      </div>

      <div className="card" style={{ marginBottom: 16 }}>
        <div className="card-head">
          <div className="card-title">成员列表</div>
          <div className="spacer" />
          <span className="muted small num">
            {state.members.filter((m) => m.online).length} 人在线 · {state.members.length} 人参与
          </span>
        </div>
        <table className="tbl">
          <thead>
            <tr>
              <th>玩家</th>
              <th>UUID</th>
              <th>角色</th>
              <th>最近心跳</th>
              <th style={{ width: 100 }}>操作</th>
            </tr>
          </thead>
          <tbody>
            {state.members.map((m) => (
              <tr key={m.uuid}>
                <td>
                  <span className="row">
                    <Avatar name={m.name} />
                    <b>{m.name}</b>
                    {m.online && <span className="badge green">在线</span>}
                  </span>
                </td>
                <td className="num small muted">{m.uuid}</td>
                <td>
                  <select
                    className="input"
                    style={{ minWidth: 110 }}
                    value={m.role}
                    disabled={!staff}
                    onChange={(e) => void changeRole(m.uuid, e.target.value)}
                  >
                    <option value="admin">管理员</option>
                    <option value="hauler">备货员</option>
                  </select>
                </td>
                <td className="muted small">{timeAgo(m.last_seen)}</td>
                <td>
                  <button className="btn sm ghost" disabled={!staff} onClick={() => void remove(m.uuid)}>
                    移除
                  </button>
                </td>
              </tr>
            ))}
            {state.members.length === 0 && (
              <tr>
                <td colSpan={5} className="empty">
                  还没有成员。
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>

      <div className="card">
        <div className="card-head">
          <div className="card-title">手工绑定成员</div>
        </div>
        <div style={{ padding: '6px 16px 16px' }}>
          <div className="form-row">
            <span className="lbl">玩家 UUID</span>
            <input className="input" style={{ minWidth: 340 }} placeholder="00000000-0000-0000-0000-000000000000" value={uuid} disabled={!staff} onChange={(e) => setUuid(e.target.value)} />
          </div>
          <div className="form-row">
            <span className="lbl">显示名</span>
            <input className="input" placeholder="zxdnb" value={name} disabled={!staff} onChange={(e) => setName(e.target.value)} />
          </div>
          <div className="form-row" style={{ borderBottom: 'none' }}>
            <span className="lbl">角色</span>
            <select className="input" value={role} disabled={!staff} onChange={(e) => setRole(e.target.value)}>
              <option value="hauler">备货员</option>
              <option value="admin">管理员</option>
            </select>
            <button className="btn primary" disabled={!staff} onClick={() => void add()}>
              添加成员
            </button>
          </div>
        </div>
      </div>
    </div>
  )
}
