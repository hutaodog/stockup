/**
 * 公网多用户身份：SQLite 会话 + HttpOnly Cookie + 游戏内配对码 + 微软正版登录。
 *
 * 设计要点：
 *  · 会话存库（表 session），Cookie 名 `sid`，HttpOnly + SameSite=Lax，HTTPS 下加 Secure。
 *  · **匿名访客也有会话**（配对码要挂在"领码的那个浏览器"上），登录只是把 sid 补上 uuid/name/role。
 *  · 角色：ADMIN_UUIDS 里的人 = 管理员；**第一个成功登录的人**自动成为管理员；其余 = 备货员。
 */
import { randomBytes, randomInt } from 'node:crypto'
import type { IncomingMessage, ServerResponse } from 'node:http'
import type { Db } from './db.js'
import { getMember, hasAdmin, nowIso, setMemberName, touchMember, upsertMember } from './db.js'

export const SESSION_COOKIE = 'sid'
export const ROLE_ADMIN = 'admin'
export const ROLE_HAULER = 'hauler'

/** 登录会话默认 30 天；匿名会话默认 60 分钟（够走完配对码）。 */
export function sessionTtlMs (): number {
  return Number(process.env.SESSION_TTL_MINUTES ?? 43200) * 60_000
}
export function anonTtlMs (): number {
  return Number(process.env.ANON_SESSION_TTL_MINUTES ?? 60) * 60_000
}
export function pairTtlMs (): number {
  return Number(process.env.PAIR_CODE_TTL_SECONDS ?? 300) * 1000
}

export interface SessionRow {
  sid: string
  uuid: string | null
  name: string | null
  role: string | null
  source: string
  created_at: string
  expires_at: string
  last_seen: string
}

export interface PublicUser {
  uuid: string
  name: string
  role: string
}

/* ————————————————— Cookie ————————————————— */

export function parseCookies (header: string | undefined): Record<string, string> {
  const out: Record<string, string> = {}
  if (!header) return out
  for (const part of header.split(';')) {
    const i = part.indexOf('=')
    if (i < 0) continue
    const k = part.slice(0, i).trim()
    const v = part.slice(i + 1).trim()
    if (k) out[k] = decodeURIComponent(v)
  }
  return out
}

/** 反代（nginx）转发 X-Forwarded-Proto: https 时也算安全连接，Cookie 才加 Secure。 */
export function isSecureRequest (req: IncomingMessage): boolean {
  const sock = req.socket as { encrypted?: boolean }
  if (sock?.encrypted) return true
  const proto = String(req.headers['x-forwarded-proto'] ?? '').split(',')[0].trim().toLowerCase()
  return proto === 'https'
}

export function serializeCookie (
  name: string,
  value: string,
  opts: { maxAgeSec?: number; secure?: boolean; path?: string } = {}
): string {
  const parts = [`${name}=${encodeURIComponent(value)}`, `Path=${opts.path ?? '/'}`, 'HttpOnly', 'SameSite=Lax']
  if (opts.maxAgeSec !== undefined) parts.push(`Max-Age=${Math.max(0, Math.floor(opts.maxAgeSec))}`)
  if (opts.secure) parts.push('Secure')
  return parts.join('; ')
}

/* ————————————————— 会话读写 ————————————————— */

export function getSession (db: Db, sid: string | undefined): SessionRow | null {
  if (!sid) return null
  const row = db.prepare('SELECT * FROM session WHERE sid = ?').get(sid) as SessionRow | undefined
  if (!row) return null
  if (Date.parse(row.expires_at) <= Date.now()) {
    db.prepare('DELETE FROM session WHERE sid = ?').run(sid)
    return null
  }
  return row
}

export function createSession (db: Db, opts: { uuid?: string | null; name?: string | null; role?: string | null; source?: string } = {}): SessionRow {
  const sid = randomBytes(24).toString('base64url')
  const ts = nowIso()
  const ttl = opts.uuid ? sessionTtlMs() : anonTtlMs()
  const row: SessionRow = {
    sid,
    uuid: opts.uuid ?? null,
    name: opts.name ?? null,
    role: opts.role ?? null,
    source: opts.source ?? 'anon',
    created_at: ts,
    expires_at: new Date(Date.now() + ttl).toISOString(),
    last_seen: ts
  }
  db.prepare(
    `INSERT INTO session (sid, uuid, name, role, source, created_at, expires_at, last_seen)
     VALUES (@sid, @uuid, @name, @role, @source, @created_at, @expires_at, @last_seen)`
  ).run(row)
  return row
}

export function destroySession (db: Db, sid: string): void {
  db.prepare('DELETE FROM session WHERE sid = ?').run(sid)
}

/** 登录：把（可能是匿名的）会话补成某个真实玩家的身份。 */
export function attachUser (
  db: Db,
  sid: string,
  user: { uuid: string; name: string; role: string },
  source: string
): SessionRow {
  const expires = new Date(Date.now() + sessionTtlMs()).toISOString()
  db.prepare('UPDATE session SET uuid = ?, name = ?, role = ?, source = ?, expires_at = ?, last_seen = ? WHERE sid = ?').run(
    user.uuid,
    user.name,
    user.role,
    source,
    expires,
    nowIso(),
    sid
  )
  const row = getSession(db, sid)
  if (!row) throw new Error('session vanished')
  return row
}

