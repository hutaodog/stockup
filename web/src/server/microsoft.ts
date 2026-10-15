/**
 * 微软正版登录（OAuth 2.0 **device code** 流程）。
 *
 * 链路：device code → token → Xbox Live (XBL) → XSTS → api.minecraftservices.com/minecraft/profile
 * 拿真实 UUID / 名字，再由调用方 upsert 用户 + 建会话。
 *
 * 没有回调地址要求，所以用户不需要配 HTTPS 回调；只要在 Azure 里注册一个
 * 「允许公共客户端流」的应用、把 application (client) id 填进 MS_CLIENT_ID 即可。
 *
 * 所有 base URL 都可以用环境变量覆盖（MS_LOGIN_BASE / MS_XBL_BASE / MS_XSTS_BASE / MS_PROFILE_BASE），
 * 默认值是微软官方端点 —— 这也是端到端测试能在本地起一个假微软来跑完整链路的原因。
 */

export interface MsConfig {
  clientId: string
  tenant: string
  loginBase: string
  xblBase: string
  xstsBase: string
  profileBase: string
  publicBaseUrl: string
}

export function msConfigFromEnv (env: NodeJS.ProcessEnv = process.env): MsConfig {
  return {
    clientId: String(env.MS_CLIENT_ID ?? '').trim(),
    tenant: String(env.MS_TENANT ?? 'consumers').trim() || 'consumers',
    loginBase: String(env.MS_LOGIN_BASE ?? 'https://login.microsoftonline.com').replace(/\/+$/, ''),
    xblBase: String(env.MS_XBL_BASE ?? 'https://user.auth.xboxlive.com').replace(/\/+$/, ''),
    xstsBase: String(env.MS_XSTS_BASE ?? 'https://xsts.auth.xboxlive.com').replace(/\/+$/, ''),
    profileBase: String(env.MS_PROFILE_BASE ?? 'https://api.minecraftservices.com').replace(/\/+$/, ''),
    publicBaseUrl: String(env.PUBLIC_BASE_URL ?? '').replace(/\/+$/, '')
  }
}

export function msConfigured (cfg: MsConfig): boolean {
  return cfg.clientId.length > 0
}

/** 未配置 MS_CLIENT_ID 时给用户看的配置说明（501 文案）。 */
export function msSetupHint (publicBaseUrl = ''): string {
  return [
    '尚未配置微软登录（缺环境变量 MS_CLIENT_ID），正版登录暂时不可用。',
    '配置方法：',
    '  1) 打开 https://portal.azure.com → Microsoft Entra ID（Azure AD）→ 应用注册 → 新注册；',
    '     账户类型选「仅此组织目录中的账户」或「任何组织目录中的账户和个人 Microsoft 账户」都行。',
    '  2) 在「身份验证」页把「允许公共客户端流」(Allow public client flows) 设为 **是**；不需要填回调地址。',
    '  3) 复制「应用程序(客户端) ID」，在启动网页端前设置环境变量 MS_CLIENT_ID=<那个 id>；',
    '     个人微软账号（consumers）保持默认 MS_TENANT=consumers 即可。',
    '  4)（可选）PUBLIC_BASE_URL 只用于文案展示，例如 https://stockup.example.com' + (publicBaseUrl ? `（当前：${publicBaseUrl}）` : '') + '。',
    '没配置也能用：走「游戏内配对码」—— 网页领码，游戏里执行 /stockup bind <码>。'
  ].join('\n')
}

export class MsError extends Error {
  code: string
  constructor (code: string, message: string) {
    super(message)
    this.code = code
  }
}

export interface DeviceCodeStart {
  userCode: string
  verificationUri: string
  deviceCode: string
  interval: number
  expiresIn: number
  message: string
}

async function postForm (url: string, form: Record<string, string>): Promise<{ status: number; body: any }> {
  const res = await fetch(url, {
    method: 'POST',
    headers: { 'content-type': 'application/x-www-form-urlencoded', accept: 'application/json' },
    body: new URLSearchParams(form).toString()
  })
  const text = await res.text()
  let body: any = null
  try {
    body = text ? JSON.parse(text) : null
  } catch {
    body = { raw: text }
  }
  return { status: res.status, body }
}

async function postJson (url: string, payload: unknown, headers: Record<string, string> = {}): Promise<{ status: number; body: any }> {
  const res = await fetch(url, {
    method: 'POST',
    headers: { 'content-type': 'application/json', accept: 'application/json', ...headers },
    body: JSON.stringify(payload)
  })
  const text = await res.text()
  let body: any = null
  try {
    body = text ? JSON.parse(text) : null
  } catch {
    body = { raw: text }
  }
  return { status: res.status, body }
}

/** 第 1 步：要一个 device code（用户在浏览器里输 userCode 授权）。 */
export async function msStart (cfg: MsConfig): Promise<DeviceCodeStart> {
  if (!msConfigured(cfg)) throw new MsError('ms_not_configured', msSetupHint(cfg.publicBaseUrl))
  const { status, body } = await postForm(`${cfg.loginBase}/${cfg.tenant}/oauth2/v2.0/devicecode`, {
    client_id: cfg.clientId,
    scope: 'XboxLive.signin offline_access'
  })
  if (status !== 200 || !body?.device_code) {
    throw new MsError('ms_devicecode_failed', `微软 device code 申请失败（HTTP ${status}）：${body?.error_description ?? body?.error ?? '未知错误'}`)
  }
  return {
    userCode: String(body.user_code),
    verificationUri: String(body.verification_uri ?? 'https://microsoft.com/link'),
    deviceCode: String(body.device_code),
    interval: Number(body.interval ?? 5),
    expiresIn: Number(body.expires_in ?? 900),
    message: String(body.message ?? '')
  }
}

