import { useCallback, useEffect, useRef, useState } from 'react'
import { ApiError, api, type SessionData } from './api'
import { IconCube } from './components'
import './login.css'

type Mode = 'choose' | 'microsoft' | 'pair'

/**
 * 登录页：微软正版登录（device code，不需要回调地址）+ 游戏内配对码兜底。
 * 未登录时每 2 秒轮询一次会话 —— 配对码在游戏里被核销后，这里会自动变成已登录。
 */
export function LoginPage (props: { session: SessionData | null; onLoggedIn: () => void | Promise<void> }): JSX.Element {
  const [mode, setMode] = useState<Mode>('choose')
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState<string | null>(null)
  const [info, setInfo] = useState<string | null>(null)

  // 配对码
  const [pairCode, setPairCode] = useState<string | null>(null)
  const [pairLeft, setPairLeft] = useState(0)

  // 微软
  const [msUserCode, setMsUserCode] = useState<string | null>(null)
  const [msUri, setMsUri] = useState<string>('')
  const [msLeft, setMsLeft] = useState(0)
  const [msDevice, setMsDevice] = useState<string | null>(null)
  const [msTick, setMsTick] = useState(5)
  const [msConfigured, setMsConfigured] = useState<boolean | null>(null)
  const [msHint, setMsHint] = useState('')
  const pollRef = useRef<number | null>(null)

  // 会话轮询：配对成功后自动进入控制台
  useEffect(() => {
    const id = window.setInterval(() => {
      void api.session().then((s) => {
        if (s.user) void props.onLoggedIn()
      }).catch(() => { /* 忽略 */ })
    }, 2000)
    return () => window.clearInterval(id)
  }, [props])

  useEffect(() => {
    void api.msConfig().then((c) => {
      setMsConfigured(c.configured)
      setMsHint(c.hint)
    }).catch(() => setMsConfigured(false))
  }, [])

  // 配对码倒计时
  useEffect(() => {
    if (!pairCode) return
    const id = window.setInterval(() => setPairLeft((v) => (v <= 1 ? 0 : v - 1)), 1000)
    return () => window.clearInterval(id)
  }, [pairCode])

  // 微软验证码倒计时
  useEffect(() => {
    if (!msUserCode) return
    const id = window.setInterval(() => setMsLeft((v) => (v <= 1 ? 0 : v - 1)), 1000)
    return () => window.clearInterval(id)
  }, [msUserCode])

  const startPair = useCallback(async () => {
    setBusy(true)
    setErr(null)
    try {
      const r = await api.pairNew()
      setPairCode(r.code)
      setPairLeft(Math.max(0, Math.round((Date.parse(r.expiresAt) - Date.now()) / 1000)))
      setMode('pair')
      setInfo('在游戏里执行：/stockup bind ' + r.code)
    } catch (e) {
      setErr(`领码失败：${(e as Error).message}`)
    } finally {
      setBusy(false)
    }
  }, [])

  const startMicrosoft = useCallback(async () => {
    setBusy(true)
    setErr(null)
    try {
      const r = await api.msStart()
      setMsUserCode(r.userCode)
      setMsUri(r.verificationUri)
      setMsDevice(r.deviceCode)
      setMsLeft(r.expiresIn)
      setMsTick(r.interval || 5)
      setMode('microsoft')
      window.open(r.verificationUri, '_blank', 'noopener')
    } catch (e) {
      const ae = e as ApiError
      if (ae.status === 501) {
        setErr(ae.body?.message ?? '服务端没有配置微软登录（MS_CLIENT_ID）。')
      } else {
        setErr(`微软登录启动失败：${(e as Error).message}`)
      }
    } finally {
      setBusy(false)
    }
  }, [])

  // 微软轮询
  useEffect(() => {
    if (!msDevice || msLeft <= 0) return
    let alive = true
    const run = async (): Promise<void> => {
      try {
        const r = await api.msPoll(msDevice)
        if (!alive) return
        if (r.status === 'done' && r.user) {
          setInfo(`已登录：${r.user.name}`)
          await props.onLoggedIn()
          return
        }
        if (r.status === 'slow_down') setMsTick((v) => v + 5)
        if (r.status === 'expired') setErr('验证码已过期，请重新发起登录。')
        if (r.status === 'error') setErr(r.message ?? r.error ?? '微软登录失败')
      } catch (e) {
        const ae = e as ApiError
        if (alive && ae.body?.message) setErr(String(ae.body.message))
      }
    }
    pollRef.current = window.setInterval(() => void run(), Math.max(2, msTick) * 1000)
    void run()
    return () => {
      alive = false
      if (pollRef.current) window.clearInterval(pollRef.current)
    }
  }, [msDevice, msTick, msLeft, props])

  return (
    <div className="login-wrap">
      <div className="login-card">
        <div className="login-logo">
          <span style={{ width: 30, height: 30, color: 'var(--accent)', display: 'inline-flex' }}>
            <IconCube />
          </span>
          <div className="col">
            <b style={{ fontSize: 22 }}>方块清单</b>
            <span className="muted small">投影驱动的备货协作台</span>
          </div>
        </div>

        {err && <div className="login-err">{err}</div>}
        {info && !err && <div className="login-info">{info}</div>}

        {mode === 'choose' && (
          <>
            <p className="muted" style={{ marginTop: 4 }}>
              登录后即可认领材料、上报入库进度。身份会同步到你在游戏里的 UUID，游戏内 HUD 才能看到你的任务。
            </p>
            <button className="btn primary login-btn" disabled={busy} onClick={() => void startMicrosoft()}>
              用微软账号登录
            </button>
            <div className="muted small" style={{ margin: '-4px 0 10px' }}>
              {msConfigured === false
                ? '（服务端尚未配置 MS_CLIENT_ID，正版登录暂不可用 —— 请用下面的配对码）'
                : '正版账号走微软官方 device code 流程，不需要在本站填密码'}
            </div>
            <button className="btn login-btn" disabled={busy} onClick={() => void startPair()}>
              游戏内配对码
            </button>
            <div className="muted small">
              离线账号 / 没买正版 / 微软登录不通时用这个：网页领一个码，进游戏执行 <code>/stockup bind &lt;码&gt;</code> 即可。
            </div>
          </>
        )}

        {mode === 'pair' && (
          <>
            <div className="muted small">在游戏里执行下面这条命令完成绑定：</div>
            <div className="pair-code">/stockup bind {pairCode}</div>
            <div className="row" style={{ justifyContent: 'center', gap: 10 }}>
              <span className="badge blue">配对码 {pairCode}</span>
              <span className="muted small num">剩余 {Math.floor(pairLeft / 60)}:{String(pairLeft % 60).padStart(2, '0')}</span>
            </div>
            <p className="muted small" style={{ textAlign: 'center', marginTop: 12 }}>
              本页面每 2 秒自动检查一次，绑定成功后会自动进入控制台。
              {pairLeft === 0 && ' 码已过期，请重新领取。'}
            </p>
            <div className="row" style={{ gap: 8 }}>
              <button className="btn" onClick={() => void startPair()} disabled={busy}>
                重新领码
              </button>
              <button className="btn ghost" onClick={() => { setMode('choose'); setPairCode(null) }}>
                返回
              </button>
            </div>
          </>
        )}

        {mode === 'microsoft' && (
          <>
            <div className="muted small">1) 打开微软验证页，2) 输入下面的代码，3) 用你的微软账号授权：</div>
            <div className="pair-code">{msUserCode}</div>
            <div className="row" style={{ justifyContent: 'center', gap: 10 }}>
              <a className="btn sm" href={msUri} target="_blank" rel="noreferrer">
                打开 {msUri}
              </a>
              <span className="muted small num">剩余 {Math.floor(msLeft / 60)}:{String(msLeft % 60).padStart(2, '0')}</span>
            </div>
            <p className="muted small" style={{ textAlign: 'center', marginTop: 12 }}>
              正在等待授权…（每 {Math.max(2, msTick)} 秒检查一次）
            </p>
            <div className="row" style={{ gap: 8 }}>
              <button className="btn" onClick={() => void startMicrosoft()} disabled={busy}>
                重新发起
              </button>
              <button className="btn ghost" onClick={() => { setMode('choose'); setMsUserCode(null); setMsDevice(null) }}>
                返回
              </button>
            </div>
          </>
        )}

        {msHint && mode === 'choose' && <pre className="login-hint">{msHint}</pre>}
      </div>
    </div>
  )
}
