import { useRef, useState } from 'react'
import { api, fmt, timeAgo, type SessionUser, type StateData } from '../api'
import { Avatar, BlockIcon, IconRefresh } from '../components'
import type { View } from '../App'

export function ProjectsPage (props: {
  state: StateData
  me: SessionUser
  staff: boolean
  refresh: () => Promise<void>
  flash: (m: string) => void
  onEnter: (v: View) => void
}): JSX.Element {
  const { state, me, staff, refresh, flash, onEnter } = props
  const fileRef = useRef<HTMLInputElement>(null)
  const [busy, setBusy] = useState(false)

  async function upload (file: File): Promise<void> {
    setBusy(true)
    try {
      const r = await api.upload(file)
      flash(`已导入 ${file.name}：${fmt(r.materialCount)} 块 / ${r.materialKinds} 种材料`)
      await refresh()
    } catch (e) {
      flash(`导入失败：${(e as Error).message}`)
    } finally {
      setBusy(false)
      if (fileRef.current) fileRef.current.value = ''
    }
  }

  async function enter (id: number): Promise<void> {
    await api.activate(id)
    await refresh()
    onEnter('materials')
  }

  async function remove (id: number, fileName: string): Promise<void> {
    if (!window.confirm(`确认删除项目「${fileName}」？材料与认领记录会一起删掉，无法恢复。`)) return
    try {
      await api.deleteProject(id)
      flash('项目已删除')
      await refresh()
    } catch (e) {
      flash(`删除失败：${(e as Error).message}`)
    }
  }

  return (
    <div className="page">
      <div className="row" style={{ marginBottom: 16 }}>
        <div className="col">
          <span style={{ fontSize: 28, fontWeight: 700 }}>服务器项目</span>
          <span className="muted">选择一个 Syncmatica 原理图，进入材料认领与备货。</span>
        </div>
        <div className="spacer" />
        <span className="muted small">
          {me.name} - UUID 已绑定 · {staff ? '管理员' : '备货员'} • 共 <b className="num">{state.projects.length}</b> 个项目
        </span>
        <button className="btn sm ghost" onClick={() => void refresh()} title="刷新">
          <IconRefresh />
        </button>
        <button className="btn primary" disabled={busy} onClick={() => fileRef.current?.click()}>
          {busy ? '解析中…' : '上传投影'}
        </button>
        <input
          ref={fileRef}
          type="file"
          accept=".litematic"
          style={{ display: 'none' }}
          onChange={(e) => {
            const f = e.target.files?.[0]
            if (f) void upload(f)
          }}
        />
      </div>

      <div className="card">
        <div className="card-head">
          <div className="card-title">全部项目</div>
          <span className="muted small">上传后自动解析，最近更新的项目优先显示</span>
        </div>
        <table className="tbl">
          <thead>
            <tr>
              <th>项目</th>
              <th style={{ textAlign: 'right' }}>材料总数</th>
              <th>上传者</th>
              <th>更新时间</th>
              <th style={{ width: 140 }}>操作</th>
            </tr>
          </thead>
          <tbody>
            {state.projects.map((p) => (
              <tr key={p.id} className={p.current ? 'on' : ''}>
                <td>
                  <div className="row">
                    <BlockIcon id={`project-${p.id}`} name={p.fileName.slice(0, 1)} size={34} />
                    <div className="col">
                      <b>文件：{p.fileName}</b>
                      <span className="muted small">
                        Syncmatica 自动项目 · {p.volume.x}×{p.volume.y}×{p.volume.z}
                        {p.regionCount > 1 ? ` · ${p.regionCount} 区域` : ''}
                      </span>
                    </div>
                  </div>
                </td>
                <td style={{ textAlign: 'right' }}>
                  <div className="num" style={{ fontSize: 20, fontWeight: 700 }}>
                    {fmt(p.materialCount)}
                  </div>
                  <div className="muted small num">{p.materialKinds} 种材料</div>
                </td>
                <td>
                  <span className="row">
                    <Avatar name={p.uploader} />
                    {p.uploader}
                  </span>
                </td>
                <td className="muted small">{timeAgo(p.updatedAt)}</td>
                <td>
                  <div className="row">
                    <button className={p.current ? 'btn' : 'btn primary'} onClick={() => void enter(p.id)}>
                      {p.current ? '进入材料' : '进入项目'}
                    </button>
                    {staff && (
                      <button className="btn sm ghost" title="删除项目（仅管理员）" onClick={() => void remove(p.id, p.fileName)}>
                        删除
                      </button>
                    )}
                  </div>
                </td>
              </tr>
            ))}
            {state.projects.length === 0 && (
              <tr>
                <td colSpan={5} className="empty">
                  还没有项目。点右上「上传投影」导入一个 .litematic 文件。
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>
    </div>
  )
}