export interface MsProfile {
  uuid: string
  name: string
}

export type MsPollOutcome =
  | { kind: 'pending' }
  | { kind: 'slow_down' }
  | { kind: 'expired' }
  | { kind: 'denied'; message: string }
  | { kind: 'done'; profile: MsProfile; accessToken: string }
  | { kind: 'error'; code: string; message: string }

const XERR_TEXT: Record<string, string> = {
  '2148916233': '这个微软账号还没有 Xbox 档案，请先到 https://xbox.com 登录一次创建档案。',
  '2148916235': '该账号所在的国家/地区不支持 Xbox Live。',
  '2148916238': '这是未成年账号，需要由成人账号把它加入 Microsoft 家庭组。'
}

/**
 * 第 2 步：轮询 token；成功后自动走完 XBL → XSTS → Minecraft 档案。
 */
export async function msPoll (cfg: MsConfig, deviceCode: string): Promise<MsPollOutcome> {
  if (!msConfigured(cfg)) throw new MsError('ms_not_configured', msSetupHint(cfg.publicBaseUrl))
  if (!deviceCode) return { kind: 'error', code: 'missing_device_code', message: '缺少 deviceCode' }

  const token = await postForm(`${cfg.loginBase}/${cfg.tenant}/oauth2/v2.0/token`, {
    client_id: cfg.clientId,
    grant_type: 'urn:ietf:params:oauth:grant-type:device_code',
    device_code: deviceCode
  })

  if (token.status !== 200 || !token.body?.access_token) {
    const err = String(token.body?.error ?? '')
    if (err === 'authorization_pending') return { kind: 'pending' }
    if (err === 'slow_down') return { kind: 'slow_down' }
    if (err === 'expired_token' || err === 'bad_verification_code') return { kind: 'expired' }
    if (err === 'authorization_declined' || err === 'access_denied') {
      return { kind: 'denied', message: '你在微软页面上拒绝了授权。' }
    }
    return {
      kind: 'error',
      code: err || 'ms_token_failed',
      message: `换 token 失败：${token.body?.error_description ?? err ?? `HTTP ${token.status}`}`
    }
  }

  const accessToken = String(token.body.access_token)

  // ——— Xbox Live ———
  const xbl = await postJson(`${cfg.xblBase}/user/authenticate`, {
    Properties: { AuthMethod: 'RPS', SiteName: 'user.auth.xboxlive.com', RpsTicket: `d=${accessToken}` },
    RelyingParty: 'http://auth.xboxlive.com',
    TokenType: 'JWT'
  })
  if (xbl.status !== 200 || !xbl.body?.Token) {
    return { kind: 'error', code: 'xbl_failed', message: `Xbox Live 认证失败（HTTP ${xbl.status}）：${xbl.body?.Message ?? ''}` }
  }
  const xblToken = String(xbl.body.Token)

  // ——— XSTS ———
  const xsts = await postJson(`${cfg.xstsBase}/xsts/authorize`, {
    Properties: { SandboxId: 'RETAIL', UserTokens: [xblToken] },
    RelyingParty: 'rp://api.minecraftservices.com/',
    TokenType: 'JWT'
  })
  if (xsts.status !== 200 || !xsts.body?.Token) {
    const xerr = String(xsts.body?.XErr ?? '')
    const hint = XERR_TEXT[xerr] ?? `XSTS 授权失败（HTTP ${xsts.status}）：${xsts.body?.Message ?? ''}`
    return { kind: 'error', code: xerr ? `xsts_${xerr}` : 'xsts_failed', message: hint }
  }
  const xstsToken = String(xsts.body.Token)

  // ——— Minecraft 正版档案 ———
  const profileRes = await fetch(`${cfg.profileBase}/minecraft/profile`, {
    headers: { authorization: `Bearer ${xstsToken}`, accept: 'application/json' }
  })
  if (profileRes.status === 404) {
    return {
      kind: 'error',
      code: 'no_minecraft_profile',
      message: '这个微软账号没有 Minecraft: Java 版的正版档案（可能没买游戏）。请改用「游戏内配对码」登录：网页领码 → 游戏里执行 /stockup bind <码>。'
    }
  }
  if (profileRes.status === 401) {
    return { kind: 'error', code: 'profile_unauthorized', message: '微软授权通过，但 Minecraft 服务拒绝了这次访问，请重试或改用配对码。' }
  }
  if (!profileRes.ok) {
    return { kind: 'error', code: 'profile_failed', message: `拉取 Minecraft 档案失败（HTTP ${profileRes.status}）` }
  }
  const profile = (await profileRes.json()) as { id?: string; name?: string }
  if (!profile?.id || !profile?.name) {
    return { kind: 'error', code: 'profile_empty', message: 'Minecraft 档案缺少 id/name，无法完成登录。' }
  }
  return { kind: 'done', profile: { uuid: String(profile.id), name: String(profile.name) }, accessToken }
}
