import { useCallback, useEffect, useRef, useState } from 'react'
import { api, fmt, type ClaimView, type ProgressData, type SessionData, type SessionUser, type StateData } from './api'
import { IconCube, IconGear, IconList, IconProject, IconPulse, IconRefresh, IconUsers } from './components'
import { LoginPage } from './LoginPage'
import { ProjectsPage } from './pages/ProjectsPage'
import { MaterialsPage } from './pages/MaterialsPage'
import { ProgressPage } from './pages/ProgressPage'
import { MembersPage } from './pages/MembersPage'
import { SettingsPage } from './pages/SettingsPage'

export type View = 'materials' | 'progress' | 'projects' | 'members' | 'settings'

const NAV: Array<{ key: View; label: string; icon: JSX.Element }> = [
  { key: 'materials', label: '材料', icon: <IconList /> },
  { key: 'progress', label: '进度', icon: <IconPulse /> },
  { key: 'projects', label: '项目', icon: <IconProject /> },
  { key: 'members', label: '成员', icon: <IconUsers /> },
  { key: 'settings', label: '设置', icon: <IconGear /> }
]

export default function App (): JSX.Element {
  const [view, setView] = useState<View>(() => (location.hash.replace('#', '') as View) || 'projects')
  const [session, setSession] = useState<SessionData | null>(null)
  const [state, setState] = useState<StateData | null>(null)
  const [progress, setProgress] = useState<ProgressData | null>(null)
  const [toast, setToast] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [drawerOpen, setDrawerOpen] = useState(false)
  const [selected, setSelected] = useState<string[]>([])
  const [myClaims, setMyClaims] = useState<ClaimView[]>([])
  const timer = useRef<number | null>(null)

  const me: SessionUser | null = session?.user ?? null
  const staff = session?.staff ?? false
  const projectId = state?.project?.id ?? 0

  const loadSession = useCallback(async () => {
    try {
      const s = await api.session()
      setSession(s)
      return s
    } catch (e) {
      setError((e as Error).message)
      return null
    }
  }, [])

  const refresh = useCallback(async () => {
    try {
      const s = await api.state()
      setState(s)
      setError(null)
      if (s.project?.id) {
        const p = await api.progress(s.project.id)
        setProgress(p)
        const c = await api.claims(s.project.id, s.user?.uuid)
        setMyClaims(c.claims)
      } else {
        setProgress(null)
        setMyClaims([])
      }
    } catch (e) {
      setError((e as Error).message)
    }
  }, [])

  useEffect(() => {
    void loadSession()
  }, [loadSession])

  // 登录后每 2 秒自动检查更新（视频里写的「每 2 秒自动检查更新」）
  useEffect(() => {
    if (!me) {
      setState(null)
      setProgress(null)
      return
    }
    void refresh()
    timer.current = window.setInterval(() => void refresh(), 2000)
    return () => {
      if (timer.current) window.clearInterval(timer.current)
    }
  }, [me, refresh])

  useEffect(() => {
    location.hash = view
  }, [view])

  const flash = useCallback((msg: string) => {
    setToast(msg)
    window.setTimeout(() => setToast(null), 2600)
  }, [])

  const logout = useCallback(async () => {
    await api.logout()
    setSession({ ok: true, user: null, staff: false })
    setState(null)
    setProgress(null)
    setSelected([])
    flash('已退出登录')
  }, [flash])

  const exportClaims = useCallback(() => {
    if (!progress) return
    const rows = [['材料', '分类', '需求', '备货量', '已认领', '已入库', '已确认', '完成度']]
    for (const m of progress.materials) {
      rows.push([m.nameZh, m.category, String(m.demand), String(m.prepared), String(m.taken), String(m.delivered), String(m.confirmed), `${m.percent}%`])
    }
    const csv = '\uFEFF' + rows.map((r) => r.map((c) => `"${c.replace(/"/g, '""')}"`).join(',')).join('\r\n')
    const url = URL.createObjectURL(new Blob([csv], { type: 'text/csv;charset=utf-8' }))
    const a = document.createElement('a')
    a.href = url
    a.download = `认领表-${progress.project.name || 'project'}.csv`
    a.click()
    URL.revokeObjectURL(url)
    flash('已导出认领表 CSV')
  }, [progress, flash])

  /* ——— 未登录：登录页 ——— */
  if (!session) {
    return (
      <div className="empty">
        <h2>方块清单</h2>
        <p>{error ? `连接失败：${error}` : '正在连接服务器…'}</p>
      </div>
    )
  }
  if (!me) {
    return <LoginPage session={session} onLoggedIn={async () => { await loadSession() }} />
  }

  if (!state) {
    return (
      <div className="empty">
        <h2>方块清单</h2>
        <p>{error ? `加载失败：${error}` : '正在加载项目数据…'}</p>
      </div>
    )
  }

  const p = state.project
  const onlineCount = state.members.filter((m) => m.online).length

  return (
    <div className="app">
      <aside className="side">
        <div className="side-logo">
          <span className="cube" style={{ width: 26, height: 26, color: 'var(--accent)' }}>
            <IconCube />
          </span>
          方块清单
        </div>
        <nav className="side-nav">
          {NAV.map((n) => (
            <button key={n.key} className={`nav-item ${view === n.key ? 'on' : ''}`} onClick={() => setView(n.key)}>
              {n.icon}
              {n.label}
            </button>
          ))}
        </nav>
        <div className="side-user">
          <span className="avatar" style={{ width: 32, height: 32, flex: '0 0 32px', fontSize: 15 }}>
            {me.name.slice(0, 1).toUpperCase()}
          </span>
          <div className="col" style={{ minWidth: 0 }}>
            <span className="who">{me.name}</span>
            <span className="sub">{staff ? '管理员' : '备货员'} · UUID {me.uuid.slice(0, 8)}…</span>
            <button className="btn sm ghost" style={{ marginTop: 4, padding: '2px 8px' }} onClick={() => void logout()}>
              退出登录
            </button>
          </div>
        </div>
      </aside>

      <div className="main">
        <header className="topbar">
          <div className="col">
            <div className="title">{p ? p.name : 'Unnamed'}</div>
            <div className="file">文件：{p ? p.fileName : '尚未导入投影'}</div>
          </div>
          <span className="tag">Syncmatica 自动项目</span>
          <div className="spacer" />
          <span className="pill">
            <span className="avatar" style={{ width: 22, height: 22, flex: '0 0 22px', fontSize: 11 }}>
              {me.name.slice(0, 1).toUpperCase()}
            </span>
            在线使用 {Math.max(onlineCount, 1)}
          </span>
          <span className="pill">
            <span className="dot" /> 已连接 / 实时同步
          </span>
          <button className="btn sm ghost" onClick={() => void refresh()} title="刷新">
            <IconRefresh />
          </button>
          {view === 'materials' && (
            <>
              <span className="muted small num">已选 {selected.length} 项</span>
              <button className="btn sm" onClick={() => setDrawerOpen(true)}>
                任务认领
              </button>
              <button className="btn sm" onClick={exportClaims}>
                导出认领表
              </button>
            </>
          )}
        </header>

        {view === 'projects' && (
          <ProjectsPage state={state} me={me} staff={staff} refresh={refresh} flash={flash} onEnter={(v) => setView(v)} />
        )}
        {view === 'materials' &&
          (progress ? (
            <MaterialsPage
              data={progress}
              selected={selected}
              setSelected={setSelected}
              onOpenDrawer={() => setDrawerOpen(true)}
              refresh={refresh}
              flash={flash}
              myClaims={myClaims}
            />
          ) : (
            <div className="empty">还没有项目。去「项目」页上传一个 .litematic 投影。</div>
          ))}
        {view === 'progress' && (progress ? <ProgressPage data={progress} /> : <div className="empty">还没有项目。</div>)}
        {view === 'members' && <MembersPage state={state} staff={staff} refresh={refresh} flash={flash} />}
        {view === 'settings' && <SettingsPage state={state} staff={staff} refresh={refresh} flash={flash} />}
      </div>

      {drawerOpen && progress && (
        <ClaimDrawerHost
          data={progress}
          me={me}
          selected={selected}
          myClaims={myClaims}
          onClose={() => setDrawerOpen(false)}
          refresh={refresh}
          flash={flash}
        />
      )}

      {toast && <div className="toast">{toast}</div>}
    </div>
  )
}

/* 抽屉懒加载外壳：保持 App 顶部 import 干净 */
function ClaimDrawerHost (props: {
  data: ProgressData
  me: SessionUser
  selected: string[]
  myClaims: ClaimView[]
  onClose: () => void
  refresh: () => Promise<void>
  flash: (m: string) => void
}): JSX.Element {
  const [Comp, setComp] = useState<null | ((p: any) => JSX.Element)>(null)
  useEffect(() => {
    let alive = true
    void import('./components/ClaimDrawer').then((m) => {
      if (alive) setComp(() => m.ClaimDrawer)
    })
    return () => {
      alive = false
    }
  }, [])
  if (!Comp) return <div className="drawer-mask" onClick={props.onClose} />
  return <Comp {...props} />
}

export { fmt }