/** 拿会话；没有（或过期）就建一个匿名会话，并把 Cookie 下发/续期。 */
export function ensureSession (app: { db: Db }, req: IncomingMessage, res: ServerResponse): SessionRow {
  const cookies = parseCookies(req.headers.cookie)
  let session = getSession(app.db, cookies[SESSION_COOKIE])
  const secure = isSecureRequest(req)
  if (!session) {
    session = createSession(app.db, {})
    const ttlSec = Math.floor((Date.parse(session.expires_at) - Date.now()) / 1000)
    res.setHeader('Set-Cookie', serializeCookie(SESSION_COOKIE, session.sid, { maxAgeSec: ttlSec, secure }))
    return session
  }
  app.db.prepare('UPDATE session SET last_seen = ? WHERE sid = ?').run(nowIso(), session.sid)
  return session
}

/* ————————————————— 角色 ————————————————— */

export function adminUuids (): string[] {
  return String(process.env.ADMIN_UUIDS ?? '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean)
}

export function resolveRole (db: Db, uuid: string): string {
  if (adminUuids().includes(uuid)) return ROLE_ADMIN
  // 第一个成功登录的人自动成为管理员
  if (!hasAdmin(db)) return ROLE_ADMIN
  const existing = getMember(db, uuid)
  return existing?.role ?? ROLE_HAULER
}

/** 登录入口（微软 / 配对码都走这里）：upsert 成员 → 定角色 → 返回用户。 */
export function loginAs (db: Db, sid: string, uuid: string, name: string, source: string): PublicUser {
  const role = resolveRole(db, uuid)
  const { member } = upsertMember(db, uuid, name || uuid.slice(0, 8), role)
  // ADMIN_UUIDS / 首登管理员 可能要求把已有成员提权
  if (member.role !== role) {
    db.prepare('UPDATE member SET role = ? WHERE uuid = ?').run(role, uuid)
    member.role = role
  }
  if (name && member.name !== name) setMemberName(db, uuid, name)
  touchMember(db, uuid)
  attachUser(db, sid, { uuid, name: member.name, role }, source)
  return { uuid, name: member.name, role }
}

export function publicUser (session: SessionRow | null): PublicUser | null {
  if (!session?.uuid) return null
  return { uuid: session.uuid, name: session.name ?? session.uuid.slice(0, 8), role: session.role ?? ROLE_HAULER }
}

export function isAdmin (session: SessionRow | null): boolean {
  return session?.role === ROLE_ADMIN
}

/** staff = 管理员（能做设置 / 成员 / 删项目这些管理操作） */
export function isStaff (session: SessionRow | null): boolean {
  return isAdmin(session)
}

/* ————————————————— 游戏内配对码 ————————————————— */

/** 易读字母表：去掉 I/O/0/1，避免游戏里念错。 */
const PAIR_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'

export function generatePairCode (): string {
  const pick = (n: number): string => Array.from({ length: n }, () => PAIR_ALPHABET[randomInt(PAIR_ALPHABET.length)]).join('')
  return `${pick(3)}-${pick(3)}`
}

export interface PairCodeRow {
  code: string
  sid: string
  created_at: string
  expires_at: string
  used_at: string | null
}

/** 领码：挂到当前浏览器会话上，并把匿名会话至少续到码过期之后。 */
export function issuePairCode (db: Db, sid: string): PairCodeRow {
  const ts = Date.now()
  const row: PairCodeRow = {
    code: generatePairCode(),
    sid,
    created_at: new Date(ts).toISOString(),
    expires_at: new Date(ts + pairTtlMs()).toISOString(),
    used_at: null
  }
  db.prepare('INSERT INTO pair_code (code, sid, created_at, expires_at, used_at) VALUES (@code, @sid, @created_at, @expires_at, NULL)').run(row)
  const keepUntil = new Date(ts + pairTtlMs() + 60_000).toISOString()
  db.prepare('UPDATE session SET expires_at = CASE WHEN expires_at < ? THEN ? ELSE expires_at END WHERE sid = ?').run(keepUntil, keepUntil, sid)
  return row
}

export type PairConsumeResult =
  | { ok: true; sid: string; user: PublicUser }
  | { ok: false; error: 'code_not_found' }

/**
 * 核销配对码（模组端 POST /api/v1/pair 调用）：
 * 码有效 → 标记已用 → 把**领码的那个浏览器会话**登录成该 UUID。
 * 码不存在 / 已用过 / 已过期 → code_not_found（一律 404，不泄露码是否存在）。
 */
export function consumePairCode (db: Db, code: string, player: { uuid: string; name: string }): PairConsumeResult {
  const normalized = code.trim().toUpperCase()
  const row = db.prepare('SELECT * FROM pair_code WHERE code = ?').get(normalized) as PairCodeRow | undefined
  if (!row || row.used_at !== null || Date.parse(row.expires_at) <= Date.now()) {
    return { ok: false, error: 'code_not_found' }
  }
  const consumed = db.prepare('UPDATE pair_code SET used_at = ? WHERE code = ? AND used_at IS NULL').run(nowIso(), normalized)
  if (consumed.changes === 0) return { ok: false, error: 'code_not_found' }
  const session = getSession(db, row.sid)
  if (!session) {
    // 浏览器会话已经过期：绑定照样算成功（模组端拿到 bound），只是网页需要重新登录
    const user = upsertMember(db, player.uuid, player.name || player.uuid.slice(0, 8), resolveRole(db, player.uuid)).member
    return { ok: true, sid: row.sid, user: { uuid: user.uuid, name: user.name, role: user.role } }
  }
  const user = loginAs(db, row.sid, player.uuid, player.name, 'pair')
  return { ok: true, sid: row.sid, user }
}

/** 清掉过期的码与会话（启动时顺手跑一次）。 */
export function pruneExpired (db: Db): number {
  const ts = nowIso()
  const a = db.prepare('DELETE FROM pair_code WHERE expires_at <= ?').run(ts).changes
  const b = db.prepare('DELETE FROM session WHERE expires_at <= ?').run(ts).changes
  return a + b
}
